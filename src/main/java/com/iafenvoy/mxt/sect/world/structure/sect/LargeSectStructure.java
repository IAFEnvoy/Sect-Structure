package com.iafenvoy.mxt.sect.world.structure.sect;

import com.google.common.base.Suppliers;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.registry.SectStructureTypes;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmBiomeSource;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.WorldgenPriority;
import com.iafenvoy.mxt.sect.world.road.SectGroundPiece;
import com.iafenvoy.mxt.sect.world.road.SectRoadLamp;
import com.iafenvoy.mxt.sect.world.road.SectStreetElement;
import com.iafenvoy.mxt.sect.world.structure.SectStructureSpacing;
import com.iafenvoy.mxt.sect.world.structure.placement.CultivationSiting;
import com.iafenvoy.mxt.sect.world.structure.sect.SectPlacementLinks.Link;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainCampus;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainRoadMaterials;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainSect;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainTerraceRailings;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

public final class LargeSectStructure extends Structure {
    private static final Codec<Integer> MAX_PEAKS = Codec.intRange(1, MountainSect.MAX_PEAKS);

    private record LayoutSettings(double scale, int reach, int hallsPerPeak, int maxPeaks) {
    }

    private static final MapCodec<LayoutSettings> LAYOUT = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.doubleRange(0.25, 4.0).fieldOf("scale").forGetter(LayoutSettings::scale),
            Codec.intRange(16, 4096).fieldOf("reach").forGetter(LayoutSettings::reach),
            Codec.intRange(1, 32).fieldOf("halls_per_peak").forGetter(LayoutSettings::hallsPerPeak),
            MAX_PEAKS.optionalFieldOf("max_peaks", 4).forGetter(LayoutSettings::maxPeaks)
    ).apply(i, LayoutSettings::new));

    public static final MapCodec<LargeSectStructure> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            settingsCodec(i),
            Codec.BOOL.fieldOf("district").forGetter(structure -> !structure.isPrimary()),
            CultivationSiting.FIELD.forGetter(LargeSectStructure::siting),
            LAYOUT.forGetter(structure -> structure.layout),
            Identifier.CODEC.listOf().optionalFieldOf("mountain_peaks", List.of()).forGetter(LargeSectStructure::peaks),
            Codec.doubleRange(0.85, 1.5).optionalFieldOf("campus_scale", 1.0).forGetter(LargeSectStructure::campusScale),
            MountainRoadMaterials.CODEC.optionalFieldOf("road_materials").forGetter(structure -> structure.roadMaterials)
    ).apply(i, LargeSectStructure::new));

    private final LayoutSettings layout;
    private final List<Identifier> peaks;
    private final double campusScale;
    private final Optional<MountainRoadMaterials> roadMaterials;

    private LargeSectStructure(StructureSettings settings, boolean district, CultivationSiting siting,
                               LayoutSettings layout, List<Identifier> peaks, double campusScale,
                               Optional<MountainRoadMaterials> roadMaterials) {
        super(settings);
        this.district = district;
        this.siting = siting;
        this.layout = layout;
        this.peaks = List.copyOf(peaks);
        this.campusScale = campusScale;
        this.roadMaterials = roadMaterials;
    }

    double scale() {
        return this.layout.scale();
    }

    int reach() {
        return this.layout.reach();
    }

    int hallsPerPeak() {
        return this.layout.hallsPerPeak();
    }

    List<Identifier> peaks() {
        return this.peaks;
    }

    public int maxPeaks() {
        return this.layout.maxPeaks();
    }

    double campusScale() {
        return this.campusScale;
    }

    public MountainRoadMaterials roadMaterials(RegistryAccess access) {
        return this.roadMaterials.orElseGet(() -> MountainRoadMaterials.defaults(access));
    }

    public int campusReach() {
        return (int) Math.ceil(this.reach() * Math.max(1, this.campusScale));
    }

    @Override
    public void afterPlace(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random,
                           @NonNull BoundingBox bounds, @NonNull ChunkPos chunk, @NonNull PiecesContainer pieces) {
        MountainTerraceRailings.finish(level, bounds, pieces);
    }

    private static final int ROAD_SEGMENT = 15;
    public static final int GATE_LENGTH = 15, GATE_HALF_WIDTH = 17;
    public static final int DECK_HEIGHT = 2, ROAD_HALF_WIDTH = 3;
    private static final int SECT_BUFFER = 48;
    private static final Cache<Survey, Supplier<Optional<MountainCampus.Plan>>> SITES = CacheBuilder.newBuilder().maximumSize(48).build();
    private final boolean district;
    private final CultivationSiting siting;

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
        for (ChunkPos root : link.candidateRoots(context.seed(), context.chunkPos(), this.district)) {
            Optional<GenerationStub> start = site(context, root, link).flatMap(plan -> plan.start(context.chunkPos()));
            if (start.isPresent()) return start;
        }
        return Optional.empty();
    }

    public static Optional<MountainCampus.Plan> survey(GenerationContext context, ChunkPos root, ResourceKey<Structure> primary) {
        return SectPlacementLinks.get(context).forPrimary(primary).flatMap(link -> site(context, root, link));
    }

    static List<ChunkPos> districtStarts(GenerationContext context, ChunkPos root, SectPlacement placement) {
        Link link = SectPlacementLinks.get(context).forPlacement(placement);
        if (link == null) return List.of();
        return site(context, root, link).map(site -> site.districts(root)).orElseGet(List::of);
    }

    private static Optional<MountainCampus.Plan> site(GenerationContext context, ChunkPos root, Link link) {
        if (!link.isCandidateRoot(context.seed(), root)) return Optional.empty();
        if (WorldgenPriority.surveying()) {
            if (!allowsRoot(context, root, link)) return Optional.empty();
            throw new WorldgenPriority.Deferred();
        }
        Survey key = new Survey(context.registryAccess(), context.chunkGenerator(), context.randomState(),
                context.structureTemplateManager(), context.seed(), context.heightAccessor().getMinY(),
                context.heightAccessor().getHeight(), root, link);
        if (!allowsRoot(context, root, link)) return Optional.empty();
        return SITES.asMap().computeIfAbsent(key, ignored -> Suppliers.memoize(() -> {
            LargeSectStructure primary = link.primary();
            SectStructureSpacing spacing = new SectStructureSpacing(context);
            List<BoundingBox> preferred = higherPriorityReservations(context, root.getMiddleBlockPosition(0), link);
            return MountainCampus.plan(context, root, primary.scale() * primary.campusScale(), primary.campusReach(),
                    primary.hallsPerPeak(), primary.peaks(), primary.maxPeaks(), primary.roadMaterials(context.registryAccess()),
                    position -> permitsRoot(context, position, primary),
                    boxes -> !overlaps(preferred, boxes) && spacing.clearOutposts(boxes),
                    link.primaryKey().identifier(), ContinentId.DEFAULT_DIMENSION.identifier());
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
        // Check the same layout the large sect would generate, even if its districts have not loaded yet.
        List<BoundingBox> reservations = footprint.stream().map(box -> box.inflatedBy(buffer, 0, buffer)).toList();
        BoundingBox search = BoundingBox.encapsulatingBoxes(reservations).orElseThrow();
        for (Link link : SectPlacementLinks.get(context).all()) {
            for (ChunkPos root : link.rootsNear(context.seed(), search)) {
                Optional<MountainCampus.Plan> site = site(context, root, link);
                if (site.isPresent() && site.get().reservations().stream().anyMatch(box -> reservations.stream().anyMatch(reserved -> reserved.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ()))))
                    return false;
            }
        }
        return true;
    }

    public static boolean clearOfCampuses(GenerationContext context, List<BoundingBox> footprint) {
        return clearOfDistricts(context, footprint, 0);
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

    private static BoundingBox districtBounds(BlockPos center) {
        return BoundingBox.fromCorners(center, center).inflatedBy(SectTerrain.LOCAL_RADIUS, 0, SectTerrain.LOCAL_RADIUS);
    }

    private static boolean permitsRoot(GenerationContext context, BlockPos position, Structure primary) {
        Holder<Biome> biome = context.biomeSource().getNoiseBiome(QuartPos.fromBlock(position.getX()), QuartPos.fromBlock(position.getY()), QuartPos.fromBlock(position.getZ()), context.randomState().sampler());
        return primary.biomes().contains(biome) && CultivationSiting.permitsPrimaryBiome(context, biome);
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
                StructurePoolElement ramp = pool(context, "roads/ramp").value().getRandomTemplate(random);
                placeTemplate(context, pieces, ramp, tile, rise, 1, ROAD_HALF_WIDTH, true, bridge, water[index]);
                index++;
                continue;
            }
            boolean longSegment = index + ROAD_SEGMENT <= to && isLevelRun(path, direction, spans, water, index, index + ROAD_SEGMENT);
            int length = longSegment ? ROAD_SEGMENT : 1;
            String pool = bridge ? (longSegment ? "roads/bridge" : "roads/bridge_joint") : (longSegment ? "roads/road" : "roads/road_joint");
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

    private record Survey(RegistryAccess registries, ChunkGenerator generator, RandomState random,
                          StructureTemplateManager templates, long seed, int bottom, int height, ChunkPos root,
                          Link link) {
    }
}
