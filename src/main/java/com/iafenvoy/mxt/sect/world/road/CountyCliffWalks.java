package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

final class CountyCliffWalks {
    private static final int WIDTH = 2 * SectStairway.COUNTY_ROAD_HALF_WIDTH + 1;
    private static final int MIN_DROP = 4, MAX_DROP = 12, MIN_RUN = 8, BRACE_SPACING = 7;

    private CountyCliffWalks() {
    }

    record Ledge(Direction wall, int lower, int upper, int preferred) {
        Tile tile(SectStairway.Row row, BlockPos tile) {
            int along = this.wall.getAxis() == Direction.Axis.X ? row.center().getZ() : row.center().getX();
            int across = (tile.getX() - row.center().getX()) * this.wall.getStepX()
                    + (tile.getZ() - row.center().getZ()) * this.wall.getStepZ();
            int braceDepth = Math.floorMod(along, BRACE_SPACING) == 0 ? 1 + SectStairway.COUNTY_ROAD_HALF_WIDTH + across : 0;
            return new Tile(this.wall, braceDepth);
        }
    }

    record Tile(Direction wall, int braceDepth) {
        boolean openEdge(int sides) {
            return (sides & SectRailings.connection(this.wall.getOpposite())) != 0;
        }

        void placeTimbers(WorldGenLevel level, BlockPos deck, int sides, Block pillar) {
            if (this.openEdge(sides)) this.placeLog(level, deck.below(), this.wall.getClockWise().getAxis(), pillar);
            if (this.braceDepth > 0) {
                // Consecutive columns overlap by one block, so the stepped brace is a connected beam.
                this.placeLog(level, deck.below(this.braceDepth), this.wall.getAxis(), pillar);
                this.placeLog(level, deck.below(this.braceDepth + 1), this.wall.getAxis(), pillar);
            }
        }

        private void placeLog(WorldGenLevel level, BlockPos at, Direction.Axis axis, Block pillar) {
            if (level.isOutsideBuildHeight(at)) return;
            BlockState state = level.getBlockState(at);
            if (!state.getFluidState().isEmpty() || state.isFaceSturdy(level, at, Direction.UP)) return;
            level.setBlock(at, pillar.defaultBlockState().trySetValue(RotatedPillarBlock.AXIS, axis), SectGroundPiece.pavingUpdates(level));
        }
    }

    static Ledge @Nullable [] survey(List<SectStairway.Row> rows, SectTerrain.Ground terrain) {
        Ledge[] ledges = null;
        for (int i = 2; i < rows.size() - 2; i++) {
            Ledge ledge = candidate(rows.get(i), terrain);
            if (ledge == null) continue;
            if (ledges == null) ledges = new Ledge[rows.size()];
            ledges[i] = ledge;
        }
        retainRuns(ledges);
        return ledges;
    }

    static void retainRuns(Ledge @Nullable [] ledges) {
        if (ledges == null) return;
        for (int first = 0; first < ledges.length; ) {
            Ledge ledge = ledges[first];
            if (ledge == null) {
                first++;
                continue;
            }
            int end = first + 1;
            while (end < ledges.length && ledges[end] != null && ledges[end].wall() == ledge.wall()) end++;
            if (end - first < MIN_RUN) Arrays.fill(ledges, first, end, null);
            first = end;
        }
    }

    static @Nullable Ledge candidate(SectStairway.Row row, SectTerrain.Ground terrain) {
        SectStairway.Land land = row.land();
        if (row.floor().size() != WIDTH || land.wet() || land.high() - land.low() < MIN_DROP + 1
                || land.high() - land.low() > MAX_DROP + SectStairway.COUNTY_SURFACE_CUT) return null;
        BlockPos a = row.floor().getFirst(), b = row.floor().getLast();
        int heightA = terrain.at(a.getX(), a.getZ()), heightB = terrain.at(b.getX(), b.getZ());
        if (Math.abs(heightA - heightB) < MIN_DROP + 1) return null;
        BlockPos inside = heightA > heightB ? a : b;
        BlockPos outside = heightA > heightB ? b : a;
        Direction wall = SectStairway.direction(outside, inside);
        BlockPos backing = inside.relative(wall);
        int innerHeight = Math.max(heightA, heightB), outerHeight = Math.min(heightA, heightB);
        int lower = Math.max(land.high() - SectStairway.COUNTY_SURFACE_CUT, outerHeight + MIN_DROP);
        int backingHeight = terrain.solidAt(backing.getX(), backing.getZ());
        int upper = Math.min(backingHeight, Math.min(innerHeight + 1, land.low() + MAX_DROP));
        BlockPos next = outside.relative(wall);
        if (lower > upper || terrain.waterDepth(backing.getX(), backing.getZ()) > 0
                || terrain.solidAt(next.getX(), next.getZ()) >= lower - 2) return null;
        return new Ledge(wall, lower, upper, Math.clamp(innerHeight - 1, lower, upper));
    }
}
