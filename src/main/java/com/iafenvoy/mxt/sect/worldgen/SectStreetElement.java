package com.iafenvoy.mxt.sect.worldgen;

import com.iafenvoy.mxt.sect.registry.SectWorldgen;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElementType;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import org.jspecify.annotations.NonNull;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class SectStreetElement extends SinglePoolElement {
    static final int MAX_SHIFT = 8;
    static final int FILL = 32;
    static final int FENCE = 64;
    static final int SPAN = 128;
    public static final MapCodec<SectStreetElement> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            templateCodec(),
            processorsCodec(),
            projectionCodec(),
            overrideLiquidSettingsCodec(),
            Codec.BOOL.optionalFieldOf("grade", true).forGetter(element -> element.grade),
            Profile.CODEC.optionalFieldOf("surface").forGetter(element -> element.surface)
    ).apply(instance, SectStreetElement::new));

    final boolean grade;
    private final Optional<Profile> surface;

    private SectStreetElement(Either<Identifier, StructureTemplate> template, Holder<StructureProcessorList> processors,
                              StructureTemplatePool.Projection projection, Optional<LiquidSettings> liquidSettings,
                              boolean grade, Optional<Profile> surface) {
        super(template, processors, projection, liquidSettings);
        this.grade = grade;
        this.surface = surface;
    }

    SectStreetElement withSurface(BoundingBox box, BlockPos origin, byte[] columns, BridgeDeck bridgeDeck, boolean waterway) {
        Profile profile = new Profile(box.minX() - origin.getX(), box.minZ() - origin.getZ(), box.getXSpan(),
                ByteBuffer.wrap(columns), this.grade, true, bridgeDeck, waterway, Optional.empty());
        return new SectStreetElement(this.template, this.processors, this.getProjection(), this.overrideLiquidSettings, this.grade, Optional.of(profile));
    }

    SectStreetElement asBridge(BoundingBox box, BlockPos origin, boolean waterway) {
        byte[] columns = new byte[box.getXSpan() * box.getZSpan()];
        Arrays.fill(columns, (byte) (MAX_SHIFT | FILL | SPAN));
        return this.withSurface(box, origin, columns, BridgeDeck.TEMPLATE, waterway);
    }

    public Optional<BlockPos> deckAt(BlockPos origin, BlockPos position) {
        if (this.surface.isEmpty()) {
            return Optional.empty();
        }
        int column = this.surface.get().column(origin, position.getX(), position.getZ());
        int height = origin.getY() + LargeSectStructure.DECK_HEIGHT + offset(column);
        return (column & FILL) != 0 ? Optional.of(position.atY(height)) : Optional.empty();
    }

    boolean isWaterway() {
        return this.surface.map(Profile::waterway).orElse(false);
    }

    Optional<BlockPos> railingAt(BlockPos origin, BlockPos position) {
        if (this.surface.isEmpty()) {
            return Optional.empty();
        }
        int column = this.surface.get().column(origin, position.getX(), position.getZ());
        return (column & FENCE) == 0 ? Optional.empty()
                : Optional.of(position.atY(origin.getY() + LargeSectStructure.DECK_HEIGHT + offset(column) + 1));
    }

    SectStreetElement withRailingConnections(BlockPos origin, Map<BlockPos, Integer> connections) {
        Profile profile = this.surface.orElseThrow();
        byte[] joined = new byte[profile.columns().limit()];
        connections.forEach((post, mask) -> joined[profile.index(origin, post.getX(), post.getZ())] = mask.byteValue());
        Profile updated = new Profile(profile.minX(), profile.minZ(), profile.width(), profile.columns(),
                profile.stairs(), profile.slabs(), profile.bridgeDeck(), profile.waterway(), Optional.of(ByteBuffer.wrap(joined)));
        return new SectStreetElement(this.template, this.processors, this.getProjection(), this.overrideLiquidSettings, this.grade, Optional.of(updated));
    }

    @Override
    public @NonNull StructurePoolElementType<?> getType() {
        return SectWorldgen.STREET.get();
    }

    @Override
    public @NonNull List<StructureTemplate.JigsawBlockInfo> getShuffledJigsawBlocks(@NonNull StructureTemplateManager manager,
                                                                                    @NonNull BlockPos origin, @NonNull Rotation rotation, @NonNull RandomSource random) {
        List<StructureTemplate.JigsawBlockInfo> sockets = super.getShuffledJigsawBlocks(manager, origin, rotation, random);
        return this.surface.map(profile -> sockets.stream().filter(socket -> {
            BlockPos pos = socket.info().pos();
            return profile.hasDeck(origin, pos.getX(), pos.getZ());
        }).map(socket -> {
            StructureTemplate.StructureBlockInfo info = socket.info();
            BlockPos pos = info.pos();
            int shift = offset(profile.column(origin, pos.getX(), pos.getZ()));
            StructureTemplate.StructureBlockInfo moved = new StructureTemplate.StructureBlockInfo(pos.offset(0, shift, 0), info.state(), info.nbt());
            return new StructureTemplate.JigsawBlockInfo(moved, socket.jointType(), socket.name(), socket.pool(),
                    socket.target(), socket.placementPriority(), socket.selectionPriority());
        }).toList()).orElse(sockets);
    }

    @Override
    public @NonNull BoundingBox getBoundingBox(@NonNull StructureTemplateManager manager, @NonNull BlockPos position, @NonNull Rotation rotation) {
        BoundingBox bounds = super.getBoundingBox(manager, position, rotation);
        if (this.surface.isEmpty()) {
            return bounds;
        }
        int top = Math.max(bounds.maxY(), position.getY() + LargeSectStructure.DECK_HEIGHT + SectTerrain.ROAD_CLEARANCE);
        return new BoundingBox(bounds.minX(), bounds.minY() - MAX_SHIFT - SectGroundPiece.FOUNDATION_DEPTH, bounds.minZ(),
                bounds.maxX(), top + MAX_SHIFT, bounds.maxZ());
    }

    @Override
    protected @NonNull StructurePlaceSettings getSettings(@NonNull Rotation rotation, @NonNull BoundingBox chunkBounds, @NonNull LiquidSettings liquid,
                                                          boolean keepJigsaws) {
        StructurePlaceSettings settings = super.getSettings(rotation, chunkBounds, liquid, keepJigsaws);
        this.surface.ifPresent(profile -> {
            if (profile.waterway()) {
                // The bridge replaces template walls with fences whose links follow the graded deck.
                settings.popProcessor(SectWallConnectionsProcessor.INSTANCE);
            }
            settings.addProcessor(new StreetGradeProcessor(profile));
        });
        return settings;
    }

    @Override
    public boolean place(@NonNull StructureTemplateManager manager, @NonNull WorldGenLevel level, @NonNull StructureManager structures,
                         @NonNull ChunkGenerator generator, @NonNull BlockPos origin, @NonNull BlockPos reference, @NonNull Rotation rotation,
                         @NonNull BoundingBox chunk, @NonNull RandomSource random, @NonNull LiquidSettings liquid, boolean keepJigsaws) {
        if (this.surface.isEmpty()) {
            return super.place(manager, level, structures, generator, origin, reference, rotation, chunk, random, liquid, keepJigsaws);
        }
        Profile profile = this.surface.get();
        BoundingBox bounds = super.getBoundingBox(manager, origin, rotation);
        Direction.Axis bridgeAxis = rotation.rotate(Direction.NORTH).getAxis();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        Block pierShaft = null;
        for (int z = Math.max(bounds.minZ(), chunk.minZ()); z <= Math.min(bounds.maxZ(), chunk.maxZ()); z++) {
            for (int x = Math.max(bounds.minX(), chunk.minX()); x <= Math.min(bounds.maxX(), chunk.maxX()); x++) {
                int column = profile.column(origin, x, z);
                if ((column & FILL) != 0) {
                    int bottom = origin.getY() + offset(column);
                    int deck = bottom + LargeSectStructure.DECK_HEIGHT;
                    boolean span = (column & SPAN) != 0;
                    if (span && (this.grade ? profile.isPier(origin, bridgeAxis, x, z)
                            : SectGroundPiece.isPier(bounds, bridgeAxis, x, z))) {
                        if (pierShaft == null) {
                            pierShaft = this.pierShaft(manager, profile.bridgeDeck());
                        }
                        SectGroundPiece.placePier(level, pos, x, z, deck, pierShaft);
                    }
                    int top = Math.max(deck + SectTerrain.ROAD_CLEARANCE, bounds.maxY() + offset(column));
                    SectGroundPiece.prepareColumn(level, pos, x, z, bottom, deck, top, !span);
                }
            }
        }
        if (!super.place(manager, level, structures, generator, origin, reference, rotation, chunk, random, liquid, keepJigsaws)) {
            return false;
        }
        for (int z = Math.max(bounds.minZ(), chunk.minZ()); z <= Math.min(bounds.maxZ(), chunk.maxZ()); z++) {
            for (int x = Math.max(bounds.minX(), chunk.minX()); x <= Math.min(bounds.maxX(), chunk.maxX()); x++) {
                int column = profile.column(origin, x, z);
                if ((column & FENCE) != 0) {
                    int deck = origin.getY() + LargeSectStructure.DECK_HEIGHT + offset(column);
                    placeFence(level, profile, origin, pos.set(x, deck + 1, z));
                }
            }
        }
        return true;
    }

    private Block pierShaft(StructureTemplateManager manager, BridgeDeck deck) {
        return switch (deck) {
            case WOOD -> Blocks.DARK_OAK_LOG;
            case STONE -> Blocks.STONE_BRICKS;
            case TEMPLATE -> {
                StructureTemplate model = this.template.map(manager::getOrCreate, inline -> inline);
                int center = model.getSize().getX() / 2;
                StructurePlaceSettings settings = new StructurePlaceSettings();
                for (Block planks : List.of(Blocks.SPRUCE_PLANKS, Blocks.DARK_OAK_PLANKS)) {
                    if (model.filterBlocks(BlockPos.ZERO, settings, planks).stream().anyMatch(info ->
                            info.pos().getX() == center && info.pos().getY() == LargeSectStructure.DECK_HEIGHT)) {
                        yield planks == Blocks.SPRUCE_PLANKS ? Blocks.SPRUCE_LOG : Blocks.DARK_OAK_LOG;
                    }
                }
                yield Blocks.STONE_BRICKS;
            }
        };
    }

    private static void placeFence(WorldGenLevel level, Profile profile, BlockPos origin, BlockPos pos) {
        BlockPos below = pos.below();
        BlockState current = level.getBlockState(pos);
        if (!current.isAir() && !(profile.waterway() && (current.is(BlockTags.WALLS) || current.is(BlockTags.FENCES)))) {
            return;
        }
        BlockState paving = level.getBlockState(below);
        if (!paving.isFaceSturdy(level, below, Direction.UP)) {
            if (paving.getOptionalValue(BlockStateProperties.SLAB_TYPE).orElse(null) != SlabType.BOTTOM) {
                return;
            }
            // Railing posts need a full-height top, including on half-step bridge approaches.
            level.setBlock(below, paving.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        int shift = offset(profile.column(origin, pos.getX(), pos.getZ()));
        int connections = profile.railingConnections(origin, pos) | SectRailings.connections(pos,
                column -> (profile.column(origin, column.getX(), column.getZ()) & FILL) != 0,
                neighbor -> {
                    int column = profile.column(origin, neighbor.getX(), neighbor.getZ());
                    return (column & FENCE) != 0 && Math.abs(offset(column) - shift) <= 1;
                });
        SectRailings.placeFence(level, pos, connections);
    }

    static int offset(int column) {
        return (column & 31) - MAX_SHIFT;
    }

    enum BridgeDeck implements StringRepresentable {
        WOOD("wood"),
        STONE("stone"),
        TEMPLATE("template");

        private static final Codec<BridgeDeck> CODEC = StringRepresentable.fromEnum(BridgeDeck::values);
        private final String name;

        BridgeDeck(String name) {
            this.name = name;
        }

        @Override
        public @NonNull String getSerializedName() {
            return this.name;
        }
    }

    private record Profile(int minX, int minZ, int width, ByteBuffer columns, boolean stairs, boolean slabs,
                           BridgeDeck bridgeDeck, boolean waterway, Optional<ByteBuffer> joinedRails) {
        private static final Codec<Profile> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("min_x").forGetter(Profile::minX),
                Codec.INT.fieldOf("min_z").forGetter(Profile::minZ),
                Codec.intRange(1, 256).fieldOf("width").forGetter(Profile::width),
                Codec.BYTE_BUFFER.fieldOf("columns").forGetter(profile -> profile.columns.duplicate()),
                Codec.BOOL.optionalFieldOf("stairs", false).forGetter(Profile::stairs),
                Codec.BOOL.optionalFieldOf("slabs", false).forGetter(Profile::slabs),
                BridgeDeck.CODEC.optionalFieldOf("bridge_deck", BridgeDeck.WOOD).forGetter(Profile::bridgeDeck),
                Codec.BOOL.optionalFieldOf("waterway", false).forGetter(Profile::waterway),
                Codec.BYTE_BUFFER.optionalFieldOf("joined_rails").forGetter(profile -> profile.joinedRails.map(ByteBuffer::duplicate))
        ).apply(instance, Profile::new));

        int index(BlockPos origin, int x, int z) {
            int localX = x - origin.getX() - this.minX;
            int localZ = z - origin.getZ() - this.minZ;
            int index = localZ * this.width + localX;
            return localX >= 0 && localX < this.width && localZ >= 0 && index < this.columns.limit()
                    ? index : -1;
        }

        int column(BlockPos origin, int x, int z) {
            int index = this.index(origin, x, z);
            return index < 0 ? MAX_SHIFT : this.columns.get(index);
        }

        int railingConnections(BlockPos origin, BlockPos pos) {
            int index = this.index(origin, pos.getX(), pos.getZ());
            ByteBuffer rails = this.joinedRails.orElse(null);
            return rails != null && index >= 0 && index < rails.limit() ? rails.get(index) : 0;
        }

        private boolean hasDeck(BlockPos origin, int x, int z) {
            return (this.column(origin, x, z) & FILL) != 0;
        }

        private boolean isPier(BlockPos origin, Direction.Axis axis, int x, int z) {
            if (!SectGroundPiece.isPierRow(axis, x, z)) {
                return false;
            }
            return axis == Direction.Axis.X ? !this.hasDeck(origin, x, z - 1) || !this.hasDeck(origin, x, z + 1)
                    : !this.hasDeck(origin, x - 1, z) || !this.hasDeck(origin, x + 1, z);
        }
    }

    private static final class StreetGradeProcessor extends StructureProcessor {
        private final Profile surface;

        private StreetGradeProcessor(Profile surface) {
            this.surface = surface;
        }

        @Override
        public StructureTemplate.StructureBlockInfo processBlock(@NonNull LevelReader level, @NonNull BlockPos origin, @NonNull BlockPos reference,
                                                                 StructureTemplate.@NonNull StructureBlockInfo original, StructureTemplate.StructureBlockInfo transformed,
                                                                 @NonNull StructurePlaceSettings settings) {
            BlockPos pos = transformed.pos();
            int column = this.surface.column(origin, pos.getX(), pos.getZ());
            // An existing structure start may have graded a narrower roadbed than the current template.
            if ((column & FILL) == 0) {
                return null;
            }
            boolean span = (column & SPAN) != 0;
            int y = original.pos().getY();
            if (span && y < LargeSectStructure.DECK_HEIGHT) {
                return null;
            }
            int shift = offset(column);
            BlockState state = transformed.state();
            if (y == LargeSectStructure.DECK_HEIGHT && isPaving(state)
                    && (!span || this.surface.bridgeDeck() != BridgeDeck.TEMPLATE)) {
                boolean timber = span && this.surface.bridgeDeck() == BridgeDeck.WOOD;
                if (this.surface.stairs() && (column & (FILL | FENCE)) == FILL) {
                    if (this.surface.slabs() && this.hasLowerNeighbor(origin, pos, shift)) {
                        Block bridgeSlab = timber ? Blocks.DARK_OAK_SLAB : Blocks.STONE_BRICK_SLAB;
                        state = (span ? bridgeSlab : Blocks.POLISHED_ANDESITE_SLAB).defaultBlockState();
                    } else if (!this.surface.slabs() && !original.state().is(Blocks.JIGSAW)) {
                        Direction ascent = this.legacyAscent(origin, pos, shift);
                        if (ascent != null) {
                            Direction local = switch (settings.getRotation()) {
                                case NONE -> ascent;
                                case CLOCKWISE_90 -> ascent.getCounterClockWise();
                                case CLOCKWISE_180 -> ascent.getOpposite();
                                case COUNTERCLOCKWISE_90 -> ascent.getClockWise();
                            };
                            state = Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, local);
                        }
                    }
                }
                if (span && isPaving(state)) {
                    state = (timber ? Blocks.DARK_OAK_PLANKS : Blocks.STONE_BRICKS).defaultBlockState();
                }
            }
            return new StructureTemplate.StructureBlockInfo(pos.offset(0, shift, 0), state, transformed.nbt());
        }

        private static boolean isPaving(BlockState state) {
            return state.is(Blocks.POLISHED_ANDESITE) || state.is(Blocks.SMOOTH_STONE) || state.is(Blocks.ANDESITE)
                    || state.is(Blocks.STONE_BRICKS) || state.is(Blocks.MOSSY_STONE_BRICKS)
                    || state.is(Blocks.POLISHED_DEEPSLATE) || state.is(Blocks.CHISELED_STONE_BRICKS);
        }

        private boolean hasLowerNeighbor(BlockPos origin, BlockPos pos, int shift) {
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos next = pos.relative(direction);
                int neighbor = this.surface.column(origin, next.getX(), next.getZ());
                if ((neighbor & FILL) != 0 && offset(neighbor) == shift - 1) {
                    return true;
                }
            }
            return false;
        }

        private Direction legacyAscent(BlockPos origin, BlockPos pos, int shift) {
            Direction rise = null;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos next = pos.relative(direction);
                int neighbor = this.surface.column(origin, next.getX(), next.getZ());
                if ((neighbor & FILL) != 0 && offset(neighbor) == shift + 1) {
                    if (rise != null) {
                        return null;
                    }
                    rise = direction;
                }
            }
            return rise;
        }

        @Override
        protected @NonNull StructureProcessorType<?> getType() {
            throw new UnsupportedOperationException("Street grading is applied from its pool element");
        }
    }
}
