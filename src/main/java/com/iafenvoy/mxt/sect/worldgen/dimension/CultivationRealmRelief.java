package com.iafenvoy.mxt.sect.worldgen.dimension;

import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * Rolling foothills and eroded ridges around the planned watersheds.
 */
final class CultivationRealmRelief {
    private final SimplexNoise hills, shoulders, gullies;

    CultivationRealmRelief(long seed) {
        XoroshiroRandomSource random = new XoroshiroRandomSource(seed);
        this.hills = new SimplexNoise(random);
        this.shoulders = new SimplexNoise(random);
        this.gullies = new SimplexNoise(random);
    }

    double land(int x, int z, double ridge, double boundary, double desertWeight) {
        double broad = at(this.hills, x, z, 520);
        double warpX = 105 * at(this.shoulders, x, z, 660);
        double warpZ = 105 * at(this.gullies, x, z, 730);
        double rolling = at(this.shoulders, x + warpX, z + warpZ, 165);
        double fine = at(this.gullies, x, z, 47);
        double grain = at(this.shoulders, x, z, 19);
        double mountain = CultivationRealmPlan.smooth((ridge + boundary * .5 - 15) / 95);

        double upland = CultivationRealmPlan.smooth((at(this.hills, x + 210, z - 340, 1200) - .02) / .68);
        double foothills = upland * (22 + 16 * rolling) * (1 - .6 * mountain);
        double spur = at(this.shoulders, x + warpZ, z - warpX, 260);
        double folds = Math.abs(at(this.gullies, x - warpX, z + warpZ, 128));
        double incision = 33 * (1 - CultivationRealmPlan.smooth(folds / .48));
        double lowland = 19 + 13 * broad + 7 * rolling + (2 + 3 * upland) * fine + grain;
        double mountainDetail = mountain * (31 * spur + 10 * fine + 3 * grain - incision);
        double dunes = Math.max(0, 4.5 + 3.4 * at(this.hills, x + 24 * fine, z, 74) + 2.1 * grain);
        return Math.max(5, lowland + foothills + ridge + boundary + mountainDetail + desertWeight * dunes);
    }

    double riverBankWidth(int x, int z) {
        return 92 + 30 * at(this.shoulders, x, z, 280);
    }

    double island(int x, int z, double coast) {
        double inland = CultivationRealmPlan.smooth(coast / 82);
        return Math.max(
                0,
                Math.min(50, coast * .24)
                        + inland * (10 * at(this.hills, x, z, 115) + 3 * at(this.gullies, x, z, 34)));
    }

    double climateEdge(int x, int z) {
        return 11 * at(this.hills, x, z, 270) + 4 * at(this.gullies, x, z, 88);
    }

    private static double at(SimplexNoise noise, double x, double z, double length) {
        return noise.getValue(noise.xo + x / length, noise.yo + z / length);
    }
}
