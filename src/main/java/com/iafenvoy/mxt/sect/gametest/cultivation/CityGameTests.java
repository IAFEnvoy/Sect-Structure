package com.iafenvoy.mxt.sect.gametest.cultivation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasFootprint;
import com.iafenvoy.mxt.sect.atlas.model.AtlasMarker;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadCoverage;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.atlas.storage.AtlasRoadSurvey;
import com.iafenvoy.mxt.sect.network.payload.AtlasMarksS2CPayload;
import com.iafenvoy.mxt.sect.network.payload.AtlasRoadPreviewsS2CPayload;
import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.registry.tag.SectMaterialSetTags;
import com.iafenvoy.mxt.sect.world.MaterialSet;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Theme;
import com.iafenvoy.mxt.sect.world.road.*;
import com.iafenvoy.mxt.sect.world.structure.CultivationSettlements;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadFallbacks;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadMerge;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoadPlans;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSpreadPlacement;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.voxelutopia.ultramarine.data.registry.BlockRegistry;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.commands.PlaceCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

public final class CityGameTests {
    private static final CountyRoadMaterials TEST_ROAD_MATERIALS = new CountyRoadMaterials(SectMaterialSetTags.ROAD.fallback(), SectMaterialSetTags.BRIDGE.fallback(), List.of());

    private CityGameTests() {
    }

    public static void countyNaturalGeneration(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        Holder.Reference<Structure> county = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county")));
        CultivationRealmChunkGenerator generator = CultivationRealmGameTests.defaultGenerator(helper);
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        long seed = 6937823846792037109L;
        RandomState random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkGeneratorStructureState state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        List<StructurePlacement> placements = state.getPlacementsForStructure(county);
        helper.assertTrue(placements.size() == 1, "County must have one natural placement in the default datapack");
        StructurePlacement placement = placements.getFirst();
        helper.assertTrue(placement instanceof RandomSpreadStructurePlacement spread && spread.spacing() == 25,
                "The 2.5 county ratio must reduce the reference placement grid to 25 chunks");
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        CultivationSettlements settlements = generator.settlements(registries, state);
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.Site site = geography.site(0, 0);
        CountyRoads.Preview preview = CountyRoads.preview(generator, registries, state, height, level.getStructureManager(), geography.independentSurvey(), site);
        checkCountyRatio(helper, generator, registries, state, geography, site, preview);
        checkRoadRange(helper, registries, state, height, geography, site, generator, preview);
        CultivationSpreadPlacement grid = (CultivationSpreadPlacement) placement;
        boolean rejected = false;
        for (int x = -200; x <= 200 && !rejected; x += 25) {
            ChunkPos candidate = ((RandomSpreadStructurePlacement) placement).getPotentialStructureChunk(seed, x, 0);
            if (grid.isCandidate(state, candidate.x(), candidate.z())
                    && site.equals(geography.siteAt(candidate.getMiddleBlockX(), candidate.getMiddleBlockZ()))
                    && !preview.counties().containsKey(candidate.pack())) {
                helper.assertTrue(!placement.isStructureChunk(state, candidate.x(), candidate.z()), "Unplanned county leaked into SeedMap");
                rejected = true;
            }
        }
        helper.assertTrue(rejected, "Missing rejected county fixture");
        helper.assertTrue(state == generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed),
                "Repeated structure queries discarded the continent cache");
        ChunkPos root = new ChunkPos(-179, -77);
        ChunkPos destination = new ChunkPos(-87, -40);
        ChunkPos branch = new ChunkPos(-112, 95);
        Structure.GenerationContext query = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(),
                random, level.getStructureManager(), seed, root, height, county.value().biomes()::contains);
        helper.assertTrue(county.value().findValidGenerationPoint(query).isPresent(),
                "A placed county must survive the vanilla generation point check");
        helper.assertTrue(placement.isStructureChunk(state, root.x(), root.z()), "Reference county is outside its placement grid");
        helper.assertFalse(placement.isStructureChunk(level.getChunkSource().getGeneratorState(), root.x(), root.z()),
                "County placement must be limited to cultivation terrain");
        Registry<MaterialSet> materialSets = registries.lookupOrThrow(SectResourceKeys.MATERIAL_SET);
        for (SectMaterialSetTags use : SectMaterialSetTags.values()) {
            HashSet<Identifier> chosen = new HashSet<>();
            for (Theme theme : List.of(Theme.TEMPERATE, Theme.FROZEN, Theme.DESERT)) {
                HolderSet.Named<MaterialSet> tag = materialSets.get(use.tag(theme)).orElseThrow();
                Identifier material = CountyRoadMaterials.choose(registries, use, theme, seed);
                helper.assertTrue(tag.stream().anyMatch(entry -> entry.unwrapKey().orElseThrow().identifier().equals(material)),
                        "The selected material must be in the tagged candidates for " + use + " in " + theme);
                chosen.add(material);
            }
            helper.assertTrue(chosen.size() == 3, "Climate tags must select different styles for " + use);
        }
        // The flat GameTest preset disables natural structure starts in its own level.
        StructureManager manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        Map<Long, List<StructureTemplate.JigsawBlockInfo>> gatesByRoot = new HashMap<>();
        ChunkPos twoGate = new ChunkPos(-368, -651);
        for (ChunkPos endpoint : List.of(root, destination, branch, twoGate)) {
            ProtoChunk chunk = new ProtoChunk(endpoint, UpgradeData.EMPTY, height, containers, null);
            generator.createStructures(registries, state, manager, chunk, level.getStructureManager(), SectResourceKeys.CULTIVATION_DIMENSION);
            StructureStart start = chunk.getStartForStructure(county.value());
            helper.assertTrue(start != null && start.isValid() && templatePieces(start).size() >= 27,
                    "Road endpoint must create a complete county at " + endpoint);
            helper.assertTrue(start.getPieces().stream().filter(SectStairway.class::isInstance).count() == templatePieces(start).size() - 25,
                    "Every county gate must grade down to the surrounding terrain");
            PoolElementStructurePiece base = templatePieces(start).getFirst();
            SinglePoolElement element = (SinglePoolElement) base.getElement();
            List<StructureTemplate.JigsawBlockInfo> sockets = level.getStructureManager().getOrCreate(element.getTemplateLocation())
                    .getJigsaws(base.getPosition(), base.getRotation());
            BlockPos center = sockets.stream()
                    .filter(socket -> socket.name().equals(Sect.id("city_center")))
                    .findFirst().orElseThrow().info().pos();
            helper.assertTrue(center.equals(preview.counties().get(endpoint.pack()))
                            && settlements.countyPosition(endpoint, height, level.getStructureManager()).filter(center::equals).isPresent(),
                    "The atlas must predict the exact generated county center at " + endpoint);
            gatesByRoot.put(endpoint.pack(), sockets.stream().filter(socket -> socket.name().equals(Sect.id("city_gate_exit"))).toList());
        }
        List<StructureTemplate.JigsawBlockInfo> orientedGates = gatesByRoot.get(twoGate.pack());
        helper.assertTrue(orientedGates.size() == 2 && orientedGates.stream()
                        .allMatch(socket -> JigsawBlock.getFrontFacing(socket.info().state()).getAxis() == Direction.Axis.Z),
                "The two-gate county must face its northern and southern roads");
        for (CountyRoads.Link planned : preview.roads().values()) {
            if (planned.county() == twoGate.pack()) {
                AtlasRoadSegment leg = planned.segments().getFirst();
                checkGateTrace(helper, orientedGates, leg.fromX(), leg.fromZ(), leg.toX(), leg.toZ());
            } else if (planned.destination() == twoGate.pack()) {
                AtlasRoadSegment leg = planned.segments().getLast();
                checkGateTrace(helper, orientedGates, leg.toX(), leg.toZ(), leg.fromX(), leg.fromZ());
            }
        }
        CountyRoads.Link link = preview.roads().get(CountyRoads.Edge.between(root.pack(), destination.pack()));
        helper.assertTrue(link != null,
                "Road preview must connect the same two county roots, found " + link + " on continent " + site);
        helper.assertTrue(preview.roads().containsKey(CountyRoads.Edge.between(destination.pack(), branch.pack())),
                "A county with multiple neighbors should preview both routes");
        for (CountyRoads.Link road : List.of(link, preview.roads().get(CountyRoads.Edge.between(destination.pack(), branch.pack())))) {
            AtlasRoadSegment first = road.segments().getFirst(), last = road.segments().getLast();
            checkGateTrace(helper, gatesByRoot.get(road.county()), first.fromX(), first.fromZ(), first.toX(), first.toZ());
            checkGateTrace(helper, gatesByRoot.get(road.destination()), last.toX(), last.toZ(), last.fromX(), last.fromZ());
            checkApproachTurn(helper, first, road.segments().get(1));
            checkApproachTurn(helper, road.segments().get(road.segments().size() - 2), last);
        }
        helper.assertTrue(link.segments().size() >= 3 && link.segments().stream().anyMatch(segment ->
                        segment.fromX() != segment.toX() && segment.fromZ() != segment.toZ()),
                "The preview must join both endpoints with a bent, diagonal route");
        List<ChunkPos> countyRoots = preview.counties().keySet().stream().map(ChunkPos::unpack).toList();
        for (int i = 0; i < countyRoots.size(); i++)
            for (int j = i + 1; j < countyRoots.size(); j++) {
                ChunkPos a = countyRoots.get(i), b = countyRoots.get(j);
                int dx = a.x() - b.x(), dz = a.z() - b.z();
                helper.assertTrue(dx * dx + dz * dz >= 22 * 22, "County candidates violate the Poisson disk spacing");
            }
        Structure roadStructure = registries.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county_road"))).value();
        CountyRoads.Preview rough = CountyRoadPlans.forecast(generator, registries, state, site);
        Set<ChunkPos> generated = new HashSet<>();
        for (AtlasRoadSegment leg : link.segments().subList(1, link.segments().size() - 1)) {
            ChunkPos middle = ChunkPos.containing(new BlockPos((leg.fromX() + leg.toX()) / 2, 0, (leg.fromZ() + leg.toZ()) / 2));
            for (int dz = -1; dz <= 1; dz++)
                for (int dx = -1; dx <= 1; dx++)
                    generated.add(new ChunkPos(middle.x() + dx, middle.z() + dz));
        }
        boolean found = false;
        for (ChunkPos roadChunk : generated) {
            if (roadChunk.equals(root) || roadChunk.equals(destination)) continue;
            ProtoChunk road = new ProtoChunk(roadChunk, UpgradeData.EMPTY, height, containers, null);
            generator.createStructures(registries, state, manager, road, level.getStructureManager(), SectResourceKeys.CULTIVATION_DIMENSION);
            StructureStart start = road.getStartForStructure(roadStructure);
            if (start == null) continue;
            for (StructurePiece piece : start.getPieces()) {
                if (!(piece instanceof SectStairway stairs) || stairs.countyRoute() == null
                        || !CountyRoads.Edge.between(stairs.countyRoute().county(), stairs.countyRoute().destination())
                        .equals(CountyRoads.Edge.between(root.pack(), destination.pack()))) continue;
                found |= stairs.packedTreads().length > 0;
                SectStairway restored = new SectStairway(stairs.createTag(StructurePieceSerializationContext.fromLevel(level)));
                helper.assertTrue(stairs.countyRoute().equals(restored.countyRoute()), "County route changed on save and reload");
                stairs.forEachTread(pos ->
                        helper.assertTrue(ChunkPos.containing(pos).equals(roadChunk), "Road tread belongs to a different chunk: " + pos));
            }
            if (found) break;
        }
        helper.assertTrue(found, "A middle chunk must fit and register the road during structure generation");
        checkVillageCrossing(helper, generator, registries, state, manager, height, containers, roadStructure);
        checkRedundancy(helper, rough, preview);
        int directRiverSamples = 0, routedRiverSamples = 0, improvedCrossings = 0, longerCrossings = 0;
        for (CountyRoads.Link guide : rough.roads().values()) {
            AtlasRoadSegment first = guide.segments().getFirst();
            AtlasRoadSegment last = guide.segments().getLast();
            AtlasRoadSegment straight = new AtlasRoadSegment(first.fromX(), first.fromZ(), last.toX(), last.toZ());
            int straightWet = riverSamples(List.of(straight), geography);
            int guidedWet = riverSamples(guide.segments(), geography);
            directRiverSamples += straightWet;
            routedRiverSamples += guidedWet;
            if (guidedWet < straightWet) improvedCrossings++;
            else if (guidedWet > straightWet) longerCrossings++;
        }
        helper.assertTrue(directRiverSamples > routedRiverSamples && improvedCrossings > longerCrossings,
                "The reference road network must reduce overall exposure to rivers: direct=" + directRiverSamples
                        + ", routed=" + routedRiverSamples + ", improved=" + improvedCrossings + ", longer=" + longerCrossings);
        helper.succeed();
    }

    private static void checkVillageCrossing(GameTestHelper helper, CultivationRealmChunkGenerator generator, RegistryAccess registries,
                                             ChunkGeneratorStructureState state, StructureManager manager, LevelHeightAccessor height,
                                             PalettedContainerFactory containers, Structure roadStructure) {
        ServerLevel level = helper.getLevel();
        BlockPos entrance = new BlockPos(90038, 78, 55499), exit = new BlockPos(90006, 77, 55550);
        Set<BlockPos> street = new HashSet<>(), paving = new HashSet<>();
        // Generate the village's street and two approaches in separate proto chunks.
        BoundingBox bounds = BoundingBox.fromCorners(entrance, exit).inflatedBy(4, 0, 4);
        for (ChunkPos pos : ChunkPos.rangeClosed(new ChunkPos(bounds.minX() >> 4, bounds.minZ() >> 4),
                new ChunkPos(bounds.maxX() >> 4, bounds.maxZ() >> 4)).toList()) {
            ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, height, containers, null);
            generator.createStructures(registries, state, manager, chunk, level.getStructureManager(), SectResourceKeys.CULTIVATION_DIMENSION);
            StructureStart start = chunk.getStartForStructure(roadStructure);
            if (start == null) continue;
            for (StructurePiece piece : start.getPieces()) {
                if (!(piece instanceof SectStairway road) || road.countyRoute() == null) continue;
                road.forEachTread(paving::add);
                StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
                SectStairway restored = new SectStairway(road.createTag(serialization));
                for (long column : restored.createTag(serialization).getLongArray("village_street").orElseGet(() -> new long[0]))
                    street.add(BlockPos.of(column));
            }
        }
        helper.assertTrue(paving.contains(entrance) && paving.contains(exit), "Both ends of the county road must reach the village street");
        helper.assertTrue(Collections.disjoint(street, paving), "The approaches must leave the original village street in place");
        ArrayDeque<BlockPos> pending = new ArrayDeque<>(List.of(entrance));
        Set<BlockPos> remaining = new HashSet<>(street);
        remaining.add(exit);
        while (!pending.isEmpty() && remaining.contains(exit)) {
            BlockPos point = pending.removeFirst();
            for (Direction direction : Direction.Plane.HORIZONTAL)
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos next = point.relative(direction).above(dy);
                    if (remaining.remove(next)) pending.addLast(next);
                }
        }
        helper.assertTrue(street.size() == 82 && !remaining.contains(exit),
                "The saved village street at " + entrance + " needs a walkable connection across all 82 blocks");
    }

    private static void checkRedundancy(GameTestHelper helper, CountyRoads.Preview rough, CountyRoads.Preview gated) {
        Map<Long, Set<Long>> neighbors = new HashMap<>();
        for (CountyRoads.Edge edge : rough.roads().keySet()) {
            neighbors.computeIfAbsent(edge.first(), _ -> new HashSet<>()).add(edge.second());
            neighbors.computeIfAbsent(edge.second(), _ -> new HashSet<>()).add(edge.first());
        }
        helper.assertTrue(neighbors.keySet().containsAll(rough.counties().keySet()), "The reference mainland has an isolated county");
        helper.assertTrue(neighbors.entrySet().stream().anyMatch(entry -> CountyRoads.isFork(entry.getKey())
                        && entry.getValue().size() == 3),
                "The reference roads must share a three-arm fork");
        Map<Long, Integer> crossingArms = new HashMap<>();
        for (CountyRoads.Edge edge : gated.roads().keySet()) {
            crossingArms.merge(edge.first(), 1, Integer::sum);
            crossingArms.merge(edge.second(), 1, Integer::sum);
        }
        helper.assertTrue(crossingArms.entrySet().stream().anyMatch(e -> CountyRoads.isJunction(e.getKey())
                && !CountyRoads.isFork(e.getKey()) && e.getValue() == 4), "Expected a split crossing after connecting the gates");
        // The outer settlements have few approaches. The mainland core must survive any one road closure.
        int minimumReach = neighbors.size() * 95 / 100;
        long center = ChunkPos.pack(-87, -40);
        for (CountyRoads.Edge cut : rough.roads().keySet()) {
            Set<Long> seen = new HashSet<>(Set.of(center));
            ArrayDeque<Long> queue = new ArrayDeque<>(seen);
            while (!queue.isEmpty()) {
                long at = queue.removeFirst();
                for (long next : neighbors.get(at)) {
                    if (at == cut.first() && next == cut.second() || at == cut.second() && next == cut.first())
                        continue;
                    if (seen.add(next)) queue.addLast(next);
                }
            }
            helper.assertTrue(seen.size() >= minimumReach,
                    "Removing physical edge " + cut + " split the core of the reference network");
        }
    }

    private static int riverSamples(List<AtlasRoadSegment> segments, CultivationRealmPlan geography) {
        int wet = 0;
        for (AtlasRoadSegment segment : segments) {
            int dx = segment.toX() - segment.fromX(), dz = segment.toZ() - segment.fromZ();
            int samples = Math.max(1, (int) Math.ceil(Math.hypot(dx, dz) / 8));
            for (int i = 0; i < samples; i++) {
                double t = (i + .5) / samples;
                int x = segment.fromX() + (int) Math.round(dx * t), z = segment.fromZ() + (int) Math.round(dz * t);
                if (geography.sample(x, z).riverLevel() > 0) wet++;
            }
        }
        return wet;
    }

    public static void countyNearestGate(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        CultivationRealmChunkGenerator generator = CultivationRealmGameTests.defaultGenerator(helper);
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        long seed = 6956860920541050798L;
        RandomState random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkGeneratorStructureState state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        StructureTemplateManager templates = level.getStructureManager();
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        long source = ChunkPos.pack(-229, -241);
        int gateX = -3664, gateZ = -3904, apronZ = gateZ - 33;
        CountyRoads.Preview preview = CountyRoads.preview(generator, registries, state, height, templates,
                geography.independentSurvey(), geography.site(0, 0));
        CountyRoads.Preview rough = CountyRoadPlans.forecast(generator, registries, state, geography.site(0, 0));
        List<CountyRoads.Edge> wanted = preview.roads().entrySet().stream().filter(e -> e.getKey().first() == source || e.getKey().second() == source)
                .filter(e -> {
                    CountyRoads.Link link = e.getValue();
                    AtlasRoadSegment leg = link.county() == source ? link.segments().getFirst() : link.segments().getLast();
                    return link.county() == source ? leg.fromX() == gateX && leg.fromZ() == gateZ && leg.toZ() < gateZ
                            : leg.toX() == gateX && leg.toZ() == gateZ && leg.fromZ() < gateZ;
                }).map(Map.Entry::getKey).filter(rough.roads()::containsKey).toList();
        helper.assertTrue(!wanted.isEmpty(), "The reference county must lead north through its actual gate");

        Structure road = registries.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county_road"))).value();
        StructureManager manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        boolean reachesGate = false;
        for (int x = (gateX - 1) >> 4; x <= gateX >> 4; x++) {
            ProtoChunk chunk = new ProtoChunk(new ChunkPos(x, apronZ >> 4), UpgradeData.EMPTY, height, containers, null);
            generator.createStructures(registries, state, manager, chunk, templates, SectResourceKeys.CULTIVATION_DIMENSION);
            StructureStart start = chunk.getStartForStructure(road);
            if (start == null) continue;
            for (StructurePiece piece : start.getPieces()) {
                if (!(piece instanceof SectStairway stairs) || stairs.countyRoute() == null) continue;
                SectStairway.CountyRoute route = stairs.countyRoute();
                if (!wanted.contains(CountyRoads.Edge.between(route.county(), route.destination()))) continue;
                reachesGate |= route.segments().stream().anyMatch(segment -> segment.fromX() == gateX && segment.toX() == gateX
                        && Math.max(segment.fromZ(), segment.toZ()) == apronZ && Math.min(segment.fromZ(), segment.toZ()) < apronZ);
            }
        }
        helper.assertTrue(reachesGate, "The locally fitted road must meet the north gate's reserved approach");
        helper.succeed();
    }

    private static void checkGateTrace(GameTestHelper helper, List<StructureTemplate.JigsawBlockInfo> gates, int x, int z, int toX, int toZ) {
        helper.assertTrue(gates.stream().anyMatch(gate -> {
            BlockPos door = gate.info().pos();
            Direction outward = JigsawBlock.getFrontFacing(gate.info().state());
            int distance = Math.abs(toX - x) + Math.abs(toZ - z);
            return door.getX() == x && door.getZ() == z &&
                    x + distance * outward.getStepX() == toX && z + distance * outward.getStepZ() == toZ;
        }), "A county preview must approach a real gate from its outward side at " + x + ", " + z);
    }

    private static void checkApproachTurn(GameTestHelper helper, AtlasRoadSegment first, AtlasRoadSegment second) {
        int dx = first.toX() - first.fromX(), dz = first.toZ() - first.fromZ();
        helper.assertTrue(dx * (second.toX() - second.fromX()) + dz * (second.toZ() - second.fromZ()) >= 0,
                "The approach must head away from the gate before turning");
    }

    private static void checkRoadRange(GameTestHelper helper, RegistryAccess registries, ChunkGeneratorStructureState state,
                                       LevelHeightAccessor height, CultivationRealmPlan geography, CultivationRealmPlan.Site site,
                                       CultivationRealmChunkGenerator generator, CountyRoads.Preview defaults) {
        JsonObject options = new JsonObject();
        options.addProperty("settings", "sect:cultivation_realm");
        Codec<CultivationRealmChunkGenerator> codec = CultivationRealmChunkGenerator.CODEC.codec();
        RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
        StructureTemplateManager templates = helper.getLevel().getStructureManager();
        CultivationRealmChunkGenerator decoded = codec.parse(ops, options).getOrThrow();
        helper.assertTrue(decoded.countyRoadMaxDistance() == 2048 && decoded.countyRoadCandidateLimit() == 3,
                "Omitted road options must use the default range and candidate limit");
        List<CountyRoads.Edge> direct = defaults.roads().keySet().stream().filter(e -> defaults.counties().containsKey(e.first())
                && defaults.counties().containsKey(e.second())).toList();
        helper.assertTrue(direct.stream().anyMatch(edge -> defaults.counties().get(edge.first()).atY(0)
                        .distSqr(defaults.counties().get(edge.second()).atY(0)) > 1280 * 1280),
                "The new default range must admit roads above the old 1280-block limit");
        helper.assertTrue(direct.stream().allMatch(edge -> defaults.counties().get(edge.first()).atY(0)
                        .distSqr(defaults.counties().get(edge.second()).atY(0)) <= (double) generator.countyRoadMaxDistance() * generator.countyRoadMaxDistance()),
                "No default road may exceed the configured center distance");
        options = codec.encodeStart(ops, generator).getOrThrow().getAsJsonObject();
        CultivationRealmPlan survey = geography.independentSurvey();
        options.addProperty("county_road_candidate_limit", 2);
        CultivationRealmChunkGenerator fewer = codec.parse(ops, options).getOrThrow();
        CountyRoads.Preview shorterList = CountyRoads.preview(fewer, registries, state, height, templates, survey, site);
        helper.assertTrue(defaults.counties().equals(shorterList.counties()) && !shorterList.roads().isEmpty()
                        && !shorterList.roads().keySet().equals(defaults.roads().keySet()),
                "Changing the candidate budget must replan the network on the same county sites");
        Sect.LOGGER.info("County road previews changed from {} to {} with a candidate limit of {}",
                shorterList.roads().size(), defaults.roads().size(), generator.countyRoadCandidateLimit());
        options.addProperty("county_road_max_distance", 0);
        CultivationRealmChunkGenerator disabled = codec.parse(ops, options).getOrThrow();
        CountyRoads.Preview quiet = CountyRoads.preview(disabled, registries, state, height, templates, survey, site);
        helper.assertTrue(quiet.roads().isEmpty() && !quiet.counties().isEmpty()
                        && defaults.counties().equals(quiet.counties()),
                "Setting road distance to zero must preserve the county sites and disable roads");
    }

    private static void checkCountyRatio(GameTestHelper helper, CultivationRealmChunkGenerator generator, RegistryAccess registries,
                                         ChunkGeneratorStructureState state, CultivationRealmPlan geography,
                                         CultivationRealmPlan.Site site, CountyRoads.Preview preview) {
        long sects = generator.sectForecast(registries, state).survey(geography, site).stream()
                .map(SectForecast.Candidate::root).distinct().count();
        helper.assertTrue(sects > 0 && preview.counties().size() <= Math.round(sects * 2.5) && preview.counties().size() >= sects,
                "The mainland exceeded the budget or produced too few usable belt sites, got "
                        + preview.counties().size() + " counties and " + sects + " sects");
    }

    public static void unifiedSettlements(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        CultivationRealmChunkGenerator generator = CultivationRealmGameTests.defaultGenerator(helper);
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        long seed = 6388536573563243916L;
        RandomState random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        Registry<StructureSet> sets = registries.lookupOrThrow(Registries.STRUCTURE_SET);
        ChunkGeneratorStructureState state = generator.createState(sets, random, seed);
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        StructureManager manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        StructureTemplateManager templates = level.getStructureManager();
        Structure county = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county"))).value();
        ChunkPos rejected = new ChunkPos(-56, -1);
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.Site site = geography.site(0, 0);
        CountyRoads.Preview preview = CountyRoads.preview(generator, registries, state, height, templates, geography, site);
        checkCountyRatio(helper, generator, registries, state, geography, site, preview);
        helper.assertFalse(preview.counties().containsKey(rejected.pack()), "The atlas must omit the former false county");
        helper.assertTrue(preview.roads().keySet().stream().noneMatch(edge -> edge.first() == rejected.pack() || edge.second() == rejected.pack()),
                "The atlas must not draw a road to the rejected county");
        helper.assertTrue(generator.settlements(registries, state).countyPosition(rejected, height, templates).isEmpty(),
                "The settlement plan must reject the false county report");
        ProtoChunk rejectedChunk = new ProtoChunk(rejected, UpgradeData.EMPTY, height, containers, null);
        generator.createStructures(registries, state, manager, rejectedChunk, templates, SectResourceKeys.CULTIVATION_DIMENSION);
        helper.assertTrue(rejectedChunk.getStartForStructure(county) == null, "A rejected atlas county must also be absent from world generation");

        ChunkPos villageRoot = new ChunkPos(-538, -623);
        Structure village = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(
                ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("village_desert"))).value();
        helper.assertTrue(sets.getOrThrow(BuiltinStructureSets.VILLAGES).value().placement().isStructureChunk(state, villageRoot.x(), villageRoot.z()),
                "Expected the reference village placement");
        ProtoChunk villageChunk = new ProtoChunk(villageRoot, UpgradeData.EMPTY, height, containers, null);
        generator.createStructures(registries, state, manager, villageChunk, templates, SectResourceKeys.CULTIVATION_DIMENSION);
        StructureStart start = villageChunk.getStartForStructure(village);
        helper.assertTrue(start != null && start.isValid() && start.getPieces().size() >= 100,
                "The unified planner must generate the complete vanilla desert village");
        helper.assertTrue(villageChunk.getStartForStructure(county) == null, "A village must keep its own role");
        helper.succeed();
    }

    public static void sparseDomains(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        CultivationRealmChunkGenerator generator = CultivationRealmGameTests.defaultGenerator(helper);
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        long seed = 41777;
        RandomState random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        Registry<StructureSet> sets = registries.lookupOrThrow(Registries.STRUCTURE_SET);
        ChunkGeneratorStructureState state = generator.createState(sets, random, seed);
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        StructureManager manager = new StructureManager(level, new WorldOptions(seed, true, false), null);
        StructureTemplateManager templates = level.getStructureManager();
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        CultivationRealmPlan.Site site = geography.site(0, 0);

        Map<Theme, Integer> sampled = new EnumMap<>(Theme.class), retained = new EnumMap<>(Theme.class);
        int radius = Math.ceilDiv(site.reach(), 16);
        for (int x = -radius; x <= radius; x += 17) {
            for (int z = -radius; z <= radius; z += 17) {
                ChunkPos root = new ChunkPos(x, z);
                int blockX = root.getMiddleBlockX(), blockZ = root.getMiddleBlockZ();
                Theme theme = geography.sample(blockX, blockZ).theme();
                helper.assertTrue(theme == geography.themeAt(blockX, blockZ), "The fast theme lookup disagrees with terrain at " + root);
                if (theme == null) continue;
                sampled.merge(theme, 1, Integer::sum);
                if (CultivationSiting.permitsNaturalStructure(seed, root, geography))
                    retained.merge(theme, 1, Integer::sum);
            }
        }
        for (Theme theme : List.of(Theme.DESERT, Theme.FROZEN, Theme.TEMPERATE)) {
            int total = sampled.getOrDefault(theme, 0), allowed = retained.getOrDefault(theme, 0);
            helper.assertTrue(total >= 100 && (theme == Theme.TEMPERATE ? allowed == total
                            : allowed >= 0.45 * total && allowed <= 0.55 * total),
                    "Unexpected structure density for " + theme + ": " + allowed + "/" + total);
        }

        StructureSet portals = sets.getOrThrow(BuiltinStructureSets.RUINED_PORTALS).value();
        RandomSpreadStructurePlacement placement = (RandomSpreadStructurePlacement) portals.placement();
        Set<Theme> kept = EnumSet.noneOf(Theme.class), skipped = EnumSet.noneOf(Theme.class);
        int spacing = placement.spacing();
        for (int x = -radius; x <= radius && (kept.size() < 2 || skipped.size() < 2); x += spacing) {
            for (int z = -radius; z <= radius; z += spacing) {
                ChunkPos root = placement.getPotentialStructureChunk(seed, x, z);
                Theme theme = geography.themeAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
                if (theme != Theme.DESERT && theme != Theme.FROZEN || !placement.isStructureChunk(state, root.x(), root.z()))
                    continue;
                boolean allowed = CultivationSiting.permitsNaturalStructure(seed, root, geography);
                Set<Theme> tested = allowed ? kept : skipped;
                if (tested.contains(theme) || portals.structures().stream().noneMatch(entry -> {
                    Structure structure = entry.structure().value();
                    Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(),
                            random, templates, seed, root, height, structure.biomes()::contains);
                    return structure.findValidGenerationPoint(context).filter(stub -> !stub.getPiecesBuilder().isEmpty()).isPresent();
                })) continue;
                ProtoChunk chunk = new ProtoChunk(root, UpgradeData.EMPTY, height, containers, null);
                generator.createStructures(registries, state, manager, chunk, templates, SectResourceKeys.CULTIVATION_DIMENSION);
                boolean generated = portals.structures().stream().map(entry -> chunk.getStartForStructure(entry.structure().value()))
                        .anyMatch(start -> start != null && start.isValid());
                helper.assertTrue(generated == allowed, "Vanilla portal disagrees with the domain roll at " + root);
                tested.add(theme);
            }
        }
        helper.assertTrue(kept.size() == 2 && skipped.size() == 2, "Both sparse themes must exercise kept and skipped vanilla structures");

        StructureSet strongholds = sets.getOrThrow(BuiltinStructureSets.STRONGHOLDS).value();
        Holder<Structure> stronghold = strongholds.structures().getFirst().structure();
        List<ChunkPos> ringPositions = Objects.requireNonNull(state.getRingPositionsFor((ConcentricRingsStructurePlacement) strongholds.placement()));
        ChunkPos strongholdRoot = ringPositions.stream()
                .filter(root -> CultivationSiting.permitsNaturalStructure(seed, root, geography))
                .filter(root -> stronghold.value().biomes().contains(generator.getBiomeSource().getNoiseBiome(
                        QuartPos.fromBlock(root.getMinBlockX()), 0, QuartPos.fromBlock(root.getMinBlockZ()), random.sampler())))
                .findFirst().orElseThrow();
        ProtoChunk strongholdChunk = new ProtoChunk(strongholdRoot, UpgradeData.EMPTY, height, containers, null);
        generator.createStructures(registries, state, manager, strongholdChunk, templates, SectResourceKeys.CULTIVATION_DIMENSION);
        StructureStart strongholdStart = strongholdChunk.getStartForStructure(stronghold.value());
        helper.assertTrue(strongholdStart != null && strongholdStart.isValid(),
                "Vanilla strongholds must generate at the original state's ring positions");
        helper.succeed();
    }

    public static void county(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos origin = new ChunkPos(44, 44);
        Set<Rotation> rotations = EnumSet.noneOf(Rotation.class);
        Set<String> variants = new HashSet<>();
        Set<String> countyStyles = new HashSet<>();
        for (long seed = 0; seed < 72 && (rotations.size() < 4 || variants.size() < 24 || countyStyles.size() < 4); seed++) {
            StructureStart start = generate(level, "county", origin, seed);
            if (!start.isValid()) continue;
            checkReferences(helper, origin, start.getBoundingBox());
            List<PoolElementStructurePiece> pieces = templatePieces(start);
            String style = path(pieces.getFirst());
            countyStyles.add(style);
            int gates = style.endsWith("crossroads") || style.endsWith("watermarket") ? 4 : 2;
            helper.assertTrue(pieces.size() == 25 + gates, "County should have a base, matching gate approaches and 24 lots");
            rotations.add(pieces.getFirst().getRotation());
            int deck = pieces.getFirst().getPosition().getY();
            for (PoolElementStructurePiece piece : pieces.subList(1, pieces.size())) {
                String template = path(piece);
                if (!template.equals("city/approach")) variants.add(template);
                helper.assertTrue(piece.getPosition().getY() == deck, "A county template lost the shared deck: " + template);
            }
        }
        helper.assertTrue(rotations.size() == 4, "Missing county rotations: " + rotations);
        helper.assertTrue(variants.size() == 24, "Missing weighted county lot variants: " + variants);
        helper.assertTrue(countyStyles.size() == 4, "Missing county styles: " + countyStyles);

        StructureStart example = StructureStart.INVALID_START;
        ChunkPos commandChunk = origin;
        for (int i = 0; i < 24 && !example.isValid(); i++) {
            commandChunk = new ChunkPos(origin.x() + i * 12, origin.z());
            StructureStart candidate = generate(level, "county", commandChunk, level.getSeed());
            if (candidate.isValid() && templatePieces(candidate).size() == 29) example = candidate;
        }
        helper.assertTrue(example.isValid(), "No suitable county site for the game test world seed");
        List<PoolElementStructurePiece> pieces = templatePieces(example);
        PoolElementStructurePiece base = pieces.getFirst();
        BoundingBox bounds = example.getBoundingBox();
        ChunkPos.rangeClosed(ChunkPos.containing(new BlockPos(bounds.minX(), 0, bounds.minZ())),
                ChunkPos.containing(new BlockPos(bounds.maxX(), 0, bounds.maxZ()))).forEach(chunk -> level.getChunk(chunk.x(), chunk.z()));
        try {
            PlaceCommand.placeStructure(level.getServer().createCommandSourceStack().withLevel(level),
                    level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                            .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county"))),
                    commandChunk.getMiddleBlockPosition(base.getPosition().getY()));
        } catch (CommandSyntaxException failure) {
            throw new IllegalStateException("The county could not be placed through the vanilla command", failure);
        }
        for (int z = -12; z <= 124; z++) {
            for (int x = 45; x <= 51; x++) {
                BlockPos floor = at(base, x, 2, z);
                helper.assertTrue(level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP),
                        "County main street has no walking surface at " + floor);
                requireClearance(helper, floor, 4);
            }
        }
        boolean fourGates = pieces.size() == 29;
        if (fourGates) for (int x = -12; x <= 108; x++) {
            for (int z = 54; z <= 58; z++) {
                BlockPos floor = at(base, x, 2, z);
                helper.assertTrue(level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP),
                        "County side gate has no walking surface at " + floor);
                requireClearance(helper, floor, 4);
            }
        }
        for (int z = 0; z <= 112; z++) {
            if (fourGates && Math.abs(z - 56) <= 3) continue;
            for (int x : new int[]{2, 94}) {
                BlockPos wall = at(base, x, 5, z);
                helper.assertFalse(level.isEmptyBlock(wall), "County side wall is broken at " + wall);
            }
        }
        for (int x = 0; x <= 96; x++) {
            if (x >= 45 && x <= 51) continue;
            for (int z : new int[]{2, 110}) {
                BlockPos wall = at(base, x, 5, z);
                helper.assertFalse(level.isEmptyBlock(wall), "County gate wall is broken at " + wall);
            }
        }
        for (PoolElementStructurePiece lot : pieces.subList(1, pieces.size())) {
            if (path(lot).equals("city/approach")) continue;
            // The three-block Song door is anchored in the middle of the opening.
            int doorZ = level.getBlockState(at(lot, 6, 4, 8)).is(BlockRegistry.SONG_WOODEN_DOOR.get()) ? 8 : 7;
            BlockPos door = at(lot, 6, 4, doorZ);
            helper.assertTrue(level.getBlockState(door).is(BlockRegistry.SONG_WOODEN_DOOR.get())
                            && level.isEmptyBlock(door.above()) && level.isEmptyBlock(door.below()),
                    "Missing or obstructed county door at " + door);
            helper.assertTrue(level.getBlockState(door.below(2)).isFaceSturdy(level, door.below(2), Direction.UP),
                    "Missing county threshold at " + door);
            for (int z = doorZ + 1; z <= 13; z++) {
                BlockPos floor = at(lot, 6, 2, z);
                helper.assertFalse(level.isEmptyBlock(floor), "County lot path is missing at " + floor);
                requireClearance(helper, floor, 3);
            }
        }
        helper.succeed();
    }

    public static void countyDock(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // The dock extends past the test template. Give its cross-chunk water and boat clearance
        // their own elevation so neighboring structure fixtures cannot occupy the berths.
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).atY(level.getMaxY() - 32);
        BlockPos bank = origin.offset(14 - Math.floorMod(origin.getX(), 16), 0, 0);
        SectTerrain.Ground coast = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return bank.getY();
            }

            @Override
            public int solidAt(int x, int z) {
                return bank.getY() - (x > bank.getX() ? 4 : 0);
            }
        };
        Set<Integer> counts = new HashSet<>(), headings = new HashSet<>();
        for (long seed = 0; seed < 32; seed++) {
            CountyDock.Layout dock = CountyDock.fit(bank, Direction.EAST, CountyDock.MAX_REACH, coast, _ -> true, seed).orElseThrow();
            counts.add(dock.boats().size());
            dock.boats().forEach(boat -> headings.add(boat.yaw()));
        }
        helper.assertTrue(counts.equals(Set.of(1, 2, 3, 4, 5)) && headings.size() > 20,
                "Dock seeds must vary the boat count from one to five as well as their headings");
        CountyDock.Layout dock = CountyDock.fit(bank, Direction.EAST, CountyDock.MAX_REACH, coast, _ -> true, 41).orElseThrow();
        helper.assertTrue(dock.equals(CountyDock.fit(bank, Direction.EAST, CountyDock.MAX_REACH, coast, _ -> true, 41).orElseThrow()),
                "The dock and boat positions must be repeatable across chunk generation orders");
        helper.assertTrue(dock.end().equals(bank.east(9).above()) && dock.treads().size() == 45,
                "The platform must match the nine-by-five Builder example");
        CountyDock.Layout flush = CountyDock.fit(bank.above(), Direction.EAST, CountyDock.MAX_REACH, coast, _ -> true, 41).orElseThrow();
        helper.assertTrue(flush.treads().stream().noneMatch(SectStairway.Tread::dockEntryStep),
                "An approach already level with the platform must stay flush");

        for (BlockPos pos : BlockPos.betweenClosed(bank.east().north(8).below(4), bank.east(16).south(8)))
            level.setBlock(pos, (pos.getY() == bank.getY() - 4 ? Blocks.STONE : Blocks.WATER).defaultBlockState(), Block.UPDATE_CLIENTS);
        HashSet<ChunkPos> chunks = new HashSet<>();
        for (SectStairway.Tread tread : dock.treads()) chunks.add(ChunkPos.containing(tread.position()));
        for (CountyDock.Boat boat : dock.boats()) chunks.add(ChunkPos.containing(boat.water()));
        RegistryAccess registries = level.registryAccess();
        Identifier dockMaterial = CountyRoadMaterials.choose(registries, SectMaterialSetTags.DOCK, Theme.DESERT, 41);
        CountyRoadMaterials materials = new CountyRoadMaterials(SectMaterialSetTags.ROAD.fallback(), SectMaterialSetTags.BRIDGE.fallback(),
                List.of(CountyRoadMaterials.Dock.between(dock.landing(), dock.end(), dockMaterial)));
        SectStairway.CountyRoute route = new SectStairway.CountyRoute(1, 2, List.of(AtlasRoadSegment.between(bank, dock.end())),
                materials);
        for (ChunkPos chunk : chunks) {
            List<SectStairway.Tread> treads = dock.treads().stream().filter(tread -> ChunkPos.containing(tread.position()).equals(chunk)).toList();
            List<CountyDock.Boat> boats = dock.boats().stream().filter(boat -> ChunkPos.containing(boat.water()).equals(chunk)).toList();
            int[] packed = treads.isEmpty() ? new int[0] : SectStairway.countyRoadPiece(treads, new HashSet<>(), route).packedTreads();
            SectStairway piece = SectStairway.plannedPiece(chunk, packed, treads.isEmpty() ? null : route, boats);
            SectStairway restored = new SectStairway(piece.createTag(StructurePieceSerializationContext.fromLevel(level)));
            helper.assertTrue(restored.boats().equals(boats), "Boat berths changed after saving the road piece");
            if (!treads.isEmpty())
                helper.assertTrue(materials.equals(restored.countyRoute().materials()), "Dock material selection changed after saving");
            BoundingBox bounds = new BoundingBox(chunk.getMinBlockX(), level.getMinY(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), level.getMaxY(), chunk.getMaxBlockZ());
            restored.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), RandomSource.create(1),
                    bounds, chunk, chunk.getWorldPosition());
        }
        for (SectStairway.Tread tread : dock.treads()) {
            BlockPos deck = tread.position();
            if (tread.pier()) {
                helper.assertTrue(level.getBlockState(deck.below(3)).is(Blocks.ACACIA_LOG)
                                && level.getBlockState(deck.above()).is(Blocks.ACACIA_LOG)
                                && level.getBlockState(deck.above(2)).equals(SectRoadLamp.stoneLamp()),
                        "A dock pillar must reach the bed and carry a lamp above the deck");
            } else {
                BlockState slab = level.getBlockState(deck);
                helper.assertTrue(level.getBlockState(deck.below()).is(Blocks.WATER)
                                && slab.is(Blocks.ACACIA_SLAB)
                                && slab.getValue(SlabBlock.TYPE) == (deck.getX() == bank.getX() + 1 ? SlabType.BOTTOM : SlabType.TOP),
                        "The first walkable row must use bottom slabs and the deck must use top slabs across the chunk boundary");
            }
        }
        helper.assertTrue(dock.treads().stream().filter(SectStairway.Tread::pier).count() == 6, "Expected three pairs of dock pillars");
        List<Boat> boats = level.getEntitiesOfClass(Boat.class, new AABB(Vec3.atLowerCornerOf(bank.north(9).below(2)),
                Vec3.atLowerCornerOf(bank.east(17).south(9).above(2))));
        helper.assertTrue(boats.size() == dock.boats().size(), "Expected boats at " + dock.boats()
                + ", found " + boats.stream().map(Boat::blockPosition).toList());
        for (CountyDock.Boat berth : dock.boats())
            helper.assertTrue(boats.stream().anyMatch(boat -> boat.blockPosition().equals(berth.water())
                            && Math.floorMod(Math.round(boat.getYRot()), 360) == berth.yaw()),
                    "Boat must keep its planned water level and random heading");
        helper.succeed();
    }

    public static void countyRoadFallback(GameTestHelper helper) {
        BlockPos start = new BlockPos(0, 65, 0);
        BlockPos finish = new BlockPos(100, 65, 0);
        for (boolean river : new boolean[]{true, false}) {
            SectTerrain.Ground water = new SectTerrain.Ground() {
                @Override
                public int at(int x, int z) {
                    return x >= 35 && x <= 65 ? 64 : 65;
                }

                @Override
                public int solidAt(int x, int z) {
                    return x >= 35 && x <= 65 ? 60 : 65;
                }

                @Override
                public boolean allowsCountyBridge(int x, int z) {
                    return river;
                }
            };
            List<CountyRoadFallbacks.Section> sections = CountyRoadFallbacks.divide(List.of(start, finish), water, _ -> true, 128);
            helper.assertTrue(sections.stream().flatMap(section -> section.trace().stream()).anyMatch(AtlasRoadSegment::ferry) != river,
                    "A river needs a bridge and a lake needs a ferry");
            helper.assertTrue(sections.stream().flatMap(section -> section.treads().stream())
                            .anyMatch(tread -> tread.bridge() && tread.dock() != river),
                    "The water crossing must contain the appropriate physical deck");
            List<CountyRoadFallbacks.Section> shorter = CountyRoadFallbacks.divide(List.of(start, finish), water, _ -> true, 16);
            helper.assertTrue(shorter.stream().flatMap(section -> section.trace().stream()).anyMatch(AtlasRoadSegment::ferry),
                    "A river beyond the configured bridge span needs docks");
        }
        SectTerrain.Ground narrowRiver = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return x >= 45 && x <= 55 ? 64 : 65;
            }

            @Override
            public int solidAt(int x, int z) {
                return x >= 45 && x <= 55 ? 48 : 65;
            }
        };
        List<CountyRoadFallbacks.Section> narrow = CountyRoadFallbacks.divide(List.of(start, new BlockPos(50, 0, 2), finish), narrowRiver, _ -> true, 24);
        helper.assertTrue(narrow.stream().flatMap(section -> section.treads().stream()).anyMatch(tread -> tread.bridge() && !tread.dock())
                        && narrow.stream().flatMap(section -> section.trace().stream()).noneMatch(AtlasRoadSegment::ferry),
                "A short, deep river with a bend must use a bridge");
        List<CountyRoadFallbacks.Section> obstructed = CountyRoadFallbacks.divide(List.of(start, finish), narrowRiver, pos -> pos.getX() != 50, 24);
        helper.assertTrue(obstructed.stream().anyMatch(section -> section.from().equals(start))
                        && obstructed.stream().anyMatch(section -> section.to().equals(finish))
                        && obstructed.stream().flatMap(section -> section.treads().stream()).noneMatch(SectStairway.Tread::dock)
                        && obstructed.stream().flatMap(section -> section.trace().stream()).noneMatch(AtlasRoadSegment::ferry),
                "A short river with a blocked bridge must keep the land approaches without building docks");
        List<CountyRoadFallbacks.Section> cut = CountyRoadFallbacks.divide(List.of(start, finish), (x, z) -> 65,
                pos -> pos.getX() < 42 || pos.getX() > 58, 128);
        helper.assertTrue(cut.stream().anyMatch(section -> section.from().equals(start))
                        && cut.stream().anyMatch(section -> section.to().equals(finish)),
                "A reservation should keep an anchored land approach at either end");
        helper.assertTrue(cut.stream().flatMap(section -> section.treads().stream())
                        .noneMatch(tread -> tread.position().getX() >= 42 && tread.position().getX() <= 58),
                "A severed route must preserve reserved ground");

        SectTerrain.Ground twoInlets = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return this.wet(x) ? 64 : 65;
            }

            @Override
            public int solidAt(int x, int z) {
                return this.wet(x) ? 60 : 65;
            }

            private boolean wet(int x) {
                return x >= 25 && x <= 60 || x >= 102 && x <= 138;
            }
        };
        BlockPos acrossBoth = start.east(170);
        List<CountyRoadFallbacks.Section> inlets = CountyRoadFallbacks.divide(List.of(start, acrossBoth), twoInlets,
                pos -> pos.getZ() != 1 || twoInlets.waterDepth(pos.getX(), pos.getZ()) == 0, 0);
        List<AtlasRoadSegment> inletsTrace = inlets.stream().flatMap(section -> section.trace().stream()).toList();
        helper.assertTrue(inletsTrace.stream().filter(AtlasRoadSegment::ferry).count() == 2
                        && inlets.stream().flatMap(section -> section.treads().stream())
                        .anyMatch(tread -> !tread.bridge() && tread.position().getX() == 80),
                "Alternate docks must connect the paved land between two neighbouring ferry crossings");
        helper.assertTrue(inletsTrace.getFirst().fromX() == start.getX() && inletsTrace.getLast().toX() == acrossBoth.getX(),
                "Both approaches must remain attached");
        for (int i = 1; i < inletsTrace.size(); i++) {
            AtlasRoadSegment a = inletsTrace.get(i - 1);
            AtlasRoadSegment b = inletsTrace.get(i);
            helper.assertTrue(a.toX() == b.fromX() && a.toZ() == b.fromZ(), "The coastal route must be continuous");
        }

        SectTerrain.Ground windingBank = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return 65;
            }

            @Override
            public int solidAt(int x, int z) {
                boolean inlet = x >= 20 && x <= 44 || x >= 60 && x <= 85;
                return inlet && z >= -14 && z <= 16 ? 61 : 65;
            }
        };
        List<CountyRoadFallbacks.Section> pathByRiver = CountyRoadFallbacks.divide(List.of(start, finish), windingBank, _ -> true, 0);
        helper.assertTrue(pathByRiver.stream().flatMap(section -> section.trace().stream()).noneMatch(AtlasRoadSegment::ferry)
                        && pathByRiver.stream().flatMap(section -> section.treads().stream()).noneMatch(SectStairway.Tread::dock)
                        && pathByRiver.getFirst().from().equals(start) && pathByRiver.getLast().to().equals(finish)
                        && pathByRiver.stream().flatMap(section -> section.treads().stream())
                        .anyMatch(tread -> tread.position().getX() == 51 && Math.abs(tread.position().getZ()) > 14),
                "Neighbouring inlets should share a single walkable route on the same bank");
        SectTerrain.Ground steepShore = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return x >= 35 && x < 75 ? 64 : x >= 16 && x < 35 ? 69 : 65;
            }

            @Override
            public int solidAt(int x, int z) {
                return x >= 35 && x < 75 ? 58 : this.at(x, z);
            }
        };
        List<CountyRoadFallbacks.Section> singleDock = CountyRoadFallbacks.divide(List.of(start, finish), steepShore,
                pos -> (pos.getX() < 75 || pos.getX() > 80) && (pos.getX() < 30 || pos.getX() >= 35 || Math.abs(pos.getZ()) < 2), 0);
        helper.assertTrue(singleDock.stream().anyMatch(section -> section.to().equals(new BlockPos(34, 69, 0))
                        && section.treads().stream().noneMatch(SectStairway.Tread::dock)),
                "A narrow shore must have an inland approach up to its dock");
        helper.assertTrue(singleDock.stream().flatMap(section -> section.treads().stream()).anyMatch(tread -> tread.dock() && tread.rise() != null)
                        && singleDock.stream().flatMap(section -> section.trace().stream()).noneMatch(AtlasRoadSegment::ferry),
                "One buildable coast still gets its stair dock when the opposite shore is blocked");

        SectTerrain.Ground hillside = (x, z) -> 65 + Math.clamp(Math.floorDiv((x - 3) * 2, 3), 0, 24);
        BlockPos summit = start.offset(42, 24, 0);
        helper.assertTrue(SectStairway.fitCountyDetour(List.of(start, summit), hillside, _ -> true, 0).isEmpty(),
                "The reference slope should be too steep for a direct road");
        CountyRoadFallbacks.Section switchback = CountyRoadFallbacks.switchback(start, summit, hillside, _ -> true)
                .orElseThrow(() -> new IllegalStateException("No shallow switchback on the reference slope"));
        helper.assertTrue(switchback.treads().stream().anyMatch(tread -> tread.position().getZ() > 12)
                        && switchback.treads().stream().anyMatch(tread -> tread.position().getZ() < -12),
                "A switchback should alternate sides of the direct path");
        helper.assertTrue(switchback.treads().stream().anyMatch(tread -> tread.position().equals(summit)),
                "The switchback should reach the higher endpoint");

        SectTerrain.Ground rockStep = (x, z) -> x < 18 ? 65 : 75;
        List<BlockPos> rockShelf = List.of(start, start.offset(52, 10, 0));
        SectStairway.Route roughRoad = SectStairway.fitCountyRoughRoad(rockShelf, rockStep, _ -> true, false)
                .orElseThrow(() -> new IllegalStateException("No shallow stairs across the rock step"));
        helper.assertTrue(roughRoad.line().get(18).getY() - roughRoad.line().get(17).getY() == 2
                        && roughRoad.surface().stream().anyMatch(SectStairway.Tread::stepLanding),
                "A short two-block rock step should keep a walkable intermediate landing");

        SectTerrain.Ground gradeableHill = (x, z) -> 65 + Math.clamp(Math.floorDiv((x - 8) * 4, 9), 0, 32);
        BlockPos upper = start.offset(88, 32, 0);
        List<BlockPos> hill = List.of(start, upper);
        helper.assertTrue(SectStairway.fitCountyMainRoad(hill, gradeableHill, _ -> true, 0).isPresent(),
                "The gentler reference hillside must also be reachable by the old straight grading");
        List<CountyRoadFallbacks.Section> contour = CountyRoadFallbacks.divide(hill, gradeableHill, _ -> true, 0);
        helper.assertTrue(contour.size() == 1 && contour.getFirst().from().equals(start) && contour.getFirst().to().equals(upper)
                        && contour.getFirst().treads().stream().anyMatch(tread -> tread.position().getZ() > 12)
                        && contour.getFirst().treads().stream().anyMatch(tread -> tread.position().getZ() < -12),
                "A gradeable but steep road should switch back before choosing the straight climb");

        SectTerrain.Ground shoulder = (x, z) -> x >= 26 && x <= 68 && z >= 2 && z <= 8 ? 71 : 65;
        List<BlockPos> levelRoad = List.of(start, start.east(88));
        helper.assertTrue(SectStairway.fitCountyDetour(levelRoad, shoulder, _ -> true, 0).isPresent()
                        && SectStairway.fitCountySurfaceRoad(levelRoad, shoulder, _ -> true, 0, false).isEmpty(),
                "The straight centerline is flat but its uphill lane needs a cut");
        List<CountyRoadFallbacks.Section> aroundShoulder = CountyRoadFallbacks.divide(levelRoad, shoulder, _ -> true, 0);
        helper.assertTrue(aroundShoulder.size() == 1 && aroundShoulder.getFirst().to().equals(levelRoad.getLast())
                        && aroundShoulder.getFirst().treads().stream().anyMatch(tread -> tread.position().getZ() < -8)
                        && aroundShoulder.getFirst().treads().stream().allMatch(tread -> {
                    BlockPos pos = tread.position();
                    return tread.surfaceClearance() && shoulder.solidAt(pos.getX(), pos.getZ()) - pos.getY() <= 2;
                }),
                "The road should go around the uphill shoulder and keep shallow carving across all five lanes");
        helper.succeed();
    }

    public static void countyRoadAtlasCoverage(GameTestHelper helper) {
        List<AtlasRoadSegment> planned = List.of(new AtlasRoadSegment(-24, -24, 40, 40), new AtlasRoadSegment(40, 40, 80, 40, true));
        List<AtlasRoadSegment> shifted = List.of(new AtlasRoadSegment(20, 27, 40, 27), new AtlasRoadSegment(40, 27, 50, 27));
        AtlasRoadCoverage updated = AtlasRoadCoverage.forDisplay(shifted, List.of(new AtlasRoadSegment(0, 0, 80, 0)),
                List.of(), _ -> false);
        helper.assertTrue(updated.paved().equals(shifted) && updated.unpaved().equals(List.of(
                        new AtlasRoadSegment(0, 0, 20, 27), new AtlasRoadSegment(50, 27, 80, 0))),
                "The rough line must join shifted paving and disappear alongside it");
        AtlasRoadSegment failed = new AtlasRoadSegment(-32, 0, 80, 0);
        AtlasRoadSegment beforeGap = new AtlasRoadSegment(0, 0, 16, 0);
        AtlasRoadSegment afterGap = new AtlasRoadSegment(32, 0, 48, 0);
        Set<Long> checked = Set.of(ChunkPos.pack(0, 0), ChunkPos.pack(1, 0), ChunkPos.pack(2, 0));
        AtlasRoadCoverage partial = AtlasRoadCoverage.forDisplay(List.of(beforeGap, afterGap), List.of(failed), List.of(), checked::contains);
        helper.assertTrue(partial.paved().equals(List.of(beforeGap, afterGap)) && partial.unpaved().equals(List.of(
                        new AtlasRoadSegment(-32, 0, 0, 0), new AtlasRoadSegment(48, 0, 80, 0))),
                "A checked empty segment between paved chunks must remain blank while unexplored ends retain their forecast");
        AtlasRoadCoverage unbuilt = AtlasRoadCoverage.forDisplay(List.of(), List.of(new AtlasRoadSegment(-16, 0, 32, 0)), List.of(),
                chunk -> chunk == ChunkPos.pack(0, 0));
        helper.assertTrue(unbuilt.paved().isEmpty() && unbuilt.unpaved().equals(List.of(
                        new AtlasRoadSegment(-16, 0, 0, 0), new AtlasRoadSegment(16, 0, 32, 0))),
                "A checked chunk with no road readings must erase only its share of the forecast");
        List<AtlasRoadSegment> approaches = List.of(new AtlasRoadSegment(-36, -8, -16, -4), new AtlasRoadSegment(16, 4, 36, 8));
        List<AtlasRoadSegment> guide = List.of(new AtlasRoadSegment(-36, -8, 0, 6), new AtlasRoadSegment(0, 6, 36, 8));
        AtlasFootprint village = new AtlasFootprint(-15, -12, 15, 12);
        AtlasRoadCoverage joined = AtlasRoadCoverage.forDisplay(approaches, guide, List.of(village), _ -> false);
        helper.assertTrue(joined.paved().size() == 3 && joined.paved().contains(new AtlasRoadSegment(-16, -4, 16, 4))
                && joined.unpaved().isEmpty(), "A surveyed village must replace the matching gap with one straight link");
        AtlasRoadCoverage unrelated = AtlasRoadCoverage.forDisplay(approaches, guide, List.of(new AtlasFootprint(-15, 20, 15, 36)), _ -> false);
        helper.assertTrue(unrelated.paved().equals(approaches), "An unrelated village must leave the road gap intact");
        AtlasRoadSegment shore = new AtlasRoadSegment(-16, -4, 16, 4, true);
        AtlasRoadCoverage ferry = AtlasRoadCoverage.forDisplay(List.of(approaches.getFirst(), shore, approaches.getLast()), guide,
                List.of(village), _ -> false);
        helper.assertTrue(ferry.paved().equals(approaches) && ferry.ferries().equals(List.of(shore)),
                "A village must preserve a surveyed ferry on the main road layer");
        AtlasRoadCoverage waterForecast = AtlasRoadCoverage.forDisplay(List.of(), List.of(shore), List.of(), chunk -> chunk == ChunkPos.pack(0, 0));
        helper.assertTrue(waterForecast.unpaved().equals(List.of(shore)), "A checked water chunk must not split the forecast ferry");
        AtlasRoadCoverage checkedFerry = AtlasRoadCoverage.forDisplay(List.of(shore), List.of(shore), List.of(), _ -> true);
        helper.assertTrue(checkedFerry.ferries().equals(List.of(shore)) && checkedFerry.unpaved().isEmpty(),
                "An observed ferry must replace its forecast and survive checks of both shores");
        AtlasRoadCoverage missingFerry = AtlasRoadCoverage.forDisplay(List.of(), List.of(shore), List.of(), _ -> true);
        helper.assertTrue(missingFerry.unpaved().isEmpty(), "A forecast ferry disappears after both shores are confirmed without it");
        List<AtlasRoadSegment> coastGuide = List.of(new AtlasRoadSegment(-48, -4, 16, -4),
                new AtlasRoadSegment(16, -4, 32, 4), new AtlasRoadSegment(32, 4, 96, 4));
        List<AtlasRoadSegment> marked = AtlasRoadCoverage.markFerryCrossings(coastGuide, pos -> pos.getX() >= 0 && pos.getX() < 64);
        List<AtlasRoadSegment> sailing = marked.stream().filter(AtlasRoadSegment::ferry).toList();
        helper.assertTrue(sailing.size() == 3 && sailing.contains(new AtlasRoadSegment(16, -4, 32, 4, true))
                        && sailing.getFirst().fromX() == -1 && sailing.getLast().toX() == 64,
                "Sea forecasts must retain the coastal crossings and the in-water bend of the coarse plan");
        Set<Long> checkedSea = Set.of(ChunkPos.pack(-1, -1), ChunkPos.pack(1, -1), ChunkPos.pack(2, 0), ChunkPos.pack(3, 0));
        AtlasRoadCoverage oneShore = AtlasRoadCoverage.forDisplay(List.of(), marked, List.of(), checkedSea::contains);
        helper.assertTrue(oneShore.unpaved().stream().filter(AtlasRoadSegment::ferry).toList().equals(sailing),
                "Surveying the sea and one shore must preserve the full forecast crossing");
        AtlasRoadCoverage twoShores = AtlasRoadCoverage.forDisplay(List.of(), marked, List.of(),
                chunk -> checkedSea.contains(chunk) || chunk == ChunkPos.pack(4, 0));
        helper.assertTrue(twoShores.unpaved().stream().noneMatch(AtlasRoadSegment::ferry),
                "A failed crossing must be removed as a whole after both shores are checked");
        AtlasRoadCoverage fittedFerry = AtlasRoadCoverage.forDisplay(sailing, marked, List.of(), checkedSea::contains);
        helper.assertTrue(fittedFerry.ferries().equals(sailing) && fittedFerry.unpaved().stream().noneMatch(AtlasRoadSegment::ferry),
                "A confirmed crossing replaces its forecast even when only one shore has been checked");
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO));
        SavedDataType<AtlasRoadSurvey> type = AtlasRoadSurvey.type(new ContinentId(0, 0), "_test_" + chunk.pack());
        AtlasRoadSurvey survey = type.factory().create(level);
        survey.recordCounty(11, true);
        survey.recordCounty(12, false);
        survey.recordSection(13, 14, List.of(shifted.getFirst()), chunk.pack());
        AtlasRoadSurvey.Reading revised = survey.recordSection(13, 14, List.of(shifted.getLast()), chunk.pack());
        helper.assertTrue(revised != null && revised.segments().equals(shifted),
                "Two pieces in one chunk must both contribute to the survey");
        Codec<AtlasRoadSurvey> codec = type.codecFactory().create(level);
        JsonElement encoded = codec.encodeStart(JsonOps.INSTANCE, survey).getOrThrow();
        AtlasRoadSurvey restored = codec.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        helper.assertTrue(restored.observedCounty(11) && restored.rejected(12)
                        && restored.recordSection(13, 14, shifted, chunk.pack()) == null,
                "The current survey must retain county checks and complete chunk traces after saving");
        encoded.getAsJsonArray().get(2).getAsJsonObject().remove("road_version");
        helper.assertTrue(codec.parse(JsonOps.INSTANCE, encoded).error().isPresent(), "Unversioned traces must be rejected");

        ContinentId continent = new ContinentId(0, 0);
        AtlasRoadPreviewsS2CPayload.RoadPreview preview = new AtlasRoadPreviewsS2CPayload.RoadPreview(13, 14, sailing, marked, List.of(chunk.pack()));
        AtlasRoadPreviewsS2CPayload roads = new AtlasRoadPreviewsS2CPayload(continent, List.of(preview));
        AtlasMarksS2CPayload pins = new AtlasMarksS2CPayload(continent, List.of(new AtlasMarker(12, 34, AtlasMarker.PIN, "Ferry")));
        ByteBuf buffer = Unpooled.buffer();
        try {
            AtlasRoadPreviewsS2CPayload.STREAM_CODEC.encode(buffer, roads);
            AtlasMarksS2CPayload.STREAM_CODEC.encode(buffer, pins);
            helper.assertTrue(roads.equals(AtlasRoadPreviewsS2CPayload.STREAM_CODEC.decode(buffer))
                            && pins.equals(AtlasMarksS2CPayload.STREAM_CODEC.decode(buffer)) && !buffer.isReadable(),
                    "The current atlas packets must retain observed ferries, predictions and pins");
        } finally {
            buffer.release();
        }

        SectStairway.CountyRoute route = new SectStairway.CountyRoute(11, 12, planned, TEST_ROAD_MATERIALS);
        StructurePieceSerializationContext serializer = StructurePieceSerializationContext.fromLevel(level);
        SectStairway piece = SectStairway.plannedPiece(chunk, new int[0], route);
        CompoundTag saved = piece.createTag(serializer);
        helper.assertTrue(route.equals(new SectStairway(saved).countyRoute()), "A road piece must retain its route, ferry segments and materials after reloading");
        helper.succeed();
    }

    public static void countyRoadGrading(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(45, 16, 65);
        int y = origin.getY();
        SectTerrain.Ground brook = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return this.wet(x) ? y - 1 : y;
            }

            @Override
            public int solidAt(int x, int z) {
                return this.wet(x) ? y - 6 : y;
            }

            private boolean wet(int x) {
                int offset = x - origin.getX();
                return offset >= 20 && offset <= 31;
            }
        };
        for (int x = 0; x <= 52; x++) {
            for (int z = -2; z <= 2; z++) {
                BlockPos column = origin.offset(x, 0, z);
                if (x >= 20 && x <= 31) {
                    level.setBlock(column.below(6), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    for (int depth = 1; depth <= 5; depth++)
                        level.setBlock(column.below(depth), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
                } else level.setBlock(column, Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        SectStairway.Route crossing = SectStairway.connectCountyRoad(List.of(origin, origin.east(52)), brook, _ -> true).orElseThrow();
        List<SectStairway.Tread> deck = crossing.surface().stream().filter(SectStairway.Tread::bridge).toList();
        helper.assertTrue(deck.size() == 60 && deck.stream().mapToInt(tread -> tread.position().getY()).distinct().count() == 1,
                "The twelve wet rows must form one level bridge with a five-block deck");
        Set<BlockPos> piers = new HashSet<>();
        deck.stream().filter(SectStairway.Tread::pier).map(SectStairway.Tread::position).forEach(piers::add);
        helper.assertTrue(!piers.isEmpty() && piers.stream().allMatch(pos -> Math.abs(pos.getZ() - origin.getZ()) == 2
                        && piers.contains(pos.offset(0, 0, 2 * (origin.getZ() - pos.getZ())))),
                "Piers must come in pairs at the outer edges of each support row");
        SectStairway piece = new SectStairway(crossing.surface());
        StructurePieceSerializationContext serializer = StructurePieceSerializationContext.fromLevel(level);
        placeTestPieces(level, List.of(new SectStairway(piece.createTag(serializer))), origin);
        for (SectStairway.Tread tread : deck) {
            BlockPos pos = tread.position();
            Block timber = tread.rise() == null ? Blocks.SPRUCE_PLANKS : Blocks.SPRUCE_STAIRS;
            helper.assertTrue(level.getBlockState(pos).is(timber), "Missing bridge deck at " + pos);
            if (tread.pier())
                helper.assertTrue(level.getBlockState(pos.below(3)).is(Blocks.SPRUCE_LOG), "Missing timber pier");
            else
                helper.assertTrue(level.isEmptyBlock(pos.below()) && level.isEmptyBlock(pos.below(2)), "Bridge obstructs the boat channel");
            if (Math.abs(pos.getZ() - origin.getZ()) == 2)
                helper.assertTrue(level.getBlockState(pos.above()).is(Blocks.DARK_OAK_FENCE), "Missing bridge railing");
        }
        SectTerrain.Ground hollow = (x, z) -> y - Math.max(0, 9 - Math.abs(x - origin.getX() - 26) / 2);
        SectStairway.Route dry = SectStairway.fitCountySurfaceRoad(List.of(origin, origin.east(52)), hollow, _ -> true, 0, false).orElseThrow();
        helper.assertTrue(dry.surface().size() == 53 * 5, "The main road must pave five blocks across each dry row");
        helper.assertTrue(dry.surface().stream().allMatch(tread -> tread.position().getY() <=
                        hollow.at(tread.position().getX(), tread.position().getZ()) + 2),
                "Dry county road must follow the hollow within the two-block fill allowance");

        HashSet<BlockPos> columns = new HashSet<>();
        crossing.surface().forEach(tread -> columns.add(tread.position().atY(0)));
        RegistryAccess registries = level.registryAccess();
        checkBoundaryRoadMaterials(helper, registries, CultivationRealmGameTests.defaultGenerator(helper));
        CountyRoadMaterials materials = new CountyRoadMaterials(CountyRoadMaterials.choose(registries, SectMaterialSetTags.ROAD, Theme.FROZEN, 1),
                CountyRoadMaterials.choose(registries, SectMaterialSetTags.BRIDGE, Theme.FROZEN, 1), List.of());
        SectStairway.CountyRoute road = new SectStairway.CountyRoute(1, 2, List.of(AtlasRoadSegment.between(origin, origin.east(52))),
                materials);
        SectStairway lit = SectStairway.countyRoadPiece(crossing.surface(), new HashSet<>(), road, columns);
        placeTestPieces(level, List.of(new SectStairway(lit.createTag(serializer))), origin);
        helper.assertTrue(level.getBlockState(origin.below()).is(Blocks.DEEPSLATE_BRICKS)
                        && deck.stream().allMatch(tread -> level.getBlockState(tread.position()).is(
                        tread.pier() ? Blocks.DARK_OAK_LOG : tread.rise() == null ? Blocks.DARK_OAK_PLANKS : Blocks.DARK_OAK_STAIRS)),
                "The frozen material tags must supply the actual road foundation and bridge deck");
        int landLamps = 0, bridgeLamps = 0;
        for (SectStairway.Tread tread : crossing.surface()) {
            BlockPos lamp = tread.position().above(2);
            BlockState state = level.getBlockState(lamp);
            if (!state.equals(SectRoadLamp.stoneLamp())) continue;
            helper.assertTrue(Math.abs(lamp.getZ() - origin.getZ()) == 2 && state.canSurvive(level, lamp)
                            && state.getLightEmission(level, lamp) > 11,
                    "A road lamp must stand on a supported edge and emit enough light to melt snow nearby at " + lamp);
            if (tread.bridge()) {
                helper.assertTrue(tread.pier() && level.getBlockState(lamp.below()).is(Blocks.DARK_OAK_LOG)
                                && level.getBlockState(lamp.below(3)).is(Blocks.DARK_OAK_LOG),
                        "Bridge lamps must sit on the extended support piers");
                bridgeLamps++;
            } else landLamps++;
        }
        helper.assertTrue(landLamps >= 3 && bridgeLamps == piers.size(), "Every bridge pier and the main road need lighting");

        BlockPos detour = origin.south(18);
        SectTerrain.Ground bankedTrack = (x, z) -> z == detour.getZ() + 2
                && x >= detour.getX() + 15 && x <= detour.getX() + 35 ? y + 14 : y;
        List<BlockPos> turns = List.of(detour, detour.east(52));
        helper.assertTrue(SectStairway.fitCountyMainRoad(turns, bankedTrack, _ -> true).isEmpty(),
                "The ordinary road should reject the steep side of the track");
        helper.assertTrue(SectStairway.fitCountyDetour(turns, bankedTrack, _ -> true).isEmpty(),
                "A detour must not excavate a steep shoulder when its boardwalk lacks a rock anchor");
        SectTerrain.Ground rockSpine = (x, z) -> bankedTrack.at(x, z + 2);
        helper.assertTrue(SectStairway.fitCountyDetour(turns, rockSpine, _ -> true).isEmpty()
                        && SectStairway.fitCountyMountainRoad(turns, rockSpine, _ -> true, 0).isEmpty(),
                "A rock spine across the middle of the pavement must not become a deep open trench");
        SectTerrain.Ground ridge = (x, z) -> x >= detour.getX() + 16 && x <= detour.getX() + 24 ? y + 14 : y;
        helper.assertTrue(SectStairway.fitCountyGateRoad(turns, ridge, _ -> true, 0, true, false).isEmpty(),
                "The gate transition may not carry its excavation allowance into the hillside");

        BlockPos slope = origin.south(30), bank = slope.south(2), flooded = bank.east(2);
        level.setBlock(bank.below(6), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(flooded.below(6), Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(flooded.below(5), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
        SectTerraceEdge edge = SectTerraceEdge.county(BoundingBox.fromCorners(slope.west(2), slope.east(2)), y,
                ChunkPos.containing(slope));
        placeTestPieces(level, List.of(new SectTerraceEdge(edge.createTag(serializer))), slope);
        helper.assertTrue(level.getBlockState(bank).is(Blocks.GRASS_BLOCK) && level.getBlockState(flooded.below(5)).is(Blocks.WATER),
                "The county shoulder must blend the dry low ground and preserve water");

        BlockPos wall = origin.offset(24, 38, 112);
        BoundingBox footprint = BoundingBox.fromCorners(wall.west(5).north(2), wall.south(2));
        ChunkPos root = ChunkPos.containing(wall.west(96));
        SectTerraceEdge mountain = SectTerraceEdge.county(footprint, wall.getY(), root);
        SectGroundPiece foundation = SectGroundPiece.county(footprint, 24);
        int reach = mountain.getBoundingBox().maxX() - wall.getX();
        helper.assertTrue(reach < 64 && reach > 22, "The slope sample must reach the outer referenced chunk");
        int summit = wall.getY() + 36;
        for (int dx = 0; dx <= reach + 1; dx++) {
            BlockPos column = wall.east(dx);
            for (int height = wall.getY() - 1; height < summit; height++)
                level.setBlock(column.atY(height), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(column.atY(summit), Blocks.SNOW_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(wall.east(2).above(20), Blocks.COAL_ORE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(wall.east(3), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(wall.east(3).above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        placeTestPieces(level, List.of(new SectTerraceEdge(mountain.createTag(serializer)),
                new SectGroundPiece(foundation.createTag(serializer))), wall);
        helper.assertTrue(level.isEmptyBlock(wall.atY(summit)), "The county foundation must clear rock above its usual roof clearance");
        int previous = wall.getY();
        for (int dx = 1; dx <= reach + 1; dx++) {
            BlockPos column = wall.east(dx);
            int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, column.getX(), column.getZ()) - 1;
            helper.assertTrue(surface >= previous && surface <= previous + 2
                            && level.getBlockState(column.atY(surface)).is(Blocks.SNOW_BLOCK),
                    "The snowy shoulder must climb smoothly across chunks at " + column + " (" + previous + " to " + surface + ")");
            previous = surface;
        }
        helper.assertTrue(previous == summit, "The shoulder must rejoin the unmodified mountain within the structure references");
        helper.succeed();
    }

    private static void checkBoundaryRoadMaterials(GameTestHelper helper, RegistryAccess registries, CultivationRealmChunkGenerator generator) {
        long seed = 41777;
        RandomState random = RandomState.create(generator.generatorSettings().value(), registries.lookupOrThrow(Registries.NOISE), seed);
        CultivationRealmPlan plan = CultivationRealmTerrain.plan(random.sampler());
        record Border(Theme theme, int x, int z) {
        }
        for (Border border : List.of(new Border(Theme.FROZEN, 15205, 1046), new Border(Theme.DESERT, -6345, -1800))) {
            BlockPos edge = null;
            for (int z = border.z() - 160; z <= border.z() + 160 && edge == null; z += 4) {
                for (int x = border.x() - 224; x <= border.x() + 224; x++) {
                    if (plan.themeAt(x, z) != border.theme()) continue;
                    BlockPos point = new BlockPos(x, 0, z);
                    ChunkPos chunk = ChunkPos.containing(point);
                    if (plan.themeAt(chunk.getMiddleBlockX(), chunk.getMiddleBlockZ()) != border.theme()) continue;
                    if (plan.themeAt(x - 1, z) == Theme.TEMPERATE || plan.themeAt(x + 1, z) == Theme.TEMPERATE) {
                        edge = point;
                        break;
                    }
                }
            }
            helper.assertTrue(edge != null, "Expected a temperate road shoulder next to " + border.theme());
            List<SectStairway.Tread> paving = List.of(new SectStairway.Tread(edge, null, -1));
            CountyRoadMaterials local = CountyRoadMaterials.forPaving(registries, plan, ChunkPos.containing(edge), paving, seed);
            helper.assertTrue(local.road().equals(Sect.id("weathered_stone"))
                            && CountyRoadMaterials.forBridge(registries, plan, paving, seed).equals(Sect.id("spruce")),
                    "The temperate shoulder must supply both paving and bridge materials at " + edge);
        }
    }

    public static void countyCliffRoute(GameTestHelper helper) {
        BlockPos start = helper.absolutePos(BlockPos.ZERO).above(20);
        BlockPos end = start.east(96);
        SectTerrain.Ground hillside = (x, z) -> {
            int along = x - start.getX(), side = z - start.getZ();
            int ridge = Math.max(0, Math.min(19, Math.min(along - 4, 92 - along) / 3));
            int cut = ridge * Math.clamp(side - 8, 0, 8) / 8;
            int cliff = Math.clamp(Math.min(along - 37, 59 - along), 0, 8);
            int edge = Math.clamp((side - 15) * 4L, 0, cliff);
            return start.getY() + Math.max(0, ridge - cut) - edge;
        };
        Predicate<BlockPos> corridor = pos -> pos.getZ() >= start.getZ() - 3 && pos.getZ() <= start.getZ() + 18;
        SectStairway.Route overRidge = SectStairway.fitCountySurfaceRoad(List.of(start, end), hillside, corridor, 0, false).orElseThrow();
        int high = overRidge.line().stream().mapToInt(BlockPos::getY).max().orElseThrow();
        helper.assertTrue(high > start.getY() + 8, "The direct path must be a plausible route over the ridge");
        List<CountyRoadFallbacks.Section> route = CountyRoadFallbacks.divide(List.of(start, end), hillside, corridor, 0);
        List<SectStairway.Tread> surface = route.stream().flatMap(section -> section.treads().stream()).toList();
        helper.assertTrue(!route.isEmpty() && route.getFirst().from().equals(start) && route.getLast().to().equals(end),
                "The cliff-side route must connect the original entrances");
        helper.assertTrue(surface.stream().filter(SectStairway.Tread::walkway).count() >= 5 * 8,
                "The low route should use a continuous timber boardwalk");
        helper.assertTrue(surface.stream().noneMatch(tread -> tread.position().getY() >= high - 5),
                "The timber boardwalk should avoid the climb over the ridge");
        helper.succeed();
    }

    public static void countyCliffCut(GameTestHelper helper) {
        BlockPos start = new BlockPos(0, 68, 0), end = start.east(192);
        for (int side : new int[]{1, -1}) {
            SectTerrain.Ground hillside = (x, z) -> {
                int depth = 0;
                if (x >= 16 && x <= 23) depth = 3;
                if (x >= 40 && x <= 43 || x >= 80 && x <= 110) depth = 4;
                if (x >= 144 && x <= 152) depth = 16;
                return start.getY() - depth * Math.clamp(2 + (long) side * z, 0, 4) / 4;
            };
            List<BlockPos> path = side == 1 ? List.of(start, end) : List.of(end, start);
            Predicate<BlockPos> clear = pos -> Math.abs(pos.getZ()) <= 2;
            SectStairway.Route road = SectStairway.fitCountySurfaceRoad(path, hillside, clear, 0, false).orElseThrow();
            for (SectStairway.Tread tread : road.surface()) {
                BlockPos p = tread.position();
                int x = p.getX();
                boolean wood = x >= 40 && x <= 43 || x >= 80 && x <= 110 || x >= 144 && x <= 152;
                helper.assertTrue(tread.walkway() == wood, "Wrong material at zero-fill cut " + x + ", " + p);
                if (wood && p.getZ() == 2 * side)
                    helper.assertTrue(tread.rail() && p.getY() == start.getY(),
                            "The exposed edge must be raised to the hillside and fenced at " + p);
            }
            List<CountyRoadFallbacks.Section> split = CountyRoadFallbacks.divide(path, hillside, clear, 0);
            BlockPos joint = start.east(96);
            helper.assertTrue(split.size() == 2 && split.getFirst().to().equals(joint) && split.getLast().from().equals(joint),
                    "Both independently graded road sections must meet at the elevated deck");
            for (CountyRoadFallbacks.Section part : split)
                helper.assertTrue(part.treads().stream().anyMatch(t -> t.position().equals(joint.offset(0, 0, 2 * side))
                        && t.walkway() && t.rail()), "The outer railing must continue through the section joint");
        }
        BlockPos turn = start.east(28);
        SectTerrain.Ground bend = (x, z) -> x == turn.getX() ? start.getY() - Math.clamp(z + 2, 0, 4) : start.getY();
        SectStairway.Route curved = SectStairway.fitCountySurfaceRoad(List.of(start, turn, end.south(2)), bend, _ -> true, 0, false).orElseThrow();
        helper.assertTrue(curved.surface().stream().anyMatch(t -> t.position().equals(turn.south(2)) && t.walkway()),
                "The five-by-five turning footprint must use its transverse road section for the cut");
        helper.succeed();
    }

    public static void countyCliffWalk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos anchor = helper.absolutePos(BlockPos.ZERO).offset(24, 24, 48);
        BlockPos start = new BlockPos(anchor.getX(), anchor.getY(), anchor.getZ() & ~15);
        SectTerrain.Ground hillside = (x, z) -> x < start.getX() + 12 || x > start.getX() + 51 ? start.getY()
                : start.getY() - Math.clamp(3L * (z - start.getZ() + 2) - 1, 0, 8);
        BlockPos end = start.east(64);
        SectStairway.Route route = SectStairway.fitCountySurfaceRoad(List.of(start, end), hillside, _ -> true, 0, false).orElseThrow();
        helper.assertTrue(route.line().getFirst().equals(start) && route.line().getLast().equals(end),
                "The wooden ledge must connect both ends of the road");
        helper.assertTrue(route.surface().stream().filter(SectStairway.Tread::walkway).count() >= 5 * 30
                        && route.surface().stream().noneMatch(SectStairway.Tread::bridge),
                "A continuous dry side slope needs a five-wide boardwalk");
        SectTerrain.Ground openEdge = (x, z) -> z < start.getZ() - 2 && x >= start.getX() + 12 && x <= start.getX() + 51
                ? start.getY() - 8 : hillside.at(x, z);
        helper.assertTrue(SectStairway.fitCountySurfaceRoad(List.of(start, end), openEdge, _ -> true, 0, false)
                        .stream().flatMap(road -> road.surface().stream()).noneMatch(SectStairway.Tread::walkway),
                "A boardwalk must have a solid uphill wall behind its braces");

        for (int x = 0; x <= 64; x++)
            for (int z = -3; z <= 3; z++) {
                BlockPos column = start.offset(x, 0, z);
                int height = hillside.at(column.getX(), column.getZ());
                for (int y = start.getY() - 10; y <= start.getY() + 4; y++)
                    level.setBlock(column.atY(y), (y <= height ? Blocks.STONE : Blocks.AIR).defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        SectStairway.CountyRoute trace = new SectStairway.CountyRoute(1, 2, List.of(AtlasRoadSegment.between(start, end)), TEST_ROAD_MATERIALS);
        Map<ChunkPos, List<SectStairway.Tread>> slices = new HashMap<>();
        for (SectStairway.Tread tread : route.surface())
            slices.computeIfAbsent(ChunkPos.containing(tread.position()), _ -> new ArrayList<>()).add(tread);
        StructurePieceSerializationContext serializer = StructurePieceSerializationContext.fromLevel(level);
        ArrayList<StructurePiece> pieces = new ArrayList<>();
        HashSet<BlockPos> columns = new HashSet<>();
        route.surface().forEach(tread -> columns.add(tread.position().atY(0)));
        slices.forEach((chunk, treads) -> {
            int[] packed = SectStairway.countyRoadPiece(treads, new HashSet<>(), trace, columns).packedTreads();
            SectStairway piece = SectStairway.plannedPiece(chunk, packed, trace);
            pieces.add(new SectStairway(piece.createTag(serializer)));
        });
        placeTestPieces(level, pieces, start);
        int x = start.getX() + 26;
        x += Math.floorMod(-x, 7);
        int row = x - start.getX();
        BlockPos edge = route.line().get(row).south(2);
        BlockState railing = level.getBlockState(edge.above());
        helper.assertTrue(level.getBlockState(edge).is(Blocks.SPRUCE_PLANKS)
                        && (railing.is(Blocks.SPRUCE_FENCE)
                        || railing.is(Blocks.SPRUCE_LOG) && level.getBlockState(edge.above(2)).equals(SectRoadLamp.stoneLamp())),
                "The cliff edge needs a wooden deck and railing");
        for (BlockPos brace : List.of(edge.below(2), edge.north().below(2), edge.north().below(3))) {
            BlockState state = level.getBlockState(brace);
            helper.assertTrue(state.is(Blocks.SPRUCE_LOG), "Missing timber brace at " + brace + ": " + state + "; deck=" + edge);
        }
        helper.assertTrue(level.isEmptyBlock(edge.east().below(4))
                        && level.getBlockState(edge.north(5).below()).is(Blocks.STONE),
                "The boardwalk should keep the open slope and its rock wall");
        int lamps = 0;
        for (SectStairway.Tread tread : route.surface()) {
            if (!tread.walkway()) continue;
            BlockPos lamp = tread.position().above(2);
            if (level.getBlockState(lamp).equals(SectRoadLamp.stoneLamp())) {
                helper.assertTrue(lamp.getZ() == start.getZ() + 2 && level.getBlockState(lamp).canSurvive(level, lamp),
                        "Boardwalk lamps must stand on the outside railing");
                lamps++;
            }
        }
        helper.assertTrue(lamps >= 3, "The boardwalk needs regular lighting across its chunks");
        helper.succeed();
    }

    public static void countyHighBridge(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(40, 48, 64);
        int plateau = origin.getY(), water = plateau - 24;
        SectTerrain.Ground ravine = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return Math.max(water, this.solidAt(x, z));
            }

            @Override
            public int solidAt(int x, int z) {
                int distance = Math.abs(x - origin.getX() - 72);
                return plateau - Math.clamp(36 - distance, 0, 31);
            }
        };
        for (int x = 0; x <= 144; x++) {
            for (int z = -2; z <= 2; z++) {
                BlockPos column = origin.offset(x, 0, z);
                int floor = ravine.solidAt(column.getX(), column.getZ());
                level.setBlock(column.atY(floor), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                for (int y = floor + 1; y <= water; y++)
                    level.setBlock(column.atY(y), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        List<BlockPos> road = List.of(origin, origin.east(144));
        SectStairway.Route crossing = SectStairway.fitCountyMainRoad(road, ravine, _ -> true).orElseThrow();
        List<SectStairway.Tread> deck = crossing.surface().stream().filter(SectStairway.Tread::bridge).toList();
        helper.assertTrue(deck.size() >= 65 * 5 && deck.stream().allMatch(tread -> tread.position().getY() >= plateau - 2),
                "The bridge must carry five lanes over the banks and the ravine at near-plateau height");
        helper.assertTrue(crossing.line().getFirst().equals(road.getFirst()) && crossing.line().getLast().equals(road.getLast()),
                "Raised bridge must preserve both road approaches");
        SectStairway piece = new SectStairway(crossing.surface());
        StructurePieceSerializationContext serializer = StructurePieceSerializationContext.fromLevel(level);
        placeTestPieces(level, List.of(new SectStairway(piece.createTag(serializer))), origin);
        int supportedPiers = 0;
        for (SectStairway.Tread tread : deck) {
            BlockPos pos = tread.position();
            helper.assertTrue(level.getBlockState(pos).is(Blocks.SPRUCE_PLANKS), "Missing high bridge deck at " + pos);
            int floor = ravine.solidAt(pos.getX(), pos.getZ());
            if (tread.pier() && floor + 1 < pos.getY()) {
                helper.assertTrue(level.getBlockState(pos.atY(floor + 1)).is(Blocks.SPRUCE_LOG),
                        "Tall timber pier must reach the solid bed at " + pos + ", floor=" + ravine.solidAt(pos.getX(), pos.getZ()));
                supportedPiers++;
            }
            if (tread.rail())
                helper.assertTrue(level.getBlockState(pos.above()).is(Blocks.DARK_OAK_FENCE), "Missing high bridge guardrail");
        }
        helper.assertTrue(supportedPiers > 0, "The ravine needs at least one timber pier beneath the deck");
        BlockPos channel = origin.east(72).south().atY(water);
        helper.assertTrue(level.getBlockState(channel).is(Blocks.WATER) && level.isEmptyBlock(channel.above(2)),
                "The elevated crossing must preserve the river and overhead clearance");
        List<BlockPos> diagonal = List.of(origin, origin.east(144).south(25));
        SectStairway.Route diagonalBridge = SectStairway.fitCountyMainRoad(diagonal, ravine, _ -> true).orElseThrow();
        Map<BlockPos, SectStairway.Tread> rails = new HashMap<>();
        for (SectStairway.Tread tread : diagonalBridge.surface())
            if (tread.bridge() && tread.rail()) rails.put(tread.position(), tread);
        for (boolean south : new boolean[]{false, true}) {
            List<BlockPos> side = rails.keySet().stream().filter(pos -> {
                int offset = pos.getX() - origin.getX();
                return (pos.getZ() > origin.getZ() + Math.round(offset * 25.0 / 144)) == south;
            }).sorted(Comparator.comparingInt(BlockPos::getX)).toList();
            Set<BlockPos> connected = new HashSet<>();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            queue.add(side.getFirst());
            while (!queue.isEmpty()) {
                BlockPos pos = queue.removeFirst();
                if (!connected.add(pos)) continue;
                for (Direction direction : Direction.Plane.HORIZONTAL)
                    if ((rails.get(pos).railConnections() & 1 << direction.get2DDataValue()) != 0
                            && rails.containsKey(pos.relative(direction))) queue.add(pos.relative(direction));
            }
            helper.assertTrue(side.size() > 40 && connected.containsAll(side),
                    "Each diagonal bridge railing must be continuous through all its corners and chunk borders");
        }

        SectTerrain.Ground broadRiver = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return this.solidAt(x, z) == plateau ? plateau : plateau - 1;
            }

            @Override
            public int solidAt(int x, int z) {
                return Math.abs(x - origin.getX() - 72) < 24 ? plateau - 5 : plateau;
            }
        };
        SectStairway.Route lowBridge = SectStairway.fitCountyMainRoad(road, broadRiver, _ -> true).orElseThrow();
        helper.assertTrue(lowBridge.surface().stream().filter(SectStairway.Tread::bridge).count() == 47 * 5,
                "A broad river must use a longer bridge even when its floodplain has no high banks");
        helper.succeed();
    }

    public static void countyDryBridge(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(48, 68, 48);
        int bank = origin.getY(), bottom = bank - 23;
        SectTerrain.Ground ravine = (x, z) -> x - origin.getX() >= 18 && x - origin.getX() <= 45 ? bottom : bank;
        List<BlockPos> controls = List.of(origin, origin.east(64));
        SectStairway.Route crossing = SectStairway.fitCountySurfaceRoad(controls, ravine, _ -> true, 64, false).orElseThrow();
        helper.assertTrue(crossing.line().getFirst().equals(controls.getFirst()) && crossing.line().getLast().equals(controls.getLast()),
                "A dry bridge must preserve both road approaches");
        List<SectStairway.Tread> deck = crossing.surface().stream().filter(SectStairway.Tread::bridge).toList();
        helper.assertTrue(deck.size() == 28 * 5 && deck.stream().allMatch(tile -> tile.position().getY() == bank),
                "The dry gorge must have a level five-block deck at bank height");
        for (SectStairway.Tread tread : deck)
            level.setBlock(tread.position().atY(bottom), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        RegistryAccess registries = level.registryAccess();
        Identifier timber = CountyRoadMaterials.choose(registries, SectMaterialSetTags.BRIDGE, Theme.DESERT, level.getSeed());
        CountyRoadMaterials materials = new CountyRoadMaterials(SectMaterialSetTags.ROAD.fallback(), timber, List.of());
        SectStairway.CountyRoute route = new SectStairway.CountyRoute(1, 2, List.of(AtlasRoadSegment.between(origin, origin.east(64))), materials);
        SectStairway bridge = SectStairway.countyRoadPiece(crossing.surface(), new HashSet<>(), route);
        StructurePieceSerializationContext serializer = StructurePieceSerializationContext.fromLevel(level);
        SectStairway restored = new SectStairway(bridge.createTag(serializer));
        helper.assertTrue(route.equals(restored.countyRoute()), "The dry bridge must retain its material set after saving");
        placeTestPieces(level, List.of(restored), origin);
        helper.assertTrue(deck.stream().anyMatch(SectStairway.Tread::pier) && deck.stream().filter(SectStairway.Tread::pier)
                        .allMatch(tread -> level.getBlockState(tread.position().atY(bottom + 1)).is(Blocks.ACACIA_LOG)),
                "Dry bridge piers must reach the gorge floor");
        helper.assertTrue(level.getBlockState(origin.east(25)).is(Blocks.ACACIA_PLANKS),
                "The desert bridge must use its material set deck");
        Set<BlockPos> piers = new HashSet<>();
        deck.stream().filter(SectStairway.Tread::pier).map(SectStairway.Tread::position).forEach(piers::add);
        for (int z : new int[]{-2, 2}) {
            for (int x = 18; x <= 45; x++) {
                BlockPos post = origin.offset(x, 1, z);
                BlockState fence = level.getBlockState(post);
                if (piers.contains(post.below())) {
                    helper.assertTrue(fence.is(Blocks.ACACIA_LOG) && level.getBlockState(post.above()).equals(SectRoadLamp.stoneLamp()),
                            "The desert bridge must extend its material set pillar up to the lamp at " + post);
                    continue;
                }
                helper.assertTrue(fence.is(Blocks.ACACIA_FENCE), "Expected the material set fence at " + post);
                helper.assertTrue(fence.getValue(CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(Direction.WEST)) == (x > 18)
                                && fence.getValue(CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(Direction.EAST)) == (x < 45),
                        "The bridge railing must join along its edge across chunk seams at " + post);
            }
        }
        for (BlockPos end : controls)
            for (int z = -2; z <= 2; z++)
                helper.assertTrue(level.isEmptyBlock(end.offset(0, 1, z)), "The bridge entrance must stay open");
        helper.assertTrue(SectStairway.fitCountySurfaceRoad(controls, ravine, _ -> true, 20, false).isEmpty(),
                "The configured bridge span must apply on dry land");

        SectTerrain.Ground dip = (x, z) -> bank - Math.max(0, 6 - Math.abs(x - origin.getX() - 32) / 2);
        SectStairway.Route followingGround = SectStairway.fitCountySurfaceRoad(controls, dip, _ -> true, 0, false).orElseThrow();
        helper.assertTrue(followingGround.line().get(32).getY() <= bank - 4,
                "The reference dip must allow an ordinary road that drops and immediately climbs");
        SectStairway.Route acrossDip = SectStairway.fitCountySurfaceRoad(controls, dip, _ -> true, 32, false).orElseThrow();
        helper.assertTrue(acrossDip.line().get(32).getY() <= bank - 4
                        && acrossDip.surface().stream().noneMatch(SectStairway.Tread::bridge),
                "A wide, gently sloped dip should keep a graded road");

        SectTerrain.Ground narrowDip = (x, z) -> bank - Math.max(0, 5 - Math.abs(x - origin.getX() - 32));
        SectStairway.Route acrossNarrowDip = SectStairway.fitCountySurfaceRoad(controls, narrowDip, _ -> true, 32, false).orElseThrow();
        helper.assertTrue(acrossNarrowDip.surface().stream().anyMatch(tread -> tread.position().equals(origin.east(32)) && tread.bridge()),
                "A steep five-block dip should still get a deck at shoulder height");

        BlockPos fillStart = origin.south(12);
        SectTerrain.Ground shallow = (x, z) -> x > fillStart.getX() && x < fillStart.getX() + 4 ? bank - 2 : bank;
        SectStairway.Route shortRoad = SectStairway.fitCountySurfaceRoad(List.of(fillStart, fillStart.east(4)), shallow, _ -> true, 16, false)
                .orElseThrow();
        BlockPos middle = fillStart.east(2);
        level.setBlock(middle.below(2), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        placeTestPieces(level, List.of(new SectStairway(shortRoad.surface())), fillStart);
        helper.assertTrue(shortRoad.surface().stream().noneMatch(SectStairway.Tread::bridge)
                        && level.getBlockState(middle).is(Blocks.POLISHED_ANDESITE) && level.getBlockState(middle.below()).blocksMotion(),
                "A two-block dip should keep a grounded road instead of a short timber deck");

        BlockPos upperBank = origin.east(20).above(8);
        SectTerrain.Ground steepDip = (x, z) -> x <= origin.getX() ? bank : x < upperBank.getX() ? bank - 9 : bank + 8;
        for (List<BlockPos> ends : List.of(List.of(origin, upperBank), List.of(upperBank, origin))) {
            SectStairway.Route connector = SectStairway.fitCountyGapBridge(ends.getFirst(), ends.getLast(), steepDip, _ -> true, 24).orElseThrow();
            helper.assertTrue(connector.line().getFirst().equals(ends.getFirst()) && connector.line().getLast().equals(ends.getLast())
                            && connector.surface().stream().anyMatch(tread -> tread.bridge() && tread.rise() != null),
                    "A dry bridge must connect fixed road ends eight blocks apart in elevation over a twenty-row gap");
        }
        helper.succeed();
    }

    public static void countySlopedBridge(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(28, 91, 40);
        int y = origin.getY();
        BlockPos far = origin.east(76).south(21).above(5);
        SectTerrain.Ground gorge = (x, z) -> {
            int row = x - origin.getX();
            if (row < 20) return y;
            if (row <= 56) return y - 20;
            return y + 5;
        };
        SectStairway.Route dry = SectStairway.fitCountySurfaceRoad(List.of(origin, far), gorge, _ -> true, 64, false).orElseThrow();
        List<SectStairway.Tread> dryDeck = dry.surface().stream().filter(SectStairway.Tread::bridge).toList();
        helper.assertTrue(dry.line().getFirst().equals(origin) && dry.line().getLast().equals(far)
                        && dryDeck.size() == 37 * 5
                        && dryDeck.stream().mapToInt(tread -> tread.position().getY()).distinct().count() == 6,
                "A diagonal bridge must connect the two differently elevated abutments");
        for (SectStairway.Tread tread : dryDeck) {
            BlockPos pos = tread.position();
            level.setBlock(pos.atY(y - 20), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        StructurePieceSerializationContext serializer = StructurePieceSerializationContext.fromLevel(level);
        SectStairway piece = new SectStairway(dry.surface());
        placeTestPieces(level, List.of(new SectStairway(piece.createTag(serializer))), origin);
        helper.assertTrue(dryDeck.stream().anyMatch(tread -> tread.rise() != null)
                        && dryDeck.stream().filter(tread -> tread.rise() != null)
                        .allMatch(tread -> level.getBlockState(tread.position()).is(Blocks.SPRUCE_STAIRS)),
                "A saved sloped bridge must place wooden stairs at each deck rise");
        helper.assertTrue(SectStairway.fitCountySurfaceRoad(List.of(origin, far), gorge,
                        point -> point.getX() != origin.getX() + 32, 64, false).isEmpty(),
                "The bridge footprint must respect the reserved column");

        BlockPos bank = origin.south(26);
        int waterStart = 6, waterEnd = 38;
        SectTerrain.Ground river = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                int row = x - bank.getX();
                if (row < waterStart || row > waterEnd) return this.solidAt(x, z);
                return y - 3 + (row - waterStart) / 6;
            }

            @Override
            public int solidAt(int x, int z) {
                int row = x - bank.getX();
                return row < waterStart ? y : row <= waterEnd ? y - 6 : y + 5;
            }
        };
        SectStairway.Route wet = SectStairway.fitCountySurfaceRoad(List.of(bank, bank.east(46).above(5)), river, _ -> true, 48, false).orElseThrow();
        List<SectStairway.Tread> wetDeck = wet.surface().stream().filter(SectStairway.Tread::bridge).toList();
        helper.assertTrue(wetDeck.size() >= 5 * (waterEnd - waterStart + 1)
                && wetDeck.stream().mapToInt(tread -> tread.position().getY()).distinct().count() > 1
                && wetDeck.stream().allMatch(tread -> {
            BlockPos pos = tread.position();
            return river.waterDepth(pos.getX(), pos.getZ()) == 0 || pos.getY() - river.at(pos.getX(), pos.getZ()) >= 3;
        }), "A river bridge should accommodate stepped water levels with two blocks of boat clearance");

        SectTerrain.Ground riverValley = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return Math.max(y - 21, this.solidAt(x, z));
            }

            @Override
            public int solidAt(int x, int z) {
                int row = x - bank.getX();
                if (row < 46) return y - Math.clamp(row - 16, 0, 27);
                return y + 8 - Math.clamp(76 - row, 0, 35);
            }
        };
        List<BlockPos> crossing = List.of(bank, bank.east(96).above(8));
        for (List<BlockPos> waypoints : List.of(crossing, crossing.reversed())) {
            SectStairway.Route high = SectStairway.fitCountySurfaceRoad(waypoints, riverValley, _ -> true, 80, false).orElseThrow();
            helper.assertTrue(high.line().stream().allMatch(pos -> pos.getY() >= y - 2)
                            && high.surface().stream().anyMatch(tread -> tread.bridge() && tread.position().getX() == bank.getX() + 24)
                            && high.surface().stream().anyMatch(tread -> tread.bridge() && tread.position().getX() == bank.getX() + 68
                            && tread.position().getY() >= y + 4),
                    "The deck must span both dry slopes to reach unequal valley shoulders without descending into the ravine");
        }
        helper.succeed();
    }

    public static void countyDiagonalWidth(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos start = helper.absolutePos(BlockPos.ZERO).offset(28, 219, 40);
        SectTerrain.Ground flat = (x, z) -> start.getY();
        for (int offset : new int[]{0, 40, -40}) {
            BlockPos end = start.east(40).south(offset);
            SectStairway.Route route = SectStairway.fitCountySurfaceRoad(List.of(start, end), flat, _ -> true, 0, false).orElseThrow();
            int width = offset == 0 ? 5 : 7;
            if (offset == 40) {
                SectStairway piece = new SectStairway(route.surface());
                StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
                placeTestPieces(level, List.of(new SectStairway(piece.createTag(serialization))), start);
            }
            for (int x = 0; x <= 40; x++) {
                int column = start.getX() + x;
                long lanes = route.surface().stream().filter(tread -> tread.position().getX() == column).count();
                int expected = x == 0 || x == 40 ? 5 : width;
                helper.assertTrue(lanes == expected,
                        "Incorrect transverse width at column " + x + " for offset " + offset);
                if (offset == 40) {
                    BlockPos center = start.east(x).south(x);
                    for (int lane = -expected / 2; lane <= expected / 2; lane++) {
                        helper.assertTrue(level.getBlockState(center.south(lane)).is(Blocks.POLISHED_ANDESITE),
                                "Missing diagonal paving at column " + x + ", lane " + lane);
                    }
                }
            }
        }

        BlockPos end = start.east(40).south(40);
        SectStairway.Route constrained = SectStairway.fitCountySurfaceRoad(List.of(start, end), flat,
                pos -> Math.abs((pos.getZ() - start.getZ()) - (pos.getX() - start.getX())) <= 2, 0, false).orElseThrow();
        helper.assertTrue(constrained.surface().size() == 41 * 5, "Keep a passable road inside a reserved corridor");

        SectTerrain.Ground gorge = (x, z) -> x <= start.getX() + 3 || x >= end.getX() - 3 ? start.getY() : start.getY() - 20;
        SectStairway.Route bridge = SectStairway.fitCountyGapBridge(start, end, gorge, _ -> true, 64).orElseThrow();
        int middleX = start.getX() + 20, middleZ = start.getZ() + 20;
        List<SectStairway.Tread> deck = bridge.surface().stream().filter(tread -> tread.position().getX() == middleX).toList();
        helper.assertTrue(deck.size() == 7 && deck.stream().allMatch(SectStairway.Tread::bridge),
                "The diagonal gap bridge needs the same transverse width as the main road");

        List<BlockPos> curve = List.of(start, start.east(15).south(9), start.east(25).south(18), start.east(40).south(27));
        SectTerrain.Ground river = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return this.solidAt(x, z) == start.getY() ? start.getY() : start.getY() - 4;
            }

            @Override
            public int solidAt(int x, int z) {
                int offset = x - start.getX();
                return offset < 8 || offset > 32 ? start.getY() : start.getY() - 10;
            }
        };
        for (SectTerrain.Ground ground : List.of(flat, river)) {
            SectStairway.Route fit = SectStairway.fitCountySurfaceRoad(curve, ground, _ -> true, 48, false).orElseThrow();
            Map<Integer, @NotNull List<SectStairway.Tread>> columns = fit.surface().stream().collect(Collectors.groupingBy(tread -> tread.position().getX()));
            for (List<SectStairway.Tread> row : columns.values()) {
                helper.assertTrue(row.size() <= 7, "A shallow curve must not add square pads to its pavement at " + row.getFirst().position());
                for (SectStairway.Tread tread : row) {
                    if (!tread.pier()) continue;
                    int z = tread.position().getZ();
                    helper.assertTrue(row.stream().allMatch(tile -> tile.position().getZ() <= z)
                                    || row.stream().allMatch(tile -> tile.position().getZ() >= z),
                            "Curved bridge piers must stay on the edge of the deck at " + tread.position());
                }
            }
            if (ground == river)
                helper.assertTrue(fit.surface().stream().anyMatch(SectStairway.Tread::bridge)
                                && fit.surface().stream().filter(SectStairway.Tread::pier).count() >= 2,
                        "The curved water crossing must keep its deck and paired piers");
        }

        BlockPos corner = start.east(20);
        SectStairway.Route elbow = SectStairway.fitCountySurfaceRoad(List.of(start, corner, corner.south(20)),
                flat, _ -> true, 0, false).orElseThrow();
        helper.assertTrue(elbow.surface().stream().noneMatch(tread -> tread.position().equals(corner.east(2).north(2)))
                        && elbow.surface().stream().anyMatch(tread -> tread.position().equals(corner.east().north())),
                "A right-angle turn should round the exposed corner without leaving a hole in the turn");

        SectTerrain.Ground hillside = (x, z) -> start.getY() - Math.clamp((z - start.getZ()) - (x - start.getX()) + 3, 0, 6);
        SectStairway.Route walk = SectStairway.fitCountySurfaceRoad(List.of(start, end), hillside, _ -> true, 0, false).orElseThrow();
        List<SectStairway.Tread> ledge = walk.surface().stream().filter(tread -> tread.position().getX() == middleX).toList();
        helper.assertTrue(ledge.size() == 7 && ledge.stream().allMatch(SectStairway.Tread::walkway)
                        && ledge.stream().anyMatch(tread -> tread.position().getZ() == middleZ + 3 && tread.rail()),
                "The boardwalk must widen and move its railing to the outside edge");

        BlockPos slopeStart = start.offset(80, 0, -80);
        BlockPos slopeEnd = slopeStart.east(40).south(40).above(6);
        SectTerrain.Ground slopingHillside = (x, z) -> {
            int along = x - slopeStart.getX();
            int across = z - slopeStart.getZ() - along;
            return slopeStart.getY() + Math.clamp(along / 6, 0, 6) - Math.clamp(across + 3, 0, 6);
        };
        SectStairway.Route sloped = SectStairway.fitCountySurfaceRoad(List.of(slopeStart, slopeEnd), slopingHillside, _ -> true, 0, false).orElseThrow();
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        SectStairway slopedPiece = new SectStairway(sloped.surface());
        placeTestPieces(level, List.of(new SectStairway(slopedPiece.createTag(serialization))), slopeStart);
        int rises = 0, seams = 0;
        for (int i = 6; i < 34; i++) {
            BlockPos current = sloped.line().get(i).south(3);
            BlockPos next = sloped.line().get(i + 1).south(3);
            BlockPos railCorner = next.north();
            assertRailingConnection(helper, current, railCorner, Direction.EAST, Blocks.DARK_OAK_FENCE);
            assertRailingConnection(helper, railCorner, next, Direction.SOUTH, Blocks.DARK_OAK_FENCE);
            if (current.getY() != next.getY()) rises++;
            if (!ChunkPos.containing(current).equals(ChunkPos.containing(next))) seams++;
        }
        helper.assertTrue(rises > 0 && seams > 0, "The sloped railing sample must include rises and chunk seams");
        helper.succeed();
    }

    private static void assertRailingConnection(GameTestHelper helper, BlockPos a, BlockPos b, Direction along, Block fence) {
        ServerLevel level = helper.getLevel();
        int railY = Math.max(a.getY(), b.getY()) + 1;
        BlockPos first = a.atY(railY), second = b.atY(railY);
        BlockState front = Block.updateFromNeighbourShapes(level.getBlockState(first), level, first);
        BlockState back = Block.updateFromNeighbourShapes(level.getBlockState(second), level, second);
        helper.assertTrue(front.is(fence) && front.getValue(CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(along))
                        && back.is(fence) && back.getValue(CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(along.getOpposite())),
                "The railing must stay connected after updating neighbor shapes at " + first + " / " + second);
    }

    public static void countyRoadMerge(GameTestHelper helper) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).above(16);
        SectTerrain.Ground ground = (x, z) -> origin.getY();
        List<BlockPos> trunk = List.of(origin, origin.east(140));
        List<BlockPos> branch = List.of(origin.south(36), origin.east(24).south(24),
                origin.east(116).south(24), origin.east(140).south(36));
        List<BlockPos> crossing = List.of(origin.east(70).north(70), origin.east(70).south(70));
        CountyRoadMerge.Path main = roadPath(trunk, ground), secondary = roadPath(branch, ground);
        for (CountyRoadMerge.Path owner : List.of(main, roadPath(trunk.reversed(), ground))) {
            CountyRoadMerge.Overlap overlap = CountyRoadMerge.overlap(secondary, owner).orElseThrow();
            CountyRoadMerge.Path merged = CountyRoadMerge.join(secondary, owner, overlap, ground, _ -> true).orElseThrow();
            helper.assertTrue(merged.road().line().getFirst().equals(branch.getFirst())
                            && merged.road().line().getLast().equals(branch.getLast()),
                    "A shared road must keep both of the branch endpoints");
            for (int x = 48; x < 92; x++) {
                BlockPos middle = origin.east(x);
                int laneCount = 0;
                for (SectStairway.Tread tread : merged.road().surface())
                    if (tread.position().getX() == middle.getX() && Math.abs(tread.position().getZ() - middle.getZ()) <= 7)
                        laneCount++;
                helper.assertTrue(laneCount == 9 && merged.road().line().contains(middle), "Expected one shared nine-block road at " + middle);
            }
            helper.assertTrue(CountyRoadMerge.join(secondary, owner, overlap, ground, pos -> pos.getZ() >= origin.getZ() + 2).isEmpty(),
                    "A shared route must reject a blocked branch");
            BlockPos blockedShoulder = origin.east(70).south(3).atY(0);
            CountyRoadMerge.Path tapered = CountyRoadMerge.join(secondary, owner, overlap, ground, pos -> !pos.equals(blockedShoulder)).orElseThrow();
            HashSet<BlockPos> columns = new HashSet<>();
            tapered.road().surface().forEach(tread -> columns.add(tread.position()));
            for (int dx = 0; dx <= 11; dx++) {
                int halfWidth = dx <= 5 ? 2 : dx <= 10 ? 3 : 4;
                for (int sign : new int[]{-1, 1}) {
                    BlockPos middle = origin.east(70 + sign * dx);
                    for (int dz = 2; dz <= 4; dz++)
                        helper.assertTrue(columns.contains(middle.south(dz)) == (dz <= halfWidth)
                                        && columns.contains(middle.north(dz)) == (dz <= halfWidth),
                                "Shared shoulders must taper symmetrically past a blocked column, at " + middle);
                }
            }
        }
        helper.assertTrue(CountyRoadMerge.overlap(main, roadPath(crossing, ground)).isEmpty(), "Crossing roads must keep their paths");
        CountyRoadMerge.Path raised = roadPath(trunk.stream().map(pos -> pos.above(4)).toList(), (x, z) -> origin.getY() + 4);
        helper.assertTrue(CountyRoadMerge.overlap(main, raised).isEmpty(), "Roads on separate grades must keep their paths");
        CountyRoadMerge.Path third = roadPath(List.of(origin, origin.east(72), origin.east(110).south(24), origin.east(150).south(54)), ground);
        CountyRoadMerge.Path junction = CountyRoadMerge.join(third, main, CountyRoadMerge.overlap(third, main).orElseThrow(),
                ground, _ -> true).orElseThrow();
        helper.assertTrue(junction.road().line().getFirst().equals(origin)
                        && junction.road().line().getLast().equals(third.road().line().getLast())
                        && junction.road().line().contains(origin.east(55)) && main.road().line().getLast().equals(origin.east(140)),
                "Three counties must be able to share one exit before splitting at a junction");

        SectTerrain.Ground river = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return x >= origin.getX() + 245 && x <= origin.getX() + 274 ? origin.getY() - 1 : origin.getY();
            }

            @Override
            public int solidAt(int x, int z) {
                int surface = this.at(x, z);
                return surface == origin.getY() ? surface : surface - 4;
            }
        };
        CountyRoadMerge.Path throughBridge = roadPath(List.of(origin, origin.east(800)), river);
        CountyRoadMerge.Path otherBridge = roadPath(List.of(origin.east(730).south(198), origin.east(460).south(140),
                origin.east(115).south(40), origin.east(40), origin), river);
        CountyRoadMerge.Path sharedBridge = CountyRoadMerge.joinAtGate(otherBridge, throughBridge, river, _ -> true).orElseThrow();
        helper.assertTrue(sharedBridge.road().line().getFirst().equals(otherBridge.road().line().getFirst())
                        && sharedBridge.road().line().getLast().equals(origin)
                        && sharedBridge.road().line().contains(origin.east(310)),
                "Roads must keep both endpoints and share their approach from the far bank");
        helper.assertTrue(sharedBridge.road().surface().stream().anyMatch(SectStairway.Tread::bridge)
                        && sharedBridge.road().surface().stream().filter(SectStairway.Tread::bridge)
                        .allMatch(tread -> Math.abs(tread.position().getZ() - origin.getZ()) <= SectStairway.COUNTY_ROAD_HALF_WIDTH),
                "The branch should reach the shared bridge without building its own parallel deck");
        List<BlockPos> mainLine = throughBridge.road().line(), sharedLine = sharedBridge.road().line().reversed();
        int lastRow = Math.min(mainLine.size(), sharedLine.size()) - 37;
        int split = 0;
        while (split <= lastRow && sharedLine.get(split).distSqr(mainLine.get(split)) <= 16)
            split++;
        helper.assertTrue(split <= lastRow, "The shared bridge must lead to two separate branches");
        BlockPos fork = mainLine.get(Math.max(0, split - 5));
        BlockPos continuation = mainLine.get(split + 36).subtract(fork).atY(0);
        BlockPos exit = sharedLine.get(split + 36).subtract(fork).atY(0);
        double forkAngle = Math.toDegrees(Math.atan2(Math.abs(continuation.getX() * exit.getZ() - continuation.getZ() * exit.getX()),
                continuation.getX() * exit.getX() + continuation.getZ() * exit.getZ()));
        helper.assertTrue(forkAngle >= 48 && forkAngle <= 72, "A shallow approach should open to approximately 60 degrees, got " + forkAngle);

        CountyRoadMerge.Path wideApproach = roadPath(List.of(origin, origin.east(120).south(260)), ground);
        helper.assertTrue(CountyRoadMerge.joinAtGate(wideApproach, main, ground, _ -> true).isEmpty(),
                "Roads already leaving the gate more than 45 degrees apart must keep separate approaches");
        helper.succeed();
    }

    private static CountyRoadMerge.Path roadPath(List<BlockPos> waypoints, SectTerrain.Ground ground) {
        return new CountyRoadMerge.Path(waypoints, SectStairway.connectCountyRoad(waypoints, ground, _ -> true).orElseThrow());
    }

    public static void countySharedRoadForks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        CultivationRealmChunkGenerator generator = CultivationRealmGameTests.defaultGenerator(helper);
        NoiseGeneratorSettings settings = generator.generatorSettings().value();
        long seed = 5199145417872916283L;
        RandomState random = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkGeneratorStructureState state = generator.createState(registries.lookupOrThrow(Registries.STRUCTURE_SET), random, seed);
        LevelHeightAccessor height = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
        CultivationRealmPlan geography = CultivationRealmTerrain.plan(random.sampler());
        CountyRoads.Preview preview = CountyRoadPlans.gateForecast(generator, registries, state, height, level.getStructureManager(), geography.site(0, 0));
        BlockPos fork = new BlockPos(8594, 0, -4927);
        long junction = CountyRoads.junctionId(fork);
        CountyRoads.Link shared = preview.roads().get(CountyRoads.Edge.between(ChunkPos.pack(510, -295), junction));
        helper.assertTrue(shared != null && shared.segments().stream().anyMatch(segment -> segment.fromX() == 8448 && segment.fromZ() == -4800),
                "The road forecast must retain the bend on the route to the shared junction");

        Structure road = registries.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("county_road"))).value();
        PalettedContainerFactory containers = PalettedContainerFactory.create(registries);
        Set<CountyRoads.Edge> approaches = new HashSet<>();
        for (ChunkPos pos : ChunkPos.rangeClosed(ChunkPos.containing(fork.offset(-48, 0, -48)),
                ChunkPos.containing(fork.offset(48, 0, 48))).toList()) {
            ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, height, containers, null);
            CountyRoadPlans.generate(generator, state, chunk, registries, level.getStructureManager());
            StructureStart roadStart = chunk.getStartForStructure(road);
            if (roadStart == null) continue;
            for (StructurePiece piece : roadStart.getPieces()) {
                if (!(piece instanceof SectStairway stairs) || stairs.countyRoute() == null) continue;
                CountyRoads.Edge route = CountyRoads.Edge.between(stairs.countyRoute().county(), stairs.countyRoute().destination());
                stairs.forEachTread(tread -> {
                    if (ChunkPos.containing(tread).equals(pos) && (route.first() == junction || route.second() == junction))
                        approaches.add(route);
                });
            }
        }
        helper.assertTrue(approaches.size() == 3, "All three branches must pave their own approaches: " + approaches);
        helper.succeed();
    }

    public static void countyRoadVegetation(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos log = helper.absolutePos(BlockPos.ZERO).offset(32, 16, 48);
        BlockPos bamboo = log.east(3), roadside = log.south(3), canopy = log.east(6).above(9);
        for (int height = 0; height <= 12; height++) {
            level.setBlock(log.above(height), Blocks.OAK_LOG.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(bamboo.above(height), Blocks.BAMBOO.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(roadside.above(height), Blocks.SPRUCE_LOG.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(canopy, Blocks.SPRUCE_LEAVES.defaultBlockState(), Block.UPDATE_CLIENTS);
        SectStairway.Route road = SectStairway.connectCountyRoad(List.of(log.west(4), log.east(10)), (x, z) -> log.getY(), _ -> true)
                .orElseThrow();
        List<AtlasRoadSegment> trace = List.of(AtlasRoadSegment.between(log.west(4), log.east(10)));
        Set<BlockPos> paved = new HashSet<>();
        SectStairway primary = SectStairway.countyRoadPiece(road.surface(), paved, new SectStairway.CountyRoute(1, 2, trace, TEST_ROAD_MATERIALS));
        SectStairway shared = SectStairway.countyRoadPiece(road.surface(), paved, new SectStairway.CountyRoute(1, 3, trace, TEST_ROAD_MATERIALS));
        StructurePieceSerializationContext serializer = StructurePieceSerializationContext.fromLevel(level);
        SectStairway restored = new SectStairway(shared.createTag(serializer));
        helper.assertTrue(shared.countyRoute().equals(restored.countyRoute()), "A branch must retain its survey trace in a shared chunk");
        restored.forEachTread(pos -> helper.fail("Shared pavement should be placed once at " + pos));
        placeTestPieces(level, List.of(primary, restored), log);
        for (int height = 1; height <= 12; height++) {
            helper.assertTrue(level.isEmptyBlock(log.above(height)), "The road left an upper trunk at height " + height);
            helper.assertTrue(level.isEmptyBlock(bamboo.above(height)), "The road left an upper bamboo stalk at height " + height);
            helper.assertTrue(level.getBlockState(roadside.above(height)).is(Blocks.SPRUCE_LOG), "The road cut a neighboring trunk");
        }
        helper.assertTrue(level.getBlockState(canopy).is(Blocks.SPRUCE_LEAVES), "High roadside canopy should remain above the paved corridor");
        helper.succeed();
    }

    public static void countyGateStairs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        StructurePieceSerializationContext serializer = StructurePieceSerializationContext.fromLevel(level);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(48, 32, 48);
        for (Direction outward : Direction.Plane.HORIZONTAL) {
            BlockPos start = origin.relative(outward, 28).above(12);
            BlockPos end = start.relative(outward, 19).below(12);
            SectStairway.Route approach = SectStairway.countyApproach(start, end, (x, z) -> end.getY());
            SectStairway piece = SectStairway.countyApproachPiece(approach, 24);
            placeTestPieces(level, List.of(new SectStairway(piece.createTag(serializer))), start);

            Direction across = outward.getClockWise();
            for (int lane = -2; lane <= 2; lane++) {
                double previous = start.getY() + 1;
                boolean stairs = false, slabs = false;
                for (BlockPos row : approach.line()) {
                    BlockPos floor = row.relative(across, lane);
                    BlockState state = level.getBlockState(floor);
                    VoxelShape shape = state.getCollisionShape(level, floor);
                    double entry = floor.getY() + shape.max(Direction.Axis.Y,
                            0.5 - outward.getStepZ() * 0.25, 0.5 - outward.getStepX() * 0.25);
                    double exit = floor.getY() + shape.max(Direction.Axis.Y,
                            0.5 + outward.getStepZ() * 0.25, 0.5 + outward.getStepX() * 0.25);
                    helper.assertTrue(Math.abs(entry - previous) <= 0.5 && Math.abs(exit - entry) <= 0.5,
                            "County approach has a jump-height step at " + floor + " facing " + outward);
                    previous = exit;
                    if (state.is(Blocks.POLISHED_ANDESITE_STAIRS)) {
                        helper.assertTrue(state.getValue(StairBlock.FACING) == outward.getOpposite(),
                                "County stairs must face uphill at " + floor);
                        stairs = true;
                    }
                    slabs |= state.is(Blocks.POLISHED_ANDESITE_SLAB);
                    requireClearance(helper, floor, 3);
                }
                helper.assertTrue(Math.abs(end.getY() + 1 - previous) <= 0.5 && stairs && slabs,
                        "County approach must meet the road and keep both steep stairs and shallow slabs");
            }
        }
        BlockPos gate = origin.east(72).above(12);
        BlockPos apron = gate.east(19), bank = gate.east(32);
        SectTerrain.Ground gorge = (x, z) -> x < gate.getX() + 6 || x >= bank.getX() ? gate.getY() : gate.getY() - 18;
        helper.assertTrue(SectStairway.countyGateAcrossGorge(gate, apron, gorge, 48)
                        && !SectStairway.countyGateAcrossGorge(gate, apron, gorge, 12),
                "A county gate should retain its grade across a ravine only within the configured bridge span");
        SectStairway.Route firstHalf = SectStairway.countyApproach(gate, apron, gorge, true);
        SectStairway.Route secondHalf = SectStairway.fitCountyGapBridge(apron.east(), bank, gorge, _ -> true, 48, true).orElseThrow();
        helper.assertTrue(firstHalf.surface().stream().anyMatch(tread -> tread.position().equals(apron) && tread.bridge())
                        && secondHalf.surface().stream().anyMatch(tread -> tread.position().equals(apron.east()) && tread.bridge()),
                "Both structure pieces must continue the bridge deck across the fixed gate seam");
        for (int x = 0; x <= 32; x++)
            for (int z = -3; z <= 3; z++) {
                BlockPos point = gate.offset(x, 0, z);
                level.setBlock(point.atY(gorge.at(point.getX(), point.getZ())), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        placeTestPieces(level, List.of(new SectStairway(SectStairway.countyApproachPiece(firstHalf, 24).createTag(serializer)),
                new SectStairway(new SectStairway(secondHalf.surface()).createTag(serializer))), gate);
        for (int x = 6; x < 32; x++) {
            BlockPos tread = gate.east(x);
            helper.assertTrue(level.getBlockState(tread).is(Blocks.SPRUCE_PLANKS), "Missing gate bridge deck at " + tread);
            requireClearance(helper, tread, 2);
        }
        helper.succeed();
    }

    public static void countyGateRoadConnection(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        StructurePieceSerializationContext serializer = StructurePieceSerializationContext.fromLevel(level);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(48, 40, 48);
        for (int grade : new int[]{1, -1}) {
            BlockPos gate = new BlockPos(origin.getX() & ~15, origin.getY(), origin.getZ() + 8 * grade);
            BlockPos end = gate.offset(48, grade * 14, 0);
            SectTerrain.Ground terrain = (x, z) -> gate.getY() +
                    (x < gate.getX() ? 0 : grade * (8 + Math.clamp((x - gate.getX() - 4) / 3, 0, 6)));
            List<BlockPos> road = grade > 0 ? List.of(gate, end) : List.of(end, gate);
            helper.assertTrue(SectStairway.fitCountySurfaceRoad(road, terrain, _ -> true, 0, false).isEmpty(),
                    "The gate opening must be outside the ordinary road grading limits");
            SectStairway.Route transition = SectStairway.fitCountyGateRoad(road, terrain, _ -> true, 0, grade > 0, grade < 0).orElseThrow();
            helper.assertTrue(transition.line().getFirst().equals(road.getFirst()) && transition.line().getLast().equals(road.getLast()),
                    "The transition must hold the gate and county road elevations in either planning direction");
            helper.assertTrue(SectStairway.fitCountyGateRoad(road, terrain, pos -> pos.getX() != gate.getX() + 8,
                    0, grade > 0, grade < 0).isEmpty(), "Gate grading must respect structure reservations");
            for (int dx = -1; dx <= 48; dx++)
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos pos = gate.offset(dx, 0, dz);
                    for (int y = gate.getY() - 16; y <= terrain.at(pos.getX(), pos.getZ()); y++)
                        level.setBlock(pos.atY(y), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            SectStairway.Route apron = SectStairway.countyApproach(gate.west(20), gate.west(), terrain);
            SectStairway.CountyRoute metadata = new SectStairway.CountyRoute(1, 2, List.of(), TEST_ROAD_MATERIALS);
            List<StructurePiece> pieces = new ArrayList<>();
            pieces.add(SectStairway.countyApproachPiece(apron, 24));
            for (int dx = 0; dx <= 48; dx += 16) {
                ChunkPos chunk = ChunkPos.containing(gate.east(dx));
                List<SectStairway.Tread> treads = transition.surface().stream()
                        .filter(tread -> ChunkPos.containing(tread.position()).equals(chunk)).toList();
                SectStairway main = SectStairway.countyRoadPiece(treads, new HashSet<>(), metadata);
                pieces.add(new SectStairway(main.createTag(serializer)));
            }
            placeTestPieces(level, pieces, gate);
            List<BlockPos> outward = grade > 0 ? transition.line() : transition.line().reversed();
            double previous = gate.getY() + 1;
            helper.assertTrue(level.getBlockState(gate.west()).is(Blocks.POLISHED_ANDESITE)
                            && !ChunkPos.containing(gate).equals(ChunkPos.containing(gate.west())),
                    "The county apron must meet the road on a chunk boundary");
            for (BlockPos floor : outward) {
                VoxelShape shape = level.getBlockState(floor).getCollisionShape(level, floor);
                double entry = floor.getY() + shape.max(Direction.Axis.Y, 0.5, 0.25);
                double exit = floor.getY() + shape.max(Direction.Axis.Y, 0.5, 0.75);
                // A worn dirt path sits 1/16 below the adjacent full paving. A player can step up 0.6 blocks.
                helper.assertTrue(Math.abs(entry - previous) <= 0.6 && Math.abs(exit - entry) <= 0.5,
                        "The county road must be walkable through the grade transition at " + floor);
                requireClearance(helper, floor, 2);
                previous = exit;
            }
        }
        helper.succeed();
    }

    private static void requireClearance(GameTestHelper helper, BlockPos floor, int height) {
        for (int y = 1; y <= height; y++) {
            BlockPos pos = floor.above(y);
            helper.assertTrue(helper.getLevel().getBlockState(pos).getCollisionShape(helper.getLevel(), pos).isEmpty(),
                    "County pedestrian route is blocked at " + pos);
        }
    }

    private static BlockPos at(PoolElementStructurePiece piece, int x, int y, int z) {
        return StructureTemplate.transform(new BlockPos(x, y, z), Mirror.NONE, piece.getRotation(), BlockPos.ZERO)
                .offset(piece.getPosition());
    }

    private static List<PoolElementStructurePiece> templatePieces(StructureStart start) {
        return start.getPieces().stream().filter(PoolElementStructurePiece.class::isInstance)
                .map(PoolElementStructurePiece.class::cast).toList();
    }

    private static String path(PoolElementStructurePiece piece) {
        return ((SinglePoolElement) piece.getElement()).getTemplateLocation().getPath();
    }
}
