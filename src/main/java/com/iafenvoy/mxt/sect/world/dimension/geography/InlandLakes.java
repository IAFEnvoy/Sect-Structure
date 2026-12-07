package com.iafenvoy.mxt.sect.world.dimension.geography;

import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.Arrays;
import java.util.BitSet;

/**
 * Water cut off from the exterior ocean by the mainland coastline. No chunks or domain ownership are needed.
 */
final class InlandLakes {
    private static final int STEP = 32, TILE = 32;
    private final int firstX, firstZ, width;
    private final BitSet[] enclosed;

    InlandLakes(MainlandShape shore, int minX, int maxX, int minZ, int maxZ) {
        this.firstX = Math.floorDiv(minX, STEP) - 1;
        this.firstZ = Math.floorDiv(minZ, STEP) - 1;
        this.width = Math.ceilDiv(maxX, STEP) - this.firstX + 2;
        int height = Math.ceilDiv(maxZ, STEP) - this.firstZ + 2;
        this.enclosed = new BitSet[height];
        Arrays.setAll(this.enclosed, i -> new BitSet(this.width));
        double[] margins = new double[Integer.numberOfTrailingZeros(TILE) + 1];
        for (int i = 0; i < margins.length; i++)
            margins[i] = shore.errorWithin(Math.sqrt(.5) * ((1 << i) - 1) * STEP);
        for (int z = 0; z < height; z += TILE)
            for (int x = 0; x < this.width; x += TILE) {
                this.classify(shore, x, z, margins.length - 1, margins);
            }
        this.removeOcean();
    }

    private void classify(MainlandShape shore, int x, int z, int depth, double[] margins) {
        if (x >= this.width || z >= this.enclosed.length) return;
        int side = 1 << depth, halfSpan = (side - 1) * STEP / 2;
        double d = shore.coast((this.firstX + x) * STEP + halfSpan, (this.firstZ + z) * STEP + halfSpan);
        if (d >= margins[depth]) return;
        if (d < -margins[depth]) {
            int end = Math.min(this.width, x + side);
            for (int row = z; row < Math.min(this.enclosed.length, z + side); row++) this.enclosed[row].set(x, end);
            return;
        }
        int half = side / 2;
        this.classify(shore, x, z, depth - 1, margins);
        this.classify(shore, x + half, z, depth - 1, margins);
        this.classify(shore, x, z + half, depth - 1, margins);
        this.classify(shore, x + half, z + half, depth - 1, margins);
    }

    // Flood horizontal runs from the padded exterior. The stack holds one seed per neighbouring water run.
    private void removeOcean() {
        IntArrayList pending = new IntArrayList();
        pending.add(0);
        while (!pending.isEmpty()) {
            int seed = pending.popInt();
            int row = seed / this.width, col = seed % this.width;
            BitSet water = this.enclosed[row];
            if (!water.get(col)) continue;
            int left = water.previousClearBit(col) + 1, end = water.nextClearBit(col);
            water.clear(left, end);
            if (row > 0) this.queueRuns(pending, row - 1, left, end);
            if (row + 1 < this.enclosed.length) this.queueRuns(pending, row + 1, left, end);
        }
    }

    private void queueRuns(IntArrayList pending, int row, int from, int end) {
        BitSet water = this.enclosed[row];
        for (int next = water.nextSetBit(from); next >= 0 && next < end; next = water.nextSetBit(water.nextClearBit(next)))
            pending.add(row * this.width + next);
    }

    double coverage(int x, int z) {
        int col = Math.floorDiv(x, STEP) - this.firstX;
        int row = Math.floorDiv(z, STEP) - this.firstZ;
        double dx = Math.floorMod(x, STEP) / (double) STEP, dz = Math.floorMod(z, STEP) / (double) STEP;
        BitSet north = this.enclosed[row], south = this.enclosed[row + 1];
        return ((north.get(col) ? 1 - dx : 0) + (north.get(col + 1) ? dx : 0)) * (1 - dz)
                + ((south.get(col) ? 1 - dx : 0) + (south.get(col + 1) ? dx : 0)) * dz;
    }
}
