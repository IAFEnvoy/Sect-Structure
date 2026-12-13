package com.iafenvoy.mxt.sect.world.dimension.geography;

import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.ContinentOutline;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Site;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.Level;

import java.util.List;

public final class PlateCartography {
    public static final int SIZE = 384;
    static final int REACH_IN_PLATE_SPACINGS = 3;
    public static final int MAX_EDGES = 512, MAX_LABELS = 96;
    public static final byte OCEAN = 0, SHELF = 1, LAND = 2, OUTSIDE = 3, FAR_SEA = 4;

    static byte[] drawLand(Region region, int centerX, int centerZ, List<ContinentOutline> continents) {
        byte[] land = new byte[SIZE * SIZE];
        int reach = region.reach();
        for (int z = 0; z < SIZE; z++)
            for (int x = 0; x < SIZE; x++)
                if (Math.abs(centerX + offset(x, reach)) >= Level.MAX_LEVEL_SIZE || Math.abs(centerZ + offset(z, reach)) >= Level.MAX_LEVEL_SIZE)
                    land[z * SIZE + x] = OUTSIDE;
        double scale = SIZE / (2.0 * reach);
        for (ContinentOutline continent : continents) {
            Site site = continent.site;
            long x = site.centerX() - centerX, z = site.centerZ() - centerZ;
            int left = Math.max(0, (int) Math.floor((x - site.reach() + reach) * scale));
            int right = Math.min(SIZE, (int) Math.ceil((x + site.reach() + reach) * scale));
            int top = Math.max(0, (int) Math.floor((z - site.reach() + reach) * scale));
            int bottom = Math.min(SIZE, (int) Math.ceil((z + site.reach() + reach) * scale));
            SeaEnvelope seas = continent.seas.get();
            for (int row = top; row < bottom; row++) {
                if ((row & 7) == 0) WorldgenPriority.checkpoint();
                for (int col = left; col < right; col++) {
                    int at = row * SIZE + col;
                    if (land[at] == OUTSIDE || land[at] == LAND) continue;
                    int dx = offset(col, reach) - (int) x, dz = offset(row, reach) - (int) z;
                    if ((long) dx * dx + (long) dz * dz > (long) site.reach() * site.reach()) continue;
                    double coast = continent.coast(dx, dz);
                    if (coast >= 0) land[at] = LAND;
                    else if (coast >= -continent.shallowSeaWidth(dx, dz)) land[at] = SHELF;
                    else if (land[at] == OCEAN && !seas.outside(dx, dz)) land[at] = FAR_SEA;
                }
            }
            for (CultivationRealmPlan.Island island : continent.islands.get()) {
                double ix = x + island.x(), iz = z + island.z();
                int col = (int) Math.floor((ix + reach) * scale), row = (int) Math.floor((iz + reach) * scale);
                if (col >= 0 && col < SIZE && row >= 0 && row < SIZE && land[row * SIZE + col] != OUTSIDE)
                    land[row * SIZE + col] = LAND;
            }
        }
        return land;
    }

    public static int offset(int pixel, int reach) {
        return (int) Math.floor((pixel + .5) * (2.0 * reach / SIZE) - reach);
    }

    public record Edge(int fromX, int fromZ, int toX, int toZ) {
        public static final StreamCodec<ByteBuf, Edge> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Edge::fromX,
                ByteBufCodecs.VAR_INT, Edge::fromZ,
                ByteBufCodecs.VAR_INT, Edge::toX,
                ByteBufCodecs.VAR_INT, Edge::toZ,
                Edge::new);
    }

    record Region(int reach, List<Site> sites, List<Edge> edges) {
    }

    public record Chart(int reach, List<Site> sites, List<Edge> edges, byte[] land) {
    }
}
