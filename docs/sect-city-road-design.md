# 城池结构与跨结构道路设计稿

先用一座可步行穿过的县城验证围墙、房屋、街巷和集市，再把城池、原版村庄和宗门山门接入同一张区域路网。自然生成时，城址按可接通的独立外路数量和地形容量分为围镇、县城、府城。城池选址初期以 `sect:cultivation` 的平缓陆地为主，原版村庄沿用其生物群系和布点规则。[Sect 世界生成设计](sect-worldgen-design.md)

## 县城原型

`sect:county` 在灵域自然生成，可用 `/locate structure sect:county` 定位。默认把 3×3 个布点网格作为一个片区，每片按种子有 55% 的概率布点。启用片区内，每个有效的 33×33 区块网格随机提议一处，经 65% 的频率筛选后再做泊松盘筛选。数据包可用 `placement.cluster_cells`、`placement.cluster_chance` 调整片区，用 `placement.poisson_min_distance` 调整最小间隔，默认 22 区块。`placement.county_to_sect_ratio` 默认 2.5，通过缩放网格调节目标密度，填 0 关闭新的县城生成。实际数量也受地形和生物群系影响。荒漠和冰封界域只保留约一半符合条件的县城。[结构集](../src/main/resources/data/sect/worldgen/structure_set/county.json) · [城池结构](../src/main/resources/data/sect/worldgen/structure/county.json)

舆图、主路和自然生成共用县城选址。先稀疏采样城址地坪与城门落脚处，地坪允许削低 24 格、填高 20 格和少量浅湖边缘。小中型宗门按通过布点判定的起点及其结构引用范围避让，大型和超大型宗门按界域选出的主起点及外围最大范围避让，两类宗门均额外预留 192 格。村庄和前哨站按结构起点预留空间。确定城心后拼装县城，常规城门坡道无法适配时可用整坡引道。舆图打开时即可使用同一城心，区块加载后绘制已测量的城墙范围。[共用选址](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountySiting.java)

县城同池抽取原型、双门驿城、四门街市或四门水市。四种底座共用 97×113 格占地与 24 个沿街地块，分别用城门、铺面和集市场景区分。每扇门接 12 格模板引道和 20 格地形坡道。城墙外 24 格内按距离削坡与垫坡，优先保留水面、树林和既有道路。每县城最多发起两条主路，也可接收邻城发起的连接。[县城模板池](../src/main/resources/data/sect/worldgen/template_pool/city/county.json) · [县城选址](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CityStructure.java)

主路连接同一大陆的两座县城。灵域生成器的 `county_road_max_distance` 控制两城城心的最大试连直线距离，默认 2,048 格，可填 0～4,096。可试连的候选道路按种子和两端县城抽签，`county_road_connection_chance` 默认 `0.8`，舆图预测与区块铺路使用同一结果。任一参数填 `0` 可关闭新主路。先在城址连线上取 2～4 个点并横向偏移，再按旋转后的城门和实际地表定线。干地路面通常最多高过最低原地面两格，短跨的上桥坡道可局部填高四格。能接稳两岸的短水面使用木桥，湿跨至多 32 格，桥面下净空两格，云杉桥墩周期性落在河床。各区块保存自己的铺面和整条中心线。村庄参与避让。[县城道路](../src/main/java/com/iafenvoy/mxt/sect/world/structure/county/CountyRoads.java) · [铺面和桥梁](../src/main/java/com/iafenvoy/mxt/sect/world/road/SectStairway.java)

每条候选边由种子指定其中一端发起。`county_road_candidate_limit` 默认每座县城可发起三条候选连线，按附近县城由近到远尝试。其他县城发起的道路也可以接入。[灵域生成配置](../src/main/resources/data/sect/dimension/cultivation.json)

底座模板在 `city_street` 接口旁为 13×13 格的地块留出空间。民居、商铺和工坊各有四套同占地变体，原版拼图从对应池按权重抽取。地块南边 `[6,2,12]` 的 `sect:city_lot` 朝外，门前铺装和公共街道同高。城门通过 `sect:city_approach` 接入引道，朝城外的 `sect:city_road_end` 提供区域道路使用的接缝坐标和朝向。Builder 中可直接编辑这些模板，换件时保留路面标高及拼图接口。[模板目录](../src/main/resources/data/sect/structure/city) · [拼图池](../src/main/resources/data/sect/worldgen/template_pool/city)

城外路线在长直段上追加侧向偏移点，再检查地形并按区块铺设。路面按种子成片混用风化石砖、苔石和土径，台阶使用各套对应的半砖。数据包可覆写或添加 `data/<命名空间>/sect/county_road_palette/` 下的模板，每套填写四种 `paving` 方块和三种 `steps` 半砖。[道路材质模板](../src/main/resources/data/sect/sect/county_road_palette)

灵域由同一个结构规划器生成原版村庄、县城和宗门。村庄继续使用原版变体和权重。舆图使用预测城心和按种子旋转后的城门显示县城及主路，生成后绘制实际城墙范围。任一端县城收录后，后台用完整铺设条件核验这条路，成功时用实际走向替换预估，失败时擦除并记录。县城与主路分别通过图例控制。[舆图收录](../src/main/java/com/iafenvoy/mxt/sect/atlas/AtlasService.java) · [县城词库](../src/main/resources/data/sect/atlas/names/counties.json)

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

灵域生成器已调用原版结构生成流程。当前默认生物群系与原版五类村庄的生成标签只在 `minecraft:desert` 重叠，灵域原型先以沙漠村庄做实档接路。霜松雪谷使用 `minecraft:snowy_taiga`，原版雪村要求 `minecraft:snowy_plains`。若需要竹谷、霜松雪谷等地也有村庄，可额外提供数据包选项，用灵域专用结构集和允许的生物群系复用原版村庄模板池，并把新增结构集纳入接路目标。这样能够单独扩展灵域里的村庄分布。[灵域结构生成入口](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/CultivationRealm.java#L92) · [灵域生物群系映射](../src/main/java/com/iafenvoy/mxt/sect/world/dimension/geography/CultivationRealmPlan.java#L134)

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

1. **先定干路，再试村庄支线。** 城址和有完整山门的宗门优先成网，再尝试把村庄接至这张网、直接接向有空闲方向的城址，或连接同一地区的村庄。首轮试用每节点最多 6 个邻接候选、最长 4,096 格，给府城留下足够的可选方向。用距离、朝向、粗采坡度和跨水成本排序，优先连通两个分量，再给条件好的区域保留少量环线。支线吸附到既有城外干路时复用该干路，单独占用新城外方向时才增加城池路数。跨海路线留给后续渡口系统。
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
