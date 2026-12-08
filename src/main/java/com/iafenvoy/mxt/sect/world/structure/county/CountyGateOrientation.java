package com.iafenvoy.mxt.sect.world.structure.county;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;

public final class CountyGateOrientation {
    private static final ScopedValue<List<Vec3>> APPROACHES = ScopedValue.newInstance();

    private CountyGateOrientation() {
    }

    static Optional<Structure.GenerationStub> start(JigsawStructure jigsaw, Structure.GenerationContext anchor, List<Vec3> roads) {
        if (roads.isEmpty()) return jigsaw.findGenerationPoint(anchor);
        return ScopedValue.where(APPROACHES, roads).call(() -> jigsaw.findGenerationPoint(anchor));
    }

    public static Rotation choose(Rotation seeded, StructurePoolElement base, StructureTemplateManager templates) {
        if (!APPROACHES.isBound()) return seeded;
        List<Direction> gates = base.getShuffledJigsawBlocks(templates, BlockPos.ZERO, Rotation.NONE, RandomSource.create(0)).stream()
                .filter(socket -> socket.target().equals(CityStructure.APPROACH)).map(CityStructure::facing).toList();
        if (gates.size() != 2 || gates.stream().anyMatch(gate -> gate.getAxis().isVertical())) return seeded;
        Rotation best = seeded;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (Rotation turn : Rotation.values()) {
            Rotation candidate = seeded.getRotated(turn);
            Direction first = candidate.rotate(gates.getFirst()), second = candidate.rotate(gates.getLast());
            double score = 0;
            for (Vec3 road : APPROACHES.get()) {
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
}
