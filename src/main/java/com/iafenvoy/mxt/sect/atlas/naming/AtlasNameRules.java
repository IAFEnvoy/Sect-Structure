package com.iafenvoy.mxt.sect.atlas.naming;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;

import java.text.Normalizer;
import java.util.*;

/**
 * Labels use their own hash stream and never consume world generation randomness.
 */
public record AtlasNameRules(Pool continent, Domains domains, Pool sects, Pool counties, Pool villages,
                             AtlasTranslations translations) {
    private static final Identifier COUNTY = Sect.id("county"), VILLAGE = Sect.id("village");
    // Two continents can be at opposite edges of the same search area.
    private static final int CONTINENT_NAME_RADIUS = 2 * CultivationRealmPlan.CONTINENT_SEARCH_RADIUS;
    private static final long RETRY_SALT = 0x9e3779b97f4a7c15L;

    public AtlasName present(Name name) {
        return this.translations.render(name);
    }

    public AtlasName continent(long seed, Identifier dimension, ContinentId continentId) {
        return this.present(this.continent.draw(this.continentKey(seed, dimension, continentId)));
    }

    public AtlasName continent(long seed, Identifier dimension, ContinentId id, CultivationRealmPlan plan) {
        long key = this.continentKey(seed, dimension, id);
        Name base = this.continent.draw(key);
        if (!this.continentNameUsed(seed, dimension, id, plan, base, true, 0)) return this.present(base);

        Name alternative = this.continent.draw(key + RETRY_SALT);
        if (!this.continentNameUsed(seed, dimension, id, plan, alternative, false, 0)
                && !this.continentNameUsed(seed, dimension, id, plan, alternative, true, RETRY_SALT))
            return this.present(alternative);

        // The grid coordinates uniquely identify qualified names. Check custom base and retry words too.
        String coordinates = id.x() + "," + id.z();
        Name qualified = this.continent.draw(key, coordinates);
        for (int number = 2; this.continentNameUsed(seed, dimension, id, plan, qualified, false, 0)
                || this.continentNameUsed(seed, dimension, id, plan, qualified, false, RETRY_SALT); number++)
            qualified = this.continent.draw(key, coordinates + "-" + number);
        return this.present(qualified);
    }

    private boolean continentNameUsed(long seed, Identifier dimension, ContinentId id, CultivationRealmPlan plan, Name name, boolean earlierOnly, long salt) {
        Set<LocalizedKey> used = new HashSet<>();
        this.reserve(name, used);
        for (int dz = -CONTINENT_NAME_RADIUS; dz <= CONTINENT_NAME_RADIUS; dz++)
            for (int dx = -CONTINENT_NAME_RADIUS; dx <= CONTINENT_NAME_RADIUS; dx++) {
                if (dx == 0 && dz == 0) continue;
                ContinentId other = new ContinentId(id.x() + dx, id.z() + dz, id.dimension());
                if (!other.withinWorldGrid() || earlierOnly && !earlier(other, id)) continue;
                Name candidate = this.continent.draw(this.continentKey(seed, dimension, other) + salt);
                if (!name.equals(candidate) && !this.used(candidate, used)) continue;
                if (plan.siteInWorld(other.x(), other.z()) != null) return true;
            }
        return false;
    }

    private static boolean earlier(ContinentId a, ContinentId b) {
        int av = a.x() * a.x() + a.z() * a.z(), bv = b.x() * b.x() + b.z() * b.z();
        if (av != bv) return av < bv;
        return a.x() == b.x() ? a.z() < b.z() : a.x() < b.x();
    }

    public List<AtlasName> domains(long seed, Identifier dimension, ContinentId continentId, List<CultivationRealmPlan.Theme> themes) {
        long key = this.continentKey(seed, dimension, continentId) ^ 0xc6bc279692b5cc83L;
        List<AtlasName> names = new ArrayList<>(themes.size());
        Set<LocalizedKey> used = new HashSet<>();
        for (int domain = 0; domain < themes.size(); domain++) {
            long domainKey = HashCommon.murmurHash3(key ^ domain);
            Pool pool = this.domains.pool(themes.get(domain));
            long candidateKey = domainKey;
            Name name = pool.draw(candidateKey);
            for (int attempt = 1; attempt <= 8 && this.used(name, used); attempt++) {
                candidateKey = domainKey + attempt * 0x9e3779b97f4a7c15L;
                name = pool.draw(candidateKey);
            }
            for (int number = domain + 1; this.used(name, used); number++)
                name = pool.draw(candidateKey, number);
            names.add(this.present(name));
            this.reserve(name, used);
        }
        return List.copyOf(names);
    }

    public AtlasName sect(long seed, Identifier dimension, Identifier structure, int chunkX, int chunkZ) {
        return this.present(this.sects.draw(sectKey(seed, dimension, structure, chunkX, chunkZ)));
    }

    /**
     * Returns the deterministic, untranslated sect name terms used by world
     * generation. This keeps data-driven peak matching independent of the
     * client language and of resource-manager access.
     */
    public static Name drawSect(Pool sects, long seed, Identifier dimension, Identifier structure, ChunkPos root) {
        return sects.draw(sectKey(seed, dimension, structure, root.x(), root.z()));
    }

    public AtlasName county(long seed, Identifier dimension, ChunkPos root) {
        return this.counties.settlement(sectKey(seed, dimension, COUNTY, root.x(), root.z()), this.translations);
    }

    public AtlasName village(long seed, Identifier dimension, ChunkPos root) {
        return this.villages.settlement(sectKey(seed, dimension, VILLAGE, root.x(), root.z()), this.translations);
    }

    /**
     * Reserves base names in a stable order before retrying conflicts. Existing assignments take
     * precedence over newly surveyed starts, even if a start's position or construction changes.
     */
    public Map<SectInfo.Id, Name> newSectNames(long seed, Identifier dimension, Map<SectInfo.Id, Name> reserved, Collection<SectInfo.Id> sites) {
        List<SectInfo.Id> missing = sites.stream().distinct().filter(id -> !reserved.containsKey(id)).sorted().toList();
        if (missing.isEmpty()) return Map.of();
        Set<LocalizedKey> used = new HashSet<>();
        for (Name name : reserved.values()) this.reserve(name, used);
        Map<SectInfo.Id, Name> result = new HashMap<>();
        List<SectInfo.Id> conflicts = new LinkedList<>();
        for (SectInfo.Id id : missing) {
            Name name = this.sects.draw(sectKey(seed, dimension, id.structure(), id.startChunk().x(), id.startChunk().z()));
            if (this.used(name, used)) conflicts.add(id);
            else {
                result.put(id, name);
                this.reserve(name, used);
            }
        }
        int qualifier = 2;
        for (SectInfo.Id id : conflicts) {
            long key = sectKey(seed, dimension, id.structure(), id.startChunk().x(), id.startChunk().z());
            Name name = this.sects.draw(key + RETRY_SALT);
            for (int attempt = 2; attempt <= 8 && this.used(name, used); attempt++)
                name = this.sects.draw(key + attempt * RETRY_SALT);
            while (this.used(name, used)) name = this.sects.draw(key, qualifier++);
            result.put(id, name);
            this.reserve(name, used);
        }
        return Map.copyOf(result);
    }

    private static long sectKey(long seed, Identifier dimension, Identifier structure, int chunkX, int chunkZ) {
        long key = worldKey(seed, dimension, 0x8d58ac26afe12e47L);
        key = HashCommon.murmurHash3(key ^ ChunkPos.pack(chunkX, chunkZ));
        return HashCommon.murmurHash3(key ^ textKey(structure));
    }

    private long continentKey(long seed, Identifier dimension, ContinentId id) {
        return HashCommon.murmurHash3(worldKey(seed, dimension, 0xa1e3b95f4327d681L) ^ ChunkPos.pack(id.x(), id.z()));
    }

    private static long worldKey(long seed, Identifier dimension, long salt) {
        // Keep the existing draw sequence when migrating the built-in pools to term IDs.
        return HashCommon.murmurHash3(seed ^ salt ^ 1L) ^ textKey(dimension);
    }

    private static long textKey(Identifier id) {
        long hash = 0xcbf29ce484222325L;
        String text = id.toString();
        for (int i = 0; i < text.length(); i++) hash = (hash ^ text.charAt(i)) * 0x100000001b3L;
        return hash;
    }

    private void reserve(Name name, Set<LocalizedKey> used) {
        for (String locale : this.translations.languages().keySet()) used.add(this.localizedKey(name, locale));
    }

    private boolean used(Name name, Set<LocalizedKey> used) {
        for (String locale : this.translations.languages().keySet())
            if (used.contains(this.localizedKey(name, locale))) return true;
        return false;
    }

    private LocalizedKey localizedKey(Name name, String locale) {
        return new LocalizedKey(locale, normalized(this.translations.render(name, locale)));
    }

    private static String normalized(String name) {
        return Normalizer.normalize(name.strip(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    public record Name(Identifier prefix, Identifier root, Identifier suffix, String qualifier) {
        public static final Codec<Name> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("prefix").forGetter(Name::prefix),
                Identifier.CODEC.fieldOf("root").forGetter(Name::root),
                Identifier.CODEC.fieldOf("suffix").forGetter(Name::suffix),
                Codec.string(0, 32).validate(text -> text.matches("[0-9,\\-]*") ? DataResult.success(text)
                        : DataResult.error(() -> "Invalid atlas name qualifier")).optionalFieldOf("qualifier", "").forGetter(Name::qualifier)
        ).apply(i, Name::new));
    }

    private record LocalizedKey(String language, String text) {
    }

    public record Title(Identifier term, int weight) {
        static final Codec<Title> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("term").forGetter(Title::term),
                Codec.intRange(1, 10_000).fieldOf("weight").forGetter(Title::weight)
        ).apply(i, Title::new));
    }

    public record Pool(List<Identifier> prefixes, List<Identifier> roots, List<Title> suffixes,
                       List<Identifier> modifiers) {
        public Pool(List<Identifier> prefixes, List<Identifier> roots, List<Title> suffixes) {
            this(prefixes, roots, suffixes, List.of());
        }

        static final int MAX_TERMS = 256, MAX_SUFFIXES = 32;
        public static final Codec<Pool> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.listOf(0, MAX_TERMS).optionalFieldOf("prefixes", List.of()).forGetter(Pool::prefixes),
                Identifier.CODEC.listOf(0, MAX_TERMS).optionalFieldOf("roots", List.of()).forGetter(Pool::roots),
                Title.CODEC.listOf(0, MAX_SUFFIXES).optionalFieldOf("suffixes", List.of()).forGetter(Pool::suffixes),
                Identifier.CODEC.listOf(0, MAX_TERMS).optionalFieldOf("modifiers", List.of()).forGetter(Pool::modifiers)
        ).apply(i, Pool::new));

        /**
         * Merges another contribution using the same first-entry-wins rules as
         * atlas name tags. This keeps the shared peak vocabulary in one pool
         * while allowing each {@code sect_peak} definition to add its own terms.
         */
        public Pool merge(Pool contribution) {
            LinkedHashSet<Identifier> mergedPrefixes = new LinkedHashSet<>(this.prefixes);
            mergedPrefixes.addAll(contribution.prefixes);
            LinkedHashSet<Identifier> mergedRoots = new LinkedHashSet<>(this.roots);
            mergedRoots.addAll(contribution.roots);
            LinkedHashMap<Identifier, Title> mergedSuffixes = new LinkedHashMap<>();
            for (Title suffix : this.suffixes) mergedSuffixes.putIfAbsent(suffix.term(), suffix);
            for (Title suffix : contribution.suffixes) mergedSuffixes.putIfAbsent(suffix.term(), suffix);
            LinkedHashSet<Identifier> mergedModifiers = new LinkedHashSet<>(this.modifiers);
            mergedModifiers.addAll(contribution.modifiers);
            return new Pool(List.copyOf(mergedPrefixes), List.copyOf(mergedRoots), List.copyOf(mergedSuffixes.values()),
                    List.copyOf(mergedModifiers));
        }

        private AtlasName settlement(long key, AtlasTranslations translations) {
            Name base = this.draw(key);
            // Keep a third of settlement names short, independently of the number of modifiers.
            if (this.modifiers.isEmpty() || index(key + 0x510e527fade682d1L, 3) == 0)
                return translations.render(base);
            return translations.render(base, Optional.of(this.modifiers.get(index(key + 0x1f83d9abfb41bd6bL, this.modifiers.size()))));
        }

        private Name draw(long key) {
            return this.draw(key, "");
        }

        /**
         * Draws a peak name with an order chosen by the caller. The order is
         * deliberately not derived from the individual peak key: a campus can
         * keep every peak in either prefix-root or root-prefix form.
         */
        public Name drawPeak(long key, boolean rootFirst) {
            Name name = this.draw(key);
            return rootFirst ? new Name(name.root, name.prefix, name.suffix, name.qualifier()) : name;
        }

        private Name draw(long key, int qualifier) {
            return this.draw(key, Integer.toString(qualifier));
        }

        private Name draw(long key, String qualifier) {
            Identifier prefix = this.prefixes.get(index(key, this.prefixes.size()));
            Identifier root = this.roots.get(index(key + RETRY_SALT, this.roots.size()));
            int total = 0;
            for (Title suffix : this.suffixes) total += suffix.weight;
            int roll = index(key + 0x3c6ef372fe94f82aL, total);
            for (Title suffix : this.suffixes) {
                roll -= suffix.weight;
                if (roll < 0) return new Name(prefix, root, suffix.term, qualifier);
            }
            throw new IllegalStateException("A naming pool must have a positive suffix weight");
        }

        private static int index(long seed, int size) {
            return (int) Long.remainderUnsigned(HashCommon.murmurHash3(seed), size);
        }
    }

    public record Domains(Pool temperate, Pool frozen, Pool desert, Pool forbidden) {
        private Pool pool(CultivationRealmPlan.Theme theme) {
            return switch (theme) {
                case TEMPERATE -> this.temperate;
                case FROZEN -> this.frozen;
                case DESERT -> this.desert;
                case FORBIDDEN -> this.forbidden;
            };
        }
    }
}
