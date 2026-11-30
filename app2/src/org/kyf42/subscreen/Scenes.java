package org.kyf42.subscreen;

import android.graphics.Paint;

import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

/** All scenes. */
public final class Scenes {

    private Scenes() {
    }

    public static Scene create(String id, String text) {
        Scene s;
        String key = id == null ? "clock" : id;
        switch (key) {
            case "stars":
                s = new Stars();
                break;
            case "matrix":
                s = new Matrix();
                break;
            case "fire":
                s = new Fire();
                break;
            case "plasma":
                s = new Plasma();
                break;
            case "ball":
                s = new Ball();
                break;
            case "pet":
                s = new Pet();
                break;
            case "invaders":
                s = new Invaders();
                break;
            case "level":
                s = new Level();
                break;
            case "text":
                s = new Marquee();
                break;
            case "reel":
                s = new Reel();
                break;
            case "clock":
            default:
                s = new Clock();
                break;
        }
        if (text != null) {
            s.setText(text);
        }
        return s;
    }

    // ------------------------------------------------------------------ clock

    static final class Clock extends Scene {
        @Override
        public String id() {
            return "clock";
        }

        @Override
        public int fps() {
            return 2;
        }

        @Override
        public int threshold() {
            return 80;
        }

        @Override
        public void draw(Frame f, Env e, float dt) {
            f.begin();
            String t = String.format(Locale.US, "%02d:%02d", e.hour, e.minute);
            if ((e.second & 1) != 0) {
                t = t.replace(':', ' ');
            }
            f.text(t, 62, 25, 26, Paint.Align.CENTER, true);
            f.text(e.date, 62, 34.5f, 9, Paint.Align.CENTER, false, 255);
            battery(f, e);
        }

        private void battery(Frame f, Env e) {
            int level = e.battery < 0 ? 0 : e.battery;
            int x = 113, y = 2;
            f.box(x, y, x + 12, y + 7, 255);
            f.box(x + 1, y + 1, x + 11, y + 6, 0);
            int w = level * 9 / 100;
            if (w > 0) {
                f.box(x + 1, y + 2, x + 1 + w, y + 5, 255);
            }
            f.box(x + 12, y + 2, x + 14, y + 5, 255);
        }
    }

    // ------------------------------------------------------------------ stars

    static final class Stars extends Scene {
        private final Random rnd = new Random();
        private final float[] sx = new float[90];
        private final float[] sy = new float[90];
        private final float[] sz = new float[90];

        @Override
        public String id() {
            return "stars";
        }

        private void spawn(int i, boolean far) {
            sx[i] = rnd.nextFloat() * 2f - 1f;
            sy[i] = rnd.nextFloat() * 2f - 1f;
            sz[i] = far ? 0.85f + rnd.nextFloat() * 0.35f : 0.35f + rnd.nextFloat() * 0.6f;
        }

        @Override
        public void reset(Env env) {
            for (int i = 0; i < sx.length; i++) {
                spawn(i, false);
            }
        }

        @Override
        public void draw(Frame f, Env e, float dt) {
            f.begin();
            for (int i = 0; i < sx.length; i++) {
                sz[i] -= dt * 0.38f;
                if (sz[i] <= 0.06f) {
                    spawn(i, true);
                }
                float z = sz[i];
                int x = 64 + (int) (sx[i] / z * 60f);
                int y = 18 + (int) (sy[i] / z * 18f);
                if (x < 0 || x >= Frame.W || y < 0 || y >= Frame.H) {
                    continue;
                }
                if (z < 0.75f) {
                    f.set(x, y);
                }
                if (z < 0.3f) {
                    f.set(x + 1, y);
                    f.set(x, y + 1);
                }
                if (z < 0.15f) {
                    f.set(x - 1, y);
                    f.set(x, y - 1);
                }
            }
        }
    }

    // ----------------------------------------------------------------- matrix

    static final class Matrix extends Scene {
        private static final int COLS = 22;
        private static final String GLYPHS =
                "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ@#$%&*+-<>/\\|";
        private final Random rnd = new Random();
        private final float[] y = new float[COLS];
        private final float[] spd = new float[COLS];

        @Override
        public String id() {
            return "matrix";
        }

        @Override
        public int fps() {
            return 12;
        }

        @Override
        public void reset(Env env) {
            for (int i = 0; i < COLS; i++) {
                y[i] = rnd.nextFloat() * 40f - 20f;
                spd[i] = 18f + rnd.nextFloat() * 40f;
            }
        }

        @Override
        public void draw(Frame f, Env e, float dt) {
            f.begin();
            for (int c = 0; c < COLS; c++) {
                y[c] += spd[c] * dt;
                float x = 3 + c * 5.7f;
                for (int k = 0; k < 7; k++) {
                    int gy = (int) (y[c] - k * 8);
                    if (gy < -8 || gy > Frame.H + 8) {
                        continue;
                    }
                    int idx = Math.floorMod(c * 17 + (gy + 1000) / 8, GLYPHS.length());
                    char ch = GLYPHS.charAt(idx);
                    int gray = k == 0 ? 255 : Math.max(0, 235 - k * 34);
                    f.text(String.valueOf(ch), x, gy, 9, Paint.Align.CENTER, false, gray);
                }
                if (y[c] - 7 * 8 > Frame.H) {
                    y[c] = -rnd.nextInt(24);
                    spd[c] = 18f + rnd.nextFloat() * 40f;
                }
            }
        }
    }

    // ------------------------------------------------------------------- fire

    static final class Fire extends Scene {
        private final byte[] heat = new byte[Frame.W * Frame.H];
        private final Random rnd = new Random();

        @Override
        public String id() {
            return "fire";
        }

        @Override
        public boolean dither() {
            return true;
        }

        @Override
        public void reset(Env env) {
            Arrays.fill(heat, (byte) 0);
        }

        @Override
        public void draw(Frame f, Env e, float dt) {
            f.begin();
            int W = Frame.W, H = Frame.H;
            for (int x = 0; x < W; x++) {
                int v = heat[(H - 1) * W + x] & 0xFF;
                v = Math.max(0, v - rnd.nextInt(7));
                if (rnd.nextInt(3) == 0) {
                    v = 150 + rnd.nextInt(106);
                }
                heat[(H - 1) * W + x] = (byte) v;
            }
            for (int y = 0; y < H - 1; y++) {
                for (int x = 0; x < W; x++) {
                    int xl = x == 0 ? 0 : x - 1;
                    int xr = x == W - 1 ? W - 1 : x + 1;
                    int sum = (heat[(y + 1) * W + xl] & 0xFF)
                            + (heat[(y + 1) * W + x] & 0xFF)
                            + (heat[(y + 1) * W + xr] & 0xFF);
                    if (y + 2 < H) {
                        sum += heat[(y + 2) * W + x] & 0xFF;
                    }
                    int v = sum / 4 - (1 + rnd.nextInt(4));
                    heat[y * W + x] = (byte) Math.max(0, v);
                }
            }
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    int v = heat[y * W + x] & 0xFF;
                    if (v > 0) {
                        f.plot(x, y, Math.min(255, v * 2));
                    }
                }
            }
        }
    }

    // ----------------------------------------------------------------- plasma

    static final class Plasma extends Scene {
        private float t;

        @Override
        public String id() {
            return "plasma";
        }

        @Override
        public int fps() {
            return 12;
        }

        @Override
        public boolean dither() {
            return true;
        }

        @Override
        public void draw(Frame f, Env e, float dt) {
            t += dt;
            f.begin();
            for (int y = 0; y < Frame.H; y++) {
                for (int x = 0; x < Frame.W; x++) {
                    double v = Math.sin(x * 0.16 + t * 2.0)
                            + Math.sin(y * 0.30 - t * 1.6)
                            + Math.sin((x + y) * 0.10 + t * 1.2)
                            + Math.sin(Math.hypot(x - 64, y - 18) * 0.20 - t * 2.4);
                    int g = (int) (128 + v * 30);
                    if (g > 255) {
                        g = 255;
                    }
                    if (g < 0) {
                        g = 0;
                    }
                    f.plot(x, y, g);
                }
            }
        }
    }

    // ------------------------------------------------------------------- ball

    static final class Ball extends Scene {
        private float x = 64, y = 18, vx = 30, vy = -20;
        private final float[] trail = new float[24];
        private int trailIdx;

        @Override
        public String id() {
            return "ball";
        }

        @Override
        public int fps() {
            return 20;
        }

        @Override
        public void reset(Env env) {
            x = 64;
            y = 18;
            vx = (float) (Math.random() * 70 - 35);
            vy = -20;
            Arrays.fill(trail, 0);
            trailIdx = 0;
        }

        @Override
        public void draw(Frame f, Env e, float dt) {
            f.begin();
            float ax = e.ax, ay = e.ay;
            vx += ax * 16f * dt;
            vy += ay * 16f * dt;
            vx *= 0.995f;
            vy *= 0.995f;
            float sp = (float) Math.hypot(vx, vy);
            if (sp > 130f) {
                vx = vx / sp * 130f;
                vy = vy / sp * 130f;
            }
            x += vx * dt;
            y += vy * dt;
            float r = 2.5f;
            if (x < r) {
                x = r;
                vx = -vx * 0.75f;
            }
            if (x > Frame.W - 1 - r) {
                x = Frame.W - 1 - r;
                vx = -vx * 0.75f;
            }
            if (y < r) {
                y = r;
                vy = -vy * 0.75f;
            }
            if (y > Frame.H - 1 - r) {
                y = Frame.H - 1 - r;
                vy = -vy * 0.75f;
            }

            trail[trailIdx * 2] = x;
            trail[trailIdx * 2 + 1] = y;
            trailIdx = (trailIdx + 1) % 12;
            for (int i = 0; i < 12; i++) {
                if (trail[i * 2] > 0.5f) {
                    f.set((int) trail[i * 2], (int) trail[i * 2 + 1]);
                }
            }

            for (int dy = -2; dy <= 2; dy++) {
                for (int dx = -2; dx <= 2; dx++) {
                    if (dx * dx + dy * dy <= 5) {
                        f.set((int) x + dx, (int) y + dy);
                    }
                }
            }
            f.set(0, 0);
            f.set(Frame.W - 1, 0);
            f.set(0, Frame.H - 1);
            f.set(Frame.W - 1, Frame.H - 1);
        }
    }

    // -------------------------------------------------------------------- pet

    static final class Pet extends Scene {
        private long nextBlink;
        private long blinkUntil;

        @Override
        public String id() {
            return "pet";
        }

        @Override
        public int fps() {
            return 10;
        }

        @Override
        public void draw(Frame f, Env e, float dt) {
            f.begin();
            long now = System.currentTimeMillis();
            if (now > nextBlink) {
                nextBlink = now + 2200 + (long) (Math.random() * 3500);
                blinkUntil = now + 140;
            }
            boolean blink = now < blinkUntil;
            boolean sleep = e.night;

            f.disc(48, 9, 5, 255);
            f.disc(80, 9, 5, 255);
            f.disc(64, 20, 14, 255);

            int eyeY = 17;
            if (sleep || blink) {
                f.box(52, eyeY + 1, 60, eyeY + 3, 0);
                f.box(68, eyeY + 1, 76, eyeY + 3, 0);
            } else {
                f.box(53, eyeY, 59, eyeY + 5, 0);
                f.box(69, eyeY, 75, eyeY + 5, 0);
                int px = (int) (e.tiltX() * 1.5f);
                int py = (int) (e.tiltY() * 1.0f);
                f.box(55 + px, eyeY + 2 + py, 57 + px, eyeY + 4 + py, 255);
                f.box(71 + px, eyeY + 2 + py, 73 + px, eyeY + 4 + py, 255);
            }

            if (sleep) {
                f.text("z", 84, 12, 8, Paint.Align.CENTER, false, 220);
                f.text("Z", 90, 6, 7, Paint.Align.CENTER, false, 180);
            } else if (e.battery >= 0 && e.battery < 20 && !e.charging) {
                f.line(58, 30, 64, 27);
                f.line(64, 27, 70, 30);
            } else {
                f.line(58, 28, 64, 31);
                f.line(64, 31, 70, 28);
            }

            if (e.charging) {
                f.line(11, 7, 7, 16);
                f.line(7, 16, 11, 16);
                f.line(11, 16, 7, 25);
            }
        }
    }

    // --------------------------------------------------------------- invaders

    static final class Invaders extends Scene {
        private static final String[] INV = {
                ".###.",
                "#####",
                "##.##",
                "#####",
                ".#.#.",
                "#.#.#",
                "#...#",
        };
        private static final String[] SHIP = {
                "...#...",
                "..###..",
                ".#####.",
                "#.###.#",
        };
        private static final String[] BOOM = {
                "#.#",
                ".#.",
                "#.#",
        };

        private boolean[] alive;
        private float gx, gy, dx;
        private float stepTimer;
        private float px, pvx;
        private final float[] bx = new float[4];
        private final float[] by = new float[4];
        private final boolean[] bAlive = new boolean[4];
        private float fireTimer;
        private final float[] ex = new float[8];
        private final float[] ey = new float[8];
        private final float[] et = new float[8];
        private int eIdx;
        private int score;
        private float overTimer;

        @Override
        public String id() {
            return "invaders";
        }

        @Override
        public void reset(Env env) {
            alive = new boolean[7 * 3];
            Arrays.fill(alive, true);
            gx = 8;
            gy = 4;
            dx = 2.5f;
            stepTimer = 0;
            px = 60;
            pvx = 0;
            Arrays.fill(bAlive, false);
            Arrays.fill(et, -99);
            fireTimer = 0.4f;
            score = 0;
            eIdx = 0;
            overTimer = 0;
        }

        private void sprite(Frame f, String[] s, int x, int y) {
            for (int r = 0; r < s.length; r++) {
                for (int c = 0; c < s[r].length(); c++) {
                    if (s[r].charAt(c) == '#') {
                        f.set(x + c, y + r);
                    }
                }
            }
        }

        private boolean anyAlive() {
            for (boolean b : alive) {
                if (b) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public void draw(Frame f, Env e, float dt) {
            if (alive == null) {
                reset(e);
            }
            f.begin();
            int cols = 7, rows = 3;

            if (!anyAlive()) {
                score += 50;
                reset(e);
            }

            // march
            stepTimer += dt;
            if (stepTimer > 0.42f && overTimer <= 0) {
                stepTimer = 0;
                boolean edge = false;
                for (int r = 0; r < rows; r++) {
                    for (int c = 0; c < cols; c++) {
                        if (!alive[r * cols + c]) {
                            continue;
                        }
                        float x = gx + c * 14;
                        if (x + dx < 2 || x + 4 + dx > Frame.W - 3) {
                            edge = true;
                        }
                    }
                }
                if (edge) {
                    gy += 4;
                    dx = -dx;
                } else {
                    gx += dx;
                }
                for (int r = 0; r < rows; r++) {
                    for (int c = 0; c < cols; c++) {
                        if (alive[r * cols + c] && gy + r * 8 + 7 >= 29) {
                            overTimer = 2.5f;
                        }
                    }
                }
            }

            // player
            float target = e.tiltX() * 85f;
            pvx += (target - pvx) * Math.min(1f, dt * 8f);
            px += pvx * dt;
            if (px < 4) {
                px = 4;
                pvx = 0;
            }
            if (px > Frame.W - 5) {
                px = Frame.W - 5;
                pvx = 0;
            }

            // fire
            fireTimer -= dt;
            if (fireTimer <= 0 && overTimer <= 0) {
                fireTimer = 0.36f;
                for (int i = 0; i < bx.length; i++) {
                    if (!bAlive[i]) {
                        bAlive[i] = true;
                        bx[i] = px;
                        by[i] = 30;
                        break;
                    }
                }
            }

            // bullets
            for (int i = 0; i < bx.length; i++) {
                if (!bAlive[i]) {
                    continue;
                }
                by[i] -= 85 * dt;
                if (by[i] < 0) {
                    bAlive[i] = false;
                    continue;
                }
                f.set((int) bx[i], (int) by[i]);
                f.set((int) bx[i], (int) by[i] + 1);

                for (int r = 0; r < rows && bAlive[i]; r++) {
                    for (int c = 0; c < cols; c++) {
                        if (!alive[r * cols + c]) {
                            continue;
                        }
                        float ix = gx + c * 14;
                        float iy = gy + r * 8;
                        if (bx[i] >= ix - 1 && bx[i] <= ix + 5
                                && by[i] >= iy && by[i] <= iy + 7) {
                            alive[r * cols + c] = false;
                            bAlive[i] = false;
                            score += 10;
                            ex[eIdx] = ix + 2;
                            ey[eIdx] = iy + 3;
                            et[eIdx] = 0.28f;
                            eIdx = (eIdx + 1) % ex.length;
                            break;
                        }
                    }
                }
            }

            // invaders
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    if (alive[r * cols + c]) {
                        sprite(f, INV, (int) (gx + c * 14), (int) (gy + r * 8));
                    }
                }
            }

            // explosions
            for (int i = 0; i < ex.length; i++) {
                if (et[i] > 0) {
                    et[i] -= dt;
                    sprite(f, BOOM, (int) ex[i] - 1, (int) ey[i] - 1);
                }
            }

            // ship
            sprite(f, SHIP, (int) px - 3, 31);
            f.set((int) px, 35);

            f.text("S" + score, 126, 8, 8, Paint.Align.RIGHT, true, 255);

            if (overTimer > 0) {
                overTimer -= dt;
                f.text("GAME OVER", 64, 20, 12, Paint.Align.CENTER, true);
                if (overTimer <= 0) {
                    reset(e);
                }
            }
        }
    }

    // ---------------------------------------------------------------- marquee

    static final class Marquee extends Scene {
        private String text = "KYF42 SUB-SCREEN";
        private float x = Frame.W;

        @Override
        public String id() {
            return "text";
        }

        @Override
        public void reset(Env env) {
            x = Frame.W;
        }

        @Override
        public void setText(String t) {
            if (t != null && t.length() > 0) {
                text = t;
                x = Frame.W;
            }
        }

        @Override
        public void draw(Frame f, Env e, float dt) {
            f.begin();
            float w = text.length() * 7.9f;
            f.text(text, x, 25, 13, Paint.Align.LEFT, true);
            x -= 35f * dt;
            if (x + w < 0) {
                x = Frame.W;
            }
            for (int i = 0; i < Frame.W; i += 4) {
                f.set(i, 34);
            }
        }
    }

    // ------------------------------------------------------------------ level

    static final class Level extends Scene {
        @Override
        public String id() {
            return "level";
        }

        @Override
        public int fps() {
            return 15;
        }

        @Override
        public void draw(Frame f, Env e, float dt) {
            f.begin();
            int cx = 64, cy = 18;

            // ring
            for (int a = 0; a < 360; a += 2) {
                double r = Math.toRadians(a);
                int x = cx + (int) Math.round(Math.cos(r) * 15);
                int y = cy + (int) Math.round(Math.sin(r) * 15 * 0.9);
                f.set(x, y);
            }
            // crosshair
            f.line(cx, 2, cx, 12);
            f.line(cx, 24, cx, 34);
            f.line(46, cy, 56, cy);
            f.line(72, cy, 82, cy);

            float tx = e.tiltX();
            float ty = e.tiltY();
            boolean level = Math.abs(tx) < 0.05f && Math.abs(ty) < 0.05f;
            if (level) {
                // steady dot + brackets
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        f.set(cx + dx, cy + dy);
                    }
                }
                f.text("LEVEL", cx, 34, 9, Paint.Align.CENTER, true);
            } else {
                int bx = cx + (int) (tx * 10f);
                int by = cy + (int) (ty * 8f);
                bx = Math.max(cx - 10, Math.min(cx + 10, bx));
                by = Math.max(cy - 8, Math.min(cy + 8, by));
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        f.set(bx + dx, by + dy);
                    }
                }
            }
            // degrees on the right, small
            int deg = (int) Math.round(Math.toDegrees(Math.atan2(ty, tx)));
            f.text(deg + "\u00b0", 122, 34, 8, Paint.Align.RIGHT, false, 200);
        }
    }

    // ------------------------------------------------------------------- reel

    static final class Reel extends Scene {
        private static final String[] IDS = {
                "clock", "stars", "matrix", "fire", "pet", "invaders", "plasma", "level"};
        private Scene cur;
        private int idx = -1;
        private float timer = 999;
        private float wipe;

        @Override
        public String id() {
            return "reel";
        }

        @Override
        public void reset(Env env) {
            idx = -1;
            timer = 999;
            cur = null;
        }

        @Override
        public void draw(Frame f, Env e, float dt) {
            timer += dt;
            if (cur == null || timer > 9f) {
                timer = 0;
                idx = (idx + 1) % IDS.length;
                cur = Scenes.create(IDS[idx], null);
                cur.reset(e);
                wipe = 0.35f;
            }
            cur.draw(f, e, dt);
            if (wipe > 0) {
                wipe -= dt * 3f;
                int w = (int) (Frame.W * Math.max(0, wipe));
                for (int x = 0; x < w; x++) {
                    for (int y = 0; y < Frame.H; y++) {
                        f.set(x, y);
                    }
                }
            }
        }
    }
}
