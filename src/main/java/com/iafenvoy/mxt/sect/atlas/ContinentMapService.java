package com.iafenvoy.mxt.sect.atlas;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.hash.Hashing;
import com.google.gson.JsonElement;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.DomainId;
import com.iafenvoy.mxt.sect.api.DomainInfo;
import com.iafenvoy.mxt.sect.api.DomainTheme;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.model.*;
import com.iafenvoy.mxt.sect.atlas.storage.*;
import com.iafenvoy.mxt.sect.naming.SectNameRules;
import com.iafenvoy.mxt.sect.naming.SectNaming;
import com.iafenvoy.mxt.sect.network.payload.*;
import com.iafenvoy.mxt.sect.network.payload.AtlasRoadPreviewsS2CPayload.RoadPreview;
import com.iafenvoy.mxt.sect.registry.SectDataComponents;
import com.iafenvoy.mxt.sect.registry.SectItems;
import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.DomainLayout;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Site;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.SettlementLocateResults;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadNetwork.ForkSettings;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadPlans;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadStructure;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads.Edge;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.iafenvoy.mxt.sect.world.structure.sect.SectRetreats;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import com.mojang.serialization.JsonOps;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Object2BooleanMap;
import it.unimi.dsi.fastutil.objects.Object2BooleanOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.stats.Stats;
import net.minecraft.util.StringUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator.supports;
import static com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain.plan;

/**
 * Session and annotation state is confined to the server thread. Workers receive only the immutable
 * site and seeded plan.
 */
@EventBusSubscriber
public final class ContinentMapService {
    // Chunk load notifications can be queued before a same-instance rollback.
    private static final Cache<ServerLevel, Object> EPOCHS = CacheBuilder.newBuilder().weakKeys().build();
    private static final Map<ServerLevel, ContinentMapService> SERVICES = new IdentityHashMap<>();
    private final CultivationRealmPlan queryPlan; // confined to the single atlas worker

    private record Point(int x, int z) {
    }

    public record GeographyReading(CultivationRealmPlan.Column column, @Nullable Site plate) {
    }

    private record Filter(DomainId domain, List<SectInfo> snapshot) {
    }

    private final Map<Point, CompletableFuture<GeographyReading>> pendingPoints = new HashMap<>();
    private final Map<Filter, CompletableFuture<List<SectInfo>>> pendingFilters = new HashMap<>();
    private final Cache<ContinentId, DomainLayout> layouts = CacheBuilder.newBuilder().maximumSize(64).build();
    private final Map<ContinentId, CompletableFuture<DomainLayout>> pendingLayouts = new HashMap<>();
    private final ServerLevel level;
    private final ExecutorService worker, cartographer;
    private final CultivationRealmChunkGenerator surveyGenerator;
    private final WorldgenPriority priority;
    private final Cache<ContinentId, Ready> ready = CacheBuilder.newBuilder().maximumSize(16).build();
    private final Cache<ContinentId, PreparedSheet> sheets = CacheBuilder.newBuilder().maximumSize(16).build();
    private final Cache<CountyRoads.Link, List<AtlasRoadSegment>> roadForecasts = CacheBuilder.newBuilder().maximumSize(4096).build();
    private final Set<ContinentId> pending = new HashSet<>(), charted = new HashSet<>(), warmed = new HashSet<>();
    private final Map<ContinentId, CompletableFuture<PreparedSheet>> pendingSheets = new HashMap<>();
    private final Map<ContinentId, CompletableFuture<AtlasSettlementPlan>> pendingPlans = new HashMap<>();
    private final Map<ContinentId, Warmup> warmups = new LinkedHashMap<>();
    private final Set<UUID> retryViews = new HashSet<>(), waiting = new HashSet<>(), verifying = new HashSet<>();
    private final Map<UUID, ContinentId> readers = new HashMap<>();
    private final Map<UUID, AtlasSettlementViewC2SPayload> settlementViews = new HashMap<>();
    private final Map<UUID, LongSet> verifiedRoots = new HashMap<>();
    private final Cache<SettlementCheck, SettlementReading> checkedSites = CacheBuilder.newBuilder().maximumSize(4096).build();
    private final Object2BooleanMap<UUID> loading = new Object2BooleanOpenHashMap<>();
    private final Path dataDirectory;
    private final List<Identifier> biomeIds;
    private final String seedSuffix, surveySuffix, geographySuffix, settlementSuffix;
    private final SectDirectory sectDirectory;
    private final long seed;

    private ContinentMapService(ServerLevel level) {
        this.level = level;
        this.seed = level.getSeed();
        CultivationRealmPlan plan = plan(level);
        CultivationRealmChunkGenerator generator = (CultivationRealmChunkGenerator) level.getChunkSource().getGenerator();
        boolean fixedSeed = level.registryAccess().lookupOrThrow(Registries.LEVEL_STEM).get(Registries.levelToLevelStem(level.dimension())).map(stem -> stem.value().seedOverride().isPresent()).orElse(false);
        String effectiveSeedSuffix = "_seed_" + Long.toUnsignedString(this.seed, 16);
        this.seedSuffix = generator.salt() != 0 && !fixedSeed ? effectiveSeedSuffix : "";
        String geographySuffix = plan.atlasCacheSuffix() + (fixedSeed ? effectiveSeedSuffix : this.seedSuffix);
        this.geographySuffix = geographySuffix;
        Registry<StructureSet> sets = level.registryAccess().lookupOrThrow(SectResourceKeys.REALM_STRUCTURE_SET);
        RegistryOps<JsonElement> registryOps = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        StringBuilder rules = new StringBuilder().append(generator.countyRoadMaxDistance()).append('/')
                .append(generator.countyRoadCandidateLimit()).append('/').append(generator.countyBridgeMaxLength())
                .append('/').append(plan.sectClusterMaxSize());
        if (!generator.countyRoadForks().equals(ForkSettings.DEFAULT))
            rules.append('/').append(generator.countyRoadForks());
        for (String layout : List.of("county", "small", "medium", "large", "large_district", "enormous", "enormous_district"))
            sets.get(ResourceKey.create(SectResourceKeys.REALM_STRUCTURE_SET, Sect.id(layout))).flatMap(set -> StructureSet.DIRECT_CODEC.encodeStart(registryOps, set.value()).result()).ifPresent(json -> rules.append('/').append(json));
        this.settlementSuffix = geographySuffix + "_" + Hashing.sha256().hashString(rules, StandardCharsets.UTF_8).toString().substring(0, 16);
        this.queryPlan = plan.independentSurvey();
        this.priority = generator.priority();
        this.worker = this.priority.atlasWorker("Sect atlas");
        this.cartographer = this.priority.atlasWorker("Sect atlas raster");
        this.surveyGenerator = generator.forRoadPlanning();
        this.sectDirectory = new SectDirectory(level, plan, this.surveyGenerator.sectForecast(level.registryAccess(), level.getChunkSource().getGeneratorState()), this.worker, geographySuffix, this.seedSuffix);
        CultivationRealmBiomeSource source = generator.getBiomeSource();
        this.biomeIds = source.biomeIds();
        String biomeSuffix = source.hasBiomeOverrides() ? "_" + Hashing.sha256().hashString(this.biomeIds.toString(), StandardCharsets.UTF_8).toString().substring(0, 24) : "";
        this.surveySuffix = geographySuffix + biomeSuffix;
        this.dataDirectory = DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT)).resolve("data");
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        for (ContinentMapService service : SERVICES.values()) {
            if (service.level.getServer() != p.level().getServer()) continue;
            service.closeReader(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (ServerLevel level : List.copyOf(SERVICES.keySet())) {
            if (level.getServer() != event.getServer()) continue;
            invalidate(level);
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) invalidate(level);
    }

    public static void invalidate(ServerLevel level) {
        EPOCHS.put(level, new Object());
        PlateMapService.invalidate(level);
        SectNaming.invalidate(level);
        ContinentMapService service = SERVICES.remove(level);
        if (service == null) return;
        service.worker.shutdownNow();
        service.cartographer.shutdownNow();
        CountyRoadPlans.close(level.getChunkSource().getGeneratorState());
        service.sectDirectory.stop();
        cancel(service.pendingPoints);
        cancel(service.pendingFilters);
        cancel(service.pendingLayouts);
        cancel(service.pendingSheets);
        cancel(service.pendingPlans);
    }

    private static void cancel(Map<?, ? extends CompletableFuture<?>> pending) {
        List<? extends CompletableFuture<?>> requests = List.copyOf(pending.values());
        pending.clear();
        requests.forEach(future -> future.cancel(false));
    }

    public static CompletableFuture<List<DomainInfo>> domains(ServerLevel level, Site site) {
        ContinentMapService atlas = service(level);
        ContinentId id = ContinentId.of(site, level.dimension());
        return atlas.layout(id, site).thenApply(layout -> {
            if (SERVICES.get(level) != atlas) throw new CancellationException();
            List<LocalizedName> names = SectNaming.get(level).domains(atlas.seed, id, layout.themes());
            return IntStream.range(0, names.size()).mapToObj(i -> {
                CultivationRealmPlan.DomainCenter center = layout.centers().get(i);
                return new DomainInfo(new DomainId(id, i), names.get(i), DomainTheme.valueOf(layout.themes().get(i).name()),
                        center.x(), center.z(), center.radius());
            }).toList();
        });
    }

    private CompletableFuture<DomainLayout> layout(ContinentId id, Site site) {
        DomainLayout cached = this.layouts.getIfPresent(id);
        if (cached != null) return CompletableFuture.completedFuture(cached);
        return this.submit(this.pendingLayouts, id, () -> this.queryPlan.domainLayout(site))
                .thenApply(value -> {
                    this.layouts.put(id, value);
                    return value;
                });
    }

    public static CompletableFuture<GeographyReading> column(ServerLevel level, int x, int z) {
        ContinentMapService atlas = service(level);
        return atlas.submit(atlas.pendingPoints, new Point(x, z), () ->
                new GeographyReading(atlas.queryPlan.sample(x, z), atlas.queryPlan.plateAt(x, z))).copy();
    }

    public static CompletableFuture<List<SectInfo>> inDomain(ServerLevel level, DomainId domain) {
        ContinentMapService atlas = service(level);
        return sects(level, domain.continent()).thenCompose(entries -> {
            if (SERVICES.get(level) != atlas) throw new CancellationException();
            if (entries.isEmpty()) return CompletableFuture.completedFuture(List.of());
            return atlas.submit(atlas.pendingFilters, new Filter(domain, entries), () -> entries.stream().filter(entry -> {
                int x = entry.position().getX(), z = entry.position().getZ();
                if (atlas.queryPlan.domainIndexAt(x, z) != domain.index()) return false;
                Site site = atlas.queryPlan.siteAt(x, z);
                return site != null && site.gridX() == domain.continent().x() && site.gridZ() == domain.continent().z();
            }).toList());
        });
    }

    private <K, V> CompletableFuture<V> submit(Map<K, CompletableFuture<V>> pending, K key,
                                               Supplier<V> work) {
        CompletableFuture<V> running = pending.get(key);
        if (running != null) return running;
        if (pending.size() >= 32)
            return CompletableFuture.failedFuture(new RejectedExecutionException("Geography queue full"));
        CompletableFuture<V> result = new CompletableFuture<>();
        pending.put(key, result);
        MinecraftServer server = this.level.getServer();
        CompletableFuture.supplyAsync(() -> {
            WorldgenPriority.checkpoint();
            return work.get();
        }, this.worker).whenComplete((value, failure) -> server.execute(() -> {
            if (pending.remove(key) != result) return;
            if (failure != null) result.completeExceptionally(failure);
            else result.complete(value);
        }));
        return result;
    }

    private static ContinentMapService service(ServerLevel level) {
        return SERVICES.computeIfAbsent(level, ContinentMapService::new);
    }

    public static Set<ChunkPos> surveyedStructureRoots(ServerLevel level, Site site, boolean sects, boolean counties) {
        ContinentMapService atlas = service(level);
        ContinentId id = ContinentId.of(site, level.dimension());
        Set<ChunkPos> roots = new HashSet<>();
        if (sects) {
            AtlasSectSurvey survey = level.getDataStorage().get(AtlasSectSurvey.type(id, atlas.geographySuffix));
            if (survey != null) survey.readings().forEach((root, starts) -> {
                if (starts.stream().anyMatch(start -> !start.district()))
                    roots.add(ChunkPos.unpack(root));
            });
        }
        if (counties) {
            AtlasInfrastructure survey = level.getDataStorage().get(AtlasInfrastructure.type(id, atlas.geographySuffix));
            if (survey != null) for (AtlasInfrastructure.Reading reading : survey.readings())
                if (reading.county().isPresent()) roots.add(ChunkPos.unpack(reading.root()));
        }
        return roots;
    }

    public static SettlementLocateResults settlementLocateResults(ServerLevel level, Site site) {
        ContinentMapService atlas = service(level);
        String rules = atlas.biomeIds + "/" + SectRetreats.PLACEMENT_VERSION + "/" + CountyRoads.PLAN_VERSION;
        String suffix = atlas.settlementSuffix + "_" + Hashing.sha256().hashString(rules, StandardCharsets.UTF_8).toString().substring(0, 16);
        return level.getDataStorage().computeIfAbsent(SettlementLocateResults.type(ContinentId.of(site, level.dimension()), suffix));
    }

    private static @Nullable Site nearbyContinent(ServerPlayer player, CultivationRealmPlan plan) {
        return nearbyContinent(player.getBlockX(), player.getBlockZ(), plan);
    }

    public static @Nullable Site nearbyContinent(int blockX, int blockZ, CultivationRealmPlan plan) {
        int x = QuartPos.toBlock(QuartPos.fromBlock(blockX));
        int z = QuartPos.toBlock(QuartPos.fromBlock(blockZ));
        return plan.chartableAt(x, z);
    }

    public static Optional<ContinentId> continentAt(ServerLevel level, int x, int z) {
        if (!supports(level)) return Optional.empty();
        return Optional.ofNullable(nearbyContinent(x, z, plan(level))).map(site -> ContinentId.of(site, level.dimension()));
    }

    public static CompletableFuture<List<SectInfo>> sects(ServerLevel level, ContinentId id) {
        if (!supports(level) || !id.dimension().equals(level.dimension()))
            return CompletableFuture.completedFuture(List.of());
        if (!level.getServer().isSameThread())
            throw new IllegalStateException("Sect queries must start on the server thread");
        if (!id.withinWorldGrid()) return CompletableFuture.completedFuture(List.of());
        Site site = plan(level).siteInWorld(id.x(), id.z());
        if (site == null) return CompletableFuture.completedFuture(List.of());
        ContinentMapService atlas = service(level);
        AtlasSettlementPlan saved = atlas.savedPlan(id);
        if (saved != null)
            return CompletableFuture.completedFuture(atlas.sectDirectory.publicSnapshot(id, saved.displayedSects(), saved.plan().sects()));
        Ready known = atlas.ready.getIfPresent(id);
        CompletableFuture<List<SectForecast.Candidate>> pending = known == null ? atlas.sectDirectory.request(site) : CompletableFuture.completedFuture(known.predicted);
        return pending.thenApply(predicted -> {
            if (SERVICES.get(level) != atlas) throw new CancellationException();
            AtlasSettlementPlan latest = atlas.savedPlan(id);
            return atlas.sectDirectory.publicSnapshot(id, latest == null ? predicted : latest.displayedSects(),
                    latest == null ? predicted : latest.plan().sects());
        });
    }

    public static void use(ServerPlayer p, ItemStack stack) {
        ContinentId id = stack.get(SectDataComponents.CONTINENT);
        MinecraftServer server = p.level().getServer();
        ServerLevel level = id == null ? p.level() : server.getLevel(id.dimension());
        if (!supports(level)) {
            message(p, id == null ? "unbound" : "failed");
            return;
        }
        if (id != null && !id.withinWorldGrid()) {
            message(p, "missing");
            return;
        }
        CultivationRealmPlan plan = plan(level);
        Site site = id == null ? nearbyContinent(p, plan) : plan.siteInWorld(id.x(), id.z());
        if (site == null) {
            message(p, id == null ? "no_continent" : "missing");
            return;
        }
        ContinentMapService service = service(level);
        if (id == null) {
            ContinentId bound = ContinentId.of(site, level.dimension());
            stack.set(SectDataComponents.CONTINENT, bound);
            service.nameChart(stack, bound, plan);
            p.awardStat(Stats.ITEM_USED.get(stack.getItem()));
            level.playSound(null, p, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, p.getSoundSource(), 1.0F, 1.0F);
            message(p, "draw_started");
            return;
        }
        for (ContinentMapService other : SERVICES.values())
            if (other != service && other.level.getServer() == server)
                other.closeReader(p.getUUID());
        service.nameChart(stack, id, plan);
        service.readers.put(p.getUUID(), id);
        service.waiting.add(p.getUUID());
        Ready cached = service.ready.getIfPresent(id);
        if (cached != null) service.deliver(level, p, cached);
        else if (service.request(level, plan, site)) message(p, "drawing");
        else {
            close(p, id);
            message(p, "busy");
        }
    }

    private void nameChart(ItemStack stack, ContinentId id, CultivationRealmPlan plan) {
        LocalizedName name = SectNaming.get(this.level).continent(this.seed, this.level.dimension().identifier(), id, plan);
        stack.set(SectDataComponents.ATLAS_NAME, name);
    }

    private CompletableFuture<AtlasSettlementPlan> prepareSettlements(ContinentId id, Site site) {
        SavedDataType<AtlasSettlementPlan> type = AtlasSettlementPlan.type(id, this.settlementSuffix);
        AtlasSettlementPlan saved = this.level.getDataStorage().get(type);
        boolean currentSects = saved != null && saved.plan().sectPlacementVersion() == SectRetreats.PLACEMENT_VERSION;
        if (currentSects && saved.plan().roadVersion() == CountyRoads.PLAN_VERSION)
            return CompletableFuture.completedFuture(saved);
        CompletableFuture<AtlasSettlementPlan> existing = this.pendingPlans.get(id);
        if (existing != null) return existing;
        MinecraftServer server = this.level.getServer();
        ServerChunkCache chunks = this.level.getChunkSource();
        RegistryAccess registries = this.level.registryAccess();
        ChunkGeneratorStructureState state = chunks.getGeneratorState();
        boolean structures = this.level.structureManager().shouldGenerateStructures();
        CompletableFuture<AtlasSettlementPlan> result = new CompletableFuture<>();
        this.pendingPlans.put(id, result);
        CompletableFuture<List<SectForecast.Candidate>> sects = currentSects ? CompletableFuture.completedFuture(saved.plan().sects()) : this.sectDirectory.request(site);
        LevelHeightAccessor height = LevelHeightAccessor.create(this.level.getMinY(), this.level.getHeight());
        StructureTemplateManager templates = this.level.getStructureManager();
        sects.thenApplyAsync(entries -> {
            WorldgenPriority.checkpoint();
            CountyRoads.Preview roads = structures ? CountyRoadPlans.gateForecast(this.surveyGenerator, registries, state, height, templates, site) : CountyRoads.Preview.EMPTY;
            return new AtlasSettlementPlan.Plan(entries, roads, CountyRoads.PLAN_VERSION, SectRetreats.PLACEMENT_VERSION);
        }, this.worker).whenComplete((forecast, failure) -> server.execute(() -> {
            this.pendingPlans.remove(id);
            if (failure != null) {
                result.completeExceptionally(failure);
                return;
            }
            if (SERVICES.get(this.level) != this) {
                result.cancel(false);
                return;
            }
            AtlasSettlementPlan data = saved == null ? AtlasSettlementPlan.create(forecast) : saved;
            if (saved == null) this.level.getDataStorage().set(type, data);
            else data.refresh(forecast);
            result.complete(data);
        }));
        return result;
    }

    private @Nullable AtlasSettlementPlan savedPlan(ContinentId id) {
        return this.level.getDataStorage().get(AtlasSettlementPlan.type(id, this.settlementSuffix));
    }

    private CompletableFuture<PreparedSheet> prepareSheet(ContinentId id, CultivationRealmPlan plan, Site site) {
        PreparedSheet cached = this.sheets.getIfPresent(id);
        if (cached != null) return CompletableFuture.completedFuture(cached);
        CompletableFuture<PreparedSheet> existing = this.pendingSheets.get(id);
        if (existing != null) return existing;
        MinecraftServer server = this.level.getServer();
        CompletableFuture<PreparedSheet> result = new CompletableFuture<>();
        this.pendingSheets.put(id, result);
        CompletableFuture.supplyAsync(() -> {
            try {
                WorldgenPriority.checkpoint();
                CultivationRealmPlan survey = plan.independentSurvey();
                AtlasSheetStore.Raster raster = AtlasSheetStore.loadOrDraw(this.dataDirectory, id, this.geographySuffix, survey, site);
                return new PreparedSheet(id, site, raster, this.neighbors(survey, site));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, this.cartographer).whenComplete((sheet, failure) -> server.execute(() -> {
            if (this.pendingSheets.remove(id) != result) return;
            if (failure != null) {
                result.completeExceptionally(failure);
                return;
            }
            this.sheets.put(id, sheet);
            this.charted.add(id);
            result.complete(sheet);
        }));
        return result;
    }

    private boolean request(ServerLevel level, CultivationRealmPlan plan, Site site) {
        ContinentId id = ContinentId.of(site, level.dimension());
        if (this.ready.getIfPresent(id) != null || this.pending.contains(id)) return true;
        if (this.pending.size() >= 32) return false;
        this.pending.add(id);
        MinecraftServer server = level.getServer();
        CompletableFuture<PreparedSheet> sheet = this.prepareSheet(id, plan, site);
        CompletableFuture<AtlasSettlementPlan> settlements = this.prepareSettlements(id, site);
        sheet.thenAccept(map -> server.execute(() -> {
            if (SERVICES.get(level) != this || settlements.isDone()) return;
            for (UUID uuid : List.copyOf(this.waiting)) {
                if (!id.equals(this.readers.get(uuid))) continue;
                ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                if (player != null && holds(player, id)) {
                    this.sendSheet(player, map);
                    this.loading(player, id, true);
                }
            }
        }));
        sheet.thenCombine(settlements, (map, forecast) -> new Ready(map, forecast.plan().sects(), forecast.plan().infrastructure())).whenComplete((result, failure) -> server.execute(() -> {
            if (SERVICES.get(level) != this) return;
            this.pending.remove(id);
            if (failure == null) this.ready.put(id, result);
            else Sect.LOGGER.error("Unable to prepare atlas {}", id, failure);
            for (UUID uuid : List.copyOf(this.waiting)) {
                if (!id.equals(this.readers.get(uuid))) continue;
                ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                if (player == null) continue;
                if (failure == null && holds(player, id)) this.deliver(level, player, result);
                else {
                    close(player, id);
                    if (failure != null) {
                        PacketDistributor.sendToPlayer(player, new AtlasLoadingS2CPayload(id, false));
                        message(player, "failed");
                    }
                }
            }
        }));
        return true;
    }

    private List<Site> neighbors(CultivationRealmPlan plan, Site origin) {
        // The Poisson index uses smaller cells. Look across four rings for neighboring bearings.
        Site[] nearest = new Site[8];
        long[] distances = new long[nearest.length];
        Arrays.fill(distances, Long.MAX_VALUE);
        for (int gz = origin.gridZ() - 4; gz <= origin.gridZ() + 4; gz++)
            for (int gx = origin.gridX() - 4; gx <= origin.gridX() + 4; gx++) {
                if (gx == origin.gridX() && gz == origin.gridZ()) continue;
                Site site = plan.siteInWorld(gx, gz);
                if (site == null) continue;
                long dx = site.centerX() - origin.centerX();
                long dz = site.centerZ() - origin.centerZ();
                int sector = Math.floorMod((int) Math.round(Math.atan2(dx, -dz) / (Math.PI / 4)), nearest.length);
                long square = dx * dx + dz * dz;
                if (square < distances[sector]) {
                    distances[sector] = square;
                    nearest[sector] = site;
                }
            }
        return Arrays.stream(nearest).filter(Objects::nonNull).toList();
    }

    private void sendSheet(ServerPlayer player, PreparedSheet map) {
        SectNaming naming = SectNaming.get(this.level);
        CultivationRealmPlan plan = plan(this.level);
        Identifier dimension = this.level.dimension().identifier();
        Site origin = map.site();
        List<AtlasNeighbor> neighbors = map.neighbors().stream()
                .map(site -> new AtlasNeighbor((int) (site.centerX() - origin.centerX()), (int) (site.centerZ() - origin.centerZ()), naming.continent(this.seed, dimension, ContinentId.of(site, this.level.dimension()), plan)))
                .toList();
        AtlasSheet sheet = new AtlasSheet(map.id(), (int) origin.centerX(), (int) origin.centerZ(), origin.reach(),
                naming.continent(this.seed, dimension, map.id(), plan),
                naming.domains(this.seed, map.id(), map.raster().themes()), neighbors, this.biomeIds);
        PacketDistributor.sendToPlayer(player, new AtlasSheetS2CPayload(sheet, map.raster().packed()));
    }

    private void deliver(ServerLevel level, ServerPlayer p, Ready result) {
        this.waiting.remove(p.getUUID());
        this.loading.removeBoolean(p.getUUID());
        ContinentId id = result.map.id();
        this.sendSheet(p, result.map);
        this.loading(p, id, false);
        List<AtlasMarker> entries = new LinkedList<>();
        AtlasAnnotations annotations = level.getDataStorage().get(AtlasAnnotations.type(id, this.seedSuffix));
        if (annotations != null) entries.addAll(annotations.all());
        AtlasSettlementPlan planned = this.savedPlan(id);
        entries.addAll(this.sectDirectory.markers(id, planned == null ? result.predicted : planned.displayedSects()));
        AtlasInfrastructure infrastructure = level.getDataStorage().get(AtlasInfrastructure.type(id, this.geographySuffix));
        AtlasRoadSurvey roadSurvey = level.getDataStorage().get(AtlasRoadSurvey.type(id, this.geographySuffix));
        AtlasRoadChunks roadChunks = level.getDataStorage().get(AtlasRoadChunks.type(id, this.geographySuffix));
        if (roadChunks != null) roadChunks.send(id, packet -> PacketDistributor.sendToPlayer(p, packet));
        LongSet recorded = new LongOpenHashSet();
        SectNameRules names = SectNaming.get(level).rules();
        Collection<CountyRoads.Link> links = (planned == null ? result.infrastructure : planned.plan().infrastructure()).roads().values();
        sendRoutePreviews(id, this.roadPreviews(id, links, roadSurvey).values(), packet -> PacketDistributor.sendToPlayer(p, packet));
        if (infrastructure != null) {
            List<AtlasRoad> roads = new LinkedList<>();
            for (AtlasInfrastructure.Reading reading : infrastructure.readings()) {
                if (reading.county().isPresent()) recorded.add(reading.root());
                reading.marker(names, this.seed, level.dimension().identifier()).ifPresent(entries::add);
                reading.villageMarker(names, this.seed, level.dimension().identifier()).ifPresent(entries::add);
                roads.addAll(reading.roads());
            }
            sendRoads(id, roads, packet -> PacketDistributor.sendToPlayer(p, packet));
        }
        result.infrastructure.counties().forEach((root, position) -> {
            if (!recorded.contains(root) && (roadSurvey == null || !roadSurvey.rejected(root)) && (planned == null || !planned.rejectedCounty(root)))
                entries.add(AtlasMarker.county(position, root, names.county(this.seed, id.dimension().identifier(), ChunkPos.unpack(root)), true, Optional.empty()));
        });
        for (int i = 0; i < entries.size(); i += 256)
            PacketDistributor.sendToPlayer(p, new AtlasMarksS2CPayload(id, entries.subList(i, Math.min(i + 256, entries.size()))));
        AtlasBiomeSurvey survey = level.getDataStorage().get(AtlasBiomeSurvey.type(id, this.surveySuffix));
        if (survey != null) survey.send(id, packet -> PacketDistributor.sendToPlayer(p, packet));
    }

    public static void close(ServerPlayer p, ContinentId id) {
        ContinentMapService service = SERVICES.get(p.level().getServer().getLevel(id.dimension()));
        if (service != null && id.equals(service.readers.get(p.getUUID()))) service.closeReader(p.getUUID());
    }

    private void closeReader(UUID uuid) {
        this.readers.remove(uuid);
        this.waiting.remove(uuid);
        this.settlementViews.remove(uuid);
        this.verifiedRoots.remove(uuid);
        this.retryViews.remove(uuid);
        this.loading.removeBoolean(uuid);
    }

    private void loading(ServerPlayer player, ContinentId id, boolean value) {
        if (id.equals(this.readers.get(player.getUUID())) && !Objects.equals(this.loading.put(player.getUUID(), value), value))
            PacketDistributor.sendToPlayer(player, new AtlasLoadingS2CPayload(id, value));
    }

    public static void viewSettlements(ServerPlayer player, AtlasSettlementViewC2SPayload view) {
        MinecraftServer server = player.level().getServer();
        ServerLevel level = server.getLevel(view.id().dimension());
        ContinentMapService atlas = SERVICES.get(level);
        if (atlas == null || !supports(level) || !view.id().equals(atlas.readers.get(player.getUUID())) || !holds(player, view.id()))
            return;
        Ready ready = atlas.ready.getIfPresent(view.id());
        if (ready == null) return;
        Site site = ready.map.site();
        if (view.layers() <= 0 || (view.layers() & ~AtlasSettlementViewC2SPayload.ALL) != 0
                || view.radius() <= 0 || view.radius() > Math.min(131072, 2 * site.reach() + 2048)
                || Math.abs((long) view.x() - site.centerX()) > site.reach() + 512
                || Math.abs((long) view.z() - site.centerZ()) > site.reach() + 512) return;
        AtlasSettlementViewC2SPayload previous = atlas.settlementViews.put(player.getUUID(), view);
        if (previous != null && !previous.id().equals(view.id())) atlas.verifiedRoots.remove(player.getUUID());
        atlas.verifyNext(level, player);
    }

    private void verifyNext(ServerLevel level, ServerPlayer player) {
        UUID uuid = player.getUUID();
        AtlasSettlementViewC2SPayload view = this.settlementViews.get(uuid);
        if (view == null || !view.id().equals(this.readers.get(uuid)) || !holds(player, view.id()) || this.verifying.contains(uuid))
            return;
        this.retryViews.remove(uuid);
        Ready ready = this.ready.getIfPresent(view.id());
        if (ready == null) return;
        ServerChunkCache chunks = level.getChunkSource();
        ChunkGeneratorStructureState state = chunks.getGeneratorState();
        AtlasRoadSurvey roadSurvey = level.getDataStorage().get(AtlasRoadSurvey.type(view.id(), this.geographySuffix));
        AtlasSettlementPlan planned = this.savedPlan(view.id());
        LongSet checked = this.verifiedRoots.computeIfAbsent(uuid, ignored -> new LongOpenHashSet());
        LongSet roots = new LongOpenHashSet();
        ready.predicted().stream().filter(candidate -> (view.layers() & (1 << candidate.tier().ordinal())) != 0)
                .map(SectForecast.Candidate::root)
                .filter(root -> nearView(root, view) && !this.sectDirectory.observed(view.id(), root)).forEach(root -> roots.add(root.pack()));
        if ((view.layers() & AtlasSettlementViewC2SPayload.COUNTIES) != 0)
            ready.infrastructure.counties().keySet().stream().filter(root -> nearView(ChunkPos.unpack(root), view) && !observedCounty(roadSurvey, root)).forEach(roots::add);
        // A campus marker stays predicted until observe() sees the real start. Exclude the
        // whole root (even a coincident county), since persisted checks apply to both layers.
        for (SectForecast.Candidate candidate : ready.predicted())
            if (candidate.tier() == SectInfo.Tier.LARGE || candidate.tier() == SectInfo.Tier.ENORMOUS)
                roots.remove(candidate.root().pack());
        List<ChunkPos> candidates = roots.longStream().filter(root -> !checked.contains(root) && (planned == null || !planned.checked(root)))
                .mapToObj(ChunkPos::unpack)
                .sorted(Comparator.comparingLong((ChunkPos root) -> viewDistance(root, view)).thenComparingLong(ChunkPos::pack))
                .toList();
        if (candidates.isEmpty()) {
            this.loading(player, view.id(), false);
            return;
        }
        this.loading(player, view.id(), true);
        this.verifying.add(uuid);
        CultivationSettlements settlements = this.surveyGenerator.settlements(level.registryAccess(), state);
        StructureTemplateManager templates = level.getStructureManager();
        LevelHeightAccessor height = LevelHeightAccessor.create(level.getMinY(), level.getHeight());
        MinecraftServer server = level.getServer();
        CompletableFuture.supplyAsync(() -> {
            List<ChunkPos> remaining = new LinkedList<>(candidates);
            List<ChunkPos> attempted = new LinkedList<>();
            List<SettlementReading> readings = new LinkedList<>();
            while (attempted.size() < 4 && !remaining.isEmpty()) {
                WorldgenPriority.checkpoint();
                ChunkPos root = this.priority.nextAvailable(remaining).orElse(null);
                if (root == null) break;
                remaining.remove(root);
                attempted.add(root);
                try {
                    readings.add(this.checkSite(ready, view.id(), root, settlements, height, templates));
                } catch (WorldgenPriority.Deferred ignored) {
                    // Keep the prediction; don't persist a verification or rejection.
                }
            }
            return new Verification(attempted, readings);
        }, this.worker).whenComplete((batch, failure) -> server.execute(() -> {
            this.verifying.remove(uuid);
            if (SERVICES.get(level) != this) return;
            if (failure != null) {
                Sect.LOGGER.error("Unable to check settlement sites on {}", view.id(), failure);
                this.loading(player, view.id(), false);
                return;
            }
            if (batch.attempted().isEmpty()) {
                if (this.readers.containsKey(uuid)) this.retryViews.add(uuid);
                return;
            }
            batch.attempted().forEach(root -> checked.add(root.pack()));
            List<AtlasMarker> entries = new LinkedList<>();
            AtlasRoadSurvey survey = level.getDataStorage().get(AtlasRoadSurvey.type(view.id(), this.geographySuffix));
            batch.readings().forEach(reading -> {
                long root = reading.root().pack();
                boolean sect = ready.predicted().stream().anyMatch(candidate -> candidate.root().pack() == root);
                boolean county = ready.infrastructure.counties().containsKey(root);
                if (planned != null)
                    planned.check(root, sect && reading.sects().isEmpty(), county && reading.county().isEmpty(), reading.sects().stream().map(value -> new SectForecast.Candidate(value.tier(), reading.root(), value.position())).toList());
                this.addVerified(view.id(), survey, reading, sect, county, entries);
                if (county && reading.county().isEmpty()) this.updateCountyRoads(level, view.id(), root);
            });
            if (!entries.isEmpty())
                this.broadcast(level, view.id(), new AtlasMarksS2CPayload(view.id(), entries));
            if (server.getPlayerList().getPlayer(uuid) == player) this.verifyNext(level, player);
        }));
    }

    private SettlementReading checkSite(Ready ready, ContinentId id, ChunkPos root, CultivationSettlements settlements, LevelHeightAccessor height, StructureTemplateManager templates) {
        SettlementCheck key = new SettlementCheck(id, root.pack());
        SettlementReading cached = this.checkedSites.getIfPresent(key);
        if (cached != null) return cached;
        boolean sect = ready.predicted().stream().anyMatch(candidate -> candidate.root().equals(root));
        SettlementReading result = new SettlementReading(root, sect ? settlements.sectsAt(root, height, templates) : List.of(), ready.infrastructure.counties().containsKey(root.pack()) ? settlements.countyPosition(root, height, templates) : Optional.empty());
        this.checkedSites.put(key, result);
        return result;
    }

    private static boolean nearView(ChunkPos root, AtlasSettlementViewC2SPayload view) {
        return Math.abs(root.getMiddleBlockX() - view.x()) <= view.radius() && Math.abs(root.getMiddleBlockZ() - view.z()) <= view.radius();
    }

    private static long viewDistance(ChunkPos root, AtlasSettlementViewC2SPayload view) {
        long dx = root.getMiddleBlockX() - view.x(), dz = root.getMiddleBlockZ() - view.z();
        return dx * dx + dz * dz;
    }

    private static boolean observedCounty(@Nullable AtlasRoadSurvey survey, long root) {
        return survey != null && (survey.observedCounty(root) || survey.rejected(root));
    }

    private void addVerified(ContinentId id, @Nullable AtlasRoadSurvey survey, SettlementReading reading, boolean sect, boolean county, List<AtlasMarker> entries) {
        if (sect) entries.addAll(this.sectDirectory.verify(id, reading.root(), reading.sects()));
        long root = reading.root().pack();
        if (county && !observedCounty(survey, root))
            entries.add(reading.county().map(position -> AtlasMarker.county(position, root, SectNaming.get(this.level).rules().county(this.seed, id.dimension().identifier(), reading.root()), true, Optional.empty()))
                    .orElseGet(() -> AtlasMarker.removeCounty(root)));
    }

    private void updateCountyRoads(ServerLevel level, ContinentId id, long root) {
        if (!this.readers.containsValue(id)) return;
        AtlasSettlementPlan planned = this.savedPlan(id);
        Collection<CountyRoads.Link> links = planned == null ? List.of() : planned.plan().infrastructure().roads().values();
        AtlasRoadSurvey survey = level.getDataStorage().get(AtlasRoadSurvey.type(id, this.geographySuffix));
        Map<Edge, RoadPreview> updates = new LinkedHashMap<>();
        for (CountyRoads.Link link : links)
            if (link.county() == root || link.destination() == root)
                updates.put(Edge.between(link.county(), link.destination()), RoadPreview.remove(link.county(), link.destination()));
        if (survey != null) for (AtlasRoadSurvey.Reading reading : survey.readings())
            if (reading.placed() && (reading.county() == root || reading.destination() == root))
                updates.put(Edge.between(reading.county(), reading.destination()), this.observedRoad(reading, planned, survey));
        sendRoutePreviews(id, updates.values(), packet -> this.broadcast(level, id, packet));
    }

    private static boolean holds(ServerPlayer p, ContinentId id) {
        return isSheet(p.getMainHandItem(), id) || isSheet(p.getOffhandItem(), id);
    }

    private static boolean isSheet(ItemStack stack, ContinentId id) {
        return stack.is(SectItems.CONTINENT_MAP) && id.equals(stack.get(SectDataComponents.CONTINENT));
    }

    public static void edit(ServerPlayer p, ContinentId id, int x, int z, String text) {
        MinecraftServer server = p.level().getServer();
        ServerLevel level = server.getLevel(id.dimension());
        ContinentMapService s = SERVICES.get(level);
        if (s == null || !id.equals(s.readers.get(p.getUUID())) || !holds(p, id)) return;
        if (!supports(level)) return;
        Site site = plan(level).site(id.x(), id.z());
        if (site == null || Math.abs(x - site.centerX()) > site.reach() || Math.abs(z - site.centerZ()) > site.reach())
            return;
        String label = StringUtil.filterText(text).strip();
        if (!s.update(level, id, new AtlasMarker(x, z, AtlasMarker.PIN, label)))
            message(p, "no_change");
    }

    @SubscribeEvent
    public static void resumeSurveys(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % 5 != 0) return;
        ContinentMapService atlas = SERVICES.get(level);
        if (atlas == null) return;
        for (UUID uuid : List.copyOf(atlas.retryViews)) {
            atlas.retryViews.remove(uuid);
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(uuid);
            if (player != null) atlas.verifyNext(level, player);
        }
        // Explicit map requests don't depend on spare tick time. Background warming does.
        if (atlas.warmups.isEmpty() || !event.hasTime() || atlas.pendingPlans.size() >= 8) return;
        Iterator<Map.Entry<ContinentId, Warmup>> it = atlas.warmups.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<ContinentId, Warmup> entry = it.next();
            Warmup task = entry.getValue();
            if (atlas.priority.busy(task.origin())) continue;
            ContinentId id = entry.getKey();
            it.remove();
            if (!atlas.charted.contains(id) && !atlas.pendingSheets.containsKey(id))
                atlas.prepareSheet(id, plan(level), task.site()).exceptionally(failure -> {
                    if (SERVICES.get(level) == atlas)
                        Sect.LOGGER.error("Unable to prepare atlas raster on {}", id, failure);
                    return null;
                });
            if (task.land() && atlas.warmed.add(id))
                atlas.prepareSettlements(id, task.site()).exceptionally(failure -> {
                    atlas.warmed.remove(id);
                    if (SERVICES.get(level) == atlas)
                        Sect.LOGGER.error("Unable to prepare settlement plan on {}", id, failure);
                    return null;
                });
            break;
        }
    }

    @SubscribeEvent
    public static void chunkLoaded(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !supports(level)) return;
        Object epoch = EPOCHS.getIfPresent(level);
        LevelChunk chunk = event.getChunk();
        CultivationRealmPlan plan = plan(level);
        int x = chunk.getPos().getMiddleBlockX(), z = chunk.getPos().getMiddleBlockZ();
        Site site = plan.siteAt(x, z);
        if (site == null) return;
        ContinentId id = ContinentId.of(site, level.dimension());
        CultivationRealmBiomeSource source = ((CultivationRealmChunkGenerator) level.getChunkSource().getGenerator()).getBiomeSource();
        AtlasBiomeSurvey.Reading reading = AtlasBiomeSurvey.read(chunk, site, source.biomeIds());
        MinecraftServer server = level.getServer();
        if (!server.isStopped())
            server.executeIfPossible(() -> {
                if (EPOCHS.getIfPresent(level) != epoch || server.getLevel(level.dimension()) != level) return;
                ContinentMapService atlas = service(level);
                // Recording the loaded chunk is cheap. Queue speculative work by continent instead
                // of racing a teleport with a full raster and a settlement survey on its first chunk.
                if (!atlas.charted.contains(id) || !atlas.warmed.contains(id)) {
                    Warmup queued = atlas.warmups.get(id);
                    if (queued == null || !queued.land()) {
                        boolean land = plan.mainlandAt(x, z) != null;
                        if (land || queued == null && !atlas.charted.contains(id) && plan.chartableAt(x, z) != null)
                            atlas.warmups.put(id, new Warmup(site, chunk.getPos(), land));
                    }
                }
                if (reading != null) {
                    AtlasSurveyS2CPayload packet = level.getDataStorage().computeIfAbsent(AtlasBiomeSurvey.type(id, atlas.surveySuffix)).record(id, reading);
                    if (packet != null) atlas.broadcast(level, id, packet);
                }
                List<AtlasMarker> changes = atlas.sectDirectory.observe(id, chunk);
                if (!changes.isEmpty()) atlas.broadcast(level, id, new AtlasMarksS2CPayload(id, changes));
                Optional<AtlasInfrastructure.Reading> infrastructureReading = AtlasInfrastructure.read(chunk, level.registryAccess(), level.getStructureManager());
                atlas.observeRoadRoute(level, id, chunk, infrastructureReading.flatMap(AtlasInfrastructure.Reading::county).isPresent());
                infrastructureReading.ifPresent(infrastructure -> {
                    if (!level.getDataStorage().computeIfAbsent(AtlasInfrastructure.type(id, atlas.geographySuffix)).record(infrastructure))
                        return;
                    SectNameRules names = SectNaming.get(level).rules();
                    infrastructure.marker(names, atlas.seed, level.dimension().identifier()).ifPresent(mark -> atlas.broadcast(level, id, new AtlasMarksS2CPayload(id, List.of(mark))));
                    infrastructure.villageMarker(names, atlas.seed, level.dimension().identifier()).ifPresent(mark -> atlas.broadcast(level, id, new AtlasMarksS2CPayload(id, List.of(mark))));
                    sendRoads(id, infrastructure.roads(), packet -> atlas.broadcast(level, id, packet));
                });
            });
    }

    private void observeRoadRoute(ServerLevel level, ContinentId id, LevelChunk chunk, boolean countyExists) {
        this.observePaving(chunk);
        ChunkPos root = chunk.getPos();
        long packed = root.pack();
        AtlasRoadChunks roadChunks = level.getDataStorage().computeIfAbsent(AtlasRoadChunks.type(id, this.geographySuffix));
        if (roadChunks.record(packed))
            this.broadcast(level, id, new AtlasRoadChunksS2CPayload(id, List.of(packed)));
        if (!CountyRoads.isCountyCandidate(level.registryAccess(), level.getChunkSource().getGeneratorState(), root))
            return;
        AtlasRoadSurvey survey = level.getDataStorage().computeIfAbsent(AtlasRoadSurvey.type(id, this.geographySuffix));
        if (!survey.recordCounty(packed, countyExists) || countyExists) return;
        this.broadcast(level, id, new AtlasMarksS2CPayload(id, List.of(AtlasMarker.removeCounty(packed))));
        this.updateCountyRoads(level, id, packed);
    }

    private void observePaving(LevelChunk chunk) {
        ServerLevel level = this.level;
        for (StructureStart start : chunk.getAllStarts().values()) {
            if (!start.isValid() || !(start.getStructure() instanceof CountyRoadStructure)) continue;
            for (StructurePiece piece : start.getPieces()) {
                if (!(piece instanceof SectStairway stairs) || stairs.countyRoute() == null) continue;
                SectStairway.CountyRoute route = stairs.countyRoute();
                ChunkPos countyRoot = CountyRoads.nodeChunk(route.county());
                Site site = plan(level).siteAt(countyRoot.getMiddleBlockX(), countyRoot.getMiddleBlockZ());
                if (site == null) continue;
                ContinentId owner = ContinentId.of(site, level.dimension());
                AtlasRoadSurvey routes = level.getDataStorage().computeIfAbsent(AtlasRoadSurvey.type(owner, this.geographySuffix));
                List<AtlasRoadSegment> segments = route.segments();
                if (segments.isEmpty()) continue;
                AtlasRoadSurvey.Reading reading = routes.recordSection(route.county(), route.destination(), segments, chunk.getPos().pack());
                if (reading != null && this.readers.containsValue(owner)) {
                    RoadPreview preview = this.observedRoad(reading, this.savedPlan(owner), routes);
                    this.broadcast(level, owner, new AtlasRoadPreviewsS2CPayload(owner, List.of(preview)));
                }
            }
        }
    }

    private Map<Edge, RoadPreview> roadPreviews(ContinentId id, Collection<CountyRoads.Link> links, @Nullable AtlasRoadSurvey survey) {
        AtlasSettlementPlan sites = this.savedPlan(id);
        Map<Edge, RoadPreview> routes = new LinkedHashMap<>();
        for (CountyRoads.Link link : links) {
            Edge edge = Edge.between(link.county(), link.destination());
            if (link.segments().isEmpty()) routes.put(edge, RoadPreview.remove(link.county(), link.destination()));
            else if ((survey == null || !survey.rejected(link.county()) && !survey.rejected(link.destination())) && permitsForecast(sites, link.county(), link.destination()))
                routes.put(edge, new RoadPreview(link.county(), link.destination(), List.of(), this.roadForecast(link), List.of()));
        }
        if (survey != null) for (AtlasRoadSurvey.Reading reading : survey.readings())
            if (reading.placed() && !reading.segments().isEmpty() && !reading.pavedChunks().isEmpty())
                routes.put(Edge.between(reading.county(), reading.destination()), this.observedRoad(reading, sites, survey));
        return routes;
    }

    private static boolean permitsForecast(@Nullable AtlasSettlementPlan sites, long county, long destination) {
        return sites == null || !sites.rejectedCounty(county) && !sites.rejectedCounty(destination);
    }

    private RoadPreview observedRoad(AtlasRoadSurvey.Reading reading, @Nullable AtlasSettlementPlan sites, AtlasRoadSurvey survey) {
        CountyRoads.Link guide = sites == null ? null : sites.plan().infrastructure().roads().get(Edge.between(reading.county(), reading.destination()));
        List<AtlasRoadSegment> forecast = guide != null && permitsForecast(sites, reading.county(), reading.destination()) && !survey.rejected(reading.county()) && !survey.rejected(reading.destination()) ? this.roadForecast(guide) : List.of();
        return new RoadPreview(reading.county(), reading.destination(), reading.segments(), forecast, reading.pavedChunks());
    }

    private List<AtlasRoadSegment> roadForecast(CountyRoads.Link link) {
        return this.roadForecasts.asMap().computeIfAbsent(link, route -> {
            CultivationRealmPlan geography = plan(this.level);
            return AtlasRoadCoverage.markFerryCrossings(route.segments(), point -> {
                CultivationRealmPlan.Column column = geography.sample(point.getX(), point.getZ());
                return column.ocean() || column.inlandLake();
            });
        });
    }

    private static void sendRoutePreviews(ContinentId id, Collection<RoadPreview> routes, Consumer<AtlasRoadPreviewsS2CPayload> send) {
        List<RoadPreview> parts = List.copyOf(routes);
        int batch = AtlasRoadPreviewsS2CPayload.MAX_ROUTES;
        for (int i = 0; i < parts.size(); i += batch)
            send.accept(new AtlasRoadPreviewsS2CPayload(id, parts.subList(i, Math.min(i + batch, parts.size()))));
    }

    private static void sendRoads(ContinentId id, List<AtlasRoad> roads, Consumer<AtlasRoadsS2CPayload> send) {
        for (int i = 0; i < roads.size(); i += AtlasRoadsS2CPayload.MAX_ENTRIES)
            send.accept(new AtlasRoadsS2CPayload(id, roads.subList(i, Math.min(i + AtlasRoadsS2CPayload.MAX_ENTRIES, roads.size()))));
    }

    private boolean update(ServerLevel level, ContinentId id, AtlasMarker mark) {
        if (!level.getDataStorage().computeIfAbsent(AtlasAnnotations.type(id, this.seedSuffix)).update(mark))
            return false;
        this.broadcast(level, id, new AtlasMarksS2CPayload(id, List.of(mark)));
        return true;
    }

    private void broadcast(ServerLevel level, ContinentId id, CustomPacketPayload packet) {
        this.readers.forEach((uuid, sheet) -> {
            if (id.equals(sheet) && !this.waiting.contains(uuid)) {
                ServerPlayer player = level.getServer().getPlayerList().getPlayer(uuid);
                if (player != null && holds(player, id))
                    PacketDistributor.sendToPlayer(player, packet);
            }
        });
    }

    private static void message(ServerPlayer p, String key) {
        p.sendOverlayMessage(Component.translatable("atlas.sect." + key));
    }

    private record Warmup(Site site, ChunkPos origin, boolean land) {
    }

    private record PreparedSheet(ContinentId id, Site site, AtlasSheetStore.Raster raster, List<Site> neighbors) {
    }

    private record Ready(PreparedSheet map, List<SectForecast.Candidate> predicted,
                         CountyRoads.Preview infrastructure) {
    }

    private record SettlementCheck(ContinentId continent, long root) {
    }

    private record Verification(List<ChunkPos> attempted, List<SettlementReading> readings) {
    }

    private record SettlementReading(ChunkPos root, List<CultivationSettlements.PlannedSect> sects,
                                     Optional<BlockPos> county) {
    }
}
