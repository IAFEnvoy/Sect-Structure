package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Name;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Pool;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNaming;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.road.SectRailings;
import com.iafenvoy.mxt.sect.world.road.SectRoadLamp;
import com.iafenvoy.mxt.sect.world.road.CountyCliffWalks;
import com.iafenvoy.mxt.sect.world.road.CountyRoadMaterials;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadFallbacks;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainShape.RoadWidth;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Mth;
import net.minecraft.util.StringRepresentable;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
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
    public static final Codec<List<Peak>> PEAKS = Peak.CODEC.listOf().validate(peaks ->
            !peaks.isEmpty() && new HashSet<>(peaks).size() == peaks.size()
                    ? DataResult.success(peaks) : DataResult.error(() -> "mountain_peaks requires a nonempty pool of distinct schools"));

    private MountainSect() {
    }

    public enum Peak implements StringRepresentable {
        ALCHEMY("alchemy", "alchemy", "herb_garden"), SWORD("sword", "sword", "training_yard"),
        SCRIPTURE("scripture", "scripture", "pavilion"), MEDITATION("meditation", "pavilion", "pavilion"),
        HERBALISM("herbalism", "herb_garden", "alchemy");

        public static final Codec<Peak> CODEC = StringRepresentable.fromEnum(Peak::values);
        private final String name;
        private final String template;
        private final String auxiliary;

        Peak(String name, String template, String auxiliary) {
            this.name = name;
            this.template = template;
            this.auxiliary = auxiliary;
        }

        @Override
        public String getSerializedName() {
            return this.name;
        }
    }

    private record Building(Identifier id, Rotation rotation, BlockPos origin, BlockPos site, BlockPos door, Direction outward,
                            MountainShape.Terrace pad) {
        BlockPos landing() {
            return door.relative(outward, LANDING);
        }
    }

    private record PeakIdentity(Name name, Peak school) {}

    private record Layout(List<Building> buildings, MountainShape shape, BlockPos gateOutside,
                          List<MountainShape.Span> crossings, List<BlockPos> ascentCuts, Map<Building, PeakIdentity> peaks) {
        double hallSetback() {
            var hall = buildings.get(1).site();
            return shape.plazas().stream().filter(plaza -> plaza.formalPeak() && plaza.paving() == MountainShape.Paving.SQUARE)
                    .mapToDouble(plaza -> Math.sqrt(horizontalDistanceSquared(plaza.center(), hall))).findFirst().orElse(0);
        }
    }

    private record Frame(double angle, int hand, double scale) {
        BlockPos at(double across, int y, double uphill) {
            double cos = Math.cos(angle), sin = Math.sin(angle);
            return new BlockPos((int) Math.round(scale * (cos * uphill - sin * across * hand)), y,
                    (int) Math.round(scale * (sin * uphill + cos * across * hand)));
        }

        double bearing(BlockPos hub, BlockPos point) {
            double dx = point.getX() - hub.getX(), dz = point.getZ() - hub.getZ();
            return Math.atan2(hand * (dz * Math.cos(angle) - dx * Math.sin(angle)), dx * Math.cos(angle) + dz * Math.sin(angle));
        }
    }

    private record Candidate(Layout layout, double cost) {
    }

    private record Tile(double distanceSquared, int y, SectStairway.@Nullable Tread timber, boolean lowerSlab) {
        Tile(double distanceSquared, int y, SectStairway.@Nullable Tread timber) {
            this(distanceSquared, y, timber, false);
        }

        int height() {
            return 2 * y - (lowerSlab ? 1 : 0);
        }

        Tile atHeight(int height) {
            return new Tile(distanceSquared, Math.floorDiv(height + 1, 2), timber, (height & 1) != 0);
        }

        boolean rail() {
            return timber != null && timber.rail();
        }
    }

    private record Bridge(MountainShape.Span span, List<SectStairway.Tread> treads) {}

    private record RoadNetwork(MountainShape terrain, Map<BlockPos, Tile> tiles, Map<BlockPos, Direction> rises,
                               Set<BlockPos> lamps, Set<BlockPos> reached) {
        int gaps(Layout layout) {
            int gaps = 0;
            for (Building hall : layout.buildings())
                if (!reached.contains(hall.door().relative(hall.outward()))) gaps++;
            for (BlockPos goal : roadGoals(layout))
                if (!reached.contains(goal)) gaps += 5;
            return gaps;
        }
    }

    private record Partial(Layout layout, List<Bridge> bridges, RoadNetwork roads, Plan plan, int gaps, boolean loop) {
        boolean improves(Layout candidate, int otherGaps, boolean otherLoop, boolean fewerPeaks) {
            if (fewerPeaks && candidate.peaks().size() != layout.peaks().size())
                return candidate.peaks().size() > layout.peaks().size();
            return otherGaps < gaps || otherGaps == gaps && (otherLoop && !loop
                    || otherLoop == loop && candidate.hallSetback() < layout.hallSetback());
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

    /** Historical geometry fixture for MountainLandform/SectStairway save compatibility. */
    public static Optional<Plan> legacyPlan(Structure.GenerationContext context, ChunkPos root, boolean enormous, double scale, int reach,
                                      int hallsPerPeak, List<Peak> peaks, int maxPeaks, double campusScale, Predicate<BlockPos> validGate, Predicate<List<BoundingBox>> clear) {
        var sampler = context.randomState().sampler();
        if (!(sampler.continentalness() instanceof CultivationRealmTerrain)) return Optional.empty();
        BlockPos origin = root.getMiddleBlockPosition(0);
        var geography = CultivationRealmTerrain.plan(sampler);
        var column = geography.sample(origin.getX(), origin.getZ());
        if (column.continent() == null || !CultivationSiting.mountainCampusTerrain(column)) return Optional.empty();
        long seed = HashCommon.murmurHash3(context.seed() ^ root.pack() ^ 0x2ed9648e5c0869dbL);
        RandomSource random = RandomSource.create(seed);
        List<Peak> schools = drawSchools(maxPeaks, peaks, RandomSource.create(seed ^ 0x2c98e372bb318f51L));
        double phase = random.nextDouble() * 2 * Math.PI;
        double windAngle = RandomSource.create(seed ^ 0xaa52ea912874b7d3L).nextDouble() * Math.TAU;
        BlockPos wind = new BlockPos((int) Math.round(24 * Math.cos(windAngle)), 0, (int) Math.round(24 * Math.sin(windAngle)));
        var ground = SectTerrain.ground(context);
        // The same geographic columns drive the realm's relief. Detailed noise sampling is needed only at bridge banks.
        var heights = new Long2IntOpenHashMap();
        heights.defaultReturnValue(Integer.MIN_VALUE);
        SectTerrain.Ground surface = (x, z) -> {
            long key = ChunkPos.pack(x, z);
            int cached = heights.get(key);
            if (cached != Integer.MIN_VALUE) return cached;
            int y = (int) Math.round(geography.sample(x, z).floor());
            heights.put(key, y);
            return y;
        };
        int datum = ground.at(origin.getX(), origin.getZ());
        if (ground.waterDepth(origin.getX(), origin.getZ()) > 0)
            return Optional.empty();
        origin = origin.atY(datum);
        if (!validGate.test(origin)) return Optional.empty();
        BlockPos anchor = origin;
        int gateX = origin.getX(), gateZ = origin.getZ();
        SectTerrain.Ground natural = (x, z) -> surface.at(gateX + x, gateZ + z) - datum;
        var survey = new MountainSurvey(natural);
        Predicate<BlockPos> dryLand = p -> {
            var site = geography.sample(gateX + p.getX(), gateZ + p.getZ());
            return column.continent().equals(site.continent()) && !site.island() && site.waterLevel() == 0;
        };
        Predicate<BlockPos> highland = p -> {
            var site = geography.sample(gateX + p.getX(), gateZ + p.getZ());
            return column.continent().equals(site.continent()) && CultivationSiting.mountainCampusTerrain(site);
        };
        Predicate<BlockPos> freshwater = p -> {
            var site = geography.sample(gateX + p.getX(), gateZ + p.getZ());
            return !site.ocean() && site.waterLevel() > 0;
        };
        Predicate<BlockPos> gateSite = p -> highland.test(p) && validGate.test(anchor.offset(p))
                && ground.waterDepth(gateX + p.getX(), gateZ + p.getZ()) == 0;
        var vocabulary = context.registryAccess().lookupOrThrow(Pool.REGISTRY);
        var nameRandom = RandomSource.create(seed ^ 0x55770fe44314090bL);
        var names = new ArrayList<Name>();
        for (Peak school : schools) {
            Pool pool = AtlasNaming.readPool(vocabulary, "peaks/" + school.name);
            Name name = pool.drawPeak(nameRandom.nextLong());
            for (int retry = 0; retry < 8 && names.contains(name); retry++) name = pool.drawPeak(nameRandom.nextLong());
            if (names.contains(name))
                name = new Name(name.prefix(), name.root(), name.suffix(), Integer.toString(names.size() + 1));
            names.add(name);
        }

        // Interleave bearings to search the full compass evenly. The final pass may use one fewer peak.
        double spacing = Math.TAU / 6;
        int minimumPeaks = Math.max(1, maxPeaks - 1);
        double[] offsets = {0, .5, .25, .75};
        var searches = FrontageSearch.values();
        Partial partial = null;
        for (int pass = 0; pass < (searches.length + 1) * offsets.length; pass++) {
            int round = pass / offsets.length;
            boolean fewerPeaks = round == searches.length;
            if (fewerPeaks && partial != null && partial.layout().peaks().size() >= minimumPeaks) break;
            double phaseOffset = offsets[pass % offsets.length];
            FrontageSearch search = searches[Math.min(round, searches.length - 1)];
            boolean recovery = search != FrontageSearch.NEAR;
            boolean broaden = recovery || pass > 0;
            int peakCount = recovery || pass == 3 ? minimumPeaks : schools.size();
            List<Candidate> candidates = new ArrayList<>();
            for (int rotation = 0; rotation < 6; rotation++) {
                double angle = phase + (phaseOffset + rotation) * spacing;
                Layout layout = design(context.structureTemplateManager(), random, enormous, scale, hallsPerPeak, campusScale, schools.subList(0, peakCount),
                        angle, natural, names.subList(0, peakCount), wind, broaden, search, fewerPeaks, dryLand, freshwater, highland, gateSite, survey);
                if (layout == null) continue;
                double cost = earthwork(geography, origin, layout, context.heightAccessor().getMaxY());
                if (Double.isFinite(cost)) candidates.add(new Candidate(layout, cost + .04 * layout.hallSetback()));
            }
            candidates.sort(Comparator.comparingDouble(Candidate::cost));
            for (Candidate candidate : candidates) {
                Layout design = candidate.layout();
                var bridges = new ArrayList<Bridge>();
                var bridgeBarriers = new ArrayList<MountainShape.Span>();
                var roads = fitCrossings(design, ground, surface, origin, bridges, bridgeBarriers);
                Layout base = new Layout(design.buildings(), roads, design.gateOutside(), design.crossings(), design.ascentCuts(), design.peaks());
                var interests = lowInterests(base, bridgeBarriers, natural, geography, origin, enormous, seed, survey);
                for (int count : new int[]{interests.size(), Math.max(0, interests.size() - 1), 0}) {
                    Layout layout = count == 0 ? base : withInterests(base, interests.subList(0, count));
                    RoadNetwork network = fitRoads(layout, bridges, surface, origin, seed);
                    int gaps = network.gaps(layout);
                    boolean complete = gaps == 0 && connected(layout, network.tiles(), network.lamps());
                    if ((!fewerPeaks && complete) || partial == null || partial.improves(layout, gaps, complete, fewerPeaks)) {
                        Layout routed = routeCampus(layout, surface, origin, dryLand);
                        RoadNetwork fitted = routed == layout ? network : fitRoads(routed, bridges, surface, origin, seed);
                        int fittedGaps = fitted.gaps(routed);
                        boolean fittedComplete = fittedGaps == 0 && connected(routed, fitted.tiles(), fitted.lamps());
                        if (fittedGaps > gaps || complete && !fittedComplete) {
                            routed = layout;
                            fitted = network;
                            fittedGaps = gaps;
                            fittedComplete = complete;
                        }
                        Plan plan = finish(context, root, routed, fitted, geography, origin, enormous, seed);
                        if (plan.within(origin, reach) && clear.test(plan.reservations())) {
                            if (!fewerPeaks && fittedComplete) return Optional.of(plan);
                            if (partial == null || partial.improves(routed, fittedGaps, fittedComplete, fewerPeaks))
                                partial = new Partial(routed, bridges, fitted, plan, fittedGaps, fittedComplete);
                        }
                    }
                    if (count == 0) break;
                }
            }
        }
        if (partial == null) return Optional.empty();
        return Optional.of(reconnect(context, root, partial, surface, geography, origin, enormous, seed, reach, dryLand, clear));
    }

    private static Layout routeCampus(Layout layout, SectTerrain.Ground surface, BlockPos origin, Predicate<BlockPos> dry) {
        var shape = layout.shape();
        var hills = new MountainShape(shape.terraces(), List.of(), shape.plazas());
        var localHills = new HashMap<ChunkPos, MountainShape>();
        SectTerrain.Ground ground = (x, z) -> {
            var chunk = new ChunkPos(x >> 4, z >> 4);
            var local = localHills.computeIfAbsent(chunk, c -> hills.in(MountainShape.area(
                    c.getMinBlockX(), c.getMinBlockZ(), c.getMaxBlockX(), c.getMaxBlockZ())));
            return local.height(x, z, surface.at(origin.getX() + x, origin.getZ() + z) - origin.getY()) + 1;
        };
        var degree = new HashMap<BlockPos, Integer>();
        for (var span : shape.spans()) {
            degree.merge(span.from, 1, Integer::sum);
            degree.merge(span.to, 1, Integer::sum);
        }
        var pins = new HashSet<BlockPos>();
        shape.plazas().forEach(plaza -> pins.add(plaza.center()));
        var routed = new ArrayList<MountainShape.Span>();
        boolean changed = false;
        for (int first = 0; first < shape.spans().size();) {
            int end = first + 1;
            var start = shape.spans().get(first);
            var last = start;
            while (end < shape.spans().size()) {
                var next = shape.spans().get(end);
                if (start.width != next.width || !last.to.equals(next.from) || degree.get(last.to) != 2 || pins.contains(last.to)) break;
                last = next;
                end++;
            }
            var previous = shape.spans().subList(first, end);
            double distance = Math.sqrt(horizontalDistanceSquared(start.from, last.to));
            if (start.width == RoadWidth.GATE || start.footpath() || distance < 20 || distance > 200) {
                routed.addAll(previous);
            } else {
                var a = start.from;
                var b = last.to;
                var replacement = MountainTrail.find(a, b, ground, point -> {
                    if (Math.min(horizontalDistanceSquared(point, a), horizontalDistanceSquared(point, b)) < 36) return dry.test(point);
                    return !insidePad(hills, point.getX(), point.getZ()) && dry.test(point)
                            && layout.crossings().stream().noneMatch(gap -> {
                        double t = gap.fraction(point.getX(), point.getZ());
                        return t > .12 && t < .88 && gap.distanceSquared(point.getX(), point.getZ(), t) <= 16
                                && Math.abs(gap.deck(t) - point.getY()) < BRIDGE_CLEARANCE;
                    });
                });
                if (replacement.isEmpty()) routed.addAll(previous);
                else {
                    RoadWidth width = start.width == RoadWidth.SWITCHBACK
                            || Math.abs(a.getY() - b.getY()) > .32 * distance ? RoadWidth.SWITCHBACK : start.width;
                    for (int i = 1; i < replacement.size(); i++)
                        routed.add(new MountainShape.Span(replacement.get(i - 1), replacement.get(i), width));
                    changed = true;
                }
            }
            first = end;
        }
        return changed ? new Layout(layout.buildings(), new MountainShape(shape.terraces(), routed, shape.plazas()),
                layout.gateOutside(), layout.crossings(), layout.ascentCuts(), layout.peaks()) : layout;
    }

    private static RoadNetwork fitRoads(Layout layout, List<Bridge> bridges, SectTerrain.Ground surface, BlockPos origin, long seed) {
        Map<MountainShape.Span, Direction> cliffWalls = new LinkedHashMap<>();
        MountainShape terrain = followTerrain(layout.shape(), layout.crossings(), surface, origin, cliffWalls);
        var groundTiles = roadTiles(terrain);
        placeCliffWalks(groundTiles, cliffWalls, terrain);
        var hillside = new MountainShape(terrain.terraces(), List.of(), terrain.plazas());
        var gateShape = new MountainShape(List.of(), terrain.spans().stream().filter(span -> span.width == RoadWidth.GATE).toList(), List.of());
        var heights = new HashMap<ChunkPos, MountainShape>();
        SectTerrain.Ground natural = (x, z) -> {
            var column = new ChunkPos(x >> 4, z >> 4);
            var local = heights.computeIfAbsent(column, c -> hillside.in(MountainShape.area(c.getMinBlockX() - 4,
                    c.getMinBlockZ() - 4, c.getMaxBlockX() + 4, c.getMaxBlockZ() + 4)));
            return local.height(x, z, surface.at(origin.getX() + x, origin.getZ() + z) - origin.getY());
        };
        fitJunctions(groundTiles, layout, bridges, gateShape, natural);
        terrain = new MountainShape(terrain.terraces(), terrain.spans().stream()
                            .filter(span -> !cliffWalls.containsKey(span)).toList(), terrain.plazas());
        var tiles = layeredRoads(groundTiles, bridges);
        addGroundRailings(layout, tiles, natural);
        var rises = stairDirections(tiles);
        var lamps = roadLights(layout, tiles, rises, seed);
        var reached = reachableRoads(layout, tiles, List.of(), lamps);
        if (!reachesAll(layout, reached)) {
            var without = reachableRoads(layout, tiles, List.of(), Set.of());
            var entrances = new LinkedHashSet<>(roadGoals(layout));
            layout.buildings().forEach(hall -> entrances.add(hall.door().relative(hall.outward())));
            for (BlockPos entrance : entrances) {
                if (reached.contains(entrance) || !without.contains(entrance)) continue;
                var bypass = walkRoads(entrance, tiles, List.of(), lamps);
                if (bypass.isEmpty()) continue;
                var attached = reached;
                var blocking = lamps.stream().filter(lamp -> touchesRoad(tiles, lamp, bypass) && touchesRoad(tiles, lamp, attached))
                        .min(BlockPos::compareTo).orElse(null);
                if (blocking == null) continue;
                lamps.remove(blocking);
                reached = reachableRoads(layout, tiles, List.of(), lamps);
            }
            if (!reachesAll(layout, reached)) {
                var bridgeLamps = new HashSet<>(lamps);
                bridgeLamps.removeIf(p -> tiles.get(p).timber() == null);
                var litRoute = reachableRoads(layout, tiles, List.of(), bridgeLamps);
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
                var adjacent = lamp.relative(side).above(dy);
                if (road.contains(adjacent) && Math.abs(tiles.get(adjacent).height() - height) <= 1) return true;
            }
        return false;
    }

    private static Plan finish(Structure.GenerationContext context, ChunkPos root, Layout layout, RoadNetwork roads,
                               CultivationRealmPlan geography, BlockPos origin, boolean enormous, long seed) {
        var terrain = roads.terrain();
        var tiles = roads.tiles();
        var rises = roads.rises();
        var lamps = roads.lamps();
        var waysides = waysides(context.structureTemplateManager(), layout, terrain, tiles, rises, lamps,
                geography, origin, enormous, seed, context.heightAccessor().getMaxY());
        if (!waysides.isEmpty()) {
            var pads = new ArrayList<>(terrain.terraces());
            waysides.forEach(building -> pads.add(building.pad()));
            terrain = new MountainShape(pads, terrain.spans(), terrain.plazas());
        }
        var plants = MountainPlanting.plan(terrain, tiles.keySet(), origin, seed, p -> {
            var zone = geography.sample(origin.getX() + p.getX(), origin.getZ() + p.getZ()).zone();
            return zone == CultivationRealmPlan.Zone.FROSTSTONE_PEAKS || zone == CultivationRealmPlan.Zone.FROSTPINE_VALLEY;
        }, enormous ? 95 : 55);
        return partition(context, root, origin, layout, terrain, tiles, rises, lamps, waysides, plants, geography, seed);
    }

    private static List<BlockPos> roadGoals(Layout layout) {
        var goals = new ArrayList<BlockPos>();
        for (int i = 0; i < layout.buildings().size(); i++) {
            var hall = layout.buildings().get(i);
            if (i < 6 || layout.peaks().containsKey(hall)) goals.add(hall.door().relative(hall.outward()));
        }
        layout.shape().plazas().stream().filter(plaza -> plaza.paving() != MountainShape.Paving.HERB_FIELD)
                .forEach(plaza -> goals.add(plaza.center()));
        return goals;
    }

    private static Plan reconnect(Structure.GenerationContext context, ChunkPos root, Partial partial,
                                  SectTerrain.Ground surface, CultivationRealmPlan geography,
                                  BlockPos origin, boolean enormous, long seed, int reach, Predicate<BlockPos> dryLand,
                                  Predicate<List<BoundingBox>> clear) {
        for (int round = 0; round < 6 && partial.gaps() > 0; round++) {
            Layout layout = partial.layout();
            RoadNetwork roads = partial.roads();
            var hillside = new MountainShape(layout.shape().terraces(), List.of(), layout.shape().plazas());
            SectTerrain.Ground local = (x, z) -> hillside.height(x, z, surface.at(origin.getX() + x, origin.getZ() + z) - origin.getY()) + 1;
            var stitched = stitchSeams(layout, roads, local);
            if (stitched != roads) {
                var plan = finish(context, root, layout, stitched, geography, origin, enormous, seed);
                if (plan.within(origin, reach) && clear.test(plan.reservations())) {
                    int gaps = stitched.gaps(layout);
                    partial = new Partial(layout, partial.bridges(), stitched, plan, gaps,
                            gaps == 0 && connected(layout, stitched.tiles(), stitched.lamps()));
                    continue;
                }
            }
            var columns = new HashSet<Long>();
            roads.tiles().keySet().forEach(p -> columns.add(ChunkPos.pack(p.getX(), p.getZ())));
            var goals = new LinkedHashSet<>(roadGoals(layout));
            layout.buildings().forEach(hall -> goals.add(hall.door().relative(hall.outward())));
            Partial improved = null;
            for (BlockPos goal : goals.stream().filter(p -> !roads.reached().contains(p)).limit(5).toList()) {
                var route = switchbackAccess(goal, roads, local, columns, reach, dryLand);
                if (route.isEmpty()) continue;
                var spans = new ArrayList<>(layout.shape().spans());
                spans.addAll(route);
                var revised = new Layout(layout.buildings(), new MountainShape(layout.shape().terraces(), spans, layout.shape().plazas()),
                        layout.gateOutside(), layout.crossings(), layout.ascentCuts(), layout.peaks());
                if (!Double.isFinite(earthwork(geography, origin, revised, context.heightAccessor().getMaxY()))) continue;
                var fitted = fitRoads(revised, partial.bridges(), surface, origin, seed);
                int gaps = fitted.gaps(revised);
                if (!fitted.reached().contains(goal) || gaps >= partial.gaps()
                        || roadGoals(layout).stream().anyMatch(p -> roads.reached().contains(p) && !fitted.reached().contains(p))) continue;
                var plan = finish(context, root, revised, fitted, geography, origin, enormous, seed);
                if (plan.within(origin, reach) && clear.test(plan.reservations())) {
                    improved = new Partial(revised, partial.bridges(), fitted, plan, gaps,
                            gaps == 0 && connected(revised, fitted.tiles(), fitted.lamps()));
                    break;
                }
            }
            if (improved == null) break;
            partial = improved;
        }
        return partial.plan();
    }

    private record Seam(BlockPos near, BlockPos far, int steps) {}

    private static RoadNetwork stitchSeams(Layout layout, RoadNetwork roads, SectTerrain.Ground ground) {
        var seams = new ArrayList<Seam>();
        var tiles = roads.tiles();
        var pins = new HashSet<>(roadGoals(layout));
        layout.buildings().forEach(hall -> pins.add(hall.door().relative(hall.outward())));
        for (BlockPos near : roads.reached()) {
            if (tiles.get(near).timber() != null || pins.contains(near) || roads.lamps().contains(near)) continue;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                for (int dy = -3; dy <= 3; dy++) {
                    BlockPos far = near.relative(side).above(dy);
                    Tile tile = tiles.get(far);
                    if (tile == null || tile.timber() != null || roads.lamps().contains(far) || roads.reached().contains(far) || pins.contains(far))
                        continue;
                    int steps = Math.abs(tile.height() - tiles.get(near).height());
                    if (steps >= 2 && steps <= 6) seams.add(new Seam(near, far, steps));
                }
            }
        }
        seams.sort(Comparator.comparingInt(Seam::steps)
                .thenComparing(Seam::near).thenComparing(Seam::far));
        var tried = new HashSet<BlockPos>();
        for (var seam : seams.stream().limit(36).toList()) {
            if (!tried.add(seam.far())) continue;
            var detached = walkRoads(seam.far(), tiles, List.of(), roads.lamps());
            if (detached.size() < 26 && pins.stream().noneMatch(detached::contains)) continue;
            boolean ascending = tiles.get(seam.near()).height() < tiles.get(seam.far()).height();
            var low = ascending ? seam.near() : seam.far();
            var high = ascending ? seam.far() : seam.near();
            int lower = tiles.get(low).height(), upper = tiles.get(high).height();
            for (int midpoint = lower; midpoint < upper; midpoint++) {
                var changes = new HashMap<BlockPos, Integer>();
                if (!blendSeam(roads, low, midpoint, true, pins, ground, changes)
                        || !blendSeam(roads, high, midpoint + 1, false, pins, ground, changes)) continue;
                var revised = new LinkedHashMap<>(tiles);
                changes.keySet().forEach(revised::remove);
                changes.forEach((p, height) -> {
                    var tile = tiles.get(p).atHeight(height);
                    revised.put(p.atY(tile.y()), tile);
                });
                var reached = reachableRoads(layout, revised, List.of(), roads.lamps());
                if (!reached.contains(seam.far().atY(tiles.get(seam.far()).atHeight(
                        changes.getOrDefault(seam.far(), tiles.get(seam.far()).height())).y()))
                        || pins.stream().anyMatch(p -> roads.reached().contains(p) && !reached.contains(p))) continue;
                var result = new RoadNetwork(roads.terrain(), revised, stairDirections(revised), roads.lamps(), reached);
                if (result.gaps(layout) < roads.gaps(layout)
                        || result.gaps(layout) == roads.gaps(layout) && reached.size() > roads.reached().size() + 25)
                    return result;
            }
        }
        return roads;
    }

    private static boolean blendSeam(RoadNetwork roads, BlockPos start, int target, boolean raise, Set<BlockPos> pins,
                                     SectTerrain.Ground ground, Map<BlockPos, Integer> changes) {
        var queue = new ArrayDeque<BlockPos>();
        var tiles = roads.tiles();
        if (tiles.get(start).height() == target) return true;
        changes.put(start, target);
        queue.add(start);
        while (!queue.isEmpty()) {
            var point = queue.removeFirst();
            Integer targetHeight = changes.get(point);
            if (targetHeight == null) continue;
            int height = targetHeight, original = tiles.get(point).height();
            int natural = ground.at(point.getX(), point.getZ()) - 1;
            if (horizontalDistanceSquared(start, point) > 12 * 12 || pins.contains(point) || roads.lamps().contains(point)
                    || tiles.get(point).timber() != null || height >= 2 * (natural + MAX_ROAD_FILL) + 1
                    || height < 2 * (natural - 4)) {
                if (point.equals(start)) return false;
                changes.remove(point);
                continue;
            }
            for (int dy = -5; dy <= 5; dy++) {
                if (dy != 0 && tiles.containsKey(point.above(dy))) return false;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                for (int dy = -1; dy <= 1; dy++) {
                    var adjacent = point.relative(side).above(dy);
                    var tile = tiles.get(adjacent);
                    if (tile == null || tile.rail() || Math.abs(original - tile.height()) > 1) continue;
                    int current = changes.getOrDefault(adjacent, tile.height());
                    int next = height + (raise ? -1 : 1);
                    if (raise ? next > current : next < current) {
                        changes.put(adjacent, next);
                        queue.addLast(adjacent);
                    }
                }
            }
        }
        return true;
    }

    private static List<MountainShape.Span> switchbackAccess(BlockPos goal, RoadNetwork roads, SectTerrain.Ground local,
                                                            Set<Long> columns, int reach, Predicate<BlockPos> dryLand) {
        // Tie into the existing approach of the isolated building where there is room to turn.
        var ends = new ArrayList<BlockPos>();
        var isolated = walkRoads(goal, roads.tiles(), List.of(), roads.lamps());
        var nearbyEnds = isolated.stream().filter(p -> horizontalDistanceSquared(p, goal) <= 36 * 36 && roads.tiles().get(p).timber() == null)
                .sorted(Comparator.<BlockPos>comparingDouble(p -> horizontalDistanceSquared(p, goal)).reversed().thenComparingLong(BlockPos::asLong))
                .toList();
        for (BlockPos end : nearbyEnds) {
            if (horizontalDistanceSquared(end, goal) < 9 * 9 || ends.stream().anyMatch(p -> horizontalDistanceSquared(p, end) < 14 * 14)) continue;
            ends.add(end);
            if (ends.size() == 3) break;
        }
        ends.add(goal);
        for (BlockPos end : ends) {
            var starts = roads.reached().stream().filter(p -> {
                double distance = horizontalDistanceSquared(p, end);
                return distance >= 14 * 14 && distance <= 120 * 120 && roads.tiles().get(p).timber() == null;
            }).sorted(Comparator.<BlockPos>comparingDouble(p -> horizontalDistanceSquared(p, end) + 9 * Mth.square(p.getY() - end.getY()))
                    .thenComparingLong(BlockPos::asLong)).toList();
            var tried = new ArrayList<BlockPos>(4);
            for (BlockPos start : starts) {
                if (tried.stream().anyMatch(p -> horizontalDistanceSquared(p, start) < 10 * 10)) continue;
                tried.add(start);
                var route = new ArrayList<MountainShape.Span>();
                addSwitchbacks(route, start, end, 0, local, false,
                        spans -> passableSwitchback(spans, roads, local, columns, reach, dryLand));
                if (!route.isEmpty()) return route;
                if (tried.size() >= 4) break;
            }
        }
        return List.of();
    }

    private static boolean passableSwitchback(List<MountainShape.Span> spans, RoadNetwork roads, SectTerrain.Ground local, Set<Long> columns,
                                               int reach, Predicate<BlockPos> dryLand) {
        BlockPos start = spans.getFirst().from, end = spans.getLast().to;
        for (var span : spans) {
            var area = span.area(2);
            double length = Math.hypot(span.dx, span.dz);
            if (Math.abs(span.to.getY() - span.from.getY()) > TRAIL_GRADE * length + 1) return false;
            for (int x = area.minX(); x <= area.maxX(); x++) {
                for (int z = area.minZ(); z <= area.maxZ(); z++) {
                    double t = span.fraction(x, z);
                    double distance = span.distanceSquared(x, z, t);
                    if (distance > Mth.square(span.width.radius)) continue;
                    if (Math.abs(x) + 5 > reach || Math.abs(z) + 5 > reach) return false;
                    int deck = (int) Math.round(span.deck(t));
                    var pos = new BlockPos(x, deck, z);
                    if (distance <= 1 && !dryLand.test(pos)) return false;
                    if (distance <= 1 && insidePad(roads.terrain(), x, z)
                            && Math.min(horizontalDistanceSquared(start, pos), horizontalDistanceSquared(end, pos)) > 4) return false;
                    if (columns.contains(ChunkPos.pack(x, z)) && !nearby(roads.tiles(), pos, false)
                            && Math.min(horizontalDistanceSquared(start, pos), horizontalDistanceSquared(end, pos)) > 9) {
                        int shelf = local.at(x, z);
                        // The final grader follows the hillside, so accept a crossing only if it can meet the existing road on that shelf.
                        if (Math.abs(shelf - deck) > 4 || !nearby(roads.tiles(), pos.atY(shelf), false)) return false;
                    }
                }
            }
        }
        return true;
    }

    private record Interest(MountainShape.Plaza court, List<MountainShape.Span> access, int region, double cost) {}

    private static List<Interest> lowInterests(Layout layout, List<MountainShape.Span> bridges,
                                                SectTerrain.Ground natural, CultivationRealmPlan geography,
                                                BlockPos origin, boolean enormous, long seed, MountainSurvey survey) {
        int[] heights = layout.shape().plazas().stream().filter(MountainShape.Plaza::formalPeak)
                .mapToInt(p -> p.center().getY()).sorted().toArray();
        int ceiling = heights[heights.length / 2] - 4;
        List<MountainShape.Span> main = layout.shape().spans().stream().filter(span -> !span.footpath()).toList();
        var borders = new ArrayList<>(main);
        borders.addAll(bridges);
        var regions = new MountainRoadRegions(borders);
        var options = new ArrayList<Interest>();
        for (var station : main) {
            BlockPos from = station.to;
            if (from.getY() > ceiling + 4 || horizontalDistanceSquared(from, layout.buildings().getFirst().site()) < 28 * 28) continue;
            double heading = Math.atan2(station.dz, station.dx);
            for (int side : new int[]{-1, 1}) {
                for (int reach : new int[]{19, 27, 36, 44}) {
                    double bearing = heading + side * (reach == 27 || reach == 44 ? 1.2 : Math.PI / 2);
                    var center = onGround(from.offset((int) Math.round(reach * Math.cos(bearing)), 0,
                            (int) Math.round(reach * Math.sin(bearing))), natural);
                    int region = regions.at(center);
                    if (region <= 0 || center.getY() > ceiling || Math.abs(center.getY() - from.getY()) > 7) continue;
                    var court = new MountainShape.Plaza(center, 7, 3, MountainShape.Paving.COURT);
                    if (!fitsInterest(layout, court) || !dryShelf(court, origin, geography, natural)) continue;
                    var lane = new ArrayList<MountainShape.Span>();
                    addHillsideTrail(lane, from, center, 0, natural, true);
                    if (!regions.reaches(lane, region) || lane.stream().anyMatch(span -> layout.buildings().stream()
                            .anyMatch(hall -> horizontalOverlap(span.area(2), hall.pad().area(1))))) continue;
                    double crest = minorProminence(center, natural);
                    double jitter = (HashCommon.murmurHash3(seed ^ center.asLong()) & 255) / 256.0;
                    double cost = .17 * reach + Math.abs(from.getY() - center.getY()) - 1.25 * crest
                            - survey.at(center).buildingScore() + jitter;
                    options.add(new Interest(court, lane, region, cost));
                }
            }
        }
        options.sort(Comparator.comparingDouble(Interest::cost));
        var selected = new ArrayList<Interest>();
        int limit = enormous ? 5 : 3;
        for (int allowed = 1; allowed <= 2 && selected.size() < limit; allowed++) {
            for (var option : options) {
                if (option.region() == 1) continue;
                if (selected.stream().filter(other -> other.region() == option.region()).count() >= allowed) continue;
                var center = option.court().center();
                if (selected.stream().anyMatch(other -> horizontalDistanceSquared(center, other.court().center()) < 44 * 44)) continue;
                var paving = (selected.size() + (seed & 1)) % 2 == 0 ? MountainShape.Paving.COURT : MountainShape.Paving.ARENA;
                var court = new MountainShape.Plaza(center, paving == MountainShape.Paving.COURT ? 6 : 7, 3, paving);
                selected.add(new Interest(court, option.access(), option.region(), option.cost()));
                if (selected.size() == limit) break;
            }
        }
        if (selected.isEmpty()) options.stream().filter(option -> option.region() == 1).findFirst().ifPresent(selected::add);
        return selected;
    }

    private static boolean fitsInterest(Layout layout, MountainShape.Plaza court) {
        BlockPos p = court.center();
        int radius = court.radius() + 4;
        BoundingBox floor = MountainShape.area(p.getX() - radius, p.getZ() - radius, p.getX() + radius, p.getZ() + radius);
        if (layout.shape().plazas().stream().anyMatch(plaza ->
                horizontalDistanceSquared(p, plaza.center()) <= Mth.square(radius + Math.max(plaza.summitTop(), plaza.radius()) + 7))) return false;
        for (var span : layout.shape().spans()) {
            if (span.near(p.getX(), p.getZ(), radius + 4)
                    && span.distanceSquared(p.getX(), p.getZ(), span.fraction(p.getX(), p.getZ())) <= Mth.square(radius + 4)) return false;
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

    private static boolean dryShelf(MountainShape.Plaza court, BlockPos origin, CultivationRealmPlan geography, SectTerrain.Ground natural) {
        var p = court.center();
        int radius = court.radius();
        for (int dx : new int[]{-radius, 0, radius})
            for (int dz : new int[]{-radius, 0, radius}) {
                int x = p.getX() + dx, z = p.getZ() + dz;
                if (Math.abs(natural.at(x, z) - p.getY()) > 5
                        || geography.sample(origin.getX() + x, origin.getZ() + z).waterLevel() > 0) return false;
            }
        return true;
    }

    private static Layout withInterests(Layout layout, List<Interest> additions) {
        var spans = new ArrayList<>(layout.shape().spans());
        var plazas = new ArrayList<>(layout.shape().plazas());
        for (var interest : additions) {
            plazas.add(interest.court());
            spans.addAll(interest.access());
        }
        return new Layout(layout.buildings(), new MountainShape(layout.shape().terraces(), spans, plazas), layout.gateOutside(),
                layout.crossings(), layout.ascentCuts(), layout.peaks());
    }

    private static MountainShape fitCrossings(Layout layout, SectTerrain.Ground ground, SectTerrain.Ground surface, BlockPos origin,
                                              List<Bridge> bridges, List<MountainShape.Span> bridgeBarriers) {
        var spans = new ArrayList<>(layout.shape().spans());
        var junctions = junctions(layout.shape());
        SectTerrain.Ground profile = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return ground.at(origin.getX() + x, origin.getZ() + z) - origin.getY();
            }

            @Override
            public int solidAt(int x, int z) {
                return ground.solidAt(origin.getX() + x, origin.getZ() + z) - origin.getY();
            }
        };
        for (var gap : layout.crossings()) {
            int index = spans.indexOf(gap);
            var neighbors = spans.stream().filter(span -> span != gap && horizontalOverlap(span.area(6), gap.area(6))).toList();
            var fitted = fitBridge(gap, profile, layout.shape(), junctions, neighbors, bridges);
            if (fitted == null) {
                var fallback = new ArrayList<MountainShape.Span>();
                SectTerrain.Ground hillside = (x, z) -> surface.at(origin.getX() + x, origin.getZ() + z) - origin.getY();
                addHillsideTrail(fallback, gap.from, gap.to, 0, hillside, false);
                spans.remove(index);
                spans.addAll(index, fallback);
                continue;
            }
            spans.remove(index);
            var approach = new ArrayList<MountainShape.Span>();
            addTrail(approach, gap.from, fitted.span().from, 0, RoadWidth.SWITCHBACK);
            addTrail(approach, fitted.span().to, gap.to, 0, RoadWidth.SWITCHBACK);
            spans.addAll(index, approach);
            bridges.add(fitted);
            bridgeBarriers.add(fitted.span());
        }
        return new MountainShape(layout.shape().terraces(), List.copyOf(spans), layout.shape().plazas());
    }

    private static @Nullable Bridge fitBridge(MountainShape.Span original, SectTerrain.Ground ground, MountainShape shape,
                                              List<BlockPos> junctions, List<MountainShape.Span> roads, List<Bridge> bridges) {
        double length = Math.hypot(original.dx, original.dz);
        for (int inset : new int[]{0, 2, 4}) {
            if (length - 2 * inset < 10) break;
            var from = inset == 0 ? original.from : along(original.from, original.to, inset / length);
            var to = inset == 0 ? original.to : along(original.from, original.to, 1 - inset / length);
            if (inset > 0) {
                from = from.atY(Math.clamp(ground.at(from.getX(), from.getZ()), original.from.getY() - 2, original.from.getY() + 2));
                to = to.atY(Math.clamp(ground.at(to.getX(), to.getZ()), original.to.getY() - 2, original.to.getY() + 2));
            }
            var span = new MountainShape.Span(from, to, original.width);
            var fit = SectStairway.fitMountainSectGapBridge(from, to, ground,
                    p -> !shape.shelteredRoad(p.getX(), p.getZ()) && !shape.gateRoad(p.getX(), p.getZ()), 72);
            if (fit.isEmpty() || fit.get().surface().stream().anyMatch(tread -> tread.bridge()
                    && !clearBridgeDeck(tread.position(), span, junctions, roads))) continue;
            boolean conflict = bridges.stream().map(Bridge::span).filter(other -> horizontalOverlap(span.area(5), other.area(5)))
                    .anyMatch(other -> fit.get().surface().stream().anyMatch(tread -> {
                        BlockPos p = tread.position();
                        double at = other.fraction(p.getX(), p.getZ());
                        return other.distanceSquared(p.getX(), p.getZ(), at) <= 16 && Math.abs(p.getY() - other.deck(at)) < BRIDGE_CLEARANCE;
                    }));
            if (!conflict) return new Bridge(span, fit.get().surface());
        }
        return null;
    }

    private static boolean clearBridgeDeck(BlockPos deck, MountainShape.Span gap, List<BlockPos> junctions,
                                            List<MountainShape.Span> roads) {
        for (var junction : junctions)
            if (horizontalDistanceSquared(deck, junction) <= 36 && Math.abs(deck.getY() - junction.getY()) < BRIDGE_CLEARANCE) return false;
        if (bridgeMouth(gap, deck)) return true;
        for (var road : roads) {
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
        var headings = new LinkedHashMap<BlockPos, EnumSet<Direction>>();
        for (var span : shape.spans()) {
            Direction heading = Direction.getApproximateNearest(span.dx, 0, span.dz);
            headings.computeIfAbsent(span.from, ignored -> EnumSet.noneOf(Direction.class)).add(heading);
            headings.computeIfAbsent(span.to, ignored -> EnumSet.noneOf(Direction.class)).add(heading.getOpposite());
        }
        return headings.entrySet().stream().filter(entry -> entry.getValue().size() >= 3).map(Map.Entry::getKey).toList();
    }

    private static MountainShape junctionCourts(MountainShape shape, List<MountainShape.Span> bridges,
                                                 SectTerrain.Ground surface, Predicate<BlockPos> dryLand, int limit) {
        var courts = new ArrayList<>(shape.plazas());
        int radius = 4, placed = 0;
        for (BlockPos junction : junctions(shape)) {
            var area = MountainShape.area(junction.getX() - 6, junction.getZ() - 6, junction.getX() + 6, junction.getZ() + 6);
            if (shape.terraces().stream().anyMatch(pad -> horizontalOverlap(area, pad.area(1)))
                    || courts.stream().anyMatch(court -> horizontalDistanceSquared(junction, court.center()) < 35 * 35)
                    || bridges.stream().anyMatch(span -> span.distanceSquared(junction.getX(), junction.getZ(),
                    span.fraction(junction.getX(), junction.getZ())) < 12 * 12)) continue;
            boolean dryShelf = true;
            for (int x = -radius; x <= radius && dryShelf; x += radius) {
                for (int z = -radius; z <= radius && dryShelf; z += radius) {
                    var point = junction.offset(x, 0, z);
                    dryShelf = dryLand.test(point) && Math.abs(surface.at(point.getX(), point.getZ()) - junction.getY()) <= 4;
                }
            }
            if (dryShelf) {
                courts.add(new MountainShape.Plaza(junction, radius, 2, MountainShape.Paving.JUNCTION));
                if (++placed == limit) break;
            }
        }
        return new MountainShape(shape.terraces(), shape.spans(), List.copyOf(courts));
    }

    private static BlockPos onGround(BlockPos point, SectTerrain.Ground surface) {
        return point.atY(surface.at(point.getX(), point.getZ()));
    }

    private static MountainShape followTerrain(MountainShape shape, List<MountainShape.Span> crossings,
                                               SectTerrain.Ground ground, BlockPos origin, Map<MountainShape.Span, Direction> cliffWalls) {
        // Sample the hills and terraces before any road has shaped its own embankment.
        var hillside = new MountainShape(shape.terraces(), List.of(), shape.plazas());
        Map<ChunkPos, MountainShape> localHills = new HashMap<>();
        Map<BlockPos, Integer> degree = new HashMap<>();
        for (var span : shape.spans()) {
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
        var result = new ArrayList<MountainShape.Span>();
        var points = new ArrayList<BlockPos>();
        var widths = new ArrayList<RoadWidth>();
        for (int i = 0; i < shape.spans().size(); i++) {
            var span = shape.spans().get(i);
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
        var countyGrade = widths.getFirst() == RoadWidth.SWITCHBACK ? SectStairway.fitMountainSectSwitchback(points,
                slope, p -> !insidePad(hillside, p.getX(), p.getZ())) : Optional.<SectStairway.Route>empty();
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
            var local = localHills.computeIfAbsent(ChunkPos.containing(point), chunk -> hillside.in(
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
            var span = new MountainShape.Span(a, b, widths.get(i - 1));
            result.add(span);
            if (span.width == RoadWidth.GATE || i < 2 || i == last) continue;
            int x = (a.getX() + b.getX()) >> 1, z = (a.getZ() + b.getZ()) >> 1;
            var local = localHills.computeIfAbsent(ChunkPos.containing(new BlockPos(x, 0, z)), chunk ->
                    hillside.in(MountainShape.area(chunk.getMinBlockX() - 5, chunk.getMinBlockZ() - 5,
                            chunk.getMaxBlockX() + 5, chunk.getMaxBlockZ() + 5)));
            if (local.shelteredRoad(x, z)) continue;
            Direction heading = Direction.getApproximateNearest(span.dx, 0, span.dz);
            var road = new BlockPos(x, (a.getY() + b.getY()) >> 1, z);
            SectTerrain.Ground side = (u, v) -> local.height(u, v, ground.at(origin.getX() + u, origin.getZ() + v) - origin.getY());
            Direction wall = CountyCliffWalks.wallAt(road, heading, Math.max(1, (int) span.width.radius), side);
            if (wall != null) cliffWalls.put(span, wall);
        }
    }

    private static void placeCliffWalks(Map<BlockPos, Tile> tiles,
                                        Map<MountainShape.Span, Direction> cliffWalls, MountainShape terrain) {
        for (var entry : cliffWalls.entrySet()) {
            var span = entry.getKey();
            Direction wall = entry.getValue();
            var box = span.area(3);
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
                    var ledge = CountyCliffWalks.tile(wall, along, across, Math.max(1, (int) span.width.radius));
                    var tread = new SectStairway.Tread(pos.atY(tile.y()), null, edge ? 0 : -1, false,
                            edge ? 1 << outside.get2DDataValue() : 0, false, false, false, false, false, ledge, 0);
                    tiles.put(pos, new Tile(tile.distanceSquared(), tile.y(), tread, tile.lowerSlab()));
                }
            }
        }
    }

    public static List<Peak> drawSchools(int maxPeaks, List<Peak> pool, RandomSource random) {
        int count = Math.max(1, maxPeaks - 1 + random.nextInt(2));
        var result = new ArrayList<Peak>(count);
        var remaining = new ArrayList<Peak>();
        while (result.size() < count) {
            if (remaining.isEmpty()) remaining.addAll(pool);
            result.add(remaining.remove(random.nextInt(remaining.size())));
        }
        return List.copyOf(result);
    }

    private static @Nullable Building findGate(StructureTemplateManager templates, Identifier id, BlockPos hub, double angle,
                                               SectTerrain.Ground natural, boolean recovery, Predicate<BlockPos> dryLand,
                                               Predicate<BlockPos> gateSite) {
        var original = building(templates, id, BlockPos.ZERO, hub, true);
        if (original == null) return null;
        if (Double.isFinite(padEarthwork(original.pad(), natural))) return original;
        if (!recovery) return null;

        Building best = null;
        double bestCost = Double.POSITIVE_INFINITY;
        for (int radius : new int[]{0, 8, 16, 24, 32}) {
            int bearings = radius == 0 ? 1 : 8;
            for (int i = 0; i < bearings; i++) {
                double bearing = angle + i * Math.TAU / bearings;
                var site = onGround(new BlockPos((int) Math.round(radius * Math.cos(bearing)), 0,
                        (int) Math.round(radius * Math.sin(bearing))), natural);
                var trial = building(templates, id, site, hub, true);
                if (trial == null) continue;
                var pad = trial.pad();
                var heights = new int[9];
                int index = 0;
                for (int x : new int[]{pad.x0(), site.getX(), pad.x1()}) {
                    for (int z : new int[]{pad.z0(), site.getZ(), pad.z1()}) {
                        heights[index++] = dryLand.test(new BlockPos(x, 0, z)) ? natural.at(x, z) : Integer.MAX_VALUE;
                    }
                }
                Arrays.sort(heights);
                if (heights[8] == Integer.MAX_VALUE || heights[8] - heights[0] > 2 * MAX_PAD_CHANGE) continue;
                int target = Math.clamp(heights[4], heights[8] - MAX_PAD_CHANGE, heights[0] + MAX_PAD_CHANGE);
                if (Math.abs(target - site.getY()) > MAX_PAD_CHANGE) continue;
                var fitted = building(templates, id, site.atY(target + 2), hub, true);
                if (fitted == null || !gateSite.test(fitted.site())) continue;
                BlockPos outside = outsideDoor(fitted).relative(fitted.outward().getOpposite(), 16);
                if (!dryLand.test(outside)) continue;
                double cost = padEarthwork(fitted.pad(), natural) + .17 * radius + .25 * Math.abs(target - site.getY())
                        + .35 * Math.abs(natural.at(outside.getX(), outside.getZ()) - fitted.site().getY())
                        + .6 * Math.max(0, fitted.site().getY() - hub.getY());
                if (cost < bestCost) {
                    best = fitted;
                    bestCost = cost;
                }
            }
        }
        return best;
    }

    private static BlockPos outsideDoor(Building gate) {
        var pad = gate.pad();
        var door = gate.door();
        return switch (gate.outward().getOpposite()) {
            case EAST -> new BlockPos(pad.x1(), door.getY(), door.getZ());
            case WEST -> new BlockPos(pad.x0(), door.getY(), door.getZ());
            case SOUTH -> new BlockPos(door.getX(), door.getY(), pad.z1());
            default -> new BlockPos(door.getX(), door.getY(), pad.z0());
        };
    }

    private static @Nullable Layout design(StructureTemplateManager templates, RandomSource random, boolean enormous, double scale,
                                            int hallsPerPeak, double campusScale,
                                            List<Peak> schools, double angle, SectTerrain.Ground natural,
                                            List<Name> names, BlockPos wind, boolean broaden, FrontageSearch search, boolean fewerPeaks,
                                            Predicate<BlockPos> dryLand, Predicate<BlockPos> freshwater, Predicate<BlockPos> highland, Predicate<BlockPos> gateSite,
                                            MountainSurvey survey) {
        boolean recovery = search != FrontageSearch.NEAR;
        Frame frame = new Frame(angle, random.nextBoolean() ? 1 : -1, scale * campusScale);
        var buildings = new ArrayList<Building>();
        var spans = new ArrayList<MountainShape.Span>();
        var plazas = new ArrayList<MountainShape.Plaza>();
        var preferredHub = onGround(frame.at(0, 0, 105), natural);
        var valleys = survey.valleys(preferredHub, 80, dryLand, freshwater);
        var market = valleys.stream().filter(MountainSurvey.Valley::market).filter(valley -> valley.center().getY() <= preferredHub.getY() + 5)
                .filter(valley -> dryValleyShelf(valley.center(), enormous ? 15 : 12, natural, dryLand)).findFirst();
        var hub = new MountainShape.Plaza(market.map(MountainSurvey.Valley::center).orElse(preferredHub),
                enormous ? 15 : 12, 4, MountainShape.Paving.OUTER_COURT);
        var gate = findGate(templates, templateId(random, "gate"), hub.center(), angle, natural, recovery, dryLand, gateSite);
        if (gate == null) return null;
        buildings.add(gate);
        plazas.add(hub);
        addHillsideTrail(spans, gate.landing(), hub.center(), 6 * frame.hand(), natural, false);
        List<MountainShape.Span> gateRoad = List.copyOf(spans);
        spans.add(new MountainShape.Span(gate.door(), gate.landing(), RoadWidth.GATE));
        BlockPos outsideDoor = outsideDoor(gate);
        BlockPos forecourt = onGround(outsideDoor.relative(gate.outward().getOpposite(), 16), natural);
        addTrail(spans, outsideDoor, forecourt, 0, RoadWidth.GATE);

        List<PeakSite> sites = peakSites(random, frame, hub.center(), schools.size(), natural, broaden,
                recovery ? enormous ? 3 : 2 : 0, highland, fewerPeaks, survey);
        if (sites.isEmpty() || (!fewerPeaks && sites.size() < schools.size())) return null;
        var centers = sites.stream().map(PeakSite::center).toList();
        if (!recovery && centers.stream().mapToInt(BlockPos::getY).max().orElseThrow() < 22) return null;
        int mainPeak = 0;
        for (int i = 1; i < centers.size(); i++)
            if (centers.get(i).getY() > centers.get(mainPeak).getY()) mainPeak = i;
        int peakCount = sites.size();
        for (int i = 0; i < peakCount; i++)
            plazas.add(summit(sites.get(i), natural, angle, i == mainPeak, campusScale));
        var peaks = List.copyOf(plazas.subList(1, peakCount + 1));
        var main = peaks.get(mainPeak);
        if (recovery && !fewerPeaks && main.center().getY() < gate.site().getY() + 22) return null;
        var mainStops = findLandings(hub, main, 2, frame.hand(), natural, angle, peaks, dryLand);
        var foothold = new ArrayList<>(mainStops);
        foothold.add(hub);
        foothold.add(main);
        var neighborhoods = new ArrayList<>(mainStops);
        var remaining = new ArrayList<>(peaks);
        remaining.remove(main);
        var routes = new ArrayList<Ascent>();
        while (!remaining.isEmpty()) {
            Ascent next = null;
            double best = Double.POSITIVE_INFINITY;
            for (var peak : remaining) {
                for (var start : foothold) {
                    double distance = Math.sqrt(horizontalDistanceSquared(start.center(), peak.center()));
                    double cost = distance + 1.2 * Math.abs(start.center().getY() - peak.center().getY());
                    if (cost < best) {
                        best = cost;
                        next = new Ascent(start, peak, List.of());
                    }
                }
            }
            next = Objects.requireNonNull(next);
            boolean ridge = peaks.contains(next.start()) && Math.abs(next.start().center().getY() - next.end().center().getY()) <= 24;
            var stops = !ridge && best > 155 && neighborhoods.size() < peakCount
                    ? findLandings(next.start(), next.end(), 1, frame.hand(), natural, angle, peaks, dryLand) : List.<MountainShape.Plaza>of();
            neighborhoods.addAll(stops);
            foothold.addAll(stops);
            routes.add(new Ascent(next.start(), next.end(), stops));
            foothold.add(next.end());
            remaining.remove(next.end());
        }
        plazas.addAll(neighborhoods);
        var summits = plazas.stream().filter(p -> p.summitRise() > 0 || p.summitTop() > 0).toList();
        SectTerrain.Ground surface = (x, z) -> MountainShape.summitSurface(summits, x, z, natural.at(x, z));
        var ascentCuts = new ArrayList<BlockPos>();
        var crossings = new ArrayList<MountainShape.Span>();
        int first = spans.size();
        addAscent(spans, hub, main, mainStops, frame.hand(), surface);
        var mainClimb = List.copyOf(spans.subList(first, spans.size()));
        int processionStart = buildings.size(), processionRoads = spans.size();
        long processionSeed = random.nextLong();
        if (!placeProcession(templates, RandomSource.create(processionSeed), buildings, plazas, spans, mainClimb, peaks,
                main, surface, frame.hand(), search, survey, true)) {
            buildings.subList(processionStart, buildings.size()).clear();
            spans.subList(processionRoads, spans.size()).clear();
            if (!placeProcession(templates, RandomSource.create(processionSeed), buildings, plazas, spans, mainClimb, peaks,
                    main, surface, frame.hand(), search, survey, false)) return null;
        }
        for (var route : routes) {
            if (peaks.contains(route.start()) && Math.abs(route.start().center().getY() - route.end().center().getY()) <= 24)
                addPass(spans, crossings, route.start(), route.end(), frame.hand(), surface);
            else ascentCuts.add(addAscent(spans, route.start(), route.end(), route.stops(), frame.hand(), surface));
        }
        var ridgeLinks = new ArrayList<Ascent>();
        for (int i = 1; i < peaks.size(); i++) {
            var a = peaks.get(i - 1);
            var b = peaks.get(i);
            if (routes.stream().noneMatch(route -> route.start().equals(a) && route.end().equals(b)
                    || route.start().equals(b) && route.end().equals(a))) ridgeLinks.add(new Ascent(a, b, List.of()));
        }
        ridgeLinks.sort(Comparator.comparingDouble(route -> horizontalDistanceSquared(route.start().center(), route.end().center())));
        boolean lowerLoop = addFoothillLoop(spans, crossings, mainStops, neighborhoods, main.center().getY(), surface, frame.hand());
        int loops = (enormous ? 3 : 2) - (lowerLoop ? 1 : 0);
        for (var route : ridgeLinks.subList(0, Math.min(loops, ridgeLinks.size())))
            addPass(spans, crossings, route.start(), route.end(), frame.hand(), surface);
        int facilityIndex = 1;
        for (String facility : List.of("steward_office", "dining_hall")) {
            double bearing = angle + facilityIndex++ * frame.hand() * 2 * Math.PI / 3;
            Plot best = null;
            double cost = Double.POSITIVE_INFINITY;
            for (int attempt = 0; attempt < (recovery ? 96 : 48); attempt++) {
                int step = attempt % 24;
                double turn = ((step + 1) / 2) * (step % 2 == 0 ? -1 : 1) * Math.PI / 12;
                var plot = surveyPlot(templates, templateId(random, facility), hub.center(), bearing + turn,
                        hub.radius() + 16 + 12 * (attempt / 24), surface, buildings, plazas, spans);
                if (plot == null) continue;
                double score = plot.cost() - survey.at(plot.hall().site()).buildingScore() + 1.7 * (attempt / 24);
                if (score < cost) {
                    cost = score;
                    best = plot;
                }
            }
            if (best == null) return null;
            best.place(buildings, spans);
        }
        int outerStart = buildings.size();
        fillNeighborhood(templates, random, buildings, plazas, spans, hub, surface,
                List.of("lodging", "lodging", "training_yard", "pavilion", "lodging"), angle, wind);
        int housing = (int) buildings.subList(outerStart, buildings.size()).stream()
                .filter(hall -> hall.id().getPath().contains("/lodging_")).count();
        // Use the lower approach for the rest of the district when the valley has only a small shelf.
        for (int i = gateRoad.size() - 3; i >= 1 && housing < (enormous ? 5 : 3); i -= 2) {
            var stop = new MountainShape.Plaza(gateRoad.get(i).to, 2, 0, MountainShape.Paving.NONE);
            double heading = Math.atan2(gateRoad.get(i).dz, gateRoad.get(i).dx);
            for (int side : new int[]{-1, 1})
                if (addHall(templates, random, buildings, plazas, spans, stop, surface, "lodging", heading + side * Math.PI / 2, 24)) housing++;
        }
        if (housing < 2) {
            fillNeighborhood(templates, random, buildings, plazas, spans, hub, surface, List.of("lodging", "lodging"),
                    angle + Math.PI / 8, wind);
            housing = (int) buildings.subList(outerStart, buildings.size()).stream()
                    .filter(hall -> hall.id().getPath().contains("/lodging_")).count();
        }
        if (housing == 0) return null;
        Map<Building, PeakIdentity> peakNames = new HashMap<>();
        for (int i = 0; i < peakCount; i++) {
            int hallLimit = Math.max(1, (int) Math.round(hallsPerPeak * campusScale));
            int firstHall = buildings.size();
            if (!placePeak(templates, random, buildings, plazas, spans, peaks.get(i), hub.center(), schools.get(i),
                    surface, frame.hand(), hallLimit, Math.min(hallLimit, broaden ? 1 : 2))) return null;
            peakNames.put(buildings.get(firstHall), new PeakIdentity(names.get(i), schools.get(i)));
        }
        for (int i = 0; i < neighborhoods.size(); i++) {
            var stop = neighborhoods.get(i);
            var school = schools.get(i % peakCount);
            fillNeighborhood(templates, random, buildings, plazas, spans, stop, surface,
                    List.of("lodging", school.auxiliary, "lodging", "pavilion"), angle + i * Math.PI / 4, wind);
        }
        var shape = new MountainShape(buildings.stream().map(Building::pad).toList(), List.copyOf(spans), List.copyOf(plazas));
        var occupied = new Layout(buildings, shape, outsideDoor, crossings, ascentCuts, Map.of());
        BlockPos valleyCenter = new BlockPos((int) peaks.stream().mapToInt(p -> p.center().getX()).average().orElseThrow(),
                0, (int) peaks.stream().mapToInt(p -> p.center().getZ()).average().orElseThrow());
        var herbField = java.util.stream.Stream.concat(valleys.stream(),
                        survey.valleys(valleyCenter, 52, dryLand, freshwater).stream())
                .filter(valley -> !valley.market() && valley.riverside())
                .map(MountainSurvey.Valley::center)
                .filter(center -> horizontalDistanceSquared(center, hub.center()) > 36 * 36 && dryValleyShelf(center, 5, natural, dryLand))
                .map(center -> new MountainShape.Plaza(center, 5, 3, MountainShape.Paving.HERB_FIELD))
                .filter(field -> fitsInterest(occupied, field)).findFirst();
        herbField.ifPresent(plazas::add);
        shape = new MountainShape(shape.terraces(), shape.spans(), List.copyOf(plazas));
        addUpperCrossing(spans, crossings, shape, surface, dryLand, hub.center().getY() + 12);
        shape = new MountainShape(shape.terraces(), List.copyOf(spans), shape.plazas());
        shape = junctionCourts(shape, crossings, surface, dryLand, enormous ? 3 : 2);
        return new Layout(List.copyOf(buildings), shape, outsideDoor.relative(gate.outward().getOpposite()), crossings, ascentCuts, Map.copyOf(peakNames));
    }

    private record UpperCrossing(BlockPos from, BlockPos to, MountainShape.Span span, double score) {}

    private static void addUpperCrossing(List<MountainShape.Span> spans, List<MountainShape.Span> crossings, MountainShape shape,
                                         SectTerrain.Ground surface, Predicate<BlockPos> dryLand, int minimumY) {
        var route = shape.spans().stream().filter(span -> span.width != RoadWidth.GATE && !span.footpath() && !crossings.contains(span)).toList();
        int step = Math.max(2, route.size() / 220);
        var stations = new ArrayList<BlockPos>();
        for (int i = 0; i < route.size(); i += step) {
            var point = route.get(i).to;
            if (point.getY() >= minimumY && !shape.shelteredRoad(point.getX(), point.getZ())) stations.add(point);
        }
        var options = new ArrayList<UpperCrossing>();
        for (int i = 0; i < stations.size(); i++) {
            var from = stations.get(i);
            for (int j = i + 1; j < stations.size(); j++) {
                var to = stations.get(j);
                double length = Math.sqrt(horizontalDistanceSquared(from, to));
                if (length < 29 || length > 92 || Math.abs(from.getY() - to.getY()) > 14) continue;
                BlockPos middle = along(from, to, .5);
                int drop = Math.min(from.getY(), to.getY()) - surface.at(middle.getX(), middle.getZ());
                if (drop < Math.max(10, .20 * length)) continue;
                if (crossings.stream().anyMatch(span -> span.distanceSquared(middle.getX(), middle.getZ(),
                        span.fraction(middle.getX(), middle.getZ())) < 16 * 16)) continue;
                for (int setback : new int[]{7, 10, 13}) {
                    BlockPos first = onGround(along(from, to, setback / length), surface);
                    BlockPos last = onGround(along(from, to, 1 - setback / length), surface);
                    if (Math.abs(first.getY() - from.getY()) > 5 || Math.abs(last.getY() - to.getY()) > 5) continue;
                    var gap = new MountainShape.Span(first, last, RoadWidth.SWITCHBACK);
                    options.add(new UpperCrossing(from, to, gap, drop - .22 * length - Math.abs(first.getY() - last.getY())));
                }
            }
        }
        var junctions = junctions(shape);
        var tried = new ArrayList<BlockPos>();
        for (var choice : options.stream().sorted(Comparator.comparingDouble(UpperCrossing::score).reversed()).toList()) {
            var gap = choice.span();
            Predicate<BlockPos> clear = p -> !shape.shelteredRoad(p.getX(), p.getZ()) && !shape.gateRoad(p.getX(), p.getZ());
            if (!dryLand.test(gap.from) || !dryLand.test(gap.to)) continue;
            BlockPos middle = along(gap.from, gap.to, .5);
            if (tried.stream().filter(point -> horizontalDistanceSquared(point, middle) <= 10 * 10).count() >= 3) continue;
            if (tried.size() >= 18) break;
            tried.add(middle);
            var bridge = SectStairway.fitMountainSectGapBridge(gap.from, gap.to, surface, clear, 72);
            if (bridge.isEmpty()) continue;
            var neighbors = route.stream().filter(span -> horizontalOverlap(span.area(6), gap.area(6))).toList();
            if (bridge.get().surface().stream().anyMatch(tread -> tread.bridge() && !clearBridgeDeck(tread.position(), gap, junctions, neighbors))) continue;
            addTrail(spans, choice.from(), gap.from, 0, RoadWidth.SWITCHBACK);
            spans.add(gap);
            crossings.add(gap);
            addTrail(spans, gap.to, choice.to(), 0, RoadWidth.SWITCHBACK);
            break;
        }
    }

    private static BlockPos along(BlockPos from, BlockPos to, double fraction) {
        return new BlockPos((int) Math.round(Mth.lerp(fraction, from.getX(), to.getX())), 0,
                (int) Math.round(Mth.lerp(fraction, from.getZ(), to.getZ())));
    }

    private static boolean placePeak(StructureTemplateManager templates, RandomSource random, List<Building> buildings,
                                     List<MountainShape.Plaza> plazas, List<MountainShape.Span> spans, MountainShape.Plaza peak,
                                     BlockPos hub, Peak school, SectTerrain.Ground surface, int hand, int limit, int minimum) {
        int firstHall = buildings.size(), firstSpan = spans.size();
        List<Building> bestHalls = List.of();
        List<MountainShape.Span> bestSpans = List.of();
        long seed = random.nextLong();
        for (Direction up : ridgeStreets(peak.center(), hub, surface, limit, hand)) {
            placePeakStreet(templates, RandomSource.create(seed), buildings, plazas, spans, peak, up, school, surface, limit);
            var halls = buildings.subList(firstHall, buildings.size());
            var roads = spans.subList(firstSpan, spans.size());
            if (halls.size() >= (limit + 1) / 2) return true;
            if (halls.size() > bestHalls.size()) {
                bestHalls = List.copyOf(halls);
                bestSpans = List.copyOf(roads);
            }
            halls.clear();
            roads.clear();
        }
        if (bestHalls.size() < minimum) return false;
        buildings.addAll(bestHalls);
        spans.addAll(bestSpans);
        return true;
    }

    private record Ascent(MountainShape.Plaza start, MountainShape.Plaza end, List<MountainShape.Plaza> stops) {}

    private static boolean addFoothillLoop(List<MountainShape.Span> spans, List<MountainShape.Span> crossings,
                                           List<MountainShape.Plaza> trunk, List<MountainShape.Plaza> stops,
                                           int crown, SectTerrain.Ground surface, int hand) {
        MountainShape.Plaza from = null, to = null;
        double highest = 0;
        for (var a : trunk) {
            for (var b : stops.subList(trunk.size(), stops.size())) {
                if (Math.max(a.center().getY(), b.center().getY()) > crown - 12) continue;
                double distance = Math.sqrt(horizontalDistanceSquared(a.center(), b.center()));
                if (distance < 78 || distance > 240) continue;
                int x = (a.center().getX() + b.center().getX()) / 2;
                int z = (a.center().getZ() + b.center().getZ()) / 2;
                double room = 48 * 48;
                for (var span : spans)
                    if (span.near(x, z, 48)) room = Math.min(room, span.distanceSquared(x, z, span.fraction(x, z)));
                double score = Math.sqrt(room) - Math.abs(a.center().getY() - b.center().getY()) - .06 * distance;
                if (score > highest) {
                    highest = score;
                    from = a;
                    to = b;
                }
            }
        }
        if (from == null) return false;
        addPass(spans, crossings, from, Objects.requireNonNull(to), hand, surface);
        return true;
    }

    private static void placePeakStreet(StructureTemplateManager templates, RandomSource random, List<Building> buildings,
                                        List<MountainShape.Plaza> plazas, List<MountainShape.Span> spans, MountainShape.Plaza peak,
                                        Direction up, Peak school, SectTerrain.Ground surface, int limit) {
        BlockPos center = peak.center();
        int halls = 0;
        BlockPos streetEnd = center;
        int rowEdge = peak.radius() + 3;
        for (int row = 0; row < limit / 2 + 2 && halls < limit; row++) {
            var lots = new ArrayList<PeakLot>(2);
            List<Direction> sides = row % 2 == 0 ? List.of(up.getClockWise(), up.getCounterClockWise())
                    : List.of(up.getCounterClockWise(), up.getClockWise());
            for (Direction side : sides) {
                if (halls + lots.size() == limit) break;
                String type = (halls + lots.size()) % 2 == 0 ? school.template : school.auxiliary;
                var id = templateId(random, type);
                var template = templates.get(id);
                if (template.isEmpty()) continue;
                var dimensions = template.get().getSize();
                var junction = onGround(center.relative(up, rowEdge + dimensions.getX() / 2 + random.nextInt(9)), surface);
                int rise = (int) Math.floor(.30 * Math.sqrt(horizontalDistanceSquared(streetEnd, junction)));
                int deck = Math.clamp(junction.getY(), streetEnd.getY() - rise, streetEnd.getY() + rise);
                if (Math.abs(deck - junction.getY()) > 5) continue;
                junction = junction.atY(deck);
                var site = onGround(junction.relative(side, dimensions.getZ() / 2 + 5 + random.nextInt(5)), surface);
                int frontRun = (int) Math.sqrt(horizontalDistanceSquared(site, junction)) - dimensions.getZ() / 2;
                int grade = (int) Math.floor(TRAIL_GRADE * frontRun);
                site = site.atY(Math.clamp(site.getY(), deck - grade, deck + grade));
                var hall = building(templates, id, site, junction, false);
                if (hall != null && fits(hall, buildings, plazas, spans) && Double.isFinite(padEarthwork(hall.pad(), surface)))
                    lots.add(new PeakLot(hall, junction));
            }
            if (lots.isEmpty()) {
                rowEdge += 12;
                continue;
            }
            var walkingOrder = lots.stream().sorted(Comparator.comparingDouble(lot -> horizontalDistanceSquared(center, lot.junction()))).toList();
            for (var lot : walkingOrder) {
                var hall = lot.hall();
                var junction = lot.junction();
                addTrail(spans, streetEnd, junction, 0, RoadWidth.FOOTPATH);
                addTrail(spans, junction, hall.door(), 0, RoadWidth.FOOTPATH);
                streetEnd = junction;
                rowEdge = Math.max(rowEdge, farthestEdge(up, center, hall.pad()) + 4);
            }
            for (var lot : lots) buildings.add(lot.hall());
            halls += lots.size();
        }
    }

    private record PeakLot(Building hall, BlockPos junction) {}

    private record PeakSite(BlockPos center, double quality, boolean shoulder) {}

    // Terrain-weighted dart throwing in a rotated ellipse, with Euclidean rejection between accepted peaks.
    private static List<PeakSite> peakSites(RandomSource random, Frame frame, BlockPos hub, int count,
                                            SectTerrain.Ground natural, boolean broaden, int shoulderLimit,
                                            Predicate<BlockPos> highland, boolean fewerPeaks, MountainSurvey survey) {
        var candidates = new ArrayList<PeakSite>();
        var shoulders = new ArrayList<PeakSite>();
        for (int dart = 0; dart < 224; dart++) {
            double bearing = random.nextDouble() * Math.TAU;
            double radius = Math.sqrt(random.nextDouble());
            BlockPos center = onGround(frame.at(275 * radius * Math.sin(bearing), 0,
                    292 + 194 * radius * Math.cos(bearing)), natural);
            if (center.getY() < (shoulderLimit > 0 ? Math.max(1, hub.getY() - 18) : Math.max(7, hub.getY() - 8))
                    || horizontalDistanceSquared(hub, center) < 110 * 110) continue;
            var ridge = ridgeProfile(center, natural, frame.angle());
            var surveyed = survey.at(center);
            double quality = .35 * Math.min(center.getY(), 85) + 1.45 * Math.min(22, ridge.drop())
                    + .58 * Math.min(40, ridge.relief()) + .45 * Math.clamp(surveyed.relief(), -20, 28);
            if (surveyed.highland() && center.getY() >= Math.max(7, hub.getY() - 8)
                    && ridge.drop() >= (broaden ? -15 : -7) && ridge.relief() >= (broaden ? 8 : 12)) {
                candidates.add(new PeakSite(center, quality, false));
            } else if (shoulderLimit > 0 && surveyed.highland() && ridge.drop() >= 3 - MountainShape.MAX_SHOULDER_RISE && ridge.relief() >= 5
                    && highland.test(center)) {
                shoulders.add(new PeakSite(center, quality, true));
            }
        }
        var result = new ArrayList<PeakSite>(count);
        double spacing = Math.max(100, (broaden ? 108 : 124) * frame.scale() * Math.min(1, Math.sqrt(5.0 / count)));
        selectPeaks(candidates, result, hub, count, spacing);
        int target = fewerPeaks ? Math.min(count, result.size() + shoulderLimit) : count;
        if (result.size() < target && target - result.size() <= shoulderLimit) {
            shoulders.removeIf(site -> result.stream().anyMatch(peak -> horizontalDistanceSquared(peak.center(), site.center()) < spacing * spacing));
            selectPeaks(shoulders, result, hub, target, spacing);
        }
        result.sort(Comparator.comparingDouble(p -> frame.bearing(hub, p.center())));
        return result;
    }

    private static void selectPeaks(List<PeakSite> candidates, List<PeakSite> result, BlockPos hub, int count, double spacing) {
        while (!candidates.isEmpty() && result.size() < count) {
            PeakSite best = null;
            double score = Double.NEGATIVE_INFINITY;
            for (var trial : candidates) {
                double neighbor = result.stream().mapToDouble(p -> horizontalDistanceSquared(p.center(), trial.center())).min()
                        .orElse(horizontalDistanceSquared(hub, trial.center()));
                double weighted = trial.quality() + .038 * Math.min(Math.sqrt(neighbor), spacing * 2.5);
                if (weighted > score) {
                    score = weighted;
                    best = trial;
                }
            }
            var selected = Objects.requireNonNull(best);
            result.add(selected);
            candidates.removeIf(trial -> horizontalDistanceSquared(trial.center(), selected.center()) < spacing * spacing);
        }
    }

    private static double horizontalDistanceSquared(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    private static List<Direction> ridgeStreets(BlockPos center, BlockPos hub, SectTerrain.Ground surface, int halls, int hand) {
        Direction outward = Direction.getApproximateNearest(center.getX() - hub.getX(), 0, center.getZ() - hub.getZ());
        Map<Direction, Double> costs = new LinkedHashMap<>();
        for (int turn : new int[]{0, hand, -hand, 2}) {
            Direction side = turn == 0 ? outward : turn == 2 ? outward.getOpposite()
                    : turn > 0 ? outward.getClockWise() : outward.getCounterClockWise();
            Direction across = side.getClockWise();
            double cost = 2 * Math.abs(turn);
            for (int step = 18; step < halls * 10; step += 24) {
                BlockPos road = center.relative(side, step);
                int y = surface.at(road.getX(), road.getZ());
                int x = across.getStepX() * 12, z = across.getStepZ() * 12;
                cost += Math.abs(surface.at(road.getX() - x, road.getZ() - z) - surface.at(road.getX() + x, road.getZ() + z))
                        + .7 * Math.abs(y - center.getY());
            }
            costs.put(side, cost);
        }
        return costs.keySet().stream().sorted(Comparator.comparingDouble(costs::get)).toList();
    }

    private record Ridge(int drop, int relief, int dx, int dz) {}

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
            buildings.add(hall);
            spans.add(approach);
            spans.add(new MountainShape.Span(hall.landing(), hall.door(), RoadWidth.FOOTPATH));
        }

        boolean conflicts(Plot other) {
            BoundingBox pad = hall.pad().area(2), neighbor = other.hall.pad().area(2);
            return horizontalOverlap(pad, neighbor) || horizontalOverlap(pad, other.approach.area(3))
                    || horizontalOverlap(neighbor, approach.area(3));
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
        var site = new BlockPos(x, surface.at(x, z), z);
        var hall = building(templates, id, site, junction, false);
        if (hall == null) return null;
        int step = (int) Math.floor(TRAIL_GRADE * Math.sqrt(horizontalDistanceSquared(junction, hall.landing())));
        int target = summitDeck == null ? site.getY() : summitDeck;
        int deck = Math.clamp(target, junction.getY() - step, junction.getY() + step);
        if (Math.abs(deck - site.getY()) > (summitDeck == null ? 5 : 8)) return null;
        if (deck != site.getY()) hall = building(templates, id, site.atY(deck), junction, false);
        if (hall == null || !fits(hall, buildings, plazas, spans)) return null;
        var approach = new MountainShape.Span(junction, hall.landing(), RoadWidth.FOOTPATH);
        for (var neighbor : buildings)
            if (horizontalOverlap(approach.area(2), neighbor.pad().area(1))) return null;
        double change = padEarthwork(hall.pad(), surface);
        if (!Double.isFinite(change)) return null;
        return new Plot(hall, junction, approach, change + .45 * Math.abs(site.getY() - junction.getY()));
    }

    // Choose frontages in walking order on the actual switchbacks of the central ascent.
    private static boolean placeProcession(StructureTemplateManager templates, RandomSource random, List<Building> buildings,
                                           List<MountainShape.Plaza> plazas, List<MountainShape.Span> spans,
                                           List<MountainShape.Span> climb, List<MountainShape.Plaza> peaks, MountainShape.Plaza main,
                                           SectTerrain.Ground surface, int hand, FrontageSearch search, MountainSurvey survey, boolean crown) {
        int index = 0, gateHeight = buildings.getFirst().site().getY();
        int hallHeight = gateHeight, gardenHeight = gateHeight, previousStation = -1;
        boolean peakUsed = false;
        if (climb.isEmpty()) return false;
        for (String family : List.of("great_hall", "rear_garden", "ancestral_hall")) {
            Identifier id = templateId(random, family);
            var template = templates.get(id);
            if (template.isEmpty()) return false;
            int target = (int) Math.round((crown ? .68 + index * .15 : .22 + index * .24) * (climb.size() - 1));
            int setback = template.get().getSize().getZ() / 2 + 10;
            int minimum = switch (index) {
                case 0 -> gateHeight + 2;
                case 1 -> hallHeight - 2;
                default -> Math.max(gardenHeight, Math.max(gateHeight + 10, hallHeight + 5));
            };
            int preferred = main.center().getY() + (index == 0 ? -8 : index == 1 ? -5 : 0);
            Plot best = crown ? processionPeakLot(templates, id, buildings, plazas, spans, List.of(main), surface,
                    climb.get(target), setback, minimum, preferred) : null;
            if (crown && index == 0 && best == null) return false;
            var frontage = best != null ? null : processionFrontage(templates, id, buildings, plazas, spans, climb, surface, hand,
                    target, previousStation, setback, minimum, index == 0, FrontageSearch.NEAR, search != FrontageSearch.NEAR, survey);
            if (best == null && frontage == null && search != FrontageSearch.NEAR)
                frontage = processionFrontage(templates, id, buildings, plazas, spans, climb, surface, hand,
                        target, previousStation, setback, minimum, index == 0, search, true, survey);
            if (frontage != null) {
                best = frontage.plot();
                previousStation = frontage.station();
            } else if (best == null && search != FrontageSearch.NEAR && !peakUsed) {
                best = processionPeakLot(templates, id, buildings, plazas, spans, peaks, surface, climb.get(target), setback, minimum, minimum);
                peakUsed = best != null;
                previousStation = Math.max(previousStation, target);
            }
            if (best == null) return false;
            best.place(buildings, spans);
            if (index == 0) hallHeight = best.hall.pad().deck();
            if (index == 1) gardenHeight = best.hall.pad().deck();
            index++;
        }
        return true;
    }

    private record ProcessionFrontage(Plot plot, int station) {}

    private enum FrontageSearch { NEAR, WIDE, DENSE }

    private static @Nullable ProcessionFrontage processionFrontage(StructureTemplateManager templates, Identifier id, List<Building> buildings,
                                                                   List<MountainShape.Plaza> plazas, List<MountainShape.Span> spans,
                                                                   List<MountainShape.Span> climb, SectTerrain.Ground surface, int hand,
                                                                   int target, int previousStation, int setback, int minimum, boolean greatHall,
                                                                   FrontageSearch search, boolean recovery, MountainSurvey survey) {
        int[] distances = switch (search) {
            case NEAR -> new int[]{setback + 6, setback + 14};
            case WIDE -> new int[]{setback + 20, setback + 28, setback + 38};
            case DENSE -> new int[]{setback + 6, setback + 14, setback + 20, setback + 28, setback + 38};
        };
        double[] turns = search == FrontageSearch.NEAR ? new double[]{.92, 1.32, 1.72, 2.05} : new double[]{.68, 1.08, 1.5, 1.9, 2.3};
        int stride = search == FrontageSearch.DENSE ? 1 : 2;
        int trials = search == FrontageSearch.DENSE ? 2 * climb.size() : climb.size();
        ProcessionFrontage best = null;
        double lowest = Double.POSITIVE_INFINITY;
        for (int trial = 0; trial <= trials; trial++) {
            int offset = (trial % 2 == 0 ? -1 : 1) * ((trial + 1) / 2) * stride;
            int station = target + offset;
            if (station < 0 || station >= climb.size() || station <= previousStation) continue;
            var path = climb.get(station);
            double uphill = Math.atan2(path.dz, path.dx);
            for (int flank : new int[]{hand, -hand}) {
                for (int distance : distances) {
                    for (double turn : turns) {
                        var plot = surveyPlot(templates, id, path.to, uphill + flank * turn, distance, surface, buildings, plazas, spans);
                        if (plot == null || plot.hall().pad().deck() < minimum) continue;
                        int height = plot.hall().pad().deck();
                        BlockPos ridge = plot.hall().door().relative(plot.hall().outward().getOpposite(), 42);
                        double backing = surface.at(ridge.getX(), ridge.getZ()) - height;
                        var pad = plot.hall().pad();
                        var center = new BlockPos((pad.x0() + pad.x1()) / 2, height, (pad.z0() + pad.z1()) / 2);
                        double crest = greatHall ? minorProminence(recovery ? plot.hall().site() : center, surface) : 0;
                        double cost = plot.cost() - .24 * Math.clamp(backing, -12, 12) + .42 * Math.abs(offset) - 1.75 * crest;
                        cost -= survey.at(plot.hall().site()).buildingScore();
                        if (search == FrontageSearch.DENSE) cost += .12 * (distance - setback - 6);
                        if (cost < lowest) {
                            lowest = cost;
                            best = new ProcessionFrontage(plot, station);
                        }
                    }
                }
            }
        }
        return best;
    }

    private static @Nullable Plot processionPeakLot(StructureTemplateManager templates, Identifier id, List<Building> buildings,
                                                    List<MountainShape.Plaza> plazas, List<MountainShape.Span> spans,
                                                    List<MountainShape.Plaza> peaks, SectTerrain.Ground surface,
                                                    MountainShape.Span target, int setback, int minimum, int preferred) {
        Plot best = null;
        double lowest = Double.POSITIVE_INFINITY;
        double bearing = Math.atan2(target.dz, target.dx);
        for (var peak : peaks) {
            var center = peak.center();
            double travel = Math.sqrt(horizontalDistanceSquared(target.to, center));
            for (int side = 0; side < 12; side++) {
                double direction = bearing + side * Math.TAU / 12;
                for (int distance : new int[]{setback + 1, setback + 7, setback + 14, setback + 22}) {
                    for (int deck : new int[]{preferred, preferred + 3, preferred - 3}) {
                        var plot = surveyPlot(templates, id, center, direction, distance, surface, buildings, plazas, spans, deck);
                        if (plot == null || plot.hall().pad().deck() < minimum) continue;
                        double cost = plot.cost() + .04 * travel + .85 * Math.abs(preferred - plot.hall().pad().deck());
                        if (cost < lowest) {
                            lowest = cost;
                            best = plot;
                        }
                    }
                }
            }
        }
        return best;
    }

    // Collapse the module with the fewest remaining frontages, then propagate its footprint and access lane.
    private static void fillNeighborhood(StructureTemplateManager templates, RandomSource random, List<Building> buildings,
                                         List<MountainShape.Plaza> plazas, List<MountainShape.Span> spans, MountainShape.Plaza stop,
                                         SectTerrain.Ground surface, List<String> modules, double phase, BlockPos wind) {
        List<List<Plot>> domains = new ArrayList<>();
        for (String type : modules) {
            Identifier id = templateId(random, type);
            List<Plot> options = new ArrayList<>();
            boolean market = stop.paving() == MountainShape.Paving.OUTER_COURT;
            double bearingBase = market ? Math.round(phase / (Math.PI / 4)) * Math.PI / 4 : phase;
            for (int i = 0; i < 16; i++) {
                double bearing = bearingBase + (i % 8 + (i >= 8 && !market ? .5 : 0)) * Math.PI / 4;
                var plot = surveyPlot(templates, id, stop.center(), bearing, stop.radius() + (i < 8 ? 18 : 28),
                        surface, buildings, plazas, spans);
                if (plot == null) continue;
                var pad = plot.hall.pad();
                int x = (pad.x0() + pad.x1()) / 2, z = (pad.z0() + pad.z1()) / 2;
                int upwind = surface.at(x + wind.getX(), z + wind.getZ()) - pad.deck();
                double exposure = Math.clamp(upwind, -12, 12) * (type.equals("lodging") ? -.35 : type.equals("pavilion") ? .18 : 0);
                options.add(new Plot(plot.hall, plot.junction, plot.approach, plot.cost + exposure + random.nextDouble()));
            }
            if (!options.isEmpty()) domains.add(options);
        }
        while (!domains.isEmpty()) {
            var tightest = Collections.min(domains, Comparator.comparingInt(List::size));
            var chosen = Collections.min(tightest, Comparator.comparingDouble(Plot::cost));
            chosen.place(buildings, spans);
            domains.remove(tightest);
            for (var remaining : domains) remaining.removeIf(chosen::conflicts);
            domains.removeIf(List::isEmpty);
        }
    }

    private static int farthestEdge(Direction up, BlockPos center, MountainShape.Terrace pad) {
        return switch (up) {
            case EAST -> pad.x1() - center.getX();
            case WEST -> center.getX() - pad.x0();
            case SOUTH -> pad.z1() - center.getZ();
            case NORTH -> center.getZ() - pad.z0();
            default -> throw new IllegalArgumentException("Vertical ridge street");
        };
    }

    private static void addPass(List<MountainShape.Span> spans, List<MountainShape.Span> crossings,
                                MountainShape.Plaza from, MountainShape.Plaza to, int hand, SectTerrain.Ground surface) {
        BlockPos a = from.center(), b = to.center();
        int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
        double length = Math.hypot(dx, dz);
        record Crossing(MountainShape.Span span, double score) {}
        var options = new ArrayList<Crossing>();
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
        var gap = options.stream().sorted(Comparator.comparingDouble(Crossing::score).reversed()).limit(12).map(Crossing::span)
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

    private static List<MountainShape.Plaza> findLandings(MountainShape.Plaza from, MountainShape.Plaza to, int count,
                                                          int hand, SectTerrain.Ground surface, double phase, List<MountainShape.Plaza> peaks,
                                                          Predicate<BlockPos> dry) {
        var start = from.center();
        var end = to.center();
        int dx = end.getX() - start.getX(), dz = end.getZ() - start.getZ();
        double distance = Math.hypot(dx, dz);
        var stops = new ArrayList<MountainShape.Plaza>(count);
        for (int i = 1; i <= count; i++) {
            double t = i / (double) (count + 1);
            double bend = (i % 2 == 1 ? 1 : -.8) * hand * distance * (end.getY() - start.getY() > 75 ? .26 : .12);
            var center = new BlockPos((int) Math.round(start.getX() + t * dx - bend * dz / distance),
                    0,
                    (int) Math.round(start.getZ() + t * dz + bend * dx / distance));
            BlockPos initial = onGround(center, surface);
            center = initial;
            double best = 0;
            for (int side = 0; side < 8; side++) {
                double bearing = phase + side * Math.TAU / 8;
                var trial = onGround(initial.offset((int) Math.round(19 * Math.cos(bearing)), 0,
                        (int) Math.round(19 * Math.sin(bearing))), surface);
                if (!dry.test(trial) || peaks.stream().anyMatch(p -> p.distanceSquared(trial.getX(), trial.getZ()) < 55 * 55)) continue;
                var surveyed = ridgeProfile(trial, surface, phase);
                double score = surveyed.drop() - .4 * Math.abs(trial.getY() - initial.getY());
                if (score > best) {
                    center = trial;
                    best = score;
                }
            }
            if (i == count) center = MountainSurvey.saddle(center, start, end, surface, dry);
            Ridge profile = ridgeProfile(center, surface, phase);
            int rise = center.getY() > 7 && profile.drop() >= 3
                    ? Math.clamp(Math.min((profile.relief() + profile.drop()) / 6, end.getY() - center.getY() - 12), 0, 6) : 0;
            stops.add(new MountainShape.Plaza(center.above(rise), 5, 0, MountainShape.Paving.NONE, rise, profile.dx(), profile.dz(), 28,
                    rise > 0 ? 11 : 0));
        }
        return stops;
    }

    private static boolean dryValleyShelf(BlockPos center, int radius, SectTerrain.Ground surface, Predicate<BlockPos> dry) {
        for (int dx : new int[]{-radius, -radius / 2, 0, radius / 2, radius})
            for (int dz : new int[]{-radius, -radius / 2, 0, radius / 2, radius}) {
                var point = center.offset(dx, 0, dz);
                if (Math.abs(surface.at(point.getX(), point.getZ()) - center.getY()) > 4 || !dry.test(point)) return false;
            }
        return true;
    }

    private static BlockPos addAscent(List<MountainShape.Span> spans, MountainShape.Plaza from, MountainShape.Plaza to,
                                      List<MountainShape.Plaza> stops, int hand, SectTerrain.Ground surface) {
        var previous = from;
        for (var stop : stops) {
            addHillsideTrail(spans, previous, stop, hand * 7, surface);
            previous = stop;
        }
        int first = spans.size();
        addHillsideTrail(spans, previous, to, hand * -9, surface);
        return first == spans.size() ? previous.center().atY(0) : spans.get((first + spans.size()) / 2).from.atY(0);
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
        var direct = new ArrayList<MountainShape.Span>();
        addTrail(direct, from, to, bend, footpath ? RoadWidth.FOOTPATH : RoadWidth.MAIN);
        if (run >= 30 && direct.stream().anyMatch(span -> steepTerrain(span, surface))) {
            double offset = Math.min(33, run * .3);
            double lowest = hillsideCost(direct, surface);
            for (double turn : new double[]{offset, -offset, offset * .55, -offset * .55}) {
                var contour = new ArrayList<MountainShape.Span>();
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
        for (var span : road) {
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
        var roadWidth = footpath ? RoadWidth.FOOTPATH : RoadWidth.SWITCHBACK;
        if (clear == null && !footpath && run >= 20 && run <= 160 && climb >= 12) {
            var road = CountyRoadFallbacks.mountainSectSwitchback(from, to, surface, p -> true);
            if (road.isPresent()) {
                var line = road.get().line();
                int step = 4;
                BlockPos previous = from;
                for (int i = step; i < line.size() - 1; i += step) {
                    BlockPos point = line.get(i);
                    if (horizontalDistanceSquared(previous, point) > 0) output.add(new MountainShape.Span(previous, point, roadWidth));
                    previous = point;
                }
                if (horizontalDistanceSquared(previous, to) > 0) output.add(new MountainShape.Span(previous, to, roadWidth));
                return;
            }
        }
        int terrainClimb = Math.abs(surface.at(to.getX(), to.getZ()) - surface.at(from.getX(), from.getZ()));
        double required = Math.max(climb, terrainClimb) / .32;
        int turns = Math.clamp(2 + 2 * (int) (required / Math.max(56, run * 2)), 2, 8);
        double offsetWidth = Math.clamp(Math.max(Math.min(31, run * .32), required / (2 * turns)), footpath ? 7 : 11, 65);
        List<MountainShape.Span> best = List.of();
        double bestCost = Double.POSITIVE_INFINITY;
        int preferred = bend < 0 ? -1 : 1;
        double[] offsets = clear == null ? new double[]{0} : new double[]{0, .85};
        for (double sideOffset : offsets) {
            for (int side : new int[]{preferred, -preferred}) {
                for (double factor : new double[]{1, 1.35}) {
                    var route = new ArrayList<MountainShape.Span>();
                    BlockPos previous = from;
                    for (int turn = 1; turn <= turns; turn++) {
                        double fraction = turn / (double) (turns + 1);
                        double offset = (sideOffset + (turn % 2 == 0 ? -1 : 1)) * side * offsetWidth * factor;
                        var corner = new BlockPos((int) Math.round(from.getX() + fraction * dx - offset * dz / run),
                                (int) Math.round(Mth.lerp(fraction, from.getY(), to.getY())),
                                (int) Math.round(from.getZ() + fraction * dz + offset * dx / run));
                        addTrail(route, previous, corner, 0, roadWidth);
                        previous = corner;
                    }
                    addTrail(route, previous, to, 0, roadWidth);
                    double cost = 0;
                    for (var span : route) {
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

    private static boolean addHall(StructureTemplateManager templates, RandomSource random, List<Building> buildings,
                                   List<MountainShape.Plaza> plazas, List<MountainShape.Span> spans, MountainShape.Plaza plaza,
                                   SectTerrain.Ground surface, String template, double angle, int distance) {
        var plot = surveyPlot(templates, templateId(random, template), plaza.center(), angle, distance, surface, buildings, plazas, spans);
        if (plot == null) return false;
        plot.place(buildings, spans);
        return true;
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
                            .intersects(p.center().getX(), p.center().getZ(), p.center().getX(), p.center().getZ())) return true;
                    if (p.paving() == MountainShape.Paving.NONE) return false;
                    var front = hall.door().relative(hall.outward(), 2);
                    int dx = Math.max(0, Math.abs(front.getX() - p.center().getX()) - p.radius());
                    int dz = Math.max(0, Math.abs(front.getZ() - p.center().getZ()) - p.radius());
                    return Math.abs(front.getY() - p.center().getY()) > (dx + dz) * .5;
                });
    }

    private static Identifier templateId(RandomSource random, String type) {
        return Sect.id("mountain/" + type + "_" + (1 + random.nextInt(4)));
    }

    private static @Nullable Building building(StructureTemplateManager templates, Identifier id,
                                               BlockPos site, BlockPos junction, boolean gate) {
        var template = templates.get(id);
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
        var pad = new MountainShape.Terrace(Math.min(origin.getX(), opposite.getX()), Math.min(origin.getZ(), opposite.getZ()),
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
        for (var span : layout.shape().spans()) {
            BlockPos pos = origin.offset(span.to);
            var column = geography.sample(pos.getX(), pos.getZ());
            if (column.waterLevel() > 0 || column.island() || column.continent() == null) return Double.POSITIVE_INFINITY;
            double fill = pos.getY() - column.floor();
            if (pos.getY() + 4 > maxY) return Double.POSITIVE_INFINITY;
            cost += fill < 0 ? -2 * fill : fill;
        }
        for (var building : layout.buildings()) {
            var pad = building.pad();
            if (origin.getY() + pad.deck() + 22 > maxY) return Double.POSITIVE_INFINITY;
            for (int x : new int[]{pad.x0(), pad.x1()}) {
                for (int z : new int[]{pad.z0(), pad.z1()}) {
                    var column = geography.sample(origin.getX() + x, origin.getZ() + z);
                    if (column.waterLevel() > 0 || column.island() || column.continent() == null) return Double.POSITIVE_INFINITY;
                    double change = Math.abs(origin.getY() + pad.deck() - column.floor());
                    cost += change;
                }
            }
        }
        return cost / layout.shape().spans().size();
    }

    private static Map<BlockPos, Tile> roadTiles(MountainShape shape) {
        Map<BlockPos, Tile> tiles = new LinkedHashMap<>();
        for (var span : shape.spans()) {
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
        for (var plaza : shape.plazas()) {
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
        for (var plaza : layout.shape().plazas()) {
            int radius = plaza.paving() != MountainShape.Paving.NONE ? plaza.radius() : 0;
            for (int x = -radius; x <= radius; x++)
                for (int z = -radius; z <= radius; z++)
                    fixed.put(plaza.center().atY(0).offset(x, 0, z), plaza.center().getY());
        }
        for (var bridge : bridges)
            for (var tread : bridge.treads())
                if (!tread.bridge()) fixed.put(tread.position().atY(0), tread.position().getY());
        var lower = new HashMap<BlockPos, Integer>();
        var upper = new HashMap<BlockPos, Integer>();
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
                if (wall >= tile.y() - 1 && tile.y() - floor <= 6) max = Math.max(max, 2 * Math.min(wall + 1, floor + 6));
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
        var queue = new ArrayDeque<>(tiles.keySet());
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
        for (var bridge : bridges) {
            // The final road grade can differ from the surveyed centerline. Keep a span only if it
            // still has room for a deck and guardrails over all neighboring roads.
            boolean blocked = bridge.treads().stream().anyMatch(tread -> {
                var pos = tread.position();
                if (bridgeMouth(bridge.span(), pos)) return false;
                return Direction.Plane.HORIZONTAL.stream().anyMatch(side -> closeToGround(ground, pos.relative(side)))
                        || closeToGround(ground, pos);
            });
            if (blocked) continue;
            for (var tread : bridge.treads()) {
                var pos = tread.position();
                Tile lower = ground.get(pos.atY(0));
                if (lower != null && Math.abs(lower.y() - pos.getY()) < BRIDGE_CLEARANCE) layers.remove(pos.atY(lower.y()));
                layers.put(pos, new Tile(0, pos.getY(), tread, tread.rise() != null));
            }
        }
        return layers;
    }

    private static boolean closeToGround(Map<BlockPos, Tile> ground, BlockPos pos) {
        var tile = ground.get(pos.atY(0));
        return tile != null && Math.abs(tile.y() - pos.getY()) < BRIDGE_CLEARANCE;
    }

    private static void addGroundRailings(Layout layout, Map<BlockPos, Tile> tiles, SectTerrain.Ground ground) {
        var exits = new HashSet<BlockPos>();
        var courts = layout.shape().plazas().stream().filter(plaza -> plaza.paving() != MountainShape.Paving.NONE).toList();
        for (Building hall : layout.buildings()) {
            exits.add(hall.door().relative(hall.outward()));
            exits.add(hall.door().relative(hall.outward(), 2));
        }
        exits.add(layout.gateOutside());
        for (var entry : tiles.entrySet()) {
            BlockPos pos = entry.getKey();
            Tile tile = entry.getValue();
            if (tile.timber() != null || tile.distanceSquared() < .85 || exits.contains(pos)
                    || courts.stream().anyMatch(plaza -> plaza.paved(pos.getX() - plaza.center().getX(), pos.getZ() - plaza.center().getZ()))) continue;
            int drops = 0;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos edge = pos.relative(side);
                if (!nearby(tiles, edge, false) && pos.getY() - ground.at(edge.getX(), edge.getZ()) >= 4)
                    drops |= 1 << side.get2DDataValue();
            }
            if (drops != 0) {
                var rail = new SectStairway.Tread(pos, null, 0, false, drops, false, false, false);
                entry.setValue(new Tile(tile.distanceSquared(), tile.y(), rail, tile.lowerSlab()));
            }
        }
    }

    private static Set<BlockPos> roadLights(Layout layout, Map<BlockPos, Tile> tiles, Map<BlockPos, Direction> rises, long seed) {
        Set<BlockPos> corners = new HashSet<>();
        MountainShape.Span previous = null;
        for (var span : layout.shape().spans()) {
            if (previous != null && previous.to.equals(span.from) && previous.dx * span.dx + previous.dz * span.dz
                    < .83 * Math.hypot(previous.dx, previous.dz) * Math.hypot(span.dx, span.dz)) {
                for (int dx = -4; dx <= 4; dx++)
                    for (int dz = -4; dz <= 4; dz++) corners.add(span.from.atY(0).offset(dx, 0, dz));
            }
            previous = span;
        }
        List<BlockPos> edges = new ArrayList<>();
        for (var entry : tiles.entrySet()) {
            BlockPos pos = entry.getKey();
            var timber = entry.getValue().timber();
            if (timber != null && !timber.rail() || entry.getValue().lowerSlab()) continue;
            if (timber == null && (entry.getValue().distanceSquared() < 1.8
                    || Direction.Plane.HORIZONTAL.stream().filter(side -> nearby(tiles, pos.relative(side), false)).count() != 3)) continue;
            if (layout.shape().plazas().stream().anyMatch(p -> p.paving() != MountainShape.Paving.NONE
                    && Math.abs(pos.getX() - p.center().getX()) <= p.radius() + 3
                    && Math.abs(pos.getZ() - p.center().getZ()) <= p.radius() + 3)) continue;
            if (layout.buildings().stream().anyMatch(b -> b.pad().distance(pos.getX(), pos.getZ()) <= LANDING + 1)) continue;
            if (tiles.containsKey(pos.above(3)) || tiles.containsKey(pos.above(4)) || tiles.containsKey(pos.above(5))) continue;
            edges.add(pos);
        }
        edges.sort(Comparator.<BlockPos>comparingInt(p -> {
            var timber = tiles.get(p).timber();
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
                        if (light.distSqr(pos) < 12 * 12) { lit = true; break; }
            if (lit) continue;
            nearbyLights.computeIfAbsent(cell, ignored -> new ArrayList<>()).add(pos);
            lamps.add(pos);
        }
        return lamps;
    }

    private record Roadside(BlockPos edge, double gap) {}

    private static List<Building> waysides(StructureTemplateManager templates, Layout layout, MountainShape terrain,
                                           Map<BlockPos, Tile> tiles, Map<BlockPos, Direction> rises, Set<BlockPos> lamps,
                                           CultivationRealmPlan geography, BlockPos origin, boolean enormous, long seed, int maxY) {
        Set<BlockPos> roadColumns = new HashSet<>();
        for (BlockPos tile : tiles.keySet()) roadColumns.add(tile.atY(0));
        Set<BlockPos> reachable = reachableRoads(layout, tiles, List.of(), lamps);
        // Sample both sides of a winding trail; a single point in a chunk can fall on its inside bend.
        Map<Long, BlockPos> edges = new HashMap<>();
        for (var entry : tiles.entrySet()) {
            BlockPos edge = entry.getKey();
            if (entry.getValue().timber() != null || entry.getValue().distanceSquared() < 1
                    || rises.containsKey(edge) || entry.getValue().lowerSlab() || !reachable.contains(edge)) continue;
            if (Direction.Plane.HORIZONTAL.stream().allMatch(side -> roadColumns.contains(edge.relative(side).atY(0)))) continue;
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
        var result = new ArrayList<Building>();
        var random = RandomSource.create(seed ^ 0x639f47c98d2a850bL);
        List<String> families = new ArrayList<>();
        for (Roadside candidate : candidates) {
            BlockPos edge = candidate.edge();
            if (result.stream().anyMatch(b -> b.pad().distance(edge.getX(), edge.getZ()) < 36)) continue;
            if (families.isEmpty()) {
                families.addAll(List.of("wayside_pavilion", "tea_shelter", "stone_shrine"));
                Util.shuffle(families, random);
            }
            var id = templateId(random, families.getLast());
            var template = templates.get(id);
            if (template.isEmpty()) {
                families.removeLast();
                continue;
            }
            Vec3i dimensions = template.get().getSize();
            if (origin.getY() + edge.getY() + dimensions.getY() - 2 > maxY) continue;
            var first = Direction.from2DDataValue(random.nextInt(4));
            for (int turn = 0; turn < 4; turn++) {
                Direction side = Direction.from2DDataValue((first.get2DDataValue() + turn) % 4);
                var site = edge.relative(side, 1 + dimensions.getZ() / 2);
                var hall = building(templates, id, site, edge, false);
                if (hall == null || !hall.door().relative(hall.outward()).equals(edge)) continue;
                var pad = hall.pad();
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
                var column = terrain.sample(origin.getX() + x, origin.getZ() + z);
                if (column.waterLevel() > 0 || Math.abs(origin.getY() + pad.deck() - 2 - column.floor()) > 6)
                    return false;
            }
        return true;
    }

    private static boolean connected(Layout layout, Map<BlockPos, Tile> tiles, Set<BlockPos> lamps) {
        if (!connectedWithout(layout, tiles, List.of(), lamps)) return false;
        if (layout.crossings().isEmpty()) return true;
        var cuts = new ArrayList<>(layout.ascentCuts());
        layout.crossings().forEach(span -> cuts.add(new BlockPos(
                (span.from.getX() + span.to.getX()) / 2, 0, (span.from.getZ() + span.to.getZ()) / 2)));
        // Close one complete crossing or climb at a time. A low trail and its bridge can share the same columns.
        for (var cut : cuts)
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
        var footprints = terrain.areas();
        var shoulders = shoulderLights(terrain, tiles, lamps, geography, origin, seed);
        for (BlockPos p : shoulders) footprints.add(BoundingBox.fromCorners(p.atY(0), p.atY(0)));
        Map<ChunkPos, BoundingBox> pavingBounds = new LinkedHashMap<>();
        for (BlockPos pos : tiles.keySet()) {
            var column = pos.atY(0);
            var chunk = ChunkPos.containing(origin.offset(column));
            pavingBounds.compute(chunk, (ignored, box) -> {
                if (box == null) return BoundingBox.fromCorners(column, column);
                return box.encapsulate(column);
            });
        }
        footprints.addAll(pavingBounds.values());
        Map<ChunkPos, List<MountainPlanting>> plantings = new HashMap<>();
        for (var plant : plants) {
            var column = plant.column();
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
            var t = tile.timber();
            int connections = t == null ? -1 : t.railConnections();
            if (t != null && t.rail() && !t.bridge())
                connections |= SectRailings.connections(pos, adjacent -> nearby(tiles, adjacent, false), adjacent -> nearby(tiles, adjacent, true));
            int step = tile.lowerSlab() ? 2 : 0;
            boolean upper = t != null && t.rail() && (t.upperRail() || Direction.Plane.HORIZONTAL.stream()
                    .anyMatch(side -> hasHigherRail(pos, tiles, side)));
            var tread = t == null ? new SectStairway.Tread(deck, rise, -1, false, 0, false, false, false, false, false, null, step)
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
        var materials = CountyRoadMaterials.forPaving(context.registryAccess(), geography, root, List.of(), seed);
        paving.forEach((chunk, treads) -> {
            BlockPos relative = chunk.getMiddleBlockPosition(0).subtract(origin);
            var shape = layout.shape().in(MountainShape.area(relative.getX() - 16, relative.getZ() - 16,
                    relative.getX() + 16, relative.getZ() + 16));
            local.computeIfAbsent(owner(root, relative), ignored -> new ArrayList<>()).add(SectStairway.mountainRoadPiece(treads, worldLamps,
                    pos -> shape.shelteredRoad(pos.getX() - origin.getX(), pos.getZ() - origin.getZ())
                            || shape.gateRoad(pos.getX() - origin.getX(), pos.getZ() - origin.getZ()), materials));
        });
        List<Building> buildings = new ArrayList<>(layout.buildings());
        buildings.addAll(waysides);
        for (Building building : buildings) {
            var pad = building.pad();
            ChunkPos owner = owner(root, new BlockPos((pad.x0() + pad.x1()) / 2, 0, (pad.z0() + pad.z1()) / 2));
            var peak = layout.peaks().get(building);
            local.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(new MountainHall(context.structureTemplateManager(), building.id(),
                    origin.offset(building.origin()), building.rotation(), peak == null ? null : peak.name(), peak == null ? null : peak.school()));
        }
        Map<ChunkPos, Sector> sectors = new LinkedHashMap<>();
        List<BoundingBox> reservations = new ArrayList<>();
        areas.forEach((anchor, area) -> {
            BlockPos middle = anchor.getMiddleBlockPosition(0).subtract(origin);
            var shape = terrain.in(area);
            BlockPos locator = origin.offset(anchor.equals(root) ? layout.buildings().getFirst().site() : nearestPoint(shape, middle, area));
            var landform = new MountainLandform(origin, locator, root.pack(), area, shape, plantings.getOrDefault(anchor, List.of()));
            var pieces = new ArrayList<StructurePiece>();
            pieces.add(landform);
            pieces.addAll(local.getOrDefault(anchor, List.of()));
            sectors.put(anchor, new Sector(locator, List.copyOf(pieces)));
            reservations.add(landform.getBoundingBox());
        });
        return new Plan(sectors, reservations);
    }

    private static List<BlockPos> shoulderLights(MountainShape terrain, Map<BlockPos, Tile> tiles, Set<BlockPos> lamps,
                                                 CultivationRealmPlan geography, BlockPos origin, long seed) {
        var columns = new HashSet<BlockPos>();
        tiles.keySet().forEach(p -> columns.add(p.atY(0)));
        var candidates = new HashMap<ChunkPos, BlockPos>();
        for (var entry : tiles.entrySet()) {
            BlockPos road = entry.getKey();
            if (entry.getValue().timber() != null || terrain.courtFloor(road)) continue;
            if (Direction.Plane.HORIZONTAL.stream().allMatch(side -> columns.contains(road.relative(side).atY(0)))) continue;
            var cell = new ChunkPos(Math.floorDiv(road.getX(), 8), Math.floorDiv(road.getZ(), 8));
            candidates.merge(cell, road, (a, b) -> HashCommon.murmurHash3(seed ^ a.asLong()) < HashCommon.murmurHash3(seed ^ b.asLong()) ? a : b);
        }
        var lit = new HashMap<ChunkPos, List<BlockPos>>();
        lamps.forEach(p -> lit.computeIfAbsent(ChunkPos.containing(p), ignored -> new ArrayList<>()).add(p));
        var result = new ArrayList<BlockPos>();
        for (BlockPos road : candidates.values().stream().sorted().toList()) {
            var chunk = ChunkPos.containing(road);
            boolean nearby = false;
            for (int dx = -1; dx <= 1 && !nearby; dx++)
                for (int dz = -1; dz <= 1 && !nearby; dz++)
                    nearby = lit.getOrDefault(new ChunkPos(chunk.x() + dx, chunk.z() + dz), List.of()).stream()
                            .anyMatch(p -> p.distSqr(road) < 13 * 13);
            if (nearby) continue;
            var local = terrain.in(MountainShape.area(road.getX() - 2, road.getZ() - 2, road.getX() + 2, road.getZ() + 2));
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos column = road.relative(side).atY(0);
                if (columns.contains(column) || insidePad(local, column.getX(), column.getZ())) continue;
                var site = geography.sample(origin.getX() + column.getX(), origin.getZ() + column.getZ());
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
        var neighbor = tiles.get(pos.relative(side).above());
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
        BlockPos nearest = shape.spans().stream().map(span -> span.from)
                .filter(pos -> area.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))
                .min(Comparator.comparingDouble(pos -> pos.atY(0).distSqr(target.atY(0))))
                .orElseGet(() -> area.getCenter().atY(0));
        return nearest;
    }

    private static int region(int block) {
        return Math.floorDiv(block + SECTOR_OFFSET, SECTOR_WIDTH);
    }

    private static ChunkPos owner(ChunkPos root, BlockPos relative) {
        return new ChunkPos(root.x() + region(relative.getX()) * SECTOR_CHUNKS, root.z() + region(relative.getZ()) * SECTOR_CHUNKS);
    }

    private static boolean insidePad(MountainShape shape, int x, int z) {
        for (var pad : shape.terraces()) if (pad.contains(x, z)) return true;
        for (var plaza : shape.plazas())
            if (plaza.paving() == MountainShape.Paving.HERB_FIELD
                    && plaza.paved(x - plaza.center().getX(), z - plaza.center().getZ())) return true;
        return false;
    }

    private static boolean horizontalOverlap(BoundingBox a, BoundingBox b) {
        return a.intersects(b.minX(), b.minZ(), b.maxX(), b.maxZ());
    }
}
