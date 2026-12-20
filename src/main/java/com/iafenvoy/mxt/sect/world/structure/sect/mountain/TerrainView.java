package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import java.util.Arrays;

/**
 * Phase 0's cached noise grid. After construction, queries never touch a noise sampler or a chunk.
 */
public final class TerrainView {
    public static final int CELL = 4;
    private static final int MAX_CLEARABLE_CELLS = 18;
    private final int minY, maxY, originX, originZ, sizeX, sizeZ;
    private final int[] height, rawHeight, water, localBase, clearance;
    private final float[] slope, erosion;
    private final boolean[] clearable, highlands;

    public TerrainView(NoiseSnapshot noise, int minX, int minZ, int maxX, int maxZ) {
        if (minX >= maxX || minZ >= maxZ) throw new IllegalArgumentException("Empty terrain view");
        this.minY = noise.minY();
        this.maxY = noise.maxY();
        this.originX = Math.floorDiv(minX, CELL) * CELL;
        this.originZ = Math.floorDiv(minZ, CELL) * CELL;
        this.sizeX = Math.ceilDiv(maxX - this.originX, CELL) + 1;
        this.sizeZ = Math.ceilDiv(maxZ - this.originZ, CELL) + 1;
        int cells = Math.multiplyExact(this.sizeX, this.sizeZ);
        this.rawHeight = new int[cells];
        this.water = new int[cells];
        this.erosion = new float[cells];
        this.highlands = new boolean[cells];
        Arrays.fill(this.rawHeight, Integer.MIN_VALUE);
        noise.sampleGrid(this.originX, this.originZ, this.sizeX, this.sizeZ, CELL, (x, z, y, fluid, e, highland) -> {
            int i = this.index((x - this.originX) / CELL, (z - this.originZ) / CELL);
            this.rawHeight[i] = y;
            this.water[i] = fluid;
            this.erosion[i] = e;
            this.highlands[i] = highland;
        });
        this.height = this.rawHeight.clone();
        // Average isolated dry spikes only. Keep ridge crests, shorelines and the survey border.
        for (int z = 1; z < this.sizeZ - 1; z++)
            for (int x = 1; x < this.sizeX - 1; x++) {
                int i = this.index(x, z), y = this.rawHeight[i];
                if (y <= this.water[i]) continue;
                int sum = 0, lower = 0;
                for (int dz = -1; dz <= 1; dz++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int j = i + dz * this.sizeX + dx;
                        sum += this.rawHeight[j];
                        if (this.rawHeight[j] < y - 2 && this.rawHeight[j] > this.water[j]) lower++;
                    }
                if (lower == 8) this.height[i] = Math.floorDiv(sum + 4, 9);
            }
        this.slope = new float[cells];
        this.localBase = new int[cells];
        this.clearance = new int[cells];
        this.clearable = new boolean[cells];
        int[] neighborhood = new int[25];
        for (int z = 0; z < this.sizeZ; z++)
            for (int x = 0; x < this.sizeX; x++) {
                int i = this.index(x, z), y = this.height[i];
                if (y == Integer.MIN_VALUE) throw new IllegalStateException("Missing density sample at " + x + "," + z);
                int maxDelta = 0;
                for (int k = 0; k < 4; k++) {
                    int j = this.neighbor(i, k);
                    if (j >= 0) maxDelta = Math.max(maxDelta, Math.abs(y - this.height[j]));
                }
                this.slope[i] = maxDelta / (float) CELL;
                int n = 0;
                for (int dz = Math.max(0, z - 2); dz <= Math.min(z + 2, this.sizeZ - 1); dz++)
                    for (int dx = Math.max(0, x - 2); dx <= Math.min(x + 2, this.sizeX - 1); dx++)
                        neighborhood[n++] = this.height[this.index(dx, dz)];
                Arrays.sort(neighborhood, 0, n);
                this.localBase[i] = neighborhood[n / 2];
                this.clearance[i] = Math.max(0, y - this.localBase[i]) * CELL * CELL;
            }
        // Classify connected humps as a whole; a border component may continue outside the survey.
        boolean[] seen = new boolean[cells];
        int[] queue = new int[cells];
        for (int i = 0; i < cells; i++) {
            if (seen[i] || this.clearance[i] <= 2 * CELL * CELL) continue;
            int tail = 1;
            boolean border = false;
            seen[i] = true;
            queue[0] = i;
            for (int head = 0; head < tail; head++)
                for (int k = 0; k < 4; k++) {
                    int j = this.neighbor(queue[head], k);
                    if (j < 0) border = true;
                    else if (!seen[j] && this.clearance[j] > 2 * CELL * CELL) {
                        seen[j] = true;
                        queue[tail++] = j;
                    }
                }
            if (!border && tail <= MAX_CLEARABLE_CELLS)
                for (int j = 0; j < tail; j++) this.clearable[queue[j]] = true;
        }
    }

    public boolean highland(int x, int z) {
        return this.highlands[this.index(this.cellX(x), this.cellZ(z))];
    }

    public boolean mountainSite(int x, int z) {
        return this.mountainRelief(x, z) > 0;
    }

    boolean qualifiesForPeakName(int x, int z) {
        return this.highlandRelief(x, z) >= 10;
    }

    int mountainRelief(int x, int z) {
        int relief = this.highlandRelief(x, z);
        return relief >= 18 ? relief : 0;
    }

    private int highlandRelief(int x, int z) {
        if (!this.highland(x, z)) return 0;
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int dx = -28; dx <= 28; dx += 14)
            for (int dz = -28; dz <= 28; dz += 14) {
                int h = this.sample(x + dx, z + dz);
                low = Math.min(low, h);
                high = Math.max(high, h);
            }
        return high - low;
    }

    public int originX() {
        return this.originX;
    }

    public int originZ() {
        return this.originZ;
    }

    public int sizeX() {
        return this.sizeX;
    }

    public int sizeZ() {
        return this.sizeZ;
    }

    public int minY() {
        return this.minY;
    }

    public int maxY() {
        return this.maxY;
    }

    public int maxX() {
        return this.x(this.sizeX - 1);
    }

    public int maxZ() {
        return this.z(this.sizeZ - 1);
    }

    public int x(int cell) {
        return this.originX + cell * CELL;
    }

    public int z(int cell) {
        return this.originZ + cell * CELL;
    }

    public int height(int x, int z) {
        return this.height[this.index(x, z)];
    }

    public int rawHeight(int x, int z) {
        return this.rawHeight[this.index(x, z)];
    }

    public int water(int x, int z) {
        return this.water[this.index(x, z)];
    }

    public int localBase(int x, int z) {
        return this.localBase[this.index(x, z)];
    }

    public float slope(int x, int z) {
        return this.slope[this.index(x, z)];
    }

    public float erosion(int x, int z) {
        return this.erosion[this.index(x, z)];
    }

    public int clearance(int x, int z) {
        return this.clearance[this.index(x, z)];
    }

    public boolean clearable(int x, int z) {
        return this.clearable[this.index(x, z)];
    }

    public boolean contains(int x, int z) {
        return x >= this.originX && x <= this.maxX() && z >= this.originZ && z <= this.maxZ();
    }

    public int sample(int x, int z) {
        if (!this.contains(x, z)) throw new IndexOutOfBoundsException("Outside terrain survey: " + x + "," + z);
        int dx = x - this.originX, dz = z - this.originZ;
        int ix = dx / CELL, iz = dz / CELL;
        int rx = dx % CELL, rz = dz % CELL;
        int nx = Math.min(ix + 1, this.sizeX - 1), nz = Math.min(iz + 1, this.sizeZ - 1);
        int near = this.height(ix, iz) * (CELL - rx) + this.height(nx, iz) * rx;
        int far = this.height(ix, nz) * (CELL - rx) + this.height(nx, nz) * rx;
        return Math.floorDiv(near * (CELL - rz) + far * rz + CELL * CELL / 2, CELL * CELL);
    }

    public int fluid(int x, int z) {
        return this.water(this.cellX(x), this.cellZ(z));
    }

    public int cellX(int x) {
        return Math.clamp(Math.floorDiv(x - this.originX + CELL / 2, CELL), 0, this.sizeX - 1);
    }

    public int cellZ(int z) {
        return Math.clamp(Math.floorDiv(z - this.originZ + CELL / 2, CELL), 0, this.sizeZ - 1);
    }

    private int index(int x, int z) {
        if (x < 0 || x >= this.sizeX || z < 0 || z >= this.sizeZ) throw new IndexOutOfBoundsException(x + "," + z);
        return x + z * this.sizeX;
    }

    private int neighbor(int cell, int direction) {
        return switch (direction) {
            case 0 -> cell % this.sizeX == 0 ? -1 : cell - 1;
            case 1 -> cell % this.sizeX == this.sizeX - 1 ? -1 : cell + 1;
            case 2 -> cell < this.sizeX ? -1 : cell - this.sizeX;
            default -> cell >= this.height.length - this.sizeX ? -1 : cell + this.sizeX;
        };
    }
}
