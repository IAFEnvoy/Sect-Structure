package com.iafenvoy.mxt.sect.world.structure.county;

import com.iafenvoy.mxt.sect.registry.structure.SectStructureTypes;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import org.jspecify.annotations.NonNull;

import java.util.Optional;

/**
 * County roads are saved as local structure starts, so each chunk places its own part of the route.
 */
public final class CountyRoadStructure extends Structure {
    public static final MapCodec<CountyRoadStructure> CODEC = simpleCodec(CountyRoadStructure::new);

    private CountyRoadStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    protected @NonNull Optional<GenerationStub> findGenerationPoint(@NonNull GenerationContext context) {
        return Optional.empty();
    }

    @Override
    public @NonNull StructureType<?> type() {
        return SectStructureTypes.COUNTY_ROAD.get();
    }
}
