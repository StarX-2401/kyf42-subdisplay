# KYF42 sub-display: interfaces, transaction codes, permissions

All findings below come from files pulled from the device (see `work/`) and
decompiled with jadx 1.5.7. Evidence logs are under `logs/`.

## 1. Layer map

```
app  ->  ServiceManager.getService("subdisplay")            (Binder, no permission check)
     ->  ServiceManager.getService("sublcd")                (Binder, no permission check)
system_server
  com.android.server.subdisplay.SubDisplayController        publishes "subdisplay"
  jp.kyocera.server.sublcd.SubLcdManagerService             publishes "sublcd"
      -> android.subdisplay.server.SubDisplayService        client wrapper used by the stock UI
          -> native methods in /system/lib/libandroid_runtime.so
              -> HIDL vendor.kyocera.hardware.subdisplay@1.0::ISubDisPlay/default
                  -> /vendor/bin/hw/vendor.kyocera.hardware.subdisplay@1.0-service
                      -> SPI panel (128x36)
```

There is still only Display 0 in SurfaceFlinger (`logs/display-list.txt`).
The outer panel is not an Android display.

## 2. `android.subdisplay.server.ISubDisplayService`

Descriptor: `android.subdisplay.server.ISubDisplayService`
Service name: `subdisplay`
Classes live in `/system/framework/framework.jar`
(`work/jadx/fw/sources/android/subdisplay/server/`).

Implementation: `com.android.server.subdisplay.SubDisplayController$BinderService`
(`work/jadx/services/sources/com/android/server/subdisplay/SubDisplayController.java`).

| code | method | signature | result |
|------|--------|-----------|--------|
| 1 | `attach` | `(IBinder token, int[] dims)` | int ret; on ret==0 server writes `int[3]` = xres, yres, bpp |
| 2 | `mapAshmem` | `(IBinder token, ParcelFileDescriptor fd, int size)` | int |
| 3 | `commit` | `(IBinder token)` | int |
| 4 | `enable` | `(IBinder token, boolean on)` | int (also used as "blank") |
| 5 | `setDisplayMode` | `(IBinder token, int mode, int interval)` | int |
| 6 | `waitSync` | `(IBinder token)` | int |
| 7 | `dumpBuffer` | `(IBinder token, String path)` | int |
| 8 | `getFixInfo` | `(IBinder token, byte[] out, int len)` | int, fills 80-byte `fb_fix_screeninfo` |
| 9 | `getVarInfo` | `(IBinder token, byte[] out, int len)` | int, fills 176-byte `fb_var_screeninfo` |
| 10 | `getDisplayStatus` | `(IBinder token)` | boolean |
| 11 | `getDisplayMode` | `(IBinder token)` | int (0 = direct, 1 = auto) |
| 12 | `setDebug` | `(IBinder token, boolean)` | void |

Return codes worth knowing (`android.subdisplay.server.SubDisplayService`):

```
0     RET_OK
-1    ERR_ALREADY_ATTACHED
-2    ERR_NOT_ATTACHED
-3    ERR_PARAM
-4    ERR_IO
-5    ERR_REMOTE
-7    ERR_NO_MEMORYFILE
-8    ERR_NO_BITMAP
-100  ERR_JNI_BLANKED       (panel is off; commit/waitSync fail)
-102  ERR_JNI_FILE_OPEN
-103  ERR_JNI_IOCTL
-104  ERR_JNI_MMAP
-105  ERR_JNI_PARAM
```

### Frame buffer protocol

`SubDisplayService.attach()`:

```java
int[] iArr = new int[3];
iAttach = iServer.attach(mToken, iArr);       // 128, 36, 16
mBufferSize = (bpp / 8) * xres * yres;        // 9216
```

`getBitmap(n)` creates `n` `Bitmap.Config.RGB_565` bitmaps, one
`MemoryFile("SubDisplayBuffer", 9216 + 4)`, duplicates its fd and calls
`mapAshmem(fd, 9220)`. Only one ashmem buffer is mapped in the HAL at a time.

`draw(i)`:

```java
mByteBuffer.position(0);
mBitmaps[i].copyPixelsToBuffer(mByteBuffer);  // 9216 bytes, RGB565 LE
mByteBuffer.putInt(-1);                       // 4-byte dirty flag
mMemoryFile.writeBytes(mFrameBufferBytes, 0, 0, 9220);
if (mDisplayMode == 0) commit();              // direct mode
else                   waitSync();            // auto mode
```

`setDisplayMode` is always called with interval `66666` (= 1000/15 ms) by the
framework wrapper.

The native dump confirms the layout (`logs/01-dumpsys-subdisplay.txt`):

```
fblen=9216  ashmlen=9220  dirty = ashmptr + 0x2400
mode=0  interval=0  attach=1  disp_stat=0/1  direct=…  auto=…
```

### Permission findings

`SubDisplayController.BinderService` contains **no** `checkCallingPermission`,
`enforceCallingOrSelfPermission`, `getCallingUid` or package check for any of
the 12 transaction methods. The only permission check in the class is in
`dump()` (the `dumpsys` path), which enforces `android.permission.DUMP`:

```java
protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
    mContext.enforceCallingOrSelfPermission("android.permission.DUMP", TAG);
    ...
}
```

So the whole framebuffer API is reachable from any UID that can find the
binder. SELinux allows `shell` and `untrusted_app` to `find`/`call` it (no
`avc: denied` for `shell` or `u0_a135` in the logs).

## 3. `jp.kyocera.sublcd.ISubLcdManager`

Descriptor: `jp.kyocera.sublcd.ISubLcdManager`
Service name: `sublcd`
Classes are in `framework.jar`; `/system/etc/permissions/jp.kyocera.sublcd.xml`
declares a library `jp.kyocera.sublcd` pointing at
`/system/framework/sublcd.jar`, **but that file does not exist on this build**
(`ls` fails), so `<uses-library android:name="jp.kyocera.sublcd"/>` cannot be
used; the classes are still resolvable from `framework.jar`.

| code | method | signature |
|------|--------|-----------|
| 1 | `enqueueNotificationWithTag` | `(String pkg, String tag, int id, Notification n)` |
| 2 | `cancelNotificationWithTag` | `(String pkg, String tag, int id)` |
| 3 | `cancelAllNotifications` | `(String pkg)` |
| 4 | `wakeUpSublcd` | `()` |

Implementation: `jp.kyocera.server.sublcd.SubLcdManagerService$BinderService`
(`work/jadx/services/sources/jp/kyocera/server/sublcd/SubLcdManagerService.java`).
Again there is **no** caller/permission check; the `pkg` argument is whatever
the caller sends and is used with `createPackageContext(pkg, 0)` when the
layout is inflated.

### Notification extension bundle

Key: `sublcd.EXTENSIONS`, read by
`jp.kyocera.sublcd.SubLcdNotificationExtender.Info`:

| key | type | meaning |
|-----|------|---------|
| `sublcd.category` | int | 0 none, 1 info-sign, 2 interrupt, 3 preview, 4 max |
| `sublcd.layout` | int | layout resource id, inflated with the sender's package context |
| `sublcd.icon` | int | drawable resource id for `@android:id/icon` |
| `sublcd.title` | CharSequence | `@android:id/title` |
| `sublcd.text` | CharSequence | `@android:id/text1` |
| `sublcd.text2` | CharSequence | `@android:id/text2` |
| `sublcd.person` | CharSequence | replaces text when "person" display is enabled |
| `sublcd.duration` | int | ms until the record expires |
| `sublcd.flags` | int | 1 cancel by side key, 2 blink text, 4 blink title, 8 persistent |
| `sublcd.driority` (sic) | int | priority |
| `sublcd.view` | RemoteViews | **not supported** by this build |

`ViewDrawer.init(context, layout, icon, title, text, text2, blinkText, blinkTitle)`
inflates `layout` with the **sender's** package context, then:
* casts `R.id.icon` to `ImageView`;
* casts `R.id.title`, `R.id.text1`, `R.id.text2` to `android.widget.SubLcdTextView`
  and calls `setText()` on them.

Custom `RemoteViews` are rejected (`"SubLcdManager don't support custome view"`
at `InterruptStateBehavior.onPrepareDraw`). A custom *layout resource* is the
supported way to draw app-provided content.

`SubLcdTextView` is not a normal TextView: `SubLcdTextViewDelegate` renders
with `jp.kyocera.android.bitmapfont` and **requires a `ColorDrawable`
background**, otherwise it throws NPE inside system_server (see
`notes/findings.md`).

## 4. How the stock UI drives it

`jp.kyocera.server.sublcd.draw.SubLcdDrawer`
(`work/jadx/services/sources/jp/kyocera/server/sublcd/draw/SubLcdDrawer.java`):

```java
mSubDisplay = (SubDisplayService) context.getSystemService("subdisplay");
mSubDisplay.attach();
mBitmap = mSubDisplay.getBitmap(1)[0];
mCanvas = new Canvas(mBitmap);
...
mSubDisplay.blank(true);                  // display on
...
view.draw(mCanvas);
mSubDisplay.draw(0);                      // direct mode: writes + commit
...
mSubDisplay.blank(false);                 // display off
```

`mSubDisplay` is created once per system_server lifetime (first sub-display
wake after boot) and is **never** re-attached afterwards. This matters for the
restore story: the HAL keeps the last mapped ashmem pointer.

The state machine (`SubLcdStateController`) uses 5 s of state behaviours:
clock (0), interrupt (1), preview (2), plus optional extra states. Interrupt
requires `isFlipClose()` (lid closed). Preview requires
`Config.FEATURE_PREVIEW` — false on this build.

## 5. Shell call examples

Read-only calls work directly:

```
adb shell service call subdisplay 11      -> Result: Parcel(00000000 00000000)
adb shell service call subdisplay 10      -> Result: Parcel(00000000 00000000)
adb shell dumpsys subdisplay              (needs DUMP, shell has it)
adb shell dumpsys subdisplay --dumplog    (dumps the 9216-byte buffer to logcat)
adb shell dumpsys subdisplay --dumpfile /data/misc/subdump.bin
```

`dumpBuffer` can only write where system_server has both DAC and SELinux
permission: `/data/system/...` and `/data/misc/...` work; `/sdcard` and
`/data/local/tmp` return `-102` (ERR_JNI_FILE_OPEN).

A shell-UID Java helper (`tools/shim/SubDisplayShim.java`, run with
`app_process`) performs the full attach/map/commit sequence; see
`logs/04-shim-status.txt` and `logs/06-shim-attach.txt`.

## 6. The Kyocera sub-LCD SDK (how the stock apps use it)

There is no public SDK jar, but there is a coherent vendor API surface. Four
system packages declare the shared library:

`/system/etc/permissions/jp.kyocera.sublcd.xml`:

```xml
<permissions>
    <library name="jp.kyocera.sublcd" file="/system/framework/sublcd.jar"/>
</permissions>
```

`cmd package list libraries` shows it, and `dumpsys package` shows
`usesLibraries: jp.kyocera.sublcd` / `usesLibraryFiles: /system/framework/sublcd.jar`
for `com.android.systemui`, `com.android.deskclock`, `jp.kyocera.fakeIncoming`
and `jp.kyocera.settings.nfp`.

**`/system/framework/sublcd.jar` does not exist on this build.**
`ls` returns "No such file or directory". The apps still work because the
classes live in `/system/framework/framework.jar` (boot classpath), so the
`<uses-library>` entry is effectively vestigial metadata.

### 6.1 Framework classes

| class | role |
|-------|------|
| `jp.kyocera.sublcd.SubLcdManager` | public client: `getInstance(ctx)`, `notify(tag,id,Notification)`, `cancel(tag,id)`, `cancelAll()`, `wakeUp()` |
| `jp.kyocera.sublcd.SubLcdNotificationExtender` | `Notification.Extender` that writes the `sublcd.EXTENSIONS` bundle |
| `android.widget.SubLcdTextView` | bitmap-font text view used by the templates (needs a `ColorDrawable` background) |
| `android.subdisplay.server.SubDisplayService` | raw framebuffer client used inside system_server |

### 6.2 Framework layouts (the real "template API")

Kyocera added public layouts to `framework-res.apk`, so the stock apps can pass
`android.R.layout.k_sublcd_template_*` to `setLayout()`:

```
resource 0x01090085 layout/k_sublcd_clock
resource 0x01090086 layout/k_sublcd_clock_24
resource 0x01090087..0x01090092 layout/k_sublcd_clock_pattern_0{1,2,3}[_24][_info]
resource 0x01090093 layout/k_sublcd_pedometer
resource 0x01090094 layout/k_sublcd_statusinfo
resource 0x01090095 layout/k_sublcd_template_1
resource 0x01090096 layout/k_sublcd_template_2
```

`k_sublcd_template_1` (0x01090095) is the one used by almost every stock
notification. It is a vertical `LinearLayout` with black background:

```
LinearLayout (icon + title row, 16px, marginTop 2px)
  ImageView     @android:id/icon   (0x01020006)
  SubLcdTextView @android:id/title (0x01020016) white on black
SubLcdTextView  @android:id/text1 (0x01020014) white on black, 16px, marginTop 1px
```

`k_sublcd_template_2` (0x01090096) is `@android:id/text1` + `@android:id/text2`
(0x01020015), 16px each, both `SubLcdTextView` with black backgrounds.

These resource ids are **not in the public SDK `android.jar`** (they are vendor
additions), so a third-party app either hardcodes `0x01090095`/`0x01090096`,
uses its own layout with `SubLcdTextView` (what this repo does), or builds the
view programmatically. jadx mislabels these ids as `input_method_navigation_bar`
because it resolves them against a newer AOSP resource table; the device
resource table maps 0x01090095 to `k_sublcd_template_1`.

### 6.3 Path A: normal notification + extras (verified, no permission)

This is the cleanest app-facing path, and it is what the system itself uses to
forward notifications. `jp.kyocera.server.sublcd.NotificationListener` is
registered as a `NotificationListenerService` inside system_server and does:

```java
Notification n = statusBarNotification.getNotification();
if (n.extras.getBundle(SubLcdManager.EXTRA_SUBLCD_EXTENSIONS) != null) {
    mService.scheduleEnqueueNotification(new SubLcdNotificationRecord(
        statusBarNotification.getPackageName(), statusBarNotification.getTag(),
        statusBarNotification.getId(), n), 1);
}
```

and cancels the record in `onNotificationRemoved`. So any app can post a
perfectly normal notification with the extension bundle:

```java
Bundle ext = new Bundle();
ext.putInt("sublcd.category", 2);              // interrupt
ext.putInt("sublcd.layout", R.layout.sub_text); // sender's own layout
ext.putInt("sublcd.duration", 20000);
ext.putInt("sublcd.flags", 1);                 // cancel by side key
ext.putCharSequence("sublcd.title", "KYF42");
ext.putCharSequence("sublcd.text", "via NotificationManager");

Notification n = new Notification.Builder(context, "subtest")
        .setSmallIcon(android.R.drawable.ic_menu_info_details)
        .setContentTitle("SubTest").setContentText("posted notification")
        .build();
n.extras.putBundle("sublcd.EXTENSIONS", ext);
notificationManager.notify("subtest", 4242, n);
```

On the device this produced exactly the expected frame
(`logs/dumplog-sdk-notification.txt` shows "KYF42" + "via NotificationManager
sdk path"), with the log confirming the service side:

```
I KYF42SubTest: posted notification with sublcd extras
W ContextImpl: ... SubLcdManagerService.enqueueNotificationInternal ...
```

No `POST_NOTIFICATIONS` (not enforced on Android 10), no custom permission, no
binder access needed. The system's KDDI ticker checker (`NotificationSubLcd`)
logs a warning about a missing `com.nextfp.android.ticker` extra but the
generic listener still forwards the notification.

### 6.4 Path B: call `SubLcdManager` directly

What DeskClock, SystemUI and FakeIncoming do. They are platform-signed, so
private-API access is unrestricted.

DeskClock timer (`TimerRingService.Pb()`):

```java
SubLcdManager.getInstance(mContext).notify(0,
    new Notification.Builder(mContext, "timer_notification_channel")
        .extend(new SubLcdNotificationExtender(mContext)
            .setCategory(2)
            .setLayout(android.R.layout.k_sublcd_template_1)
            .setPriority(1)
            .setIcon(R.drawable.stat_notify_timer)
            .setTitle(getString(R.string.timer_sublcd_ringer_time))
            .setText(mLabel)
            .setBlinkTitle(true).setBlinkText(true)
            .setCancelBySideKey(true))
        .build());
// later: SubLcdManager.getInstance(mContext).cancel(0);
```

DeskClock alarm (`alarms/t.java`) uses the same call with
`setTitle(DateFormat.format(...))`, `setText(label)`, `setCancelBySideKey(true)`.

SystemUI low battery (`KcLowBatteryWarnings.showLowBatteryWarningSubLcd()`):

```java
SubLcdManager.getInstance(mContext).notify("low battery", 1,
    new Notification.Builder(mContext)
        .extend(new SubLcdNotificationExtender(mContext)
            .setCategory(2).setLayout(android.R.layout.k_sublcd_template_1)
            .setPriority(0).setCancelBySideKey(true).setDuration(5000)
            .setIcon(R.drawable.k_c_sb_ic_charge_inter)
            .setText(getString(R.string.sublcd_please_charge)))
        .build());
```

SystemUI server-mail icon (`NotificationSubLcdCheckForKDDI`):

```java
SubLcdManager.getInstance(mContext).notify(key, 2,
    new Notification.Builder(mContext)
        .extend(new SubLcdNotificationExtender(mContext)
            .setCategory(1)          // CATEGORY_INFOSIGN
            .setInfoSign(131072)))   // INFOSIGN_SERVER_MAIL
        .build());
```

FakeIncoming (factory test app) posts a fake incoming call with category 2,
priority 4, template layout, icon and title.

`jp.kyocera.settings.nfp` declares the library and carries the
`silent_mode_sublcd_notify_*` strings for manner-mode notices; its call site is
obfuscated and jadx could not recover it, but it uses the same extension keys.

### 6.5 Hidden API and signing

Platform-signed apps are exempt from hidden-API restrictions by default. The
non-platform whitelist is `/system/etc/sysconfig/hiddenapi-package-whitelist.xml`
and does **not** include SystemUI or DeskClock (they do not need it). A
third-party app compiled with targetSdk 28 can still use the classes through
the greylist, as our test app did; raw `Parcel` calls (what
`jp.kyocera.sublcd` does internally) need no hidden API at all.

### 6.6 Configuration

`/vendor/etc/kcconfig/kc_sublcd_config.xml` holds the feature matrix:

```
DisplayWidth=128  DisplayHeight=36  DefaultWakeupTime=5000
FeaturePreview=false          (why category 3 crashes: no preview list)
FeatureDisplayAlwaysOn=false  FeatureBackLight=false
FeatureMarquee=true           MarqueeFPS=6
FeatureInfosignPhoneMemo=true FeatureStatusWifi=true ...
InfosignPackageNamePhone=com.android.server.telecom
InfosignPackageNameEmergency=com.android.cellbroadcastreceiver
```

### 6.7 Summary of the API surface

* **Content**: title, text, text1/text2, icon, layout id, priority, duration,
  blink flags, cancel-by-side-key, persistent, person, info-sign bits.
* **Categories**: 0 none, 1 info-sign, 2 interrupt, 3 preview (broken on this
  build), 4 max.
* **Controls**: notify, cancel, cancelAll, wakeUp.
* **Not exposed**: no way to acknowledge/cancel a specific notification from
  another app, no query API, no raw frame API in the public classes (raw
  `subdisplay` is a separate, unguarded service).

So: it is a vendor-internal API with a stable, reusable shape, not a
documented public SDK. Nothing stops a normal app from using either path.

## 7. Evidence index

| file | content |
|------|---------|
| `logs/01-dumpsys-subdisplay.txt` | initial HAL state (attached, 9216/9220) |
| `logs/svc-getDisplayMode.txt`, `logs/svc-getDisplayStatus.txt` | shell binder reads |
| `logs/04-shim-status.txt` | app_process helper reads status |
| `logs/06-shim-attach.txt` | shell attach returns 128x36@16 |
| `logs/08-app-status.txt` | normal app (uid 10135) reads both services |
| `logs/09-before-lid-close.txt` | our frame mapped (ashmptr=0xa2a81000) |
| `logs/10-after-lid-close.txt` | stock remaps its buffer (ashmptr=0x99c76000) |
| `logs/dumplog-*.txt` | framebuffer dumps (stock clock, custom layout, colour bands) |
| `logs/crash-system-server.txt` | both system_server crashes, full stacks |
| `logs/kc_sublcd_config.xml` | vendor feature matrix (`FeaturePreview=false`, 128x36, 5000 ms timeout) |
| `logs/hiddenapi-whitelist.xml` | hidden-API whitelist (platform-signed apps are exempt separately) |
| `logs/dumplog-sdk-notification.txt` | frame produced by the notification-extras SDK path |
| `logs/package-dump.txt` | `dumpsys package` used to find the `uses-library` declarations |
