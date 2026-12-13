package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.registry.SectStructureTypes;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmChunkGenerator;
import com.iafenvoy.mxt.sect.world.dimension.CultivationRealmTerrain;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.iafenvoy.mxt.sect.world.road.SectGroundPiece;
import com.iafenvoy.mxt.sect.world.road.SectStairway;
import com.iafenvoy.mxt.sect.world.structure.SectJigsawStart;
import com.iafenvoy.mxt.sect.world.structure.SectStructureSpacing;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.JigsawBlock;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.JigsawBlockInfo;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.*;

public final class CityStructure extends Structure {
    public static final MapCodec<CityStructure> CODEC = JigsawStructure.CODEC.xmap(CityStructure::new, city -> city.jigsaw);
    private static final Identifier LOT = Sect.id("city_lot");
    static final Identifier APPROACH = Sect.id("city_approach");
    private static final Identifier ROAD_END = Sect.id("city_road_end");
    static final Identifier CENTER = Sect.id("city_center");
    private static final int APPROACH_HALF_WIDTH = 3;
    private static final int MAX_CITY_CUT = 16, MAX_CITY_FILL = 14;
    static final int OUTER_APPROACH_LENGTH = 20;
    static final int TEMPLATE_APPROACH_LENGTH = 12;

    private final JigsawStructure jigsaw;

    private CityStructure(JigsawStructure jigsaw) {
        super(jigsaw.getModifiedStructureSettings());
        this.jigsaw = jigsaw;
    }

    @Override
    protected @NonNull Optional<GenerationStub> findGenerationPoint(@NonNull GenerationContext context) {
        if (!(context.chunkGenerator() instanceof CultivationRealmChunkGenerator realm))
            return this.fit(context, null, this.jigsaw.findValidGenerationPoint(context));
        ChunkGeneratorStructureState state = realm.createState(context.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET),
                context.randomState(), context.seed());
        CountySiting sites = realm.settlements(context.registryAccess(), state).countySites();
        return sites.plannedAt(context.registryAccess().lookupOrThrow(Registries.STRUCTURE).wrapAsHolder(this), context.chunkPos())
                .flatMap(site -> this.fitCounty(context, site, state));
    }

    public Optional<GenerationStub> fitCounty(GenerationContext context, BlockPos site) {
        ChunkGeneratorStructureState state = context.chunkGenerator().createState(context.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET),
                context.randomState(), context.seed());
        return this.fitCounty(context, site, state);
    }

    public Optional<GenerationStub> fitCounty(GenerationContext context, BlockPos site, ChunkGeneratorStructureState state) {
        GenerationContext anchor = anchorContext(context, site);
        List<Vec3> roads = List.of();
        if (context.chunkGenerator() instanceof CultivationRealmChunkGenerator realm && realm.countyRoadMaxDistance() > 0) {
            ChunkPos root = context.chunkPos();
            CultivationRealmPlan.Site continent = CultivationRealmTerrain.plan(context.randomState().sampler()).siteAt(root.getMiddleBlockX(), root.getMiddleBlockZ());
            Holder<Structure> county = CountyRoads.county(context.registryAccess());
            if (continent != null && county != null)
                roads = CountyRoads.gateBearings(realm.settlements(context.registryAccess(), state).countySites().survey(county, continent),
                        root.pack(), realm.countyRoadMaxDistance(), realm.countyRoadCandidateLimit());
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            Optional<GenerationStub> fitted = this.fit(context, site, CountyGateOrientation.start(this.jigsaw, anchor, context.chunkPos(), site, roads));
            if (fitted.isPresent()) return fitted;
        }
        return Optional.empty();
    }

    List<JigsawBlockInfo> forecastGates(GenerationContext context, BlockPos site, List<Vec3> roads) {
        GenerationContext anchor = anchorContext(context, site);
        return SectJigsawStart.capture(anchor, () -> CountyGateOrientation.start(this.jigsaw, anchor, context.chunkPos(), site, roads)).flatMap(stub -> stub.generator().left())
                .filter(SectJigsawStart.class::isInstance).map(SectJigsawStart.class::cast)
                .map(start -> sockets(anchor, start.center()).stream().filter(socket -> socket.target().equals(APPROACH)).toList())
                .orElseGet(List::of);
    }

    private static GenerationContext anchorContext(GenerationContext context, BlockPos site) {
        ChunkPos anchor = ChunkPos.containing(site);
        return anchor.equals(context.chunkPos()) ? context : new GenerationContext(context.registryAccess(),
                context.chunkGenerator(), context.biomeSource(), context.randomState(), context.structureTemplateManager(),
                context.seed(), anchor, context.heightAccessor(), context.validBiome());
    }

    private Optional<GenerationStub> fit(GenerationContext context, @Nullable BlockPos site, Optional<GenerationStub> candidate) {
        if (candidate.isEmpty()) return Optional.empty();
        GenerationStub stub = candidate.get();
        StructurePiecesBuilder assembled = stub.getPiecesBuilder();
        List<PoolElementStructurePiece> layout = assembled.build().pieces().stream()
                .filter(PoolElementStructurePiece.class::isInstance).map(PoolElementStructurePiece.class::cast).toList();
        if (layout.isEmpty()) return Optional.empty();

        PoolElementStructurePiece base = layout.getFirst();
        List<PoolElementStructurePiece> approaches = new ArrayList<>();
        List<JigsawBlockInfo> exits = new ArrayList<>();
        Map<BlockPos, JigsawBlockInfo> entrances = new HashMap<>();
        for (PoolElementStructurePiece piece : layout.subList(1, layout.size())) {
            for (JigsawBlockInfo socket : sockets(context, piece)) {
                if (socket.name().equals(LOT) || socket.name().equals(APPROACH))
                    entrances.put(socket.info().pos(), socket);
                if (socket.name().equals(ROAD_END)) {
                    approaches.add(piece);
                    exits.add(socket);
                }
            }
        }
        List<JigsawBlockInfo> baseSockets = sockets(context, base);
        for (JigsawBlockInfo socket : baseSockets) {
            if (!socket.target().equals(LOT) && !socket.target().equals(APPROACH)) continue;
            JigsawBlockInfo entrance = entrances.get(socket.info().pos().relative(facing(socket)));
            if (entrance == null || !JigsawBlock.canAttach(socket, entrance)) return Optional.empty();
        }

        List<BoundingBox> footprint = new ArrayList<>();
        footprint.add(base.getBoundingBox());
        approaches.forEach(piece -> footprint.add(piece.getBoundingBox()));
        BoundingBox overall = assembled.getBoundingBox();
        if (!withinReferences(context.chunkPos(), overall)) return Optional.empty();

        if (site != null) {
            return baseSockets.stream().filter(socket -> socket.name().equals(CENTER)).findFirst()
                    .flatMap(center -> fitCounty(context, site, center.info().pos(), layout, footprint, exits, overall));
        }
        if (!SectStructureSpacing.clearCity(context, footprint)
                || !SectStructureSpacing.clearOfLocalSects(context, overall, SectStructureSpacing.COUNTY_SECT_BUFFER)
                || !LargeSectStructure.clearOfDistricts(context, List.of(overall), SectStructureSpacing.COUNTY_SECT_BUFFER))
            return Optional.empty();
        SectTerrain.Ground terrain = SectTerrain.ground(context);
        int deck = base.getPosition().getY() + LargeSectStructure.DECK_HEIGHT;
        int low = context.heightAccessor().getMinY() - overall.minY();
        int high = context.heightAccessor().getMaxY() - overall.maxY();
        for (BoundingBox box : footprint) {
            // Check the corners and interior on a coarse grid before surveying every column.
            for (int stride : new int[]{8, 1}) {
                for (int x = box.minX(); ; x = Math.min(x + stride, box.maxX())) {
                    for (int z = box.minZ(); ; z = Math.min(z + stride, box.maxZ())) {
                        if (terrain.waterDepth(x, z) > 0) return Optional.empty();
                        int delta = terrain.solidAt(x, z) - deck;
                        low = Math.max(low, delta - MAX_CITY_CUT);
                        high = Math.min(high, delta + MAX_CITY_FILL);
                        if (low > high) return Optional.empty();
                        if (z == box.maxZ()) break;
                    }
                    if (x == box.maxX()) break;
                }
            }
        }

        int preferred = Math.clamp(terrain.solidAt(stub.position().getX(), stub.position().getZ()) - deck, low, high);
        for (int delta = 0; delta <= Math.max(preferred - low, high - preferred); delta++) {
            for (int shift : delta == 0 ? new int[]{preferred} : new int[]{preferred - delta, preferred + delta}) {
                if (shift < low || shift > high) continue;
                List<SectStairway.Route> roads = exits.stream().map(exit -> gradeExit(context, terrain, exit, shift)).flatMap(Optional::stream).toList();
                if (roads.size() != exits.size()) continue;
                for (SectStairway.Route road : roads) footprint.add(road.bounds());
                BoundingBox occupied = BoundingBox.encapsulatingBoxes(footprint).orElseThrow();
                if (!SectStructureSpacing.clearCity(context, footprint) || !LargeSectStructure.clearOfDistricts(context, occupied))
                    return Optional.empty();
                return Optional.of(assemble(stub.position().above(shift), layout,
                        footprint.subList(0, 1 + approaches.size()), roads, shift, null));
            }
        }
        return Optional.empty();
    }

    private static Optional<GenerationStub> fitCounty(GenerationContext context, BlockPos site, BlockPos center,
                                                      List<PoolElementStructurePiece> layout, List<BoundingBox> footprint,
                                                      List<JigsawBlockInfo> exits, BoundingBox overall) {
        if (center.getX() != site.getX() || center.getZ() != site.getZ()) return Optional.empty();
        int shift = site.getY() - center.getY();
        if (overall.minY() + shift < context.heightAccessor().getMinY() ||
                overall.maxY() + shift > context.heightAccessor().getMaxY()) return Optional.empty();
        SectTerrain.Ground terrain = SectTerrain.ground(context);
        int maxBridge = ((CultivationRealmChunkGenerator) context.chunkGenerator()).countyBridgeMaxLength();
        List<SectStairway.Route> roads = exits.stream().map(exit -> {
            Direction direction = facing(exit);
            BlockPos first = exit.info().pos().above(shift).relative(direction);
            BlockPos last = first.relative(direction, OUTER_APPROACH_LENGTH - 1);
            if (maxBridge >= 8 && SectStairway.countyGateAcrossGorge(first, last, terrain, maxBridge))
                return SectStairway.countyApproach(first, last.atY(first.getY()), terrain, true);
            Optional<SectStairway.Route> graded = gradeExit(context, terrain, exit, shift);
            if (graded.isPresent()) return graded.get();
            int length = OUTER_APPROACH_LENGTH - 1;
            int height = Math.clamp(terrain.at(last.getX(), last.getZ()), first.getY() - length, first.getY() + length);
            return SectStairway.countyApproach(first, last.atY(height), terrain);
        }).toList();
        if (roads.stream().anyMatch(road -> !withinReferences(context.chunkPos(), road.bounds())))
            return Optional.empty();
        return Optional.of(assemble(site, layout, footprint, roads, shift, context.chunkPos()));
    }

    static boolean withinReferences(ChunkPos root, BoundingBox bounds) {
        return Math.floorDiv(bounds.minX(), 16) >= root.x() - 8 && Math.floorDiv(bounds.maxX(), 16) <= root.x() + 8
                && Math.floorDiv(bounds.minZ(), 16) >= root.z() - 8 && Math.floorDiv(bounds.maxZ(), 16) <= root.z() + 8;
    }

    private static Optional<SectStairway.Route> gradeExit(GenerationContext context, SectTerrain.Ground terrain,
                                                          JigsawBlockInfo exit, int shift) {
        Direction direction = facing(exit);
        BlockPos first = exit.info().pos().above(shift).relative(direction);
        BlockPos last = first.relative(direction, OUTER_APPROACH_LENGTH - 1);
        int low = Integer.MIN_VALUE, high = Integer.MAX_VALUE;
        for (int step = -APPROACH_HALF_WIDTH; step <= APPROACH_HALF_WIDTH; step++) {
            BlockPos edge = last.relative(direction.getClockWise(), step);
            if (terrain.waterDepth(edge.getX(), edge.getZ()) > 0) return Optional.empty();
            int floor = terrain.solidAt(edge.getX(), edge.getZ());
            low = Math.max(low, floor - 3);
            high = Math.min(high, floor + 3);
        }
        if (low > high) return Optional.empty();
        int height = Math.clamp(terrain.solidAt(last.getX(), last.getZ()), low, high);
        return SectStairway.connect(List.of(first, last.atY(height)), terrain, pos -> SectStairway.canReach(context.chunkPos(), pos));
    }

    private static GenerationStub assemble(BlockPos position, List<PoolElementStructurePiece> layout, List<BoundingBox> footprint,
                                           List<SectStairway.Route> roads, int shift, @Nullable ChunkPos root) {
        StructurePiecesBuilder result = new StructurePiecesBuilder();
        if (root != null)
            result.addPiece(SectTerraceEdge.county(footprint.getFirst().moved(0, shift, 0), position.getY() - 1, root));
        for (BoundingBox box : footprint) {
            BoundingBox moved = box.moved(0, shift, 0);
            result.addPiece(root != null ? SectGroundPiece.county(moved, CountySiting.MAX_CUT)
                    : new SectGroundPiece(moved, false, Direction.Axis.Z));
        }
        for (PoolElementStructurePiece piece : layout) {
            piece.move(0, shift, 0);
            result.addPiece(piece);
        }
        roads.forEach(road -> result.addPiece(root != null ? SectStairway.countyApproachPiece(road, CountySiting.MAX_CUT)
                : new SectStairway(road.surface())));
        return new GenerationStub(position, Either.right(result));
    }

    static List<JigsawBlockInfo> sockets(GenerationContext context, PoolElementStructurePiece piece) {
        return piece.getElement().getShuffledJigsawBlocks(context.structureTemplateManager(), piece.getPosition(),
                piece.getRotation(), RandomSource.create(0));
    }

    static Direction facing(JigsawBlockInfo socket) {
        return JigsawBlock.getFrontFacing(socket.info().state());
    }

    static boolean isRoadEnd(JigsawBlockInfo socket) {
        return socket.name().equals(ROAD_END);
    }

    @Override
    public @NonNull StructureType<?> type() {
        return SectStructureTypes.CITY.get();
    }
}
