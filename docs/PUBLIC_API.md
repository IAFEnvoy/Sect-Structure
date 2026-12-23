# Sect 服务端地理 API

适用 Minecraft 26.1.2、Java 25。入口 `com.iafenvoy.mxt.sect.api.SectApi`。`ContinentId` 在 `com.iafenvoy.mxt.sect.atlas`，`LocalizedName` 在 `com.iafenvoy.saturn.data.naming`；其余返回模型在 `api` 包。不要调用生成器内部接口。先在 Saturn 根目录运行 `./gradlew publishToMavenLocal`，再把 Sect 构建产物放入调用方 `libs/`，在 NeoForge 开发项目使用：

```groovy
repositories { mavenLocal() }
dependencies {
    implementation files('libs/sect-1.0.1.jar')
    implementation('com.iafenvoy.saturn:saturn:1.6.1') { transitive = false }
}
```

另在模组元数据声明对 `sect` 的运行依赖，安装 Sect 和所需依赖，不要打包第二份 Sect。请使用包含本 API 的构建，同版本旧 JAR 可能没有这些方法。

## 调用契约

所有入口均从逻辑服务端主线程发起。以下省略共同的第一个参数 `ServerLevel level`，`F<T>` 表示 `CompletableFuture<T>`，`O<T>` 表示 `Optional<T>`。

|方法|结果|成本与语义|
|---|---|---|
|`supports()`|boolean|当前挂载的 Sect 生成器及噪声路由，不按维度名称判断|
|`continentAt(int x,int z)`|O<ContinentId>|旧舆图归属，坐标分别向下取 4 的倍数|
|`plateAt(int x,int z)`|O<ContinentId>|精确 Voronoi 板块，不采样高度|
|`domainAt(int x,int z)`、`domainAt(BlockPos pos)`|O<DomainId>|精确最终网格，不求完整地形列；冷网格可能很慢|
|`locationAt(int x,int z)`、`locationAt(BlockPos pos)`|O<LocationInfo>|精确地形列，含水系；不要在 tick 扫描未知区域|
|`locationAtAsync(int x,int z)`|F<O<LocationInfo>>|未知区域首选，使用独立缓存|
|`continent(ContinentId id)`、`continentName(ContinentId id)`|O<ContinentInfo>、O<LocalizedName>|中心、界域数、包络 reach、landScale；首次命名会检查邻陆重名，不扫描聚落|
|`domains(ContinentId id)`|F<List<DomainInfo>>|按图册索引顺序一次取全名、主题、代表中心与等面积半径（格）|
|`domain(DomainId id)`、`domainName(DomainId id)`|F<O<DomainInfo>>、F<O<LocalizedName>>|共用整陆界域资料|
|`sects(ContinentId id)`、`sects(DomainId id)`|F<List<SectInfo>>|大陆主宗门，后者按快照位置精确筛选，无域不入选|
|`sect(ContinentId c,SectInfo.Id id)`、`sectName(ContinentId c,SectInfo.Id id)`|F<O<SectInfo>>、F<O<LocalizedName>>|只查指定大陆，不扫描世界|
|`countyName(ChunkPos root)`、`villageName(ChunkPos root)`|O<LocalizedName>|已知结构起点的舆图名称，不证明聚落存在|
|`invalidate()`|void|丢弃运行时服务，见回档流程|

不支持的世界返回空值或空列表。过期布局、跨维度或无效大陆不会触发规划。地理查询不请求区块、实体或整幅地图。冷启动的界域划分需要排水和地貌计算，不能把同步视为恒定低成本；常用已加载区域优先 `domainAt`，远处用 `locationAtAsync`。宗门预测、界域资料、批量筛选均使用异步接口，但读取存档、保留宗门名及组装快照仍在主线程，不能每 tick 重取名册。不要在 tick `get()` 或 `join()`。命中缓存可能立即完成；普通成功回调由服务端完成，延后注册回调则可能在注册线程执行。操作世界显式指定服务器执行器并重新检查玩家及世界生命周期。取消、关闭、队列满与计算失败应处理异常，不能当作空名册。

## 身份与边界

- `ContinentId(x,z,layout,dimension)` 是大陆网格坐标，不是方块坐标。主世界必须带 `Level.OVERWORLD`，二参数构造默认是灵域。`DomainId(continent,index)` 为从零开始的真实界域编号，构造和 Codec 拒绝负数，实际范围由查询校验。中心不是 ID，半径不是边界，重复主题不会合并。`DomainTheme.CODEC` 值为 `temperate`、`frozen`、`desert`、`forbidden`，禁止使用 ordinal。
- 二者均有 `CODEC` 和 `STREAM_CODEC`。持久化示例：`var json = DomainId.CODEC.encodeStart(JsonOps.INSTANCE, id).getOrThrow(); var restored = DomainId.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();`，`JsonOps` 来自 `com.mojang.serialization`。不可信数据应处理 DataResult 错误。宗门存储 `ContinentId.CODEC` 与 `SectInfo.Id.CODEC` 两字段，后者仍为结构标识和起点区块。引用还须按存档隔离；Seed、生成设置、生成算法或布局版本改变需重新验证，不能跨世界当全局 UUID。
- 精确位置用 `LocationInfo.continent()`，不要把旧 `continentAt` 与精确界域拼接。例：-1 对齐到 -4。`zone()` 是原始地形分区序列化名。`mainland` 表示本土地形网格，河湖可能仍有域；封闭水盆可无域。岛屿有大陆、无域。近海有大陆、无域；远海和无尽海不归属可制图大陆，仍可能有板块。`ocean` 与 `inlandWater` 区分海洋和淡水。无域时主题也为空。精确列是规划地理，不是玩家改造后的方块或实体归属。Y 不参与。
- 宗门只返回主起点。`PLANNED` 是预测或已核对的规划，`GENERATED` 是存档调查已观察到有效起点，不保证建筑完好。位置修正不改起点 ID。唯一原规划与同根小型记录可对照时，`tier()` 保留原等级，`size()` 返回 SMALL，`fallback()` 表示可识别的降级；名称仍取地图实际结构的保留名。旧小型结构引用可按同根重查。存档未记录施工路径，无法证明同级小型回退或恢复缺失的原规划；`false` 不证明从未回退。预测被否决会消失，不代表剧情灭亡。没有可靠的首次生成/回档区分事件，当前不发布此类通知。
- 名称用 `LocalizedName.localized("zh_cn")` 或指定玩家语言，缺失时沿用舆图回退规则；不要在逻辑端推断客户端语言。完整主题序列参与界域命名，宗门查询可能写入现有名称预留 SavedData。文本不是键，资源变化不重抽已预留词条。

## 缓存和原地回档

运行服务按 ServerLevel 实例隔离。每世界界域布局 64、大陆宗门预测 16；布局、异步坐标、筛选、预测各最多 32 个不同在途请求，相同目标共享在途工作（筛选还比较快照）。服务端名称缓存按资源管理器更替重建，大陆名上限 2048、界域名 128 组。资源管理器原位不变时主动失效。纯地理计划和磁盘底图不是探索进度；同输入可复用。改变种子、生成设置或注册表应正常重建世界。

关服与卸载自动清理。Rewind 等原地恢复方需暂停调查与调用方任务、停止旧世界写入，在主线程对受影响的各旧 level 调用 `SectApi.invalidate(level)`，恢复并重新绑定原版 SavedDataStorage、区块与玩家后，对当前 level 再调用一次，然后重新查询并重开地图。失效会取消待处理请求、关闭舆图和板块工作线程、清理运行时调查和名称缓存；旧回调按服务实例或代次丢弃。调用方也需丢弃已完成快照和自己排队的旧回调。失效不是磁盘恢复或等待全部 I/O 结束的屏障，不会清空 Minecraft 自身的 SavedData 缓存。若回档方只换磁盘文件而未恢复内存存档，必须重启。无 Rewind 硬依赖或自动钩子，尚未验证整合包原地恢复。

## 玩家所在大陆、界域与宗门

这里查询玩家发起时所在界域的宗门，并非判断玩家进入了某个建筑；无界域时不扩大为全大陆。示例返回 future，调用方负责失败处理与回档时取消自己的后续逻辑。

```java
import com.iafenvoy.mxt.sect.api.SectApi;
import com.iafenvoy.mxt.sect.api.SectInfo;
import net.minecraft.server.level.ServerPlayer;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class PlayerGeography {
    public static CompletableFuture<List<SectInfo>> query(ServerPlayer player) {
        var level = player.level();
        var server = level.getServer();
        var pos = player.blockPosition();
        if (!SectApi.supports(level)) return CompletableFuture.completedFuture(List.of());
        return SectApi.locationAtAsync(level, pos.getX(), pos.getZ()).thenComposeAsync(result -> {
            if (result.isEmpty() || player.level() != level || player.isRemoved())
                return CompletableFuture.completedFuture(List.of());
            var location = result.get();
            location.continent().flatMap(c -> SectApi.continentName(level, c))
                    .ifPresent(n -> System.out.println(n.localized("zh_cn")));
            if (location.domain().isEmpty()) return CompletableFuture.completedFuture(List.of());
            var id = location.domain().get();
            return SectApi.domainName(level, id).thenCombine(SectApi.sects(level, id), (name, sects) -> {
                name.ifPresent(n -> System.out.println(n.localized("zh_cn")));
                for (var sect : sects) System.out.println(sect.name().localized("zh_cn") + " " + sect.status());
                return sects;
            });
        }, server);
    }
}
```


## 外部山门状态与废弃建筑

适用于含 `SectSiteId` 的 Sect 1.0 构建，Minecraft 26.1.2 / NeoForge 26.1.2.130 / JDK 25。使用 `com.iafenvoy.mxt.sect.api` 包。选择**服务端发布快照**而不是注册生成线程回调。无需存在任何外部模组。普通生成、选址和预测不引用外部历史。

### 身份和状态

- `SectSiteId(ContinentId continent, SectInfo.Id start)`，提供 `CODEC` 和 `static SectSiteId of(SectInfo info)`。使用预测主起点与原结构 ID，不能用分区起点、建筑中心、名称或外部宗派身份代替。存档维度、布局和大陆格由 `ContinentId` 提供。只在同一存档及生成规则内复用。
- `SectSiteState.DEFAULT` 走当前默认行为，`OCCUPIED` 是正常建筑，`ABANDONED` 使用废弃外观。没有随机废弃。状态代表当前逻辑用途，绝不是已经落地的方块状态。
- `SectSiteAppearance(SectSiteState state, Optional<LocalizedName> displayName, Optional<Identifier> appearanceProfile, long decorationSeed)` 不可变。`SectSiteAppearance.DEFAULT` 不覆盖名称。显示名必须符合 `LocalizedName.CODEC`，含 `en_us`。`SectInfo.name()` 和 `SectApi.sectName` 保持原名；`siteDisplayName` 使用当前覆盖名，缺省返回原名。已有大陆舆图主宗门标记在下次发出时使用覆盖名，不主动推送全量目录；已打开的图可重新打开。未改动搜索、门匾、图标或其他界面。
- 实际降级时 `SectRetreats` 将预测的原结构 ID 带到提交阶段；优先匹配原 ID，缺失时可匹配同根的物理小型 ID。显示层按物理小型 ID 查询时可以回退到同根唯一记录；不要同时发布物理和原始两个别名。旧存档缺少原规划时无法无损还原历史。

### SectApi 静态方法

```java
void publishSites(ServerLevel level, Identifier publisher, Map<SectSiteId, SectSiteAppearance> entries)
void updateSite(ServerLevel level, Identifier publisher, SectSiteId site, SectSiteAppearance appearance)
void clearSites(ServerLevel level, Identifier publisher)
void clearSites(ServerLevel level)
SectSiteAppearance siteAppearance(ServerLevel level, SectSiteId site)
boolean isAbandoned(ServerLevel level, SectSiteId site)
LocalizedName siteDisplayName(ServerLevel level, SectInfo original)
```

所有入口在服务端主线程调用。`publishSites` 原子替换同一发布者在该世界的整张表，未提供的旧项删除。`updateSite` 保留同一发布者的其他条目。`clearSites(level, publisher)` 等价于发布空表；无发布者参数的版本清除该世界所有逻辑状态，仅供世界生命周期管理方使用。冲突时对每个 ID 按完整 `namespace:path` 字符串升序取第一项，显式 `DEFAULT` 也参与；同名发布者是同一来源，后一次替换生效。撤销单项需重新发布不含此项的表。

批量传入当前世界的主起点，错误维度、布局或非主结构会拒绝整批，不会自动勘测或验证山门是否存在。读取缺省为 `DEFAULT`。写入会复制并合并快照，开销随总条目数增长，**不要逐条循环调用 updateSite 导入整陆**。使用自己的命名空间，准备好整批数据再发布。发布失败应由调用方决定保留旧表或主动清空。

```java
import com.iafenvoy.mxt.sect.api.*;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import java.util.Map;
import java.util.Optional;

public final class SitePublisher {
    private static final Identifier SOURCE = Identifier.parse("example:history");

    public static void replace(ServerLevel level, Map<SectSiteId, SectSiteAppearance> snapshot) {
        if (SectApi.supports(level)) SectApi.publishSites(level, SOURCE, snapshot);
    }

    public static void abandon(ServerLevel level, ContinentId continent, SectInfo.Id original) {
        var id = new SectSiteId(continent, original);
        SectApi.updateSite(level, SOURCE, id, new SectSiteAppearance(SectSiteState.ABANDONED,
                Optional.empty(), Optional.of(Identifier.parse("sect:abandoned")), 41777L));
    }

    public static LocalizedName transfer(ServerLevel level, SectInfo info, LocalizedName newName) {
        SectApi.updateSite(level, SOURCE, SectSiteId.of(info), new SectSiteAppearance(
                SectSiteState.OCCUPIED, Optional.of(newName), Optional.empty(), 0L));
        return SectApi.siteDisplayName(level, info);
    }

    public static void withdraw(ServerLevel level) {
        SectApi.clearSites(level, SOURCE);
    }
}
```

### 数据包与外观

注册表 `sect:ruin_profile`。例如以下完整文件 `data/example/sect/ruin_profile/overgrown.json` 对应 `example:overgrown`，重启世界后在 `appearanceProfile` 指定它。未指定时选 `sect:abandoned`，显式指定不存在的 ID 时物理建筑按正常生成，逻辑状态不变。非法 JSON 或数值超界属于数据包加载错误，不属于运行时缺省。

```json
{
  "weathering": 0.65,
  "moss": 0.8,
  "collapse": 0.18,
  "extinguish": true,
  "timber": "minecraft:spruce_planks"
}
```

| 内置 ID | weathering | moss | collapse | extinguish |
| --- | ---: | ---: | ---: | --- |
| `sect:weathered` | 0.25 | 0.40 | 0 | true |
| `sect:abandoned` | 0.56 | 0.65 | 0.16 | true |
| `sect:ruined` | 0.85 | 0.80 | 0.38 | true |

前三项均在 0～1。`weathering` 控制候选石砖、磨制安山岩、石砖楼梯和深色橡木板的老化；`moss` 是局部苔化倾向，不代表所有方块的覆盖率。`collapse` 按世界坐标 3×4×3 格分组，仅破坏 `#sect:ruin_eaves` 中的装饰檐瓦。`extinguish` 移除模板中的原版灯笼和普通火把、替换赭黄蛙明灯、熄灭可处理的 `lit` 方块并跳过山地工程灯。`timber` 可选，默认 `minecraft:spruce_planks`，还允许 `minecraft:oak_planks` 和 `minecraft:dark_oak_planks`。不接受任意流体或容器作为替换物。

保护标签 `data/sect/tags/block/ruin_protected.json`，示例：

```json
{
  "replace": false,
  "values": ["minecraft:dark_oak_planks", "minecraft:lantern"]
}
```

同理可扩展 `data/sect/tags/block/ruin_eaves.json`，只应加入单格、非承重、非挡水的檐饰。保护优先；带 NBT、方块实体和非空流体的模板项不做替换。没有整区扫描、额外容器、战利品或 NPC 生成。施工只在 Sect 灵域生成器实际提交的主起点及大型分区启用；单独 `/place template`、其他生成器或绕过提交路径的 `/place structure` 不能用于验证。

### 生成与回档时序

1. NeoForge 26.1.2.130 中，专用服和内置服都在 `loadLevel()` 返回后才发 `ServerStartingEvent`。主世界 `LevelEvent.Load` 在 `setInitialSpawn` 之前，此后才建立其余维度并执行 `prepareLevels()`。出生区起点可能早于 `ServerStartingEvent`。主世界使用 Sect 时尤其要注意这一点。
2. Sect 在 `LevelEvent.Load` 的 `HIGHEST` 优先级绑定世界。建议外部模组在该事件普通优先级按单个 `ServerLevel` 发布**已经准备好**的初始快照。不能假设其他维度已存在。若前史要异步预测，不能在事件里阻塞等待 Sect；需提前准备输入或接受已开始生成的起点为正常建筑。后续 `ServerStartingEvent` 或异步完成后回主线程发布仅影响尚未锁定的起点。若没有有效初始快照，不能保证出生区按未完成的历史生成。
3. 预测、间距、地形和拼装不读取状态。实际提交后、写入区块前按世界生成状态对象找到只读索引，按主起点常数次查表；不读外部存档，不调外部模组，不等 Future。独立的坐标散列使用实际生成种子、维度、结构 ID、根区块和 `decorationSeed`。名称不参与。并行分区以首个成功插入的决定为准，若在生成过程中主动改表，边界取决于首次提交时机。
4. 废弃起点的 `sect:ruin` NBT 保存最终种子及配置值。正常和旧起点没有此字段，读取时不重新选外观。大型和超大型分区以 `campus_root` 共享正常或废弃决定，存于维度 SavedData `sect:campus_appearances`，每个已生成山门一个决定。只保存物理决定，不保存外部历史。标签、模板和算法仍来自当前环境；生成途中改标签或替换模板会影响剩余区块。旧版已生成部分分区但没有共享记录时，无法自动判断未生成部分，迁移前请将此类山门显式保持正常。
5. 易主、灭亡、清空发布者都不回写方块。停服与卸载清理内存。原地回档须先停止旧任务、排空生成和写入，再按上述 `invalidate` 流程恢复区块和维度 SavedData。`SectApi.invalidate` 同时重绑山门服务并清空全部发布者，完成后重新发布目标时间线。不要在外部历史任务完成后把旧时间线结果重新发布。仅恢复历史或只恢复区块均不能保证物理一致；没有自动 Rewind 钩子。

### 隔离验证

- `./gradlew.bat runGameTestServer -PsiteTests -PgameTests=sect:site_appearance -Pneo_version=26.1.2.130`：仅在显式启用时编译 `src/siteTest/java` 的测试和模拟发布器。
- `./gradlew.bat runClient -PsiteTests -Pneo_version=26.1.2.130`：仅在隔离开发档使用，允许作弊，进入使用 Sect 生成器的维度。执行 `/sectruins`，等待输出起源大陆待生成候选数量和前六个预测坐标。**先执行命令再传送**，挑选远离出生区、未生成过的候选，使用旁观模式传送到坐标上方。命令影响该大陆全部 PLANNED 条目，不是单座；实际规划可能被否决或修正，已有结构起点不会变化。退出后模拟状态不保留。
- 同种子另一新档不执行命令，对照俯视布局、檐口缺损、台阶通行、室内照明及地基。对于大型宗门先接近一侧，保存退出后不重新执行命令，从另一侧靠近检查分区接缝。正式 JAR 不包含此命令。
