package com.iafenvoy.mxt.sect.world.structure.placement;

import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast.Candidate;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * The same seed-derived interiors and county belts are used for placement, roads and the atlas.
 */
public final class SectClusters {
    private static final int CENTER_SPACING = 2544, MEMBER_REACH = 1170, CELL = 2048;
    private static final int COUNTY_BELT_WIDTH = 960;
    private static final Comparator<Candidate> ORDER = Comparator.comparing(Candidate::tier)
            .thenComparingInt(c -> c.root().x()).thenComparingInt(c -> c.root().z());

    public record Proposal(Candidate candidate, double chance, boolean passedDensityRoll) {
    }

    public record Cluster(BlockPos center, int interiorRadius, List<Candidate> members) {
        public int beltRadius() {
            return this.interiorRadius + 340;
        }

        public double angle(BlockPos pos) {
            return Math.atan2(pos.getZ() - this.center.getZ(), pos.getX() - this.center.getX());
        }

        public boolean contains(int x, int z) {
            return square(this.center, x, z) < (double) this.interiorRadius * this.interiorRadius;
        }

        public boolean crosses(BlockPos from, BlockPos to) {
            double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
            double x = this.center.getX() - from.getX(), z = this.center.getZ() - from.getZ();
            double length = dx * dx + dz * dz;
            double t = length == 0 ? 0 : Math.clamp((x * dx + z * dz) / length, 0, 1);
            return Math.hypot(x - t * dx, z - t * dz) < this.interiorRadius;
        }
    }

    private static final class Group {
        private final BlockPos center;
        private final List<Candidate> members = new ArrayList<>();
        private final PriorityQueue<Proposal> options;

        Group(Candidate anchor, long seed) {
            this.center = anchor.position();
            this.members.add(anchor);
            this.options = new PriorityQueue<>(Comparator.comparingDouble((Proposal p) -> {
                double roll = (hash(seed, p.candidate) >>> 11) * 0x1.0p-53;
                return -Math.log1p(-roll) / p.chance * (1 + square(this.center, p.candidate.position()) / (MEMBER_REACH * (double) MEMBER_REACH));
            }).thenComparing(p -> p.candidate, ORDER));
        }

        void add(Map<Tier, Integer> budget, Set<ChunkPos> used, List<Candidate> campuses) {
            for (Proposal next; (next = this.options.poll()) != null; ) {
                Candidate candidate = next.candidate;
                if (budget.getOrDefault(candidate.tier(), 0) == 0 || used.contains(candidate.root())
                        || this.members.stream().anyMatch(member -> square(member.position(), candidate.position()) < 272 * 272)
                        || campuses.stream().anyMatch(member -> square(member.position(), candidate.position()) < campusClearance(member)))
                    continue;
                this.members.add(candidate);
                used.add(candidate.root());
                budget.merge(candidate.tier(), -1, Integer::sum);
                return;
            }
        }

        Cluster finish() {
            int radius = 420;
            for (Candidate member : this.members) {
                int clearance = switch (member.tier()) {
                    case ENORMOUS -> 1160;
                    case LARGE -> 560;
                    default -> 216;
                };
                radius = Math.max(radius, (int) Math.ceil(Math.sqrt(square(this.center, member.position()))) + clearance);
            }
            return new Cluster(this.center, radius, List.copyOf(this.members));
        }
    }

    private final List<Cluster> clusters;
    private final Map<ChunkPos, Candidate> roots;
    private final Map<Long, List<Cluster>> index = new HashMap<>();

    public SectClusters(long seed, int cap, Collection<Candidate> large, List<Proposal> local) {
        ArrayList<Group> groups = new ArrayList<>();
        Map<Long, List<Group>> centers = new HashMap<>();
        Set<ChunkPos> used = new HashSet<>();
        List<Candidate> campuses = large.stream().sorted(ORDER.reversed()).toList();
        for (Candidate campus : campuses) {
            if (!used.add(campus.root())) continue;
            Group nearest = nearby(centers, campus.position(), 680).stream().filter(g -> g.members.size() < cap)
                    .min(Comparator.comparingDouble(g -> square(g.center, campus.position()))).orElse(null);
            if (nearest == null) addGroup(groups, centers, new Group(campus, seed));
            else nearest.members.add(campus);
        }

        Map<Tier, Integer> budget = new EnumMap<>(Tier.class);
        List<Candidate> anchors = local.stream().filter(Proposal::passedDensityRoll).map(Proposal::candidate)
                .sorted(Comparator.comparingLong((Candidate c) -> hash(seed ^ 0x455ef2361d2645b7L, c)).thenComparing(ORDER)).toList();
        anchors.forEach(c -> budget.merge(c.tier(), 1, Integer::sum));
        double typical = Math.min(cap, 2.6 + Math.max(0, cap - 4) * .45);
        int target = (int) Math.ceil((campuses.size() + anchors.size()) / typical);
        for (Candidate anchor : anchors) {
            if (groups.size() >= target) break;
            if (used.contains(anchor.root()) || budget.getOrDefault(anchor.tier(), 0) == 0
                    || !nearby(centers, anchor.position(), CENTER_SPACING).isEmpty()) continue;
            addGroup(groups, centers, new Group(anchor, seed));
            used.add(anchor.root());
            budget.merge(anchor.tier(), -1, Integer::sum);
        }

        for (Proposal proposal : local) {
            Candidate candidate = proposal.candidate;
            if (used.contains(candidate.root())) continue;
            nearby(centers, candidate.position(), MEMBER_REACH).stream()
                    .min(Comparator.comparingDouble(group -> square(group.center, candidate.position())))
                    .ifPresent(group -> group.options.add(proposal));
        }
        for (int size = 1; size < cap; size++) {
            for (Group group : groups)
                if (group.members.size() == size) group.add(budget, used, campuses);
            if (budget.values().stream().allMatch(count -> count == 0)) break;
        }

        this.clusters = groups.stream().map(Group::finish).toList();
        Map<ChunkPos, Candidate> selected = new HashMap<>();
        for (Cluster cluster : this.clusters) {
            cluster.members.forEach(candidate -> selected.put(candidate.root(), candidate));
            int radius = cluster.beltRadius() + COUNTY_BELT_WIDTH;
            BlockPos p = cluster.center;
            for (int z = cell(p.getZ() - radius); z <= cell(p.getZ() + radius); z++)
                for (int x = cell(p.getX() - radius); x <= cell(p.getX() + radius); x++)
                    this.index.computeIfAbsent(ChunkPos.pack(x, z), _ -> new ArrayList<>()).add(cluster);
        }
        this.roots = Map.copyOf(selected);
    }

    public List<Cluster> clusters() {
        return this.clusters;
    }

    public Map<ChunkPos, Candidate> roots() {
        return this.roots;
    }

    public @Nullable Cluster belt(BlockPos county, int clearance) {
        List<Cluster> nearby = this.index.getOrDefault(ChunkPos.pack(cell(county.getX()), cell(county.getZ())), List.of());
        Cluster best = null;
        double score = COUNTY_BELT_WIDTH;
        for (Cluster cluster : nearby) {
            double distance = Math.sqrt(square(cluster.center, county));
            if (distance < cluster.interiorRadius + clearance) return null;
            double offset = Math.abs(distance - cluster.beltRadius());
            if (offset < score) {
                best = cluster;
                score = offset;
            }
        }
        return best;
    }

    public List<Cluster> near(BoundingBox bounds) {
        Set<Cluster> result = new LinkedHashSet<>();
        for (int z = cell(bounds.minZ()); z <= cell(bounds.maxZ()); z++)
            for (int x = cell(bounds.minX()); x <= cell(bounds.maxX()); x++)
                for (Cluster cluster : this.index.getOrDefault(ChunkPos.pack(x, z), List.of())) {
                    BlockPos p = cluster.center;
                    if (bounds.intersects(p.getX() - cluster.interiorRadius, p.getZ() - cluster.interiorRadius,
                            p.getX() + cluster.interiorRadius, p.getZ() + cluster.interiorRadius)) result.add(cluster);
                }
        return List.copyOf(result);
    }

    private static int cell(int block) {
        return Math.floorDiv(block, CELL);
    }

    private static void addGroup(List<Group> groups, Map<Long, List<Group>> index, Group group) {
        groups.add(group);
        index.computeIfAbsent(ChunkPos.pack(cell(group.center.getX()), cell(group.center.getZ())), _ -> new ArrayList<>()).add(group);
    }

    private static List<Group> nearby(Map<Long, List<Group>> index, BlockPos pos, int radius) {
        List<Group> result = new ArrayList<>();
        for (int z = cell(pos.getZ() - radius); z <= cell(pos.getZ() + radius); z++)
            for (int x = cell(pos.getX() - radius); x <= cell(pos.getX() + radius); x++)
                for (Group group : index.getOrDefault(ChunkPos.pack(x, z), List.of()))
                    if (square(group.center, pos) < radius * (double) radius) result.add(group);
        return result;
    }

    private static long hash(long seed, Candidate candidate) {
        return HashCommon.murmurHash3(seed ^ candidate.root().pack() ^ (candidate.tier().ordinal() * 0x9e3779b97f4a7c15L));
    }

    private static double campusClearance(Candidate campus) {
        int clearance = campus.tier() == Tier.ENORMOUS ? 816 : 395;
        return clearance * (double) clearance;
    }

    private static double square(BlockPos first, BlockPos second) {
        return square(first, second.getX(), second.getZ());
    }

    private static double square(BlockPos first, int x, int z) {
        double dx = first.getX() - x, dz = first.getZ() - z;
        return dx * dx + dz * dz;
    }
}
