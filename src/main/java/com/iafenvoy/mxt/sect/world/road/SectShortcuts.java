package com.iafenvoy.mxt.sect.world.road;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.registry.SectStructurePieceTypes;
import com.iafenvoy.mxt.sect.world.structure.sect.LargeSectStructure;
import com.iafenvoy.mxt.sect.world.terrain.SectTerraceEdge;
import com.iafenvoy.mxt.sect.world.terrain.SectTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;

public final class SectShortcuts {
    private static final int DECK = LargeSectStructure.DECK_HEIGHT;
    private static final int MAX_ALLEY = 14, MAX_HILLSIDE = 56, MAX_RISE = 15;
    private static final Cache<StructureTemplate, Map<BlockPos, StructureTemplate.StructureBlockInfo>> PROFILES = CacheBuilder.newBuilder().weakKeys().build();

    private SectShortcuts() {
    }

    public static List<StructurePiece> fit(Structure.GenerationContext context, List<StructurePiece> pieces, List<BoundingBox> reserved, SectTerrain.Ground ground) {
        ChunkPos origin = context.chunkPos();
        List<BoundingBox> occupied = new ArrayList<>();
        for (BoundingBox box : reserved)
            if (box.intersects(origin.getMinBlockX() - 128, origin.getMinBlockZ() - 128, origin.getMaxBlockX() + 128, origin.getMaxBlockZ() + 128))
                occupied.add(box);
        List<StructurePiece> obstacles = new ArrayList<>();
        List<Landing> exits = new ArrayList<>();
        Map<Direction, Map<BlockPos, Landing>> streets = new EnumMap<>(Direction.class);
        for (Direction face : Direction.Plane.HORIZONTAL) streets.put(face, new HashMap<>());
        for (StructurePiece piece : pieces) {
            if (piece instanceof SectTerraceEdge || piece instanceof SectGroundPiece) continue;
            obstacles.add(piece);
            occupied.add(piece.getBoundingBox());
            if (!(piece instanceof PoolElementStructurePiece pool) || !(pool.getElement() instanceof SinglePoolElement element))
                continue;
            Identifier id = element.getTemplateLocation();
            if (!id.getNamespace().equals(Sect.MOD_ID) || id.getPath().startsWith("sect/plazas/details/")) continue;
            boolean road = id.getPath().startsWith("roads/road_");
            SectStreetElement street = element instanceof SectStreetElement profile ? profile : null;
            if (street != null && street.isBridge()) continue;
            StructureTemplate template = context.structureTemplateManager().getOrCreate(id);
            List<StructureTemplate.JigsawBlockInfo> sockets = template.getJigsaws(pool.getPosition(), pool.getRotation());
            if (sockets.isEmpty() && !road && street == null) continue;
            Map<BlockPos, StructureTemplate.StructureBlockInfo> profile = PROFILES.asMap().computeIfAbsent(template, SectShortcuts::profile);
            if (profile.isEmpty()) continue;
            Rotation inverse = switch (pool.getRotation()) {
                case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
                case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
                default -> pool.getRotation();
            };
            Paving paving = new Paving(pool, street, road, profile, inverse);
            for (StructureTemplate.JigsawBlockInfo socket : sockets) {
                Direction facing = JigsawBlock.getFrontFacing(socket.info().state());
                if (!facing.getAxis().isHorizontal()) continue;
                BlockPos deck = socket.info().pos();
                for (BlockPos first : List.of(deck, deck.relative(across(facing), -1))) {
                    Landing exit = paving.landing(first, facing);
                    if (exit != null) exits.add(exit);
                }
            }
            if (road || street != null) indexStreet(paving, streets);
        }

        List<StructurePiece> result = new ArrayList<>();
        Set<BlockPos> used = new HashSet<>();
        for (Landing exit : exits) {
            BlockPos start = exit.deck();
            Direction forward = exit.facing();
            Direction side = across(forward);
            if (used.contains(start.atY(0)) || used.contains(start.relative(side).atY(0)) || !clear(exit, obstacles))
                continue;
            // Most outlets are already attached. Skip those before looking for another street.
            if (blocked(occupied, start.relative(forward)) || blocked(occupied, start.relative(forward).relative(side)))
                continue;
            for (int distance = 2; distance <= MAX_HILLSIDE; distance++) {
                BlockPos column = start.relative(forward, distance).atY(0);
                Landing target = streets.get(forward.getOpposite()).get(column);
                if (target == null || target.owner() == exit.owner()) continue;
                if (used.contains(column) || used.contains(column.relative(side)) || !clear(target, obstacles))
                    continue;
                int rise = Math.abs(target.deck().getY() - start.getY());
                if (rise > MAX_RISE || rise < 3 && distance - 1 > MAX_ALLEY) continue;
                List<SectStairway.Tread> treads = connect(exit, target, occupied, ground,
                        pos -> SectStairway.canReach(context.chunkPos(), pos));
                if (treads.isEmpty()) continue;
                result.add(new SectStairway(treads, false));
                for (Landing landing : List.of(exit, target)) {
                    BlockPos deck = landing.deck();
                    if (landing.curb()) result.add(new Entrance(deck, deck.relative(side)));
                    used.add(deck.atY(0));
                    used.add(deck.relative(side).atY(0));
                }
                // Reserve the actual columns so another alley can still use the space inside a bend.
                treads.forEach(tread -> occupied.add(BoundingBox.fromCorners(tread.position(), tread.position())));
                break;
            }
        }
        return result;
    }

    private static void indexStreet(Paving paving, Map<Direction, Map<BlockPos, Landing>> streets) {
        BoundingBox box = paving.owner().getBoundingBox();
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            Direction side = across(facing);
            BlockPos first = new BlockPos(facing == Direction.EAST ? box.maxX() : box.minX(),
                    paving.owner().getPosition().getY() + DECK, facing == Direction.SOUTH ? box.maxZ() : box.minZ());
            int length = side.getAxis() == Direction.Axis.X ? box.getXSpan() : box.getZSpan();
            for (int offset = 0; offset < length - 1; offset++) {
                Landing landing = paving.landing(first.relative(side, offset), facing);
                if (landing != null) streets.get(facing).putIfAbsent(landing.deck().atY(0), landing);
            }
        }
    }

    private static List<SectStairway.Tread> connect(Landing first, Landing last, List<BoundingBox> occupied, SectTerrain.Ground ground, Predicate<BlockPos> reachable) {
        Direction forward = first.facing();
        BlockPos start = first.deck(), end = last.deck();
        int startRow = row(start, forward), endRow = row(end, forward);
        Direction side = across(forward);
        Map<BlockPos, Integer> landingHeights = new HashMap<>();
        for (BlockPos landing : List.of(start, end))
            for (int width = -1; width <= 2; width++)
                landingHeights.put(landing.relative(side, width).atY(0), landing.getY());
        SectTerrain.Ground surface = new SectTerrain.Ground() {
            @Override
            public int at(int x, int z) {
                Integer deck = landingHeights.get(new BlockPos(x, 0, z));
                return deck != null ? deck : ground.at(x, z);
            }

            @Override
            public int waterDepth(int x, int z) {
                return landingHeights.containsKey(new BlockPos(x, 0, z)) ? 0 : ground.waterDepth(x, z);
            }
        };
        Predicate<BlockPos> allowed = pos -> reachable.test(pos) && (landingHeights.containsKey(pos)
                || row(pos, forward) > startRow && row(pos, forward) < endRow && !blocked(occupied, pos));
        Optional<SectStairway.Route> path = SectStairway.compactLink(List.of(start, end), surface, allowed);
        if (path.isEmpty())
            path = SectStairway.shortSwitchbacks(start, end, forward, surface, allowed, _ -> true);
        return path.map(route -> route.surface().stream().filter(tread -> !landingHeights.containsKey(tread.position().atY(0))).toList()).orElseGet(List::of);
    }

    private static int row(BlockPos pos, Direction facing) {
        return pos.getX() * facing.getStepX() + pos.getZ() * facing.getStepZ();
    }

    private static boolean blocked(List<BoundingBox> occupied, BlockPos column) {
        for (BoundingBox box : occupied)
            if (box.intersects(column.getX(), column.getZ(), column.getX(), column.getZ()))
                return true;
        return false;
    }

    private static boolean clear(Landing landing, List<StructurePiece> obstacles) {
        for (BlockPos deck : List.of(landing.deck(), landing.deck().relative(across(landing.facing()))))
            for (StructurePiece piece : obstacles) {
                if (piece == landing.owner() || piece instanceof Entrance) continue;
                BoundingBox box = piece.getBoundingBox();
                if (box.minY() <= deck.getY() + 3 && box.maxY() > deck.getY() && box.intersects(deck.getX(), deck.getZ(), deck.getX(), deck.getZ()))
                    return false;
            }
        return true;
    }

    private static Direction across(Direction facing) {
        return facing.getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
    }

    private static Map<BlockPos, StructureTemplate.StructureBlockInfo> profile(StructureTemplate template) {
        List<StructureTemplate.Palette> palettes = template.palettes;
        if (palettes.size() != 1) return Map.of();
        Map<BlockPos, StructureTemplate.StructureBlockInfo> blocks = new HashMap<>();
        for (StructureTemplate.StructureBlockInfo block : palettes.getFirst().blocks())
            if (block.pos().getY() >= DECK && block.pos().getY() <= DECK + 3
                    && !block.state().isAir() && !block.state().is(Blocks.STRUCTURE_VOID))
                blocks.put(block.pos(), block);
        return blocks;
    }

    private record Landing(PoolElementStructurePiece owner, BlockPos deck, Direction facing, boolean curb) {
    }

    private record Paving(PoolElementStructurePiece owner, @Nullable SectStreetElement street, boolean road,
                          Map<BlockPos, StructureTemplate.StructureBlockInfo> profile, Rotation inverse) {
        @Nullable Landing landing(BlockPos position, Direction facing) {
            BoundingBox box = this.owner.getBoundingBox();
            BlockPos outside = position.relative(facing);
            if (box.intersects(outside.getX(), outside.getZ(), outside.getX(), outside.getZ())) return null;
            BlockPos deck = this.deck(position);
            if (deck == null) return null;
            boolean curb = false;
            for (BlockPos cell : List.of(deck, deck.relative(across(facing)))) {
                if (!Objects.equals(cell, this.deck(cell)) || !Objects.equals(cell.relative(facing.getOpposite()), this.deck(cell.relative(facing.getOpposite()))))
                    return null;
                int front = this.clearance(cell, this.road);
                if (front < 0 || this.clearance(cell.relative(facing.getOpposite()), false) != 0) return null;
                curb |= front > 0;
            }
            return new Landing(this.owner, deck, facing, curb);
        }

        private @Nullable BlockPos deck(BlockPos pos) {
            StructureTemplate.StructureBlockInfo block = this.profile.get(this.local(pos));
            if (block == null) return null;
            BlockState state = block.state();
            if (!state.is(Blocks.POLISHED_ANDESITE) && !state.is(Blocks.SMOOTH_STONE)
                    && !state.is(Blocks.STONE_BRICKS) && !state.is(Blocks.MOSSY_STONE_BRICKS)
                    && !state.is(Blocks.CHISELED_STONE_BRICKS)
                    && !(state.is(Blocks.JIGSAW) && block.nbt() != null
                    && block.nbt().getStringOr("final_state", "").equals("minecraft:polished_andesite"))) return null;
            return this.street == null ? pos.atY(this.owner.getPosition().getY() + DECK) : this.street.deckAt(this.owner.getPosition(), pos).orElse(null);
        }

        private int clearance(BlockPos deck, boolean mayOpenCurb) {
            BlockPos local = this.local(deck);
            StructureTemplate.StructureBlockInfo first = this.profile.get(local.above());
            if (first != null && !(mayOpenCurb && first.state().is(Blocks.STONE_BRICK_WALL))) return -1;
            if (this.profile.containsKey(local.above(2)) || this.profile.containsKey(local.above(3))) return -1;
            boolean rail = this.street != null && this.street.railingAt(this.owner.getPosition(), deck).isPresent();
            return rail || first != null ? 1 : 0;
        }

        private BlockPos local(BlockPos pos) {
            return StructureTemplate.transform(pos.subtract(this.owner.getPosition()).atY(DECK), Mirror.NONE, this.inverse, BlockPos.ZERO);
        }
    }

    public static final class Entrance extends StructurePiece {
        private static final int HEADROOM = 3;

        public Entrance(BlockPos first, BlockPos last) {
            super(SectStructurePieceTypes.ROAD_ENTRANCE.get(), 0, BoundingBox.fromCorners(first, last.above(HEADROOM)));
        }

        public Entrance(CompoundTag tag) {
            super(SectStructurePieceTypes.ROAD_ENTRANCE.get(), tag);
            this.boundingBox = new BoundingBox(this.boundingBox.minX(), this.boundingBox.minY(), this.boundingBox.minZ(), this.boundingBox.maxX(), this.boundingBox.minY() + HEADROOM, this.boundingBox.maxZ());
        }

        @Override
        protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, @NonNull CompoundTag tag) {
        }

        @Override
        public void postProcess(@NonNull WorldGenLevel level, @NonNull StructureManager manager, @NonNull ChunkGenerator generator, @NonNull RandomSource random, @NonNull BoundingBox chunkBounds, @NonNull ChunkPos chunk, @NonNull BlockPos pivot) {
            for (BlockPos deck : BlockPos.betweenClosed(this.boundingBox.minX(), this.boundingBox.minY(), this.boundingBox.minZ(), this.boundingBox.maxX(), this.boundingBox.minY(), this.boundingBox.maxZ()))
                if (chunkBounds.isInside(deck)) {
                    level.setBlock(deck, Blocks.POLISHED_ANDESITE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    for (int height = 1; height <= HEADROOM; height++)
                        level.setBlock(deck.above(height), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
        }
    }
}
