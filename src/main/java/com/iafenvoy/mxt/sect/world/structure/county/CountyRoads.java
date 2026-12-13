package com.iafenvoy.mxt.sect.world.structure.county;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.SectStructureSpacing;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

public final class CountyRoads {
    public static final int PLAN_VERSION = 13;
    private static final ResourceKey<Structure> COUNTY = ResourceKey.create(Registries.STRUCTURE, Sect.id("county"));
    static final ResourceKey<Structure> ROAD = ResourceKey.create(Registries.STRUCTURE, Sect.id("county_road"));
    private static final int COUNTY_SEARCH_MARGIN = 96;
    private static final int GATE_SELECTION_REACH = 176;
    static final int GATE_APPROACH_LENGTH = CityStructure.TEMPLATE_APPROACH_LENGTH + CityStructure.OUTER_APPROACH_LENGTH + 1;
    private static final Cache<Key, Settlement> COUNTIES = CacheBuilder.newBuilder().maximumSize(1024).build();

    private CountyRoads() {
    }

    private record Key(ChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state,
                       ChunkPos county) {
    }

    record End(BlockPos position, Direction outward) {
        BlockPos landing() {
            return this.position.relative(this.outward, 9);
        }

        boolean faces(BlockPos approach) {
            return CountyRoadDetours.onOutwardSide(this.landing(), this.outward, approach);
        }
    }

    private record Gates(@Nullable End from, @Nullable End to) {
    }

    static Direction heading(BlockPos from, BlockPos to) {
        int x = to.getX() - from.getX(), z = to.getZ() - from.getZ();
        return Math.abs(x) >= Math.abs(z) ? (x >= 0 ? Direction.EAST : Direction.WEST)
                : (z >= 0 ? Direction.SOUTH : Direction.NORTH);
    }

    private record Settlement(List<BoundingBox> occupied, List<End> exits) {
        private static final Settlement EMPTY = new Settlement(List.of(), List.of());
    }

    public record Edge(long first, long second) implements Comparable<Edge> {
        public static Edge between(long source, long destination) {
            return source <= destination ? new Edge(source, destination) : new Edge(destination, source);
        }

        @Override
        public int compareTo(Edge other) {
            int order = Long.compare(this.first, other.first);
            return order != 0 ? order : Long.compare(this.second, other.second);
        }
    }

    // Chunk X is below 2 million even at the world border. Tagged block X identifies an exact junction.
    public static long junctionId(BlockPos p) {
        return ChunkPos.pack(p.getX() ^ (1 << 30), p.getZ());
    }

    static long forkId(BlockPos p) {
        return junctionId(p) ^ (1L << 62);
    }

    public static boolean isFork(long id) {
        return isJunction(id) && Math.abs(id >> 32) > (1 << 29);
    }

    public static boolean isJunction(long id) {
        return Math.abs((long) (int) id) > (1 << 29);
    }

    public static ChunkPos nodeChunk(long id) {
        ChunkPos packed = ChunkPos.unpack(id);
        return isJunction(id) ? new ChunkPos((packed.x() ^ (1 << 30)) >> 4, (isFork(id) ? packed.z() ^ (1 << 30) : packed.z()) >> 4) : packed;
    }

    public record Link(long county, long destination, List<AtlasRoadSegment> segments) {
        List<BlockPos> points() {
            List<BlockPos> path = new ArrayList<>();
            for (AtlasRoadSegment leg : this.segments) path.add(new BlockPos(leg.fromX(), 0, leg.fromZ()));
            AtlasRoadSegment last = this.segments.getLast();
            path.add(new BlockPos(last.toX(), 0, last.toZ()));
            return path;
        }
    }

    static @Nullable End localGate(Structure.GenerationContext context, ChunkGeneratorStructureState state, long root, BlockPos approach) {
        List<End> exits = settlement(contextAt(context, ChunkPos.unpack(root)), state).exits();
        return exits.isEmpty() ? null : nearestGate(exits, approach);
    }

    static List<BoundingBox> localReservations(Structure.GenerationContext context, ChunkGeneratorStructureState state, CultivationRealmPlan.Site site, BoundingBox area, Holder<Structure> county, @Nullable ChunkPos village) {
        List<BoundingBox> obstacles = new ArrayList<>(SectStructureSpacing.roadObstacles(context, state, area, village));
        obstacles.addAll(LargeSectStructure.roadReservations(context, area));
        CountySiting sites = ((CultivationRealmChunkGenerator) context.chunkGenerator()).settlements(context.registryAccess(), state).countySites();
        int reach = Math.max(area.getXSpan(), area.getZSpan()) / 2 + COUNTY_SEARCH_MARGIN + 32;
        for (Map.Entry<Long, BlockPos> entry : sites.nearby(county, site, area.getCenter(), reach)) {
            BlockPos center = entry.getValue();
            if (!area.intersects(center.getX() - COUNTY_SEARCH_MARGIN, center.getZ() - COUNTY_SEARCH_MARGIN, center.getX() + COUNTY_SEARCH_MARGIN, center.getZ() + COUNTY_SEARCH_MARGIN))
                continue;
            obstacles.addAll(settlement(contextAt(context, ChunkPos.unpack(entry.getKey())), state).occupied());
        }
        return obstacles;
    }

    static @Nullable Holder<Structure> county(RegistryAccess registries) {
        return registries.lookupOrThrow(Registries.STRUCTURE).get(COUNTY).orElse(null);
    }

    static List<ChunkPos> villageRoots(RegistryAccess registries, ChunkGeneratorStructureState state, ChunkPos chunk) {
        int reach = CountyVillagePaths.MAX_LENGTH + CountyVillagePaths.VILLAGE_REACH;
        return villageRoots(registries, state, BoundingBox.fromCorners(chunk.getWorldPosition(), chunk.getWorldPosition())
                .inflatedBy(reach, 0, reach));
    }

    static List<ChunkPos> villageRoots(RegistryAccess registries, ChunkGeneratorStructureState state, BoundingBox area) {
        Optional<Holder.Reference<StructureSet>> villages = registries.lookupOrThrow(Registries.STRUCTURE_SET).get(BuiltinStructureSets.VILLAGES);
        if (villages.isEmpty() || !state.possibleStructureSets().contains(villages.get()) || !(villages.get().value().placement() instanceof RandomSpreadStructurePlacement grid))
            return List.of();
        return roots(grid, state, area).stream().sorted(Comparator.comparingLong(ChunkPos::pack)).toList();
    }

    static boolean intersects(BlockPos from, BlockPos to, int minX, int minZ, int maxX, int maxZ) {
        int x = from.getX(), z = from.getZ(), dx = to.getX() - x, dz = to.getZ() - z;
        if (Math.max(x, to.getX()) < minX || Math.min(x, to.getX()) > maxX || Math.max(z, to.getZ()) < minZ || Math.min(z, to.getZ()) > maxZ)
            return false;
        if (dx == 0 || dz == 0) return true;
        double xEntry = ((dx > 0 ? minX : maxX) - x) / (double) dx;
        double xExit = ((dx > 0 ? maxX : minX) - x) / (double) dx;
        double zEntry = ((dz > 0 ? minZ : maxZ) - z) / (double) dz;
        double zExit = ((dz > 0 ? maxZ : minZ) - z) / (double) dz;
        return Math.max(xEntry, zEntry) <= Math.min(xExit, zExit);
    }

    public record Preview(Map<Long, BlockPos> counties, Map<Edge, Link> roads) {
        public static final Preview EMPTY = new Preview(Map.of(), Map.of());

        public List<Vec3> approaches(long county) {
            List<Vec3> bearings = new ArrayList<>();
            for (Link link : this.roads.values()) {
                if (link.county != county && link.destination != county) continue;
                List<BlockPos> path = link.points();
                if (link.destination == county) path = path.reversed();
                BlockPos center = path.getFirst(), toward = approachPoint(path, center);
                Vec3 heading = new Vec3(toward.getX() - center.getX(), 0, toward.getZ() - center.getZ());
                if (heading.lengthSqr() > 0) bearings.add(heading.normalize());
            }
            return bearings;
        }
    }

    public static Preview preview(CultivationRealmChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state, LevelHeightAccessor height, StructureTemplateManager templates, CultivationRealmPlan geography, CultivationRealmPlan.Site site) {
        CountySiting sites = new CountySiting(registries, state, generator.getBiomeSource(), new SectForecast(registries, state, generator.getBiomeSource()), geography);
        Preview rough = roadForecast(generator, registries, sites, site);
        return atGates(generator, registries, state, height, templates, sites, site, rough);
    }

    static Preview atGates(CultivationRealmChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state, LevelHeightAccessor height, StructureTemplateManager templates, CountySiting sites, CultivationRealmPlan.Site site, Preview rough) {
        Holder<Structure> county = county(registries);
        if (county == null || !(county.value() instanceof CityStructure city) || rough.roads.isEmpty()) return rough;
        Map<Long, List<End>> gates = new TreeMap<>();
        Map<BlockPos, Long> ids = new HashMap<>();
        Map<Long, End> entrances = new HashMap<>();
        Map<Long, Long> owners = new HashMap<>();
        Map<BlockPos, BlockPos> gateCenters = new HashMap<>();
        for (long town : new TreeSet<>(rough.counties.keySet())) {
            WorldgenPriority.checkpoint();
            List<End> exits = forecastGates(city, generator, registries, state, height, templates, ChunkPos.unpack(town), rough.counties.get(town), gateBearings(rough.counties, town, generator.countyRoadMaxDistance(), generator.countyRoadCandidateLimit()));
            gates.put(town, exits);
            for (End end : exits) {
                // Each entrance is a separate fixed vertex during snapping, including unused gates.
                long id = entrances.size();
                ids.put(end.position(), id);
                entrances.put(id, end);
                owners.put(id, town);
                gateCenters.put(end.position(), rough.counties.get(town));
            }
        }
        Map<Link, Gates> chosen = new HashMap<>();
        Map<Long, Integer> approaches = new HashMap<>();
        Map<End, Integer> use = new HashMap<>();
        for (Link link : rough.roads.values()) {
            List<BlockPos> path = link.points();
            End from = forecastGate(gates, link.county, path, approaches, use);
            End to = forecastGate(gates, link.destination, path.reversed(), approaches, use);
            chosen.put(link, new Gates(from, to));
        }
        List<List<BlockPos>> paths = new ArrayList<>();
        for (Link link : rough.roads.values()) {
            List<BlockPos> path = link.points();
            boolean valid = true;
            for (long id : new long[]{link.county, link.destination}) {
                List<BlockPos> outward = id == link.county ? path : path.reversed();
                if (isJunction(id)) {
                    ids.putIfAbsent(outward.getFirst(), id);
                    continue;
                }
                Gates pair = chosen.get(link);
                End gate = id == link.county ? pair.from() : pair.to();
                if (gate == null) {
                    valid = false;
                    break;
                }
                int count = use.get(gate);
                BlockPos departure = count >= 3 && count < approaches.get(id)
                        ? gate.position().relative(gate.outward(), 36) : gate.landing();
                // Only extend the common apron when this leg has room to leave it in the forward direction.
                if (!gate.faces(outward.getLast()) || !CountyRoadDetours.onOutwardSide(departure, gate.outward(), outward.getLast()))
                    departure = gate.landing();
                do outward.removeFirst();
                while (outward.size() > 1 && !CountyRoadDetours.onOutwardSide(departure, gate.outward(), outward.getFirst()));
                if (!CountyRoadDetours.onOutwardSide(departure, gate.outward(), outward.getFirst()))
                    outward.addFirst(gateShoulder(gate, outward.getFirst()));
                if (!departure.equals(outward.getFirst())) outward.addFirst(departure);
                outward.addFirst(gate.position());
            }
            if (valid) paths.add(path);
        }
        CountyRoadCorridors corridors = new CountyRoadCorridors(rough.counties.values(), sites.clusters(site).clusters(), new SurfaceSurvey(sites.geography(), site), gateCenters);
        Map<Edge, Link> physical = corridors.join(paths, ids, Map.of());
        Map<Edge, Link> links = new LinkedHashMap<>();
        for (Link link : physical.values()) {
            long a = owners.getOrDefault(link.county, link.county), b = owners.getOrDefault(link.destination, link.destination);
            if (a == b) continue;
            List<BlockPos> points = link.points();
            for (long id : new long[]{link.county, link.destination}) {
                End end = entrances.get(id);
                if (end == null) continue;
                List<BlockPos> outward = id == link.county ? points : points.reversed();
                // Keep the socket and apron as a straight approach in the atlas and at placement.
                outward.addFirst(end.position().relative(end.outward().getOpposite(), GATE_APPROACH_LENGTH));
            }
            Link actual = new Link(a, b, trace(points));
            links.merge(Edge.between(a, b), actual, (old, next) -> length(old) <= length(next) ? old : next);
        }
        CountyRoadTriangles.trimTips(links);
        // A short loop can appear to have more than three sides until its unused junctions become bends.
        CountyRoadCrossings.joinBends(links);
        CountyRoadTriangles.trimJunctionTriangles(links);
        CountyRoadTriangles.trimTips(links);
        CountyRoadCrossings.joinBends(links);
        return new Preview(rough.counties, Collections.unmodifiableMap(links));
    }

    private static @Nullable End forecastGate(Map<Long, List<End>> gates, long town, List<BlockPos> outward,
                                              Map<Long, Integer> approaches, Map<End, Integer> use) {
        List<End> exits = gates.get(town);
        if (exits == null || exits.isEmpty()) return null;
        End gate = nearestGate(exits, approachPoint(outward, outward.getFirst()));
        approaches.merge(town, 1, Integer::sum);
        use.merge(gate, 1, Integer::sum);
        return gate;
    }

    private static double length(Link link) {
        return link.segments.stream().mapToDouble(s -> Math.hypot(s.toX() - s.fromX(), s.toZ() - s.fromZ())).sum();
    }

    private static List<End> forecastGates(CityStructure county, CultivationRealmChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state, LevelHeightAccessor height, StructureTemplateManager templates, ChunkPos root, BlockPos center, List<Vec3> roads) {
        Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), state.randomState(), templates, state.getLevelSeed(), root, height, county.biomes()::contains);
        return county.forecastGates(context, center, roads).stream().map(socket -> {
            Direction direction = CityStructure.facing(socket);
            return new End(socket.info().pos().atY(0).relative(direction, GATE_APPROACH_LENGTH), direction);
        }).toList();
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
        return county.isPresent() && state.getPlacementsForStructure(county.get()).stream().anyMatch(grid -> grid.isStructureChunk(state, root.x(), root.z()));
    }

    static CountySiting planningSites(CultivationRealmChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state) {
        if (!WorldgenPriority.surveying()) return generator.settlements(registries, state).countySites();
        // Do not let the atlas initialize the world's memoized hydrology or county siting.
        CultivationRealmPlan survey = CultivationRealmTerrain.plan(state.randomState().sampler()).independentSurvey();
        return new CountySiting(registries, state, generator.getBiomeSource(), new SectForecast(registries, state, generator.getBiomeSource()), survey);
    }

    static Preview roadForecast(CultivationRealmChunkGenerator generator, RegistryAccess registries, CountySiting sites, CultivationRealmPlan.Site site) {
        Holder<Structure> county = county(registries);
        if (county == null) return Preview.EMPTY;
        Map<Long, BlockPos> centers = sites.survey(county, site);
        if (generator.countyRoadMaxDistance() == 0 || registries.lookupOrThrow(Registries.STRUCTURE).get(ROAD).isEmpty())
            return new Preview(centers, Map.of());
        Map<Edge, Link> roads = CountyRoadNetwork.survey(centers, generator.countyRoadMaxDistance(), generator.countyRoadCandidateLimit(), generator.countyRoadForks(), sites.clusters(site).clusters(), () -> new SurfaceSurvey(sites.geography(), site));
        return new Preview(centers, roads);
    }

    // Same deterministic, cheap input for the placed county and the corridor's socket projection.
    // This is just a direction hint. Gate selection and grading use the actual built corridors later.
    static List<Vec3> gateBearings(Map<Long, BlockPos> centers, long county, int range, int limit) {
        BlockPos center = centers.get(county);
        if (center == null || range <= 0) return List.of();
        double rangeSquared = (double) range * range;
        return centers.entrySet().stream().filter(other -> other.getKey() != county)
                .filter(other -> center.atY(0).distSqr(other.getValue().atY(0)) <= rangeSquared)
                .sorted(Comparator.<Map.Entry<Long, BlockPos>>comparingDouble(other -> center.atY(0).distSqr(other.getValue().atY(0)))
                        .thenComparingLong(Map.Entry::getKey))
                .limit(limit).map(other -> new Vec3(other.getValue().getX() - center.getX(), 0, other.getValue().getZ() - center.getZ()).normalize())
                .filter(heading -> heading.lengthSqr() > 0).toList();
    }

    // A forecast-local bounded cache of *exact samples of the coarse terrain model*.
    // Many interleaved corridor edges resample the same endpoints and subsegments.
    private static final class SurfaceSurvey implements Function<BlockPos, CountyRoadNetwork.Surface> {
        private static final int CAPACITY = 1 << 17;
        private final long[] keys = new long[CAPACITY];
        private final CountyRoadNetwork.Surface[] values = new CountyRoadNetwork.Surface[CAPACITY];
        private final CultivationRealmPlan.ColumnSurvey columns;
        private final CultivationRealmPlan.Site site;

        private SurfaceSurvey(CultivationRealmPlan plan, CultivationRealmPlan.Site site) {
            this.columns = plan.columnSurvey(site);
            this.site = site;
        }

        @Override
        public CountyRoadNetwork.Surface apply(BlockPos p) {
            long key = ChunkPos.pack(p.getX(), p.getZ());
            int slot = (int) HashCommon.mix(key) & (CAPACITY - 1);
            CountyRoadNetwork.Surface cached = this.values[slot];
            if (cached != null && this.keys[slot] == key) return cached;
            CountyRoadNetwork.Surface sampled = surface(this.columns.sample(p.getX(), p.getZ()), this.site);
            this.keys[slot] = key;
            return this.values[slot] = sampled;
        }
    }

    private static CountyRoadNetwork.Surface surface(CultivationRealmPlan.Column column, CultivationRealmPlan.Site site) {
        if (column.ocean()) return new CountyRoadNetwork.Surface(2, column.waterLevel(), true);
        if (column.waterLevel() != 0 && site.equals(column.continent()))
            return new CountyRoadNetwork.Surface(column.inlandLake() ? 16 : 6, column.waterLevel(), false, true);
        double cost;
        if (column.island() || !site.equals(column.continent())) cost = Double.POSITIVE_INFINITY;
        else if (column.theme() == CultivationRealmPlan.Theme.FORBIDDEN) cost = 10;
        else cost = switch (column.zone()) {
                case BAMBOO_VALLEY -> 3;
                case CLOUD_PINE_HIGHLANDS, FROSTSTONE_PEAKS, SUNBAKED_MESA -> 1.5;
                default -> 1;
            };
        return new CountyRoadNetwork.Surface(cost, column.floor());
    }

    static Structure.GenerationContext contextAt(Structure.GenerationContext source, ChunkPos root) {
        return new Structure.GenerationContext(source.registryAccess(), source.chunkGenerator(), source.biomeSource(), source.randomState(), source.structureTemplateManager(), source.seed(), root, source.heightAccessor(), source.validBiome());
    }

    private static End nearestGate(List<End> gates, BlockPos approach) {
        return gates.stream().min(Comparator.comparingDouble((End end) -> end.position().atY(0).distSqr(approach.atY(0))).thenComparing(end -> end.position().atY(0))).orElseThrow();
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

    private static BlockPos gateShoulder(End end, BlockPos waypoint) {
        Direction side = end.outward().getClockWise();
        int sideways = (waypoint.getX() - end.position().getX()) * side.getStepX() + (waypoint.getZ() - end.position().getZ()) * side.getStepZ();
        return end.landing().relative(side, sideways < 0 ? -72 : 72);
    }

    private static boolean outside(List<BoundingBox> occupied, BlockPos pos) {
        return occupied.stream().noneMatch(box -> box.intersects(pos.getX(), pos.getZ(), pos.getX(), pos.getZ()));
    }

    static Predicate<BlockPos> obstacleMask(List<BoundingBox> obstacles) {
        Long2ObjectOpenHashMap<List<BoundingBox>> byChunk = new Long2ObjectOpenHashMap<>();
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
            CultivationSettlements plan = ((CultivationRealmChunkGenerator) context.chunkGenerator()).settlements(context.registryAccess(), state);
            return plan.county(context.chunkPos(), context.heightAccessor(), context.structureTemplateManager()).map(choice -> {
                List<StructurePiece> pieces = choice.pieces().pieces();
                return new Settlement(pieces.stream().filter(piece -> !(piece instanceof SectTerraceEdge)).map(StructurePiece::getBoundingBox).toList(), countyExits(context, pieces));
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

    private static List<ChunkPos> roots(RandomSpreadStructurePlacement placement, ChunkGeneratorStructureState state, BoundingBox area) {
        int minX = area.minX() >> 4, maxX = area.maxX() >> 4;
        int minZ = area.minZ() >> 4, maxZ = area.maxZ() >> 4;
        int step = placement.spacing();
        List<ChunkPos> roots = new ArrayList<>();
        for (int z = Math.floorDiv(minZ, step); z <= Math.floorDiv(maxZ, step); z++)
            for (int x = Math.floorDiv(minX, step); x <= Math.floorDiv(maxX, step); x++) {
                ChunkPos root = placement.getPotentialStructureChunk(state.getLevelSeed(), x * step, z * step);
                if (root.x() >= minX && root.x() <= maxX && root.z() >= minZ && root.z() <= maxZ
                        && placement.isStructureChunk(state, root.x(), root.z())) roots.add(root);
            }
        return roots;
    }
}
