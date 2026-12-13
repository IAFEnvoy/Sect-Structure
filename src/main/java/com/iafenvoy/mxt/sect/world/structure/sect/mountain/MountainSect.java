package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.*;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadFallbacks;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainShape.RoadWidth;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.api.MountainTemplates;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.api.SectPeak;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;

public final class MountainSect {
    public static final int SECTOR_CHUNKS = 12;
    private static final int SECTOR_WIDTH = SECTOR_CHUNKS * 16;
    private static final int SECTOR_OFFSET = SECTOR_WIDTH / 2 + 8;
    private static final double TRAIL_GRADE = .43;
    private static final int LANDING = 5;
    private static final int MAX_PAD_CHANGE = 12;
    static final int MAX_ROAD_FILL = 3;
    private static final int BRIDGE_CLEARANCE = 5;
    public static final int MAX_PEAKS = 10;

    private MountainSect() {
    }

    private record Building(Identifier id, Rotation rotation, BlockPos origin, BlockPos site, BlockPos door,
                            Direction outward,
                            MountainShape.Terrace pad) {
        BlockPos landing() {
            return this.door.relative(this.outward, LANDING);
        }
    }

    private record PeakIdentity(Name name, Identifier school) {
    }

    private record Layout(List<Building> buildings, MountainShape shape, BlockPos gateOutside,
                          List<MountainShape.Span> crossings, List<BlockPos> ascentCuts,
                          Map<Building, PeakIdentity> peaks) {
        double hallSetback() {
            BlockPos hall = this.buildings.get(1).site();
            return this.shape.plazas().stream().filter(plaza -> plaza.formalPeak() && plaza.paving() == MountainShape.Paving.SQUARE)
                    .mapToDouble(plaza -> Math.sqrt(horizontalDistanceSquared(plaza.center(), hall))).findFirst().orElse(0);
        }
    }

    private record Tile(double distanceSquared, int y, SectStairway.@Nullable Tread timber, boolean lowerSlab) {
        Tile(double distanceSquared, int y, SectStairway.@Nullable Tread timber) {
            this(distanceSquared, y, timber, false);
        }

        int height() {
            return 2 * this.y - (this.lowerSlab ? 1 : 0);
        }

        Tile atHeight(int height) {
            return new Tile(this.distanceSquared, Math.floorDiv(height + 1, 2), this.timber, (height & 1) != 0);
        }

        boolean rail() {
            return this.timber != null && this.timber.rail();
        }
    }

    private record Bridge(MountainShape.Span span, List<SectStairway.Tread> treads) {
    }

    private record RoadNetwork(MountainShape terrain, Map<BlockPos, Tile> tiles, Map<BlockPos, Direction> rises,
                               Set<BlockPos> lamps, Set<BlockPos> reached) {
        int gaps(Layout layout) {
            int gaps = 0;
            for (Building hall : layout.buildings())
                if (!this.reached.contains(hall.door().relative(hall.outward()))) gaps++;
            for (BlockPos goal : roadGoals(layout))
                if (!this.reached.contains(goal)) gaps += 5;
            return gaps;
        }
    }

    private record Partial(Layout layout, List<Bridge> bridges, RoadNetwork roads, Plan plan, int gaps, boolean loop) {
        boolean improves(Layout candidate, int otherGaps, boolean otherLoop, boolean fewerPeaks) {
            if (fewerPeaks && candidate.peaks().size() != this.layout.peaks().size())
                return candidate.peaks().size() > this.layout.peaks().size();
            return otherGaps < this.gaps || otherGaps == this.gaps && (otherLoop && !this.loop
                    || otherLoop == this.loop && candidate.hallSetback() < this.layout.hallSetback());
        }
    }

    private record Sector(BlockPos locator, List<StructurePiece> pieces) {
        Structure.GenerationStub stub() {
            return new Structure.GenerationStub(this.locator, builder -> this.pieces.forEach(builder::addPiece));
        }
    }

    public static final class Plan {
        private final Map<ChunkPos, Sector> sectors;
        private final List<BoundingBox> reservations;

        private Plan(Map<ChunkPos, Sector> sectors, List<BoundingBox> reservations) {
            this.sectors = Collections.unmodifiableMap(sectors);
            this.reservations = List.copyOf(reservations);
        }

        public List<ChunkPos> districts(ChunkPos root) {
            return this.sectors.keySet().stream().filter(chunk -> !chunk.equals(root)).toList();
        }

        private boolean within(BlockPos origin, int reach) {
            return this.reservations.stream().allMatch(box -> box.minX() >= origin.getX() - reach && box.maxX() <= origin.getX() + reach
                    && box.minZ() >= origin.getZ() - reach && box.maxZ() <= origin.getZ() + reach);
        }

        public List<BoundingBox> reservations() {
            return this.reservations;
        }

        public Optional<Structure.GenerationStub> start(ChunkPos chunk) {
            return Optional.ofNullable(this.sectors.get(chunk)).map(Sector::stub);
        }
    }

    private static RoadNetwork fitRoads(Layout layout, List<Bridge> bridges, SectTerrain.Ground surface, BlockPos origin, long seed) {
        Map<MountainShape.Span, Direction> cliffWalls = new LinkedHashMap<>();
        MountainShape terrain = followTerrain(layout.shape(), layout.crossings(), surface, origin, cliffWalls);
        Map<BlockPos, Tile> groundTiles = roadTiles(terrain);
        placeCliffWalks(groundTiles, cliffWalls, terrain);
        MountainShape hillside = new MountainShape(terrain.terraces(), List.of(), terrain.plazas());
        MountainShape gateShape = new MountainShape(List.of(), terrain.spans().stream().filter(span -> span.width == RoadWidth.GATE).toList(), List.of());
        HashMap<ChunkPos, MountainShape> heights = new HashMap<>();
        SectTerrain.Ground natural = (x, z) -> {
            ChunkPos column = new ChunkPos(x >> 4, z >> 4);
            MountainShape local = heights.computeIfAbsent(column, c -> hillside.in(MountainShape.area(c.getMinBlockX() - 4,
                    c.getMinBlockZ() - 4, c.getMaxBlockX() + 4, c.getMaxBlockZ() + 4)));
            return local.height(x, z, surface.at(origin.getX() + x, origin.getZ() + z) - origin.getY());
        };
        fitJunctions(groundTiles, layout, bridges, gateShape, natural);
        terrain = new MountainShape(terrain.terraces(), terrain.spans().stream()
                .filter(span -> !cliffWalls.containsKey(span)).toList(), terrain.plazas());
        Map<BlockPos, Tile> tiles = layeredRoads(groundTiles, bridges);
        addGroundRailings(layout, tiles, natural);
        Map<BlockPos, Direction> rises = stairDirections(tiles);
        Set<BlockPos> lamps = roadLights(layout, tiles, rises, seed);
        Set<BlockPos> reached = reachableRoads(layout, tiles, List.of(), lamps);
        if (!reachesAll(layout, reached)) {
            Set<BlockPos> without = reachableRoads(layout, tiles, List.of(), Set.of());
            LinkedHashSet<BlockPos> entrances = new LinkedHashSet<>(roadGoals(layout));
            layout.buildings().forEach(hall -> entrances.add(hall.door().relative(hall.outward())));
            for (BlockPos entrance : entrances) {
                if (reached.contains(entrance) || !without.contains(entrance)) continue;
                Set<BlockPos> bypass = walkRoads(entrance, tiles, List.of(), lamps);
                if (bypass.isEmpty()) continue;
                Set<BlockPos> attached = reached;
                BlockPos blocking = lamps.stream().filter(lamp -> touchesRoad(tiles, lamp, bypass) && touchesRoad(tiles, lamp, attached))
                        .min(BlockPos::compareTo).orElse(null);
                if (blocking == null) continue;
                lamps.remove(blocking);
                reached = reachableRoads(layout, tiles, List.of(), lamps);
            }
            if (!reachesAll(layout, reached)) {
                HashSet<BlockPos> bridgeLamps = new HashSet<>(lamps);
                bridgeLamps.removeIf(p -> tiles.get(p).timber() == null);
                Set<BlockPos> litRoute = reachableRoads(layout, tiles, List.of(), bridgeLamps);
                if (litRoute.size() > reached.size()) {
                    lamps = bridgeLamps;
                    reached = litRoute;
                }
            }
        }
        return new RoadNetwork(terrain, tiles, rises, lamps, reached);
    }

    private static boolean touchesRoad(Map<BlockPos, Tile> tiles, BlockPos lamp, Set<BlockPos> road) {
        int height = tiles.get(lamp).height();
        for (Direction side : Direction.Plane.HORIZONTAL)
            for (int dy = -1; dy <= 1; dy++) {
                BlockPos adjacent = lamp.relative(side).above(dy);
                if (road.contains(adjacent) && Math.abs(tiles.get(adjacent).height() - height) <= 1) return true;
            }
        return false;
    }

    private static Plan finish(Structure.GenerationContext context, ChunkPos root, Layout layout, RoadNetwork roads,
                               CultivationRealmPlan geography, BlockPos origin, boolean enormous, long seed) {
        MountainShape terrain = roads.terrain();
        Map<BlockPos, Tile> tiles = roads.tiles();
        Map<BlockPos, Direction> rises = roads.rises();
        Set<BlockPos> lamps = roads.lamps();
        List<Building> waysides = waysides(context.structureTemplateManager(), layout, terrain, tiles, rises, lamps,
                geography, origin, enormous, seed, context.heightAccessor().getMaxY());
        if (!waysides.isEmpty()) {
            ArrayList<MountainShape.Terrace> pads = new ArrayList<>(terrain.terraces());
            waysides.forEach(building -> pads.add(building.pad()));
            terrain = new MountainShape(pads, terrain.spans(), terrain.plazas());
        }
        List<MountainPlanting> plants = MountainPlanting.plan(terrain, tiles.keySet(), origin, seed, p -> {
            CultivationRealmPlan.Zone zone = geography.sample(origin.getX() + p.getX(), origin.getZ() + p.getZ()).zone();
            return zone == CultivationRealmPlan.Zone.FROSTSTONE_PEAKS || zone == CultivationRealmPlan.Zone.FROSTPINE_VALLEY;
        }, enormous ? 95 : 55);
        return partition(context, root, origin, layout, terrain, tiles, rises, lamps, waysides, plants, geography, seed);
    }

    private static List<BlockPos> roadGoals(Layout layout) {
        ArrayList<BlockPos> goals = new ArrayList<>();
        for (int i = 0; i < layout.buildings().size(); i++) {
            Building hall = layout.buildings().get(i);
            if (i < 6 || layout.peaks().containsKey(hall)) goals.add(hall.door().relative(hall.outward()));
        }
        layout.shape().plazas().stream().filter(plaza -> plaza.paving() != MountainShape.Paving.HERB_FIELD)
                .forEach(plaza -> goals.add(plaza.center()));
        return goals;
    }

    private record Seam(BlockPos near, BlockPos far, int steps) {
    }

    private record Interest(MountainShape.Plaza court, List<MountainShape.Span> access, int region, double cost) {
    }

    private static boolean fitsInterest(Layout layout, MountainShape.Plaza court) {
        BlockPos p = court.center();
        int radius = court.radius() + 4;
        BoundingBox floor = MountainShape.area(p.getX() - radius, p.getZ() - radius, p.getX() + radius, p.getZ() + radius);
        if (layout.shape().plazas().stream().anyMatch(plaza ->
                horizontalDistanceSquared(p, plaza.center()) <= Mth.square(radius + Math.max(plaza.summitTop(), plaza.radius()) + 7)))
            return false;
        for (MountainShape.Span span : layout.shape().spans()) {
            if (span.near(p.getX(), p.getZ(), radius + 4)
                    && span.distanceSquared(p.getX(), p.getZ(), span.fraction(p.getX(), p.getZ())) <= Mth.square(radius + 4))
                return false;
        }
        return layout.buildings().stream().noneMatch(building -> horizontalOverlap(floor, building.pad().area(3)));
    }

    private static int minorProminence(BlockPos center, SectTerrain.Ground ground) {
        int crest = 0;
        for (int dx : new int[]{0, 12}) {
            int dz = dx == 0 ? 12 : 0;
            int highSide = Math.max(ground.at(center.getX() + dx, center.getZ() + dz),
                    ground.at(center.getX() - dx, center.getZ() - dz));
            crest = Math.max(crest, center.getY() - highSide);
        }
        return Math.min(crest, 6);
    }

    private static boolean clearBridgeDeck(BlockPos deck, MountainShape.Span gap, List<BlockPos> junctions,
                                           List<MountainShape.Span> roads) {
        for (BlockPos junction : junctions)
            if (horizontalDistanceSquared(deck, junction) <= 36 && Math.abs(deck.getY() - junction.getY()) < BRIDGE_CLEARANCE)
                return false;
        if (bridgeMouth(gap, deck)) return true;
        for (MountainShape.Span road : roads) {
            double along = road.fraction(deck.getX(), deck.getZ());
            if (road.distanceSquared(deck.getX(), deck.getZ(), along) <= Mth.square(road.width.radius + 1)
                    && Math.abs(deck.getY() - road.deck(along)) < BRIDGE_CLEARANCE) return false;
        }
        return true;
    }

    private static boolean bridgeMouth(MountainShape.Span span, BlockPos point) {
        double t = span.fraction(point.getX(), point.getZ());
        return Math.min(t, 1 - t) * Math.hypot(span.dx, span.dz) <= 2;
    }

    private static List<BlockPos> junctions(MountainShape shape) {
        LinkedHashMap<BlockPos, EnumSet<Direction>> headings = new LinkedHashMap<>();
        for (MountainShape.Span span : shape.spans()) {
            Direction heading = Direction.getApproximateNearest(span.dx, 0, span.dz);
            headings.computeIfAbsent(span.from, ignored -> EnumSet.noneOf(Direction.class)).add(heading);
            headings.computeIfAbsent(span.to, ignored -> EnumSet.noneOf(Direction.class)).add(heading.getOpposite());
        }
        return headings.entrySet().stream().filter(entry -> entry.getValue().size() >= 3).map(Map.Entry::getKey).toList();
    }

    private static BlockPos onGround(BlockPos point, SectTerrain.Ground surface) {
        return point.atY(surface.at(point.getX(), point.getZ()));
    }

    private static MountainShape followTerrain(MountainShape shape, List<MountainShape.Span> crossings,
                                               SectTerrain.Ground ground, BlockPos origin, Map<MountainShape.Span, Direction> cliffWalls) {
        // Sample the hills and terraces before any road has shaped its own embankment.
        MountainShape hillside = new MountainShape(shape.terraces(), List.of(), shape.plazas());
        Map<ChunkPos, MountainShape> localHills = new HashMap<>();
        Map<BlockPos, Integer> degree = new HashMap<>();
        for (MountainShape.Span span : shape.spans()) {
            degree.merge(span.from, 1, Integer::sum);
            degree.merge(span.to, 1, Integer::sum);
        }
        Set<BlockPos> landings = new HashSet<>();
        shape.plazas().forEach(plaza -> landings.add(plaza.center()));
        crossings.forEach(span -> {
            if (!shape.spans().contains(span)) {
                landings.add(span.from);
                landings.add(span.to);
            }
        });
        ArrayList<MountainShape.Span> result = new ArrayList<>();
        ArrayList<BlockPos> points = new ArrayList<>();
        ArrayList<RoadWidth> widths = new ArrayList<>();
        for (int i = 0; i < shape.spans().size(); i++) {
            MountainShape.Span span = shape.spans().get(i);
            if (points.isEmpty()) points.add(span.from);
            int samples = Math.max(1, (int) Math.ceil(Math.hypot(span.dx, span.dz) / 4));
            for (int j = 1; j <= samples; j++) {
                double t = (double) j / samples;
                points.add(new BlockPos(span.from.getX() + (int) Math.round(t * span.dx), (int) Math.round(span.deck(t)),
                        span.from.getZ() + (int) Math.round(t * span.dz)));
                widths.add(span.width);
            }
            if (i + 1 < shape.spans().size() && span.width == shape.spans().get(i + 1).width
                    && span.to.equals(shape.spans().get(i + 1).from)
                    && degree.get(span.to) == 2 && !landings.contains(span.to)) continue;
            fitTrail(result, points, widths, localHills, hillside, ground, origin, cliffWalls);
            points.clear();
            widths.clear();
        }
        return new MountainShape(shape.terraces(), List.copyOf(result), shape.plazas());
    }

    private static void fitTrail(List<MountainShape.Span> result, List<BlockPos> points, List<RoadWidth> widths,
                                 Map<ChunkPos, MountainShape> localHills, MountainShape hillside,
                                 SectTerrain.Ground ground, BlockPos origin, Map<MountainShape.Span, Direction> cliffWalls) {
        int last = points.size() - 1;
        double[] height = new double[points.size()], distance = new double[points.size()];
        SectTerrain.Ground slope = (x, z) -> hillside.height(x, z, ground.at(origin.getX() + x, origin.getZ() + z) - origin.getY()) + 1;
        Optional<SectStairway.Route> countyGrade = widths.getFirst() == RoadWidth.SWITCHBACK ? SectStairway.fitMountainSectSwitchback(points,
                slope, p -> !insidePad(hillside, p.getX(), p.getZ())) : Optional.empty();
        Map<BlockPos, Integer> graded = new HashMap<>();
        countyGrade.ifPresent(route -> route.line().forEach(p -> graded.put(p.atY(0), p.getY())));
        for (int i = 1; i <= last; i++) {
            BlockPos a = points.get(i - 1), b = points.get(i);
            distance[i] = distance[i - 1] + Math.hypot(b.getX() - a.getX(), b.getZ() - a.getZ());
        }
        double start = points.getFirst().getY(), end = points.getLast().getY();
        double grade = Math.min(.5, Math.max(TRAIL_GRADE, Math.abs(end - start) / Math.max(1, distance[last])));
        height[0] = start;
        for (int i = 1; i < last; i++) {
            BlockPos point = points.get(i);
            MountainShape local = localHills.computeIfAbsent(ChunkPos.containing(point), chunk -> hillside.in(
                    MountainShape.area(chunk.getMinBlockX() - 5, chunk.getMinBlockZ() - 5, chunk.getMaxBlockX() + 5, chunk.getMaxBlockZ() + 5)));
            int x = point.getX(), z = point.getZ();
            boolean landing = local.terraces().stream().anyMatch(pad -> pad.deck() == point.getY() && pad.distance(x, z) <= LANDING + 4)
                    || local.plazas().stream().anyMatch(plaza -> plaza.center().getY() == point.getY()
                    && plaza.distanceSquared(x, z) <= (plaza.radius() + 4) * (plaza.radius() + 4));
            int surface = landing ? point.getY() : graded.getOrDefault(point.atY(0),
                    local.height(x, z, ground.at(origin.getX() + x, origin.getZ() + z) - origin.getY()) + 1);
            double step = grade * (distance[i] - distance[i - 1]);
            height[i] = Math.clamp(surface, height[i - 1] - step, height[i - 1] + step);
        }
        height[last] = end;
        // Reserve just enough rise to reach the next fixed doorstep, junction or bridge abutment.
        for (int i = last - 1; i > 0; i--) {
            double step = grade * (distance[i + 1] - distance[i]);
            height[i] = Math.clamp(height[i], height[i + 1] - step, height[i + 1] + step);
        }
        for (int i = 1; i <= last; i++) {
            BlockPos a = points.get(i - 1).atY((int) Math.round(height[i - 1]));
            BlockPos b = points.get(i).atY((int) Math.round(height[i]));
            if (a.equals(b)) continue;
            MountainShape.Span span = new MountainShape.Span(a, b, widths.get(i - 1));
            result.add(span);
            if (span.width == RoadWidth.GATE || i < 2 || i == last) continue;
            int x = (a.getX() + b.getX()) >> 1, z = (a.getZ() + b.getZ()) >> 1;
            MountainShape local = localHills.computeIfAbsent(ChunkPos.containing(new BlockPos(x, 0, z)), chunk ->
                    hillside.in(MountainShape.area(chunk.getMinBlockX() - 5, chunk.getMinBlockZ() - 5,
                            chunk.getMaxBlockX() + 5, chunk.getMaxBlockZ() + 5)));
            if (local.shelteredRoad(x, z)) continue;
            Direction heading = Direction.getApproximateNearest(span.dx, 0, span.dz);
            BlockPos road = new BlockPos(x, (a.getY() + b.getY()) >> 1, z);
            SectTerrain.Ground side = (u, v) -> local.height(u, v, ground.at(origin.getX() + u, origin.getZ() + v) - origin.getY());
            Direction wall = CountyCliffWalks.wallAt(road, heading, Math.max(1, (int) span.width.radius), side);
            if (wall != null) cliffWalls.put(span, wall);
        }
    }

    private static void placeCliffWalks(Map<BlockPos, Tile> tiles,
                                        Map<MountainShape.Span, Direction> cliffWalls, MountainShape terrain) {
        for (Map.Entry<MountainShape.Span, Direction> entry : cliffWalls.entrySet()) {
            MountainShape.Span span = entry.getKey();
            Direction wall = entry.getValue();
            BoundingBox box = span.area(3);
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    BlockPos pos = new BlockPos(x, 0, z);
                    Tile tile = tiles.get(pos);
                    double t = span.fraction(x, z);
                    if (tile == null || tile.timber() != null || terrain.shelteredRoad(x, z)
                            || span.distanceSquared(x, z, t) != tile.distanceSquared()) continue;
                    Direction outside = wall.getOpposite();
                    boolean edge = !tiles.containsKey(pos.relative(outside));
                    int across = wall.getStepX() * (x - (int) Math.round(span.from.getX() + t * span.dx))
                            + wall.getStepZ() * (z - (int) Math.round(span.from.getZ() + t * span.dz));
                    int along = wall.getAxis() == Direction.Axis.X ? z : x;
                    CountyCliffWalks.Tile ledge = CountyCliffWalks.tile(wall, along, across, Math.max(1, (int) span.width.radius));
                    SectStairway.Tread tread = new SectStairway.Tread(pos.atY(tile.y()), null, edge ? 0 : -1, false,
                            edge ? 1 << outside.get2DDataValue() : 0, false, false, false, false, false, ledge, 0);
                    tiles.put(pos, new Tile(tile.distanceSquared(), tile.y(), tread, tile.lowerSlab()));
                }
            }
        }
    }

    public static List<Identifier> allSchools(Registry<SectPeak> definitions) {
        return definitions.listElements().map(holder -> holder.key().identifier()).toList();
    }

    public static List<Identifier> drawSchools(int maxPeaks, List<Identifier> pool, Registry<SectPeak> definitions,
                                               @Nullable Name sectName, RandomSource random) {
        pool = List.copyOf(new LinkedHashSet<>(pool));
        if (pool.isEmpty()) pool = allSchools(definitions);
        if (pool.isEmpty()) return List.of();
        int count = Math.max(1, maxPeaks - 1 + random.nextInt(2));
        ArrayList<Identifier> result = new ArrayList<>(count);
        ArrayList<Identifier> remaining = new ArrayList<>();
        while (result.size() < count) {
            if (remaining.isEmpty()) remaining.addAll(pool);
            int total = 0;
            for (Identifier peak : remaining) total += peakWeight(peak, definitions, sectName);
            int roll = random.nextInt(Math.max(1, total));
            for (int i = 0; i < remaining.size(); i++) {
                roll -= peakWeight(remaining.get(i), definitions, sectName);
                if (roll < 0) {
                    result.add(remaining.remove(i));
                    break;
                }
            }
        }
        return List.copyOf(result);
    }

    private static int peakWeight(Identifier peak, Registry<SectPeak> definitions, @Nullable Name sectName) {
        return definitions.get(SectPeak.key(peak)).map(holder -> holder.value().effectiveWeight(sectName)).orElse(1);
    }

    private static BlockPos outsideDoor(Building gate) {
        MountainShape.Terrace pad = gate.pad();
        BlockPos door = gate.door();
        return switch (gate.outward().getOpposite()) {
            case EAST -> new BlockPos(pad.x1(), door.getY(), door.getZ());
            case WEST -> new BlockPos(pad.x0(), door.getY(), door.getZ());
            case SOUTH -> new BlockPos(door.getX(), door.getY(), pad.z1());
            default -> new BlockPos(door.getX(), door.getY(), pad.z0());
        };
    }

    private record UpperCrossing(BlockPos from, BlockPos to, MountainShape.Span span, double score) {
    }

    private static BlockPos along(BlockPos from, BlockPos to, double fraction) {
        return new BlockPos((int) Math.round(Mth.lerp(fraction, from.getX(), to.getX())), 0,
                (int) Math.round(Mth.lerp(fraction, from.getZ(), to.getZ())));
    }

    private record Ascent(MountainShape.Plaza start, MountainShape.Plaza end, List<MountainShape.Plaza> stops) {
    }

    private record PeakLot(Building hall, BlockPos junction) {
    }

    private record PeakSite(BlockPos center, double quality, boolean shoulder) {
    }

    private static double horizontalDistanceSquared(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    private record Ridge(int drop, int relief, int dx, int dz) {
    }

    // Measure the smaller drop on opposite flanks. A plain or an even hillside has no crest to accent.
    private static Ridge ridgeProfile(BlockPos center, SectTerrain.Ground natural, double phase) {
        int prominence = Integer.MIN_VALUE, lower = Integer.MAX_VALUE, ridgeX = 0, ridgeZ = 0;
        for (int i = 0; i < 4; i++) {
            double bearing = phase + i * Math.PI / 4;
            int dx = (int) Math.round(42 * Math.cos(bearing)), dz = (int) Math.round(42 * Math.sin(bearing));
            int left = natural.at(center.getX() + dx, center.getZ() + dz), right = natural.at(center.getX() - dx, center.getZ() - dz);
            lower = Math.min(lower, Math.min(left, right));
            int higherFlank = Math.max(left, right);
            if (center.getY() - higherFlank > prominence) {
                prominence = center.getY() - higherFlank;
                ridgeX = -dz;
                ridgeZ = dx;
            }
        }
        return new Ridge(prominence, center.getY() - lower, ridgeX, ridgeZ);
    }

    private static MountainShape.Plaza summit(PeakSite site, SectTerrain.Ground natural, double phase, boolean court, double campusScale) {
        BlockPos center = site.center();
        Ridge ridge = ridgeProfile(center, natural, phase);
        int rise = site.shoulder() ? Math.clamp(8 - ridge.drop(), 7, MountainShape.MAX_SHOULDER_RISE)
                : Math.clamp(5 + (ridge.relief() + ridge.drop()) / 6, 7, 14);
        int deck = center.getY() + rise;
        if (!site.shoulder()) {
            int[] crown = new int[8];
            for (int i = 0; i < crown.length; i++) {
                double direction = phase + i * Math.TAU / crown.length;
                crown[i] = natural.at(center.getX() + (int) Math.round(12 * Math.cos(direction)),
                        center.getZ() + (int) Math.round(12 * Math.sin(direction)));
            }
            Arrays.sort(crown);
            deck = Math.clamp((crown[3] + crown[4]) / 2, center.getY() - 8, center.getY() + 2);
        }
        return new MountainShape.Plaza(center.atY(deck), court ? 9 : 5, 4,
                court ? MountainShape.Paving.SQUARE : MountainShape.Paving.NONE, rise, ridge.dx, ridge.dz,
                site.shoulder() ? MountainShape.SHOULDER_WIDTH : MountainShape.SUMMIT_WIDTH,
                (int) Math.round(24 * campusScale));
    }

    private record Plot(Building hall, BlockPos junction, MountainShape.Span approach, double cost) {
        void place(List<Building> buildings, List<MountainShape.Span> spans) {
            buildings.add(this.hall);
            spans.add(this.approach);
            spans.add(new MountainShape.Span(this.hall.landing(), this.hall.door(), RoadWidth.FOOTPATH));
        }

        boolean conflicts(Plot other) {
            BoundingBox pad = this.hall.pad().area(2), neighbor = other.hall.pad().area(2);
            return horizontalOverlap(pad, neighbor) || horizontalOverlap(pad, other.approach.area(3))
                    || horizontalOverlap(neighbor, this.approach.area(3));
        }
    }

    private static @Nullable Plot surveyPlot(StructureTemplateManager templates, Identifier id, BlockPos junction,
                                             double bearing, int distance, SectTerrain.Ground surface,
                                             List<Building> buildings, List<MountainShape.Plaza> plazas, List<MountainShape.Span> spans) {
        return surveyPlot(templates, id, junction, bearing, distance, surface, buildings, plazas, spans, null);
    }

    private static @Nullable Plot surveyPlot(StructureTemplateManager templates, Identifier id, BlockPos junction,
                                             double bearing, int distance, SectTerrain.Ground surface,
                                             List<Building> buildings, List<MountainShape.Plaza> plazas, List<MountainShape.Span> spans,
                                             @Nullable Integer summitDeck) {
        int x = junction.getX() + (int) Math.round(distance * Math.cos(bearing));
        int z = junction.getZ() + (int) Math.round(distance * Math.sin(bearing));
        BlockPos site = new BlockPos(x, surface.at(x, z), z);
        Building hall = building(templates, id, site, junction, false);
        if (hall == null) return null;
        int step = (int) Math.floor(TRAIL_GRADE * Math.sqrt(horizontalDistanceSquared(junction, hall.landing())));
        int target = summitDeck == null ? site.getY() : summitDeck;
        int deck = Math.clamp(target, junction.getY() - step, junction.getY() + step);
        if (Math.abs(deck - site.getY()) > (summitDeck == null ? 5 : 8)) return null;
        if (deck != site.getY()) hall = building(templates, id, site.atY(deck), junction, false);
        if (hall == null || !fits(hall, buildings, plazas, spans)) return null;
        MountainShape.Span approach = new MountainShape.Span(junction, hall.landing(), RoadWidth.FOOTPATH);
        for (Building neighbor : buildings)
            if (horizontalOverlap(approach.area(2), neighbor.pad().area(1))) return null;
        double change = padEarthwork(hall.pad(), surface);
        if (!Double.isFinite(change)) return null;
        return new Plot(hall, junction, approach, change + .45 * Math.abs(site.getY() - junction.getY()));
    }

    private record ProcessionFrontage(Plot plot, int station) {
    }

    private enum FrontageSearch {NEAR, WIDE, DENSE}

    private static void addPass(List<MountainShape.Span> spans, List<MountainShape.Span> crossings,
                                MountainShape.Plaza from, MountainShape.Plaza to, int hand, SectTerrain.Ground surface) {
        BlockPos a = from.center(), b = to.center();
        int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
        double length = Math.hypot(dx, dz);
        record Crossing(MountainShape.Span span, double score) {
        }
        ArrayList<Crossing> options = new ArrayList<>();
        double bearing = Math.atan2(dz, dx);
        for (double t = .25; t <= .75; t += .0625) {
            for (int offset = -36; offset <= 36; offset += 18) {
                int x = (int) Math.round(a.getX() + t * dx - offset * dz / length);
                int z = (int) Math.round(a.getZ() + t * dz + offset * dx / length);
                int bed = surface.at(x, z);
                for (double turn : new double[]{0, -.56, .56}) {
                    for (int half : new int[]{7, 11, 17, 24, 33}) {
                        int u = (int) Math.round(half * Math.cos(bearing + turn)), v = (int) Math.round(half * Math.sin(bearing + turn));
                        BlockPos near = onGround(new BlockPos(x - u, 0, z - v), surface);
                        BlockPos far = onGround(new BlockPos(x + u, 0, z + v), surface);
                        double score = Math.min(near.getY(), far.getY()) - bed - half * .42
                                - Math.abs(near.getY() - far.getY()) * 1.2 - Math.abs(offset) * .08;
                        score -= .4 * (Math.abs(near.getY() - a.getY()) + Math.abs(far.getY() - b.getY()));
                        if (score >= 3 && from.distanceSquared(near.getX(), near.getZ()) >= Mth.square(from.summitTop() + 10)
                                && to.distanceSquared(far.getX(), far.getZ()) >= Mth.square(to.summitTop() + 10))
                            options.add(new Crossing(new MountainShape.Span(near, far), score));
                    }
                }
            }
        }
        MountainShape.Span gap = options.stream().sorted(Comparator.comparingDouble(Crossing::score).reversed()).limit(12).map(Crossing::span)
                .filter(trial -> SectStairway.fitMountainSectGapBridge(trial.from, trial.to, surface, p -> true, 72).isPresent())
                .findFirst().orElse(null);
        if (gap == null) {
            addHillsideTrail(spans, from, to, hand * 8, surface);
            return;
        }
        addHillsideTrail(spans, a, gap.from, hand * 10, surface, false);
        spans.add(gap);
        crossings.add(gap);
        addHillsideTrail(spans, gap.to, b, -hand * 9, surface, false);
    }

    private static void addHillsideTrail(List<MountainShape.Span> spans, MountainShape.Plaza from, MountainShape.Plaza to,
                                         int bend, SectTerrain.Ground surface) {
        addHillsideTrail(spans, from.center(), to.center(), bend, surface, false);
    }

    private static void addHillsideTrail(List<MountainShape.Span> spans, BlockPos from, BlockPos to,
                                         int bend, SectTerrain.Ground surface, boolean footpath) {
        if (horizontalDistanceSquared(from, to) == 0) return;
        double run = Math.sqrt(horizontalDistanceSquared(from, to));
        if (Math.abs(to.getY() - from.getY()) > TRAIL_GRADE * run) {
            addSwitchbacks(spans, from, to, bend, surface, footpath);
            return;
        }
        ArrayList<MountainShape.Span> direct = new ArrayList<>();
        addTrail(direct, from, to, bend, footpath ? RoadWidth.FOOTPATH : RoadWidth.MAIN);
        if (run >= 30 && direct.stream().anyMatch(span -> steepTerrain(span, surface))) {
            double offset = Math.min(33, run * .3);
            double lowest = hillsideCost(direct, surface);
            for (double turn : new double[]{offset, -offset, offset * .55, -offset * .55}) {
                ArrayList<MountainShape.Span> contour = new ArrayList<>();
                addTrail(contour, from, to, turn, footpath ? RoadWidth.FOOTPATH : RoadWidth.MAIN);
                double cost = hillsideCost(contour, surface);
                if (cost < lowest) {
                    lowest = cost;
                    direct = contour;
                }
            }
        }
        // Find contiguous steep terrain, then bend only the part that actually needs a longer climb.
        int next = 0;
        while (next < direct.size()) {
            int first = next;
            while (first < direct.size() && !steepTerrain(direct.get(first), surface)) first++;
            if (first == direct.size()) {
                spans.addAll(direct.subList(next, first));
                return;
            }
            int start = Math.max(next, first - 1);
            int end = first + 1;
            while (end < direct.size() && (steepTerrain(direct.get(end), surface)
                    || end + 1 < direct.size() && steepTerrain(direct.get(end + 1), surface))) end++;
            end = Math.min(end + 1, direct.size());
            spans.addAll(direct.subList(next, start));
            BlockPos a = direct.get(start).from, b = direct.get(end - 1).to;
            addSwitchbacks(spans, a, b, bend, surface, footpath);
            next = end;
        }
    }

    private static boolean steepTerrain(MountainShape.Span span, SectTerrain.Ground surface) {
        int rise = surface.at(span.to.getX(), span.to.getZ()) - surface.at(span.from.getX(), span.from.getZ());
        return Math.abs(rise) >= 5 && Math.abs(rise) > .52 * Math.hypot(span.dx, span.dz);
    }

    private static double hillsideCost(List<MountainShape.Span> road, SectTerrain.Ground surface) {
        double cost = 0;
        for (MountainShape.Span span : road) {
            int a = surface.at(span.from.getX(), span.from.getZ()), b = surface.at(span.to.getX(), span.to.getZ());
            int middle = surface.at((span.from.getX() + span.to.getX()) >> 1, (span.from.getZ() + span.to.getZ()) >> 1);
            double length = Math.hypot(span.dx, span.dz);
            cost += .35 * length + .7 * Math.abs(b - span.to.getY())
                    + 2.5 * Math.max(0, Math.abs(middle - a) + Math.abs(b - middle) - length * TRAIL_GRADE);
        }
        return cost;
    }

    private static void addSwitchbacks(List<MountainShape.Span> output, BlockPos from, BlockPos to,
                                       int bend, SectTerrain.Ground surface, boolean footpath) {
        addSwitchbacks(output, from, to, bend, surface, footpath, null);
    }

    private static void addSwitchbacks(List<MountainShape.Span> output, BlockPos from, BlockPos to,
                                       int bend, SectTerrain.Ground surface, boolean footpath, @Nullable Predicate<List<MountainShape.Span>> clear) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double run = Math.hypot(dx, dz);
        if (run < 1) return;
        int climb = Math.abs(to.getY() - from.getY());
        RoadWidth roadWidth = footpath ? RoadWidth.FOOTPATH : RoadWidth.SWITCHBACK;
        if (clear == null && !footpath && run >= 20 && run <= 160 && climb >= 12) {
            Optional<SectStairway.Route> road = CountyRoadFallbacks.mountainSectSwitchback(from, to, surface, p -> true);
            if (road.isPresent()) {
                List<BlockPos> line = road.get().line();
                int step = 4;
                BlockPos previous = from;
                for (int i = step; i < line.size() - 1; i += step) {
                    BlockPos point = line.get(i);
                    if (horizontalDistanceSquared(previous, point) > 0)
                        output.add(new MountainShape.Span(previous, point, roadWidth));
                    previous = point;
                }
                if (horizontalDistanceSquared(previous, to) > 0)
                    output.add(new MountainShape.Span(previous, to, roadWidth));
                return;
            }
        }
        int terrainClimb = Math.abs(surface.at(to.getX(), to.getZ()) - surface.at(from.getX(), from.getZ()));
        double required = Math.max(climb, terrainClimb) / .32;
        int turns = Math.clamp(2 + 2L * (int) (required / Math.max(56, run * 2)), 2, 8);
        double offsetWidth = Math.clamp(Math.max(Math.min(31, run * .32), required / (2 * turns)), footpath ? 7 : 11, 65);
        List<MountainShape.Span> best = List.of();
        double bestCost = Double.POSITIVE_INFINITY;
        int preferred = bend < 0 ? -1 : 1;
        double[] offsets = clear == null ? new double[]{0} : new double[]{0, .85};
        for (double sideOffset : offsets) {
            for (int side : new int[]{preferred, -preferred}) {
                for (double factor : new double[]{1, 1.35}) {
                    ArrayList<MountainShape.Span> route = new ArrayList<>();
                    BlockPos previous = from;
                    for (int turn = 1; turn <= turns; turn++) {
                        double fraction = turn / (double) (turns + 1);
                        double offset = (sideOffset + (turn % 2 == 0 ? -1 : 1)) * side * offsetWidth * factor;
                        BlockPos corner = new BlockPos((int) Math.round(from.getX() + fraction * dx - offset * dz / run),
                                (int) Math.round(Mth.lerp(fraction, from.getY(), to.getY())),
                                (int) Math.round(from.getZ() + fraction * dz + offset * dx / run));
                        addTrail(route, previous, corner, 0, roadWidth);
                        previous = corner;
                    }
                    addTrail(route, previous, to, 0, roadWidth);
                    double cost = 0;
                    for (MountainShape.Span span : route) {
                        double segment = Math.hypot(span.dx, span.dz);
                        int delta = surface.at(span.to.getX(), span.to.getZ()) - span.to.getY();
                        double steepness = Math.max(0, Math.abs(span.to.getY() - span.from.getY()) - TRAIL_GRADE * segment);
                        cost += .30 * segment + Math.abs(delta) + 4 * steepness * steepness;
                    }
                    if (cost < bestCost && (clear == null || clear.test(route))) {
                        bestCost = cost;
                        best = route;
                    }
                }
            }
        }
        output.addAll(best);
    }

    private static double padEarthwork(MountainShape.Terrace pad, SectTerrain.Ground surface) {
        int sum = 0;
        int width = Math.min(pad.x1() - pad.x0(), pad.z1() - pad.z0());
        int fillLimit = width > 24 ? MAX_PAD_CHANGE : 8;
        for (int x : new int[]{pad.x0(), (pad.x0() + pad.x1()) / 2, pad.x1()}) {
            for (int z : new int[]{pad.z0(), (pad.z0() + pad.z1()) / 2, pad.z1()}) {
                int change = pad.deck() - 2 - surface.at(x, z);
                if (change > fillLimit || change < -MAX_PAD_CHANGE) return Double.POSITIVE_INFINITY;
                sum += change > 0 ? change * 2 : -change;
            }
        }
        return sum / 9.0;
    }

    private static boolean fits(Building hall, List<Building> buildings, List<MountainShape.Plaza> plazas,
                                List<MountainShape.Span> spans) {
        BoundingBox padded = hall.pad().area(2);
        return buildings.stream().noneMatch(other -> horizontalOverlap(padded, other.pad().area(0)))
                && spans.stream().noneMatch(span -> horizontalOverlap(padded, span.area(3)))
                && plazas.stream().noneMatch(p -> {
            if (hall.pad().area(p.radius() + 1)
                    .intersects(p.center().getX(), p.center().getZ(), p.center().getX(), p.center().getZ()))
                return true;
            if (p.paving() == MountainShape.Paving.NONE) return false;
            BlockPos front = hall.door().relative(hall.outward(), 2);
            int dx = Math.max(0, Math.abs(front.getX() - p.center().getX()) - p.radius());
            int dz = Math.max(0, Math.abs(front.getZ() - p.center().getZ()) - p.radius());
            return Math.abs(front.getY() - p.center().getY()) > (dx + dz) * .5;
        });
    }

    private static @Nullable Building building(StructureTemplateManager templates, Identifier id,
                                               BlockPos site, BlockPos junction, boolean gate) {
        Optional<StructureTemplate> template = templates.get(id);
        if (template.isEmpty()) return null;
        Vec3i size = template.get().getSize();
        int dx = junction.getX() - site.getX(), dz = junction.getZ() - site.getZ();
        Direction outward = Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST)
                : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        Rotation rotation = switch (gate ? outward.getOpposite() : outward) {
            case NORTH -> Rotation.CLOCKWISE_180;
            case EAST -> Rotation.COUNTERCLOCKWISE_90;
            case WEST -> Rotation.CLOCKWISE_90;
            default -> Rotation.NONE;
        };
        BlockPos origin = site.subtract(new BlockPos(size.getX() / 2, 2, size.getZ() / 2).rotate(rotation));
        BlockPos opposite = origin.offset(new BlockPos(size.getX() - 1, 0, size.getZ() - 1).rotate(rotation));
        MountainShape.Terrace pad = new MountainShape.Terrace(Math.min(origin.getX(), opposite.getX()), Math.min(origin.getZ(), opposite.getZ()),
                Math.max(origin.getX(), opposite.getX()), Math.max(origin.getZ(), opposite.getZ()), site.getY());
        return new Building(id, rotation, origin, site, origin.offset(new BlockPos(size.getX() / 2, 2,
                gate ? 0 : size.getZ() - 1).rotate(rotation)), outward, pad);
    }

    private static void addTrail(List<MountainShape.Span> spans, BlockPos start, BlockPos end, double bend, RoadWidth width) {
        int dx = end.getX() - start.getX(), dz = end.getZ() - start.getZ();
        double length = Math.hypot(dx, dz);
        if (length < 1) return;
        int steps = Math.max(2, (int) Math.ceil(length / 8));
        BlockPos previous = start;
        for (int i = 1; i <= steps; i++) {
            double t = i / (double) steps, bow = bend * Math.sin(Math.PI * t);
            BlockPos next = new BlockPos((int) Math.round(start.getX() + t * dx - bow * dz / length),
                    (int) Math.round(start.getY() + (end.getY() - start.getY()) * t),
                    (int) Math.round(start.getZ() + t * dz + bow * dx / length));
            if (i == steps) next = end;
            if (horizontalDistanceSquared(previous, next) > 0) spans.add(new MountainShape.Span(previous, next, width));
            previous = next;
        }
    }

    private static double earthwork(CultivationRealmPlan geography, BlockPos origin, Layout layout, int maxY) {
        double cost = 0;
        for (MountainShape.Span span : layout.shape().spans()) {
            BlockPos pos = origin.offset(span.to);
            CultivationRealmPlan.Column column = geography.sample(pos.getX(), pos.getZ());
            if (column.waterLevel() > 0 || column.island() || column.continent() == null)
                return Double.POSITIVE_INFINITY;
            double fill = pos.getY() - column.floor();
            if (pos.getY() + 4 > maxY) return Double.POSITIVE_INFINITY;
            cost += fill < 0 ? -2 * fill : fill;
        }
        for (Building building : layout.buildings()) {
            MountainShape.Terrace pad = building.pad();
            if (origin.getY() + pad.deck() + 22 > maxY) return Double.POSITIVE_INFINITY;
            for (int x : new int[]{pad.x0(), pad.x1()}) {
                for (int z : new int[]{pad.z0(), pad.z1()}) {
                    CultivationRealmPlan.Column column = geography.sample(origin.getX() + x, origin.getZ() + z);
                    if (column.waterLevel() > 0 || column.island() || column.continent() == null)
                        return Double.POSITIVE_INFINITY;
                    double change = Math.abs(origin.getY() + pad.deck() - column.floor());
                    cost += change;
                }
            }
        }
        return cost / layout.shape().spans().size();
    }

    private static Map<BlockPos, Tile> roadTiles(MountainShape shape) {
        Map<BlockPos, Tile> tiles = new LinkedHashMap<>();
        for (MountainShape.Span span : shape.spans()) {
            double radius = span.width.radius;
            BoundingBox area = span.area((int) Math.ceil(radius));
            for (int x = area.minX(); x <= area.maxX(); x++) {
                for (int z = area.minZ(); z <= area.maxZ(); z++) {
                    double t = span.fraction(x, z), distance = span.distanceSquared(x, z, t);
                    if (distance > radius * radius || insidePad(shape, x, z)) continue;
                    BlockPos key = new BlockPos(x, 0, z);
                    Tile old = tiles.get(key);
                    int deck = (int) Math.round(span.deck(t));
                    if (old == null || distance < old.distanceSquared()) tiles.put(key, new Tile(distance, deck, null));
                }
            }
        }
        for (MountainShape.Plaza plaza : shape.plazas()) {
            if (!plaza.paving().stoneCourt()) continue;
            int radius = plaza.radius();
            for (int x = -radius; x <= radius; x++)
                for (int z = -radius; z <= radius; z++)
                    if (plaza.paved(x, z)) tiles.put(plaza.center().atY(0).offset(x, 0, z),
                            new Tile(0, plaza.center().getY(), null));
        }
        return tiles;
    }

    private static Map<BlockPos, Direction> stairDirections(Map<BlockPos, Tile> tiles) {
        Map<BlockPos, Direction> rises = new HashMap<>();
        tiles.forEach((pos, tile) -> {
            if (tile.timber() != null && tile.timber().bridge()) {
                if (tile.timber().rise() != null) rises.put(pos, tile.timber().rise());
                return;
            }
            double closest = Double.POSITIVE_INFINITY;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                Tile lower = tiles.get(pos.relative(side).below());
                if (lower != null && lower.distanceSquared() < closest) {
                    rises.put(pos, side.getOpposite());
                    closest = lower.distanceSquared();
                }
            }
        });
        return rises;
    }

    private static void fitJunctions(Map<BlockPos, Tile> tiles, Layout layout, List<Bridge> bridges,
                                     MountainShape gateShape, SectTerrain.Ground ground) {
        Map<BlockPos, Integer> fixed = new HashMap<>();
        for (Building hall : layout.buildings()) {
            for (int i = 1; i <= 2; i++) {
                BlockPos entry = hall.door().relative(hall.outward(), i);
                fixed.put(entry.atY(0), entry.getY());
            }
        }
        fixed.put(layout.gateOutside().atY(0), layout.gateOutside().getY());
        for (MountainShape.Plaza plaza : layout.shape().plazas()) {
            int radius = plaza.paving() != MountainShape.Paving.NONE ? plaza.radius() : 0;
            for (int x = -radius; x <= radius; x++)
                for (int z = -radius; z <= radius; z++)
                    fixed.put(plaza.center().atY(0).offset(x, 0, z), plaza.center().getY());
        }
        for (Bridge bridge : bridges)
            for (SectStairway.Tread tread : bridge.treads())
                if (!tread.bridge()) fixed.put(tread.position().atY(0), tread.position().getY());
        HashMap<BlockPos, Integer> lower = new HashMap<>();
        HashMap<BlockPos, Integer> upper = new HashMap<>();
        tiles.replaceAll((pos, original) -> {
            Tile tile = original;
            int floor = ground.at(pos.getX(), pos.getZ());
            int min = 2 * (floor - 3), max = 2 * (floor + MAX_ROAD_FILL);
            if (gateShape.gateRoad(pos.getX(), pos.getZ())) {
                // Match the gate's earthwork near its two thresholds, then stay within the usual hillside budget.
                int threshold = Math.min(layout.buildings().getFirst().door().distManhattan(pos.atY(tile.y())),
                        layout.gateOutside().distManhattan(pos.atY(tile.y())));
                if (threshold <= 4) {
                    min = Math.min(min, tile.height());
                    max = Math.max(max, tile.height());
                }
            }
            if (tile.timber() != null) {
                BlockPos backing = pos.relative(tile.timber().ledge().wall(), 2);
                int wall = ground.at(backing.getX(), backing.getZ());
                if (wall >= tile.y() - 1 && tile.y() - floor <= 6)
                    max = Math.max(max, 2 * Math.min(wall + 1, floor + 6));
                else tile = new Tile(tile.distanceSquared(), tile.y(), null);
            }
            if (fixed.containsKey(pos)) min = max = 2 * fixed.get(pos);
            lower.put(pos, min);
            upper.put(pos, max);
            return tile.atHeight(Math.clamp(tile.height(), min, max));
        });
        spreadGrade(tiles, lower, false);
        spreadGrade(tiles, upper, true);
    }

    private static void spreadGrade(Map<BlockPos, Tile> tiles, Map<BlockPos, Integer> limits, boolean raise) {
        ArrayDeque<BlockPos> queue = new ArrayDeque<>(tiles.keySet());
        while (!queue.isEmpty()) {
            BlockPos at = queue.removeFirst();
            int height = tiles.get(at).height();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos p = at.relative(side);
                Tile tile = tiles.get(p);
                if (tile == null) continue;
                int next = raise ? Math.min(limits.get(p), height - 1) : Math.max(limits.get(p), height + 1);
                if (raise ? next > tile.height() : next < tile.height()) {
                    tiles.put(p, tile.atHeight(next));
                    queue.addLast(p);
                }
            }
        }
    }

    private static Map<BlockPos, Tile> layeredRoads(Map<BlockPos, Tile> ground, List<Bridge> bridges) {
        Map<BlockPos, Tile> layers = new LinkedHashMap<>();
        ground.forEach((column, tile) -> layers.put(column.atY(tile.y()), tile));
        for (Bridge bridge : bridges) {
            // The final road grade can differ from the surveyed centerline. Keep a span only if it
            // still has room for a deck and guardrails over all neighboring roads.
            boolean blocked = bridge.treads().stream().anyMatch(tread -> {
                BlockPos pos = tread.position();
                if (bridgeMouth(bridge.span(), pos)) return false;
                return Direction.Plane.HORIZONTAL.stream().anyMatch(side -> closeToGround(ground, pos.relative(side)))
                        || closeToGround(ground, pos);
            });
            if (blocked) continue;
            for (SectStairway.Tread tread : bridge.treads()) {
                BlockPos pos = tread.position();
                Tile lower = ground.get(pos.atY(0));
                if (lower != null && Math.abs(lower.y() - pos.getY()) < BRIDGE_CLEARANCE)
                    layers.remove(pos.atY(lower.y()));
                layers.put(pos, new Tile(0, pos.getY(), tread, tread.rise() != null));
            }
        }
        return layers;
    }

    private static boolean closeToGround(Map<BlockPos, Tile> ground, BlockPos pos) {
        Tile tile = ground.get(pos.atY(0));
        return tile != null && Math.abs(tile.y() - pos.getY()) < BRIDGE_CLEARANCE;
    }

    private static void addGroundRailings(Layout layout, Map<BlockPos, Tile> tiles, SectTerrain.Ground ground) {
        HashSet<BlockPos> exits = new HashSet<>();
        List<MountainShape.Plaza> courts = layout.shape().plazas().stream().filter(plaza -> plaza.paving() != MountainShape.Paving.NONE).toList();
        for (Building hall : layout.buildings()) {
            exits.add(hall.door().relative(hall.outward()));
            exits.add(hall.door().relative(hall.outward(), 2));
        }
        exits.add(layout.gateOutside());
        for (Map.Entry<BlockPos, Tile> entry : tiles.entrySet()) {
            BlockPos pos = entry.getKey();
            Tile tile = entry.getValue();
            if (tile.timber() != null || tile.distanceSquared() < .85 || exits.contains(pos)
                    || courts.stream().anyMatch(plaza -> plaza.paved(pos.getX() - plaza.center().getX(), pos.getZ() - plaza.center().getZ())))
                continue;
            int drops = 0;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos edge = pos.relative(side);
                if (!nearby(tiles, edge, false) && pos.getY() - ground.at(edge.getX(), edge.getZ()) >= 4)
                    drops |= 1 << side.get2DDataValue();
            }
            if (drops != 0) {
                SectStairway.Tread rail = new SectStairway.Tread(pos, null, 0, false, drops, false, false, false);
                entry.setValue(new Tile(tile.distanceSquared(), tile.y(), rail, tile.lowerSlab()));
            }
        }
    }

    private static Set<BlockPos> roadLights(Layout layout, Map<BlockPos, Tile> tiles, Map<BlockPos, Direction> rises, long seed) {
        Set<BlockPos> corners = new HashSet<>();
        MountainShape.Span previous = null;
        for (MountainShape.Span span : layout.shape().spans()) {
            if (previous != null && previous.to.equals(span.from) && previous.dx * span.dx + previous.dz * span.dz
                    < .83 * Math.hypot(previous.dx, previous.dz) * Math.hypot(span.dx, span.dz)) {
                for (int dx = -4; dx <= 4; dx++)
                    for (int dz = -4; dz <= 4; dz++) corners.add(span.from.atY(0).offset(dx, 0, dz));
            }
            previous = span;
        }
        List<BlockPos> edges = new ArrayList<>();
        for (Map.Entry<BlockPos, Tile> entry : tiles.entrySet()) {
            BlockPos pos = entry.getKey();
            SectStairway.Tread timber = entry.getValue().timber();
            if (timber != null && !timber.rail() || entry.getValue().lowerSlab()) continue;
            if (timber == null && (entry.getValue().distanceSquared() < 1.8
                    || Direction.Plane.HORIZONTAL.stream().filter(side -> nearby(tiles, pos.relative(side), false)).count() != 3))
                continue;
            if (layout.shape().plazas().stream().anyMatch(p -> p.paving() != MountainShape.Paving.NONE
                    && Math.abs(pos.getX() - p.center().getX()) <= p.radius() + 3
                    && Math.abs(pos.getZ() - p.center().getZ()) <= p.radius() + 3)) continue;
            if (layout.buildings().stream().anyMatch(b -> b.pad().distance(pos.getX(), pos.getZ()) <= LANDING + 1))
                continue;
            if (tiles.containsKey(pos.above(3)) || tiles.containsKey(pos.above(4)) || tiles.containsKey(pos.above(5)))
                continue;
            edges.add(pos);
        }
        edges.sort(Comparator.<BlockPos>comparingInt(p -> {
            SectStairway.Tread timber = tiles.get(p).timber();
            if (timber != null && timber.bridge()) return 0;
            return corners.contains(p.atY(0)) ? 1 : rises.containsKey(p) ? 3 : 2;
        }).thenComparingLong(p -> HashCommon.murmurHash3(seed ^ p.asLong())));
        Set<BlockPos> lamps = new HashSet<>();
        Map<ChunkPos, List<BlockPos>> nearbyLights = new HashMap<>();
        for (BlockPos pos : edges) {
            ChunkPos cell = ChunkPos.containing(pos);
            boolean lit = false;
            for (int x = -1; x <= 1 && !lit; x++)
                for (int z = -1; z <= 1 && !lit; z++)
                    for (BlockPos light : nearbyLights.getOrDefault(new ChunkPos(cell.x() + x, cell.z() + z), List.of()))
                        if (light.distSqr(pos) < 12 * 12) {
                            lit = true;
                            break;
                        }
            if (lit) continue;
            nearbyLights.computeIfAbsent(cell, ignored -> new ArrayList<>()).add(pos);
            lamps.add(pos);
        }
        return lamps;
    }

    private record Roadside(BlockPos edge, double gap) {
    }

    private static List<Building> waysides(StructureTemplateManager templates, Layout layout, MountainShape terrain,
                                           Map<BlockPos, Tile> tiles, Map<BlockPos, Direction> rises, Set<BlockPos> lamps,
                                           CultivationRealmPlan geography, BlockPos origin, boolean enormous, long seed, int maxY) {
        Set<BlockPos> roadColumns = new HashSet<>();
        for (BlockPos tile : tiles.keySet()) roadColumns.add(tile.atY(0));
        Set<BlockPos> reachable = reachableRoads(layout, tiles, List.of(), lamps);
        // Sample both sides of a winding trail; a single point in a chunk can fall on its inside bend.
        Map<Long, BlockPos> edges = new HashMap<>();
        for (Map.Entry<BlockPos, Tile> entry : tiles.entrySet()) {
            BlockPos edge = entry.getKey();
            if (entry.getValue().timber() != null || entry.getValue().distanceSquared() < 1
                    || rises.containsKey(edge) || entry.getValue().lowerSlab() || !reachable.contains(edge)) continue;
            if (Direction.Plane.HORIZONTAL.stream().allMatch(side -> roadColumns.contains(edge.relative(side).atY(0))))
                continue;
            edges.merge(ChunkPos.pack(edge.getX() >> 2, edge.getZ() >> 2), edge, (a, b) ->
                    HashCommon.murmurHash3(seed ^ a.asLong()) < HashCommon.murmurHash3(seed ^ b.asLong()) ? a : b);
        }
        List<Roadside> candidates = new ArrayList<>();
        for (BlockPos edge : edges.values()) {
            double gap = Double.POSITIVE_INFINITY;
            for (Building hall : layout.buildings()) gap = Math.min(gap, hall.pad().distance(edge.getX(), edge.getZ()));
            if (gap >= 16) candidates.add(new Roadside(edge, gap));
        }
        candidates.sort(Comparator.comparingDouble(Roadside::gap).reversed().thenComparing(Roadside::edge));
        ArrayList<Building> result = new ArrayList<>();
        RandomSource random = RandomSource.create(seed ^ 0x639f47c98d2a850bL);
        List<String> families = new ArrayList<>();
        for (Roadside candidate : candidates) {
            BlockPos edge = candidate.edge();
            if (result.stream().anyMatch(b -> b.pad().distance(edge.getX(), edge.getZ()) < 36)) continue;
            if (families.isEmpty()) {
                families.addAll(List.of("wayside_pavilion", "tea_shelter", "stone_shrine"));
                Util.shuffle(families, random);
            }
            Identifier id = MountainTemplates.random(random, families.getLast());
            Optional<StructureTemplate> template = templates.get(id);
            if (template.isEmpty()) {
                families.removeLast();
                continue;
            }
            Vec3i dimensions = template.get().getSize();
            if (origin.getY() + edge.getY() + dimensions.getY() - 2 > maxY) continue;
            Direction first = Direction.from2DDataValue(random.nextInt(4));
            for (int turn = 0; turn < 4; turn++) {
                Direction side = Direction.from2DDataValue((first.get2DDataValue() + turn) % 4);
                BlockPos site = edge.relative(side, 1 + dimensions.getZ() / 2);
                Building hall = building(templates, id, site, edge, false);
                if (hall == null || !hall.door().relative(hall.outward()).equals(edge)) continue;
                MountainShape.Terrace pad = hall.pad();
                if (layout.buildings().stream().anyMatch(b -> horizontalOverlap(pad.area(6), b.pad().area(0)))
                        || terrain.plazas().stream().anyMatch(plaza -> pad.distance(plaza.center().getX(), plaza.center().getZ()) < plaza.radius() + 6))
                    continue;
                boolean occupied = false;
                for (int x = pad.x0(); x <= pad.x1() && !occupied; x++)
                    for (int z = pad.z0(); z <= pad.z1() && !occupied; z++)
                        occupied = roadColumns.contains(new BlockPos(x, 0, z));
                if (occupied || !roadsideShelf(pad, origin, geography)) continue;
                families.removeLast();
                result.add(hall);
                break;
            }
            if (result.size() == (enormous ? 30 : 14)) break;
        }
        return result;
    }

    private static boolean roadsideShelf(MountainShape.Terrace pad, BlockPos origin, CultivationRealmPlan terrain) {
        for (int x : new int[]{pad.x0(), (pad.x0() + pad.x1()) / 2, pad.x1()})
            for (int z : new int[]{pad.z0(), (pad.z0() + pad.z1()) / 2, pad.z1()}) {
                CultivationRealmPlan.Column column = terrain.sample(origin.getX() + x, origin.getZ() + z);
                if (column.waterLevel() > 0 || Math.abs(origin.getY() + pad.deck() - 2 - column.floor()) > 6)
                    return false;
            }
        return true;
    }

    private static boolean connected(Layout layout, Map<BlockPos, Tile> tiles, Set<BlockPos> lamps) {
        if (!connectedWithout(layout, tiles, List.of(), lamps)) return false;
        if (layout.crossings().isEmpty()) return true;
        ArrayList<BlockPos> cuts = new ArrayList<>(layout.ascentCuts());
        layout.crossings().forEach(span -> cuts.add(new BlockPos(
                (span.from.getX() + span.to.getX()) / 2, 0, (span.from.getZ() + span.to.getZ()) / 2)));
        // Close one complete crossing or climb at a time. A low trail and its bridge can share the same columns.
        for (BlockPos cut : cuts)
            if (connectedWithout(layout, tiles, List.of(cut), lamps)) return true;
        return false;
    }

    private static boolean connectedWithout(Layout layout, Map<BlockPos, Tile> tiles,
                                            List<BlockPos> closures, Set<BlockPos> lamps) {
        return reachesAll(layout, reachableRoads(layout, tiles, closures, lamps));
    }

    private static boolean reachesAll(Layout layout, Set<BlockPos> reached) {
        for (Building building : layout.buildings()) {
            if (!reached.contains(building.door().relative(building.outward()))) return false;
        }
        return layout.shape().plazas().stream().allMatch(plaza -> plaza.paving() == MountainShape.Paving.HERB_FIELD
                || reached.contains(plaza.center()));
    }

    private static Set<BlockPos> reachableRoads(Layout layout, Map<BlockPos, Tile> tiles,
                                                List<BlockPos> closures, Set<BlockPos> lamps) {
        Building gate = layout.buildings().getFirst();
        BlockPos start = gate.door().relative(gate.outward());
        return walkRoads(start, tiles, closures, lamps);
    }

    private static Set<BlockPos> walkRoads(BlockPos start, Map<BlockPos, Tile> tiles,
                                           List<BlockPos> closures, Set<BlockPos> lamps) {
        Tile first = tiles.get(start);
        if (first == null || first.rail() || lamps.contains(start)) return Set.of();
        Set<BlockPos> reached = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        // Block an entire road cross-section, so parallel lanes cannot masquerade as a second route.
        Set<BlockPos> closed = new HashSet<>();
        for (BlockPos cut : closures)
            for (int dx = -5; dx <= 5; dx++)
                for (int dz = -5; dz <= 5; dz++) closed.add(cut.offset(dx, 0, dz));
        reached.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            BlockPos pos = queue.remove();
            int height = tiles.get(pos).height();
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos adjacent = pos.relative(side);
                if (closed.contains(adjacent.atY(0))) continue;
                for (int delta = -1; delta <= 1; delta++) {
                    BlockPos neighbor = adjacent.above(delta);
                    Tile tile = tiles.get(neighbor);
                    if (tile == null || tile.rail() || lamps.contains(neighbor)) continue;
                    if (Math.abs(tile.height() - height) <= 1
                            && reached.add(neighbor)) queue.add(neighbor);
                }
            }
        }
        return reached;
    }

    private static Plan partition(Structure.GenerationContext context, ChunkPos root, BlockPos origin, Layout layout, MountainShape terrain,
                                  Map<BlockPos, Tile> tiles, Map<BlockPos, Direction> rises, Set<BlockPos> lamps, List<Building> waysides,
                                  List<MountainPlanting> plants, CultivationRealmPlan geography, long seed) {
        // One anchor per 12-by-12 group keeps each terrain column within the vanilla eight-chunk reference range.
        Map<ChunkPos, BoundingBox> areas = new LinkedHashMap<>();
        List<BoundingBox> footprints = terrain.areas();
        List<BlockPos> shoulders = shoulderLights(terrain, tiles, lamps, geography, origin, seed);
        for (BlockPos p : shoulders) footprints.add(BoundingBox.fromCorners(p.atY(0), p.atY(0)));
        Map<ChunkPos, BoundingBox> pavingBounds = new LinkedHashMap<>();
        for (BlockPos pos : tiles.keySet()) {
            BlockPos column = pos.atY(0);
            ChunkPos chunk = ChunkPos.containing(origin.offset(column));
            pavingBounds.compute(chunk, (ignored, box) -> {
                if (box == null) return BoundingBox.fromCorners(column, column);
                return box.encapsulate(column);
            });
        }
        footprints.addAll(pavingBounds.values());
        Map<ChunkPos, List<MountainPlanting>> plantings = new HashMap<>();
        for (MountainPlanting plant : plants) {
            BlockPos column = plant.column();
            plantings.computeIfAbsent(owner(root, column), ignored -> new ArrayList<>()).add(plant);
            footprints.add(MountainShape.area(column.getX() - 3, column.getZ() - 3, column.getX() + 3, column.getZ() + 3));
        }
        for (BoundingBox area : footprints) {
            for (int sx = region(area.minX()); sx <= region(area.maxX()); sx++) {
                for (int sz = region(area.minZ()); sz <= region(area.maxZ()); sz++) {
                    int x = sx * SECTOR_WIDTH - SECTOR_OFFSET, z = sz * SECTOR_WIDTH - SECTOR_OFFSET;
                    ChunkPos anchor = new ChunkPos(root.x() + sx * SECTOR_CHUNKS, root.z() + sz * SECTOR_CHUNKS);
                    BoundingBox clipped = MountainShape.area(Math.max(x, area.minX()), Math.max(z, area.minZ()),
                            Math.min(x + SECTOR_WIDTH - 1, area.maxX()), Math.min(z + SECTOR_WIDTH - 1, area.maxZ()));
                    areas.merge(anchor, clipped, (a, b) -> BoundingBox.encapsulatingBoxes(List.of(a, b)).orElseThrow());
                }
            }
        }
        Map<ChunkPos, List<SectStairway.Tread>> paving = new LinkedHashMap<>();
        tiles.forEach((pos, tile) -> {
            // The terrain piece owns the court floor even when a route passes through it.
            if (terrain.courtFloor(pos)) return;
            BlockPos deck = origin.offset(pos.atY(tile.y()));
            Direction rise = rises.get(pos);
            SectStairway.Tread t = tile.timber();
            int connections = t == null ? -1 : t.railConnections();
            if (t != null && t.rail() && !t.bridge())
                connections |= SectRailings.connections(pos, adjacent -> nearby(tiles, adjacent, false), adjacent -> nearby(tiles, adjacent, true));
            int step = tile.lowerSlab() ? 2 : 0;
            boolean upper = t != null && t.rail() && (t.upperRail() || Direction.Plane.HORIZONTAL.stream()
                    .anyMatch(side -> hasHigherRail(pos, tiles, side)));
            SectStairway.Tread tread = t == null ? new SectStairway.Tread(deck, rise, -1, false, 0, false, false, false, false, false, null, step)
                    : new SectStairway.Tread(deck, rise, connections, false, t.dropSides(), t.bridge(),
                    t.pier() && !hasUnderpass(tiles, pos), false,
                    false, false, t.ledge(), step, false, upper);
            paving.computeIfAbsent(ChunkPos.containing(deck), ignored -> new ArrayList<>()).add(tread);
        });
        Map<ChunkPos, List<StructurePiece>> local = new HashMap<>();
        for (BlockPos p : shoulders)
            local.computeIfAbsent(owner(root, p), ignored -> new ArrayList<>()).add(SectRoadLamp.onShoulder(origin.offset(p)));
        Set<BlockPos> worldLamps = new HashSet<>();
        lamps.forEach(lamp -> worldLamps.add(origin.offset(lamp)));
        CountyRoadMaterials materials = CountyRoadMaterials.forPaving(context.registryAccess(), geography, root, List.of(), seed);
        paving.forEach((chunk, treads) -> {
            BlockPos relative = chunk.getMiddleBlockPosition(0).subtract(origin);
            MountainShape shape = layout.shape().in(MountainShape.area(relative.getX() - 16, relative.getZ() - 16,
                    relative.getX() + 16, relative.getZ() + 16));
            local.computeIfAbsent(owner(root, relative), ignored -> new ArrayList<>()).add(SectStairway.mountainRoadPiece(treads, worldLamps,
                    pos -> shape.shelteredRoad(pos.getX() - origin.getX(), pos.getZ() - origin.getZ())
                            || shape.gateRoad(pos.getX() - origin.getX(), pos.getZ() - origin.getZ()), materials));
        });
        List<Building> buildings = new ArrayList<>(layout.buildings());
        buildings.addAll(waysides);
        for (Building building : buildings) {
            MountainShape.Terrace pad = building.pad();
            ChunkPos owner = owner(root, new BlockPos((pad.x0() + pad.x1()) / 2, 0, (pad.z0() + pad.z1()) / 2));
            PeakIdentity peak = layout.peaks().get(building);
            local.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(new MountainHall(context.structureTemplateManager(), building.id(),
                    origin.offset(building.origin()), building.rotation(), peak == null ? null : peak.name(), peak == null ? null : peak.school()));
        }
        Map<ChunkPos, Sector> sectors = new LinkedHashMap<>();
        List<BoundingBox> reservations = new ArrayList<>();
        areas.forEach((anchor, area) -> {
            BlockPos middle = anchor.getMiddleBlockPosition(0).subtract(origin);
            MountainShape shape = terrain.in(area);
            BlockPos locator = origin.offset(anchor.equals(root) ? layout.buildings().getFirst().site() : nearestPoint(shape, middle, area));
            MountainLandform landform = new MountainLandform(origin, locator, root.pack(), area, shape, plantings.getOrDefault(anchor, List.of()));
            ArrayList<StructurePiece> pieces = new ArrayList<>();
            pieces.add(landform);
            pieces.addAll(local.getOrDefault(anchor, List.of()));
            sectors.put(anchor, new Sector(locator, List.copyOf(pieces)));
            reservations.add(landform.getBoundingBox());
        });
        return new Plan(sectors, reservations);
    }

    private static List<BlockPos> shoulderLights(MountainShape terrain, Map<BlockPos, Tile> tiles, Set<BlockPos> lamps,
                                                 CultivationRealmPlan geography, BlockPos origin, long seed) {
        HashSet<BlockPos> columns = new HashSet<>();
        tiles.keySet().forEach(p -> columns.add(p.atY(0)));
        HashMap<ChunkPos, BlockPos> candidates = new HashMap<>();
        for (Map.Entry<BlockPos, Tile> entry : tiles.entrySet()) {
            BlockPos road = entry.getKey();
            if (entry.getValue().timber() != null || terrain.courtFloor(road)) continue;
            if (Direction.Plane.HORIZONTAL.stream().allMatch(side -> columns.contains(road.relative(side).atY(0))))
                continue;
            ChunkPos cell = new ChunkPos(Math.floorDiv(road.getX(), 8), Math.floorDiv(road.getZ(), 8));
            candidates.merge(cell, road, (a, b) -> HashCommon.murmurHash3(seed ^ a.asLong()) < HashCommon.murmurHash3(seed ^ b.asLong()) ? a : b);
        }
        HashMap<ChunkPos, List<BlockPos>> lit = new HashMap<>();
        lamps.forEach(p -> lit.computeIfAbsent(ChunkPos.containing(p), ignored -> new ArrayList<>()).add(p));
        ArrayList<BlockPos> result = new ArrayList<>();
        for (BlockPos road : candidates.values().stream().sorted().toList()) {
            ChunkPos chunk = ChunkPos.containing(road);
            boolean nearby = false;
            for (int dx = -1; dx <= 1 && !nearby; dx++)
                for (int dz = -1; dz <= 1 && !nearby; dz++)
                    nearby = lit.getOrDefault(new ChunkPos(chunk.x() + dx, chunk.z() + dz), List.of()).stream()
                            .anyMatch(p -> p.distSqr(road) < 13 * 13);
            if (nearby) continue;
            MountainShape local = terrain.in(MountainShape.area(road.getX() - 2, road.getZ() - 2, road.getX() + 2, road.getZ() + 2));
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos column = road.relative(side).atY(0);
                if (columns.contains(column) || insidePad(local, column.getX(), column.getZ())) continue;
                CultivationRealmPlan.Column site = geography.sample(origin.getX() + column.getX(), origin.getZ() + column.getZ());
                if (site.waterLevel() != 0) continue;
                int ground = local.height(column.getX(), column.getZ(), (int) Math.round(site.floor()) - origin.getY());
                BlockPos foot = column.atY(ground);
                if (Math.abs(ground - road.getY()) > 1 || local.courtFloor(foot)) continue;
                result.add(foot);
                lit.computeIfAbsent(ChunkPos.containing(foot), ignored -> new ArrayList<>()).add(foot);
                break;
            }
        }
        return result;
    }

    private static boolean hasHigherRail(BlockPos pos, Map<BlockPos, Tile> tiles, Direction side) {
        Tile neighbor = tiles.get(pos.relative(side).above());
        return neighbor != null && neighbor.rail();
    }

    private static boolean nearby(Map<BlockPos, Tile> tiles, BlockPos pos, boolean rail) {
        for (int y = -1; y <= 1; y++) {
            Tile tile = tiles.get(pos.above(y));
            if (tile != null && (!rail || tile.rail())) return true;
        }
        return false;
    }

    private static boolean hasUnderpass(Map<BlockPos, Tile> tiles, BlockPos pos) {
        for (int depth = 5; depth <= 44; depth++)
            if (tiles.containsKey(pos.below(depth))) return true;
        return false;
    }

    private static BlockPos nearestPoint(MountainShape shape, BlockPos target, BoundingBox area) {
        return shape.spans().stream().map(span -> span.from)
                .filter(pos -> area.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))
                .min(Comparator.comparingDouble(pos -> pos.atY(0).distSqr(target.atY(0))))
                .orElseGet(() -> area.getCenter().atY(0));
    }

    private static int region(int block) {
        return Math.floorDiv(block + SECTOR_OFFSET, SECTOR_WIDTH);
    }

    private static ChunkPos owner(ChunkPos root, BlockPos relative) {
        return new ChunkPos(root.x() + region(relative.getX()) * SECTOR_CHUNKS, root.z() + region(relative.getZ()) * SECTOR_CHUNKS);
    }

    private static boolean insidePad(MountainShape shape, int x, int z) {
        for (MountainShape.Terrace pad : shape.terraces()) if (pad.contains(x, z)) return true;
        for (MountainShape.Plaza plaza : shape.plazas())
            if (plaza.paving() == MountainShape.Paving.HERB_FIELD
                    && plaza.paved(x - plaza.center().getX(), z - plaza.center().getZ())) return true;
        return false;
    }

    private static boolean horizontalOverlap(BoundingBox a, BoundingBox b) {
        return a.intersects(b.minX(), b.minZ(), b.maxX(), b.maxZ());
    }
}
