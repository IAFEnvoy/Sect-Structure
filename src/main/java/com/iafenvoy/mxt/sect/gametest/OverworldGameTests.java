package com.iafenvoy.mxt.sect.gametest;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import com.iafenvoy.mxt.sect.worldgen.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;

import java.util.ArrayList;
import java.util.List;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

final class OverworldGameTests {
    private OverworldGameTests() {
    }

    static void overworldCandidates(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) registries.lookupOrThrow(Registries.WORLD_PRESET)
                .getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions().overworld();
        NoiseGeneratorSettings noise = generator.generatorSettings().value();
        LevelHeightAccessor height = LevelHeightAccessor.create(noise.noiseSettings().minY(), noise.noiseSettings().height());
        long seed = 41777;
        RandomState random = RandomState.create(noise, registries.lookupOrThrow(Registries.NOISE), seed);
        checkOverworldSite(helper, generator, height, random, seed, new ChunkPos(1, -77), false);
        checkNoiseColumns(helper, generator, height, random, seed);
        checkReportedRiverbank(helper, generator, height);
        checkReportedCoast(helper, generator, height);
        checkReportedDistrictStreet(helper, generator, height);
        helper.succeed();
    }

    static void outpostSpacing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) registries.lookupOrThrow(Registries.WORLD_PRESET)
                .getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions().overworld();
        NoiseGeneratorSettings noise = generator.generatorSettings().value();
        LevelHeightAccessor height = LevelHeightAccessor.create(noise.noiseSettings().minY(), noise.noiseSettings().height());
        long seed = 6462276083531821053L;
        RandomState random = RandomState.create(noise, registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkPos outpostChunk = new ChunkPos(-558, 647);
        ChunkPos sectChunk = new ChunkPos(-559, 644);
        var sets = registries.lookupOrThrow(Registries.STRUCTURE_SET);
        StructureSet outposts = sets.getOrThrow(BuiltinStructureSets.PILLAGER_OUTPOSTS).value();
        helper.assertTrue(outposts.placement().isStructureChunk(generator.createState(sets, random, seed), outpostChunk.x(), outpostChunk.z()),
                "The reported outpost passes vanilla placement restrictions");
        Holder.Reference<Structure> outpost = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.PILLAGER_OUTPOST);
        StructureStart vanilla = outpost.value().generate(outpost, level.dimension(), registries, generator, generator.getBiomeSource(), random,
                level.getStructureManager(), seed, outpostChunk, 0, height, outpost.value().biomes()::contains);
        helper.assertTrue(vanilla.isValid(), "The outpost should still generate");

        BoundingBox plaza = new BoundingBox(-8957, 65, 10291, -8915, 74, 10333);
        helper.assertTrue(vanilla.getPieces().stream().anyMatch(piece -> piece.getBoundingBox().intersects(plaza)
                        && piece instanceof PoolElementStructurePiece jigsaw && jigsaw.getElement() instanceof SinglePoolElement element
                        && element.getTemplateLocation().getPath().equals("pillager_outpost/feature_cage_with_allays")),
                "An outpost cage should intersect the reported plaza even though the tower starts farther south");

        Holder.Reference<Structure> sect = registries.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, SectWorldgen.id("large")));
        Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(),
                random, level.getStructureManager(), seed, sectChunk, height, sect.value().biomes()::contains);
        helper.assertFalse(SectStructureSpacing.clear(context, List.of(plaza)), "Reserve the satellite pieces as well as the tower");
        helper.assertTrue(sect.value().findValidGenerationPoint(context).isEmpty(), "Skip the large sect at the reported overlapping start");
        helper.succeed();
    }

    private static void checkNoiseColumns(GameTestHelper helper, NoiseBasedChunkGenerator generator,
                                          LevelHeightAccessor height, RandomState random, long seed) {
        ServerLevel level = helper.getLevel();
        Structure.GenerationContext context = new Structure.GenerationContext(level.registryAccess(), generator, generator.getBiomeSource(),
                random, level.getStructureManager(), seed, new ChunkPos(1, -77), height, biome -> true);
        SectTerrain.Ground ground = SectTerrain.ground(context);
        for (int i = 0; i < 32; i++) {
            int baseX = 16 * (i * 139 - 721);
            int baseZ = 16 * (i * -207 + 890);
            for (int offset : new int[]{2, 11, 14, 5, 6, 0}) {
                int x = baseX + offset;
                int z = baseZ + 15 - offset;
                helper.assertTrue(ground.at(x, z) == generator.getFirstOccupiedHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, height, random)
                                && ground.solidAt(x, z) == generator.getFirstOccupiedHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, height, random),
                        "The shared noise cell must match vanilla surface and seabed heights at " + x + ", " + z);
            }
        }
    }

    private static void checkReportedRiverbank(GameTestHelper helper, NoiseBasedChunkGenerator generator,
                                               LevelHeightAccessor height) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        long seed = -8619469209206572117L;
        RandomState random = RandomState.create(generator.generatorSettings().value(), registries.lookupOrThrow(Registries.NOISE), seed);
        ChunkPos smallStart = new ChunkPos(-76, 3);
        Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), random,
                level.getStructureManager(), seed, smallStart, height, biome -> true);
        SectTerrain.Ground ground = SectTerrain.ground(context);
        BoundingBox flooded = new BoundingBox(-1227, 61, 77, -1205, 72, 99);
        helper.assertFalse(SectTerraces.range(flooded, 63, ground).fits(),
                "The herbal courtyard's footprint includes deep water");
        Holder.Reference<Structure> small = registries.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, SectWorldgen.id("small")));
        helper.assertFalse(small.value().generate(small, level.dimension(), registries, generator, generator.getBiomeSource(),
                        random, level.getStructureManager(), seed, smallStart, 0, height, small.value().biomes()::contains)
                .isValid(), "The reported riverbank cannot support the full small sect");
    }

    private static void checkReportedCoast(GameTestHelper helper, NoiseBasedChunkGenerator generator,
                                           LevelHeightAccessor height) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        long seed = 804635274509120844L;
        RandomState random = RandomState.create(generator.generatorSettings().value(), registries.lookupOrThrow(Registries.NOISE), seed);
        Structure structure = registries.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, SectWorldgen.id("large"))).value();
        Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), random,
                level.getStructureManager(), seed, new ChunkPos(-153, -159), height, structure.biomes()::contains);
        helper.assertTrue(structure.findValidGenerationPoint(context).isEmpty(),
                "A coastal site without room for the districts cannot be a large sect start");
    }

    private static void checkReportedDistrictStreet(GameTestHelper helper, NoiseBasedChunkGenerator generator,
                                                    LevelHeightAccessor height) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        long seed = -8403390496647924729L;
        RandomState random = RandomState.create(generator.generatorSettings().value(), registries.lookupOrThrow(Registries.NOISE), seed);
        Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), random,
                level.getStructureManager(), seed, new ChunkPos(-238, -74), height, biome -> true);
        PoolElementStructurePiece street = piece(level, "district_streets", new BlockPos(-3756, 73, -1193), Rotation.CLOCKWISE_90, 3);
        BlockPos opening = new BlockPos(-3762, 75, -1193);
        PoolElementStructurePiece court = piece(level, "district_wing", new BlockPos(-3773, 73, -1216), Rotation.NONE, 6);
        SectStreetLayout.End streetEnd = new SectStreetLayout.End(new BlockPos(-3778, 74, -1189), Direction.WEST, true);
        SectStreetLayout.End courtEnd = new SectStreetLayout.End(opening, Direction.NORTH, true);
        PoolElementStructurePiece graded = SectStreetLayout.grade(context, List.of(street, court), street, (SectStreetElement) street.getElement(),
                SectTerrain.ground(context), List.of(streetEnd, courtEnd), 0).orElseThrow();
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        PoolElementStructurePiece loaded = new PoolElementStructurePiece(serialization, graded.createTag(serialization));
        for (int step = -6; step <= 6; step++) {
            BlockPos deck = opening.east(step);
            for (int y = 0; y <= 4; y++) {
                level.setBlock(deck.above(y), Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        placeTestPieces(level, List.of(loaded), opening);
        for (int step = -6; step <= 6; step++) {
            BlockPos deck = opening.east(step);
            BlockState state = level.getBlockState(deck);
            helper.assertTrue((state.is(Blocks.SMOOTH_STONE) || state.is(Blocks.POLISHED_ANDESITE))
                            && level.isEmptyBlock(deck.above()) && level.isEmptyBlock(deck.above(4)),
                    "The shoulder should replace the dirt ridge with a clear, level apron at " + deck);
        }
    }

    private static void checkOverworldSite(GameTestHelper helper, NoiseBasedChunkGenerator generator,
                                           LevelHeightAccessor height, RandomState random, long seed,
                                           ChunkPos root, boolean mountain) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), random,
                level.getStructureManager(), seed, root, height, biome -> true);
        SectTerrain.Plan plan = LargeSectStructure.survey(context, root).orElseThrow(() ->
                new IllegalStateException("No branched " + (mountain ? "mountain" : "flat") + " plan at " + root));
        helper.assertTrue(plan.mountain() == mountain, "Incorrect layout on normal overworld terrain at " + root);
        BlockPos district = plan.plazas().get(3);
        BoundingBox nearbySite = BoundingBox.fromCorners(district.west(70).north(10), district.west(50).south(10));
        helper.assertFalse(LargeSectStructure.clearOfDistricts(context, nearbySite),
                "A separate sect must avoid a planned district even before that district is generated");
        List<StructurePiece> pieces = new ArrayList<>();
        for (int stage = plan.plazas().size() - 1; stage >= 0; stage--) {
            ChunkPos chunk = ChunkPos.containing(plan.plazas().get(stage));
            Holder.Reference<Structure> holder = registries.lookupOrThrow(Registries.STRUCTURE).getOrThrow(ResourceKey.create(
                    Registries.STRUCTURE, SectWorldgen.id(stage == 0 ? "large" : "large_district")));
            Structure structure = holder.value();
            StructureStart start = structure.generate(holder, level.dimension(), registries, generator,
                    generator.getBiomeSource(), random, level.getStructureManager(), seed, chunk, 0, height,
                    structure.biomes()::contains);
            helper.assertTrue(start.isValid(), "Default overworld placement failed for district " + stage + " at " + chunk);
            checkReferences(helper, chunk, start.getBoundingBox());
            pieces.addAll(start.getPieces());
        }
        DistrictGameTests.checkRoad(helper, plan, pieces);
        if (mountain) {
            helper.assertTrue(templates(pieces).contains("ramp") || pieces.stream().anyMatch(SectStairway.class::isInstance),
                    "The overworld mountain route must contain half-steps or a switchback");
        } else {
            long sideStreets = pieces.stream().filter(PoolElementStructurePiece.class::isInstance)
                    .map(PoolElementStructurePiece.class::cast)
                    .filter(piece -> ((SinglePoolElement) piece.getElement()).getTemplateLocation()
                            .getPath().startsWith("roads/streets/campus_street_"))
                    .count();
            helper.assertTrue(sideStreets >= 4, "Small changes in elevation should keep the campus side streets connected");
        }
    }

    static void hillsidePlacement(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) registries.lookupOrThrow(Registries.WORLD_PRESET)
                .getOrThrow(WorldPresets.NORMAL).value().createWorldDimensions().overworld();
        NoiseGeneratorSettings noise = generator.generatorSettings().value();
        LevelHeightAccessor height = LevelHeightAccessor.create(noise.noiseSettings().minY(), noise.noiseSettings().height());
        long seed = -5663265840182182624L;
        RandomState random = RandomState.create(noise, registries.lookupOrThrow(Registries.NOISE), seed);
        checkHillside(helper, generator, height, random, seed, new ChunkPos(-88, -17), "small");
        checkHillside(helper, generator, height, random, seed, new ChunkPos(-243, -44), "medium");
        helper.succeed();
    }

    private static void checkHillside(GameTestHelper helper, NoiseBasedChunkGenerator generator, LevelHeightAccessor height,
                                      RandomState random, long seed, ChunkPos chunk, String type) {
        ServerLevel level = helper.getLevel();
        RegistryAccess registries = level.registryAccess();
        Holder.Reference<Structure> holder = registries.lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, SectWorldgen.id(type)));
        Structure structure = holder.value();
        StructureStart result = structure.generate(holder, level.dimension(), registries, generator, generator.getBiomeSource(),
                random, level.getStructureManager(), seed, chunk, 0, height, structure.biomes()::contains);
        Sect.LOGGER.info("Screenshot regression: {} at {} is {}", type, chunk, result.isValid() ? "fitted" : "skipped");
        Structure.GenerationContext context = new Structure.GenerationContext(registries, generator, generator.getBiomeSource(), random,
                level.getStructureManager(), seed, chunk, height, structure.biomes()::contains);
        SectTerrain.Ground terrain = SectTerrain.ground(context);
        for (StructurePiece piece : result.getPieces()) {
            if (piece instanceof PoolElementStructurePiece template && !(template.getElement() instanceof SectStreetElement)) {
                helper.assertTrue(SectTerraces.fits(piece.getBoundingBox(),
                                template.getPosition().getY() + LargeSectStructure.DECK_HEIGHT, terrain),
                        "The real hillside cannot support " + template.getElement());
            }
        }
    }
}
