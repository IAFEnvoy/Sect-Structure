package com.iafenvoy.mxt.sect.world.structure.sect;

import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.structure.PlanningCache;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast.Candidate;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.ints.Int2ObjectAVLTreeMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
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
    private static final int CAMPUS_GAP = 64;

    private final List<SectPlacementLinks.Link> grids;
    private final PlanningCache<Key, Map<ChunkPos, Candidate>> selections = new PlanningCache<>(64);

    SectDomainSects(List<SectPlacementLinks.Link> grids) {
        this.grids = grids.stream().filter(link -> tier(link.primaryKey().identifier()) != null).toList();
    }

    //FIXME
    static @Nullable Tier tier(Identifier id) {
        if (id.equals(Tier.LARGE.structure())) return Tier.LARGE;
        if (id.equals(Tier.ENORMOUS.structure())) return Tier.ENORMOUS;
        return null;
    }

    @Nullable Candidate at(long seed, CultivationRealmPlan plan, CultivationRealmBiomeSource biomes, ChunkPos root) {
        CultivationRealmPlan.Site site = plan.siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
        return site == null ? null : this.select(seed, plan, biomes, site).get(root);
    }

    Map<ChunkPos, Candidate> select(long seed, CultivationRealmPlan plan, CultivationRealmBiomeSource biomes, CultivationRealmPlan.Site site) {
        return this.selections.computeIfAbsent(new Key(seed, site, biomes), ignored -> this.allocate(seed, plan, biomes, site));
    }

    private Map<ChunkPos, Candidate> allocate(long seed, CultivationRealmPlan plan, CultivationRealmBiomeSource biomes, CultivationRealmPlan.Site site) {
        Int2ObjectMap<DomainOptions> domains = new Int2ObjectAVLTreeMap<>();
        int minX = SectionPos.blockToSectionCoord((int) site.centerX() - site.reach());
        int minZ = SectionPos.blockToSectionCoord((int) site.centerZ() - site.reach());
        int maxX = SectionPos.blockToSectionCoord((int) site.centerX() + site.reach());
        int maxZ = SectionPos.blockToSectionCoord((int) site.centerZ() + site.reach());
        for (SectPlacementLinks.Link link : this.grids) {
            Tier tier = tier(link.primaryKey().identifier());
            CultivationSiting siting = link.primary().siting();
            for (ChunkPos root : link.rootsIn(seed, minX, minZ, maxX, maxZ, _ -> true)) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                WorldgenPriority.checkpoint();
                int x = root.getMiddleBlockX(), z = root.getMiddleBlockZ();
                int margin = Level.MAX_LEVEL_SIZE - 16;
                if (Math.abs(x) >= margin || Math.abs(z) >= margin) continue;
                CultivationRealmPlan.Column column = plan.sample(x, z);
                if (column.domain() < 0 || !site.equals(column.continent()) || column.waterLevel() > 0 || column.floor() < CultivationRealmPlan.SEA || !link.primary().biomes().contains(biomes.biomeForZone(column.zone())))
                    continue;
                double chance = siting.chance(root, plan, column);
                double roll = CultivationSiting.roll(seed, root);
                if (chance <= 0 || tier == Tier.ENORMOUS && roll >= chance
                        || tier == Tier.LARGE && roll >= Math.max(chance, .18)
                        || !SectForecast.plausibleTerrain(plan, x, z, column.floor())
                        || !CultivationSiting.permitsNaturalStructure(seed, root, column.theme())) continue;

                Candidate candidate = new Candidate(tier, root, new BlockPos(x, (int) Math.ceil(column.floor()), z));
                domains.computeIfAbsent(column.domain(), _ -> new DomainOptions()).add(new Ranked(candidate, roll / chance, link.reach()));
            }
        }

        long continentSeed = seed ^ HashCommon.murmurHash3(ChunkPos.pack(site.gridX(), site.gridZ()));
        List<Int2ObjectMap.Entry<DomainOptions>> ordered = domains.int2ObjectEntrySet().stream()
                .sorted(Comparator.comparingLong(entry -> HashCommon.murmurHash3(continentSeed ^ entry.getIntKey())))
                .toList();
        Map<ChunkPos, Ranked> selected = new HashMap<>();
        Set<Integer> flagships = new HashSet<>();
        for (Int2ObjectMap.Entry<DomainOptions> entry : ordered) {
            DomainOptions options = entry.getValue();
            if (reserve(selected, options.enormous, 1)) flagships.add(entry.getIntKey());
        }
        for (Int2ObjectMap.Entry<DomainOptions> entry : ordered) {
            int domain = entry.getIntKey();
            DomainOptions options = entry.getValue();
            if (flagships.contains(domain)) {
                reserve(selected, options.large, 1);
            } else {
                int quota = 2 + Math.floorMod(HashCommon.murmurHash3(continentSeed ^ domain ^ 0x482338602d76903bL), 3);
                reserve(selected, options.large, quota);
            }
        }
        Map<ChunkPos, Candidate> roots = new HashMap<>();
        selected.forEach((root, ranked) -> roots.put(root, ranked.candidate));
        return Map.copyOf(roots);
    }

    private static boolean reserve(Map<ChunkPos, Ranked> selected, List<Ranked> options, int limit) {
        Collections.sort(options);
        int remaining = limit;
        for (Ranked option : options) {
            BlockPos center = option.candidate.position().atY(0);
            boolean overlaps = selected.values().stream().anyMatch(other -> {
                double gap = option.reach + other.reach + CAMPUS_GAP;
                return other.candidate.position().atY(0).distSqr(center) < gap * gap;
            });
            if (overlaps || selected.putIfAbsent(option.candidate.root(), option) != null) continue;
            if (--remaining == 0) break;
        }
        return remaining < limit;
    }

    private record Key(long seed, CultivationRealmPlan.Site site, CultivationRealmBiomeSource biomes) {
    }

    private record Ranked(Candidate candidate, double score, int reach) implements Comparable<Ranked> {
        @Override
        public int compareTo(Ranked other) {
            int order = Double.compare(this.score, other.score);
            if (order != 0) return order;
            ChunkPos root = this.candidate.root(), otherRoot = other.candidate.root();
            order = Integer.compare(root.x(), otherRoot.x());
            return order != 0 ? order : Integer.compare(root.z(), otherRoot.z());
        }
    }

    private record DomainOptions(List<Ranked> large, List<Ranked> enormous) {
        DomainOptions() {
            this(new ArrayList<>(), new ArrayList<>());
        }

        void add(Ranked option) {
            (option.candidate.tier() == Tier.ENORMOUS ? this.enormous : this.large).add(option);
        }
    }
}
