# Sect 开发记录

## 广场由底座和五个拼图模块组成

旧广场模板把铺路、围墙和各象限景观存在同一个 NBT 里。迁移后，部分景观带进了旧出口的铺砖和原先的穿行路。现在小型、中型和大型接引广场的底座在 `plazas/bases/`，景观和中央纹样在 `plazas/details/`。小型象限为 11×11，中型和大型接引象限为 17×17，中央纹样为 5×5。两种象限尺寸和中央纹样各有八种模板，四个象限独立抽取。

底座的拼图在当地坐标 y=2 向上连接，景观在 y=3 向下接收。中央的 `sect:plaza_anchor` 同时承担结构起始锚点和纹样连接，景观接收端使用 `sect:plaza_detail`。`SectStreetLayout` 把纵向接点纳入连通检查，装饰件跟随底座调整高度并共用地基。分件碰撞测试允许景观完整嵌在自己的底座内，仍检查景观之间和相邻建筑的重叠。 [拼图池模板说明](docs/sect-pool-prompts.md#广场景观和中央纹样) · [道路与拼图布局](src/main/java/com/iafenvoy/mxt/sect/worldgen/road/SectStreetLayout.java)

清理铺路时逐层看 y=2 的铺面和上层装饰。贯穿庭院的旧路和重复收边恢复成草地或连续石坪，亭门和桥头保留短接道。用 Builder 俯视发现过一片落在铺砖上的荷叶。移到水面后，在模板资产测试里加了荷叶下方有水的检查。

## 广场里的异物可能来自另一座结构

种子 `6462276083531821053` 的大型宗门起点在区块 `(-559, 644)`。原版掠夺者前哨站起点在 `(-558, 647)`。帐篷、木堆和悦灵笼的分件进入了广场、引道和山门。只比对塔的位置会漏掉外围分件。排查时读两个起点的分件范围，再与广场 NBT 的实际方块对照。

`SectStructureSpacing` 保留村庄外 48 格缓冲。对前哨站先按原版布点、频率、生物群系和排除规则确认候选，再按各分件的包围盒检查宗门占地。同种子新档验证了前哨站保留 13 个分件，冲突的宗门起点被跳过。 [选址避让](src/main/java/com/iafenvoy/mxt/sect/worldgen/structure/SectStructureSpacing.java) · [同种子回归](src/main/java/com/iafenvoy/mxt/sect/gametest/OverworldGameTests.java)

## 区块顺序和定位

大型宗门从世界种子和原始地形推导同一份规划，主广场和功能分区分别登记结构起点。跨区道路按接缝分段，各段落在可被对应起点引用的区块范围内。验收时让远端分区先于入口生成，再检查两端路面和桥栏接缝。用 `/locate structure sect:large` 找整座宗门的入口，`#sect:all` 也包含局部分区。

`/locate` 结果要能在对应区块真正生成。先按候选和核心地形筛选，再做必要的布局核对。小型和中型对尚未生成的候选会验证拼图在拟合后确实有构件。大型需要一致的分区规划。优化时分别测三种规模、已生成与未生成候选，并进新档核对定位结果。细粒度铺面、河床和桥墩的工作留给需要这些数据的阶段。 [大型分区实现](src/main/java/com/iafenvoy/mxt/sect/worldgen/structure/LargeSectStructure.java) · [定位实现](src/main/java/com/iafenvoy/mxt/sect/worldgen/structure/SectLocate.java)

验证外围分区的冷缓存检查时，用区块票据请求 `STRUCTURE_STARTS`，同时记录检查线程及服务器 tick。种子 `-749911992652923195` 的隔离新档清空布局缓存后，`(12, 70)` 在世界生成线程被地形粗筛排除，整宗规划次数为零。随后外围 `(40, 16)` 先于超大型主起点 `(24, 25)` 生成，两者只计算一次布局。外围起点完成前服务器继续执行了 150 个 tick。 [外围起点检查](src/main/java/com/iafenvoy/mxt/sect/worldgen/structure/LargeSectStructure.java)

种子 `41777`，从 `(4805, 70, -7981)` 定位小型宗门曾返回区块 `(134, -522)`。按距离展开候选后返回更近的 `(406, -417)`，生成目标区块后确认起点有效。同种子的 `(-157, 85)` 曾通过广场粗筛却排不出完整分区。间距改为 5～10 区块后，该起点已能生成完整布局，GameTest 检查其占地避让。 [查找实现](src/main/java/com/iafenvoy/mxt/sect/worldgen/structure/SectLocate.java) · [主世界回归](src/main/java/com/iafenvoy/mxt/sect/gametest/OverworldGameTests.java)

## 街道、桥和建筑的验收点

- **地形与接口**　道路中心线对正出入口。相邻短坡尽量合成平缓坡段。检查路面上方净空、架空地基、临空栏杆和断头处收口。栅栏沿道路方向接续，转角再按实际相邻栏杆更新。
- **桥与分岔**　海岸接缝回归使用种子 `2057680977902453974` 的三段原始街道。加广场拼图会改变后续随机抽取，桥缝测试因此固定道路模板和位置。它检查两段同高、桥栏连续、木桥原木桥墩和末端栅栏。随机布局覆盖由多种子测试承担。 [桥梁回归](src/main/java/com/iafenvoy/mxt/sect/gametest/BridgeGameTests.java)
- **屋面与灯具**　用 Builder 核对群青瓦片的实际坡向和拱脚，再到屋内检查封板与顶光。两格高的宋式木窗用一个方块并给模型上半部留空间。灯笼靠梁底或底座固定，大门柱子保持连续。 [模板回归](src/main/java/com/iafenvoy/mxt/sect/gametest/TemplateGameTests.java)
- **环境装饰**　铺面通行测试看实际碰撞形状。落叶可以出现在新生成区块的预览里，低矮、可通过的装饰和堵路方块需要用实际碰撞判断。雪和植被的检查结合构件铺面高度，草地景观仍按自己的地形规则处理。 [铺面判定](src/main/java/com/iafenvoy/mxt/sect/worldgen/road/SectPaving.java)

相同高度的街道出口之间，局部旱地起伏可优先填平或削平。超出道路允许的填挖量时，路面逐格退回贴地高度。上坡半砖沿用可对应的铺面材质。模板里的落地灯笼和程序路灯会把承重半砖补成同材质双层半砖，悬挂式灯笼下方的铺面继续按道路标高处理。 [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/RoadGameTests.java) · [照明回归](src/main/java/com/iafenvoy/mxt/sect/gametest/TemplateGameTests.java)

大型宗门主路可在两座错开的广场间转向两次，过弯处留平坦平台，跨区归属按主轴坐标拆分。种子 41777 的起点区块 (1, -77) 复测了 32 格横向错位，先生成远端分区，再检查两处转角的实际路面和三格净空。岸边院落用采样比例和最大水深限制占水，中心的小水坑也按同样的深度和占水比例检查，铺面须高于水面。 [大型分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/DistrictGameTests.java) · [岸边地形回归](src/main/java/com/iafenvoy/mxt/sect/gametest/TerrainGameTests.java)

种子 41777 的大型宗门起点 (1, -77) 在扩建后实测生成六个分区。先检查远端起点，再加载两处丁字口，确认北、南支路各有连续路面和净空。近距离分区按两中心之间划分局部拼图占地，折线的横段在两处路口之间拆给不同区块起点。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/DistrictGameTests.java)

排查整座院落下沉时，分别比较原始地形的占地四边和内部。之前内部最低地面会压低平台标高。现在按四边地表的采样平均值取首选标高，内部采样用于检查水面和填挖能否落地。地形回归将台地内部降低 12 格，验证中型广场的拼图高度和大型起点的规划高度都贴合四边。种子 `41777` 的 `(1, -77)` 新档中，主广场四边平均为 Y=67，内部最低采样为 Y=63，主广场由旧算法的 Y=65 升至 Y=67，两处丁字路口通过路面和净空检查。 [地形标高回归](src/main/java/com/iafenvoy/mxt/sect/gametest/TerrainGameTests.java)

跨区环路在功能建筑选址前由空闲出口和地形决定。环路的两端出口可能不在同一轴，分段接缝要放在直段，并检查每一列路面都在所属区块起点的引用范围内。种子 `41777` 的 `(-157, 85)` 实测两边分区各生成自己的铺面，转角和两端入口都可通行。同种子的 `(1, -77)` 找不到合适的回接路，仍生成六座分区和五条基础道路。主世界步行验收看碰撞形状，接缝附近的自然藤蔓可以通过。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/DistrictGameTests.java)

取消环路数量上限后，平地回归验证了同一布局可闭合多条环路，并检查出入口独占、分区接缝和路边建筑的入口。种子 `41777` 的 `(-157, 85)` 新档中，沿环路实测有 15 处建筑入口，路面与入口接道可通行。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/DistrictGameTests.java)

三级分区的起点可能超出原先的侧向搜索范围。验收时先定位未加载的三级分区，再检查它的实际起点、道路接缝和区块引用范围。种子 `41777` 的 `(164, -238)` 新档生成十个分区，其中三个是三级分区，三条接续道路的接缝均可通行。平地回归覆盖最多十二个分区。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/DistrictGameTests.java)

种子 `-621137405155164151` 的大型宗门起点区块 `(85, -76)`。下沉院落在 `(1192, -1144)`，四边地表中位数为 Y=63，边缘一处最低为 Y=51。原本边缘填高上限把全院压到 Y=58。给少量低处增加承托深度后，同种子新档中的院落铺面为 Y=63，两处接口均可通行。短街道回归另外放置 5 格高石块，确认生成铺面时实际切除了凸起。 [主世界回归](src/main/java/com/iafenvoy/mxt/sect/gametest/OverworldGameTests.java) · [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/RoadGameTests.java)

验证结构集的 `max_expansion_iterations` 时，要显式让服务端覆盖包排在 NeoForge 的 `mod_data` 后面。种子 `41777` 的平地新档用数据包配置为 `2`，起点区块 `(-76, -234)` 生成了两个第四层分区，两者均可在区块加载前定位。 [数据包设置](docs/sect-worldgen-design.md#大型宗门的分层生成)

排查桥上缺灯时，同时看整段桥和逐格接片的模板，以及程序灯位是否落在桥跨上。黑石短接片自带石柱和下半砖柱帽，普通路灯会跳过这个高度。桥灯按完整桥跨安排，灯笼可落在加厚后的原材质柱帽上。种子 `-621137405155164151` 的新档验证了 `(1129, 71, -1243)` 的黑石桥接片，以及浅石桥和木桥上的灯。 [桥梁回归](src/main/java/com/iafenvoy/mxt/sect/gametest/BridgeGameTests.java)

扩大迭代轮数时，选址、各分区反查主起点、定位和避让都要使用所属规模的结构集。种子 `41777` 的平地新档实测 `sect:enormous` 在 `(324, -952)` 完成六轮，距主起点 50 区块的分区可定位并生成。普通大型用数据包改为十轮后，`(244, -476)` 的布局走完十轮，71 区块外的分区仍能找到对应起点。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/DistrictGameTests.java)

`placement.distinct` 引用外围结构的注册 ID。验证时让 `sect:large` 指向 `sect:outer_courtyard`，将迭代次数设在另外命名的 `sect:outside_config` 结构集中。平地新档按该配置扩展两轮，`(-53, -239)` 的第四层分区可定位并以 `sect:outer_courtyard` 生成。 [配对实现](src/main/java/com/iafenvoy/mxt/sect/worldgen/structure/SectPlacementLinks.java)

主结构和外围定位共用主结构集的网格。种子 `41777` 的平地新档使用 `spacing=40`、`separation=24`、`salt=123456` 和 `triangular`，占地保护沿两个轴均以三个网格为步长选取候选格。主起点区块为 `(-113, -112)`，扩张两轮后，普通定位、混合目标定位和需要记录引用的定位都找到了 `(-89, -118)` 的第四层外围分区。 [网格与迭代配置](docs/sect-worldgen-design.md#大型宗门的分层生成)

补角同时占用两座相邻广场的出口，平台与两条接路一起提交。反查分区起点时，第四角的横纵坐标各来自一座已有广场，可能和主起点处在同一横排或纵列。种子 `41777` 的平地新档中，从 `(-235, -315)` 出发可在新区块生成前定位第四角 `(-235, -321)`，并确认两条接路的广场出口与接缝可通行。该布局的主殿在 `(-3576, 73, -5017)`，通过旋转后的南侧模板接口接上广场。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/DistrictGameTests.java)

道路中一片呈对角线散开的水，先逐层查看铺面及水的 `level`。种子 `8217853679672511494` 的超大型宗门起点 `(647, 640)`，铺面 `(10556, 73, 10248)` 上有流水，源头在北侧崖壁 `(10551, 76, 10244)`。保留原道路布局的同种子新档复现了原版泉眼，并验证拦截后铺面上方为空气。优先尝试更多弯道后，同种子起点的主路改向西并出现折线，续支路 `(627, 647)` 可先于主区定位并生成。深层支路允许转向后，沿街院落需共同预留其他分区的广场，避免侵入邻区模板。 [泉眼拦截](src/main/java/com/iafenvoy/mxt/sect/mixin/SpringFeatureMixin.java) · [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/DistrictGameTests.java)

两格宽折返梯的接缝要选只穿过一次的直段，并逐个踏面核对所属分区的引用范围。设定高差上限前，隔离测试验证了 129 格长的折返梯跨区接缝。当前道路回归检查上行和下行各 2、3、15、16 格的高差。三方向均有相邻广场的平地样本在 120 个种子下都补上了中心，且每座都接通三条路。 [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/RoadGameTests.java)

主路从侧面进入末端广场时，铺面的分段线按转弯位置和两区块起点的引用范围计算，沿街建筑也用这条分段线划分。种子 `41777` 的平地新档中，主起点 `(0, -159)` 的主路生成三个转角，尚未加载的祖祠分区 `(4, -139)` 可定位并先生成，西侧入口、三个转角及末段接缝均有连续铺面。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/DistrictGameTests.java)

排查双层围墙时，同时核对拼图模板两条相邻边上的压顶墙列和生成器补出的收口。石花窗也属于同一排墙。中型广场与外门院的门洞宽度相差两格，合并重复墙排时要清掉较窄门洞两侧各剩的一列。种子 `41777` 的平地新档中，中型宗门起点 `(23, 26)` 实测合并 62 列重墙并清掉 2 列门边残墙。 [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/RoadGameTests.java)

排查盘山梯和铺路护栏时，先看路外侧的墙和落差，再看横杆。程序在放栅栏前检查旁边一列，围墙和两格落差处跳过，三格以上的开放边缘放栅栏。转角灯独立放置。护栏的连接交给原版区块后处理。道路回归分别布置了贴墙、两格落差、三格落差，以及原版横杆接石头的样本。 [护栏放置](src/main/java/com/iafenvoy/mxt/sect/worldgen/road/SectRailings.java) · [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/RoadGameTests.java)

排查窄梯切山时，同时检查铺面全宽相对原始地表的切深和放置时的净空。道路回归用横向岩脊验证绕行，用小幅起伏验证连续单向升降，并验证清除踏面上方三格仍保留第四格的岩体。种子 `-749911992652923195` 的超大型起点 `(24, 25)` 在隔离新档中重新选线，旧踏面坐标 `(702, 111, 378)` 恢复为天然石头，原始地表为 Y=117。同档用自然坡面 `(1232, 81, 432)` 到 `(1232, 87, 512)` 手动验证两格宽楼梯的规划和跨区块放置。路线单向上升六格，最大切深三格，四盏转角灯正常落地。 [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/RoadGameTests.java)

同种子布局有差异时，先核对生成规则版本，再用同一份代码建两份新档，对调主起点和最远分区的生成顺序，比较存档中的结构起点和分件。种子 `-749911992652923195` 的超大型起点 `(24, 25)`，两种顺序下宗门布局和分件一致。旧七格宽坡道在 `(572, 411)` 把 Y=112 的地表削到 Y=104，新路把该列铺面抬到 Y=107。原北侧道路在 `(651, 381)` 切了 10 格，新布局取消该段，原土层保留。新版两种顺序下，六个起点的分件和抽查区块的方块一致。 [跨区道路](src/main/java/com/iafenvoy/mxt/sect/worldgen/terrain/SectTerrain.java)

验证台地边缘时，跨区块摆一段起伏坡、一处低洼和高崖，并让两个台地分件覆盖同一列。检查切深从平台向外渐减，低洼、高崖和水面保留，重叠列只修一次。种子 `-749911992652923195` 的隔离新档中，`(623, 416)` 的低地保持 Y=93，`(572, 429)` 的坡面削至 Y=108。该列最上方为草方块，往下五格是原位替换的泥土，第六格保留石头。 [修坡实现](src/main/java/com/iafenvoy/mxt/sect/worldgen/terrain/SectTerraceEdge.java)

排查大型宗门变成平行直线时，同时统计续支路的路口朝向、实际铺面转角和不同支路间的连边。森林超平坦种子 `41777` 的 Impossible 试玩档以区块 `(0, 3)` 为起点，截图附近 `(-108, -4096)` 的北段存档里，抽样 58 座外围广场全落在区块 X 为 `-14` 与 `-8` 的两列。旧版只打乱间距并总先尝试直行，续支路没有平面弯道。按种子让同侧支路共用渐变走向并增加错位接路后，同种子新档四条支路均扩满 128 轮，有 367 段弯曲的续支路，跨支路连接从 32 条增至 226 条。逐个检查了跨区铺面的归属范围，主起点与最远分区均生成有效结构起点。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/DistrictGameTests.java)

北段俯视仍显示两条长链时，要统计每座广场实际接出的续支路数量和全图两轴的跨度。仅改变弯道方向和环路接法时，每座广场依然只能接出一座新广场。改成逐层遍历四向出口后，种子 `41777` 的广场横纵跨度为 3184 × 3136 格，131 座外围广场接出至少两座新广场，10 座接出三座。521 个起点使用了 12 轮额外扩展，达到了同规模的广场预算。预生成试玩档时，从全部实际分件包围盒取所占区块的并集。关服后验证了 22,563 个目标区块全部为 `minecraft:full`，521 个起点和 90,587 个分件均已保存。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/DistrictGameTests.java)

排查山门被路网包住时，同时检查广场中心、闭环路面和建筑包围盒相对山门背面的投影。把门外半平面加入布局占地检查后，森林超平坦种子 `41777` 的 523 座广场都在接引广场一线或内侧。各方向的 60% 扩展判定在候选间距和错位之间复用，闭环候选也按一对广场共用一次 75% 判定。这个种子在加入闭环判定前后分别有 400 和 321 条闭环道路。 [规划实现](src/main/java/com/iafenvoy/mxt/sect/worldgen/terrain/SectTerrain.java) · [闭环实现](src/main/java/com/iafenvoy/mxt/sect/worldgen/terrain/SectLoops.java)

排查大型分区的院门捷径时，以旋转后的模板口和实际拟合铺面为准。确认接点的两列铺面同高、向内一格可通行，再检查中间四格宽的施工占地。用炼器阁与转过 90 度的主路模板做 GameTest，检查短巷贯通、路缘只打开两格，以及占地或积水阻断时跳过。山地样本用两端标高差八格的道路与横向岩脊，逐列验证绕行和三格切深限制。 [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/RoadGameTests.java)

## 复现流程

1. 记录种子、结构 ID、起点区块或现场坐标。按需要读取存档的结构起点、模板路径、旋转和包围盒，确定问题发生在模板、拼图放置、地形适配还是结构重叠。
2. 改好后先验证相关 NBT 和池引用，再在同种子的新档比较相同区域。视觉验收使用 Builder MCP 的 `open_project(path)` 单开实生成的 NBT，配合 `set_camera` 和 `capture_screenshot` 看俯视与斜视。
3. 用对应 GameTest 固定可复现的几何或生成条件。完成资源打包后，按需检查 JAR 中的 NBT 和模板池是否就是本次修改的文件。

2026-11-28 清理广场象限的旧穿行路后，Builder 单开复查了新档生成的接引广场。主路贯通，GameTest 日志报告 27 项必需用例通过，Gradle 构建成功。
