package com.iafenvoy.mxt.sect.world.dimension;

import com.google.common.hash.Hashing;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.nio.charset.StandardCharsets;

/**
 * Horizontal geography. Distances are in blocks, independent of the vertical noise settings.
 */
public record CultivationRealmSettings(double continentScale, int minDomains, int maxDomains,
                                       int shallowSeaWidth, int islandShallowSeaWidth, int minOceanGap,
                                       int continentSpacing, double domainScale, double plateContinentInfluence,
                                       double plateDomainInfluence, int sectClusterMaxSize) {
    public static final int MAX_DOMAINS = 100;
    public static final int MIN_CONTINENT_SPACING = 4096;
    public static final CultivationRealmSettings DEFAULT = new CultivationRealmSettings(1, 4, 40, 896, 68, 3072, 61440, 1.30, 0.35, 0.80, 4);
    static final MapCodec<CultivationRealmSettings> CODEC = RecordCodecBuilder.<CultivationRealmSettings>mapCodec(i -> i.group(
            Codec.doubleRange(0.25, 2).optionalFieldOf("continent_scale", DEFAULT.continentScale)
                    .forGetter(CultivationRealmSettings::continentScale),
            Codec.intRange(1, MAX_DOMAINS).optionalFieldOf("min_domains", DEFAULT.minDomains)
                    .forGetter(CultivationRealmSettings::minDomains),
            Codec.intRange(1, MAX_DOMAINS).optionalFieldOf("max_domains", DEFAULT.maxDomains)
                    .forGetter(CultivationRealmSettings::maxDomains),
            Codec.intRange(1, 2048).optionalFieldOf("shallow_sea_width", DEFAULT.shallowSeaWidth)
                    .forGetter(CultivationRealmSettings::shallowSeaWidth),
            Codec.intRange(1, 256).optionalFieldOf("island_shallow_sea_width", DEFAULT.islandShallowSeaWidth)
                    .forGetter(CultivationRealmSettings::islandShallowSeaWidth),
            Codec.intRange(0, 16384).optionalFieldOf("min_ocean_gap", DEFAULT.minOceanGap)
                    .forGetter(CultivationRealmSettings::minOceanGap),
            Codec.intRange(MIN_CONTINENT_SPACING, 1048576).optionalFieldOf("continent_spacing", DEFAULT.continentSpacing)
                    .forGetter(CultivationRealmSettings::continentSpacing),
            Codec.doubleRange(0.5, 2).optionalFieldOf("domain_scale", DEFAULT.domainScale)
                    .forGetter(CultivationRealmSettings::domainScale),
            Codec.doubleRange(0, 1).optionalFieldOf("plate_continent_influence", DEFAULT.plateContinentInfluence)
                    .forGetter(CultivationRealmSettings::plateContinentInfluence),
            Codec.doubleRange(0, 1).optionalFieldOf("plate_domain_influence", DEFAULT.plateDomainInfluence)
                    .forGetter(CultivationRealmSettings::plateDomainInfluence),
            Codec.intRange(1, 16).optionalFieldOf("sect_cluster_max_size", DEFAULT.sectClusterMaxSize)
                    .forGetter(CultivationRealmSettings::sectClusterMaxSize)
    ).apply(i, CultivationRealmSettings::new)).validate(settings -> settings.minDomains <= settings.maxDomains
            ? DataResult.success(settings)
            : DataResult.error(() -> "min_domains must be less than or equal to max_domains"));

    public double landScale(int domains) {
        return this.continentScale * this.domainScale * Math.sqrt(domains / 14.0);
    }

    public String atlasCacheSuffix() {
        // Settlement density is independent of the geographical raster and bound continent identity.
        if (this.withDefaultClusterSize().equals(DEFAULT)) return "";
        String fields = Double.toHexString(this.continentScale) + "/" + this.minDomains + "/" + this.maxDomains
                + "/" + this.shallowSeaWidth + "/" + this.islandShallowSeaWidth + "/" + this.minOceanGap
                + "/" + this.continentSpacing + "/" + Double.toHexString(this.domainScale)
                + "/" + Double.toHexString(this.plateContinentInfluence) + "/" + Double.toHexString(this.plateDomainInfluence);
        return "_" + Hashing.sha256().hashString(fields, StandardCharsets.UTF_8).toString().substring(0, 24);
    }

    private CultivationRealmSettings withDefaultClusterSize() {
        return new CultivationRealmSettings(this.continentScale, this.minDomains, this.maxDomains, this.shallowSeaWidth,
                this.islandShallowSeaWidth, this.minOceanGap, this.continentSpacing, this.domainScale,
                this.plateContinentInfluence, this.plateDomainInfluence, DEFAULT.sectClusterMaxSize);
    }
}
