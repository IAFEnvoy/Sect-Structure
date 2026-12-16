package com.iafenvoy.mxt.sect.gametest.structure;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.gametest.SectGameTests.Test;
import com.iafenvoy.mxt.sect.world.road.SectRoadLamp;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.*;
import java.util.stream.IntStream;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

public final class TemplateGameTests {
    private TemplateGameTests() {
    }

    public static void templateAssets(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        StructureTemplateManager manager = level.getStructureManager();
        Registry<StructureTemplatePool> pools = level.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL);
        Map<Identifier, Integer> campusStreets = new HashMap<>();
        Map<String, Set<Identifier>> templates = new HashMap<>();
        pools.listElements().filter(pool -> pool.key().identifier().getNamespace().equals("sect")).forEach(pool -> {
            for (Pair<StructurePoolElement, Integer> entry : pool.value().getTemplates()) {
                SinglePoolElement element = (SinglePoolElement) entry.getFirst();
                Identifier id = element.getTemplateLocation();
                if (pool.key().identifier().equals(Sect.id("roads/campus_streets")))
                    helper.assertTrue(campusStreets.put(id, entry.getSecond()) == null, "Duplicate campus street " + id);
                helper.assertTrue(manager.get(id).isPresent(), "Missing template " + id);
                if (!id.getPath().startsWith("city/"))
                    templates.computeIfAbsent(family(id), ignored -> new HashSet<>()).add(id);
            }
        });
        helper.assertTrue(campusStreets.equals(Map.of(Sect.id("roads/streets/campus_street_1"), 5,
                        Sect.id("roads/streets/campus_street_2"), 3, Sect.id("roads/streets/campus_street_4"), 2)),
                "Unexpected campus street weights: " + campusStreets);
        for (String name : List.of("great_hall_1", "great_hall_2", "great_hall_4", "side_hall_1")) {
            StructureTemplate hall = manager.get(Sect.id("sect/main_court/" + name)).orElseThrow();
            Vec3i size = hall.getSize();
            helper.assertTrue(size.getX() == 35 && size.getZ() == 25 && (size.getY() >= 20) == name.startsWith("great_hall_"),
                    "Unexpected hall footprint or roof height: " + name);
        }
        Set<String> plazaBases = Set.of("small_plaza", "medium_plaza", "arrival");
        // 55 families before the peak sets; blade, artifact, formation, talisman, body and music add six.
        helper.assertTrue(templates.size() == 61, "Unexpected template families: " + templates.keySet());
        templates.forEach((type, choices) -> {
            boolean valid = switch (type) {
                case "campus_street" -> choices.equals(campusStreets.keySet());
                case "spear" -> !choices.isEmpty();
                default -> plazaBases.contains(type) ? choices.size() == 1 : choices.size() >= 4;
            };
            helper.assertTrue(valid, "Incorrect template count for " + type + ": " + choices);
        });
        Block grayTiles = BuiltInRegistries.BLOCK.getValue(Identifier.parse("ultramarine:gray_roof_tile_stairs"));
        Block blackTiles = BuiltInRegistries.BLOCK.getValue(Identifier.parse("ultramarine:black_roof_tile_stairs"));
        Block tallWindow = BuiltInRegistries.BLOCK.getValue(Identifier.parse("ultramarine:song_wooden_window"));
        Map<String, Block> facilities = Map.of("steward_office", Blocks.LECTERN, "dining_hall", Blocks.SMOKER,
                "forge", Blocks.SMITHING_TABLE, "elder_residence", Blocks.GREEN_BED,
                "spirit_pavilion", Blocks.ENCHANTING_TABLE, "sect_treasury", Blocks.CHEST);
        for (Identifier id : templates.values().stream().flatMap(Set::stream).toList()) {
            StructureTemplate model = manager.get(id).orElseThrow();
            String path = id.getPath();
            if (path.startsWith("sect/cultivation/") || path.startsWith("sect/training/") || path.startsWith("sect/peaks/")
                    || path.startsWith("sect/facilities/lodging_") || path.startsWith("sect/facilities/campus_")) {
                Vec3i size = model.getSize();
                List<StructureTemplate.JigsawBlockInfo> doors = model.getJigsaws(BlockPos.ZERO, Rotation.NONE);
                BlockPos entrance = new BlockPos(size.getX() / 2, 2, size.getZ() - 1);
                helper.assertTrue(doors.size() == 1 && doors.getFirst().info().pos().equals(entrance)
                                && doors.getFirst().name().equals(Sect.id("entry"))
                                && JigsawBlock.getFrontFacing(doors.getFirst().info().state()) == Direction.SOUTH,
                        "Shared buildings must expose the same south entrance to both generators: " + id);
            }
            HashSet<BlockPos> windows = new HashSet<>();
            model.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), tallWindow)
                    .forEach(window -> windows.add(window.pos()));
            helper.assertTrue(windows.stream().noneMatch(position -> windows.contains(position.above())),
                    "A two-block window overlaps another window in " + id);
            if (id.getPath().startsWith("sect/plazas/details/")) {
                StructurePlaceSettings settings = new StructurePlaceSettings();
                Set<BlockPos> water = new HashSet<>();
                model.filterBlocks(BlockPos.ZERO, settings, Blocks.WATER).forEach(block -> water.add(block.pos()));
                helper.assertTrue(model.filterBlocks(BlockPos.ZERO, settings, Blocks.LILY_PAD).stream()
                                .allMatch(block -> water.contains(block.pos().below())),
                        "A plaza lily pad needs water directly below it in " + id);
            }
        }
        for (int variant = 1; variant <= 4; variant++) {
            StructureTemplate library = manager.get(Sect.id("sect/halls/library_" + variant)).orElseThrow();
            StructureTemplate alchemy = manager.get(Sect.id("sect/halls/alchemy_house_" + variant)).orElseThrow();
            StructureTemplate hall = manager.get(Sect.id("sect/halls/hall_" + variant)).orElseThrow();
            helper.assertTrue(!library.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), Blocks.BOOKSHELF).isEmpty(),
                    "Library furniture is missing in variant " + variant);
            helper.assertTrue(!alchemy.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), Blocks.BREWING_STAND).isEmpty(),
                    "Alchemy furniture is missing in variant " + variant);
            Block roofTiles = variant == 3 ? blackTiles : grayTiles;
            helper.assertTrue(roofTiles != Blocks.AIR && !hall.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), roofTiles).isEmpty(),
                    "Ultramarine roof tiles are missing in hall " + variant);
            for (Map.Entry<String, Block> facility : facilities.entrySet()) {
                Identifier id = Sect.id("sect/facilities/" + facility.getKey() + "_" + variant);
                StructureTemplate model = manager.get(id).orElseThrow();
                List<StructureTemplate.JigsawBlockInfo> doors = model.getJigsaws(BlockPos.ZERO, Rotation.NONE);
                helper.assertTrue(model.getSize().getX() == 13 && model.getSize().getZ() == 16 && doors.size() == 1
                                && doors.getFirst().info().pos().equals(new BlockPos(6, 2, 15))
                                && JigsawBlock.getFrontFacing(doors.getFirst().info().state()) == Direction.SOUTH,
                        "Incorrect facility footprint or jigsaw entrance in " + id);
                List<StructureTemplate.StructureBlockInfo> furniture = model.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), facility.getValue());
                helper.assertTrue(!furniture.isEmpty(), "Interactive furniture is missing in " + id);
                if (facility.getValue() == Blocks.CHEST) {
                    helper.assertTrue(furniture.stream().anyMatch(chest -> chest.nbt() != null
                                    && chest.nbt().getStringOr("LootTable", "").equals("sect:chests/sect_treasury")),
                            "The treasury has no loot chest in " + id);
                }
            }
        }
        helper.succeed();
    }

    public static void buildingClearanceAndLighting(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(256, 32, 256);
        StructureTemplateManager manager = level.getStructureManager();
        SinglePoolElement training = LargeSectStructure.pool(context(level, ChunkPos.containing(origin), level.getSeed()), "sect/wing")
                .value().getTemplates().stream().map(entry -> (SinglePoolElement) entry.getFirst())
                .filter(element -> element.getTemplateLocation().equals(Sect.id("sect/courtyards/training_yard_1")))
                .findFirst().orElseThrow();
        for (Rotation rotation : List.of(Rotation.NONE, Rotation.CLOCKWISE_90)) {
            BlockPos start = origin.east(48 * rotation.ordinal());
            PoolElementStructurePiece entrance = new PoolElementStructurePiece(manager, training, start, training.getGroundLevelDelta(), rotation,
                    training.getBoundingBox(manager, start, rotation), JigsawStructure.DEFAULT_LIQUID_SETTINGS);
            placeTestPieces(level, List.of(entrance), start);
            for (int x = 9; x <= 13; x++) {
                for (int z = 17; z <= 22; z++) {
                    for (int y = 3; y <= 5; y++) {
                        BlockPos opening = start.offset(new BlockPos(x, y, z).rotate(rotation));
                        helper.assertTrue(level.isEmptyBlock(opening), "The gate needs three clear blocks at " + opening);
                    }
                }
            }
            BlockPos column = start.offset(new BlockPos(8, 5, 18).rotate(rotation));
            helper.assertTrue(level.getBlockState(column).is(Blocks.RED_TERRACOTTA), "The raised gate needs a continuous pillar");
            StructureTemplate template = manager.get(training.getTemplateLocation()).orElseThrow();
            for (StructureTemplate.StructureBlockInfo block : template.filterBlocks(start, new StructurePlaceSettings().setRotation(rotation), Blocks.LANTERN)) {
                BlockPos lamp = block.pos();
                BlockState state = level.getBlockState(lamp);
                helper.assertTrue(state.is(Blocks.LANTERN) && state.canSurvive(level, lamp)
                                && state.getLightEmission() > 0,
                        "The placed lantern needs a solid support and must emit light at " + lamp);
            }
        }

        BlockPos courtOrigin = origin.south(48);
        PoolElementStructurePiece court = piece(level, "sect/lecture_court", courtOrigin);
        placeTestPieces(level, List.of(court), courtOrigin);
        for (int y = 4; y <= 7; y++) {
            helper.assertTrue(level.getBlockState(courtOrigin.offset(17, y, 18)).is(Blocks.RED_TERRACOTTA),
                    "The crossing pavilion must be supported from its first floor");
        }
        BlockPos slopeNorth = courtOrigin.offset(21, 10, 17);
        helper.assertTrue(level.getBlockState(slopeNorth).getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.SOUTH,
                "The roof tile must rise from the north eave toward the ridge");

        PoolElementStructurePiece inner = piece(level, "sect/inner_hall", origin.south(160), Rotation.COUNTERCLOCKWISE_90, 0);
        placeTestPieces(level, List.of(inner), inner.getPosition());
        checkFacade(helper, inner, new BoundingBox(4, 8, 20, 14, 8, 20), new BlockPos(9, 5, 20));
        checkFacade(helper, inner, new BoundingBox(29, 6, 28, 37, 6, 28), new BlockPos(33, 3, 28));
        BlockPos windowTop = inner.getPosition().offset(new BlockPos(5, 7, 20).rotate(inner.getRotation()));
        Block window = BuiltInRegistries.BLOCK.getValue(Identifier.parse("ultramarine:song_wooden_window"));
        helper.assertTrue(level.getBlockState(windowTop.below()).is(window) && level.isEmptyBlock(windowTop),
                "The carved window needs room for the upper half of its model");

        PoolElementStructurePiece shrine = piece(level, "sect/sanctuary", origin.south(235), Rotation.COUNTERCLOCKWISE_90, 1);
        placeTestPieces(level, List.of(shrine), shrine.getPosition());
        checkFacade(helper, shrine, new BoundingBox(10, 8, 12, 24, 9, 12), new BlockPos(17, 5, 12));

        BlockPos road = origin.south(112).above(2);
        Structure.GenerationContext roadContext = context(level, ChunkPos.containing(road), level.getSeed());
        List<BlockPos> tiles = IntStream.range(0, 10).mapToObj(road::south).toList();
        StructurePiecesBuilder pieces = new StructurePiecesBuilder();
        LargeSectStructure.placeRoad(roadContext, pieces, tiles, Direction.SOUTH, (x, z) -> road.getY(), false, 0, tiles.size());
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        List<StructurePiece> reloaded = pieces.build().pieces().stream().map(piece -> piece instanceof SectRoadLamp
                ? new SectRoadLamp(piece.createTag(serialization)) : piece).toList();
        placeTestPieces(level, reloaded, road);
        BlockPos lamp = road.south(4).west(3).above(2);
        helper.assertTrue(level.getBlockState(lamp).is(Blocks.LANTERN) && level.getBlockState(lamp).canSurvive(level, lamp),
                "Short road segments need a supported roadside lantern");
        helper.succeed();
    }

    public static void lanternSlabSupports(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos source = helper.absolutePos(BlockPos.ZERO).offset(64, 32, 64);
        BlockPos target = source.south(16);
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        BlockState lantern = Blocks.LANTERN.defaultBlockState();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        level.setBlock(source, slab.setValue(BlockStateProperties.WATERLOGGED, true), flags);
        level.setBlock(source.above(), lantern, flags);
        level.setBlock(source.east(2), slab, flags);
        level.setBlock(source.east(2).above(), Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), flags);
        level.setBlock(source.east(2).above(2), lantern, flags);
        level.setBlock(source.east(4), slab, flags);
        level.setBlock(source.east(4).above(2), Blocks.STONE_BRICKS.defaultBlockState(), flags);
        level.setBlock(source.east(4).above(), lantern.setValue(BlockStateProperties.HANGING, true), flags);

        StructureTemplate template = new StructureTemplate();
        template.fillFromWorld(level, source, new Vec3i(5, 3, 1), false, List.of());
        StructureProcessorList processors = level.registryAccess().lookupOrThrow(Registries.PROCESSOR_LIST)
                .getOrThrow(ResourceKey.create(Registries.PROCESSOR_LIST, Sect.id("weathered_paving"))).value();
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(Rotation.CLOCKWISE_90).setKnownShape(true);
        processors.list().forEach(settings::addProcessor);
        helper.assertTrue(template.placeInWorld(level, target, target, settings, RandomSource.create(1), flags),
                "The lantern fixture should place as a rotated template");

        for (int offset : new int[]{0, 2}) {
            BlockState full = level.getBlockState(target.south(offset));
            helper.assertTrue(full.is(slab.getBlock()) && full.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE
                            && !full.getValue(BlockStateProperties.WATERLOGGED),
                    "A template lantern or its pedestal needs a full dry slab of the original material");
        }
        BlockPos hanging = target.south(4).above();
        helper.assertTrue(level.getBlockState(hanging).is(Blocks.LANTERN)
                        && level.getBlockState(hanging).getValue(BlockStateProperties.HANGING)
                        && level.getBlockState(hanging.below()).getValue(BlockStateProperties.SLAB_TYPE) == SlabType.BOTTOM,
                "A hanging lantern does not need a full slab on the floor");
        helper.assertTrue(level.getBlockState(target.above()).canSurvive(level, target.above())
                        && level.getBlockState(target.south(2).above(2)).canSurvive(level, target.south(2).above(2)),
                "Standing lanterns should survive placement");

        BlockPos programmatic = source.east(12);
        for (SlabType type : List.of(SlabType.BOTTOM, SlabType.TOP)) {
            BlockPos deck = type == SlabType.BOTTOM ? programmatic : programmatic.east(2);
            level.setBlock(deck, slab.setValue(BlockStateProperties.SLAB_TYPE, type), flags);
            placeTestPieces(level, List.of(new SectRoadLamp(deck)), deck);
            helper.assertTrue(level.getBlockState(deck).getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE
                            && level.getBlockState(deck.above(2)).is(Blocks.LANTERN),
                    "A generated street lamp must stand on a double slab even on a half-step");
        }
        helper.succeed();
    }

    private static void checkFacade(GameTestHelper helper, PoolElementStructurePiece piece, BoundingBox band, BlockPos doorway) {
        ServerLevel level = helper.getLevel();
        for (BlockPos cell : BlockPos.betweenClosed(band.minX(), band.minY(), band.minZ(), band.maxX(), band.maxY(), band.maxZ())) {
            BlockPos pos = piece.getPosition().offset(cell.rotate(piece.getRotation()));
            helper.assertTrue(level.getBlockState(pos).isFaceSturdy(level, pos, Direction.UP),
                    "Missing wall infill under the eave at " + pos);
        }
        for (int across = -2; across <= 2; across++) {
            for (int height = 0; height < 3; height++) {
                BlockPos cell = doorway.offset(across, height, 0);
                BlockPos pos = piece.getPosition().offset(cell.rotate(piece.getRotation()));
                helper.assertTrue(level.isEmptyBlock(pos), "The doorway requires five clear columns with three blocks of headroom at " + pos);
            }
        }
    }

    public static void ornamentsAndJunctions(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(384, 32, 320);
        Rotation rotation = Rotation.CLOCKWISE_180;
        PoolElementStructurePiece hall = piece(level, "sect/inner_hall", origin, rotation, 1);
        placeTestPieces(level, List.of(hall), origin);

        Block lion = BuiltInRegistries.BLOCK.getValue(Identifier.parse("ultramarine:small_stone_guardian_lion"));
        for (int x : new int[]{6, 12}) {
            BlockPos former = origin.offset(new BlockPos(x, 3, 29).rotate(rotation));
            BlockPos front = former.relative(rotation.rotate(Direction.SOUTH));
            helper.assertTrue(level.isEmptyBlock(former) && level.getBlockState(front).is(lion),
                    "The lion needs one clear block behind its anchor for the model to fit");
        }
        Block roofEdge = BuiltInRegistries.BLOCK.getValue(Identifier.parse("ultramarine:black_roof_tile_edge"));
        BlockPos eave = origin.offset(new BlockPos(2, 9, 30).rotate(rotation));
        helper.assertTrue(level.getBlockState(eave).is(roofEdge) && level.isEmptyBlock(eave.above()),
                "The corner tile should be level with the rest of the eave");

        Block charm = BuiltInRegistries.BLOCK.getValue(Identifier.parse("ultramarine:green_glazed_roof_charm"));
        for (int x : new int[]{28, 38}) {
            Direction inward = rotation.rotate(x == 28 ? Direction.EAST : Direction.WEST);
            BlockPos crest = origin.offset(new BlockPos(x, 21, 14).rotate(rotation));
            BlockState state = level.getBlockState(crest);
            helper.assertTrue(state.is(charm) && state.getValue(BlockStateProperties.HORIZONTAL_FACING) == inward,
                    "The carved end of the ornament should extend out from the ridge");
            helper.assertTrue(level.isEmptyBlock(crest.below()) && level.isEmptyBlock(crest.below().relative(inward.getOpposite())),
                    "The ornament model needs both cells under its base clear");
        }
        for (int z : new int[]{26, 27, 28, 30, 31, 32}) {
            for (int x = 20; x <= 22; x++) {
                BlockPos paving = origin.offset(new BlockPos(x, 2, z).rotate(rotation));
                BlockState surface = level.getBlockState(paving);
                helper.assertTrue(surface.is(Blocks.POLISHED_ANDESITE) || surface.is(Blocks.ANDESITE),
                        "Side path edging should follow the outside of the junction at " + paving);
            }
        }

        BlockPos gateOrigin = origin.east(64);
        PoolElementStructurePiece gate = piece(level, "sect/grand_gate", gateOrigin, Rotation.NONE, 2);
        placeTestPieces(level, List.of(gate), gateOrigin);
        for (int x : new int[]{17, 25}) {
            for (int y = 4; y <= 6; y++) {
                helper.assertTrue(level.getBlockState(gateOrigin.offset(x, y, 11)).is(Blocks.RED_WOOL),
                        "The gate column should run continuously up to its capital");
            }
        }
        for (int x : new int[]{16, 26}) {
            BlockPos lamp = gateOrigin.offset(x, 6, 11);
            BlockState state = level.getBlockState(lamp);
            helper.assertTrue(state.is(Blocks.LANTERN) && state.getValue(BlockStateProperties.HANGING) && state.canSurvive(level, lamp),
                    "The relocated lantern should hang from a solid beam at " + lamp);
        }
        helper.succeed();
    }

    public static Test hallRoof(int variant, int halfWidth, int halfDepth, int beam) {
        return new Test("hall_roof_" + variant, "sect/halls/hall_" + variant, helper -> {
            for (int x = 16 - halfWidth + 1; x < 16 + halfWidth; x++) {
                for (int z = 11 - halfDepth + 1; z < 11 + halfDepth; z++) {
                    helper.assertBlockPresent(Blocks.DARK_OAK_PLANKS, x, beam, z);
                    helper.assertFalse(helper.getLevel().canSeeSky(helper.absolutePos(new BlockPos(x, beam - 2, z))),
                            "Light enters the hall roof at " + x + ", " + z);
                }
            }
            helper.succeed();
        });
    }

    public static void enchantingPavilions(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(512, 48, 384);
        for (int variant = 0; variant < 4; variant++) {
            Rotation rotation = Rotation.values()[variant];
            BlockPos start = origin.east(36 * variant);
            PoolElementStructurePiece pavilion = piece(level, "sect/spirit_pavilion", start, rotation, variant);
            placeTestPieces(level, List.of(pavilion), start);
            BlockPos table = start.offset(new BlockPos(6, 3, variant == 1 ? 7 : 6).rotate(rotation));
            helper.assertTrue(level.getBlockState(table).is(Blocks.ENCHANTING_TABLE), "Missing enchanting table in pavilion " + (variant + 1));
            long shelves = EnchantingTableBlock.BOOKSHELF_OFFSETS.stream()
                    .filter(offset -> EnchantingTableBlock.isValidBookShelf(level, table, offset)).count();
            helper.assertTrue(shelves >= 15, "The enchanting table needs fifteen usable shelves in pavilion " + (variant + 1));

            for (BlockPos cell : BlockPos.betweenClosed(3, 8, 4, 9, 8, 11)) {
                BlockPos ceiling = start.offset(cell.rotate(rotation));
                helper.assertTrue(level.getBlockState(ceiling).isFaceSturdy(level, ceiling, Direction.UP), "An opening in the pavilion ceiling at " + ceiling);
            }
            BlockPos ridge = start.offset(new BlockPos(6, 8, 8).rotate(rotation));
            for (int y = ridge.getY(); y <= pavilion.getBoundingBox().maxY(); y++) {
                helper.assertFalse(level.isEmptyBlock(ridge.atY(y)), "An interruption under the ridge at " + ridge.atY(y));
            }
            for (int y = 3; y <= 5; y++) {
                BlockPos doorway = start.offset(new BlockPos(6, y, 12).rotate(rotation));
                helper.assertTrue(level.isEmptyBlock(doorway), "The pavilion doorway needs three clear blocks at " + doorway);
            }
        }
        helper.succeed();
    }
}
