package com.iafenvoy.mxt.sect.worldgen;

import com.google.common.base.Suppliers;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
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

public final class LargeSectStructure extends Structure {
    public static final MapCodec<LargeSectStructure> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            settingsCodec(instance),
            Codec.BOOL.fieldOf("district").forGetter(structure -> structure.district)
    ).apply(instance, LargeSectStructure::new));
    private static final ResourceKey<StructureTemplatePool> DISTRICT_STREETS = poolKey("district_streets");
    private static final ResourceKey<StructureTemplatePool> CAMPUS_STREETS = poolKey("campus_streets");
    private static final ResourceKey<StructureTemplatePool> SERVICE_LOT = poolKey("steward_office");
    private static final ResourceKey<StructureTemplatePool> SUPPORT_LOT = poolKey("dining_hall");
    private static final ResourceKey<StructureTemplatePool> WIDE_LOT = poolKey("district_wing");
    private static final List<District> DISTRICTS = List.of(
            new District("arrival", "steward_office", "dining_hall", "lodging", false),
            new District("lecture_court", "dining_hall", "steward_office", "training_yard", false),
            new District("archive_court", "forge", "elder_residence", "district_wing", false),
            new District("ancestral_court", "spirit_pavilion", "sect_treasury", "district_wing", true),
            new District("alchemy_court", "forge", "elder_residence", "herb_garden", false));
    private static final int DISTRICT_RADIUS = 60;
    private static final int ROAD_SEGMENT = 15;
    public static final int GATE_LENGTH = 15;
    public static final int GATE_HALF_WIDTH = 17;
    public static final int DECK_HEIGHT = 2;
    public static final int ROAD_HALF_WIDTH = 3;
    private static final int SECT_BUFFER = 48;
    private static final Cache<Survey, Optional<Site>> SITES = CacheBuilder.newBuilder()
            .maximumSize(256).expireAfterAccess(Duration.ofMinutes(5)).build();
    private final boolean district;

    private LargeSectStructure(StructureSettings settings, boolean district) {
        super(settings);
        this.district = district;
    }

    @Override
    public @NonNull StructureType<?> type() {
        return SectWorldgen.LARGE.get();
    }

    public boolean isPrimary() {
        return !this.district;
    }

    @Override
    protected @NonNull Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        List<ChunkPos> roots = SectPlacement.candidateRoots(context.seed(), context.chunkPos(), this.district);
        if (!this.district) {
            return roots.stream().findFirst().flatMap(root -> survey(context, root)).flatMap(plan -> primary(context, plan));
        }
        for (ChunkPos root : roots) {
            Optional<SectTerrain.Plan> candidate = survey(context, root);
            if (candidate.isEmpty()) {
                continue;
            }
            SectTerrain.Plan plan = candidate.get();
            for (int stage = 1; stage < plan.plazas().size(); stage++) {
                BlockPos center = plan.plazas().get(stage);
                if (ChunkPos.containing(center).equals(context.chunkPos())) {
                    int districtIndex = stage;
                    return Optional.of(new GenerationStub(center, builder -> district(context, plan, districtIndex).ifPresent(stub ->
                            stub.getPiecesBuilder().build().pieces().forEach(builder::addPiece))));
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<GenerationStub> primary(GenerationContext context, SectTerrain.Plan plan) {
        BlockPos center = plan.plazas().getFirst();
        return districtAnchor(context, center, 0).filter(anchor ->
                anchor.generator().left().orElse(null) instanceof SectJigsawStart start
                        && start.center().getElement() instanceof SinglePoolElement).map(anchor -> new GenerationStub(center, builder -> {
            List<StructurePiece> candidates = anchor.getPiecesBuilder().build().pieces();
            district(context, plan, 0, SectTerrain.ground(context), candidates).ifPresent(stub ->
                    stub.getPiecesBuilder().build().pieces().forEach(builder::addPiece));
        }));
    }

    public static Optional<SectTerrain.Plan> survey(GenerationContext context, ChunkPos root) {
        return site(context, root).flatMap(site -> site.plan().get());
    }

    private static Optional<Site> site(GenerationContext context, ChunkPos root) {
        Survey key = new Survey(context.registryAccess(), context.chunkGenerator(), context.randomState(),
                context.structureTemplateManager(), context.seed(), context.heightAccessor().getMinY(),
                context.heightAccessor().getHeight(), root);
        return SITES.asMap().computeIfAbsent(key, ignored -> {
            SectTerrain.Ground ground = SectTerrain.ground(context);
            BlockPos center = SectTerrain.core(context, root, ground, position -> permitsRoot(context, position));
            if (center == null) {
                return Optional.empty();
            }
            SectStructureSpacing spacing = new SectStructureSpacing(context);
            if (!spacing.clear(List.of(districtBounds(center)))) {
                return Optional.empty();
            }
            return Optional.of(new Site(center, Suppliers.memoize(() ->
                    SectTerrain.survey(context, root, center, ground, plan -> spacing.clear(footprint(plan))))));
        });
    }

    static boolean clearOfCores(GenerationContext context, BoundingBox bounds) {
        BoundingBox reserved = bounds.inflatedBy(SECT_BUFFER, 0, SECT_BUFFER);
        for (ChunkPos root : SectPlacement.rootsNear(context.seed(), reserved)) {
            BoundingBox area = districtBounds(root.getMiddleBlockPosition(0));
            if (reserved.intersects(area.minX(), area.minZ(), area.maxX(), area.maxZ()) && site(context, root).isPresent()) {
                return false;
            }
        }
        return true;
    }

    public static boolean clearOfDistricts(GenerationContext context, BoundingBox bounds) {
        // Check the same layout the large sect would generate, even if its districts have not loaded yet.
        BoundingBox reserved = bounds.inflatedBy(SECT_BUFFER, 0, SECT_BUFFER);
        for (ChunkPos root : SectPlacement.rootsNear(context.seed(), reserved)) {
            Optional<Site> site = site(context, root);
            if (site.isEmpty()) {
                continue;
            }
            BoundingBox area = districtBounds(site.get().center());
            if (reserved.intersects(area.minX(), area.minZ(), area.maxX(), area.maxZ())) {
                return false;
            }
            Optional<SectTerrain.Plan> plan = site.get().plan().get();
            if (plan.isEmpty()) {
                continue;
            }
            List<BoundingBox> boundsWithFrontage = footprint(plan.get());
            plan.get().roads().forEach(road -> SectFrontage.reservation(plan.get(), road).ifPresent(boundsWithFrontage::add));
            if (boundsWithFrontage.stream().anyMatch(box ->
                    reserved.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ()))) {
                return false;
            }
        }
        return true;
    }

    private static List<BoundingBox> footprint(SectTerrain.Plan plan) {
        List<BoundingBox> bounds = new ArrayList<>();
        // The first district also encloses the approach and the gate.
        for (BlockPos plaza : plan.plazas()) {
            bounds.add(districtBounds(plaza));
        }
        for (SectTerrain.Road road : plan.roads()) {
            bounds.add(road.stairway().map(SectStairway.Route::bounds)
                    .orElseGet(() -> BoundingBox.fromCorners(road.tiles().getFirst(), road.tiles().getLast())
                            .inflatedBy(ROAD_HALF_WIDTH, 0, ROAD_HALF_WIDTH)));
        }
        return bounds;
    }

    private static BoundingBox districtBounds(BlockPos center) {
        return BoundingBox.fromCorners(center, center).inflatedBy(SectTerrain.LOCAL_RADIUS, 0, SectTerrain.LOCAL_RADIUS);
    }

    private static boolean permitsRoot(GenerationContext context, BlockPos position) {
        return context.biomeSource().getNoiseBiome(QuartPos.fromBlock(position.getX()), QuartPos.fromBlock(position.getY()),
                QuartPos.fromBlock(position.getZ()), context.randomState().sampler()).is(SectBiomeTags.LARGE);
    }

    static Optional<GenerationStub> district(GenerationContext context, SectTerrain.Plan plan, int stage) {
        return district(context, plan, stage, SectTerrain.ground(context));
    }

    private static Optional<GenerationStub> districtAnchor(GenerationContext context, BlockPos center, int stage) {
        District district = DISTRICTS.get(stage);
        return JigsawPlacement.addPieces(context, pool(context, district.center()),
                Optional.of(SectWorldgen.id("plaza_anchor")), 3, center.above(), false, Optional.empty(),
                new JigsawStructure.MaxDistance(DISTRICT_RADIUS), district.streetPools(), JigsawStructure.DEFAULT_DIMENSION_PADDING,
                JigsawStructure.DEFAULT_LIQUID_SETTINGS);
    }

    public static Optional<GenerationStub> district(GenerationContext context, SectTerrain.Plan plan, int stage,
                                                    SectTerrain.Ground terrain) {
        return districtAnchor(context, plan.plazas().get(stage), stage)
                .flatMap(anchor -> district(context, plan, stage, terrain, anchor.getPiecesBuilder().build().pieces()));
    }

    private static Optional<GenerationStub> district(GenerationContext context, SectTerrain.Plan plan, int stage,
                                                     SectTerrain.Ground terrain, List<StructurePiece> candidates) {
        BlockPos center = plan.plazas().get(stage);
        SectTerrain.Road approach = plan.approach();
        BlockPos gateBack = approach.tiles().getLast().relative(approach.direction());
        BoundingBox gate = SectTerraces.gateBounds(gateBack, approach.direction());
        List<BoundingBox> reserved = new ArrayList<>();
        reserved.add(SectFrontage.strip(approach.tiles(), approach.direction(), ROAD_HALF_WIDTH));
        reserved.add(gate);
        for (SectTerrain.Road road : plan.roads()) {
            reserved.add(road.stairway().map(SectStairway.Route::bounds)
                    .orElseGet(() -> SectFrontage.strip(road.tiles(), road.direction(), ROAD_HALF_WIDTH)));
        }
        List<SectTerrain.Road> links = plan.roads().stream()
                .filter(road -> road.from() == stage || road.to() == stage).toList();
        SectStructureSpacing spacing = new SectStructureSpacing(context);
        District district = DISTRICTS.get(stage);
        Optional<SectFrontage.Lot> mainHall = district.mainHall()
                ? SectFrontage.mainHall(context, center, plan.direction(), terrain, spacing, reserved)
                : Optional.empty();
        mainHall.ifPresent(lot -> SectFrontage.reserve(lot, reserved));
        List<StructureTemplatePool> facilities = List.of(pool(context, district.service()).value(), pool(context, district.support()).value());
        Map<SectTerrain.Road, List<SectFrontage.Lot>> frontage = new LinkedHashMap<>();
        for (SectTerrain.Road road : links) {
            frontage.put(road, SectFrontage.fit(context, plan, road, stage, terrain, spacing, reserved, facilities));
        }
        EnumSet<Direction> throughRoads = EnumSet.noneOf(Direction.class);
        if (stage == 0) {
            throughRoads.add(approach.direction());
        }
        mainHall.ifPresent(lot -> throughRoads.add(lot.facing()));
        for (SectTerrain.Road road : links) {
            throughRoads.add(road.from() == stage ? road.direction() : road.direction().getOpposite());
        }
        return SectStreetLayout.fit(context, candidates, true, terrain, reserved, throughRoads)
                .map(local -> new GenerationStub(center, pieces -> {
                    local.build().pieces().forEach(pieces::addPiece);
                    if (stage == 0) {
                        placeRoad(context, pieces, approach.tiles(), approach.direction(), terrain, false, 0, approach.tiles().size());
                        StructurePoolElement entrance = pool(context, "gate").value().getRandomTemplate(context.random());
                        BlockPos gateFront = gateBack.relative(approach.direction(), GATE_LENGTH - 1);
                        placeTemplate(context, pieces, entrance, gateFront, approach.direction().getOpposite(), GATE_LENGTH,
                                GATE_HALF_WIDTH, false, false);
                        pieces.addPiece(new SectTerraceEdge(gate, gateBack.getY()));
                    }
                    mainHall.ifPresent(lot -> placeLot(context, pieces, lot, terrain, plan.mountain()));
                    for (SectTerrain.Road road : links) {
                        boolean first = road.from() == stage;
                        if (road.stairway().isPresent()) {
                            placeStairway(pieces, road, first);
                        } else {
                            int middle = road.tiles().size() / 2;
                            placeRoad(context, pieces, road.tiles(), road.direction(), terrain, plan.mountain(),
                                    first ? 0 : middle, first ? middle : road.tiles().size());
                        }
                        for (SectFrontage.Lot lot : frontage.get(road)) {
                            placeLot(context, pieces, lot, terrain, plan.mountain());
                            pieces.addPiece(new SectFrontage.Entrance(lot));
                            BlockPos turn = lot.curb().relative(lot.facing().getCounterClockWise(), ROAD_HALF_WIDTH);
                            pieces.addPiece(new SectRoadLamp(turn, true));
                        }
                    }
                }));
    }

    private static void placeLot(GenerationContext context, StructurePiecesBuilder pieces, SectFrontage.Lot lot,
                                 SectTerrain.Ground terrain, boolean mountain) {
        placeRoad(context, pieces, lot.lane(), lot.facing(), terrain, mountain, 0, lot.lane().size());
        BoundingBox building = lot.building().getBoundingBox();
        add(pieces, building, lot.building(), false, lot.facing().getAxis());
        BlockPos front = lot.lane().getFirst();
        BoundingBox forecourt = BoundingBox.encapsulatingBoxes(List.of(building, BoundingBox.fromCorners(front, front))).orElseThrow();
        pieces.addPiece(new SectTerraceEdge(forecourt, building.minY() + DECK_HEIGHT));
    }

    private static void placeStairway(StructurePiecesBuilder pieces, SectTerrain.Road road, boolean firstHalf) {
        Direction direction = road.direction();
        BlockPos first = road.tiles().getFirst();
        BlockPos last = road.tiles().getLast();
        int midpoint = along(first, last, direction) / 2;
        List<SectStairway.Tread> treads = road.stairway().orElseThrow().surface().stream()
                .filter(tread -> (along(first, tread.position(), direction) <= midpoint) == firstHalf)
                .toList();
        pieces.addPiece(new SectStairway(treads));
    }

    private static int along(BlockPos from, BlockPos to, Direction direction) {
        return (to.getX() - from.getX()) * direction.getStepX() + (to.getZ() - from.getZ()) * direction.getStepZ();
    }

    public static void placeRoad(GenerationContext context, StructurePiecesBuilder pieces, List<BlockPos> path,
                                 Direction direction, SectTerrain.Ground terrain, boolean mountain, int from, int to) {
        boolean[] water = new boolean[path.size()];
        boolean[] spans = new boolean[path.size()];
        for (int row = 0; row < path.size(); row++) {
            BlockPos tile = path.get(row);
            water[row] = overWater(tile, direction, terrain);
            spans[row] = water[row] || overDrop(tile, terrain, mountain);
        }
        int bridgeStart = from;
        while (bridgeStart > 0 && bridgeStart < spans.length && spans[bridgeStart] && spans[bridgeStart - 1]) {
            bridgeStart--;
        }
        for (int index = from; index < to; ) {
            BlockPos tile = path.get(index);
            boolean bridge = spans[index];
            if (bridge && (index == 0 || !spans[index - 1])) {
                bridgeStart = index;
            }
            // Districts on both ends use the same variant for the entire crossing.
            RandomSource random = bridge ? RandomSource.create(context.seed() ^ path.get(bridgeStart).asLong()) : context.random();
            Direction rise = riseDirection(path, index, direction);
            if (rise != null) {
                StructurePoolElement ramp = pool(context, "ramp").value().getRandomTemplate(random);
                placeTemplate(context, pieces, ramp, tile, rise, 1, ROAD_HALF_WIDTH, bridge, water[index]);
                index++;
                continue;
            }
            boolean longSegment = index + ROAD_SEGMENT <= to
                    && isLevelRun(path, direction, spans, water, index, index + ROAD_SEGMENT);
            int length = longSegment ? ROAD_SEGMENT : 1;
            String pool = bridge ? (longSegment ? "bridge" : "bridge_joint") : (longSegment ? "road" : "road_joint");
            StructurePoolElement element = pool(context, pool).value().getRandomTemplate(random);
            placeTemplate(context, pieces, element, tile, direction, length, ROAD_HALF_WIDTH, bridge, water[index]);
            index += length;
        }
        Direction side = direction.getClockWise();
        for (int row = Math.min(4, path.size() / 2); row < path.size(); row += SectRailings.LAMP_SPACING) {
            if (row >= from && row < to) {
                int across = (row / SectRailings.LAMP_SPACING % 2 == 0) ? ROAD_HALF_WIDTH : -ROAD_HALF_WIDTH;
                pieces.addPiece(new SectRoadLamp(path.get(row).relative(side, across)));
            }
        }
    }

    private static boolean isLevelRun(List<BlockPos> path, Direction direction, boolean[] spans, boolean[] water, int from, int to) {
        for (int i = from; i < to; i++) {
            if (path.get(i).getY() != path.get(from).getY() || riseDirection(path, i, direction) != null
                    || spans[i] != spans[from] || water[i] != water[from]) {
                return false;
            }
        }
        return true;
    }

    static Direction riseDirection(List<BlockPos> path, int index, Direction direction) {
        int y = path.get(index).getY();
        if (index > 0 && path.get(index - 1).getY() < y) {
            return direction;
        }
        if (index + 1 < path.size() && path.get(index + 1).getY() < y) {
            return direction.getOpposite();
        }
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

    private static void placeTemplate(GenerationContext context, StructurePiecesBuilder pieces, StructurePoolElement element,
                                      BlockPos start, Direction direction, int length, int halfWidth, boolean bridge, boolean waterway) {
        Rotation rotation = rotation(direction);
        BlockPos origin = templateOrigin(start, direction, length, halfWidth);
        BoundingBox box = element.getBoundingBox(context.structureTemplateManager(), origin, rotation);
        if (bridge && element instanceof SectStreetElement street) {
            SectStreetElement span = street.asBridge(box, origin, waterway);
            pieces.addPiece(new PoolElementStructurePiece(context.structureTemplateManager(), span, origin,
                    span.getGroundLevelDelta(), rotation, span.getBoundingBox(context.structureTemplateManager(), origin, rotation),
                    JigsawStructure.DEFAULT_LIQUID_SETTINGS));
            return;
        }
        add(pieces, box, new PoolElementStructurePiece(context.structureTemplateManager(), element, origin,
                element.getGroundLevelDelta(), rotation, box, JigsawStructure.DEFAULT_LIQUID_SETTINGS), bridge, direction.getAxis());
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
        return ResourceKey.create(Registries.TEMPLATE_POOL, SectWorldgen.id(name));
    }

    private static void add(StructurePiecesBuilder pieces, BoundingBox bounds, PoolElementStructurePiece template, boolean bridge,
                            Direction.Axis axis) {
        pieces.addPiece(new SectGroundPiece(bounds, bridge, axis));
        pieces.addPiece(template);
    }

    private record Survey(RegistryAccess registries, ChunkGenerator generator, RandomState random,
                          StructureTemplateManager templates, long seed, int bottom, int height, ChunkPos root) {
    }

    private record Site(BlockPos center, Supplier<Optional<SectTerrain.Plan>> plan) {
    }

    private record District(String center, String service, String support, String wide, boolean mainHall) {
        private PoolAliasLookup streetPools() {
            ResourceKey<StructureTemplatePool> servicePool = poolKey(this.service);
            ResourceKey<StructureTemplatePool> supportPool = poolKey(this.support);
            ResourceKey<StructureTemplatePool> widePool = poolKey(this.wide);
            return key -> {
                if (key.equals(DISTRICT_STREETS)) {
                    return CAMPUS_STREETS;
                }
                if (key.equals(SERVICE_LOT)) {
                    return servicePool;
                }
                if (key.equals(WIDE_LOT)) {
                    return widePool;
                }
                return key.equals(SUPPORT_LOT) ? supportPool : key;
            };
        }
    }
}
