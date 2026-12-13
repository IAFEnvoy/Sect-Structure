package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * A chunk-local raster of accepted, saved construction surfaces. No lookups into neighboring terrain.
 */
public final class SectHeightMap {
    static final int HALO = 32;
    static final int NEAR = 14;
    private static final int STEP = 4;
    private static final int WIDTH = 16 + HALO * 2;
    private static final int COURT = 1, ROAD = 2;
    private static final int ROADSIDE_RADIUS_SQUARED = 2;
    private static final int MAX_ROADSIDE_DROP = 3;
    private final int minX, minZ;
    private final int[] surface = new int[WIDTH * WIDTH];
    private final byte[] rank = new byte[WIDTH * WIDTH];
    private final byte[] radius = new byte[WIDTH * WIDTH];
    private final boolean[] layered = new boolean[WIDTH * WIDTH];
    private final int[] ceiling = new int[256];
    private final int[] cover = new int[256];
    private boolean active;

    public SectHeightMap(ChunkPos pos) {
        this.minX = pos.getMinBlockX();
        this.minZ = pos.getMinBlockZ();
        Arrays.fill(this.ceiling, Integer.MAX_VALUE);
        Arrays.fill(this.cover, Integer.MIN_VALUE);
    }

    public static SectHeightMap collect(ChunkAccess chunk, StructureManager structures) {
        ChunkPos pos = chunk.getPos();
        SectHeightMap field = null;
        for (Map.Entry<Structure, LongSet> entry : chunk.getAllReferences().entrySet()) {
            if (!(entry.getKey() instanceof LargeSectStructure)) continue;
            if (field == null) field = new SectHeightMap(pos);
            SectHeightMap local = field;
            structures.fillStartsForStructure(entry.getKey(), entry.getValue(), start -> {
                for (StructurePiece piece : start.getPieces())
                    if (piece instanceof MountainWorksPiece works
                            && piece.getBoundingBox().intersects(local.minX, local.minZ, local.minX + 15, local.minZ + 15))
                        works.contribute(pos, local);
            });
        }
        return field != null && field.active ? field : null;
    }

    public void include(List<MountainWorks.Run> runs) {
        this.include(runs, null);
    }

    void include(List<MountainWorks.Run> runs, BoundingBox bounds) {
        for (MountainWorks.Run run : runs) {
            int x = run.x() - this.minX, z = run.z() - this.minZ;
            if (x < -HALO || z < -HALO || x >= 16 + HALO || z >= 16 + HALO) continue;
            int i = x + HALO + (z + HALO) * WIDTH;
            int priority = switch (run.material()) {
                case PLINTH, COURTYARD, COURTYARD_CAP, TERRACE -> COURT;
                case PAVING, PATH, INFILL -> ROAD;
                default -> 0;
            };
            if (priority > 0 && (priority > this.rank[i] || priority == this.rank[i] && run.high() < this.surface[i])) {
                this.surface[i] = run.high();
                this.rank[i] = (byte) priority;
                this.active = true;
            }
            // Keep every coarse sample's entire kernel inside the saved reference envelope.
            if (priority == COURT && ((run.x() | run.z()) & (STEP - 1)) == 0) {
                int radius = bounds == null ? HALO : Math.min(HALO, Math.min(
                        Math.min(run.x() - bounds.minX(), bounds.maxX() - run.x()),
                        Math.min(run.z() - bounds.minZ(), bounds.maxZ() - run.z())));
                this.radius[i] = (byte) Math.max(this.radius[i], radius);
            }
            if (run.material() == MountainWorks.Material.DECK || run.material() == MountainWorks.Material.LINING)
                this.layered[i] = true;
            if ((x | z) < 0 || x >= 16 || z >= 16) continue;
            int j = x + z * 16;
            if (run.material() == MountainWorks.Material.DECK) {
                this.ceiling[j] = Math.min(this.ceiling[j], run.low() - 4);
                this.active = true;
            }
            if (run.material() == MountainWorks.Material.LINING) {
                this.cover[j] = Math.max(this.cover[j], run.high() + 1);
                this.active = true;
            }
        }
    }

    public boolean locked(int x, int z) {
        return this.rank[x - this.minX + HALO + (z - this.minZ + HALO) * WIDTH] != 0;
    }

    public int height(int x, int z, int natural) {
        int dx = x - this.minX, dz = z - this.minZ, column = dx + dz * 16;
        int center = dx + HALO + (dz + HALO) * WIDTH;
        if (this.rank[center] != 0) return this.surface[center];
        // Sample a world-aligned grid, not a ring at constant distance from the closest wall.
        // A group of courts shares a broad shoulder; thin roads never create a ridge.
        double mass = 0, elevation = 0;
        for (int b = -HALO + Math.floorMod(-z, STEP); b <= HALO; b += STEP)
            for (int a = -HALO + Math.floorMod(-x, STEP); a <= HALO; a += STEP) {
                int i = center + a + b * WIDTH;
                int radius = this.radius[i];
                if (radius == 0 || this.rank[i] != COURT) continue;
                double t = 1 - (a * a + b * b) / (double) (radius * radius);
                if (t <= 0) continue;
                double w = t * t * t;
                elevation += this.surface[i] * w;
                mass += w;
            }
        // Natural ground keeps a vote in sparse areas, including gaps between campuses.
        double shoulder = (8 * natural + elevation) / (8 + mass);
        double sum = 0, weights = 0, strongest = 0;
        int roadDistance = ROADSIDE_RADIUS_SQUARED + 1, roadY = Integer.MAX_VALUE;
        for (int b = -NEAR; b <= NEAR; b++)
            for (int a = -NEAR; a <= NEAR; a++) {
                int i = center + a + b * WIDTH;
                if (this.rank[i] == 0) continue;
                int radius = this.rank[i] == COURT ? NEAR : 9;
                int d2 = a * a + b * b;
                if (d2 >= radius * radius) continue;
                if (d2 <= ROADSIDE_RADIUS_SQUARED && d2 <= roadDistance && this.rank[i] == ROAD && !this.layered[i]) {
                    roadY = d2 < roadDistance ? this.surface[i] : Math.min(roadY, this.surface[i]);
                    roadDistance = d2;
                }
                double t = 1 - Math.sqrt(d2) / radius;
                double w = t * t * (3 - 2 * t);
                strongest = Math.max(strongest, w);
                double influence = w / d2;
                weights += influence;
                sum += influence * this.surface[i];
            }
        int target = (int) Math.round(weights == 0 ? shoulder : shoulder + strongest * (sum / weights - shoulder));
        // Fill only the shallow first ring, including the corners of diagonal roads.
        // Do not extend paving or build a ledge over a genuine drop.
        if (roadDistance <= ROADSIDE_RADIUS_SQUARED && !this.layered[center] && Math.min(natural, target) >= roadY - MAX_ROADSIDE_DROP)
            target = Math.max(target, roadY - 1);
        return Math.min(this.ceiling[column], Math.max(this.cover[column], target));
    }
}
