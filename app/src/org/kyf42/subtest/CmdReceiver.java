package org.kyf42.subtest;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.FileDescriptor;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * adb-triggered test commands.
 *
 *   am broadcast -a org.kyf42.subtest.CMD -n org.kyf42.subtest/.CmdReceiver \
 *       --es cmd status|notify|colors|channels|text|cancel|blank|draw|drawtext \
 *       [--ei cat 2] [--ei dur 8000] [--es t1 "..."] [--es t2 "..."] [--es title "..."]
 */
public class CmdReceiver extends BroadcastReceiver {

    public static final String TAG = SubBinder.TAG;
    public static final String ACTION = "org.kyf42.subtest.CMD";
    public static final int REQ_ID = 4242;

    @Override
    public void onReceive(final Context context, Intent intent) {
        if (!ACTION.equals(intent.getAction())) {
            return;
        }
        final Intent in = intent;
        final PendingResult pr = goAsync();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    handle(context, in);
                } catch (Throwable t) {
                    Log.e(TAG, "cmd failed", t);
                } finally {
                    pr.finish();
                }
            }
        }, "subtest").start();
    }

    public static void handle(Context context, Intent intent) throws Exception {
        final String cmd = intent.getStringExtra("cmd");
        final int cat = intent.getIntExtra("cat", 2);
        final int dur = intent.getIntExtra("dur", 8000);
        Log.i(TAG, "cmd=" + cmd);

        if ("status".equals(cmd)) {
            IBinder sd = SubBinder.service(SubBinder.SUBDISPLAY_SERVICE);
            Log.i(TAG, "subdisplay binder=" + sd);
            if (sd != null) {
                SubBinder.SubDisplay d = new SubBinder.SubDisplay(sd);
                Log.i(TAG, "displayMode=" + d.getDisplayMode()
                        + " displayStatus=" + d.getDisplayStatus());
            }
            IBinder sl = SubBinder.service(SubBinder.SUBLCD_SERVICE);
            Log.i(TAG, "sublcd binder=" + sl);
            return;
        }

        if ("cancel".equals(cmd)) {
            IBinder sl = SubBinder.service(SubBinder.SUBLCD_SERVICE);
            if (sl == null) {
                Log.e(TAG, "sublcd service not found");
                return;
            }
            new SubBinder.SubLcd(sl).cancelAll(context.getPackageName());
            Log.i(TAG, "cancelAll sent");
            return;
        }

        if ("notify".equals(cmd) || "colors".equals(cmd)
                || "channels".equals(cmd) || "text".equals(cmd)) {
            IBinder sl = SubBinder.service(SubBinder.SUBLCD_SERVICE);
            Log.i(TAG, "sublcd binder=" + sl);
            if (sl == null) {
                Log.e(TAG, "sublcd service not found");
                return;
            }
            int layout = R.layout.sub_display;
            if ("colors".equals(cmd)) {
                layout = R.layout.sub_colors;
            } else if ("channels".equals(cmd)) {
                layout = R.layout.sub_channels;
            } else if ("text".equals(cmd)) {
                layout = R.layout.sub_text;
            }
            String title = intent.getStringExtra("title");
            String t1 = intent.getStringExtra("t1");
            String t2 = intent.getStringExtra("t2");
            Notification n = buildNotification(cat, dur, layout, title, t1, t2);
            new SubBinder.SubLcd(sl)
                    .enqueueNotification(context.getPackageName(), "subtest", REQ_ID, n);
            Log.i(TAG, "enqueueNotification sent layout=0x" + Integer.toHexString(layout));
            return;
        }

        if ("post".equals(cmd) || "postcancel".equals(cmd)) {
            NotificationManager nm = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            if ("postcancel".equals(cmd)) {
                nm.cancel("subtest", REQ_ID);
                Log.i(TAG, "notification cancelled");
                return;
            }
            if (nm.getNotificationChannel("subtest") == null) {
                nm.createNotificationChannel(new NotificationChannel(
                        "subtest", "SubTest", NotificationManager.IMPORTANCE_LOW));
            }
            Bundle ext = new Bundle();
            ext.putInt("sublcd.category", 2);
            ext.putInt("sublcd.layout", R.layout.sub_text);
            ext.putInt("sublcd.duration", 20000);
            ext.putInt("sublcd.flags", 1);
            ext.putCharSequence("sublcd.title", "KYF42");
            ext.putCharSequence("sublcd.text", "via NotificationManager");
            ext.putCharSequence("sublcd.text2", "sdk path");

            Notification n = new Notification.Builder(context, "subtest")
                    .setSmallIcon(android.R.drawable.ic_menu_info_details)
                    .setContentTitle("SubTest")
                    .setContentText("posted notification")
                    .build();
            n.extras.putBundle("sublcd.EXTENSIONS", ext);
            nm.notify("subtest", REQ_ID, n);
            Log.i(TAG, "posted notification with sublcd extras");
            return;
        }

        if ("blank".equals(cmd)) {
            IBinder sd = SubBinder.service(SubBinder.SUBDISPLAY_SERVICE);
            Log.i(TAG, "subdisplay binder=" + sd);
            if (sd != null) {
                SubBinder.SubDisplay d = new SubBinder.SubDisplay(sd);
                Log.i(TAG, "enable=" + d.enable(cat != 0)
                        + " statusNow=" + d.getDisplayStatus());
            }
            return;
        }

        if ("draw".equals(cmd) || "drawtext".equals(cmd)) {
            IBinder sd = SubBinder.service(SubBinder.SUBDISPLAY_SERVICE);
            Log.i(TAG, "subdisplay binder=" + sd);
            if (sd == null) {
                Log.e(TAG, "subdisplay service not found");
                return;
            }
            SubBinder.SubDisplay d = new SubBinder.SubDisplay(sd);
            int[] info = d.attach();
            Log.i(TAG, "attach ret=" + info[0] + " " + info[1] + "x" + info[2] + "@" + info[3]);
            if (info[0] != 0) {
                return;
            }
            int frameLen = (info[3] / 8) * info[1] * info[2];
            int ashmemLen = frameLen + 4;
            Memory mem = new Memory("SubDisplayBuffer", ashmemLen);
            int mapRet = d.mapAshmem(mem.pfd, ashmemLen);
            Log.i(TAG, "mapAshmem ret=" + mapRet);
            if (mapRet != 0) {
                mem.close();
                return;
            }
            byte[] frame = "drawtext".equals(cmd)
                    ? Frames.text(info[1], info[2])
                    : Frames.bars(info[1], info[2]);
            byte[] buf = new byte[ashmemLen];
            System.arraycopy(frame, 0, buf, 0, frameLen);
            buf[frameLen] = (byte) 0xFF;
            buf[frameLen + 1] = (byte) 0xFF;
            buf[frameLen + 2] = (byte) 0xFF;
            buf[frameLen + 3] = (byte) 0xFF;
            mem.write(buf);
            if (d.getDisplayMode() == 1) {
                d.setDisplayMode(0, 66666);
            }
            int ret = d.commit();
            Log.i(TAG, "commit ret=" + ret);
            mem.close();
            return;
        }

        Log.w(TAG, "unknown cmd " + cmd);
    }

    public static Notification buildNotification(int cat, int dur, int layout,
                                                String title, String t1, String t2) {
        Bundle ext = new Bundle();
        ext.putInt("sublcd.category", cat);          // 2=interrupt, 3=preview (NOT supported)
        ext.putInt("sublcd.layout", layout);
        ext.putInt("sublcd.duration", dur);          // ms, then stock clock returns
        ext.putInt("sublcd.flags", 1);               // cancel by side key
        if (title != null) {
            ext.putCharSequence("sublcd.title", title);
        }
        if (t1 != null) {
            ext.putCharSequence("sublcd.text", t1);
        }
        if (t2 != null) {
            ext.putCharSequence("sublcd.text2", t2);
        }

        Notification n = new Notification();
        n.extras = new Bundle();
        n.extras.putBundle("sublcd.EXTENSIONS", ext);
        n.when = System.currentTimeMillis();
        return n;
    }

    /** android.os.MemoryFile via reflection (hidden API). */
    static final class Memory {
        final Object file;
        final ParcelFileDescriptor pfd;
        private final Method writeBytes;

        Memory(String name, int size) throws Exception {
            Class<?> mf = Class.forName("android.os.MemoryFile");
            Constructor<?> ctor = mf.getConstructor(String.class, int.class);
            file = ctor.newInstance(name, size);
            FileDescriptor fd = (FileDescriptor) mf.getMethod("getFileDescriptor").invoke(file);
            pfd = ParcelFileDescriptor.dup(fd);
            writeBytes = mf.getMethod("writeBytes", byte[].class, int.class, int.class, int.class);
        }

        void write(byte[] buf) throws Exception {
            writeBytes.invoke(file, buf, 0, 0, buf.length);
        }

        void close() {
            try {
                pfd.close();
            } catch (Exception ignored) {
            }
            try {
                file.getClass().getMethod("close").invoke(file);
            } catch (Exception ignored) {
            }
        }
    }
}
