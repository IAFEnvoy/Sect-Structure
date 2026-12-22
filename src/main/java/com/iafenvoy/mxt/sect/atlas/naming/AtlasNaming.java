package com.iafenvoy.mxt.sect.atlas.naming;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Pool;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNameRules.Title;
import com.iafenvoy.mxt.sect.registry.SectResourceKeys;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;

import java.util.*;

/**
 * The active data-pack rules and their derived name cache.
 */
public final class AtlasNaming {
    private static final Cache<MinecraftServer, AtlasNaming> SERVERS = CacheBuilder.newBuilder().weakKeys().build();
    private record ContinentKey(long seed, Identifier dimension, ContinentId id, String settings) {}
    private final Cache<ContinentKey, AtlasName> continents = CacheBuilder.newBuilder().maximumSize(2048).build();
    private record DomainKey(long seed, ContinentId id, List<CultivationRealmPlan.Theme> themes) {}
    private final Cache<DomainKey, List<AtlasName>> domains = CacheBuilder.newBuilder().maximumSize(128).build();
    private final ResourceManager resources;
    private final AtlasNameRules rules;

    private AtlasNaming(ResourceManager resources, AtlasNameRules rules) {
        this.resources = resources;
        this.rules = rules;
    }

    public static AtlasNaming get(ServerLevel level) {
        MinecraftServer server = level.getServer();
        ResourceManager resources = server.getResourceManager();
        AtlasNaming current = SERVERS.getIfPresent(server);
        if (current != null && current.resources == resources) return current;
        AtlasNaming updated = new AtlasNaming(resources, read(level, resources));
        SERVERS.put(server, updated);
        return updated;
    }

    public static void invalidate(ServerLevel level) {
        SERVERS.invalidate(level.getServer());
    }

    public List<AtlasName> domains(long seed, ContinentId id, List<CultivationRealmPlan.Theme> themes) {
        return this.domains.asMap().computeIfAbsent(new DomainKey(seed, id, List.copyOf(themes)),
                key -> List.copyOf(this.rules.domains(seed, id.dimension().identifier(), id, key.themes())));
    }

    public AtlasNameRules rules() {
        return this.rules;
    }

    public AtlasName continent(long seed, Identifier dimension, ContinentId id, CultivationRealmPlan plan) {
        ContinentKey key = new ContinentKey(seed, dimension, id, plan.atlasCacheSuffix());
        return this.continents.asMap().computeIfAbsent(key, ignored -> this.rules.continent(seed, dimension, id, plan));
    }

    private static AtlasNameRules read(ServerLevel level, ResourceManager resources) {
        Registry<Pool> pools = level.registryAccess().lookupOrThrow(SectResourceKeys.ATLAS_NAME_POOL);
        Pool continent = readPool(pools, "continent");
        AtlasNameRules.Domains domains = new AtlasNameRules.Domains(readPool(pools, "domains/temperate"), readPool(pools, "domains/frozen"), readPool(pools, "domains/desert"), readPool(pools, "domains/forbidden"));
        return new AtlasNameRules(continent, domains, readPool(pools, "sects"), readPool(pools, "counties"), readPool(pools, "villages"), AtlasTranslations.read(resources));
    }

    public static Pool readPool(Registry<Pool> registry, String name) {
        TagKey<Pool> tag = TagKey.create(SectResourceKeys.ATLAS_NAME_POOL, Sect.id(name));
        Set<Identifier> prefixes = new LinkedHashSet<>(), roots = new LinkedHashSet<>(), modifiers = new LinkedHashSet<>();
        Map<Identifier, Title> suffixes = new LinkedHashMap<>();
        for (Holder<Pool> entry : registry.getOrThrow(tag)) {
            Pool pool = entry.value();
            prefixes.addAll(pool.prefixes());
            roots.addAll(pool.roots());
            modifiers.addAll(pool.modifiers());
            for (Title suffix : pool.suffixes()) suffixes.putIfAbsent(suffix.term(), suffix);
        }
        if (prefixes.isEmpty() || roots.isEmpty() || suffixes.isEmpty())
            throw new IllegalStateException("Atlas name tag " + tag.location() + " must supply prefixes, roots and suffixes");
        if (prefixes.size() > Pool.MAX_TERMS || roots.size() > Pool.MAX_TERMS || modifiers.size() > Pool.MAX_TERMS
                || suffixes.size() > Pool.MAX_SUFFIXES)
            throw new IllegalStateException("Atlas name tag " + tag.location() + " exceeds its vocabulary limits");
        return new Pool(List.copyOf(prefixes), List.copyOf(roots), List.copyOf(suffixes.values()), List.copyOf(modifiers));
    }

    /**
     * Reads one concrete atlas vocabulary entry rather than a contribution tag.
     */
    public static Pool readPoolEntry(Registry<Pool> registry, String name) {
        ResourceKey<Pool> key = ResourceKey.create(SectResourceKeys.ATLAS_NAME_POOL, Sect.id(name));
        return registry.get(key).orElseThrow(() -> new IllegalStateException("Missing atlas name pool " + name)).value();
    }
}
