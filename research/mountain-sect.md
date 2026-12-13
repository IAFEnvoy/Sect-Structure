# 山地宗门结构生成系统 —— 实现规格说明

## 0. 任务与硬约束

**目标**：在当前模组中实现一个大型山地宗门结构的生成系统，包含主殿、多峰建筑、公用设施（洞府/广场/瞭望台等）、分级道路网（含桥梁与隧道），并适配自定义 `ChunkGenerator` 产生的地形。

**必须遵守的硬约束**：

1. **不得调用 `getHeight` / `getHeightmap` / 任何需要 `ChunkAccess`、`LevelReader`、`World` 的高度查询来驱动规划**。原版结构大小有限，本结构必须"先规划、后生成"，规划阶段的一切地形数据只能来自**噪声密度函数的直接采样**（纯函数，不触发区块加载）。若自定义 ChunkGenerator 暴露了噪声配置（`NoiseConfig` / `DensityFunction` / `NoiseChunk`），用它；否则在规划开始时对本维度噪声参数做一次**快照**，全程复用同一快照，保证规划域与运行域一致。
2. **规划域与生成域可能不一致**。规划阶段以同一份**高度缓存**为地形依据，只定选址、层级、连接、施工包络和预算，不做实际地表精算。落块阶段允许在当前施工区块内逐列测实际承托与净空，按预留预算局部削填或跳过不合适的施工；不能读取邻区块、扩大包络、重选峰或全局重寻路。
3. **地形整形是有限预算**，规划阶段分配，生成阶段不得超支。
4. 道路必须支持**地面 / 桥梁 / 隧道**三种层，且允许不同级别的道路在 `(x,z)` 上立体交叉。

---

## 1. 总架构与数据结构

### 1.1 流水线总览

```
Phase 0  噪声地形视图构建（纯噪声，无区块加载）
Phase 1  峰候选生成 → 联合选择（形态 vs 连接代价 vs 整形成本）
Phase 2  路网拓扑规划 + 道路分级
Phase 3  兴趣点放置（沿路网骨架）
Phase 4  分层 A* 寻路（主路 → 支路 → 小径，逐级执行）
Phase 5  地形整形执行（填/挖/删小山）+ 建筑放置
Phase 6  道路铺装、桥梁/隧道结构生成、平滑收尾
```

**不要串行贪心**：Phase 1 的选择必须用到 Phase 2 的连接代价估计（用简化成本近似，不必精确寻路）。Phase 3 必须依赖 Phase 2 的结果，而不是反过来。

### 1.2 核心数据结构

```
TerrainView {
    int originX, originZ;          // 规划域左上角
    int sizeX, sizeZ;              // 规划域尺寸（建议覆盖宗门最大范围 + 32 格边距）
    int cellSize;                  // 采样步长，建议 4（4x4 格一个采样）
    int[] height;                  // 采样高度图，索引 = lx + lz * sizeX
    float[] slope;                 // 坡度（相邻采样点最大高差 / cellSize）
    float[] erosion;               // 若噪声配置有 erosion，采样之；否则用局部高差方差代替
    float[] clearanceCost;         // 清除该点所需体积估计（用于识别小山脉）
    // 构建时由 NoiseSnapshot 填充，不持有采样器
}

TerrainView.sample(int x, int z) -> int   // 双线性插值回查，规划阶段唯一高度来源
NoiseSnapshot.sampleHeight(int x, int z) // 直接采样的纯噪声参考值，仅用来校验 Phase 0

Node {
    enum Type { MAIN_HALL, PEAK, POI, JUNCTION }
    Vec3i pos;                     // 逻辑位置（基座中心）
    float formScore;               // 形态得分（峰用；其它类型为 0）
    float shapeCost;               // 整形成本
    float residualPeakScore;       // 削平后残余峰感（峰用）
    int footprintRadius;           // 建筑基底半径
}

Edge {
    enum Grade { MAIN, BRANCH, TRAIL }
    Node a, b;
    List<PathPoint> path;          // 寻路结果
    float cost;
}

PathPoint {
    int x, y, z;
    enum Layer { GROUND, BRIDGE, TUNNEL }
    Grade grade;
}
```

---

## 2. Phase 0：噪声地形视图构建

**输入**：维度种子、噪声配置快照、规划域范围。
**输出**：`TerrainView`（全部字段填充完毕）。

**步骤**：

1. **绑定噪声源**：`noise = new NoiseSnapshot(chunkGenerator, randomState)`。它持有有种子的噪声路由，不访问区块。
2. **批量采样**：`TerrainView` 构建时用 `noise.sampleGrid` 按 4 格间隔采二维地形，将高度、水位和侵蚀写入数组。采样器不随视图保留，后续阶段只查缓存或插值。
3. **坡度**：`slope[i] = max(|h[i] - h[left]|, |h[i] - h[right]|, |h[i] - h[up]|, |h[i] - h[down]|) / cellSize`。
4. **侵蚀/起伏**：若 `noise` 暴露 erosion 通道则直接采样；否则用 `slope` 的 3x3 邻域方差作为替代。
5. **清除成本**：对每个采样点，计算"把它压到周围局部基准面所需的体积"：
   `clearanceCost[i] = max(0, h[i] - localBase[i]) * cellArea`，其中 `localBase[i]` 是该点 5x5 邻域内中位数高度。仅当该点高于 `localBase + 2` 且连通体量（高于基准面的连通采样点数）小于阈值时，`clearanceCost` 才计入"可清除小山脉"候选集。

**注意**：Phase 0 全程不得触碰 `Level` 对象。若环境 API 强制要求 `LevelReader`，用一个**只读噪声代理**替代。

---

## 3. Phase 1：峰候选生成与联合选择

**目标**：选出 N 个峰（N 由宗门规模配置，如 5~9），同时保证峰之间"好连路"。**不能**只按高度选。

### 3.1 峰候选生成

在 `TerrainView.height` 上找局部极大值（比 5x5 邻域内所有点都高）。对每个局部极大值：

- **滤除**：若 `slope` 在该点 3x3 邻域均值 > `slopeMax`（如 3.0），说明峰顶过尖，削平后无空间，**直接丢弃**（这就是"削完没地方放"的前置过滤）。
- **滤除**：若该点 `clearanceCost` 落在"可清除小山脉"集合内，丢弃（小山脉不能当峰）。

对保留的候选点计算：

```
formScore        = 归一化高度 + w1 * (1 - 归一化slope) + w2 * erosion值（低侵蚀加分）
footprintRadius  = 该点周围 slope < slopeThreshold 的连通区域半径
shapeCost        = 把 footprintRadius 内压到目标台地高度的体积（填方 + 挖方总量）
residualPeakScore= 削平后，基底外围 1.5*footprintRadius 内仍高于台地高度的体积 / 原始体积
```

**丢弃条件**：`residualPeakScore < residualMin`（如 0.25）——即削平后峰感丢失。这是"削太少没峰感、削太多没空间"两难的核心解法：**在候选阶段就用残余峰感过滤，而不是选完再发现**。

### 3.2 连接代价的简化估计

对任意两个峰候选 `a, b`，用**A* 在 TerrainView 上做粗略寻路**（只用 4 格采样点，成本 = 水平距离 + 坡度权重 × 高差），得到 `connectCost(a,b)`。这是近似值，不生成路径，只用于选择阶段。

### 3.3 联合选择

从候选集合中选 N 个峰，使目标函数最大：

```
Objective(S) = Σ_{p∈S} (formScore(p) * wForm
                        - shapeCost(p) * wShape
                        + residualPeakScore(p) * wResidual)
             - Σ_{p,q∈S} connectCost(p,q) * wConnect
```

**算法**：贪心初始化（选 formScore 最高）+ 模拟退火 / 局部替换（每次尝试替换一个峰，接受目标函数提升的替换，以温度概率接受小幅退化）。迭代 500~2000 次即可收敛。

**主殿位置**：从选中峰中选 `formScore - shapeCost` 最高者，或额外要求主殿位于宗门几何中心附近的峰。主殿所在的峰 `footprintRadius` 加权放大 1.3 倍。

---

## 4. Phase 2：路网拓扑 + 分级

**输入**：选中的峰集合 + 主殿。

1. **主路骨架**：对峰集合 + 主殿建**最小生成树**（边权用 `connectCost`）。主路 = MST 的所有边。若 MST 中有边 `connectCost` 超过阈值（如水平距离 > 200 格且平均坡度 > 2），将该边降级为支路，并尝试用"中间节点"补齐（在 TerrainView 上找鞍部/平缓点插入）。
2. **道路分级定义**：

```
Grade.MAIN   : 宽 5~7，连接主殿↔峰、峰↔峰（MST 边）
Grade.BRANCH : 宽 3~5，连接峰↔广场/洞府群/瞭望台
Grade.TRAIL  : 宽 1~2，连接单个兴趣点到最近的主/支路节点
```

3. **分级在寻路前确定**，因为级别决定 A* 成本函数（见 Phase 4）。级别一旦确定，寻路阶段不得改变级别。

---

## 5. Phase 3：兴趣点放置

**不要先放兴趣点再连路**。改为：

1. 沿每条主路/支路的**采样路径**（MST 边上的粗略路径）每隔 `poiSpacing`（如 32 格）取一个候选点。
2. 对每个候选点，在 TerrainView 上向两侧偏移（垂直于路径方向）搜索 `poiSearchRadius`（如 16 格）范围内的点，满足：
   - 坡度 < `poiSlopeMax`
   - 整形成本 < `poiShapeBudget`
   - 不在其他建筑基底内
   - 若是洞府，要求该点附近有坡面（坡向朝路）
3. 选 `shapeCost` 最低的偏移点作为兴趣点。记录它到路径上最近节点的连接。

兴趣点天然靠近主路，Phase 4 的支路/小径会很短，不会"乱"。

---

## 6. Phase 4：分层 A* 寻路

**逐级执行**：先所有 MAIN，再所有 BRANCH，最后所有 TRAIL。高级别道路先占用空间，低级别寻路时把已生成的高级道路标记为**可穿越但不可占用**（通过 Layer 区分实现立体交叉）。

### 6.1 节点状态与层

A* 节点状态 = `(x, z, layer)`，`layer ∈ {GROUND, BRIDGE, TUNNEL}`。

- **GROUND**：`y = TerrainView.sample(x, z)`。
- **BRIDGE**：`y` 可高于地面，上限 `groundY + maxBridgeHeight`（如 +24）。
- **TUNNEL**：`y` 低于地面，下限 `groundY - maxTunnelDepth`（如 -16），且要求 `y < groundY - 2`。

**层间切换**：GROUND ↔ BRIDGE 只能在"引道"上切换（连续 `rampLength` 格内每步 y 变化 ≤ 1）；GROUND ↔ TUNNEL 同理。切换有额外成本 `layerSwitchPenalty`（MAIN 大，TRAIL 小）。

### 6.2 成本函数（按级别不同权重）

```
stepCost(from, to, grade) =
      horizontalDist(from, to) * wDist[grade]
    + |Δy| * wSlope[grade] * slopePenalty(|Δy|)
    + terrainPenalty(to, grade)
    + layerSwitchPenalty (若 layer 变化)
    + existingRoadPenalty (若 to 与已生成的高级道路在 (x,z,y) 冲突)

其中：
  slopePenalty(Δy) = 1           若 |Δy| ≤ 1
                   = 10          若 |Δy| = 2
                   = ∞（不可通行）若 |Δy| ≥ 3
  terrainPenalty   = 若 to 落在水面/岩浆/陡崖，加权；MAIN 权重最高
  existingRoadPenalty = 若 to 与高级道路同层同格 → ∞；若不同层且垂直距离 < 4 → 加权（防穿模）
```

**分级权重建议**（可调）：

| Grade | wDist | wSlope | maxBridgeHeight | maxTunnelDepth | layerSwitchPenalty |
|---|---|---|---|---|---|
| MAIN | 1.0 | 8.0 | 32 | 24 | 50 |
| BRANCH | 1.0 | 4.0 | 16 | 16 | 20 |
| TRAIL | 1.0 | 1.5 | 8 | 8 | 5 |

这样主路会主动绕远走缓坡/鞍部，小径会就近直爬，视觉主次分明。

### 6.3 立体交叉

- 若 TRAIL 从山腰横跨山谷，而山谷已有 MAIN 地面路：TRAIL 的 BRIDGE 层节点与 MAIN 的 GROUND 层节点在 `(x,z)` 相同但 `y` 不同，A* 允许通过，最终生成时 BRANCH/TRAIL 在交叉处架桥，桥面高于 MAIN 至少 4 格（满足玩家通行高度）。
- 若 MAIN 穿山，TUNNEL 层节点与地表的 BRANCH 交叉同理。

### 6.4 路径平滑

A* 输出的是格点折线。用**Catmull-Rom 样条**或二次贝塞尔对路径做平滑（每 3~5 个点取控制点），然后重新采样为连续的 `PathPoint` 序列，保证相邻点 `|Δy| ≤ 1`（否则在平滑后插入过渡点）。平滑后再检查一次与已生成道路的冲突，冲突则以未平滑版本回退。

---

## 7. Phase 5：地形整形执行 + 建筑放置

**先执行整形，再放建筑**。

### 7.1 整形规则

对每个 Node（主殿/峰/兴趣点）：

1. 以 `pos` 为中心、`footprintRadius` 为半径，在 TerrainView 上计算目标台地高度 `platformY`：
   - 主殿：`platformY = 该区域高度中位数`（不是最高点）。
   - 峰：`platformY = 候选阶段计算的目标台地高度`（由 residualPeakScore 反推）。
   - 兴趣点：`platformY = 该点 TerrainView 高度`（几乎不整形）。
2. **阶梯式台地**：基底范围做平台，外围 `1.2 * footprintRadius` 范围做 1~2 级过渡台地（每级高差 2~3 格），过渡台地与原始地形之间做斜坡填充。这保证"削完还有峰感"。
3. **填方/挖方统一**：低于 `platformY` 的填，高于的挖。挖方量不得超过 Phase 1 分配的 `shapeCost` 预算；若执行时发现超支，以预算为准，缩小 footprint 或降低台地高度。
4. **小山脉清除**：Phase 0 标记的"可清除"凸起，若挡在 MAIN 路径上，用**缓坡渐变**把它降到周边基准面（不是一刀切平），渐变半径 ≥ 8 格。

### 7.2 建筑放置

建筑放置时**只查 TerrainView 缓存**，不重新采样噪声。基底对齐 `platformY`，若建筑有下沉部分（如地宫、洞府），向地下延伸时同样受 `maxTunnelDepth` 约束。

---

## 8. Phase 6：道路铺装与立体结构

对每条 Edge 的 `path`：

1. **GROUND 段**：沿路径铺路面。路面 `y = TerrainView.sample(x,z)`，若路径点 `y` 与地形差 > 1，做路基填充（下方填实心方块）或切削。
2. **BRIDGE 段**：桥面沿 `path.y` 铺设。每隔 `pierSpacing`（如 6 格）向下生成桥墩直到 `TerrainView.sample(x,z)`。桥面两侧生成护栏（宽度 ≥ 3 时）。桥头做引道，保证 `|Δy| ≤ 1`。
3. **TUNNEL 段**：沿路径挖出隧道断面（高度 ≥ 3，宽度 = 路宽 + 1），内壁做衬砌，出入口做门洞，保证与地表连通。
4. **交叉处理**：若某 `PathPoint` 与其他道路同 `(x,z)` 不同 `layer`，在低层道路的该位置上方/下方生成支撑结构（桥墩或隧道顶），并保证两层垂直间距 ≥ 4。
5. **宽度**：按 Grade 决定路面宽度，中心线沿 `path`，向两侧扩展。扩展时若遇到陡坡，优先在低侧填方、高侧挖方，保持路面水平。

---

## 9. 关键接口与防错清单

Agent 实现时必须保证：

- [ ] 规划阶段所有地形查询走 `TerrainView` / `NoiseSnapshot`，**确认规划调用链没有真实区块读取**；落块在施工包络内可逐列拟合。
- [ ] `NoiseSnapshot` 在 Phase 0 创建一次，后续规划和施工包络估算复用同一份高度缓存。
- [ ] 生成阶段落方块前，先查 `TerrainView.sample`，与实际地形不一致时**以缓存为准**做整形，禁止二次探测噪声。
- [ ] 整形预算在 Phase 1 分配；按原施工区间与局部拟合的最坏用量预留，实际写入不得突破。
- [ ] 道路分级在 Phase 2 确定，Phase 4 寻路时只读不改。
- [ ] A* 的 `|Δy| ≥ 3` 必须不可通行（这是防"乱路"的硬约束）。
- [ ] 立体交叉的垂直间距 ≥ 4 格。
- [ ] 峰候选必须通过 `slope` 过滤 + `residualPeakScore` 过滤，两者缺一不可。
- [ ] 兴趣点在 Phase 2 之后放置，不能反过来。
- [ ] 路径平滑后必须重新校验冲突与 `|Δy| ≤ 1`。

---

## 10. 验收与调试

**验收标准**：

1. 主殿不必然在最高点，但位于选中峰中综合得分最高者；主殿周围至少 60% 的基底面积为人工台地。
2. 任意两峰之间主路存在，且主路路径上 `|Δy| ≥ 3` 的步数为 0（桥梁引道除外，引道 `|Δy| ≤ 1`）。
3. 存在至少一处主路与支路/小径的立体交叉（桥或隧道），交叉处两层垂直间距 ≥ 4。
4. 兴趣点到最近主/支路节点的路径长度 ≤ `poiSearchRadius * 2`。
5. 地形整形总挖方量 ≤ Phase 1 分配预算。
6. 规划阶段无任何区块加载（可用 profiler 验证：Phase 0~4 期间 `ChunkAccess` 加载数为 0）。

**调试建议**：

- 生成一张**俯视调试图**（文本或图片）：标出峰候选（灰）、选中峰（红）、主路（粗蓝）、支路（绿）、小径（黄）、兴趣点（橙）、可清除小山脉（紫）。在 Phase 2 结束和 Phase 4 结束各输出一次，对比拓扑与寻路结果。
- 生成一张**侧视剖面图**（沿主路骨架展开），标出地面层/桥梁层/隧道层的切换点，用于检查立体交叉是否合理。
- 对每个峰输出 `formScore / shapeCost / residualPeakScore / connectCost` 表格，便于调参。
