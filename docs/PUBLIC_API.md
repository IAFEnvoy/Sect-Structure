# Sect 服务端地理 API

适用 Minecraft 26.1.2、Java 25。入口 `com.iafenvoy.mxt.sect.api.SectApi`。`ContinentId`、`AtlasName` 沿用 `com.iafenvoy.mxt.sect.atlas`；其余返回模型在 `api` 包。不要调用生成器内部接口。把构建产物放入调用方 `libs/`，在 NeoForge 开发项目使用：

```groovy
dependencies { implementation files('libs/sect-1.0-beta.4.jar') }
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
|`continent(ContinentId id)`、`continentName(ContinentId id)`|O<ContinentInfo>、O<AtlasName>|中心、界域数、包络 reach、landScale；首次命名会检查邻陆重名，不扫描聚落|
|`domains(ContinentId id)`|F<List<DomainInfo>>|按图册索引顺序一次取全名、主题、代表中心与等面积半径（格）|
|`domain(DomainId id)`、`domainName(DomainId id)`|F<O<DomainInfo>>、F<O<AtlasName>>|共用整陆界域资料|
|`sects(ContinentId id)`、`sects(DomainId id)`|F<List<SectInfo>>|大陆主宗门，后者按快照位置精确筛选，无域不入选|
|`sect(ContinentId c,SectInfo.Id id)`、`sectName(ContinentId c,SectInfo.Id id)`|F<O<SectInfo>>、F<O<AtlasName>>|只查指定大陆，不扫描世界|
|`countyName(ChunkPos root)`、`villageName(ChunkPos root)`|O<AtlasName>|已知结构起点的舆图名称，不证明聚落存在|
|`invalidate()`|void|丢弃运行时服务，见回档流程|

不支持的世界返回空值或空列表。过期布局、跨维度或无效大陆不会触发规划。地理查询不请求区块、实体或整幅地图。冷启动的界域划分需要排水和地貌计算，不能把同步视为恒定低成本；常用已加载区域优先 `domainAt`，远处用 `locationAtAsync`。宗门预测、界域资料、批量筛选均使用异步接口，但读取存档、保留宗门名及组装快照仍在主线程，不能每 tick 重取名册。不要在 tick `get()` 或 `join()`。命中缓存可能立即完成；普通成功回调由服务端完成，延后注册回调则可能在注册线程执行。操作世界显式指定服务器执行器并重新检查玩家及世界生命周期。取消、关闭、队列满与计算失败应处理异常，不能当作空名册。

## 身份与边界

- `ContinentId(x,z,layout,dimension)` 是大陆网格坐标，不是方块坐标。主世界必须带 `Level.OVERWORLD`，二参数构造默认是灵域。`DomainId(continent,index)` 为从零开始的真实界域编号，构造和 Codec 拒绝负数，实际范围由查询校验。中心不是 ID，半径不是边界，重复主题不会合并。`DomainTheme.CODEC` 值为 `temperate`、`frozen`、`desert`、`forbidden`，禁止使用 ordinal。
- 二者均有 `CODEC` 和 `STREAM_CODEC`。持久化示例：`var json = DomainId.CODEC.encodeStart(JsonOps.INSTANCE, id).getOrThrow(); var restored = DomainId.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();`，`JsonOps` 来自 `com.mojang.serialization`。不可信数据应处理 DataResult 错误。宗门存储 `ContinentId.CODEC` 与 `SectInfo.Id.CODEC` 两字段，后者仍为结构标识和起点区块。引用还须按存档隔离；Seed、生成设置、生成算法或布局版本改变需重新验证，不能跨世界当全局 UUID。
- 精确位置用 `LocationInfo.continent()`，不要把旧 `continentAt` 与精确界域拼接。例：-1 对齐到 -4。`zone()` 是原始地形分区序列化名。`mainland` 表示本土地形网格，河湖可能仍有域；封闭水盆可无域。岛屿有大陆、无域。近海有大陆、无域；远海和无尽海不归属可制图大陆，仍可能有板块。`ocean` 与 `inlandWater` 区分海洋和淡水。无域时主题也为空。精确列是规划地理，不是玩家改造后的方块或实体归属。Y 不参与。
- 宗门只返回主起点。`PLANNED` 是预测或已核对的规划，`GENERATED` 是存档调查已观察到有效起点，不保证建筑完好。位置修正不改起点 ID。唯一原规划与同根小型记录可对照时，`tier()` 保留原等级，`size()` 返回 SMALL，`fallback()` 表示可识别的降级；名称仍取地图实际结构的保留名。旧小型结构引用可按同根重查。存档未记录施工路径，无法证明同级小型回退或恢复缺失的原规划；`false` 不证明从未回退。预测被否决会消失，不代表剧情灭亡。没有可靠的首次生成/回档区分事件，当前不发布此类通知。
- 名称用 `AtlasName.localized("zh_cn")` 或指定玩家语言，缺失时沿用舆图回退规则；不要在逻辑端推断客户端语言。完整主题序列参与界域命名，宗门查询可能写入现有名称预留 SavedData。文本不是键，资源变化不重抽已预留词条。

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
