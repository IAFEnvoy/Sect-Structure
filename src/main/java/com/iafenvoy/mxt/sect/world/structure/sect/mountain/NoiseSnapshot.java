package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.PlanningWorkers;
import net.minecraft.world.level.levelgen.RandomState;

import java.util.concurrent.RecursiveAction;

/**
 * Seeded sampler used to populate a TerrainView. The view, not this source, owns the sampled grid.
 */
public record NoiseSnapshot(CultivationRealmChunkGenerator generator, RandomState random, int minY, int maxY) {
    public NoiseSnapshot(CultivationRealmChunkGenerator generator, RandomState random) {
        this(generator, random, generator.generatorSettings().value().noiseSettings().minY(), generator.generatorSettings().value().noiseSettings().minY() + generator.generatorSettings().value().noiseSettings().height() - 1);
    }

    /**
     * Direct reference sample for checking the lattice; planning queries go through TerrainView.
     */
    public int sampleHeight(int x, int z) {
        int[] result = new int[1];
        this.sampleGrid(x, z, 1, 1, 1, (sx, sz, ground, water, erosion, highland) -> result[0] = ground);
        return result[0];
    }

    void sampleGrid(int x, int z, int sizeX, int sizeZ, int step, CultivationRealmChunkGenerator.PlanningColumn output) {
        if (sizeZ <= 48 || PlanningWorkers.parallelism() == 1) {
            this.generator.samplePlanningGrid(this.random, x, z, sizeX, sizeZ, step, output);
            return;
        }
        class Stripe extends RecursiveAction {
            final int from, to;

            Stripe(int from, int to) {
                this.from = from;
                this.to = to;
            }

            @Override
            protected void compute() {
                if (this.to - this.from <= 48)
                    NoiseSnapshot.this.generator.samplePlanningGrid(NoiseSnapshot.this.random, x, z + this.from * step, sizeX, this.to - this.from, step, output);
                else {
                    int mid = (this.from + this.to) >>> 1;
                    invokeAll(new Stripe(this.from, mid), new Stripe(mid, this.to));
                }
            }
        }
        PlanningWorkers.invoke(new Stripe(0, sizeZ));
    }
}
