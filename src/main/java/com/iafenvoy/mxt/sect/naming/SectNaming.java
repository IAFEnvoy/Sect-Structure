package com.iafenvoy.mxt.sect.naming;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.saturn.data.naming.LocalizedName;
import com.iafenvoy.saturn.data.naming.NamePool;
import com.iafenvoy.saturn.data.naming.NamingSnapshot;
import com.iafenvoy.saturn.registry.SaturnResourceKeys;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.List;
import java.util.stream.Stream;

/**
 * The active data-pack rules and their derived name cache.
 */
public final class SectNaming {
    private static final Cache<MinecraftServer, SectNaming> SERVERS = CacheBuilder.newBuilder().weakKeys().build();

    private record ContinentKey(long seed, Identifier dimension, ContinentId id, String settings) {
    }

    private final Cache<ContinentKey, LocalizedName> continents = CacheBuilder.newBuilder().maximumSize(2048).build();

    private record DomainKey(long seed, ContinentId id, List<CultivationRealmPlan.Theme> themes) {
    }

    private final Cache<DomainKey, List<LocalizedName>> domains = CacheBuilder.newBuilder().maximumSize(128).build();
    private final ResourceManager resources;
    private final SectNameRules rules;

    private SectNaming(ResourceManager resources, SectNameRules rules) {
        this.resources = resources;
        this.rules = rules;
    }

    public static SectNaming get(ServerLevel level) {
        MinecraftServer server = level.getServer();
        ResourceManager resources = server.getResourceManager();
        SectNaming current = SERVERS.getIfPresent(server);
        if (current != null && current.resources == resources) return current;
        SectNaming updated = new SectNaming(resources, read(level, resources));
        SERVERS.put(server, updated);
        return updated;
    }

    public static void invalidate(ServerLevel level) {
        SERVERS.invalidate(level.getServer());
    }

    public List<LocalizedName> domains(long seed, ContinentId id, List<CultivationRealmPlan.Theme> themes) {
        return this.domains.asMap().computeIfAbsent(new DomainKey(seed, id, List.copyOf(themes)),
                key -> List.copyOf(this.rules.domains(seed, id.dimension().identifier(), id, key.themes())));
    }

    public SectNameRules rules() {
        return this.rules;
    }

    public LocalizedName continent(long seed, Identifier dimension, ContinentId id, CultivationRealmPlan plan) {
        ContinentKey key = new ContinentKey(seed, dimension, id, plan.atlasCacheSuffix());
        return this.continents.asMap().computeIfAbsent(key, ignored -> this.rules.continent(seed, dimension, id, plan));
    }

    private static SectNameRules read(ServerLevel level, ResourceManager resources) {
        Registry<NamePool> pools = level.registryAccess().lookupOrThrow(SaturnResourceKeys.NAME_POOL);
        NamingSnapshot snapshot = NamingSnapshot.capture(pools, resources, List.of(), Stream.of("continent", "domains/temperate", "domains/frozen", "domains/desert", "domains/forbidden", "sects", "counties", "villages").map(Sect::id).toList());
        SectNameRules.Domains domains = new SectNameRules.Domains(snapshot.pool(Sect.id("domains/temperate")), snapshot.pool(Sect.id("domains/frozen")), snapshot.pool(Sect.id("domains/desert")), snapshot.pool(Sect.id("domains/forbidden")));
        return new SectNameRules(snapshot.pool(Sect.id("continent")), domains, snapshot.pool(Sect.id("sects")), snapshot.pool(Sect.id("counties")), snapshot.pool(Sect.id("villages")), snapshot.translations());
    }
}
