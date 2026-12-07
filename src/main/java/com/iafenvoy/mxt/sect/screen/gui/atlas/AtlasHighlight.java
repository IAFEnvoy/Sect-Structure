package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;

import static com.iafenvoy.mxt.sect.world.dimension.geography.ContinentCartography.WIDTH;

/**
 * The hover mask uses the same raster as the printed borders and updates only on a change of
 * domain.
 */
final class AtlasHighlight {
    private static final int BORDER = 0xe5a85029, WASH = 0x32ffc35d;
    private final byte[] atlas;
    private final DynamicTexture texture;
    private int owner = -1;

    AtlasHighlight(byte[] atlas) {
        this.atlas = atlas;
        this.texture = new DynamicTexture("Continent domain highlight", WIDTH, WIDTH, true);
    }

    DynamicTexture texture() {
        return this.texture;
    }

    void select(int domainOwner) {
        if (this.owner == domainOwner) return;
        NativeImage image = this.texture.getPixels();
        for (int z = 0; z < WIDTH; z++)
            for (int x = 0; x < WIDTH; x++) {
                int index = 2 * (z * WIDTH + x), cell = this.atlas[index];
                if (cell == domainOwner) {
                    boolean edge =
                            x == 0
                                    || x == WIDTH - 1
                                    || z == 0
                                    || z == WIDTH - 1
                                    || this.atlas[index - 2] != cell
                                    || this.atlas[index + 2] != cell
                                    || this.atlas[index - 2 * WIDTH] != cell
                                    || this.atlas[index + 2 * WIDTH] != cell;
                    image.setPixel(x, z, edge ? BORDER : WASH);
                } else if (cell == this.owner) image.setPixel(x, z, 0);
            }
        this.owner = domainOwner;
        this.texture.upload();
    }
}
