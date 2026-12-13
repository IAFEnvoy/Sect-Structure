package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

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
        LinkedHashMap<Long, Integer> paving = new LinkedHashMap<>();
        HashSet<Long> occupied = new HashSet<>();
        HashSet<Long> reserved = new HashSet<>(roads);
        for (MountainEarthworks.Site site : sites) {
            for (MountainWorks.Run run : site.runs()) {
                long col = ChunkPos.pack(run.x(), run.z());
                occupied.add(col);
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
        LinkedHashMap<Long, MountainWorks.Run> joints = new LinkedHashMap<>();
        LinkedHashMap<Long, MountainWorks.Run> faces = new LinkedHashMap<>();
        paving.forEach((column, y) -> {
            if (reserved.contains(column)) return;
            ChunkPos p = ChunkPos.unpack(column);
            for (Direction side : Direction.Plane.HORIZONTAL) {
                int x = p.x() + side.getStepX(), z = p.z() + side.getStepZ();
                long next = ChunkPos.pack(x, z);
                if (reserved.contains(next) || !view.contains(x, z)) continue;
                Integer upper = paving.get(next);
                if (upper != null) {
                    // Write directly under the high shelf, down into the low shelf's floor course.
                    if (upper >= y + 2)
                        keep(joints, next, x, z, y, Math.min(upper - 1, y + MAX_FACE - 1), RETAINING_JOINT);
                } else if (!occupied.contains(next)) {
                    int ground = view.sample(x, z);
                    if (view.fluid(x, z) > ground) continue;
                    Integer beyond = paving.get(ChunkPos.pack(x + side.getStepX(), z + side.getStepZ()));
                    if (beyond != null && beyond >= y + 2 && beyond - y <= MAX_FACE && ground >= y - 1) {
                        // A one-block seam is safe to key into the next shelf, up to one block under its cap.
                        keep(joints, next, x, z, y, beyond - 1, RETAINING_JOINT);
                    } else if (ground <= y - 2) {
                        // Key the projecting coping into the sculpted lip, not the original valley floor.
                        keep(joints, next, x, z, y - 2, y - 1, RETAINING_JOINT);
                    } else if (ground >= y + 2) {
                        keep(faces, next, x, z, y, Math.min(ground, y + MAX_FACE - 1), RETAINING_FACING);
                    }
                }
            }
        });
        ArrayList<MountainWorks.Run> runs = new ArrayList<>();
        long left = budget;
        for (LinkedHashMap<Long, MountainWorks.Run> group : List.of(joints, faces))
            for (Map.Entry<Long, MountainWorks.Run> entry : group.entrySet()) {
                MountainWorks.Run run = entry.getValue();
                if ((group == faces && joints.containsKey(entry.getKey())) || run.volume() > left) continue;
                runs.add(run);
                left -= run.volume();
            }
        return List.copyOf(runs);
    }

    private static void keep(Map<Long, MountainWorks.Run> runs, long col, int x, int z, int low, int high,
                             MountainWorks.Material material) {
        // At a corner prefer the face that reaches the lower paving; do not stack duplicate writes.
        MountainWorks.Run old = runs.get(col);
        if (old == null || low < old.low() || low == old.low() && high > old.high())
            runs.put(col, new MountainWorks.Run(x, z, low, high, material));
    }
}
