package org.kyf42.subscreen;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/** Shared state refreshed by the service and read by scenes. */
public final class Env {

    public volatile float ax;
    public volatile float ay;
    public volatile float az = 9.81f;

    public volatile int battery = -1;
    public volatile boolean charging;

    public int hour;
    public int minute;
    public int second;
    public String date = "";
    public boolean night;

    private final Calendar cal = Calendar.getInstance();
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEE dd MMM", Locale.ENGLISH);

    public void tick() {
        cal.setTimeInMillis(System.currentTimeMillis());
        hour = cal.get(Calendar.HOUR_OF_DAY);
        minute = cal.get(Calendar.MINUTE);
        second = cal.get(Calendar.SECOND);
        date = dateFmt.format(cal.getTime()).toUpperCase(Locale.ENGLISH);
        night = hour >= 22 || hour < 6;
    }

    /** Tilt mapped to -1..1 on both axes. */
    public float tiltX() {
        return Math.max(-1f, Math.min(1f, ax / 7f));
    }

    public float tiltY() {
        return Math.max(-1f, Math.min(1f, ay / 7f));
    }
}
