package com.iafenvoy.mxt.sect.gametest.structure;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.registry.structure.SectStructurePlacementTypes;
import com.iafenvoy.mxt.sect.registry.tag.SectBlockTags;
import com.iafenvoy.mxt.sect.world.road.SectGroundPiece;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.enclosure.SectWallPiece;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectFrontage;
import com.iafenvoy.mxt.sect.world.structure.sect.SectLocate;
import com.iafenvoy.mxt.sect.world.structure.sect.SectPlacement;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.stream.IntStream;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

public final class DistrictGameTests {
    private DistrictGameTests() {
    }

    public static void flatDistricts(GameTestHelper helper) {
        checkExpansionIterations(helper);
        checkExpansionChance(helper);
        checkDeepNetwork(helper);
        ServerLevel level = helper.getLevel();
        long seed = level.getSeed();
        RandomSpreadStructurePlacement placement = primaryPlacement(level);
        SectTerrain.Plan plan = IntStream.rangeClosed(-4, 4)
                .mapToObj(row -> placement.getPotentialStructureChunk(seed, 0, row * placement.spacing()))
                .map(root -> LargeSectStructure.survey(context(level, root, seed), root))
                .flatMap(Optional::stream).findFirst().orElseThrow();
        helper.assertTrue(!plan.mountain(), "Expected flat terrain for the GameTest world");
        ChunkPos root = ChunkPos.containing(plan.plazas().getFirst());
        List<ChunkPos> starts = SectPlacement.districtStarts(level, seed, root);
        helper.assertTrue(starts.equals(plan.plazas().stream().skip(1).map(ChunkPos::containing).toList()),
                "District location must include all three tiers");
        SectTerrain.Road outerRoad = plan.roads().stream().filter(road -> thirdTier(plan, road)).findFirst().orElseThrow();
        BlockPos outer = plan.plazas().get(outerRoad.to());
        helper.assertFalse(LargeSectStructure.clearOfDistricts(context(level, root, seed), BoundingBox.fromCorners(outer, outer)),
                "Other sects must avoid the outer tier before any of its chunks generate");
        List<StructureStart> builds = new ArrayList<>();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        ChunkGeneratorStructureState generatorState = ChunkGeneratorStructureState.createForNormal(level.getChunkSource().randomState(), seed,
                generator.getBiomeSource(), level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET));
        for (int stage = plan.plazas().size() - 1; stage >= 0; stage--) {
            ChunkPos chunk = ChunkPos.containing(plan.plazas().get(stage));
            String id = stage == 0 ? "large" : "large_district";
            LevelChunk access = level.getChunk(chunk.x(), chunk.z());
            generator.createStructures(level.registryAccess(), generatorState,
                    level.structureManager(), access, level.getStructureManager(), level.dimension());
            Structure structure = level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                    .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id(id))).value();
            StructureStart start = access.getStartForStructure(structure);
            helper.assertTrue(start != null, "ChunkGenerator did not create " + id + " at " + chunk);
            helper.assertTrue(start.isValid(), "District could not generate before the primary plaza: " + stage);
            checkReferences(helper, chunk, start.getBoundingBox());
            builds.add(start);
        }
        Set<String> names = new HashSet<>();
        builds.forEach(start -> names.addAll(templates(start.getPieces())));
        helper.assertTrue(names.containsAll(Set.of("arrival", "lecture_court", "archive_court", "ancestral_court",
                        "alchemy_court", "road", "campus_street", "campus_street_end", "frontage_house",
                        "steward_office", "dining_hall", "forge", "elder_residence", "spirit_pavilion", "sect_treasury",
                        "lodging", "herb_garden", "hall")),
                "Large structures are missing streets or facilities: " + names);
        checkExpandedLayout(helper, plan);
        List<StructurePiece> pieces = builds.stream().flatMap(start -> start.getPieces().stream()).toList();
        long facilities = pieces.stream().filter(PoolElementStructurePiece.class::isInstance)
                .map(PoolElementStructurePiece.class::cast)
                .filter(piece -> ((SinglePoolElement) piece.getElement()).getTemplateLocation().getPath().startsWith("facilities/"))
                .count();
        helper.assertTrue(facilities >= 32, "A flat large sect needs several dense blocks of facilities, got " + facilities);
        helper.assertTrue(plan.roads().stream().anyMatch(road -> road.direction().getAxis() != plan.direction().getAxis()),
                "The flat fixture must exercise a lateral district");
        checkRoad(helper, plan, pieces);
        BoundingBox exterior = SectTerrain.gateExterior(plan.approach());
        for (StructurePiece piece : pieces) {
            if (!(piece instanceof PoolElementStructurePiece pool) || !(pool.getElement() instanceof SinglePoolElement element)
                    || family(element.getTemplateLocation()).equals("gate")) continue;
            BoundingBox box = piece.getBoundingBox();
            helper.assertFalse(exterior.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ()),
                    "Buildings must stay inside the entrance line: " + element.getTemplateLocation());
        }
        checkMainHall(helper, plan, pieces);
        checkFrontage(helper, plan, pieces);
        checkPlacedSeam(helper, plan, builds);
        helper.succeed();
    }

    private static void checkExpansionIterations(GameTestHelper helper) {
        Codec<SectPlacement> coreCodec = SectPlacement.CODEC.codec();
        SectPlacement core = coreCodec.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"distinct":"sect:outer_court","spacing":128,"separation":112,"salt":123456,"spread_type":"triangular","priority":3}
                """)).getOrThrow();
        helper.assertTrue(!core.isDistrict() && core.distinctStructure().equals(ResourceKey.create(Registries.STRUCTURE, Sect.id("outer_court"))),
                "A primary placement must retain an explicit structure ID even when it differs from the default name");
        JsonObject encoded = coreCodec.encodeStart(JsonOps.INSTANCE, core).getOrThrow().getAsJsonObject();
        helper.assertTrue(core.spacing() == 128 && core.separation() == 112 && core.spreadType() == RandomSpreadType.TRIANGULAR
                        && encoded.get("salt").getAsInt() == 123456,
                "The core placement must use the grid configured in JSON");
        helper.assertTrue(encoded.get("priority").getAsInt() == 3 && !encoded.has("size"),
                "New placement JSON must retain its priority without depending on a named size");
        JsonObject invalidGrid = encoded.deepCopy();
        invalidGrid.addProperty("separation", core.spacing());
        helper.assertTrue(coreCodec.parse(JsonOps.INSTANCE, invalidGrid).error().isPresent(), "Separation must be smaller than spacing");
        helper.assertTrue(coreCodec.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"size\":\"enormous\"}")).error().isPresent(),
                "A named size is insufficient to define a placement");
        JsonObject invalidCultivation = encoded.deepCopy();
        invalidCultivation.addProperty("cultivation_spacing", core.separation());
        helper.assertTrue(coreCodec.parse(JsonOps.INSTANCE, invalidCultivation).error().isPresent(),
                "The cultivation grid must also leave room for separation");
        Codec<SectPlacement> codec = SectPlacement.DISTINCT_CODEC.codec();
        int previousDepth = -1;
        for (int iterations : new int[]{0, 2, 16}) {
            SectPlacement placement = codec.parse(JsonOps.INSTANCE,
                    JsonParser.parseString("{\"max_expansion_iterations\":" + iterations + "}")).getOrThrow();
            helper.assertTrue(placement.isDistrict() && placement.type() == SectStructurePlacementTypes.DISTINCT.get(),
                    "Distinct JSON must decode to the registered outer placement type");
            SectTerrain.Plan plan = SectTerrain.survey(new ChunkPos(0, 0), 0, (x, z) -> 64, -56, 280,
                    placement.maxExpansionIterations()).orElseThrow();
            int depth = Arrays.stream(sideDepths(plan)).max().orElseThrow();
            helper.assertTrue(depth > previousDepth && depth <= iterations + 1,
                    "More rounds must grow this flat layout without overrunning the configured depth: " + depth);
            helper.assertTrue(plan.plazaCountBeforeCorners() <= SectTerrain.expansionBudget(iterations) + 2,
                    "The breadth of each round must stay inside the expansion budget");
            previousDepth = depth;
        }
        helper.assertTrue(codec.parse(JsonOps.INSTANCE,
                        JsonParser.parseString("{\"max_expansion_iterations\":128}")).result().isPresent(),
                "Placement must accept the configured maximum of 128 extra rounds");
        helper.assertTrue(codec.parse(JsonOps.INSTANCE,
                        JsonParser.parseString("{\"max_expansion_iterations\":129}")).error().isPresent(),
                "Placement must reject more than 128 extra rounds");
    }

    private static void checkExpansionChance(GameTestHelper helper) {
        int branches = 0;
        boolean mainOnly = false;
        for (int seed = 0; seed < 96; seed++) {
            SectTerrain.Plan plan = SectTerrain.survey(new ChunkPos(0, 0), seed, (x, z) -> 64, -56, 280, 0).orElseThrow();
            int count = plan.plazaCountBeforeCorners() - SectPlacement.MAIN_DISTRICT_COUNT;
            branches += count;
            mainOnly |= count == 0;
        }
        helper.assertTrue(branches >= 172 && branches <= 269,
                "About 60% of open first-round exits should extend across flat seeds: " + branches + " of 384");
        helper.assertTrue(mainOnly, "An unlucky branch roll must keep the already valid entrance and main route");
    }

    private static int[] sideDepths(SectTerrain.Plan plan) {
        int[] depth = new int[plan.plazas().size()];
        for (SectTerrain.Road road : plan.roads())
            if (!road.closesLoop() && road.to() >= SectPlacement.MAIN_DISTRICT_COUNT && road.to() < plan.plazaCountBeforeCorners())
                depth[road.to()] = depth[road.from()] + 1;
        return depth;
    }

    private static void checkDeepNetwork(GameTestHelper helper) {
        ChunkPos root = new ChunkPos(0, 3);
        SectTerrain.Plan plan = SectTerrain.survey(root, 41777, (x, z) -> 64, -56, 280, 128).orElseThrow();
        int[] depth = sideDepths(plan);
        int[] branchRoots = new int[depth.length];
        int[] children = new int[depth.length];
        int continuations = 0;
        int bentContinuations = 0;
        int deepConnections = 0;
        BoundingBox exterior = SectTerrain.gateExterior(plan.approach());
        for (SectTerrain.Road road : plan.roads()) {
            if (!road.closesLoop() && depth[road.to()] == 1) branchRoots[road.to()] = road.to();
            if (thirdTier(plan, road)) {
                branchRoots[road.to()] = branchRoots[road.from()];
                children[road.from()]++;
                continuations++;
                if (road.footprint(SectStairway.HALF_WIDTH).size() >= 5) bentContinuations++;
            }
            if (road.closesLoop() && depth[road.from()] >= 6 && depth[road.to()] >= 6
                    && branchRoots[road.from()] != branchRoots[road.to()]) deepConnections++;
            helper.assertTrue(road.footprint(SectStairway.HALF_WIDTH).stream().noneMatch(box ->
                            exterior.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ())),
                    "Every connection, including loop roads, must stay inside the entrance line");
            SectTerrain.RoadSplit split = road.split();
            if (split == null) continue;
            ChunkPos from = ChunkPos.containing(plan.plazas().get(road.from()));
            ChunkPos to = ChunkPos.containing(plan.plazas().get(road.to()));
            helper.assertTrue(road.stairway().orElseThrow().surface().stream().allMatch(tread ->
                            SectStairway.canReach(split.firstHalf(tread.position()) ? from : to, tread.position())),
                    "Each split road must stay within its owning district's reference range");
        }
        helper.assertTrue(plan.plazaCountBeforeCorners() >= SectTerrain.expansionBudget(128),
                "Four-way growth must fill the full size budget on flat land");
        helper.assertTrue(Arrays.stream(children).filter(count -> count >= 2).count() >= 32
                        && Arrays.stream(children).anyMatch(count -> count == 3),
                "Outer districts must regularly extend more than one of their available exits");
        helper.assertTrue(bentContinuations * 3 >= continuations, "Deep branches must regularly bend between plazas");
        IntSummaryStatistics x = plan.plazas().stream().mapToInt(BlockPos::getX).summaryStatistics();
        IntSummaryStatistics z = plan.plazas().stream().mapToInt(BlockPos::getZ).summaryStatistics();
        int spanX = x.getMax() - x.getMin();
        int spanZ = z.getMax() - z.getMin();
        helper.assertTrue(Math.min(spanX, spanZ) >= 48 * 16,
                "Deep growth must spread in both dimensions: " + spanX + " by " + spanZ);
        BlockPos arrival = plan.plazas().getFirst();
        Direction inward = plan.approach().direction().getOpposite();
        helper.assertTrue(plan.plazas().stream().allMatch(plaza -> (plaza.getX() - arrival.getX()) * inward.getStepX()
                        + (plaza.getZ() - arrival.getZ()) * inward.getStepZ() >= 0),
                "All district centers must grow inward from the entrance plaza");
        helper.assertTrue(deepConnections >= 10, "Separate branches must reconnect beyond the main line: " + deepConnections);
    }

    public static void enormousDistricts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        long seed = level.getSeed();
        RegistryAccess registries = level.registryAccess();
        Registry<StructureSet> sets = registries.lookupOrThrow(Registries.STRUCTURE_SET);
        SectPlacement primary = (SectPlacement) sets.getOrThrow(ResourceKey.create(Registries.STRUCTURE_SET, Sect.id("enormous"))).value().placement();
        SectPlacement placement = (SectPlacement) sets.getOrThrow(ResourceKey.create(Registries.STRUCTURE_SET, Sect.id("enormous_district"))).value().placement();
        helper.assertTrue(primary.distinctStructure().equals(ResourceKey.create(Registries.STRUCTURE, Sect.id("enormous_district"))),
                "The enormous core must reference the outer structure by its registered ID");
        ResourceKey<Structure> enormousKey = ResourceKey.create(Registries.STRUCTURE, Sect.id("enormous"));
        SectTerrain.Plan plan = IntStream.rangeClosed(-3, 3)
                .mapToObj(row -> primary.getPotentialStructureChunk(seed, primary.spacing(), row * primary.spacing()))
                .map(root -> LargeSectStructure.survey(context(level, root, seed), root, enormousKey))
                .flatMap(Optional::stream).filter(site -> site.plazas().stream().anyMatch(center ->
                        ChunkPos.containing(center).getChessboardDistance(ChunkPos.containing(site.plazas().getFirst())) > 32))
                .findFirst().orElseThrow();
        ChunkPos root = ChunkPos.containing(plan.plazas().getFirst());
        BlockPos outerCenter = plan.plazas().stream().max(Comparator.comparingInt(center ->
                root.getChessboardDistance(ChunkPos.containing(center)))).orElseThrow();
        ChunkPos outerChunk = ChunkPos.containing(outerCenter);
        helper.assertTrue(outerChunk.getChessboardDistance(root) > 32, "The outer start must exceed the old search range");
        helper.assertTrue(placement.districtStartsAt(level, seed, root).contains(outerChunk),
                "The enormous structure set must find the farthest growth round");
        helper.assertFalse(LargeSectStructure.clearOfDistricts(context(level, root, seed), BoundingBox.fromCorners(outerCenter, outerCenter)),
                "The outer enormous district must reserve its terrain before it generates");

        ChunkGenerator generator = level.getChunkSource().getGenerator();
        Registry<Structure> structures = registries.lookupOrThrow(Registries.STRUCTURE);
        Holder.Reference<Structure> district = structures.getOrThrow(ResourceKey.create(Registries.STRUCTURE, Sect.id("enormous_district")));
        Holder.Reference<Structure> enormous = structures.getOrThrow(enormousKey);
        // GameTest worlds disable natural structure generation. Exercise the search and create the returned starts explicitly.
        Pair<BlockPos, Holder<Structure>> located = SectLocate.findNearest(level, Map.of(placement, Set.of(district)), outerCenter, 4,
                (structuresAtStart, rule, chunk) -> Pair.of(rule.getLocatePos(chunk), structuresAtStart.iterator().next()));
        helper.assertTrue(located != null && ChunkPos.containing(located.getFirst()).equals(outerChunk),
                "Locate must find the enormous outer district before loading its chunk");
        Pair<BlockPos, Holder<Structure>> foundRoot = SectLocate.findNearest(level, Map.of(primary, Set.of(enormous)), root.getMiddleBlockPosition(0), 4,
                (structuresAtStart, rule, chunk) -> Pair.of(rule.getLocatePos(chunk), structuresAtStart.iterator().next()));
        helper.assertTrue(foundRoot != null && ChunkPos.containing(foundRoot.getFirst()).equals(root), "Locate must find the enormous primary start");

        ChunkGeneratorStructureState generatorState = ChunkGeneratorStructureState.createForNormal(level.getChunkSource().randomState(), seed,
                generator.getBiomeSource(), sets);
        Set<ChunkPos> districtChunks = Set.copyOf(placement.districtStartsAt(level, seed, root));
        ChunkPos besideOuter = Direction.Plane.HORIZONTAL.stream()
                .map(side -> ChunkPos.containing(outerCenter.relative(side, 16)))
                .filter(chunk -> !districtChunks.contains(chunk) && placement.isStructureChunk(generatorState, chunk.x(), chunk.z()))
                .findFirst().orElseThrow();
        helper.assertTrue(district.value().findValidGenerationPoint(context(level, besideOuter, seed)).isEmpty(),
                "A candidate next to the outer district must not acquire its start");
        LevelChunk outerAccess = level.getChunk(outerChunk.x(), outerChunk.z());
        generator.createStructures(registries, generatorState, level.structureManager(), outerAccess, level.getStructureManager(), level.dimension());
        StructureStart outerStart = outerAccess.getStartForStructure(district.value());
        LevelChunk rootAccess = level.getChunk(root.x(), root.z());
        generator.createStructures(registries, generatorState, level.structureManager(), rootAccess, level.getStructureManager(), level.dimension());
        StructureStart rootStart = rootAccess.getStartForStructure(enormous.value());
        helper.assertTrue(outerStart != null && outerStart.isValid() && rootStart != null && rootStart.isValid(),
                "The enormous starts returned by locate must actually generate");
        SectGroundPiece ownedGround = outerStart.getPieces().stream().filter(SectGroundPiece.class::isInstance)
                .map(SectGroundPiece.class::cast).filter(piece -> piece.districtRoot().isPresent()).findFirst().orElseThrow();
        SectGroundPiece restored = new SectGroundPiece(ownedGround.createTag(StructurePieceSerializationContext.fromLevel(level)));
        helper.assertTrue(restored.districtRoot().orElseThrow() == root.pack(),
                "An outlying district must keep its primary structure's identity through save and reload");
        checkReferences(helper, outerChunk, outerStart.getBoundingBox());
        checkReferences(helper, root, rootStart.getBoundingBox());
        Sect.LOGGER.info("Enormous test root={} outer={} distance={} districts={}", root, outerChunk,
                outerChunk.getChessboardDistance(root), plan.plazas().size());
        helper.succeed();
    }

    private static void checkExpandedLayout(GameTestHelper helper, SectTerrain.Plan plan) {
        for (SectTerrain.Road road : plan.roads()) {
            if (road.closesLoop()) continue;
            BlockPos start = plan.plazas().get(road.from());
            BlockPos end = plan.plazas().get(road.to());
            double horizontal = start.atY(0).distSqr(end.atY(0));
            helper.assertTrue(horizontal >= 80L * 80 && horizontal <= 160L * 160,
                    "Connected district centers must be between five and ten chunks apart");
        }
        Set<Integer> spacings = new HashSet<>();
        boolean multipleExits = false;
        boolean threeMainTurns = false;
        int mostLoops = 0;
        for (int seed = 0; seed < 6; seed++) {
            ChunkPos root = new ChunkPos(0, 0);
            SectTerrain.Ground ground = (x, z) -> 64;
            SectTerrain.Plan open = SectTerrain.survey(root, seed, ground, -56, 280).orElseThrow();
            int[] children = new int[open.plazaCountBeforeCorners()];
            if (open.plazas().size() > open.plazaCountBeforeCorners()) {
                checkCorners(helper, open);
            }
            List<SectTerrain.Road> baseRoads = open.roads().stream().filter(road -> !road.closesLoop()).toList();
            int loops = open.roads().size() - baseRoads.size();
            if (mostLoops == 0 && loops > 0) {
                Structure.GenerationContext context = context(helper.getLevel(), root, seed);
                SectTerrain.Plan base = SectTerrain.survey(context, root, open.plazas().getFirst(), ground,
                        candidate -> candidate.roads().stream().noneMatch(SectTerrain.Road::closesLoop)).orElseThrow();
                helper.assertTrue(base.plazas().equals(open.plazas().subList(0, open.plazaCountBeforeCorners())) && base.roads().equals(baseRoads),
                        "Rejecting loops must keep the base layout and discard any incomplete corner");
                SectTerrain.Plan withoutOuter = SectTerrain.survey(context, root, open.plazas().getFirst(), ground,
                        candidate -> candidate.plazas().size() == candidate.plazaCountBeforeCorners()
                                && candidate.roads().stream().noneMatch(road -> road.closesLoop() || thirdTier(candidate, road))).orElseThrow();
                SectTerrain.Plan initial = SectTerrain.survey(context, root, open.plazas().getFirst(), ground, 0,
                        candidate -> candidate.roads().stream().noneMatch(SectTerrain.Road::closesLoop)).orElseThrow();
                helper.assertTrue(withoutOuter.roads().subList(0, initial.roads().size()).equals(initial.roads()),
                        "Unavailable third-tier sites must preserve the main and first side districts");
            }
            mostLoops = Math.max(mostLoops, loops);
            for (SectTerrain.Road road : baseRoads) {
                if (thirdTier(open, road)) {
                    SectTerrain.Road parent = baseRoads.get(road.from() - 1);
                    helper.assertTrue(!thirdTier(open, parent) && parent.destinationExit() != road.direction(),
                            "A third-tier road must use a free exit from a first side district");
                    multipleExits |= ++children[road.from()] >= 2;
                }
                BlockPos from = open.plazas().get(road.from());
                BlockPos to = open.plazas().get(road.to());
                int distance = Math.abs((to.getX() - from.getX()) * road.direction().getStepX()
                        + (to.getZ() - from.getZ()) * road.direction().getStepZ());
                spacings.add(distance / 16);
            }
            helper.assertTrue(open.roads().get(1).turnoffs().size() == 2, "A staggered main road needs two branch mouths");
            int bends = 0;
            for (SectTerrain.Road main : baseRoads.subList(0, SectPlacement.MAIN_DISTRICT_COUNT - 1)) {
                Direction heading = main.direction();
                for (int i = 1; i < main.tiles().size(); i++) {
                    BlockPos from = main.tiles().get(i - 1);
                    BlockPos to = main.tiles().get(i);
                    Direction next = Direction.getNearest(to.getX() - from.getX(), 0, to.getZ() - from.getZ(), heading);
                    if (next != heading) bends++;
                    heading = next;
                }
            }
            helper.assertTrue(bends <= 3, "The main route must have at most three planned bends");
            threeMainTurns |= bends == 3;
        }
        helper.assertTrue(multipleExits, "Suitable flat land must let a side district expand in several directions");
        // Four-way growth can occupy a candidate before the separate corner pass. Find a flat layout that leaves a gap.
        SectTerrain.Plan corner = IntStream.range(0, 48)
                .mapToObj(seed -> SectTerrain.survey(new ChunkPos(0, 0), seed, (x, z) -> 64, -56, 280, 2))
                .flatMap(Optional::stream).filter(site -> site.plazas().size() > site.plazaCountBeforeCorners())
                .findFirst().orElseThrow(() -> new IllegalStateException("No flat layout exercised the missing corner pass"));
        checkCorners(helper, corner);
        helper.assertTrue(threeMainTurns, "Suitable flat land must allow the main road to turn three times");
        helper.assertTrue(mostLoops >= 2, "Suitable flat land must allow multiple loops, got " + mostLoops);
        helper.assertTrue(spacings.size() >= 4, "Different seeds must produce different gaps between plazas: " + spacings);
        ChunkPos root = new ChunkPos(0, 0);
        SectTerrain.Plan turning = SectTerrain.survey(context(helper.getLevel(), root, 0), root, root.getMiddleBlockPosition(64),
                (x, z) -> 64, candidate -> {
                    for (SectTerrain.Road road : candidate.roads()) {
                        if (thirdTier(candidate, road) && road.direction() == candidate.roads().get(road.from() - 1).direction())
                            return false;
                    }
                    return true;
                }).orElseThrow();
        helper.assertTrue(turning.roads().stream().anyMatch(road -> thirdTier(turning, road)),
                "A side district must try a perpendicular exit when continuing straight is rejected");
    }

    private static void checkCorners(GameTestHelper helper, SectTerrain.Plan plan) {
        int count = plan.plazaCountBeforeCorners();
        Set<BlockPos> existing = new HashSet<>(plan.plazas().subList(0, count).stream().map(center -> center.atY(0)).toList());
        for (int stage = count; stage < plan.plazas().size(); stage++) {
            BlockPos corner = plan.plazas().get(stage).atY(0);
            Set<BlockPos> connections = new HashSet<>();
            for (SectTerrain.Road road : plan.roads()) {
                if (road.closesLoop() && road.to() == stage && road.from() < count)
                    connections.add(plan.plazas().get(road.from()).atY(0));
            }
            boolean square = false;
            for (Direction x : List.of(Direction.EAST, Direction.WEST)) {
                for (Direction z : List.of(Direction.NORTH, Direction.SOUTH)) {
                    for (int span = SectPlacement.MIN_DISTRICT_SPACING * 16; span <= SectPlacement.MAX_DISTRICT_SPACING * 16; span += 16) {
                        BlockPos horizontal = corner.relative(x, span);
                        BlockPos vertical = corner.relative(z, span);
                        square |= existing.contains(horizontal.relative(z, span)) && connections.contains(horizontal) && connections.contains(vertical);
                    }
                }
            }
            int occupiedSides = 0;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                for (int span = SectPlacement.MIN_DISTRICT_SPACING; span <= SectPlacement.MAX_DISTRICT_SPACING; span++) {
                    if (!existing.contains(corner.relative(direction, span * 16))) continue;
                    occupiedSides++;
                    break;
                }
            }
            helper.assertTrue(square || occupiedSides >= 3 && connections.size() >= 2,
                    "An added plaza must complete a square or fill a three-sided gap, and close a loop: " + corner);
        }
    }

    private static boolean thirdTier(SectTerrain.Plan plan, SectTerrain.Road road) {
        return !road.closesLoop() && road.from() >= SectPlacement.MAIN_DISTRICT_COUNT && road.to() < plan.plazaCountBeforeCorners();
    }

    private static void checkMainHall(GameTestHelper helper, SectTerrain.Plan plan, List<StructurePiece> pieces) {
        List<PoolElementStructurePiece> halls = pieces.stream().filter(PoolElementStructurePiece.class::isInstance)
                .map(PoolElementStructurePiece.class::cast)
                .filter(piece -> piece.getElement() instanceof SinglePoolElement element && family(element.getTemplateLocation()).equals("hall"))
                .toList();
        helper.assertTrue(halls.size() == 1, "The campus must have exactly one main hall");
        PoolElementStructurePiece hall = halls.getFirst();
        BlockPos position = hall.getBoundingBox().getCenter();
        double x = plan.plazas().stream().mapToInt(BlockPos::getX).average().orElseThrow();
        double z = plan.plazas().stream().mapToInt(BlockPos::getZ).average().orElseThrow();
        double distance = Math.hypot(position.getX() - x, position.getZ() - z);
        long farther = plan.plazas().stream().filter(plaza -> Math.hypot(plaza.getX() - x, plaza.getZ() - z) > distance).count();
        helper.assertTrue(farther * 2 >= plan.plazas().size(),
                "The main hall must be closer to the center than at least half of the plazas, got " + farther);
        StructureTemplate.StructureBlockInfo entrance = hall.getElement().getShuffledJigsawBlocks(helper.getLevel().getStructureManager(), hall.getPosition(), hall.getRotation(),
                RandomSource.create(0)).getFirst().info();
        BlockPos laneEnd = entrance.pos().relative(JigsawBlock.getFrontFacing(entrance.state()));
        helper.assertTrue(pieces.stream().anyMatch(piece -> piece instanceof PoolElementStructurePiece && piece != hall
                && piece.getBoundingBox().isInside(laneEnd)), "The rotated hall entrance must meet its access lane");
    }

    private static void checkFrontage(GameTestHelper helper, SectTerrain.Plan plan, List<StructurePiece> pieces) {
        List<BlockPos> entrances = pieces.stream().filter(SectFrontage.Entrance.class::isInstance)
                .map(SectFrontage.Entrance.class::cast).map(SectFrontage.Entrance::curb).toList();
        helper.assertTrue(entrances.size() >= 20, "A flat campus should have continuous roadside buildings, got " + entrances.size());
        Set<BlockPos> mainEntrances = new HashSet<>();
        for (SectTerrain.Road road : plan.roads()) {
            if (road.closesLoop()) continue;
            Direction side = road.direction().getClockWise();
            int mid = road.tiles().size() / 2;
            for (List<BlockPos> half : List.of(road.tiles().subList(0, mid), road.tiles().subList(mid, road.tiles().size()))) {
                for (Direction facing : List.of(side, side.getOpposite())) {
                    List<BlockPos> openings = half.stream().map(tile -> tile.relative(facing, LargeSectStructure.ROAD_HALF_WIDTH))
                            .filter(entrances::contains).toList();
                    mainEntrances.addAll(openings);
                }
            }
        }
        helper.assertTrue(mainEntrances.size() >= 12, "The main roads should serve multiple roadside courtyards");
        helper.assertTrue(entrances.stream().filter(curb -> !mainEntrances.contains(curb) && loopExit(plan, curb).isEmpty()).count() >= 2,
                "The campus should have multiple courtyards entered from a side street");
        List<PoolElementStructurePiece> templates = pieces.stream().filter(PoolElementStructurePiece.class::isInstance)
                .map(PoolElementStructurePiece.class::cast).toList();
        for (int i = 0; i < templates.size(); i++) {
            PoolElementStructurePiece piece = templates.get(i);
            BoundingBox bounds = piece.getBoundingBox();
            helper.assertTrue(templates.subList(i + 1, templates.size()).stream().noneMatch(other ->
                            bounds.intersects(other.getBoundingBox()) && !detailOnBase(piece, other)),
                    "Building or access lane overlaps another template at " + bounds);
        }
    }

    private static boolean detailOnBase(PoolElementStructurePiece base, PoolElementStructurePiece detail) {
        if (!(base.getElement() instanceof SinglePoolElement platform) || !(detail.getElement() instanceof SinglePoolElement overlay)
                || !platform.getTemplateLocation().getPath().startsWith("plazas/bases/")
                || !overlay.getTemplateLocation().getPath().startsWith("plazas/details/")) {
            return false;
        }
        BoundingBox outer = base.getBoundingBox();
        BoundingBox inner = detail.getBoundingBox();
        return outer.isInside(new BlockPos(inner.minX(), inner.minY(), inner.minZ()))
                && outer.isInside(new BlockPos(inner.maxX(), inner.maxY(), inner.maxZ()));
    }

    private static void checkPlacedSeam(GameTestHelper helper, SectTerrain.Plan plan, List<StructureStart> starts) {
        ServerLevel level = helper.getLevel();
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        SectTerrain.Road link = plan.roads().getFirst();
        List<BlockPos> road = link.tiles();
        Set<ChunkPos> seamChunks = new HashSet<>();
        List<BlockPos> splitDeck = new ArrayList<>();
        for (SectTerrain.Road split : plan.roads().stream().filter(candidate -> candidate.split() != null).toList()) {
            splitDeck.add(split.tiles().getFirst().relative(split.direction().getOpposite()));
            splitDeck.addAll(split.tiles());
            splitDeck.add(split.tiles().getLast().relative(split.destinationExit().getOpposite()));
        }
        helper.assertFalse(splitDeck.isEmpty(), "The flat district layout should exercise roads split between both owners");
        splitDeck.stream().map(ChunkPos::containing).forEach(seamChunks::add);
        for (int i = road.size() / 2 - 1; i <= road.size() / 2; i++) {
            seamChunks.add(ChunkPos.containing(road.get(i)));
            seamChunks.add(ChunkPos.containing(road.get(i).relative(link.direction().getClockWise(), SectStairway.HALF_WIDTH)));
        }
        List<BlockPos> bends = new ArrayList<>();
        for (SectTerrain.Road candidate : plan.roads()) {
            for (int i = 1; i + 1 < candidate.tiles().size(); i++) {
                BlockPos previous = candidate.tiles().get(i - 1).atY(0);
                BlockPos next = candidate.tiles().get(i + 1).atY(0);
                if (previous.getX() != next.getX() && previous.getZ() != next.getZ()) {
                    BlockPos turn = candidate.tiles().get(i);
                    bends.add(turn);
                    seamChunks.add(ChunkPos.containing(turn));
                }
            }
        }
        List<BlockPos> curbs = starts.stream().flatMap(start -> start.getPieces().stream())
                .filter(SectFrontage.Entrance.class::isInstance)
                .map(SectFrontage.Entrance.class::cast).map(SectFrontage.Entrance::curb)
                .toList();
        List<BlockPos> loopApproach = curbs.stream().flatMap(curb -> loopExit(plan, curb).stream()
                        .flatMap(exit -> IntStream.rangeClosed(0, 4).mapToObj(distance -> curb.relative(exit, distance))))
                .toList();
        helper.assertFalse(loopApproach.isEmpty(), "The flat layout needs entrances to buildings along loop roads");
        loopApproach.stream().map(ChunkPos::containing).forEach(seamChunks::add);
        List<SectTerrain.Turnoff> turnoffs = plan.roads().stream().flatMap(linkRoad -> linkRoad.turnoffs().stream())
                .filter(turnoff -> curbs.contains(turnoff.center().relative(turnoff.outward(), LargeSectStructure.ROAD_HALF_WIDTH)))
                .toList();
        List<SectTerrain.Turnoff> mainTurnoffs = plan.roads().get(1).turnoffs();
        helper.assertTrue(mainTurnoffs.size() == 2 && new HashSet<>(turnoffs).containsAll(mainTurnoffs),
                "Both main road turns should connect to side courtyards on flat land: " + turnoffs);
        for (SectTerrain.Turnoff turnoff : turnoffs) {
            for (int i = 0; i <= 8; i++)
                seamChunks.add(ChunkPos.containing(turnoff.center().relative(turnoff.outward(), i)));
        }
        BlockPos curb = curbs.stream().filter(pos -> mainRoadEntrance(plan, pos)).findFirst().orElseThrow();
        Direction lane = Direction.Plane.HORIZONTAL.stream()
                .filter(direction -> plan.roads().stream().anyMatch(route ->
                        route.tiles().contains(curb.relative(direction.getOpposite(), LargeSectStructure.ROAD_HALF_WIDTH))))
                .findFirst().orElseThrow();
        BlockPos sideCurb = curbs.stream().filter(pos -> !mainRoadEntrance(plan, pos) && loopExit(plan, pos).isEmpty()).findFirst().orElseThrow();
        List<BlockPos> houseDoors = starts.stream().flatMap(start -> start.getPieces().stream())
                .filter(PoolElementStructurePiece.class::isInstance).map(PoolElementStructurePiece.class::cast)
                .filter(piece -> ((SinglePoolElement) piece.getElement()).getTemplateLocation().getPath().startsWith("facilities/"))
                .flatMap(piece -> level.getStructureManager().getOrCreate(((SinglePoolElement) piece.getElement()).getTemplateLocation())
                        .getJigsaws(piece.getPosition(), piece.getRotation()).stream()).map(socket -> socket.info().pos()).toList();
        Direction turn = Direction.Plane.HORIZONTAL.stream().filter(direction -> houseDoors.contains(sideCurb.relative(direction, 5)))
                .findFirst().orElseThrow();
        for (int i = 0; i <= 5; i++) {
            seamChunks.add(ChunkPos.containing(curb.relative(lane, i)));
            seamChunks.add(ChunkPos.containing(sideCurb.relative(turn, i)));
        }
        for (BlockPos opening : List.of(curb, sideCurb)) {
            for (int height = 1; height <= 3; height++) {
                helper.assertTrue(level.isEmptyBlock(opening.above(height)), "Road junction needs three blocks of headroom");
            }
        }
        for (ChunkPos chunk : seamChunks) {
            level.getChunk(chunk.x(), chunk.z());
            BoundingBox bounds = new BoundingBox(chunk.getMinBlockX(), level.getMinY(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), level.getMaxY(), chunk.getMaxBlockZ());
            for (StructureStart start : starts) {
                if (start.getBoundingBox().intersects(bounds)) {
                    StructureStart reloaded = StructureStart.loadStaticStart(serialization,
                            start.createTag(serialization, start.getChunkPos()), level.getSeed());
                    helper.assertTrue(reloaded != null && reloaded.isValid(), "Could not reload the district start");
                    reloaded.placeInChunk(level, level.structureManager(), level.getChunkSource().getGenerator(),
                            RandomSource.create(81), bounds, chunk);
                }
            }
        }
        for (int i = road.size() / 2 - 1; i <= road.size() / 2; i++) {
            BlockPos block = road.get(i);
            helper.assertTrue(level.getBlockState(block).is(Blocks.POLISHED_ANDESITE) && level.isEmptyBlock(block.above()),
                    "The district seam did not place a walkable deck at " + block);
            BlockState wall = level.getBlockState(block.relative(link.direction().getClockWise(), SectStairway.HALF_WIDTH).above());
            helper.assertTrue(wall.is(BlockTags.WALLS), "The district seam is missing a stone railing at " + block);
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                EnumProperty<WallSide> property = switch (direction) {
                    case NORTH -> BlockStateProperties.NORTH_WALL;
                    case EAST -> BlockStateProperties.EAST_WALL;
                    case SOUTH -> BlockStateProperties.SOUTH_WALL;
                    case WEST -> BlockStateProperties.WEST_WALL;
                    default -> throw new IllegalArgumentException("Expected a horizontal direction");
                };
                helper.assertTrue(wall.getValue(property) == (direction.getAxis() == link.direction().getAxis() ? WallSide.LOW : WallSide.NONE),
                        "The rotated stone railing must follow the road across the district seam");
            }
        }
        for (SectTerrain.Turnoff turnoff : turnoffs) {
            for (int i = 0; i <= 8; i++) {
                BlockPos deck = turnoff.center().relative(turnoff.outward(), i);
                helper.assertTrue(level.getBlockState(deck).is(Blocks.POLISHED_ANDESITE) && level.isEmptyBlock(deck.above()),
                        "The new branch must open at the bend and meet its approach at " + deck);
            }
        }
        for (BlockPos bend : bends) {
            helper.assertTrue(level.getBlockState(bend).is(Blocks.POLISHED_ANDESITE) && level.isEmptyBlock(bend.above()),
                    "A serialized bend must place a level turning landing at " + bend);
        }
        for (BlockPos deck : splitDeck) {
            helper.assertTrue(level.getBlockState(deck).is(Blocks.POLISHED_ANDESITE)
                            && IntStream.rangeClosed(1, 3).mapToObj(deck::above)
                            .allMatch(pos -> level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()),
                    "The split road must be walkable after loading both districts at " + deck);
        }
        for (BlockPos deck : loopApproach)
            helper.assertTrue(level.getBlockState(deck).is(SectBlockTags.SNOW_FREE_PAVING) && level.isEmptyBlock(deck.above()),
                    "A loop approach must open through the curb and meet its building lane at " + deck);
        for (int i = 0; i <= 5; i++) {
            BlockPos pos = curb.relative(lane, i);
            helper.assertTrue(level.getBlockState(pos).is(Blocks.POLISHED_ANDESITE) && level.isEmptyBlock(pos.above()),
                    "The saved street must connect to the main road at " + pos);
            BlockPos side = sideCurb.relative(turn, i);
            helper.assertTrue(level.getBlockState(side).is(Blocks.POLISHED_ANDESITE) && level.isEmptyBlock(side.above()),
                    "The saved junction must connect the side street to its house at " + side);
        }
    }

    private static boolean mainRoadEntrance(SectTerrain.Plan plan, BlockPos curb) {
        return plan.roads().stream().filter(road -> !road.closesLoop()).anyMatch(road ->
                road.tiles().contains(curb.relative(road.direction().getClockWise(), LargeSectStructure.ROAD_HALF_WIDTH))
                        || road.tiles().contains(curb.relative(road.direction().getCounterClockWise(), LargeSectStructure.ROAD_HALF_WIDTH)));
    }

    private static Optional<Direction> loopExit(SectTerrain.Plan plan, BlockPos curb) {
        return Direction.Plane.HORIZONTAL.stream().filter(exit -> {
            BlockPos center = curb.relative(exit.getOpposite(), LargeSectStructure.ROAD_HALF_WIDTH);
            return plan.roads().stream().anyMatch(road -> road.closesLoop() && road.tiles().contains(center));
        }).findFirst();
    }

    public static void mountainDistricts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos root = new ChunkPos(0, 0);
        // A diagonal ridge rises away from the entrance, so every axis needs a graded road.
        SectTerrain.Ground ridge = (x, z) -> 90 + Math.floorDiv(x + z, 12);
        SectTerrain.Plan plan = SectTerrain.survey(root, 14, ridge, -56, 280).orElseThrow();
        helper.assertTrue(plan.mountain(), "Mountain terrain must select the graded layout");
        helper.assertTrue(plan.plazas().get(SectPlacement.MAIN_DISTRICT_COUNT - 1).getY() > plan.plazas().getFirst().getY() + 12,
                "Mountain plazas must ascend");
        List<StructurePiece> pieces = new ArrayList<>();
        for (int stage = plan.plazas().size() - 1; stage >= 0; stage--) {
            ChunkPos chunk = ChunkPos.containing(plan.plazas().get(stage));
            List<StructurePiece> local = LargeSectStructure.district(context(level, chunk, 14), plan, stage, ridge).orElseThrow()
                    .getPiecesBuilder().build().pieces();
            checkReferences(helper, chunk, BoundingBox.encapsulatingBoxes(local.stream().map(StructurePiece::getBoundingBox).toList()).orElseThrow());
            pieces.addAll(local);
        }
        helper.assertTrue(templates(pieces).contains("ramp"), "Mountain roads did not use half-step templates");
        helper.assertTrue(pieces.stream().anyMatch(SectFrontage.Entrance.class::isInstance),
                "Mountain roads should support buildings where an approach has a dry landing");
        checkRoad(helper, plan, pieces);
        helper.succeed();
    }

    private static RandomSpreadStructurePlacement primaryPlacement(ServerLevel level) {
        return (RandomSpreadStructurePlacement) level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE_SET, Sect.id("large"))).value().placement();
    }

    static void checkRoad(GameTestHelper helper, SectTerrain.Plan plan,
                          List<StructurePiece> pieces) {
        helper.assertTrue(reachableDistricts(plan, null) == plan.plazas().size(), "Each plaza must join the road network");
        List<SectTerrain.Road> loops = plan.roads().stream().filter(SectTerrain.Road::closesLoop).toList();
        if (!loops.isEmpty()) {
            helper.assertTrue(loops.stream().allMatch(loop -> reachableDistricts(plan, loop) == plan.plazas().size()),
                    "Every loop must provide an alternate route through the road network");
            helper.assertTrue(plan.roads().stream().filter(road -> !road.closesLoop())
                            .anyMatch(road -> reachableDistricts(plan, road) == plan.plazas().size()),
                    "The loop must keep the network connected when a base road in it is closed");
        }
        List<StructurePiece> templates = pieces.stream().filter(PoolElementStructurePiece.class::isInstance).toList();
        long arrivalDetails = templates.stream().map(PoolElementStructurePiece.class::cast)
                .filter(piece -> piece.getElement() instanceof SinglePoolElement element
                        && element.getTemplateLocation().getPath().startsWith("plazas/details/"))
                .count();
        helper.assertTrue(arrivalDetails == 5, "The arrival plaza must retain all five details after fitting the district");
        for (BlockPos center : plan.plazas()) {
            PoolElementStructurePiece plaza = templates.stream().filter(piece -> piece.getBoundingBox().isInside(center))
                    .map(PoolElementStructurePiece.class::cast).findFirst().orElseThrow();
            List<StructureTemplate.JigsawBlockInfo> sockets = plaza.getElement().getShuffledJigsawBlocks(helper.getLevel().getStructureManager(),
                    plaza.getPosition(), plaza.getRotation(), RandomSource.create(0));
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos opening = center.relative(direction, SectTerrain.PLAZA_RADIUS);
                helper.assertTrue(sockets.stream().anyMatch(socket -> socket.info().pos().equals(opening)
                                && JigsawBlock.getFrontFacing(socket.info().state()) == direction),
                        "The district street must connect on the plaza axis at " + opening);
            }
        }
        PoolElementStructurePiece gate = templates.stream().map(PoolElementStructurePiece.class::cast)
                .filter(piece -> piece.getElement() instanceof SinglePoolElement element
                        && family(element.getTemplateLocation()).equals("gate"))
                .findFirst().orElseThrow();
        StructureTemplate.JigsawBlockInfo entry = gate.getElement().getShuffledJigsawBlocks(helper.getLevel().getStructureManager(),
                gate.getPosition(), gate.getRotation(), RandomSource.create(0)).getFirst();
        Direction outward = plan.approach().direction();
        BlockPos roadEnd = plan.approach().tiles().getLast();
        helper.assertTrue(gate.getRotation().rotate(Direction.SOUTH) == outward
                        && entry.info().pos().equals(roadEnd.relative(outward))
                        && JigsawBlock.getFrontFacing(entry.info().state()) == outward.getOpposite()
                        && templates.stream().anyMatch(piece -> piece != gate && piece.getBoundingBox().isInside(roadEnd)),
                "Gate must face outward with its back joined to the approach road");
        List<SectStairway> stairs = pieces.stream().filter(SectStairway.class::isInstance).map(SectStairway.class::cast).toList();
        List<EnumSet<Direction>> exits = new ArrayList<>();
        for (BlockPos ignored : plan.plazas()) exits.add(EnumSet.noneOf(Direction.class));
        exits.get(plan.approach().from()).add(plan.approach().direction());
        for (SectTerrain.Road road : plan.roads()) {
            helper.assertTrue(exits.get(road.from()).add(road.direction()) && exits.get(road.to()).add(road.destinationExit()),
                    "Each road must have its own plaza exits");
            ArrayList<BlockPos> checks = new ArrayList<>(road.tiles());
            BlockPos start = plan.plazas().get(road.from()).relative(road.direction(), SectTerrain.PLAZA_RADIUS);
            BlockPos end = plan.plazas().get(road.to()).relative(road.destinationExit(), SectTerrain.PLAZA_RADIUS);
            helper.assertTrue(road.tiles().getFirst().equals(start.relative(road.direction()))
                            && road.tiles().getLast().equals(end.relative(road.destinationExit())),
                    "Road endpoints must line up with both plaza openings");
            for (BlockPos opening : List.of(start, end)) {
                helper.assertTrue(pieces.stream().filter(SectWallPiece.class::isInstance)
                                .noneMatch(wall -> wall.getBoundingBox().isInside(opening.above())),
                        "A connected road must keep its plaza opening at " + opening);
                checks.add(opening);
            }
            for (BlockPos tile : checks) {
                long matches = templates.stream().filter(piece -> piece.getBoundingBox().isInside(tile)).count()
                        + stairs.stream().filter(piece -> piece.covers(tile)).count();
                helper.assertTrue(matches == 1, "Expected one piece covering road surface at " + tile + ", got " + matches);
            }
        }
    }

    private static int reachableDistricts(SectTerrain.Plan plan, SectTerrain.@Nullable Road removed) {
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        Set<Integer> visited = new HashSet<>();
        queue.add(0);
        visited.add(0);
        while (!queue.isEmpty()) {
            int stage = queue.removeFirst();
            for (SectTerrain.Road road : plan.roads()) {
                if (road == removed || road.from() != stage && road.to() != stage) continue;
                int destination = road.from() == stage ? road.to() : road.from();
                if (visited.add(destination)) queue.addLast(destination);
            }
        }
        return visited.size();
    }
}
