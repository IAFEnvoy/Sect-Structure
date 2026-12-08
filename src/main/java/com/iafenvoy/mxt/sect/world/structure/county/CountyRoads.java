package com.iafenvoy.mxt.sect.world.structure.county;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealm;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.SectStructureSpacing;
import com.iafenvoy.mxt.sect.world.structure.placement.SectClusters.Cluster;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Predicate;

public final class CountyRoads {
    public static final int LOCAL_PLAN_VERSION = 26;
    public static final int PLAN_VERSION = LOCAL_PLAN_VERSION;
    private static final ResourceKey<Structure> COUNTY = ResourceKey.create(Registries.STRUCTURE, Sect.id("county"));
    static final ResourceKey<Structure> ROAD = ResourceKey.create(Registries.STRUCTURE, Sect.id("county_road"));
    private static final int COUNTY_SEARCH_MARGIN = 96, ROUTE_MARGIN = 448;
    private static final int GUIDE_MARGIN = 224, GATE_SELECTION_REACH = 176, GATE_APPROACH_REACH = 128;
    private static final int GATE_APPROACH_LENGTH = CityStructure.TEMPLATE_APPROACH_LENGTH + CityStructure.OUTER_APPROACH_LENGTH + 1;
    private static final int BATCH_ROADS = 4;
    private static final Cache<Key, RoadCandidates> CANDIDATES = CacheBuilder.newBuilder().maximumSize(2048).build();
    private static final Cache<Key, Settlement> COUNTIES = CacheBuilder.newBuilder().maximumSize(1024).build();

    private CountyRoads() {
    }

    private record Key(ChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state,
                       ChunkPos county) {
    }

    private record RoadCandidates(@Nullable BlockPos center, List<Connection> connections) {
        private static final RoadCandidates EMPTY = new RoadCandidates(null, List.of());

    }

    private record Network(CultivationRealm generator, RegistryAccess registries, ChunkGeneratorStructureState state,
                           Holder<Structure> county) {
        private RoadCandidates candidates(ChunkPos root) {
            return CANDIDATES.asMap().computeIfAbsent(this.key(root), ignored -> {
                if (!(this.generator instanceof CultivationRealm realm) || realm.countyRoadMaxDistance() == 0)
                    return RoadCandidates.EMPTY;
                CultivationRealmPlan geography = CultivationRealmTerrain.plan(this.state.randomState().sampler());
                CultivationRealmPlan.Site site = geography.siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
                if (site == null) return RoadCandidates.EMPTY;
                CountySiting sites = this.generator.settlements(this.registries, this.state).countySites();
                BlockPos center = sites.plannedAt(this.county, root).orElse(null);
                return center == null ? RoadCandidates.EMPTY
                        : new RoadCandidates(center, connections(this.generator, this.state, this.county, sites, geography, site, root, center));
            });
        }

        private Key key(ChunkPos root) {
            return new Key(this.generator, this.registries, this.state, root);
        }

    }

    record End(BlockPos position, Direction outward) {
        BlockPos landing() {
            return this.position.relative(this.outward, 9);
        }

        boolean faces(BlockPos approach) {
            return CountyRoadDetours.onOutwardSide(this.landing(), this.outward, approach);
        }
    }

    static Direction heading(BlockPos from, BlockPos to) {
        int x = to.getX() - from.getX(), z = to.getZ() - from.getZ();
        return Math.abs(x) >= Math.abs(z) ? (x >= 0 ? Direction.EAST : Direction.WEST)
                : (z >= 0 ? Direction.SOUTH : Direction.NORTH);
    }

    private record Settlement(List<BoundingBox> occupied, List<End> exits) {
        private static final Settlement EMPTY = new Settlement(List.of(), List.of());
    }

    private record Ends(End start, End finish) {
    }

    public record Edge(long first, long second) {
        public static Edge between(long source, long destination) {
            return source <= destination ? new Edge(source, destination) : new Edge(destination, source);
        }
    }

    private static final Comparator<Edge> EDGE_ORDER = Comparator.comparingLong(Edge::first).thenComparingLong(Edge::second);

    public record Link(long county, long destination, List<AtlasRoadSegment> segments) {
    }

    static @Nullable End localGate(Structure.GenerationContext context, ChunkGeneratorStructureState state,
                                   long root, List<BlockPos> guide) {
        List<End> exits = settlement(contextAt(context, ChunkPos.unpack(root)), state).exits();
        return exits.isEmpty() ? null : nearestGate(exits, approachPoint(guide, guide.getFirst()));
    }

    static List<BoundingBox> localReservations(Structure.GenerationContext context, ChunkGeneratorStructureState state,
                                               CultivationRealmPlan.Site site, BoundingBox area, Holder<Structure> county,
                                               @Nullable ChunkPos village) {
        List<BoundingBox> obstacles = new ArrayList<>(SectStructureSpacing.roadObstacles(context, state, area, village));
        obstacles.addAll(LargeSectStructure.roadReservations(context, area));
        var sites = ((CultivationRealm) context.chunkGenerator()).settlements(context.registryAccess(), state).countySites();
        int reach = Math.max(area.getXSpan(), area.getZSpan()) / 2 + COUNTY_SEARCH_MARGIN + 32;
        for (var entry : sites.nearby(county, site, area.getCenter(), reach)) {
            BlockPos center = entry.getValue();
            if (!area.intersects(center.getX() - COUNTY_SEARCH_MARGIN, center.getZ() - COUNTY_SEARCH_MARGIN,
                    center.getX() + COUNTY_SEARCH_MARGIN, center.getZ() + COUNTY_SEARCH_MARGIN)) continue;
            obstacles.addAll(settlement(contextAt(context, ChunkPos.unpack(entry.getKey())), state).occupied());
        }
        return obstacles;
    }

    static @Nullable Holder<Structure> county(RegistryAccess registries) {
        return registries.lookupOrThrow(Registries.STRUCTURE).get(COUNTY).orElse(null);
    }

    static List<ChunkPos> villageRoots(RegistryAccess registries, ChunkGeneratorStructureState state, ChunkPos chunk) {
        var villages = registries.lookupOrThrow(Registries.STRUCTURE_SET).get(BuiltinStructureSets.VILLAGES);
        if (villages.isEmpty() || !state.possibleStructureSets().contains(villages.get())
                || !(villages.get().value().placement() instanceof RandomSpreadStructurePlacement grid)) return List.of();
        return roots(grid, state, chunk, CountyVillagePaths.MAX_LENGTH + CountyVillagePaths.VILLAGE_REACH).stream()
                .sorted(Comparator.comparingLong(ChunkPos::pack)).toList();
    }

    private record Connection(ChunkPos destination, BlockPos center, List<List<BlockPos>> approaches,
                              List<Cluster> interiors, List<BoundingBox> reservations, int waterCost) {
        boolean avoidsStructures(List<BlockPos> path) {
            return avoidsInteriors(path, this.interiors) && avoidsCountyBounds(path, this.reservations);
        }

        BlockPos sourceCenter() {
            return this.approaches.getFirst().getFirst();
        }
    }

    static boolean intersects(BlockPos from, BlockPos to, int minX, int minZ, int maxX, int maxZ) {
        int x = from.getX(), z = from.getZ(), dx = to.getX() - x, dz = to.getZ() - z;
        if (Math.max(x, to.getX()) < minX || Math.min(x, to.getX()) > maxX
                || Math.max(z, to.getZ()) < minZ || Math.min(z, to.getZ()) > maxZ) return false;
        if (dx == 0 || dz == 0) return true;
        double xEntry = ((dx > 0 ? minX : maxX) - x) / (double) dx;
        double xExit = ((dx > 0 ? maxX : minX) - x) / (double) dx;
        double zEntry = ((dz > 0 ? minZ : maxZ) - z) / (double) dz;
        double zExit = ((dz > 0 ? maxZ : minZ) - z) / (double) dz;
        return Math.max(xEntry, zEntry) <= Math.min(xExit, zExit);
    }

    public record Preview(Map<Long, BlockPos> counties, Map<Edge, Link> roads) {
        public static final Preview EMPTY = new Preview(Map.of(), Map.of());
    }

    public static Preview preview(CultivationRealm generator, RegistryAccess registries, ChunkGeneratorStructureState state,
                                  LevelHeightAccessor height, StructureTemplateManager templates,
                                  CultivationRealmPlan geography, CultivationRealmPlan.Site site) {
        Holder.Reference<Structure> county = registries.lookupOrThrow(Registries.STRUCTURE).get(COUNTY).orElse(null);
        if (county == null || !(county.value() instanceof CityStructure city)) return Preview.EMPTY;
        CountySiting sites = new CountySiting(registries, state, generator.getBiomeSource(),
                new SectForecast(registries, state, generator.getBiomeSource()), geography);
        Map<Long, BlockPos> predicted = sites.survey(county, site);
        if (generator.countyRoadMaxDistance() == 0
                || registries.lookupOrThrow(Registries.STRUCTURE).get(ROAD).isEmpty())
            return new Preview(predicted, Map.of());
        Map<Edge, Link> roads = new HashMap<>();
        Map<Long, List<End>> gates = new HashMap<>();
        for (Map.Entry<Long, BlockPos> entry : List.copyOf(predicted.entrySet())) {
            ChunkPos root = ChunkPos.unpack(entry.getKey());
            for (Connection connection : connections(generator, state, county, sites, geography, site, root, entry.getValue())) {
                long destination = connection.destination().pack();
                List<End> from = gates.computeIfAbsent(root.pack(), ignored -> forecastGates(city, generator, registries, state,
                        height, templates, root, entry.getValue()));
                List<End> to = gates.computeIfAbsent(destination, ignored -> forecastGates(city, generator, registries, state,
                        height, templates, connection.destination(), connection.center()));
                previewTrace(from, to, connection, geography).ifPresent(segments ->
                        roads.put(Edge.between(root.pack(), destination), new Link(root.pack(), destination, segments)));
            }
        }
        return new Preview(predicted, Map.copyOf(roads));
    }

    private static List<Connection> connections(CultivationRealm generator, ChunkGeneratorStructureState state, Holder<Structure> county,
                                                CountySiting sites, CultivationRealmPlan geography,
                                                CultivationRealmPlan.Site site, ChunkPos root, BlockPos from) {
        long seed = state.getLevelSeed();
        long priority = HashCommon.murmurHash3(root.pack() ^ seed);
        int limit = generator.countyRoadCandidateLimit(), distance = generator.countyRoadMaxDistance();
        ArrayList<Connection> result = new ArrayList<>(limit);
        List<CountyBelts.Site> ring = sites.ringNeighbors(county, site, root);
        for (CountyBelts.Site next : ring) {
            if (result.size() >= limit) break;
            long other = HashCommon.murmurHash3(next.root() ^ seed);
            if (!ownsEdge(root.pack(), priority, next.root(), other)
                    || from.atY(0).distSqr(next.center().atY(0)) > (double) distance * distance) continue;
            Connection connection = connection(county, sites, site, geography, root, from, next.center(), ChunkPos.unpack(next.root()),
                    next.cluster(), HashCommon.murmurHash3(priority ^ Long.rotateLeft(other, 32)));
            if (connection != null) result.add(connection);
        }
        List<NearbyCounty> nearby = nearbyCounties(county, sites, site, root, from, distance);
        for (NearbyCounty candidate : nearby) {
            if (result.size() >= limit) break;
            ChunkPos neighbor = candidate.root();
            long other = HashCommon.murmurHash3(neighbor.pack() ^ seed);
            if (!ownsEdge(root.pack(), priority, neighbor.pack(), other) || ring.stream().anyMatch(next -> next.root() == neighbor.pack()))
                continue;
            BlockPos to = candidate.center();
            double span = candidate.distanceSquared();
            // Keep the local connectors whose endpoints do not have a substantially closer common neighbour.
            if (nearby.stream().anyMatch(entry -> entry.distanceSquared() < span * .88
                    && entry.center().atY(0).distSqr(to.atY(0)) < span * .88)) continue;
            Connection connection = connection(county, sites, site, geography, root, from, to, neighbor, null,
                    HashCommon.murmurHash3(priority ^ Long.rotateLeft(other, 32)));
            if (connection != null) result.add(connection);
        }
        return result;
    }

    private static boolean ownsEdge(long root, long priority, long otherRoot, long otherPriority) {
        return Long.compareUnsigned(priority, otherPriority) < 0 || priority == otherPriority && root < otherRoot;
    }

    private static @Nullable Connection connection(Holder<Structure> county, CountySiting sites, CultivationRealmPlan.Site site,
                                                   CultivationRealmPlan geography, ChunkPos root, BlockPos from, BlockPos to,
                                                   ChunkPos destination, @Nullable Cluster ring, long seed) {
        BoundingBox area = BoundingBox.fromCorners(from, to).inflatedBy(ROUTE_MARGIN, 0, ROUTE_MARGIN);
        List<Cluster> interiors = sites.clusters(site).near(area.inflatedBy(GUIDE_MARGIN, 0, GUIDE_MARGIN));
        int reach = Math.max(area.getXSpan(), area.getZSpan()) / 2 + COUNTY_SEARCH_MARGIN;
        List<BoundingBox> reservations = sites.nearby(county, site, area.getCenter(), reach).stream()
                .filter(entry -> entry.getKey() != root.pack() && entry.getKey() != destination.pack())
                .map(entry -> entry.getValue().atY(0))
                .filter(center -> area.intersects(center.getX() - 64, center.getZ() - 64, center.getX() + 64, center.getZ() + 64))
                .map(center -> BoundingBox.fromCorners(center.offset(-64, 0, -64), center.offset(64, 0, 64))).toList();
        return approaches(from.atY(0), to.atY(0), geography, seed, ring, interiors, reservations, area, destination, to);
    }

    private record NearbyCounty(ChunkPos root, BlockPos center, double distanceSquared) {
    }

    private static List<NearbyCounty> nearbyCounties(Holder<Structure> county, CountySiting sites, CultivationRealmPlan.Site site,
                                                     ChunkPos root, BlockPos center, int limit) {
        List<NearbyCounty> result = new ArrayList<>();
        for (Map.Entry<Long, BlockPos> entry : sites.nearby(county, site, center, limit)) {
            if (entry.getKey() == root.pack()) continue;
            BlockPos pos = entry.getValue();
            double distance = center.atY(0).distSqr(pos.atY(0));
            if (distance > 0 && distance <= (double) limit * limit)
                result.add(new NearbyCounty(ChunkPos.unpack(entry.getKey()), pos, distance));
        }
        result.sort(Comparator.comparingDouble(NearbyCounty::distanceSquared).thenComparingLong(entry -> entry.root().pack()));
        return result;
    }

    private static List<End> forecastGates(CityStructure county, CultivationRealm generator, RegistryAccess registries,
                                           ChunkGeneratorStructureState state, LevelHeightAccessor height,
                                           StructureTemplateManager templates, ChunkPos root, BlockPos center) {
        Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(),
                state.randomState(), templates, state.getLevelSeed(), root, height, county.biomes()::contains);
        return county.forecastGates(context, center).stream().map(socket -> {
            Direction direction = CityStructure.facing(socket);
            return new End(socket.info().pos().atY(0).relative(direction, GATE_APPROACH_LENGTH), direction);
        }).toList();
    }

    private static Optional<List<AtlasRoadSegment>> previewTrace(List<End> from, List<End> to, Connection connection,
                                                                 CultivationRealmPlan geography) {
        return gatePaths(from, to, connection, geography, _ -> true).stream().findFirst()
                .map(option -> traceToCountyGates(trace(option.path())));
    }

    public static List<AtlasRoadSegment> traceToCountyGates(List<AtlasRoadSegment> trace) {
        if (trace.isEmpty()) return trace;
        AtlasRoadSegment first = trace.getFirst(), last = trace.getLast();
        ArrayList<AtlasRoadSegment> result = new ArrayList<>(trace);
        int x = Integer.compare(first.toX(), first.fromX()), z = Integer.compare(first.toZ(), first.fromZ());
        if (x == 0 || z == 0) result.set(0, new AtlasRoadSegment(first.fromX() - x * GATE_APPROACH_LENGTH,
                first.fromZ() - z * GATE_APPROACH_LENGTH, first.toX(), first.toZ()));
        x = Integer.compare(last.toX(), last.fromX());
        z = Integer.compare(last.toZ(), last.fromZ());
        AtlasRoadSegment end = result.getLast();
        if (x == 0 || z == 0) result.set(result.size() - 1, new AtlasRoadSegment(end.fromX(), end.fromZ(),
                end.toX() + x * GATE_APPROACH_LENGTH, end.toZ() + z * GATE_APPROACH_LENGTH));
        return List.copyOf(result);
    }

    private static @Nullable Connection approaches(BlockPos from, BlockPos to, CultivationRealmPlan geography, long seed,
                                                   @Nullable Cluster ring, List<Cluster> interiors, List<BoundingBox> reservations, BoundingBox area,
                                                   ChunkPos destination, BlockPos center) {
        ArrayList<@NotNull @Unmodifiable List<BlockPos>> candidates = new ArrayList<>(List.of(bendLine(from, to, seed, 1), bendLine(from, to, seed, -1),
                bendLine(from, to, seed, 0.55), bendLine(from, to, seed, -0.55), List.of(from, to)));
        if (CountyRoadCurves.distance(from, to) >= 900) {
            candidates.add(bendLine(from, to, seed, 1.75));
            candidates.add(bendLine(from, to, seed, -1.75));
        }
        if (ring != null) {
            candidates.addFirst(alongBelt(from, to, ring, 100));
            candidates.addFirst(alongBelt(from, to, ring, 150));
        }
        candidates.removeIf(path -> !CountyRoadCurves.gentle(path) || !CountyRoadCurves.reasonable(path)
                || path.stream().anyMatch(pos -> !area.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))
                || !avoidsInteriors(path, interiors) || !avoidsCountyBounds(path, reservations));
        Map<List<BlockPos>, ApproachCost> costs = new HashMap<>();
        for (List<BlockPos> path : candidates) costs.put(path, approachCost(path, geography));
        ApproachCost best = costs.values().stream().min(Comparator.comparingDouble(ApproachCost::total)).orElse(null);
        if (best == null || best.water() > 0 || best.altitude() > CountyRoadCurves.distance(from, to) * .35) {
            List<List<BlockPos>> detours = new ArrayList<>();
            if (CountyRoadCurves.distance(from, to) >= 512) {
                detours.add(cardinalBend(from, to));
                detours.add(cardinalBend(to, from).reversed());
            }
            for (double offset : new double[]{3, -3, 5, -5}) {
                detours.add(bendLine(from, to, seed, offset));
                if (CountyRoadCurves.distance(from, to) >= 512) {
                    detours.add(singleBend(from, to, .35, offset * 64));
                    detours.add(singleBend(from, to, .60, offset * 64));
                }
            }
            for (List<BlockPos> path : detours) {
                if (!CountyRoadCurves.gentle(path) || !CountyRoadCurves.reasonable(path)
                        || path.stream().anyMatch(pos -> !area.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()))
                        || !avoidsInteriors(path, interiors)
                        || !avoidsCountyBounds(path, reservations))
                    continue;
                ApproachCost cost = approachCost(path, geography);
                if (best != null && cost.total() >= best.total()) continue;
                best = cost;
                costs.put(path, cost);
                candidates.add(path);
                if (cost.water() == 0 && cost.altitude() == 0) break;
            }
        }
        candidates.sort(Comparator.comparingDouble(path -> costs.get(path).total()));
        return candidates.isEmpty() ? null : new Connection(destination, center, List.copyOf(candidates), interiors, reservations,
                costs.get(candidates.getFirst()).water());
    }

    private static List<BlockPos> alongBelt(BlockPos from, BlockPos to, Cluster ring, int clearance) {
        double start = ring.angle(from), finish = ring.angle(to);
        double turn = Math.IEEEremainder(finish - start, Math.TAU);
        int turns = Math.max(2, (int) Math.ceil(Math.abs(turn) / .28));
        BlockPos center = ring.center();
        double startRadius = Math.hypot(from.getX() - center.getX(), from.getZ() - center.getZ());
        double endRadius = Math.hypot(to.getX() - center.getX(), to.getZ() - center.getZ());
        List<BlockPos> points = new ArrayList<>(turns + 1);
        points.add(from);
        for (int i = 1; i < turns; i++) {
            double t = i / (double) turns;
            double radius = Math.max(ring.interiorRadius() + clearance, Math.min(ring.beltRadius(), startRadius + t * (endRadius - startRadius)));
            double angle = start + t * turn;
            points.add(center.offset((int) Math.round(Math.cos(angle) * radius), -center.getY(),
                    (int) Math.round(Math.sin(angle) * radius)));
        }
        points.add(to);
        return List.copyOf(points);
    }

    private static boolean avoidsInteriors(List<BlockPos> path, List<Cluster> interiors) {
        for (int i = 1; i < path.size(); i++)
            for (Cluster cluster : interiors)
                if (cluster.crosses(path.get(i - 1), path.get(i))) return false;
        return true;
    }

    private static boolean avoidsCountyBounds(List<BlockPos> path, List<BoundingBox> reservations) {
        for (int i = 1; i < path.size(); i++) {
            for (BoundingBox box : reservations) {
                if (intersects(path.get(i - 1), path.get(i), box.minX(), box.minZ(), box.maxX(), box.maxZ())) return false;
            }
        }
        return true;
    }

    private static List<BlockPos> bendLine(BlockPos from, BlockPos to, long seed, double scale) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double length = Math.hypot(dx, dz);
        int bends = Math.clamp((int) length / 280, 2, 4);
        double amplitude = Math.clamp(length * 0.07, 20.0, 76.0);
        RandomSource random = RandomSource.create(seed);
        List<BlockPos> path = new ArrayList<>(bends + 2);
        path.add(from);
        for (int i = 1; i <= bends; i++) {
            double progress = (i + (random.nextDouble() - 0.5) * 0.44) / (bends + 1);
            double shift = Math.sin(Math.PI * progress) * (0.60 + 0.4 * random.nextDouble()) * amplitude * scale;
            path.add(from.offset((int) Math.round(dx * progress - dz / length * shift), 0,
                    (int) Math.round(dz * progress + dx / length * shift)));
        }
        path.add(to);
        return List.copyOf(path);
    }

    private static List<BlockPos> singleBend(BlockPos from, BlockPos to, double progress, double shift) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double length = Math.hypot(dx, dz);
        return List.of(from, from.offset((int) Math.round(dx * progress - dz / length * shift), 0,
                (int) Math.round(dz * progress + dx / length * shift)), to);
    }

    private static List<BlockPos> cardinalBend(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        BlockPos bend = Math.abs(dx) > Math.abs(dz) ? from.offset((int) Math.round(dx * .66), 0, 0)
                : from.offset(0, 0, (int) Math.round(dz * .66));
        return List.of(from, bend, to);
    }

    private record ApproachCost(int water, double altitude) {
        double total() {
            return this.water + this.altitude;
        }
    }

    private static ApproachCost approachCost(List<BlockPos> path, CultivationRealmPlan geography) {
        int wet = 0;
        double span = 0, altitude = 0;
        BlockPos first = path.getFirst(), last = path.getLast();
        double reference = Math.max(geography.sample(first.getX(), first.getZ()).floor(),
                geography.sample(last.getX(), last.getZ()).floor());
        for (int leg = 1; leg < path.size(); leg++) {
            BlockPos from = path.get(leg - 1), to = path.get(leg);
            int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
            double length = Math.hypot(dx, dz);
            int samples = Math.max(1, Math.ceilDiv((int) Math.ceil(length), 8));
            for (int i = 0; i < samples; i++) {
                double progress = (i + 0.5) / samples;
                int x = from.getX() + (int) Math.round(dx * progress), z = from.getZ() + (int) Math.round(dz * progress);
                CultivationRealmPlan.Column column = geography.sample(x, z);
                if (CountySiting.dry(column)) {
                    span = 0;
                    altitude += length / samples * CountyRoadContours.heightCost(column.floor(), reference);
                } else {
                    if (span == 0) wet += CountyRoadDetours.BRIDGE_START_COST;
                    wet += (int) Math.ceil(length / samples) * CountyRoadDetours.BRIDGE_ROW_COST;
                    span += length / samples;
                    if (span > SectStairway.MAX_COUNTY_BRIDGE_LENGTH + 16)
                        return new ApproachCost(Integer.MAX_VALUE, 0);
                }
            }
        }
        return new ApproachCost(wet, altitude);
    }

    private record BatchPair(Candidate first, Candidate second, double alignment) {
    }

    private static List<AtlasRoadSegment> trace(List<BlockPos> turns) {
        List<AtlasRoadSegment> roads = new ArrayList<>();
        for (int i = 1; i < turns.size(); i++) {
            BlockPos from = turns.get(i - 1).atY(0), to = turns.get(i).atY(0);
            if (!from.equals(to)) roads.add(AtlasRoadSegment.between(from, to));
        }
        return List.copyOf(roads);
    }

    public static boolean isCountyCandidate(RegistryAccess registries, ChunkGeneratorStructureState state, ChunkPos root) {
        Optional<Holder.Reference<Structure>> county = registries.lookupOrThrow(Registries.STRUCTURE).get(COUNTY);
        return county.isPresent() && state.getPlacementsForStructure(county.get()).stream()
                .anyMatch(grid -> grid.isStructureChunk(state, root.x(), root.z()));
    }

    private record Candidate(ChunkPos root, BlockPos center, Connection connection) {
        Edge edge() {
            return Edge.between(this.root.pack(), this.connection.destination().pack());
        }

        long planningArea() {
            int x = (this.center.getX() + this.connection.center().getX()) / 2;
            int z = (this.center.getZ() + this.connection.center().getZ()) / 2;
            return ChunkPos.pack(x >> 11, z >> 11);
        }

        double commonApproach(Candidate other) {
            if (this.edge().first() == other.edge().first() || this.edge().first() == other.edge().second())
                return this.approachAt(other, this.edge().first());
            if (this.edge().second() == other.edge().first() || this.edge().second() == other.edge().second())
                return this.approachAt(other, this.edge().second());
            return -1;
        }

        private double approachAt(Candidate other, long county) {
            BlockPos a = this.awayFrom(county), b = other.awayFrom(county);
            double lengths = Math.hypot(a.getX(), a.getZ()) * Math.hypot(b.getX(), b.getZ());
            return lengths == 0 ? -1 : ((double) a.getX() * b.getX() + (double) a.getZ() * b.getZ()) / lengths;
        }

        private BlockPos awayFrom(long county) {
            return this.root.pack() == county ? this.connection.center().subtract(this.center)
                    : this.center.subtract(this.connection.center());
        }

        double distance(BlockPos priority) {
            BlockPos a = this.center, b = this.connection.center();
            double dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
            List<BlockPos> path = this.connection.approaches().getFirst();
            double nearest = Double.POSITIVE_INFINITY;
            for (int i = 1; i < path.size(); i++) {
                BlockPos from = path.get(i - 1), to = path.get(i);
                double legX = to.getX() - from.getX(), legZ = to.getZ() - from.getZ();
                double x = priority.getX() - from.getX(), z = priority.getZ() - from.getZ();
                double length = legX * legX + legZ * legZ;
                double t = length == 0 ? 0 : Math.clamp((x * legX + z * legZ) / length, 0, 1);
                double offsetX = x - t * legX, offsetZ = z - t * legZ;
                nearest = Math.min(nearest, offsetX * offsetX + offsetZ * offsetZ);
            }
            return Math.sqrt(nearest) + Math.hypot(dx, dz) * .045;
        }
    }

    private record Batch(List<Link> forecasts) {
        Batch(Network network, List<Candidate> candidates) {
            this(forecast(network, candidates));
        }

        private static List<Link> forecast(Network network, List<Candidate> roads) {
            CultivationRealmPlan geography = CultivationRealmTerrain.plan(network.state().randomState().sampler());
            List<Candidate> trunks = new ArrayList<>();
            List<Link> links = new ArrayList<>();
            for (Candidate road : roads.stream().sorted(Comparator.comparingInt((Candidate candidate) -> candidate.connection().waterCost())
                    .thenComparingDouble(candidate -> candidate.center().distSqr(candidate.connection().center()))
                    .thenComparing(Candidate::edge, EDGE_ORDER)).toList()) {
                List<BlockPos> raw = road.connection().approaches().getFirst();
                List<BlockPos> path = raw;
                for (Candidate trunk : trunks) {
                    if (road.commonApproach(trunk) < Math.cos(Math.PI / 4)) continue;
                    long county = road.edge().first() == trunk.edge().first() || road.edge().first() == trunk.edge().second()
                            ? road.edge().first() : road.edge().second();
                    boolean reverse = road.root().pack() != county;
                    List<BlockPos> main = trunk.connection().approaches().getFirst();
                    Optional<List<BlockPos>> joined = CountyRoadMerge.forecast(reverse ? raw.reversed() : raw,
                            trunk.root().pack() == county ? main : main.reversed(), road.connection().waterCost(),
                            points -> road.connection().avoidsStructures(points)
                                    ? approachCost(points, geography).water() : Integer.MAX_VALUE);
                    if (joined.isEmpty()) continue;
                    path = reverse ? joined.get().reversed() : joined.get();
                    break;
                }
                if (path == raw) trunks.add(road);
                links.add(new Link(road.root().pack(), road.connection().destination().pack(), trace(path)));
            }
            return List.copyOf(links);
        }
    }

    static Preview roadForecast(CultivationRealm generator, RegistryAccess registries, ChunkGeneratorStructureState state,
                                CultivationRealmPlan.Site site) {
        Holder.Reference<Structure> holder = registries.lookupOrThrow(Registries.STRUCTURE).get(COUNTY).orElse(null);
        if (holder == null) return Preview.EMPTY;
        Map<Long, BlockPos> centers = generator.settlements(registries, state).countySites().survey(holder, site);
        if (generator.countyRoadMaxDistance() == 0 || registries.lookupOrThrow(Registries.STRUCTURE).get(ROAD).isEmpty())
            return new Preview(centers, Map.of());
        Network network = new Network(generator, registries, state, holder);
        List<Candidate> all = new ArrayList<>();
        for (long root : centers.keySet()) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            ChunkPos pos = ChunkPos.unpack(root);
            RoadCandidates candidates = network.candidates(pos);
            if (candidates.center() == null) continue;
            for (Connection connection : candidates.connections())
                all.add(new Candidate(pos, candidates.center(), connection));
        }
        all.sort(Comparator.comparing(Candidate::edge, EDGE_ORDER));
        Map<Long, List<Candidate>> byCounty = new HashMap<>(), byArea = new HashMap<>();
        for (Candidate road : all) {
            byCounty.computeIfAbsent(road.edge().first(), _ -> new ArrayList<>()).add(road);
            byCounty.computeIfAbsent(road.edge().second(), _ -> new ArrayList<>()).add(road);
            byArea.computeIfAbsent(road.planningArea(), _ -> new ArrayList<>()).add(road);
        }
        Map<Edge, Link> links = new LinkedHashMap<>();
        for (Batch group : groupBatches(network, all, byCounty, byArea)) {
            for (Link link : group.forecasts()) links.put(Edge.between(link.county(), link.destination()), link);
        }
        return new Preview(centers, Collections.unmodifiableMap(links));
    }

    private static List<Batch> groupBatches(Network network, List<Candidate> all, Map<Long, List<Candidate>> byCounty,
                                            Map<Long, List<Candidate>> byArea) {
        List<Batch> batches = new ArrayList<>();
        Set<Candidate> remaining = new HashSet<>(all);
        List<BatchPair> pairs = new ArrayList<>();
        for (List<Candidate> roads : byCounty.values()) {
            for (int i = 0; i < roads.size(); i++)
                for (int j = i + 1; j < roads.size(); j++) {
                    Candidate first = roads.get(i);
                    Candidate second = roads.get(j);
                    double alignment = first.commonApproach(second);
                    if (alignment >= .45) pairs.add(new BatchPair(first, second, alignment));
                }
        }
        pairs.sort(Comparator.comparingDouble(BatchPair::alignment).reversed()
                .thenComparing(pair -> pair.first().edge(), EDGE_ORDER).thenComparing(pair -> pair.second().edge(), EDGE_ORDER));
        Map<Candidate, List<Candidate>> groups = new HashMap<>();
        for (BatchPair pair : pairs) {
            List<Candidate> first = groups.getOrDefault(pair.first(), List.of(pair.first()));
            List<Candidate> second = groups.getOrDefault(pair.second(), List.of(pair.second()));
            if (first == second || first.size() + second.size() > BATCH_ROADS) continue;
            ArrayList<Candidate> combined = new ArrayList<>(first);
            combined.addAll(second);
            for (Candidate road : combined) groups.put(road, combined);
        }
        for (Candidate first : all) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            List<Candidate> group = groups.get(first);
            if (group == null || !remaining.contains(first)) continue;
            remaining.removeAll(group);
            batches.add(new Batch(network, group.stream().sorted(Comparator.comparing(Candidate::edge, EDGE_ORDER)).toList()));
        }
        for (Candidate first : all) {
            if (!remaining.remove(first)) continue;
            Candidate neighbor = byArea.get(first.planningArea()).stream().filter(remaining::contains)
                    .min(Comparator.comparingDouble((Candidate road) -> road.distance(first.center())).thenComparing(Candidate::edge, EDGE_ORDER))
                    .orElse(null);
            if (neighbor != null) remaining.remove(neighbor);
            batches.add(new Batch(network, neighbor == null ? List.of(first) : List.of(first, neighbor)));
        }
        return batches;
    }

    static Structure.GenerationContext contextAt(Structure.GenerationContext source, ChunkPos root) {
        return new Structure.GenerationContext(source.registryAccess(), source.chunkGenerator(), source.biomeSource(),
                source.randomState(), source.structureTemplateManager(), source.seed(), root, source.heightAccessor(), source.validBiome());
    }

    private record GatePath(Ends ends, List<BlockPos> path, double score) {
    }

    private static List<GatePath> gatePaths(List<End> from, List<End> to, Connection connection,
                                            CultivationRealmPlan geography, Predicate<BlockPos> allowed) {
        if (from.isEmpty() || to.isEmpty()) return List.of();
        List<GatePath> paths = new ArrayList<>();
        for (List<BlockPos> approach : connection.approaches()) {
            Ends gates = nearestEnds(from, to, approach);
            List<BlockPos> path = joinGates(gates, approach);
            if (!usesNearestGates(gates, path, from, to, connection) || !avoidsInteriors(path, connection.interiors()))
                continue;
            double score = CountyRoadDetours.score(path, geography, allowed);
            if (approach.size() == 2) score += 24;
            if (Double.isFinite(score)) paths.add(new GatePath(gates, path, score));
        }
        paths.sort(Comparator.comparingDouble(GatePath::score));
        return List.copyOf(paths);
    }

    private static Ends nearestEnds(List<End> from, List<End> to, List<BlockPos> approach) {
        return new Ends(nearestGate(from, approachPoint(approach, approach.getFirst())),
                nearestGate(to, approachPoint(approach.reversed(), approach.getLast())));
    }

    private static boolean usesNearestGates(Ends ends, List<BlockPos> path, List<End> from, List<End> to, Connection connection) {
        if (path.size() < 2) return false;
        return nearestGate(from, approachPoint(path, connection.sourceCenter())).equals(ends.start())
                && nearestGate(to, approachPoint(path.reversed(), connection.center())).equals(ends.finish())
                && avoidsOtherGateEntrances(path, connection.sourceCenter(), from, ends.start())
                && avoidsOtherGateEntrances(path, connection.center(), to, ends.finish());
    }

    private static boolean avoidsOtherGateEntrances(List<BlockPos> path, BlockPos center, List<End> gates, End gate) {
        if (gates.size() == 1) return true;
        int radius = GATE_APPROACH_REACH;
        for (int i = 1; i < path.size(); i++) {
            BlockPos start = path.get(i - 1), end = path.get(i);
            if (!intersects(start, end, center.getX() - radius, center.getZ() - radius,
                    center.getX() + radius, center.getZ() + radius)) continue;
            int dx = end.getX() - start.getX(), dz = end.getZ() - start.getZ();
            int steps = Math.max(1, Math.ceilDiv(Math.max(Math.abs(dx), Math.abs(dz)), 8));
            for (int step = 0; step <= steps; step++) {
                BlockPos point = start.offset((int) Math.round(dx * (double) step / steps), 0,
                        (int) Math.round(dz * (double) step / steps));
                End closest = nearestGate(gates, point);
                if (!closest.equals(gate) && closest.position().atY(0).distSqr(point.atY(0)) <= 32 * 32) return false;
            }
        }
        return true;
    }

    private static End nearestGate(List<End> gates, BlockPos approach) {
        return gates.stream().min(Comparator.comparingDouble((End end) -> end.position().atY(0).distSqr(approach.atY(0)))
                .thenComparing(end -> end.position().atY(0))).orElseThrow();
    }

    private static boolean gateSide(BlockPos pos, BlockPos center, List<End> gates, End end) {
        return pos.atY(0).distSqr(center.atY(0)) > GATE_SELECTION_REACH * GATE_SELECTION_REACH
                || nearestGate(gates, pos).equals(end);
    }

    private static BlockPos approachPoint(List<BlockPos> path, BlockPos center) {
        BlockPos origin = center.atY(0);
        int radiusSquared = GATE_SELECTION_REACH * GATE_SELECTION_REACH;
        for (int i = 1; i < path.size(); i++) {
            BlockPos start = path.get(i - 1), end = path.get(i);
            if (origin.distSqr(end.atY(0)) < radiusSquared) continue;
            double dx = end.getX() - start.getX(), dz = end.getZ() - start.getZ();
            double x = start.getX() - origin.getX(), z = start.getZ() - origin.getZ();
            double lengthSquared = dx * dx + dz * dz;
            if (lengthSquared == 0 || x * x + z * z >= radiusSquared) return start;
            double dot = x * dx + z * dz;
            double t = (Math.sqrt(dot * dot + lengthSquared * (radiusSquared - x * x - z * z)) - dot) / lengthSquared;
            return start.offset((int) Math.round(dx * t), 0, (int) Math.round(dz * t));
        }
        return path.getLast();
    }

    private static List<BlockPos> joinGates(Ends ends, List<BlockPos> approach) {
        BlockPos from = ends.start().position(), to = ends.finish().position();
        List<BlockPos> waypoints = approach.size() == 2
                ? List.of(new BlockPos((from.getX() + to.getX()) / 2, 0, (from.getZ() + to.getZ()) / 2))
                : approach.subList(1, approach.size() - 1);
        List<BlockPos> path = new ArrayList<>(approach.size() + 4);
        path.add(from);
        path.add(ends.start().landing());
        if (!ends.start().faces(waypoints.getFirst())) path.add(gateShoulder(ends.start(), waypoints.getFirst()));
        path.addAll(waypoints);
        if (!ends.finish().faces(waypoints.getLast())) path.add(gateShoulder(ends.finish(), waypoints.getLast()));
        path.add(ends.finish().landing());
        path.add(to);
        for (int i = path.size() - 2; i > 0; i--)
            if (path.get(i).atY(0).equals(path.get(i + 1).atY(0))) path.remove(i);
        return path;
    }

    private static BlockPos gateShoulder(End end, BlockPos waypoint) {
        Direction side = end.outward().getClockWise();
        int sideways = (waypoint.getX() - end.position().getX()) * side.getStepX()
                + (waypoint.getZ() - end.position().getZ()) * side.getStepZ();
        return end.landing().relative(side, sideways < 0 ? -72 : 72);
    }

    private static boolean outside(List<BoundingBox> occupied, BlockPos pos) {
        return occupied.stream().noneMatch(box -> box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
    }

    static Predicate<BlockPos> obstacleMask(List<BoundingBox> obstacles) {
        var byChunk = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<BoundingBox>>();
        return pos -> {
            int chunkX = pos.getX() >> 4, chunkZ = pos.getZ() >> 4;
            List<BoundingBox> local = byChunk.computeIfAbsent(ChunkPos.pack(chunkX, chunkZ), _ -> {
                int x = chunkX << 4, z = chunkZ << 4;
                return obstacles.stream().filter(box -> box.intersects(x, z, x + 15, z + 15)).toList();
            });
            return outside(local, pos);
        };
    }

    private static Settlement settlement(Structure.GenerationContext context, ChunkGeneratorStructureState state) {
        return COUNTIES.asMap().computeIfAbsent(new Key(context.chunkGenerator(), context.registryAccess(), state, context.chunkPos()), ignored -> {
            CultivationSettlements plan = ((CultivationRealm) context.chunkGenerator()).settlements(context.registryAccess(), state);
            return plan.county(context.chunkPos(), context.heightAccessor(), context.structureTemplateManager()).map(choice -> {
                List<StructurePiece> pieces = choice.pieces().pieces();
                return new Settlement(pieces.stream().filter(piece -> !(piece instanceof SectTerraceEdge))
                        .map(StructurePiece::getBoundingBox).toList(), countyExits(context, pieces));
            }).orElse(Settlement.EMPTY);
        });
    }

    private static List<End> countyExits(Structure.GenerationContext context, List<StructurePiece> pieces) {
        Map<BlockPos, BlockPos> treads = new HashMap<>();
        for (StructurePiece piece : pieces)
            if (piece instanceof SectStairway road)
                road.forEachTread(pos -> treads.put(pos.atY(0), pos));
        List<End> ends = new ArrayList<>();
        for (StructurePiece piece : pieces)
            if (piece instanceof PoolElementStructurePiece template) {
                for (StructureTemplate.JigsawBlockInfo socket : CityStructure.sockets(context, template))
                    if (CityStructure.isRoadEnd(socket)) {
                        Direction outward = CityStructure.facing(socket);
                        BlockPos end = treads.get(socket.info().pos().atY(0).relative(outward, CityStructure.OUTER_APPROACH_LENGTH));
                        if (end != null) ends.add(new End(end.relative(outward), outward));
                    }
            }
        return ends;
    }

    private static List<ChunkPos> roots(RandomSpreadStructurePlacement placement, ChunkGeneratorStructureState state,
                                        ChunkPos center, int blockDistance) {
        int radius = Math.ceilDiv(blockDistance, 16);
        int step = placement.spacing();
        List<ChunkPos> roots = new ArrayList<>();
        for (int z = Math.floorDiv(center.z() - radius, step); z <= Math.floorDiv(center.z() + radius, step); z++) {
            for (int x = Math.floorDiv(center.x() - radius, step); x <= Math.floorDiv(center.x() + radius, step); x++) {
                ChunkPos root = placement.getPotentialStructureChunk(state.getLevelSeed(), x * step, z * step);
                if (Math.abs(root.x() - center.x()) <= radius && Math.abs(root.z() - center.z()) <= radius
                        && placement.isStructureChunk(state, root.x(), root.z())) roots.add(root);
            }
        }
        return roots;
    }
}
