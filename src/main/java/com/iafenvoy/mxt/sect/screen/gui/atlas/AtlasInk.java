package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.mojang.blaze3d.platform.NativeImage;

import java.util.Random;

import static com.iafenvoy.mxt.sect.world.dimension.geography.ContinentCartography.*;

/**
 * Drawn once on paper at chart resolution. Terrain symbols stay anchored when panning.
 */
final class AtlasInk {
    static final int[] LAND = {0xe0d3a6, 0xd4d9ca, 0xe7c88d, 0xd9ab86};
    static final int SEA = 0xb6c1ad, OPEN_WATER = 0xc3cdb9, SHALLOW = 0xd1d8bd, COAST = 0x625e47;

    static NativeImage paint(byte[] cells, long seed) {
        int n = WIDTH;
        NativeImage image = new NativeImage(n, n, false);
        Random random = new Random(seed);
        for (int z = 0; z < n; z++)
            for (int x = 0; x < n; x++) {
                int i = z * n + x,
                        owner = cells[2 * i],
                        terrain = cells[2 * i + 1],
                        theme = terrain & 3;
                int west = x > 0 ? cells[2 * (i - 1)] : owner,
                        north = z > 0 ? cells[2 * (i - n)] : owner;
                int east = x + 1 < n ? cells[2 * (i + 1)] : owner,
                        south = z + 1 < n ? cells[2 * (i + n)] : owner;
                int color;
                if (owner < ISLAND) {
                    color = owner == SHELF ? SHALLOW : (terrain & FAR_SEA) != 0 ? OPEN_WATER : SEA;
                    if (west >= ISLAND || north >= ISLAND || east >= ISLAND || south >= ISLAND)
                        color = 0xb1ab87;
                } else if (west < ISLAND || north < ISLAND || east < ISLAND || south < ISLAND)
                    color = COAST;
                else if ((terrain & LAKE) != 0) color = 0x90aaa1;
                else if ((terrain & RIVER) != 0) color = 0x809c8b;
                else color = LAND[theme];
                int grain = random.nextInt(9) - 4 + (int) (2 * Math.sin(x * .033 + z * .016));
                image.setPixel(x, z, tint(color, grain));
            }
        // Jitter among cells; salt by continent so charts have distinct engraved marks.
        for (int row = 8; row < n - 8; row += 10)
            for (int col = 8; col < n - 8; col += 11) {
                int x = col + random.nextInt(-3, 4),
                        z = row + random.nextInt(-3, 4),
                        at = 2 * (z * n + x);
                int owner = cells[at], terrain = cells[at + 1];
                if (owner < ISLAND) {
                    if (random.nextInt(11) != 0 || cells[at - 8] != owner || cells[at + 8] != owner)
                        continue;
                    line(image, x - 3, z, x - 1, z - 1, 0xa0aa94);
                    line(image, x, z, x + 3, z, 0xa0aa94);
                } else if (owner >= FIRST_DOMAIN
                        && cells[at - 8] == owner
                        && cells[at + 8] == owner
                        && cells[at - 8 * n] == owner) {
                    int theme = terrain & 3;
                    if ((terrain & RIDGE) != 0 || (theme == 3 && random.nextBoolean())) {
                        line(image, x - 4, z + 2, x, z - 4, 0x746a51);
                        line(image, x, z - 4, x + 4, z + 2, 0x746a51);
                        line(image, x, z - 2, x + 1, z + 1, 0x958668);
                    } else if ((terrain & (RIVER | LAKE)) == 0 && random.nextInt(3) == 0) {
                        if (theme == 2) {
                            line(image, x - 3, z + 1, x + 1, z - 1, 0xb09360);
                            line(image, x + 1, z - 1, x + 4, z, 0xb09360);
                        } else {
                            int ink = theme == 1 ? 0x83917c : 0x8c9271;
                            line(image, x, z - 3, x - 2, z + 1, ink);
                            line(image, x, z - 3, x + 2, z + 1, ink);
                            line(image, x, z, x, z + 3, ink);
                        }
                    }
                }
            }
        return image;
    }

    private static int tint(int color, int n) {
        return 0xff000000
                | ((((color >> 16) & 255) + n) << 16)
                | ((((color >> 8) & 255) + n) << 8)
                | ((color & 255) + n);
    }

    private static void line(NativeImage image, int x, int y, int endX, int endY, int color) {
        int count = Math.max(Math.abs(endX - x), Math.abs(endY - y));
        for (int i = 0; i <= count; i++)
            image.setPixel(
                    x + Math.round((endX - x) * i / (float) count),
                    y + Math.round((endY - y) * i / (float) count),
                    0xff000000 | color);
    }
}
