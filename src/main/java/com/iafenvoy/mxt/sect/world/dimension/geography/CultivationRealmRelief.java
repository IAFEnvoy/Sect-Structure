package com.iafenvoy.mxt.sect.world.dimension.geography;

import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * Rolling foothills and eroded ridges around the planned watersheds.
 */
final class CultivationRealmRelief {
    private final SimplexNoise hills, shoulders, gullies, bamboo;

    CultivationRealmRelief(long seed) {
        XoroshiroRandomSource random = new XoroshiroRandomSource(seed);
        this.hills = new SimplexNoise(random);
        this.shoulders = new SimplexNoise(random);
        this.gullies = new SimplexNoise(random);
        this.bamboo = new SimplexNoise(random);
    }

    double land(int x, int z, double ridge, double boundary, double desertWeight, boolean ravines) {
        double broad = at(this.hills, x, z, 720);
        double warpX = 70 * at(this.shoulders, x, z, 660);
        double warpZ = 70 * at(this.gullies, x, z, 730);
        double rolling = at(this.shoulders, x + warpX, z + warpZ, 265);
        double fine = at(this.gullies, x, z, 84);
        double grain = at(this.shoulders, x, z, 32);
        double mountain = CultivationRealmPlan.smooth((ridge + boundary * .5 - 15) / 95);

        double upland = CultivationRealmPlan.smooth((at(this.hills, x + 210, z - 340, 1200) - .02) / .68);
        double foothills = upland * (22 + 9 * rolling) * (1 - .6 * mountain);
        double spur = at(this.shoulders, x + warpZ, z - warpX, 335);
        double folds = Math.abs(at(this.gullies, x - warpX, z + warpZ, 208));
        // Narrow ravines cut through the highland shoulders, with gentler banks toward the foothills.
        double incision = 24 * (1 - CultivationRealmPlan.smooth(folds / .48))
                + (ravines ? 25 * (1 - CultivationRealmPlan.smooth(folds / .21)) : 0);
        double lowland = 19 + 11 * broad + 4 * rolling + (1 + 2 * upland) * fine + .35 * grain;
        double mountainDetail = mountain * (28 * spur + (ravines ? 13 : 7) * fine + (ravines ? 3.5 : 1.5) * grain - incision);
        double dunes = desertWeight == 0 ? 0 : Math.max(0, 4.5 + 2.6 * at(this.hills, x + 16 * fine, z, 112) + .8 * grain);
        double rugged = lowland + foothills + ridge + boundary + mountainDetail + desertWeight * dunes;
        double basin = 1 - CultivationRealmPlan.smooth((ridge + boundary * .5 - 34) / 46);
        if (basin != 0) basin *= CultivationRealmPlan.smooth((at(this.shoulders, x - 340, z + 780, 1180) + .48) / .58);
        double plain = basin == 0 ? rugged : 20 + 4 * at(this.hills, x, z, 1600) + 1.5 * rolling + .7 * fine + .33 * ridge + .55 * boundary + desertWeight * (.8 + .55 * grain);
        // Scattered low hills have round shoulders and fade into the foot of each range.
        double hillPatch = CultivationRealmPlan.smooth((broad - .2) / .52) * (1 - mountain);
        double knoll = hillPatch == 0 ? 0 : hillPatch * 34 * CultivationRealmPlan.smooth((at(this.hills, x + warpX, z + warpZ, 340) - .08) / .7);
        return Math.max(5, rugged + (plain - rugged) * basin + knoll);
    }

    double shelf(int x, int z) {
        double banks = at(this.hills, x, z, 370);
        double swales = at(this.shoulders, x + 135 * banks, z, 140);
        double ripples = at(this.gullies, x, z + 22 * swales, 58);
        return 42 + 6 * banks + 3 * swales + 1.35 * ripples;
    }

    double abyss(int x, int z) {
        return -32 + 4 * at(this.hills, x, z, 360) + 1.2 * at(this.shoulders, x, z, 105);
    }

    double openSea(int x, int z) {
        return 11 + this.seafloor(x, z, 260);
    }

    private double seafloor(int x, int z, double scale) {
        double basin = at(this.gullies, x, z, scale * .7);
        return 5 * at(this.hills, x, z, scale) + 1.4 * at(this.shoulders, x, z, 85) - 2.5 * CultivationRealmPlan.smooth((basin + .25) / .9);
    }

    double island(int x, int z, double coast) {
        double inland = CultivationRealmPlan.smooth(coast / 82);
        return Math.max(0, Math.min(50, coast * .24) + inland * (7 * at(this.hills, x, z, 150) + 1.5 * at(this.gullies, x, z, 58)));
    }

    double climateEdge(int x, int z) {
        return 11 * at(this.hills, x, z, 270) + 4 * at(this.gullies, x, z, 88);
    }

    double frostEdge(int x, int z, double climateHeight, double frost) {
        if (frost <= 0 || frost >= 1) return frost;
        return frost + .21 * at(this.gullies, x, z, 118) + .11 * at(this.shoulders, x, z, 47)
                + Math.clamp((climateHeight - 105) / 180, -.16, .20);
    }

    boolean bambooPatch(int x, int z) {
        return at(this.bamboo, x, z, 320) > .60;
    }

    boolean forestPatch(int x, int z) {
        return at(this.shoulders, x - 1800, z + 2300, 650) + .24 * at(this.hills, x, z, 170) > -.10;
    }

    private static double at(SimplexNoise noise, double x, double z, double length) {
        return noise.getValue(noise.xo + x / length, noise.yo + z / length);
    }
}
