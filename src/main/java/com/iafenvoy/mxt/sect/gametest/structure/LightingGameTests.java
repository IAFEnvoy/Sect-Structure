package com.iafenvoy.mxt.sect.gametest.structure;

import com.iafenvoy.mxt.sect.world.road.SectRoadLamp;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public final class LightingGameTests {
    private LightingGameTests() {
    }

    public static void countyShop(GameTestHelper helper) {
        checkFloor(helper, 4, 8, 3, 3, 11);
    }

    public static void hall(GameTestHelper helper) {
        checkFloor(helper, 7, 25, 5, 6, 16);
    }

    public static void dining(GameTestHelper helper) {
        checkFloor(helper, 2, 10, 3, 2, 10);
    }

    public static void arena(GameTestHelper helper) {
        helper.runAfterDelay(20, () -> {
            ServerLevel level = helper.getLevel();
            for (int x : new int[]{7, 15}) {
                for (int z : new int[]{5, 11}) {
                    BlockPos lamp = helper.absolutePos(new BlockPos(x, 5, z));
                    helper.assertTrue(level.getBlockState(lamp).is(Blocks.LANTERN)
                                    && level.getBlockState(lamp.below()).is(Blocks.CHISELED_STONE_BRICKS)
                                    && level.getBrightness(LightLayer.BLOCK, lamp) == 15,
                            "Missing lit vanilla lantern on arena pedestal at " + lamp);
                }
            }
            helper.succeed();
        });
    }

    public static void swordWorkshop(GameTestHelper helper) {
        for (int y = 4; y <= 5; y++) {
            for (int x = 2; x <= 10; x++) {
                for (int z = 1; z <= 12; z++) {
                    if (x != 2 && x != 10 && z != 1 && z != 12) continue;
                    // The three tall doors occupy a single template cell each.
                    if (z == 12 && x >= 5 && x <= 7 && y == 5) continue;
                    BlockPos wall = helper.absolutePos(new BlockPos(x, y, z));
                    helper.assertTrue(!helper.getLevel().isEmptyBlock(wall), "Missing workshop wall at " + wall);
                }
            }
        }
        checkFloor(helper, 3, 9, 3, 2, 11);
    }

    public static void street(GameTestHelper helper) {
        BlockPos pos = helper.absolutePos(new BlockPos(1, 4, 3));
        BlockState state = helper.getLevel().getBlockState(pos);
        helper.assertTrue(state == SectRoadLamp.stoneLamp() && state.getLightEmission(helper.getLevel(), pos) == 14,
                "Street fixture must be a lit stone lamp");
        checkFloor(helper, 2, 6, 3, 0, 14);
    }

    private static void checkFloor(GameTestHelper helper, int left, int right, int y, int back, int front) {
        // Let the server propagate block light. Skylight must never mask an unlit aisle.
        helper.runAfterDelay(20, () -> {
            ServerLevel level = helper.getLevel();
            int checked = 0;
            for (int x = left; x <= right; x++) {
                for (int z = back; z <= front; z++) {
                    BlockPos pos = helper.absolutePos(new BlockPos(x, y, z));
                    BlockState state = level.getBlockState(pos);
                    if (state.is(Blocks.JIGSAW) || !state.getCollisionShape(level, pos).isEmpty()) continue;
                    int light = level.getBrightness(LightLayer.BLOCK, pos);
                    helper.assertTrue(light >= 5, "Block light " + light + " at " + x + ", " + y + ", " + z);
                    checked++;
                }
            }
            helper.assertTrue(checked > 20, "Expected an open walking area");
            helper.succeed();
        });
    }
}
