package org.kyf42.subscreen;

import android.content.Context;
import android.graphics.ImageFormat;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import android.net.Uri;
import android.util.Log;

import java.nio.ByteBuffer;

/**
 * On-device H.264/HEVC -> 128x36 monochrome frame decoder, no Surface.
 * Uses MediaCodec ByteBuffer output (flexible YUV) and samples the luma plane.
 */
public final class VideoEngine {

    private static final String TAG = "SubScreenVideo";

    private final Context ctx;
    private final String source;
    private final boolean isUri;
    private final int fps;
    private final int threshold;

    private MediaExtractor extractor;
    private MediaCodec decoder;
    private MediaPlayer audio;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

    private int width, height, rotation;
    private int stride = -1;
    private int colorFormat = -1;
    private boolean inputDone, outputDone;

    private long startUs = -1;
    private long frameDurUs;
    private long framesOut;
    private long droppedFrames;
    private long nextDueUs;
    private long lastLog;

    private int left, top, fitW, fitH;
    private int srcW, srcH;

    public VideoEngine(Context ctx, String source, boolean isUri, int fps, int threshold) {
        this.ctx = ctx;
        this.source = source;
        this.isUri = isUri;
        this.fps = Math.max(1, fps);
        this.threshold = threshold;
        this.frameDurUs = 1000000L / this.fps;
    }

    public boolean start() {
        try {
            extractor = new MediaExtractor();
            if (isUri) {
                extractor.setDataSource(ctx, Uri.parse(source), null);
            } else {
                extractor.setDataSource(source);
            }
            int track = -1;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    track = i;
                    break;
                }
            }
            if (track < 0) {
                Log.e(TAG, "no video track");
                return false;
            }
            extractor.selectTrack(track);
            MediaFormat fmt = extractor.getTrackFormat(track);
            width = fmt.getInteger(MediaFormat.KEY_WIDTH);
            height = fmt.getInteger(MediaFormat.KEY_HEIGHT);
            rotation = fmt.containsKey(MediaFormat.KEY_ROTATION)
                    ? fmt.getInteger(MediaFormat.KEY_ROTATION) : 0;
            String mime = fmt.getString(MediaFormat.KEY_MIME);
            Log.i(TAG, "track " + mime + " " + width + "x" + height + " rot=" + rotation
                    + " fps=" + fps);
            try {
                fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            } catch (Exception ignored) {
            }
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(fmt, null, null, 0);
            decoder.start();
            computeFit();
            frameDurUs = 1000000L / fps;
            startAudio();
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "start failed", t);
            close();
            return false;
        }
    }

    private void startAudio() {
        try {
            audio = new MediaPlayer();
            if (isUri) {
                audio.setDataSource(ctx, Uri.parse(source));
            } else {
                audio.setDataSource(source);
            }
            audio.setVolume(0.8f, 0.8f);
            audio.prepare();
            audio.start();
        } catch (Throwable t) {
            Log.w(TAG, "audio unavailable: " + t);
            if (audio != null) {
                audio.release();
                audio = null;
            }
        }
    }

    private void computeFit() {
        boolean rot = rotation == 90 || rotation == 270;
        srcW = rot ? height : width;
        srcH = rot ? width : height;
        float s = Math.min(Frame.W / (float) srcW, Frame.H / (float) srcH);
        fitW = Math.max(1, (int) (srcW * s));
        fitH = Math.max(1, (int) (srcH * s));
        left = (Frame.W - fitW) / 2;
        top = (Frame.H - fitH) / 2;
    }

    /** @return 1 = frame ready, 0 = nothing yet, -1 = ended */
    public int step(Frame frame) {
        if (outputDone) {
            return -1;
        }
        try {
            int inIdx = decoder.dequeueInputBuffer(0);
            if (inIdx >= 0 && !inputDone) {
                ByteBuffer in = decoder.getInputBuffer(inIdx);
                int n = extractor.readSampleData(in, 0);
                if (n < 0) {
                    decoder.queueInputBuffer(inIdx, 0, 0, 0,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    inputDone = true;
                } else {
                    long pts = extractor.getSampleTime();
                    decoder.queueInputBuffer(inIdx, 0, n, pts, 0);
                    extractor.advance();
                }
            }

            while (true) {
                int outIdx = decoder.dequeueOutputBuffer(info, 4000);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat out = decoder.getOutputFormat();
                    if (out.containsKey("stride")) {
                        stride = out.getInteger("stride");
                    }
                    if (out.containsKey(MediaFormat.KEY_COLOR_FORMAT)) {
                        colorFormat = out.getInteger(MediaFormat.KEY_COLOR_FORMAT);
                    }
                    continue;
                }
                if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    return 0;
                }
                if (outIdx < 0) {
                    continue;
                }

                boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                long pts = info.presentationTimeUs;
                long now = System.nanoTime() / 1000L;
                if (startUs < 0) {
                    startUs = now - pts;
                }
                long target = startUs + pts;

                if (!eos) {
                    // source faster than the chosen rate: keep the rate exact
                    if (nextDueUs > 0 && pts + frameDurUs / 4 < nextDueUs) {
                        droppedFrames++;
                        decoder.releaseOutputBuffer(outIdx, false);
                        continue;
                    }
                    long late = now - target;
                    if (late > frameDurUs * 3 / 2) {
                        droppedFrames++;
                        if (System.nanoTime() - lastLog > 2000000000L) {
                            lastLog = System.nanoTime();
                            Log.i(TAG, "drop pts=" + pts + " late=" + late
                                    + " dropped=" + droppedFrames + " shown=" + framesOut);
                        }
                        decoder.releaseOutputBuffer(outIdx, false);
                        continue;       // drop, stay in real time
                    }
                    if (target > now) {
                        sleepUs(target - now);
                    }
                    Image img = null;
                    try {
                        img = decoder.getOutputImage(outIdx);
                    } catch (Throwable ignored) {
                    }
                    if (img != null) {
                        renderImage(img, frame);
                    } else {
                        renderBuffer(decoder.getOutputBuffer(outIdx), frame);
                    }
                }
                decoder.releaseOutputBuffer(outIdx, false);
                if (eos) {
                    outputDone = true;
                    return -1;
                }
                nextDueUs = pts + frameDurUs;
                framesOut++;
                if (framesOut % 60 == 0) {
                    Log.i(TAG, "frame=" + framesOut + " pts=" + pts + " late=" + (now - target)
                            + " dropped=" + droppedFrames);
                }
                return 1;
            }
        } catch (Throwable t) {
            Log.e(TAG, "step failed", t);
            outputDone = true;
            return -1;
        }
    }

    private static void sleepUs(long us) {
        long ms = us / 1000L;
        int ns = (int) ((us % 1000L) * 1000L);
        try {
            Thread.sleep(ms, ns);
        } catch (InterruptedException ignored) {
        }
    }

    private void renderImage(Image img, Frame f) {
        Image.Plane plane = img.getPlanes()[0];
        ByteBuffer buf = plane.getBuffer();
        int rowStride = plane.getRowStride();
        int pixStride = plane.getPixelStride();
        int srcWidth = img.getWidth();
        int srcHeight = img.getHeight();
        f.begin();
        for (int y = 0; y < fitH; y++) {
            for (int x = 0; x < fitW; x++) {
                int sx = x * srcWidth / fitW;
                int sy = y * srcHeight / fitH;
                int off = sy * rowStride + sx * pixStride;
                if (off < 0 || off >= buf.limit()) {
                    continue;
                }
                int v = buf.get(off) & 0xFF;
                if (v > threshold) {
                    f.set(left + x, top + y);
                }
            }
        }
    }

    private void renderBuffer(ByteBuffer buf, Frame f) {
        if (buf == null) {
            return;
        }
        int rs = stride > 0 ? stride : width;
        int srcHeight = height;
        int srcWidth = width;
        f.begin();
        for (int y = 0; y < fitH; y++) {
            for (int x = 0; x < fitW; x++) {
                int sx = x * srcWidth / fitW;
                int sy = y * srcHeight / fitH;
                int off = sy * rs + sx;
                if (off < 0 || off >= buf.limit()) {
                    continue;
                }
                int v = buf.get(off) & 0xFF;
                if (v > threshold) {
                    f.set(left + x, top + y);
                }
            }
        }
    }

    public long frames() {
        return framesOut;
    }

    public void close() {
        if (audio != null) {
            try {
                audio.stop();
            } catch (Exception ignored) {
            }
            audio.release();
            audio = null;
        }
        if (decoder != null) {
            try {
                decoder.stop();
            } catch (Exception ignored) {
            }
            decoder.release();
            decoder = null;
        }
        if (extractor != null) {
            extractor.release();
            extractor = null;
        }
    }
}
