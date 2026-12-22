package com.iafenvoy.mxt.sect.api;

import net.minecraft.util.StringRepresentable;
import com.mojang.serialization.Codec;
import org.jspecify.annotations.NonNull;

import java.util.Locale;

public enum DomainTheme implements StringRepresentable {
    TEMPERATE, FROZEN, DESERT, FORBIDDEN;

    public static final Codec<DomainTheme> CODEC = StringRepresentable.fromValues(DomainTheme::values);

    @Override
    public @NonNull String getSerializedName() {
        return this.name().toLowerCase(Locale.ROOT);
    }
}
