package dev.govnoshevanie2;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.component.WrittenBookContent;

import java.util.ArrayList;
import java.util.List;

/** Page components stay translatable on the client; opening never resolves them in server language. */
public final class StoryBooks {
    private StoryBooks() {}
    public static Item.Properties properties(Item.Properties properties, String journal) {
        var pages = new ArrayList<Component>();
        if (journal.equals("alchemist")) {
            for (int page = 1; page <= 4; page++) pages.add(text("alchemist.page." + page, ChatFormatting.BLACK));
            pages.add(text("alchemist.hint.before", ChatFormatting.RED)
                    .append(text("alchemist.hint.lens", ChatFormatting.YELLOW))
                    .append(text("alchemist.hint.between", ChatFormatting.RED))
                    .append(text("alchemist.hint.scope", ChatFormatting.YELLOW)));
        } else if (journal.equals("engineer")) {
            pages.add(text("engineer.before", ChatFormatting.BLACK)
                    .append(text("engineer.hint", ChatFormatting.RED))
                    .append(text("engineer.after", ChatFormatting.WHITE)));
            pages.add(text("engineer.note", ChatFormatting.GRAY));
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
        return properties.stacksTo(64)
                .component(DataComponents.WRITTEN_BOOK_CONTENT,
                        new WrittenBookContent(Filterable.passThrough(""), "", 0, filtered, true))
                .component(DataComponents.TOOLTIP_DISPLAY,
                        TooltipDisplay.DEFAULT.withHidden(DataComponents.WRITTEN_BOOK_CONTENT, true));
    }
    private static MutableComponent text(String key, ChatFormatting color) {
        return Component.translatable("story.govnoshevanie2." + key)
                .withStyle(style -> style.withColor(color).withItalic(false));
    }
}
