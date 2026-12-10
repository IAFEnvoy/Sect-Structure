package com.iafenvoy.mxt.sect;

import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.config.AtlasDisplaySettings;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;

@Mod(value = Sect.MOD_ID, dist = Dist.CLIENT)
public final class SectClient {
    public SectClient(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, AtlasDisplaySettings.SPEC);
        AtlasName.setDisplayLanguage(() -> Minecraft.getInstance().getLanguageManager().getSelected());
    }
}
