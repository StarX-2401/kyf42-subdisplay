#!/usr/bin/env python3
"""subctl - drive the Kyocera KYF42 outer display.

Two backends:

  text    Safe path. Sends a notification to the stock sub-LCD service
          (`sublcd`) which inflates our layout and draws it. No permissions,
          no framebuffer hijack, content reverts to the clock automatically.

  image   Raw path. Renders a 128x36 RGB565 frame and pushes it straight into
          the `subdisplay` shared buffer. This replaces the HAL's single
          mapped buffer, so the stock clock can stay frozen until the phone
          is rebooted. Requires --force and prints the restore step.

Examples:
  python tools/subctl.py status
  python tools/subctl.py text "HELLO" --title KYF42 --bottom sub-display
  python tools/subctl.py image logo.png --force --hold 10
  python tools/subctl.py off
  python tools/subctl.py restore --yes
"""
import argparse
import os
import shlex
import subprocess
import sys
import time

W, H = 128, 36
PKG = "org.kyf42.subtest"
RECEIVER = PKG + "/.CmdReceiver"
ACTION = PKG + ".CMD"
TMPDEX = "/data/local/tmp/subshim.dex"
TMPFRAME = "/data/local/tmp/frame.565"

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
SHIM_DEX = os.path.join(ROOT, "work", "shim", "dex", "classes.dex")


def adb(args, serial=None, shell=False, check=True):
    cmd = ["adb"]
    if serial:
        cmd += ["-s", serial]
    if shell:
        cmd += ["shell"]
    cmd += args
    p = subprocess.run(cmd, capture_output=True, text=True, errors="replace")
    if check and p.returncode != 0:
        raise SystemExit("adb failed: %s\n%s\n%s" % (" ".join(cmd), p.stdout, p.stderr))
    return p.stdout


def pick_serial(serial):
    if serial:
        return serial
    out = adb(["devices"])
    devs = [l.split()[0] for l in out.splitlines()[1:] if l.strip().endswith("device")]
    if not devs:
        raise SystemExit("no adb device")
    if len(devs) > 1:
        raise SystemExit("multiple devices, pass --serial: " + ", ".join(devs))
    return devs[0]


def sh(serial, command):
    return adb([command], serial=serial, shell=True)


def q(s):
    return shlex.quote(s)


def broadcast(serial, extra):
    return sh(serial, "am broadcast -a %s -n %s %s --include-stopped-packages"
              % (ACTION, RECEIVER, extra))


# ---------------------------------------------------------------- text backend

def cmd_text(a):
    serial = pick_serial(a.serial)
    extra = ["--es cmd text", "--ei dur %d" % (a.dur * 1000)]
    if a.title:
        extra.append("--es title " + q(a.title))
    if a.line1:
        extra.append("--es t1 " + q(a.line1))
    if a.bottom:
        extra.append("--es t2 " + q(a.bottom))
    broadcast(serial, " ".join(extra))
    print("sent text notification for %s s" % a.dur)


def cmd_off(a):
    serial = pick_serial(a.serial)
    broadcast(serial, "--es cmd cancel")
    print("cancelled sub-LCD notifications from", PKG)


# --------------------------------------------------------------- raw backend

def load_frame(path, invert=False, dither=True):
    from PIL import Image

    im = Image.open(path).convert("L")
    # fit inside WxH keeping aspect ratio, centred on black
    scale = min(W / im.width, H / im.height)
    nw, nh = max(1, int(im.width * scale)), max(1, int(im.height * scale))
    im = im.resize((nw, nh), Image.LANCZOS)
    canvas = Image.new("L", (W, H), 0)
    canvas.paste(im, ((W - nw) // 2, (H - nh) // 2))
    if invert:
        canvas = canvas.point(lambda v: 255 - v)

    bayer = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]
    px = canvas.load()
    out = bytearray(W * H * 2)
    for y in range(H):
        for x in range(W):
            v = px[x, y]
            if dither:
                on = v > (bayer[y % 4][x % 4] + 0.5) * 16
            else:
                on = v >= 100
            # RGB565 white or black; the panel lights on the blue channel
            word = 0xFFFF if on else 0x0000
            off = (y * W + x) * 2
            out[off] = word & 0xFF
            out[off + 1] = (word >> 8) & 0xFF
    return bytes(out)


def ensure_shim(serial):
    if not os.path.exists(SHIM_DEX):
        raise SystemExit("missing %s - build the shim first" % SHIM_DEX)
    adb(["push", SHIM_DEX, TMPDEX], serial=serial)


def stock_attached(serial):
    out = sh(serial, "dumpsys subdisplay")
    return "attached=true" in out


def cmd_image(a):
    serial = pick_serial(a.serial)
    frame = load_frame(a.path, invert=a.invert, dither=not a.no_dither)
    if len(frame) != W * H * 2:
        raise SystemExit("bad frame size %d" % len(frame))
    ensure_shim(serial)
    import tempfile
    tmp = os.path.join(tempfile.gettempdir(), "kyf42-frame.565")
    with open(tmp, "wb") as f:
        f.write(frame)
    adb(["push", tmp, TMPFRAME], serial=serial)
    out = sh(serial, "CLASSPATH=%s app_process /system/bin shim.SubDisplayShim drawfile %s %d"
            % (TMPDEX, TMPFRAME, a.hold))
    print(out.rstrip())
    print()
    print("NOTE: raw mode replaced the HAL buffer. If the stock clock looks frozen,")
    print("      run `python tools/subctl.py restore --yes` (reboots the phone).")


def cmd_status(a):
    serial = pick_serial(a.serial)
    print(sh(serial, "dumpsys subdisplay").rstrip())
    print()
    print(sh(serial, "dumpsys window | grep mLidState").rstrip())


def cmd_restore(a):
    serial = pick_serial(a.serial)
    if not a.yes:
        raise SystemExit("this reboots the phone; re-run with --yes")
    adb(["reboot"], serial=serial)
    print("reboot sent")


def main():
    p = argparse.ArgumentParser(description=__doc__,
                                formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--serial")
    sub = p.add_subparsers(dest="cmd", required=True)

    t = sub.add_parser("text", help="safe path: custom text via sublcd")
    t.add_argument("line1")
    t.add_argument("--title", default=None)
    t.add_argument("--bottom", default=None)
    t.add_argument("--dur", type=float, default=10.0, help="seconds on screen")
    t.set_defaults(func=cmd_text)

    i = sub.add_parser("image", help="raw path: 128x36 image into the framebuffer")
    i.add_argument("path")
    i.add_argument("--invert", action="store_true")
    i.add_argument("--no-dither", action="store_true")
    i.add_argument("--hold", type=int, default=10, help="seconds before blanking (0=stay on)")
    i.add_argument("--force", action="store_true",
                   help="required when the stock service already owns the buffer")
    i.set_defaults(func=cmd_image)

    o = sub.add_parser("off", help="cancel sub-LCD notifications")
    o.set_defaults(func=cmd_off)

    s = sub.add_parser("status", help="dumpsys subdisplay + lid state")
    s.set_defaults(func=cmd_status)

    r = sub.add_parser("restore", help="reboot to restore the stock clock")
    r.add_argument("--yes", action="store_true")
    r.set_defaults(func=cmd_restore)

    a = p.parse_args()
    if a.cmd == "image":
        serial = pick_serial(a.serial)
        if stock_attached(serial) and not a.force:
            raise SystemExit(
                "the stock sub-LCD service already owns the HAL buffer.\n"
                "Raw drawing will freeze the stock clock until a reboot.\n"
                "Re-run with --force if that is acceptable.")
    a.func(a)


if __name__ == "__main__":
    main()
