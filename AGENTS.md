# Sect 仓库协作指南

## 项目入口

- 本仓库是宗门世界生成模组。使用 JDK 25 和仓库的 Gradle Wrapper。Minecraft、NeoForge 和依赖版本以 [gradle.properties](gradle.properties) 与 [build.gradle](build.gradle) 为准。
- 生成逻辑位于 [world](src/main/java/com/iafenvoy/mxt/sect/world)，原版接入点位于 [mixin](src/main/java/com/iafenvoy/mxt/sect/mixin)。物品、命令、网络载荷、配置和客户端界面分别位于 `item`、`command`、`network`、`config` 和 `screen/gui/atlas`，舆图勘测及存档位于 `atlas`。正式 NBT 放在 [structure](src/main/resources/data/sect/structure)，拼图池、选址和处理器配置放在 [worldgen 数据](src/main/resources/data/sect/worldgen)。
- 灵域地理位于 `world/dimension/geography`，结构按 `county`、`sect`、`placement` 和 `enclosure` 分包。舆图的数据模型、命名规则和存档分别位于 `atlas/model`、`atlas/naming` 和 `atlas/storage`。
- 先读对应的 [生成设计](docs/sect-worldgen-design.md) 和 [拼图池模板说明](docs/sect-pool-prompts.md)。接口、权重和启用中的模板以当前 NBT 与池 JSON 为准。[LEARNING.md](LEARNING.md) 记录已经复现的故障和验证方法。

## 工具与素材

- IDEA MCP 用于 Java 重构、启动运行配置和调试。Builder MCP 用于建模、查看方块朝向、预览拼好的结构和按需录制回放。
- Builder 每次打开一个文件，先用 `get_scene` 查看当前项目和未保存状态，再用 `open_project` 的 `path` 参数。用俯视看布局和接缝，用斜视和室内视角看屋面、门洞和照明。世界生成问题同时在隔离测试档里验证。
- 以青岚宗的白墙灰瓦、石台、朱柱和庭院尺度为参考。群青方块适合瓦顶、檐口和门窗，原版方块适合基础铺装、陈设和景观。功能建筑每类至少四种可辨认的变种，同池保持接口兼容。

## 世界生成约定

- 小型宗门从单个园林广场向多边展开，中型宗门沿拼图街网展开，最长边目标约 15 区块。大型宗门可超过 30 区块，通过确定性的分区布局随各自区块生成。大型入口用 `sect:large` 定位，`sect:large_district` 对应后续分区。
- 小型、中型和大型接引广场使用底座加五个独立抽取的拼图模块。底座负责十字主路、围墙和四边出口。四个象限放景观，中央纹样与路面齐平。共用底座的地基和高度，象限内的短接道只通向亭门、桥头等实际入口。接口坐标见 [拼图池模板说明](docs/sect-pool-prompts.md#广场景观和中央纹样)。
- 优先使用原版拼图、模板池和处理器。Java 负责选址、地形适配、道路和跨区接续等逻辑。使用 Integrated API 前核对当前依赖的实际接口。装饰处理器适合小范围材质变化和墙连接更新，拼图位置、承重和通行面由模板与生成逻辑确定。
- 道路连接以旋转后的接口和实际路面为准。先判定桥跨和岸上落脚点，再安排岔口。桥下留两格过船空间，木桥用原木桥墩。平缓坡段优先用与路面一致的半砖，较大落差检查盘山台阶、地基和临空护栏。
- 山门背面接宗门道路。门洞至少三格净高，屋顶下连续封板，灯笼固定在梁底或实心底座。检查群青两格高模型的占位、坡瓦朝向和柱梁完整性。

## 运行与验收

在仓库根目录运行需要的任务。以下命令适用于 Windows。

```powershell
.\gradlew.bat build
.\gradlew.bat runGameTestServer
.\gradlew.bat runClient
```

- 生成和模板改动先核对 NBT 路径、池引用、拼图朝向和旋转，再跑覆盖该改动的 GameTest。测试放在 [gametest](src/main/java/com/iafenvoy/mxt/sect/gametest) 的 `cultivation`、`road` 和 `structure` 子包，由 `SectGameTests` 注册。
- 用同种子新档或新生成区块确认效果。截图问题优先记录种子、坐标或起点区块以及结构 ID。建筑验证俯视、斜视和步行净空。碰撞问题同时检查存档中的结构起点和分件包围盒。
- 测试档、预览图和临时脚本放在 `build/` 或其他本地测试目录。交付时写清实际通过的检查和有待实测的项目。已验证且可复用的排查结论记入 [LEARNING.md](LEARNING.md)。
