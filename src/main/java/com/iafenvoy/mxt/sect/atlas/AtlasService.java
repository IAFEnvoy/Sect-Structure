package com.iafenvoy.mxt.sect.atlas;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.hash.Hashing;
import com.google.gson.JsonElement;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.model.AtlasMarker;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoad;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadCoverage;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNamingData;
import com.iafenvoy.mxt.sect.atlas.storage.*;
import com.iafenvoy.mxt.sect.network.payload.*;
import com.iafenvoy.mxt.sect.network.payload.AtlasRoadPreviewsS2CPayload.RoadPreview;
import com.iafenvoy.mxt.sect.registry.SectDataComponents;
import com.iafenvoy.mxt.sect.registry.SectItems;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealm;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Site;
import com.iafenvoy.mxt.sect.world.dimension.geography.PlateCartography;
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
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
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
import net.minecraft.world.level.Level;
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
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Session and annotation state is confined to the server thread. Workers receive only the immutable
 * site and seeded plan.
 */
public final class AtlasService {
    /**
     * Key for callers targeting the built-in realm.
     */
    public static final ResourceKey<Level> DIMENSION = CultivationRealm.DEFAULT_DIMENSION;
    private static final Map<ServerLevel, AtlasService> SERVICES = new IdentityHashMap<>();
    private final ServerLevel level;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("Sect atlas").daemon().factory());
    private final ExecutorService plateWorker = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("Sect plate map").daemon().factory());
    private final CultivationRealmPlan plateSurvey;

    private record Ready(AtlasSheetS2CPayload sheet, List<SectForecast.Candidate> predicted,
                         CountyRoads.Preview infrastructure) {
    }

    private record SettlementCheck(ContinentId continent, long root) {
    }

    private final Cache<ContinentId, Ready> ready = CacheBuilder.newBuilder().maximumSize(16).build();
    private final Cache<CountyRoads.Link, List<AtlasRoadSegment>> roadForecasts = CacheBuilder.newBuilder().maximumSize(4096).build();
    private final Set<ContinentId> pending = new HashSet<>();
    private final Map<ContinentId, CompletableFuture<AtlasSettlementPlan>> pendingPlans = new HashMap<>();
    private final Set<ContinentId> warmed = new HashSet<>();
    private final Map<UUID, ContinentId> readers = new HashMap<>();
    private final Set<UUID> waiting = new HashSet<>();
    private final Map<UUID, AtlasSettlementViewC2SPayload> settlementViews = new HashMap<>();
    private final Map<UUID, Set<Long>> verifiedRoots = new HashMap<>();
    private final Cache<SettlementCheck, SettlementReading> checkedSites = CacheBuilder.newBuilder().maximumSize(4096).build();
    private final Set<UUID> verifying = new HashSet<>();
    private final Map<UUID, Boolean> loading = new HashMap<>();
    private final Set<ServerPlayer> plateRequests = new HashSet<>();
    private final Path directory;
    private final List<Identifier> biomeIds;
    private final String seedSuffix;
    private final String surveySuffix;
    private final String geographySuffix;
    private final String settlementSuffix;
    private final CultivationRealm planningGenerator;
    private final AtlasNamingData names;
    private final SectDirectory sectDirectory;
    private final long seed;

    private AtlasService(ServerLevel level) {
        this.level = level;
        this.names = AtlasNamingData.get(level);
        this.seed = level.getSeed();
        CultivationRealmPlan plan = plan(level);
        this.plateSurvey = plan.independentSurvey();
        CultivationRealm generator = (CultivationRealm) level.getChunkSource().getGenerator();
        this.planningGenerator = generator.forRoadPlanning();
        boolean fixedSeed = level.registryAccess().lookupOrThrow(Registries.LEVEL_STEM)
                .get(Registries.levelToLevelStem(level.dimension())).map(stem -> stem.value().seedOverride().isPresent()).orElse(false);
        String effectiveSeedSuffix = "_seed_" + Long.toUnsignedString(this.seed, 16);
        this.seedSuffix = generator.salt() != 0 && !fixedSeed ? effectiveSeedSuffix : "";
        String geographySuffix = ContinentId.LAYOUT_SUFFIX + plan.atlasCacheSuffix()
                + (fixedSeed ? effectiveSeedSuffix : this.seedSuffix);
        this.geographySuffix = geographySuffix;
        Registry<StructureSet> sets = level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET);
        RegistryOps<JsonElement> registryOps = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        StringBuilder rules = new StringBuilder().append(generator.countyRoadMaxDistance()).append('/')
                .append(generator.countyRoadCandidateLimit()).append('/').append(generator.countyBridgeMaxLength())
                .append('/').append(plan.sectClusterMaxSize());
        if (!generator.countyRoadForks().equals(ForkSettings.DEFAULT))
            rules.append('/').append(generator.countyRoadForks());
        for (String layout : List.of("county", "small", "medium", "large", "large_district", "enormous", "enormous_district")) {
            sets.get(ResourceKey.create(Registries.STRUCTURE_SET, Sect.id(layout))).flatMap(set -> StructureSet.DIRECT_CODEC.encodeStart(registryOps, set.value()).result()).ifPresent(json -> rules.append('/').append(json));
        }
        this.settlementSuffix = geographySuffix + "_" + Hashing.sha256().hashString(rules, StandardCharsets.UTF_8).toString().substring(0, 16);
        this.sectDirectory = new SectDirectory(level, plan,
                this.planningGenerator.sectForecast(level.registryAccess(), level.getChunkSource().getGeneratorState()),
                this.names.rules(), this.worker, geographySuffix, this.seedSuffix);
        CultivationRealmBiomeSource source = generator.getBiomeSource();
        this.biomeIds = source.biomeIds();
        String biomeSuffix = source.hasBiomeOverrides() ? "_" + Hashing.sha256()
                .hashString(this.biomeIds.toString(), StandardCharsets.UTF_8).toString().substring(0, 24) : "";
        this.surveySuffix = "_v4" + geographySuffix + biomeSuffix;
        this.directory =
                DimensionType.getStorageFolder(
                                level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT))
                        .resolve("data/sect/atlas_v4" + geographySuffix);
    }

    public static void register() {
        IEventBus bus = NeoForge.EVENT_BUS;
        bus.addListener(AtlasService::chunkLoaded);
        bus.addListener(
                (PlayerEvent.PlayerLoggedOutEvent e) -> {
                    if (!(e.getEntity() instanceof ServerPlayer p)) return;
                    for (AtlasService service : SERVICES.values()) {
                        if (service.level.getServer() != p.level().getServer()) continue;
                        service.closeReader(p.getUUID());
                    }
                });
        bus.addListener(
                (ServerStoppingEvent e) -> {
                    for (ServerLevel level : List.copyOf(SERVICES.keySet())) {
                        if (level.getServer() != e.getServer()) continue;
                        AtlasService service = SERVICES.remove(level);
                        service.sectDirectory.stop();
                        service.worker.shutdownNow();
                        service.plateWorker.shutdownNow();
                        CountyRoadPlans.close(level.getChunkSource().getGeneratorState());
                    }
                });
    }

    private static AtlasService service(ServerLevel level) {
        return SERVICES.computeIfAbsent(level, AtlasService::new);
    }

    public static CultivationRealmPlan plan(ServerLevel level) {
        return CultivationRealmTerrain.plan(level.getChunkSource().randomState().sampler());
    }

    public static boolean supported(ServerLevel level) {
        return level != null && level.getChunkSource().getGenerator() instanceof CultivationRealm;
    }

    public static Set<ChunkPos> surveyedStructureRoots(ServerLevel level, Site site, boolean sects, boolean counties) {
        AtlasService atlas = service(level);
        ContinentId id = ContinentId.of(site, level.dimension());
        Set<ChunkPos> roots = new HashSet<>();
        if (sects) {
            AtlasSectSurvey survey = level.getDataStorage().get(AtlasSectSurvey.type(id, atlas.geographySuffix));
            if (survey != null) survey.readings().forEach((root, starts) -> {
                if (starts.stream().anyMatch(start -> !start.district() && !start.fallback()))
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
        AtlasService atlas = service(level);
        String palette = Hashing.sha256().hashString(atlas.biomeIds.toString(), StandardCharsets.UTF_8).toString().substring(0, 16);
        String suffix = atlas.settlementSuffix + "_" + palette + "_" + SectRetreats.PLACEMENT_VERSION + "_" + CountyRoads.PLAN_VERSION;
        return level.getDataStorage().computeIfAbsent(SettlementLocateResults.type(site.gridX(), site.gridZ(), suffix));
    }

    public static void openPlateMap(ServerPlayer player) {
        ServerLevel level = player.level();
        if (!player.isCreative() || !supported(level)) {
            String error = player.isCreative() ? "dimension" : "creative_only";
            player.sendOverlayMessage(Component.translatable("plate_map.sect." + error));
            return;
        }
        AtlasService atlas = service(level);
        if (atlas.plateRequests.contains(player)) return;
        if (atlas.plateRequests.size() >= 8) {
            message(player, "busy");
            return;
        }
        atlas.plateRequests.add(player);
        int x = player.getBlockX(), z = player.getBlockZ();
        CultivationRealmPlan plan = atlas.plateSurvey;
        MinecraftServer server = level.getServer();
        CompletableFuture.supplyAsync(() -> {
            PlateCartography.Chart chart = plan.plateChart(x, z);
            List<AtlasNeighbor> continents = chart.sites().stream()
                    .filter(site -> Math.abs(site.centerX() - x) <= chart.reach() && Math.abs(site.centerZ() - z) <= chart.reach())
                    .map(site -> new AtlasNeighbor((int) (site.centerX() - x), (int) (site.centerZ() - z),
                            atlas.names.continent(atlas.seed, level.dimension().identifier(), ContinentId.of(site, level.dimension()), plan)))
                    .toList();
            return new PlateMapS2CPayload(x, z, chart.reach(), chart.land(), chart.edges(), continents);
        }, atlas.plateWorker).whenComplete((chart, failure) -> server.execute(() -> {
            atlas.plateRequests.remove(player);
            if (SERVICES.get(level) != atlas || server.getPlayerList().getPlayer(player.getUUID()) != player
                    || player.level() != level || !player.isCreative()
                    || !player.getMainHandItem().is(SectItems.PLATE_MAP) && !player.getOffhandItem().is(SectItems.PLATE_MAP))
                return;
            if (failure == null) PacketDistributor.sendToPlayer(player, chart);
            else {
                Sect.LOGGER.error("Unable to prepare plate map", failure);
                message(player, "failed");
            }
        }));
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
        if (!supported(level)) return Optional.empty();
        return Optional.ofNullable(nearbyContinent(x, z, plan(level))).map(site -> ContinentId.of(site, level.dimension()));
    }

    public static CompletableFuture<List<SectInfo>> sects(ServerLevel level, ContinentId id) {
        if (!supported(level) || !id.dimension().equals(level.dimension()))
            return CompletableFuture.completedFuture(List.of());
        if (!level.getServer().isSameThread())
            throw new IllegalStateException("Sect queries must start on the server thread");
        if (!id.withinWorldGrid()) return CompletableFuture.completedFuture(List.of());
        Site site = plan(level).siteInWorld(id.x(), id.z());
        if (site == null) return CompletableFuture.completedFuture(List.of());
        AtlasService atlas = service(level);
        AtlasSettlementPlan saved = atlas.savedPlan(id);
        if (saved != null)
            return CompletableFuture.completedFuture(atlas.sectDirectory.snapshot(id, saved.displayedSects()));
        Ready known = atlas.ready.getIfPresent(id);
        CompletableFuture<List<SectForecast.Candidate>> pending = known == null ? atlas.sectDirectory.request(site) : CompletableFuture.completedFuture(known.predicted);
        return pending.thenApply(predicted -> atlas.sectDirectory.snapshot(id, predicted));
    }

    public static void use(ServerPlayer p, ItemStack stack) {
        ContinentId id = stack.get(SectDataComponents.CONTINENT);
        MinecraftServer server = p.level().getServer();
        ServerLevel level = id == null ? p.level() : server.getLevel(id.dimension());
        if (!supported(level)) {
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
        AtlasService service = service(level);
        if (id == null) {
            ContinentId bound = ContinentId.of(site, level.dimension());
            stack.set(SectDataComponents.CONTINENT, bound);
            service.nameChart(stack, bound, plan);
            p.awardStat(Stats.ITEM_USED.get(stack.getItem()));
            level.playSound(null, p, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, p.getSoundSource(), 1.0F, 1.0F);
            message(p, "draw_started");
            return;
        }
        for (AtlasService other : SERVICES.values())
            if (other != service && other.level.getServer() == server) other.closeReader(p.getUUID());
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
        AtlasName name = this.names.continent(this.seed, this.level.dimension().identifier(), id, plan);
        stack.set(DataComponents.ITEM_NAME, name.chartItemName());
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
        sects.thenApplyAsync(entries -> new AtlasSettlementPlan.Plan(entries,
                        structures ? CountyRoadPlans.gateForecast((CultivationRealm) chunks.getGenerator(), registries, state,
                                this.level, this.level.getStructureManager(), site) : CountyRoads.Preview.EMPTY,
                        CountyRoads.PLAN_VERSION, SectRetreats.PLACEMENT_VERSION),
                this.worker).whenComplete((forecast, failure) -> server.execute(() -> {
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

    private boolean request(ServerLevel level, CultivationRealmPlan plan, Site site) {
        ContinentId id = ContinentId.of(site, level.dimension());
        if (this.ready.getIfPresent(id) != null || this.pending.contains(id)) return true;
        if (this.pending.size() >= 32) return false;
        this.pending.add(id);
        MinecraftServer server = level.getServer();
        CompletableFuture<AtlasSettlementPlan> settlements = this.prepareSettlements(id, site);
        CompletableFuture<AtlasSheetS2CPayload> sheet = CompletableFuture.supplyAsync(
                () -> {
                    try {
                        AtlasSheetStore.Raster raster = AtlasSheetStore.loadOrDraw(this.directory, plan, site);
                        return new AtlasSheetS2CPayload(
                                id,
                                (int) site.centerX(),
                                (int) site.centerZ(),
                                site.reach(),
                                raster.packed(),
                                this.names.continent(this.seed, level.dimension().identifier(), id, plan),
                                this.names.rules().domains(
                                        this.seed, level.dimension().identifier(), id, raster.themes()),
                                this.neighbors(plan, site),
                                this.biomeIds);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                },
                this.worker);
        sheet.thenAccept(map -> server.execute(() -> {
            if (SERVICES.get(level) != this || settlements.isDone()) return;
            for (UUID uuid : List.copyOf(this.waiting)) {
                if (!id.equals(this.readers.get(uuid))) continue;
                ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                if (player != null && holds(player, id)) {
                    PacketDistributor.sendToPlayer(player, map);
                    this.loading(player, id, true);
                }
            }
        }));
        sheet.thenCombine(settlements, (map, forecast) -> new Ready(map, forecast.plan().sects(), forecast.plan().infrastructure()))
                .whenComplete(
                        (result, failure) ->
                                server.execute(
                                        () -> {
                                            if (SERVICES.get(level) != this) return;
                                            this.pending.remove(id);
                                            if (failure == null) this.ready.put(id, result);
                                            else Sect.LOGGER.error("Unable to prepare atlas {}", id, failure);
                                            for (UUID uuid : List.copyOf(this.waiting)) {
                                                if (!id.equals(this.readers.get(uuid))) continue;
                                                ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                                                if (player == null) continue;
                                                if (failure == null && holds(player, id))
                                                    this.deliver(level, player, result);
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

    private List<AtlasNeighbor> neighbors(CultivationRealmPlan plan, Site origin) {
        // The Poisson index uses smaller cells. Look across four rings for neighboring bearings.
        Site[] nearest = new Site[8];
        long[] distances = new long[nearest.length];
        Arrays.fill(distances, Long.MAX_VALUE);
        for (int gz = origin.gridZ() - 4; gz <= origin.gridZ() + 4; gz++) {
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
        }
        return Arrays.stream(nearest).filter(Objects::nonNull)
                .map(site -> new AtlasNeighbor(
                        (int) (site.centerX() - origin.centerX()), (int) (site.centerZ() - origin.centerZ()),
                        this.names.continent(this.seed, this.level.dimension().identifier(), ContinentId.of(site, this.level.dimension()), plan)))
                .toList();
    }

    private void deliver(ServerLevel level, ServerPlayer p, Ready result) {
        this.waiting.remove(p.getUUID());
        this.loading.remove(p.getUUID());
        AtlasSheetS2CPayload sheet = result.sheet;
        ContinentId id = sheet.id();
        PacketDistributor.sendToPlayer(p, sheet);
        this.loading(p, id, false);
        ArrayList<AtlasMarker> entries = new ArrayList<>();
        AtlasAnnotations annotations = level.getDataStorage().get(AtlasAnnotations.type(id, this.seedSuffix));
        if (annotations != null)
            for (AtlasMarker mark : annotations.all()) if (mark.kind() == AtlasMarker.PIN) entries.add(mark);
        AtlasSettlementPlan planned = this.savedPlan(id);
        entries.addAll(this.sectDirectory.markers(id, planned == null ? result.predicted : planned.displayedSects()));
        AtlasInfrastructure infrastructure = level.getDataStorage().get(AtlasInfrastructure.type(id, this.geographySuffix));
        AtlasRoadSurvey roadSurvey = level.getDataStorage().get(AtlasRoadSurvey.type(id, this.geographySuffix));
        AtlasRoadChunks roadChunks = level.getDataStorage().get(AtlasRoadChunks.type(id, this.geographySuffix));
        if (roadChunks != null) roadChunks.send(id, packet -> PacketDistributor.sendToPlayer(p, packet));
        Set<Long> recorded = new HashSet<>();
        Collection<CountyRoads.Link> links = (planned == null ? result.infrastructure : planned.plan().infrastructure()).roads().values();
        sendRoutePreviews(id, this.roadPreviews(id, links, roadSurvey).values(), packet -> PacketDistributor.sendToPlayer(p, packet));
        if (infrastructure != null) {
            List<AtlasRoad> roads = new ArrayList<>();
            for (AtlasInfrastructure.Reading reading : infrastructure.readings()) {
                if (reading.county().isPresent()) recorded.add(reading.root());
                reading.marker(this.names.rules(), this.seed, level.dimension().identifier()).ifPresent(entries::add);
                reading.villageMarker(this.names.rules(), this.seed, level.dimension().identifier()).ifPresent(entries::add);
                roads.addAll(reading.roads());
            }
            sendRoads(id, roads, packet -> PacketDistributor.sendToPlayer(p, packet));
        }
        AtlasInfrastructure legacy = level.getDataStorage().get(AtlasInfrastructure.legacyType(id, this.geographySuffix));
        if (legacy != null) {
            for (AtlasInfrastructure.Reading reading : legacy.readings())
                if (reading.county().isPresent() && recorded.add(reading.root()))
                    reading.marker(this.names.rules(), this.seed, level.dimension().identifier()).ifPresent(entries::add);
        }
        result.infrastructure.counties().forEach((root, position) -> {
            if (!recorded.contains(root) && (roadSurvey == null || !roadSurvey.rejected(root)) && (planned == null || !planned.rejectedCounty(root)))
                entries.add(AtlasMarker.county(position, root, this.names.rules().county(this.seed, id.dimension().identifier(), ChunkPos.unpack(root)),
                        true, Optional.empty()));
        });
        for (int i = 0; i < entries.size(); i += 256)
            PacketDistributor.sendToPlayer(
                    p,
                    new AtlasMarksS2CPayload(
                            id, entries.subList(i, Math.min(i + 256, entries.size()))));
        AtlasBiomeSurvey survey = level.getDataStorage().get(AtlasBiomeSurvey.type(id, this.surveySuffix));
        if (survey != null) survey.send(id, packet -> PacketDistributor.sendToPlayer(p, packet));
    }

    public static void close(ServerPlayer p, ContinentId id) {
        AtlasService service = SERVICES.get(p.level().getServer().getLevel(id.dimension()));
        if (service != null && id.equals(service.readers.get(p.getUUID()))) service.closeReader(p.getUUID());
    }

    private void closeReader(UUID uuid) {
        this.readers.remove(uuid);
        this.waiting.remove(uuid);
        this.settlementViews.remove(uuid);
        this.verifiedRoots.remove(uuid);
        this.loading.remove(uuid);
    }

    private void loading(ServerPlayer player, ContinentId id, boolean value) {
        if (id.equals(this.readers.get(player.getUUID())) && !Objects.equals(this.loading.put(player.getUUID(), value), value))
            PacketDistributor.sendToPlayer(player, new AtlasLoadingS2CPayload(id, value));
    }

    public static void viewSettlements(ServerPlayer player, AtlasSettlementViewC2SPayload view) {
        MinecraftServer server = player.level().getServer();
        ServerLevel level = server.getLevel(view.id().dimension());
        AtlasService atlas = SERVICES.get(level);
        if (atlas == null || !supported(level) || !view.id().equals(atlas.readers.get(player.getUUID())) || !holds(player, view.id()))
            return;
        Ready ready = atlas.ready.getIfPresent(view.id());
        if (ready == null || view.layers() <= 0 || (view.layers() & ~AtlasSettlementViewC2SPayload.ALL) != 0
                || view.radius() <= 0 || view.radius() > Math.min(131072, 2 * ready.sheet.reach() + 2048)
                || Math.abs((long) view.x() - ready.sheet.centerX()) > ready.sheet.reach() + 512
                || Math.abs((long) view.z() - ready.sheet.centerZ()) > ready.sheet.reach() + 512) return;
        AtlasSettlementViewC2SPayload previous = atlas.settlementViews.put(player.getUUID(), view);
        if (previous != null && !previous.id().equals(view.id())) atlas.verifiedRoots.remove(player.getUUID());
        atlas.verifyNext(level, player);
    }

    private record SettlementReading(ChunkPos root, List<CultivationSettlements.PlannedSect> sects,
                                     Optional<BlockPos> county) {
    }

    private void verifyNext(ServerLevel level, ServerPlayer player) {
        UUID uuid = player.getUUID();
        AtlasSettlementViewC2SPayload view = this.settlementViews.get(uuid);
        if (view == null || !view.id().equals(this.readers.get(uuid)) || !holds(player, view.id()) || this.verifying.contains(uuid))
            return;
        Ready ready = this.ready.getIfPresent(view.id());
        if (ready == null) return;
        ServerChunkCache chunks = level.getChunkSource();
        CultivationRealm generator = (CultivationRealm) chunks.getGenerator();
        ChunkGeneratorStructureState state = chunks.getGeneratorState();
        AtlasRoadSurvey roadSurvey = level.getDataStorage().get(AtlasRoadSurvey.type(view.id(), this.geographySuffix));
        AtlasSettlementPlan planned = this.savedPlan(view.id());
        Set<Long> checked = this.verifiedRoots.computeIfAbsent(uuid, ignored -> new HashSet<>());
        Set<Long> roots = new HashSet<>();
        ready.predicted().stream().filter(candidate -> (view.layers() & (1 << candidate.tier().ordinal())) != 0)
                .map(SectForecast.Candidate::root)
                .filter(root -> nearView(root, view) && !this.sectDirectory.observed(view.id(), root)).forEach(root -> roots.add(root.pack()));
        if ((view.layers() & AtlasSettlementViewC2SPayload.COUNTIES) != 0)
            ready.infrastructure.counties().keySet().stream().filter(root -> nearView(ChunkPos.unpack(root), view)
                    && !observedCounty(roadSurvey, root)).forEach(roots::add);
        List<ChunkPos> batch = roots.stream().filter(root -> !checked.contains(root) && (planned == null || !planned.checked(root)))
                .sorted(Comparator.comparingLong((Long root) -> viewDistance(ChunkPos.unpack(root), view)).thenComparingLong(Long::longValue))
                .limit(4).map(ChunkPos::unpack).toList();
        if (batch.isEmpty()) {
            this.loading(player, view.id(), false);
            return;
        }
        this.loading(player, view.id(), true);
        this.verifying.add(uuid);
        CultivationSettlements settlements = generator.settlements(level.registryAccess(), state);
        StructureTemplateManager templates = level.getStructureManager();
        LevelHeightAccessor height = LevelHeightAccessor.create(level.getMinY(), level.getHeight());
        MinecraftServer server = level.getServer();
        CompletableFuture.supplyAsync(() -> batch.stream().map(root -> this.checkSite(ready, view.id(), root, settlements, height, templates)).toList(),
                this.worker).whenComplete((readings, failure) -> server.execute(() -> {
            this.verifying.remove(uuid);
            if (SERVICES.get(level) != this) return;
            if (failure != null) {
                Sect.LOGGER.error("Unable to check settlement sites on {}", view.id(), failure);
                this.loading(player, view.id(), false);
                return;
            }
            readings.forEach(reading -> checked.add(reading.root().pack()));
            ArrayList<AtlasMarker> entries = new ArrayList<>();
            AtlasRoadSurvey survey = level.getDataStorage().get(AtlasRoadSurvey.type(view.id(), this.geographySuffix));
            readings.forEach(reading -> {
                long root = reading.root().pack();
                boolean sect = ready.predicted().stream().anyMatch(candidate -> candidate.root().pack() == root);
                boolean county = ready.infrastructure.counties().containsKey(root);
                if (planned != null)
                    planned.check(root, sect && reading.sects().isEmpty(), county && reading.county().isEmpty(),
                            reading.sects().stream().map(value -> new SectForecast.Candidate(value.tier(), reading.root(), value.position())).toList());
                this.addVerified(view.id(), survey, reading, entries);
                if (county && reading.county().isEmpty()) this.updateCountyRoads(level, view.id(), root);
            });
            if (!entries.isEmpty()) this.broadcast(level, view.id(), new AtlasMarksS2CPayload(view.id(), entries));
            if (server.getPlayerList().getPlayer(uuid) == player) this.verifyNext(level, player);
        }));
    }

    private SettlementReading checkSite(Ready ready, ContinentId id, ChunkPos root, CultivationSettlements settlements,
                                        LevelHeightAccessor height, StructureTemplateManager templates) {
        SettlementCheck key = new SettlementCheck(id, root.pack());
        return this.checkedSites.asMap().computeIfAbsent(key, _ -> new SettlementReading(root,
                settlements.sectsAt(root, height, templates), ready.infrastructure.counties().containsKey(root.pack())
                ? settlements.countyPosition(root, height, templates) : Optional.empty()));
    }

    private static boolean nearView(ChunkPos root, AtlasSettlementViewC2SPayload view) {
        return Math.abs(root.getMiddleBlockX() - view.x()) <= view.radius()
                && Math.abs(root.getMiddleBlockZ() - view.z()) <= view.radius();
    }

    private static long viewDistance(ChunkPos root, AtlasSettlementViewC2SPayload view) {
        long dx = root.getMiddleBlockX() - view.x(), dz = root.getMiddleBlockZ() - view.z();
        return dx * dx + dz * dz;
    }

    private static boolean observedCounty(@Nullable AtlasRoadSurvey survey, long root) {
        return survey != null && (survey.observedCounty(root) || survey.rejected(root));
    }

    private void addVerified(ContinentId id, @Nullable AtlasRoadSurvey survey, SettlementReading reading, List<AtlasMarker> entries) {
        entries.addAll(this.sectDirectory.verify(id, reading.root(), reading.sects()));
        long root = reading.root().pack();
        if (!observedCounty(survey, root))
            entries.add(reading.county().map(position -> AtlasMarker.county(position, root,
                            this.names.rules().county(this.seed, id.dimension().identifier(), reading.root()), true, Optional.empty()))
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
                updates.put(Edge.between(reading.county(), reading.destination()),
                        this.observedRoad(reading, planned, survey));
        sendRoutePreviews(id, updates.values(), packet -> this.broadcast(level, id, packet));
    }

    private static boolean holds(ServerPlayer p, ContinentId id) {
        return isSheet(p.getMainHandItem(), id) || isSheet(p.getOffhandItem(), id);
    }

    private static boolean isSheet(ItemStack stack, ContinentId id) {
        return stack.is(SectItems.CONTINENT_MAP)
                && id.equals(stack.get(SectDataComponents.CONTINENT));
    }

    public static void edit(ServerPlayer p, ContinentId id, int x, int z, String text) {
        MinecraftServer server = p.level().getServer();
        ServerLevel level = server.getLevel(id.dimension());
        AtlasService s = SERVICES.get(level);
        if (s == null || !id.equals(s.readers.get(p.getUUID())) || !holds(p, id)) return;
        if (!supported(level)) return;
        Site site = plan(level).site(id.x(), id.z());
        if (site == null
                || Math.abs(x - site.centerX()) > site.reach()
                || Math.abs(z - site.centerZ()) > site.reach()) return;
        String label = StringUtil.filterText(text).strip();
        if (!s.update(level, id, new AtlasMarker(x, z, AtlasMarker.PIN, label)))
            message(p, "no_change");
    }

    private static void chunkLoaded(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !supported(level)) return;
        LevelChunk chunk = event.getChunk();
        Site site =
                plan(level)
                        .siteAt(chunk.getPos().getMiddleBlockX(), chunk.getPos().getMiddleBlockZ());
        if (site == null) return;
        ContinentId id = ContinentId.of(site, level.dimension());
        CultivationRealmBiomeSource source = ((CultivationRealm) level.getChunkSource().getGenerator()).getBiomeSource();
        AtlasBiomeSurvey.Reading reading = AtlasBiomeSurvey.read(chunk, site, source.biomeIds());
        level.getServer().executeIfPossible(() -> {
            AtlasService atlas = service(level);
            boolean land = plan(level).mainlandAt(chunk.getPos().getMiddleBlockX(), chunk.getPos().getMiddleBlockZ()) != null;
            if (!atlas.warmed.contains(id) && atlas.pendingPlans.size() < 8
                    && land
                    && atlas.warmed.add(id))
                atlas.prepareSettlements(id, site).exceptionally(failure -> {
                    atlas.warmed.remove(id);
                    Sect.LOGGER.error("Unable to prepare settlement plan on {}", id, failure);
                    return null;
                });
            if (reading != null) {
                AtlasSurveyS2CPayload packet = level.getDataStorage().computeIfAbsent(AtlasBiomeSurvey.type(id, atlas.surveySuffix))
                        .record(id, reading);
                if (packet != null) atlas.broadcast(level, id, packet);
            }
            List<AtlasMarker> changes = atlas.sectDirectory.observe(id, chunk);
            if (!changes.isEmpty()) atlas.broadcast(level, id, new AtlasMarksS2CPayload(id, changes));
            Optional<AtlasInfrastructure.Reading> infrastructureReading = AtlasInfrastructure.read(chunk, level.registryAccess(), level.getStructureManager());
            atlas.observeRoadRoute(level, id, chunk, infrastructureReading.flatMap(AtlasInfrastructure.Reading::county).isPresent());
            infrastructureReading.ifPresent(infrastructure -> {
                if (!level.getDataStorage().computeIfAbsent(AtlasInfrastructure.type(id, atlas.geographySuffix)).record(infrastructure))
                    return;
                infrastructure.marker(atlas.names.rules(), atlas.seed, level.dimension().identifier())
                        .ifPresent(mark -> atlas.broadcast(level, id, new AtlasMarksS2CPayload(id, List.of(mark))));
                infrastructure.villageMarker(atlas.names.rules(), atlas.seed, level.dimension().identifier())
                        .ifPresent(mark -> atlas.broadcast(level, id, new AtlasMarksS2CPayload(id, List.of(mark))));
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
        long county = packed;
        AtlasRoadSurvey survey = level.getDataStorage().computeIfAbsent(AtlasRoadSurvey.type(id, this.geographySuffix));
        if (!survey.record(new AtlasRoadSurvey.Reading(county, county, List.of(), countyExists, false, 0)) || countyExists)
            return;
        this.broadcast(level, id, new AtlasMarksS2CPayload(id, List.of(AtlasMarker.removeCounty(county))));
        this.updateCountyRoads(level, id, county);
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
                List<AtlasRoadSegment> segments = route.planned() ? route.segments() : CountyRoads.traceToCountyGates(route.segments());
                if (segments.isEmpty()) continue;
                AtlasRoadSurvey.Reading reading = route.planVersion() >= CountyRoads.LOCAL_PLAN_VERSION
                        ? routes.recordSection(route.county(), route.destination(), segments, chunk.getPos().pack(), route.planVersion())
                        : routes.recordPaved(route.county(), route.destination(), segments, chunk.getPos().pack(), Math.max(0, route.planVersion()));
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
            else if ((survey == null || !survey.rejected(link.county()) && !survey.rejected(link.destination()))
                    && permitsForecast(sites, link.county(), link.destination()))
                routes.put(edge, new RoadPreview(link.county(), link.destination(), List.of(), this.roadForecast(link), List.of(), false));
        }
        if (survey != null) for (AtlasRoadSurvey.Reading reading : survey.readings())
            if (reading.placed() && !reading.segments().isEmpty() && !reading.pavedChunks().isEmpty())
                routes.put(Edge.between(reading.county(), reading.destination()), this.observedRoad(reading, sites, survey));
        return routes;
    }

    private static boolean permitsForecast(@Nullable AtlasSettlementPlan sites, long county, long destination) {
        return sites == null || !sites.rejectedCounty(county) && !sites.rejectedCounty(destination);
    }

    private RoadPreview observedRoad(AtlasRoadSurvey.Reading reading, @Nullable AtlasSettlementPlan sites,
                                     AtlasRoadSurvey survey) {
        CountyRoads.Link guide = sites == null ? null
                : sites.plan().infrastructure().roads().get(Edge.between(reading.county(), reading.destination()));
        List<AtlasRoadSegment> forecast = guide != null && permitsForecast(sites, reading.county(), reading.destination())
                && !survey.rejected(reading.county()) && !survey.rejected(reading.destination()) ? this.roadForecast(guide) : List.of();
        return new RoadPreview(reading.county(), reading.destination(), reading.observedSegments(),
                forecast, reading.pavedChunks(), true);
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

    private void broadcast(
            ServerLevel level,
            ContinentId id,
            CustomPacketPayload packet) {
        this.readers.forEach(
                (uuid, sheet) -> {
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
}
