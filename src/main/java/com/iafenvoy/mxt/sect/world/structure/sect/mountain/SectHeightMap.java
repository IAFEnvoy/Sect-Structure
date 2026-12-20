package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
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
    static final int HALO = 48, NEAR = 14;
    private static final int SHOULDER_STEP = 8, WIDTH = 16 + HALO * 2;
    private static final double SHOULDER_SAMPLE_MASS = 4; // One sample per 8x8, normalized to the 4x4 apron density.
    private static final int COURT = 1, ROAD = 2, ROADSIDE_RADIUS_SQUARED = 2;
    private static final int MAX_ROADSIDE_DROP = 3;
    private static final int SURFACE_BACKING = 5;
    private final int minX, minZ;
    private final int[] surface = new int[WIDTH * WIDTH], cover = new int[256];
    private final byte[] rank = new byte[WIDTH * WIDTH], radius = new byte[WIDTH * WIDTH];
    private final boolean[] layered = new boolean[WIDTH * WIDTH];
    private boolean active;

    public SectHeightMap(ChunkPos pos) {
        this.minX = pos.getMinBlockX();
        this.minZ = pos.getMinBlockZ();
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
                case PAVING, PATH, INFILL, PLAZA -> ROAD;
                default -> 0;
            };
            if (priority > 0 && (priority > this.rank[i] || priority == this.rank[i] && run.high() < this.surface[i])) {
                this.surface[i] = run.high();
                this.rank[i] = (byte) priority;
                this.active = true;
            }
            // Keep every coarse sample's entire kernel inside the saved reference envelope.
            if (priority == COURT && ((run.x() | run.z()) & (SHOULDER_STEP - 1)) == 0) {
                int radius = bounds == null ? HALO : Math.min(HALO, Math.min(
                        Math.min(run.x() - bounds.minX(), bounds.maxX() - run.x()),
                        Math.min(run.z() - bounds.minZ(), bounds.maxZ() - run.z())));
                this.radius[i] = (byte) Math.max(this.radius[i], radius);
            }
            // Elevated treads do not affect the terrain, including the shoulder beneath them.
            if (run.material() == MountainWorks.Material.LINING) this.layered[i] = true;
            if ((x | z) < 0 || x >= 16 || z >= 16) continue;
            int j = x + z * 16;
            if (run.material() == MountainWorks.Material.LINING) {
                this.cover[j] = Math.max(this.cover[j], run.high() + 1);
                this.active = true;
            }
        }
    }

    public boolean locked(int x, int z) {
        return this.rank[x - this.minX + HALO + (z - this.minZ + HALO) * WIDTH] != 0;
    }

    /**
     * Applies construction grades before surface rules, using the existing noise-fill heightmap.
     */
    public void grade(ChunkAccess chunk, CultivationRealmPlan terrain, BlockState ground) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int dz = 0; dz < 16; dz++)
            for (int dx = 0; dx < 16; dx++) {
                int x = this.minX + dx, z = this.minZ + dz;
                int natural = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, dx, dz);
                if (natural < chunk.getMinY() || !chunk.getFluidState(cursor.set(x, natural, z)).isEmpty()) continue;
                double bank = terrain.gradingWeight(x, z);
                if (bank < 0) continue;
                // The density surface can sit far above the modeled floor. Even a one-block
                // adjustment must fade against the actual surface to avoid razor-thin ridges.
                int target = Math.clamp(this.height(x, z, natural, bank), chunk.getMinY(), chunk.getMaxY());
                if (target == natural && !this.locked(x, z)) continue;
                int bottom = Math.max(chunk.getMinY(), Math.min(natural, target) - SURFACE_BACKING);
                for (int y = bottom; y <= target; y++)
                    if (!chunk.getBlockState(cursor.set(x, y, z)).isSolid()) chunk.setBlockState(cursor, ground, 0);
                for (int y = natural; y > target; y--)
                    chunk.setBlockState(cursor.set(x, y, z), air, 0);
            }
    }

    public int height(int x, int z, int natural) {
        return this.height(x, z, natural, 1);
    }

    private int height(int x, int z, int natural, double bank) {
        int dx = x - this.minX, dz = z - this.minZ, column = dx + dz * 16;
        int center = dx + HALO + (dz + HALO) * WIDTH;
        if (this.rank[center] != 0) return this.surface[center];
        // Sample a world-aligned grid, not a ring at constant distance from the closest wall.
        // A group of courts shares a broad shoulder; thin roads never create a ridge.
        double mass = 0, elevation = 0;
        for (int b = -HALO + Math.floorMod(-z, SHOULDER_STEP); b <= HALO; b += SHOULDER_STEP)
            for (int a = -HALO + Math.floorMod(-x, SHOULDER_STEP); a <= HALO; a += SHOULDER_STEP) {
                int i = center + a + b * WIDTH;
                int radius = this.radius[i];
                if (radius == 0 || this.rank[i] != COURT) continue;
                double t = 1 - (a * a + b * b) / (double) (radius * radius);
                if (t <= 0) continue;
                double w = t * t * t * SHOULDER_SAMPLE_MASS;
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
        double grade = weights == 0 ? shoulder : shoulder + strongest * (sum / weights - shoulder);
        // Fade only the grading delta. Where a bank and a pad overlap, normalize their
        // weights so the slope meets both the natural shoreline and the locked pad.
        if (bank < 1) {
            double influence = bank / (bank + (1 - bank) * (1 - strongest));
            grade = natural + influence * (grade - natural);
        }
        int target = (int) Math.round(grade);
        // Fill only the shallow first ring, including the corners of diagonal roads.
        // Do not extend paving or build a ledge over a genuine drop.
        if (roadDistance <= ROADSIDE_RADIUS_SQUARED && !this.layered[center] && Math.min(natural, target) >= roadY - MAX_ROADSIDE_DROP)
            target = Math.max(target, roadY - 1);
        return Math.max(this.cover[column], target);
    }
}
