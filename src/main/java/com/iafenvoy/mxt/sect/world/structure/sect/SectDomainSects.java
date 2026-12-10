package com.iafenvoy.mxt.sect.world.structure.sect;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast.Candidate;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.CancellationException;

/**
 * Allocates campus starts from the placement grid before any chunks are generated.
 */
final class SectDomainSects {
    private record Key(long seed, CultivationRealmPlan.Site site, CultivationRealmBiomeSource biomes) {
    }

    private record Ranked(Candidate candidate, double score) implements Comparable<Ranked> {
        @Override
        public int compareTo(Ranked other) {
            int order = Double.compare(this.score, other.score);
            if (order != 0) return order;
            ChunkPos root = this.candidate.root(), otherRoot = other.candidate.root();
            order = Integer.compare(root.x(), otherRoot.x());
            return order != 0 ? order : Integer.compare(root.z(), otherRoot.z());
        }
    }

    private final List<SectPlacementLinks.Link> grids;
    private final Cache<Key, Map<ChunkPos, Candidate>> selections = CacheBuilder.newBuilder().maximumSize(64).build();

    SectDomainSects(List<SectPlacementLinks.Link> grids) {
        this.grids = grids.stream().filter(link -> tier(link.primaryKey().identifier()) != null).toList();
    }

    static @Nullable Tier tier(Identifier id) {
        if (id.equals(Tier.LARGE.structure())) return Tier.LARGE;
        if (id.equals(Tier.ENORMOUS.structure())) return Tier.ENORMOUS;
        return null;
    }

    @Nullable Candidate at(long seed, CultivationRealmPlan plan, CultivationRealmBiomeSource biomes, ChunkPos root) {
        CultivationRealmPlan.Site site = plan.siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
        return site == null ? null : this.select(seed, plan, biomes, site).get(root);
    }

    Map<ChunkPos, Candidate> select(long seed, CultivationRealmPlan plan, CultivationRealmBiomeSource biomes,
                                    CultivationRealmPlan.Site site) {
        return this.selections.asMap().computeIfAbsent(new Key(seed, site, biomes), ignored -> this.allocate(seed, plan, biomes, site));
    }

    private Map<ChunkPos, Candidate> allocate(long seed, CultivationRealmPlan plan, CultivationRealmBiomeSource biomes,
                                              CultivationRealmPlan.Site site) {
        Map<Integer, List<Ranked>> large = new HashMap<>();
        Map<Integer, Ranked> enormous = new HashMap<>();
        int minX = SectionPos.blockToSectionCoord((int) site.centerX() - site.reach());
        int minZ = SectionPos.blockToSectionCoord((int) site.centerZ() - site.reach());
        int maxX = SectionPos.blockToSectionCoord((int) site.centerX() + site.reach());
        int maxZ = SectionPos.blockToSectionCoord((int) site.centerZ() + site.reach());
        for (SectPlacementLinks.Link link : this.grids) {
            Tier tier = tier(link.primaryKey().identifier());
            CultivationSiting siting = link.primary().siting();
            for (ChunkPos root : link.rootsIn(seed, minX, minZ, maxX, maxZ, _ -> true)) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                int x = root.getMiddleBlockX(), z = root.getMiddleBlockZ();
                int margin = Level.MAX_LEVEL_SIZE - 16;
                if (Math.abs(x) >= margin || Math.abs(z) >= margin) continue;
                CultivationRealmPlan.Column column = plan.sample(x, z);
                if (column.domain() < 0 || !site.equals(column.continent()) || column.waterLevel() > 0 || column.floor() < CultivationRealmPlan.SEA
                        || !link.primary().biomes().contains(biomes.biomeForZone(column.zone()))) continue;
                double chance = siting.chance(root, plan);
                double roll = CultivationSiting.roll(seed, root);
                if (chance <= 0 || tier == Tier.ENORMOUS && roll >= chance
                        || !SectForecast.plausibleTerrain(plan, x, z, column.floor())) continue;

                // A score below one passed the original roll. Use other suitable large sites to fill the quota.
                Ranked ranked = new Ranked(new Candidate(tier, root, new BlockPos(x, (int) Math.ceil(column.floor()), z)), roll / chance);
                if (tier == Tier.ENORMOUS)
                    enormous.merge(column.domain(), ranked, (first, next) -> first.compareTo(next) <= 0 ? first : next);
                else large.computeIfAbsent(column.domain(), ignored -> new ArrayList<>()).add(ranked);
            }
        }

        Map<ChunkPos, Candidate> selected = new HashMap<>();
        for (Ranked entry : enormous.values()) selected.put(entry.candidate.root(), entry.candidate);
        long continentSeed = seed ^ HashCommon.murmurHash3(ChunkPos.pack(site.gridX(), site.gridZ()));
        large.forEach((domain, options) -> {
            if (enormous.containsKey(domain) || options.size() < 2) return;
            int quota = 2 + Math.floorMod(HashCommon.murmurHash3(continentSeed ^ domain ^ 0x482338602d76903bL), 3);
            Collections.sort(options);
            for (int i = 0; i < Math.min(quota, options.size()); i++) {
                Candidate candidate = options.get(i).candidate;
                selected.put(candidate.root(), candidate);
            }
        });
        selected.keySet().removeIf(root -> !CultivationSiting.permitsNaturalStructure(seed, root, plan));
        return Map.copyOf(selected);
    }
}
