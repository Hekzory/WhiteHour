package dev.hekzory.whitehour.journal;

import static dev.hekzory.whitehour.journal.JournalScreen.*;

import dev.hekzory.whitehour.world.InstrumentTooltips;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Lay out translated text and resolve recipe slots once per page turn or resize. */
final class JournalSpread {
    private static final int COLUMN = 158;
    private record Line(FormattedCharSequence text, int y, int ink, int swatch) {}
    private record Slot(ItemStack stack, int x, int y) {}
    private final List<Line> lines = new ArrayList<>();
    private final List<Slot> slots = new ArrayList<>();
    private final Page page;
    private final Font font;
    private final Identifier picture;
    private final Component heading;
    private final MutableComponent narration;
    private final boolean index;
    private Component caption;
    private JournalRecipe recipe;
    private int cursor;

    JournalSpread(JournalOpen open, Page page, Font font, Level level) {
        this.page = page;
        this.font = font;
        heading = title(page);
        narration = heading.copy();
        picture = texture(page == null ? "blank" : page.getSerializedName());
        index = page != null && open.state().pages(page.section()).size() > 1;
        if (page == null) {
            paragraph(text("empty"), INK);
        } else if (page.section() == Section.ITEMS) {
            recipe = JournalRecipe.find(open.displayId(page));
            if (recipe != null) layoutRecipe();
            instructions(open, level);
        } else {
            if (page == Page.WISP || page == Page.FIGURE) caption = text("rumor." + page.getSerializedName());
            // Signal is a comparison with the wisp, even when the lantern was used first.
            for (var fact : open.state().observations()) {
                if (fact.page() == page && fact != Observation.SIGNAL) note(fact);
            }
            if (page == Page.WISP && open.state().has(Observation.SIGNAL)) note(Observation.SIGNAL);
        }
        if (caption != null) narration.append("\n").append(caption);
    }

    static Component title(Page page) {
        if (page == null) return Component.translatable("item.whitehour.field_journal");
        return switch (page) {
            case LANTERN -> Component.translatable("block.whitehour.ward_lantern");
            case GAUGE -> Component.translatable("block.whitehour.gauge_post");
            case CLOCK -> Component.translatable("item.whitehour.mist_clock");
            default -> text(page.getSerializedName());
        };
    }

    Component narration() { return narration; }

    private void note(Observation observation) {
        boolean first = lines.isEmpty();
        if (!first) {
            cursor += 13;
            paragraph(text("later"), RUST);
            cursor += 3;
        }
        paragraph(text("note." + observation.getSerializedName()), first ? INK : TEAL);
    }

    private void instructions(JournalOpen open, Level level) {
        Component use = Component.keybind("key.use");
        switch (page) {
            case LANTERN -> {
                supportRow(InstrumentTooltips.supports(level, false), 147);
                supportRow(InstrumentTooltips.supports(level, true), 170);
                part("placement", text("placement.body"));
                part("ward", text(open.chargeSeconds() == 0 ? "ward.instant" : "ward.body",
                        open.radius(), open.chargeSeconds()));
                part("signal", text("signal.body", Component.keybind("key.sneak"), use));
            }
            case GAUGE -> {
                caption = text("gauge.tip");
                part("survey", text("survey.body", use));
                part("boundary", text("boundary.body"));
                part("post", text("post.body"));
            }
            case CLOCK -> {
                caption = text("clock.tip");
                paragraph(text("dial"), TEAL);
                cursor += 2;
                sector("clear", 0xffffedbc);
                sector("warning", 0xffe6a02a);
                sector("whiteout", 0xff324966);
                sector("retreat", 0xff83c9df);
                part("hand", text("hand.body", use));
                part("time", text("time.body", Component.translatable("whitehour.settings.hints.clock")));
            }
            default -> throw new IllegalArgumentException(page.name());
        }
    }

    private void sector(String phase, int color) {
        paragraph(Component.translatable("whitehour.tooltip.dial." + phase), INK, color);
    }

    private void part(String label, Component body) {
        if (!lines.isEmpty()) cursor += 7;
        paragraph(text(label), TEAL);
        cursor += 2;
        paragraph(body, INK);
    }

    private void paragraph(Component value, int ink) { paragraph(value, ink, 0); }

    private void paragraph(Component value, int ink, int swatch) {
        narration.append("\n").append(value);
        for (var line : font.split(value, COLUMN - (swatch == 0 ? 0 : 12))) {
            lines.add(new Line(line, cursor, ink, swatch));
            cursor += page != null && page.section() == Section.ITEMS ? 11 : 13;
        }
    }

    private void layoutRecipe() {
        int left = 98 - (recipe.width() * 18 + 46) / 2;
        int top = 104 - recipe.height() * 9;
        for (int i = 0; i < recipe.inputs().size(); i++) {
            var stack = recipe.inputs().get(i);
            slots.add(new Slot(stack, left + i % recipe.width() * 18, top + i / recipe.width() * 18));
            if (!stack.isEmpty()) narration.append("\n").append(stack.getHoverName());
        }
        slots.add(new Slot(recipe.result(), left + recipe.width() * 18 + 26, 95));
    }

    private void supportRow(List<ItemStack> examples, int y) {
        int x = 177 - 18 * examples.size();
        for (var stack : examples) {
            slots.add(new Slot(stack, x, y));
            x += 18;
        }
    }

    void draw(GuiGraphicsExtractor g, float mouseX, float mouseY) {
        if (page != null && page.section() == Section.ITEMS) {
            drawRecipe(g, mouseX, mouseY);
        } else {
            int w = index ? 102 : 136, h = index ? 69 : 92;
            illustration(g, 99 - w / 2, index ? 14 : 41, w, h);
            if (caption != null) caption(g, index ? 89 : 144, 0xff71462f);
            if (index) rule(g, text(page.section() == Section.MIST ? "mist" : "encounters"), 118);
        }
        int y = page == null ? 68 : page.section() == Section.ITEMS ? 19 : 27;
        g.text(font, heading, 207, y, RUST, false);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(207, y + 19);
        // Keep room for navigation with wide fonts or long, remapped key names.
        pose.scale(Math.min(1, (155f - y) / Math.max(1, cursor)));
        for (var line : lines) {
            if (line.swatch != 0) {
                g.fill(0, line.y, 7, line.y + 7, 0xff86623e);
                g.fill(1, line.y + 1, 6, line.y + 6, line.swatch);
            }
            g.text(font, line.text, line.swatch == 0 ? 0 : 12, line.y, line.ink, false);
        }
        pose.popMatrix();
    }

    private void illustration(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        g.blit(GuiPipeline.TEXTURED, picture, x, y, 0, 0, w, h, 156, 106, 156, 106);
    }

    private void caption(GuiGraphicsExtractor g, int y, int ink) {
        for (var line : font.split(caption, COLUMN)) {
            g.text(font, line, 99 - font.width(line) / 2, y, ink, false);
            y += 11;
        }
    }

    private void rule(GuiGraphicsExtractor g, Component label, int y) {
        int half = font.width(label) / 2;
        g.fill(21, y + 3, 93 - half, y + 4, RULE);
        g.fill(105 + half, y + 3, 177, y + 4, RULE);
        g.text(font, label, 99 - half, y, 0xff78482b, false);
    }

    private void drawRecipe(GuiGraphicsExtractor g, float mouseX, float mouseY) {
        illustration(g, 65, 13, 68, 46);
        if (recipe == null) {
            g.textWithWordWrap(font, text("unavailable"), 22, 87, COLUMN, INK, false);
        } else {
            rule(g, text(recipe.shaped() ? "shaped" : "shapeless"), 63);
            int arrow = slots.get(recipe.inputs().size()).x - 17;
            g.fill(arrow, 104, arrow + 9, 105, RUST);
            for (int i = -4; i <= 4; i++) {
                int x = arrow + 8 - Math.abs(i);
                g.fill(x, 104 + i, x + 1, 105 + i, RUST);
            }
        }
        g.fill(21, 139, 177, 140, RULE);
        if (page == Page.LANTERN) {
            supportLabel(g, 147, "base");
            supportLabel(g, 170, "mount");
        } else caption(g, 149, TEAL);
        for (var slot : slots) {
            int x = slot.x, y = slot.y;
            boolean hover = !slot.stack.isEmpty() && mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18;
            g.fill(x, y, x + 18, y + 18, 0xff5f503e);
            g.fill(x + 1, y + 1, x + 17, y + 17, hover ? 0xffd7bc89 : 0xffa8987c);
            if (slot.stack.isEmpty()) continue;
            g.item(slot.stack, x + 1, y + 1);
            g.itemDecorations(font, slot.stack, x + 1, y + 1);
            if (hover) g.setTooltipForNextFrame(font, slot.stack, g.mouseX(), g.mouseY());
        }
    }

    private void supportLabel(GuiGraphicsExtractor g, int y, String label) {
        boolean any = slots.stream().anyMatch(slot -> slot.y == y);
        g.text(font, text(any ? label : label + ".none"), 22, y + 5, TEAL, false);
    }
}
