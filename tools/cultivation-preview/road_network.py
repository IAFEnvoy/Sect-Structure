"""Render a county road survey. Run with the directory containing maps.csv, nodes.csv and roads.csv."""
import argparse
import csv
from collections import Counter, defaultdict
from pathlib import Path

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib import font_manager
from matplotlib.collections import LineCollection
from matplotlib.lines import Line2D
from matplotlib.patches import Patch, Rectangle
from matplotlib.ticker import MaxNLocator


def rows(path):
    with path.open(encoding="utf-8", newline="") as stream:
        return list(csv.DictReader(stream))


def load(folder):
    nodes = {int(r["id"]): (int(r["x"]), int(r["z"]), r["type"])
             for r in rows(folder / "nodes.csv")}
    paths = defaultdict(list)
    for row in rows(folder / "roads.csv"):
        edge = int(row["from_id"]), int(row["to_id"])
        paths[edge].append([(int(row["x1"]), int(row["z1"])), (int(row["x2"]), int(row["z2"]))])
    return nodes, paths, rows(folder / "maps.csv")


STYLES = {
    "county": ("s", "#273b40", "县城"),
    "fork": ("o", "#db7230", "规划分叉点"),
    "junction": ("D", "#8266a1", "道路交汇点"),
}


def bounds(row):
    left, top, step, width, height = (int(row[k]) for k in ("x", "z", "step", "width", "height"))
    return left, left + step * width, top, top + step * height


def draw(folder, nodes, paths, maps, row, dpi):
    zoom = row["map"] == "fork"
    left, right, top, bottom = bounds(row)
    center = (left + right) / 2, (top + bottom) / 2
    focus = next((k for k, (x, z, kind) in nodes.items()
                  if kind == "fork" and (x, z) == center), None) if zoom else None
    degree = Counter(node for edge in paths for node in edge)
    fig, ax = plt.subplots(figsize=(10.8, 8.8) if zoom else (12.2, 12.6))
    fig.set_facecolor("#faf9f4")
    fig.subplots_adjust(left=.077, right=.966, top=.89, bottom=.105)
    ax.imshow(plt.imread(folder / (row["map"] + "-terrain.png")), extent=(left, right, bottom, top),
              origin="upper", interpolation="none")
    for highlighted in (False, True):
        lines = [s for edge, parts in paths.items() if (focus in edge) == highlighted for s in parts]
        ax.add_collection(LineCollection(lines, colors="#994626" if highlighted else "#49585a",
                                        linewidths=2.8 if highlighted else (1.65 if zoom else .95),
                                        capstyle="round", joinstyle="round", zorder=3))
    for kind, (marker, color, _) in STYLES.items():
        points = [(x, z) for key, (x, z, t) in nodes.items() if t == kind
                  and (t != "junction" or degree[key] >= 3) and left <= x <= right and top <= z <= bottom]
        if points:
            x, z = zip(*points)
            ax.scatter(x, z, s=(58 if zoom else 18) if kind == "county" else (70 if zoom else 22),
                       c=color, marker=marker, edgecolor="#fffdf4", linewidth=.8 if zoom else .5, zorder=4)
    if focus is not None:
        ax.annotate(f"三岔口  ({center[0]:.0f}, {center[1]:.0f})", xy=center, xytext=(36, 39),
                    textcoords="offset points", fontsize=11, color="#592f21", zorder=6,
                    bbox=dict(facecolor="#fff9ee", edgecolor="#b99d84", pad=5),
                    arrowprops=dict(arrowstyle="-", color="#87573b"))
    if not zoom:
        detail = next((m for m in maps if m["map"] == "fork"), None)
        if detail:
            x0, x1, z0, z1 = bounds(detail)
            ax.add_patch(Rectangle((x0, z0), x1-x0, z1-z0, fill=False, edgecolor="#9d482b",
                                   linewidth=1.4, linestyle="--", zorder=5))
    ax.set(xlim=(left, right), ylim=(bottom, top), aspect="equal", xlabel="X（格）", ylabel="Z（格）")
    ax.tick_params(colors="#5a6968", labelsize=9, length=3)
    ax.xaxis.set_major_locator(MaxNLocator(7))
    ax.yaxis.set_major_locator(MaxNLocator(8))
    for spine in ax.spines.values():
        spine.set_edgecolor("#acb2a9")
    fig.text(.078, .963, "共用路段与三岔口" if zoom else "灵域县城道路粗规划", fontsize=23, weight="bold", color="#283c40")
    subtitle = ("实档核对的三岔口 · 赭色为相接的三条粗规划边" if zoom else
                f"{sum(t == 'county' for _, _, t in nodes.values())} 座县城 · {len(paths)} 条物理边 · 虚线框为局部图范围")
    fig.text(.08, .925, subtitle + "     种子 " + row["seed"], fontsize=10.5, color="#49595c")
    legend = [Line2D([], [], marker=m, markerfacecolor=c, markeredgecolor="white", color="none", label=label)
              for m, c, label in STYLES.values()]
    legend += [Patch(facecolor=c, label=label) for c, label in
               [("#e8ebd9", "平地"), ("#d2c7a9", "山地"), ("#87b9c5", "河湖"), ("#afccd1", "海域")]]
    fig.legend(handles=legend, loc="lower center", ncol=len(legend), frameon=False, fontsize=10,
               handlelength=1.3, columnspacing=1.6, bbox_to_anchor=(.5, .015))
    for extension in ("svg", "png"):
        fig.savefig(folder / f"{row['map']}-roads.{extension}", dpi=dpi, facecolor=fig.get_facecolor())
    plt.close(fig)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("survey", type=Path)
    parser.add_argument("--dpi", type=int, default=360, help="PNG resolution (default 360 dpi)")
    args = parser.parse_args()
    folder = args.survey
    plt.rcParams["font.family"] = ["Microsoft YaHei", "Noto Sans CJK SC", "DejaVu Sans"]
    available = {font.name for font in font_manager.fontManager.ttflist}
    plt.rcParams["font.family"] = [f for f in plt.rcParams["font.family"] if f in available]
    nodes, paths, maps = load(folder)
    for row in maps:
        if row["map"] in ("continent", "fork"):
            draw(folder, nodes, paths, maps, row, args.dpi)


if __name__ == "__main__":
    main()
