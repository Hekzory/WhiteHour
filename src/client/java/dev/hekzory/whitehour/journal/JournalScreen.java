package dev.hekzory.whitehour.journal;

import dev.hekzory.whitehour.WhiteHour;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** A spread stays put when new entries arrive. Opening the book again gets a fresh snapshot. */
public final class JournalScreen extends Screen {
    private static final int WIDTH = 382, HEIGHT = 216, TAB = 20, RAIL = 42;
    private static final Identifier BOOK = texture("book");
    private static final Identifier MARKS = texture("marks");
    static final int INK = 0xff3b2419, RUST = 0xff873620, TEAL = 0xff20564f, RULE = 0xffbf9a66;
    private final JournalOpen open;
    private JournalState state;
    private JournalSpread spread;
    private List<Page> chapter = List.of();
    private float scale;
    private int left, top;

    public JournalScreen(JournalOpen open) {
        super(Component.translatable("item.whitehour.field_journal"));
        this.open = open;
        state = open.state();
    }

    static Identifier texture(String name) {
        return Identifier.fromNamespaceAndPath(WhiteHour.ID, "textures/gui/journal/" + name + ".png");
    }

    static Component text(String name, Object... args) {
        return Component.translatable("whitehour.journal." + name, args);
    }

    @Override
    protected void init() {
        // Reserve the same space for every spread so the tabs never move between chapters.
        int bookWidth = WIDTH + (state.items().size() > 1 ? RAIL : 0);
        scale = Math.min(1, Math.min((float) width / bookWidth, (float) height / (HEIGHT + TAB)));
        left = Math.round((width - bookWidth * scale) / 2);
        top = Math.round((height - (HEIGHT - TAB) * scale) / 2);
        Page page = state.current();
        spread = new JournalSpread(open, page, font, minecraft.level);
        if (page == null) return;
        read(page);
        chapter = state.pages(page.section());
        int x = 10;
        for (Section section : Section.values()) {
            var pages = state.pages(section);
            if (pages.isEmpty()) continue;
            sectionTab(section, x, pages.stream().anyMatch(state::unread));
            x += 80;
        }
        if (chapter.size() > 1) {
            for (int i = 0; i < chapter.size(); i++) entryTab(chapter.get(i), i);
            arrow(-1, 202);
            arrow(1, 347);
        }
        Page back = state.returnTo();
        if (page.section() == Section.ITEMS && back != null) {
            var label = text("back", JournalSpread.title(back));
            button(224, 176, 122, 19, label, back, g -> fit(g, label, 285, 182, 116, RUST));
        }
    }

    private void read(Page page) {
        JournalState next = state.read(page);
        if (next == state) return;
        if (ClientPlayNetworking.canSend(JournalRead.TYPE)) ClientPlayNetworking.send(new JournalRead(page, state));
        state = next;
    }

    private void show(Page page) {
        if (page == state.current()) return;
        read(page);
        rebuildWidgets();
    }

    private Page neighbour(int delta) {
        return chapter.get(Math.floorMod(chapter.indexOf(state.current()) + delta, chapter.size()));
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (chapter.size() > 1 && (key.isLeft() || key.isRight())) {
            show(neighbour(key.isLeft() ? -1 : 1));
            return true;
        }
        return super.keyPressed(key);
    }

    @Override
    public Component getNarrationMessage() {
        return spread == null ? title : spread.narration();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(left, top).scale(scale);
        g.blit(GuiPipeline.TEXTURED, BOOK, 0, 0, 0, 0, WIDTH, HEIGHT, WIDTH, HEIGHT);
        spread.draw(g, (g.mouseX() - left) / scale, (g.mouseY() - top) / scale);
        if (chapter.size() > 1 && (state.current().section() != Section.ITEMS || state.returnTo() == null)) {
            int index = chapter.indexOf(state.current()) + 1;
            center(g, Component.literal(index + " / " + chapter.size()), 285, 182, RUST);
        }
        super.extractRenderState(g);
        pose.popMatrix();
    }

    private void sectionTab(Section section, int x, boolean unread) {
        boolean active = state.current().section() == section;
        int color = switch (section) {
            case ITEMS -> 0xff805037;
            case MIST -> 0xff345e5b;
            case ENCOUNTERS -> 0xff56435a;
        };
        var label = text(section.name().toLowerCase(Locale.ROOT));
        button(x, -TAB, 77, TAB, label, state.last(section), g -> {
            g.fill(x, -TAB, x + 77, 0, INK);
            g.fill(x + 1, 1 - TAB, x + 76, 0, active ? 0xfff4dfae : color);
            g.fill(x + 3, 3 - TAB, x + 74, 4 - TAB, active ? RULE : 0x50fff2cd);
            center(g, label, x + 38, -13, active ? INK : 0xfffff5dc);
            if (unread) corner(g, x + 76, 1 - TAB);
        });
    }

    private void entryTab(Page page, int index) {
        boolean active = page == state.current();
        var title = JournalSpread.title(page);
        if (page.section() == Section.ITEMS) {
            int y = 14 + 38 * index;
            button(WIDTH, y, RAIL, 34, title, page, g -> {
                g.fill(WIDTH, y, WIDTH + RAIL, y + 34, INK);
                g.fill(WIDTH, y + 1, WIDTH + RAIL - 1, y + 32, active ? 0xfff7e6b4 : 0xffcfb37e);
                mark(g, page, WIDTH + 13, y + 3);
                fit(g, text(page.getSerializedName()), WIDTH + 21, y + 21, RAIL - 6, active ? RUST : INK);
                if (state.unread(page)) corner(g, WIDTH + RAIL - 1, y + 1);
            });
        } else {
            int y = 133 + 20 * index;
            button(22, y, 154, 18, title, page, g -> {
                if (active) {
                    g.fill(22, y, 176, y + 18, 0x20873b1b);
                    g.fill(22, y, 23, y + 18, RUST);
                }
                mark(g, page, 27, y + 1);
                g.text(font, title, 48, y + 5, active ? RUST : INK, false);
                if (state.unread(page)) corner(g, 175, y + 1);
            });
        }
    }

    private void arrow(int delta, int x) {
        var label = Component.translatable(delta < 0 ? "book.page_button.previous" : "book.page_button.next");
        button(x, 176, 20, 19, label, neighbour(delta), g -> {
            for (int i = -3; i <= 3; i++) {
                int u = x + 9 + delta * (2 - Math.abs(i));
                g.fill(u, 185 + i, u + 2, 186 + i, RUST);
            }
        });
    }

    // Vanilla widgets handle focus, narration, click sounds and keyboard activation in screen space.
    private void button(int x, int y, int w, int h, Component label, Page target, Consumer<GuiGraphicsExtractor> draw) {
        int ax = Math.round(x * scale), ay = Math.round(y * scale);
        addRenderableWidget(new Button(left + ax, top + ay, Math.round((x + w) * scale) - ax,
                Math.round((y + h) * scale) - ay, label, ignored -> show(target), supplier -> supplier.get()) {
            @Override protected void extractContents(GuiGraphicsExtractor graphics) {
                draw.accept(graphics);
                if (isHighlighted()) graphics.outline(x, y, w, h, 0xffc06330);
            }
        });
    }

    private void center(GuiGraphicsExtractor g, Component label, int x, int y, int color) {
        g.text(font, label, x - font.width(label) / 2, y, color, false);
    }

    private void fit(GuiGraphicsExtractor g, Component label, int x, int y, int width, int color) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y).scale(Math.min(1, (float) width / font.width(label)));
        center(g, label, 0, 0, color);
        pose.popMatrix();
    }

    private static void mark(GuiGraphicsExtractor g, Page page, int x, int y) {
        g.blit(GuiPipeline.TEXTURED, MARKS, x, y, page.ordinal() * 16, 0, 16, 16, 144, 16);
    }

    private static void corner(GuiGraphicsExtractor g, int right, int y) {
        for (int i = 0; i < 7; i++) {
            g.fill(right - 7 + i, y + i, right, y + i + 1, 0xffad391f);
            g.fill(right - 7 + i, y + i, right - 6 + i, y + i + 1, 0xffffdd8f);
        }
    }
}
