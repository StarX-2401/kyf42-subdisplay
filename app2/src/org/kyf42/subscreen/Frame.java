package org.kyf42.subscreen;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

import java.util.Arrays;

/** 128x36 monochrome drawing surface plus RGB565 encoder for the panel. */
public final class Frame {

    public static final int W = 128;
    public static final int H = 36;

    private static final Typeface MONO = Typeface.create("monospace", Typeface.NORMAL);
    private static final Typeface MONO_BOLD = Typeface.create("monospace", Typeface.BOLD);

    private static final int[] BAYER = {
            0, 8, 2, 10,
            12, 4, 14, 6,
            3, 11, 1, 9,
            15, 7, 13, 5,
    };

    public final Bitmap bmp;
    public final Canvas canvas;
    private final Paint paint = new Paint();

    private final int[] px = new int[W * H];
    private final boolean[] bits = new boolean[W * H];
    private final byte[] out = new byte[W * H * 2];

    public Frame() {
        bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        canvas = new Canvas(bmp);
        paint.setAntiAlias(true);
    }

    /** Clear both layers. */
    public void begin() {
        canvas.drawColor(0xFF000000);
        Arrays.fill(bits, false);
    }

    public void set(int x, int y) {
        if (x >= 0 && x < W && y >= 0 && y < H) {
            bits[y * W + x] = true;
        }
    }

    public void unset(int x, int y) {
        if (x >= 0 && x < W && y >= 0 && y < H) {
            bits[y * W + x] = false;
        }
    }

    /** Dither a 0..255 intensity into the 1-bit layer. */
    public void plot(int x, int y, int gray) {
        if (x < 0 || x >= W || y < 0 || y >= H) {
            return;
        }
        int t = (BAYER[((y & 3) << 2) | (x & 3)] + 1) * 16 - 8;
        if (gray > t) {
            bits[y * W + x] = true;
        }
    }

    public void rect(int x, int y, int w, int h) {
        for (int j = y; j < y + h; j++) {
            for (int i = x; i < x + w; i++) {
                set(i, j);
            }
        }
    }

    public void line(int x0, int y0, int x1, int y1) {
        int dx = Math.abs(x1 - x0), sx = x0 < x1 ? 1 : -1;
        int dy = -Math.abs(y1 - y0), sy = y0 < y1 ? 1 : -1;
        int err = dx + dy;
        while (true) {
            set(x0, y0);
            if (x0 == x1 && y0 == y1) {
                break;
            }
            int e2 = 2 * err;
            if (e2 >= dy) {
                err += dy;
                x0 += sx;
            }
            if (e2 <= dx) {
                err += dx;
                y0 += sy;
            }
        }
    }

    /** Canvas text. gray 0..255, alpha is folded into gray. */
    public void text(String s, float x, float y, float size, Paint.Align align, boolean bold, int gray) {
        int g = Math.max(0, Math.min(255, gray));
        paint.setTypeface(bold ? MONO_BOLD : MONO);
        paint.setTextSize(size);
        paint.setTextAlign(align);
        paint.setColor(0xFF000000 | (g << 16) | (g << 8) | g);
        paint.setStyle(Paint.Style.FILL);
        paint.setAntiAlias(true);
        canvas.drawText(s, x, y, paint);
    }

    public void text(String s, float x, float y, float size, Paint.Align align, boolean bold) {
        text(s, x, y, size, align, bold, 255);
    }

    /** Canvas rectangle, 0 = black, 255 = white. */
    public void box(float l, float t, float r, float b, int gray) {
        int g = Math.max(0, Math.min(255, gray));
        paint.setStyle(Paint.Style.FILL);
        paint.setAntiAlias(false);
        paint.setColor(0xFF000000 | (g << 16) | (g << 8) | g);
        canvas.drawRect(l, t, r, b, paint);
    }

    public void disc(float cx, float cy, float rad, int gray) {
        int g = Math.max(0, Math.min(255, gray));
        paint.setStyle(Paint.Style.FILL);
        paint.setAntiAlias(true);
        paint.setColor(0xFF000000 | (g << 16) | (g << 8) | g);
        canvas.drawCircle(cx, cy, rad, paint);
    }

    /** Encode the 1-bit layer only (video path): no Canvas readback. */
    public byte[] encodeBits() {
        for (int i = 0; i < W * H; i++) {
            boolean on = bits[i];
            out[i * 2] = on ? (byte) 0xFF : 0;
            out[i * 2 + 1] = on ? (byte) 0xFF : 0;
        }
        return out;
    }

    /** Encode to RGB565 little-endian, white = on. Reuses one buffer. */
    public byte[] encode(int threshold, boolean dither) {
        bmp.getPixels(px, 0, W, 0, 0, W, H);
        for (int i = 0; i < W * H; i++) {
            boolean on = bits[i];
            if (!on) {
                int blue = px[i] & 0xFF;
                if (dither) {
                    int t = (BAYER[(((i / W) & 3) << 2) | (i % W & 3)] + 1) * 16 - 8;
                    on = blue > t;
                } else {
                    on = blue > threshold;
                }
            }
            out[i * 2] = on ? (byte) 0xFF : 0;
            out[i * 2 + 1] = on ? (byte) 0xFF : 0;
        }
        return out;
    }
}
