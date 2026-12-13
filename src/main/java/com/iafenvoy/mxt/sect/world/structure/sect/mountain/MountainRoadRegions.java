package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.List;

/**
 * Regions enclosed by the main road, sampled on a coarse grid before drawing local lanes.
 */
final class MountainRoadRegions {
    private static final int CELL = 6;
    private static final int ROAD = -1;
    private static final int OUTSIDE = 1;
    private final int minX, minZ, width, depth;
    private final int[] cells;

    MountainRoadRegions(List<MountainShape.Span> roads) {
        BlockPos.MutableBlockPos bounds = new BlockPos.MutableBlockPos();
        int lowX = Integer.MAX_VALUE, lowZ = Integer.MAX_VALUE, highX = Integer.MIN_VALUE, highZ = Integer.MIN_VALUE;
        for (MountainShape.Span span : roads) {
            BoundingBox area = span.area(3);
            lowX = Math.min(lowX, area.minX());
            lowZ = Math.min(lowZ, area.minZ());
            highX = Math.max(highX, area.maxX());
            highZ = Math.max(highZ, area.maxZ());
        }
        this.minX = Math.floorDiv(lowX, CELL) - 2;
        this.minZ = Math.floorDiv(lowZ, CELL) - 2;
        this.width = Math.floorDiv(highX, CELL) - this.minX + 3;
        this.depth = Math.floorDiv(highZ, CELL) - this.minZ + 3;
        this.cells = new int[this.width * this.depth];
        for (MountainShape.Span span : roads) {
            int steps = Math.max(1, (int) Math.ceil(Math.hypot(span.dx, span.dz)));
            for (int i = 0; i <= steps; i++) {
                double t = (double) i / steps;
                bounds.set((int) Math.round(span.from.getX() + span.dx * t), 0, (int) Math.round(span.from.getZ() + span.dz * t));
                this.cells[this.index(bounds)] = ROAD;
            }
        }
        int[] queue = new int[this.cells.length];
        int region = OUTSIDE;
        for (int i = 0; i < this.cells.length; i++) {
            if (this.cells[i] != 0) continue;
            int head = 0, tail = this.visit(queue, 0, i, region);
            while (head < tail) {
                int pos = queue[head++];
                if (pos % this.width > 0) tail = this.visit(queue, tail, pos - 1, region);
                if (pos % this.width + 1 < this.width) tail = this.visit(queue, tail, pos + 1, region);
                if (pos >= this.width) tail = this.visit(queue, tail, pos - this.width, region);
                if (pos < this.cells.length - this.width) tail = this.visit(queue, tail, pos + this.width, region);
            }
            region++;
        }
    }

    private int visit(int[] queue, int tail, int index, int region) {
        if (this.cells[index] != 0) return tail;
        this.cells[index] = region;
        queue[tail] = index;
        return tail + 1;
    }

    private int index(BlockPos pos) {
        int x = Math.floorDiv(pos.getX(), CELL) - this.minX, z = Math.floorDiv(pos.getZ(), CELL) - this.minZ;
        return x < 0 || z < 0 || x >= this.width || z >= this.depth ? -1 : x + z * this.width;
    }

    int at(BlockPos pos) {
        int index = this.index(pos);
        return index < 0 ? OUTSIDE : this.cells[index];
    }

    boolean reaches(List<MountainShape.Span> lane, int region) {
        boolean entered = false;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (MountainShape.Span span : lane) {
            int steps = Math.max(1, (int) Math.ceil(Math.hypot(span.dx, span.dz) / 2));
            for (int i = 1; i <= steps; i++) {
                double t = (double) i / steps;
                int cell = this.at(cursor.set((int) Math.round(span.from.getX() + span.dx * t), 0,
                        (int) Math.round(span.from.getZ() + span.dz * t)));
                if (cell == ROAD && !entered) continue;
                if (cell != region) return false;
                entered = true;
            }
        }
        return entered;
    }
}
