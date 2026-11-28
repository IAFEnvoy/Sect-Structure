package com.iafenvoy.mxt.sect.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;

import java.util.List;

public final class SectTerraces {
    static final int MAX_FILL = 5;
    static final int MAX_CUT = 6;
    private static final int SAMPLE_STEP = 4;
    private static final int MAX_SHORE_DEPTH = 2;
    private static final int SHORE_SAMPLE_DIVISOR = 8;
    private static final Range UNSUITABLE = new Range(1, 0);

    private SectTerraces() {
    }

    public static Range range(BoundingBox bounds, int deck, SectTerrain.Ground terrain) {
        return range(bounds, deck, terrain, SAMPLE_STEP, shoreLimit(bounds));
    }

    static boolean mayFit(BoundingBox bounds, int minY, int maxY, SectTerrain.Ground terrain) {
        // The coarse grid is a subset of the final samples, so it can only rule out a platform.
        Range range = range(bounds, 0, terrain, 4 * SAMPLE_STEP, shoreLimit(bounds));
        return Math.max(range.min(), minY) <= Math.min(range.max(), maxY);
    }

    private static int shoreLimit(BoundingBox bounds) {
        int samples = (Math.ceilDiv(bounds.getXSpan() - 1, SAMPLE_STEP) + 1)
                * (Math.ceilDiv(bounds.getZSpan() - 1, SAMPLE_STEP) + 1);
        return samples / SHORE_SAMPLE_DIVISOR;
    }

    private static Range range(BoundingBox bounds, int deck, SectTerrain.Ground terrain, int step, int shoreLimit) {
        BlockPos center = bounds.getCenter();
        if (terrain.waterDepth(center.getX(), center.getZ()) > 0) {
            return UNSUITABLE;
        }
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        // Opposite corners are also part of the full grid. Check the whole span before sampling the interior.
        for (int x : new int[]{bounds.minX(), bounds.maxX()}) {
            for (int z : new int[]{bounds.minZ(), bounds.maxZ()}) {
                if (terrain.waterDepth(x, z) > MAX_SHORE_DEPTH) {
                    return UNSUITABLE;
                }
                int height = terrain.solidAt(x, z) - deck;
                lowest = Math.min(lowest, height);
                highest = Math.max(highest, height);
            }
        }
        if (highest - lowest > MAX_CUT + MAX_FILL) {
            return UNSUITABLE;
        }
        int waterClearance = Integer.MIN_VALUE;
        int shore = 0;
        for (int x = bounds.minX(); ; x = Math.min(x + step, bounds.maxX())) {
            for (int z = bounds.minZ(); ; z = Math.min(z + step, bounds.maxZ())) {
                int depth = terrain.waterDepth(x, z);
                if (depth > MAX_SHORE_DEPTH) {
                    return UNSUITABLE;
                }
                if (depth > 0) {
                    if (++shore > shoreLimit) {
                        return UNSUITABLE;
                    }
                    waterClearance = Math.max(waterClearance, terrain.at(x, z) + 1 - deck);
                }
                int height = terrain.solidAt(x, z) - deck;
                lowest = Math.min(lowest, height);
                highest = Math.max(highest, height);
                if (highest - lowest > MAX_CUT + MAX_FILL) {
                    return new Range(highest - MAX_CUT, lowest + MAX_FILL);
                }
                if (z == bounds.maxZ()) {
                    break;
                }
            }
            if (x == bounds.maxX()) {
                break;
            }
        }
        return new Range(Math.max(highest - MAX_CUT, waterClearance), lowest + MAX_FILL);
    }

    public static boolean fits(BoundingBox bounds, int deck, SectTerrain.Ground terrain) {
        return range(bounds, deck, terrain).contains(0);
    }

    static Range groupRange(List<PoolElementStructurePiece> pieces, SectTerrain.Ground terrain) {
        int minimum = Integer.MIN_VALUE;
        int maximum = Integer.MAX_VALUE;
        for (PoolElementStructurePiece piece : pieces) {
            BoundingBox bounds = piece.getBoundingBox();
            int deck = piece.getPosition().getY() + LargeSectStructure.DECK_HEIGHT;
            Range range = range(bounds, deck, terrain);
            minimum = Math.max(minimum, range.min());
            maximum = Math.min(maximum, range.max());
            if (minimum > maximum) {
                break;
            }
        }
        return new Range(minimum, maximum);
    }

    static BoundingBox gateBounds(BlockPos entrance, Direction direction) {
        BlockPos outer = entrance.relative(direction, LargeSectStructure.GATE_LENGTH - 1);
        return BoundingBox.fromCorners(entrance.relative(direction.getClockWise(), LargeSectStructure.GATE_HALF_WIDTH),
                outer.relative(direction.getCounterClockWise(), LargeSectStructure.GATE_HALF_WIDTH));
    }

    public record Range(int min, int max) {
        public boolean contains(int y) {
            return y >= this.min && y <= this.max;
        }

        public boolean fits() {
            return this.min <= this.max;
        }

        public int preferredHeight() {
            return Math.floorDiv(this.min + this.max + MAX_CUT - MAX_FILL, 2);
        }
    }
}
