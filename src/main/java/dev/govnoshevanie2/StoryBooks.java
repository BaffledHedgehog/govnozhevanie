package dev.govnoshevanie2;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.component.WrittenBookContent;

import java.util.ArrayList;
import java.util.List;

/** Page components stay translatable on the client; opening never resolves them in server language. */
public final class StoryBooks {
    private StoryBooks() {}
    public static Item.Properties properties(Item.Properties properties, String journal) {
        return properties.stacksTo(64)
                .component(DataComponents.WRITTEN_BOOK_CONTENT, writtenContent(journal))
                .component(DataComponents.TOOLTIP_DISPLAY,
                        TooltipDisplay.DEFAULT.withHidden(DataComponents.WRITTEN_BOOK_CONTENT, true));
    }

    static boolean refresh(ItemStack stack, String journal) {
        WrittenBookContent latest = writtenContent(journal);
        if (latest.equals(stack.get(DataComponents.WRITTEN_BOOK_CONTENT))) return false;
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, latest);
        stack.set(DataComponents.TOOLTIP_DISPLAY,
                TooltipDisplay.DEFAULT.withHidden(DataComponents.WRITTEN_BOOK_CONTENT, true));
        return true;
    }

    private static WrittenBookContent writtenContent(String journal) {
        var pages = new ArrayList<Component>();
        if (journal.equals("lost_engineer")) {
            for(int page=1;page<=3;page++)pages.add(text("lost_engineer.page."+page,ChatFormatting.BLACK));
        } else if (journal.equals("basic_microprocessor")) {
            pages.add(text("basic_microprocessor.intro",ChatFormatting.BLACK));
            for(int page=1;page<=3;page++) {
                pages.add(text("basic_microprocessor.page."+page,ChatFormatting.BLACK));
                pages.add(text("basic_microprocessor.note."+page,ChatFormatting.BLACK));
            }
            pages.add(text("basic_microprocessor.outro",ChatFormatting.BLACK));
        } else if (journal.equals("advanced_microprocessor")) {
            pages.add(text("advanced_microprocessor.page.1",ChatFormatting.BLACK));
            pages.add(text("advanced_microprocessor.page.2",ChatFormatting.BLACK));
        } else if (journal.equals("alchemist")) {
            for (int page = 1; page <= 4; page++) pages.add(text("alchemist.page." + page, ChatFormatting.BLACK));
            pages.add(text("alchemist.hint.before", ChatFormatting.RED)
                    .append(text("alchemist.hint.lens", ChatFormatting.GREEN))
                    .append(text("alchemist.hint.between", ChatFormatting.RED))
                    .append(text("alchemist.hint.scope", ChatFormatting.GREEN)));
        } else if (journal.equals("necromancer")) {
            pages.add(text("necromancer.page.1",ChatFormatting.BLACK));
            pages.add(text("necromancer.page.2",ChatFormatting.BLACK));
            pages.add(text("necromancer.page.3.before",ChatFormatting.BLACK)
                    .append(text("necromancer.page.3.mob",ChatFormatting.RED))
                    .append(text("necromancer.page.3.between",ChatFormatting.BLACK))
                    .append(text("necromancer.page.3.fortress",ChatFormatting.RED)));
            pages.add(text("necromancer.page.4.before",ChatFormatting.BLACK)
                    .append(text("necromancer.page.4.skeleton",ChatFormatting.RED))
                    .append(text("necromancer.page.4.between",ChatFormatting.BLACK))
                    .append(text("necromancer.page.4.rarity",ChatFormatting.RED))
                    .append(text("necromancer.page.4.after",ChatFormatting.BLACK)));
            pages.add(text("necromancer.page.5",ChatFormatting.BLACK));
        } else if (journal.equals("engineer")) {
            pages.add(text("engineer.before", ChatFormatting.BLACK)
                    .append(text("engineer.hint", ChatFormatting.RED))
                    .append(text("engineer.after", ChatFormatting.BLACK)));
            pages.add(text("engineer.note", ChatFormatting.GRAY));
            pages.add(text("engineer.research", ChatFormatting.BLACK));
            pages.add(text("engineer.nether.before", ChatFormatting.BLACK)
                    .append(text("engineer.nether.resonator", ChatFormatting.RED))
                    .append(text("engineer.nether.after", ChatFormatting.BLACK)));
        } else {
            pages.add(text("librarian.page.1", ChatFormatting.BLACK));
            pages.add(text("librarian.page.2", ChatFormatting.BLACK)
                    .append(Component.literal("\n\n")).append(text("librarian.hint", ChatFormatting.RED)));
            if (journal.equals("librarian_ii")) {
                pages.add(text("librarian_ii.page.3", ChatFormatting.BLACK));
                pages.add(text("librarian_ii.page.4", ChatFormatting.BLACK));
                pages.add(text("librarian_ii.before", ChatFormatting.BLACK)
                        .append(text("librarian_ii.scope", ChatFormatting.RED))
                        .append(text("librarian_ii.after", ChatFormatting.BLACK)));
            }
        }
        List<Filterable<Component>> filtered = pages.stream().map(Filterable::passThrough).toList();
        return new WrittenBookContent(Filterable.passThrough(""), "", 0, filtered, true);
    }
    private static MutableComponent text(String key, ChatFormatting color) {
        return Component.translatable("story.govnoshevanie2." + key)
                .withStyle(style -> style.withColor(color).withItalic(false));
    }
}
