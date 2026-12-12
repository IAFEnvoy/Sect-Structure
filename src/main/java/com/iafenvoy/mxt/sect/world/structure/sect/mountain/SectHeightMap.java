package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;

import java.util.Arrays;
import java.util.List;

/** A chunk-local raster of accepted, saved construction surfaces. No lookups into neighboring terrain. */
public final class SectHeightMap {
    static final int HALO = 14;
    private static final int WIDTH = 16 + HALO * 2;
    private final int minX, minZ;
    private final int[] surface = new int[WIDTH * WIDTH];
    private final int[] rank = new int[WIDTH * WIDTH];
    private final int[] ceiling = new int[256];
    private final int[] cover = new int[256];
    private boolean active;

    public SectHeightMap(ChunkPos pos) {
        minX = pos.getMinBlockX();
        minZ = pos.getMinBlockZ();
        Arrays.fill(ceiling, Integer.MAX_VALUE);
        Arrays.fill(cover, Integer.MIN_VALUE);
    }

    public static SectHeightMap collect(ChunkAccess chunk, StructureManager structures) {
        var pos = chunk.getPos();
        SectHeightMap field = null;
        for (var entry : chunk.getAllReferences().entrySet()) {
            if (!(entry.getKey() instanceof LargeSectStructure)) continue;
            if (field == null) field = new SectHeightMap(pos);
            var local = field;
            structures.fillStartsForStructure(entry.getKey(), entry.getValue(), start -> {
                for (var piece : start.getPieces()) if (piece instanceof MountainWorksPiece works
                        && piece.getBoundingBox().intersects(local.minX, local.minZ, local.minX + 15, local.minZ + 15))
                    works.contribute(pos, local);
            });
        }
        return field != null && field.active ? field : null;
    }

    public void include(List<MountainWorks.Run> runs) {
        for (var run : runs) {
            int x = run.x() - minX, z = run.z() - minZ;
            if (x < -HALO || z < -HALO || x >= 16 + HALO || z >= 16 + HALO) continue;
            int i = x + HALO + (z + HALO) * WIDTH;
            int priority = switch (run.material()) {
                case PLINTH, COURTYARD, COURTYARD_CAP, TERRACE -> 1;
                case PAVING, PATH, INFILL -> 2;
                default -> 0;
            };
            if (priority > 0 && (priority > rank[i] || priority == rank[i] && run.high() < surface[i])) {
                surface[i] = run.high();
                rank[i] = priority;
                active = true;
            }
            if ((x | z) < 0 || x >= 16 || z >= 16) continue;
            int j = x + z * 16;
            if (run.material() == MountainWorks.Material.DECK) {
                ceiling[j] = Math.min(ceiling[j], run.low() - 4);
                active = true;
            }
            if (run.material() == MountainWorks.Material.LINING) {
                cover[j] = Math.max(cover[j], run.high() + 1);
                active = true;
            }
        }
    }

    public boolean locked(int x, int z) {
        return rank[x - minX + HALO + (z - minZ + HALO) * WIDTH] != 0;
    }

    public int height(int x, int z, int natural) {
        int dx = x - minX, dz = z - minZ, column = dx + dz * 16;
        int center = dx + HALO + (dz + HALO) * WIDTH;
        if (rank[center] != 0) return surface[center];
        double sum = 0, weights = 0, strongest = 0;
        for (int b = -HALO; b <= HALO; b++) for (int a = -HALO; a <= HALO; a++) {
            int i = center + a + b * WIDTH;
            if (rank[i] == 0) continue;
            int radius = rank[i] == 1 ? HALO : 9;
            int d2 = a * a + b * b;
            if (d2 >= radius * radius) continue;
            double t = 1 - Math.sqrt(d2) / radius;
            double w = t * t * (3 - 2 * t);
            strongest = Math.max(strongest, w);
            double influence = w / d2;
            weights += influence;
            sum += influence * surface[i];
        }
        int target = weights == 0 ? natural : (int) Math.round(natural + strongest * (sum / weights - natural));
        return Math.min(ceiling[column], Math.max(cover[column], target));
    }
}
