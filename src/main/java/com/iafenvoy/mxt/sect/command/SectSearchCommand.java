package com.iafenvoy.mxt.sect.command;

import com.iafenvoy.mxt.sect.Sect;
import com.iafenvoy.mxt.sect.api.SectApi;
import com.iafenvoy.mxt.sect.api.SectInfo;
import com.iafenvoy.mxt.sect.atlas.AtlasName;
import com.iafenvoy.mxt.sect.atlas.AtlasService;
import com.iafenvoy.mxt.sect.atlas.ContinentId;
import com.iafenvoy.mxt.sect.atlas.naming.AtlasNamingData;
import com.iafenvoy.mxt.sect.world.dimension.geography.CultivationRealmPlan;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

public final class SectSearchCommand {
    private static final int RESULT_LIMIT = 5;
    private static final SimpleCommandExceptionType WRONG_DIMENSION = error("wrong_dimension");
    private static final SimpleCommandExceptionType NO_CONTINENT = error("no_continent");
    private static final SimpleCommandExceptionType EMPTY_QUERY = error("empty_query");

    private record Match(AtlasName name, int x, int z, boolean planned) {
        double distance(Vec3 origin) {
            return Math.hypot(this.x - origin.x, this.z - origin.z);
        }
    }

    private SectSearchCommand() {
    }

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("sect").then(Commands.literal("search")
                .then(Commands.literal("sect").then(Commands.argument("query", StringArgumentType.greedyString())
                        .executes(ctx -> searchSects(ctx.getSource(), StringArgumentType.getString(ctx, "query")))))
                .then(Commands.literal("continent").then(Commands.argument("query", StringArgumentType.greedyString())
                        .executes(ctx -> searchContinents(ctx.getSource(), StringArgumentType.getString(ctx, "query")))))));
    }

    private static int searchContinents(CommandSourceStack source, String raw) throws CommandSyntaxException {
        String query = validate(source, raw);
        ServerLevel level = source.getLevel();
        BlockPos origin = BlockPos.containing(source.getPosition());
        AtlasNamingData naming = AtlasNamingData.get(level);
        CultivationRealmPlan plan = AtlasService.plan(level);
        Stream<Match> matches = plan.nearbySites(origin.getX(), origin.getZ()).stream()
                .map(site -> new Match(naming.continent(level.getSeed(), level.dimension().identifier(), ContinentId.of(site, level.dimension()), plan),
                        (int) site.centerX(), (int) site.centerZ(), false));
        return report(source, query, matches);
    }

    private static int searchSects(CommandSourceStack source, String raw) throws CommandSyntaxException {
        String query = validate(source, raw);
        ServerLevel level = source.getLevel();
        BlockPos origin = BlockPos.containing(source.getPosition());
        ContinentId continent = SectApi.continentAt(level, origin.getX(), origin.getZ()).orElseThrow(NO_CONTINENT::create);
        CompletableFuture<List<SectInfo>> request = SectApi.sects(level, continent);
        if (request.isDone() && !request.isCompletedExceptionally())
            return report(source, query, matches(request.join().stream()));
        if (!request.isDone()) source.sendSuccess(() -> text("searching"), false);
        request.whenComplete((sects, failure) -> {
            if (failure == null) report(source, query, matches(sects.stream()));
            else {
                Sect.LOGGER.debug("Sect search failed for continent {}", continent, failure);
                source.sendFailure(text("failed"));
            }
        });
        return 1;
    }

    private static Stream<Match> matches(Stream<SectInfo> entries) {
        return entries.map(sect -> new Match(sect.name(), sect.position().getX(), sect.position().getZ(),
                sect.status() == SectInfo.Status.PLANNED));
    }

    private static int report(CommandSourceStack source, String query, Stream<Match> matches) {
        Vec3 origin = source.getPosition();
        List<Match> results = matches
                .filter(match -> normalize(match.name.zh()).contains(query) || normalize(match.name.en()).contains(query))
                .sorted(Comparator.comparingDouble((Match match) -> match.distance(origin))
                        .thenComparingInt(Match::x).thenComparingInt(Match::z))
                .limit(RESULT_LIMIT).toList();
        if (results.isEmpty()) source.sendFailure(text("not_found", query));
        for (Match match : results) {
            MutableComponent coordinates = ComponentUtils.wrapInSquareBrackets(Component.translatable("chat.coordinates", match.x, "~", match.z))
                    .withStyle(style -> style.withColor(ChatFormatting.GREEN)
                            .withClickEvent(new ClickEvent.SuggestCommand("/tp @s " + match.x + " ~ " + match.z))
                            .withHoverEvent(new HoverEvent.ShowText(Component.translatable("chat.coordinates.tooltip"))));
            MutableComponent name = Component.translatableWithFallback("commands.sect.search.name", "%2$s", match.name.zh(), match.name.en());
            source.sendSuccess(() -> text(match.planned ? "planned_result" : "result",
                    name, coordinates, (int) match.distance(origin)), false);
        }
        return results.size();
    }

    private static String validate(CommandSourceStack source, String raw) throws CommandSyntaxException {
        if (!AtlasService.supported(source.getLevel())) throw WRONG_DIMENSION.create();
        String query = normalize(raw);
        if (query.isEmpty()) throw EMPTY_QUERY.create();
        return query;
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
    }

    private static SimpleCommandExceptionType error(String key) {
        return new SimpleCommandExceptionType(text(key));
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("commands.sect.search." + key, args);
    }
}
