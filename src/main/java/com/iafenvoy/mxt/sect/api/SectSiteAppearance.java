package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.Identifier;

import java.util.Objects;
import java.util.Optional;

/** Live presentation, not a request to modify existing blocks. */
public record SectSiteAppearance(SectSiteState state, Optional<AtlasName> displayName,
                                 Optional<Identifier> appearanceProfile, long decorationSeed) {
    public static final SectSiteAppearance DEFAULT = new SectSiteAppearance(SectSiteState.DEFAULT,
            Optional.empty(), Optional.empty(), 0);

    public SectSiteAppearance {
        Objects.requireNonNull(state);
        Objects.requireNonNull(displayName);
        Objects.requireNonNull(appearanceProfile);
        displayName.ifPresent(name -> {
            if (AtlasName.CODEC.encodeStart(JsonOps.INSTANCE, name).error().isPresent())
                throw new IllegalArgumentException("Invalid atlas display name");
        });
    }
}
