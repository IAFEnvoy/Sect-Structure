package com.iafenvoy.mxt.sect.world.structure;

import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

public record SectJigsawStart(PoolElementStructurePiece center,
                              Consumer<StructurePiecesBuilder> generator) implements Consumer<StructurePiecesBuilder> {
    private static final ScopedValue<Structure.GenerationContext> CAPTURE = ScopedValue.newInstance();

    public static Optional<Structure.GenerationStub> capture(Structure.GenerationContext context, Supplier<Optional<Structure.GenerationStub>> place) {
        return ScopedValue.where(CAPTURE, context).call(place::get);
    }

    public static boolean captures(Structure.GenerationContext context) {
        return CAPTURE.isBound() && CAPTURE.get() == context;
    }

    @Override
    public void accept(StructurePiecesBuilder builder) {
        this.generator.accept(builder);
    }
}
