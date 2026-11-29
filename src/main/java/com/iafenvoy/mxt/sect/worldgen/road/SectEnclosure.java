package com.iafenvoy.mxt.sect.worldgen.road;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.iafenvoy.mxt.sect.mixin.StructureTemplateAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.*;

final class SectEnclosure {
    private static final int MAX_JAMB_DISTANCE = 5;
    private static final Cache<StructureTemplate, Profile> PROFILES = CacheBuilder.newBuilder().weakKeys().build();

    private SectEnclosure() {
    }

    static List<SectWallPiece> fit(StructureTemplateManager templates, List<StructurePiece> placed,
                                   List<Opening> openings, List<BoundingBox> reserved) {
        Map<PoolElementStructurePiece, Profile> profiles = new HashMap<>();
        Map<BlockPos, PoolElementStructurePiece> walls = new HashMap<>();
        Map<BlockPos, PoolElementStructurePiece> removable = new LinkedHashMap<>();
        for (StructurePiece piece : placed) {
            if (!(piece instanceof PoolElementStructurePiece pool) || !(pool.getElement() instanceof SinglePoolElement element)
                    || element instanceof SectStreetElement) continue;
            Profile profile = PROFILES.asMap().computeIfAbsent(templates.getOrCreate(element.getTemplateLocation()), SectEnclosure::profile);
            if (profile.walls().isEmpty()) continue;
            profiles.put(pool, profile);
            for (BlockPos column : profile.walls()) {
                BlockPos deck = StructureTemplate.transform(column, Mirror.NONE, pool.getRotation(), BlockPos.ZERO).offset(pool.getPosition());
                walls.put(deck, pool);
                if (!profile.blocks().contains(column.above(4))) removable.put(deck, pool);
            }
        }
        List<SectWallPiece> result = new ArrayList<>();
        Map<BlockPos, Direction> shared = new LinkedHashMap<>();
        removable.forEach((deck, owner) -> {
            if (sharedWall(deck, owner, Direction.EAST, walls, removable)) shared.put(deck, Direction.WEST);
            else if (sharedWall(deck, owner, Direction.SOUTH, walls, removable)) shared.put(deck, Direction.NORTH);
        });
        Set<BlockPos> trimmed = new LinkedHashSet<>(shared.keySet());
        shared.forEach((deck, outside) -> trimJambStubs(deck, outside, walls, removable, shared.keySet(), trimmed));
        Map<PoolElementStructurePiece, List<BlockPos>> trims = new LinkedHashMap<>();
        for (BlockPos deck : trimmed)
            trims.computeIfAbsent(removable.get(deck), ignored -> new ArrayList<>()).add(deck);
        trims.values().forEach(columns -> result.add(new SectWallPiece(columns, true)));
        for (Opening opening : openings) {
            Profile profile = profiles.get(opening.owner());
            if (profile == null) continue;
            List<BlockPos> columns = closure(opening, profile, walls, placed, reserved);
            if (!columns.isEmpty()) result.add(new SectWallPiece(columns, false));
        }
        return result;
    }

    private static List<BlockPos> closure(Opening opening, Profile profile, Map<BlockPos, PoolElementStructurePiece> walls,
                                          List<StructurePiece> placed, List<BoundingBox> reserved) {
        BlockPos deck = opening.deck();
        PoolElementStructurePiece owner = opening.owner();
        Direction facing = opening.facing();
        if (!edge(owner.getBoundingBox(), deck, facing)) return List.of();
        Direction side = facing.getClockWise();
        int left = jamb(walls, owner, deck, side.getOpposite());
        int right = jamb(walls, owner, deck, side);
        if (left == 0 || right == 0) return List.of();

        BlockPos first = deck.relative(side, -left + 1).relative(facing);
        BlockPos last = deck.relative(side, right - 1).relative(facing);
        BoundingBox outside = BoundingBox.fromCorners(first, last);
        if (reserved.stream().anyMatch(box -> intersects(box, outside)) || placed.stream()
                .anyMatch(piece -> piece != owner && intersects(piece.getBoundingBox(), outside))) return List.of();

        List<BlockPos> columns = new ArrayList<>(left + right - 1);
        for (int offset = -left + 1; offset < right; offset++) {
            BlockPos column = deck.relative(side, offset);
            BlockPos local = StructureTemplate.transform(column.subtract(owner.getPosition()), Mirror.NONE,
                    inverse(owner.getRotation()), BlockPos.ZERO);
            for (int height = 1; height <= 3; height++)
                if (profile.blocks().contains(local.above(height))) return List.of();
            columns.add(column);
        }
        return columns;
    }

    private static int jamb(Map<BlockPos, PoolElementStructurePiece> walls, PoolElementStructurePiece owner, BlockPos deck, Direction side) {
        for (int distance = 1; distance <= MAX_JAMB_DISTANCE; distance++) {
            BlockPos column = deck.relative(side, distance);
            if (walls.get(column) == owner) return walls.get(column.relative(side)) == owner ? distance : 0;
        }
        return 0;
    }

    private static boolean sharedWall(BlockPos deck, PoolElementStructurePiece owner, Direction face,
                                      Map<BlockPos, PoolElementStructurePiece> walls, Map<BlockPos, PoolElementStructurePiece> removable) {
        Direction outside = face.getOpposite();
        if (!edge(owner.getBoundingBox(), deck, outside)) return false;
        BlockPos adjacent = deck.relative(outside);
        PoolElementStructurePiece neighbor = walls.get(adjacent);
        if (neighbor == null || neighbor == owner || !edge(neighbor.getBoundingBox(), adjacent, face)) return false;
        Direction along = face.getClockWise();
        // Require three consecutive matching columns before dropping one of the two rows.
        int run = 1;
        for (Direction direction : List.of(along, along.getOpposite())) {
            for (int step = 1; step <= 2; step++) {
                if (removable.get(deck.relative(direction, step)) != owner || walls.get(adjacent.relative(direction, step)) != neighbor)
                    break;
                if (++run == 3) return true;
            }
        }
        return false;
    }

    private static void trimJambStubs(BlockPos deck, Direction outside, Map<BlockPos, PoolElementStructurePiece> walls,
                                      Map<BlockPos, PoolElementStructurePiece> removable, Set<BlockPos> shared, Set<BlockPos> trimmed) {
        PoolElementStructurePiece owner = removable.get(deck);
        BoundingBox retained = walls.get(deck.relative(outside)).getBoundingBox();
        Direction along = outside.getClockWise();
        for (Direction direction : List.of(along, along.getOpposite())) {
            BlockPos next = deck.relative(direction);
            if (shared.contains(next)) continue;
            List<BlockPos> stub = new ArrayList<>(2);
            while (stub.size() < 2 && removable.get(next) == owner && !edge(owner.getBoundingBox(), next, direction)
                    && edge(retained, next.relative(outside), outside.getOpposite()) && !walls.containsKey(next.relative(outside))) {
                stub.add(next);
                next = next.relative(direction);
            }
            // Different doorway widths can strand one or two columns in the row being removed.
            if (shared.contains(next) || walls.get(next) != owner) trimmed.addAll(stub);
        }
    }

    private static boolean intersects(BoundingBox box, BoundingBox outside) {
        return box.intersects(outside.minX(), outside.minZ(), outside.maxX(), outside.maxZ());
    }

    private static boolean edge(BoundingBox box, BlockPos pos, Direction face) {
        return box.isInside(pos) && switch (face) {
            case NORTH -> pos.getZ() == box.minZ();
            case SOUTH -> pos.getZ() == box.maxZ();
            case WEST -> pos.getX() == box.minX();
            case EAST -> pos.getX() == box.maxX();
            default -> false;
        };
    }

    private static Rotation inverse(Rotation rotation) {
        return switch (rotation) {
            case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
            case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
            default -> rotation;
        };
    }

    private static Profile profile(StructureTemplate template) {
        List<StructureTemplate.Palette> palettes = ((StructureTemplateAccessor) template).sect$palettes();
        // A randomized palette can change whether a wall is present at placement time.
        if (palettes.size() != 1) return Profile.EMPTY;
        StructureTemplate.Palette palette = palettes.getFirst();
        Vec3i size = template.getSize();
        List<StructureTemplate.StructureBlockInfo> tops = palette.blocks(Blocks.POLISHED_DEEPSLATE_SLAB).stream()
                .filter(info -> perimeter(info.pos(), size) && info.pos().getY() >= 3).toList();
        if (tops.isEmpty()) return Profile.EMPTY;
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (StructureTemplate.StructureBlockInfo block : palette.blocks())
            if (perimeter(block.pos(), size) && !block.state().isAir() && !block.state().is(Blocks.STRUCTURE_VOID))
                blocks.put(block.pos(), block.state());
        Set<BlockPos> walls = new LinkedHashSet<>();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (StructureTemplate.StructureBlockInfo top : tops) {
            BlockPos cap = top.pos();
            if (SectWallPiece.wallColumn(blocks.getOrDefault(cap.below(2), air), blocks.getOrDefault(cap.below(), air), top.state()))
                walls.add(cap.below(3));
        }
        return walls.isEmpty() ? Profile.EMPTY : new Profile(walls, Set.copyOf(blocks.keySet()));
    }

    private static boolean perimeter(BlockPos pos, Vec3i size) {
        return pos.getX() == 0 || pos.getZ() == 0 || pos.getX() == size.getX() - 1 || pos.getZ() == size.getZ() - 1;
    }

    record Opening(PoolElementStructurePiece owner, BlockPos deck, Direction facing) {
    }

    private record Profile(Set<BlockPos> walls, Set<BlockPos> blocks) {
        private static final Profile EMPTY = new Profile(Set.of(), Set.of());
    }
}
