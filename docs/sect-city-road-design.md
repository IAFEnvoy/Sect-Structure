# 城池结构与跨结构道路设计稿

先用一座可步行穿过的县城验证围墙、房屋、街巷和集市，再把城池、原版村庄和宗门山门接入同一张区域路网。自然生成时，城址按可接通的独立外路数量和地形容量分为围镇、县城、府城。城池选址初期以 `sect:cultivation` 的平缓陆地为主，原版村庄沿用其生物群系和布点规则。[Sect 世界生成设计](sect-worldgen-design.md)

## 县城原型

`sect:county` 在灵域自然生成，可用 `/locate structure sect:county` 定位。`placement.county_to_sect_ratio` 默认 2.5，每块大陆以宗门主起点的规划数量乘以 2.5，四舍五入得到县城名额。候选县城先通过地形、群系、结构避让和泊松盘间距筛选，再按种子选入名额。合适地点不足时，县城数量取实际能用的候选数。舆图、定位和自然生成共用已选地点，填 0 关闭新的县城生成。

先在原有宗门候选中按泊松盘间距选簇中心，再在中心附近按种子挑选抖动后的候选。同簇通常有两到三座宗门。灵域生成器的 `sect_cluster_max_size` 默认 4，可填 1～16。大型和超大型仍先按界域分配，再计入所在簇的名额。大片宗门预留更大的内部空间。

县城候选沿宗门簇外缘布置。同一簇优先在不同方向各选一个合适城址，尽量绕簇形成连续的县城带。默认间距由结构集的 30 区块基准和 2.5 的比例换算，候选的泊松盘最小间距为 22 区块。城址预选采样地坪和城门落脚处，避开村庄、前哨站及宗门内部。完整布局可重试拼图，常规门外坡道失败时使用整坡引道。荒漠和冰封界域沿用各自的结构保留率。[县城结构集](../src/main/resources/data/sect/worldgen/structure_set/county.json) · [共用选址](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountySiting.java)

县城同池抽取原型、双门驿城、四门街市或四门水市。四种底座共用 97×113 格占地与 24 个沿街地块，分别用城门、铺面和集市场景区分。每扇门接 12 格模板引道和 20 格地形坡道。城墙外 24 格内按距离削坡与垫坡，优先保留水面、树林和既有道路。[县城模板池](../src/main/resources/data/sect/worldgen/template_pool/city/county.json) · [县城选址](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CityStructure.java)

抽中双门底座后，按模板实际的两个引道接口比较四种水平朝向。每条相连的物理道路算一次，沿粗折线取距城心 176 格处的方向，较短的路取其终点。每条路选朝向最接近的城门，各路的夹角余弦之和决定底座旋转。同分优先沿用种子抽到的朝向。预测城门和生成整座县城共用此规则。[双门县城朝向](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyGateOrientation.java)

主路连接同一大陆的县城。灵域生成器的 `county_road_max_distance` 控制两城城心的最大试连直线距离，可填 0～4,096。省略字段时取 2,048 格，随模组提供的灵域数据包设为 4,096 格。填 `0` 可关闭新主路和村庄支路。舆图使用县城中心、河道采样和已知占地计算粗略折线。路段用同一条粗线作走向，在对应区块生成时校验城门、地形、结构和路幅。施工时先在整条物理道路上用二次 Bézier 曲线处理转弯，最大截弯距离为 48 格，再沿曲线切分施工段。相邻施工段共用同一个接点，并保留曲线采样点。干地路面通常最多高过最低原地面两格，上桥坡道可局部填高。城门和街道复用旋转后的实际拼图接口。[县城道路](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoads.java) · [铺面和桥梁](../src/main/java/com/iafenvoy/mxt/sect/world/road/SectStairway.java)

主路过河时优先找两处干燥高岸。有合适桥头时用木桥跨过水面与两侧低坡，高桥至少高过水面 8 格。平缓河岸使用低桥，桥面下至少留两格过船净空。水平桥面优先，两岸标高难以对齐时可按每五排至多升降一格的缓坡铺木楼梯。灵域生成器的 `county_bridge_max_length` 默认 128 格，可填 0～128 格。宽河、内陆湖和海岸在能落脚的一侧建码头。码头平台标准为宽 5 格、长 9 格，用所选材料的上半砖铺在水面上一格，两侧各三根带灯立柱。狭窄水道可缩短平台，高岸以三格宽楼梯接路。每座码头按种子抽取 1～5 艘云杉木船，按安全泊位容量摆放，船头各自随机朝向。船只随所在区块生成。舆图用虚线连接水道相通的两座码头。[桥头与跨距](../src/main/java/com/iafenvoy/mxt/sect/world/road/CountyBridgeSpans.java) · [码头选址](../src/main/java/com/iafenvoy/mxt/sect/world/road/CountyDock.java)

斜向主路、桥面和栈道按垂直于走向的宽度铺设。45° 段通常每排铺七格，接点保持原来的五格路幅。地形或避让限制拓宽时回退到原路幅。斜桥边缘横移一格时，两侧各用转角栅栏连接前后排。两端接路处保留通行开口。

岸路比码头平台低一格时，入口两根立柱之间用同材质的下半砖过渡。岸路与平台齐平时，入口沿用上半砖。

干峡谷也可架桥。贴地走线难以通过时，可在能落脚的两侧试铺木桥。分段只铺通一半时，允许从已铺端点向另一侧接点试架斜桥，山区补桥每三排至多升降一格。桥跨沿用 `county_bridge_max_length`，桥墩深度、地形净空和结构避让按实际铺面检查。

遇到连续的水湾，分段规划会尝试沿岸移动码头，以实路连起两段渡线之间的陆地。渡线会复查所经水道。分段规划优先采用能从一座县城走到另一座县城的方案。

县城粗规划先为每城的近邻组合试放 Y 分叉。分叉点位于两条来向的角平分线上，共用段取较短城距的三分之一。灵域生成器的 `county_road_forks` 对象可设置 `min_length`、`max_length`、`min_angle` 和 `penalty`，默认分别为 144 格、384 格、25° 和 24 格平地等价代价。原始夹角上限为 85°。每城至多参与一组主动分叉，整陆至多约每五座县城选一组。三条支臂按实际粗线计价，加上分叉惩罚须比两条独立道路更省，共用段计一次。

县城和候选分叉点一同参与 Delaunay 三角剖分，另加入少量分散的较长近邻边。规划器保留能显著缩短绕路的边。粗折线相交处拆成共用节点，重合路段合并。同一座县城出发的两条路在城外再次相交时，共用一条进路，在交点分成两支。已有 Y 路口的支路继承共用段的来源县城，优先保留已有分叉，其他进路按地形代价择优。来自不同县城的两条独立道路相交时，保留四个方向。[同城出路合并](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyDepartureForks.java)

近似平行的陆路在夹角不超过 20°、横向间距不超过 32 格且可共线至少 64 格时尝试合流。优先选能承载最多共用路段的中心线。接入段要通过干地、占地和代价检查。门外施工接缝是固定锚点，路端和交汇点在水平距离 32 格以内可吸附到同一个点。每个端点直接量到锚点。跨水的渡线各自连回两岸，海面上的交叉和重合转弯点不产生道路交汇点。[并行道路](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyParallelRoads.java) · [端点吸附](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadSnapping.java)

规划器在合并后的物理路网上检查割边。合并出城路使县城只剩单一通道时，会尝试沿其他方向接入附近县城。补路须实际闭环，并保留各县城已有的备选通道。距离上限或保留区把候选集隔开时，保留各自可达的部分。舆图和分段施工按同一组节点和边取线，县城端才对接城门。[路网与补环](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadNetwork.java)

当 AB、BC、AC 三条路都存在，且 B 到 AC 粗规划中心线的最近点在路线内部、水平距离不超过 256 格时，删除 AC。按实际经过的各段和转弯点计算水平距离。候选路线、交点拆分后的物理边与补环选线都应用这项检查。相邻三角形共用一条边时，每次删边后重新核对另外两边。[沿实际道路筛选](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadTriangles.java)

粗寻路在 96 格网格上沿候选边搜索，每隔至多 8 格采样一次原始地表。平原等普通干地每格基础代价为 1，云松高地、霜石峰和荒漠台地为 1.5。干地海拔超过 Y=120 时，每格另加 `min(12, ((Y - 120) / 24)²)`。例如同一片山地的平缓山腰在 Y=144 时每格代价为 2.5，Y=168 时为 5.5。相邻干地采样点间超过 24% 的纵坡另计代价，上下坡对称。河流与内陆湖每格为 16，一次完整进出水另加 4,096。海面每格为 1，海岸免收入水代价，渡线按海面通行。路线避开其他县城及其门外引道、宗门簇内部和岛上陆地。区块生成时沿粗线按实际路幅、地形和结构占地试铺，贴壁可行时可架栈道，无法施工处允许断开。[粗寻路](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadCorridors.java)

主路优先用干地削坡不超过两格的方案。选线以两端较高的接点为标高基准。干地超出基准 6 格的部分会增加路线代价，连续升高的路段会额外比较沿山腰的走法。纵坡过陡，或横向五格路宽容不下两格内的削填时，也会尝试折返。符合贴壁支撑条件的临崖横断面按栈道路面标高评分。整条路线和分段选线都找不到低削坡的通路时，才采用挖方最少的可施工备选。贴地路面上方只清出三格通行空间。并路拓宽要求路肩同样能浅削通过。

五格宽的县城主路逐排检查干地横坡。先把假设的路面降到谷侧路肩的原地面，再量靠山半幅最高的原地面高出多少。切深达到四格就抬升成贴壁木栈道，三格及以下按普通道路拟合。木面优先贴近靠山路肩，由纵坡和山体支点约束实际标高。短坡和分段接缝也执行同一判定。栈道外侧加护栏，斜撑约每七格向山体方向逐级下探。每一列的铺板和支撑由所在区块放置。

县城主路、木桥和临崖栈道每隔约八格在路边选一处灯位，灯柱使用该路段的立柱材质。灯位避开路口，码头沿用自身的带灯立柱。

盘山路遇到局部两格高差的干地岩坎时，可留下短台阶。较低一排加半砖踏步，较高一排用楼梯接续，弯道和桥面继续使用平缓标高。

灵域生成器的 `county_road_candidate_limit` 控制每个节点发起候选的预算，默认 3，内置数据包为 4。近邻范围随预算调整，预算优先留给短边。节点仍可接收其他节点发起的连接。[灵域生成配置](../src/main/resources/data/sect/dimension/cultivation.json)

底座模板在 `city_street` 接口旁为 13×13 格的地块留出空间。民居、商铺和工坊各有四套同占地变体，原版拼图从对应池按权重抽取。地块南边 `[6,2,12]` 的 `sect:city_lot` 朝外，门前铺装和公共街道同高。城门通过 `sect:city_approach` 接入引道，朝城外的 `sect:city_road_end` 提供区域道路使用的接缝坐标和朝向。Builder 中可直接编辑这些模板，换件时保留路面标高及拼图接口。[模板目录](../src/main/resources/data/sect/structure/city) · [拼图池](../src/main/resources/data/sect/worldgen/template_pool/city)

城外先用少量折线点控制走向。近城路段按来路一侧选择实际城门，门前保留一段沿城门朝向的直道。常规选线失败时用 12 格网格尝试局部干地绕行。铺设前用二次 Bézier 曲线圆顺拐角。主路与桥面铺五格宽，接入县城引道。村庄草径铺三格宽。

### 材料风格数据包

`sect:material_set` 的条目放在 `data/<命名空间>/sect/material_set/<风格>.json`。每套填写 `pillar`（立柱）、`block`（整块）、`slab`（半砖）和 `stairs`（楼梯）。可用 `fence` 配置护栏，用 `weathered_blocks` 追加最多 16 种路面变化。[云杉示例](../src/main/resources/data/sect/sect/material_set/spruce.json) · [风化石砖示例](../src/main/resources/data/sect/sect/material_set/weathered_stone.json)

用 `data/sect/tags/sect/material_set/<用途>/<界域>.json` 指定可抽取的材料集合。用途为 `road`、`dock` 和 `bridge`，其中桥梁和栈道共用 `bridge`。在相应标签的 `values` 中加入条目 ID，例如 `my_pack:oak`。需要替换默认列表时使用 `"replace": true`。[默认标签](../src/main/resources/data/sect/tags/sect/material_set)

| 界域 | 县城主路 | 码头、桥梁和栈道 |
| --- | --- | --- |
| 温带 `temperate` | 风化石砖 | 云杉 |
| 冰封 `frozen` | 深板岩砖 | 深色橡木 |
| 荒漠 `desert` | 切制砂岩 | 金合欢 |

主路、桥梁和栈道按施工区块中心所属界域选材，同一界域使用由世界种子决定的风格。码头按登陆点所在界域和位置各自选材。禁地和未划入界域的岸边使用温带标签。道路计划按区块保存选中的条目 ID。

舆图在未勘测处显示粗略走廊。区块勘测后显示实际施工中心线，施工失败的位置留空。实际使用共桥时显示同一条过河线，实际分开时显示各自的桥。分叉和交点两侧分别朝同一接缝拟合，路口所在区块可以先于县城生成。

施工精算读取当前维度启用的结构集，并为道路附近的自然结构核对分件占地。地表附近的地下分件也参与避让。县城和大型宗门继续使用各自的实际布局，县城从城门接路，村庄仅在已验证的街道接缝处开放。原版神殿和数据包新增结构可在这一阶段绕开。

舆图记录已勘测村庄的中心和占地，使用独立的村庄标记与名称。若同一条已勘测主路的两个端点从两侧朝向该村庄，舆图用一段直线连接两端。实地通行仍沿原版村街。

灵域由同一个结构规划器生成原版村庄、县城和宗门。村庄继续使用原版变体和权重。大陆首次有陆地区块加载或首次打开舆图时，舆图可预热、保存并读取粗略路网。实际区块生成按粗线附近的路段施工，干地接缝由种子、粗线和地形固定。同一段由共享缓存计算，并可从路中间先生成。地形校验、避障和铺面只在区块生成链中发生，每个区块保存自己的铺面与中心线。舆图记录已加载区块，未勘测处保留浅色预测线，勘测到的道路用深色实线，已确认的断口留空。粗线跨海或跨湖的部分从岸边起画成浅色虚线。只勘测到水面或一侧接点时保留整段预测。勘测到的码头航线跟随主路图层，用深色虚线。勘测到的县城以实际城墙范围显示，县城与主路分别通过图例控制。[分段施工](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoadPlans.java) · [舆图收录](../src/main/java/com/iafenvoy/mxt/sect/atlas/AtlasService.java)

## RoadWeaver 与 RW-Structures-Awareness

| 仓库 | 本次核对版本 | 与 Sect 的关系 |
| --- | --- | --- |
| RoadWeaver（RW） | `26.3-Architectury`，提交 `33e0cf9`，Minecraft 26.3、NeoForge 26.3.0.7-beta，MIT | 自动规划、结构索引和道路铺设入口针对主世界。Modrinth 的已发布版本列表未列出 26.1.2。 [代码](https://github.com/shiroha-233/RoadWeaver/tree/33e0cf92b486d068618d16caf5ebb444060c81ef) · [版本](https://modrinth.com/mod/roadweaver/versions) · [许可证](https://github.com/shiroha-233/RoadWeaver/blob/33e0cf92b486d068618d16caf5ebb444060c81ef/LICENSE) |
| RW-Structures-Awareness（RW-SA） | `main`，提交 `4810d0a`，Minecraft 1.20.1、Forge 47.4.0，AGPL-3.0-only | 构建固定依赖 Modrinth 上的 RW 2.3.0 Forge 构件，靠 Mixin 接入旧版 RW 和 Minecraft，路网数据随主世界打开。 [代码](https://github.com/NoEndMan/RW-Structures-Awareness/tree/4810d0a03a29a00efffa6c3a5aea17780c2f4a6d) · [依赖版本](https://github.com/NoEndMan/RW-Structures-Awareness/blob/4810d0a03a29a00efffa6c3a5aea17780c2f4a6d/gradle.properties#L9-L48) · [许可证](https://github.com/NoEndMan/RW-Structures-Awareness/blob/4810d0a03a29a00efffa6c3a5aea17780c2f4a6d/LICENSE) |

**RW 的路网与铺路是两个阶段。** 先从结构集预测起点，按群系和结构生成条件验证，在区域里汇总结构定位点与已有路网端点。规划器支持 KNN、Delaunay、RNG、MST 和吸附支路，默认 RNG。规划边后还会尝试在长度、夹角与节点度数限制内连通分量。再对各条边采样地形、寻路、平滑并定标高，保存分段道路，由生成中的区块取出自己的路段铺设。道路端部可按村庄或其他结构的配置距离裁切。RW 自身还有铺路阶段的结构包围盒检查，覆盖取决于已有的包围盒缓存。[结构索引](https://github.com/shiroha-233/RoadWeaver/blob/33e0cf92b486d068618d16caf5ebb444060c81ef/common/src/main/java/net/shiroha233/roadweaver/map/StructureIndexService.java#L38-L84) · [路网规划](https://github.com/shiroha-233/RoadWeaver/blob/33e0cf92b486d068618d16caf5ebb444060c81ef/common/src/main/java/net/shiroha233/roadweaver/planning/RoadPlanningService.java#L396-L471) · [端点裁切](https://github.com/shiroha-233/RoadWeaver/blob/33e0cf92b486d068618d16caf5ebb444060c81ef/common/src/main/java/net/shiroha233/roadweaver/planning/pipeline/StructureRoadOffsetService.java#L28-L77) · [逐区块铺路](https://github.com/shiroha-233/RoadWeaver/blob/33e0cf92b486d068618d16caf5ebb444060c81ef/common/src/main/java/net/shiroha233/roadweaver/worldgen/road/PathFeature.java#L46-L72) · [RW 自带避让](https://github.com/shiroha-233/RoadWeaver/blob/33e0cf92b486d068618d16caf5ebb444060c81ef/common/src/main/java/net/shiroha233/roadweaver/worldgen/road/StructureAvoidanceService.java#L53-L85)

**RW-SA 让道路和结构双向避让。** 结构起点提交成功后，将实际分件的包围盒拆成按区块索引的横向占地和 Y 范围。道路根据施工高度带筛掉被占用的列，绕行时加上路宽和寻路步长余量，避免平滑后蹭到拐角。已缓存的粗路线遇到新登记的结构会重算。绕不开时，上游尝试有净空的隧道，再裁掉无法施工的段。反向生成时，RW-SA 也会拦截占用已有道路的拼图候选，并核查最终结构起点。[分件记录](https://github.com/NoEndMan/RW-Structures-Awareness/blob/4810d0a03a29a00efffa6c3a5aea17780c2f4a6d/src/main/java/net/flameslight/rwstructuresawareness/StructureChunkRecorder.java#L115-L171) · [绕行与缓存失效](https://github.com/NoEndMan/RW-Structures-Awareness/blob/4810d0a03a29a00efffa6c3a5aea17780c2f4a6d/src/main/java/net/flameslight/rwstructuresawareness/road/RoadRerouter.java#L28-L164) · [结构反向避让](https://github.com/NoEndMan/RW-Structures-Awareness/blob/4810d0a03a29a00efffa6c3a5aea17780c2f4a6d/src/main/java/net/flameslight/rwstructuresawareness/StructureAvoidsRoadHandler.java#L56-L127)

**整圈城墙需要明确的城门接口。** RW-SA 从目的结构的定位点朝另一端放行一条临时搜索走廊，最后把道路裁到目的结构边缘。这个边缘可能是墙角或封闭墙段。首版在 Sect 内实现城门接口、路网和分件避让，沿用现有地形与铺路代码。上游源码用于核对思路，城内道路和城门的生成由 Sect 的规划负责。未来如需兼容 RW，优先提供真实城门端点，等 26.1.2 的构建、维度支持和路径接口都能实测后再讨论集成。[RW-SA 端点与裁切](https://github.com/NoEndMan/RW-Structures-Awareness/blob/4810d0a03a29a00efffa6c3a5aea17780c2f4a6d/src/main/java/net/flameslight/rwstructuresawareness/road/RoadRerouter.java#L28-L85) · [RW 主世界限制](https://github.com/shiroha-233/RoadWeaver/blob/33e0cf92b486d068618d16caf5ebb444060c81ef/common/src/main/java/net/shiroha233/roadweaver/planning/RoadPlanningService.java#L71-L104) · [RW-SA 主世界限制](https://github.com/NoEndMan/RW-Structures-Awareness/blob/4810d0a03a29a00efffa6c3a5aea17780c2f4a6d/src/main/java/net/flameslight/rwstructuresawareness/types/road/RoadLevel.java#L17-L34)

## 城池等级与布局

| 等级 | 可接通的独立外路 | 城墙轮廓试作值 | 布局 |
| --- | --- | --- | --- |
| 围镇 | 1 条 | 约 65×81 格 | 一座城门，主街通集市，住宅与工坊沿短巷布置 |
| 县城 | 2 条 | 约 97×113 格 | 两座城门通过集市连通，可分民居、驿站、工坊与仓院 |
| 府城 | 3～4 条 | 约 145×177 格 | 通过主街和集市连通三至四座城门，增加沿街街坊，按区块引用范围决定是否拆分局部起点 |

每条外路须通过两端接缝、地形和整幅路面施工检查。按城门外的独立进出通道计数。同一条引道出城后才分去村庄和宗门，只算一条。两条线在城外接近段共用一座必经的桥或同一段干路，也只算一条。单独铺通的村庄方向可以算一条。城内街巷、重复边和没能铺通的方案不计入。从外路数量与地形共同支持的最高等级试排，空间不足或引道接不稳时降一档，优先保留能接通的路线。可用外路为零时跳过该自然城址。固定种子的单城原型仍可独立生成，用于验证 NBT 和步行通路。

首座原型采用两座相对城门的县城。围墙设石基，门楼以白墙灰瓦、石台和朱柱延续 Sect 的建筑风格。城墙先用 5 格厚、6～8 格高验收，门洞净宽 7 格、净高至少 4 格。城内主街 7 格、支街 5 格、房前短巷 3 格。每道城墙由两端角楼、直墙和门楼或整段墙组成，接缝沿同一墙轴和墙顶标高闭合。各级尺寸是试作值，随 NBT 和地形实测调整。[现有门楼与街道约定](sect-pool-prompts.md)

```text
                    北外路 → 原版村庄
                          │
       角楼 ═══════════ 北城门 ═══════════ 角楼
        ║                 │                 ║
        ║   民居坊 ──┬── 主街 ──┬── 民居坊  ║
        ║           └─┐   │   ┌─┘           ║
        ║   驿站 ─────── 集市 ─────── 工坊   ║
        ║                 │                 ║
        ║   仓院 ──── 巷道┤├巷道 ──── 民居  ║
       角楼 ═══════════ 南城门 ═══════════ 角楼
                          │
                    南外路 → 宗门
```

1. **确定候选城址和城外接入点。** 从种子和结构集网格推导中心点、固定朝向顺序和最多四个城外接入点。以原始地形粗筛中心广场、可建墙线和门外方向，避开深水、大面积陡坡和原版结构占地。各级城墙都落在接入点以内，换等级时保留已选城外点的坐标、朝向和铺面高。城门与主街允许分段找平，局部墙基随地形调整。[原始地形采样](../src/main/java/com/iafenvoy/mxt/sect/world/terrain/SectTerrainColumns.java) · [现有村庄与前哨站避让](../src/main/java/com/iafenvoy/mxt/sect/world/structure/SectStructureSpacing.java)
2. **定级后锁定围墙、城门、广场和主街。** 在可落地的朝向中选与有效外路匹配的一组门楼。各城门经主街接入集市，空闲墙面用直墙闭合。检查城门内外铺面、引道、实际转角、墙脚和屋顶封板，确认可从外路一路走到集市。[现有跨区标高与道路足迹](../src/main/java/com/iafenvoy/mxt/sect/world/terrain/SectTerrain.java#L546)
3. **再填街坊。** 集市临主街，驿站靠一座城门，仓院和工坊靠支街，住宅围合成街坊。先验证支街接到主街，再从模板池填有独立门面的民居、工坊和仓院。每类正式建筑至少四种可辨认的变种，接口和占地规格一致。短巷只接真实门口。占地或净空失败时以院子、小园或空地收口。原型每个主要街坊至少落一座可进入的房屋，否则重选布局。[沿街院落](../src/main/java/com/iafenvoy/mxt/sect/world/structure/sect/SectFrontage.java#L277) · [拼图通路检查](../src/main/java/com/iafenvoy/mxt/sect/world/road/SectStreetLayout.java#L207)

## 聚落之间怎么接

### 接口与施工归属

每道门记录所属结构 ID、起点区块与门名，以及旋转后的**内路口、门洞中心、门外路口、朝向、铺面高度、净宽和净高**。门楼 NBT 带内外两个同轴的拼图接点，规划根据实际模板铺面生成路口数据。自然城池从门外路口铺引道至预先确定的城外接入点，靠接缝一端先留至少 12 格直段试作。城池主起点用于 `/locate`，城外接入点提供给区域路网。[Sect 拼图接口约定](sect-pool-prompts.md) · [宗门入口足迹](../src/main/java/com/iafenvoy/mxt/sect/world/terrain/SectTerrain.java#L267)

| 对象 | 暴露给区域路网的位置 | 路面归属 |
| --- | --- | --- |
| 城池 | 城外固定接入点，定级后沿引道接到对应城门 | 城池铺门洞、城内路和门前引道，外路从下一排路面开始 |
| Sect 宗门 | 可验证的完整山门外引道末端 | 宗门铺自有引道，外路沿门朝向对接。只有定位点的预测宗门先用于预览 |
| 原版村庄 | 旋转及贴地后可步行至村庄中心的外围街道末端 | 原版铺村内路，Sect 从街道末端的下一排开始铺外路 |
| 第三方聚落 | 后续可为支持的结构提供同类路口 | 未识别的结构继续提供避让占地 |

外路从预留路口沿朝向进出，靠门的一段保持直线、固定铺面 Y。固定接缝每列只由一方写入。要共用同一座门时，先铺共同的门前直段，再在城外开丁字路口。避让查询保留整座城及其城墙，仅在本条边获准使用的门口接缝内允许接触预留路面。墙体、门柱、台阶之外的地基和城楼上部仍参与碰撞检查。

### 接入原版村庄

1. **查真实起点或按原版规则预测。** 从当前维度的 `minecraft:villages` 结构集枚举候选，沿用当前世界的布点、频率、排除和生物群系条件。已有区块直接查有效 `StructureStart` 和实际分件。尚未生成的候选按 `ChunkGenerator#createStructures` 的种子和权重顺序试结构变体，取第一个能生成有效起点的变体及其分件。预测阶段只读生成器和模板数据，避免排队加载远端区块。现有 `SectStructureSpacing` 的村庄候选查询和 48 格宗门选址缓冲可供参考，接路时另按实际分件检查街口及施工体积。[现有村庄占地查询](../src/main/java/com/iafenvoy/mxt/sect/world/structure/SectStructureSpacing.java#L49)
2. **从村外街道末端确定接缝。** 按模板池和街道模板的路径识别普通或废弃村庄的街道分件，把外围候选末端随分件一起旋转，再依据 `terrain_matching`、处理器和地表求实际踏面或可验证的预测踏面。检查末端朝外、条带宽度和净空，并沿街道追到村庄中心。贴地街有可能由泥土小径变成草地或跨水木板，不能只按某个方块 ID 判定路口。村庄定位点、屋门和整村外包围盒边缘只用于查询或避让。房屋、农田、围栏等继续按分件保护，外路只获得指定街口的接缝权限。街口无法确认时，该村庄只提供避让占地。
3. **默认作为支线终点。** 村庄可以直接接城池、另一座村庄，或吸附到附近区域道路的独立岔口。首轮每村接一个经验证的外围路口，在可施工的候选中择优。岔口到村口沿途复用避让、坡度和桥梁检查，接近村口时逐步过渡到原版街宽与标高。生成村庄后校核已规划的接缝，偏差超出净空或铺面阈值时，Sect 路面在施工安全的位置收口，村内照常生成。

灵域默认能生成原版平原和沙漠村庄。村庄的外围街口通过旋转后的模板铺面确定，向 192 格内最近的可施工主路接一条草径。草径的标高接实际主路路面，确认沿途是干地并避开周围分件后才铺设。[村庄支路](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyVillagePaths.java)

### 从聚落图到可铺的道路

```mermaid
flowchart LR
    A["确定城址与固定城外接入点"] --> E["选候选边、寻路并复检施工体积"]
    B["提取村庄街口与宗门山门"] --> E
    E --> F["按独立外路数量试排城池和引道"]
    F -->|引道或占地失败| I["换门位、降级或移除失败的连接"]
    I --> F
    F -->|两端与整条路都可通行| G["共同发布城市布局与路网"]
    G --> H["按区块铺设"]
```

1. **先定干路，再试村庄支线。** 城址和有完整山门的宗门优先成网，再尝试把村庄接至这张网、直接接向有空闲方向的城址，或连接同一地区的村庄。首轮试用每节点最多 6 个邻接候选、最长 4,096 格，给府城留下足够的可选方向。用距离、朝向、粗采坡度和跨水成本排序，优先连通两个分量，再给条件好的区域保留少量环线。支线吸附到既有城外干路时复用该干路，单独占用新城外方向时才增加城池路数。跨海路线沿岸设置码头和渡线。
2. **从固定接入点或真实街口寻路。** 对端点先比较朝向、地形与占地。候选边先在较粗网格找走廊，再在受限走廊内细化，样点复用生成器的高度、水深与材料信息。沿途给坡度、削填、水深、急转弯和临近未占用建筑边缘增加代价，硬障碍直接禁行。沿岸先决定桥跨和两岸落脚点，再布岔口。桥下保留两格过船空间，木桥以原木作墩。陡坡采用现有半砖、台阶、盘山路和护栏规则。[道路标高与桥面](../src/main/java/com/iafenvoy/mxt/sect/world/terrain/SectTerrain.java#L546)
3. **用施工体积复检。** 快速阶段查横向网格；定标高、平滑和路口吸附后，用逐段路面宽度、路肩、清理净空、基脚与桥墩检查三维占地。对外来结构优先用逐分件包围盒，数据不足时用保守包络。城池预留范围先留给城门引道和墙内布局，定级后用实际城墙、引道与各街坊复检。地下房间只有在道路挖方、地基或净空侵入时才阻挡。[RW-SA 高度带判断](https://github.com/NoEndMan/RW-Structures-Awareness/blob/4810d0a03a29a00efffa6c3a5aea17780c2f4a6d/src/main/java/net/flameslight/rwstructuresawareness/types/road/RoadObstacles.java#L166-L215)
4. **按两端都能落地的方案定级。** 先用通过外路检查的边尝试匹配地形容许的最高等级，再检查每道城门到固定城外点的引道和去集市的通路。失败时依固定顺序试其他门位、路线或低一级布局。一次试排的组合数设上限，耗尽后只收缩候选集。移除一条边时，两端都要重计，并一并复检借用该路段的支线。所有依赖的引道和岔路都接通后，才将这条边计入最终路网。首版的桥梁可以跨河，城墙基础下的隧道留待有独立的隧道结构与净空规则后再设计。

## 生成顺序、老区块与数据包

- **固定城址与接口先于定级。** 城址、旋转顺序和城外接入点由种子、规则、原始地形及结构避让推导。宗门山门和村庄街口由各自布局提供。区域规划拿到这些端点后再试外路、城池等级与引道。城池起点、跨区分件和外路铺设读取同一份已定稿的计划，避免在原版结构生成回调中互相请求远端区块。[现有宗门布局和保留区](../src/main/java/com/iafenvoy/mxt/sect/world/structure/sect/LargeSectStructure.java#L143)
- **限在固定区域内完成首次定级。** 规划键包含维度、种子、规则版本和区域。区内道路负责自然城池的初次定级；道路和施工空间可横跨多个区块。相邻规划区域可以用双方共用的边界计划补接，从各自已定稿的路段或预留岔口延伸，沿用已有城门与等级。每条边用排序后的端点 ID 作唯一键，归较小端点所在区域。候选搜索带连线距离和施工余量，门口竞争和岔道按固定顺序解决。
- **版本化发布，成品按区块裁切。** 计划一并保存城池等级、城门接缝、路网边及各段中心线、标高、桥跨和净空。城池主起点用于定位，墙、门与街坊按包围盒测试落在原版可引用范围内，超过时拆局部起点。区块生成只写本区路面，重进后承接既有计划。后来发现村庄或更新数据包时，已发布的城池按原等级和门位续建。老区块出现未预料的结构或实际街口偏差时，Sect 外路优先在可施工区内避让，必要时安全收口，保留已生成的建筑和原版道路。[现有分区生成与引用范围](sect-worldgen-design.md#大型宗门的分层生成)
- **把等级和接路条件做成数据包配置。** 城池结构集沿用 `spacing`、`separation` 和 `salt`，群系按标签约束。各级参数包括所需独立外路数、允许的最大门数、城墙轮廓、地形限制和模板池。道路规则包括适用维度、原版村庄等连接目标、搜索距离、候选数量、城门外合流判定范围、单村支线数量、路宽、最小净空、结构缓冲和跨桥限制。灵域额外村庄的布点、变体和生物群系由单独的结构集管理。表中数值为试作默认值，字段和取值范围在占位原型跑通后固定。

## 实现与验收

| 阶段 | 最小实现 | 验收 |
| --- | --- | --- |
| 1. 单城 | 用占位 NBT 生成闭合墙、两门、主街、集市和街坊 | 平地和缓坡各跑一份新档，四向旋转均能从两门走到集市，各街坊有可进房屋，墙脚无断口 |
| 2. 外路与村口 | 固定种子依次测试城门、完整宗门山门和原版村口 | 比较村庄预测与真实分件，走通一处灵域沙漠村庄接缝，覆盖贴地街道的坡面或过水面。核对两端坐标、朝向、净空和宽度，确认房屋、农田与原版街道未被外路覆盖。另测前哨站侧翼、墙角、地下分件和浅河桥 |
| 3. 区域路网与定级 | 三类聚落参与连通，使用围镇、县城、府城占位布局 | 覆盖 1、2、3、4 条独立外路、零路跳过、多个去向共享一条进城路只算一次，以及府城因占地或引道失败降级。相反顺序生成端点和中段并重启，比较等级、门位、边 ID、接缝归属和实际铺面 |
| 4. 自然生成 | 灵域数据包启用自然布点，验证村庄与宗门共存 | 保留平地、缓坡、河谷、无可用村口和旧新区块边界样本。验证跨规划区接续不会改变已发布等级，记录冷、热缓存耗时、扫描结构数、寻路节点数和未接通原因 |

优先做固定种子的**一座县城、一座原版村庄、一条避开障碍的城外路**。Builder 图用于核对俯视闭环、屋顶和门洞，GameTest 核对碰撞、净空、栏杆和区块接缝，隔离新档再从村庄中心沿路步行至城内。验证时同时查存档结构起点和分件包围盒，以实际已铺的路面判断连通。[现有道路、桥梁和分区测试](../src/main/java/com/iafenvoy/mxt/sect/gametest/SectGameTests.java#L47)
