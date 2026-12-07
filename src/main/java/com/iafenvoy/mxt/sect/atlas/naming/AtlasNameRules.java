package com.iafenvoy.mxt.sect.atlas.naming;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;

import java.text.Normalizer;
import java.util.*;
import java.util.function.Predicate;

/**
 * Frozen for a save. Labels use their own hash stream and never consume world generation
 * randomness.
 */
public record AtlasNameRules(int version, Pool continent, Domains domains, Pool sects, Optional<Pool> counties) {
    static final int VERSION = 1;
    private static final Identifier COUNTY = Sect.id("county");
    // Two continents can be at opposite edges of the same search area.
    private static final int CONTINENT_NAME_RADIUS = 2 * CultivationRealmPlan.CONTINENT_SEARCH_RADIUS;
    private static final long RETRY_SALT = 0x9e3779b97f4a7c15L;
    private static final Comparator<SectInfo.Id> SECT_ORDER = Comparator.comparing(SectInfo.Id::structure)
            .thenComparingInt(id -> id.startChunk().x()).thenComparingInt(id -> id.startChunk().z());

    public static final Codec<AtlasNameRules> CODEC =
            RecordCodecBuilder.create(
                    i ->
                            i.group(
                                            Codec.intRange(VERSION, VERSION)
                                                    .fieldOf("version")
                                                    .forGetter(AtlasNameRules::version),
                                            Pool.CODEC
                                                    .fieldOf("continent")
                                                    .forGetter(AtlasNameRules::continent),
                                            Domains.CODEC
                                                    .fieldOf("domains")
                                                    .forGetter(AtlasNameRules::domains),
                                            Pool.CODEC
                                                    .fieldOf("sects")
                                                    .forGetter(AtlasNameRules::sects),
                                            Pool.CODEC.optionalFieldOf("counties").forGetter(AtlasNameRules::counties))
                                    .apply(i, AtlasNameRules::new));

    public AtlasNameRules(int version, Pool continent, Domains domains, Pool sects) {
        this(version, continent, domains, sects, Optional.empty());
    }

    public record Title(AtlasName name, int weight) {
        static final Codec<Title> CODEC =
                RecordCodecBuilder.create(
                        i ->
                                i.group(
                                                AtlasName.TERM_CODEC
                                                        .fieldOf("name")
                                                        .forGetter(Title::name),
                                                Codec.intRange(1, 10_000)
                                                        .fieldOf("weight")
                                                        .forGetter(Title::weight))
                                        .apply(i, Title::new));
    }

    public record Pool(List<AtlasName> prefixes, List<AtlasName> roots, List<Title> suffixes) {
        static final int MAX_TERMS = 256, MAX_SUFFIXES = 32;
        static final Codec<Pool> CODEC =
                RecordCodecBuilder.create(
                        i ->
                                i.group(
                                                AtlasName.TERM_CODEC
                                                        .listOf(1, MAX_TERMS)
                                                        .fieldOf("prefixes")
                                                        .forGetter(Pool::prefixes),
                                                AtlasName.TERM_CODEC
                                                        .listOf(1, MAX_TERMS)
                                                        .fieldOf("roots")
                                                        .forGetter(Pool::roots),
                                                Title.CODEC
                                                        .listOf(1, MAX_SUFFIXES)
                                                        .fieldOf("suffixes")
                                                        .forGetter(Pool::suffixes))
                                        .apply(i, Pool::new));

        public Pool {
            prefixes = List.copyOf(prefixes);
            roots = List.copyOf(roots);
            suffixes = List.copyOf(suffixes);
        }

        private AtlasName draw(long key) {
            return this.draw(key, "");
        }

        private AtlasName draw(long key, int qualifier) {
            return this.draw(key, Integer.toString(qualifier));
        }

        private AtlasName draw(long key, String qualifier) {
            AtlasName prefix = this.prefixes.get(index(key, this.prefixes.size()));
            AtlasName root = this.roots.get(index(key + 0x9e3779b97f4a7c15L, this.roots.size()));
            int total = 0;
            for (Title suffix : this.suffixes) total += suffix.weight;
            int roll = index(key + 0x3c6ef372fe94f82aL, total);
            for (Title suffix : this.suffixes) {
                roll -= suffix.weight;
                if (roll < 0) {
                    AtlasName title = suffix.name;
                    String zh = prefix.zh() + root.zh();
                    String en = prefix.en() + " " + root.en() + " " + title.en();
                    return qualifier.isEmpty()
                            ? new AtlasName(zh + title.zh(), en)
                            : new AtlasName(
                            zh + "·" + qualifier + title.zh(), en + " (" + qualifier + ")");
                }
            }
            throw new IllegalStateException("A naming pool must have a positive suffix weight");
        }

        private Pool withGeographicSuffixes(Predicate<AtlasName> valid, AtlasName fallback) {
            if (this.suffixes.stream().allMatch(title -> valid.test(title.name))) return this;
            return new Pool(
                    this.prefixes,
                    this.roots,
                    this.suffixes.stream()
                            .map(
                                    title ->
                                            valid.test(title.name)
                                                    ? title
                                                    : new Title(fallback, title.weight))
                            .toList());
        }

        private static int index(long seed, int size) {
            return (int) Long.remainderUnsigned(HashCommon.murmurHash3(seed), size);
        }
    }

    public record Domains(Pool temperate, Pool frozen, Pool desert, Pool forbidden) {
        private static final Codec<Domains> CODEC = Codec.withAlternative(codec("forbidden"), codec("blazing_forbidden"));

        private static Codec<Domains> codec(String forbiddenField) {
            return RecordCodecBuilder.create(i -> i.group(
                    Pool.CODEC.fieldOf("temperate").forGetter(Domains::temperate),
                    Pool.CODEC.fieldOf("frozen").forGetter(Domains::frozen),
                    Pool.CODEC.fieldOf("desert").forGetter(Domains::desert),
                    Pool.CODEC.fieldOf(forbiddenField).forGetter(Domains::forbidden)
            ).apply(i, Domains::new));
        }

        private Pool pool(CultivationRealmPlan.Theme theme) {
            return switch (theme) {
                case TEMPERATE -> this.temperate;
                case FROZEN -> this.frozen;
                case DESERT -> this.desert;
                case FORBIDDEN -> this.forbidden;
            };
        }
    }

    public AtlasName continent(long seed, Identifier dimension, ContinentId continentId) {
        return this.continent.draw(this.continentKey(seed, dimension, continentId));
    }

    public AtlasName continent(long seed, Identifier dimension, ContinentId id, CultivationRealmPlan plan) {
        long key = this.continentKey(seed, dimension, id);
        AtlasName base = this.continent.draw(key);
        if (!this.continentNameUsed(seed, dimension, id, plan, base, true, 0)) return base;

        AtlasName alternative = this.continent.draw(key + RETRY_SALT);
        if (!this.continentNameUsed(seed, dimension, id, plan, alternative, false, 0)
                && !this.continentNameUsed(seed, dimension, id, plan, alternative, true, RETRY_SALT))
            return alternative;

        // The grid coordinates uniquely identify qualified names. Check custom base and retry words too.
        String coordinates = id.x() + "," + id.z();
        AtlasName qualified = this.continent.draw(key, coordinates);
        for (int number = 2; this.continentNameUsed(seed, dimension, id, plan, qualified, false, 0)
                || this.continentNameUsed(seed, dimension, id, plan, qualified, false, RETRY_SALT); number++)
            qualified = this.continent.draw(key, coordinates + "-" + number);
        return qualified;
    }

    private boolean continentNameUsed(long seed, Identifier dimension, ContinentId id, CultivationRealmPlan plan,
                                      AtlasName name, boolean earlierOnly, long salt) {
        String zh = normalized(name.zh()), en = normalized(name.en());
        for (int dz = -CONTINENT_NAME_RADIUS; dz <= CONTINENT_NAME_RADIUS; dz++)
            for (int dx = -CONTINENT_NAME_RADIUS; dx <= CONTINENT_NAME_RADIUS; dx++) {
                if (dx == 0 && dz == 0) continue;
                ContinentId other = new ContinentId(id.x() + dx, id.z() + dz);
                if (!other.withinWorldGrid() || earlierOnly && !earlier(other, id)) continue;
                AtlasName candidate = this.continent.draw(this.continentKey(seed, dimension, other) + salt);
                if (!zh.equals(normalized(candidate.zh())) && !en.equals(normalized(candidate.en()))) continue;
                if (plan.siteInWorld(other.x(), other.z()) != null) return true;
            }
        return false;
    }

    private static boolean earlier(ContinentId a, ContinentId b) {
        int av = a.x() * a.x() + a.z() * a.z(), bv = b.x() * b.x() + b.z() * b.z();
        if (av != bv) return av < bv;
        return a.x() == b.x() ? a.z() < b.z() : a.x() < b.x();
    }

    AtlasNameRules withGeographicSuffixes() {
        Pool continentPool =
                this.continent.withGeographicSuffixes(
                        name -> name.zh().equals("大陆") && !name.en().equals("Mainland"),
                        new AtlasName("大陆", "Continent"));
        Predicate<AtlasName> regular = name -> name.zh().equals("州") || name.zh().equals("域");
        AtlasName realm = new AtlasName("域", "Realm");
        Domains domainPools =
                new Domains(
                        this.domains.temperate.withGeographicSuffixes(regular, realm),
                        this.domains.frozen.withGeographicSuffixes(regular, realm),
                        this.domains.desert.withGeographicSuffixes(regular, realm),
                        this.domains.forbidden.withGeographicSuffixes(
                                name -> name.zh().equals("禁地"),
                                new AtlasName("禁地", "Forbidden Land")));
        if (continentPool == this.continent && domainPools.equals(this.domains)) return this;
        return new AtlasNameRules(this.version, continentPool, domainPools, this.sects, this.counties);
    }

    public List<AtlasName> domains(
            long seed,
            Identifier dimension,
            ContinentId continentId,
            List<CultivationRealmPlan.Theme> themes) {
        long key = this.continentKey(seed, dimension, continentId) ^ 0xc6bc279692b5cc83L;
        ArrayList<AtlasName> names = new ArrayList<>(themes.size());
        HashSet<String> chinese = new HashSet<>();
        HashSet<String> english = new HashSet<>();
        for (int domain = 0; domain < themes.size(); domain++) {
            long domainKey = HashCommon.murmurHash3(key ^ domain);
            Pool pool = this.domains.pool(themes.get(domain));
            long candidateKey = domainKey;
            AtlasName name = pool.draw(candidateKey);
            for (int attempt = 1; attempt <= 8 && used(name, chinese, english); attempt++) {
                candidateKey = domainKey + attempt * 0x9e3779b97f4a7c15L;
                name = pool.draw(candidateKey);
            }
            for (int number = domain + 1; used(name, chinese, english); number++)
                name = pool.draw(candidateKey, number);
            names.add(name);
            chinese.add(normalized(name.zh()));
            english.add(normalized(name.en()));
        }
        return List.copyOf(names);
    }

    public AtlasName sect(
            long seed, Identifier dimension, Identifier structure, int chunkX, int chunkZ) {
        return this.sects.draw(this.sectKey(seed, dimension, structure, chunkX, chunkZ));
    }

    public AtlasName county(long seed, Identifier dimension, ChunkPos root) {
        return this.counties.orElseThrow().draw(this.sectKey(seed, dimension, COUNTY, root.x(), root.z()));
    }

    /**
     * Reserves base names in a stable order before retrying conflicts. Existing assignments take
     * precedence over newly surveyed starts, even if a start's position or construction changes.
     */
    public Map<SectInfo.Id, AtlasName> newSectNames(long seed, Identifier dimension,
                                                    Map<SectInfo.Id, AtlasName> reserved, Collection<SectInfo.Id> sites) {
        List<SectInfo.Id> missing = sites.stream().distinct().filter(id -> !reserved.containsKey(id)).sorted(SECT_ORDER).toList();
        if (missing.isEmpty()) return Map.of();
        HashSet<String> chinese = new HashSet<>();
        HashSet<String> english = new HashSet<>();
        for (AtlasName name : reserved.values()) {
            chinese.add(normalized(name.zh()));
            english.add(normalized(name.en()));
        }
        HashMap<SectInfo.Id, AtlasName> result = new HashMap<>();
        ArrayList<SectInfo.Id> conflicts = new ArrayList<>();
        for (SectInfo.Id id : missing) {
            AtlasName name = this.sect(seed, dimension, id.structure(), id.startChunk().x(), id.startChunk().z());
            if (used(name, chinese, english)) conflicts.add(id);
            else {
                result.put(id, name);
                chinese.add(normalized(name.zh()));
                english.add(normalized(name.en()));
            }
        }
        int qualifier = 2;
        for (SectInfo.Id id : conflicts) {
            long key = this.sectKey(seed, dimension, id.structure(), id.startChunk().x(), id.startChunk().z());
            AtlasName name = this.sects.draw(key + RETRY_SALT);
            for (int attempt = 2; attempt <= 8 && used(name, chinese, english); attempt++)
                name = this.sects.draw(key + attempt * RETRY_SALT);
            while (used(name, chinese, english)) name = this.sects.draw(key, qualifier++);
            result.put(id, name);
            chinese.add(normalized(name.zh()));
            english.add(normalized(name.en()));
        }
        return Map.copyOf(result);
    }

    private long sectKey(long seed, Identifier dimension, Identifier structure, int chunkX, int chunkZ) {
        long key = this.worldKey(seed, dimension, 0x8d58ac26afe12e47L);
        key = HashCommon.murmurHash3(key ^ ChunkPos.pack(chunkX, chunkZ));
        return HashCommon.murmurHash3(key ^ textKey(structure));
    }

    private long continentKey(long seed, Identifier dimension, ContinentId id) {
        return HashCommon.murmurHash3(
                this.worldKey(seed, dimension, 0xa1e3b95f4327d681L) ^ ChunkPos.pack(id.x(), id.z()));
    }

    private long worldKey(long seed, Identifier dimension, long salt) {
        return HashCommon.murmurHash3(seed ^ salt ^ this.version) ^ textKey(dimension);
    }

    private static long textKey(Identifier id) {
        long hash = 0xcbf29ce484222325L;
        String text = id.toString();
        for (int i = 0; i < text.length(); i++) hash = (hash ^ text.charAt(i)) * 0x100000001b3L;
        return hash;
    }

    private static boolean used(AtlasName name, Set<String> chinese, Set<String> english) {
        return chinese.contains(normalized(name.zh())) || english.contains(normalized(name.en()));
    }

    private static String normalized(String name) {
        return Normalizer.normalize(name.strip(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }
}
