package com.iafenvoy.mxt.sect.command;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class SectTeleportCommand {
    private static final int LANDING_RADIUS = 16;
    private static final int MAINLAND_SEARCH_STEP = 64;
    private static final int MAINLAND_SEARCH_RINGS = 4;
    private static final int MAINLAND_LIMIT = 4;
    private static final SimpleCommandExceptionType WRONG_DIMENSION = new SimpleCommandExceptionType(text("wrong_dimension"));

    private SectTeleportCommand() {
    }

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("sect").then(Commands.literal("tp")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("dimension", DimensionArgument.dimension())
                        .executes(context -> teleport(context.getSource(), DimensionArgument.getDimension(context, "dimension"),
                                List.of(context.getSource().getPlayerOrException())))
                        .then(Commands.argument("players", EntityArgument.players())
                                .executes(context -> teleport(context.getSource(), DimensionArgument.getDimension(context, "dimension"),
                                        EntityArgument.getPlayers(context, "players")))))));
    }

    private static int teleport(CommandSourceStack source, ServerLevel level, Collection<ServerPlayer> players) throws CommandSyntaxException {
        ServerChunkCache chunks = level.getChunkSource();
        if (!(chunks.getGenerator() instanceof CultivationRealmChunkGenerator)) throw WRONG_DIMENSION.create();
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(chunks.randomState().sampler());
        CompletableFuture<Void> pending = CompletableFuture.completedFuture(null);
        for (ServerPlayer player : players) {
            BlockPos origin = level.getWorldBorder().clampToBounds(player.blockPosition());
            pending = pending.thenCompose(ignored -> findLanding(level, player, plan, origin))
                    .handleAsync((landing, failure) -> {
                        if (failure != null)
                            Sect.LOGGER.warn("Failed to find a landing in {}", level.dimension().identifier(), failure);
                        String dimension = level.dimension().identifier().toString();
                        if (landing == null || !tryTeleport(level, player, landing))
                            source.sendFailure(text("no_landing", player.getDisplayName(), dimension));
                        else source.sendSuccess(() -> text("success", player.getDisplayName(), dimension,
                                landing.getX(), landing.getY(), landing.getZ()), false);
                        return null;
                    }, source.getServer());
        }
        return players.size();
    }

    private static CompletableFuture<BlockPos> findLanding(ServerLevel level, ServerPlayer player, CultivationRealmPlan plan, BlockPos origin) {
        if (!canTeleport(player)) return CompletableFuture.completedFuture(null);
        CultivationRealmPlan.Column column = plan.sample(origin.getX(), origin.getZ());
        if (column.domain() < 0 && !column.island()) return findMainlandLanding(level, player, plan, origin);
        return findLanding(level, player, List.of(origin), 0).thenCompose(landing -> landing == null && canTeleport(player)
                ? findMainlandLanding(level, player, plan, origin) : CompletableFuture.completedFuture(landing));
    }

    private static CompletableFuture<BlockPos> findMainlandLanding(ServerLevel level, ServerPlayer player, CultivationRealmPlan plan, BlockPos origin) {
        CultivationRealmPlan.Site nearest = plan.nearestSite(origin.getX(), origin.getZ(), null);
        if (nearest == null) return CompletableFuture.completedFuture(null);
        List<BlockPos> anchors = new ArrayList<>();
        addMainlandAnchors(level, plan, nearest, anchors);
        return findLanding(level, player, anchors, 0).thenCompose(landing -> {
            if (landing != null || !canTeleport(player)) return CompletableFuture.completedFuture(landing);
            // A narrowed border or modified terrain may block the closest mainland's center.
            List<BlockPos> fallback = new ArrayList<>();
            WorldBorder border = level.getWorldBorder();
            plan.nearbySites(origin.getX(), origin.getZ()).stream()
                    .filter(site -> !site.equals(nearest) && border.isWithinBounds(site.centerX(), site.centerZ(), site.reach()))
                    .sorted(Comparator.comparingDouble(site -> Math.hypot(site.centerX() - origin.getX(), site.centerZ() - origin.getZ())))
                    .limit(MAINLAND_LIMIT - 1)
                    .forEach(site -> addMainlandAnchors(level, plan, site, fallback));
            return findLanding(level, player, fallback, 0);
        });
    }

    private static void addMainlandAnchors(ServerLevel level, CultivationRealmPlan plan, CultivationRealmPlan.Site site, List<BlockPos> anchors) {
        BlockPos center = BlockPos.containing(site.centerX(), 0, site.centerZ());
        BlockPos start = level.getWorldBorder().clampToBounds(center);
        int count = anchors.size();
        for (BlockPos offset : BlockPos.spiralAround(BlockPos.ZERO, MAINLAND_SEARCH_RINGS, Direction.EAST, Direction.SOUTH)) {
            BlockPos pos = start.offset(offset.getX() * MAINLAND_SEARCH_STEP, 0, offset.getZ() * MAINLAND_SEARCH_STEP);
            if (!level.getWorldBorder().isWithinBounds(pos) || !site.equals(plan.mainlandAt(pos.getX(), pos.getZ())))
                continue;
            CultivationRealmPlan.Column column = plan.sample(pos.getX(), pos.getZ());
            if (column.waterLevel() == 0 && column.floor() >= CultivationRealmPlan.SEA && column.theme() != CultivationRealmPlan.Theme.FORBIDDEN)
                anchors.add(pos);
            if (anchors.size() - count >= MAINLAND_LIMIT) break;
        }
        if (anchors.size() == count && level.getWorldBorder().isWithinBounds(start)
                && site.equals(plan.mainlandAt(start.getX(), start.getZ()))) anchors.add(start);
    }

    private static CompletableFuture<BlockPos> findLanding(ServerLevel level, ServerPlayer player, List<BlockPos> anchors, int index) {
        if (index == anchors.size() || !canTeleport(player)) return CompletableFuture.completedFuture(null);
        BlockPos anchor = anchors.get(index);
        return level.getChunkSource().addTicketAndLoadWithRadius(TicketType.SPAWN_SEARCH, ChunkPos.containing(anchor), 1)
                .thenComposeAsync(ignored -> {
                    if (!canTeleport(player)) return CompletableFuture.completedFuture(null);
                    BlockPos pos = safeSurface(level, player, anchor);
                    return pos == null ? findLanding(level, player, anchors, index + 1) : CompletableFuture.completedFuture(pos);
                }, level.getServer());
    }

    private static boolean canTeleport(ServerPlayer player) {
        return !player.hasDisconnected() && player.isAlive();
    }

    private static boolean tryTeleport(ServerLevel level, ServerPlayer player, BlockPos position) {
        Vec3 target = position.getBottomCenter();
        LevelChunk chunk = level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4);
        if (!canTeleport(player) || chunk == null || !safe(level, player, chunk, position,
                player.getDimensions(Pose.STANDING).makeBoundingBox(target))) return false;
        if (!player.teleportTo(level, target.x, target.y, target.z, Set.of(), player.getYRot(), player.getXRot(), true))
            return false;
        player.stopFallFlying();
        player.resetFallDistance();
        return true;
    }

    private static @Nullable BlockPos safeSurface(ServerLevel level, ServerPlayer player, BlockPos anchor) {
        ServerChunkCache chunks = level.getChunkSource();
        EntityDimensions dimensions = player.getDimensions(Pose.STANDING);
        for (BlockPos candidate : BlockPos.spiralAround(anchor, LANDING_RADIUS, Direction.EAST, Direction.SOUTH)) {
            int x = candidate.getX(), z = candidate.getZ();
            LevelChunk chunk = chunks.getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            BlockPos feet = new BlockPos(x, y, z);
            if (safe(level, player, chunk, feet, dimensions.makeBoundingBox(feet.getBottomCenter()))) return feet;
        }
        return null;
    }

    private static boolean safe(ServerLevel level, ServerPlayer player, LevelChunk chunk, BlockPos feet, AABB body) {
        BlockPos floor = feet.below();
        if (!level.isInWorldBounds(floor) || body.maxY >= level.getMaxY() + 1 || !level.getWorldBorder().isWithinBounds(body))
            return false;
        BlockState state = chunk.getBlockState(floor);
        if (!state.isFaceSturdy(level, floor, Direction.UP) || unsafe(player, state)
                || !level.noCollision(player.level() == level ? player : null, body, true)) return false;
        AABB clearance = body.inflate(0.25, 0, 0.25);
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(clearance.minX, clearance.minY, clearance.minZ),
                BlockPos.containing(clearance.maxX, clearance.maxY, clearance.maxZ))) {
            LevelChunk surrounding = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (surrounding == null || unsafe(player, surrounding.getBlockState(pos))) return false;
        }
        return true;
    }

    private static boolean unsafe(ServerPlayer player, BlockState state) {
        return !state.getFluidState().isEmpty() || player.getType().isBlockDangerous(state) || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY);
    }

    private static Component text(String key, Object... arguments) {
        return Component.translatable("commands.sect.tp." + key, arguments);
    }
}
