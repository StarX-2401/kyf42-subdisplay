package org.kyf42.subtest;

/** Frame generators: RGB565 little-endian, row-major, 128x36. */
public final class Frames {

    private Frames() {
    }

    private static final String[] K = {
            "10001", "10010", "10100", "11000", "10100", "10010", "10001"};
    private static final String[] Y = {
            "10001", "10001", "01010", "00100", "00100", "00100", "00100"};
    private static final String[] F = {
            "11111", "10000", "10000", "11110", "10000", "10000", "10000"};
    private static final String[] D4 = {
            "00010", "00110", "01010", "10010", "11111", "00010", "00010"};
    private static final String[] D2 = {
            "01110", "10001", "00001", "00010", "00100", "01000", "11111"};

    private static String[] glyph(char c) {
        switch (c) {
            case 'K': return K;
            case 'Y': return Y;
            case 'F': return F;
            case '4': return D4;
            case '2': return D2;
            default: return null;
        }
    }

    public static byte[] bars(int w, int h) {
        int[] palette = {
                0xFFFF, // white
                0xF800, // red
                0x07E0, // green
                0x001F, // blue
                0x0000, // black
                0xFFE0, // yellow
                0x07FF, // cyan
                0xF81F, // magenta
        };
        byte[] out = new byte[w * h * 2];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int color = palette[(x * palette.length) / w];
                if (x < 1 || y < 1 || x >= w - 1 || y >= h - 1) {
                    color = 0x0000;
                }
                put(out, w, x, y, color);
            }
        }
        return out;
    }

    /** 5x7 font, scaled x3, "KYF42". */
    public static byte[] text(int w, int h) {
        byte[] out = new byte[w * h * 2];
        String s = "KYF42";
        int scale = 3;
        int glyphW = 5, glyphH = 7, gap = 1;
        int totalW = (s.length() * glyphW + (s.length() - 1) * gap) * scale;
        int x0 = (w - totalW) / 2;
        int y0 = (h - glyphH * scale) / 2;
        int cx = x0;
        for (int i = 0; i < s.length(); i++) {
            String[] g = glyph(s.charAt(i));
            if (g != null) {
                for (int gy = 0; gy < glyphH; gy++) {
                    for (int gx = 0; gx < glyphW; gx++) {
                        if (g[gy].charAt(gx) == '1') {
                            for (int sy = 0; sy < scale; sy++) {
                                for (int sx = 0; sx < scale; sx++) {
                                    int px = cx + gx * scale + sx;
                                    int py = y0 + gy * scale + sy;
                                    if (px >= 0 && px < w && py >= 0 && py < h) {
                                        put(out, w, px, py, 0xFFFF);
                                    }
                                }
                            }
                        }
                    }
                }
            }
            cx += (glyphW + gap) * scale;
        }
        // small baseline rule
        for (int x = x0; x < x0 + totalW; x++) {
            put(out, w, x, y0 + glyphH * scale + 1, 0xFFFF);
        }
        return out;
    }

    private static void put(byte[] out, int w, int x, int y, int color) {
        int off = (y * w + x) * 2;
        out[off] = (byte) (color & 0xFF);
        out[off + 1] = (byte) ((color >> 8) & 0xFF);
    }
}
