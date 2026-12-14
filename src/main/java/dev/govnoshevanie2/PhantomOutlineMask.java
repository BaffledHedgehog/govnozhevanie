package dev.govnoshevanie2;

import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.TextDisplayElement;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Private glyph payload projecting the eight corners of a mining proxy cube. */
public final class PhantomOutlineMask {
    private static final int CORNER_RED = 234;
    private static final int HEADER_RED = 235;
    private static final int CORNER_DEPTH_RED = 239;
    private static final int[] COPY_CORNERS = {CORNER_RED, 248, 251};
    private static final int[] COPY_HEADERS = {HEADER_RED, 249, 252};
    private static final int[] COPY_DEPTHS = {CORNER_DEPTH_RED, 250, 253};

    private final ServerPlayer viewer;
    private final ElementHolder holder = new ElementHolder();
    private final TextDisplayElement glyphs = new TextDisplayElement();
    private final ManualAttachment attachment;
    private boolean closed;

    public PhantomOutlineMask(ServerPlayer viewer, BlockPos proxy) {
        this.viewer = viewer;
        ServerLevel level = (ServerLevel) viewer.level();
        glyphs.setTextOpacity((byte) 0xFF);
        glyphs.setBackground(0);
        glyphs.setDefaultBackground(false);
        glyphs.setShadow(false);
        glyphs.setSeeThrough(true);
        glyphs.setTextAlignment(Display.TextDisplay.Align.LEFT);
        glyphs.setDisplaySize(0, 0);
        glyphs.setViewRange(128);
        glyphs.setBillboardMode(Display.BillboardConstraints.FIXED);
        glyphs.setScale(new Vector3f(0));
        glyphs.setText(payload());
        holder.addElement(glyphs);
        Vec3 center = Vec3.atCenterOf(proxy);
        attachment = new ManualAttachment(holder, level, () -> center);
        if (viewer.connection.hasClientLoaded()) holder.startWatching(viewer);
    }

    /** Reattach after client world initialization and send any dirty display state. */
    public void tick() {
        if (closed) return;
        if (!viewer.connection.hasClientLoaded()) {
            holder.stopWatching(viewer);
            return;
        }
        holder.startWatching(viewer);
        holder.tick();
    }

    public void close() {
        if (closed) return;
        closed = true;
        holder.destroy();
        if (holder.getAttachment() != null) holder.getAttachment().destroy();
    }

    private static Component payload() {
        MutableComponent text = Component.empty();
        for (int copy = 0; copy < 3; copy++) {
            for (int corner = 0; corner < 8; corner++) text.append(glyph(COPY_CORNERS[copy], corner, 0));
            text.append(glyph(COPY_HEADERS[copy], 0, 0));
            for (int corner = 0; corner < 8; corner++) text.append(glyph(COPY_DEPTHS[copy], corner, 0));
        }
        return text;
    }

    private static Component glyph(int red, int green, int blue) {
        int rgb = (red << 16) | (green << 8) | blue;
        Style style = Style.EMPTY.withFont(new FontDescription.Resource(Govnoshevanie2.id("phantom_control")))
                .withColor(TextColor.fromRgb(rgb));
        return Component.literal("\uE200").withStyle(style);
    }
}
