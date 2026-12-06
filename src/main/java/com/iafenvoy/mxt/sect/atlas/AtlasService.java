package com.iafenvoy.mxt.sect.atlas;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.hash.Hashing;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.registry.SectDataComponents;
import com.iafenvoy.mxt.sect.registry.SectItems;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealm;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealmPlan.Site;
import com.iafenvoy.mxt.sect.worldgen.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.worldgen.structure.SectForecast;
import net.minecraft.core.QuartPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.stats.Stats;
import net.minecraft.util.StringUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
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

    private record Ready(AtlasPackets.Sheet sheet, List<SectForecast.Candidate> predicted) {
    }

    private final Cache<ContinentId, Ready> ready =
            CacheBuilder.newBuilder().maximumSize(16).build();
    private final Set<ContinentId> pending = new HashSet<>();
    private final Map<UUID, ContinentId> discovered = new HashMap<>(), readers = new HashMap<>();
    private final Set<UUID> waiting = new HashSet<>();
    private final Path directory;
    private final List<Identifier> biomeIds;
    private final String seedSuffix;
    private final String surveySuffix;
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
        this.sectDirectory = new SectDirectory(level, plan, this.names.rules(), this.worker, geographySuffix, this.seedSuffix);
        CultivationRealmBiomeSource source = generator.getBiomeSource();
        this.biomeIds = source.biomeIds();
        String biomeSuffix = source.hasBiomeOverrides() ? "_" + Hashing.sha256()
                .hashString(this.biomeIds.toString(), StandardCharsets.UTF_8).toString().substring(0, 24) : "";
        this.surveySuffix = "_v3" + geographySuffix + biomeSuffix;
        this.directory =
                DimensionType.getStorageFolder(
                                DIMENSION, level.getServer().getWorldPath(LevelResource.ROOT))
                        .resolve("data/sect/atlas_v2" + geographySuffix);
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

    static CultivationRealmPlan plan(ServerLevel level) {
        return CultivationRealmTerrain.plan(level.getChunkSource().randomState().sampler());
    }

    static boolean supported(ServerLevel level) {
        return level != null
                && level.dimension().equals(DIMENSION)
                && level.getChunkSource().getGenerator() instanceof CultivationRealm;
    }

    private static @Nullable Site nearbyContinent(ServerPlayer player, CultivationRealmPlan plan) {
        return nearbyContinent(player.getBlockX(), player.getBlockZ(), plan);
    }

    static @Nullable Site nearbyContinent(int blockX, int blockZ, CultivationRealmPlan plan) {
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

    static void use(ServerPlayer p, ItemStack stack) {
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
        stack.set(DataComponents.ITEM_NAME, Component.translatableWithFallback(
                "atlas.sect.named_chart_item", "Chart of %2$s", name.zh(), name.en()));
    }

    private boolean request(ServerLevel level, CultivationRealmPlan plan, Site site) {
        ContinentId id = ContinentId.of(site);
        if (this.ready.getIfPresent(id) != null || this.pending.contains(id)) return true;
        if (this.pending.size() >= 32) return false;
        this.pending.add(id);
        MinecraftServer server = level.getServer();
        CompletableFuture.supplyAsync(
                        () -> {
                            try {
                                AtlasSheetStore.Raster raster = AtlasSheetStore.loadOrDraw(this.directory, plan, site);
                                return new AtlasPackets.Sheet(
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
                .thenCombine(this.sectDirectory.request(site), Ready::new)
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

    private List<AtlasPackets.Neighbor> neighbors(CultivationRealmPlan plan, Site origin) {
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
                .map(site -> new AtlasPackets.Neighbor(
                        (int) (site.centerX() - origin.centerX()), (int) (site.centerZ() - origin.centerZ()),
                        this.names.continent(this.seed, DIMENSION.identifier(), ContinentId.of(site), plan)))
                .toList();
    }

    private void deliver(ServerLevel level, ServerPlayer p, Ready result) {
        this.waiting.remove(p.getUUID());
        AtlasPackets.Sheet sheet = result.sheet;
        ContinentId id = sheet.id();
        PacketDistributor.sendToPlayer(p, sheet);
        ArrayList<AtlasMarker> entries = new ArrayList<>();
        AtlasAnnotations annotations = level.getDataStorage().get(AtlasAnnotations.type(id, this.seedSuffix));
        if (annotations != null)
            for (AtlasMarker mark : annotations.all()) if (mark.kind() == AtlasMarker.PIN) entries.add(mark);
        for (SectInfo info : this.sectDirectory.snapshot(id, result.predicted)) entries.add(AtlasMarker.sect(info));
        for (int i = 0; i < entries.size(); i += 256)
            PacketDistributor.sendToPlayer(
                    p,
                    new AtlasPackets.Marks(
                            id, entries.subList(i, Math.min(i + 256, entries.size()))));
        AtlasBiomeSurvey survey = level.getDataStorage().get(AtlasBiomeSurvey.type(id, this.surveySuffix));
        if (survey != null) survey.send(id, packet -> PacketDistributor.sendToPlayer(p, packet));
    }

    static void close(ServerPlayer p, ContinentId id) {
        AtlasService service = SERVICES.get(p.level().getServer());
        if (service != null && service.readers.remove(p.getUUID(), id))
            service.waiting.remove(p.getUUID());
    }

    private static boolean holds(ServerPlayer p, ContinentId id) {
        return isSheet(p.getMainHandItem(), id) || isSheet(p.getOffhandItem(), id);
    }

    private static boolean isSheet(ItemStack stack, ContinentId id) {
        return stack.is(SectItems.CONTINENT_MAP)
                && id.equals(stack.get(SectDataComponents.CONTINENT));
    }

    static void edit(ServerPlayer p, AtlasPackets.Edit edit) {
        MinecraftServer server = p.level().getServer();
        AtlasService s = SERVICES.get(server);
        ContinentId id = edit.id();
        if (s == null || !id.equals(s.readers.get(p.getUUID())) || !holds(p, id)) return;
        ServerLevel level = server.getLevel(DIMENSION);
        if (!supported(level)) return;
        Site site = plan(level).site(id.x(), id.z());
        if (site == null
                || Math.abs(edit.x() - site.centerX()) > site.reach()
                || Math.abs(edit.z() - site.centerZ()) > site.reach()) return;
        String label = StringUtil.filterText(edit.label()).strip();
        if (!s.update(level, id, new AtlasMarker(edit.x(), edit.z(), AtlasMarker.PIN, label)))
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
                AtlasPackets.Survey packet = level.getDataStorage().computeIfAbsent(AtlasBiomeSurvey.type(id, atlas.surveySuffix))
                        .record(id, reading);
                if (packet != null) atlas.broadcast(level, id, packet);
            }
            List<AtlasMarker> changes = atlas.sectDirectory.observe(id, chunk);
            if (!changes.isEmpty()) atlas.broadcast(level, id, new AtlasPackets.Marks(id, changes));
        });
    }

    private boolean update(ServerLevel level, ContinentId id, AtlasMarker mark) {
        if (!level.getDataStorage().computeIfAbsent(AtlasAnnotations.type(id, this.seedSuffix)).update(mark))
            return false;
        this.broadcast(level, id, new AtlasPackets.Marks(id, List.of(mark)));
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
