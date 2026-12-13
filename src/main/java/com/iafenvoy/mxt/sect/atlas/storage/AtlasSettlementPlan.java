package com.iafenvoy.mxt.sect.atlas.storage;

import com.iafenvoy.mxt.sect.api.SectInfo.Tier;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.model.AtlasRoadSegment;
import com.iafenvoy.mxt.sect.world.structure.county.CountyRoads;
import com.iafenvoy.mxt.sect.world.structure.sect.SectForecast.Candidate;
import com.iafenvoy.mxt.sect.world.structure.sect.SectRetreats;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class AtlasSettlementPlan extends SavedData {
    private static final Codec<Candidate> SECT = RecordCodecBuilder.create(i -> i.group(
            Tier.CODEC.fieldOf("tier").forGetter(Candidate::tier),
            ChunkPos.CODEC.fieldOf("root").forGetter(Candidate::root),
            BlockPos.CODEC.fieldOf("position").forGetter(Candidate::position)
    ).apply(i, Candidate::new));
    private static final Codec<CountyRoads.Link> ROAD = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.fieldOf("county").forGetter(CountyRoads.Link::county),
            Codec.LONG.fieldOf("destination").forGetter(CountyRoads.Link::destination),
            AtlasRoadSegment.CODEC.listOf().fieldOf("segments").forGetter(CountyRoads.Link::segments)
    ).apply(i, CountyRoads.Link::new));
    private static final Codec<AtlasSettlementPlan> CODEC = RecordCodecBuilder.create(i -> i.group(
            Plan.CODEC.fieldOf("plan").forGetter(AtlasSettlementPlan::plan),
            Codec.LONG.listOf().optionalFieldOf("rejected_sects", List.of()).forGetter(data -> List.copyOf(data.rejectedSects)),
            Codec.LONG.listOf().optionalFieldOf("rejected_counties", List.of()).forGetter(data -> List.copyOf(data.rejectedCounties)),
            Codec.LONG.listOf().optionalFieldOf("checked_roots", List.of()).forGetter(data -> List.copyOf(data.checkedRoots)),
            SECT.listOf().optionalFieldOf("checked_sects", List.of()).forGetter(data -> List.copyOf(data.checkedSects.values()))
    ).apply(i, AtlasSettlementPlan::new));
    private Plan plan;
    private final LongSet rejectedSects, rejectedCounties, checkedRoots;
    private final Long2ObjectMap<Candidate> checkedSects = new Long2ObjectOpenHashMap<>();

    private AtlasSettlementPlan(Plan plan, List<Long> rejectedSects, List<Long> rejectedCounties, List<Long> checkedRoots, List<Candidate> checkedSects) {
        this.plan = plan;
        this.rejectedSects = new LongOpenHashSet(rejectedSects);
        this.rejectedCounties = new LongOpenHashSet(rejectedCounties);
        this.checkedRoots = new LongOpenHashSet(checkedRoots);
        checkedSects.forEach(candidate -> this.checkedSects.put(candidate.root().pack(), candidate));
    }

    public static AtlasSettlementPlan create(Plan plan) {
        AtlasSettlementPlan data = new AtlasSettlementPlan(plan, List.of(), List.of(), List.of(), List.of());
        data.setDirty();
        return data;
    }

    public static SavedDataType<AtlasSettlementPlan> type(ContinentId id, String suffix) {
        return new SavedDataType<>(id.storageId("settlements" + suffix + "_v1"), () -> new AtlasSettlementPlan(new Plan(List.of(), CountyRoads.Preview.EMPTY, CountyRoads.PLAN_VERSION, SectRetreats.PLACEMENT_VERSION), List.of(), List.of(), List.of(), List.of()), CODEC);
    }

    public Plan plan() {
        return this.plan;
    }

    public void refresh(Plan plan) {
        if (this.plan.sectPlacementVersion() != plan.sectPlacementVersion()) {
            this.plan.sects().forEach(candidate -> this.checkedRoots.remove(candidate.root().pack()));
            this.rejectedSects.clear();
            this.checkedSects.clear();
        }
        this.plan = plan;
        this.setDirty();
    }

    public boolean rejectedSect(long root) {
        return this.rejectedSects.contains(root);
    }

    public boolean rejectedCounty(long root) {
        return this.rejectedCounties.contains(root);
    }

    public boolean checked(long root) {
        return this.checkedRoots.contains(root);
    }

    public List<Candidate> displayedSects() {
        return this.plan.sects().stream().filter(candidate -> !this.rejectedSect(candidate.root().pack()))
                .map(candidate -> this.checkedSects.getOrDefault(candidate.root().pack(), candidate)).toList();
    }

    public void check(long root, boolean missingSect, boolean missingCounty, List<Candidate> actual) {
        if (!this.checkedRoots.add(root)) return;
        if (missingSect) this.rejectedSects.add(root);
        if (missingCounty) this.rejectedCounties.add(root);
        actual.forEach(candidate -> this.checkedSects.put(root, candidate));
        this.setDirty();
    }

    //FIXME::
    private record County(long root, BlockPos center) {
        private static final Codec<County> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("root").forGetter(County::root),
                BlockPos.CODEC.fieldOf("center").forGetter(County::center)
        ).apply(i, County::new));
    }

    public record Plan(List<Candidate> sects, CountyRoads.Preview infrastructure, int roadVersion,
                       int sectPlacementVersion) {
        private static final Codec<Plan> CODEC = RecordCodecBuilder.create(i -> i.group(
                SECT.listOf().fieldOf("sects").forGetter(Plan::sects),
                County.CODEC.listOf().fieldOf("counties").forGetter(p -> p.infrastructure.counties().entrySet().stream()
                        .map(entry -> new County(entry.getKey(), entry.getValue())).toList()),
                ROAD.listOf().fieldOf("roads").forGetter(p -> List.copyOf(p.infrastructure.roads().values())),
                Codec.INT.fieldOf("road_version").forGetter(Plan::roadVersion),
                Codec.INT.fieldOf("sect_placement_version").forGetter(Plan::sectPlacementVersion)
        ).apply(i, Plan::decode));

        private static Plan decode(List<Candidate> sects, List<County> counties, List<CountyRoads.Link> links, int roadVersion, int sectVersion) {
            Long2ObjectMap<BlockPos> sites = new Long2ObjectOpenHashMap<>();
            counties.forEach(county -> sites.put(county.root, county.center));
            Map<CountyRoads.Edge, CountyRoads.Link> roads = new HashMap<>();
            links.forEach(link -> roads.put(CountyRoads.Edge.between(link.county(), link.destination()), link));
            return new Plan(sects, new CountyRoads.Preview(Map.copyOf(sites), Map.copyOf(roads)), roadVersion, sectVersion);
        }
    }
}
