"""Draw saved sect starts on a north-up Pillow map in half-open block coordinates."""
import csv
import math

TIERS = {
    "small": ("S", "#eff8e8", 6),
    "medium": ("M", "#65dde9", 8),
    "large": ("L", "#ffc364", 10),
    "enormous": ("E", "#ef7078", 15),
}
OUTLINE = "#20333a"


def draw_symbol(draw, x, y, tier):
    _, color, r = TIERS[tier]
    box = x - r, y - r, x + r, y + r
    if tier == "small":
        draw.ellipse(box, fill=color, outline=OUTLINE, width=2)
    elif tier == "medium":
        draw.polygon([(x, y - r), (x + r, y), (x, y + r), (x - r, y)], fill=color, outline=OUTLINE, width=2)
    elif tier == "large":
        draw.rectangle(box, fill=color, outline=OUTLINE, width=2)
    else:
        points = []
        for i in range(10):
            a = i * math.pi / 5 - math.pi / 2
            radius = r if i % 2 == 0 else r * 0.47
            points.append((x + radius * math.cos(a), y + radius * math.sin(a)))
        draw.polygon(points, fill=color, outline=OUTLINE, width=2)


def draw_starts(draw, csv_path, bounds, frame):
    left, top, right, bottom = frame
    xmin, zmin, xmax, zmax = bounds
    counts = dict.fromkeys(TIERS, 0)
    with open(csv_path, newline="", encoding="utf-8") as f:
        rows = list(csv.DictReader(f))
    for row in sorted(rows, key=lambda r: list(TIERS).index(r["type"])):
        x, z = int(row["block_x"]), int(row["block_z"])
        if xmin <= x < xmax and zmin <= z < zmax:
            px = left + (x - xmin) / (xmax - xmin) * (right - left)
            py = top + (z - zmin) / (zmax - zmin) * (bottom - top)
            draw_symbol(draw, round(px), round(py), row["type"])
            counts[row["type"]] += 1
    return counts
