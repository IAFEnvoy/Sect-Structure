package com.iafenvoy.mxt.sect.screen.gui.atlas;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;

import static com.iafenvoy.mxt.sect.world.dimension.geography.ContinentCartography.WIDTH;

/**
 * The wash marks the hovered domain and updates only on a change of domain.
 */
final class AtlasHighlight {
    private static final int WASH = 0x32ffc35d;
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
                if (cell == domainOwner) image.setPixel(x, z, WASH);
                else if (cell == this.owner) image.setPixel(x, z, 0);
            }
        this.owner = domainOwner;
        this.texture.upload();
    }
}
