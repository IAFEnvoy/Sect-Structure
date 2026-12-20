# 青岚宗拼图池追加变种提示词

把对应池的提示词与下列通用要求一起交给 Builder MCP。

> 在 Builder MCP 中创建 Minecraft 26.1.2 模板，加载原版和 Ultramarine。以青岚宗的石台、白墙灰瓦、朱柱、花窗和分层檐口为参考，用原版方块做主体与室内陈设，群青用于坡瓦、瓦当、正脊、斗拱、雕花和灯具。每个可进入的室内在瓦下铺连续满方块底板，重檐夹层同样封好。沿院门和廊道走一遍，并从室内检查顶面。地基从 y=0 起算，接口路面在 y=2。保留对应池的接口坐标、朝向、拼图 NBT 和通行面，四向旋转检查后，用新文件名导出到 `data/sect/structure/` 下对应小节列出的目录。追加池元素时沿用该池的投影和装饰处理器，给新变种设置权重。主要变化应体现在平面、屋面、院景或内饰。

有窗墙的房间应从实际窗顶补到檐梁，保持墙面连续。群青的宋式木窗使用单个方块放置，模型高两格。沿台阶和地板量门洞，至少留三格净高。

大型分区的中心锚点在 `[21,2,21]`。新模板在北 `[21,2,0]`、东 `[42,2,21]`、南 `[21,2,42]`、西 `[0,2,21]` 各留七格宽的道路口，直通中心十字路。路面用五格磨制安山岩加两条平滑石收边。接口用 `target=sect:street_entry` 和 `pool=sect:roads/district_streets`。生成器优先在这些出口接跨区路或山门引道，其余方向可接本区支街。空接口保持开放。房间的墙体和临崖护栏可以保留，台基边缘采用开放式庭院。

追加街道变种时沿用池里的 `element_type` 和 `grade`。使用 `sect:street` 的模板在 y=0 用安山岩、石砖或苔石砖标出路基占地，生成时会按这些柱位补地基并检查临空边缘。带屋顶的回廊与收口场景用 `grade: false` 保持平整。

## `sect:sect/small_plaza`

`sect/plazas/bases/small_plaza_1`。

> 31×31。南北分别接山门和主殿，东西各接 `streets`。小型结构将该池映射到 `garden_walk`。四个象限的拼图中心在 `[6,2,6]`、`[24,2,6]`、`[24,2,24]`、`[6,2,24]`，分别从 `sect:sect/plaza_small_gardens` 抽取。

## `sect:roads/garden_walk`

`roads/garden_walk_1` 至 `roads/garden_walk_4`。

> 9×13。南端 `[4,2,12]` 为 `sect:street_entry`，北端 `[4,2,0]` 接 `wing`，目标为 `sect:entry`。侧边可在 `[0,2,6]` 或 `[8,2,6]` 接 `terminators`，目标为 `sect:street_entry`。灯柱和盆景放在主路七格宽的行走面外侧。

## `sect:sect/medium_plaza`

`sect/plazas/bases/medium_plaza_1`。

> 43×43。南侧接 `outer_court`，北侧接 `avenue`，西侧接 `wing_walk`，东侧接 `streets`。四个象限的拼图中心在 `[9,2,9]`、`[33,2,9]`、`[33,2,33]`、`[9,2,33]`，分别从 `sect:sect/plaza_wide_gardens` 抽取。

## `sect:sect/arrival`

`sect/plazas/bases/arrival_1`。

> 43×43。四面使用大型广场接口，象限的位置和景观池与中型广场相同。

## 广场景观和中央纹样

`sect/plazas/details/` 下的 `plaza_small_gardens` 有九种模板，`plaza_wide_gardens` 和 `plaza_inlays` 各有八种，模板池与类型同名。小广场第九种为闭关室，门向南，三格宽石径接十字路，室内中心的拼图还原为空气。

> 象限用 11×11 或 17×17 的正方形。地面高 y=2，接收用拼图放在模板中心的 y=3，设置 `name=sect:plaza_detail` 和 `orientation=down_south`。花圃和松石庭用草地收边，亭门和桥头沿南侧或东侧留短接道。底座的四个向上拼图依次采用 `up_south`、`up_west`、`up_north` 和 `up_east`，使接路侧朝向十字路。中央保留向上的 `sect:plaza_anchor`，同时连接可旋转的 5×5 齐平纹样。各模块共用底座的地基和高度。

## `sect:sect/disciples`

`sect/plazas/disciples_1` 至 `sect/plazas/disciples_4`。

> 43×43。采用大型广场接口。做弟子广场，改变演武、练剑、茶亭和庭树相对于十字路的位置。平台也用于大型宗门的侧向分区。

## `sect:sect/inner`

`sect/plazas/inner_1` 至 `sect/plazas/inner_4`。

> 43×43。采用大型广场接口。做内门礼仪广场，将讲堂、藏经阁和丹室布置在避开主路的一角。检查厅内照明、座席与书架。

## `sect:sect/sacred`

`sect/plazas/sacred_1` 至 `sect/plazas/sacred_4`。

> 43×43。采用大型广场接口。做圣地广场，在主要道路交会后布置有供桌的祖祠或灵台，保留两边游览路线。

## `sect:sect/lecture_court`

`sect/courtyards/centered/lecture_court_1` 至 `sect/courtyards/centered/lecture_court_4`。

> 43×43。采用大型宗门的十字通路和居中街口。布置能进内室的传功堂、讲席和弟子座位，配一处茶房或庭池。十字路口的穿堂保留四向入口。

## `sect:sect/archive_court`

`sect/courtyards/centered/archive_court_1` 至 `sect/courtyards/centered/archive_court_4`。

> 43×43。采用大型宗门的十字通路和居中街口。藏经楼内分上下两层，留出能到二层的梯口，并在书架之间留通路。院中可放碑石或水池。

## `sect:sect/ancestral_court`

`sect/courtyards/centered/ancestral_court_1` 至 `sect/courtyards/centered/ancestral_court_4`。

> 43×43。采用大型宗门的十字通路和居中街口。布置祖祠、供案、香烛和门房。将供台和灯座放在偏院，给路口留出空间。

## `sect:sect/alchemy_court`

`sect/courtyards/centered/alchemy_court_1` 至 `sect/courtyards/centered/alchemy_court_4`。

> 43×43。采用大型宗门的十字通路和居中街口。布置丹房、药圃和储物间。正房放炼药台和药材柜。

## `sect:sect/frontage_house`

`sect/residences/frontage_house_1` 至 `sect/residences/frontage_house_4`。

> 17×19。南边 `[8,2,18]` 为 `sect:entry`。门口留五格宽的短巷接口，屋檐与台阶收在自家院子里。用值房、茶房、丹房和书房区分变种。

## 大型宗门功能建筑

`sect/facilities/` 下的 `steward_office`、`dining_hall`、`forge`、`elder_residence`、`spirit_pavilion` 和 `sect_treasury` 各有四个变种，拼图池与类型同名。

> 13×16。南边 `[6,2,15]` 为 `sect:entry`，留五格宽的路面接到街口。每种建筑保留对应的室内陈设，依次为执事讲台、厨房烟熏炉、锻造台、床铺、附魔台、带 `sect:chests/sect_treasury` 战利品表的宝箱。室内用整块木料封顶，外部铺群青瓦，门洞至少三格净高，室内用桌灯和梁底嵌灯，室外用点亮的石灯。

## 大型宗门直放与共用建筑

正式模板按 `city/`（县城）、`sect/`（宗门）、`roads/`（道路、桥和坡道）归档。下列路径相对于 `data/sect/structure/`，模板池位于 `worldgen/template_pool/` 下的 `city/`、`sect/`、`roads/`。例如 `sect:sect/small_plaza` 通过 `sect:roads/streets` 接路。文中未带命名空间的池名为简称，拼图的 `name` 和 `target` 仍为原有接口名。

- `sect/cultivation/`：炼丹房、药园、藏经楼、静修亭。
- `sect/training/`：习剑堂、练剑坪。
- `sect/facilities/`：弟子住房 `lodging`、执事堂 `campus_steward_office`、膳堂 `campus_dining_hall`。后两者与同目录下不带 `campus_` 前缀的拼图专用模板分别保留。
- `sect/gates/`、`sect/main_court/`、`sect/roadside/`：大型宗门的山门 `campus_gate`、主院和沿路设施。平原和山地都走同一套直放路径。

共用建筑和大型山门各有四种模板。地坪位于本地 Y=2，接路端位于南侧 `[宽度 / 2,2,深度 - 1]`。山门南侧为正面，北侧同高度接登山道。保持两端门洞净高至少三格。院外保持开敞。共用模板在同一门槛加朝南的 `sect:entry` 拼图，拼图生成时用它接街，大型宗门直接放置时用拼图的 `final_state` 还原门槛方块。共用设施与各峰首座建筑在门槛一侧预留双面门牌位置 `[宽度 / 2 - 3,3,深度 - 1]`。露天檐瓦及屋脊使用支持 `snow_layers` 的群青模型。 [山地布局](sect-worldgen-design.md#灵域山地宗门)

## `sect:roads/campus_streets` 与 `sect:roads/campus_street_end`

`roads/streets/campus_street_1`、`campus_street_2`、`campus_street_4` 的权重依次为 5、3、2。收口使用 `campus_street_end_1` 至 `campus_street_end_4`。

> 首段 9×15，南侧入口在 `[4,2,14]`，北侧 `[4,2,0]` 接末段。末段 9×19，南侧入口在 `[4,2,18]`，北侧用石凳和盆景收尾。两段的西、东院落分别接 `[0,2,7]` 和 `[8,2,7]`。灯柱放在侧路净宽以外。末段加长四格，让 23 格宽的寮房、演武坪和药园与前排建筑留出间距。

## `sect:sect/gate`

`sect/gates/gate_1` 至 `sect/gates/gate_4`。

> 35×15。北侧 `[17,2,0]` 为 `sect:entry`，接宗门广场。山门正面与石狮朝南。做三开间红柱山门，保留青岚宗式石台、檐口和对称入门路线。可改变开间深度、歇山顶、边哨房和夹层。

## `sect:sect/grand_gate`

`sect/gates/grand_gate_1` 至 `sect/gates/grand_gate_4`。

> 43×19。北侧 `[21,2,0]` 为 `sect:entry`，接外院。南侧 `[21,2,18]` 连 `approach`，山门正面与石狮朝南。做高规格山门，沿中轴留七格通道，用侧哨屋或庭树组织两翼。

## `sect:sect/hall`

`sect/halls/hall_1` 至 `sect/halls/hall_4`。

> 33×29。南侧 `[16,2,28]` 为 `sect:entry`。在院路上接两级丹陛和高台，设计可进入的主殿，放置座席、地毯、讲台和祭案。尝试不同重檐宽度、单檐和台前景观。

## `sect:sect/inner_hall`

`sect/courtyards/inner_hall_1` 至 `sect/courtyards/inner_hall_4`。

> 43×37。南侧 `[21,2,36]` 为 `sect:entry`，北侧 `[21,2,0]` 连 `sanctuary`。主殿和书院或丹房位于中轴两侧。院内主路五格宽，两侧各留至少一格空带，前后接七格宽的路口。支路接到台阶前。

## `sect:sect/outer_court`

`sect/courtyards/outer_court_1` 至 `sect/courtyards/outer_court_4`。

> 43×33。南侧 `[21,2,32]` 为 `sect:entry`，北侧 `[21,2,0]` 连 `grand_gate`。将演武台和休息或寮房分配在两侧，用照壁、池塘或树台做不同场景。院内五格主路两侧各留至少一格空带，支路接到庭院入口。

## `sect:sect/sanctuary`

`sect/halls/sanctuary_1` 至 `sect/halls/sanctuary_4`。

> 35×25。南侧 `[17,2,24]` 为 `sect:entry`。做祖祠、带内饰的圣殿或开放聚灵台，保持前院到主殿的走道，布置祭器、松石、魂灯和莲池。

## `sect:roads/avenue`

`roads/avenue_1` 至 `roads/avenue_4`。

> 13×31。南侧 `[6,2,30]` 为 `sect:entry`，北侧 `[6,2,0]` 连 `inner_hall`。两侧 `[0,2,14]` 和 `[12,2,14]` 连 `wing`。沿中路摆列灯组、树池和石雕，保留两侧接院口。

## `sect:roads/approach`

`roads/approach_1` 至 `roads/approach_4`。

> 11×37。南侧 `[5,2,36]` 为 `sect:entry`。做五至七格宽的长引道，可配山门灯、碑柱、疏植松林或墙垣。从入口到收口保留清晰步道。

## `sect:roads/wing_walk`

`roads/wing_walk_1` 至 `roads/wing_walk_4`。

> 9×21。南侧 `[4,2,20]` 为 `sect:street_entry`，北侧连 `streets`。东西 `[0,2,5]` 和 `[8,2,5]` 接 `wing`。试连续瓦顶、露天列柱、长凳和栏栅布局，侧出口保留净空。

## `sect:roads/road`

`roads/road_1` 至 `roads/road_4`。

> 7×15。地面 y=2，两侧为低栏，中间五格步行面，中央用磨制安山岩。用不同栏杆节奏、灯柱和铺石变化设计跨区平路，南北接缝统一。

## `sect:roads/bridge`

`roads/bridges/bridge_1` 至 `roads/bridges/bridge_4`。

> 7×15。模板桥面在 y=2，中间留五格通行面，两侧设连续护栏。深橡木梁桥、浅石栏桥、石座木梁桥和深石木面桥分别使用不同的栏杆轮廓和梁柱。生成时跨水段的桥面下预留两整格船行净空，侧路从干燥平齐的岸段接入。程序沿完整桥跨安排灯位，石灯优先使用已有石柱和柱帽。柱帽为半砖时，放灯前补成同材质双层半砖。

## `sect:roads/road_joint`

`roads/road_joint_1` 至 `roads/road_joint_4`。

> 7×1。路面 y=2，南北走向。保持五格通行面与两侧栏杆，给短接缝配不同的石栏和端石。

## `sect:roads/bridge_joint`

`roads/bridges/bridge_joint_1` 至 `roads/bridges/bridge_joint_4`。

> 7×1。桥面 y=2，南北走向。保持五格通行面与两侧护栏，按对应长桥的编号配对铺面和护栏。

## `sect:roads/stairs`

`roads/slopes/stairs_1` 至 `roads/slopes/stairs_4`。

> 7×1。y=2 的中央五格为向北升高的楼梯，外侧为栏杆。用不同石材和线脚做山道台阶变种，保持高差与朝向。

## `sect:roads/ramp`

`roads/slopes/ramp_1` 至 `roads/slopes/ramp_4`。

> 7×1。中间五格在 y=2 放磨制安山岩下半砖，接在 1∶2 坡道高侧的第一排。外侧保留原来的低栏，半砖上方留出通行净空。

## `sect:sect/wing`

`sect/halls/library_1` 至 `sect/halls/library_4`、`sect/halls/alchemy_house_1` 至 `sect/halls/alchemy_house_4`、`sect/courtyards/training_yard_1` 至 `sect/courtyards/training_yard_4`、`sect/gardens/herb_garden_1` 至 `sect/gardens/herb_garden_4`、`sect/residences/lodging_1` 至 `sect/residences/lodging_4`。

> 23×23。南侧 `[11,2,22]` 为 `sect:entry`。做开敞的路边小院，变化可选藏经、炼丹、演武、药圃和弟子寮。房内放对应的书架、药架或床铺，从院门铺路到内室。

## `sect:sect/district_wing`

`sect/halls/library_1` 至 `sect/halls/library_4`、`sect/halls/alchemy_house_1` 至 `sect/halls/alchemy_house_4`、`sect/courtyards/training_yard_1` 至 `sect/courtyards/training_yard_4`、`sect/gardens/herb_garden_1` 至 `sect/gardens/herb_garden_4`、`sect/residences/lodging_1` 至 `sect/residences/lodging_4`。

> 23×23。入口同 `wing`。做适合大宗门横街的别院，通过小山门步行进入。用月窗、床榻、储物桶或书案体现功能，留出回廊净空。

## `sect:roads/streets`

`roads/streets/street_straight_1` 至 `roads/streets/street_straight_4`、`roads/streets/street_corner_1` 至 `roads/streets/street_corner_4`、`roads/streets/street_junction_1` 至 `roads/streets/street_junction_4`。

> 入口名为 `sect:street_entry`，南侧正中，位于 y=2。直路为 9×19，转角和丁字或十字路口为 23×23。续接口使用 `target=sect:street_entry`、`pool=sect:roads/streets`，院门接口使用 `target=sect:entry`、`pool=sect:sect/wing`。保持到出口有一条连续石路，续接口用较低优先级，侧院用较高优先级。

## `sect:roads/district_streets`

`roads/streets/district_street_1` 至 `roads/streets/district_street_4`。

> 8×23。南侧 `[4,2,22]` 为 `sect:street_entry`，西侧 `[0,2,6]` 连 `district_wing`。靠院侧从路基铺到铺面，形成连续的平滑石收边。沿街布置花盆、石凳或矮灯，院门前留五格宽的通道。

## `sect:roads/terminators`

`roads/terminator_1` 至 `roads/terminator_4`。

> 7×7。南侧 `[3,2,6]` 为 `sect:street_entry`。做影壁、端景莲池、石灯或植栽作为收口，留出可转身的前坪。

重檐主殿使用 `sect/main_court/great_hall_1`、`_2`、`_4`，按种子与落点确定首选。单檐厅 `sect/main_court/side_hall_1` 只用作主院配殿，排在后院和祖师殿之后。若净空、占地或整形预算不足，该位置改试静修亭。

大型宗门后院和祖师殿分别使用独立模板 `sect/main_court/rear_garden_1..4`、`sect/main_court/ancestral_hall_1..4`。后院沿用花园、莲池、小亭、石庭四种布局，祖师殿沿用祖祠院的四种殿堂。两组均保留南侧中央 y=2 的门槛、前方三格净空与开放边界。

路边歇脚亭、茶棚、石龛位于 `sect/roadside/wayside_pavilion_1..4`、`sect/roadside/tea_shelter_1..4`、`sect/roadside/stone_shrine_1..4`。占地从 7×5 至 11×9，门槛在南边正中 y=2，与路肩同高。亭子有坐凳或书案，茶棚有茶台与备水处，石龛可配烛台、小钟或净水钵。入口中央三格宽、三格高的范围留空。

## 县城临街地块

民居、商铺和作坊分别使用 `city/house`、`city/shop`、`city/workshop` 池，各有 1 至 8 号模板。地块宽深均为 13，南侧接口位于 `[6,2,12]`。宋式木门锚点位于 y=4，门槛在 y=2，进门前留三格净高。5 至 8 号使用群青灰瓦或黑瓦，正脊沿街或垂直于街面。铺面带布篷和货柜，作坊留三扇门，民居设卧榻和书茶桌。
