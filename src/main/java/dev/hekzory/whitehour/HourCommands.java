package dev.hekzory.whitehour;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.hekzory.whitehour.world.WardSystem;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.chat.Component;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandPermissionLevels;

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
        root.then(literal("time").then(argument("seconds", IntegerArgumentType.integer(1, 86400)).executes(ctx -> {
            WhiteHour.weather.remaining = IntegerArgumentType.getInteger(ctx, "seconds") * 20;
            WhiteHour.weather.setDirty();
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
        var inspect = literal("inspect").executes(ctx -> {
            WardSystem.inspect(ctx.getSource().getPlayerOrException());
            return 1;
        });
        inspect.then(argument("pos", BlockPosArgument.blockPos()).executes(ctx -> {
            var pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
            var level = ctx.getSource().getLevel();
            boolean shelter = WardSystem.sheltered(level, pos);
            boolean ward = WardSystem.warded(level, Vec3.atCenterOf(pos));
            ctx.getSource().sendSuccess(() -> Component.literal("shelter=" + shelter + " ward=" + ward), false);
            return 1;
        }));
        root.then(inspect);
        dispatcher.register(root);
    }

    private static int status(CommandSourceStack source) {
        source.sendSuccess(() -> Component.literal("White Hour · " + WhiteHour.phase() + " · "
                + WhiteHour.secondsLeft() + "s · Y " + WhiteHour.ceiling()), false);
        return 1;
    }

    private static int enter(CommandSourceStack source, Phase phase) {
        WhiteHour.weather.enter(phase, WhiteHour.config());
        WhiteHour.announce(source.getServer());
        return status(source);
    }
}
