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
    private final BitSet[] enclosed, ocean;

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
        this.ocean = Arrays.stream(this.enclosed).map(bits -> (BitSet) bits.clone()).toArray(BitSet[]::new);
        this.removeOcean();
        for (int z = 0; z < height; z++) this.ocean[z].andNot(this.enclosed[z]);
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

    boolean nearLake(int x, int z) {
        int col = Math.floorDiv(x, STEP) - this.firstX;
        int row = Math.floorDiv(z, STEP) - this.firstZ;
        return nearby(this.enclosed, col, row);
    }

    boolean isLake(MainlandShape shore, int x, int z) {
        int col = Math.floorDiv(x, STEP) - this.firstX;
        int row = Math.floorDiv(z, STEP) - this.firstZ;
        if (!nearby(this.enclosed, col, row)) return false;
        if (!nearby(this.ocean, col, row)) return true;
        // At a narrow spit, identify the water on this side of the exact shoreline.
        double sea = this.connectedDistance(this.ocean, shore, x, z, col, row, Double.POSITIVE_INFINITY);
        return this.connectedDistance(this.enclosed, shore, x, z, col, row, sea) < sea;
    }

    private static boolean nearby(BitSet[] samples, int col, int row) {
        for (int z = Math.max(0, row - 1); z < Math.min(samples.length, row + 3); z++)
            for (int x = Math.max(0, col - 1); x <= col + 2; x++)
                if (samples[z].get(x)) return true;
        return false;
    }

    private double connectedDistance(BitSet[] samples, MainlandShape shore, int x, int z, int col, int row, double best) {
        int from = Math.max(0, col - 1), to = col + 2;
        for (int r = Math.max(0, row - 1); r < Math.min(samples.length, row + 3); r++)
            for (int c = samples[r].nextSetBit(from); c >= 0 && c <= to; c = samples[r].nextSetBit(c + 1)) {
                int dx = (this.firstX + c) * STEP - x, dz = (this.firstZ + r) * STEP - z;
                double square = dx * dx + dz * dz;
                if (square >= best) continue;
                int steps = Math.ceilDiv(Math.max(Math.abs(dx), Math.abs(dz)), 4);
                boolean connected = true;
                for (int i = 1; i < steps; i++)
                    if (shore.coast(x + dx * (i / (double) steps), z + dz * (i / (double) steps)) >= 0) {
                        connected = false;
                        break;
                    }
                if (connected) best = square;
            }
        return best;
    }
}
