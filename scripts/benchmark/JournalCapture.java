package dev.hekzory.capture;

import dev.hekzory.whitehour.journal.JournalOpen;
import dev.hekzory.whitehour.journal.JournalScreen;
import dev.hekzory.whitehour.journal.JournalState;
import dev.hekzory.whitehour.journal.Observation;
import dev.hekzory.whitehour.journal.Page;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;

/** Keep journal references out of the capture classes loaded against older releases. */
final class JournalCapture {
    private static boolean requested;
    private static JournalScreen book;
    private static boolean turned;

    static boolean ready(Minecraft game, String name) throws ReflectiveOperationException {
        game.gui.toastManager().clear();
        if (!requested) {
            if (!game.player.getMainHandItem().typeHolder().is(Identifier.parse("whitehour:field_journal"))) return false;
            game.gui.setScreen(null);
            if (!game.gui.hud.isHidden()) game.gui.hud.toggle();
            game.gameMode.useItem(game.player, InteractionHand.MAIN_HAND);
            requested = true;
            return false;
        }
        if (book == null) {
            if (!(game.gui.screen() instanceof JournalScreen source)) return false;
            // Pin the observation order independently of earlier, client-only encounters.
            // Keep the server's actual recipe book references and lantern settings.
            var field = JournalScreen.class.getDeclaredField("open");
            field.setAccessible(true);
            var open = (JournalOpen) field.get(source);
            if (open.lantern() < 0 || open.gauge() < 0 || open.clock() < 0) {
                throw new IllegalStateException("Missing journal recipe");
            }
            var state = new JournalState(List.of(Observation.HEIGHT, Observation.WISP, Observation.SIGNAL,
                    Observation.PASSERBY, Observation.FIGURE), open.state().items(), List.of(), List.of()).read(Page.WISP);
            book = new JournalScreen(new JournalOpen(state, open.radius(), open.chargeSeconds(),
                    open.lantern(), open.gauge(), open.clock()));
            game.gui.setScreen(book);
            return false;
        }
        if (game.gui.screen() != book) throw new IllegalStateException("Journal closed during capture");
        if (name.equals("journal_lantern") && !turned) {
            var items = Component.translatable("whitehour.journal.items");
            var tab = book.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                    .filter(button -> button.getMessage().equals(items)).findFirst().orElseThrow();
            tab.onPress(new MouseButtonInfo(1, 0));
            turned = true;
            return false;
        }
        var title = Component.translatable(turned ? "block.whitehour.ward_lantern" : "whitehour.journal.wisp");
        if (!book.getNarrationMessage().getString().startsWith(title.getString())) {
            throw new IllegalStateException("Wrong journal spread for " + name);
        }
        return true;
    }
}
