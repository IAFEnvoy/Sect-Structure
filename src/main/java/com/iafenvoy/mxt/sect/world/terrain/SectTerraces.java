package com.iafenvoy.mxt.sect.world.terrain;

import com.iafenvoy.mxt.sect.world.road.SectGroundPiece;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;

import java.util.Arrays;
import java.util.List;

public final class SectTerraces {
    public static final int MAX_FILL = 5, DISTRICT_MAX_FILL = MAX_FILL + 2;
    public static final int MAX_CUT = 6, DISTRICT_MAX_CUT = MAX_CUT + 2;
    public static final int EXTRA_EDGE_FILL = 5, LOW_EDGE_DIVISOR = 5, DISTRICT_MAX_EDGE_FILL = DISTRICT_MAX_FILL + EXTRA_EDGE_FILL;
    private static final int SAMPLE_STEP = 4;
    private static final int MAX_SHORE_DEPTH = 3;
    private static final int SHORE_SAMPLE_DIVISOR = 5;
    private static final int LOT_SHORE_SAMPLE_DIVISOR = 4;
    private static final int INNER_MAX_CUT = SectTerrain.RETAINING_DEPTH - LargeSectStructure.DECK_HEIGHT, INNER_MAX_FILL = SectGroundPiece.FOUNDATION_DEPTH + LargeSectStructure.DECK_HEIGHT;
    private static final Range UNSUITABLE = new Range(1, 0);

    private SectTerraces() {
    }

    public static Range range(BoundingBox bounds, int deck, SectTerrain.Ground terrain) {
        return range(bounds, deck, terrain, SAMPLE_STEP, shoreLimit(bounds, SHORE_SAMPLE_DIVISOR), MAX_CUT, MAX_FILL);
    }

    static Range districtRange(BoundingBox bounds, int deck, SectTerrain.Ground terrain) {
        return range(bounds, deck, terrain, SAMPLE_STEP, shoreLimit(bounds, SHORE_SAMPLE_DIVISOR), DISTRICT_MAX_CUT, DISTRICT_MAX_FILL);
    }

    public static Range lotRange(BoundingBox bounds, int deck, SectTerrain.Ground terrain) {
        return range(bounds, deck, terrain, SAMPLE_STEP, shoreLimit(bounds, LOT_SHORE_SAMPLE_DIVISOR), DISTRICT_MAX_CUT, DISTRICT_MAX_FILL);
    }

    static boolean mayFit(BoundingBox bounds, int minY, int maxY, SectTerrain.Ground terrain) {
        // The coarse grid is a subset of the final samples, so it can only rule out a platform.
        Range range = range(bounds, 0, terrain, 4 * SAMPLE_STEP, shoreLimit(bounds, SHORE_SAMPLE_DIVISOR), DISTRICT_MAX_CUT, DISTRICT_MAX_FILL);
        return Math.max(range.min(), minY) <= Math.min(range.max(), maxY);
    }

    private static int shoreLimit(BoundingBox bounds, int divisor) {
        int samples = (Math.ceilDiv(bounds.getXSpan() - 1, SAMPLE_STEP) + 1) * (Math.ceilDiv(bounds.getZSpan() - 1, SAMPLE_STEP) + 1);
        return (samples + (samplesCenter(bounds, SAMPLE_STEP) ? 0 : 1)) / divisor;
    }

    private static boolean samplesCenter(BoundingBox bounds, int step) {
        BlockPos center = bounds.getCenter();
        return (center.getX() == bounds.maxX() || (center.getX() - bounds.minX()) % step == 0)
                && (center.getZ() == bounds.maxZ() || (center.getZ() - bounds.minZ()) % step == 0);
    }

    private static Range range(BoundingBox bounds, int deck, SectTerrain.Ground terrain, int step, int shoreLimit, int maxCut, int maxFill) {
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        int maxEdgeFill = maxFill + EXTRA_EDGE_FILL;
        // All four corners are part of both grids. Reject steep sites before sampling the interior.
        for (int x : new int[]{bounds.minX(), bounds.maxX()})
            for (int z : new int[]{bounds.minZ(), bounds.maxZ()}) {
                if (terrain.waterDepth(x, z) > MAX_SHORE_DEPTH) return UNSUITABLE;
                int height = terrain.solidAt(x, z) - deck;
                lowest = Math.min(lowest, height);
                highest = Math.max(highest, height);
            }
        if (highest - lowest > maxCut + maxFill) return UNSUITABLE;
        int waterClearance = Integer.MIN_VALUE;
        int shore = 0;
        int innerLow = Integer.MAX_VALUE;
        int innerHigh = Integer.MIN_VALUE;
        // Count a center puddle even when it lies between the regular samples.
        if (!samplesCenter(bounds, step)) {
            BlockPos center = bounds.getCenter();
            int depth = terrain.waterDepth(center.getX(), center.getZ());
            if (depth > MAX_SHORE_DEPTH || depth > 0 && shoreLimit == 0) return UNSUITABLE;
            innerLow = innerHigh = terrain.solidAt(center.getX(), center.getZ()) - deck;
            if (depth > 0) {
                shore = 1;
                waterClearance = terrain.at(center.getX(), center.getZ()) + 1 - deck;
            }
        }
        // Only the full survey can count how much of the perimeter needs deeper foundations.
        int xSamples = Math.ceilDiv(bounds.getXSpan() - 1, step) + 1;
        int zSamples = Math.ceilDiv(bounds.getZSpan() - 1, step) + 1;
        int perimeter = xSamples * zSamples - Math.max(0, xSamples - 2) * Math.max(0, zSamples - 2);
        int[] edgeFloors = step == SAMPLE_STEP ? new int[perimeter] : null;
        int[] edgeSurfaces = step == SAMPLE_STEP ? new int[perimeter] : null;
        int edgeSamples = 0;
        int edgeTotal = 0;
        for (int x = bounds.minX(); ; x = Math.min(x + step, bounds.maxX())) {
            boolean side = x == bounds.minX() || x == bounds.maxX();
            for (int z = bounds.minZ(); ; z = Math.min(z + step, bounds.maxZ())) {
                int depth = terrain.waterDepth(x, z);
                if (depth > MAX_SHORE_DEPTH) return UNSUITABLE;
                int floor = terrain.solidAt(x, z) - deck;
                int surface = floor;
                if (depth > 0) {
                    if (++shore > shoreLimit) return UNSUITABLE;
                    surface = terrain.at(x, z) - deck;
                    waterClearance = Math.max(waterClearance, surface + 1);
                }
                if (side || z == bounds.minZ() || z == bounds.maxZ()) {
                    lowest = Math.min(lowest, floor);
                    highest = Math.max(highest, floor);
                    if (highest - lowest > maxCut + maxFill) return UNSUITABLE;
                    if (edgeFloors != null) {
                        edgeFloors[edgeSamples] = floor;
                        edgeSurfaces[edgeSamples++] = surface;
                        edgeTotal += surface;
                    }
                } else {
                    innerLow = Math.min(innerLow, floor);
                    innerHigh = Math.max(innerHigh, floor);
                }
                if (z == bounds.maxZ()) break;
            }
            if (x == bounds.maxX()) break;
        }
        // Inside the ring, only water clearance and the ground piece's cut and foundation reach limit the deck.
        int minimum = Math.max(highest - maxCut, waterClearance);
        int interiorMaximum = Integer.MAX_VALUE;
        if (innerLow != Integer.MAX_VALUE) {
            minimum = Math.max(minimum, innerHigh - INNER_MAX_CUT);
            interiorMaximum = innerLow + INNER_MAX_FILL;
        }
        int maximum = Math.min(interiorMaximum, lowest + maxFill);
        if (edgeFloors == null) return new Range(minimum, Math.min(interiorMaximum, lowest + maxEdgeFill));
        int average = Math.floorDiv(edgeTotal + edgeSamples / 2, edgeSamples);
        if (minimum > maximum || average <= maximum) return new Range(minimum, maximum, average);

        // A short hollow at the edge can use deeper foundations instead of setting the whole platform height.
        Arrays.sort(edgeFloors);
        Arrays.sort(edgeSurfaces);
        maximum = Math.min(interiorMaximum, Math.min(lowest + maxEdgeFill, edgeFloors[edgeSamples / LOW_EDGE_DIVISOR] + maxFill));
        int middle = edgeSamples / 2;
        int preferred = Math.floorDiv(edgeSurfaces[(edgeSamples - 1) / 2] + edgeSurfaces[middle] + 1, 2);
        return new Range(minimum, maximum, Math.max(average, preferred));
    }

    public static boolean fits(BoundingBox bounds, int deck, SectTerrain.Ground terrain) {
        return range(bounds, deck, terrain).contains(0);
    }

    public static Range groupRange(List<PoolElementStructurePiece> pieces, SectTerrain.Ground terrain) {
        return groupRange(pieces, terrain, MAX_CUT, MAX_FILL);
    }

    public static Range retreatRange(List<PoolElementStructurePiece> pieces, SectTerrain.Ground terrain) {
        return groupRange(pieces, terrain, 12, 12);
    }

    private static Range groupRange(List<PoolElementStructurePiece> pieces, SectTerrain.Ground terrain, int cut, int fill) {
        int minimum = Integer.MIN_VALUE;
        int maximum = Integer.MAX_VALUE;
        int preferredTotal = 0;
        for (PoolElementStructurePiece piece : pieces) {
            BoundingBox bounds = piece.getBoundingBox();
            int deck = piece.getPosition().getY() + LargeSectStructure.DECK_HEIGHT;
            Range range = range(bounds, deck, terrain, SAMPLE_STEP, shoreLimit(bounds, SHORE_SAMPLE_DIVISOR), cut, fill);
            minimum = Math.max(minimum, range.min());
            maximum = Math.min(maximum, range.max());
            if (minimum > maximum) return UNSUITABLE;
            preferredTotal += range.preferredHeight();
        }
        int count = pieces.size();
        return new Range(minimum, maximum, count == 0 ? 0 : Math.floorDiv(preferredTotal + count / 2, count));
    }

    public static BoundingBox gateBounds(BlockPos entrance, Direction direction) {
        BlockPos outer = entrance.relative(direction, LargeSectStructure.GATE_LENGTH - 1);
        return BoundingBox.fromCorners(entrance.relative(direction.getClockWise(), LargeSectStructure.GATE_HALF_WIDTH), outer.relative(direction.getCounterClockWise(), LargeSectStructure.GATE_HALF_WIDTH));
    }

    public record Range(int min, int max, int preferredHeight) {
        public Range(int min, int max) {
            this(min, max, Math.floorDiv(min + max + MAX_CUT - MAX_FILL, 2));
        }

        public boolean contains(int y) {
            return y >= this.min && y <= this.max;
        }

        public boolean fits() {
            return this.min <= this.max;
        }
    }
}
