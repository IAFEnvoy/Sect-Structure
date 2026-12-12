package com.iafenvoy.mxt.sect.world.structure.county;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadCoverage;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Site;
import com.iafenvoy.mxt.sect.world.road.CountyDock;
import com.iafenvoy.mxt.sect.world.road.CountyRoadMaterials;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.PlanningCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.*;
import java.util.function.Supplier;

/**
 * The atlas shares coarse routes with world generation. Only world generation fits road sections.
 */
public final class CountyRoadPlans {
    private static final int TILE_SHIFT = 3;
    private static final Cache<ChunkGeneratorStructureState, World> WORLDS = CacheBuilder.newBuilder().weakKeys().build();

    private CountyRoadPlans() {
    }

    public static CountyRoads.Preview forecast(CultivationRealmChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state, Site site) {
        return forecast(generator, registries, state, site, () -> CountyRoads.planningSites(generator, registries, state));
    }

    private static CountyRoads.Preview forecast(CultivationRealmChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state, Site site,
                                                 Supplier<CountySiting> sites) {
        return world(state).forecasts.computeIfAbsent(site, _ -> CountyRoads.roadForecast(generator, registries, sites.get(), site));
    }

    public static void close(ChunkGeneratorStructureState state) {
        WORLDS.invalidate(state);
    }

    public static CountyRoads.Preview gateForecast(CultivationRealmChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state, LevelHeightAccessor height, StructureTemplateManager templates, Site site) {
        return gateLayout(generator, registries, state, height, templates, site).preview();
    }

    private static Layout gateLayout(CultivationRealmChunkGenerator generator, RegistryAccess registries, ChunkGeneratorStructureState state, LevelHeightAccessor height, StructureTemplateManager templates, Site site) {
        return world(state).layouts.computeIfAbsent(site, _ -> {
            CountySiting sites = CountyRoads.planningSites(generator, registries, state);
            return layout(CountyRoads.atGates(generator, registries, state, height, templates, sites, site, forecast(generator, registries, state, site, () -> sites)));
        });
    }

    public static void generate(CultivationRealmChunkGenerator generator, ChunkGeneratorStructureState state, ChunkAccess chunk, RegistryAccess registries, StructureTemplateManager templates) {
        ChunkPos pos = chunk.getPos();
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(state.randomState().sampler());
        Site site = geography.siteAt(pos.getMiddleBlockX(), pos.getMiddleBlockZ());
        Holder<Structure> county = CountyRoads.county(registries);
        Holder.Reference<Structure> road = registries.lookupOrThrow(Registries.STRUCTURE).get(CountyRoads.ROAD).orElse(null);
        if (site == null || county == null || road == null || chunk.getStartForStructure(road.value()) != null) return;
        World world = world(state);
        LevelHeightAccessor height = LevelHeightAccessor.create(chunk.getMinY(), chunk.getHeight());
        Layout layout = gateLayout(generator, registries, state, height, templates, site);
        if (layout.preview().roads().isEmpty()) return;

        Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), state.randomState(), templates, state.getLevelSeed(), pos, height, county.value().biomes()::contains);
        Set<BlockPos> occupied = new HashSet<>(), berths = new HashSet<>();
        List<StructurePiece> pieces = new ArrayList<>();
        for (CountyRoadSections.Section section : world.nearby(layout, geography, context, state, pos)) {
            Built built = world.fit(section, context, state, geography, site, county);
            List<SectStairway.Tread> treads = built.treads().getOrDefault(pos.pack(), List.of());
            List<CountyDock.Boat> boats = built.boats().getOrDefault(pos.pack(), List.of());
            List<AtlasRoadSegment> trace = built.trace().getOrDefault(pos.pack(), List.of());
            List<BlockPos> villageStreet = built.villageStreet().getOrDefault(pos.pack(), List.of());
            if (treads.isEmpty() && boats.isEmpty() && trace.isEmpty() && villageStreet.isEmpty()) continue;
            CountyRoadMaterials local = CountyRoadMaterials.forPaving(registries, geography, pos, treads, state.getLevelSeed());
            Map<Identifier, List<SectStairway.Tread>> paving = new LinkedHashMap<>();
            paving.put(local.timber(), new ArrayList<>());
            for (SectStairway.Tread tread : treads) {
                Identifier timber = built.bridgeStyles().getOrDefault(tread.position().atY(0), local.timber());
                paving.computeIfAbsent(timber, _ -> new ArrayList<>()).add(tread);
            }
            Map<Identifier, int[]> slices = new LinkedHashMap<>();
            for (Map.Entry<Identifier, List<SectStairway.Tread>> style : paving.entrySet()) {
                CountyRoadMaterials materials = new CountyRoadMaterials(local.road(), style.getKey(), built.docks());
                SectStairway.CountyRoute route = new SectStairway.CountyRoute(section.county(), section.destination(), trace, materials);
                List<SectStairway.Tread> tiles = style.getValue();
                slices.put(style.getKey(), tiles.isEmpty() ? new int[0] : SectStairway.countyRoadPiece(tiles, occupied, route, built.columns()).packedTreads());
            }
            List<CountyDock.Boat> moored = boats.stream().filter(boat -> !occupied.contains(boat.water().atY(0)) && berths.add(boat.water())).toList();
            for (Map.Entry<Identifier, int[]> slice : slices.entrySet()) {
                int[] packed = slice.getValue();
                boolean primary = slice.getKey().equals(local.timber());
                if (packed.length == 0 && (!primary || moored.isEmpty() && trace.isEmpty() && villageStreet.isEmpty()))
                    continue;
                CountyRoadMaterials materials = new CountyRoadMaterials(local.road(), slice.getKey(), built.docks());
                SectStairway.CountyRoute route = new SectStairway.CountyRoute(section.county(), section.destination(), primary ? trace : List.of(), materials);
                pieces.add(SectStairway.plannedPiece(pos, packed, route, primary ? moored : List.of(), primary ? villageStreet : List.of()));
            }
        }
        for (ChunkPos village : CountyRoads.villageRoots(registries, state, pos)) {
            Map<Long, List<SectStairway.Tread>> spur = world.villagePath(village, layout, context, state, geography, site, county);
            List<SectStairway.Tread> treads = spur.getOrDefault(pos.pack(), List.of()).stream().filter(tread -> occupied.add(tread.position().atY(0))).toList();
            if (!treads.isEmpty()) pieces.add(SectStairway.villagePath(treads));
        }
        if (!pieces.isEmpty()) {
            chunk.setStartForStructure(road.value(), new StructureStart(road.value(), pos, 0, new PiecesContainer(pieces)));
            chunk.addReferenceForStructure(road.value(), pos.pack());
        }
    }

    private static long tile(int chunkX, int chunkZ) {
        return ChunkPos.pack(chunkX >> TILE_SHIFT, chunkZ >> TILE_SHIFT);
    }

    private static World world(ChunkGeneratorStructureState state) {
        return WORLDS.asMap().computeIfAbsent(state, _ -> new World());
    }

    private static Layout layout(CountyRoads.Preview preview) {
        Map<Long, Set<CountyRoads.Link>> tiles = new HashMap<>();
        int halo = CountyRoadSections.GATE_REACH;
        for (CountyRoads.Link link : preview.roads().values()) {
            for (AtlasRoadSegment leg : link.segments()) {
                int shift = 4 + TILE_SHIFT;
                for (int x = (Math.min(leg.fromX(), leg.toX()) - halo) >> shift;
                     x <= (Math.max(leg.fromX(), leg.toX()) + halo) >> shift; x++) {
                    for (int z = (Math.min(leg.fromZ(), leg.toZ()) - halo) >> shift;
                         z <= (Math.max(leg.fromZ(), leg.toZ()) + halo) >> shift; z++) {
                        tiles.computeIfAbsent(ChunkPos.pack(x, z), _ -> new LinkedHashSet<>()).add(link);
                    }
                }
            }
        }
        Map<Long, List<CountyRoads.Link>> index = new HashMap<>();
        tiles.forEach((tile, links) -> index.put(tile, List.copyOf(links)));
        return new Layout(preview, Map.copyOf(index));
    }

    private static final class World {
        private final PlanningCache<Site, CountyRoads.Preview> forecasts = new PlanningCache<>(32);
        private final PlanningCache<Site, Layout> layouts = new PlanningCache<>(32);
        private final Cache<CountyRoads.Link, List<CountyRoadSections.Section>> divisions = CacheBuilder.newBuilder().maximumSize(512).build();
        private final Cache<CountyRoadSections.Section, Built> sections = CacheBuilder.newBuilder().maximumWeight(400_000).weigher((CountyRoadSections.Section _, Built built) -> built.weight()).build();
        private final Cache<ChunkPos, Map<Long, List<SectStairway.Tread>>> paths = CacheBuilder.newBuilder().maximumSize(512).build();

        List<CountyRoadSections.Section> nearby(Layout layout, CultivationRealmPlan geography, Structure.GenerationContext context,
                                                ChunkGeneratorStructureState state, ChunkPos chunk) {
            return layout.byTile().getOrDefault(tile(chunk.x(), chunk.z()), List.of()).stream()
                    .flatMap(link -> this.divide(link, geography, context, state).stream())
                    .filter(section -> section.affects(chunk)).toList();
        }

        List<CountyRoadSections.Section> divide(CountyRoads.Link link, CultivationRealmPlan geography, Structure.GenerationContext context,
                                                ChunkGeneratorStructureState state) {
            return this.divisions.asMap().computeIfAbsent(link, key -> CountyRoadSections.divide(key, geography, context, state));
        }

        Built fit(CountyRoadSections.Section section, Structure.GenerationContext context, ChunkGeneratorStructureState state, CultivationRealmPlan geography, Site site, Holder<Structure> county) {
            return this.sections.asMap().computeIfAbsent(section, key -> Built.fit(key, CountyRoads.contextAt(context, ChunkPos.containing(key.guide().getFirst())), state, geography, site, county));
        }

        Map<Long, List<SectStairway.Tread>> villagePath(ChunkPos root, Layout layout, Structure.GenerationContext source, ChunkGeneratorStructureState state, CultivationRealmPlan geography, Site site, Holder<Structure> county) {
            if (!site.equals(geography.siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ()))) return Map.of();
            return this.paths.asMap().computeIfAbsent(root, _ -> {
                Structure.GenerationContext context = CountyRoads.contextAt(source, root);
                CultivationRealmChunkGenerator realm = (CultivationRealmChunkGenerator) context.chunkGenerator();
                CultivationSettlements.Choice village = realm.settlements(context.registryAccess(), state).village(root, context.heightAccessor(), context.structureTemplateManager()).orElse(null);
                if (village == null) return Map.of();
                int reach = CountyVillagePaths.MAX_LENGTH;
                BoundingBox area = village.pieces().calculateBoundingBox().inflatedBy(reach, 0, reach);
                Set<CountyRoads.Link> links = new LinkedHashSet<>();
                int shift = 4 + TILE_SHIFT;
                for (int x = area.minX() >> shift; x <= area.maxX() >> shift; x++)
                    for (int z = area.minZ() >> shift; z <= area.maxZ() >> shift; z++)
                        links.addAll(layout.byTile().getOrDefault(ChunkPos.pack(x, z), List.of()));
                if (links.isEmpty()) return Map.of();
                BlockPos center = area.getCenter().atY(0);
                List<CountyRoadMerge.Path> roads = links.stream().flatMap(link -> this.divide(link, geography, context, state).stream())
                        .filter(section -> section.intersects(area.minX(), area.minZ(), area.maxX(), area.maxZ()))
                        .sorted(Comparator.comparingDouble(section -> section.distanceTo(center)))
                        .limit(3).flatMap(section -> this.fit(section, context, state, geography, site, county).paths().stream()).toList();
                if (roads.isEmpty()) return Map.of();
                List<BoundingBox> obstacles = CountyRoads.localReservations(context, state, site, area, county, root);
                return CountyVillagePaths.connect(context, village.pieces().pieces(), roads, obstacles, _ -> true);
            });
        }
    }

    private record Layout(CountyRoads.Preview preview, Map<Long, List<CountyRoads.Link>> byTile) {
    }

    private record Built(Map<Long, List<SectStairway.Tread>> treads, Map<Long, List<AtlasRoadSegment>> trace,
                         Map<Long, List<CountyDock.Boat>> boats, List<CountyRoadMaterials.Dock> docks,
                         Map<BlockPos, Identifier> bridgeStyles,
                         Set<BlockPos> columns, Map<Long, List<BlockPos>> villageStreet,
                         List<CountyRoadFallbacks.Section> parts) {
        int weight() {
            return 1 + this.columns.size() + this.trace.size() + this.bridgeStyles.size();
        }

        List<CountyRoadMerge.Path> paths() {
            List<CountyRoadMerge.Path> roads = new ArrayList<>();
            for (CountyRoadFallbacks.Section part : this.parts) {
                if (part.treads().isEmpty() || part.trace().isEmpty() || !part.boats().isEmpty()) continue;
                Map<BlockPos, BlockPos> paved = new HashMap<>();
                part.treads().forEach(tread -> paved.put(tread.position().atY(0), tread.position()));
                List<BlockPos> controls = new ArrayList<>();
                AtlasRoadSegment first = part.trace().getFirst();
                controls.add(new BlockPos(first.fromX(), 0, first.fromZ()));
                part.trace().forEach(segment -> controls.add(new BlockPos(segment.toX(), 0, segment.toZ())));
                List<BlockPos> line = CountyRoadFallbacks.sample(controls).stream().map(point -> paved.get(point.atY(0))).filter(Objects::nonNull).toList();
                if (!line.isEmpty())
                    roads.add(new CountyRoadMerge.Path(controls, new SectStairway.Route(line, part.treads())));
            }
            return roads;
        }

        static Built fit(CountyRoadSections.Section section, Structure.GenerationContext context, ChunkGeneratorStructureState state, CultivationRealmPlan geography, Site site, Holder<Structure> county) {
            List<CountyRoadFallbacks.Section> parts = CountyRoadSections.fit(section, context, state, geography, site, county);
            Map<Long, List<SectStairway.Tread>> treads = new HashMap<>();
            Map<Long, List<AtlasRoadSegment>> trace = new HashMap<>();
            Map<Long, List<CountyDock.Boat>> boats = new HashMap<>();
            Map<Long, List<BlockPos>> villageStreet = new HashMap<>();
            Map<BlockPos, SectStairway.Tread> bridgeDeck = new TreeMap<>();
            Set<BlockPos> columns = new HashSet<>();
            for (CountyRoadFallbacks.Section part : parts) {
                for (SectStairway.Tread tread : part.treads())
                    if (columns.add(tread.position().atY(0))) {
                        treads.computeIfAbsent(ChunkPos.containing(tread.position()).pack(), _ -> new ArrayList<>()).add(tread);
                        if (tread.bridge() && !tread.dock()) bridgeDeck.put(tread.position().atY(0), tread);
                    }
                for (CountyDock.Boat boat : part.boats())
                    boats.computeIfAbsent(ChunkPos.containing(boat.water()).pack(), _ -> new ArrayList<>()).add(boat);
                for (BlockPos point : part.villageStreet())
                    villageStreet.computeIfAbsent(ChunkPos.containing(point).pack(), _ -> new ArrayList<>()).add(point);
                if (!part.trace().isEmpty() && part.trace().getFirst().ferry()) {
                    long from = ChunkPos.containing(part.from()).pack(), to = ChunkPos.containing(part.to()).pack();
                    trace.computeIfAbsent(from, _ -> new ArrayList<>()).addAll(part.trace());
                    if (from != to) trace.computeIfAbsent(to, _ -> new ArrayList<>()).addAll(part.trace());
                } else for (AtlasRoadSegment segment : part.trace())
                    AtlasRoadCoverage.byChunk(segment).forEach((chunk, clipped) -> trace.computeIfAbsent(chunk, _ -> new ArrayList<>()).add(clipped));
            }
            treads.replaceAll((_, values) -> List.copyOf(values));
            trace.replaceAll((_, values) -> List.copyOf(values));
            boats.replaceAll((_, values) -> List.copyOf(values));
            villageStreet.replaceAll((_, values) -> List.copyOf(values));
            return new Built(Map.copyOf(treads), Map.copyOf(trace), Map.copyOf(boats), CountyRoadSections.docks(parts, context, geography),
                    CountyRoadPlans.bridgeStyles(bridgeDeck, context, geography), Set.copyOf(columns), Map.copyOf(villageStreet), parts);
        }
    }

    private static Map<BlockPos, Identifier> bridgeStyles(Map<BlockPos, SectStairway.Tread> deck, Structure.GenerationContext context,
                                                          CultivationRealmPlan geography) {
        Map<BlockPos, Identifier> styles = new HashMap<>();
        while (!deck.isEmpty()) {
            List<SectStairway.Tread> span = new ArrayList<>();
            span.add(deck.remove(deck.keySet().iterator().next()));
            for (int i = 0; i < span.size(); i++) {
                BlockPos pos = span.get(i).position();
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos neighbor = pos.relative(side).atY(0);
                    SectStairway.Tread tread = deck.get(neighbor);
                    if (tread != null && Math.abs(tread.position().getY() - pos.getY()) <= 1)
                        span.add(deck.remove(neighbor));
                }
            }
            Identifier material = CountyRoadMaterials.forBridge(context.registryAccess(), geography, span, context.seed());
            for (SectStairway.Tread tread : span) styles.put(tread.position().atY(0), material);
        }
        return Map.copyOf(styles);
    }
}
