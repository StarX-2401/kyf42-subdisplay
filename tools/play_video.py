#!/usr/bin/env python3
"""Convert a video to 128x36 1-bit frames and play it on the KYF42 outer display.

The panel is monochrome and lights from the blue channel, so frames are stored
as RGB565 white (0xFFFF) on black (0x0000), 9216 bytes per frame, and streamed
by tools/shim/SubDisplayShim (app_process, shell UID).

Examples:
  python tools/play_video.py badapple.mp4 --fps 12 --mode fit --preview preview.png
  python tools/play_video.py badapple.mp4 --fps 12 --start 0 --duration 20
  python tools/play_video.py badapple.mp4 --fps 12 --loops 2 --restore

Raw playback replaces the HAL's mapped buffer; the stock clock stays frozen
until the phone reboots (`--restore` does that automatically).
"""
import argparse
import os
import subprocess
import sys
import tempfile
import time

W, H = 128, 36
FRAME = W * H * 2
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SHIM_DEX = os.path.join(ROOT, "work", "shim", "dex", "classes.dex")
TMPDEX = "/data/local/tmp/subshim.dex"
TMPFRAMES = "/data/local/tmp/video.565"


def ffmpeg_exe():
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception:
        return "ffmpeg"


def adb(args, serial=None, check=True):
    cmd = ["adb"]
    if serial:
        cmd += ["-s", serial]
    cmd += args
    p = subprocess.run(cmd, capture_output=True, text=True, errors="replace")
    if check and p.returncode != 0:
        raise SystemExit("adb failed: %s\n%s%s" % (" ".join(cmd), p.stdout, p.stderr))
    return p


def pick_serial(serial):
    if serial:
        return serial
    out = adb(["devices"]).stdout
    devs = [l.split()[0] for l in out.splitlines()[1:] if l.strip().endswith("device")]
    if not devs:
        raise SystemExit("no adb device")
    if len(devs) > 1:
        raise SystemExit("multiple devices: " + ", ".join(devs) + " (use --serial)")
    return devs[0]


def build_filter(mode, fps):
    if mode == "fit":
        return ("fps=%d,scale=%d:%d:force_original_aspect_ratio=decrease:flags=lanczos,"
                "pad=%d:%d:(ow-iw)/2:(oh-ih)/2:color=black" % (fps, W, H, W, H))
    if mode == "crop":
        return ("fps=%d,scale=%d:%d:force_original_aspect_ratio=increase:flags=lanczos,"
                "crop=%d:%d" % (fps, W, H, W, H))
    return "fps=%d,scale=%d:%d:flags=lanczos" % (fps, W, H)


def frame_to_bits(gray, threshold, dither, invert):
    """gray: bytes of W*H luminance -> bytearray of W*H*2 RGB565."""
    out = bytearray(W * H * 2)
    bayer = ((0, 8, 2, 10), (12, 4, 14, 6), (3, 11, 1, 9), (15, 7, 13, 5))
    for y in range(H):
        row = y * W
        for x in range(W):
            v = gray[row + x]
            if dither:
                t = (bayer[y % 4][x % 4] + 0.5) * 16
            else:
                t = threshold
            on = (v > t) if not invert else (v <= t)
            if on:
                o = (row + x) * 2
                out[o] = 0xFF
                out[o + 1] = 0xFF
    return out


def decode(video, fps, mode, start, duration, threshold, dither, preview, preview_times,
           invert):
    cmd = [ffmpeg_exe(), "-hide_banner", "-loglevel", "error"]
    if start > 0:
        cmd += ["-ss", str(start)]
    cmd += ["-i", video]
    if duration > 0:
        cmd += ["-t", str(duration)]
    cmd += ["-vf", build_filter(mode, fps), "-f", "rawvideo", "-pix_fmt", "gray", "-"]
    p = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)

    tmp = tempfile.NamedTemporaryFile(delete=False, suffix=".565")
    frames = 0
    shots = []
    next_shot = 0
    t0 = time.time()
    try:
        while True:
            gray = p.stdout.read(W * H)
            if len(gray) < W * H:
                break
            elapsed = frames / fps
            while next_shot < len(preview_times) and elapsed >= preview_times[next_shot]:
                shots.append((preview_times[next_shot], gray))
                next_shot += 1
            tmp.write(frame_to_bits(gray, threshold, dither, invert))
            frames += 1
    finally:
        tmp.close()
        p.stdout.close()
        p.wait()

    print("decoded %d frames in %.1fs (%.1f fps of video)"
          % (frames, time.time() - t0, fps))
    if preview and shots:
        from PIL import Image, ImageDraw
        sheet = Image.new("L", (W, (H + 12) * len(shots)), 30)
        d = ImageDraw.Draw(sheet)
        for i, (t, gray) in enumerate(shots):
            img = Image.frombytes("L", (W, H), gray)
            sheet.paste(img, (0, i * (H + 12) + 12))
            d.text((2, i * (H + 12)), "t=%.1fs" % t, fill=200)
        sheet = sheet.resize((W * 3, sheet.height * 3), Image.NEAREST)
        sheet.save(preview)
        print("preview ->", preview)
    return tmp.name, frames


def main():
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("video")
    ap.add_argument("--serial")
    ap.add_argument("--fps", type=int, default=30, help="playback/conversion fps (30 or 60)")
    ap.add_argument("--mode", choices=["fit", "crop", "stretch"], default="fit")
    ap.add_argument("--start", type=float, default=0.0, help="seconds into the video")
    ap.add_argument("--duration", type=float, default=0.0, help="seconds (0 = whole file)")
    ap.add_argument("--loops", type=int, default=1)
    ap.add_argument("--threshold", type=int, default=110)
    ap.add_argument("--dither", action="store_true")
    ap.add_argument("--invert", action="store_true",
                    help="white silhouette on black (default: original black-on-white)")
    ap.add_argument("--preview", default=None, help="write a PNG contact sheet")
    ap.add_argument("--no-play", action="store_true", help="convert only")
    ap.add_argument("--restore", action="store_true", help="reboot after playback")
    a = ap.parse_args()

    times = [0.5, 1.5, 3.0, 6.0, 10.0]
    if a.duration:
        times = [a.duration * f for f in (0.1, 0.35, 0.6, 0.85)]
    frames_path, frames = decode(a.video, a.fps, a.mode, a.start, a.duration,
                                 a.threshold, a.dither, a.preview, times,
                                 invert=a.invert)
    size = os.path.getsize(frames_path)
    print("frames: %d, file: %.1f MB, playback: %.1f s"
          % (frames, size / 1e6, frames / a.fps))

    if a.no_play:
        print("kept", frames_path)
        return

    serial = pick_serial(a.serial)
    if not os.path.exists(SHIM_DEX):
        raise SystemExit("missing shim dex, build it first")
    adb(["push", SHIM_DEX, TMPDEX], serial=serial)
    adb(["push", frames_path, TMPFRAMES], serial=serial)
    os.unlink(frames_path)

    print("playing on %s ..." % serial)
    t0 = time.time()
    p = subprocess.run(
        ["adb", "-s", serial, "shell",
         "CLASSPATH=%s app_process /system/bin shim.SubDisplayShim play %s %d %d"
         % (TMPDEX, TMPFRAMES, a.fps, a.loops)],
        capture_output=True, text=True, errors="replace")
    print(p.stdout.rstrip())
    print("wall: %.1fs" % (time.time() - t0))

    if a.restore:
        adb(["reboot"], serial=serial)
        print("reboot sent to restore the stock clock")


if __name__ == "__main__":
    main()
