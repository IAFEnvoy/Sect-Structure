package com.iafenvoy.mxt.sect.world.structure.sect;

import com.google.common.base.Suppliers;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.registry.SectStructureTypes;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.road.*;
import com.iafenvoy.mxt.sect.world.structure.SectJigsawStart;
import com.iafenvoy.mxt.sect.world.structure.SectStructureSpacing;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.sect.SectPlacementLinks.Link;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainSect;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraces;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntMaps;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasLookup;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.NonNull;

import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;

public class LargeSectStructure extends Structure {
    public static final MapCodec<LargeSectStructure> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            settingsCodec(i),
            Codec.BOOL.fieldOf("district").forGetter(structure -> structure.district),
            CultivationSiting.FIELD.forGetter(structure -> structure.siting)
    ).apply(i, LargeSectStructure::new));
    private static final ResourceKey<StructureTemplatePool> DISTRICT_STREETS = poolKey("district_streets");
    private static final ResourceKey<StructureTemplatePool> CAMPUS_STREETS = poolKey("campus_streets");
    private static final ResourceKey<StructureTemplatePool> SERVICE_LOT = poolKey("steward_office");
    private static final ResourceKey<StructureTemplatePool> SUPPORT_LOT = poolKey("dining_hall");
    private static final ResourceKey<StructureTemplatePool> WIDE_LOT = poolKey("district_wing");
    private static final List<District> DISTRICTS = List.of(
            new District("arrival", "steward_office", "dining_hall", "lodging"),
            new District("lecture_court", "dining_hall", "steward_office", "training_yard"),
            new District("archive_court", "forge", "elder_residence", "district_wing"),
            new District("ancestral_court", "spirit_pavilion", "sect_treasury", "district_wing"),
            new District("alchemy_court", "forge", "elder_residence", "herb_garden"),
            new District("lecture_court", "steward_office", "dining_hall", "lodging"),
            new District("archive_court", "elder_residence", "forge", "district_wing"),
            new District("alchemy_court", "spirit_pavilion", "dining_hall", "herb_garden"));
    private static final int DISTRICT_RADIUS = 60;
    private static final int ROAD_SEGMENT = 15;
    public static final int GATE_LENGTH = 15, GATE_HALF_WIDTH = 17;
    public static final int DECK_HEIGHT = 2, ROAD_HALF_WIDTH = 3;
    private static final int SECT_BUFFER = 48;
    private static final Cache<Survey, Supplier<Optional<PlannedSite>>> SITES = CacheBuilder.newBuilder().maximumSize(256).expireAfterAccess(Duration.ofMinutes(5)).build();
    private final boolean district;
    private final CultivationSiting siting;

    LargeSectStructure(StructureSettings settings, boolean district, CultivationSiting siting) {
        super(settings);
        this.district = district;
        this.siting = siting;
    }

    @Override
    public @NonNull StructureType<?> type() {
        return SectStructureTypes.LARGE.get();
    }

    public boolean isPrimary() {
        return !this.district;
    }

    CultivationSiting siting() {
        return this.siting;
    }

    @Override
    protected @NonNull Optional<GenerationStub> findGenerationPoint(@NonNull GenerationContext context) {
        Link link = SectPlacementLinks.get(context).forStructure(this);
        if (link == null) return Optional.empty();
        List<ChunkPos> roots = link.candidateRoots(context.seed(), context.chunkPos(), this.district);
        if (!this.district)
            return roots.stream().findFirst().flatMap(root -> site(context, root, link)).flatMap(site -> switch (site) {
                case MountainSite mountain -> mountain.plan().start(context.chunkPos());
                case JigsawSite jigsaw -> primary(context, jigsaw);
            });
        for (ChunkPos root : roots) {
            Optional<PlannedSite> candidate = site(context, root, link, true);
            if (candidate.isEmpty()) continue;
            if (candidate.get() instanceof MountainSite mountain) {
                var start = mountain.plan().start(context.chunkPos());
                if (start.isPresent()) return start;
                continue;
            }
            JigsawSite site = (JigsawSite) candidate.get();
            SectTerrain.Plan plan = site.plan();
            int stage = site.districts().get(context.chunkPos().pack());
            if (stage == 0) continue;
            BlockPos center = plan.plazas().get(stage);
            return Optional.of(new GenerationStub(center, builder -> district(context, plan, stage, SectTerrain.ground(context), site.frontage()).ifPresent(stub -> {
                List<StructurePiece> pieces = stub.getPiecesBuilder().build().pieces();
                for (StructurePiece piece : pieces)
                    if (piece instanceof SectGroundPiece ground) {
                        ground.setDistrictRoot(root.pack());
                        break;
                    }
                pieces.forEach(builder::addPiece);
            })));
        }
        return Optional.empty();
    }

    private static Optional<GenerationStub> primary(GenerationContext context, JigsawSite site) {
        SectTerrain.Plan plan = site.plan();
        BlockPos center = plan.plazas().getFirst();
        return SectJigsawStart.capture(context, () -> districtAnchor(context, center, 0)).filter(anchor ->
                anchor.generator().left().orElse(null) instanceof SectJigsawStart start && start.center().getElement() instanceof SinglePoolElement).map(anchor -> new GenerationStub(center, builder -> {
            List<StructurePiece> candidates = anchor.getPiecesBuilder().build().pieces();
            district(context, plan, 0, SectTerrain.ground(context), candidates, site.frontage().get()).ifPresent(stub -> stub.getPiecesBuilder().build().pieces().forEach(builder::addPiece));
        }));
    }

    public static Optional<SectTerrain.Plan> survey(GenerationContext context, ChunkPos root) {
        return survey(context, root, SectPlacement.DEFAULT_PRIMARY);
    }

    public static Optional<SectTerrain.Plan> survey(GenerationContext context, ChunkPos root, ResourceKey<Structure> primary) {
        return SectPlacementLinks.get(context).forPrimary(primary).flatMap(link -> site(context, root, link))
                .filter(JigsawSite.class::isInstance).map(JigsawSite.class::cast).map(JigsawSite::plan);
    }

    static List<ChunkPos> districtStarts(GenerationContext context, ChunkPos root, SectPlacement placement) {
        Link link = SectPlacementLinks.get(context).forPlacement(placement);
        if (link == null) return List.of();
        return site(context, root, link).map(site -> site.districts(root)).orElseGet(List::of);
    }

    private static Optional<PlannedSite> site(GenerationContext context, ChunkPos root, Link link) {
        return site(context, root, link, false);
    }

    private static Optional<PlannedSite> site(GenerationContext context, ChunkPos root, Link link, boolean checkDistrict) {
        SectPlacement placement = link.district();
        if (!link.isCandidateRoot(context.seed(), root)) return Optional.empty();
        int iterations = placement.maxExpansionIterations();
        Survey key = new Survey(context.registryAccess(), context.chunkGenerator(), context.randomState(),
                context.structureTemplateManager(), context.seed(), context.heightAccessor().getMinY(),
                context.heightAccessor().getHeight(), root, link);
        Supplier<Optional<PlannedSite>> cached = SITES.getIfPresent(key);
        if (cached != null) return cached.get();
        if (!allowsRoot(context, root, link)) {
            SITES.put(key, Optional::empty);
            return Optional.empty();
        }
        SectTerrain.Ground districtGround = checkDistrict && !link.mountain() ? SectTerrain.ground(context) : null;
        // A rejected district chunk says nothing about other districts belonging to this root.
        if (districtGround != null && !SectTerrain.mayHoldDistrict(context, districtGround)) return Optional.empty();
        return SITES.asMap().computeIfAbsent(key, ignored -> Suppliers.memoize(() -> {
            SectStructureSpacing spacing = new SectStructureSpacing(context);
            if (link.primary() instanceof MountainSectStructure mountain) {
                List<BoundingBox> preferred = higherPriorityReservations(context, root.getMiddleBlockPosition(0), link);
                boolean enormous = link.primaryKey().identifier().equals(SectInfo.Tier.MOUNTAIN_ENORMOUS);
                return MountainSect.plan(context, root, enormous, mountain.scale(), mountain.campusReach(),
                                mountain.hallsPerPeak(), mountain.peaks(), mountain.maxPeaks(), mountain.campusScale(),
                                position -> permitsRoot(context, position, link.primary()),
                                boxes -> !overlaps(preferred, boxes) && spacing.clearOutposts(boxes))
                        .map(MountainSite::new);
            }
            SectTerrain.Ground ground = districtGround == null ? SectTerrain.ground(context) : districtGround;
            BlockPos center = SectTerrain.core(context, root, ground, position -> permitsRoot(context, position, link.primary()));
            if (center == null) return Optional.empty();
            List<BoundingBox> core = List.of(districtBounds(center));
            if (!spacing.clear(core)) return Optional.empty();
            List<BoundingBox> preferred = higherPriorityReservations(context, center, link);
            if (overlaps(preferred, core)) return Optional.empty();
            return SectTerrain.survey(context, root, center, ground, iterations, plan -> spacing.clear(footprint(plan)) && (preferred.isEmpty() || !overlaps(preferred, reservations(plan))))
                    .map(plan -> new JigsawSite(plan, List.copyOf(reservations(plan)), Suppliers.memoize(() -> planFrontage(context, plan, SectTerrain.ground(context)))));
        })).get();
    }

    private static boolean allowsRoot(GenerationContext context, ChunkPos root, Link link) {
        SectInfo.Tier tier = SectDomainSects.tier(link.primaryKey().identifier());
        Climate.Sampler sampler = context.randomState().sampler();
        if (tier == null || !(context.biomeSource() instanceof CultivationRealmBiomeSource biomes) || !(sampler.continentalness() instanceof CultivationRealmTerrain))
            return link.primary().siting.allows(context, root);
        SectForecast.Candidate candidate = SectPlacementLinks.get(context).domainSects.at(context.seed(), CultivationRealmTerrain.plan(sampler), biomes, root);
        return candidate != null && candidate.structure().equals(link.primaryKey().identifier());
    }

    private static List<BoundingBox> higherPriorityReservations(GenerationContext context, BlockPos center, Link current) {
        int reach = current.reach();
        BoundingBox area = districtBounds(center).inflatedBy(reach, 0, reach);
        return SectPlacementLinks.get(context).all().stream()
                .filter(link -> link.takesPriorityOver(current))
                .flatMap(link -> link.rootsNear(context.seed(), area).stream().flatMap(root -> site(context, root, link).stream()))
                .flatMap(site -> site.reservations().stream())
                .filter(box -> area.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ())).toList();
    }

    private static boolean overlaps(List<BoundingBox> first, List<BoundingBox> second) {
        return first.stream().anyMatch(box -> second.stream().anyMatch(other -> other.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ())));
    }

    static boolean clearOfCores(GenerationContext context, BoundingBox bounds) {
        BoundingBox reserved = bounds.inflatedBy(SECT_BUFFER, 0, SECT_BUFFER);
        for (Link link : SectPlacementLinks.get(context).all())
            for (ChunkPos root : link.rootsNear(context.seed(), reserved)) {
                BoundingBox area = districtBounds(root.getMiddleBlockPosition(0));
                if (reserved.intersects(area.minX(), area.minZ(), area.maxX(), area.maxZ()) && site(context, root, link).isPresent())
                    return false;
            }
        return true;
    }

    public static boolean clearOfDistricts(GenerationContext context, BoundingBox bounds) {
        return clearOfDistricts(context, List.of(bounds));
    }

    public static boolean clearOfDistricts(GenerationContext context, List<BoundingBox> footprint) {
        return clearOfDistricts(context, footprint, SECT_BUFFER);
    }

    public static boolean clearOfDistricts(GenerationContext context, List<BoundingBox> footprint, int buffer) {
        return clearOfDistricts(context, footprint, buffer, false);
    }

    public static boolean clearOfMountainDistricts(GenerationContext context, List<BoundingBox> footprint) {
        return clearOfDistricts(context, footprint, 0, true);
    }

    private static boolean clearOfDistricts(GenerationContext context, List<BoundingBox> footprint, int buffer, boolean mountainOnly) {
        // Check the same layout the large sect would generate, even if its districts have not loaded yet.
        List<BoundingBox> reservations = footprint.stream().map(box -> box.inflatedBy(buffer, 0, buffer)).toList();
        BoundingBox search = BoundingBox.encapsulatingBoxes(reservations).orElseThrow();
        for (Link link : SectPlacementLinks.get(context).all()) {
            if (mountainOnly && !link.mountain()) continue;
            for (ChunkPos root : link.rootsNear(context.seed(), search)) {
                Optional<PlannedSite> site = site(context, root, link);
                if (site.isPresent() && site.get().reservations().stream().anyMatch(box -> reservations.stream().anyMatch(reserved -> reserved.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ()))))
                    return false;
            }
        }
        return true;
    }

    public static List<BoundingBox> roadReservations(GenerationContext context, BoundingBox area) {
        List<BoundingBox> reservations = new ArrayList<>();
        for (Link link : SectPlacementLinks.get(context).all())
            for (ChunkPos root : link.rootsNear(context.seed(), area))
                site(context, root, link).ifPresent(site -> site.reservations().stream()
                        .filter(box -> area.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ()))
                        .forEach(reservations::add));
        return List.copyOf(reservations);
    }

    private static List<BoundingBox> footprint(SectTerrain.Plan plan) {
        List<BoundingBox> bounds = new ArrayList<>();
        // The first district also encloses the approach and the gate.
        for (BlockPos plaza : plan.plazas())
            bounds.add(districtBounds(plaza));
        for (SectTerrain.Road road : plan.roads())
            bounds.addAll(road.footprint(ROAD_HALF_WIDTH));
        return bounds;
    }

    private static List<BoundingBox> reservations(SectTerrain.Plan plan) {
        List<BoundingBox> reservations = footprint(plan);
        for (SectTerrain.Road road : plan.roads()) {
            reservations.addAll(SectFrontage.reservations(plan, road));
            road.turnoffs().stream().map(SectFrontage::turnoffReservation).forEach(reservations::add);
        }
        return reservations;
    }

    private static BoundingBox districtBounds(BlockPos center) {
        return BoundingBox.fromCorners(center, center).inflatedBy(SectTerrain.LOCAL_RADIUS, 0, SectTerrain.LOCAL_RADIUS);
    }

    private static boolean permitsRoot(GenerationContext context, BlockPos position, Structure primary) {
        Holder<Biome> biome = context.biomeSource().getNoiseBiome(QuartPos.fromBlock(position.getX()), QuartPos.fromBlock(position.getY()), QuartPos.fromBlock(position.getZ()), context.randomState().sampler());
        return primary.biomes().contains(biome) && CultivationSiting.permitsPrimaryBiome(context, biome);
    }

    private static Optional<GenerationStub> districtAnchor(GenerationContext context, BlockPos center, int stage) {
        District district = districtType(stage);
        return JigsawPlacement.addPieces(context, pool(context, district.center()),
                Optional.of(Sect.id("plaza_anchor")), 3, center.above(), false, Optional.empty(),
                new JigsawStructure.MaxDistance(DISTRICT_RADIUS), district.streetPools(), JigsawStructure.DEFAULT_DIMENSION_PADDING,
                JigsawStructure.DEFAULT_LIQUID_SETTINGS);
    }

    public static Optional<GenerationStub> district(GenerationContext context, SectTerrain.Plan plan, int stage, SectTerrain.Ground terrain) {
        return district(context, plan, stage, terrain, () -> planFrontage(context, plan, terrain));
    }

    private static Optional<GenerationStub> district(GenerationContext context, SectTerrain.Plan plan, int stage, SectTerrain.Ground terrain, Supplier<FrontagePlan> frontage) {
        return districtAnchor(context, plan.plazas().get(stage), stage).flatMap(anchor -> district(context, plan, stage, terrain, anchor.getPiecesBuilder().build().pieces(), frontage.get()));
    }

    private static FrontagePlan planFrontage(GenerationContext context, SectTerrain.Plan plan, SectTerrain.Ground terrain) {
        SectTerrain.Road approach = plan.approach();
        List<BoundingBox> reserved = new ArrayList<>();
        reserved.add(SectFrontage.strip(approach.tiles(), approach.direction(), ROAD_HALF_WIDTH));
        reserved.add(SectTerrain.gateExterior(approach));
        for (SectTerrain.Road road : plan.roads())
            reserved.addAll(road.footprint(ROAD_HALF_WIDTH));
        SectStructureSpacing spacing = new SectStructureSpacing(context);
        List<BoundingBox> plazas = plan.plazas().stream().map(center -> BoundingBox.fromCorners(center, center)
                .inflatedBy(SectTerrain.PLAZA_RADIUS, 0, SectTerrain.PLAZA_RADIUS)).toList();
        List<BoundingBox> hallReservations = new ArrayList<>(reserved);
        hallReservations.addAll(plazas);
        Optional<SectFrontage.MainHall> hall = SectFrontage.mainHall(context, plan, terrain, spacing, hallReservations);
        hall.ifPresent(main -> SectFrontage.reserve(main.lot(), reserved));
        Map<Integer, List<SectFrontage.Lot>> turnoffs = fitTurnoffs(context, plan, terrain, spacing, reserved);

        // Plan roadside lots across the whole campus so new branches can pass near other districts.
        Map<Integer, List<SectFrontage.Lot>> roadside = new HashMap<>();
        List<BoundingBox> occupied = new ArrayList<>(reserved);
        occupied.addAll(plazas);
        List<SectTerrain.Road> roads = new ArrayList<>(plan.roads());
        roads.sort(Comparator.comparing(SectTerrain.Road::closesLoop).reversed());
        for (SectTerrain.Road road : roads)
            for (int stage : new int[]{road.from(), road.to()}) {
                List<StructureTemplatePool> facilities = facilities(context, stage);
                List<SectFrontage.Lot> lots = SectFrontage.fit(context, plan, road, stage, terrain, spacing, occupied, facilities);
                if (lots.isEmpty()) continue;
                roadside.computeIfAbsent(stage, ignored -> new ArrayList<>()).addAll(lots);
                lots.forEach(lot -> SectFrontage.reserve(lot, reserved));
            }
        return new FrontagePlan(List.copyOf(reserved), hall, turnoffs, roadside);
    }

    private static List<StructureTemplatePool> facilities(GenerationContext context, int stage) {
        District district = districtType(stage);
        return List.of(pool(context, district.service()).value(), pool(context, district.support()).value());
    }

    private static District districtType(int stage) {
        int main = SectPlacement.MAIN_DISTRICT_COUNT;
        return DISTRICTS.get(stage < main ? stage : main + (stage - main) % (DISTRICTS.size() - main));
    }

    private static Optional<GenerationStub> district(GenerationContext context, SectTerrain.Plan plan, int stage, SectTerrain.Ground terrain, List<StructurePiece> candidates, FrontagePlan planned) {
        BlockPos center = plan.plazas().get(stage);
        SectTerrain.Road approach = plan.approach();
        BlockPos gateBack = approach.tiles().getLast().relative(approach.direction());
        List<SectTerrain.Road> links = plan.roads().stream().filter(road -> road.from() == stage || road.to() == stage).toList();
        List<BoundingBox> reserved = new ArrayList<>(planned.reserved());
        Optional<SectFrontage.Lot> mainHall = planned.hall().filter(hall -> hall.stage() == stage).map(SectFrontage.MainHall::lot);
        reserveNeighborLots(plan, stage, reserved);
        return SectStreetLayout.fit(context, candidates, true, terrain, reserved)
                .map(local -> new GenerationStub(center, pieces -> {
                    local.build().pieces().forEach(pieces::addPiece);
                    if (stage == 0) {
                        placeRoad(context, pieces, approach.tiles(), approach.direction(), terrain, false, 0, approach.tiles().size());
                        StructurePoolElement entrance = pool(context, "gate").value().getRandomTemplate(context.random());
                        BlockPos gateFront = gateBack.relative(approach.direction(), GATE_LENGTH - 1);
                        placeTemplate(context, pieces, entrance, gateFront, approach.direction().getOpposite(), GATE_LENGTH, GATE_HALF_WIDTH, false, false, false);
                        pieces.addPiece(new SectTerraceEdge(SectTerraces.gateBounds(gateBack, approach.direction()), gateBack.getY()));
                    }
                    mainHall.ifPresent(lot -> placeLot(context, pieces, lot, terrain, plan.mountain()));
                    for (SectTerrain.Road road : links) {
                        boolean first = road.from() == stage;
                        if (road.stairway().isPresent())
                            placeStairway(pieces, road, first);
                        else {
                            int middle = road.tiles().size() / 2;
                            placeRoad(context, pieces, road.tiles(), road.direction(), terrain, plan.mountain(), first ? 0 : middle, first ? middle : road.tiles().size());
                        }
                    }
                    for (SectFrontage.Lot lot : planned.roadside().getOrDefault(stage, List.of()))
                        placeFrontage(context, pieces, lot, terrain, plan.mountain());
                    for (SectFrontage.Lot lot : planned.turnoffs().getOrDefault(stage, List.of())) {
                        placeLot(context, pieces, lot, terrain, plan.mountain());
                        pieces.addPiece(new SectFrontage.Entrance(lot));
                    }
                    SectShortcuts.fit(context, pieces.build().pieces(), reserved, terrain).forEach(pieces::addPiece);
                }));
    }

    private static void placeFrontage(GenerationContext context, StructurePiecesBuilder pieces, SectFrontage.Lot lot, SectTerrain.Ground terrain, boolean mountain) {
        placeLot(context, pieces, lot, terrain, mountain);
        pieces.addPiece(new SectFrontage.Entrance(lot));
        BlockPos turn = lot.curb().relative(lot.facing().getCounterClockWise(), ROAD_HALF_WIDTH);
        pieces.addPiece(new SectRoadLamp(turn, true));
    }

    private static Map<Integer, List<SectFrontage.Lot>> fitTurnoffs(GenerationContext context, SectTerrain.Plan plan, SectTerrain.Ground terrain, SectStructureSpacing spacing, List<BoundingBox> reserved) {
        Map<Integer, List<SectFrontage.Lot>> lots = new HashMap<>();
        List<BoundingBox> occupied = new ArrayList<>(reserved);
        for (BlockPos plaza : plan.plazas())
            occupied.add(BoundingBox.fromCorners(plaza, plaza).inflatedBy(SectTerrain.PLAZA_RADIUS, 0, SectTerrain.PLAZA_RADIUS));
        for (SectTerrain.Road road : plan.roads()) {
            List<SectTerrain.Turnoff> turns = road.turnoffs();
            for (int i = 0; i < turns.size(); i++) {
                int owner = i == 0 ? road.from() : road.to();
                SectFrontage.fitTurnoff(context, turns.get(i), plan.plazas().get(owner), terrain, spacing, occupied).ifPresent(lot -> {
                    lots.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(lot);
                    SectFrontage.reserve(lot, occupied);
                    SectFrontage.reserve(lot, reserved);
                });
            }
        }
        return lots;
    }

    private static void reserveNeighborLots(SectTerrain.Plan plan, int stage, List<BoundingBox> reserved) {
        BlockPos center = plan.plazas().get(stage);
        for (int i = 0; i < plan.plazas().size(); i++) {
            if (i == stage) continue;
            BlockPos neighbor = plan.plazas().get(i);
            int dx = neighbor.getX() - center.getX();
            int dz = neighbor.getZ() - center.getZ();
            int gap = Math.max(Math.abs(dx), Math.abs(dz));
            if (gap > 2 * DISTRICT_RADIUS) continue;
            // Districts closer than two local jigsaw radii share a boundary between their centers.
            Direction towards = Math.abs(dx) >= Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
            BlockPos border = center.relative(towards, (gap + (i > stage ? 1 : 0)) / 2);
            reserved.add(SectFrontage.strip(List.of(border, center.relative(towards, 2 * DISTRICT_RADIUS)), towards, 2 * DISTRICT_RADIUS));
        }
    }

    private static void placeLot(GenerationContext context, StructurePiecesBuilder pieces, SectFrontage.Lot lot, SectTerrain.Ground terrain, boolean mountain) {
        placeRoad(context, pieces, lot.lane(), lot.facing(), terrain, mountain, 0, lot.lane().size());
        BoundingBox building = lot.building().getBoundingBox();
        add(pieces, building, lot.building(), false, lot.facing().getAxis());
        BlockPos front = lot.lane().getFirst();
        BoundingBox forecourt = BoundingBox.encapsulatingBoxes(List.of(building, BoundingBox.fromCorners(front, front))).orElseThrow();
        pieces.addPiece(new SectTerraceEdge(forecourt, building.minY() + DECK_HEIGHT));
    }

    private static void placeStairway(StructurePiecesBuilder pieces, SectTerrain.Road road, boolean firstHalf) {
        SectTerrain.RoadSplit split = road.split();
        Direction direction = road.direction();
        BlockPos first = road.tiles().getFirst();
        BlockPos last = road.tiles().getLast();
        int midpoint = along(first, last, direction) / 2;
        List<SectTerrain.Turnoff> turns = road.turnoffs();
        List<SectStairway.Tread> treads = road.stairway().orElseThrow().surface().stream()
                .filter(tread -> (split != null ? split.firstHalf(tread.position()) : onFirstHalf(tread.position(), first, direction, midpoint, turns)) == firstHalf)
                .toList();
        if (!treads.isEmpty()) pieces.addPiece(new SectStairway(treads, !road.compact()));
    }

    private static boolean onFirstHalf(BlockPos position, BlockPos start, Direction direction, int midpoint, List<SectTerrain.Turnoff> turns) {
        if (turns.isEmpty()) return along(start, position, direction) <= midpoint;
        BlockPos bend = turns.getFirst().center();
        int forward = along(bend, position, direction);
        if (Math.abs(forward) > ROAD_HALF_WIDTH) return forward < 0;

        // Split the transverse leg midway between the turns. Each owner keeps an entire junction landing.
        Direction across = turns.getFirst().outward().getOpposite();
        int middle = along(bend, turns.getLast().center(), across) / 2;
        return along(bend, position, across) <= middle;
    }

    private static int along(BlockPos from, BlockPos to, Direction direction) {
        return (to.getX() - from.getX()) * direction.getStepX() + (to.getZ() - from.getZ()) * direction.getStepZ();
    }

    public static void placeRoad(GenerationContext context, StructurePiecesBuilder pieces, List<BlockPos> path, Direction direction, SectTerrain.Ground terrain, boolean mountain, int from, int to) {
        boolean[] water = new boolean[path.size()];
        boolean[] spans = new boolean[path.size()];
        for (int row = 0; row < path.size(); row++) {
            BlockPos tile = path.get(row);
            water[row] = overWater(tile, direction, terrain);
            spans[row] = water[row] || overDrop(tile, terrain, mountain);
        }
        int bridgeStart = from;
        while (bridgeStart > 0 && bridgeStart < spans.length && spans[bridgeStart] && spans[bridgeStart - 1])
            bridgeStart--;
        for (int index = from; index < to; ) {
            BlockPos tile = path.get(index);
            boolean bridge = spans[index];
            if (bridge && (index == 0 || !spans[index - 1])) bridgeStart = index;
            // Districts on both ends use the same variant for the entire crossing.
            RandomSource random = bridge ? RandomSource.create(context.seed() ^ path.get(bridgeStart).asLong()) : context.random();
            Direction rise = riseDirection(path, index, direction);
            if (rise != null) {
                StructurePoolElement ramp = pool(context, "ramp").value().getRandomTemplate(random);
                placeTemplate(context, pieces, ramp, tile, rise, 1, ROAD_HALF_WIDTH, true, bridge, water[index]);
                index++;
                continue;
            }
            boolean longSegment = index + ROAD_SEGMENT <= to && isLevelRun(path, direction, spans, water, index, index + ROAD_SEGMENT);
            int length = longSegment ? ROAD_SEGMENT : 1;
            String pool = bridge ? (longSegment ? "bridge" : "bridge_joint") : (longSegment ? "road" : "road_joint");
            StructurePoolElement element = pool(context, pool).value().getRandomTemplate(random);
            placeTemplate(context, pieces, element, tile, direction, length, ROAD_HALF_WIDTH, true, bridge, water[index]);
            index += length;
        }
        Direction side = direction.getClockWise();
        for (int row = Math.min(4, path.size() / 2); row < path.size(); row += SectRoadLamp.SPACING)
            if (row >= from && row < to && !spans[row]) {
                int across = (row / SectRoadLamp.SPACING % 2 == 0) ? ROAD_HALF_WIDTH : -ROAD_HALF_WIDTH;
                pieces.addPiece(new SectRoadLamp(path.get(row).relative(side, across)));
            }
        // Plan each crossing from its full length so split districts choose the same lamps.
        for (int start = 0; start < to; ) {
            if (!spans[start]) {
                start++;
                continue;
            }
            int end = start + 1;
            while (end < spans.length && spans[end]) end++;
            int first = start + Math.min(4, (end - start) / 2);
            for (int row = first; row < Math.min(end, to); row += SectRoadLamp.SPACING)
                if (row >= from) {
                    int across = ((row - first) / SectRoadLamp.SPACING % 2 == 0) ? ROAD_HALF_WIDTH : -ROAD_HALF_WIDTH;
                    pieces.addPiece(SectRoadLamp.onBridge(path.get(row).relative(side, across)));
                }
            start = end;
        }
    }

    private static boolean isLevelRun(List<BlockPos> path, Direction direction, boolean[] spans, boolean[] water, int from, int to) {
        for (int i = from; i < to; i++)
            if (path.get(i).getY() != path.get(from).getY() || riseDirection(path, i, direction) != null || spans[i] != spans[from] || water[i] != water[from])
                return false;
        return true;
    }

    static Direction riseDirection(List<BlockPos> path, int index, Direction direction) {
        int y = path.get(index).getY();
        if (index > 0 && path.get(index - 1).getY() < y) return direction;
        if (index + 1 < path.size() && path.get(index + 1).getY() < y) return direction.getOpposite();
        return null;
    }

    static boolean needsBridge(BlockPos pos, Direction direction, SectTerrain.Ground terrain, boolean mountain) {
        return overWater(pos, direction, terrain) || overDrop(pos, terrain, mountain);
    }

    private static boolean overWater(BlockPos pos, Direction direction, SectTerrain.Ground terrain) {
        return SectTerrain.waterSurface(pos, direction.getClockWise(), ROAD_HALF_WIDTH, terrain) != Integer.MIN_VALUE;
    }

    private static boolean overDrop(BlockPos pos, SectTerrain.Ground terrain, boolean mountain) {
        return mountain && pos.getY() - terrain.solidAt(pos.getX(), pos.getZ()) >= 10;
    }

    private static void placeTemplate(GenerationContext context, StructurePiecesBuilder pieces, StructurePoolElement element, BlockPos start, Direction direction, int length, int halfWidth, boolean road, boolean bridge, boolean waterway) {
        Rotation rotation = rotation(direction);
        BlockPos origin = templateOrigin(start, direction, length, halfWidth);
        BoundingBox box = element.getBoundingBox(context.structureTemplateManager(), origin, rotation);
        if (bridge && element instanceof SectStreetElement street) {
            SectStreetElement span = street.asBridge(box, origin, waterway);
            pieces.addPiece(new PoolElementStructurePiece(context.structureTemplateManager(), span, origin, span.getGroundLevelDelta(), rotation, span.getBoundingBox(context.structureTemplateManager(), origin, rotation), JigsawStructure.DEFAULT_LIQUID_SETTINGS));
            return;
        }
        pieces.addPiece(road ? SectGroundPiece.road(box, bridge, direction.getAxis()) : new SectGroundPiece(box, bridge, direction.getAxis()));
        pieces.addPiece(new PoolElementStructurePiece(context.structureTemplateManager(), element, origin, element.getGroundLevelDelta(), rotation, box, JigsawStructure.DEFAULT_LIQUID_SETTINGS));
    }

    static Rotation rotation(Direction direction) {
        return switch (direction) {
            case NORTH -> Rotation.NONE;
            case EAST -> Rotation.CLOCKWISE_90;
            case SOUTH -> Rotation.CLOCKWISE_180;
            case WEST -> Rotation.COUNTERCLOCKWISE_90;
            default -> throw new IllegalArgumentException("Expected a horizontal direction");
        };
    }

    static BlockPos templateOrigin(BlockPos start, Direction direction, int length, int halfWidth) {
        return start.relative(direction, length - 1).relative(direction.getCounterClockWise(), halfWidth).below(DECK_HEIGHT);
    }

    public static Holder<StructureTemplatePool> pool(GenerationContext context, String name) {
        return context.registryAccess().lookupOrThrow(Registries.TEMPLATE_POOL).getOrThrow(poolKey(name));
    }

    private static ResourceKey<StructureTemplatePool> poolKey(String name) {
        return ResourceKey.create(Registries.TEMPLATE_POOL, Sect.id(name));
    }

    private static void add(StructurePiecesBuilder pieces, BoundingBox bounds, PoolElementStructurePiece template, boolean bridge, Direction.Axis axis) {
        pieces.addPiece(new SectGroundPiece(bounds, bridge, axis));
        pieces.addPiece(template);
    }

    private record Survey(RegistryAccess registries, ChunkGenerator generator, RandomState random,
                          StructureTemplateManager templates, long seed, int bottom, int height, ChunkPos root,
                          Link link) {
    }

    private sealed interface PlannedSite {
        List<BoundingBox> reservations();

        List<ChunkPos> districts(ChunkPos root);
    }

    private record MountainSite(MountainSect.Plan plan) implements PlannedSite {
        @Override
        public List<BoundingBox> reservations() {
            return this.plan.reservations();
        }

        @Override
        public List<ChunkPos> districts(ChunkPos root) {
            return this.plan.districts(root);
        }
    }

    private record JigsawSite(SectTerrain.Plan plan, List<BoundingBox> reservations, Supplier<FrontagePlan> frontage,
                              Long2IntMap districts) implements PlannedSite {
        private JigsawSite(SectTerrain.Plan plan, List<BoundingBox> reservations, Supplier<FrontagePlan> frontage) {
            this(plan, reservations, frontage, indexDistricts(plan));
        }

        @Override
        public List<ChunkPos> districts(ChunkPos root) {
            return this.plan.plazas().stream().skip(1).map(ChunkPos::containing).toList();
        }

        private static Long2IntMap indexDistricts(SectTerrain.Plan plan) {
            List<BlockPos> plazas = plan.plazas();
            Long2IntMap districts = new Long2IntOpenHashMap(plazas.size() - 1);
            for (int stage = 1; stage < plazas.size(); stage++)
                districts.putIfAbsent(ChunkPos.containing(plazas.get(stage)).pack(), stage);
            return Long2IntMaps.unmodifiable(districts);
        }
    }

    private record FrontagePlan(List<BoundingBox> reserved, Optional<SectFrontage.MainHall> hall,
                                Map<Integer, List<SectFrontage.Lot>> turnoffs,
                                Map<Integer, List<SectFrontage.Lot>> roadside) {
    }

    private record District(String center, String service, String support, String wide) {
        private PoolAliasLookup streetPools() {
            ResourceKey<StructureTemplatePool> servicePool = poolKey(this.service), supportPool = poolKey(this.support), widePool = poolKey(this.wide);
            return key -> {
                if (key.equals(DISTRICT_STREETS)) return CAMPUS_STREETS;
                if (key.equals(SERVICE_LOT)) return servicePool;
                if (key.equals(WIDE_LOT)) return widePool;
                return key.equals(SUPPORT_LOT) ? supportPool : key;
            };
        }
    }
}
