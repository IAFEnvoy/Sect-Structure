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
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Predicate;

public final class CountyRoads {
    private static final ResourceKey<Structure> COUNTY = ResourceKey.create(Registries.STRUCTURE, Sect.id("county"));
    private static final ResourceKey<Structure> ROAD = ResourceKey.create(Registries.STRUCTURE, Sect.id("county_road"));
    private static final int COUNTY_SEARCH_MARGIN = 96, ROUTE_MARGIN = 224;
    private static final int GATE_APPROACH_LENGTH = CityStructure.TEMPLATE_APPROACH_LENGTH + CityStructure.OUTER_APPROACH_LENGTH + 1;
    private static final int SEARCH_MARGIN = 48, SEARCH_BUDGET = 14_000;
    private static final Cache<Key, List<Route>> ROUTES = CacheBuilder.newBuilder().maximumSize(512).build();
    private static final Cache<Key, Settlement> COUNTIES = CacheBuilder.newBuilder().maximumSize(1024).build();

    private CountyRoads() {
    }

    private record Key(ChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state,
                       ChunkPos county) {
    }

    private record Route(long destination, Map<Long, List<SectStairway.Tread>> chunks, List<AtlasRoadSegment> trace) {
        private static final Route EMPTY = new Route(0, Map.of(), List.of());
    }

    private record End(BlockPos position, Direction outward) {
    }

    private record Settlement(List<BoundingBox> occupied, List<End> exits) {
        private static final Settlement EMPTY = new Settlement(List.of(), List.of());
    }

    private record Ends(End start, End finish) {
        double distance() {
            int x = this.finish.position().getX() - this.start.position().getX();
            int z = this.finish.position().getZ() - this.start.position().getZ();
            return Math.hypot(x, z) + 2 * (backtrack(this.start.outward(), x, z) + backtrack(this.finish.outward(), -x, -z));
        }

        private static int backtrack(Direction gate, int x, int z) {
            return Math.max(0, -gate.getStepX() * x - gate.getStepZ() * z);
        }
    }

    private record Node(BlockPos position, Direction heading, int cost, int priority, @Nullable Node previous) {
    }

    private record SearchKey(BlockPos position, Direction heading) {
    }

    public record Edge(long first, long second) {
        public static Edge between(long source, long destination) {
            return source <= destination ? new Edge(source, destination) : new Edge(destination, source);
        }
    }

    public record Link(long county, long destination, List<AtlasRoadSegment> segments) {
    }

    private record Connection(ChunkPos destination, BlockPos center, List<List<BlockPos>> approaches) {
    }

    public record Preview(Map<Long, BlockPos> counties, Map<Edge, Link> roads) {
        public static final Preview EMPTY = new Preview(Map.of(), Map.of());
    }

    public static Preview preview(CultivationRealm generator, RegistryAccess registries, ChunkGeneratorStructureState state,
                                  LevelHeightAccessor height, StructureTemplateManager templates,
                                  CultivationRealmPlan geography, CultivationRealmPlan.Site site) {
        Holder.Reference<Structure> county = registries.lookupOrThrow(Registries.STRUCTURE).get(COUNTY).orElse(null);
        if (county == null || !(county.value() instanceof CityStructure city)) return Preview.EMPTY;
        CountySiting sites = new CountySiting(registries, state, generator.getBiomeSource(), geography);
        ChunkPos center = ChunkPos.containing(new BlockPos((int) site.centerX(), 0, (int) site.centerZ()));
        Map<Long, BlockPos> predicted = new HashMap<>();
        for (StructurePlacement placement : state.getPlacementsForStructure(county)) {
            if (!(placement instanceof RandomSpreadStructurePlacement grid)) continue;
            int radius = Math.ceilDiv(site.reach(), 16);
            int spacing = grid.spacing();
            int stride = spacing * Math.max(1, Math.ceilDiv(2 * radius, spacing * 400));
            int minX = Math.floorDiv(center.x() - radius, spacing) * spacing;
            int minZ = Math.floorDiv(center.z() - radius, spacing) * spacing;
            for (int z = minZ; z <= center.z() + radius; z += stride) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                for (int x = minX; x <= center.x() + radius; x += stride) {
                    ChunkPos root = grid.getPotentialStructureChunk(state.getLevelSeed(), x, z);
                    if (!grid.isStructureChunk(state, root.x(), root.z())) continue;
                    BlockPos pos = forecastCounty(sites, geography, county.value(), site, root);
                    if (pos != null) predicted.put(root.pack(), pos);
                }
            }
        }
        if (generator.countyRoadMaxDistance() == 0 || generator.countyRoadConnectionChance() == 0
                || registries.lookupOrThrow(Registries.STRUCTURE).get(ROAD).isEmpty())
            return new Preview(Map.copyOf(predicted), Map.of());
        Map<Edge, Link> roads = new HashMap<>();
        Map<Long, List<End>> gates = new HashMap<>();
        for (Map.Entry<Long, BlockPos> entry : List.copyOf(predicted.entrySet())) {
            ChunkPos root = ChunkPos.unpack(entry.getKey());
            for (Connection connection : connections(generator, state, county, sites, geography, site, root, entry.getValue())) {
                long destination = connection.destination().pack();
                predicted.putIfAbsent(destination, connection.center());
                List<End> from = gates.computeIfAbsent(root.pack(), ignored -> forecastGates(city, generator, registries, state,
                        height, templates, root, entry.getValue()));
                List<End> to = gates.computeIfAbsent(destination, ignored -> forecastGates(city, generator, registries, state,
                        height, templates, connection.destination(), connection.center()));
                previewTrace(from, to, connection.approaches().getFirst()).ifPresent(segments ->
                        roads.put(Edge.between(root.pack(), destination), new Link(root.pack(), destination, segments)));
            }
        }
        return new Preview(Map.copyOf(predicted), Map.copyOf(roads));
    }

    private static List<Connection> connections(CultivationRealm generator, ChunkGeneratorStructureState state, Holder<Structure> county,
                                                CountySiting sites, CultivationRealmPlan geography,
                                                CultivationRealmPlan.Site site, ChunkPos root, BlockPos from) {
        long seed = state.getLevelSeed();
        long priority = HashCommon.murmurHash3(root.pack() ^ seed);
        int limit = generator.countyRoadCandidateLimit(), distance = generator.countyRoadMaxDistance();
        double chance = generator.countyRoadConnectionChance();
        ArrayList<Connection> result = new ArrayList<>(limit);
        int candidates = 0;
        for (ChunkPos neighbor : neighbors(state, county, root, distance)) {
            long other = HashCommon.murmurHash3(neighbor.pack() ^ seed);
            if (Long.compareUnsigned(other, priority) <= 0) continue;
            BlockPos to = forecastCounty(sites, geography, county.value(), site, neighbor);
            if (to == null || to.getX() == from.getX() && to.getZ() == from.getZ()
                    || from.atY(0).distSqr(to.atY(0)) > (double) distance * distance) continue;
            List<List<BlockPos>> approaches = approaches(from.atY(0), to.atY(0), geography,
                    HashCommon.murmurHash3(priority ^ Long.rotateLeft(other, 32)));
            if (approaches.isEmpty()) continue;
            Edge edge = Edge.between(root.pack(), neighbor.pack());
            long hash = HashCommon.murmurHash3(seed ^ 0x31158d493bcba28fL ^ HashCommon.murmurHash3(edge.first())
                    ^ Long.rotateLeft(HashCommon.murmurHash3(edge.second()), 32));
            if ((hash >>> 11) * 0x1.0p-53 < chance) result.add(new Connection(neighbor, to, approaches));
            // Count skipped connections too so a rejected edge does not pull in another neighbor.
            if (++candidates == limit) break;
        }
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

    private static Optional<List<AtlasRoadSegment>> previewTrace(List<End> from, List<End> to, List<BlockPos> approach) {
        return gatePairs(from, to).stream().findFirst().map(pair -> traceToCountyGates(trace(joinGates(pair, approach))));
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

    private static @Nullable BlockPos forecastCounty(CountySiting sites, CultivationRealmPlan geography,
                                                     Structure county, CultivationRealmPlan.Site site, ChunkPos root) {
        return site.equals(geography.siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ()))
                ? sites.at(county, root).orElse(null) : null;
    }

    private static List<List<BlockPos>> approaches(BlockPos from, BlockPos to, CultivationRealmPlan geography, long seed) {
        ArrayList<@NotNull @Unmodifiable List<BlockPos>> candidates = new ArrayList<>(List.of(bendLine(from, to, seed, 1), bendLine(from, to, seed, -1),
                bendLine(from, to, seed, 0.55), bendLine(from, to, seed, -0.55), List.of(from, to)));
        Map<List<BlockPos>, Integer> wet = new HashMap<>();
        for (List<BlockPos> path : candidates) wet.put(path, wetSamples(path, geography));
        candidates.removeIf(path -> wet.get(path) == Integer.MAX_VALUE);
        candidates.sort(Comparator.comparingInt(wet::get));
        return candidates;
    }

    private static List<BlockPos> bendLine(BlockPos from, BlockPos to, long seed, double scale) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double length = Math.hypot(dx, dz);
        int bends = Math.clamp((int) length / 240, 2, 4);
        double amplitude = Math.clamp(length * 0.12, 24.0, 96.0);
        RandomSource random = RandomSource.create(seed);
        List<BlockPos> path = new ArrayList<>(bends + 2);
        path.add(from);
        for (int i = 1; i <= bends; i++) {
            double progress = (i + (random.nextDouble() - 0.5) * 0.44) / (bends + 1);
            double shift = (random.nextBoolean() ? 1 : -1) * (0.4 + 0.6 * random.nextDouble()) * amplitude * scale;
            path.add(from.offset((int) Math.round(dx * progress - dz / length * shift), 0,
                    (int) Math.round(dz * progress + dx / length * shift)));
        }
        path.add(to);
        return List.copyOf(path);
    }

    private static int wetSamples(List<BlockPos> path, CultivationRealmPlan geography) {
        int wet = 0;
        double span = 0;
        for (int leg = 1; leg < path.size(); leg++) {
            BlockPos from = path.get(leg - 1), to = path.get(leg);
            int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
            double length = Math.hypot(dx, dz);
            int samples = Math.max(1, Math.ceilDiv((int) Math.ceil(length), 16));
            for (int i = 0; i < samples; i++) {
                double progress = (i + 0.5) / samples;
                int x = from.getX() + (int) Math.round(dx * progress), z = from.getZ() + (int) Math.round(dz * progress);
                if (CountySiting.dry(geography.sample(x, z))) span = 0;
                else {
                    wet++;
                    span += length / samples;
                    if (span > SectStairway.MAX_COUNTY_BRIDGE_LENGTH + 16) return Integer.MAX_VALUE;
                }
            }
        }
        return wet;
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

    public static List<Link> plannedRoutes(ChunkGenerator generator, RegistryAccess registries,
                                           ChunkGeneratorStructureState state, LevelHeightAccessor height,
                                           StructureTemplateManager templates, ChunkPos root) {
        Structure county = registries.lookupOrThrow(Registries.STRUCTURE).get(COUNTY).orElseThrow().value();
        return routes(generator, registries, state, height, templates, county, root).stream()
                .map(route -> new Link(root.pack(), route.destination(), route.trace())).toList();
    }

    private static List<Route> routes(ChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state,
                                      LevelHeightAccessor height, StructureTemplateManager templates, Structure county, ChunkPos root) {
        return ROUTES.asMap().computeIfAbsent(new Key(generator, registries, state, root), ignored -> {
            Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), state.randomState(),
                    templates, state.getLevelSeed(), root, height, county.biomes()::contains);
            return plan(context, state, county);
        });
    }

    public static void generate(ChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state,
                                ChunkAccess chunk, StructureTemplateManager templates) {
        Registry<Structure> structures = registries.lookupOrThrow(Registries.STRUCTURE);
        Holder.Reference<Structure> county = structures.get(COUNTY).orElse(null);
        Holder.Reference<Structure> road = structures.get(ROAD).orElse(null);
        if (county == null || road == null || !(county.value() instanceof CityStructure)
                || !(generator instanceof CultivationRealm realm) || realm.countyRoadMaxDistance() == 0
                || realm.countyRoadConnectionChance() == 0) return;
        if (chunk.getStartForStructure(road.value()) != null) return;
        ChunkPos current = chunk.getPos();
        List<StructurePiece> pieces = new ArrayList<>();
        HashSet<BlockPos> occupied = new HashSet<>();
        for (StructurePlacement placement : state.getPlacementsForStructure(county)) {
            if (!(placement instanceof RandomSpreadStructurePlacement spread)) continue;
            for (ChunkPos root : roots(spread, state, current, realm.countyRoadMaxDistance() + ROUTE_MARGIN)) {
                for (Route route : routes(generator, registries, state, chunk, templates, county.value(), root)) {
                    List<SectStairway.Tread> treads = route.chunks().getOrDefault(current.pack(), List.of()).stream()
                            .filter(tread -> occupied.add(tread.position().atY(0))).toList();
                    if (!treads.isEmpty())
                        pieces.add(new SectStairway(treads, true,
                                new SectStairway.CountyRoute(root.pack(), route.destination(), route.trace())));
                }
            }
        }
        if (!pieces.isEmpty())
            chunk.setStartForStructure(road.value(), new StructureStart(road.value(), current, 0, new PiecesContainer(List.copyOf(pieces))));
    }

    private static List<Route> plan(Structure.GenerationContext context, ChunkGeneratorStructureState state, Structure county) {
        Holder.Reference<Structure> holder = context.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(COUNTY);
        ChunkPos current = context.chunkPos();
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(context.randomState().sampler());
        CultivationRealmPlan.Site site = geography.siteAt(current.getMiddleBlockX(), current.getMiddleBlockZ());
        if (site == null || !(context.chunkGenerator() instanceof CultivationRealm realm) || realm.countyRoadMaxDistance() == 0
                || realm.countyRoadConnectionChance() == 0)
            return List.of();
        int distance = realm.countyRoadMaxDistance();
        CountySiting sites = realm.settlements(context.registryAccess(), state).countySites();
        BlockPos from = sites.at(county, current).orElse(null);
        if (from == null) return List.of();
        List<Connection> connections = connections(realm, state, holder, sites, geography, site, current, from);
        if (connections.isEmpty()) return List.of();
        Settlement city = settlement(context, state);
        if (city.exits().isEmpty()) return List.of();
        List<BoundingBox> occupied = new ArrayList<>(city.occupied());
        Map<ChunkPos, Settlement> settlements = new HashMap<>();
        for (ChunkPos root : neighbors(state, holder, current, distance)) {
            if (forecastCounty(sites, geography, county, site, root) == null) continue;
            Structure.GenerationContext neighborContext = new Structure.GenerationContext(context.registryAccess(), context.chunkGenerator(),
                    context.biomeSource(), context.randomState(), context.structureTemplateManager(), context.seed(),
                    root, context.heightAccessor(), context.validBiome());
            Settlement neighbor = settlement(neighborContext, state);
            settlements.put(root, neighbor);
            occupied.addAll(neighbor.occupied());
        }
        SectTerrain.Ground terrain = SectTerrain.ground(context);
        Predicate<BlockPos> clear = pos -> occupied.stream().noneMatch(box ->
                box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
        Map<BlockPos, Boolean> clearance = new HashMap<>();
        Predicate<BlockPos> passable = pos -> clearance.computeIfAbsent(pos, clear::test);
        ArrayList<Route> result = new ArrayList<>(connections.size());
        for (Connection connection : connections) {
            Settlement target = settlements.getOrDefault(connection.destination(), Settlement.EMPTY);
            if (target.exits().isEmpty()) continue;
            Route route = connect(context, geography, city, target, connection, terrain, passable);
            if (route != Route.EMPTY) result.add(route);
        }
        return List.copyOf(result);
    }

    private static Route connect(Structure.GenerationContext context, CultivationRealmPlan geography, Settlement city,
                                 Settlement target, Connection connection, SectTerrain.Ground terrain, Predicate<BlockPos> passable) {
        ChunkPos destination = connection.destination();
        long seed = HashCommon.murmurHash3(context.seed() ^ context.chunkPos().pack() ^ Long.rotateLeft(destination.pack(), 23));
        List<Ends> pairs = gatePairs(city.exits(), target.exits());
        for (Ends pair : pairs) {
            for (List<BlockPos> approach : connection.approaches()) {
                List<BlockPos> path = joinGates(pair, approach);
                Route route = buildRoute(context, destination, meander(path, seed), terrain, passable);
                if (route != Route.EMPTY) return route;
            }
        }
        for (Ends pair : pairs) {
            for (List<BlockPos> approach : connection.approaches()) {
                Route route = buildRoute(context, destination, joinGates(pair, approach), terrain, passable);
                if (route != Route.EMPTY) return route;
            }
        }
        for (Ends pair : pairs) {
            List<BlockPos> path = findPath(pair, geography, passable);
            Route route = buildRoute(context, destination, meander(path, seed), terrain, passable);
            if (route != Route.EMPTY) return route;
            route = buildRoute(context, destination, path, terrain, passable);
            if (route != Route.EMPTY) return route;
        }
        return Route.EMPTY;
    }

    private static List<Ends> gatePairs(List<End> from, List<End> to) {
        return from.stream().flatMap(start -> to.stream().map(end -> new Ends(start, end)))
                .sorted(Comparator.comparingDouble(Ends::distance)
                        .thenComparing(pair -> pair.start().position()).thenComparing(pair -> pair.finish().position()))
                .toList();
    }

    private static List<BlockPos> meander(List<BlockPos> path, long seed) {
        if (path.size() < 2) return path;
        RandomSource random = RandomSource.create(seed);
        ArrayList<BlockPos> result = new ArrayList<>();
        result.add(path.getFirst());
        for (int i = 1; i < path.size(); i++) {
            BlockPos from = path.get(i - 1), to = path.get(i);
            int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
            double length = Math.hypot(dx, dz);
            int knots = (int) (length / 50);
            for (int j = 1; j <= knots; j++) {
                double along = (j + random.nextDouble() * .4 - .20) / (knots + 1);
                double offset = (4 + random.nextDouble() * 8) * (random.nextBoolean() ? 1 : -1);
                result.add(from.offset((int) Math.round(dx * along - dz / length * offset), 0,
                        (int) Math.round(dz * along + dx / length * offset)));
            }
            result.add(to);
        }
        return result;
    }

    private static List<BlockPos> joinGates(Ends ends, List<BlockPos> approach) {
        BlockPos from = ends.start().position(), to = ends.finish().position();
        List<BlockPos> path = new ArrayList<>(approach.size() + 2);
        path.add(from);
        path.add(from.relative(ends.start().outward(), 6));
        path.addAll(approach.subList(1, approach.size() - 1));
        path.add(to.relative(ends.finish().outward(), 6));
        path.add(to);
        return path;
    }

    private static Route buildRoute(Structure.GenerationContext context, ChunkPos destination, List<BlockPos> path,
                                    SectTerrain.Ground terrain, Predicate<BlockPos> passable) {
        if (path.size() < 2 || path.size() > 512) return Route.EMPTY;
        Optional<SectStairway.Route> route = SectStairway.connectCountyRoad(path, terrain, passable);
        if (route.isEmpty()) return Route.EMPTY;
        Map<Long, List<SectStairway.Tread>> chunks = new HashMap<>();
        for (SectStairway.Tread tread : route.get().surface())
            chunks.computeIfAbsent(ChunkPos.containing(tread.position()).pack(), ignored -> new ArrayList<>()).add(tread);
        List<BoundingBox> footprint = chunks.values().stream()
                .map(treads -> BoundingBox.encapsulatingPositions(treads.stream().map(SectStairway.Tread::position).toList()).orElseThrow())
                .toList();
        if (!SectStructureSpacing.clearCity(context, footprint) || !LargeSectStructure.clearOfDistricts(context, footprint))
            return Route.EMPTY;
        chunks.replaceAll((chunk, treads) -> List.copyOf(treads));
        return new Route(destination.pack(), Map.copyOf(chunks), trace(path));
    }

    private static List<ChunkPos> neighbors(ChunkGeneratorStructureState state, Holder<Structure> county,
                                            ChunkPos origin, int distance) {
        return state.getPlacementsForStructure(county).stream().filter(RandomSpreadStructurePlacement.class::isInstance)
                .map(RandomSpreadStructurePlacement.class::cast)
                .flatMap(grid -> roots(grid, state, origin, distance + COUNTY_SEARCH_MARGIN).stream())
                .filter(root -> !root.equals(origin)).distinct()
                .sorted(Comparator.comparingLong((ChunkPos root) -> {
                    long x = root.x() - origin.x(), z = root.z() - origin.z();
                    return x * x + z * z;
                }).thenComparingLong(ChunkPos::pack)).limit(8).toList();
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

    private static List<BlockPos> findPath(Ends ends, CultivationRealmPlan geography, Predicate<BlockPos> clear) {
        BlockPos from = ends.start().position().atY(0), to = ends.finish().position().atY(0);
        BlockPos start = from.relative(ends.start().outward(), 4), finish = to.relative(ends.finish().outward(), 4);
        if (!clearLanding(from, ends.start().outward(), clear) || !clearLanding(to, ends.finish().outward(), clear))
            return List.of();
        BoundingBox area = BoundingBox.fromCorners(from, to).inflatedBy(SEARCH_MARGIN, 0, SEARCH_MARGIN);
        PriorityQueue<Node> queue = new PriorityQueue<>(Comparator.comparingInt(Node::priority).thenComparingInt(node -> -node.cost())
                .thenComparing(Node::position).thenComparing(Node::heading));
        Map<SearchKey, Integer> costs = new HashMap<>();
        Map<BlockPos, Integer> groundCosts = new HashMap<>();
        queue.add(new Node(start, ends.start().outward(), 0, 2 * start.distManhattan(finish), null));
        costs.put(new SearchKey(start, ends.start().outward()), 0);
        for (int checks = 0; checks < SEARCH_BUDGET && !queue.isEmpty(); checks++) {
            Node current = queue.remove();
            if (current.cost() != costs.get(new SearchKey(current.position(), current.heading()))) continue;
            if (current.position().equals(finish) && current.heading() != ends.finish().outward()
                    && clearTurn(finish, clear)) return turns(ends, current);
            for (Direction heading : Direction.Plane.HORIZONTAL) {
                if (heading == current.heading().getOpposite()) continue;
                boolean turn = heading != current.heading();
                if (turn && !clearTurn(current.position(), clear)) continue;
                BlockPos next = current.position().relative(heading);
                if (!area.isInside(next) || !clearRow(next, heading, clear)) continue;
                BlockPos sample = new BlockPos(next.getX() & ~7, 0, next.getZ() & ~7);
                int ground = groundCosts.computeIfAbsent(sample, pos -> roadGroundCost(geography, pos));
                int cost = current.cost() + 2 + ground + (turn ? 14 : 0);
                SearchKey key = new SearchKey(next, heading);
                if (cost >= costs.getOrDefault(key, Integer.MAX_VALUE)) continue;
                costs.put(key, cost);
                queue.add(new Node(next, heading, cost, cost + 2 * next.distManhattan(finish), current));
            }
        }
        return List.of();
    }

    private static int roadGroundCost(CultivationRealmPlan geography, BlockPos pos) {
        int x = pos.getX(), z = pos.getZ();
        CultivationRealmPlan.Column center = geography.sample(x, z);
        if (!CountySiting.dry(center)) return 8;
        double relief = Math.max(Math.abs(geography.sample(x + 8, z).floor() - center.floor()),
                Math.abs(geography.sample(x, z + 8).floor() - center.floor()));
        return (int) Math.min(8, Math.max(0, Math.ceil(relief) - 2));
    }

    private static List<BlockPos> turns(Ends ends, Node last) {
        List<BlockPos> turns = new ArrayList<>();
        turns.add(ends.finish().position());
        Direction heading = ends.finish().outward().getOpposite();
        for (Node node = last; node != null; node = node.previous()) {
            if (heading != node.heading()) turns.add(node.position());
            heading = node.heading();
        }
        turns.add(ends.start().position());
        return turns.reversed();
    }

    private static boolean clearLanding(BlockPos position, Direction outward, Predicate<BlockPos> clear) {
        for (int step = 0; step <= 4; step++)
            if (!clearRow(position.relative(outward, step), outward, clear)) return false;
        return true;
    }

    private static boolean clearRow(BlockPos position, Direction heading, Predicate<BlockPos> clear) {
        Direction across = heading.getClockWise();
        return clear.test(position) && clear.test(position.relative(across)) && clear.test(position.relative(across.getOpposite()));
    }

    private static boolean clearTurn(BlockPos position, Predicate<BlockPos> clear) {
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++)
                if (!clear.test(position.offset(x, 0, z))) return false;
        return true;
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
