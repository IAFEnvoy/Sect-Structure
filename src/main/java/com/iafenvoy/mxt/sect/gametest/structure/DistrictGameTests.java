package com.iafenvoy.mxt.sect.gametest.structure;

import com.iafenvoy.mxt.sect.gametest.cultivation.MountainPhaseGameTests;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;

import java.util.HashMap;

public final class DistrictGameTests {
    private DistrictGameTests() {}

    public static void flatDistricts(GameTestHelper helper) {
        MountainPhaseGameTests.plainsDistricts(helper);
    }

    public static void enormousDistricts(GameTestHelper helper) {
        checkDistricts(helper, new ChunkPos(405, -177), 1.7, 10, true);
    }

    public static void mountainDistricts(GameTestHelper helper) {
        checkDistricts(helper, new ChunkPos(-365, 392), 1.0, 6, false);
    }

    private static void checkDistricts(GameTestHelper helper, ChunkPos chunk, double scale, int count, boolean plains) {
        var level = helper.getLevel();
        int loaded = level.getChunkSource().getLoadedChunksCount();
        var view = MountainPhaseGameTests.districtTerrain(helper, chunk);
        BlockPos root = chunk.getMiddleBlockPosition(0);
        var selection = MountainPeaks.select(view, root, 480, scale, count, 41777L).orElseThrow();
        helper.assertTrue(selection.plains() == plains && selection.peaks().size() >= 3, "Unexpected district mode or count: " + selection.peaks());
        helper.assertTrue(selection.equals(MountainPeaks.select(view, root, 480, scale, count, 41777L).orElseThrow()),
                "District selection is not repeatable");
        if (plains) for (var a : selection.peaks()) for (var b : selection.peaks()) {
            if (!a.equals(b)) helper.assertTrue(a.pos().atY(0).distSqr(b.pos().atY(0)) >= 100 * 100, "Poisson centers overlap");
        }
        var topology = MountainTopology.build(view, root, selection, p -> true).orElseThrow();
        var gate = topology.gate().pos();
        var retry = MountainTopology.build(view, root, selection, p -> p.atY(0).distSqr(gate.atY(0)) >= 1024).orElseThrow();
        helper.assertTrue(!retry.gate().equals(topology.gate()), "Invalid gate was reused");
        if (plains) {
            var layout = MountainFacilities.place(view, topology, selection.facilityBudget());
            var plan = MountainRoutes.route(view, layout);
            helper.assertTrue(plan.completeSpine() && plan.crossings().isEmpty(), "Plains spine is cut or grade-separated");
            var heights = new HashMap<Long, Integer>();
            int shared = 0;
            for (var route : plan.routes()) for (var point : route.path()) {
                var pos = point.pos();
                var previous = heights.putIfAbsent(ChunkPos.pack(pos.getX(), pos.getZ()), pos.getY());
                if (previous == null) continue;
                shared++;
                helper.assertTrue(previous == pos.getY(), "Roads disagree at " + pos);
            }
            helper.assertTrue(shared > 0, "No at-grade connections in the test campus");
        }
        helper.assertTrue(loaded == level.getChunkSource().getLoadedChunksCount(), "District planning loaded chunks");
        helper.succeed();
    }
}
