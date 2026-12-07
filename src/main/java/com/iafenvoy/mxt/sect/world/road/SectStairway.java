package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.registry.structure.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraces;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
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
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public final class SectStairway extends StructurePiece {
    public static final int HALF_WIDTH = 3;
    private static final int MIN_SWITCHBACK_RISE = 3, MAX_SWITCHBACK_RISE = 15;
    private static final int SWITCHBACK_CUT = 3, SWITCHBACK_FILL = 8;
    private static final int HEADROOM = 3;
    private static final int RAIL = 8, RAIL_CONNECTION_SHIFT = 4, RAIL_CONNECTION_MASK = 15, RAIL_DROP_SHIFT = 9;
    private static final int CORNER_LAMP = 1 << 8;
    private static final int BRIDGE = 1 << 13, PIER = 1 << 14;
    private static final int POLISHED_STAIRS = 1 << 15;
    public static final int MAX_COUNTY_BRIDGE_LENGTH = 32;
    private static final int MAX_BRIDGE_DEPTH = 12, BRIDGE_CLEARANCE = 3;
    private static final int COUNTY_ROAD_FILL = 2, COUNTY_BANK_FILL = 4, COUNTY_BANK_ROWS = 8;
    private final int[] treads;
    private final boolean slabs;
    private final int clearance;
    private final @Nullable CountyRoute countyRoute;

    public record CountyRoute(long county, long destination, List<AtlasRoadSegment> segments) {
    }

    public SectStairway(List<Tread> surface) {
        this(surface, true);
    }

    public SectStairway(List<Tread> surface, boolean slabs) {
        this(surface, slabs, null);
    }

    public SectStairway(List<Tread> surface, boolean slabs, @Nullable CountyRoute countyRoute) {
        this(surface, slabs, countyRoute, slabs ? SectTerrain.MAX_ROAD_CUT : HEADROOM, Set.of());
    }

    private SectStairway(List<Tread> surface, boolean slabs, @Nullable CountyRoute countyRoute, int clearance, Set<BlockPos> slopedTreads) {
        super(SectStructurePieceTypes.STAIRWAY.get(), 0, bounds(surface));
        this.slabs = slabs;
        this.clearance = clearance;
        this.countyRoute = countyRoute;
        this.treads = new int[surface.size() * 4];
        for (int i = 0; i < surface.size(); i++) {
            Tread tread = surface.get(i);
            BlockPos pos = tread.position();
            this.treads[i * 4] = pos.getX();
            this.treads[i * 4 + 1] = pos.getY();
            this.treads[i * 4 + 2] = pos.getZ();
            Direction uphill = tread.rise();
            int rise = uphill == null ? 0 : uphill.get3DDataValue() + 1;
            // Consecutive rising rows need the upper half of the lower stair to reach the next tread.
            boolean steep = uphill != null && !slopedTreads.isEmpty()
                    && (slopedTreads.contains(pos.relative(uphill).above()) || slopedTreads.contains(pos.relative(uphill.getOpposite()).below()));
            int rail = tread.rail() ? RAIL | tread.railConnections() << RAIL_CONNECTION_SHIFT : 0;
            this.treads[i * 4 + 3] = rise | rail | (tread.cornerLamp() ? CORNER_LAMP : 0) | tread.dropSides() << RAIL_DROP_SHIFT
                    | (tread.bridge() ? BRIDGE : 0) | (tread.pier() ? PIER : 0) | (steep ? POLISHED_STAIRS : 0);
        }
    }

    public SectStairway(CompoundTag tag) {
        super(SectStructurePieceTypes.STAIRWAY.get(), tag);
        this.treads = tag.getIntArray("treads").orElseThrow();
        this.slabs = tag.getBooleanOr("slabs", false);
        this.clearance = tag.getIntOr("clearance", this.slabs ? SectTerrain.MAX_ROAD_CUT : HEADROOM);
        this.countyRoute = tag.getLong("county_destination").flatMap(destination -> tag.getIntArray("county_trace")
                .filter(trace -> trace.length > 0 && trace.length % 4 == 0)
                .map(trace -> {
                    List<AtlasRoadSegment> segments = new ArrayList<>(trace.length / 4);
                    for (int i = 0; i < trace.length; i += 4)
                        segments.add(new AtlasRoadSegment(trace[i], trace[i + 1], trace[i + 2], trace[i + 3]));
                    return new CountyRoute(tag.getLongOr("county_root", 0), destination, List.copyOf(segments));
                })).orElse(null);
        if (!tag.getBooleanOr("rail_shapes", false)) this.restoreRailShapes();
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putIntArray("treads", this.treads);
        tag.putBoolean("rail_shapes", true);
        tag.putBoolean("slabs", this.slabs);
        if (this.clearance != (this.slabs ? SectTerrain.MAX_ROAD_CUT : HEADROOM))
            tag.putInt("clearance", this.clearance);
        if (this.countyRoute != null) {
            tag.putLong("county_root", this.countyRoute.county());
            tag.putLong("county_destination", this.countyRoute.destination());
            int[] trace = new int[this.countyRoute.segments().size() * 4];
            int i = 0;
            for (AtlasRoadSegment segment : this.countyRoute.segments()) {
                trace[i++] = segment.fromX();
                trace[i++] = segment.fromZ();
                trace[i++] = segment.toX();
                trace[i++] = segment.toZ();
            }
            tag.putIntArray("county_trace", trace);
        }
    }

    public @Nullable CountyRoute countyRoute() {
        return this.countyRoute;
    }

    private void restoreRailShapes() {
        Map<BlockPos, Tread> floor = new HashMap<>();
        for (int i = 0; i < this.treads.length; i += 4) {
            BlockPos position = new BlockPos(this.treads[i], this.treads[i + 1], this.treads[i + 2]);
            floor.put(position.atY(0), new Tread(position, null, (this.treads[i + 3] & RAIL) != 0 ? 0 : -1));
        }
        for (int i = 0; i < this.treads.length; i += 4)
            if ((this.treads[i + 3] & RAIL) != 0) {
                BlockPos position = new BlockPos(this.treads[i], this.treads[i + 1], this.treads[i + 2]);
                this.treads[i + 3] |= railConnections(position, floor) << RAIL_CONNECTION_SHIFT;
            }
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager structures, @NonNull ChunkGenerator generator, @NonNull RandomSource random, @NonNull BoundingBox chunk, @NonNull ChunkPos position, @NonNull BlockPos pivot) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        CountyRoadPalette.Styles styles = this.countyRoute == null ? null : CountyRoadPalette.styles(level.registryAccess());
        for (int i = 0; i < this.treads.length; i += 4) {
            int x = this.treads[i], y = this.treads[i + 1], z = this.treads[i + 2], flags = this.treads[i + 3];
            if (!chunk.intersects(x, z, x, z)) continue;
            boolean bridge = (flags & BRIDGE) != 0;
            SectGroundPiece.prepareColumn(level, cursor, x, z, y - 2, y, y + this.clearance, !bridge);
            BlockPos.MutableBlockPos floor = cursor.set(x, y, z);
            if (bridge) {
                if ((flags & PIER) != 0) SectGroundPiece.placePier(level, cursor, x, z, y, Blocks.SPRUCE_LOG);
                level.setBlock(cursor.set(x, y, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), Block.UPDATE_CLIENTS);
                continue;
            }
            level.setBlock(floor.below(2), Blocks.ANDESITE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(floor.below(), Blocks.STONE_BRICKS.defaultBlockState(), Block.UPDATE_CLIENTS);
            int rise = flags & 7;
            BlockState surface = Blocks.POLISHED_ANDESITE.defaultBlockState();
            if (styles != null)
                surface = CountyRoadPalette.surface(styles, level.getSeed(), this.countyRoute, floor, rise != 0);
            else if (rise != 0) {
                if (this.slabs && (flags & POLISHED_STAIRS) == 0)
                    surface = Blocks.POLISHED_ANDESITE_SLAB.defaultBlockState();
                else {
                    Block stairs = (flags & POLISHED_STAIRS) != 0 ? Blocks.POLISHED_ANDESITE_STAIRS : Blocks.STONE_BRICK_STAIRS;
                    surface = stairs.defaultBlockState().setValue(StairBlock.FACING, Direction.from3DDataValue(rise - 1));
                }
            }
            level.setBlock(floor, surface, Block.UPDATE_CLIENTS);
        }
        for (int i = 0; i < this.treads.length; i += 4) {
            int x = this.treads[i], z = this.treads[i + 2], flags = this.treads[i + 3];
            if ((flags & (RAIL | CORNER_LAMP)) == 0 || !chunk.intersects(x, z, x, z)) continue;
            int connections = flags >>> RAIL_CONNECTION_SHIFT & RAIL_CONNECTION_MASK;
            int dropSides = flags >>> RAIL_DROP_SHIFT & SectRailings.ALL_SIDES;
            BlockPos.MutableBlockPos post = cursor.set(x, this.treads[i + 1] + 1, z);
            // Existing stair pieces only stored a railing flag. Recheck all sides for those treads.
            boolean cliff = (flags & RAIL) != 0 && ((flags & BRIDGE) != 0 ||
                    SectRailings.hasCliff(level, post.below(), dropSides == 0 ? SectRailings.ALL_SIDES : dropSides));
            if (cliff && level.isEmptyBlock(post)) SectRailings.placeFence(level, post, connections);
            if ((flags & BRIDGE) == 0 && ((flags & CORNER_LAMP) != 0 || cliff && SectRailings.isLampPosition(post, connections)))
                SectRailings.placeLamp(level, post.below());
        }
    }

    public boolean covers(BlockPos pos) {
        for (int i = 0; i < this.treads.length; i += 4)
            if (this.treads[i] == pos.getX() && this.treads[i + 1] == pos.getY() && this.treads[i + 2] == pos.getZ())
                return true;
        return false;
    }

    public void forEachTread(Consumer<BlockPos> consumer) {
        for (int i = 0; i < this.treads.length; i += 4)
            consumer.accept(new BlockPos(this.treads[i], this.treads[i + 1], this.treads[i + 2]));
    }

    static Optional<SectStairway> detour(Structure.GenerationContext context, List<BoundingBox> obstacles, List<SectStreetLayout.End> ends, SectTerrain.Ground terrain) {
        for (SectStreetLayout.End start : ends)
            for (SectStreetLayout.End end : ends) {
                if (start.facing().getOpposite() != end.facing() || ends.stream().anyMatch(other -> other != start && other != end && other.connected()))
                    continue;
                Optional<Route> route = plan(start.position(), end.position(), end.facing(), terrain, pos ->
                        canReach(context.chunkPos(), pos) && obstacles.stream().noneMatch(box ->
                                box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ())));
                if (route.isPresent()) return Optional.of(new SectStairway(route.get().surface()));
            }
        return Optional.empty();
    }

    public static boolean canReach(ChunkPos source, BlockPos pos) {
        return Math.abs(Math.floorDiv(pos.getX(), 16) - source.x()) <= 8 && Math.abs(Math.floorDiv(pos.getZ(), 16) - source.z()) <= 8;
    }

    public static Optional<Route> plan(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        int distance = (end.getX() - start.getX()) * forward.getStepX() + (end.getZ() - start.getZ()) * forward.getStepZ();
        if (distance < 25 || Math.abs(end.getY() - start.getY()) < 5 || !start.atY(0).relative(forward, distance).equals(end.atY(0)))
            return Optional.empty();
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
                Optional<Route> route = fit(waypoints, start.getY(), end.getY(), terrain, allowed, 0);
                if (route.isPresent()) return route;
            }
        }
        return Optional.empty();
    }

    public static Optional<Route> bend(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain) {
        int forwardDistance = (end.getX() - start.getX()) * forward.getStepX() + (end.getZ() - start.getZ()) * forward.getStepZ();
        BlockPos origin = start.atY(0);
        BlockPos finish = end.atY(0);
        for (int offset : new int[]{0, -8, 8, -16, 16, -24, 24}) {
            int middle = forwardDistance / 2 + offset;
            if (middle < 2 * HALF_WIDTH + 1 || forwardDistance - middle < 2 * HALF_WIDTH + 1) continue;
            BlockPos firstTurn = origin.relative(forward, middle);
            BlockPos secondTurn = finish.relative(forward.getOpposite(), forwardDistance - middle);
            Optional<Route> route = fit(List.of(origin, firstTurn, secondTurn, finish), start.getY(), end.getY(), terrain,
                    _ -> true, 2);
            if (route.isPresent()) return route;
        }
        return Optional.empty();
    }

    public static Optional<Route> bypass(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, Predicate<Route> splittable) {
        int distance = (end.getX() - start.getX()) * forward.getStepX() + (end.getZ() - start.getZ()) * forward.getStepZ();
        if (distance < 32) return Optional.empty();
        int fold = Math.clamp(distance / 8, 7, 15);
        for (int separation : new int[]{8, 16, 24}) {
            for (Direction side : List.of(forward.getClockWise(), forward.getCounterClockWise())) {
                for (int shift : new int[]{0, -fold, fold}) {
                    List<BlockPos> waypoints = switchbackTurns(start.atY(0), end.atY(0), forward, side, distance,
                            distance / 2 + shift, fold, separation, false);
                    Optional<Route> route = fit(waypoints, start.getY(), end.getY(), terrain, allowed, 2).filter(splittable);
                    if (route.isPresent()) return route;
                }
            }
        }
        return Optional.empty();
    }

    public static Optional<Route> connect(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        return fit(waypoints.stream().map(pos -> pos.atY(0)).toList(), waypoints.getFirst().getY(), waypoints.getLast().getY(), terrain, allowed, SectTerraces.DISTRICT_MAX_FILL - SectTerraces.MAX_FILL);
    }

    public static Optional<Route> connectCountyRoad(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        GradedPath path = grade(waypoints.stream().map(pos -> pos.atY(0)).toList(), waypoints.getFirst().getY(),
                waypoints.getLast().getY(), terrain, allowed, 0, false, true, 1, true);
        return path == null ? Optional.empty() : rasterize(path.rows(), path.heights(), terrain, false, 1, true);
    }

    public static Route countyApproach(BlockPos start, BlockPos end, SectTerrain.Ground terrain) {
        Direction heading = direction(start, end);
        int length = start.atY(0).distManhattan(end.atY(0));
        List<Row> rows = new ArrayList<>(length + 1);
        int[] heights = new int[length + 1];
        for (int i = 0; i <= length; i++) {
            BlockPos center = start.atY(0).relative(heading, i);
            heights[i] = start.getY() + Math.round((end.getY() - start.getY()) * (float) i / length);
            int height = heights[i];
            rows.add(new Row(center, heading, row(center, heading, false, false, HALF_WIDTH), new Land(height, height, height)));
        }
        return rasterize(rows, heights, terrain, false).orElseThrow();
    }

    public static SectStairway countyApproachPiece(Route approach, int cut) {
        Set<BlockPos> slopedTreads = approach.surface().stream().filter(tread -> tread.rise() != null)
                .map(Tread::position).collect(Collectors.toSet());
        return new SectStairway(approach.surface(), true, null, cut + HEADROOM, slopedTreads);
    }

    public static Optional<Route> compactLink(List<BlockPos> waypoints, SectTerrain.Ground terrain, Predicate<BlockPos> allowed) {
        GradedPath path = grade(waypoints.stream().map(pos -> pos.atY(0)).toList(), waypoints.getFirst().getY(),
                waypoints.getLast().getY(), terrain, allowed, 0, true, true);
        return path == null ? Optional.empty() : rasterize(path.rows(), path.heights(), terrain, true);
    }

    public static Optional<Route> switchbacks(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, Predicate<Route> splittable) {
        return switchbacks(start, end, forward, terrain, allowed, splittable, false);
    }

    public static Optional<Route> shortSwitchbacks(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, Predicate<Route> splittable) {
        return switchbacks(start, end, forward, terrain, allowed, splittable, true);
    }

    private static Optional<Route> switchbacks(BlockPos start, BlockPos end, Direction forward, SectTerrain.Ground terrain,
                                               Predicate<BlockPos> allowed, Predicate<Route> splittable, boolean shortLink) {
        int rise = Math.abs(end.getY() - start.getY());
        if (rise < MIN_SWITCHBACK_RISE || rise > MAX_SWITCHBACK_RISE) return Optional.empty();
        int distance = (end.getX() - start.getX()) * forward.getStepX() + (end.getZ() - start.getZ()) * forward.getStepZ();
        if (distance < (shortLink ? 22 : 32) || !start.atY(0).relative(forward, distance).equals(end.atY(0)))
            return Optional.empty();
        BlockPos origin = start.atY(0);
        BlockPos finish = end.atY(0);
        int middle = distance / 2;
        int fold = Math.min(distance - 16, Math.clamp(distance / 8, 7, 15));
        Route best = null;
        int bestCost = Integer.MAX_VALUE;
        for (int separation : new int[]{6, 9, 12})
            for (Direction side : List.of(forward.getClockWise(), forward.getCounterClockWise()))
                for (int shift : new int[]{0, -fold, fold})
                    for (boolean folded : new boolean[]{true, false}) {
                        List<BlockPos> waypoints = switchbackTurns(origin, finish, forward, side, distance, middle + shift, fold, separation, folded);
                        GradedPath path = grade(waypoints, start.getY(), end.getY(), terrain, allowed, 0, true, shortLink);
                        if (path == null) continue;
                        int cost = path.cost() + 2 * path.rows().size();
                        if (cost >= bestCost) continue;
                        Optional<Route> route = rasterize(path.rows(), path.heights(), terrain, true).filter(splittable);
                        if (route.isPresent()) {
                            best = route.get();
                            bestCost = cost;
                        }
                    }
        return Optional.ofNullable(best);
    }

    private static List<BlockPos> switchbackTurns(BlockPos origin, BlockPos finish, Direction forward, Direction side, int distance, int middle, int fold, int separation, boolean folded) {
        int entryRow = Math.clamp(middle - (folded ? 0 : fold), folded ? fold + 4 : 5, distance - 12);
        int exitRow = Math.clamp(middle + (folded ? fold : 2L * fold), entryRow + 5, distance - 5);
        BlockPos entry = origin.relative(forward, entryRow);
        BlockPos exit = finish.relative(forward.getOpposite(), distance - exitRow);
        BlockPos firstTurn = entry.relative(side, separation);
        List<BlockPos> turns = new ArrayList<>(8);
        Collections.addAll(turns, origin, entry, firstTurn);
        BlockPos lastTurn = firstTurn.relative(forward, exitRow - entryRow);
        if (folded) {
            BlockPos returnTurn = firstTurn.relative(forward.getOpposite(), fold);
            Collections.addAll(turns, returnTurn, returnTurn.relative(side, separation));
            lastTurn = lastTurn.relative(side, separation);
        }
        if (!lastTurn.equals(exit)) Collections.addAll(turns, lastTurn, exit);
        turns.add(finish);
        return turns;
    }

    private static Optional<Route> fit(List<BlockPos> waypoints, int startY, int endY, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, int terrainAllowance) {
        GradedPath path = grade(waypoints, startY, endY, terrain, allowed, terrainAllowance, false, false);
        return path == null ? Optional.empty() : rasterize(path.rows(), path.heights(), terrain, false);
    }

    private static @Nullable GradedPath grade(List<BlockPos> waypoints, int startY, int endY, SectTerrain.Ground terrain,
                                              Predicate<BlockPos> allowed, int terrainAllowance, boolean narrow, boolean levelEntry) {
        return grade(waypoints, startY, endY, terrain, allowed, terrainAllowance, narrow, levelEntry, HALF_WIDTH, false);
    }

    private static @Nullable GradedPath grade(List<BlockPos> waypoints, int startY, int endY, SectTerrain.Ground terrain,
                                              Predicate<BlockPos> allowed, int terrainAllowance, boolean narrow, boolean levelEntry,
                                              int halfWidth, boolean county) {
        if (waypoints.size() < 2) return null;
        List<BlockPos> line = new ArrayList<>();
        List<Direction> headings = new ArrayList<>();
        List<Integer> bends = new ArrayList<>();
        for (int i = 0; i < waypoints.size() - 1; i++) {
            BlockPos from = waypoints.get(i), to = waypoints.get(i + 1);
            int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
            int length = Math.max(Math.abs(dx), Math.abs(dz));
            if (length == 0 || !county && dx != 0 && dz != 0) return null;
            Direction heading = Math.abs(dx) >= Math.abs(dz)
                    ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
            if (i > 0) bends.add(line.size());
            for (int step = 0; step < length; step++) {
                line.add(from.offset((int) Math.round(dx * (double) step / length), 0,
                        (int) Math.round(dz * (double) step / length)));
                headings.add(heading);
            }
        }
        line.add(waypoints.getLast());
        headings.add(headings.getLast());

        int sign = endY >= startY ? 1 : -1;
        List<Row> rows = new ArrayList<>(line.size());
        int[] lower = new int[line.size()];
        int[] upper = new int[line.size()];
        int[] rise = new int[line.size()];
        int cut = narrow ? SWITCHBACK_CUT : SectTerrain.MAX_ROAD_CUT;
        int fill = narrow ? SWITCHBACK_FILL : SectTerraces.MAX_FILL + terrainAllowance;
        for (int i = 0; i < line.size(); i++) {
            BlockPos center = line.get(i);
            Direction heading = headings.get(i);
            List<BlockPos> floor = row(center, heading, bends.contains(i), narrow, halfWidth);
            Land land = sample(floor, terrain, allowed, county);
            if (land == null) return null;
            rows.add(new Row(center, heading, floor, land));
            if (!county) {
                int minDeck = land.high() - cut;
                int maxDeck = land.low() + fill;
                lower[i] = sign > 0 ? minDeck : -maxDeck;
                upper[i] = sign > 0 ? maxDeck : -minDeck;
                if (lower[i] > upper[i]) return null;
            }
            int landing = narrow ? 3 : HALF_WIDTH + 1;
            if (i > (levelEntry ? 1 : 0) && i < line.size() - 1 && (narrow || i % 2 == 0) && canRise(i, bends, landing))
                rise[i] = 1;
        }
        int length = rows.size();
        if (county) return gradeCounty(rows, lower, upper, rise, startY, endY);
        if (!narrow) {
            int[] land = rows.stream().mapToInt(row -> row.land().mean() * sign).toArray();
            int[] heights = SectTerrain.gradeDryRoad(lower, upper, rise, land, startY * sign, endY * sign);
            if (heights.length == 0) return null;
            for (int i = 0; i < heights.length; i++) heights[i] *= sign;
            return new GradedPath(rows, heights, 0);
        }
        if (!pin(lower, upper, 0, startY * sign) || !pin(lower, upper, length - 1, endY * sign)) return null;
        for (int i = length - 2; i >= 0; i--) {
            lower[i] = Math.max(lower[i], lower[i + 1] - rise[i + 1]);
            upper[i] = Math.min(upper[i], upper[i + 1]);
            if (lower[i] > upper[i]) return null;
        }
        return smoothSwitchback(rows, lower, upper, rise, startY, endY, sign);
    }

    private static @Nullable GradedPath gradeCounty(List<Row> rows, int[] lower, int[] upper, int[] steps, int startY, int endY) {
        int length = rows.size();
        boolean[] bridge = new boolean[length];
        boolean[] bank = new boolean[length];
        int[] ground = new int[length];
        for (int i = 0; i < length; i++) {
            if (!rows.get(i).land().wet()) continue;
            int start = i;
            while (i + 1 < length && rows.get(i + 1).land().wet()) i++;
            if (start == 0 || i == length - 1 || i - start + 1 > MAX_COUNTY_BRIDGE_LENGTH
                    || rows.get(start).center().distSqr(rows.get(i).center()) > MAX_COUNTY_BRIDGE_LENGTH * MAX_COUNTY_BRIDGE_LENGTH)
                return null;
            Direction heading = rows.get(start).heading();
            for (int row = start; row <= i; row++)
                if (rows.get(row).heading() != heading) return null;
            Arrays.fill(bridge, start, i + 1, true);
            Arrays.fill(bank, Math.max(0, start - COUNTY_BANK_ROWS), Math.min(length, i + COUNTY_BANK_ROWS + 1), true);
        }
        for (int i = 0; i < length; i++) {
            Land land = rows.get(i).land();
            lower[i] = land.high() - SectTerrain.MAX_ROAD_CUT;
            upper[i] = land.low() + (bank[i] ? COUNTY_BANK_FILL : COUNTY_ROAD_FILL);
            ground[i] = land.mean();
            if (bridge[i]) {
                lower[i] = Math.max(lower[i], land.water() + BRIDGE_CLEARANCE);
                upper[i] = Math.max(upper[i], land.water() + BRIDGE_CLEARANCE + 2);
                ground[i] = Math.max(ground[i], lower[i]);
            }
            if (lower[i] > upper[i]) return null;
        }
        int[] heights = SectTerrain.gradeCountyRoad(lower, upper, steps, ground, bridge, startY, endY);
        return heights.length == 0 ? null : new GradedPath(rows, heights, 0);
    }

    private static boolean canRise(int index, List<Integer> bends, int landing) {
        return bends.stream().noneMatch(bend -> Math.abs(bend - index) <= landing);
    }

    private static List<BlockPos> row(BlockPos center, Direction heading, boolean bend, boolean narrow, int halfWidth) {
        ArrayList<BlockPos> result = new ArrayList<>();
        int min = narrow ? -1 : -halfWidth;
        int max = narrow ? 2 : halfWidth;
        if (bend)
            for (int dx = min; dx <= max; dx++)
                for (int dz = min; dz <= max; dz++)
                    result.add(center.offset(dx, 0, dz));
        else {
            Direction across = narrow ? (heading.getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST) : heading.getClockWise();
            for (int width = min; width <= max; width++) result.add(center.relative(across, width));
        }
        return result;
    }

    private static @Nullable Land sample(List<BlockPos> floor, SectTerrain.Ground terrain, Predicate<BlockPos> allowed, boolean county) {
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE, sum = 0, water = Integer.MIN_VALUE;
        for (BlockPos cell : floor) {
            int x = cell.getX(), z = cell.getZ();
            if (!allowed.test(cell)) return null;
            int depth = terrain.waterDepth(x, z);
            if (depth > 0 && (!county || depth > MAX_BRIDGE_DEPTH)) return null;
            int ground = terrain.at(x, z);
            if (depth > 0) water = Math.max(water, ground);
            low = Math.min(low, ground);
            high = Math.max(high, ground);
            sum += ground;
        }
        return new Land(low, high, Math.floorDiv(sum, floor.size()), water);
    }

    private static GradedPath smoothSwitchback(List<Row> rows, int[] lower, int[] upper, int[] rise, int startY, int endY, int sign) {
        // Each row chooses a level tread or a single step towards the destination. Charge more
        // for consecutive steps, while leaving them available where the hillside needs them.
        int length = rows.size();
        int maxCost = Integer.MAX_VALUE / 2;
        byte[][] steps = new byte[length - 1][];
        int[] nextCosts = new int[2];
        for (int i = length - 2; i >= 0; i--) {
            int[] costs = new int[2 * (upper[i] - lower[i] + 1)];
            steps[i] = new byte[costs.length];
            Land land = rows.get(i).land();
            int ideal = startY + (int) Math.round((endY - startY) * (double) i / (length - 1));
            for (int height = lower[i]; height <= upper[i]; height++) {
                int y = height * sign;
                int cut = Math.max(0, land.high() - y);
                int rowCost = 3 * cut * cut + 3 * Math.abs(land.mean() - y) + Math.abs(ideal - y);
                int index = 2 * (height - lower[i]);
                for (int previous = 0; previous <= 1; previous++) {
                    int best = maxCost;
                    for (int change = 0; change <= rise[i + 1]; change++) {
                        int next = height + change;
                        if (next < lower[i + 1] || next > upper[i + 1]) continue;
                        int cost = nextCosts[2 * (next - lower[i + 1]) + change] + 4 * previous * change;
                        if (cost < best) {
                            best = cost;
                            steps[i][index + previous] = (byte) change;
                        }
                    }
                    costs[index + previous] = best + rowCost;
                }
            }
            nextCosts = costs;
        }
        int[] heights = new int[length];
        int height = startY * sign;
        int previous = 0;
        for (int i = 0; i < steps.length; i++) {
            heights[i] = height * sign;
            previous = steps[i][2 * (height - lower[i]) + previous];
            height += previous;
        }
        heights[length - 1] = endY;
        return new GradedPath(rows, heights, nextCosts[0]);
    }

    private static boolean pin(int[] lower, int[] upper, int at, int y) {
        if (y < lower[at] || y > upper[at]) return false;
        lower[at] = upper[at] = y;
        return true;
    }

    private static Optional<Route> rasterize(List<Row> rows, int[] heights, SectTerrain.Ground terrain, boolean narrow) {
        return rasterize(rows, heights, terrain, narrow, HALF_WIDTH, false);
    }

    private static Optional<Route> rasterize(List<Row> rows, int[] heights, SectTerrain.Ground terrain, boolean narrow,
                                             int halfWidth, boolean county) {
        Map<BlockPos, Tread> floor = new HashMap<>();
        List<BlockPos> line = new ArrayList<>(rows.size());
        Set<BlockPos> openings = new HashSet<>();
        openings.addAll(rows.getFirst().floor());
        openings.addAll(rows.getLast().floor());
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int y = heights[i];
            line.add(row.center().atY(y));
            Direction rise = null;
            if (i > 0 && heights[i - 1] < y)
                rise = row.heading();
            else if (i + 1 < rows.size() && heights[i + 1] < y)
                rise = row.heading().getOpposite();
            for (BlockPos tile : row.floor()) {
                int dx = tile.getX() - row.center().getX();
                int dz = tile.getZ() - row.center().getZ();
                int across = row.heading().getAxis() == Direction.Axis.X ? dz : dx;
                boolean border = narrow ? across == -1 || across == 2 : Math.abs(dx) == halfWidth || Math.abs(dz) == halfWidth;
                boolean bridge = county && row.land().wet();
                boolean pier = bridge && tile.equals(row.center()) && Math.floorMod(row.heading().getAxis() == Direction.Axis.X
                        ? tile.getX() : tile.getZ(), SectGroundPiece.PIER_SPACING) == 0;
                Tread tread = new Tread(tile.atY(y), border ? null : rise, -1, false, 0, bridge, pier);
                Tread previous = floor.putIfAbsent(tile, tread);
                if (previous != null && previous.position().getY() != y) return Optional.empty();
                if (previous != null && bridge) floor.put(tile, previous.bridge() && !pier ? previous : tread);
            }
        }
        floor.replaceAll((column, tread) -> {
            if (openings.contains(column)) return tread;
            boolean lamp = !county && tread.rise() == null && innerCorner(column, tread.position().getY(), floor);
            int dropSides = 0;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos outside = column.relative(direction);
                if (!floor.containsKey(outside) && (tread.bridge() ||
                        tread.position().getY() - terrain.at(outside.getX(), outside.getZ()) >= SectRailings.DROP_FOR_FENCE))
                    dropSides |= SectRailings.connection(direction);
            }
            if (dropSides == 0 && !lamp) return tread;
            return new Tread(tread.position(), tread.rise(), dropSides == 0 ? -1 : 0, lamp, dropSides, tread.bridge(), tread.pier());
        });
        List<Tread> surface = floor.values().stream()
                .map(tread -> tread.rail() ? new Tread(tread.position(), tread.rise(), railConnections(tread.position(), floor),
                        tread.cornerLamp(), tread.dropSides(), tread.bridge(), tread.pier()) : tread)
                .sorted(Comparator.comparing(Tread::position))
                .toList();
        return Optional.of(new Route(List.copyOf(line), surface));
    }

    private static boolean innerCorner(BlockPos column, int height, Map<BlockPos, Tread> floor) {
        int missingDiagonals = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            Tread adjacent = floor.get(column.relative(side));
            if (adjacent == null || adjacent.position().getY() != height) return false;
            if (!floor.containsKey(column.relative(side).relative(side.getClockWise()))) missingDiagonals++;
        }
        return missingDiagonals == 1;
    }

    private static int railConnections(BlockPos position, Map<BlockPos, Tread> floor) {
        return SectRailings.connections(position.atY(0), floor::containsKey, neighbor -> {
            Tread other = floor.get(neighbor);
            return other != null && other.rail() && Math.abs(other.position().getY() - position.getY()) <= 1;
        });
    }

    static Direction direction(BlockPos from, BlockPos to) {
        if (from.getX() != to.getX()) return to.getX() > from.getX() ? Direction.EAST : Direction.WEST;
        return to.getZ() > from.getZ() ? Direction.SOUTH : Direction.NORTH;
    }

    private static BoundingBox bounds(List<Tread> surface) {
        return BoundingBox.encapsulatingPositions(surface.stream().map(Tread::position).toList()).orElseThrow()
                .inflatedBy(0, SectGroundPiece.FOUNDATION_DEPTH + 2, 0);
    }

    private record Land(int low, int high, int mean, int water) {
        private Land(int low, int high, int mean) {
            this(low, high, mean, Integer.MIN_VALUE);
        }

        boolean wet() {
            return this.water != Integer.MIN_VALUE;
        }
    }

    private record Row(BlockPos center, Direction heading, List<BlockPos> floor, Land land) {
    }

    private record GradedPath(List<Row> rows, int[] heights, int cost) {
    }

    public record Tread(BlockPos position, Direction rise, int railConnections, boolean cornerLamp, int dropSides,
                        boolean bridge, boolean pier) {
        public Tread(BlockPos position, Direction rise, int railConnections) {
            this(position, rise, railConnections, false);
        }

        public Tread(BlockPos position, Direction rise, int railConnections, boolean cornerLamp) {
            this(position, rise, railConnections, cornerLamp, 0);
        }

        public Tread(BlockPos position, Direction rise, int railConnections, boolean cornerLamp, int dropSides) {
            this(position, rise, railConnections, cornerLamp, dropSides, false, false);
        }

        public boolean rail() {
            return this.railConnections >= 0;
        }
    }

    public record Route(List<BlockPos> line, List<Tread> surface) {
        public BoundingBox bounds() {
            return SectStairway.bounds(this.surface);
        }
    }
}
