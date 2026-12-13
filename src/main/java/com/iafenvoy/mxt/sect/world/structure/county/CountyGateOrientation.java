package com.iafenvoy.mxt.sect.world.structure.county;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;

public final class CountyGateOrientation {
    private static final ScopedValue<Approaches> APPROACHES = ScopedValue.newInstance();

    private CountyGateOrientation() {
    }

    static Optional<Structure.GenerationStub> start(JigsawStructure jigsaw, Structure.GenerationContext anchor, ChunkPos root, BlockPos site, List<Vec3> roads) {
        if (roads.isEmpty()) return jigsaw.findGenerationPoint(anchor);
        return ScopedValue.where(APPROACHES, new Approaches(anchor, root, site, roads)).call(() -> jigsaw.findGenerationPoint(anchor));
    }

    public static Rotation choose(Structure.GenerationContext context, Rotation seeded, StructurePoolElement base) {
        if (!APPROACHES.isBound() || APPROACHES.get().context() != context) return seeded;
        Approaches options = APPROACHES.get();
        List<StructureTemplate.JigsawBlockInfo> sockets = base.getShuffledJigsawBlocks(context.structureTemplateManager(), BlockPos.ZERO, Rotation.NONE, RandomSource.create(0));
        List<StructureTemplate.JigsawBlockInfo> gates = sockets.stream().filter(socket -> socket.target().equals(CityStructure.APPROACH)).toList();
        StructureTemplate.JigsawBlockInfo center = sockets.stream().filter(socket -> socket.name().equals(CityStructure.CENTER)).findFirst().orElse(null);
        if (center == null || gates.size() != 2 || gates.stream().anyMatch(gate -> CityStructure.facing(gate).getAxis().isVertical()))
            return seeded;
        Rotation best = seeded;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (Rotation turn : Rotation.values()) {
            Rotation candidate = seeded.getRotated(turn);
            Direction first = candidate.rotate(CityStructure.facing(gates.getFirst())), second = candidate.rotate(CityStructure.facing(gates.getLast()));
            boolean fits = gates.stream().allMatch(gate -> {
                BlockPos door = options.site.offset(gate.info().pos().subtract(center.info().pos()).rotate(candidate));
                Direction outward = candidate.rotate(CityStructure.facing(gate));
                BlockPos end = door.relative(outward, CountyRoads.GATE_APPROACH_LENGTH);
                return CityStructure.withinReferences(options.root, BoundingBox.fromCorners(door, end).inflatedBy(3, 0, 3));
            });
            if (!fits) continue;
            double score = 0;
            for (Vec3 road : options.roads()) {
                score += Math.max(first.getStepX() * road.x + first.getStepZ() * road.z,
                        second.getStepX() * road.x + second.getStepZ() * road.z);
            }
            if (score > bestScore + 1e-9) {
                best = candidate;
                bestScore = score;
            }
        }
        return best;
    }

    private record Approaches(Structure.GenerationContext context, ChunkPos root, BlockPos site, List<Vec3> roads) {
    }
}
