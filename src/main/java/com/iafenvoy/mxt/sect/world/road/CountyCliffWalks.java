package com.iafenvoy.mxt.sect.world.road;

import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.List;

public final class CountyCliffWalks {
    private static final int BOARDWALK_CUT = 4, BRACE_SPACING = 7;

    private CountyCliffWalks() {
    }

    public static Tile tile(Direction wall, int along, int across, int halfWidth) {
        int braceDepth = Math.floorMod(along, BRACE_SPACING) == 0 ? Math.clamp(1 + halfWidth + across, 0, 7) : 0;
        return new Tile(wall, braceDepth);
    }

    static Ledge @Nullable [] survey(List<SectStairway.Row> rows, SectTerrain.Ground terrain) {
        Ledge[] ledges = null;
        for (int i = 0; i < rows.size(); i++) {
            Ledge ledge = candidate(rows.get(i), terrain);
            if (ledge == null) continue;
            if (ledges == null) ledges = new Ledge[rows.size()];
            ledges[i] = ledge;
        }
        return ledges;
    }

    static @Nullable Ledge candidate(SectStairway.Row row, SectTerrain.Ground terrain) {
        SectStairway.Land land = row.land();
        if (land.wet() || land.high() - land.low() < BOARDWALK_CUT) return null;
        int width = row.halfWidth();
        Direction across = row.heading().getClockWise();
        BlockPos a = row.center().relative(across, width), b = row.center().relative(across, -width);
        int heightA = terrain.solidAt(a.getX(), a.getZ()), heightB = terrain.solidAt(b.getX(), b.getZ());
        if (heightA == heightB) return null;
        Direction wall = heightA > heightB ? across : across.getOpposite();
        int innerHeight = Math.max(heightA, heightB), outerHeight = Math.min(heightA, heightB);
        // Lower the trial roadbed to the valley-side shoulder, then measure the excavation uphill.
        int hilltop = innerHeight;
        for (int lane = 0; lane < width; lane++) {
            BlockPos point = row.center().relative(wall, lane);
            hilltop = Math.max(hilltop, terrain.solidAt(point.getX(), point.getZ()));
        }
        if (hilltop - outerHeight < BOARDWALK_CUT) return null;
        BlockPos backing = row.center().relative(wall, width + 1);
        int lower = Math.max(land.high() - SectStairway.COUNTY_SURFACE_CUT, outerHeight + 1);
        int upper = Math.min(terrain.solidAt(backing.getX(), backing.getZ()), innerHeight + 1);
        if (terrain.waterDepth(backing.getX(), backing.getZ()) > 0) upper = lower - 1;
        // An empty interval rules out this alignment unless a bridge spans the row.
        return new Ledge(wall, lower, upper, Math.min(upper, Math.max(lower, innerHeight)));
    }

    public static @Nullable Direction wallAt(BlockPos road, Direction heading, int halfWidth, SectTerrain.Ground terrain) {
        Direction side = heading.getClockWise();
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int lane = -halfWidth; lane <= halfWidth; lane++) {
            BlockPos point = road.relative(side, lane);
            if (terrain.waterDepth(point.getX(), point.getZ()) > 0) return null;
            int y = terrain.solidAt(point.getX(), point.getZ());
            low = Math.min(low, y);
            high = Math.max(high, y);
        }
        SectStairway.Row row = new SectStairway.Row(road, heading, List.of(), new SectStairway.Land(low, high, (low + high) / 2, Integer.MIN_VALUE, low), halfWidth);
        Ledge ledge = candidate(row, terrain);
        return ledge != null && road.getY() >= ledge.lower() && road.getY() <= ledge.upper() ? ledge.wall() : null;
    }

    record Ledge(Direction wall, int lower, int upper, int preferred) {
        Tile tile(SectStairway.Row row, BlockPos tile) {
            int along = this.wall.getAxis() == Direction.Axis.X ? row.center().getZ() : row.center().getX();
            int across = (tile.getX() - row.center().getX()) * this.wall.getStepX() + (tile.getZ() - row.center().getZ()) * this.wall.getStepZ();
            return CountyCliffWalks.tile(this.wall, along, across, row.halfWidth());
        }
    }

    public record Tile(Direction wall, int braceDepth) {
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
}
