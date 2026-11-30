package org.kyf42.subscreen;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;

import java.io.FileDescriptor;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Raw client for Kyocera's "subdisplay" service.
 *
 * Descriptor: android.subdisplay.server.ISubDisplayService
 * attach(1) / mapAshmem(2) / commit(3) / enable(4) / setDisplayMode(5) /
 * getDisplayStatus(10) / getDisplayMode(11).
 */
public final class SubScreen {

    private static final String DESCRIPTOR = "android.subdisplay.server.ISubDisplayService";

    private IBinder service;
    private final IBinder token = new Binder();

    private Memory memory;
    private byte[] buf;
    private int frameLen;
    private int ashmemLen;

    public int open(int[] outDims) throws Exception {
        Class<?> sm = Class.forName("android.os.ServiceManager");
        service = (IBinder) sm.getMethod("getService", String.class).invoke(null, "subdisplay");
        if (service == null) {
            return -6;
        }
        int[] dims = new int[3];
        int ret = attach(dims);
        if (ret != 0) {
            return ret;
        }
        outDims[0] = dims[0];
        outDims[1] = dims[1];
        outDims[2] = dims[2];
        frameLen = (dims[2] / 8) * dims[0] * dims[1];
        ashmemLen = frameLen + 4;
        memory = new Memory("SubDisplayBuffer", ashmemLen);
        int map = mapAshmem(memory.pfd, ashmemLen);
        if (map != 0) {
            memory.close();
            memory = null;
            return map;
        }
        buf = new byte[ashmemLen];
        return 0;
    }

    public int frameLen() {
        return frameLen;
    }

    /** Push one frame; returns 0 on success. Handles the blanked-panel case. */
    public int send(byte[] frame) throws Exception {
        if (memory == null) {
            return -2;
        }
        if (frame.length != frameLen) {
            return -3;
        }
        System.arraycopy(frame, 0, buf, 0, frameLen);
        buf[frameLen] = (byte) 0xFF;
        buf[frameLen + 1] = (byte) 0xFF;
        buf[frameLen + 2] = (byte) 0xFF;
        buf[frameLen + 3] = (byte) 0xFF;
        memory.write(buf);
        int ret = commit();
        if (ret == -100 || ret == -103) {   // blanked / ioctl refused
            enable(true);
            ret = commit();
        }
        return ret;
    }

    public int setOn(boolean on) throws Exception {
        return enable(on);
    }

    public boolean isOn() throws Exception {
        Parcel data = begin();
        Parcel reply = Parcel.obtain();
        try {
            if (!service.transact(10, data, reply, 0)) {
                return false;
            }
            reply.readException();
            return reply.readInt() != 0;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    /** Re-map our buffer if the stock service stole the native mapping. */
    public int reclaim() throws Exception {
        if (memory == null) {
            return -2;
        }
        ParcelFileDescriptor p = memory.dup();
        try {
            return mapAshmem(p, ashmemLen);
        } finally {
            p.close();
        }
    }

    public void close() {
        try {
            enable(false);
        } catch (Exception ignored) {
        }
        if (memory != null) {
            memory.close();
            memory = null;
        }
    }

    // ---------------------------------------------------------------- binder

    private Parcel begin() {
        Parcel data = Parcel.obtain();
        data.writeInterfaceToken(DESCRIPTOR);
        data.writeStrongBinder(token);
        return data;
    }

    private int attach(int[] dims) throws Exception {
        Parcel data = begin();
        data.writeInt(3);
        Parcel reply = Parcel.obtain();
        try {
            if (!service.transact(1, data, reply, 0)) {
                return -5;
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

    private int mapAshmem(ParcelFileDescriptor pfd, int size) throws Exception {
        Parcel data = begin();
        data.writeInt(1);
        pfd.writeToParcel(data, 0);
        data.writeInt(size);
        return callInt(2, data);
    }

    private int commit() throws Exception {
        return callInt(3, begin());
    }

    private int enable(boolean on) throws Exception {
        Parcel data = begin();
        data.writeInt(on ? 1 : 0);
        return callInt(4, data);
    }

    private int callInt(int code, Parcel data) throws Exception {
        Parcel reply = Parcel.obtain();
        try {
            if (!service.transact(code, data, reply, 0)) {
                return -5;
            }
            reply.readException();
            return reply.dataAvail() >= 4 ? reply.readInt() : 0;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    /** android.os.MemoryFile via reflection. */
    private static final class Memory {
        final Object file;
        final FileDescriptor fd;
        final ParcelFileDescriptor pfd;
        private final Method writeBytes;

        Memory(String name, int size) throws Exception {
            Class<?> mf = Class.forName("android.os.MemoryFile");
            Constructor<?> ctor = mf.getConstructor(String.class, int.class);
            file = ctor.newInstance(name, size);
            fd = (FileDescriptor) mf.getMethod("getFileDescriptor").invoke(file);
            pfd = ParcelFileDescriptor.dup(fd);
            writeBytes = mf.getMethod("writeBytes", byte[].class, int.class, int.class, int.class);
        }

        ParcelFileDescriptor dup() throws Exception {
            return ParcelFileDescriptor.dup(fd);
        }

        void write(byte[] b) {
            try {
                writeBytes.invoke(file, b, 0, 0, b.length);
            } catch (Exception ignored) {
            }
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
