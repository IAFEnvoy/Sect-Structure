package com.iafenvoy.mxt.sect.world.structure.sect.mountain;

import com.iafenvoy.mxt.sect.atlas.model.SectMapMarker;
import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.structure.sect.SectJigsawStructure;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

public final class MountainLandform extends StructurePiece {
    private static final int BELOW = 64;
    static final int ABOVE = 154;
    private final BlockPos origin;
    private final BlockPos locator;
    private final OptionalLong campusRoot;
    private final MountainShape shape;
    private final List<MountainPlanting> plantings;

    MountainLandform(BlockPos origin, BlockPos locator, long campusRoot, BoundingBox area, MountainShape shape,
                     List<MountainPlanting> plantings) {
        super(SectStructurePieceTypes.MOUNTAIN_LANDFORM.get(), 0, new BoundingBox(
                area.minX() + origin.getX(), origin.getY() - BELOW, area.minZ() + origin.getZ(),
                area.maxX() + origin.getX(), origin.getY() + ABOVE, area.maxZ() + origin.getZ()));
        this.origin = origin;
        this.locator = locator;
        this.campusRoot = OptionalLong.of(campusRoot);
        this.shape = shape;
        this.plantings = List.copyOf(plantings);
    }

    public MountainLandform(CompoundTag tag) {
        super(SectStructurePieceTypes.MOUNTAIN_LANDFORM.get(), tag);
        int[] pads = tag.getIntArray("terraces").orElseThrow();
        List<MountainShape.Terrace> terraces = new ArrayList<>();
        for (int i = 0; i < pads.length; i += 5)
            terraces.add(new MountainShape.Terrace(pads[i], pads[i + 1], pads[i + 2], pads[i + 3], pads[i + 4]));
        long[] paths = tag.getLongArray("ridges").orElseThrow();
        byte[] pathsWidths = tag.getByteArray("road_widths").orElseGet(() -> new byte[0]);
        List<MountainShape.Span> spans = new ArrayList<>();
        for (int i = 0; i < paths.length; i += 2)
            spans.add(new MountainShape.Span(BlockPos.of(paths[i]), BlockPos.of(paths[i + 1]),
                    i / 2 >= pathsWidths.length ? MountainShape.RoadWidth.MAIN : switch (pathsWidths[i / 2]) {
                        case 1 -> MountainShape.RoadWidth.FOOTPATH;
                        case 2 -> MountainShape.RoadWidth.SWITCHBACK;
                        case 3 -> MountainShape.RoadWidth.GATE;
                        default -> MountainShape.RoadWidth.MAIN;
                    }));
        this.origin = tag.getLong("origin").map(BlockPos::of).orElseGet(() ->
                new BlockPos(this.boundingBox.minX() + 120, this.boundingBox.minY() + 56, this.boundingBox.minZ() + 120));
        this.locator = tag.getLong("locator").map(BlockPos::of).orElseGet(() -> {
            MountainShape.Terrace gate = terraces.getFirst();
            return this.origin.offset((gate.x0() + gate.x1()) / 2, gate.deck(), (gate.z0() + gate.z1()) / 2);
        });
        this.campusRoot = tag.getLong("campus_root").map(OptionalLong::of).orElseGet(OptionalLong::empty);
        List<MountainShape.Plaza> plazas = new ArrayList<>();
        long[] savedPlazas = tag.getLongArray("plazas").orElseGet(() -> new long[0]);
        byte[] paving = tag.getByteArray("square_plazas").orElseGet(() -> new byte[0]);
        byte[] summits = tag.getByteArray("summit_profiles").orElseGet(() -> new byte[0]);
        byte[] widths = tag.getByteArray("summit_widths").orElseGet(() -> new byte[0]);
        byte[] tops = tag.getByteArray("summit_tops").orElseGet(() -> new byte[0]);
        for (int i = 0; i < savedPlazas.length; i += 3)
            plazas.add(new MountainShape.Plaza(BlockPos.of(savedPlazas[i]), (int) savedPlazas[i + 1], (int) savedPlazas[i + 2],
                    i / 3 >= paving.length ? MountainShape.Paving.LEGACY_ROUND : switch (paving[i / 3]) {
                        case -1 -> MountainShape.Paving.LEGACY_ROUND;
                        case 1 -> MountainShape.Paving.SQUARE;
                        case 2 -> MountainShape.Paving.COURT;
                        case 3 -> MountainShape.Paving.ARENA;
                        case 4 -> MountainShape.Paving.JUNCTION;
                        case 5 -> MountainShape.Paving.HERB_FIELD;
                        case 6 -> MountainShape.Paving.OUTER_COURT;
                        default -> MountainShape.Paving.NONE;
                    },
                    i + 2 < summits.length ? Math.clamp(summits[i], 0, 21) : 0,
                    i + 2 < summits.length ? summits[i + 1] : 0, i + 2 < summits.length ? summits[i + 2] : 0,
                    i / 3 < widths.length ? Math.clamp(widths[i / 3], 0, MountainShape.SUMMIT_WIDTH) : 0,
                    i / 3 < tops.length ? Math.clamp(tops[i / 3], 0, 36) : 0));
        tag.getLong("plaza").ifPresent(plaza -> plazas.add(new MountainShape.Plaza(BlockPos.of(plaza), 9, 5, MountainShape.Paving.LEGACY_ROUND)));
        this.shape = new MountainShape(List.copyOf(terraces), List.copyOf(spans), List.copyOf(plazas), tag.getBooleanOr("natural_slopes", false));
        this.plantings = Arrays.stream(tag.getLongArray("plantings").orElseGet(() -> new long[0]))
                .mapToObj(MountainPlanting::unpack).toList();
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putLong("origin", this.origin.asLong());
        tag.putBoolean("natural_slopes", this.shape.naturalSlopes());
        tag.putLong("locator", this.locator.asLong());
        this.campusRoot.ifPresent(root -> tag.putLong("campus_root", root));
        int[] pads = new int[this.shape.terraces().size() * 5];
        int i = 0;
        for (MountainShape.Terrace pad : this.shape.terraces()) {
            pads[i++] = pad.x0();
            pads[i++] = pad.z0();
            pads[i++] = pad.x1();
            pads[i++] = pad.z1();
            pads[i++] = pad.deck();
        }
        tag.putIntArray("terraces", pads);
        long[] paths = new long[this.shape.spans().size() * 2];
        byte[] pathsWidths = new byte[this.shape.spans().size()];
        i = 0;
        for (MountainShape.Span span : this.shape.spans()) {
            pathsWidths[i / 2] = switch (span.width) {
                case MAIN -> 0;
                case FOOTPATH -> 1;
                case SWITCHBACK -> 2;
                case GATE -> 3;
            };
            paths[i++] = span.from.asLong();
            paths[i++] = span.to.asLong();
        }
        tag.putLongArray("ridges", paths);
        tag.putByteArray("road_widths", pathsWidths);
        long[] plazas = new long[this.shape.plazas().size() * 3];
        byte[] paving = new byte[this.shape.plazas().size()];
        byte[] summits = new byte[plazas.length];
        byte[] widths = new byte[paving.length];
        byte[] tops = new byte[paving.length];
        i = 0;
        for (MountainShape.Plaza plaza : this.shape.plazas()) {
            summits[i] = (byte) plaza.summitRise();
            summits[i + 1] = (byte) plaza.ridgeX();
            summits[i + 2] = (byte) plaza.ridgeZ();
            widths[i / 3] = (byte) plaza.liftWidth();
            tops[i / 3] = (byte) plaza.summitTop();
            paving[i / 3] = switch (plaza.paving()) {
                case NONE -> 0;
                case SQUARE -> 1;
                case LEGACY_ROUND -> -1;
                case COURT -> 2;
                case ARENA -> 3;
                case JUNCTION -> 4;
                case HERB_FIELD -> 5;
                case OUTER_COURT -> 6;
            };
            plazas[i++] = plaza.center().asLong();
            plazas[i++] = plaza.radius();
            plazas[i++] = plaza.reach();
        }
        tag.putLongArray("plazas", plazas);
        tag.putByteArray("square_plazas", paving);
        tag.putByteArray("summit_profiles", summits);
        tag.putByteArray("summit_widths", widths);
        tag.putByteArray("summit_tops", tops);
        tag.putLongArray("plantings", this.plantings.stream().mapToLong(MountainPlanting::packed).toArray());
    }

    @Override
    public @NonNull BlockPos getLocatorPosition() {
        return this.locator;
    }

    public OptionalLong campusRoot() {
        return this.campusRoot;
    }

    public int mapDatum() {
        return this.origin.getY();
    }

    public List<SectMapMarker> mapInterests() {
        return this.shape.plazas().stream().filter(plaza -> plaza.paving().lowInterest() || plaza.paving() == MountainShape.Paving.OUTER_COURT)
                .map(plaza -> new SectMapMarker(this.origin.offset(plaza.center()), plaza.paving() == MountainShape.Paving.ARENA
                        ? SectMapMarker.Kind.ARENA : SectMapMarker.Kind.COURT, plaza.paving() == MountainShape.Paving.OUTER_COURT ? "外门广场" : ""))
                .filter(marker -> this.boundingBox.isInside(marker.position())).toList();
    }

    /**
     * Returns the planned surface elevation. The minimum integer marks a paved plaza.
     */
    public int mapSurface(int worldX, int worldZ, int naturalY) {
        int x = worldX - this.origin.getX(), z = worldZ - this.origin.getZ();
        for (MountainShape.Plaza plaza : this.shape.plazas())
            if (plaza.paving().stoneCourt()
                    && plaza.paved(x - plaza.center().getX(), z - plaza.center().getZ())) return Integer.MIN_VALUE;
        return this.origin.getY() + this.shape.height(x, z, this.shape.naturalSlopes() ? naturalY - this.origin.getY() : 0);
    }

    public boolean plazaAt(BlockPos pos, int blocksAbove, int blocksBelow) {
        int x = pos.getX() - this.origin.getX(), z = pos.getZ() - this.origin.getZ(), y = pos.getY() - this.origin.getY();
        return this.shape.plazas().stream().anyMatch(plaza -> plaza.paving().stoneCourt()
                && y >= plaza.center().getY() - blocksBelow
                && y <= plaza.center().getY() + blocksAbove && plaza.paved(x - plaza.center().getX(), z - plaza.center().getZ()));
    }

    public static void beforeSurface(ChunkAccess chunk, StructureManager structures) {
        ChunkPos pos = chunk.getPos();
        for (Map.Entry<Structure, LongSet> entry : chunk.getAllReferences().entrySet()) {
            if (!(entry.getKey() instanceof LargeSectStructure || entry.getKey() instanceof SectJigsawStructure))
                continue;
            structures.fillStartsForStructure(entry.getKey(), entry.getValue(), start -> {
                if (!start.getPieces().isEmpty() && start.getPieces().getFirst() instanceof MountainLandform mountain
                        && mountain.boundingBox.intersects(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ()))
                    mountain.sculpt(chunk, false);
            });
        }
    }

    private void sculpt(ChunkAccess chunk, boolean surfaced) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        ChunkPos pos = chunk.getPos();
        Heightmap.Types heightmap = surfaced ? Heightmap.Types.WORLD_SURFACE : Heightmap.Types.WORLD_SURFACE_WG;
        int minX = Math.max(pos.getMinBlockX(), this.boundingBox.minX()), maxX = Math.min(pos.getMaxBlockX(), this.boundingBox.maxX());
        int minZ = Math.max(pos.getMinBlockZ(), this.boundingBox.minZ()), maxZ = Math.min(pos.getMaxBlockZ(), this.boundingBox.maxZ());
        BoundingBox local = MountainShape.area(minX - this.origin.getX(), minZ - this.origin.getZ(), maxX - this.origin.getX(), maxZ - this.origin.getZ());
        MountainShape profile = this.shape.in(local);
        if (profile.terraces().isEmpty() && profile.spans().isEmpty() && profile.plazas().isEmpty()) return;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                int original = chunk.getHeight(heightmap, x & 15, z & 15);
                if (!chunk.getFluidState(cursor.set(x, original, z)).isEmpty()) continue;
                int target = Math.clamp(this.origin.getY() + profile.height(x - this.origin.getX(), z - this.origin.getZ(), original - this.origin.getY()),
                        chunk.getMinY(), chunk.getMaxY());
                for (int y = original + 1; y <= target; y++)
                    chunk.setBlockState(cursor.set(x, y, z), Blocks.STONE.defaultBlockState(), 0);
                for (int y = original; y > target; y--)
                    chunk.setBlockState(cursor.set(x, y, z), Blocks.AIR.defaultBlockState(), 0);
                if (surfaced && original != target)
                    chunk.setBlockState(cursor.set(x, target, z), Blocks.GRASS_BLOCK.defaultBlockState(), 0);
            }
        }
    }

    @Override
    public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random,
                            @NonNull BoundingBox bounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
        // Manual placement works on finished chunks. Natural starts have already shaped their stone during surfacing.
        if (level instanceof ServerLevel server) this.sculpt(server.getChunk(chunk.x(), chunk.z()), true);
        for (MountainShape.Plaza plaza : this.shape.plazas()) {
            if (plaza.paving() == MountainShape.Paving.HERB_FIELD) this.plantField(level, bounds, plaza);
            else if (plaza.paving() != MountainShape.Paving.NONE) this.pave(level, bounds, plaza);
        }
        for (MountainPlanting planting : this.plantings) planting.place(level, bounds, this.origin);
    }

    private void plantField(WorldGenLevel level, BoundingBox bounds, MountainShape.Plaza field) {
        BlockPos center = this.origin.offset(field.center());
        int radius = field.radius();
        boolean eastWest = (center.asLong() & 1) == 0;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                BlockPos tile = center.offset(x, 0, z);
                if (!bounds.isInside(tile)) continue;
                int row = eastWest ? z : x;
                boolean rim = Math.max(Math.abs(x), Math.abs(z)) == radius;
                long random = Mth.getSeed(tile) ^ level.getSeed();
                BlockState soil = rim ? Blocks.GRASS_BLOCK.defaultBlockState()
                        : row == 0 ? Blocks.WATER.defaultBlockState()
                        : Math.abs(row) == 3 ? Blocks.DIRT_PATH.defaultBlockState()
                        : Blocks.FARMLAND.defaultBlockState().setValue(BlockStateProperties.MOISTURE, 7);
                level.setBlock(tile, soil, 2);
                level.setBlock(tile.above(), soil.is(Blocks.FARMLAND)
                        ? (Math.abs(row) % 2 == 0 ? Blocks.CARROTS : Blocks.WHEAT).defaultBlockState()
                        .setValue(CropBlock.AGE, 2 + (int) (random & 3)) : Blocks.AIR.defaultBlockState(), 2);
                for (int y = 2; y <= 3; y++)
                    if (!level.isEmptyBlock(tile.above(y)))
                        level.setBlock(tile.above(y), Blocks.AIR.defaultBlockState(), 2);
            }
        }
    }

    private void pave(WorldGenLevel level, BoundingBox bounds, MountainShape.Plaza plaza) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minX = Math.max(bounds.minX(), this.boundingBox.minX()), maxX = Math.min(bounds.maxX(), this.boundingBox.maxX());
        int minZ = Math.max(bounds.minZ(), this.boundingBox.minZ()), maxZ = Math.min(bounds.maxZ(), this.boundingBox.maxZ());
        BlockPos center = this.origin.offset(plaza.center());
        int radius = plaza.radius(), y = center.getY();
        for (int x = Math.max(minX, center.getX() - radius); x <= Math.min(maxX, center.getX() + radius); x++) {
            for (int z = Math.max(minZ, center.getZ() - radius); z <= Math.min(maxZ, center.getZ() + radius); z++) {
                int dx = x - center.getX(), dz = z - center.getZ(), d = dx * dx + dz * dz;
                if (!plaza.paved(dx, dz)) continue;
                boolean rim = plaza.paving() != MountainShape.Paving.LEGACY_ROUND ? Math.max(Math.abs(dx), Math.abs(dz)) == radius
                        : d > (radius - 1) * (radius - 1);
                Block paving = plaza.paving() == MountainShape.Paving.ARENA ? arenaPaving(dx, dz, radius, rim) : rim ? Blocks.STONE_BRICKS
                        : Math.abs(dx) + Math.abs(dz) == radius / 2 ? Blocks.CHISELED_STONE_BRICKS
                        : d <= 2 ? Blocks.SMOOTH_STONE : Blocks.POLISHED_ANDESITE;
                level.setBlock(pos.set(x, y, z), paving.defaultBlockState(), 2);
                for (int clear = 1; clear <= 3; clear++)
                    if (!level.isEmptyBlock(pos.set(x, y + clear, z)))
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        int inset = Math.max(2, radius - 2);
        for (int dx : new int[]{-inset, inset}) {
            for (int dz : new int[]{-inset, inset}) {
                int x = center.getX() + dx, z = center.getZ() + dz;
                if (x < minX || x > maxX || z < minZ || z > maxZ) continue;
                int u = x - this.origin.getX(), v = z - this.origin.getZ();
                if (this.shape.spans().stream().anyMatch(span -> span.near(u, v, 5)
                        && span.distanceSquared(u, v, span.fraction(u, v)) < 25)) continue;
                level.setBlock(pos.set(x, y + 1, z), Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), 2);
                level.setBlock(pos.set(x, y + 2, z), Blocks.LANTERN.defaultBlockState(), 2);
            }
        }
    }

    private static Block arenaPaving(int x, int z, int radius, boolean rim) {
        if (rim) return Blocks.POLISHED_DEEPSLATE;
        int distance = Math.max(Math.abs(x), Math.abs(z));
        if (distance == radius - 2 || distance <= 1) return Blocks.RED_TERRACOTTA;
        return (x + z & 1) == 0 ? Blocks.SMOOTH_STONE : Blocks.POLISHED_ANDESITE;
    }
}
