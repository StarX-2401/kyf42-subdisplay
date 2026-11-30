package org.kyf42.subtest;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;

import java.lang.reflect.Method;

/** Raw binder clients for the Kyocera sub-display services. */
public final class SubBinder {

    public static final String TAG = "KYF42SubTest";
    public static final String SUBDISPLAY_SERVICE = "subdisplay";
    public static final String SUBLCD_SERVICE = "sublcd";
    public static final String SUBDISPLAY_DESCRIPTOR = "android.subdisplay.server.ISubDisplayService";
    public static final String SUBLCD_DESCRIPTOR = "jp.kyocera.sublcd.ISubLcdManager";

    private SubBinder() {
    }

    /** ServiceManager.getService via reflection (hidden API, greylist for targetSdk 28). */
    public static IBinder service(String name) throws Exception {
        Class<?> sm = Class.forName("android.os.ServiceManager");
        Method getService = sm.getMethod("getService", String.class);
        return (IBinder) getService.invoke(null, name);
    }

    // ---------------------------------------------------------------- subdisplay

    public static final class SubDisplay {
        private final IBinder mService;
        private final IBinder mToken = new Binder();

        public SubDisplay(IBinder service) {
            mService = service;
        }

        private Parcel begin() {
            Parcel data = Parcel.obtain();
            data.writeInterfaceToken(SUBDISPLAY_DESCRIPTOR);
            data.writeStrongBinder(mToken);
            return data;
        }

        private int callInt(int code, Parcel data) throws Exception {
            Parcel reply = Parcel.obtain();
            try {
                if (!mService.transact(code, data, reply, 0)) {
                    throw new IllegalStateException("transact " + code + " returned false");
                }
                reply.readException();
                return reply.dataAvail() >= 4 ? reply.readInt() : 0;
            } finally {
                reply.recycle();
                data.recycle();
            }
        }

        public int[] attach() throws Exception {
            int[] dims = new int[3];
            Parcel data = begin();
            data.writeInt(3);
            Parcel reply = Parcel.obtain();
            try {
                if (!mService.transact(1, data, reply, 0)) {
                    throw new IllegalStateException("attach failed");
                }
                reply.readException();
                int ret = reply.readInt();
                if (ret == 0) {
                    reply.readIntArray(dims);
                }
                return new int[]{ret, dims[0], dims[1], dims[2]};
            } finally {
                reply.recycle();
                data.recycle();
            }
        }

        public int mapAshmem(ParcelFileDescriptor pfd, int size) throws Exception {
            Parcel data = begin();
            data.writeInt(1);
            pfd.writeToParcel(data, 0);
            data.writeInt(size);
            return callInt(2, data);
        }

        public int commit() throws Exception {
            return callInt(3, begin());
        }

        public int enable(boolean on) throws Exception {
            Parcel data = begin();
            data.writeInt(on ? 1 : 0);
            return callInt(4, data);
        }

        public int setDisplayMode(int mode, int interval) throws Exception {
            Parcel data = begin();
            data.writeInt(mode);
            data.writeInt(interval);
            return callInt(5, data);
        }

        public int getDisplayMode() throws Exception {
            return callInt(11, begin());
        }

        public boolean getDisplayStatus() throws Exception {
            return callInt(10, begin()) != 0;
        }

        public int dumpBuffer(String path) throws Exception {
            Parcel data = begin();
            data.writeString(path);
            return callInt(7, data);
        }
    }

    // ---------------------------------------------------------------- sublcd

    public static final class SubLcd {
        private final IBinder mService;

        public SubLcd(IBinder service) {
            mService = service;
        }

        /** enqueueNotificationWithTag(pkg, tag, id, notification) */
        public void enqueueNotification(String pkg, String tag, int id, android.app.Notification n)
                throws Exception {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(SUBLCD_DESCRIPTOR);
                data.writeString(pkg);
                data.writeString(tag);
                data.writeInt(id);
                n.writeToParcel(data, 0);
                if (!mService.transact(1, data, reply, 0)) {
                    throw new IllegalStateException("enqueue transact failed");
                }
                reply.readException();
            } finally {
                reply.recycle();
                data.recycle();
            }
        }

        public void cancel(String pkg, String tag, int id) throws Exception {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(SUBLCD_DESCRIPTOR);
                data.writeString(pkg);
                data.writeString(tag);
                data.writeInt(id);
                if (!mService.transact(2, data, reply, 0)) {
                    throw new IllegalStateException("cancel transact failed");
                }
                reply.readException();
            } finally {
                reply.recycle();
                data.recycle();
            }
        }

        public void cancelAll(String pkg) throws Exception {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(SUBLCD_DESCRIPTOR);
                data.writeString(pkg);
                if (!mService.transact(3, data, reply, 0)) {
                    throw new IllegalStateException("cancelAll transact failed");
                }
                reply.readException();
            } finally {
                reply.recycle();
                data.recycle();
            }
        }

        public void wakeUp() throws Exception {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(SUBLCD_DESCRIPTOR);
                if (!mService.transact(4, data, reply, 0)) {
                    throw new IllegalStateException("wakeUp transact failed");
                }
                reply.readException();
            } finally {
                reply.recycle();
                data.recycle();
            }
        }
    }
}
