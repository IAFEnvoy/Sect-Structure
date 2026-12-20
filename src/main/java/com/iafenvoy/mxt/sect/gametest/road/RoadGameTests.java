package com.iafenvoy.mxt.sect.gametest.road;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.road.*;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectWallPiece;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.*;

import static com.iafenvoy.mxt.sect.gametest.GameTestSupport.*;

public final class RoadGameTests {
    private RoadGameTests() {
    }

    public static void gradedRoad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos chunk = ChunkPos.containing(helper.absolutePos(BlockPos.ZERO).offset(96, 0, 96));
        BlockPos origin = new BlockPos(chunk.getBlockX(3), level.getMinY() + 20, chunk.getBlockZ(3));
        Structure.GenerationContext context = context(level, chunk, level.getSeed());
        StructureTemplatePool pool = level.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL)
                .getOrThrow(ResourceKey.create(Registries.TEMPLATE_POOL, Sect.id("roads/streets"))).value();
        SectStreetElement element = (SectStreetElement) pool.getTemplates().stream().map(pair -> (SinglePoolElement) pair.getFirst())
                .filter(single -> single.getTemplateLocation().equals(Sect.id("roads/streets/street_straight_1")))
                .findFirst().orElseThrow();
        StructureTemplateManager manager = level.getStructureManager();
        BoundingBox bounds = element.getBoundingBox(manager, origin, Rotation.NONE);
        PoolElementStructurePiece piece = new PoolElementStructurePiece(manager, element, origin, element.getGroundLevelDelta(),
                Rotation.NONE, bounds, JigsawStructure.DEFAULT_LIQUID_SETTINGS);
        int deck = origin.getY() + LargeSectStructure.DECK_HEIGHT;
        SectTerrain.Ground terrain = (x, z) -> {
            int distance = z - origin.getZ();
            int street = deck - 4 + Math.floorDiv(distance, 4);
            return distance >= 8 && (x < origin.getX() + 1 || x > origin.getX() + 7) ? street - 5 : street;
        };
        SectStreetLayout.End north = new SectStreetLayout.End(origin.offset(4, -2, 0), Direction.NORTH, true);
        SectStreetLayout.End south = new SectStreetLayout.End(origin.offset(4, 2, 18), Direction.SOUTH, true);
        PoolElementStructurePiece graded = SectStreetLayout.grade(context, List.of(piece), piece, element, terrain, List.of(north, south), 0)
                .orElseThrow();
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        PoolElementStructurePiece restored = new PoolElementStructurePiece(serialization, graded.createTag(serialization));
        BlockPos center = origin.offset(4, 0, 9);
        BlockPos edge = center.west(3);
        SectStreetElement fitted = (SectStreetElement) restored.getElement();
        BlockPos walled = fitted.deckAt(restored.getPosition(), edge).orElseThrow();
        BlockPos shallow = fitted.deckAt(restored.getPosition(), edge.south(2)).orElseThrow();
        BlockPos cliff = fitted.deckAt(restored.getPosition(), edge.south(3)).orElseThrow();
        level.setBlock(walled.above().west(), Blocks.COBBLESTONE_WALL.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(shallow.west().below(2), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(cliff.west().below(3), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(center.east(4).above(10), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        for (int across = -3; across <= 3; across++) {
            level.setBlock(center.east(across).above(4), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(center.east(across).above(12), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (int z = Math.floorDiv(bounds.minZ(), 16); z <= Math.floorDiv(bounds.maxZ(), 16); z++) {
            ChunkPos target = new ChunkPos(chunk.x(), z);
            level.getChunk(target.x(), target.z());
            BoundingBox clip = new BoundingBox(target.getMinBlockX(), level.getMinY(), target.getMinBlockZ(),
                    target.getMaxBlockX(), level.getMaxY(), target.getMaxBlockZ());
            restored.place(level, level.structureManager(), context.chunkGenerator(), RandomSource.create(8), clip, origin, false);
        }
        BlockPos entrance = origin.offset(4, LargeSectStructure.DECK_HEIGHT, 18);
        helper.assertTrue(level.getBlockState(center).isFaceSturdy(level, center, Direction.UP)
                        && level.isEmptyBlock(center.above()),
                "The road should descend through the dip and leave headroom");
        helper.assertTrue(level.getBlockState(edge.below(3)).is(Blocks.STONE_BRICKS), "The raised edge needs solid fill");
        helper.assertTrue(level.getBlockState(walled.above().west()).is(Blocks.COBBLESTONE_WALL) && level.isEmptyBlock(walled.above()),
                "A neighboring wall must stay in place and keep the road edge free of fences");
        helper.assertTrue(level.isEmptyBlock(shallow.above()), "A two-block drop should stay open at " + shallow
                + ", got " + level.getBlockState(shallow.above()) + " above the deck, with " + level.getBlockState(shallow.west().below(2)) + " beside it");
        helper.assertTrue(level.getBlockState(center.east(4).above(10)).is(Blocks.STONE),
                "Clearing overhead terrain should stop at the edge of the road");
        for (int across = -3; across <= 3; across++) {
            helper.assertTrue(level.isEmptyBlock(center.east(across).above(4))
                            && level.getBlockState(center.east(across).above(12)).is(Blocks.STONE),
                    "The full width of the road needs headroom with high rock retained above");
        }
        helper.assertTrue(level.getBlockState(cliff.above()).is(Blocks.DARK_OAK_FENCE), "A clear three-block drop needs a fence");
        BlockPos post = cliff.above();
        level.setBlock(post.west(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        BlockState updated = Block.updateFromNeighbourShapes(level.getBlockState(post), level, post);
        helper.assertTrue(updated.getValue(CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(Direction.WEST)),
                "Ordinary chunk post-processing can connect a placed fence to a solid neighbor");
        BlockPos lower = entrance.north().below();
        helper.assertTrue(level.getBlockState(lower).isFaceSturdy(level, lower, Direction.UP) && level.isEmptyBlock(lower.above()),
                "The lower row must keep its full pavement at the foot of the ramp");
        checkHalfStep(helper, entrance);
        helper.succeed();
    }

    private static void checkHalfStep(GameTestHelper helper, BlockPos upper) {
        BlockState state = helper.getLevel().getBlockState(upper);
        helper.assertTrue(state.is(Blocks.POLISHED_ANDESITE_SLAB) && state.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.BOTTOM
                && helper.getLevel().isEmptyBlock(upper.above()), "The upper row needs a clear polished andesite half-step at " + upper);
    }

    public static void smoothLocalStreet(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(48, 32, 48);
        Structure.GenerationContext context = context(level, ChunkPos.containing(origin), level.getSeed());
        PoolElementStructurePiece street = piece(level, "roads/garden_walk", origin);
        SectStreetElement element = (SectStreetElement) street.getElement();
        int x = origin.getX() + 4;
        int deck = origin.getY() + LargeSectStructure.DECK_HEIGHT;
        BlockPos entrance = new BlockPos(x, deck, origin.getZ());
        BlockPos exit = entrance.south(12);
        List<SectStreetLayout.End> ends = List.of(new SectStreetLayout.End(entrance, Direction.NORTH, true),
                new SectStreetLayout.End(exit, Direction.SOUTH, true));
        for (int fluctuation : new int[]{-5, 5}) {
            SectTerrain.Ground terrain = (columnX, z) -> Math.abs(z - entrance.getZ() - 6) <= 1 ? deck + fluctuation : deck;
            PoolElementStructurePiece graded = SectStreetLayout.grade(context, List.of(street), street, element, terrain, ends, 0)
                    .orElseThrow();
            SectStreetElement surface = (SectStreetElement) graded.getElement();
            for (int row = 0; row <= 12; row++) {
                BlockPos pavement = entrance.south(row);
                helper.assertTrue(surface.deckAt(graded.getPosition(), pavement).filter(pavement::equals).isPresent(),
                        "A short dry dip or hump between equal-height entrances should have a level deck at " + pavement);
            }
            if (fluctuation > 0) {
                for (int row = 5; row <= 7; row++)
                    for (int height = 1; height <= fluctuation; height++)
                        level.setBlockAndUpdate(entrance.south(row).above(height), Blocks.STONE.defaultBlockState());
            }
            placeTestPieces(level, List.of(graded), entrance);
            for (int row = 5; row <= 7; row++) {
                BlockPos pavement = entrance.south(row);
                helper.assertTrue(level.getBlockState(pavement).isFaceSturdy(level, pavement, Direction.UP),
                        "A leveled street must support walking at " + pavement);
                for (int height = 1; height <= 5; height++) {
                    helper.assertTrue(level.isEmptyBlock(pavement.above(height)),
                            "The graded street must clear the five-block hump at " + pavement.above(height));
                }
            }
        }

        SectTerrain.Ground deepDip = (columnX, z) -> Math.abs(z - entrance.getZ() - 6) <= 1 ? deck - 7 : deck;
        PoolElementStructurePiece graded = SectStreetLayout.grade(context, List.of(street), street, element, deepDip, ends, 0)
                .orElseThrow();
        SectStreetElement surface = (SectStreetElement) graded.getElement();
        helper.assertTrue(surface.deckAt(graded.getPosition(), entrance.south(6)).orElseThrow().getY() < deck
                        && surface.deckAt(graded.getPosition(), entrance).filter(entrance::equals).isPresent()
                        && surface.deckAt(graded.getPosition(), exit).filter(exit::equals).isPresent(),
                "A deeper dip must stay within the fill budget and still match both entrances");
        PoolElementStructurePiece longer = piece(level, "roads/campus_street_end", origin);
        SectStreetElement longerElement = (SectStreetElement) longer.getElement();
        SectTerrain.Ground uneven = (columnX, z) -> Math.abs(z - entrance.getZ() - 9) <= 1 ? deck - 3 : deck;
        List<SectStreetLayout.End> longerEnds = List.of(ends.getFirst(), new SectStreetLayout.End(entrance.south(18), Direction.SOUTH, true));
        PoolElementStructurePiece moderated = SectStreetLayout.grade(context, List.of(longer), longer, longerElement, uneven, longerEnds, 0)
                .orElseThrow();
        SectStreetElement moderatedSurface = (SectStreetElement) moderated.getElement();
        helper.assertTrue(moderatedSurface.deckAt(moderated.getPosition(), entrance.south(9)).orElseThrow().getY() == deck,
                "A three-block dip sits within the five-block leveling threshold");
        helper.succeed();
    }

    public static void smoothDistrictRoad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos start = helper.absolutePos(BlockPos.ZERO).above(32);
        int deck = start.getY();
        int length = 25;
        SectTerrain.Ground uneven = (x, z) -> deck + (Math.floorMod(x - start.getX(), 8) < 4 ? 1 : -2);
        for (int rise : new int[]{-4, 0, 4}) {
            List<BlockPos> road = SectTerrain.gradeRoad(start, deck + rise, length, Direction.EAST, uneven,
                    level.getMinY(), level.getMaxY(), 8);
            helper.assertTrue(road.size() == length && road.getFirst().equals(start)
                            && road.getLast().equals(start.east(length - 1).above(rise)),
                    "The route must join both platforms across short dips and humps");
            int previous = deck;
            int lastStep = 0;
            for (int row = 0; row < length; row++) {
                int height = road.get(row).getY();
                int step = height - previous;
                double ideal = deck + rise * (double) row / (length - 1);
                helper.assertTrue(step * Integer.signum(rise) == Math.abs(step) && Math.abs(step) <= 1
                                && (step == 0 || lastStep == 0) && Math.abs(height - ideal) <= 1,
                        "Short terrain fluctuations must not interrupt an even grade at " + road.get(row));
                previous = height;
                lastStep = step;
            }
        }

        SectTerrain.Ground floodedEdge = new SectTerrain.Ground() {
            private boolean flooded(int x, int z) {
                int row = x - start.getX();
                return row >= 10 && row <= 14 && z == start.getZ() + SectStairway.HALF_WIDTH;
            }

            @Override
            public int at(int x, int z) {
                return this.flooded(x, z) ? deck + 1 : uneven.at(x, z);
            }

            @Override
            public int solidAt(int x, int z) {
                return this.flooded(x, z) ? deck - 3 : uneven.at(x, z);
            }
        };
        List<BlockPos> bridge = SectTerrain.gradeRoad(start, deck, length, Direction.EAST, floodedEdge,
                level.getMinY(), level.getMaxY(), 8);
        helper.assertTrue(bridge.size() == length, "The flooded edge should allow a raised crossing");
        int travel = 0;
        for (int row = 1; row < bridge.size(); row++) {
            int height = bridge.get(row).getY();
            travel += Math.abs(height - bridge.get(row - 1).getY());
            if (row >= 10 && row <= 14) {
                helper.assertTrue(height == deck + 4, "A flooded edge needs two clear blocks beneath the deck");
            }
        }
        helper.assertTrue(travel == 8, "The crossing should only climb over the water once and descend once");

        SectTerrain.Ground ridge = (x, z) -> {
            int row = x - start.getX();
            return deck + (row >= 20 && row <= 40 ? 9 : 0);
        };
        SectStairway.Route highRoad = SectStairway.connect(List.of(start, start.east(60)), ridge, _ -> true).orElseThrow();
        helper.assertTrue(highRoad.line().getLast().equals(start.east(60))
                && highRoad.line().stream().anyMatch(tile -> tile.getY() >= deck + 4)
                && highRoad.surface().stream().allMatch(tread -> {
            BlockPos tile = tread.position();
            return ridge.at(tile.getX(), tile.getZ()) - tile.getY() <= 5;
        }), "A wide road should climb over a ridge and return to the original level within its cut limit");
        SectTerrain.Ground rockRib = (x, z) -> x - start.getX() >= 25 && x - start.getX() <= 40
                && Math.abs(z - start.getZ()) <= 3 ? deck + 20 : deck;
        SectStairway.Route bypass = SectStairway.bypass(start, start.east(80), Direction.EAST, rockRib, _ -> true, _ -> true).orElseThrow();
        helper.assertTrue(bypass.surface().stream().allMatch(tread -> {
            BlockPos tile = tread.position();
            return tile.getY() == deck && rockRib.at(tile.getX(), tile.getZ()) == deck;
        }), "The seven-block road must bypass the entire rock rib at the original grade");
        helper.succeed();
    }

    public static void mountainRoadFillLimit(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos start = helper.absolutePos(BlockPos.ZERO).offset(240, 64, 240);
        ArrayList<SectStairway.Tread> treads = new ArrayList<>();
        for (int gap = 1; gap <= 6; gap++) {
            BlockPos deck = start.east(gap);
            level.setBlockAndUpdate(deck.below(gap), Blocks.STONE.defaultBlockState());
            treads.add(new SectStairway.Tread(deck, null, -1));
        }
        BlockPos summit = start.south(4);
        level.setBlockAndUpdate(summit.below(4), Blocks.STONE.defaultBlockState());
        treads.add(new SectStairway.Tread(summit, null, -1));
        BlockPos lower = start.south(7), upper = lower.above(6);
        level.setBlockAndUpdate(lower.below(), Blocks.STONE.defaultBlockState());
        treads.add(new SectStairway.Tread(lower, null, -1));
        treads.add(new SectStairway.Tread(upper, null, -1, false, 0, true, false, false));
        SectStairway road = SectStairway.mountainRoadPiece(treads, Set.of(), summit::equals);
        SectStairway reloaded = new SectStairway(road.createTag(StructurePieceSerializationContext.fromLevel(level)));
        placeTestPieces(level, List.of(reloaded), start);
        for (int gap = 1; gap <= 6; gap++) {
            BlockPos deck = start.east(gap);
            helper.assertTrue(level.getBlockState(deck).is(gap <= 3 ? Blocks.POLISHED_ANDESITE : Blocks.SPRUCE_PLANKS),
                    "Mountain tread at a " + gap + "-block drop has the wrong material");
            if (gap > 3)
                for (int depth = 1; depth < gap; depth++)
                    helper.assertTrue(level.isEmptyBlock(deck.below(depth)), "A bridge must preserve open space below its deck");
        }
        helper.assertTrue(level.getBlockState(summit).is(Blocks.POLISHED_ANDESITE),
                "A summit tread should keep its stone surface after a foundation cavity and a save/load");
        helper.assertTrue(level.getBlockState(lower).is(Blocks.POLISHED_ANDESITE)
                        && level.getBlockState(upper).is(Blocks.SPRUCE_PLANKS)
                        && level.isEmptyBlock(lower.above()) && level.isEmptyBlock(lower.above(2)),
                "A high bridge should preserve the stone path and headroom below");

        BlockPos shore = start.offset(2, 8, 12);
        BlockPos end = shore.east(24).above(3);
        SectTerrain.Ground gorge = (x, z) -> x <= shore.getX() ? shore.getY()
                : x >= end.getX() ? end.getY() : shore.getY() - 14;
        SectStairway.Route crossing = SectStairway.fitMountainSectGapBridge(shore, end, gorge, pos -> true, 72).orElseThrow();
        CountyRoadMaterials material = new CountyRoadMaterials(Sect.id("weathered_stone"), Sect.id("acacia"), List.of());
        SectTerrain.Ground shallow = (x, z) -> x <= shore.getX() ? shore.getY()
                : x >= end.getX() ? end.getY() : shore.getY() - 3;
        helper.assertTrue(SectStairway.fitMountainSectGapBridge(shore, end, shallow, pos -> true, 72).isEmpty(),
                "A shallow hollow should be handled by the ground route");
        BlockPos gapTread = shore.south(8);
        for (int depth = 1; depth <= 4; depth++)
            level.setBlockAndUpdate(gapTread.below(depth), Blocks.AIR.defaultBlockState());
        for (int height = 1; height <= 5; height++)
            level.setBlockAndUpdate(gapTread.above(height), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(gapTread.above(6), Blocks.AIR.defaultBlockState());
        SectStairway mountainLane = SectStairway.mountainRoadPiece(
                List.of(new SectStairway.Tread(gapTread, null, -1, false, 0, false, false, false,
                        false, false, null, 2)), Set.of(), pos -> false, material);
        placeTestPieces(level, List.of(mountainLane), gapTread);
        helper.assertTrue(level.getBlockState(gapTread).getOptionalValue(BlockStateProperties.SLAB_TYPE).orElseThrow() == SlabType.BOTTOM
                        && level.getBlockState(gapTread.below(3)).is(Blocks.ANDESITE)
                        && level.isEmptyBlock(gapTread.below(4)) && level.isEmptyBlock(gapTread.above(5)),
                "A carved cavity must keep its half-brick tread and a shallow solid roadbed");
        BlockPos shoulder = gapTread.south(2);
        level.setBlockAndUpdate(shoulder, Blocks.GRASS_BLOCK.defaultBlockState());
        SectRoadLamp lamp = SectRoadLamp.onShoulder(shoulder);
        placeTestPieces(level, List.of(new SectRoadLamp(lamp.createTag(StructurePieceSerializationContext.fromLevel(level)))), shoulder);
        helper.assertTrue(level.getBlockState(shoulder.above(2)) == SectRoadLamp.stoneLamp()
                        && level.getBlockState(shoulder.above(2)).getLightEmission(level, shoulder.above(2)) == 14
                        && level.getBlockState(gapTread).getOptionalValue(BlockStateProperties.SLAB_TYPE).orElseThrow() == SlabType.BOTTOM,
                "A shoulder lamp should sit off the half-block lane and survive serialization");
        SectStairway bridge = SectStairway.mountainRoadPiece(crossing.surface(), Set.of(), pos -> false, material);
        placeTestPieces(level, List.of(new SectStairway(bridge.createTag(StructurePieceSerializationContext.fromLevel(level)))), shore);
        int halfSteps = 0;
        for (SectStairway.Tread tread : crossing.surface()) {
            BlockPos pos = tread.position();
            if (!tread.bridge()) continue;
            helper.assertTrue(level.getBlockState(pos).is(Blocks.ACACIA_SLAB), "Bridge decks must use the material set's slab");
            if (tread.rail()) {
                helper.assertTrue(level.getBlockState(pos.above()).is(Blocks.ACACIA_FENCE), "A bridge edge lost its material set railing");
            } else if (tread.rise() != null && level.getBlockState(pos).getValue(BlockStateProperties.SLAB_TYPE) == SlabType.BOTTOM)
                halfSteps++;
            if (Math.abs(pos.getZ() - shore.getZ()) == 2 && pos.getX() > shore.getX() + 2 && pos.getX() < end.getX() - 2)
                helper.assertTrue(tread.rail(), "Both margins of the straight bridge must be closed between its mouths");
        }
        helper.assertTrue(halfSteps > 0, "The test bridge must exercise inclined half-block paving");
        helper.succeed();
    }

    public static void openSideExits(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(208, 32, 208);
        int height = LargeSectStructure.DECK_HEIGHT;
        int deck = origin.getY() + height;
        PoolElementStructurePiece plaza = piece(level, "sect/small_plaza", origin, Rotation.CLOCKWISE_90, 0);
        PoolElementStructurePiece walk = piece(level, "roads/garden_walk", origin.offset(-19, 0, -13), Rotation.NONE, 3);
        PoolElementStructurePiece lot = piece(level, "sect/wing", origin.offset(-26, 0, -36));
        // The walk fits on the level ground, but the lot crosses a steep ridge.
        SectTerrain.Ground ground = (x, z) -> deck + (z <= origin.getZ() - 25 ? 20 : 0);
        List<StructurePiece> layout = SectStreetLayout.fit(context(level, ChunkPos.containing(origin), level.getSeed()),
                List.of(plaza, walk, lot), false, ground).orElseThrow().build().pieces();
        helper.assertTrue(!templates(layout).contains("library"), "The lot on the ridge should be omitted");
        helper.assertTrue(layout.stream().noneMatch(SectWallPiece.class::isInstance), "New plazas must not generate enclosure pieces");
        placeTestPieces(level, layout, origin);

        BlockPos unusedPlazaExit = origin.offset(-15, height, 30);
        BlockPos unusedWalkExit = origin.offset(-15, height, -13);
        for (int across = -3; across <= 3; across++) {
            BlockPos exit = unusedPlazaExit.east(across);
            helper.assertTrue(level.isEmptyBlock(exit.above()) && level.isEmptyBlock(exit.above(2)) && level.isEmptyBlock(exit.above(3)),
                    "Unused plaza exits must remain open at " + exit);
            BlockPos open = unusedWalkExit.east(across);
            helper.assertTrue(level.isEmptyBlock(open.above()) && level.isEmptyBlock(open.above(2)),
                    "The open street end must remain clear when its courtyard is omitted at " + open);
        }
        BlockPos connected = origin.offset(-15, height, 0);
        helper.assertTrue(level.isEmptyBlock(connected.above()) && level.isEmptyBlock(connected.north().above()),
                "The connection between the plaza and its walk must remain open");
        BlockPos post = origin.offset(-19, height + 1, -11);
        helper.assertTrue(level.getBlockState(post).is(Blocks.CHISELED_STONE_BRICKS), "The street must keep its lamp post");

        BlockPos mediumOrigin = origin.east(80);
        PoolElementStructurePiece medium = piece(level, "sect/medium_plaza", mediumOrigin);
        PoolElementStructurePiece court = piece(level, "sect/outer_court", mediumOrigin.offset(42, 0, 75), Rotation.CLOCKWISE_180, 0);
        List<StructurePiece> joined = SectStreetLayout.fit(context(level, ChunkPos.containing(mediumOrigin), level.getSeed()),
                List.of(medium, court), true, (x, z) -> deck).orElseThrow().build().pieces();
        helper.assertTrue(joined.contains(court), "The outer courtyard should connect to the plaza directly");
        placeTestPieces(level, joined, mediumOrigin);
        for (int x = 2; x <= 40; x++) {
            BlockPos wall = mediumOrigin.offset(x, height, 42);
            BlockPos shared = wall.south();
            helper.assertTrue(level.isEmptyBlock(shared.above()) && level.isEmptyBlock(shared.above(2))
                            && level.isEmptyBlock(shared.above(3)),
                    "The inner row, including windows and doorway stubs, should be removed at " + shared);
            helper.assertTrue(level.isEmptyBlock(wall.above()) && level.isEmptyBlock(wall.above(2)) && level.isEmptyBlock(wall.above(3)),
                    "The plaza and courtyard edges must be open at " + wall);
        }
        helper.succeed();
    }

    private static void checkFence(GameTestHelper helper, BlockPos position, Set<Direction> connections) {
        BlockState state = helper.getLevel().getBlockState(position);
        helper.assertTrue(state.is(Blocks.DARK_OAK_FENCE), "Missing railing at " + position);
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            helper.assertTrue(state.getValue(CrossCollisionBlock.PROPERTY_BY_DIRECTION.get(direction)) == connections.contains(direction),
                    "Wrong railing connection at " + position + " toward " + direction);
        }
    }

    public static void districtShortcuts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(96, 24, 96);
        Structure.GenerationContext context = context(level, ChunkPos.containing(origin), level.getSeed());
        PoolElementStructurePiece courtyard = piece(level, "sect/forge", origin);
        PoolElementStructurePiece road = piece(level, "roads/road", origin.offset(14, 0, 22), Rotation.CLOCKWISE_90, 0);
        List<StructurePiece> frontage = List.of(courtyard, road);
        SectTerrain.Ground flat = (x, z) -> origin.getY() + 2;
        List<StructurePiece> alley = SectShortcuts.fit(context, frontage, List.of(), flat);
        helper.assertTrue(alley.size() == 2 && alley.getFirst() instanceof SectStairway, "A dry gap should connect the court gate to the road curb");
        BlockPos obstruction = origin.offset(6, 2, 19);
        helper.assertTrue(SectShortcuts.fit(context, frontage, List.of(BoundingBox.fromCorners(obstruction, obstruction.above(5))), flat).isEmpty(),
                "The alley must stop at occupied columns");
        BlockPos edge = obstruction.east(2);
        List<StructurePiece> shifted = SectShortcuts.fit(context, frontage, List.of(BoundingBox.fromCorners(edge, edge.above(5))), flat);
        helper.assertTrue(!shifted.isEmpty() && shifted.getFirst() instanceof SectStairway shiftedAlley
                        && shiftedAlley.covers(obstruction.west()) && !shiftedAlley.covers(edge),
                "A wide gate should allow the alley to shift within its opening");
        SectTerrain.Ground wet = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                return flat.at(x, z);
            }

            @Override
            public int solidAt(int x, int z) {
                return this.at(x, z) - (z == obstruction.getZ() ? 2 : 0);
            }
        };
        helper.assertTrue(SectShortcuts.fit(context, frontage, List.of(), wet).isEmpty(), "A short alley must leave water alone");
        List<StructurePiece> placed = new ArrayList<>(frontage);
        placed.addAll(alley);
        placeTestPieces(level, placed, origin);
        for (int z = 15; z <= 23; z++)
            for (int x = 6; x <= 7; x++) {
                BlockPos deck = origin.offset(x, 2, z);
                helper.assertTrue(level.getBlockState(deck).is(Blocks.POLISHED_ANDESITE) && level.isEmptyBlock(deck.above()),
                        "Both lanes must be continuous through the road curb: " + deck);
            }
        helper.assertTrue(level.getBlockState(origin.offset(8, 3, 22)).is(Blocks.STONE_BRICK_WALL),
                "The adjacent curb must remain in place");

        PoolElementStructurePiece terrace = piece(level, "roads/road", origin.offset(14, 8, 44), Rotation.CLOCKWISE_90, 0);
        int low = origin.getY() + 2;
        SectTerrain.Ground hillside = (x, z) -> {
            int across = x - origin.getX();
            int along = z - origin.getZ();
            return low + Math.clamp((along - 15) * 8L / 29, 0, 8)
                    + (along >= 25 && along <= 27 && across >= 1 && across <= 12 ? 16 : 0);
        };
        List<StructurePiece> hill = SectShortcuts.fit(context, List.of(courtyard, terrace), List.of(), hillside);
        helper.assertTrue(hill.getFirst() instanceof SectStairway, "The court should connect to the upper road around the ridge");
        SectStairway stairs = (SectStairway) hill.getFirst();
        checkReferences(helper, context.chunkPos(), stairs.getBoundingBox());
        helper.assertTrue(stairs.covers(origin.offset(6, 2, 16)) && stairs.covers(origin.offset(6, 10, 43)),
                "The stair must meet both finished decks");
        BoundingBox bounds = stairs.getBoundingBox();
        for (int z = 16; z <= 43; z++)
            for (int x = bounds.minX(); x <= bounds.maxX(); x++)
                for (int y = low; y <= low + 8; y++)
                    if (stairs.covers(new BlockPos(x, y, origin.getZ() + z)))
                        helper.assertTrue(hillside.at(x, origin.getZ() + z) - y <= 3, "The shortcut must skirt the rock rib");
        helper.succeed();
    }

    public static void mountainSwitchback(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos start = helper.absolutePos(BlockPos.ZERO).offset(100, 24, 96);
        BlockPos end = start.east(80).above(12);
        SectTerrain.Ground terrain = (x, z) -> {
            int along = x - start.getX();
            int across = z - start.getZ();
            // The slope wraps around a rock rib in front of the upper terrace.
            int height = start.getY() + Math.clamp((along - 10) / 5, 0, 12);
            if (along == 44 && (across == 11 || across == 12)
                    || across == 13 && (along == 42 || along == 43)) {
                return start.getY() - 5;
            }
            return across < 5 && along >= 44 && along <= 46 ? height + 18 : height;
        };
        helper.assertTrue(SectTerrain.gradeRoad(start, end.getY(), 81, Direction.EAST, terrain,
                level.getMinY() + 3, level.getMaxY() - 8, 8).isEmpty(), "The direct route crosses the rock rib");
        SectStairway.Route route = SectStairway.plan(start, end, Direction.EAST, terrain, pos -> true)
                .orElseThrow(() -> new IllegalStateException("The switchback should skirt the rock rib"));
        helper.assertTrue(route.line().getFirst().equals(start) && route.line().getLast().equals(end), "Terrace heights must match");
        helper.assertTrue(route.line().size() > 81 && route.surface().stream().anyMatch(tread -> tread.rise() != null),
                "The slope should have stair treads and a return leg");
        for (int i = 1; i < route.line().size(); i++) {
            BlockPos last = route.line().get(i - 1);
            BlockPos next = route.line().get(i);
            helper.assertTrue(next.getY() >= last.getY() && next.getY() - last.getY() <= 1,
                    "The switchback must gain height without a drop");
        }
        BlockPos turn = route.line().stream().filter(pos -> pos.getX() == start.getX() + 40
                && pos.getZ() == start.getZ() + 9).findFirst().orElseThrow();
        SectStairway piece = new SectStairway(route.surface());
        StructurePieceSerializationContext serialization = StructurePieceSerializationContext.fromLevel(level);
        SectStairway loaded = new SectStairway(piece.createTag(serialization));
        BlockPos corner = turn.south(SectStairway.HALF_WIDTH).east(SectStairway.HALF_WIDTH);
        BlockPos step = route.surface().stream().filter(tread -> !tread.rail() && tread.rise() != null)
                .findFirst().orElseThrow().position();
        BlockPos inner = route.surface().stream().filter(SectStairway.Tread::cornerLamp).map(SectStairway.Tread::position)
                .min(Comparator.comparingDouble(pos -> pos.distSqr(turn))).orElseThrow();
        level.setBlock(turn.above(5), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(turn.above(6), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        for (ChunkPos chunk : Set.copyOf(List.of(ChunkPos.containing(turn), ChunkPos.containing(corner), ChunkPos.containing(step), ChunkPos.containing(inner)))) {
            level.getChunk(chunk.x(), chunk.z());
            BoundingBox clip = new BoundingBox(chunk.getMinBlockX(), level.getMinY(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), level.getMaxY(), chunk.getMaxBlockZ());
            loaded.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(),
                    RandomSource.create(1), clip, chunk, start);
        }
        helper.assertTrue(level.getBlockState(turn).is(Blocks.POLISHED_ANDESITE)
                        && level.isEmptyBlock(turn.above())
                        && level.isEmptyBlock(turn.above(5))
                        && level.getBlockState(turn.above(6)).is(Blocks.STONE)
                        && level.getBlockState(turn.below(3)).is(Blocks.STONE_BRICKS),
                "The saved switchback should place a level, supported turning landing");
        checkFence(helper, corner.above(), Set.of(Direction.NORTH, Direction.WEST));
        helper.assertTrue(inner.distSqr(turn) <= 20 && level.getBlockState(inner.above()).is(Blocks.CHISELED_STONE_BRICKS)
                        && level.getBlockState(inner.above(2)) == SectRoadLamp.stoneLamp(),
                "The saved switchback must place a lit stone lamp on the inner corner's stone post");
        checkHalfStep(helper, step);
        SectTerrain.Ground hillside = (x, z) -> {
            int along = x - start.getX();
            int across = z - start.getZ();
            int height = start.getY() + Math.clamp((along - 8) / 6, 0, 12);
            int ripple = along > 5 && along < 75 ? Math.floorMod(along, 5) % 2 * 2 - 1 : 0;
            int ridge = along >= 24 && along <= 48 && across < 8 ? 16 : 0;
            return height + ripple + ridge;
        };
        SectStairway.Route narrow = SectStairway.switchbacks(start, end, Direction.EAST, hillside, _ -> true, _ -> true)
                .orElseThrow(() -> new IllegalStateException("The compact staircase must turn early and skirt the rock rib"));
        helper.assertTrue(narrow.line().getFirst().equals(start) && narrow.line().getLast().equals(end)
                && narrow.line().size() > 81, "The narrow stair must fold between both terrace entrances");
        for (int i = 1; i < narrow.line().size(); i++) {
            int change = narrow.line().get(i).getY() - narrow.line().get(i - 1).getY();
            helper.assertTrue(change == 0 || change == 1, "Uneven ground must not reverse the staircase grade");
        }
        Set<BlockPos> columns = new HashSet<>();
        narrow.surface().forEach(tread -> columns.add(tread.position().atY(0)));
        for (SectStairway.Tread tile : narrow.surface()) {
            BlockPos pos = tile.position();
            helper.assertTrue(hillside.at(pos.getX(), pos.getZ()) - pos.getY() <= 3, "The staircase must skirt the ridge across its full width");
            if (tile.rail()) {
                helper.assertTrue(Direction.Plane.HORIZONTAL.stream().map(side -> pos.relative(side).atY(0))
                                .anyMatch(edge -> !columns.contains(edge) && pos.getY() - hillside.at(edge.getX(), edge.getZ()) >= 3),
                        "The compact staircase needs a three-block drop beside each planned fence: " + pos);
            }
        }
        SectTerrain.Ground blocked = (x, z) -> hillside.at(x, Math.min(z, start.getZ()));
        helper.assertTrue(SectStairway.switchbacks(start, end, Direction.EAST, blocked, _ -> true, _ -> true).isEmpty(),
                "A ridge with no reachable flank must block construction");
        SectStairway.Tread tread = narrow.surface().stream().filter(t -> t.rise() != null).findFirst().orElseThrow();
        BlockPos stair = tread.position();
        Direction across = tread.rise().getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
        BlockPos adjacent = stair.relative(across);
        helper.assertTrue(narrow.surface().stream().anyMatch(t -> t.position().equals(adjacent) && t.rise() == tread.rise())
                        && narrow.surface().stream().noneMatch(t -> t.position().equals(adjacent.relative(across)) && t.rise() != null),
                "The steep stair must use two parallel treads");
        SectStairway narrowPiece = new SectStairway(new SectStairway(narrow.surface(), false).createTag(serialization));
        for (int dy = 1; dy <= 4; dy++)
            level.setBlock(stair.above(dy), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        for (ChunkPos chunk : Set.copyOf(List.of(ChunkPos.containing(stair), ChunkPos.containing(adjacent)))) {
            level.getChunk(chunk.x(), chunk.z());
            narrowPiece.postProcess(level, level.structureManager(), level.getChunkSource().getGenerator(), RandomSource.create(1),
                    new BoundingBox(chunk.getMinBlockX(), level.getMinY(), chunk.getMinBlockZ(), chunk.getMaxBlockX(), level.getMaxY(), chunk.getMaxBlockZ()),
                    chunk, start);
        }
        helper.assertTrue(level.getBlockState(stair).is(Blocks.STONE_BRICK_STAIRS) && level.getBlockState(adjacent).is(Blocks.STONE_BRICK_STAIRS)
                        && level.isEmptyBlock(stair.above()) && level.isEmptyBlock(stair.above(2)) && level.isEmptyBlock(stair.above(3))
                        && level.getBlockState(stair.above(4)).is(Blocks.STONE) && level.isEmptyBlock(adjacent.above()),
                "Both stairs must retain walkable clearance while leaving overhead rock intact after serialization");
        for (int rise : new int[]{-16, -15, -3, -2, 2, 3, 15, 16}) {
            BlockPos finish = start.east(80).above(rise);
            SectTerrain.Ground grade = (x, z) -> start.getY() + rise * Math.clamp(x - start.getX(), 0, 80) / 80;
            Optional<SectStairway.Route> ramp = SectStairway.switchbacks(start, finish, Direction.EAST, grade, _ -> true, _ -> true);
            boolean fits = ramp.isPresent();
            boolean expected = Math.abs(rise) == 3 || Math.abs(rise) == 15;
            helper.assertTrue(fits == expected, "The narrow switchback must accept a rise or descent from 3 to 15 blocks, got " + rise);
            if (fits) {
                List<BlockPos> line = ramp.get().line();
                for (int i = 1; i < line.size(); i++) {
                    int change = line.get(i).getY() - line.get(i - 1).getY();
                    helper.assertTrue(change == 0 || change == Integer.signum(rise), "The staircase grade must follow the endpoint elevations");
                }
            }
        }
        helper.succeed();
    }
}
