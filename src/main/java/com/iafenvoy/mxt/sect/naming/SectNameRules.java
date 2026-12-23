package com.iafenvoy.mxt.sect.naming;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.saturn.data.naming.*;
import com.iafenvoy.saturn.data.naming.Naming.Name;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Labels use their own hash stream and never consume world generation randomness.
 */
public record SectNameRules(CompiledNamePool continent, Domains domains, CompiledNamePool sects,
                            CompiledNamePool counties, CompiledNamePool villages,
                            NameTranslations translations) {
    public static final NameFormat STANDARD = new NameFormat("{prefix} {root} {suffix}");

    // Existing SavedData and mountain pieces store the selected terms, not a seed.
    private record Legacy(Identifier prefix, Identifier root, Identifier suffix, String qualifier) {
        static final Codec<Legacy> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("prefix").forGetter(Legacy::prefix),
                Identifier.CODEC.fieldOf("root").forGetter(Legacy::root),
                Identifier.CODEC.fieldOf("suffix").forGetter(Legacy::suffix),
                Codec.STRING.optionalFieldOf("qualifier", "").forGetter(Legacy::qualifier)).apply(i, Legacy::new));
    }

    public static final Codec<Name> SAVED_NAME = Codec.withAlternative(Name.CODEC, Legacy.CODEC,
            old -> standard(old.prefix, old.root, old.suffix, old.qualifier));

    public static Name standard(Identifier prefix, Identifier root, Identifier suffix, String qualifier) {
        return new Name(Sect.id("standard"), STANDARD, Map.of("prefix", prefix, "root", root, "suffix", suffix), qualifier);
    }

    public static Name peak(Name name, boolean rootFirst) {
        return rootFirst ? name.with("prefix", name.term("root")).with("root", name.term("prefix")) : name;
    }

    private static final Identifier COUNTY = Sect.id("county"), VILLAGE = Sect.id("village");
    // Two continents can be at opposite edges of the same search area.
    private static final int CONTINENT_NAME_RADIUS = 2 * CultivationRealmPlan.CONTINENT_SEARCH_RADIUS;

    public LocalizedName present(Name name) {
        return this.translations.render(name);
    }

    public LocalizedName continent(long seed, Identifier dimension, ContinentId continentId) {
        return this.present(this.continent.draw(this.continentKey(seed, dimension, continentId)));
    }

    public LocalizedName continent(long seed, Identifier dimension, ContinentId id, CultivationRealmPlan plan) {
        long key = this.continentKey(seed, dimension, id);
        Name base = this.continent.draw(key);
        if (!this.continentNameUsed(seed, dimension, id, plan, base, true, 0)) return this.present(base);

        Name alternative = this.continent.draw(key + Naming.RETRY_SALT);
        if (!this.continentNameUsed(seed, dimension, id, plan, alternative, false, 0)
                && !this.continentNameUsed(seed, dimension, id, plan, alternative, true, Naming.RETRY_SALT))
            return this.present(alternative);

        // The grid coordinates uniquely identify qualified names. Check custom base and retry words too.
        String coordinates = id.x() + "," + id.z();
        Name qualified = base.qualify(coordinates);
        for (int number = 2; this.continentNameUsed(seed, dimension, id, plan, qualified, false, 0)
                || this.continentNameUsed(seed, dimension, id, plan, qualified, false, Naming.RETRY_SALT); number++)
            qualified = base.qualify(coordinates + "-" + number);
        return this.present(qualified);
    }

    private boolean continentNameUsed(long seed, Identifier dimension, ContinentId id, CultivationRealmPlan plan, Name name, boolean earlierOnly, long salt) {
        NameAllocator used = new Naming(this.translations).allocator(Naming.CollisionPolicy.LOCALIZED);
        used.reserve(name);
        for (int dz = -CONTINENT_NAME_RADIUS; dz <= CONTINENT_NAME_RADIUS; dz++)
            for (int dx = -CONTINENT_NAME_RADIUS; dx <= CONTINENT_NAME_RADIUS; dx++) {
                if (dx == 0 && dz == 0) continue;
                ContinentId other = new ContinentId(id.x() + dx, id.z() + dz, id.dimension());
                if (!other.withinWorldGrid() || earlierOnly && !earlier(other, id)) continue;
                Name candidate = this.continent.draw(this.continentKey(seed, dimension, other) + salt);
                if (!name.equals(candidate) && !used.occupied(candidate)) continue;
                if (plan.siteInWorld(other.x(), other.z()) != null) return true;
            }
        return false;
    }

    private static boolean earlier(ContinentId a, ContinentId b) {
        int av = a.x() * a.x() + a.z() * a.z(), bv = b.x() * b.x() + b.z() * b.z();
        if (av != bv) return av < bv;
        return a.x() == b.x() ? a.z() < b.z() : a.x() < b.x();
    }

    public List<LocalizedName> domains(long seed, Identifier dimension, ContinentId continentId, List<CultivationRealmPlan.Theme> themes) {
        long key = this.continentKey(seed, dimension, continentId) ^ 0xc6bc279692b5cc83L;
        return new Naming(this.translations).sequence(key, themes.stream().map(this.domains::pool).toList());
    }

    public LocalizedName sect(long seed, Identifier dimension, Identifier structure, int chunkX, int chunkZ) {
        return this.present(this.sects.draw(Naming.positionKey(seed, dimension, structure, chunkX, chunkZ)));
    }

    /**
     * Returns the deterministic, untranslated sect name terms used by world
     * generation. This keeps data-driven peak matching independent of the
     * client language and of resource-manager access.
     */
    public static Name drawSect(CompiledNamePool sects, long seed, Identifier dimension, Identifier structure, ChunkPos root) {
        return sects.draw(Naming.positionKey(seed, dimension, structure, root.x(), root.z()));
    }

    public LocalizedName county(long seed, Identifier dimension, ChunkPos root) {
        return this.present(this.counties.draw(Naming.positionKey(seed, dimension, COUNTY, root.x(), root.z())));
    }

    public LocalizedName village(long seed, Identifier dimension, ChunkPos root) {
        return this.present(this.villages.draw(Naming.positionKey(seed, dimension, VILLAGE, root.x(), root.z())));
    }

    /**
     * Reserves base names in a stable order before retrying conflicts. Existing assignments take
     * precedence over newly surveyed starts, even if a start's position or construction changes.
     */
    public Map<SectInfo.Id, Name> newSectNames(long seed, Identifier dimension, Map<SectInfo.Id, Name> reserved, Collection<SectInfo.Id> sites) {
        return new Naming(this.translations).assign(this.sects,
                id -> Naming.positionKey(seed, dimension, id.structure(), id.startChunk().x(), id.startChunk().z()), reserved, sites);
    }

    private long continentKey(long seed, Identifier dimension, ContinentId id) {
        return HashCommon.murmurHash3(Naming.worldKey(seed, dimension, 0xa1e3b95f4327d681L) ^ ChunkPos.pack(id.x(), id.z()));
    }

    public record Domains(CompiledNamePool temperate, CompiledNamePool frozen, CompiledNamePool desert,
                          CompiledNamePool forbidden) {
        private CompiledNamePool pool(CultivationRealmPlan.Theme theme) {
            return switch (theme) {
                case TEMPERATE -> this.temperate;
                case FROZEN -> this.frozen;
                case DESERT -> this.desert;
                case FORBIDDEN -> this.forbidden;
            };
        }
    }
}
