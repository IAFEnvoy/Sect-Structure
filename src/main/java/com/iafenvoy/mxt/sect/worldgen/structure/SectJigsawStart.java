package com.iafenvoy.mxt.sect.worldgen.structure;

import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;

import java.util.function.Consumer;

public record SectJigsawStart(PoolElementStructurePiece center, Consumer<StructurePiecesBuilder> generator)
        implements Consumer<StructurePiecesBuilder> {
    @Override
    public void accept(StructurePiecesBuilder builder) {
        this.generator.accept(builder);
    }
}
