# kyf42-displaycontrol

Warning: This is ai slop vibecoded!!!

Control the 128x36 outer OLED of the Kyocera GRATINA KYF42 (Android 10) over
adb, without root.

**Result: works from a normal app.** No custom permission is checked by either
of the Kyocera services involved. See `notes/interfaces.md` and
`notes/findings.md` for the revers-engineering evidence.

Two ways to put content on the panel:

| mode | binder | what it can draw | risk |
|------|--------|------------------|------|
| `text` | `sublcd` (stock pipeline) | a layout from our app, with dynamic title/text | none, stock clock returns automatically |
| `image` | `subdisplay` (raw framebuffer) | any 128x36 bitmap | replaces the HAL's single buffer; stock clock can freeze until reboot |

## Requirements

* Windows, adb with the phone authorized.
* Python 3 with Pillow (only for `image` mode).
* For rebuilding: a JDK (`JAVA_HOME`) and Android SDK build-tools 36
  (`ANDROID_HOME`/`ANDROID_SDK_ROOT`, or the default
  `%LOCALAPPDATA%\Android\Sdk`). Set `ANDROID_SERIAL` when more than one
  device is attached.
* The test app installed:

```
adb install -r dist/kyf42-subtest.apk
```

## Usage

```
python tools/subctl.py status
python tools/subctl.py text "HELLO FROM PC" --title KYF42 --bottom "safe path" --dur 12
python tools/subctl.py image logo.png --force --hold 10
python tools/subctl.py off
python tools/subctl.py restore --yes
```

* `text` posts an "interrupt" notification to `sublcd`. The phone must be
  **closed** (lid down) for the outer screen to show it; `duration` is in
  seconds and the stock clock returns when it expires.
* `image` converts the picture to RGB565 white-on-black (the panel is
  monochrome and lights on the blue channel), pushes it to
  `/data/local/tmp/frame.565` and commits it with a shell-UID helper. It needs
  `--force` when the stock service already owns the buffer.
* `off` cancels any notification posted by the test app.
* `restore --yes` reboots the phone; that is the guaranteed way to clear a raw
  frame if the stock clock has frozen.

## Playing video

```
python tools/play_video.py badapple.mp4 --fps 15
python tools/play_video.py badapple.mp4 --fps 15 --start 30 --duration 30
python tools/play_video.py badapple.mp4 --fps 15 --mode stretch --invert
python tools/play_video.py badapple.mp4 --fps 15 --preview preview.png --no-play
```

The clip is decoded on the PC with ffmpeg (bundled via `imageio-ffmpeg`),
converted to 128x36 1-bit frames (9216 bytes each, RGB565 white/black), pushed
once to `/data/local/tmp/video.565`, then streamed by the shell helper with
`System.nanoTime()` pacing. The default is 30 fps; `--fps 60` also works and
drops frames to stay in real time.

Measured panel limits (KYF42, direct mode):

* one `commit()` costs **19.64 ms** (the 9216-byte write is 0.01 ms), so the
  hard ceiling is **~50.9 fps**. 60 fps cannot be displayed 1:1.
* 30 fps: exact (`effective=30.02fps`).
* 60 fps source at `--fps 60`: real time, 480 frames in 8.0 s, 83 dropped,
  397 shown = **49.6 fps shown**.
* HAL auto/sync mode is slower (30.7 fps at 16666 us, 39.6 fps at 8000 us).

* `--mode fit` (default) keeps the whole frame, centred, 48x36 for 4:3 input.
* `--mode crop` fills 128 px by taking the centre band (no distortion).
* `--mode stretch` fills 128 px by squashing vertically.
* `--invert` gives white silhouette on black (dimmer); the default keeps the
  source polarity (black silhouette on white).
* `--hold`-style blanking happens automatically: the player disables the panel
  when it finishes.
* Raw playback replaces the HAL buffer, so the stock clock stays frozen after
  the video. `--restore` reboots at the end, or run
  `python tools/subctl.py restore --yes` later.

### Direct adb commands

```
# safe text path (no app UI needed, receiver is exported)
adb shell am broadcast -a org.kyf42.subtest.CMD -n org.kyf42.subtest/.CmdReceiver \
  --es cmd text --es title KYF42 --es t1 HELLO --es t2 sub-display --ei dur 15000 \
  --include-stopped-packages

# raw test patterns from the app
adb shell am broadcast -a org.kyf42.subtest.CMD -n org.kyf42.subtest/.CmdReceiver --es cmd drawtext --include-stopped-packages
adb shell am broadcast -a org.kyf42.subtest.CMD -n org.kyf42.subtest/.CmdReceiver --es cmd blank --ei cat 0 --include-stopped-packages

# read state
adb shell dumpsys subdisplay
```

## SubScreen app (`app2/`)

`dist/kyf42-subscreen.apk` — a foreground service plus a small control UI that
owns the outer display and renders animated scenes at up to 20 fps.

Scenes:

| id | what it is |
|----|------------|
| `clock` | time, date, battery icon, blinking colon |
| `stars` | 3D starfield with warp speed |
| `matrix` | falling glyph rain, fading trails |
| `fire` | dithered fire simulation |
| `plasma` | sine plasma, dithered |
| `ball` | physics ball with trail, driven by the accelerometer |
| `pet` | pixel creature: looks towards tilt, blinks, sleeps at night, reacts to low battery / charging |
| `invaders` | tilt-controlled Space Invaders: ship follows tilt, auto-fires, explosions, score |
| `level` | bubble level; shows `LEVEL` when flat |
| `text` | scrolling marquee, text supplied by intent |
| `reel` | auto-cycling demo of all of the above, 9 s each |

Control it from the UI or from adb:

```
adb shell am start-foreground-service -n org.kyf42.subscreen/.ScreenService \
  -a org.kyf42.subscreen.START --es scene invaders
adb shell am start-foreground-service -n org.kyf42.subscreen/.ScreenService \
  -a org.kyf42.subscreen.START --es scene text --es text "HELLO FROM ADB"

# video: any file path or content URI, 30 or 60 fps
adb shell am start-foreground-service -n org.kyf42.subscreen/.ScreenService \
  -a org.kyf42.subscreen.VIDEO \
  --es path /sdcard/Android/data/org.kyf42.subscreen/files/clip.mp4 --ei fps 30
```

### Video player

Pick a video with the system picker (SAF, no storage permission) or pass a path
via adb. The app decodes it on-device with `MediaCodec` (ByteBuffer YUV, no
Surface), samples the luma plane, fits it to 48x36 for 4:3 (or 64x36 for 16:9)
and commits it at the chosen rate. Audio is played through `MediaPlayer`.

* **30 fps** is exact, including for 60 fps sources (the extra frames are
  dropped by media timestamp).
* **60 fps** sources play in real time with frame drops. On this SoC the
  end-to-end rate is ~42 fps; the HAL commit itself caps the panel at ~50.9 fps
  (19.64 ms per frame), so 60 fps cannot be shown 1:1. See the measurements in
  "Playing video" above.

### Display ownership and "no reboot"

The HAL has a single mapped buffer and the stock `SubLcdManagerService` caches
its own ashmem without ever re-attaching, so once an app maps its buffer the
stock clock cannot get it back without a system restart. The app therefore
never gives the display up implicitly:

* switching scenes, starting/stopping video, and the lid opening/closing keep
  the same buffer mapped; a finished video returns to the `clock` scene, so the
  screen never goes dead;
* **Clock (keep the display alive)** puts the panel back on a working clock;
* **Re-claim display** re-maps the buffer if the stock service happened to grab
  it first after a boot;
* **Release display (needs reboot)** is the only action that stops the service,
  and it warns that the stock screen needs a reboot afterwards.

While the app owns the screen the stock notification screen (missed calls,
mail) is displaced. Release + reboot to get the stock behaviour back.

Build: `powershell -ExecutionPolicy Bypass -File tools/build-app.ps1`.

### Kyocera's own sub-LCD API

The stock integration is a notification API living in `framework.jar`:

* `jp.kyocera.sublcd.SubLcdManager` — `notify(tag, id, Notification)`, `cancel`,
  `cancelAll`, `wakeUp`.
* `jp.kyocera.sublcd.SubLcdNotificationExtender` — writes a
  `sublcd.EXTENSIONS` bundle into a notification.
* `android.R.layout.k_sublcd_template_1/2` — Kyocera-added framework layouts
  (ids `0x01090095`/`0x01090096`) built from `SubLcdTextView`.

Two ways to use it from a normal app, neither of which checks a permission:

1. Post a regular notification via `NotificationManager` carrying the
   `sublcd.EXTENSIONS` bundle. The system's `NotificationListener` forwards it
   to the sub LCD and cancels it on removal. Verified on the device.
2. Call `SubLcdManager.getInstance(ctx).notify(...)` directly, as DeskClock,
   SystemUI and FakeIncoming do.

`/system/etc/permissions/jp.kyocera.sublcd.xml` declares a shared library
`jp.kyocera.sublcd` pointing at `/system/framework/sublcd.jar`, but that file
does not exist on this build; the classes are in `framework.jar`. Full details,
stock call sites and the vendor config matrix are in
`notes/interfaces.md` section 6.

## How it works (short version)

* `subdisplay` is `android.subdisplay.server.ISubDisplayService`. The client
  attaches (gets 128x36@16), creates a 9220-byte ashmem (9216 RGB565 pixels +
  4-byte dirty flag), maps it in system_server, writes a frame and calls
  `commit()` in direct mode.
* `sublcd` is `jp.kyocera.sublcd.ISubLcdManager`. It accepts a `Notification`
  with a `sublcd.EXTENSIONS` bundle containing a layout resource id; the stock
  service inflates that layout **with the sender's package context** and
  draws it.
* Neither service checks the caller's permission, UID or package.

## Restore / leave-as-found

1. For the safe notification path: `python tools/subctl.py off` or let
   `duration` expire.
2. For raw drawing / the SubScreen app: stop the app, then reboot
   (`adb reboot` or `python tools/subctl.py restore --yes`). There is no
   in-place way to hand the HAL buffer back to the stock clock; the app's
   "Clock" mode keeps the screen usable until then.
3. Uninstall the apps if desired: `adb uninstall org.kyf42.subscreen` and
   `adb uninstall org.kyf42.subtest`.

Nothing else is modified: no packages disabled, no settings changed.

## Safety notes

* Do **not** use `sublcd.category=3` (preview). On this build `FEATURE_PREVIEW`
  is false and the stock code dereferences a null list, crashing
  system_server.
* Any layout that contains `<android.widget.SubLcdTextView>` must give it a
  `ColorDrawable` background (`android:background="#FF000000"`), otherwise the
  stock code NPEs inside system_server. Both issues are documented with stacks
  in `notes/findings.md`.
* Keep static raw content on screen only briefly (OLED burn-in); `--hold`
  blanks the panel automatically.

## Repository layout

```
app/                     test app source (targetSdk 28)
app2/                    SubScreen app source (scenes, video, service, UI)
tools/subctl.py          CLI (text / image / off / status / restore)
tools/play_video.py      video -> 128x36 frames -> panel (30/60 fps)
tools/shim/              app_process helper speaking the binder protocol
tools/build-apk.ps1      aapt2 + javac + d8 + zipalign + apksigner build (test app)
tools/build-app.ps1      same pipeline, parameterised (any app dir)
tools/subdump.py         capture the framebuffer from logcat into a PNG
notes/interfaces.md      interfaces, transaction codes, permission findings
notes/findings.md        what works, what crashed, why, and restore steps
logs/                    raw command output used as evidence
```

Build outputs (`dist/*.apk`) and local analysis artifacts (`work/`: pulled
vendor APKs/jars, jadx output, decompiled code) are not committed. `work/` is
reproducible with the commands in `notes/`; the APKs are built with
`tools/build-apk.ps1` and `tools/build-app.ps1`.
