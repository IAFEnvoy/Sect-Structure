package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.*;

import static com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainWorks.Material.*;

/**
 * Faces cut slopes and keys neighboring courtyard shelves together, without extending their walkable surface.
 */
public final class MountainRetainingWalls {
    private static final int MAX_FACE = 8;

    private MountainRetainingWalls() {
    }

    public static List<MountainWorks.Run> plan(TerrainView view, List<MountainEarthworks.Site> sites, Set<Long> roads, long budget) {
        if (budget <= 0) return List.of();
        Long2IntMap paving = new Long2IntLinkedOpenHashMap();
        Set<Long> reserved = new HashSet<>(roads);
        for (MountainEarthworks.Site site : sites) {
            for (MountainWorks.Run run : site.runs()) {
                long col = ChunkPos.pack(run.x(), run.z());
                if (run.material() == COURTYARD) paving.put(col, run.high());
                if (run.material() == PATH || run.material() == PAVING) reserved.add(col);
            }
            for (BlockPos pos : site.localApproach())
                for (Direction side : Direction.Plane.HORIZONTAL)
                    reserved.add(ChunkPos.pack(pos.getX() + side.getStepX(), pos.getZ() + side.getStepZ()));
            MountainEarthworks.Building building = site.building();
            if (building != null) {
                BoundingBox box = building.bounds();
                for (int z = box.minZ(); z <= box.maxZ(); z++)
                    for (int x = box.minX(); x <= box.maxX(); x++)
                        reserved.add(ChunkPos.pack(x, z));
            }
        }
        Long2ObjectMap<MountainWorks.Run> joints = new Long2ObjectLinkedOpenHashMap<>();
        paving.forEach((column, y) -> {
            if (reserved.contains(column)) return;
            ChunkPos p = ChunkPos.unpack(column);
            for (Direction side : Direction.Plane.HORIZONTAL) {
                int x = p.x() + side.getStepX(), z = p.z() + side.getStepZ();
                long next = ChunkPos.pack(x, z);
                if (reserved.contains(next) || !view.contains(x, z)) continue;
                int upper = paving.get(next);
                // Write directly under the high shelf, down into the low shelf's floor course.
                if (upper >= y + 2)
                    keep(joints, next, x, z, y, Math.min(upper - 1, y + MAX_FACE - 1), RETAINING_JOINT);
            }
        });
        List<MountainWorks.Run> runs = new ArrayList<>();
        for (Long2ObjectMap.Entry<MountainWorks.Run> entry : joints.long2ObjectEntrySet()) {
            MountainWorks.Run run = entry.getValue();
            runs.add(run);
        }
        return List.copyOf(runs);
    }

    private static void keep(Map<Long, MountainWorks.Run> runs, long col, int x, int z, int low, int high, MountainWorks.Material material) {
        // At a corner prefer the face that reaches the lower paving; do not stack duplicate writes.
        MountainWorks.Run old = runs.get(col);
        if (old == null || low < old.low() || low == old.low() && high > old.high())
            runs.put(col, new MountainWorks.Run(x, z, low, high, material));
    }
}
