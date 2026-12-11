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
    private static final int CAMPUS_GAP = 64;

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

    private record DomainOptions(List<Ranked> mountainLarge, List<Ranked> plainsLarge,
                                 List<Ranked> mountainEnormous, List<Ranked> plainsEnormous) {
        DomainOptions() {
            this(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        }

        void add(Ranked option) {
            boolean mountain = option.candidate.mountain();
            if (option.candidate.tier() == Tier.ENORMOUS) {
                (mountain ? this.mountainEnormous : this.plainsEnormous).add(option);
            } else {
                (mountain ? this.mountainLarge : this.plainsLarge).add(option);
            }
        }
    }

    private final List<SectPlacementLinks.Link> grids;
    private final Cache<Key, Map<ChunkPos, Candidate>> selections = CacheBuilder.newBuilder().maximumSize(64).build();

    SectDomainSects(List<SectPlacementLinks.Link> grids) {
        this.grids = grids.stream().filter(link -> tier(link.primaryKey().identifier()) != null).toList();
    }

    static @Nullable Tier tier(Identifier id) {
        if (id.equals(Tier.LARGE.structure()) || id.equals(Tier.MOUNTAIN)) return Tier.LARGE;
        if (id.equals(Tier.ENORMOUS.structure()) || id.equals(Tier.MOUNTAIN_ENORMOUS)) return Tier.ENORMOUS;
        return null;
    }

    private static int conventionalReach(Tier tier) {
        return tier == Tier.ENORMOUS ? 1024 : 576;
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
        Map<Integer, DomainOptions> domains = new TreeMap<>();
        int minX = SectionPos.blockToSectionCoord((int) site.centerX() - site.reach());
        int minZ = SectionPos.blockToSectionCoord((int) site.centerZ() - site.reach());
        int maxX = SectionPos.blockToSectionCoord((int) site.centerX() + site.reach());
        int maxZ = SectionPos.blockToSectionCoord((int) site.centerZ() + site.reach());
        for (SectPlacementLinks.Link link : this.grids) {
            Tier tier = tier(link.primaryKey().identifier());
            CultivationSiting siting = link.primary().siting();
            boolean mountain = link.mountain();
            for (ChunkPos root : link.rootsIn(seed, minX, minZ, maxX, maxZ, _ -> true)) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                int x = root.getMiddleBlockX(), z = root.getMiddleBlockZ();
                int margin = Level.MAX_LEVEL_SIZE - 16;
                if (Math.abs(x) >= margin || Math.abs(z) >= margin) continue;
                CultivationRealmPlan.Column column = plan.sample(x, z);
                if (column.domain() < 0 || !site.equals(column.continent()) || column.waterLevel() > 0 || column.floor() < CultivationRealmPlan.SEA
                        || !link.primary().biomes().contains(biomes.biomeForZone(column.zone()))) continue;
                if (mountain && !CultivationSiting.mountainCampusTerrain(column)) continue;
                double chance = siting.chance(root, plan, column);
                double roll = CultivationSiting.roll(seed, root);
                if (chance <= 0 || tier == Tier.ENORMOUS && roll >= chance
                        || tier == Tier.LARGE && !mountain && !column.zone().isHighland() && roll >= Math.max(chance, .18)
                        || !SectForecast.plausibleTerrain(plan, x, z, column.floor())
                        || !CultivationSiting.permitsNaturalStructure(seed, root, column.theme())) continue;

                double terrainWeight = mountain ? mountainWeight(plan, x, z, column, tier) : column.zone().isHighland() ? .7 : 1;
                if (terrainWeight == 0) continue;
                int reach = mountain ? link.reach() : conventionalReach(tier);
                var candidate = new Candidate(tier, root, new BlockPos(x, (int) Math.ceil(column.floor()), z), mountain);
                domains.computeIfAbsent(column.domain(), _ -> new DomainOptions()).add(new Ranked(candidate,
                        roll / (chance * terrainWeight), reach));
            }
        }

        long continentSeed = seed ^ HashCommon.murmurHash3(ChunkPos.pack(site.gridX(), site.gridZ()));
        var ordered = domains.entrySet().stream()
                .sorted(Comparator.comparingLong(entry -> HashCommon.murmurHash3(continentSeed ^ entry.getKey())))
                .toList();
        Map<ChunkPos, Ranked> selected = new HashMap<>();
        Set<Integer> flagships = new HashSet<>();
        for (var entry : ordered) {
            var options = entry.getValue();
            if (reserve(selected, options.mountainEnormous, options.plainsEnormous, 1)) flagships.add(entry.getKey());
        }
        for (var entry : ordered) {
            int domain = entry.getKey();
            var options = entry.getValue();
            if (flagships.contains(domain)) {
                reserve(selected, options.mountainLarge, List.of(), 1);
            } else {
                int quota = 2 + Math.floorMod(HashCommon.murmurHash3(continentSeed ^ domain ^ 0x482338602d76903bL), 3);
                reserve(selected, options.mountainLarge, options.plainsLarge, quota);
            }
        }
        Map<ChunkPos, Candidate> roots = new HashMap<>();
        selected.forEach((root, ranked) -> roots.put(root, ranked.candidate));
        return Map.copyOf(roots);
    }

    private static boolean reserve(Map<ChunkPos, Ranked> selected, List<Ranked> mountain, List<Ranked> plains, int limit) {
        var options = new ArrayList<>(mountain);
        options.addAll(plains);
        Collections.sort(options);
        int remaining = limit;
        for (Ranked option : options) {
            BlockPos center = option.candidate.position().atY(0);
            boolean overlaps = selected.values().stream().anyMatch(other -> {
                if (!option.candidate.mountain() && !other.candidate.mountain()) return false;
                double gap = option.reach + other.reach + CAMPUS_GAP;
                return other.candidate.position().atY(0).distSqr(center) < gap * gap;
            });
            if (overlaps || selected.putIfAbsent(option.candidate.root(), option) != null) continue;
            if (--remaining == 0) break;
        }
        return remaining < limit;
    }

    private static double mountainWeight(CultivationRealmPlan plan, int x, int z, CultivationRealmPlan.Column gate, Tier tier) {
        double rise = 0;
        int highlands = 0;
        int radius = tier == Tier.ENORMOUS ? 520 : 320;
        for (int i = 0; i < 12; i++) {
            double angle = i * Math.TAU / 12;
            var column = plan.sample(x + (int) Math.round(radius * Math.cos(angle)),
                    z + (int) Math.round(radius * Math.sin(angle)));
            if (!Objects.equals(gate.continent(), column.continent()) || column.waterLevel() > 0) continue;
            rise = Math.max(rise, column.floor() - gate.floor());
            if (CultivationSiting.mountainCampusTerrain(column)) highlands++;
        }
        // Keep a dry uphill approach while favoring sites surrounded by a continuous range.
        double ascent = Math.clamp((rise - 9) / 55, 0, 1);
        return ascent > 0 ? 3 + 5 * ascent + highlands / 6.0 : 0;
    }
}
