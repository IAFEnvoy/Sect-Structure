package com.iafenvoy.mxt.sect.command;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.world.structure.sect.mountain.MountainRoadDiagnostics;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.List;

public final class SectTestCommand {
    private static final int ROAD_RADIUS = 96;
    private static final int ROAD_RESULT_LIMIT = 5;

    private SectTestCommand() {
    }

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(Sect.MOD_ID)
                .then(Commands.literal("test")
                        .then(Commands.literal("road")
                                .executes(context -> road(context.getSource())))));
    }

    private static int road(CommandSourceStack source) {
        BlockPos origin = BlockPos.containing(source.getPosition());
        String dimension = source.getLevel().dimension().identifier().toString();
        List<MountainRoadDiagnostics.Nearby> nearby = MountainRoadDiagnostics.nearby(
                dimension, origin, ROAD_RADIUS, ROAD_RESULT_LIMIT);
        if (nearby.isEmpty()) {
            source.sendFailure(Component.translatable("commands.sect.test.road.none", ROAD_RADIUS, dimension));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("commands.sect.test.road.header", nearby.size(), ROAD_RADIUS), false);
        for (MountainRoadDiagnostics.Nearby result : nearby) {
            MountainRoadDiagnostics.Entry entry = result.entry();
            source.sendSuccess(() -> Component.translatable("commands.sect.test.road.entry",
                    entry.chunk().x(), entry.chunk().z(), result.distance(), entry.summary()), false);
            source.sendSuccess(() -> Component.translatable("commands.sect.test.road.path", entry.path()), false);
            source.sendSuccess(() -> Component.translatable("commands.sect.test.road.terrain", entry.terrain()), false);
        }
        return nearby.size();
    }
}
