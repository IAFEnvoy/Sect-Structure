# 灵域生成算法

灵域（`sect:cultivation`）从世界种子和生成器配置推导板块、大陆、界域与聚落，再由 Minecraft 按需生成区块。同一种子与配置下，先探索哪一侧都能得到同一套地理结果。下面按生成所依赖的数据，从世界尺度讲到方块尺度。[维度配置](../src/main/resources/data/sect/dimension/cultivation.json)

## 1. 世界尺度 · 板块与大陆中心

把世界划成索引网格，每格用种子独立抽取一批泊松分布的候选点，再按随机优先级淘汰距离过近的点（Matérn II）。每个留下的点是一个大陆中心，原点附近另保留固定中心。按最近中心划出 Voronoi 板块，邻陆中心的垂直平分线构成板块边界。板块面积参与决定大陆大小和界域数量，陆地和离岸岛的外包范围还要为相邻大陆留出海域。[板块布点](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/ContinentPlates.java)

## 2. 大陆尺度 · 海岸、离岸岛和山河骨架

将多个椭圆陆块平滑合并，用椭圆切出海湾，再叠加多层二维 Simplex 噪声，得到起伏的海岸线。沿不同方位在岸外试放离岸岛，检查与陆地和其他岛的间距。近海贴岸，剩余的包络内海域归为远海，无尽海位于大陆和岛群的外围包络之外。三者的典型海床高度分别为 Y=30～50、Y≈10、Y≈−32，并在边界平滑过渡。[大陆轮廓](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/MainlandShape.java) · [大陆计划](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/CultivationRealmPlan.java)

中央主山脊贯穿大陆，另外在陆内分散选取副山脉的位置。根据界域数量尝试放置 1～7 条副山脉，优先选择离海岸和已有山带较远的地点。每条山带有独立的走向、长度和鞍部，两端逐渐变低。低地的局部圆丘由两层噪声控制，分别决定小山出现的区域和具体轮廓，最多抬高 34 格。[山脉](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/ContinentMountains.java) · [地表起伏](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/CultivationRealmRelief.java)

## 3. 界域尺度 · 地形加权划界

在大陆粗网格上用**最远点采样**分散选取界域起点，每次挑离现有起点最远的候选。各起点再用优先队列向外扩张，地势起伏和横跨低地走廊会增加代价。扩张方向越过主脊或副脊时，按脊顶高度额外计入最多 11 个网格步长的代价，因此边界更容易沿山脊延伸，跨山的位置则倾向于低鞍。普通、冰雪、荒漠和禁地主题由种子分配，禁地扩张代价更高。这次扩张给出初步地形和气候，用于估算径流。最终界域沿河网重新扩张，再用三次 B 样条圆滑禁地边界，靠近河道时优先沿河岸划分。舆图和区块生成共用这套边界。[界域网格](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/DomainGrid.java)

## 4. 地表尺度 · 高程、水体和群系

用不同尺度的 Simplex 噪声在骨架上叠加平原、丘陵和山地细节。取未切河的地表高程，在大陆上建立自适应粗网格，小大陆最细每 32 格取一点。海岸连通性决定哪些水域是海，哪些是已有的封闭湖。以这些水面为出口，用 **Priority-Flood** 找出洼地的溢流路径，再用 **D8** 为陆地格选出八邻域内下降坡度最大的流向。自上游向下游累加径流量，冰雪区产流较多、荒漠较少。按汇水量保留多个流域，沿每个流域的长路径取干流，侧向汇水区达到面积和长度阈值才形成支流。小湖仍由独立的选址规则生成。[流向与汇流累积](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/RiverDrainage.java)

河道在粗网格之间向附近谷底弯曲，再用相邻采样点多轮平滑 XZ 平面的折角。河源、汇流点和河口保持固定，水量越大，下游河面越宽。用同一批界域起点再扩张一次，逐条检测相邻网格点的连线是否穿过实际河道。横渡主河、支流使用同一规则。以界域网格步长计，跨河额外代价为 `7 + 0.8 × 河段下游半宽`，因此宽河比窄溪更容易成为边界。在两岸已有不同界域的地方，按河岸位置细化归属，减少界线错开河槽的现象。最后按定稿域界设置过境点，河边减少补造的山脊。[界域网格](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/DomainGrid.java)

用中心线和两侧河岸的较低地面约束水位，再把低处的约束传到下游。汇流点共用水位。局部陡坎沿水道向山体内挖出弧形缺口，落水柱靠着岩背，岩肩围住两侧，下游敞开接入水池。河口保持与河床接通的深槽，入海后短距离内逐渐展宽并融入陆架。区块按这套剖面切河床，在河岸逐渐恢复三维地形噪声。按界域主题、水陆状态、海拔和局部噪声确定各列群系。寒冰界域的河流和湖泊使用原版冻河 `minecraft:frozen_river`，封闭湖干岸使用积雪沙滩 `minecraft:snowy_beach`，其他界域的淡水使用 `minecraft:river`。近海按岸上界域、离岸距离和海床高度，选用原版冻洋、暖水海洋或深海。远海和无尽海使用各自的自定义群系。[陆地起伏](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/CultivationRealmRelief.java) · [水系](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/CultivationWaters.java) · [封闭湖识别](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/InlandLakes.java)

## 5. 聚落尺度 · 宗门与县城选址

从带种子偏移的结构网格取候选，按群系、地形和已有结构占地筛选。界域按距陆地重心的相对距离给宗门候选加权，大型和超大型再按界域分配名额。宗门候选以有最小间距的中心组织成簇，县城优先沿宗门簇外围分布，选址检查城内地坪、城门落脚处和结构避让。小型、中型宗门和县城用原版拼图连接模板。大型与超大型先定主轴和广场，再逐层扩展分区，尝试闭合环路，最后把分区交给各自的区块生成。[聚落选址](../src/main/java/com/iafenvoy/mxt/sect/world/structure/CultivationSettlements.java) · [县城选址](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountySiting.java) · [宗门布局](sect-worldgen-design.md)

## 6. 县际尺度 · 路网拓扑与道路细化

先为近邻县城在角平分线上试放 Y 形分叉，按共用段只计一次的成本与两条独立路线比较。将候选分叉点和县城放入 **Delaunay 三角剖分**，再补少量较长的近邻边。候选路线在 96 格网格上用 **A\*** 寻路。平原基础代价为 1，海面为 1.1，竹林和山地为 1.5，禁地陆地为 10。高海拔和陡坡另加惩罚，河流与湖泊代价更高，优先绕行。[路网构建](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadNetwork.java) · [粗寻路](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadCorridors.java)

优先保留能缩短绕行的边，并按实际折线删除近共线三角形的冗余道路。将陆路交点拆成路口、合并重叠路段后，检查割边并尝试加边成环，使路网尽量达到二边连通。细规划先用二次 Bézier 曲线圆顺粗折线，再切成共用接点的施工段。各段按实际地形拟合路面，道路端头对接实际城门。可落脚的水道或峡谷尝试架桥，宽水域用码头接渡线。贴壁段以谷侧路肩为假设路面，靠山侧切深达到 4 格时尝试抬成木栈道。无法施工的路段允许断开。[县城与道路细节](sect-city-road-design.md#县城原型)

## 7. 区块尺度 · 密度采样与落块

结构起点阶段即可直接采样地理计划，确定结构和道路分件的位置。随后原版区块管线生成群系，把地表基准高度换成三维密度，并叠加高山岩面细节和洞穴噪声。噪声阶段铺设规划水柱，地表规则铺表土，雕刻阶段保护规划河湖底和海床。海洋雕刻器在海床下开出扁椭球形的充水洞室，无尽海跳过结构起点与引用。装饰阶段按群系放置植被，并将模板、道路等分件写入其覆盖的区块。[区块生成器](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/CultivationRealmChunkGenerator.java) · [密度函数](../src/main/resources/data/sect/worldgen/density_function/cultivation_realm) · [海洋雕刻器](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/OceanWorldCarver.java)

## 各层生成一览

| 层级 | 算法 | 生成内容 |
| --- | --- | --- |
| 世界尺度 | 泊松布点、Matérn II 筛选、Voronoi 划分 | 大陆中心、板块边界、大陆尺度和界域数量 |
| 大陆尺度 | 椭圆合并与裁切、多层 Simplex 噪声、外围包络、分散选址与弯曲山脊 | 海岸线、离岸岛、近海与远海范围、无尽海边界、主脊、副山脉和低地走廊 |
| 界域尺度 | 最远点采样、按越脊高度加权的多源扩张 | 界域起点、初步地形和气候主题 |
| 地表尺度 | 多尺度 Simplex 噪声、Priority-Flood 填洼、D8 汇流、按跨河代价二次划界、水道剖面 | 河网、最终域界与过境点、平原小山、地表高程、海床、湖泊和群系分布 |
| 聚落尺度 | 随机偏移网格、地形筛选、最小间距聚类、原版拼图、分区扩展 | 宗门簇、县城选址、建筑布局和宗门分区 |
| 县际尺度 | Y 形分叉比价、Delaunay 三角剖分、A\* 寻路、割边补环、二次 Bézier 曲线 | 县际路网、路口、道路施工段、桥梁、栈道和码头渡线 |
| 区块尺度 | 三维密度采样、水柱填充、地表规则、洞穴雕刻、分件放置 | 岩土与水体方块、洞穴、植被、建筑和道路铺面 |
