package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.structure.sect.data.SectTemplates;
import com.voxelutopia.ultramarine.world.block.RailingBlock;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorks.Material.*;

/**
 * Budgeted perimeter candidates, finished only after the structure pieces have been placed.
 */
public final class MountainTerraceRailings {
    private static final int MIN_DROP = 3;

    private MountainTerraceRailings() {
    }

    static int rim(MountainFacilities.Kind kind, MountainEarthworks.Building building) {
        if (building == null || kind != null || SectTemplates.set("gate").contains(building.id()))
            return 0;
        return SectTemplates.set("great_hall").contains(building.id()) ? 3 : 2;
    }

    static long add(List<MountainEarthworks.Site> sites, Long2ObjectMap<List<MountainEarthworks.CrossSection>> roads, List<MountainWorks.Run> retaining, long budget) {
        LongSet entrances = new LongOpenHashSet(), rails = new LongOpenHashSet(), occupied = new LongOpenHashSet();
        Long2ObjectMap<MountainWorks.Run> walls = new Long2ObjectOpenHashMap<>();
        retaining.forEach(run -> walls.put(ChunkPos.pack(run.x(), run.z()), run));
        for (MountainEarthworks.Site site : sites) {
            for (MountainWorks.Run run : site.runs()) {
                long col = ChunkPos.pack(run.x(), run.z());
                occupied.add(col);
                if (run.material() == PAVING || run.material() == PATH)
                    entrances.add(BlockPos.asLong(run.x(), run.high(), run.z()));
            }
            for (BlockPos tread : site.localApproach())
                for (int dx = -1; dx <= 1; dx++)
                    for (int dz = -1; dz <= 1; dz++)
                        entrances.add(BlockPos.asLong(tread.getX() + dx, tread.getY(), tread.getZ() + dz));
        }
        BlockState railing = BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath("ultramarine", "white_marble_railing")).orElse(Blocks.DARK_OAK_FENCE).defaultBlockState();
        // The rotated template envelopes also protect walls in a different district or chunk,
        // whose blocks may not have been placed when this district runs its finishing pass.
        List<BoundingBox> buildings = sites.stream().map(MountainEarthworks.Site::building).filter(Objects::nonNull).map(MountainEarthworks.Building::bounds).toList();
        long used = 0;
        for (int i = 0; i < sites.size(); i++) {
            MountainEarthworks.Site site = sites.get(i);
            int rim = rim(site.kind(), site.building());
            if (rim == 0) continue;
            BoundingBox box = site.building().bounds();
            int minX = box.minX() - rim, maxX = box.maxX() + rim, minZ = box.minZ() - rim, maxZ = box.maxZ() + rim;
            int y = site.building().door().getY() + 1;
            Edge edge = new Edge(minX, maxX, minZ, maxZ);
            LongSet line = new LongLinkedOpenHashSet();
            for (MountainWorks.Run run : site.runs()) {
                if (run.material() != COURTYARD || (run.x() != minX && run.x() != maxX && run.z() != minZ && run.z() != maxZ))
                    continue;
                long column = ChunkPos.pack(run.x(), run.z());
                if (!opening(entrances, run.x(), y - 1, run.z()) && !rails.contains(column)
                        && roads.getOrDefault(column, List.of()).stream().noneMatch(c -> Math.abs(c.point().pos().getY() - (y - 1)) <= 1)
                        && !touchesWall(walls, run.x(), y, run.z())
                        && !nextToTemplate(buildings, run.x(), y, run.z())) line.add(column);
            }
            if (line.size() > budget - used) continue;
            List<MountainWorks.Run> runs = new LinkedList<>(site.runs());
            LongSet shiftedLine = new LongLinkedOpenHashSet(line);
            List<MountainWorks.Run> caps = extend(edge, line, shiftedLine, walls, entrances, roads.keySet(), occupied, rails, buildings, y);
            if ((long) shiftedLine.size() + caps.size() <= budget - used) {
                line = shiftedLine;
                runs.addAll(caps);
                // A cap also reserves its column from later courts' outward shift.
                for (MountainWorks.Run cap : caps) occupied.add(ChunkPos.pack(cap.x(), cap.z()));
                used += caps.size();
            }
            for (long key : line) {
                ChunkPos p = ChunkPos.unpack(key);
                int x = p.x(), z = p.z();
                boolean north = line.contains(ChunkPos.pack(x, z - 1)), south = line.contains(ChunkPos.pack(x, z + 1));
                boolean west = line.contains(ChunkPos.pack(x - 1, z)), east = line.contains(ChunkPos.pack(x + 1, z));
                BlockState state = railing.setValue(BlockStateProperties.NORTH, north).setValue(BlockStateProperties.SOUTH, south).setValue(BlockStateProperties.WEST, west).setValue(BlockStateProperties.EAST, east);
                if (state.getBlock() instanceof RailingBlock) {
                    boolean alongX = west && east && !north && !south;
                    boolean alongZ = north && south && !west && !east;
                    boolean spacedPost = (alongX && (x - minX) % 4 == 0) || (alongZ && (z - minZ) % 4 == 0);
                    state = state.setValue(RailingBlock.UP, !alongX && !alongZ || spacedPost).setValue(RailingBlock.POLE_LOCKED, spacedPost);
                }
                runs.add(new MountainWorks.Run(x, z, y, y, COURTYARD_RAIL, state));
            }
            rails.addAll(line);
            used += line.size();
            if (!line.isEmpty())
                sites.set(i, new MountainEarthworks.Site(site.node(), site.kind(), site.building(), List.copyOf(runs), site.localApproach()));
        }
        return used;
    }

    private static boolean opening(LongSet entrances, int x, int y, int z) {
        for (int dy = -1; dy <= 1; dy++)
            if (entrances.contains(BlockPos.asLong(x, y + dy, z))) return true;
        return false;
    }

    private static List<MountainWorks.Run> extend(Edge edge, LongSet original, LongSet shifted, Long2ObjectMap<MountainWorks.Run> walls, LongSet entrances, LongSet roadColumns, LongSet occupied, LongSet rails, List<BoundingBox> buildings, int y) {
        Long2ObjectMap<Direction> offsets = new Long2ObjectLinkedOpenHashMap<>();
        for (long col : original) {
            ChunkPos p = ChunkPos.unpack(col);
            Direction outward = edge.outward(p.x(), p.z());
            if (outward == null) continue;
            int x = p.x() + outward.getStepX(), z = p.z() + outward.getStepZ();
            long outer = ChunkPos.pack(x, z);
            MountainWorks.Run wall = walls.get(outer);
            // A real retaining joint already reaches the underside of the new coping stone.
            if (wall == null || wall.material() != RETAINING_JOINT || wall.high() != y - 2
                    || occupied.contains(outer) || roadColumns.contains(outer) || opening(entrances, x, y - 1, z) || rails.contains(outer)
                    || nextToTemplate(buildings, x, y, z) || touchesWall(walls, x, y, z)) continue;
            offsets.put(col, outward);
        }
        List<MountainWorks.Run> caps = new LinkedList<>();
        for (Long2ObjectMap.Entry<Direction> entry : offsets.long2ObjectEntrySet()) {
            long col = entry.getLongKey();
            ChunkPos p = ChunkPos.unpack(col);
            Direction outward = entry.getValue(), along = outward.getClockWise();
            long previous = ChunkPos.pack(p.x() - along.getStepX(), p.z() - along.getStepZ());
            long next = ChunkPos.pack(p.x() + along.getStepX(), p.z() + along.getStepZ());
            boolean a = offsets.get(previous) == outward, b = offsets.get(next) == outward;
            if (!a && !b) continue; // A single offset would be a spur, not a ledge.
            // Keep only the corner blocks needed to turn back onto a neighboring unshifted section.
            if ((a || !original.contains(previous)) && (b || !original.contains(next))) shifted.remove(col);
            int x = p.x() + outward.getStepX(), z = p.z() + outward.getStepZ();
            shifted.add(ChunkPos.pack(x, z));
            caps.add(new MountainWorks.Run(x, z, y - 1, y - 1, COURTYARD_CAP));
        }
        return caps;
    }

    private static boolean touchesWall(Long2ObjectMap<MountainWorks.Run> walls, int x, int y, int z) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            MountainWorks.Run wall = walls.get(ChunkPos.pack(x + side.getStepX(), z + side.getStepZ()));
            if (wall != null && y >= wall.low() && y <= wall.high()) return true;
        }
        return false;
    }

    private static boolean nextToTemplate(List<BoundingBox> buildings, int x, int y, int z) {
        for (BoundingBox box : buildings) {
            if (y < box.minY() || y > box.maxY()) continue;
            if (box.intersects(x - 1, z, x + 1, z) || box.intersects(x, z - 1, x, z + 1)) return true;
        }
        return false;
    }

    public static void finish(WorldGenLevel level, BoundingBox bounds, PiecesContainer pieces) {
        finish(level, bounds, pieces.pieces());
    }

    static void finish(WorldGenLevel level, BoundingBox bounds, List<StructurePiece> pieces) {
        Map<BlockPos, BlockState> candidates = new LinkedHashMap<>();
        Map<BlockPos, BlockState> fences = new HashMap<>();
        Set<BlockPos> lamps = new HashSet<>();
        BoundingBox nearby = bounds.inflatedBy(1, 0, 1);
        for (StructurePiece piece : pieces) {
            if (!(piece instanceof MountainWorksPiece works) || !works.getBoundingBox().intersects(nearby)) continue;
            for (MountainWorks.Run run : works.railingCandidates()) {
                if (run.x() < nearby.minX() || run.x() > nearby.maxX() || run.z() < nearby.minZ() || run.z() > nearby.maxZ())
                    continue;
                for (int y = run.low(); y <= run.high(); y++) {
                    BlockPos pos = new BlockPos(run.x(), y, run.z());
                    if (!nearby.isInside(pos) || level.isOutsideBuildHeight(pos)) continue;
                    if (run.material() == COURTYARD_RAIL) candidates.put(pos, run.state());
                    else if (works.road() && run.material() == RAIL && run.state().getBlock() instanceof FenceBlock)
                        fences.put(pos, run.state());
                    else if (works.road() && run.material() == LIGHT) lamps.add(pos);
                }
            }
        }
        if (!fences.isEmpty()) finishFences(level, bounds, fences, lamps);
        if (candidates.isEmpty()) return;
        // Snapshot-clearance pass before changing blocks, so the iteration order can't affect connections.
        Set<BlockPos> clear = new HashSet<>();
        candidates.forEach((pos, state) -> {
            if (bounds.isInside(pos) && canPlace(level, bounds, candidates, pos, state)) clear.add(pos);
        });
        candidates.forEach((pos, state) -> {
            if (!clear.contains(pos)) return;
            boolean north = connects(level, candidates, clear, bounds, pos.north(), state.getValue(BlockStateProperties.NORTH));
            boolean south = connects(level, candidates, clear, bounds, pos.south(), state.getValue(BlockStateProperties.SOUTH));
            boolean west = connects(level, candidates, clear, bounds, pos.west(), state.getValue(BlockStateProperties.WEST));
            boolean east = connects(level, candidates, clear, bounds, pos.east(), state.getValue(BlockStateProperties.EAST));
            BlockState finished = state.setValue(BlockStateProperties.NORTH, north).setValue(BlockStateProperties.SOUTH, south).setValue(BlockStateProperties.WEST, west).setValue(BlockStateProperties.EAST, east);
            if (finished.getBlock() instanceof RailingBlock) {
                boolean straight = (west && east && !north && !south) || (north && south && !west && !east);
                finished = finished.setValue(RailingBlock.UP, !straight || finished.getValue(RailingBlock.POLE_LOCKED));
            }
            level.setBlock(pos, finished, 2);
        });
    }

    // A stepped fence can have two posts in one column. Judge both from the lower tread.
    private static void finishFences(WorldGenLevel level, BoundingBox bounds, Map<BlockPos, BlockState> fences, Set<BlockPos> lamps) {
        Set<BlockPos> remove = new HashSet<>();
        fences.forEach((pos, state) -> {
            if (!readable(level, bounds, pos) || !level.getBlockState(pos).is(state.getBlock())) return;
            BlockPos base = pos;
            while (fences.containsKey(base.below())) base = base.below();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = base.relative(side);
                if (!readable(level, bounds, next)) return;
                if (drop(level, bounds, base, side)) return;
                // A bridge above shallow water still needs rails even with a low deck.
                for (int depth = 1; depth <= MIN_DROP; depth++) {
                    BlockPos step = next.below(depth);
                    BlockState block = level.getBlockState(step);
                    if (!block.getCollisionShape(level, step).isEmpty()) break;
                    if (!block.getFluidState().isEmpty()) return;
                }
            }
            remove.add(pos);
        });
        for (BlockPos pos : remove) {
            if (!bounds.isInside(pos)) continue;
            BlockPos light = pos.above();
            if (lamps.contains(light) && bounds.isInside(light) && level.getBlockState(light).is(Blocks.LANTERN))
                level.setBlock(light, Blocks.AIR.defaultBlockState(), 2);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        }
        fences.forEach((pos, planned) -> {
            if (!bounds.isInside(pos) || remove.contains(pos)) return;
            BlockState state = level.getBlockState(pos);
            if (!state.is(planned.getBlock())) return;
            for (Direction side : Direction.Plane.HORIZONTAL)
                if (remove.contains(pos.relative(side)))
                    state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side), false);
            if (state != level.getBlockState(pos)) level.setBlock(pos, state, 2);
        });
    }

    // Ignore foliage and thin snow. A narrow lip one step down can hide a much deeper cliff.
    private static boolean drop(WorldGenLevel level, BoundingBox bounds, BlockPos pos, Direction side) {
        BlockPos next = pos.relative(side);
        if (!readable(level, bounds, next)) return false;
        if (clearBelow(level, next, MIN_DROP)) return true;
        BlockPos outer = next.relative(side);
        return clearBelow(level, next, 1) && readable(level, bounds, outer) && clearBelow(level, outer, MIN_DROP + 1);
    }

    private static boolean clearBelow(WorldGenLevel level, BlockPos pos, int depth) {
        for (int i = 1; i <= depth; i++) {
            BlockPos step = pos.below(i);
            if (level.isOutsideBuildHeight(step)) return false;
            BlockState state = level.getBlockState(step);
            if (!state.getFluidState().isEmpty() || (!state.is(BlockTags.LEAVES) && !state.getCollisionShape(level, step).isEmpty()))
                return false;
        }
        return true;
    }

    private static boolean canPlace(WorldGenLevel level, BoundingBox bounds, Map<BlockPos, BlockState> candidates, BlockPos pos, BlockState state) {
        BlockPos below = pos.below();
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        BlockState current = level.getBlockState(pos);
        if (!current.is(state.getBlock()) && (!current.canBeReplaced() || !current.getFluidState().isEmpty()))
            return false;
        boolean exposed = false;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos neighbor = pos.relative(side);
            if (!readable(level, bounds, neighbor)) continue;
            BlockState adjacent = level.getBlockState(neighbor);
            BlockState candidate = candidates.get(neighbor);
            if (candidate != null && adjacent.is(candidate.getBlock()))
                continue; // Already finished by a prior invocation.
            if (!adjacent.is(BlockTags.LEAVES) && !adjacent.getCollisionShape(level, neighbor).isEmpty()) return false;
            if (!exposed && drop(level, bounds, pos, side)) exposed = true;
        }
        return exposed;
    }

    private static boolean readable(WorldGenLevel level, BoundingBox bounds, BlockPos pos) {
        if (bounds.isInside(pos)) return true;
        ChunkPos chunk = ChunkPos.containing(pos);
        if (level instanceof WorldGenRegion region) return region.hasChunk(chunk.x(), chunk.z());
        return level instanceof ServerLevel server && server.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null;
    }

    private static boolean connects(WorldGenLevel level, Map<BlockPos, BlockState> candidates, Set<BlockPos> clear, BoundingBox bounds, BlockPos neighbor, boolean planned) {
        if (!planned) return false;
        if (bounds.isInside(neighbor)) return clear.contains(neighbor);
        BlockState state = candidates.get(neighbor);
        return state != null && readable(level, bounds, neighbor) && canPlace(level, bounds, candidates, neighbor, state);
    }

    private record Edge(int minX, int maxX, int minZ, int maxZ) {
        Direction outward(int x, int z) {
            boolean onX = x == this.minX || x == this.maxX, onZ = z == this.minZ || z == this.maxZ;
            if (onX == onZ) return null; // Leave the original corner as a return into the connecting side.
            return onX ? (x == this.minX ? Direction.WEST : Direction.EAST) : (z == this.minZ ? Direction.NORTH : Direction.SOUTH);
        }
    }
}
