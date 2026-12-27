package dev.hekzory.whitehour;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.hekzory.whitehour.world.WardSystem;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

final class HourCommands {
    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = literal("whitehour").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS));
        root.then(literal("status").executes(ctx -> status(ctx.getSource())));
        root.then(literal("start").executes(ctx -> enter(ctx.getSource(), Phase.WARNING)));
        root.then(literal("stop").executes(ctx -> enter(ctx.getSource(), Phase.CLEAR)));
        var phase = literal("phase");
        for (Phase next : Phase.values()) {
            phase.then(literal(next.id()).executes(ctx -> enter(ctx.getSource(), next)));
        }
        root.then(phase);
        var pattern = literal("pattern");
        for (MistPattern next : MistPattern.values()) {
            pattern.then(literal(next.getSerializedName())
                    .executes(ctx -> setPattern(ctx.getSource(), next, WhiteHour.weather.windSeed))
                    .then(argument("seed", IntegerArgument.integer(0, MistPattern.MAX_WIND_SEED))
                            .executes(ctx -> setPattern(ctx.getSource(), next, IntegerArgument.getInteger(ctx, "seed")))));
        }
        root.then(pattern);
        root.then(literal("time").then(argument("seconds", IntegerArgument.integer(1, 86400)).executes(ctx -> {
            WhiteHour.weather.setSecondsLeft(IntegerArgument.getInteger(ctx, "seconds"));
            for (var player : ctx.getSource().getServer().getPlayerList().getPlayers()) Exposure.update(player, 0);
            return status(ctx.getSource());
        })));
        root.then(literal("reload").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_ADMINS))
                .executes(ctx -> {
                    try {
                        WhiteHour.reload();
                        return status(ctx.getSource());
                    } catch (IllegalArgumentException ex) {
                        ctx.getSource().sendFailure(Component.literal(ex.getMessage()));
                        return 0;
                    }
                }));
        var inspect = literal("inspect").executes(ctx -> inspectPlayer(ctx.getSource()));
        inspect.then(argument("pos", BlockPosArgument.blockPos()).executes(ctx -> {
            var pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
            var level = ctx.getSource().getLevel();
            boolean shelter = WardSystem.sheltered(level, pos);
            boolean ward = WardSystem.warded(level, Vec3.atCenterOf(pos));
            ctx.getSource().sendSuccess(() -> Component.literal("shelter=" + shelter + " ward=" + ward), false);
            return 1;
        }));
        for (String part : new String[]{"lantern", "shelter"}) {
            inspect.then(literal(part).executes(ctx -> inspectPlayer(ctx.getSource())));
        }
        root.then(inspect);
        root.then(literal("debug").executes(ctx -> {
            var player = ctx.getSource().getPlayerOrException();
            Exposure.update(player, 0);
            WhiteHour.conditions(player).ifPresent(value -> ctx.getSource().sendSuccess(
                    () -> Component.literal(value.toString()), false));
            return status(ctx.getSource());
        }));
        root.then(literal("integrations").executes(ctx -> {
            var config = WhiteHour.config();
            ctx.getSource().sendSuccess(() -> Component.translatableWithFallback("whitehour.diagnostics.server",
                    "Server · obscurePlayerNames=%s · obscureXaeroMaps=%s · silhouettes=%s\nClient checks · /whclient integrations",
                    config.obscurePlayerNames, config.obscureXaeroMaps, config.silhouettes), false);
            return 1;
        }));
        root.then(literal("exposure").then(argument("player", EntityArgument.player())
                .then(argument("value", IntegerArgument.integer(0, 100)).executes(ctx -> {
                    var player = EntityArgument.getPlayer(ctx, "player");
                    int value = IntegerArgument.getInteger(ctx, "value");
                    var records = WhiteHour.weather.players;
                    var old = records.getOrDefault(player.getUUID(), Weather.Traveller.NEW);
                    records.put(player.getUUID(), new Weather.Traveller(value / 100.0, old.graceUntil(), old.lightDrawn()));
                    WhiteHour.weather.setDirty();
                    Exposure.update(player, 0);
                    ctx.getSource().sendSuccess(() -> Component.literal("Disorientation " + value + "%"), false);
                    return 1;
                }))));
        var target = argument("player", EntityArgument.player());
        for (String id : IllusionCue.NAMES) {
            target.then(literal(id).executes(ctx -> {
                var player = EntityArgument.getPlayer(ctx, "player");
                Component failure = Exposure.request(player, id);
                if (failure != null) {
                    ctx.getSource().sendFailure(failure);
                    return 0;
                }
                ctx.getSource().sendSuccess(() -> Component.literal("Requested " + id), false);
                return 1;
            }));
        }
        root.then(literal("event").then(target));
        dispatcher.register(root);
    }

    private static int status(CommandSourceStack source) {
        Weather weather = WhiteHour.weather;
        String pattern = weather.phase == Phase.CLEAR ? ""
                : " · " + weather.pattern.getSerializedName() + " · seed " + weather.windSeed;
        source.sendSuccess(() -> Component.literal("White Hour · " + WhiteHour.phase() + " · "
                + WhiteHour.secondsLeft() + "s · Y " + WhiteHour.ceiling() + pattern), false);
        return 1;
    }

    private static int inspectPlayer(CommandSourceStack source) throws CommandSyntaxException {
        var result = WardSystem.inspect(source.getPlayerOrException());
        source.sendSuccess(() -> result, false);
        return 1;
    }

    private static int setPattern(CommandSourceStack source, MistPattern pattern, int seed) {
        Weather weather = WhiteHour.weather;
        if (weather.phase == Phase.CLEAR) {
            source.sendFailure(Component.literal("Start a mist wave before setting its pattern"));
            return 0;
        }
        weather.pattern = pattern;
        weather.windSeed = seed;
        weather.setDirty();
        for (var player : source.getServer().getPlayerList().getPlayers()) Exposure.update(player, 0);
        return status(source);
    }

    private static int enter(CommandSourceStack source, Phase phase) {
        WhiteHour.weather.enter(phase, WhiteHour.config());
        WhiteHour.announce(source.getServer(), 0);
        return status(source);
    }
}
