package org.kyf42.subscreen;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.BatteryManager;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

/** Foreground service that owns the outer display and renders scenes or video. */
public class ScreenService extends Service implements SensorEventListener {

    public static final String TAG = "SubScreen";
    public static final String ACTION_START = "org.kyf42.subscreen.START";
    public static final String ACTION_VIDEO = "org.kyf42.subscreen.VIDEO";
    public static final String ACTION_STOP_VIDEO = "org.kyf42.subscreen.STOP_VIDEO";
    public static final String ACTION_RECLAIM = "org.kyf42.subscreen.RECLAIM";
    public static final String ACTION_STOP = "org.kyf42.subscreen.STOP";
    public static final String EXTRA_SCENE = "scene";
    public static final String EXTRA_TEXT = "text";
    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_FPS = "fps";

    private static final String CHANNEL = "subscreen";

    public static volatile boolean running;
    public static volatile String currentScene = "";
    public static volatile float measuredFps;
    public static volatile int framesSent;
    public static volatile String lastError = "";

    private final Env env = new Env();
    private SensorManager sensors;
    private PowerManager.WakeLock wake;
    private Thread thread;
    private volatile boolean stop;
    private volatile String pendingScene = "clock";
    private volatile String pendingText;
    private volatile boolean sceneChanged = true;

    private volatile String videoSource;
    private volatile boolean videoIsUri;
    private volatile int videoFps = 30;
    private volatile boolean videoStop;
    private volatile boolean reclaimRequested;
    private VideoEngine video;

    private BroadcastReceiver batteryRx;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL, "SubScreen", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }

        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor accel = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (accel != null) {
            sensors.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME);
        }

        batteryRx = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (level >= 0 && scale > 0) {
                    env.battery = level * 100 / scale;
                }
                int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                env.charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL;
            }
        };
        registerReceiver(batteryRx, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_RECLAIM.equals(action)) {
            startForeground(1, buildNotification());
            if (!running) {
                startLoop();
            }
            reclaimRequested = true;
            return START_STICKY;
        }

        if (ACTION_VIDEO.equals(action)) {
            String uri = intent.getStringExtra(EXTRA_URI);
            String path = intent.getStringExtra(EXTRA_PATH);
            videoFps = intent.getIntExtra(EXTRA_FPS, 30);
            videoStop = true;
            if (uri != null) {
                videoSource = uri;
                videoIsUri = true;
            } else if (path != null) {
                videoSource = path;
                videoIsUri = false;
            }
            startForeground(1, buildNotification());
            if (!running) {
                startLoop();
            }
            return START_STICKY;
        }

        if (ACTION_STOP_VIDEO.equals(action)) {
            videoStop = true;
            videoSource = null;
            pendingScene = "clock";
            sceneChanged = true;
            startForeground(1, buildNotification());
            if (!running) {
                startLoop();
            }
            return START_STICKY;
        }

        String scene = intent != null ? intent.getStringExtra(EXTRA_SCENE) : null;
        String text = intent != null ? intent.getStringExtra(EXTRA_TEXT) : null;
        videoStop = true;
        videoSource = null;
        if (scene != null && scene.length() > 0) {
            pendingScene = scene;
            pendingText = text;
            sceneChanged = true;
        }
        startForeground(1, buildNotification());
        if (!running) {
            startLoop();
        }
        return START_STICKY;
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, 0);
        String text = videoSource != null ? "Video playback" : "Outer display active";
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("SubScreen")
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(pi)
                .build();
    }

    private void startLoop() {
        running = true;
        stop = false;
        lastError = "";
        framesSent = 0;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SubScreen:display");
        wake.setReferenceCounted(false);
        wake.acquire();
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "subscreen-loop");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    private void loop() {
        SubScreen display = new SubScreen();
        int[] dims = new int[3];
        try {
            int ret = display.open(dims);
            Log.i(TAG, "open ret=" + ret + " " + dims[0] + "x" + dims[1] + "@" + dims[2]);
            if (ret != 0) {
                lastError = "open failed: " + ret;
                running = false;
                display.close();
                stopSelf();
                return;
            }
            display.setOn(true);
        } catch (Throwable t) {
            lastError = "open: " + t;
            Log.e(TAG, "open", t);
            running = false;
            stopSelf();
            return;
        }

        Frame frame = new Frame();
        Scene scene = null;
        long last = System.nanoTime();
        long count = 0;
        long statStart = last;
        int bad = 0;

        while (!stop) {
            long frameStart = System.nanoTime();
            float dt = Math.min(0.2f, (frameStart - last) / 1e9f);
            last = frameStart;
            env.tick();

            if (reclaimRequested) {
                reclaimRequested = false;
                try {
                    Log.i(TAG, "reclaim ret=" + display.reclaim());
                } catch (Throwable t) {
                    Log.e(TAG, "reclaim", t);
                }
            }

            if (videoStop) {
                videoStop = false;
                if (video != null) {
                    video.close();
                    video = null;
                }
            }

            if (videoSource != null) {
                if (video == null) {
                    video = new VideoEngine(getApplicationContext(), videoSource,
                            videoIsUri, videoFps, 96);
                    if (!video.start()) {
                        lastError = "video open failed";
                        video = null;
                        videoSource = null;
                        pendingScene = "clock";
                        sceneChanged = true;
                    } else {
                        currentScene = "video@" + videoFps;
                    }
                }
                if (video != null) {
                    int r = video.step(frame);
                    if (r < 0) {
                        Log.i(TAG, "video end frames=" + video.frames());
                        video.close();
                        video = null;
                        videoSource = null;
                        pendingScene = "clock";
                        sceneChanged = true;
                    } else if (r > 0) {
                        try {
                            int s = display.send(frame.encodeBits());
                            if (s != 0) {
                                bad++;
                                lastError = "commit " + s;
                            } else if (lastError.startsWith("commit")) {
                                lastError = "";
                            }
                            framesSent++;
                            count++;
                        } catch (Throwable t) {
                            lastError = "frame: " + t;
                            Log.e(TAG, "frame", t);
                        }
                    }
                    long now = System.nanoTime();
                    if (now - statStart >= 2000000000L) {
                        measuredFps = count * 1000000000f / (now - statStart);
                        count = 0;
                        statStart = now;
                    }
                    continue;   // video step does its own pacing
                }
            }

            if (sceneChanged) {
                scene = Scenes.create(pendingScene, pendingText);
                scene.reset(env);
                currentScene = pendingScene;
                pendingText = null;
                sceneChanged = false;
                Log.i(TAG, "scene=" + currentScene);
            }

            try {
                scene.draw(frame, env, dt);
                int r = display.send(frame.encode(scene.threshold(), scene.dither()));
                if (r != 0) {
                    bad++;
                    lastError = "commit " + r;
                } else if (lastError.startsWith("commit")) {
                    lastError = "";
                }
                framesSent++;
            } catch (Throwable t) {
                lastError = "frame: " + t;
                Log.e(TAG, "frame", t);
            }

            count++;
            long now = System.nanoTime();
            if (now - statStart >= 2000000000L) {
                measuredFps = count * 1000000000f / (now - statStart);
                count = 0;
                statStart = now;
            }

            long target = 1000000000L / Math.max(1, scene.fps());
            long sleep = target - (System.nanoTime() - frameStart);
            if (sleep > 0) {
                try {
                    Thread.sleep(sleep / 1000000L, (int) (sleep % 1000000L));
                } catch (InterruptedException ignored) {
                }
            }
        }

        if (video != null) {
            video.close();
            video = null;
        }
        Log.i(TAG, "loop end frames=" + framesSent + " bad=" + bad);
        display.close();
        running = false;
    }

    @Override
    public void onDestroy() {
        stop = true;
        if (thread != null) {
            try {
                thread.join(1500);
            } catch (InterruptedException ignored) {
            }
        }
        if (sensors != null) {
            sensors.unregisterListener(this);
        }
        if (batteryRx != null) {
            try {
                unregisterReceiver(batteryRx);
            } catch (Exception ignored) {
            }
        }
        if (wake != null && wake.isHeld()) {
            wake.release();
        }
        running = false;
        super.onDestroy();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        env.ax = event.values[0];
        env.ay = event.values[1];
        env.az = event.values[2];
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
