package shim;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;

import java.io.FileDescriptor;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Minimal client for the Kyocera "subdisplay" binder service.
 *
 * Talks to android.subdisplay.server.ISubDisplayService directly with Parcel,
 * so no hidden framework classes are needed except ServiceManager and
 * MemoryFile, which are reached by reflection.
 *
 * Usage (as shell, via app_process):
 *   SubDisplayShim status
 *   SubDisplayShim mode
 *   SubDisplayShim draw bars|red|green|blue|white|black
 *   SubDisplayShim blank on|off
 *   SubDisplayShim dump <path>          (native framebuffer dump, needs write access)
 */
public final class SubDisplayShim {

    private static final String DESCRIPTOR = "android.subdisplay.server.ISubDisplayService";
    private static final String SERVICE = "subdisplay";

    private static final int TX_ATTACH = 1;
    private static final int TX_MAP_ASHMEM = 2;
    private static final int TX_COMMIT = 3;
    private static final int TX_ENABLE = 4;
    private static final int TX_SET_DISPLAY_MODE = 5;
    private static final int TX_WAIT_SYNC = 6;
    private static final int TX_DUMP_BUFFER = 7;
    private static final int TX_GET_FIX_INFO = 8;
    private static final int TX_GET_VAR_INFO = 9;
    private static final int TX_GET_DISPLAY_STATUS = 10;
    private static final int TX_GET_DISPLAY_MODE = 11;
    private static final int TX_SET_DEBUG = 12;

    /** 1000/15 ms in usec, hard-coded by SubDisplayService.setDisplayMode(). */
    private static final int FPS15_DELAY = 66666;

    private final IBinder mService;
    private final IBinder mToken = new Binder();

    private SubDisplayShim(IBinder service) {
        mService = service;
    }

    private static IBinder getService() throws Exception {
        Class<?> sm = Class.forName("android.os.ServiceManager");
        Method getService = sm.getMethod("getService", String.class);
        return (IBinder) getService.invoke(null, SERVICE);
    }

    private Parcel begin() {
        Parcel data = Parcel.obtain();
        data.writeInterfaceToken(DESCRIPTOR);
        data.writeStrongBinder(mToken);
        return data;
    }

    private int callInt(int code, Parcel data) throws Exception {
        Parcel reply = Parcel.obtain();
        try {
            if (!mService.transact(code, data, reply, 0)) {
                throw new IllegalStateException("transact(" + code + ") returned false");
            }
            reply.readException();
            return reply.dataAvail() >= 4 ? reply.readInt() : 0;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    int attach(int[] dims) throws Exception {
        Parcel data = begin();
        data.writeInt(3);
        Parcel reply = Parcel.obtain();
        try {
            if (!mService.transact(TX_ATTACH, data, reply, 0)) {
                throw new IllegalStateException("attach transact failed");
            }
            reply.readException();
            int ret = reply.readInt();
            if (ret == 0) {
                reply.readIntArray(dims);
            }
            return ret;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    int mapAshmem(ParcelFileDescriptor pfd, int size) throws Exception {
        Parcel data = begin();
        data.writeInt(1);
        pfd.writeToParcel(data, 0);
        data.writeInt(size);
        return callInt(TX_MAP_ASHMEM, data);
    }

    int commit() throws Exception {
        return callInt(TX_COMMIT, begin());
    }

    int enable(boolean on) throws Exception {
        Parcel data = begin();
        data.writeInt(on ? 1 : 0);
        return callInt(TX_ENABLE, data);
    }

    int setDisplayMode(int mode, int interval) throws Exception {
        Parcel data = begin();
        data.writeInt(mode);
        data.writeInt(interval);
        return callInt(TX_SET_DISPLAY_MODE, data);
    }

    int getDisplayMode() throws Exception {
        return callInt(TX_GET_DISPLAY_MODE, begin());
    }

    boolean getDisplayStatus() throws Exception {
        return callInt(TX_GET_DISPLAY_STATUS, begin()) != 0;
    }

    int waitSync() throws Exception {
        return callInt(TX_WAIT_SYNC, begin());
    }

    int dumpBuffer(String path) throws Exception {
        Parcel data = begin();
        data.writeString(path);
        return callInt(TX_DUMP_BUFFER, data);
    }

    // ---- MemoryFile by reflection (hidden API) ----------------------------

    static final class Memory {
        final Object file;
        final ParcelFileDescriptor pfd;
        final Method writeBytes;

        Memory(String name, int size) throws Exception {
            Class<?> mf = Class.forName("android.os.MemoryFile");
            Constructor<?> ctor = mf.getConstructor(String.class, int.class);
            file = ctor.newInstance(name, size);
            Method getFd = mf.getMethod("getFileDescriptor");
            FileDescriptor fd = (FileDescriptor) getFd.invoke(file);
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
                Method close = file.getClass().getMethod("close");
                close.invoke(file);
            } catch (Exception ignored) {
            }
        }
    }

    // ---- Frame building ---------------------------------------------------

    static final int W = 128;
    static final int H = 36;

    /** Little-endian RGB565, row-major, no padding (matches Bitmap RGB_565 copy). */
    static byte[] bars() {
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
        byte[] out = new byte[W * H * 2];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int bar = (x * palette.length) / W;
                int color = palette[bar];
                // black frame border so orientation is visible
                if (x < 1 || y < 1 || x >= W - 1 || y >= H - 1) {
                    color = 0x0000;
                }
                int off = (y * W + x) * 2;
                out[off] = (byte) (color & 0xFF);
                out[off + 1] = (byte) ((color >> 8) & 0xFF);
            }
        }
        return out;
    }

    static byte[] solid(int color) {
        byte[] out = new byte[W * H * 2];
        for (int i = 0; i < W * H; i++) {
            out[i * 2] = (byte) (color & 0xFF);
            out[i * 2 + 1] = (byte) ((color >> 8) & 0xFF);
        }
        return out;
    }

    static int namedColor(String s) {
        switch (s) {
            case "red": return 0xF800;
            case "green": return 0x07E0;
            case "blue": return 0x001F;
            case "white": return 0xFFFF;
            case "black": return 0x0000;
            case "grey":
            case "gray": return 0x8410;
            default: return -1;
        }
    }

    // ---- main -------------------------------------------------------------

    static void log(String s) {
        System.out.println(s);
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            log("usage: status|mode|draw <bars|red|green|blue|white|black>|blank on|off|dump <path>|modeauto <0|1>");
            return;
        }
        IBinder binder = getService();
        if (binder == null) {
            log("RESULT service=null (ServiceManager lookup failed)");
            return;
        }
        SubDisplayShim c = new SubDisplayShim(binder);
        String cmd = args[0];

        if ("status".equals(cmd)) {
            log("RESULT displayStatus=" + c.getDisplayStatus());
        } else if ("mode".equals(cmd)) {
            log("RESULT displayMode=" + c.getDisplayMode());
        } else if ("blank".equals(cmd)) {
            boolean on = args.length > 1 && "on".equals(args[1]);
            log("RESULT enable(" + on + ")=" + c.enable(on));
        } else if ("modeauto".equals(cmd)) {
            int mode = args.length > 1 ? Integer.parseInt(args[1]) : 1;
            log("RESULT setDisplayMode(" + mode + ")=" + c.setDisplayMode(mode, FPS15_DELAY));
        } else if ("dump".equals(cmd)) {
            log("RESULT dumpBuffer(" + args[1] + ")=" + c.dumpBuffer(args[1]));
        } else if ("attach".equals(cmd)) {
            int[] dims = new int[3];
            int ret = c.attach(dims);
            log("RESULT attach ret=" + ret + " dims=" + dims[0] + "x" + dims[1] + "@" + dims[2]);
        } else if ("draw".equals(cmd)) {
            draw(c, args.length > 1 ? args[1] : "bars");
        } else if ("drawfile".equals(cmd)) {
            int hold = args.length > 2 ? Integer.parseInt(args[2]) : 0;
            drawFile(c, args[1], hold);
        } else if ("codecs".equals(cmd)) {
            codecs();
        } else if ("benchauto".equals(cmd)) {
            int n = args.length > 1 ? Integer.parseInt(args[1]) : 300;
            int interval = args.length > 2 ? Integer.parseInt(args[2]) : 16666;
            benchAuto(c, n, interval);
        } else if ("bench".equals(cmd)) {
            int n = args.length > 1 ? Integer.parseInt(args[1]) : 300;
            bench(c, n);
        } else if ("play".equals(cmd)) {
            int fps = args.length > 2 ? Integer.parseInt(args[2]) : 12;
            int loops = args.length > 3 ? Integer.parseInt(args[3]) : 1;
            play(c, args[1], fps, loops);
        } else {
            log("unknown command " + cmd);
        }
    }

    private static void codecs() {
        android.media.MediaCodecList list =
                new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS);
        for (android.media.MediaCodecInfo info : list.getCodecInfos()) {
            for (String type : info.getSupportedTypes()) {
                if (!"video/avc".equals(type)) {
                    continue;
                }
                StringBuilder sb = new StringBuilder();
                android.media.MediaCodecInfo.CodecCapabilities caps =
                        info.getCapabilitiesForType(type);
                for (int c : caps.colorFormats) {
                    sb.append(String.format("0x%x ", c));
                }
                log((info.isEncoder() ? "ENC " : "DEC ") + info.getName()
                        + " colors=[" + sb.toString().trim() + "]");
            }
        }
    }

    private static void benchAuto(SubDisplayShim c, int n, int interval) throws Exception {
        int[] dims = new int[3];
        int ret = c.attach(dims);
        if (ret != 0) {
            log("benchauto attach failed " + ret);
            return;
        }
        int frameLen = (dims[2] / 8) * dims[0] * dims[1];
        int ashmemLen = frameLen + 4;
        Memory mem = new Memory("SubDisplayBuffer", ashmemLen);
        if (c.mapAshmem(mem.pfd, ashmemLen) != 0) {
            log("benchauto map failed");
            return;
        }
        c.enable(true);
        log("setDisplayMode(1," + interval + ") ret=" + c.setDisplayMode(1, interval));

        byte[] buf = new byte[ashmemLen];
        for (int i = 0; i < frameLen; i += 2) {
            buf[i] = (byte) 0xFF;
            buf[i + 1] = (byte) 0xFF;
        }
        buf[frameLen] = (byte) 0xFF;
        buf[frameLen + 1] = (byte) 0xFF;
        buf[frameLen + 2] = (byte) 0xFF;
        buf[frameLen + 3] = (byte) 0xFF;

        long t0 = System.nanoTime();
        int bad = 0;
        for (int i = 0; i < n; i++) {
            int w = c.waitSync();
            if (w != 0) {
                bad++;
                if (w == -100) {
                    c.enable(true);
                }
            }
            mem.write(buf);
        }
        long t1 = System.nanoTime();
        log(String.format(java.util.Locale.US,
                "auto interval=%d: %.2f ms/frame (%.1f fps) bad=%d",
                interval, (t1 - t0) / 1e6 / n, n * 1e9 / (double) (t1 - t0), bad));
        log("setDisplayMode(0) ret=" + c.setDisplayMode(0, 0));
        c.enable(false);
        mem.close();
    }

    private static void bench(SubDisplayShim c, int n) throws Exception {
        int[] dims = new int[3];
        int ret = c.attach(dims);
        if (ret != 0) {
            log("bench attach failed " + ret);
            return;
        }
        int frameLen = (dims[2] / 8) * dims[0] * dims[1];
        int ashmemLen = frameLen + 4;
        Memory mem = new Memory("SubDisplayBuffer", ashmemLen);
        if (c.mapAshmem(mem.pfd, ashmemLen) != 0) {
            log("bench map failed");
            return;
        }
        c.enable(true);
        byte[] buf = new byte[ashmemLen];
        for (int i = 0; i < frameLen; i += 2) {
            buf[i] = (byte) 0xFF;
            buf[i + 1] = (byte) 0xFF;
        }
        buf[frameLen] = (byte) 0xFF;
        buf[frameLen + 1] = (byte) 0xFF;
        buf[frameLen + 2] = (byte) 0xFF;
        buf[frameLen + 3] = (byte) 0xFF;

        long t0 = System.nanoTime();
        for (int i = 0; i < n; i++) {
            mem.write(buf);
        }
        long t1 = System.nanoTime();
        log(String.format(java.util.Locale.US, "write-only: %.2f ms/frame (%.1f fps)",
                (t1 - t0) / 1e6 / n, n * 1e9 / (double) (t1 - t0)));

        byte[] dirty = new byte[4];
        dirty[0] = dirty[1] = dirty[2] = dirty[3] = (byte) 0xFF;
        long t2 = System.nanoTime();
        for (int i = 0; i < n; i++) {
            mem.write(buf);
            c.commit();
        }
        long t3 = System.nanoTime();
        log(String.format(java.util.Locale.US, "write+commit: %.2f ms/frame (%.1f fps)",
                (t3 - t2) / 1e6 / n, n * 1e9 / (double) (t3 - t2)));
        c.enable(false);
        mem.close();
    }

    private static int readFully(java.io.InputStream in, byte[] buf, int off, int len)
            throws java.io.IOException {
        int done = 0;
        while (done < len) {
            int n = in.read(buf, off + done, len - done);
            if (n < 0) {
                break;
            }
            done += n;
        }
        return done;
    }

    /**
     * Stream a raw RGB565 frame file (9216 bytes per frame) to the panel.
     * fps <= 0 means unthrottled (benchmark).
     */
    private static void play(SubDisplayShim c, String path, int fps, int loops) throws Exception {
        int[] dims = new int[3];
        int ret = c.attach(dims);
        if (ret != 0) {
            log("RESULT play attach_failed ret=" + ret);
            return;
        }
        int xres = dims[0], yres = dims[1], bpp = dims[2];
        int frameLen = (bpp / 8) * xres * yres;
        int ashmemLen = frameLen + 4;

        Memory mem = new Memory("SubDisplayBuffer", ashmemLen);
        int mapRet = c.mapAshmem(mem.pfd, ashmemLen);
        if (mapRet != 0) {
            mem.close();
            log("RESULT play map_failed ret=" + mapRet);
            return;
        }
        log("enable ret=" + c.enable(true));

        byte[] buf = new byte[ashmemLen];
        long period = fps > 0 ? 1000000000L / fps : 0L;
        long totalFrames = 0;
        long totalStart = System.nanoTime();
        int badCommits = 0;
        int dropped = 0;

        for (int loop = 0; loop < loops; loop++) {
            java.io.FileInputStream in = new java.io.FileInputStream(path);
            long start = System.nanoTime();
            int i = 0;
            while (true) {
                int n = readFully(in, buf, 0, frameLen);
                if (n < frameLen) {
                    break;
                }
                buf[frameLen] = (byte) 0xFF;
                buf[frameLen + 1] = (byte) 0xFF;
                buf[frameLen + 2] = (byte) 0xFF;
                buf[frameLen + 3] = (byte) 0xFF;

                if (period > 0) {
                    long target = start + i * period;
                    long nowNs = System.nanoTime();
                    if (nowNs - target > period) {
                        // more than one frame late: drop it, keep real time
                        dropped++;
                        i++;
                        continue;
                    }
                    long wait = target - nowNs;
                    if (wait > 0) {
                        Thread.sleep(wait / 1000000L, (int) (wait % 1000000L));
                    }
                }
                mem.write(buf);
                int cr = c.commit();
                if (cr == -100) {                 // panel blanked by the stock service
                    c.enable(true);
                    cr = c.commit();
                }
                if (cr != 0) {
                    badCommits++;
                }
                i++;
                if (i % 120 == 0) {
                    log("frame " + i + " elapsed=" + ((System.nanoTime() - start) / 1000000L) + "ms");
                }
            }
            in.close();
            totalFrames += i;
            double secs = (System.nanoTime() - start) / 1e9;
            log(String.format(java.util.Locale.US,
                    "loop %d frames=%d wall=%.2fs effective=%.2ffps",
                    loop, i, secs, i / secs));
        }

        double totalSecs = (System.nanoTime() - totalStart) / 1e9;
        long shown = totalFrames - dropped;
        log(String.format(java.util.Locale.US,
                "RESULT play frames=%d dropped=%d shown=%d wall=%.2fs shown_fps=%.2f logical_fps=%.2f badCommits=%d",
                totalFrames, dropped, shown, totalSecs, shown / totalSecs,
                totalFrames / totalSecs, badCommits));
        log("blank ret=" + c.enable(false));
        mem.close();
    }

    private static void drawFile(SubDisplayShim c, String path, int holdSec) throws Exception {
        byte[] frame = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path));
        drawBytes(c, frame, holdSec);
    }

    private static void draw(SubDisplayShim c, String what) throws Exception {
        byte[] frame;
        if ("bars".equals(what)) {
            frame = bars();
        } else {
            int color = namedColor(what);
            if (color < 0) {
                log("unknown pattern " + what);
                return;
            }
            frame = solid(color);
        }
        drawBytes(c, frame, 0);
    }

    private static void drawBytes(SubDisplayShim c, byte[] frame, int holdSec) throws Exception {
        int[] dims = new int[3];
        int ret = c.attach(dims);
        log("attach ret=" + ret + " dims=" + dims[0] + "x" + dims[1] + "@" + dims[2]);
        if (ret != 0) {
            log("RESULT attach_failed ret=" + ret);
            return;
        }
        int xres = dims[0], yres = dims[1], bpp = dims[2];
        int frameLen = (bpp / 8) * xres * yres;
        int ashmemLen = frameLen + 4;

        if (frame.length != frameLen) {
            log("frame size mismatch: expected " + frameLen + " got " + frame.length);
            return;
        }

        Memory mem = new Memory("SubDisplayBuffer", ashmemLen);
        int mapRet = c.mapAshmem(mem.pfd, ashmemLen);
        log("mapAshmem ret=" + mapRet + " size=" + ashmemLen);
        if (mapRet != 0) {
            mem.close();
            log("RESULT map_failed ret=" + mapRet);
            return;
        }

        byte[] buf = new byte[ashmemLen];
        System.arraycopy(frame, 0, buf, 0, frameLen);
        // dirty flag = -1 (BUFFER_DIRTY)
        buf[frameLen] = (byte) 0xFF;
        buf[frameLen + 1] = (byte) 0xFF;
        buf[frameLen + 2] = (byte) 0xFF;
        buf[frameLen + 3] = (byte) 0xFF;
        mem.write(buf);
        log("frame written");

        // Direct mode: commit pushes the frame immediately.
        int mode = c.getDisplayMode();
        log("displayMode before=" + mode);
        if (mode == 1) {
            int mret = c.setDisplayMode(0, FPS15_DELAY);
            log("setDisplayMode(0) ret=" + mret);
        }
        int commitRet = c.commit();
        if (commitRet == -100) {           // ERR_JNI_BLANKED
            log("panel blanked, enabling and retrying");
            log("enable ret=" + c.enable(true));
            commitRet = c.commit();
        }
        log("commit ret=" + commitRet);
        log("RESULT draw commit=" + commitRet);
        if (commitRet == 0 && holdSec > 0) {
            Thread.sleep(holdSec * 1000L);
            log("blank ret=" + c.enable(false));
        }
        mem.close();
    }
}

