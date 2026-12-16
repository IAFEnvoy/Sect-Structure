package com.iafenvoy.mxt.sect.registry.tag;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.world.MaterialSet;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import org.jspecify.annotations.Nullable;

public enum SectMaterialSetTags {
    ROAD("road", "weathered_stone"), DOCK("dock", "spruce"), BRIDGE("bridge", "spruce");
    private final String path;
    private final String fallback;

    SectMaterialSetTags(String path, String fallback) {
        this.path = path;
        this.fallback = fallback;
    }

    public TagKey<MaterialSet> tag(CultivationRealmPlan.@Nullable Theme theme) {
        return TagKey.create(SectResourceKeys.MATERIAL_SET, Sect.id(this.path + "/" + switch (theme) {
            case FROZEN -> "frozen";
            case DESERT -> "desert";
            case TEMPERATE, FORBIDDEN -> "temperate";
            case null -> "temperate";
        }));
    }

    public Identifier fallback() {
        return Sect.id(this.fallback);
    }
}
