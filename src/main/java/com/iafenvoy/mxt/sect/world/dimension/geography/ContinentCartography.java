package com.iafenvoy.mxt.sect.world.dimension.geography;

import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;

/**
 * Two semantic bytes per pixel. Coast and domain ownership come from the same plan as chunk
 * generation.
 */
public final class ContinentCartography {
    public static final int WIDTH = 1024, BYTES = WIDTH * WIDTH * 2;
    public static final int OCEAN = 0, SHELF = 1, ISLAND = 2, FIRST_DOMAIN = 3;
    public static final int RIVER = 4, RIDGE = 8, LAKE = 16, FAR_SEA = 32;

    public static int offset(int pixel, int reach) {
        return offset(pixel, reach, WIDTH);
    }

    public static int offset(int pixel, int reach, int width) {
        return (int) Math.floor((pixel + .5) * (2.0 * reach / width) - reach);
    }

    static byte[] draw(CultivationRealmPlan.Continent land, int width) {
        int reach = land.site.reach(), side = width / 2 + 1;
        double step = 4.0 * reach / width;
        float[] coast = new float[side * side];
        for (int z = 0; z < side; z++) {
            if ((z & 7) == 0) WorldgenPriority.checkpoint();
            for (int x = 0; x < side; x++)
                coast[z * side + x] = (float) land.coast(x * step - reach, z * step - reach);
        }
        // Bilinear interpolation is a convex average. All four corners are within a cell diagonal.
        double margin = land.mainland.errorWithin(step * Math.sqrt(2) + 2) + .02;
        double shelfLimit = -land.maxShallowSeaWidth() - margin;
        SeaEnvelope seas = land.seas.get();
        byte[] pixels = new byte[width * width * 2];
        for (int z = 0; z < width; z++) {
            if ((z & 3) == 0) WorldgenPriority.checkpoint();
            for (int x = 0; x < width; x++) {
                int i = z / 2 * side + x / 2;
                double tx = (x % 2 + .5) / 2, tz = (z % 2 + .5) / 2;
                double a = coast[i] * (1 - tx) + coast[i + 1] * tx;
                double b = coast[i + side] * (1 - tx) + coast[i + side + 1] * tx;
                double d = a * (1 - tz) + b * tz;
                int dx = offset(x, reach, width), dz = offset(z, reach, width);
                if (d >= shelfLimit && d <= 480 + margin) d = land.coast(dx, dz);
                int at = 2 * (z * width + x);
                if (d < 0) {
                    if (d >= -land.shallowSeaWidth(dx, dz) || land.mainland.isLake(dx, dz)) pixels[at] = SHELF;
                    else if (!seas.outside(dx, dz)) pixels[at + 1] = FAR_SEA;
                } else {
                    DomainGrid.Sample domain = land.domainAt(dx, dz, d);
                    pixels[at] = (byte) (FIRST_DOMAIN + domain.id());
                    int relief = land.mountains.height(dx, dz, true) > 70 ? RIDGE : 0;
                    pixels[at + 1] = (byte) (domain.theme().ordinal() | relief);
                }
            }
        }
        drawWater(pixels, land.waters.get(), reach, width);
        // Rasterize islands only inside their own bounding boxes. Tiny islands keep a one-pixel
        // chart symbol.
        for (CultivationRealmPlan.Island island : land.islands.get()) {
            double scale = width / (2.0 * reach);
            int cx = (int) ((island.x() + reach) * scale),
                    cz = (int) ((island.z() + reach) * scale);
            int r = (int) Math.ceil((island.radius() + land.islandShelfWidth) * scale) + 1;
            boolean visible = false;
            for (int z = Math.max(0, cz - r); z <= Math.min(width - 1, cz + r); z++)
                for (int x = Math.max(0, cx - r); x <= Math.min(width - 1, cx + r); x++) {
                    double d =
                            island.coast(
                                    offset(x, reach, width) - island.x(), offset(z, reach, width) - island.z());
                    int at = 2 * (z * width + x);
                    if (d >= 0) {
                        pixels[at] = ISLAND;
                        visible = true;
                    } else if (d >= -land.islandShelfWidth && pixels[at] == OCEAN) {
                        pixels[at] = SHELF;
                        pixels[at + 1] = 0;
                    }
                }
            if (!visible) pixels[2 * (cz * width + cx)] = ISLAND;
        }
        return pixels;
    }

    private static void drawWater(byte[] pixels, CultivationWaters water, int reach, int width) {
        double scale = width / (2.0 * reach);
        for (RiverDrainage.Segment segment : water.network.segments()) {
            RiverDrainage.Point a = segment.low().point, b = segment.high().point;
            int steps = Math.max(1, (int) Math.ceil(segment.length() * scale * 2));
            for (int i = 0; i <= steps; i++) {
                double t = i / (double) steps;
                waterPixel(pixels, pixel(a.x() + (b.x() - a.x()) * t, reach, scale),
                        pixel(a.z() + (b.z() - a.z()) * t, reach, scale), RIVER, width);
            }
        }
        for (CultivationWaters.Pond pond : water.chartPonds()) {
            int cx = pixel(pond.x(), reach, scale), cz = pixel(pond.z(), reach, scale);
            int radius = (int) Math.ceil(1.2 * pond.major() * scale);
            for (int z = Math.max(0, cz - radius); z <= Math.min(width - 1, cz + radius); z++)
                for (int x = Math.max(0, cx - radius); x <= Math.min(width - 1, cx + radius); x++)
                    if (x == cx && z == cz || pond.distance(offset(x, reach, width), offset(z, reach, width)) <= 1)
                        waterPixel(pixels, x, z, LAKE, width);
        }
    }

    private static int pixel(double block, int reach, double scale) {
        return (int) Math.floor((block + reach) * scale);
    }

    private static void waterPixel(byte[] pixels, int x, int z, int flag, int width) {
        if (x < 0 || x >= width || z < 0 || z >= width) return;
        int i = 2 * (z * width + x);
        if (pixels[i] >= FIRST_DOMAIN) pixels[i + 1] = (byte) ((pixels[i + 1] & ~RIDGE) | flag);
    }

    private ContinentCartography() {
    }
}
