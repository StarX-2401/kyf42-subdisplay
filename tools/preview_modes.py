import subprocess
import sys

sys.path.insert(0, 'tools')
from play_video import build_filter, ffmpeg_exe, W, H

video = 'badapple.mp4'
t = 12.0
for mode in ('fit', 'crop', 'stretch'):
    cmd = [ffmpeg_exe(), '-hide_banner', '-loglevel', 'error', '-ss', str(t), '-i', video,
           '-frames:v', '1', '-vf', build_filter(mode, 12), '-f', 'rawvideo',
           '-pix_fmt', 'gray', '-']
    out = subprocess.run(cmd, capture_output=True).stdout
    if len(out) < W * H:
        print(mode, 'no frame', len(out))
        continue
    print('===', mode)
    for y in range(H):
        row = out[y * W:(y + 1) * W]
        print(''.join('#' if v > 110 else ('.' if v > 40 else ' ') for v in row))
