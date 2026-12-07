package com.iafenvoy.mxt.sect.atlas;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.hash.Hashing;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.model.AtlasMarker;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoad;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNamingData;
import com.iafenvoy.mxt.sect.atlas.storage.*;
import com.iafenvoy.mxt.sect.network.payload.AtlasMarksS2CPayload;
import com.iafenvoy.mxt.sect.network.payload.AtlasNeighbor;
import com.iafenvoy.mxt.sect.network.payload.AtlasRoadPreviewsS2CPayload;
import com.iafenvoy.mxt.sect.network.payload.AtlasRoadPreviewsS2CPayload.RoadPreview;
import com.iafenvoy.mxt.sect.network.payload.AtlasRoadsS2CPayload;
import com.iafenvoy.mxt.sect.network.payload.AtlasSettlementViewC2SPayload;
import com.iafenvoy.mxt.sect.network.payload.AtlasSheetS2CPayload;
import com.iafenvoy.mxt.sect.network.payload.AtlasSurveyS2CPayload;
import com.iafenvoy.mxt.sect.network.payload.PlateMapS2CPayload;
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
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadStructure;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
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
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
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
    public static final ResourceKey<Level> DIMENSION =
            ResourceKey.create(Registries.DIMENSION, Sect.id("cultivation"));
    private static final Map<MinecraftServer, AtlasService> SERVICES = new IdentityHashMap<>();
    private final ExecutorService worker =
            Executors.newSingleThreadExecutor(
                    Thread.ofPlatform().name("Sect atlas").daemon().factory());

    private record Ready(AtlasSheetS2CPayload sheet, List<SectForecast.Candidate> predicted,
                         CountyRoads.Preview infrastructure) {
    }

    private record RoadCheck(ContinentId continent, long county) {
    }

    private final Cache<ContinentId, Ready> ready =
            CacheBuilder.newBuilder().maximumSize(16).build();
    private final Set<ContinentId> pending = new HashSet<>();
    private final Map<UUID, ContinentId> discovered = new HashMap<>(), readers = new HashMap<>();
    private final Set<UUID> waiting = new HashSet<>();
    private final Map<UUID, AtlasSettlementViewC2SPayload> settlementViews = new HashMap<>();
    private final Map<UUID, Set<Long>> verifiedRoots = new HashMap<>();
    private final Set<UUID> verifying = new HashSet<>();
    private final Set<RoadCheck> verifyingRoads = new HashSet<>();
    private final Set<ServerPlayer> plateRequests = new HashSet<>();
    private final Path directory;
    private final List<Identifier> biomeIds;
    private final String seedSuffix;
    private final String surveySuffix;
    private final String geographySuffix;
    private final AtlasNamingData names;
    private final SectDirectory sectDirectory;
    private final long seed;

    private AtlasService(ServerLevel level) {
        this.names = AtlasNamingData.get(level);
        this.seed = level.getSeed();
        CultivationRealmPlan plan = plan(level);
        CultivationRealm generator = (CultivationRealm) level.getChunkSource().getGenerator();
        LevelStem stem = level.registryAccess().lookupOrThrow(Registries.LEVEL_STEM)
                .getOrThrow(Registries.levelToLevelStem(level.dimension())).value();
        this.seedSuffix = generator.salt() != 0 && stem.seedOverride().isEmpty()
                ? "_seed_" + Long.toUnsignedString(this.seed, 16) : "";
        String geographySuffix = ContinentId.LAYOUT_SUFFIX + plan.atlasCacheSuffix() + this.seedSuffix;
        this.geographySuffix = geographySuffix;
        this.sectDirectory = new SectDirectory(level, plan, this.names.rules(), this.worker, geographySuffix, this.seedSuffix);
        CultivationRealmBiomeSource source = generator.getBiomeSource();
        this.biomeIds = source.biomeIds();
        String biomeSuffix = source.hasBiomeOverrides() ? "_" + Hashing.sha256()
                .hashString(this.biomeIds.toString(), StandardCharsets.UTF_8).toString().substring(0, 24) : "";
        this.surveySuffix = "_v3" + geographySuffix + biomeSuffix;
        this.directory =
                DimensionType.getStorageFolder(
                                DIMENSION, level.getServer().getWorldPath(LevelResource.ROOT))
                        .resolve("data/sect/atlas_v3" + geographySuffix);
    }

    public static void register() {
        IEventBus bus = NeoForge.EVENT_BUS;
        bus.addListener(AtlasService::discover);
        bus.addListener(AtlasService::chunkLoaded);
        bus.addListener(
                (PlayerEvent.PlayerLoggedOutEvent e) -> {
                    if (e.getEntity() instanceof ServerPlayer p) {
                        AtlasService service = SERVICES.get(p.level().getServer());
                        if (service != null) {
                            service.readers.remove(p.getUUID());
                            service.discovered.remove(p.getUUID());
                            service.waiting.remove(p.getUUID());
                            service.settlementViews.remove(p.getUUID());
                            service.verifiedRoots.remove(p.getUUID());
                        }
                    }
                });
        bus.addListener(
                (ServerStoppingEvent e) -> {
                    AtlasService service = SERVICES.remove(e.getServer());
                    if (service != null) {
                        service.sectDirectory.stop();
                        service.worker.shutdownNow();
                    }
                });
    }

    private static AtlasService service(ServerLevel level) {
        return SERVICES.computeIfAbsent(level.getServer(), ignored -> new AtlasService(level));
    }

    public static CultivationRealmPlan plan(ServerLevel level) {
        return CultivationRealmTerrain.plan(level.getChunkSource().randomState().sampler());
    }

    public static boolean supported(ServerLevel level) {
        return level != null
                && level.dimension().equals(DIMENSION)
                && level.getChunkSource().getGenerator() instanceof CultivationRealm;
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
        CultivationRealmPlan plan = plan(level).independentSurvey();
        MinecraftServer server = level.getServer();
        CompletableFuture.supplyAsync(() -> {
            PlateCartography.Chart chart = plan.plateChart(x, z);
            List<AtlasNeighbor> continents = chart.sites().stream()
                    .filter(site -> Math.abs(site.centerX() - x) <= chart.reach() && Math.abs(site.centerZ() - z) <= chart.reach())
                    .map(site -> new AtlasNeighbor((int) (site.centerX() - x), (int) (site.centerZ() - z),
                            atlas.names.continent(atlas.seed, DIMENSION.identifier(), ContinentId.of(site), plan)))
                    .toList();
            return new PlateMapS2CPayload(x, z, chart.reach(), chart.land(), chart.edges(), continents);
        }, atlas.worker).whenComplete((chart, failure) -> server.execute(() -> {
            atlas.plateRequests.remove(player);
            if (SERVICES.get(server) != atlas || server.getPlayerList().getPlayer(player.getUUID()) != player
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
        // Several geography zones can use the same biome. Classify water by geography.
        int x = QuartPos.toBlock(QuartPos.fromBlock(blockX));
        int z = QuartPos.toBlock(QuartPos.fromBlock(blockZ));
        CultivationRealmPlan.Column column = plan.sample(x, z);
        Site site = column.continent();
        return column.zone() == CultivationRealmPlan.Zone.ENDLESS_SEA || site == null
                ? null : plan.siteInWorld(site.gridX(), site.gridZ());
    }

    public static Optional<ContinentId> continentAt(ServerLevel level, int x, int z) {
        if (!supported(level)) return Optional.empty();
        return Optional.ofNullable(nearbyContinent(x, z, plan(level))).map(ContinentId::of);
    }

    public static CompletableFuture<List<SectInfo>> sects(ServerLevel level, ContinentId id) {
        if (!supported(level)) return CompletableFuture.completedFuture(List.of());
        if (!level.getServer().isSameThread())
            throw new IllegalStateException("Sect queries must start on the server thread");
        if (!id.withinWorldGrid()) return CompletableFuture.completedFuture(List.of());
        Site site = plan(level).siteInWorld(id.x(), id.z());
        if (site == null) return CompletableFuture.completedFuture(List.of());
        AtlasService atlas = service(level);
        Ready known = atlas.ready.getIfPresent(id);
        CompletableFuture<List<SectForecast.Candidate>> pending = known == null ? atlas.sectDirectory.request(site) : CompletableFuture.completedFuture(known.predicted);
        return pending.thenApply(predicted -> atlas.sectDirectory.snapshot(id, predicted));
    }

    private static void discover(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)
                || (p.tickCount + p.getId()) % 80 != 0
                || !supported(p.level())) return;
        ServerLevel level = p.level();
        CultivationRealmPlan plan = plan(level);
        Site site = nearbyContinent(p, plan);
        if (site == null) return;
        AtlasService service = service(level);
        ContinentId id = ContinentId.of(site);
        if (id.equals(service.discovered.get(p.getUUID()))) return;
        if (service.request(level, plan, site)) service.discovered.put(p.getUUID(), id);
    }

    public static void use(ServerPlayer p, ItemStack stack) {
        ContinentId id = stack.get(SectDataComponents.CONTINENT);
        ServerLevel level = p.level().getServer().getLevel(DIMENSION);
        if (!supported(level)) {
            message(p, id == null ? "unbound" : "failed");
            return;
        }
        if (id == null && p.level() != level) {
            message(p, "unbound");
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
            if (!service.request(level, plan, site)) {
                message(p, "busy");
                return;
            }
            ContinentId bound = ContinentId.of(site);
            stack.set(SectDataComponents.CONTINENT, bound);
            service.nameChart(stack, bound, plan);
            p.awardStat(Stats.ITEM_USED.get(stack.getItem()));
            level.playSound(null, p, SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, p.getSoundSource(), 1.0F, 1.0F);
            message(p, "draw_started");
            return;
        }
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
        AtlasName name = this.names.continent(this.seed, DIMENSION.identifier(), id, plan);
        stack.set(DataComponents.ITEM_NAME, name.chartItemName());
    }

    private boolean request(ServerLevel level, CultivationRealmPlan plan, Site site) {
        ContinentId id = ContinentId.of(site);
        if (this.ready.getIfPresent(id) != null || this.pending.contains(id)) return true;
        if (this.pending.size() >= 32) return false;
        this.pending.add(id);
        MinecraftServer server = level.getServer();
        ChunkGeneratorStructureState roadState = level.getChunkSource().getGeneratorState();
        RegistryAccess registries = level.registryAccess();
        CultivationRealm generator = (CultivationRealm) level.getChunkSource().getGenerator();
        StructureTemplateManager templates = level.getStructureManager();
        LevelHeightAccessor height = LevelHeightAccessor.create(level.getMinY(), level.getHeight());
        boolean structures = level.structureManager().shouldGenerateStructures();
        CompletableFuture.supplyAsync(
                        () -> {
                            try {
                                AtlasSheetStore.Raster raster = AtlasSheetStore.loadOrDraw(this.directory, plan, site);
                                return new AtlasSheetS2CPayload(
                                        id,
                                        (int) site.centerX(),
                                        (int) site.centerZ(),
                                        site.reach(),
                                        raster.packed(),
                                        this.names.continent(this.seed, DIMENSION.identifier(), id, plan),
                                        this.names.rules().domains(
                                                this.seed, DIMENSION.identifier(), id, raster.themes()),
                                        this.neighbors(plan, site),
                                        this.biomeIds);
                            } catch (IOException e) {
                                throw new UncheckedIOException(e);
                            }
                        },
                        this.worker)
                .thenCombineAsync(this.sectDirectory.request(site),
                        (sheet, sects) -> new Ready(sheet, sects, structures
                                ? CountyRoads.preview(generator, registries, roadState, height, templates, plan.independentSurvey(), site)
                                : CountyRoads.Preview.EMPTY), this.worker)
                .whenComplete(
                        (result, failure) ->
                                server.execute(
                                        () -> {
                                            if (SERVICES.get(server) != this) return;
                                            this.pending.remove(id);
                                            if (failure == null) this.ready.put(id, result);
                                            else {
                                                Sect.LOGGER.error(
                                                        "Unable to prepare atlas {}", id, failure);
                                                this.discovered.values().removeIf(id::equals);
                                            }
                                            for (UUID uuid : List.copyOf(this.waiting)) {
                                                if (!id.equals(this.readers.get(uuid))) continue;
                                                ServerPlayer player = server.getPlayerList().getPlayer(uuid);
                                                if (player == null) continue;
                                                if (failure == null && holds(player, id))
                                                    this.deliver(level, player, result);
                                                else {
                                                    close(player, id);
                                                    if (failure != null) message(player, "failed");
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
                        this.names.continent(this.seed, DIMENSION.identifier(), ContinentId.of(site), plan)))
                .toList();
    }

    private void deliver(ServerLevel level, ServerPlayer p, Ready result) {
        this.waiting.remove(p.getUUID());
        AtlasSheetS2CPayload sheet = result.sheet;
        ContinentId id = sheet.id();
        PacketDistributor.sendToPlayer(p, sheet);
        ArrayList<AtlasMarker> entries = new ArrayList<>();
        AtlasAnnotations annotations = level.getDataStorage().get(AtlasAnnotations.type(id, this.seedSuffix));
        if (annotations != null)
            for (AtlasMarker mark : annotations.all()) if (mark.kind() == AtlasMarker.PIN) entries.add(mark);
        entries.addAll(this.sectDirectory.markers(id, result.predicted));
        AtlasInfrastructure infrastructure = level.getDataStorage().get(AtlasInfrastructure.type(id, this.geographySuffix));
        AtlasRoadSurvey roadSurvey = level.getDataStorage().get(AtlasRoadSurvey.type(id, this.geographySuffix));
        Set<Long> recorded = new HashSet<>();
        List<RoadPreview> routes = new ArrayList<>();
        result.infrastructure.roads().forEach((edge, link) -> {
            if (roadSurvey == null || !roadSurvey.resolved(edge) && !roadSurvey.rejected(link.county()) && !roadSurvey.rejected(link.destination()))
                routes.add(new RoadPreview(link.county(), link.destination(), link.segments(), false));
        });
        if (roadSurvey != null) for (AtlasRoadSurvey.Reading reading : roadSurvey.readings())
            if (!reading.segments().isEmpty() && !roadSurvey.rejected(reading.county()) && !roadSurvey.rejected(reading.destination()))
                routes.add(fittedRoad(reading.county(), reading.destination(), reading.segments()));
        for (int i = 0; i < routes.size(); i += 64)
            PacketDistributor.sendToPlayer(p, new AtlasRoadPreviewsS2CPayload(id, routes.subList(i, Math.min(i + 64, routes.size()))));
        if (infrastructure != null) {
            List<AtlasRoad> roads = new ArrayList<>();
            for (AtlasInfrastructure.Reading reading : infrastructure.readings()) {
                recorded.add(reading.root());
                reading.marker(this.names.rules(), this.seed, level.dimension().identifier()).ifPresent(entries::add);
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
            if (!recorded.contains(root) && (roadSurvey == null || !roadSurvey.rejected(root)))
                entries.add(AtlasMarker.county(position, root,
                        this.names.rules().county(this.seed, level.dimension().identifier(), ChunkPos.unpack(root)),
                        true, Optional.empty()));
        });
        for (int i = 0; i < entries.size(); i += 256)
            PacketDistributor.sendToPlayer(
                    p,
                    new AtlasMarksS2CPayload(
                            id, entries.subList(i, Math.min(i + 256, entries.size()))));
        AtlasBiomeSurvey survey = level.getDataStorage().get(AtlasBiomeSurvey.type(id, this.surveySuffix));
        if (survey != null) survey.send(id, packet -> PacketDistributor.sendToPlayer(p, packet));
        if (roadSurvey != null) this.verifyRoads(level, id, roadSurvey, result.infrastructure.roads().values());
    }

    public static void close(ServerPlayer p, ContinentId id) {
        AtlasService service = SERVICES.get(p.level().getServer());
        if (service != null && service.readers.remove(p.getUUID(), id)) {
            service.waiting.remove(p.getUUID());
            service.settlementViews.remove(p.getUUID());
            service.verifiedRoots.remove(p.getUUID());
        }
    }

    public static void viewSettlements(ServerPlayer player, AtlasSettlementViewC2SPayload view) {
        MinecraftServer server = player.level().getServer();
        AtlasService atlas = SERVICES.get(server);
        ServerLevel level = server.getLevel(DIMENSION);
        if (atlas == null || !supported(level) || !view.id().equals(atlas.readers.get(player.getUUID())) || !holds(player, view.id()))
            return;
        Ready ready = atlas.ready.getIfPresent(view.id());
        if (ready == null || view.radius() <= 0 || view.radius() > 8192
                || Math.abs((long) view.x() - ready.sheet.centerX()) > ready.sheet.reach() + 512
                || Math.abs((long) view.z() - ready.sheet.centerZ()) > ready.sheet.reach() + 512) return;
        AtlasSettlementViewC2SPayload previous = atlas.settlementViews.put(player.getUUID(), view);
        if (previous != null && !previous.id().equals(view.id())) atlas.verifiedRoots.remove(player.getUUID());
        atlas.verifyNext(level, player);
    }

    private record SettlementReading(ChunkPos root, List<CultivationSettlements.PlannedSect> sects) {
    }

    private void verifyNext(ServerLevel level, ServerPlayer player) {
        UUID uuid = player.getUUID();
        AtlasSettlementViewC2SPayload view = this.settlementViews.get(uuid);
        if (view == null || !view.id().equals(this.readers.get(uuid)) || !holds(player, view.id()) || this.verifying.contains(uuid))
            return;
        Ready ready = this.ready.getIfPresent(view.id());
        if (ready == null) return;
        Set<Long> checked = this.verifiedRoots.computeIfAbsent(uuid, ignored -> new HashSet<>());
        List<ChunkPos> batch = ready.predicted().stream().map(SectForecast.Candidate::root).distinct()
                .filter(root -> !checked.contains(root.pack()))
                .filter(root -> Math.abs(root.getMiddleBlockX() - view.x()) <= view.radius()
                        && Math.abs(root.getMiddleBlockZ() - view.z()) <= view.radius())
                .sorted(Comparator.comparingLong(root -> {
                    long dx = root.getMiddleBlockX() - view.x(), dz = root.getMiddleBlockZ() - view.z();
                    return dx * dx + dz * dz;
                })).limit(4).toList();
        if (batch.isEmpty()) return;
        this.verifying.add(uuid);
        batch.forEach(root -> checked.add(root.pack()));
        ServerChunkCache chunks = level.getChunkSource();
        CultivationRealm generator = (CultivationRealm) chunks.getGenerator();
        ChunkGeneratorStructureState state = chunks.getGeneratorState();
        CultivationSettlements settlements = generator.settlements(level.registryAccess(), state);
        StructureTemplateManager templates = level.getStructureManager();
        LevelHeightAccessor height = LevelHeightAccessor.create(level.getMinY(), level.getHeight());
        MinecraftServer server = level.getServer();
        CompletableFuture.supplyAsync(() -> batch.stream()
                        .map(root -> new SettlementReading(root, settlements.sectsAt(root, height, templates))).toList(),
                this.worker).whenComplete((readings, failure) -> server.execute(() -> {
            this.verifying.remove(uuid);
            if (SERVICES.get(server) != this || server.getPlayerList().getPlayer(uuid) != player) return;
            if (view.id().equals(this.readers.get(uuid)) && this.verifiedRoots.get(uuid) == checked && holds(player, view.id())) {
                if (failure == null) this.sendVerified(player, view.id(), readings);
                else Sect.LOGGER.error("Unable to check settlement sites on {}", view.id(), failure);
            }
            this.verifyNext(level, player);
        }));
    }

    private void sendVerified(ServerPlayer player, ContinentId id, List<SettlementReading> readings) {
        ArrayList<AtlasMarker> entries = new ArrayList<>();
        for (SettlementReading reading : readings)
            entries.addAll(this.sectDirectory.verify(id, reading.root(), reading.sects()));
        if (!entries.isEmpty()) PacketDistributor.sendToPlayer(player, new AtlasMarksS2CPayload(id, entries));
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
        AtlasService s = SERVICES.get(server);
        if (s == null || !id.equals(s.readers.get(p.getUUID())) || !holds(p, id)) return;
        ServerLevel level = server.getLevel(DIMENSION);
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
        ContinentId id = ContinentId.of(site);
        CultivationRealmBiomeSource source = ((CultivationRealm) level.getChunkSource().getGenerator()).getBiomeSource();
        AtlasBiomeSurvey.Reading reading = AtlasBiomeSurvey.read(chunk, site, source.biomeIds());
        level.getServer().executeIfPossible(() -> {
            AtlasService atlas = service(level);
            if (reading != null) {
                AtlasSurveyS2CPayload packet = level.getDataStorage().computeIfAbsent(AtlasBiomeSurvey.type(id, atlas.surveySuffix))
                        .record(id, reading);
                if (packet != null) atlas.broadcast(level, id, packet);
            }
            List<AtlasMarker> changes = atlas.sectDirectory.observe(id, chunk);
            if (!changes.isEmpty()) atlas.broadcast(level, id, new AtlasMarksS2CPayload(id, changes));
            Optional<AtlasInfrastructure.Reading> infrastructureReading = AtlasInfrastructure.read(chunk, level.getStructureManager());
            atlas.observeRoadRoute(level, id, chunk, infrastructureReading.flatMap(AtlasInfrastructure.Reading::county).isPresent());
            infrastructureReading.ifPresent(infrastructure -> {
                if (!level.getDataStorage().computeIfAbsent(AtlasInfrastructure.type(id, atlas.geographySuffix)).record(infrastructure))
                    return;
                infrastructure.marker(atlas.names.rules(), atlas.seed, level.dimension().identifier())
                        .ifPresent(mark -> atlas.broadcast(level, id, new AtlasMarksS2CPayload(id, List.of(mark))));
                sendRoads(id, infrastructure.roads(), packet -> atlas.broadcast(level, id, packet));
            });
        });
    }

    private void observeRoadRoute(ServerLevel level, ContinentId id, LevelChunk chunk, boolean countyExists) {
        for (StructureStart start : chunk.getAllStarts().values()) {
            if (!start.isValid() || !(start.getStructure() instanceof CountyRoadStructure)) continue;
            for (StructurePiece piece : start.getPieces()) {
                if (!(piece instanceof SectStairway stairs) || stairs.countyRoute() == null) continue;
                SectStairway.CountyRoute route = stairs.countyRoute();
                ChunkPos countyRoot = ChunkPos.unpack(route.county());
                Site site = plan(level).siteAt(countyRoot.getMiddleBlockX(), countyRoot.getMiddleBlockZ());
                if (site == null) continue;
                ContinentId owner = ContinentId.of(site);
                AtlasRoadSurvey routes = level.getDataStorage().computeIfAbsent(AtlasRoadSurvey.type(owner, this.geographySuffix));
                if (!routes.rejected(route.county()) && !routes.rejected(route.destination())
                        && routes.record(new AtlasRoadSurvey.Reading(route.county(), route.destination(), route.segments(), true)))
                    this.broadcast(level, owner, new AtlasRoadPreviewsS2CPayload(owner,
                            List.of(fittedRoad(route.county(), route.destination(), route.segments()))));
            }
        }
        ChunkPos root = chunk.getPos();
        if (!CountyRoads.isCountyCandidate(level.registryAccess(), level.getChunkSource().getGeneratorState(), root))
            return;
        long county = root.pack();
        AtlasRoadSurvey survey = level.getDataStorage().computeIfAbsent(AtlasRoadSurvey.type(id, this.geographySuffix));
        if (survey.record(new AtlasRoadSurvey.Reading(county, county, List.of(), countyExists)) && !countyExists) {
            this.broadcast(level, id, new AtlasMarksS2CPayload(id, List.of(AtlasMarker.removeCounty(county))));
            for (AtlasRoadSurvey.Reading reading : survey.readings())
                if ((reading.county() == county || reading.destination() == county) && !reading.segments().isEmpty())
                    this.broadcast(level, id, new AtlasRoadPreviewsS2CPayload(id,
                            List.of(new RoadPreview(reading.county(), reading.destination(), List.of(), true))));
            Ready snapshot = this.ready.getIfPresent(id);
            if (snapshot != null) snapshot.infrastructure.roads().forEach((edge, link) -> {
                if ((link.county() == county || link.destination() == county) && !survey.resolved(edge))
                    this.broadcast(level, id, new AtlasRoadPreviewsS2CPayload(id,
                            List.of(new RoadPreview(link.county(), link.destination(), List.of(), false))));
            });
        }
        Ready snapshot = this.ready.getIfPresent(id);
        if (countyExists && snapshot != null)
            this.verifyRoads(level, id, survey, snapshot.infrastructure.roads().values().stream()
                    .filter(link -> link.county() == county || link.destination() == county).toList());
    }

    private void verifyRoads(ServerLevel level, ContinentId id, AtlasRoadSurvey survey, Collection<CountyRoads.Link> links) {
        Map<Long, List<CountyRoads.Link>> checks = new HashMap<>();
        for (CountyRoads.Link link : links) {
            if (survey.resolved(CountyRoads.Edge.between(link.county(), link.destination())) ||
                    survey.rejected(link.county()) || survey.rejected(link.destination()) ||
                    !survey.observedCounty(link.county()) && !survey.observedCounty(link.destination())) continue;
            checks.computeIfAbsent(link.county(), ignored -> new ArrayList<>()).add(link);
        }
        if (checks.isEmpty()) return;
        ServerChunkCache chunks = level.getChunkSource();
        MinecraftServer server = level.getServer();
        RegistryAccess registries = level.registryAccess();
        ChunkGenerator generator = chunks.getGenerator();
        ChunkGeneratorStructureState state = chunks.getGeneratorState();
        StructureTemplateManager templates = level.getStructureManager();
        LevelHeightAccessor height = LevelHeightAccessor.create(level.getMinY(), level.getHeight());
        checks.forEach((county, candidates) -> {
            RoadCheck check = new RoadCheck(id, county);
            if (!this.verifyingRoads.add(check)) return;
            CompletableFuture.supplyAsync(() -> CountyRoads.plannedRoutes(generator, registries, state, height, templates,
                    ChunkPos.unpack(county)), this.worker).whenComplete((routes, failure) -> server.execute(() -> {
                this.verifyingRoads.remove(check);
                if (SERVICES.get(server) != this) return;
                if (failure != null) {
                    Sect.LOGGER.error("Unable to verify county roads on {}", id, failure);
                    return;
                }
                List<RoadPreview> updates = new ArrayList<>();
                for (CountyRoads.Link candidate : candidates) {
                    long destination = candidate.destination();
                    if (survey.resolved(CountyRoads.Edge.between(county, destination)) ||
                            survey.rejected(county) || survey.rejected(destination)) continue;
                    List<AtlasRoadSegment> segments = routes.stream().filter(route -> route.destination() == destination)
                            .map(CountyRoads.Link::segments).findFirst().orElseGet(List::of);
                    if (survey.record(new AtlasRoadSurvey.Reading(county, destination, segments, !segments.isEmpty())))
                        updates.add(fittedRoad(county, destination, segments));
                }
                if (!updates.isEmpty()) this.broadcast(level, id, new AtlasRoadPreviewsS2CPayload(id, updates));
                Ready snapshot = this.ready.getIfPresent(id);
                if (snapshot != null)
                    this.verifyRoads(level, id, survey, snapshot.infrastructure.roads().values().stream()
                            .filter(link -> link.county() == county).toList());
            }));
        });
    }

    private static RoadPreview fittedRoad(long county, long destination, List<AtlasRoadSegment> trace) {
        return new RoadPreview(county, destination, CountyRoads.traceToCountyGates(trace), true);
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
