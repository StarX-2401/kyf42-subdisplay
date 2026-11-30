# KYF42 sub-display: findings

Summary: the 128x36 outer OLED **can** be driven with custom content from a
normal, unprivileged app. There is no signature permission, no UID check and
no SELinux denial. Two routes work:

1. **Raw framebuffer** (`subdisplay` binder). Full control of every pixel.
   This is the flexible route, but the HAL holds a single mapped buffer, so it
   can displace the stock clock (see "stock conflict" below).
2. **Stock notification pipeline** (`sublcd` binder). The stock UI inflates a
   layout from our package and draws it. No permissions, and the stock screen
   returns automatically when the notification expires. Supports custom
   layout + dynamic title/text, not arbitrary bitmaps.

No root, bootloader unlock or flashing was used.

## 1. What works as shell UID (2000)

| action | result |
|--------|--------|
| `service call subdisplay 11` (getDisplayMode) | `Parcel(00000000 …)` |
| `service call subdisplay 10` (getDisplayStatus) | `Parcel(00000000 …)` |
| `dumpsys subdisplay` | full HAL dump (shell has `DUMP`) |
| `dumpsys subdisplay --dumplog` | 9216-byte frame printed to logcat |
| `dumpsys subdisplay --dumpfile /data/misc/x.bin` | `ret=0`, file written |
| `app_process … SubDisplayShim status/attach` | `displayStatus=false`, `attach ret=0 128x36@16` |
| `app_process … SubDisplayShim dump` | `dumpBuffer=-102` for `/data/local/tmp`, `0` for `/data/misc` |

No `avc: denied` was produced by any of these calls.

Note: `dumpBuffer` to `/sdcard` or `/data/local/tmp` fails with `-102`
(ERR_JNI_FILE_OPEN) because the write is done by system_server; `/data/system`
and `/data/misc` work but the resulting file is mode 0600 system:system and
therefore unreadable by shell.

## 2. What works as a normal app (uid 10135, untrusted_app, targetSdk 28)

The test app is `dist/kyf42-subtest.apk` (source in `app/`).
It reaches both services by reflection:

```java
Class<?> sm = Class.forName("android.os.ServiceManager");
IBinder b = (IBinder) sm.getMethod("getService", String.class).invoke(null, "subdisplay");
```

`targetSdkVersion=28` keeps `ServiceManager.getService` and
`android.os.MemoryFile` on the greylist; no `setHiddenApiExemptions` was
needed and no hidden-API warning blocked the calls.

Observed (`logs/08-app-status.txt`):

```
I KYF42SubTest: subdisplay binder=android.os.BinderProxy@a2060fc
I KYF42SubTest: displayMode=0 displayStatus=false
I KYF42SubTest: sublcd binder=android.os.BinderProxy@c3e4385
```

### 2a. Raw frame from the app

Sequence used by `CmdReceiver` ("draw"):

```
attach()            -> ret=0 128x36@16
mapAshmem(fd,9220)  -> ret=0
commit()            -> -100 (panel blanked, lid open)
enable(true)        -> 0, displayStatus=true
commit()            -> 0
```

After `enable(true)` the app wrote a 5x7 "KYF42" RGB565 frame and committed it.
The user visually confirmed the outer display showed large white "KYF42" on
black. This is the key result: **an ordinary app can draw arbitrary frames on
the sub display, without any permission.**

`enable(false)` blanks the panel again (verified, `disp_stat` 1 -> 0).

### 2b. Custom layout via `sublcd` (safe route)

The app posts a notification with the sub-LCD extension bundle:

```java
Bundle ext = new Bundle();
ext.putInt("sublcd.category", 2);                  // interrupt
ext.putInt("sublcd.layout", R.layout.sub_text);    // our layout
ext.putInt("sublcd.duration", 15000);
ext.putCharSequence("sublcd.title", "KYF42");
ext.putCharSequence("sublcd.text", "HELLO");
Notification n = new Notification();
n.extras = new Bundle();
n.extras.putBundle("sublcd.EXTENSIONS", ext);
enqueueNotificationWithTag(getPackageName(), "subtest", 4242, n);  // code 1
```

With the lid closed the stock service wakes the panel, inflates our layout
with our package context, draws it and commits. Framebuffer dump
(`logs/dumplog-text.txt`) shows "KYF42" in the title line and "HELLO" below;
the user saw the same content on the panel. After `duration` ms the record
expires and the stock clock returns by itself.

This route does not touch the raw buffer, so it cannot break the stock clock.

### 2c. Panel is monochrome, driven from the blue channel

A layout with five bands (red `F800`, green `07E0`, blue `001F`, white `FFFF`,
dark blue `0010` in RGB565) was drawn through the safe pipeline, and the
framebuffer dump confirmed the exact 565 values
(`logs/dumplog-channels.txt`). On the physical panel the user saw only the
blue-bearing bands (blue, white, dark blue); red and green stayed dark.

So: the HAL/panel path is **1-bit monochrome**, and pixel "on" follows the blue
channel (or an equivalent test that white/grey passes and pure red/green do
not). For custom content, draw white (0xFFFF) on black (0x0000), which is what
the stock UI does. The framebuffer itself is RGB565 little-endian, row-major,
9216 bytes.

### 2d. Video playback
`tools/play_video.py` decodes the video with ffmpeg on the PC, converts it to
128x36 1-bit frames (white/black RGB565), pushes the whole frame file once and
runs `SubDisplayShim play <file> <fps> <loops>` as shell. The helper maps the
ashmem once and, for each frame, writes 9216 bytes + dirty flag and calls
`commit()`, paced with `System.nanoTime()`.

Measured on the device:

```
decoded 3481 frames ... playback: 232.1 s
loop 0 frames=3481 wall=232.02s effective=15.00fps
RESULT play frames=3481 wall=232.02s effective=15.00fps badCommits=0
```

15 fps is stable with zero failed commits; the limit is the per-frame binder +
SPI round trip, not the decoder. Frames are 9216 bytes, so 15 fps is about
138 KB/s of SPI traffic. If the stock service blanks the panel mid-playback,
`commit()` returns -100; the player calls `enable(true)` and retries, which
never happened in the measured runs.

Defaults: whole frame fitted and centred (`--mode fit`, 48x36 for 4:3),
black silhouette on white (the source polarity). `--mode crop|stretch`,
`--invert`, `--dither`, `--loops`, `--start/--duration` and `--restore` are
available. The player blanks the panel when it finishes.

### 2e. SubScreen app (`app2/`)

A foreground service owns the display and renders scenes into the same
9220-byte ashmem: `attach()` once, then per frame write + dirty + `commit()`.
It holds a partial wake lock, reads the accelerometer (tilt for `ball`,
`pet`, `invaders`, `level`) and the battery sticky broadcast, and targets
2-20 fps per scene.

Measured commit rates on the device: 15 fps for starfield/matrix/fire/
invaders, 20 fps for the ball, 12 fps for plasma; the service reports ~14.9 fps
for the reel. `commit()` can return `-100` (blanked) or `-103` (ioctl) while
the stock service is turning the panel off; the client calls `enable(true)` and
retries once, after which frames succeed again. Stopping the service blanks
the panel and releases the ashmem; the stock clock needs a reboot to return.

Scenes are ordinary `Canvas` drawings thresholded to 1-bit (with a Bayer
dither for fire/plasma) or direct pixel writes for sprites. No extra
permissions are needed beyond `FOREGROUND_SERVICE` and `WAKE_LOCK`.



### 2f. The vendor SDK path (notification extras)

`jp.kyocera.server.sublcd.NotificationListener` is a system
`NotificationListenerService` that forwards **any** notification carrying a
`sublcd.EXTENSIONS` bundle to the sub-LCD service, and cancels the record when
the notification is removed. Verified end to end from the test app: posting a
normal notification via `NotificationManager` with the bundle (category 2, our
own `SubLcdTextView` layout, title/text) produced the expected frame
(`logs/dumplog-sdk-notification.txt`) with no custom permission and no binder
access. The system's KDDI ticker checker logs a warning but does not block it.

Stock apps use the same API directly (`SubLcdManager.getInstance(ctx).notify(
tag, id, new Notification.Builder(ctx).extend(new SubLcdNotificationExtender(ctx)
.setCategory(2).setLayout(android.R.layout.k_sublcd_template_1) ...).build())`):
DeskClock (timer/alarm), SystemUI (low battery, KDDI mail/SMS, server-mail
info-sign), FakeIncoming (fake call). The templates `k_sublcd_template_1/2`
are Kyocera additions to `framework-res.apk` (ids 0x01090095/0x01090096) and
are not in the public SDK.

### 2g. Video player and the fps ceiling

The SubScreen app decodes MP4 on-device with `MediaCodec` in ByteBuffer mode.
The AVC decoder exposes `0x7f420888` (YUV420Flexible), `0x13` and `0x15`, so
`getOutputImage()` gives a luma plane without a Surface or GL. Audio runs on a
parallel `MediaPlayer`.

Frame timing, measured with `SubDisplayShim bench` on the real device:

```
write 9220 bytes to ashmem : 0.01 ms
commit() alone             : 19.64 ms/frame  -> 50.9 fps ceiling
```

The 19.64 ms is inside the HAL (SPI/panel); the Java side is free. HAL auto
mode is slower (30.7 fps at interval 16666, 39.6 fps at 8000). Therefore **60
fps cannot be displayed 1:1**; 30 fps is exact (30.02 fps measured).

The player accepts 30 or 60. At 30 it drops the extra frames of a 60 fps source
by media timestamp (60 fps clip at the 30 setting: 30.6 fps shown). At 60 it
plays real time with drops: PC-streamed frames reach 49.6 fps shown (397 of
480), on-device decode of 1080p60 reaches ~42 fps (decode + commit serialised).

### 2h. Display ownership and the "no reboot" model

The HAL keeps one mapped buffer and the stock `SubDisplayService` caches its
`MemoryFile`/`mBitmap` for the whole system_server lifetime; `SubLcdDrawer`
only calls `attach()`/`getBitmap()` when its wrapper is null, which happens
once per boot. `mapAshmem` replaces the native pointer, so there is no API to
give the buffer back and no way to make the stock re-map it.

Consequence: a raw app cannot return the stock screen without a system restart.
The app is therefore designed to never let the screen go dead:

* the service keeps running across scene changes, video start/end and lid
  events; a finished video switches to the `clock` scene, which also keeps the
  panel enabled;
* `Clock (keep the display alive)` is the normal "stop" action;
* `Re-claim display` calls `mapAshmem` again with the app's own fd, for the
  case where the stock attached first after a boot and grabbed the mapping
  (`reclaim ret=0` observed, panel stays on);
* only `Release display` stops the service, and it warns that a reboot is
  required afterwards.

While the app owns the display the stock notification screen (missed call,
mail, low battery) cannot render, because its commits push the app's buffer.

## 3. What is blocked, and why

Nothing needed for drawing is blocked. The following are *stock limitations*
rather than permission failures:

* **Preview category crashes system_server.** `Config.FEATURE_PREVIEW` is
  false on this build, so `SubLcdNotificationRecords.mPreviewList` is never
  created. Sending `sublcd.category=3` dereferences it:
  `NullPointerException … ArrayList.size() on a null object reference` in
  `SubLcdNotificationRecords.addRecord` -> system_server crash and reboot.
  This was triggered accidentally during testing (`logs/crash-system-server.txt`).
  Do **not** use category 3.
* **`RemoteViews` custom views are unsupported**
  (`SubLcdView != null` -> "SubLcdManager don't support custome view").
* **`SubLcdTextView` requires a `ColorDrawable` background.** A layout that
  used `<android.widget.SubLcdTextView>` without one crashed system_server in
  `SubLcdTextViewDelegate.onTextChanged` (`getBackground()` was null). With
  `android:background="#FF000000"` the same layout works.
* **The `jp.kyocera.sublcd` shared library is missing.** The permission XML
  points at `/system/framework/sublcd.jar`, which does not exist, so
  `<uses-library>` would fail; the classes are in `framework.jar`.
* **`dumpsys` needs `DUMP`.** Shell has it; apps do not. All binder methods are
  unaffected.

Both crashes are ordinary unvalidated-input bugs in the stock services: any
app can reboot the phone by sending 4 bytes of binder data. They are a
robustness/security issue in `SubLcdManagerService`, not a restriction on the
framebuffer path.

## 4. Stock content conflict (and restore)

The HAL keeps exactly one mapped ashmem buffer (`ashmptr` in
`dumpsys subdisplay`). Mapping our buffer replaces it; the stock
`SubDisplayService` object caches its own `MemoryFile` and never re-attaches
for the rest of the boot, so its later commits push whatever buffer the HAL
currently points at.

Two cases:

* **Stock has not woken since boot** (`attached=false`, e.g. phone booted with
  the lid open). We can draw freely; the next time the stock wakes it calls
  `attach()` + `mapAshmem()` with its own buffer and takes over again. This was
  verified: our frame mapped at `ashmptr=0xa2a81000`
  (`logs/09-before-lid-close.txt`); after closing the lid the stock remapped at
  `ashmptr=0x99c76000` (`logs/10-after-lid-close.txt`), with no reboot.
* **Stock already owns the buffer** (`attached=true`, the normal state once the
  lid has been closed since boot). A raw draw will freeze the stock clock /
  notification screen until the phone is rebooted. `subctl image` refuses
  unless `--force` is given and prints the restore step.

To leave the phone as found after a raw test: `adb reboot` (or shut down and
start). To remove custom sublcd content: let `duration` expire, press the side
key, or `python tools/subctl.py off`.

## 5. Side effects performed during the investigation

* Installed `org.kyf42.subtest` (uid 10135). Remove with
  `adb uninstall org.kyf42.subtest`.
* Two system_server crashes (both stock bugs above) caused two reboots.
  Nothing was lost; the phone came back to the lock screen.
* `/data/system/subdump.bin` and `/data/misc/subdump.bin` (9216 bytes each,
  system-owned) were written by `dumpBuffer` and cannot be deleted as shell.
  They are harmless; delete with root/debugfs if a pristine device matters.
* `/data/local/tmp/subshim.dex` (shell helper, ~10 KB).
* The panel was blanked with `enable(false)` after every visual test; no
  static content was left on for long periods.
* No packages were disabled, no settings changed, no launcher/key mapping
  touched.

## 6. Corrections to the brief's hypotheses

* `jp.kyocera.sub.kitting` is **not** a sub-display client. It is a vCard
  import shim: `MainActivity` builds a `FileProvider` URI for a file in
  `.kc_kitting` and launches
  `com.android.contacts/com.android.contacts.common.vcard.ImportVCardActivityFP`.
  It never touches `subdisplay` or `sublcd`.
* `sublcd` is not an older wrapper: it is the stock notification screen
  pipeline (`SubLcdManagerService` + `SubLcdStateController`), and it drives
  `subdisplay` through `context.getSystemService("subdisplay")`.
* `mode`/`auto` are not needed for custom content: direct mode (`mode=0`,
  `commit()` per frame) works. Auto mode (`mode=1`) is only used for marquee /
  blinking and paces frames with `waitSync()`.
