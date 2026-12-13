# 山地宗门调试数据

固定种子 `5199145417872916283`。本目录根部是优化前那张调试总览图对应的数据；`after/` 是整形下放、院落搜索和寻路优化后的快照。两版用相同种子和起点，但路网和院落结果不保证逐格一致。

| 文件 | 内容 |
| --- | --- |
| `phase-0-grid.json.gz` | Phase 0 的 529×529 纯噪声地形、规划水位及可整形的小丘 |
| `fixture-grid.json.gz` | Phase 1–6 共用的 209×209 地形缓存 |
| `fixture-phases.json.gz` | 峰位候选与评分、粗路网、可建台地和兴趣点、分层路线、交叉、施工后的建筑和保留路网、预算 |
| `fixture-earthworks.json.gz` / `fixture-roadworks.json.gz` | 台地、挡墙、路面、桥隧等按材质角色分组的施工区间 |
| `campus-mountain_sect*.json.gz` | 生产配置的主起点、分区、旋转后的建筑包围盒、植被和施工区间；不是 Phase 1–6 固定夹具 |
| `campus-mountain_sect*-timings.csv` | 每段墙钟耗时，单位为纳秒；`attempt=0` 是共用地形缓存，`phase=-1` 是其他测试内开销，不算入 Phase 0–6 |
| `summary.json` | 从两套快照和 CSV 汇总的数量、体量、长度、分层分布及计时 |

Gzip 文件展开后顶层为 `version`、`seed`（字符串，避免 64 位种子精度丢失）、`blocksPerPixel` 和 `data`。`height[z][x]` / `water[z][x]` 以 `origin=[X,Z]` 为原点、`cell`（4 格）为间距，水位 `-65` 表示该样本无水。`clearable` 数组元素为 `[世界X, 世界Z, 估算方块数]`。坐标为 `[X,Y,Z]`，路线点追加 `layer`（`GROUND`、`BRIDGE`、`TUNNEL`）。包围盒为 `[minX,minY,minZ,maxX,maxY,maxZ]`；施工区间为 `[X,Z,lowY,highY]`，包含上下边界。`budgets` 存 `[估算用量, 硬上限]`；`FIT_*` 施工区间不表示实机逐块写入数。`crossings` 是允许分层通过的逐列采样，不代表独立立交数量；最终实际路网看 `builtRoutes`。

从仓库根目录运行 `gradlew.bat runGameTestServer "-PgameTests=sect:mountain_*"` 可在 `build/selected-gametests/mountain-views/` 重新生成调试图和数据。只测生产配置规划用 `"-PgameTests=sect:mountain_campus_*"`；不含实机区块生成、网络传送和渲染。

## Manim 数据入口

```python
from pathlib import Path
import gzip
import json

root = Path("research/mountain-sect-data")  # 原图；新版改成 root / "after"
with gzip.open(root / "fixture-phases.json.gz", "rt", encoding="utf-8") as f:
    snapshot = json.load(f)
phases = snapshot["data"]
ox, oz = phases["origin"]
scale = 1 / 100

def scene_point(p, height_origin=150):
    x, y, z, *_ = p
    return ((x - ox) * scale, (oz - z) * scale, (y - height_origin) * scale)

# 俯视场景取前两维；立体剖面保留最后一维的海拔。
paths = [[scene_point(p) for p in r["path"]] for r in phases["builtRoutes"]]
```

原调试 PNG 对固定夹具的像素坐标为 `floor((X-ox)/blocksPerPixel), floor((Z-oz)/blocksPerPixel)`；Manim 的屏幕 Y 轴向上，所以示例使用 `oz-Z`。
