package com.iafenvoy.mxt.sect.registry.tag;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan.Theme;
import com.iafenvoy.mxt.sect.world.material.MaterialSet;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import org.jspecify.annotations.Nullable;

public final class SectMaterialSetTags {
    private SectMaterialSetTags() {
    }

    public enum Use {
        ROAD("road", "weathered_stone"), DOCK("dock", "spruce"), BRIDGE("bridge", "spruce");

        private final String path;
        private final String fallback;

        Use(String path, String fallback) {
            this.path = path;
            this.fallback = fallback;
        }

        public TagKey<MaterialSet> tag(@Nullable Theme theme) {
            String climate = switch (theme) {
                case FROZEN -> "frozen";
                case DESERT -> "desert";
                case TEMPERATE, FORBIDDEN -> "temperate";
                case null -> "temperate";
            };
            return TagKey.create(MaterialSet.REGISTRY, Sect.id(this.path + "/" + climate));
        }

        public Identifier fallback() {
            return Sect.id(this.fallback);
        }
    }
}
