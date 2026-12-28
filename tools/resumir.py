import re
import statistics
import subprocess
import sys
from pathlib import Path

WIDTH, HEIGHT = 54, 117


def frames(video):
    probe = subprocess.run(
        ["ffprobe", "-v", "error", "-select_streams", "v", "-show_entries", "frame=pts_time", "-of", "csv=p=0", video],
        capture_output=True, text=True, check=True,
    )
    times = [float(line.strip(",")) for line in probe.stdout.split() if line.strip(",")]
    raw = subprocess.run(
        ["ffmpeg", "-v", "error", "-i", video, "-fps_mode", "passthrough", "-vf", f"scale={WIDTH}:{HEIGHT}", "-f", "rawvideo", "-pix_fmt", "gray", "-"],
        capture_output=True, check=True,
    ).stdout
    size = WIDTH * HEIGHT
    images = [raw[i:i + size] for i in range(0, len(raw), size)]
    return list(zip(times, images))


def difference(a, b):
    skip = WIDTH * 6
    return sum(abs(x - y) for x, y in zip(a[skip:], b[skip:])) / (len(a) - skip)


def opening(video):
    items = frames(video)
    first, last = items[0][1], items[-1][1]
    start = next(t for t, image in items if difference(image, first) > 2)
    ready = items[-1][0]
    for t, image in reversed(items):
        if difference(image, last) > 1.0:
            break
        ready = t
    return round((ready - start) * 1000)


folder = Path(sys.argv[1])
videos = sorted(folder.glob("abertura-*.mp4"))
values = [opening(str(video)) for video in videos]
totals = [int(value) for value in re.findall(r"TotalTime: (\d+)", (folder / "abertura.txt").read_text())]
print("lista visivel (ms)", values, "mediana", statistics.median(values))
print("primeiro quadro (ms)", totals, "mediana", statistics.median(totals))
for name in ("lista", "conversa"):
    text = (folder / f"memoria-{name}.txt").read_text()
    print("memoria", name, "MB", round(int(re.search(r"TOTAL PSS:\s+(\d+)", text).group(1)) / 1024))
for line in (folder / "quadros.txt").read_text().splitlines():
    if re.match(r"(Total frames|Janky frames|50th|90th|95th|99th|Number Missed)", line):
        print(line)
