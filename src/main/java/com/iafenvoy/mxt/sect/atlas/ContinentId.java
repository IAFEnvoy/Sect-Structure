package com.iafenvoy.mxt.sect.atlas;

import com.iafenvoy.mxt.sect.world.dimension.CultivationRealm;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmSettings;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Dimension and coordinates in the continent placement grid, independent of the player's location.
 */
public record ContinentId(int x, int z, int layout, ResourceKey<Level> dimension) {
    private static final int CURRENT_LAYOUT = 2;
    static final String LAYOUT_SUFFIX = "_plates" + CURRENT_LAYOUT;
    private static final int MAX_GRID = Math.ceilDiv(Level.MAX_LEVEL_SIZE, CultivationRealmSettings.MIN_CONTINENT_SPACING);
    private static final Codec<Integer> COORD = Codec.intRange(-MAX_GRID, MAX_GRID);
    public static final Codec<ContinentId> CODEC = RecordCodecBuilder.create(i -> i.group(
            COORD.fieldOf("x").forGetter(ContinentId::x),
            COORD.fieldOf("z").forGetter(ContinentId::z),
            Codec.intRange(0, CURRENT_LAYOUT).optionalFieldOf("layout", 0).forGetter(ContinentId::layout),
            Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(ContinentId::dimension)
    ).apply(i, ContinentId::new));
    public static final StreamCodec<ByteBuf, ContinentId> STREAM = StreamCodec.composite(
            ByteBufCodecs.INT, ContinentId::x,
            ByteBufCodecs.INT, ContinentId::z,
            ByteBufCodecs.VAR_INT, ContinentId::layout,
            ResourceKey.streamCodec(Registries.DIMENSION), ContinentId::dimension,
            ContinentId::new);

    public ContinentId(int x, int z) {
        this(x, z, CultivationRealm.DEFAULT_DIMENSION);
    }

    public ContinentId(int x, int z, int layout) {
        this(x, z, layout, CultivationRealm.DEFAULT_DIMENSION);
    }

    public ContinentId(int x, int z, ResourceKey<Level> dimension) {
        this(x, z, x == 0 && z == 0 ? 0 : CURRENT_LAYOUT, dimension);
    }

    public static ContinentId of(CultivationRealmPlan.Site site) {
        return of(site, CultivationRealm.DEFAULT_DIMENSION);
    }

    public static ContinentId of(CultivationRealmPlan.Site site, ResourceKey<Level> dimension) {
        return new ContinentId(site.gridX(), site.gridZ(), dimension);
    }

    public boolean withinWorldGrid() {
        return (this.layout == CURRENT_LAYOUT || this.x == 0 && this.z == 0)
                && Math.abs((long) this.x) <= MAX_GRID && Math.abs((long) this.z) <= MAX_GRID;
    }

    public String storageSuffix() {
        return this.layout == CURRENT_LAYOUT ? LAYOUT_SUFFIX : "";
    }
}
