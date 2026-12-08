package com.iafenvoy.mxt.sect.world.dimension.geography;

/**
 * Two semantic bytes per pixel. Coast and domain ownership come from the same plan as chunk
 * generation.
 */
public final class ContinentCartography {
    public static final int WIDTH = 512, BYTES = WIDTH * WIDTH * 2;
    public static final int OCEAN = 0, SHELF = 1, ISLAND = 2, FIRST_DOMAIN = 3;
    public static final int RIVER = 4, RIDGE = 8, LAKE = 16, FAR_SEA = 32;

    public static int offset(int pixel, int reach) {
        return (int) Math.floor((pixel + .5) * (2.0 * reach / WIDTH) - reach);
    }

    static byte[] draw(CultivationRealmPlan.Continent land) {
        int reach = land.site.reach(), side = WIDTH / 2 + 1;
        double step = 4.0 * reach / WIDTH;
        float[] coast = new float[side * side];
        for (int z = 0; z < side; z++)
            for (int x = 0; x < side; x++)
                coast[z * side + x] = (float) land.coast(x * step - reach, z * step - reach);
        // Bilinear interpolation is a convex average. All four corners are within a cell diagonal.
        double margin = land.mainland.errorWithin(step * Math.sqrt(2) + 2) + .02;
        double shelfLimit = -land.maxShallowSeaWidth() - margin;
        SeaEnvelope seas = land.seas.get();
        byte[] pixels = new byte[BYTES];
        for (int z = 0; z < WIDTH; z++)
            for (int x = 0; x < WIDTH; x++) {
                int i = z / 2 * side + x / 2;
                double tx = (x % 2 + .5) / 2, tz = (z % 2 + .5) / 2;
                double a = coast[i] * (1 - tx) + coast[i + 1] * tx;
                double b = coast[i + side] * (1 - tx) + coast[i + side + 1] * tx;
                double d = a * (1 - tz) + b * tz;
                int dx = offset(x, reach), dz = offset(z, reach);
                if (d >= shelfLimit && d <= 480 + margin) d = land.coast(dx, dz);
                int at = 2 * (z * WIDTH + x);
                if (d < 0) {
                    if (d >= -land.shallowSeaWidth(dx, dz) || land.mainland.isLake(dx, dz)) pixels[at] = SHELF;
                    else if (!seas.outside(dx, dz)) pixels[at + 1] = FAR_SEA;
                } else {
                    double river = Math.abs(land.river(dx, dz));
                    DomainGrid.Sample domain = land.domainAt(dx, dz, d, river);
                    pixels[at] = (byte) (FIRST_DOMAIN + domain.id());
                    int relief = land.ridge(dx, dz) > 70 ? RIDGE : 0;
                    pixels[at + 1] = (byte) (domain.theme().ordinal() | relief);
                }
            }
        drawWater(pixels, land.waters.get(), reach);
        // Rasterize islands only inside their own bounding boxes. Tiny islands keep a one-pixel
        // chart symbol.
        for (CultivationRealmPlan.Island island : land.islands.get()) {
            double scale = WIDTH / (2.0 * reach);
            int cx = (int) ((island.x() + reach) * scale),
                    cz = (int) ((island.z() + reach) * scale);
            int r = (int) Math.ceil((island.radius() + land.islandShelfWidth) * scale) + 1;
            boolean visible = false;
            for (int z = Math.max(0, cz - r); z <= Math.min(WIDTH - 1, cz + r); z++)
                for (int x = Math.max(0, cx - r); x <= Math.min(WIDTH - 1, cx + r); x++) {
                    double d =
                            island.coast(
                                    offset(x, reach) - island.x(), offset(z, reach) - island.z());
                    int at = 2 * (z * WIDTH + x);
                    if (d >= 0) {
                        pixels[at] = ISLAND;
                        visible = true;
                    } else if (d >= -land.islandShelfWidth && pixels[at] == OCEAN) {
                        pixels[at] = SHELF;
                        pixels[at + 1] = 0;
                    }
                }
            if (!visible) pixels[2 * (cz * WIDTH + cx)] = ISLAND;
        }
        return pixels;
    }

    private static void drawWater(byte[] pixels, CultivationWaters water, int reach) {
        double scale = WIDTH / (2.0 * reach);
        for (CultivationWaters.Point point : water.mainStream())
            waterPixel(pixels, pixel(point.x(), reach, scale), pixel(point.z(), reach, scale), RIVER);
        for (CultivationWaters.Tributary stream : water.streams()) {
            for (CultivationWaters.Point point : stream.points())
                waterPixel(pixels, pixel(point.x(), reach, scale), pixel(point.z(), reach, scale), RIVER);
        }
        for (CultivationWaters.Pond pond : water.chartPonds()) {
            int cx = pixel(pond.x(), reach, scale), cz = pixel(pond.z(), reach, scale);
            int radius = (int) Math.ceil(1.2 * pond.major() * scale);
            for (int z = Math.max(0, cz - radius); z <= Math.min(WIDTH - 1, cz + radius); z++)
                for (int x = Math.max(0, cx - radius); x <= Math.min(WIDTH - 1, cx + radius); x++)
                    if (x == cx && z == cz || pond.distance(offset(x, reach), offset(z, reach)) <= 1)
                        waterPixel(pixels, x, z, LAKE);
        }
    }

    private static int pixel(double block, int reach, double scale) {
        return (int) Math.floor((block + reach) * scale);
    }

    private static void waterPixel(byte[] pixels, int x, int z, int flag) {
        if (x < 0 || x >= WIDTH || z < 0 || z >= WIDTH) return;
        int i = 2 * (z * WIDTH + x);
        if (pixels[i] >= FIRST_DOMAIN) pixels[i + 1] = (byte) ((pixels[i + 1] & ~RIDGE) | flag);
    }

    private ContinentCartography() {
    }
}
