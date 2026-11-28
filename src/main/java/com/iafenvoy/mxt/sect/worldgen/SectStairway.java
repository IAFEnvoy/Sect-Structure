package com.iafenvoy.mxt.sect.worldgen;

import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.NonNull;

import java.util.*;
import java.util.function.Predicate;

public final class SectStairway extends StructurePiece {
    public static final int HALF_WIDTH = 3;
    private static final int RAIL = 8;
    private static final int RAIL_CONNECTION_SHIFT = 4;
    private final int[] treads;
    private final boolean slabs;

    public SectStairway(List<Tread> surface) {
        super(SectWorldgen.STAIRWAY.get(), 0, bounds(surface));
        this.slabs = true;
        this.treads = new int[surface.size() * 4];
        for (int i = 0; i < surface.size(); i++) {
            Tread tread = surface.get(i);
            BlockPos pos = tread.position();
            this.treads[i * 4] = pos.getX();
            this.treads[i * 4 + 1] = pos.getY();
            this.treads[i * 4 + 2] = pos.getZ();
            int rise = tread.rise() == null ? 0 : tread.rise().get3DDataValue() + 1;
            int rail = tread.rail() ? RAIL | tread.railConnections() << RAIL_CONNECTION_SHIFT : 0;
            this.treads[i * 4 + 3] = rise | rail;
        }
    }

    public SectStairway(CompoundTag tag) {
        super(SectWorldgen.STAIRWAY.get(), tag);
        this.treads = tag.getIntArray("treads").orElseThrow();
        this.slabs = tag.getBooleanOr("slabs", false);
        if (!tag.getBooleanOr("rail_shapes", false)) {
            this.restoreRailShapes();
        }
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putIntArray("treads", this.treads);
        tag.putBoolean("rail_shapes", true);
        tag.putBoolean("slabs", this.slabs);
    }

    private void restoreRailShapes() {
        Map<BlockPos, Tread> floor = new HashMap<>();
        for (int i = 0; i < this.treads.length; i += 4) {
            BlockPos position = new BlockPos(this.treads[i], this.treads[i + 1], this.treads[i + 2]);
            floor.put(position.atY(0), new Tread(position, null, (this.treads[i + 3] & RAIL) != 0 ? 0 : -1));
        }
        for (int i = 0; i < this.treads.length; i += 4) {
            if ((this.treads[i + 3] & RAIL) != 0) {
                BlockPos position = new BlockPos(this.treads[i], this.treads[i + 1], this.treads[i + 2]);
                this.treads[i + 3] |= railConnections(position, floor) << RAIL_CONNECTION_SHIFT;
            }
        }
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager structures, @NonNull ChunkGenerator generator,
                            @NonNull RandomSource random, @NonNull BoundingBox chunk, @NonNull ChunkPos position, @NonNull BlockPos pivot) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int i = 0; i < this.treads.length; i += 4) {
            int x = this.treads[i], y = this.treads[i + 1], z = this.treads[i + 2], flags = this.treads[i + 3];
            if (!chunk.intersects(x, z, x, z)) {
                continue;
            }
            SectGroundPiece.prepareColumn(level, cursor, x, z, y - 2, y, y + SectTerrain.ROAD_CLEARANCE, true);
            BlockPos.MutableBlockPos floor = cursor.set(x, y, z);
            level.setBlock(floor.below(2), Blocks.ANDESITE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(floor.below(), Blocks.STONE_BRICKS.defaultBlockState(), Block.UPDATE_CLIENTS);
            int rise = flags & 7;
            BlockState surface = Blocks.POLISHED_ANDESITE.defaultBlockState();
            if (rise != 0) {
                surface = this.slabs ? Blocks.POLISHED_ANDESITE_SLAB.defaultBlockState()
                        : Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.from3DDataValue(rise - 1));
            }
            level.setBlock(floor, surface, Block.UPDATE_CLIENTS);
        }
        for (int i = 0; i < this.treads.length; i += 4) {
            int x = this.treads[i], z = this.treads[i + 2], flags = this.treads[i + 3];
            if ((flags & RAIL) != 0 && chunk.intersects(x, z, x, z)) {
                int connections = flags >>> RAIL_CONNECTION_SHIFT;
                BlockPos.MutableBlockPos post = cursor.set(x, this.treads[i + 1] + 1, z);
                SectRailings.placeFence(level, post, connections);
                if (SectRailings.isLampPosition(post, connections)) {
                    SectRailings.placeLamp(level, post.below());
                }
            }
        }
    }

    public boolean covers(BlockPos pos) {
        for (int i = 0; i < this.treads.length; i += 4) {
            if (this.treads[i] == pos.getX() && this.treads[i + 1] == pos.getY() && this.treads[i + 2] == pos.getZ()) {
                return true;
            }
        }
        return false;
    }

    static Optional<SectStairway> detour(Structure.GenerationContext context, List<BoundingBox> obstacles,
                                         List<SectStreetLayout.End> ends, SectTerrain.Ground terrain) {
        for (SectStreetLayout.End start : ends) {
            for (SectStreetLayout.End end : ends) {
                if (start.facing().getOpposite() != end.facing()
                        || ends.stream().anyMatch(other -> other != start && other != end && other.connected())) {
                    continue;
                }
                Optional<Route> route = plan(start.position(), end.position(), end.facing(), terrain, pos ->
                        canReach(context.chunkPos(), pos) && obstacles.stream().noneMatch(box ->
                                box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ())));
                if (route.isPresent()) {
                    return Optional.of(new SectStairway(route.get().surface()));
                }
            }
        }
        return Optional.empty();
    }

    static boolean canReach(ChunkPos source, BlockPos pos) {
        return Math.abs(Math.floorDiv(pos.getX(), 16) - source.x()) <= 8
                && Math.abs(Math.floorDiv(pos.getZ(), 16) - source.z()) <= 8;
    }

    public static Optional<Route> plan(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain,
                                       Predicate<BlockPos> allowed) {
        int distance = (end.getX() - start.getX()) * forward.getStepX() + (end.getZ() - start.getZ()) * forward.getStepZ();
        if (distance < 25 || Math.abs(end.getY() - start.getY()) < 5
                || !start.atY(0).relative(forward, distance).equals(end.atY(0))) {
            return Optional.empty();
        }
        int firstTurn = distance / 2;
        int backtrack = Math.clamp(distance / 8, 8, 16);
        int returnTurn = firstTurn - backtrack;
        int lastTurn = firstTurn + backtrack;
        for (int separation : new int[]{9, 12, 15}) {
            for (Direction side : List.of(forward.getClockWise(), forward.getCounterClockWise())) {
                BlockPos origin = start.atY(0);
                List<BlockPos> waypoints = List.of(origin, origin.relative(forward, firstTurn),
                        origin.relative(forward, firstTurn).relative(side, separation),
                        origin.relative(forward, returnTurn).relative(side, separation),
                        origin.relative(forward, returnTurn).relative(side, separation * 2),
                        origin.relative(forward, lastTurn).relative(side, separation * 2),
                        origin.relative(forward, lastTurn), end.atY(0));
                Optional<Route> route = fit(waypoints, start.getY(), end.getY(), terrain, allowed);
                if (route.isPresent()) {
                    return route;
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<Route> fit(List<BlockPos> waypoints, int startY, int endY, SectTerrain.Ground terrain,
                                       Predicate<BlockPos> allowed) {
        List<BlockPos> line = new ArrayList<>();
        List<Integer> bends = new ArrayList<>();
        for (int i = 0; i < waypoints.size() - 1; i++) {
            BlockPos from = waypoints.get(i), to = waypoints.get(i + 1);
            Direction heading = direction(from, to);
            if (i > 0) {
                bends.add(line.size());
            }
            for (BlockPos tile = from; !tile.equals(to); tile = tile.relative(heading)) {
                line.add(tile);
            }
        }
        line.add(waypoints.getLast());

        int sign = Integer.signum(endY - startY);
        List<Row> rows = new ArrayList<>(line.size());
        int[] lower = new int[line.size()];
        int[] upper = new int[line.size()];
        int[] rise = new int[line.size()];
        for (int i = 0; i < line.size(); i++) {
            BlockPos center = line.get(i);
            Direction heading = direction(center, i + 1 == line.size() ? line.get(i - 1) : line.get(i + 1));
            List<BlockPos> floor = row(center, heading, bends.contains(i));
            SectTerraces.Range range = terrainRange(floor, terrain, allowed, sign);
            if (range == null) {
                return Optional.empty();
            }
            rows.add(new Row(center, floor));
            lower[i] = range.min();
            upper[i] = range.max();
            if (i > 0 && i < line.size() - 1 && i % 2 == 0 && canRise(i, bends)) {
                rise[i] = 1;
            }
        }
        if (!pin(lower, upper, 0, startY * sign) || !pin(lower, upper, line.size() - 1, endY * sign)) {
            return Optional.empty();
        }
        for (int i = line.size() - 2; i >= 0; i--) {
            lower[i] = Math.max(lower[i], lower[i + 1] - rise[i + 1]);
            upper[i] = Math.min(upper[i], upper[i + 1]);
            if (lower[i] > upper[i]) {
                return Optional.empty();
            }
        }
        int[] heights = new int[line.size()];
        int previous = startY * sign;
        for (int i = 0; i < line.size(); i++) {
            BlockPos pos = line.get(i);
            previous = Math.clamp((long) terrain.at(pos.getX(), pos.getZ()) * sign,
                    Math.max(lower[i], previous), Math.min(upper[i], previous + rise[i]));
            heights[i] = previous * sign;
        }
        return rasterize(rows, heights, terrain);
    }

    private static boolean canRise(int index, List<Integer> bends) {
        return bends.stream().noneMatch(bend -> Math.abs(bend - index) <= HALF_WIDTH + 1);
    }

    private static List<BlockPos> row(BlockPos center, Direction heading, boolean bend) {
        ArrayList<BlockPos> result = new ArrayList<>();
        if (bend) {
            for (int dx = -HALF_WIDTH; dx <= HALF_WIDTH; dx++) {
                for (int dz = -HALF_WIDTH; dz <= HALF_WIDTH; dz++) {
                    result.add(center.offset(dx, 0, dz));
                }
            }
        } else {
            for (int width = -HALF_WIDTH; width <= HALF_WIDTH; width++) {
                result.add(center.relative(heading.getClockWise(), width));
            }
        }
        return result;
    }

    private static SectTerraces.Range terrainRange(List<BlockPos> floor, SectTerrain.Ground terrain,
                                                   Predicate<BlockPos> allowed, int sign) {
        int min = Integer.MIN_VALUE, max = Integer.MAX_VALUE;
        for (BlockPos cell : floor) {
            if (!allowed.test(cell) || terrain.waterDepth(cell.getX(), cell.getZ()) > 0) {
                return null;
            }
            int ground = terrain.at(cell.getX(), cell.getZ());
            min = Math.max(min, ground - SectTerraces.MAX_CUT);
            max = Math.min(max, ground + SectTerraces.MAX_FILL);
            if (min > max) {
                return null;
            }
        }
        return sign < 0 ? new SectTerraces.Range(-max, -min) : new SectTerraces.Range(min, max);
    }

    private static boolean pin(int[] lower, int[] upper, int at, int y) {
        if (y < lower[at] || y > upper[at]) {
            return false;
        }
        lower[at] = upper[at] = y;
        return true;
    }

    private static Optional<Route> rasterize(List<Row> rows, int[] heights, SectTerrain.Ground terrain) {
        Map<BlockPos, Tread> floor = new HashMap<>();
        List<BlockPos> line = new ArrayList<>(rows.size());
        List<BlockPos> openings = new ArrayList<>();
        openings.addAll(rows.getFirst().floor());
        openings.addAll(rows.getLast().floor());
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int y = heights[i];
            line.add(row.center().atY(y));
            Direction rise = null;
            if (i > 0 && heights[i - 1] < y) {
                rise = direction(rows.get(i - 1).center(), row.center());
            } else if (i + 1 < rows.size() && heights[i + 1] < y) {
                rise = direction(rows.get(i + 1).center(), row.center());
            }
            for (BlockPos tile : row.floor()) {
                boolean border = Math.abs(tile.getX() - row.center().getX()) == HALF_WIDTH
                        || Math.abs(tile.getZ() - row.center().getZ()) == HALF_WIDTH;
                Tread tread = new Tread(tile.atY(y), border ? null : rise, -1);
                Tread previous = floor.putIfAbsent(tile, tread);
                if (previous != null && previous.position().getY() != y) {
                    return Optional.empty();
                }
            }
        }
        floor.replaceAll((column, tread) -> {
            if (!openings.contains(column)) {
                for (Direction direction : Direction.Plane.HORIZONTAL) {
                    BlockPos outside = column.relative(direction);
                    if (!floor.containsKey(outside)
                            && tread.position().getY() - terrain.at(outside.getX(), outside.getZ()) >= 3) {
                        return new Tread(tread.position(), tread.rise(), 0);
                    }
                }
            }
            return tread;
        });
        List<Tread> surface = floor.values().stream()
                .map(tread -> tread.rail() ? new Tread(tread.position(), tread.rise(), railConnections(tread.position(), floor)) : tread)
                .sorted(Comparator.comparing(Tread::position))
                .toList();
        return Optional.of(new Route(List.copyOf(line), surface));
    }

    private static int railConnections(BlockPos position, Map<BlockPos, Tread> floor) {
        return SectRailings.connections(position.atY(0), floor::containsKey, neighbor -> {
            Tread other = floor.get(neighbor);
            return other != null && other.rail() && Math.abs(other.position().getY() - position.getY()) <= 1;
        });
    }

    static Direction direction(BlockPos from, BlockPos to) {
        if (from.getX() != to.getX()) {
            return to.getX() > from.getX() ? Direction.EAST : Direction.WEST;
        }
        return to.getZ() > from.getZ() ? Direction.SOUTH : Direction.NORTH;
    }

    private static BoundingBox bounds(List<Tread> surface) {
        return BoundingBox.encapsulatingPositions(surface.stream().map(Tread::position).toList()).orElseThrow()
                .inflatedBy(0, SectGroundPiece.FOUNDATION_DEPTH + 2, 0);
    }

    private record Row(BlockPos center, List<BlockPos> floor) {
    }

    public record Tread(BlockPos position, Direction rise, int railConnections) {
        public boolean rail() {
            return this.railConnections >= 0;
        }
    }

    public record Route(List<BlockPos> line, List<Tread> surface) {
        BoundingBox bounds() {
            return SectStairway.bounds(this.surface);
        }
    }
}
