import subprocess
import sys

sys.path.insert(0, 'tools')
from play_video import build_filter, ffmpeg_exe, W, H

video = 'badapple.mp4'
cmd = [ffmpeg_exe(), '-hide_banner', '-loglevel', 'error', '-i', video,
       '-vf', 'fps=1,' + build_filter('fit', 1).split(',', 1)[1],
       '-f', 'rawvideo', '-pix_fmt', 'gray', '-']
p = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
means = []
i = 0
while True:
    buf = p.stdout.read(W * H)
    if len(buf) < W * H:
        break
    mean = sum(buf) / len(buf)
    lit = sum(1 for v in buf if v > 110) / len(buf)
    means.append((mean, lit))
    i += 1
p.wait()
print('frames', len(means))
tot_mean = sum(m for m, _ in means) / len(means)
tot_lit = sum(l for _, l in means) / len(means)
print('mean luma %.1f, mean lit fraction %.2f' % (tot_mean, tot_lit))
bright = sum(1 for m, _ in means if m > 128)
print('frames with luma>128: %d / %d' % (bright, len(means)))
for t in (0, 10, 30, 60, 100, 150, 200, 225):
    if t < len(means):
        print(t, 'mean %.0f lit %.2f' % means[t])
