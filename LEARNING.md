# Sect 开发记录

## 存档格式验收

舆图和指南针绑定使用当前的 `layout` 及 `dimension` 字段。宗门勘测写入 `sects_v2`，区块再次加载时按实际分件收录。`cultivation_realm_names` 验证完整词库快照往返及旧字段拒绝，`cultivation_realm_atlas` 验证现行物品绑定，`city_county_road_atlas_coverage` 验证分段勘测、航线、材质及网络载荷往返。[命名与舆图回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java) · [道路勘测回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

## 世界生成积雪

原版 `freeze_top_layer` 在结构落块后按 `MOTION_BLOCKING` 高度图放置雪层。排查时要同时检查结构落块结束时的清雪结果，以及这个特征运行后的路面和屋顶。`structure_generation_snow` 用两个相邻的雪原测试区块验证跨区块屋顶、县道路面、已有雪层清理、模板雪保留和自然地面结冰积雪。`snow_on_paving` 验证区块开始运作后仍可按原版规则落雪。 [积雪回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/TerrainGameTests.java)

`structure_generation_snow` 会用相同的屋顶分件比较 `#sect:prevent_snow` 中的宗门与标签外的原版雪屋。判断结构是否启用清雪时查实际注册 ID 的标签归属。 [清雪标签](src/main/resources/data/sect/tags/worldgen/structure/prevent_snow.json)

需要验证维度范围时，可在专用服务器用相同的雪原群系和屋顶分件执行一次 `freeze_top_layer`。四维度对照中，宗门屋顶在主世界和灵域保持无雪，在下界和末地的雪原夹具中积雪，标签外的原版雪屋在四份夹具中都积雪。[维度判定](src/main/java/com/iafenvoy/mxt/sect/world/structure/StructureProtection.java)

## 灵域结构与地物

验证宗门生成的维度隔离可用种子 `41777`。主世界的 `/locate structure #sect:all` 无结果，平原村庄在区块 `(-22,-48)` 保存了 130 个分件。灵域的大型与超大型入口分别在 `(154,131)` 和 `(379,27)` 保存了 186 和 227 个分件，主世界同一大型宗门坐标无宗门起点。`cultivation_realm_structure_dimensions` 也检查普通和超平坦结构索引，以及灵域六个宗门结构集和县城的定位入口。

`city_county_sparse_domains` 用种子 `41777` 检查荒漠、寒冰界域中的传送门取舍，并用原结构状态的环形坐标验证要塞能正常生成。`cultivation_realm_geography` 检查洞天福地和滴水石簇的数据包群系、装饰阶段及放置过滤器。替换灵域群系的包可向 `#sect:cultivation_grotto` 或 `#sect:cultivation_dripstone` 追加群系。[结构回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java) · [地物回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

原版按噪声注册 ID 派生随机流。`sect:lingyu_seed` 和 `sect:lingyu/snow_scour` 是灵域地形种子与积雪地表使用的固定 ID。改动水柱采样后，用 `cultivation_realm_water_biomes` 同时检查高度查询、真实区块填充和海底雕刻。[灵域噪声采样](src/main/java/com/iafenvoy/mxt/sect/world/dimension/CultivationNoiseChunk.java)

## 舆图预测与县城带

种子 `6937823846792037109` 的村庄起点区块 `(-155, -162)` 可复查穿村接路。先生成两个街口 `(-2518, 86, -2628)` 和 `(-2508, 89, -2551)` 的区块，再核对村内原版街道的踏面与净空。隔离新档实测两端连通，走过 75 格原版泥土小径。村庄地物拼图的包围盒可能只有一格，干草堆实际会伸到相邻车道内，规划时需要给这类分件预留空间。[县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

在种子 `6937823846792037109` 上可同时复查粗线测距与城门朝向。B `(14256, -10304)` 到 A `(13808, -10512)`、C `(14460, -10299)` 的连线距离为 58.6 格，到绕弯的实际 AC 粗线为 107.6 格，须保留 AC。城心 `(5360, 97, -15328)` 的两条路分别从西北、东南接近，原种子抽到东西门。按路旋转后，在新档区块 `(335, -958)` 读取县城起点，底座北面的模板引道从 Z=-15385 延伸至 -15396，南面从 Z=-15271 延伸至 -15260。[固定种子县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

第 28 版用同一种子 `6937823846792037109` 复查同城出路。在新档先加载路口区块，`(-7528, 90, 8430)` 和 `(-6984, 82, 9217)` 各有三条道路分件中心线接入同一格铺面。南侧路口要沿已有分叉向东南追到共用段的来源县城，才能认出多余的进路。合并后核对整片大陆的 290 座县城与 583 条物理边，逐边断开后全网仍连通。复查绕山要在同一对端点上比较原始地表：从 `(2688, -2512)` 到 `(656, -1376)`，沿粗线每隔至多四格采样，新旧最高点分别约为 Y=165、Y=243，对应路长约 3,071、2,328 格。[县城路网回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/CountyNetworkGameTests.java) · [全网断边回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

验证道路是否有备选通道，可用种子 `6937823846792037109` 的原点大陆，从粗规划逐条移除物理边并重查可达性。第 27 版在这块大陆有 290 座县城、595 条边和 214 个独立环，移除任一边后全网仍连通。58 个主动分叉点中，55 个保留三条支臂。隔离新档在 `(5658, 84, -13630)` 实测三条施工中心线接在同一格铺面。判断共用段是否真的连通，要核对道路分件的中心线和该格实际方块。[固定种子回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java) · [绘图脚本](tools/cultivation-preview/road_network.py)

排查宗门打开舆图时出现又消失，先从宗门名录找到结构 ID 和起点区块，再分别查询存档结构起点及生成布局。种子 `-6559830420390047735` 的「长岳宗」对应超大型宗门起点 `(42, 62)`。原存档未生成该区块，同种子布局检查没有可用结果。客户端用复制存档验证了先显示预测、失败后扣除、右栏加载状态变化、重开复用和退出重启后读回拒绝结果。该大陆预规划 76 个宗门候选、190 座县城和 258 条主路。数据在首次加载陆地区块后保存，舆图按需绘制。[舆图校验与保存](src/main/java/com/iafenvoy/mxt/sect/atlas/ContinentMapService.java)

核对完整小型宗门回退时，先检查每个候选锚点是否通过小型宗门的群系标签。长岳宗的起点及两区块内原先的 13 个尝试点都在冰封山峰或风袭森林，两种群系都不在小型宗门的 `lowland` 标签里，因此旧版在摆广场前就被拒绝。放开回退的陆地群系后，种子 `-6559830420390047735` 的新档在起点区块 `(42, 62)` 生成了小型广场、山门、主殿和三块建筑护坡。用种子 `-7495830396461031125` 的起点区块 `(-252, -254)` 可继续检查原有完整回退、主起点登记和存读一致性。[回退实现](src/main/java/com/iafenvoy/mxt/sect/world/structure/sect/SectRetreats.java)

检验宗门簇与县城带可用种子 `6937823846792037109` 的原点大陆。116 座规划宗门分成 45 簇，其中 19 簇有两座、26 簇有三座，县城预算为 290。隔离新档在道路中段区块 `(11, -177)` 和 `(-151, -24)` 分别铺出 48 格和 54 格，两次都先生成中段，再加载两端县城。[县城道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

排查四门县城的道路绕城时，先从原档的 `world_gen_settings.dat` 确认种子，再从 `road_routes` 和道路分件的 NBT 比对城门接缝。种子 `6956860920541050798` 的县城起点 `(-55, 274)` 到 `(-14, 404)` 从南侧接近，旧路却从北门接缝 `(-880, 4271)` 出城。同种子新档的舆图与实际路线都接南门 `(-880, 4400)`，主路从 33 格引道的另一端 `(-880, 4433)` 开始铺设。隔离测试先加载道路中段，生成了对应路线的实际铺面。抽查长路时应同时核对路线长度和横向地表落差。三格路面的最高与最低地表可能已超出削填范围，即使城门和路长均合格，仍需尝试旁边的线路。[县城道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

用种子 `-6559830420390047735` 比较 28 条固定预测边。调整前后都能铺通 26 条。`(20, 201)` 到 `(-23, 174)` 恢复并在中段区块 `(-13, 175)` 铺出 48 格。`(326, -34)` 到 `(443, -16)` 的最近门方案未通过横坡检查，`(-67, 12)` 到 `(-23, 174)` 仍因山坡高差未能铺通。坐标均为区块坐标。

主路从三格加宽到五格后，用同一组 28 条预测边复测，同样铺通 26 条。在种子 `6956860920541050798` 的四门县城，新档南门外 `Z=4435` 横跨两个区块，`X=-882` 到 `-878` 的五列都有实际铺面。县城道路 GameTest 同时检查五格桥面、两格过船净空和九格共用路段。[县城道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

复查斜路宽度用 `sect:city_county_diagonal_width`。45° 时轴向横排的有效宽度约为格数除以 √2，七格横排对应约五格的垂直宽度。测试检查正负斜率、五格接点、受限走廊回退，以及斜桥面和栈道护栏。正斜率主路的分件经过 NBT 存读后分区块放置，逐排核对磨制安山岩铺面。[斜路路幅回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java#L1307)

复测曲线铺面突出的方角时，用种子 `5199145417872916283` 检查林间路 `(449, 4380)` 和曲线桥 `(786, 3906)` 附近。旧档个别方块距施工中心线约 4.2 格。同种子新档在两处样本实测最大偏距约 2.9 和 2.8 格，桥梁样本保留 12 个桥墩。斜路路幅回归包含连续曲线控制点、右角转向和桥墩落在实际桥缘的检查。 [铺面栅格化](src/main/java/com/iafenvoy/mxt/sect/world/road/SectStairway.java)

排查斜坡栈道断栏时，先检查斜向外缘是否补齐了转角栅栏，再按原版邻接规则重算横杆。相差一格的两段护栏需要低侧补一格，遇到灯位则同步加高灯柱。`sect:city_county_diagonal_width` 在跨区块放置后逐段重算并检查横杆。种子 `6956860920541050798` 的灵域新档可在 `(-1796, 212, 255)` 与 `(-1796, 212, 256)` 检查跨区块横杆，并在 `(-2036, 128, 630)` 检查加高的灯柱。[县城道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

排查主路下到谷底才架桥时，可查种子 `6956860920541050798` 的 `(-21, 3)` 到 `(-42, -72)` 县城主路。旧档的木桥在 `Z=-723` 至 `-718`，桥面为 Y=66。同种子隔离新档先加载河谷区块，桥面升到 Y=85，从 `Z=-746` 连至 `-697`，实测 250 块桥面、7 处原木桥墩和 100 格护栏。桥面行数应从道路分件的实际踏面读出，舆图只记录道路平面走向。深谷回归还检查高桥跨过干燥谷坡、桥墩落到实底和宽水面低桥的回退。[县城道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

同一种子的广泉城与凤田城之间，粗寻路能绕过禁行边界，完整五格路面却会压进边界。给重试寻路留足路幅后，还要检查每一横排的削填上下限。用更细的网格和局部削填重试，同种子新档在 `(73, 39)` 和 `(82, 39)` 铺出路面，长阴城到广湾县在 `(-54, -39)` 也铺出路面。已知起点时先读存档的 `road_routes`，同名县城可结合地图范围和两端坐标消歧。[县城寻路](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoads.java)

复查县城道路合流时，先把同一县城的两条中心线都按出城方向排列，再量共线长度和岔口附近的实际走向。种子 `6956860920541050798` 的石兴县 `(306, 207)` 到平渚县 `(203, 32)`、赤和城 `(172, 63)` 的道路原先没有共线。新版在 `(3846, 2094)` 附近分岔，共用约 1,594 格，按分岔后约 36 排路面测得夹角约 58.6°。客户端通过舆图收到两条路线，先加载岔口且三城起点均未加载时，附近三个区块登记了两条路线并铺出 223 个无重复的路面柱。[道路合流](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadMerge.java)

同一种子下，广湾县到广浦县和长阴城的两条道路原先分在不同批次。复测可先确认两条边处于同一批，再查看 `(-816, -173)` 附近的岔口。舆图粗线共用约 709 格，施工规划共用约 184 格。隔离客户端验证岔口附近六个区块登记了两条道路，铺出 325 个无重复的路面柱。相邻的长阴城到桃渡城施工线已绕开河道，粗略预估仍短暂穿过支流，精算提交后由干地路线替换。[县城寻路](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoads.java)

复测避让和逐条铺路可用种子 `6956860920541050798`。桃渡城到长阴城的旧铺面穿过沙漠神殿起点区块 `(-21, -12)`。采样施工切片确认新路最近离神殿占地 6 格，最终中心线没有入河。隔离客户端在 `(-332, 135, -182)` 加载，约 15 秒后在神殿周围找到 409 列实铺路基。当时大陆仍在规划，供舆图使用的施工中心线与落块分件记录一致。验收时分别记录首条路线发布、实地落块和整个大陆规划完成的时间。[道路批次](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadPlans.java)

验证 `material_set` 数据包时，可用种子 `6956860920541050798` 的广湾县道路。将荒漠主路标签替换为外部数据包的 `probe:amber`，同批三条自然道路均选择该条目。保存并重新读取道路批次后，所有区块切片保留相同的风格 ID。县城 GameTest 另用荒漠标签实铺金合欢码头，用冰封标签实铺深板岩砖路基和深色橡木桥面，并检查码头分件 NBT 回读。[材料配置](docs/sect-city-road-design.md#材料风格数据包)

排查县际桥缺少栏杆时，先检查桥面踏格是否在栅格规划时标了临空侧。桥面通常没有贴壁栈道的岩壁信息，缺失岩壁时也要标出两侧桥缘。`sect:city_county_dry_bridge` 将荒漠桥分件存读后按区块落块，核对两侧连续的金合欢栅栏和两端通行口。 [县城道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

复查县际桥的照明时，用 `sect:city_county_road_grading` 核对同一排的两侧桥墩、桥面上的同材质延长柱和柱顶灯笼，再检查桥头与桥面净空。种子 `6956860920541050798` 的灵域新档在 `(-707, 77, -56)` 和 `(-707, 77, -52)` 自然生成云杉木桥墩，柱顶各有一盏灯笼，中间保留通行净空。`sect:city_county_road_fallback` 用弯曲引道和窄深河槽检查过河选线，并用障碍封住过河方向，验证两岸引道能各自收口。 [县城道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

同一种子的 `(5246, 63, 251)` 可复测自然生成的县城码头。当地水源格为 Y=62，云杉上半砖位于 Y=63，六根原木桩各自托住一盏灯。五艘船分布在三个水面区块。检查泊位要等邻区块也完成生成，首次只查到靠近平台的三艘。退出并重进隔离档后仍是五艘，船头角度与批次保存的 `80°`、`111°`、`169°`、`258°` 和 `315°` 一致。[码头与泊位](src/main/java/com/iafenvoy/mxt/sect/world/road/CountyDock.java)

复查临崖选线时，可用 `sect:city_county_cliff_route` 比较同一对接点的两条可行路线。直接翻过山脊的路能完成标高拟合。选线会沿低处绕行，至少铺出八排五格宽栈道，最高路面低五格以上。若低路角点的标准曲线压进边坡，用较小半径再试，出入口仍需通过原有检查。[栈道选线回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

复查山腰削坡可用种子 `6956860920541050798` 在灵域新生成区块检查 `(-1766, 116, 449)`。这一排谷侧、路中和山侧原高依次为 112、114、116，以外肩零填方试切正好四格。实铺的云杉木板在 Y=116，外沿有云杉木栅栏。`sect:city_county_cliff_cut` 可复验三格与四格的分界、镜像横坡、四排短坡和第 96 排分段接缝。

同一种子可在 `(-1291, 62, 3365)` 复查主河入海口。旧河床只在陆侧生效，河槽正中从 7 格深突变为 2 格深。修正后两侧共用河口横断面，实测中心水深 11～12 格，水面仍在 Y=62。用 `sect:cultivation_realm_estuary` 检查跨区块连续水柱、实际河床和切槽两侧保留的浅水。

同一种子的山腰断路可在 `(-1789, 136, 497)` 到 `(-1810, 150, 545)` 复查。原分段只能铺到前一端，后一端已被下一段固定。新档在二者之间实际铺出 235 格木桥面，含 42 格木阶，六个桥墩分布在桥梁经过的七个区块。用 `sect:city_county_sloped_bridge` 检查斜跨干谷的接点、木阶存取和障碍避让，以及过河缓坡的净空。

复测整陆道路耗时时，用种子 `6956860920541050798` 的隔离档强制加载路线中段区块 `(-11, 9)`，分别计路网索引、首段铺面和所有批次提交。旧版约 159 秒，新版约 108 秒，两版保存 55 批、确认同一组 94 条道路。两端县城未加载时，两版都约 3 秒铺出 61 列。新版重启后约 1.7 秒恢复全部批次。客户端在第一条精算路线提交前已收到 94 条预估，并在中段铺路后收到实测线。JFR 中道路线程的主要开销是反复采样候选走廊的噪声地形。[道路批次](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadPlans.java)

## 灵域原型的实档验证

重命名灵域噪声 ID 时，原版按噪声 ID 加盐。如果直接改名，同种子也会重排海岸、界域和雪岩分布。改为 `cultivation_realm` 后保留原来的随机盐，种子 `41777` 的原点大陆仍以 `(-110, -309)` 为中心、有 25 个域。旧版云霄大陆存档的副本可用新资源 ID 启动。 [噪声盐处理](src/main/java/com/iafenvoy/mxt/sect/mixin/generation/NoisesMixin.java)

26.1.2 的 GameTest 服务端用空的数据包维度注册表与超平坦预设合并。测试可以从资源读取 `dimension/cultivation.json`，用实际注册表解码，对比大陆计划、群系、海床与高度列。验证维度实际挂载和自然生成时，另用普通开发服务端和隔离新档。在旧版双大陆原型中，种子 `41777` 的灵域区块 (-262, -163) 保存了小型宗门起点，(0, 3) 保存了超大型宗门起点。[灵域回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

验证维度 `salt` 时，在普通开发服务端同时对比 `ServerLevel#getSeed`、结构生成状态的种子、大陆中心和实际区块高度。种子 `41777` 的两个维度使用 `salt: 101`，原点大陆与区块高度一致。改用 `salt: -102` 或换成存档种子 `41778` 后，两项地形结果都变化。固定 `neoforge:seed_override` 的维度在两个新档中复现同一地形。 [维度种子接入](src/main/java/com/iafenvoy/mxt/sect/mixin/generation/ServerLevelMixin.java)

检查固定种子的缓存隔离时，在同一专用服务器开两个数据包维度。固定种子 `928374651` 和 `928374652` 的原点大陆中心分别为 `(556, 49)` 和 `(555, -429)`，对应采样高度为 120 和 86。地理、聚落和道路缓存按生效种子区分，地图手工标记沿用原有数据键。生成器设置若直接引用 `minecraft:overworld`，解码会报 `noise_router.continents` 缺少灵域地形函数。 [维度设置校验](src/main/java/com/iafenvoy/mxt/sect/world/dimension/CultivationRealm.java) · [舆图缓存](src/main/java/com/iafenvoy/mxt/sect/atlas/ContinentMapService.java)

验证界域数量边界时，种子 `41777` 的隔离服务端分别使用固定 `1` 域和 `100` 域生成大陆中心区块，并对比舆图数据包编码前后的栅格和名称。百域配置使用大陆倍率 `2.0`、大陆基准间距 `4096` 和最小海域 `16384`，GameTest 验证了舆图中的全部 100 个域及最近大陆间的海域宽度。缩短大陆基准间距会扩大大陆索引的坐标范围，绑定物品的存档上限也要随之调整。 [界域与间距回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

验证泊松盘和 Voronoi 板块时，种子 `41777` 原点大陆仍在 `(-110, -309)`，附近大陆 `(-47307, 110111)` 实际生成了地表。两块大陆之间的 `(-23676, 54869)` 和 `(-23740, 54933)` 都是深海，Voronoi 归属分别为原点板块和邻陆板块。测试比较了远海各点的局部查询与最近中心枚举，也从相反顺序重建了大陆候选。 [板块采样](src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/ContinentPlates.java)

板块测绘图可用同一种子在 `(-23677, 54869)` 的深海复测。从创造栏的「工具与实用物品」取用，右键打开后应以玩家为中心，显示原点大陆及邻陆。测试版图时在每条边中点沿法线向两边各取一个坐标，对照生成器的板块归属，另在世界边缘检查底图裁切。 [测绘回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

板块图分层可用种子 `6937823846792037109` 在原点大陆复测。客户端收到 368,640 格宽的总览，包含 13 个大陆标记和 41 条板块边界。打开板块图并等待 100 客户端刻、绑定空白大陆舆图后，详细底图 `0_0.gz` 和详细缓存均为空。再次右键打开已绑定舆图后，才写出底图并收到界域与聚落信息。 [地图生成入口](src/main/java/com/iafenvoy/mxt/sect/atlas/ContinentMapService.java)

验证安全传送时，从真实客户端发 `/sect tp`，使用目标维度的实际高度图和方块核对站立位置。种子 `41777` 的隔离档里，`(-110, -309)` 的石台保留 X/Z，脚下改成岩浆块后改落相邻安全方块。数据包维度 `sect:cultivation_probe` 从海上 `(54578, 56461)` 传到最近大陆 `(91036, 172, 94307)`，把世界边界收窄到只含外海时，命令报找不到落脚点，玩家位置保持原样。 [安全传送实现](src/main/java/com/iafenvoy/mxt/sect/command/SectTeleportCommand.java)

验证大陆靠近与界域扩大时，同种子应分别量最近大陆中心距离和底图界域陆地面积。缩小 `continent_spacing` 后，最近板块边界可能进一步压缩大陆包络，减少拥挤板块的域数可以为单个域腾出空间。种子 `41777` 的两版默认配置在原点周围 ±850,000 格内，最近中心距离中位数从约 105,700 格降至 78,000 格。用原点周围 ±235,000 格内各版大陆底图估算，界域陆地面积中位数增加约 40%。新版原点大陆和 `(-63576, -35291)` 的邻陆已在隔离新档生成，跨过中线的 `(-31811, -17768)` 和 `(-31875, -17832)` 分属两块板块，海床高度为 Y=14 和 Y=16。同一新档用数据包另加了一个灵域维度，固定 8 域并设 `domain_scale: 1.55`，确认计划参数和原点地表区块均已生成。 [板块与界域回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

核对灵域宗门密度时，先按档和界域统计舆图的主起点预测，再在隔离新档请求 `STRUCTURE_STARTS`。种子 `41777` 的原点大陆小型、中型、大型、超大型预测数从 `555/200/66/2` 降至 `92/37/39/0`，最近邻陆的一个界域只分配一座超大型。实测原点大陆的 `(-600, -568)` 生成常规大型，超出名额的 `(-79, -99)` 无大型起点，最近邻陆的 `(-4184, -1715)` 生成常规超大型。小型别院旧起点 `(-131, 16)` 被新概率筛掉，新样本 `(155, -62)` 生成别院。坐标均为起点区块。 [宗门密度回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

验证原版群系切换时，种子 `41777` 的两个烈火禁地内部分别在 `(20588, 113, 1516)` 和 `(1276, 87, 7368)`，生成了玄武岩三角洲及玄武岩、黑石表层。对照群系和地表时取界域内部，原版方块坐标查询会在四格群系边缘做偏移。封闭湖心 `(239492, -423872)` 实测为海洋，外海 `(-3528, -6600)` 为深海。更换默认群系后须重建使用群系编号的舆图勘测缓存。 [灵域群系](research/cultivation-realm-worldgen.md#灵域群系)

禁地改用统一主题后，种子 `41777` 的百域新档实测了五种下界群系及其地表。绯红森林和诡异森林的区块高度图可能停在巨型菌的树冠，核对菌岩时沿同一列向下检查。舆图底图只存禁地主题，已生成区块的群系由勘测单独记录。 [禁地配置](research/cultivation-realm-worldgen.md#三种尺度的边界)

种子 `41777` 的寒冰封闭湖可在 `(216428, -608144)` 复查。水面用冻河，四侧实测的干岸用积雪沙滩，例如 `(216428, -608168)` 和 `(216584, -608144)`。区块生成后用四格群系网格读取，避免原版方块位置的边缘偏移。 [湖岸群系回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

比较 512 和 1024 像素的大陆底图时，分别计入地图独有的大陆计划初始化、采样和压缩。三个默认大陆的 1024 底图冷生成耗时 312～350 毫秒，其中分辨率增加约 74～108 毫秒。压缩后约 17～18 KB。百域样本约 26 KB，底图冷生成约 2.2 秒。群系勘测仍按 512 网格存读，客户端查询时每组 2×2 底图像素对应一个勘测格。 [底图生成](src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/ContinentCartography.java) · [群系勘测](src/main/java/com/iafenvoy/mxt/sect/atlas/storage/AtlasBiomeSurvey.java)

验证内陆湖时，同时检查湖心和有出口的深海湾。旧版双大陆原型种子 `41777` 的 (60672, -5440) 实测为浅海群系和浅水沙底，(12000, -1600) 为无尽海，Y=40 仍有水。离线可从总图边缘填遍可达水面，再对封闭水域逐点检查群系和海床高度。[海陆连通性](src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/InlandLakes.java)

验证湖岸与河槽时，同时读取噪声列和完全生成区块中的方块与流体状态。原版洞穴雕刻可把噪声阶段生成的水换成空气，读取流体状态也能正确识别水中的高海草。种子 `41777` 的隔离新档中，`(-195112, -253160)` 的封闭湖面在 Y=67，`(-3528, -6600)` 的外海在 Y=62。`(-2534, -13146)`、`(-678, -11136)` 和 `(993, -9775)` 的小湖分别在 Y=75、77 和 79，跨区块采样一致，各自四个方向上测得干岸与湖面等高或更高。四条支流的 765 个中心线采样均有水源，干流在四处汇入口的水深为 4、8、4 和 5 格。[灵域回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

验证新海洋群系可用种子 `41777`，在 `(-112, 14744)` 和 `(-112, -35520)` 分别加载五乘五区块。专用服务器新档实测近海海床平均 Y=47.1，远离陆架的无尽海平均 Y=-32.2。两个样区都自然生成海草、海带及海床下空腔，封闭湖和支流区块均保存 `minecraft:river`。复查海深时，从 Y=62 按水流体向下扫描，避免把海草或海带误作海床。`sect:cultivation_realm_water_biomes` 覆盖负 Y 水柱编码、陆架过渡和放置特征。[水系群系回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

三层海域可用同种子新档的 `(-112, 14776)`、`(-112, 17584)` 和 `(-112, -35520)` 复查。各加载三乘三区块并从水面量至实底，海床分别平均为 Y=40.8、Y=11.5 和 Y=-33。开启结构生成时，远海样区有结构引用，无尽海样区没有起点和引用。专项 GameTest 还找到一个符合原版废弃矿井生成条件的无尽海区块，并验证正式生成入口拒绝该起点。对原点大陆的 512 格舆图做连通检查，无尽海像素都连到外缘。[海域包络](src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/SeaEnvelope.java)

复查近海群系时，用种子 `41777` 的新档加载 `(10288, 14080)`、`(-1936, -1760)` 和 `(-3728, 12544)` 所在区块。寒冰界域外侧的区块使用 `minecraft:frozen_ocean`，Y=62 有 87 格冰。另两个区块分别使用 `minecraft:warm_ocean` 和 `minecraft:deep_ocean`，Y=62 都没有冰。三个群系在灵域复用充水洞室雕刻器，装饰仍由原版群系提供。 [近海回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

复查平滑海床可用同组坐标，在隔离新档各生成五乘五区块。三个样区相邻实底的高差均不超过一格。对比噪声列与完整区块，三个样区都能找到雕刻为水的实心列下方方块。`sect:cultivation_realm_water_biomes` 对每种海域复用同一洞室起点生成相邻区块，核对跨区块接缝、充水和海床保护带。[海洋雕刻器](src/main/java/com/iafenvoy/mxt/sect/world/dimension/OceanWorldCarver.java)

复查源头地形用 `sect:cultivation_realm_river_sources`。种子 `41777` 的主河源头 `(-4543, 3537)` 在池底接河槽处原有四格台阶，附近干岸最大高差九格。统一池底与河槽、渐变岸坡后，主河源头及支流源头 `(-3541, 2622)` 的相邻河床高差均至多一格，干岸分别至多一格和两格。跨区块生成验证了池口水面连续、河床实心。[源头地形回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java#L820)

D8 水系用种子 `41777` 可同时复查干支流划界、贴岸高度和瀑布。起始大陆有 8 个入海口，`(3245, -3611)` 的主河和 `(3335, -3463)` 的支流都分隔两个界域。沿 `(10258, -1365)` 的泉源到第一次汇流约 3,918 格。先按两岸干地量河面，再用 `fillFromNoise` 检查 `(-6344, 9092)` 的下落水柱、下游水池、两侧岩肩、岩背和实心河床。种子 `17` 的 `(5409, -2643)` 可检查入湖水位。种子 `-6559830420390047735` 的高地宗门回退用起点区块 `(120, -73)` 复验。 [灵域回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

复查河道俯视转向时，用种子 `41777` 查看 `(12111, -1298)` 一带。新河槽经过该点，旧折角 `(12102, -1289)` 为干地。比较同一种子的河道折线时，在每个只有一个上游的内点量前后线段转角，25° 及以上的折角从 378 处降至 15 处。冻河瀑布用种子 `531` 的 `(4622, -2611)` 检查落水柱与两侧岩壁。 [河道回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

复查山河划界时，用种子 `41777` 横切 `(11773, 3508)`、`(-7594, -2320)` 和 `(-7150, 9126)` 处的三条副脉。检查山脊高于两侧干地，两侧分属不同界域。`(-6110, 5291)` 是独立小山，向四个方向走 195 格均会下降 16 格以上。比较改动前后的大陆舆图时，取两个相邻陆地像素间的界线，检查任一像素是否在河道或山脊标记的 1.5 像素以内。种子 `41777` 的比值从 27.1% 提高到 46.4%。 [地形回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

湖边整条露出干沙时，沿水面高度把旧档地块与逐格陆地轮廓对照。种子 `7675972465229956719` 在 Z=122 的水原先只到 X=-2862，往东 56 格仍属于湖盆。按陆地轮廓填水后，湿边延至 X=-2806，紧邻的 X=-2805 为干岸。隔离新档在截图附近检查了 74 对紧邻岸线的干湿列，并对照各列的实际水源和干岸标高。[湖岸回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

核对地形缓化时，在种子 `41777` 的 96 个小型和 96 个中型布点分别量约 40 格范围内的高差。合计平均高差从 21.0 格降至 11.0 格，小型完整布局通过数从 3 增至 4，中型从 1 增至 7。这里统计的是抽样中的布局通过数。[灵域回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

检查灵域大陆是否被索引边界切断，可以在种子 `41777` 的新档比较 (-163872, -1) 和 (-163808, -1)。两处位于同一块大陆，跨越 X=-163840 的格边，两侧均为霜松雪谷。(-282822, -725285) 的封闭湖心是浅海，Y=52 为沙底。选址预览按存档 `structures.starts` 中含分件的主起点统计。该种子原点周围 5,120 × 5,120 格内，域中心选址前后大型宗门从 12 座降到 6 座。先加载超大型的外围分区 (30, 358)，再加载主起点 (31, 352)，两者均保存了有效分件；这里的坐标为区块坐标。 [地理回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java) · [存档起点导出](tools/cultivation-preview/SectStarts.java)

雪山出现长而平行的等高线时，分别核对自然高度场与雪峰表面规则。种子 `8761332135755848424` 的 `(222, 249, 8)` 在隔离档重新生成后可见山肩、沟谷和裸岩。在附近已加载的雪峰内每隔两格抽样，1479 个雪峰点中有 1024 个雪块、437 个石头。对照主世界时可从原版源码的 `NoiseRouterData`、`TerrainProvider` 和 `SurfaceRuleData` 找到地貌形状、细节强度和高山材质三个入口。 [灵域地表起伏](src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/CultivationRealmRelief.java)

洞天最初能注册，却在草地上一直被选址检查排除。该版本的 `#minecraft:dirt` 只包含泥土、砂土和缠根泥土。把草方块和灰化土明确列入可开挖地表后，在同种子新档找到了带泉池和孢子花的自然洞天。测试从草面与石层铺成的样地运行配置特征，同时检查泉池和洞顶装饰。[洞天实现](src/main/java/com/iafenvoy/mxt/sect/world/feature/BlessedGrottoFeature.java)

## 广场由底座和五个拼图模块组成

旧广场模板把铺路、围墙和各象限景观存在同一个 NBT 里。迁移后，部分景观带进了旧出口的铺砖和原先的穿行路。现在小型、中型和大型接引广场的底座在 `sect/plazas/bases/`，景观和中央纹样在 `sect/plazas/details/`。小型象限为 11×11，中型和大型接引象限为 17×17，中央纹样为 5×5。两种象限尺寸和中央纹样各有八种模板，四个象限独立抽取。

底座的拼图在当地坐标 y=2 向上连接，景观在 y=3 向下接收。中央的 `sect:plaza_anchor` 同时承担结构起始锚点和纹样连接，景观接收端使用 `sect:plaza_detail`。`SectStreetLayout` 把纵向接点纳入连通检查，装饰件跟随底座调整高度并共用地基。分件碰撞测试允许景观完整嵌在自己的底座内，仍检查景观之间和相邻建筑的重叠。 [拼图池模板说明](docs/sect-pool-prompts.md#广场景观和中央纹样) · [道路与拼图布局](src/main/java/com/iafenvoy/mxt/sect/world/road/SectStreetLayout.java)

清理铺路时逐层看 y=2 的铺面和上层装饰。贯穿庭院的旧路和重复收边恢复成草地或连续石坪，亭门和桥头保留短接道。用 Builder 俯视发现过一片落在铺砖上的荷叶。移到水面后，在模板资产测试里加了荷叶下方有水的检查。

## 广场里的异物可能来自另一座结构

种子 `6462276083531821053` 的大型宗门起点在区块 `(-559, 644)`。原版掠夺者前哨站起点在 `(-558, 647)`。帐篷、木堆和悦灵笼的分件进入了广场、引道和山门。只比对塔的位置会漏掉外围分件。排查时读两个起点的分件范围，再与广场 NBT 的实际方块对照。

`SectStructureSpacing` 保留村庄外 48 格缓冲。对前哨站先按原版布点、频率、生物群系和排除规则确认候选，再按各分件的包围盒检查宗门占地。同种子新档验证了前哨站保留 13 个分件，冲突的宗门起点被跳过。 [选址避让](src/main/java/com/iafenvoy/mxt/sect/world/structure/SectStructureSpacing.java) · [同种子回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/OverworldGameTests.java)

## 区块顺序和定位

大型宗门从世界种子和原始地形推导同一份规划，主广场和功能分区分别登记结构起点。跨区道路按接缝分段，各段落在可被对应起点引用的区块范围内。验收时让远端分区先于入口生成，再检查两端路面和桥栏接缝。用 `/locate structure sect:large` 找整座宗门的入口，`#sect:all` 也包含局部分区。

`/locate` 结果要能在对应区块真正生成。先按候选和核心地形筛选，再做必要的布局核对。小型和中型对尚未生成的候选会验证拼图在拟合后确实有构件。大型需要一致的分区规划。优化时分别测三种规模、已生成与未生成候选，并进新档核对定位结果。细粒度铺面、河床和桥墩的工作留给需要这些数据的阶段。 [大型分区实现](src/main/java/com/iafenvoy/mxt/sect/world/structure/sect/LargeSectStructure.java) · [定位实现](src/main/java/com/iafenvoy/mxt/sect/world/structure/sect/SectLocate.java)

复查灵域索引定位可在种子 `41777` 的隔离专用服务器从 `(0, 80, 0)` 执行县城和四种宗门的原版 `/locate structure`。检查定位时目标完整区块仍未加载，再请求其结构起点状态，五个目标均生成有效起点。小型宗门首次查询约 17.9 秒，同进程重复查询低于 1 毫秒，重启后首次约 54 毫秒。混合标签 `#sect:all` 仍会搜索外围分区。 [灵域定位入口](src/main/java/com/iafenvoy/mxt/sect/world/dimension/CultivationRealm.java) · [索引实现](src/main/java/com/iafenvoy/mxt/sect/world/structure/CultivationLocate.java)

种子 `41777` 的灵域可在 `(2352, 0, -1264)` 复查大型宗门外围分区。分区目标、混合标签 `#sect:sect` 和混入原版要塞的查询都返回区块 `(147, -79)`。带引用的查找将该起点的引用数更新为 1，再查会跳过该起点。[生成器定位入口](src/main/java/com/iafenvoy/mxt/sect/world/dimension/CultivationRealmChunkGenerator.java)

验证外围分区的冷缓存检查时，用区块票据请求 `STRUCTURE_STARTS`，同时记录检查线程及服务器 tick。种子 `-749911992652923195` 的隔离新档清空布局缓存后，`(12, 70)` 在世界生成线程被地形粗筛排除，整宗规划次数为零。随后外围 `(40, 16)` 先于超大型主起点 `(24, 25)` 生成，两者只计算一次布局。外围起点完成前服务器继续执行了 150 个 tick。 [外围起点检查](src/main/java/com/iafenvoy/mxt/sect/world/structure/sect/LargeSectStructure.java)

种子 `41777`，从 `(4805, 70, -7981)` 定位小型宗门曾返回区块 `(134, -522)`。按距离展开候选后返回更近的 `(406, -417)`，生成目标区块后确认起点有效。同种子的 `(-157, 85)` 曾通过广场粗筛却排不出完整分区。间距改为 5～10 区块后，该起点已能生成完整布局，GameTest 检查其占地避让。 [查找实现](src/main/java/com/iafenvoy/mxt/sect/world/structure/sect/SectLocate.java) · [主世界回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/OverworldGameTests.java)

## 街道、桥和建筑的验收点

- **地形与接口**　道路中心线对正出入口。相邻短坡尽量合成平缓坡段。检查路面上方净空、架空地基、临空栏杆和断头处收口。栅栏沿道路方向接续，转角再按实际相邻栏杆更新。
- **桥与分岔**　海岸接缝回归使用种子 `2057680977902453974` 的三段原始街道。加广场拼图会改变后续随机抽取，桥缝测试因此固定道路模板和位置。它检查两段同高、桥栏连续、木桥原木桥墩和末端栅栏。随机布局覆盖由多种子测试承担。 [桥梁回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/BridgeGameTests.java)
- **屋面与灯具**　用 Builder 核对群青瓦片的实际坡向和拱脚，再到屋内检查封板与顶光。两格高的宋式木窗用一个方块并给模型上半部留空间。灯笼靠梁底或底座固定，大门柱子保持连续。 [模板回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/TemplateGameTests.java)
- **环境装饰**　铺面通行测试看实际碰撞形状。落叶可以出现在新生成区块的预览里，低矮、可通过的装饰和堵路方块需要用实际碰撞判断。雪和植被的检查结合构件铺面高度，草地景观仍按自己的地形规则处理。 [铺面判定](src/main/java/com/iafenvoy/mxt/sect/world/road/SectPaving.java)

相同高度的街道出口之间，局部旱地起伏可优先填平或削平。超出道路允许的填挖量时，路面逐格退回贴地高度。上坡半砖沿用可对应的铺面材质。模板里的落地灯笼和程序路灯会把承重半砖补成同材质双层半砖，悬挂式灯笼下方的铺面继续按道路标高处理。 [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/RoadGameTests.java) · [照明回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/TemplateGameTests.java)

大型宗门主路可在两座错开的广场间转向两次，过弯处留平坦平台，跨区归属按主轴坐标拆分。种子 41777 的起点区块 (1, -77) 复测了 32 格横向错位，先生成远端分区，再检查两处转角的实际路面和三格净空。岸边院落用采样比例和最大水深限制占水，中心的小水坑也按同样的深度和占水比例检查，铺面须高于水面。 [大型分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/DistrictGameTests.java) · [岸边地形回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/TerrainGameTests.java)

种子 41777 的大型宗门起点 (1, -77) 在扩建后实测生成六个分区。先检查远端起点，再加载两处丁字口，确认北、南支路各有连续路面和净空。近距离分区按两中心之间划分局部拼图占地，折线的横段在两处路口之间拆给不同区块起点。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/DistrictGameTests.java)

排查整座院落下沉时，分别比较原始地形的占地四边和内部。之前内部最低地面会压低平台标高。现在按四边地表的采样平均值取首选标高，内部采样用于检查水面和填挖能否落地。地形回归将台地内部降低 12 格，验证中型广场的拼图高度和大型起点的规划高度都贴合四边。种子 `41777` 的 `(1, -77)` 新档中，主广场四边平均为 Y=67，内部最低采样为 Y=63，主广场由旧算法的 Y=65 升至 Y=67，两处丁字路口通过路面和净空检查。 [地形标高回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/TerrainGameTests.java)

跨区环路在功能建筑选址前由空闲出口和地形决定。环路的两端出口可能不在同一轴，分段接缝要放在直段，并检查每一列路面都在所属区块起点的引用范围内。种子 `41777` 的 `(-157, 85)` 实测两边分区各生成自己的铺面，转角和两端入口都可通行。同种子的 `(1, -77)` 找不到合适的回接路，仍生成六座分区和五条基础道路。主世界步行验收看碰撞形状，接缝附近的自然藤蔓可以通过。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/DistrictGameTests.java)

取消环路数量上限后，平地回归验证了同一布局可闭合多条环路，并检查出入口独占、分区接缝和路边建筑的入口。种子 `41777` 的 `(-157, 85)` 新档中，沿环路实测有 15 处建筑入口，路面与入口接道可通行。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/DistrictGameTests.java)

三级分区的起点可能超出原先的侧向搜索范围。验收时先定位未加载的三级分区，再检查它的实际起点、道路接缝和区块引用范围。种子 `41777` 的 `(164, -238)` 新档生成十个分区，其中三个是三级分区，三条接续道路的接缝均可通行。平地回归覆盖最多十二个分区。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/DistrictGameTests.java)

种子 `-621137405155164151` 的大型宗门起点区块 `(85, -76)`。下沉院落在 `(1192, -1144)`，四边地表中位数为 Y=63，边缘一处最低为 Y=51。原本边缘填高上限把全院压到 Y=58。给少量低处增加承托深度后，同种子新档中的院落铺面为 Y=63，两处接口均可通行。短街道回归另外放置 5 格高石块，确认生成铺面时实际切除了凸起。 [主世界回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/OverworldGameTests.java) · [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/RoadGameTests.java)

验证结构集的 `max_expansion_iterations` 时，要显式让服务端覆盖包排在 NeoForge 的 `mod_data` 后面。种子 `41777` 的平地新档用数据包配置为 `2`，起点区块 `(-76, -234)` 生成了两个第四层分区，两者均可在区块加载前定位。 [数据包设置](docs/sect-worldgen-design.md#大型宗门的分层生成)

排查桥上缺灯时，同时看整段桥和逐格接片的模板，以及程序灯位是否落在桥跨上。黑石短接片自带石柱和下半砖柱帽，普通路灯会跳过这个高度。桥灯按完整桥跨安排，灯笼可落在加厚后的原材质柱帽上。种子 `-621137405155164151` 的新档验证了 `(1129, 71, -1243)` 的黑石桥接片，以及浅石桥和木桥上的灯。 [桥梁回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/BridgeGameTests.java)

扩大迭代轮数时，选址、各分区反查主起点、定位和避让都要使用所属规模的结构集。种子 `41777` 的平地新档实测 `sect:enormous` 在 `(324, -952)` 完成六轮，距主起点 50 区块的分区可定位并生成。普通大型用数据包改为十轮后，`(244, -476)` 的布局走完十轮，71 区块外的分区仍能找到对应起点。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/DistrictGameTests.java)

`placement.distinct` 引用外围结构的注册 ID。验证时让 `sect:large` 指向 `sect:outer_courtyard`，将迭代次数设在另外命名的 `sect:outside_config` 结构集中。平地新档按该配置扩展两轮，`(-53, -239)` 的第四层分区可定位并以 `sect:outer_courtyard` 生成。 [配对实现](src/main/java/com/iafenvoy/mxt/sect/world/structure/sect/SectPlacementLinks.java)

主结构和外围定位共用主结构集的网格。种子 `41777` 的平地新档使用 `spacing=40`、`separation=24`、`salt=123456` 和 `triangular`，占地保护沿两个轴均以三个网格为步长选取候选格。主起点区块为 `(-113, -112)`，扩张两轮后，普通定位、混合目标定位和需要记录引用的定位都找到了 `(-89, -118)` 的第四层外围分区。 [网格与迭代配置](docs/sect-worldgen-design.md#大型宗门的分层生成)

补角同时占用两座相邻广场的出口，平台与两条接路一起提交。反查分区起点时，第四角的横纵坐标各来自一座已有广场，可能和主起点处在同一横排或纵列。种子 `41777` 的平地新档中，从 `(-235, -315)` 出发可在新区块生成前定位第四角 `(-235, -321)`，并确认两条接路的广场出口与接缝可通行。该布局的主殿在 `(-3576, 73, -5017)`，通过旋转后的南侧模板接口接上广场。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/DistrictGameTests.java)

道路中一片呈对角线散开的水，先逐层查看铺面及水的 `level`。种子 `8217853679672511494` 的超大型宗门起点 `(647, 640)`，铺面 `(10556, 73, 10248)` 上有流水，源头在北侧崖壁 `(10551, 76, 10244)`。保留原道路布局的同种子新档复现了原版泉眼，并验证拦截后铺面上方为空气。优先尝试更多弯道后，同种子起点的主路改向西并出现折线，续支路 `(627, 647)` 可先于主区定位并生成。深层支路允许转向后，沿街院落需共同预留其他分区的广场，避免侵入邻区模板。 [泉眼拦截](src/main/java/com/iafenvoy/mxt/sect/mixin/feature/SpringFeatureMixin.java) · [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/DistrictGameTests.java)

两格宽折返梯的接缝要选只穿过一次的直段，并逐个踏面核对所属分区的引用范围。设定高差上限前，隔离测试验证了 129 格长的折返梯跨区接缝。当前道路回归检查上行和下行各 2、3、15、16 格的高差。三方向均有相邻广场的平地样本在 120 个种子下都补上了中心，且每座都接通三条路。 [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/RoadGameTests.java)

主路从侧面进入末端广场时，铺面的分段线按转弯位置和两区块起点的引用范围计算，沿街建筑也用这条分段线划分。种子 `41777` 的平地新档中，主起点 `(0, -159)` 的主路生成三个转角，尚未加载的祖祠分区 `(4, -139)` 可定位并先生成，西侧入口、三个转角及末段接缝均有连续铺面。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/DistrictGameTests.java)

排查双层围墙时，同时核对拼图模板两条相邻边上的压顶墙列和生成器补出的收口。石花窗也属于同一排墙。中型广场与外门院的门洞宽度相差两格，合并重复墙排时要清掉较窄门洞两侧各剩的一列。种子 `41777` 的平地新档中，中型宗门起点 `(23, 26)` 实测合并 62 列重墙并清掉 2 列门边残墙。 [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/RoadGameTests.java)

排查盘山梯和铺路护栏时，先看路外侧的墙和落差，再看横杆。程序在放栅栏前检查旁边一列，围墙和两格落差处跳过，三格以上的开放边缘放栅栏。转角灯独立放置。护栏的连接交给原版区块后处理。道路回归分别布置了贴墙、两格落差、三格落差，以及原版横杆接石头的样本。 [护栏放置](src/main/java/com/iafenvoy/mxt/sect/world/road/SectRailings.java) · [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/RoadGameTests.java)

排查窄梯切山时，同时检查铺面全宽相对原始地表的切深和放置时的净空。道路回归用横向岩脊验证绕行，用小幅起伏验证连续单向升降，并验证清除踏面上方三格仍保留第四格的岩体。种子 `-749911992652923195` 的超大型起点 `(24, 25)` 在隔离新档中重新选线，旧踏面坐标 `(702, 111, 378)` 恢复为天然石头，原始地表为 Y=117。同档用自然坡面 `(1232, 81, 432)` 到 `(1232, 87, 512)` 手动验证两格宽楼梯的规划和跨区块放置。路线单向上升六格，最大切深三格，四盏转角灯正常落地。 [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/RoadGameTests.java)

同种子布局有差异时，先核对生成规则版本，再用同一份代码建两份新档，对调主起点和最远分区的生成顺序，比较存档中的结构起点和分件。种子 `-749911992652923195` 的超大型起点 `(24, 25)`，两种顺序下宗门布局和分件一致。旧七格宽坡道在 `(572, 411)` 把 Y=112 的地表削到 Y=104，新路把该列铺面抬到 Y=107。原北侧道路在 `(651, 381)` 切了 10 格，新布局取消该段，原土层保留。新版两种顺序下，六个起点的分件和抽查区块的方块一致。 [跨区道路](src/main/java/com/iafenvoy/mxt/sect/world/terrain/SectTerrain.java)

验证台地边缘时，跨区块摆一段起伏坡、一处低洼和高崖，并让两个台地分件覆盖同一列。检查切深从平台向外渐减，低洼、高崖和水面保留，重叠列只修一次。种子 `-749911992652923195` 的隔离新档中，`(623, 416)` 的低地保持 Y=93，`(572, 429)` 的坡面削至 Y=108。该列最上方为草方块，往下五格是原位替换的泥土，第六格保留石头。 [修坡实现](src/main/java/com/iafenvoy/mxt/sect/world/terrain/SectTerraceEdge.java)

排查大型宗门变成平行直线时，同时统计续支路的路口朝向、实际铺面转角和不同支路间的连边。森林超平坦种子 `41777` 的 Impossible 试玩档以区块 `(0, 3)` 为起点，截图附近 `(-108, -4096)` 的北段存档里，抽样 58 座外围广场全落在区块 X 为 `-14` 与 `-8` 的两列。旧版只打乱间距并总先尝试直行，续支路没有平面弯道。按种子让同侧支路共用渐变走向并增加错位接路后，同种子新档四条支路均扩满 128 轮，有 367 段弯曲的续支路，跨支路连接从 32 条增至 226 条。逐个检查了跨区铺面的归属范围，主起点与最远分区均生成有效结构起点。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/DistrictGameTests.java)

北段俯视仍显示两条长链时，要统计每座广场实际接出的续支路数量和全图两轴的跨度。仅改变弯道方向和环路接法时，每座广场依然只能接出一座新广场。改成逐层遍历四向出口后，种子 `41777` 的广场横纵跨度为 3184 × 3136 格，131 座外围广场接出至少两座新广场，10 座接出三座。521 个起点使用了 12 轮额外扩展，达到了同规模的广场预算。预生成试玩档时，从全部实际分件包围盒取所占区块的并集。关服后验证了 22,563 个目标区块全部为 `minecraft:full`，521 个起点和 90,587 个分件均已保存。 [分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/DistrictGameTests.java)

排查山门被路网包住时，同时检查广场中心、闭环路面和建筑包围盒相对山门背面的投影。把门外半平面加入布局占地检查后，森林超平坦种子 `41777` 的 523 座广场都在接引广场一线或内侧。各方向的 60% 扩展判定在候选间距和错位之间复用，闭环候选也按一对广场共用一次 75% 判定。这个种子在加入闭环判定前后分别有 400 和 321 条闭环道路。 [规划实现](src/main/java/com/iafenvoy/mxt/sect/world/terrain/SectTerrain.java) · [闭环实现](src/main/java/com/iafenvoy/mxt/sect/world/terrain/SectLoops.java)

排查大型分区的院门捷径时，以旋转后的模板口和实际拟合铺面为准。确认接点的两列铺面同高、向内一格可通行，再检查中间四格宽的施工占地。用炼器阁与转过 90 度的主路模板做 GameTest，检查短巷贯通、路缘只打开两格，以及占地或积水阻断时跳过。山地样本用两端标高差八格的道路与横向岩脊，逐列验证绕行和三格切深限制。 [道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/RoadGameTests.java)

## 县城拼图与试放

县城底座以 `sect:city_center` 定位，让地块接点向底座包围盒内连接，让城门接点向外连接引道。原版拼图对底座内部和外部分别做碰撞检查，因此一个底座可同时承载两类接点。检查朝向时，地块的 `sect:city_lot` 朝街道回接，底座与地块接缝相邻两排踏面保持同高。灵域种子 `41777` 的区块 `(432, -96)` 已用 `/place structure sect:county` 的放置入口实测，铺面 Y=75。从两端引道之间逐格检查了七格宽路面及上方四格净空。试放前加载完整结构占地的区块。[县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

县城能手动放置却无法定位时，查 `data/sect/sect/structure_set/county.json` 和目标维度的生成器状态。种子 `41777` 的灵域隔离新档从 `(0, 0)` 和 `(8048, -11440)` 分别定位到 `(-1392, -864)` 和 `(5120, -9152)`。两处都有自然生成的有效起点，各保存 30 个分件，城内的安山岩铺面也已落块。客户端右键打开舆图后收到「清阴县」和两端引道，重新进档时即使城址区块未加载，仍可从存档读取县名和道路。县城和主路分别用图例开关控制。[县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java) · [舆图收录](src/main/java/com/iafenvoy/mxt/sect/atlas/storage/AtlasInfrastructure.java)

最新试玩档种子 `-7495830396461031125` 的 5,625 个已保存灵域区块内，无县城起点，有一个完整小宗门和一座以中型宗门登记的旧单屋。旧版在原点附近抽测的 16 个县城候选全被拒绝。县城地坪和坡道调整后，同种子在县城区块 `(0, 36)` 生成有效县城与原版村路连接，抽查 16 个道路区块的 354 个踏面全部落块。用村庄街道模板实际占用的列做避让，同时保留村庄建筑包围盒，可解决街道空白区域挡住寻路的问题。默认配置在该种子原点附近 `[-128,160)` 区块方形样本内得到 10 个有效县城候选和 6 处有效宗门起点。原单屋对应的 `(19, 0)` 在同种子回退测试中放置了 17 个小宗门分件。[县城与道路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java) · [宗门回退回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

舆图外路断成区块长度的小段时，检查预估线是否按潮湿区块裁切，或在缺乏铺面的区块被单独移除。预估以县城起点管理整条折线，县城起点加载后统一替换为道路计划中心线，途中已保存的踏面作为实测叠加。开发客户端已验证收到跨区块的连续预估线，加载途中区块后预估保持完整，并收到县城起点送来的连续道路中心线。[道路计划与预估](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoads.java) · [舆图更新](src/main/java/com/iafenvoy/mxt/sect/atlas/ContinentMapService.java)

验证舆图视角记忆时，给主手和副手各一张组件完全相同的地图，分别拖动、缩放、关闭，再通过物品正常打开。两张图恢复各自的原中心和缩放。首次开图时服务端补写名称可能替换客户端的物品堆实例，需把该次视角记到同步后的物品堆。放大旧档中的清阴县，隐藏主路时县名和图标仍显示，隐藏县城时两段引道仍显示。 [舆图界面](src/main/java/com/iafenvoy/mxt/sect/screen/gui/atlas/ContinentMapScreen.java)

验证舆图显示阈值时，在设置里把主路拖到「始终显示」、标记拖到「最大缩放」，点完成后检查原视角及两项生效，再换一张舆图验证客户端共用阈值。切到设置时舆图仍应接收服务端更新。重启客户端后可从 `config/sect-client.toml` 复核这两个值，恢复默认会将每个滑块恢复为各自的预设倍率。[舆图设置](src/main/java/com/iafenvoy/mxt/sect/screen/gui/atlas/AtlasSettingsScreen.java)

## 复现流程

检查大陆舆图与地形的吻合度时，用像素中心的世界坐标比较海陆、浅海、域号和主题。小于一个像素的离岸岛有放大的制图符号。种子 `41777` 的界域跨格样本在 `(-163840, 4607)`，内陆湖深水样本在 `(239492, -423872)`。真实客户端通过物品使用、滚轮、拖动和服务端回包验证标记，截屏前要等待地图界面实际渲染数帧。 [地理与制图回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

验收舆图图例时，先通过右键入口保存标记并等服务端回包，再点击右侧「地图标记」。隐藏时图标和文字一同变灰，原位置无法悬停或打开编辑，再打开图层可编辑原标记。用滚轮缩到最远再测「邻陆方向」，因为默认适配视图可能处在更近的比例尺。 [舆图界面](src/main/java/com/iafenvoy/mxt/sect/screen/gui/atlas/ContinentMapScreen.java)

舆图没有宗门时，分别检查维度区块存档中的有效 `structures.starts` 和舆图记录。云霄大陆种子 `8761332135755848424` 的探索存档保存了 28,744 个不同阶段的区块，其中的 52 个主起点候选均未通过生成检查。同种子隔离新档在 `(-296, 936)` 实际生成了小型宗门，打开舆图后已收录数从 0 变成 1。 [结构起点导出](tools/cultivation-preview/SectStarts.java) · [舆图收录](src/main/java/com/iafenvoy/mxt/sect/atlas/ContinentMapService.java)

大陆查找范围会覆盖深海。种子 `41777` 的 `(35000, 0)` 仍在原点大陆的查找范围内，区块群系为无尽海。验证舆图时，在这里使用空白舆图应显示 Action Bar 错误，服务端物品仍为空白。同一张图随后能在 `(0, 0)` 绑定，到大陆 `(-4, 1)` 使用时仍打开原点大陆。 [舆图绑定](src/main/java/com/iafenvoy/mxt/sect/atlas/ContinentMapService.java)

隔离服务端验证舆图词库时，先为宗门分配名称，再重载把宗门词池标签指向村庄词池的测试包。旧宗门保留原有词条，新宗门取得村庄后缀。测试包同时覆盖大陆的英文后缀，重载后的查询使用新译文。 [词库配置](research/cultivation-realm-worldgen.md#维度地图)

隔离服务端在大陆 `(-4, -9)` 写入舆图文件后，在对应维度的 `data/sect/atlas/-4_-9/` 核对了底图、宗门名、标记、勘测和定位缓存。第二次读取底图复用了原文件，重新打开存储也能读回宗门名称分配。 [舆图存储](src/main/java/com/iafenvoy/mxt/sect/atlas/storage/AtlasSheetStore.java)

验证维度生成参数时，专用服务器新档的 `initial-enabled-packs` 可用 `vanilla,mod_data,file/cultivation_settings`，让覆盖包排在 `mod_data` 后加载。种子 `41777` 使用大陆倍率 `0.45`、`6–8` 域和 `1200` 格浅海，在 `(-3528, -6600)` 生成的区块使用了配置的 `minecraft:ocean`，海床为 Y=50。当时的默认配置在同一位置生成无尽海。GameTest 同时验证了配置往返、同种子计划隔离、噪声路由、宗门选址和舆图栅格。 [生成参数](research/cultivation-realm-worldgen.md#数据包生成参数)

验证舆图宗门时，可在主世界打开种子 `41777` 原点大陆的绑定舆图。实机在修仙区块未加载时收到 1022 条宗门记录，全图只画超大型图标，逐步放大后能悬停选中小型宗门。强制生成起点区块 `(-25, -43)`，常规布局失败后会落成破瀑宗别院。标记从 `(-392, -680)` 修正到 `(-396, -684)`，API 返回同一个起点 ID 和中英文名称，存档区块中可验证灯笼和瓦顶。 [宗门 API](docs/sect-api.md)

种子 `41777` 在无尽海 `(-3528, -6600)` 可用 `/sect search continent 大陆` 找到赤岳大陆，点击坐标填入原版传送命令。在该大陆的 `(0, 0)` 执行 `/sect search sect BREAKING WATERFALL` 可用英文片段找到舆图上的破瀑宗。实机同时核对了空白舆图的第一次使用只绑定并播放一次制图声，第二次使用才打开舆图。

验证排他命名时，可用单词条大陆词库强制触发编号回退，并用不同中文、规范化后相同的英文词条覆盖单语冲突。种子 `41777` 的原点大陆在开发客户端和 API 中收到同一套 1022 组不重名的中英文宗门名，重启后按结构 ID 和起点区块比对全部一致。当前默认种子配置下，原点大陆的分配表位于修行维度的 `data/sect/atlas/0_0/sect_names_v1.dat`。

对照修仙维度雕刻时，可用种子 `41777` 的山地 `X=304–463, Z=208–367`。读取两份新档中同一批 `minecraft:full` 区块，按列统计地表材质并抽取同一 Z 坐标的剖面。密度回归在 400 条列中测到 175 条含地下洞穴，4 条在距地表 18 格以内仍有岩石盖在空腔上方。复用滴水石簇时要检查放置高度，原版放置配置在修仙维度会把滴水石铺到山顶，这里使用地表下的高度范围。 [区块地形](research/cultivation-realm-worldgen.md#区块地形)

1. 记录种子、结构 ID、起点区块或现场坐标。按需要读取存档的结构起点、模板路径、旋转和包围盒，确定问题发生在模板、拼图放置、地形适配还是结构重叠。
2. 改好后先验证相关 NBT 和池引用，再在同种子的新档比较相同区域。视觉验收使用 Builder MCP 的 `open_project(path)` 单开实生成的 NBT，配合 `set_camera` 和 `capture_screenshot` 看俯视与斜视。
3. 用对应 GameTest 固定可复现的几何或生成条件。完成资源打包后，按需检查 JAR 中的 NBT 和模板池是否就是本次修改的文件。

2026-11-28 清理广场象限的旧穿行路后，Builder 单开复查了新档生成的接引广场。主路贯通，GameTest 日志报告 27 项必需用例通过，Gradle 构建成功。

县城斜路可用长渊大陆种子 `6937823846792037109` 复测。新档中县城起点为 `(1, 23)` 和 `(3, 63)`，先加载道路中段 `(5, 43)`，再逐块加载全线。道路覆盖 43 个区块，1,391 格铺面可经上下至多一格的相邻路面连到两端。测试舆图时重启后再读已确认线，检查负斜率路段的两个端点按原顺序保存，并分别切换县城和主路图层。

验证舆图上的占地范围时，可在长渊大陆先打开一份只有旧县城点记录的舆图，再加载 `(1, 23)` 和 `(3, 63)`。两处都应更新为与城墙底座对应的 97×113 格范围。种子 `41777` 的超大型宗门主区可用 `(0, 6)` 复测，周围已加载的六个外围分区分别显示浅色范围，宗门数量只计主区。悬停范围边缘仍可查看信息。

核对县城地名时，放大到地名可见，点击图例的「县城名称」应隐藏地图标签及悬浮提示里的地名，并保留城墙范围。关闭「县城」应隐藏整层，重新打开后应恢复此前选择的地名状态。开发客户端已走通两种开关顺序。

复查舆图悬浮提示时，把地图缩到最远。悬停邻陆箭头显示大陆名称和到本大陆中心的距离。此时可见的县城或宗门即使没有地图文字标签，悬浮提示仍显示名称。关闭对应的地名图例项后，提示保留类型和坐标。

同一座县城接多条路时，使用长渊大陆种子 `6937823846792037109` 的新档，检查起点 `(-137, 32)` 到 `(-146, -14)`、`(-193, 14)`。两条路线共享一段真实城门引道，检查跨区块步行连通时要把共用踏面也计入。重开舆图后两条实测线应同时存在。验证旧宗门占地合并时，用种子 `41777` 的白碑宗主区 `(0, 6)` 和六个已生成外围区，检查浅色叠层只描合并后的边缘。

排查县城预估误报时，可用种子 `6388536573563243916` 对照两个起点。粗略地形会接受 `(-56, -1)`，但完整规划拒绝该县城，放大舆图不会出现县城图标。县城 `(-131, 15)` 的真实布局中心为 `(-2096, 240)`，实机可先等舆图显示同址的候选点，再生成区块检查它变成范围。该种子的 `(-538, -623)` 也可验证统一入口生成的 119 件原版沙漠村庄。

县城改用共用选址后，种子 `6388536573563243916` 的舆图直接排除旧误报起点 `(-56, -1)` 及其道路。长渊大陆种子 `6937823846792037109` 可在新档先打开舆图，再加载 `(-137, 32)`。客户端在首次收到舆图时已收到县城点，区块加载后同坐标更新为城墙范围。该种子的 `(312, -47)` 通往 `(270, -80)` 和 `(369, -35)`，新档生成后两条路分别有 2,431 格和 2,615 格连通铺面。[县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

验证探索顺序时，可用种子 `6937823846792037109` 的灵域新档先请求道路中段区块 `(294, -67)`。专用服务器实测铺出 48 格路面，县城起点 `(312, -47)` 和 `(270, -80)` 在请求前后均未加载。确认路线坐标时可用独立的生成器结构状态查询，保留实际区块生成用的道路缓存为空。[逐区块铺路](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoads.java)

验证县城主路撤销时，使用种子 `6937823846792037109`，先打开舆图，再加载起点区块 `(-672, 513)`。至 `(-665, 552)` 的路线未通过铺设，客户端擦除该线。至 `(-670, 464)` 的路线通过，实线路径延伸至旋转后的城门，重开舆图后两条路线仍各自保持核验结果。`city_county_road_grading` 可复测浅水跨区块桥梁的落块、栏杆和桥下净空，以及高差处贴地铺设与县城外围护坡。[县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

县城比例 2.5、试连距离 2,048 格和连线概率 80% 的默认规则可用种子 `6937823846792037109` 复测。起点区块 `(-555, -679)` 通往 `(-538, -617)` 和 `(-521, -764)`。专用服务器新档先请求 `(-552, -648)`，第一条路在该区块铺出 48 格，两端县城仍未加载。验证连线抽签时，可保持种子和距离一致，对照概率 `0.8` 与 `1.0` 的舆图候选边，前者应是后者的真子集。[县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

比较道路候选上限时，用种子 `4250024004474560073` 的原点大陆，将 `county_road_candidate_limit` 从 2 改到 3。舆图保留原有的 88 条预测道路并增加 9 条，其中 `(-211, 263)` 到 `(-297, 283)` 的新增路线可先加载中段 `(-254, 272)`，该区块实测铺出 30 格路面，两端县城仍未加载。[县城道路](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoads.java)

县城陡梯可用种子 `2862185150310403812` 的县城起点区块 `(-7, 63)` 复测。东门引道从 `(-75, 84, 1040)` 到 `(-56, 72, 1040)`，相邻高差连续时用朝上坡的磨制安山岩楼梯，其余单级高差用半砖。专用服务器新档实测 20 排中心踏面中的 8 排是楼梯、4 排是半砖，沿行走方向逐半格采样碰撞表面，最大高差为半格。`city_county_gate_stairs` 覆盖分件存读和四个朝向的五格通行面。[引道实现](src/main/java/com/iafenvoy/mxt/sect/world/road/SectStairway.java)

县城道路合流可用种子 `6937823846792037109` 复测。县城 `(314, -122)` 到 `(325, -59)` 的路在 `(308, -119)` 与另一条道路合流，专用服务器新档实测该区块保存两条完整连线，只铺了 48 格路面。同种子先加载 `(-551, -645)` 时也铺出 48 格，两端县城 `(-555, -679)` 和 `(-538, -617)` 均保持未加载。`city_county_road_merge` 覆盖反向合流、交叉和错层，`city_county_road_vegetation` 覆盖截断高树干和竹秆、保留路肩植物及共用区块的路线存读。[县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

温带低地群系可用种子 `41777` 的新档复测。原点大陆以 160 格步长采样，平原占 7,725 个点，竹林占 570 个点，约占温带低地的 6.9%。实测区块 `(-24, -12)` 保存原版平原群系且没有竹子，`(-48, -52)` 保存原版竹林群系并长出竹子。新增的原版平原村庄 `(215, -52)` 占用原中型宗门测试点附近的保留区，`cultivation_realm_relief` 改用同片低地的 `(204, -51)`，实测生成 27 个分件。[灵域回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

移除内置自定义群系后，用同种子新档复测原版平原和竹林两个区块，并确认服务端群系注册表没有 Sect 提供的条目。将测试区块的群系调色板替换成已删除的竹林 ID 后，Minecraft 的区块读取器将该条群系读为原版平原。数据包的 `biomes` 覆盖值由维度定义单独解码，必须引用已注册群系。[群系覆盖](research/cultivation-realm-worldgen.md#数据包生成参数)

县城路网降密和村庄接路可用种子 `6937823846792037109` 的新档复测。原点大陆有 196 个预测县城和 150 条预测主路。村庄起点区块 `(-452, -454)` 的草径覆盖 11 个区块，296 格路面连通原版村街和县城主路。区块 `(234, -304)` 在方块 `(3746, 84, -4853)` 处保存两条主路的分件，共用五格宽的铺面。同种子以 160 格步长采样温带低地时，森林、平原和竹林分别占 3,860、2,933 和 925 个点。[县城道路设计](docs/sect-city-road-design.md)

县城比例按大陆宗门主起点规划数复测。种子 `41777` 的原点大陆为 87 座宗门和 218 座县城，`6937823846792037109` 为 117 座和 293 座。用数据包把后一个种子的 `county_to_sect_ratio` 改为 1.5，同一大陆为 117 座和 176 座。默认新档先加载道路中段 `(-485, -524)`，铺出 32 格路面且两端未加载，再加载 `(-490, -494)` 和 `(-478, -536)`，两座县城的完整布局与舆图城心一致。[县城选址](docs/sect-city-road-design.md)

舆图跨维度回归可用数据包新增 `atlas_test:second`，使用 `sect:cultivation_realm` 生成器，设置 `salt: 101`、`continent_scale: 0.55` 并固定为四个界域。在两维度的 `(0, 0)` 大陆分别提交图钉，再从默认灵域打开自定义维度的舆图，核对同编号舆图各自的底图和图钉。退出后两个维度目录各有底图、群系勘测和图钉文件。罗盘跨维度时仍保存其原目标的 `GlobalPos`。`cultivation_realm_atlas` 验证舆图和罗盘的绑定缺少 `dimension` 时返回解码错误。[物品绑定](src/main/java/com/iafenvoy/mxt/sect/atlas/ContinentId.java) · [舆图服务](src/main/java/com/iafenvoy/mxt/sect/atlas/ContinentMapService.java)

县城的异步铺路可用种子 `6956860920541050798` 的隔离新档复测。先强制加载中段区块 `(73, 39)`，同时保持县城起点 `(129, 33)` 和 `(1, 16)` 未加载。区块先返回并保存待铺路附件，后台计划发布后原地铺出 76 格。该次原点大陆的首轮后台规划约 204 秒，压缩计划约 1.15 MB。重启后中段和路网可直接读取，两端仍未加载。补铺使用已加载区块，先从待铺队列取工作再下方块。延迟写入禁用跨区块形状更新，避免写入时重新进入区块生命周期。无人专用服务器测试时设 `pause-when-empty-seconds=-1`，否则服务器暂停后要等下一次正常 tick 才会补铺。[道路计划](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadPlans.java)

`city_county_road_fallback` 用同一段水面分别验证可架桥河流、不可架桥湖面、桥跨配置、保留区截断和在直路爬不上去的坡面折返。`city_county_road_atlas_coverage` 验证斜线跨越正负区块时，已铺区间相接且不会给渡线着深色。真实客户端用服务端发出的测试线路核对深色实路、浅色续接和渡口虚线。[县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

舆图界域描边可用灵域种子 `-6559830420390047735` 的原点大陆复验。放大后分别悬停在底图采样格 `(240, 268)` 两侧的界域，截取交界局部并按描边色 `#A85029` 比较像素。真实客户端两侧截图的 2,299 个高亮像素完全重合。两域交界由底图归属采样生成共用线，悬停时只给该线换色。 [舆图界线](src/main/java/com/iafenvoy/mxt/sect/screen/gui/atlas/AtlasBorders.java)

舆图道路重影可用种子 `6956860920541050798` 的清和城 `(163, -13)` 与凤田城 `(129, 33)` 之间的主路复验。复制旧档后，在大陆计划仍加载时打开舆图。两城间的 80 个已勘测区块在地图上拼成实测走向，旧的近似折线应当已经擦除。真实客户端还通过服务端勘测回调复验了逐段更新。每次更新替换整条路的显示状态，铺完后只保留深色陆路和独立的渡口虚线。 [舆图道路同步](src/main/java/com/iafenvoy/mxt/sect/atlas/ContinentMapService.java)

县城道路没有开始铺设时，先同时查灵域区块的 `sect:pending_county_road` 附件、`sect:county_road` 起点和已发布的 `*.roads.gz`。种子 `6956860920541050798` 的复现档曾有 8,065 个待铺标记、零主路起点与 98 条舆图粗线。分批发布后，在存档副本先加载桃渡城 `(-21, 3)` 至广泉城 `(1, 16)` 的中段，约 2.3 秒即在区块 `(-11, 9)` 铺出 61 格，大陆仍在规划。再加载整条路线的 31 个区块，核对 1,395 格路面均为道路材质，中心线端点连续。重启后实路和该批计划保留。真实客户端同时显示实测中段与从同一曲线续接的待铺段。专服调度探针用两个相距 2,400 格的玩家位置验证轮流选取各自附近的任务，并核对直角控线重整和 Bézier 采样。 [后台调度](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadPlans.java)

`city_county_road_fallback` 增加了 88 格水平距离、32 格高差的坡面。常规整坡能铺出直路，县城道路仍应试出通达两端且左右展开的盘山路。`city_county_road_atlas_coverage` 同时核对，简化浅色线后保留约 30 格侧移的主弯、已铺路段的接缝、渡口和显式断口。检查选线时使用新档或尚未发布道路计划的大陆。 [县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

复查舆图断路时，可用 `city_county_road_atlas_coverage` 测试已加载但没有道路的区块。服务端仍下发预测路线和已勘测的区块坐标，客户端只在未勘测处绘制浅线，并保留实铺线和已勘测的渡线。开发客户端覆盖了开图收到历史勘测、正在看图时收到空区块更新，以及设置中仍有预估主路开关。旧存档会在区块加载时补记此前缺少的勘测记录。

旧粗规划没有记录预测段是否跨水。复查航线时，用种子 `6956860920541050798` 的复制档打开大陆舆图。把测试档里 `(5051, 4116)` 到 `(4123, 7467)` 的航线留在预测状态，可核对海段的浅色虚线。保留 `(5358, 103)` 到 `(5228, 940)` 的航线勘测记录，再隐藏预测主路，可核对码头间的深色虚线。`city_county_road_atlas_coverage` 另外覆盖过水折线的两岸勘测及预测撤销。 [舆图回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)


用种子 `6956860920541050798` 验证区块生成时的道路拟合。隔离客户端先加载长阴城至桃渡城之间的沙漠神殿周边，神殿起点区块为 `(-21, -12)`。共检查到这条路的 406 列实际铺面，所有检查的道路分件都避开神殿水平包围盒 `X=-336…-316, Z=-192…-172`。使用舆图物品后，同一条边在客户端收到 6 段实测线与 4 段尚未施工的粗线。排查新版时直接检查各区块的 `sect:county_road` 起点和 `county_trace`。 [区块施工](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadPlans.java)

粗算道路的控制点都在 Y=0。远绕候选筛选要使用 X/Z 范围，否则县城地面高度组成的三维包围盒会误删候选。用种子 `6937823846792037109` 在同一大陆对比两城直线和粗算折线，在直线碰到河流的 13 条主路中，9 条粗算线的河面采样点减少。 [县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

广泉城东南的村庄可用种子 `6956860920541050798` 的存档复测。村庄起点区块 `(24, 40)`，标记坐标 `(377, 633)`，默认名为白洼村。隔离客户端从服务端收到村庄记录后，舆图用直线从 `(331, 565)` 接到 `(413, 628)`。`city_county_dry_bridge` 验证 23 格深的干峡谷架出五格宽桥面，桥墩落地，缩短桥跨配置会阻止该桥生成。 [县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

道路 v31 可用种子 `6956860920541050798` 复查海岸并行路。旧档在 X=-1450、-1360、-1250、-1120 的 Z=-4445…-4400 范围各有两条施工中心线。同种子隔离新档在这四个截面各铺一条五格宽路。桃渡城南门可对照粗线、施工中心线和真实铺面，留意原本各自绕向引道的两条支路。三条平行路线的对照用六个不同端点，核对共享段内只有一条物理边且六个端点均有路。跨海可直接加载码头端点 `(5358,63,103)` 和 `(5228,63,940)`，两岸均有实铺平台和完整渡线，存档中查到三艘云杉木船。种子 `6937823846792037109` 的原点大陆对接城门后共有 290 座县城、558 条物理边，逐边检查割边数为零。 [并行合流](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyParallelRoads.java) · [区块施工](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadSections.java)

种子 `5199145417872916283` 可同时复测出城交叉、长并行路和城门桥。鹿桥城南门的县道从 `(-480, 441)` 共用到 `(-480, 477)`，再往临丘和西南分岔。碧泉州从 `(1152, 672)` 到 `(1536, 1248)` 共用 576 排铺面。临丘县北门的引道末端 `(-416, 151, 648)` 与县道首格 `(-416, 151, 647)` 均在桥面标高，对岸接点为 `(-414, 149, 634)`。同种子隔离新档实测两侧都有木桥铺面。比对整个大陆路网时，修正前后均为一个连通分量，只有同一条既有割边。 [县道施工](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadSections.java)

同一种子的县城起点 `(111, 145)` 可复测城墙外高坡。县城地坪为 Y=161，西墙在 X=1720。取西墙外两列并避开西门引道，旧档最高实底为 Y=190，新档为 Y=160。贴墙十格内横断面相邻列的最大高差由 12 格降为 1 格。核对实底时跳过附在崖壁上方的发光地衣和雪层。回归样本给坡面加入雪块、矿石和浅空洞，并检查护坡跨区块存读与外沿接回原地面。 [县城护坡](src/main/java/com/iafenvoy/mxt/sect/world/terrain/SectTerraceEdge.java)

种子 `5199145417872916283` 可复查县城出门接坡。北门县道路首格 `(-6640,99,-3977)` 后连续上坡，西门首格 `(4327,91,-8624)` 后连续下坡。县城 `(111,145)` 的东门首格 `(1865,142,2288)` 面向横断面高差超过十格的坡面，需要延长直段以留出爬升距离。隔离新档核对了这三处的规划连通、实际引道末格和出门后四排中心铺面，也复验了临丘县北门的木桥。排查断口时先核对城门末端标高、路面全宽的地形和结构保留区，再查直引道与粗线曲线之间是否残留短急弯。 [县道施工](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadSections.java)

同种子可复查两类合流短岔路。`(-288,338)` 附近的短环在清除空支路并合并二度接点后可识别为三角环。`(7,117)` 路口往东的支路曾绕到北支路一侧，在 `(70,72)` 附近二次相交。隔离新档的区块记录显示，前者只铺一条贯通路线，后者两条支路各自从路口接出。对比整张大陆路网时，所有县城连通分组及删除割边后的县城分组均一致。 [县城回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

核对舆图单格界域描边时，用种子 `5199145417872916283` 的原点大陆，在 1024 底图采样格 `(522,657)` 放大晨野域西侧河道。存档栅格该格的归属值为 11，周围八格均为 9。客户端收到舆图后将该格显示为 9，底色、界线和悬停使用同一份显示栅格。实机复测小菱形消失，河沿描边仍连续。测试也核对了斜向相连的域格、离岸岛和河道标记。 [舆图绘制](src/main/java/com/iafenvoy/mxt/sect/screen/gui/atlas/AtlasInk.java)

用种子 `5199145417872916283` 的原点大陆可复查晨野域附近两类舆图碎格。三界交会的 `(510,569)` 原为域值 9，四邻中三个为 11、一个为 3，四个斜邻中另有三个为 11。河岸的 `(516,581)` 原为域值 9，四邻均为 11，仅一个斜邻仍为 9。真实客户端打开舆图后，两格的底图和悬停归属都读作 11，交会处短闭环消失，三条边界仍相接。补测覆盖两边各占两格的交界、连续的斜向域格和离岸岛。山峰符号宽度从 8 缩到 6 个制图单位，山地符号采样间距从 `10×11` 缩到 `8×9`。[舆图绘制](src/main/java/com/iafenvoy/mxt/sect/screen/gui/atlas/AtlasInk.java)

复查大陆底图提前落盘时，可用种子 `5199145417872916283` 的隔离新档，在无玩家且关闭结构生成的专服加载灵域原点大陆中心 `(287,-392)` 附近。首次请求区块后约 1.1 秒写出 `0_0/raster_v6.dat`，解压后有 123,192 格陆地界域像素。同档副本首次用物品打开舆图时，客户端收到并显示底图，缓存文件的内容和修改时间均与开图前一致。加入支脉后底图路径使用 `raster_v7.dat`，已有大陆会在下次取图时重绘山脊。 [大陆舆图服务](src/main/java/com/iafenvoy/mxt/sect/atlas/ContinentMapService.java)

同种子可复查山地县道挖槽。旧档在 `(-128,124,130)` 与 `(-413,158,576)` 各有一处切入自然地表九格的铺面。新档同坐标为天然石块。第一处周围 44 格内有 785 列县道铺面，按原始地面复算最深削坡为两格。第二处附近路线改走西侧。粗规划回归用中心线在 Z=48 的窄谷检验细网格搜索，施工回归另检查居中岩脊和城门外的深切限制。 [县道生成设计](docs/sect-city-road-design.md)

用种子 `5199145417872916283` 的灵域新档复查短凹地和高岸河桥。`(-485,156,495)` 实际铺出云杉木桥面，原地面为 Y=150 且无水。`(10109,83,-3851)` 实际铺出深色橡木桥面，原河面为 Y=69，河床为 Y=68。筛选复测路段时先取粗线穿过淡水河道的路段，再按两侧各 60 格内较低一侧的岸高排序，最后核对实际铺面。`city_county_sloped_bridge` 用两岸相差八格的河谷检查正反向施工，`city_county_dry_bridge` 检查能贴地修路的短凹地优先架桥。 [桥头与跨距](src/main/java/com/iafenvoy/mxt/sect/world/road/CountyBridgeSpans.java)

同种子可用 `(-481,155,513)` 核对两格浅沟的木桥，桥面下一格为空气。以 `(-1554,-6048)` 为中心查看 53×53 格，旧档断口一侧有 110 列县道铺面，新档在同样已生成的 16 个区块内保存了连成一片的 265 列铺面。沿岸路可在 `(768,64,10438)` 查看，所属粗线段有 140 列碰水，细规划在岸上铺出步行道路。`city_county_road_fallback` 用相邻两处水湾复查同岸路线，并保留必须连续渡运的对照用例。 [县道回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

干桥要求地形下切至少 5 格，且水平跨度不超过落差的三倍。种子 `5199145417872916283` 的旧档在 `(-481,155,513)` 铺出云杉木桥。同种子新档的路改经西侧 `(-490,157,513)`，实测为有石砖地基的五格路。往北在 `(-483,156,492)` 仍有木桥。`city_county_dry_bridge` 用跨度 24 格、下切 6 格的缓洼检查贴地铺路，并用跨度 10 格、下切 5 格的陡沟检查木桥。[桥梁门槛](docs/sect-city-road-design.md#县城原型)

复查天然山地宗门时，可用种子 `5199145417872916283` 在灵域从远端分区向山门加载。大型 `sect:mountain_sect` 起点区块为 `(-6210,-1641)`，有四峰、50 栋建筑，其中九栋是弟子房舍。超大型 `sect:mountain_sect_enormous` 起点区块为 `(4590,6026)`，有六峰、103 栋建筑，其中 27 栋是房舍。两处各有两座清雪广场。接引广场附近的宗门大殿、执事堂、膳堂及各峰首座建筑均有双面门牌。生成期用 `SignText.DIRECT_CODEC` 与 `loadWithComponents` 写牌，此时新区块里的牌实体可能尚未绑定可交互的世界。 [山地回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

同种子的原拼图结构 `sect:large`、`sect:enormous` 分别在区块 `(-812,153)`、`(393,-700)` 找到实际起点。检验山地环路时，按落盘的铺面高度和台阶朝向还原三维步行图，再分别封闭一个 11×11 道路断面，从山门重走全部门槛。大型、超大型样本分别通过 26、53 处断面检查。大型样本有 95 格木桥面；在 `(-99662,-25941)` 同列可走下路 Y=125 和上桥 Y=131，复查两层净空可发现二维连通检查漏掉的阻塞。两处分别有 4,835、2,572 列露天屋瓦或屋脊带雪，道路与两座广场逐格清雪。 [山地生成设计](docs/sect-worldgen-design.md#灵域山地宗门)

排查台基渐变测试偶发失败时，先看断言列所属区块的结构引用。一次落盘样本中，外围第 11 格的砂层完整保留在原高度，同列命中相邻测试写入的另一块台基边坡。两个用例都跨区块登记分件，世界坐标随测试批次变化；将建筑台基夹具移出分区台基夹具的范围后，可单独检查外围削坡、水面和跨区块接缝。 [台基测试](src/main/java/com/iafenvoy/mxt/sect/gametest/structure/TerrainGameTests.java)

扩大山区后，用种子 `5199145417872916283` 的大陆 `(0,0)`、`(1,-2)`、`(2,3)` 对比。每隔 300 格抽样，15,975 个干燥大陆点里的高地群系由 4,237 增至 5,565 点，高地内按 80 格半径判定为崎岖的点由 1,985 增至 3,192。采用分层山地布局后，原点大陆的 55 处有效宗门起点中有 37 处在高地。地形变更后的大陆底图使用 `raster_v8.dat`。 [选址回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

同种子灵域的超大型山地宗门可在起点区块 `(523,-249)` 复测。六峰、103 栋建筑、22 个外围分区，实际生成检查覆盖 713 个含建筑或道路的区块。大型样本的起点区块是 `(-4411,3286)`，有四峰、50 栋建筑；`(-70633,52962)` 同列的上下铺面位于 Y=137 和 Y=142。旧地图里的坐标对应先前地形，复查本轮布局时要用同种子新档。 [山地生成设计](docs/sect-worldgen-design.md#灵域山地宗门)

分层规划的复现种子为 `5199145417872916283`。灵域起点区块 `(12981,-4125)` 的山门、大殿、后院、祖师殿地板依次位于 Y=88、120、146、154。三峰中两处天然山脊分别加高 1 格、6 格。存档中 `(207282,-66088)` 一列是上下两层木路，Y=118 的栈道和 Y=130 的桥面各自上方三格通畅。按保存的台阶朝向、护栏和路灯位置还原步行图，封闭任一处已抽查的 21 个路口外断面仍能到达全部门槛。超大型起点区块 `(-3069,-6904)` 共六峰、94 栋、263 盏路灯，两处支脊分别加高 3 格、4 格。两档样本的山道及广场净空均正常。 [山地布局与验收](docs/sect-worldgen-design.md#灵域山地宗门)

雪界旧样本在 `X=8848..9016` 上连续沿 `Z=-3552` 变为雪林，边界两侧高度接近。复查这种台阶状边界时，同时比对原始地表和群系。改用冷暖插值后，同种子每隔 8 格测量的 22 条剖线上，首次进入雪区的 Z 坐标在 -3568 至 -3512 之间。城门台阶的碰撞回归另需计入风化材质，自然土径表面低于整砖 1/16 格，接到高一级的半砖时实际落差为 9/16 格，仍在玩家 0.6 格迈步高度以内。 [城门道路测试](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CityGameTests.java)

路旁小建筑验收要从山门内侧走到旋转后的门槛。只检测门前一格平路，会把独立的山门外引道也算进去。种子 `5199145417872916283` 的大型样本在空路段新增 1 座歇脚亭、2 处茶棚、2 处石龛，茶棚前可站在 `207555 119 -66032`。超大型样本有 10 座亭、9 处茶棚和 10 处石龛。两处实际存档中全部 35、123 个建筑入口都能沿铺面到达。验收环路时逐一封闭远离门槛的 11×11 路段，大型抽查的 15 处全部可绕行，超大型 43 处中有 42 处可绕行。 [山地分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

峰数配置与泊松采样改版后，同种子 `5199145417872916283` 的大型、超大型样本起点分别为 `(-4411,3286)` 和 `(13325,-4091)`。前者六峰、两处山脚小广场和一处擂台，后者十峰、三处山脚小广场和两处擂台。由区块中实际铺面的材质与台阶方向重建步行图，可从山门到达八个兴趣点，每处均可从两个方向出入。超大型样本 `(212593,-65087)` 的桥面在 Y=128，下层石路在 Y=115，两层各有至少三格净空。噪声选线后的空洞可能由刻蚀生成，山路在放置时也复查实际台面下三格。临界值测试同时覆盖三格落差的石路和四格落差的无填土木桥。 [路基回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/RoadGameTests.java)

导览图收集山地分区时要读实际落盘的结构起点。改过布局或峰数的数据包会让现行规划选出不同分区。客户端回归用内置的 `sect:sect_map` 从已保存的超大型宗门绘制，在真实网络往返后核对十峰和两类低海拔兴趣点，再操作缩放、拖动、关闭和重开。 [导览图勘测](src/main/java/com/iafenvoy/mxt/sect/world/structure/sect/SectMapSurvey.java)

复查山地宗门窄折返和峰距可用种子 `5199145417872916283`，大型起点区块为 `(-4411,3286)`，超大型为 `(1809,-17140)`。从分区 NBT 去重后，两档分别有 5、10 座正式峰，最近峰心相隔约 115、139 格。用实际台阶朝向和铺面复查，两个样本的建筑入口及各两处兴趣点都可从山门到达。把数据包排在 NeoForge 的 `mod_data` 之后并设 `campus_scale` 为 1.2，同一超大型起点的峰顶平缓区参数从 24 格增至 29 格。山峰的 NBT 检查应读取峰心，峰名门牌的位置还受建筑退距影响。 [山地分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

复查大陆计划的山地倾向时，用种子 `41777` 的原点大陆统计候选结构 ID。17 个大型候选中有 12 个山地候选，4 个超大型候选均在山地。再用种子 `5199145417872916283` 的新档检查实际结构起点，例如大型 `(-4411,3286)` 和超大型 `(1809,-17140)`。计划入选的山门仍需通过地形和完整布局检查，统计时分别读取候选和有效结构起点。 [大陆选址回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

宗门图使用独立的物品组件保存图面、标记和等高线。制图台和展示框通过 `minecraft:map_id` 判定原版地图。26.1.2 客户端通过右键绘制并重开宗门图，复查制图台放入、展示框显示和副手板块图。 [宗门图物品](src/main/java/com/iafenvoy/mxt/sect/item/SectMapItem.java)

复查山地宗门的显式尺寸字段时，只需覆写主结构的数据包配置。种子 `5199145417872916283` 的大型起点区块 `(-4411,3286)` 使用 `scale: 1.08`、`reach: 650`、`halls_per_peak: 1`，规划得到六座有名峰和七个外围分区。没有改动外围结构 JSON。旧 `size` 配置的解码、显式字段的回写以及默认分区布局由同一 GameTest 检查。 [山地分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

用种子 `5199145417872916283` 的原点大陆复测山门和峰位回退。完整布局验算中，大型通过数由 6/13 增至 10/13，超大型由 0/2 增至 1/2。新档中，大型起点区块 `(109,581)` 的山门在 `(1759,130,9307)`，含五峰及十个外围分区，其中两座峰各利用已有山肩抬高七格。超大型起点区块 `(7,21)` 的山门在 `(118,168,328)`，含九峰及二十个外围分区。复查移位山门时，从主分件的定位坐标找实际入口，用保存的 `campus_root` 核对分区归属，再用三维铺面走到三座共用设施门槛。 [山地回退回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

山地宗门改为占地优先，并允许缺峰和局部断路后，同种子原点大陆的 13 个大型、2 个超大型候选全部通过。新档起点区块 `(298,-656)` 现有一峰和七个外围分区。`(214,-475)` 可用来复查祖师殿一侧的道路断点和仍生成的建筑。超大型 `(523,-249)` 与村庄 `(563,-262)` 均有自然结构起点，复查时可对照宗门分区占地与村庄分件，避免把间距误判为相交。 [山地回退回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

试玩档种子 `6090244089810266` 的烟桑域山门起点区块为 `(15,-228)`，在同种子新档核对门口 `X=225…260、Z=-3640` 的踏面可复查贴地引道与县路石料。跨谷桥在 `(968,173,-3483)` 可查到实际铺放的云杉木板，分区计划还有三处落地岔路广场。原档的旱塔州、冬谷域、褐砾域、白石州在舆图规划中的宗门数与县城数均为零，冬谷域已保存 611 个区块。零标记要先区分候选规划为空与已规划但尚未勘测。县城须位于宗门簇外围的县城带内，界域没有独立的最低县城配额。 [县城选址](src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountySiting.java) · [山地生成设计](docs/sect-worldgen-design.md#灵域山地宗门)

试玩档 `新的世界 (21)` 的种子为 `2003586896079030674`，山地宗门起点区块为 `(-85,100)`。截图附近 `(-1627,224,1789)` 的悬空铺面在分件中主要标成普通山路。复查时同时读取普通路、栈道和桥的踏面标志，再用实际方块检查支撑和栏杆。半砖路面按实际顶面可达性验算，上半砖与所在方块顶部齐平，下半砖低半格。直桥回归使用有高度差的两岸，检查桥侧连续栏杆以及数据指定的半砖和围栏。 [山路回归](src/main/java/com/iafenvoy/mxt/sect/gametest/road/RoadGameTests.java)

谷地布局复测可用种子 `5199145417872916283` 的超大型起点 `(523,-249)`。用半砖高度、护栏与灯位还原道路图，从山门内侧可走到 15 个地标入口。同种子的 `(7,21)` 在 `(267,147,313)` 附近仍有陡坡接缝，`(1809,-17140)` 也有部分峰路未接通。路面抽查须与全宗入口验算分别做，路面齐全的样本仍可能因两格落差断开。 [山地分区回归](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/CultivationRealmGameTests.java)

### 山地宗门纯噪声与分层路网验收（2026-12-12）

固定回归种子 `5199145417872916283`，起点区块 `(7,21)`、中心 `(120,344)`。用 JDK 25 运行 `./gradlew.bat build runGameTestServer '-PgameTests=sect:mountain_*' --no-configuration-cache`，阶段图与文本报告在 `build/selected-gametests/mountain-views/`。旧几何、NBT 兼容及村庄避让另用 `'-PgameTests=sect:cultivation_realm_mountain_*'`。

| 阶段 | 调试图 | 检查 |
| --- | --- | --- |
| 0 | `phase-0-terrain` | 529×529 个缓存采样点；48 列与生成器参照高度一致；新增区块加载数为 0。 |
| 1 | `phase-1-peaks` | 87 个候选中联合选定 5 峰，目标值由 14.447 提升到 14.979。 |
| 2 | `phase-2-topology` | 山门和五峰组成连通主干；道路先分级，再作一格精度的寻路。 |
| 3 | `phase-3-facilities` | 黄点是可容纳大地块的示例，粉点是最小间距补点；新增 16 个小型候选点，擂台和住宅不强制沿主路。 |
| 4 | `phase-4-routes`、`phase-4-profile` | 12 个补点接入，2 条跨支路小径成环；三处大地块接通，另一处住宅因无法接路弃用。真实地形发生不同等级道路的分层交叉，路面相差 4～5 格。 |
| 5 | `phase-5-earthworks` | 检查旋转后模板门槛与引道、洞府、台基和外圈削填，主殿至少六成基底做台地。样本的核心台地消耗 72,117 / 92,624，兴趣点整形消耗 16,993 / 17,000；相交模板被拒绝。 |
| 6 | `phase-6-construction`、`phase-6-layer-fixture` | 样本保留 32 条道路，铺装、桥墩及净空共 27,446 / 79,000 次写入。单独用桥隧交叉夹具验证：NBT 往返后实际铺放，低层有三格空气，第四格为上层桥面。 |

正式结构以 `(-4411,3286)`（大型）和 `(7,21)`（超大型）验证，分别生成 7 / 8 个起点、27 / 31 个建筑模板；起点和外区都保存原主起点，分件包围盒可由对应区块引用。旧山地几何及 NBT 检查走保留的历史构造器，生产不回退到旧高度策略。窄域阶段样本没有选中隧道，桥隧的方块级施工验证来自受控夹具。构建通过，山地 12 项、旧几何与村庄避让 2 项、高地聚落 1 项 GameTest 全过；尚未用客户端新档步行全宗或检查屋檐、栏杆外观。

山路收边和半砖踏步可用同一基准种子的 `mountain_phase_6` 与 `mountain_road_finish` 复查。样本补了 12 列凹口，仍保留 32 条路；已编译的铺装、净空和支撑共 27,507 次写入，另计 Phase 5 预留后仍在 79,000 的硬预算内。样本有 465 列半砖踏步，连续陡坡用 246 列备用楼梯。`phase-6-road-finish.png` 比较九格长狭缝的收边前后，并显示实际方块碰撞剖面。夹具核对了预算不足不补、预留列不补、分层处不补；单独注册的棱镜砖和金合欢材料套装可经 Phase 6 编译、NBT 往返再实际放置，v1 旧楼梯仍读为原材质和原方向。 [山地收边验证](src/main/java/com/iafenvoy/mxt/sect/gametest/cultivation/MountainPhaseGameTests.java)


### 山顶院落、护栏和植被的实档复查（2026-12-12）

种子 `5199145417872916283` 的大型起点区块 `(-4411,3286)`，同一种子旧存档有 10 个起点、60 栋去重建筑；新版 Minecraft 26.1.2 实机新档保存了 9 个起点、75 栋。以分件 NBT 的模板 ID 和包围盒去重，勿把分区起点个数当建筑数。主殿沿用 35×21×25 的双层 `great_hall_1`，新版约在 `(-70594,149,52764)`；主峰另有后苑和祖师殿。新版超大型起点 `(7,21)` 的 GameTest 计划为 9 个起点、126 栋，未用客户端走遍该宗门。

`build/selected-gametests/mountain-views/` 下的 Phase 5 图可对照矩形底盘、分层院落与院间小路；正式布局报告另外统计植被。新大型样本计划 84 云杉、24 橡树、12 竹子。在第一轮客户端截图后读取实档，分别找到 65、17、10 株已放置的茎或树干，另有 3、1、2 株仍在未完整生成的区块；实际施工会跳过不安全的根位。Builder MCP 的 `build/mountain-rewrite/builder-terrace-preview.png` 是样板预览；雪地、道路和峰群以 `build/client-smoke/mountain-campus-review/new/screenshots/` 的实机图为准。

栏杆材质通过 Builder MCP 的 `render_block_states` 对照过白石、镂雕木和朱栏，图在 `build/mountain-rewrite/rail-options/gallery.png`。生成器只保存栏杆候选；`MountainSectStructure.afterPlace` 在铺面、道路和建筑之后施工。用旋转后的模板包围盒和拟建护墙避开跨区接触，当前区块再检查真实墙体和承托。`mountain_terrace_railings` 验证不在提前铺地时落栏、贴墙和被墙占位跳过，以及删格后保留断头立柱。

主殿与后苑之间可在同一旧种子的 `Z=52785` 检查新挡土墙。主殿院铺面 Y=141，较高的后苑院铺面 Y=148，旧布局中间只隔一列，曾露出泥石断面。`mountain_retaining_wall` 的受控样本覆盖墙脚压入低台铺面一层、一格接缝补齐、上层压顶不变、天然坡护面不覆盖空气与已放模板、路线预留及硬预算。Phase 5 调试视图以浅灰标天然护面、黄色标台地接头。

最终同种子新档的 `offset-rails.log` 客户端探针通过。在主殿与后苑接缝 `X=-70602…-70583、Z=52785` 检出 18 格外移白石栏杆（Y=149），下方 Y=148 的石砖压边直接落在 Y=147 的原护墙上；其中 17 格不再与原栏线 `Z=52786` 并排。道路和院门的预留缺口不写压边或栏杆；栏杆仅在能连续压顶的挡墙上外移，其余保留原位或因贴墙跳过。Phase 5 基准图中青色标压边（64 格），压边、护墙、候选栏杆一起计入峰区预算。


### 山地宗门扩区测试注意点

- 山地分区共享主起点的规划供应器。实测超大型的候选回退可能超过普通站点的 5 分钟空闲 TTL：缓存项先过期，随后访问外围分区就会从头规划同一主起点。山地单独以固定容量保留供应器，未完成的规划也由并发调用共享。不要把缩小 `reach` 当作修复缓存重复计算的办法。
- Minecraft 26.1.2 用同种子新区块检查时，独立测试档需要 `level.dat` 与 `data/minecraft/world_gen_settings.dat`。只复制前者，Quick Play 会因 `Overworld settings missing` 返回标题界面。不要复制旧的 region、玩家或舆图数据；实际进档、采样生成后的方块并保存渲染帧，才算客户端验证。

### 山地规划耗时与舆图让位

- 新区块传送卡住时先区分客户端收到坐标、宗门规划返回、目标区块生成并渲染。`crash-2026-12-12_17.04.47-client.txt` 的线程栈显示：后台大陆图通过 `CultivationSettlements.at` 进入 Guava 的缓存写锁，再在锁内跑山地寻路，导致同锁的区块生成请求阻塞。只降低线程优先级或调用 `yield` 不能解除锁竞争。重规划工作放到锁外，舆图只共享已完成的结果；对当前正在生成及邻接的 16×16 区块区域，舆图先跳过，工作中发现生成占用则在检查点让位。
- `runGameTestServer "-PgameTests=sect:mountain_campus_*"` 在两个固定生产主起点记录 Phase 0–6 墙钟耗时，计入重试，另外记录读缓存/遍历和验证开销。导出和绘图都在计时之后。固定种子样本的规划由 11.60 / 33.62 秒降到 4.28 / 7.30 秒，规划期间没有加载区块；这不是传送到新区块的端到端耗时。基线和复测 CSV 与调试坐标保存在 `research/mountain-sect-data`。
- 大幅下调所有 A* 扩展上限会断掉必需主路。保留主路搜索预算、优先推进平面距离、限制昂贵的可选立交尝试；仍按道路等级（主路、支路、小径）分别计价。拒绝相邻步直接回头以及同一列中净空互相覆盖的自交，避免路面编译器吞掉桥面。峰顶附院只在入围后重建引道。不要把裁减建筑数、搜峰范围或请求加载区块当作性能修复。

### 新区块传送的 JFR 复现（2026-12-12）

- 在隔离的新档用 `JvmProfiler.INSTANCE.start(Environment.CLIENT)` 开始记录，再传到大型宗门 `(-70545, 174, 52787)`。主殿客户端采样命中屋瓦后调用 `stop()`，生成 `build/client-smoke/mountain-campus-review/performance-jfr/debug/client-2026-12-12-181537.jfr`。探针的 `sect.ColdMountainTeleport` 事件可截取实际等待区间，仅在临时客户端 test-mod 启用。
- 本次坐标更新约 90 ms，主殿屋瓦采样就绪约 18.18 s。前两个长耗时 `minecraft:structure_starts` 事件在同一生成线程串行执行：区块 `[-4421,3288]` 为 9.09 s，797 次执行样本集中在县道与山门连接规划（577 次经过 `CountyRoadCorridors.search`）；区块 `[-4411,3298]` 为 5.12 s，432 次样本集中在山地宗门规划（211 次经过峰顶院落，80 次经过分层 A*）。采样次数不是耗时；各区块阶段的累计时长也不能直接相加成墙钟时间。地面路的实际补地基仅命中 2 次执行样本，不是该次卡顿主因。

- 同种子、同传送点再次用全新区块录制（`performance-rough-split/debug/client-2026-12-12-185815.jfr`）：坐标更新 86 ms，主殿屋瓦就绪 16.27 s；对应县道和山地结构起点分别 7.76 s、4.54 s，均仍在 `structure_starts`。这只是两次冷档样本，不是多次运行的平均性能。县道把 8 格采样改粗会使岔路复用和桥下通航回归；保留原采样精度，只在非网格缓存边的简化候选成本已超上限时提前退出。
- 不能把测试区原点当成块内常量：`mountain_surface_fit` 的相邻测试列有时跨区块边界。按每个实际施工区块分别调用 `postProcess` 并裁剪 XZ，才能验证只读、只写当前区块的真实拟合规则。

### 山地院坪与路灯复查（2026-12-12）

- 在生产起点的 NBT 往返之后，按分件顺序逐格检查每栋建筑的 `minY + 2` 是否已有同分区 `PLINTH`。仅检查建筑包围盒和总数会漏掉上下层共享 XZ 的空洞。这些位置只能补地面，不能向下填死通道。
- 大型宗门使用的 64 份直放模板底两层均为石质底座。用旋转过的 `great_hall_1` 分别裁剪局部 `(17,2,24)`、`(10,2,16)`、`(9,2,16)`，验证普通铺装不覆盖施工材质、海晶灯和水仍由模型生成。旧分件没有 `separate_floor`，不能按新规则去底座。
- 施工时统一下移一格，样本 `[-4411,3286]` 主殿包围盒底标高从 140 到 139，山门从 126 到 125。Phase 6 调试样本的 108 个灯位含 79 个路肩灯座；实机要再检查灯座支撑和灯笼净空。山地 16 项测试通过，两个生产起点规划均未加载区块。

### 粗规划的缓存与并行复测（2026-12-12）

- `NoiseSnapshot` 是一次批量采样的来源，不是结果缓存。`TerrainView` 保存同一个宗门规划窗口的 4 格网格及派生字段，不保留噪声采样器，供所有阶段和同次规划的重试读取。不要用全局逐坐标缓存复制这份网格；同一根区块各分区已共享完整规划。真实地形拟合仍只在施工区块内做。
- 县道粗规划把候选走廊分配给独立采样线程，共享的只是已经算全的网格边成本；图的选边仍串行确定。生成阶段的县城选址、路线和闸口投影复用同一份纯噪声地理数据，舆图走独立地理副本并保持单线程。仅在能证明整个 64×64 地块的海岸距离均超过所有阈值时省去海岸噪声，否则逐点精确采样。新增回归比较海陆采样和串/并行完整路网。
- 同种子、同坐标两次冷档启动：主殿屋瓦就绪 12.140 / 12.148 秒（上版样本 16.27 秒）；两次县道 `structure_starts` 3.93 / 4.06 秒，山宗 4.00 / 3.58 秒。县道仍有整陆的首次同步规划。两次记录及统计：`build/mountain-performance/deeper/teleport-summary.json`。仅以屋瓦区块就绪为终点，不代表整片已经渲染。
- 固定大型和超大山地样本：完整规划 2.647 / 4.812 秒，额外加载区块 0 / 0；实际布局清单、预览 PNG 和解码后量化数据与上一轮相同，保留 74 / 118 栋。明细导出到 `build/mountain-performance/deeper/final-views/`，另有 `phase-summary.csv`。
- `city_county_natural_generation` 的旧端点 `[-87,-105]` 已不在选址和道路预测中。种子 `6937823846792037109` 的直连县城改用 `[-179,-77] → [-87,-40] → [-112,95]`，南北双门底座在 `[-368,-651]`。不能仅凭两条进路判断底座门数，须核对生成的 `city_gate_exit`。种子 `5199145417872916283` 的 `city_county_shared_road_forks` 在方块 `(8594,-4927)` 验证三条支路，来自区块 `[510,-295]` 的支路经过 `(8448,-4800)`。

## 2026-12-12 大型宗门统一选址

- 种子 `41777`，灵域起点区块 `[-365,392]` 曾反复遗漏 `JUNCTION`。半径 13 的这个节点是山门，不能只在重试时排除峰位。排除失败门址附近 32 格后，同一根成功生成 8 个分区。
- 同种子平原 `[405,-177]` 生成 6 个分区、80 栋、5 个职能部。`flat_districts` 检查分件回读、单层路面和真实入口。超大山地用种子 `5199145417872916283` 的 `[7,21]`。三例的规划均未增加已加载区块。

## 2026-12-12 宗门噪声覆盖与分区引用

- 仅跑 Phase 0 至 6 不能发现分区越界。给施工分件四周统一增加 24 格缓冲时，种子 `41777` 的 `[-365,392]` 和 `5199145417872916283` 的 `[7,21]` 会因超过 8 区块引用半径而整座被拒绝。改用 14 格缓冲后，两处均恢复。检查 `mountain_campus_*` 和 `flat_districts` 的正式起点、分件回读及独立 ProtoChunk 噪声填充。
- 超大平原样本 `enormous_districts` 覆盖到外围高地。判定单个点时要同时看群系和起伏，平原根有足够平地时优先选平地，不能只按单一高地标签抬升整座宗门。

## 2026-12-13 山肩与半山腰院落

- 直接把施工包围盒从 14 格扩至 32 格，会使两处山地和一处平原正式起点越界。保留 14 格近场，额外范围限制在八区块引用和宗门预约边界内；每个粗采样点按到已保存包围盒的最近距离缩短融合半径，避免跨区块截断。复查正式起点和 Phase 6 的跨区块坡面、桥下净空。
- 种子 5199145417872916283 中心 (120,344) 的五个峰位按缓存噪声分别抬升 24、22、21、24、24 格。Phase 5 统计到 19 处有接道、落差至少四格且仍高于原地噪声的副峰院落。改变峰高时保留泊松随机序列，否则平面候选和洞府接路也会变化。
- 斜路和院坪之间未锁定的一格会被高度场混合拉低，不能靠仅处理两条路之间空格的路面补缝来消除。`mountain_phase_6` 的斜路截面跨 X=-1/0 区块边界，旧路肩为 Y=81，修正后为 Y=82，路面仍为 Y=83、院坪仍为 Y=79。检查时另留桥下限高、叠层道路和深谷对照；截面不是旧存档原位复现。

## 2026-12-13 GameTest 回归排查

- `mountain_phase_5` 的山门广场和 `mountain_phase_6` 的主殿院沿同时退化时，先核对模板识别。`Identifier.getPath()` 不含命名空间，不能与带 `sect:` 的模板前缀比较；用 `MountainTemplates.set(...).contains(id)` 按完整 ID 判断。
- `city_county_cliff_walk` 的测试坡面既要填石头，也要显式清空坡面以上的方块。否则原有实心方块会被施工逻辑保留，干扰支撑木断言。断言应输出失败坐标及实际方块状态。
- 主殿白石护栏断言失败时先看候选数量。`mountain_phase_5` 曾在预算充足的情况下得到零候选，因为向外移一格的栏线没有复制原始栏线，无法保留原地段。改用 fastutil 后，挡墙规划也要显式区分未铺装的坐标与标高 0，`mountain_retaining_wall` 同时检查一格接缝、天然坡护面和硬预算。
- `flat_districts` 使用种子 `41777` 的起点区块 `[405,-177]`，5 个地块中有 2 峰 3 堂。种子 `7626035539291324666` 的 `mountain_campus_plateau` 起点 `[-241,20]` 有 8 堂，`mountain_campus_bamboo` 起点 `[276,-225]` 有 5 峰 3 堂。高地命名按天然高差 10 格判峰。地形抬升仍用 18 格，直接改抬升阈值会改变泊松采样结果和道路布局。
- 使用 `-PgameTests=sect:*` 单独验收本模组，不把 Carpet 等依赖的测试结果算作本模组回归。

## 山脚路口广场复现

2026-12-18 用种子 `5199145417872916283` 对比路口广场。旧快照有三座，中心 `(233,313)` 和 `(251,303)` 相距约 21 格。按水平距离避让 64 格后，后者恢复为 `PAVING`，另两座保留，共 166 格 `PLAZA`。独立场地应在 Phase 5 按实际通过整地的数量限额。若在 Phase 3 直接跳过候选，同样本的支路布局也会改变。Phase 6 统计总量时合并独立场地和路口，输出的 `Plan.plazas()` 只含路口，避免重复添加舆图标记。

运行 `-PgameTests=sect:mountain_phase_6` 生成 `build/mountain-views/fixture-roadworks.json.gz`，再用 `renderMountainDebug` 查看广场和各条接路。2026-12-14 的快照有三座广场，共 339 格铺面，与地面道路铺装的同坐标重叠数为零。`mountain_road_finish` 用两个相邻的 T 字口复查选址、削角轮廓、铺装接管和预算回退。

## 山地栈桥与区块角接头

- `mountain_surface_boardwalk` 检查陡坡与区块接缝上的木踏面、外弯平台和桥下净空。`mountain_surface_corner` 覆盖两条垂直接缝之间只途经同一列的情况。只有地表踏面可用时才接受贴地寻路结果，否则该单列仍需进入栈桥施工。
- 种子 `650688100888909516`，`sect:cultivation` 的超大型宗门起点区块 `(282,-228)`。区块角 `(4639,-3553)` 曾漏铺中间一格。按实地噪声高度在四列间统一标高后，隔离档中该位置南北两段合为一个连通铺装面。验证时用实际踏面及其净空搜索连通性，勿只扫描规划标高附近。
- 同一种子的斜桥 `(4683,199,-3742)` → `(4728,205,-3750)` 在原存档中中心踏面连续，但栏杆在 `(4704,203,-3744)`、`(4720,205,-3750)` 等跨区位置缺失。双侧栏线要从整条中心线偏移后再裁剪；不要按每块地形的落差阈值或本区块的踏面轮廓重推。斜桥的侧翼和护栏可能进入中心线未经过的区块。
- 同一桥头的石梯两列为 `X=4728..4729`、`Z=-3759..-3750`。桥侧半砖和支撑曾侵入已有石梯的净空。先用保存的固定道路指令保留三格净空，并把短直梯接到桥头石砖平台。用同种子新档的已落方块核对两列共 20 个踏面/平台列及其净空；`mountain_valley_bridge` 同时覆盖坡边栏杆、斜桥侧翼分块和两格石梯接桥。
- 同种子中，`(4728,205,-3750)` 与 `(4729,205,-3750)` 是两段斜桥和石梯相接的位置，`(4682,199,-3741)` 与 `(4683,199,-3742)` 是两段桥的斜角接头。施工时按完整桥段的同标高端口确定平接平台，再裁剪到区块。平台里的固定齐平石铺可换成桥板，石梯和下层净空按原位置保留。`mountain_surface_bridge_junction` 检查区块双顺序、木平台、支路开口和下层净空。同种子新档读盘确认石梯两列共 20 个踏面和三格净空。
- 同种子断桥的两个落脚点是 `(4654,207,-3568)` 和 `(4640,200,-3553)`。区块 `(290,-223)` 原本有道路引导线，但谷底比预期踏面低四十余格，等高线和局部栈道均找不到路径，整个区块内的桥面被跳过。施工时从已确定的两端试铺直桥，中心踏面通过净空和预算检查后再加宽、布置护栏和桥墩。`mountain_surface_deep_gap` 覆盖两个方向的区块施工顺序。同种子新档读盘核对了 30 格桥面中心和两端各一格接缝，均保留三格净空。


## 2026-12-15 宗门坡肩的细石柱与竖直崖面

- 种子 `650688100888909516` 的超大型宗门在 `(4640,-3643)` 一带复现了竖直岩壁。相邻两列的粗噪声地面同为 197，实际噪声地表分别为 208 和 210。原先两列计算出的整形标高分别是 196 和 197，后一列因恰好等于粗估值跳过整形。这类问题需要对照粗噪声高度、整形结果和实际落块地表。
- 现在噪声填充完成后，按当前区块的 `WORLD_SURFACE_WG` 融合坡肩，再执行表面规则。`mountain_terrain_grading` 覆盖跨区块坡肩、院坪标高、桥下净空和隧道覆土。同种子对照档在四处坡面的抽样中，至少 16 格的相邻天然岩面高差从 97 处降为 0 处。
- 整形会改变道路的跨区块落脚点。旧断桥 `(4654,208,-3570)` 到 `(4640,200,-3553)` 的区块接头曾下移三格，使桥面接不上石路。提高接头贴近引道标高的优先级后，新档读盘检查得到 32 格连续踏面，各有三格净空。


## 山坡折返平台

- 只检查道路绕开了陡坡，会把任意绕行也算作通过。`mountain_surface_fold_landings` 在九格落差的坡面上从真实踏面重建可走路线，要求横切步高差不超过半格，向坡脚推进的掉头段保持同高，并在左右两侧各检查一处外扩踏面。测试同时检查路两端接通以及踏面上方避开栏杆。
- 种子 `650688100888909516` 可从 `(4522,218,-3509)` 俯视检查接路平台。通行方向的开口按边记录，平台的侧边仍参与护栏施工。折返选线在外侧预留一排给栅栏，避免平台贴住区块边界后无处放栏。`mountain_surface_fold_landings` 从实铺方块验证两侧同高踏面、两侧外缘栅栏及出入口净空。

## 宗门低位桥与坡肩直沟

种子 `650688100888909516` 的灵域超大型宗门在 `X=4393..4403, Z=-3477..-3475` 出现顺桥直沟。噪声填充测得 `(4398,-3476)` 为 Y=154，桥面规划在 Y=157，院坪山肩则将这列抬到约 Y=189。桥底标高上限只压住桥幅内的山肩，导致抽样内相邻地表高差达到 43 格。桥面和栈道退出地形高度融合后，同种子新档在相同剖面测得最大高差为 3 格。测试 `mountain_phase_6` 对照有桥和无桥的山肩高度，`mountain_surface_fit` 检查落块时保留桥面净空里的岩石和桥墩下的实体地面。

## 山地宗门道路整段施工复查

竹林陡梯用种子 `7626035539291324666`、起点区块 `[276,-225]`。沿 X=4433..4481 逐排检查 Z=-3622..-3604 的上层梯段，排除下层 Y=77 和护栏列。斜向前进时横向移动不能额外升降，坡段交界的外侧踏面需要使用相邻段的标高。存档中若规划有踏面、落块却为竹子，检查 `SectPaving.blocksVegetation` 是否覆盖山地道路施工分件，另用 `mountain_surface_fit` 验证施工前已有的竹子和悬岩分别处理。

种子 `6565086568267419554` 的院坪下方道路在 `(563,141,-3886)` 附近穿入抬高后的山体。仅按原始地形计算桥墩高度会把切坡路误当成木桥，单改桥面材质仍会留下覆土。沿院坪平行延伸的单层石路用 `PAVING` 将标高交给 `SectHeightMap`，临空侧边座使用 `WALKWAY`。用 `mountain_campus_bridge_approach` 检查四个横截面及噪声填充后的三格净空，同时保留斜跨桥检查。

种子 `6565086568267419554` 的山脚路段从 `(560,144,-3846)` 到 `(605,110,-3807)`。直线栅格化后，斜向陡坡的相邻路肩可能相差多格，中心线仍然连续。用 `mountain_campus_bridge_approach` 检查折返点、每排三列踏面、连续整格落差和栅栏上的立放灯笼。取样范围要覆盖两侧路肩。存档读取时只有旧吊灯需要转换成隧道灯，立放灯笼需保持原方块状态。

山门广场施工时会跳过初始路网占用的列，由道路施工补齐。拉直时只固定中心接口会在旧路肩留下缺口，`mountain_phase_6` 可在 `(-59,159,313)` 复现。按广场半径加主路半宽固定接路段，保留原测试对广场铺面的逐格检查。

种子 `6565086568267419554` 起点区块 `(31,-255)` 的北侧主路两端都有支路，整段拉直会穿过院坪。用 `mountain_campus_bridge_approach` 沿 X/Z 折线 `(507,-4057) → (530,-4035) → (535,-4016) → (571,-3972)` 检查铺面、护栏、相邻高差和地形净空。旧施工快照在这条线的 150 列中只有 89 列有无护栏的铺面，分段拉直后覆盖 150 列。仅筛选规划中的桥跨会漏掉施工时架高的地面路。

灵域种子 `6565086568267419554`，起点区块 `(31,-255)`。体峰主路原先大段标为地面路，施工时才因填方过高铺成桥，局部调坡留下折角。用 `mountain_campus_bridge_approach` 检查 `(518,148,-3855)` 至后院 `(464,162,-3918)` 的直跨和支桥接头。规划坐标比入档铺面高一格。俯视对照用 `build/mountain-views/campus-enormous-bridge.json.gz`，合并各分区的桥面、石路和院坪，剔除上方有护栏的列。

种子 `650688100888909516` 的灵域新档中，逐区块重新找路会丢失已预留的路肩。按整段编译后，从存档中读取 `road=true` 的分件，按 `columns` 每六个整数一组还原位置、材质和调色板序号，再对照完整区块的实际方块。铺面一致只能证明落块成功，另需剔除护栏和上方三格有阻挡的列，按面相邻且高差至多一格搜索。`(4519,201,-3526)` 至 `(4537,190,-3505)` 和 `(4654,208,-3570)` 至 `(4640,200,-3553)` 分别找到了 40 和 32 格的连续路线。

斜坡要按整排检查标高。只验中心线会漏掉同一排里路肩相差两格的问题。院边应包含 `COURTYARD_CAP`，否则 `(4555,185,-3496)` 一带的挡墙压顶会被当成普通地形。桥面遇到独立悬岩时还要跳过同列的 `FIT_CUT`，否则跳过桥面后仍会切掉岩石。
山地木阶穿山不一定是 TUNNEL，也可能是 DECK/WALKWAY。验证时读取新档实际方块，检查木路面上方第 4 格净空、第 5 格吊灯和第 6 格支撑。种子 650688100888909516，灵域 (4718,210,-3642) 可复验。
石砖贴山台阶也可能是 WALKWAY + FIT_CUT。灵域 (4431,164,-3488) 附近曾有 24 个低顶路面位置；检查第 4 格通行、第 5 格空气或吊灯。仅按 PAVING 筛选会漏检，扩大所有普通道路开挖会影响广场预算。

## 宗门单体房屋的 NBT 回写与验收

- Builder 另存 NBT 会省略显式空气。例如原始 `facilities/dining_hall_1` 有 1195 条方块记录，未编辑另存后为 1193 条。回写时按坐标恢复仍需清空的空气格，并逐项比对原始 size、DataVersion、拼图位置、朝向和方块实体数据。
- 群青宋式木窗从锚点向上占两格，宋式木门占锚点和上下各一格。检查墙洞时按模型占位展开，并单独检查门前、门后净空。挂旗、灯笼和酿造台不能充当墙体。
- 正脊沿 X 轴时，这批房屋的绿釉鸱吻在小 X 端用 east，大 X 端用 west。用同一机位对照两端弯头。坡瓦另按高边朝脊检查，连续同高的阶瓦会出现局部回落。
- 选择 GameTest 时以日志中的 total 和通过数为准。本仓库用逗号拼接多个 ID 只运行了 1 项，按 `-PgameTests=sect:*variants` 和 `-PgameTests=sect:mountain_campus*` 分组运行可核对匹配数量。
- 群青牌匾和横幅的锚点在墙外侧正中，正面朝向看客。牌匾横跨三格，横幅山水画占三格宽、两格高。验收时同时检查整幅背墙和画前家具。青铜鼎的脚比锚点低一格，鼎身还会伸入周围八格，摆放前要检查三格见方的空间。
- 室内封顶检查无法发现挑檐横缝。以 `facilities/forge_3` 为例，原瓦当在 y=8、第一排阶瓦在 y=9，两者之间透空。检查前后檐时从瓦当沿 facing 向内取一格，核对同层坡瓦和下方连续封板，还要从山墙侧查看门廊上方。该问题也出现在 `training/sword_3`。
- 峰舍入口的群青小石狮应从门朝院内来路看。南向门外用 facing=south，石狮模型向后跨入相邻格且高两格。调整时检查背后两格高度内的门窗、墙体和柱子，再从来路看正脸。只在原位置转向可能让底座穿墙。

## 河岸与宗门山肩

种子 `6565086568267419554`，灵域超大型宗门起点区块 `(31,-255)`。沿 Z=-4062 从 X=558 走向 X=585，旧存档最后一列草地为 Y=111，下一列水面为 Y=73。只跳过有水的列会让平台填方在岸边突然终止。按河岸剖面衰减填挖量后，同种子完整布局的噪声整地阶段从 Y=140 过渡至 Y=73，最后一格干地与水面齐平。用 `-PgameTests=sect:mountain_*grading` 复查跨区块坡面、桥下地形、隧道覆土、岸线和河床。简化测试使用两组代表性平台，旧逻辑的岸顶为 Y=107。

## 县城地块、路亭及照明验收

- 对照当前群青 JAR 的 blockstates 核验屋脊。四个 wayside_pavilion 的坡瓦和瓦当均须朝屋脊升高，北坡朝南，南坡朝北。灰瓦亭原用的 gray_main_roof_ridge_connection 在当前依赖里缺失，改用 black_main_roof_ridge_connection。县城旧屋用坡瓦托半砖时，模型顶部到半砖底部会悬空，从山墙斜上方检查。
- 县城每座有 24 个地块，跨种子抽取的候选也恰好是 24 种。验收时分别检查单次拼装的地块数、跨种子的变种覆盖和四向旋转。门锚点位于 z=7 或 8，门外检查至 z=13，含相邻街面。
- 用 `-PgameTests=sect:lighting_*` 等待光照传播后检查方块光，避免天空光掩盖暗区。群青石灯需要 lit=true，用带 level 和 pos 的 getLightEmission 读取亮度。桥面测试还会核对中央铺装，嵌灯避开桥面中线。

- 宗门独立房屋与拼图庭院可能共用相同布局。祖师殿第 4 版的梯口在 `main_court/ancestral_hall_4` 的 (9,9,34) 和 `courtyards/centered/ancestral_court_4` 的 (11,9,36)。逐列检查最高梯级上方三格及至少一个可走出的侧面，藏书院也要查。
- 群青 `bronze_ding` 模型的 Y 范围是 -16 到 24，放在地面上时锚点比脚部高一格，按三格见方预留空间。检查峰舍庭院时从侧视角复核屋脊下方的支承和柱脚，`music_1` 的悬空屋脊原在 (8…10,7,15)。
- 宗门黑石墙裙的工坊有两套模板，检查 facilities/forge 和 training/sword 的全部变种。后者第 3 版墙线为 x=2、10 与 z=1、12，重点检查 y=4、5，群青木门上半格留空。lighting_sword_workshop 与 lighting_arena 分别检查落地墙体、室内亮度及木擂台四角灯笼的方块光。
- 山地宗门的院栏和固定道路护栏要在地表路铺设后检查。只按 X/Z 排除道路会把下层路当成上层院坪的出口。用 mountain_terrace_railings 验证跨区块边缘、先低一格再陡降的窄肩、平地栅栏及其灯笼清理、浅水桥栏保留。
- 种子 7626035539291324666 的 sect:enormous 起点区块 [276, -225]，Z=-3672、X=4300..4327 的集市庭院在 Y=78。检查上方缺栏时先对比规划里的 DECK、RAIL 和 COURTYARD。桥肩要按地块施工上界和建筑包围盒最高点留净空，桥墩仍避开整个地块。checkMarketOverpass 逐列核对这 28 格桥肩、护栏和下层庭院。

## 公共地理查询回归

`./gradlew.bat build runGameTestServer '-Pneo_version=26.1.2.130' '-PgameTests=sect:public_geography'` 可验证真实生成器配置、界域编号与命名。26.1.2 的平坦 GameTest 没有挂载灵域；直接断言 `getLevel` 非空可触发 `test.error.unknown` 的空参数二次异常，掩盖原始错误。该环境走解码生成器分支，不等于测过主世界挂载或回档。多个测试名称直接用逗号拼接只跑了一个，分别运行并检查 `All ... required tests passed`。种子 531 的首次界域网格计算实测约 277–330 ms，热网格 1000 次约 1.5–1.9 ms；远处首次采样应走异步入口。

## 山门外观与世界创建时序

26.1.2.130 的 DedicatedServer 与 IntegratedServer 都在 `loadLevel()` 之后调用 `handleServerStarting`；主世界 `LevelEvent.Load` 早于 `setInitialSpawn`。`ServerStartingEvent` 不能保证首次出生区外观。不要在生成线程或 `LevelEvent.Load` 阻塞等舆图 future。

运行 `./gradlew.bat runGameTestServer -PsiteTests -PgameTests=sect:site_appearance -Pneo_version=26.1.2.130`。实测种子 `-7495830396461031125`、根区块 `(-1212,432)` 的中型候选会回退到小型。比较正常和废弃起点时只剔除 `sect:ruin`，其余 NBT 应一致。正式 `sect:sect/halls/hall_1` 模板局部 Y=3、X=8..23、Z=8..15 是连续石砖面，可跨区块正反顺序放置并比对。`StructureTemplate.fillFromWorld` 的 ignoreBlocks 须传 `List.of()` 而不是 null。

### 山地道路上下交叉缺口

两条路线整形后都可能成为桥，不能用相同的施工类型判定同层。用 `sect:mountain_phase_6` 的双桥夹具复查：旧逻辑在 (-234,214,-11) 缺失 DECK。按实际标高保留踏面，先预留各层桥肩再裁剪开挖和桥墩。检查高差 4、9 格及路线逆序，尤其是两条护栏投影相交的四角和上层桥墩正对下层栏杆的位置。高差 4 格还经过分件 NBT 存读和实际落块验证。用 `sect:mountain_campus_bamboo` 复查集市上方的桥肩。

## Meridian 1.0.5 与灵域结构索引

对 ChunkGeneratorStructureState 的全局注入会触发 Meridian 的结构预测警告。让灵域生成器合并原版结构集和 sect:structure_set，保留真实的 Structure.biomes()。清空群系会使 Seed Map 丢失有效县城。分区只在 RealmStructureState.generationSets 中参与生成，公开的 possibleStructureSets 和定位索引只保留入口。

县城规划内部使用 isCandidate 读取未经规划的网格，公开的 isStructureChunk 再查询 plannedAt。两者不能互相递归。用种子 6937823846792037109 检查区块 (-179, -77) 和城心 (-2832, -1232)。测试存档须启用结构生成。用 cultivation_realm_structure_dimensions、city_county_natural_generation 和 cultivation_realm_mountain_districts 分别检查维度隔离、候选及坐标确认和分区落地。
