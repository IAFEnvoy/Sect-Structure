package com.iafenvoy.mxt.sect.api;

import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Objects;

/**
 * A logical start within a save, independent of its corrected locator or current owner.
 */
public record SectSiteId(ContinentId continent, SectInfo.Id start) {
    public static final Codec<SectSiteId> CODEC = RecordCodecBuilder.create(i -> i.group(
            ContinentId.CODEC.fieldOf("continent").forGetter(SectSiteId::continent),
            SectInfo.Id.CODEC.fieldOf("start").forGetter(SectSiteId::start)
    ).apply(i, SectSiteId::new));

    public SectSiteId {
        Objects.requireNonNull(continent);
        Objects.requireNonNull(start);
    }

    public static SectSiteId of(SectInfo info) {
        return new SectSiteId(info.continent(), info.id());
    }
}
