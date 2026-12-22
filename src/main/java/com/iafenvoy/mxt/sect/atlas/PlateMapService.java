package com.iafenvoy.mxt.sect.atlas;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.AtlasNeighbor;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNaming;
import com.iafenvoy.mxt.sect.network.payload.PlateMapS2CPayload;
import com.iafenvoy.mxt.sect.registry.SectItems;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.geography.PlateCartography;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;

/**
 * Serves creative-mode plate surveys from a dedicated worker and geographic cache.
 */
@EventBusSubscriber
public final class PlateMapService {
    private static final int MAX_REQUESTS = 8;
    private static final Map<ServerLevel, PlateMapService> SERVICES = new IdentityHashMap<>();
    private final ExecutorService worker;
    private final Set<ServerPlayer> requests = new HashSet<>();
    private final CultivationRealmPlan survey;
    private final long seed;
    private final ResourceKey<Level> dimension;

    private PlateMapService(ServerLevel level) {
        this.worker = ((CultivationRealmChunkGenerator) level.getChunkSource().getGenerator()).priority().atlasWorker("Sect plate map");
        this.survey = CultivationRealmTerrain.plan(level).independentSurvey();
        this.seed = level.getSeed();
        this.dimension = level.dimension();
    }

    public static void open(ServerPlayer player) {
        ServerLevel level = player.level();
        if (!player.isCreative() || !CultivationRealmChunkGenerator.supports(level)) {
            String error = player.isCreative() ? "dimension" : "creative_only";
            player.sendOverlayMessage(Component.translatable("plate_map.sect." + error));
            return;
        }
        SERVICES.computeIfAbsent(level, PlateMapService::new).request(level, player);
    }

    private void request(ServerLevel level, ServerPlayer player) {
        if (this.requests.contains(player)) return;
        if (this.requests.size() >= MAX_REQUESTS) {
            player.sendOverlayMessage(Component.translatable("atlas.sect.busy"));
            return;
        }
        AtlasNaming names = AtlasNaming.get(level);
        this.requests.add(player);
        int x = player.getBlockX(), z = player.getBlockZ();
        MinecraftServer server = level.getServer();
        CompletableFuture.supplyAsync(() -> this.chart(x, z, names), this.worker).whenComplete((chart, failure) -> server.execute(() -> {
            this.requests.remove(player);
            if (SERVICES.get(level) != this || server.getPlayerList().getPlayer(player.getUUID()) != player
                    || player.level() != level || !player.isCreative()
                    || !player.getMainHandItem().is(SectItems.PLATE_MAP) && !player.getOffhandItem().is(SectItems.PLATE_MAP))
                return;
            if (failure == null) {
                if (names == AtlasNaming.get(level)) PacketDistributor.sendToPlayer(player, chart);
                else this.request(level, player);
            } else {
                Sect.LOGGER.error("Unable to prepare plate map", failure);
                player.sendOverlayMessage(Component.translatable("atlas.sect.failed"));
            }
        }));
    }

    private PlateMapS2CPayload chart(int x, int z, AtlasNaming names) {
        WorldgenPriority.checkpoint();
        PlateCartography.Chart chart = this.survey.plateChart(x, z);
        Identifier dimensionId = this.dimension.identifier();
        List<AtlasNeighbor> continents = chart.sites().stream()
                .filter(site -> Math.abs(site.centerX() - x) <= chart.reach() && Math.abs(site.centerZ() - z) <= chart.reach())
                .map(site -> new AtlasNeighbor((int) (site.centerX() - x), (int) (site.centerZ() - z), names.continent(this.seed, dimensionId, ContinentId.of(site, this.dimension), this.survey)))
                .toList();
        return new PlateMapS2CPayload(x, z, chart.reach(), chart.land(), chart.edges(), continents);
    }

    static void invalidate(ServerLevel level) {
        PlateMapService service = SERVICES.remove(level);
        if (service != null) service.worker.shutdownNow();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (ServerLevel level : event.getServer().getAllLevels()) {
            invalidate(level);
        }
    }
}
