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
    private static final int SYMBOL_SCALE = WIDTH / 512;

    static byte[] smoothDomainPixels(byte[] cells) {
        byte[] display = cells;
        int row = 2 * WIDTH;
        for (int z = 1; z < WIDTH - 1; z++) {
            for (int x = 1; x < WIDTH - 1; x++) {
                int at = z * row + 2 * x;
                byte owner = cells[at];
                if (owner < FIRST_DOMAIN) continue;
                byte west = cells[at - 2], east = cells[at + 2], north = cells[at - row], south = cells[at + row];
                if (west < FIRST_DOMAIN || east < FIRST_DOMAIN || north < FIRST_DOMAIN || south < FIRST_DOMAIN
                        || west == owner || east == owner || north == owner || south == owner) continue;
                int neighbor = west == east || west == north || west == south ? at - 2
                        : east == north || east == south ? at + 2 : at - row;
                byte surrounding = cells[neighbor];
                int shares = (west == surrounding ? 1 : 0) + (east == surrounding ? 1 : 0)
                        + (north == surrounding ? 1 : 0) + (south == surrounding ? 1 : 0);
                if (shares < 3 || !canMergeDomainPixel(cells, x, z, owner, surrounding, shares == 3)) continue;
                if (display == cells) display = cells.clone();
                display[at] = surrounding;
                display[at + 1] = (byte) ((cells[at + 1] & ~3) | (cells[neighbor + 1] & 3));
            }
        }
        return display;
    }

    private static boolean canMergeDomainPixel(byte[] cells, int x, int z, byte owner, byte surrounding, boolean junction) {
        int diagonals = 0;
        for (int dz = -1; dz <= 1; dz += 2) {
            for (int dx = -1; dx <= 1; dx += 2) {
                int diagonalX = x + dx, diagonalZ = z + dz;
                int diagonal = 2 * (diagonalZ * WIDTH + diagonalX);
                if (cells[diagonal] < FIRST_DOMAIN) return false;
                if (cells[diagonal] == surrounding) diagonals++;
                // Keep chains made of diagonal steps. A cell touching a solid region
                // at a corner can be merged without breaking that region's boundary.
                if (cells[diagonal] == owner && !hasEdgeNeighbor(cells, diagonalX, diagonalZ, owner)) return false;
            }
        }
        return !junction || diagonals >= 3;
    }

    private static boolean hasEdgeNeighbor(byte[] cells, int x, int z, byte owner) {
        int at = 2 * (z * WIDTH + x), row = 2 * WIDTH;
        return (x > 0 && cells[at - 2] == owner) || (x + 1 < WIDTH && cells[at + 2] == owner)
                || (z > 0 && cells[at - row] == owner) || (z + 1 < WIDTH && cells[at + row] == owner);
    }

    static NativeImage paint(byte[] cells, long seed) {
        int n = WIDTH;
        NativeImage image = new NativeImage(n, n, false);
        Random random = new Random(seed);
        for (int z = 0; z < n; z++)
            for (int x = 0; x < n; x++) {
                int i = z * n + x, owner = cells[2 * i], terrain = cells[2 * i + 1], theme = terrain & 3;
                int west = x > 0 ? cells[2 * (i - 1)] : owner, north = z > 0 ? cells[2 * (i - n)] : owner;
                int east = x + 1 < n ? cells[2 * (i + 1)] : owner, south = z + 1 < n ? cells[2 * (i + n)] : owner;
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
        int clearance = 8 * SYMBOL_SCALE, sample = 4 * SYMBOL_SCALE;
        for (int row = clearance; row < n - clearance; row += 10 * SYMBOL_SCALE)
            for (int col = clearance; col < n - clearance; col += 11 * SYMBOL_SCALE) {
                int x = col + SYMBOL_SCALE * random.nextInt(-3, 4), z = row + SYMBOL_SCALE * random.nextInt(-3, 4);
                int at = 2 * (z * n + x);
                int owner = cells[at], terrain = cells[at + 1];
                if (owner < ISLAND) {
                    if (random.nextInt(11) != 0 || cells[at - 2 * sample] != owner || cells[at + 2 * sample] != owner)
                        continue;
                    stroke(image, x, z, -3, 0, -1, -1, 0xa0aa94);
                    stroke(image, x, z, 0, 0, 3, 0, 0xa0aa94);
                } else if (owner >= FIRST_DOMAIN && cells[at - 2 * sample] == owner && cells[at + 2 * sample] == owner && cells[at - 2 * sample * n] == owner) {
                    int theme = terrain & 3;
                    if (mountain(terrain, random)) continue;
                    if ((terrain & (RIVER | LAKE)) == 0 && random.nextInt(3) == 0) {
                        if (theme == 2) {
                            stroke(image, x, z, -3, 1, 1, -1, 0xb09360);
                            stroke(image, x, z, 1, -1, 4, 0, 0xb09360);
                        } else {
                            int ink = theme == 1 ? 0x83917c : 0x8c9271;
                            stroke(image, x, z, 0, -3, -2, 1, ink);
                            stroke(image, x, z, 0, -3, 2, 1, ink);
                            stroke(image, x, z, 0, 0, 0, 3, ink);
                        }
                    }
                }
            }
        for (int row = clearance; row < n - clearance; row += 8 * SYMBOL_SCALE)
            for (int col = clearance; col < n - clearance; col += 9 * SYMBOL_SCALE) {
                int x = col + SYMBOL_SCALE * random.nextInt(-2, 3), z = row + SYMBOL_SCALE * random.nextInt(-2, 3);
                int at = 2 * (z * n + x), owner = cells[at], terrain = cells[at + 1];
                if (owner < FIRST_DOMAIN || (terrain & (RIVER | LAKE)) != 0
                        || cells[at - 2 * sample] != owner || cells[at + 2 * sample] != owner
                        || cells[at - 2 * sample * n] != owner || !mountain(terrain, random)) continue;
                stroke(image, x, z, -3, 1, 0, -3, 0x746a51);
                stroke(image, x, z, 0, -3, 3, 1, 0x746a51);
                stroke(image, x, z, 0, -1, 1, 1, 0x958668);
            }
        return image;
    }

    private static boolean mountain(int terrain, Random random) {
        return (terrain & RIDGE) != 0 || ((terrain & 3) == 3 && random.nextBoolean());
    }

    private static int tint(int color, int n) {
        return 0xff000000 | ((((color >> 16) & 255) + n) << 16) | ((((color >> 8) & 255) + n) << 8) | ((color & 255) + n);
    }

    private static void stroke(NativeImage image, int x, int z, int fromX, int fromZ, int toX, int toZ, int color) {
        int startX = x + fromX * SYMBOL_SCALE, startZ = z + fromZ * SYMBOL_SCALE;
        int dx = (toX - fromX) * SYMBOL_SCALE, dz = (toZ - fromZ) * SYMBOL_SCALE;
        int count = Math.max(Math.abs(dx), Math.abs(dz));
        for (int i = 0; i <= count; i++)
            image.setPixel(startX + Math.round(dx * i / (float) count), startZ + Math.round(dz * i / (float) count), 0xff000000 | color);
    }
}
