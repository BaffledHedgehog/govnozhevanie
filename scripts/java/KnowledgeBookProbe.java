package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.impl.networking.UntrackedPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Console-only native knowledge-book use and outgoing effect/slot packet checks. */
public final class KnowledgeBookProbe implements ModInitializer {
    private int checks, ticks;
    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks != 80) return;
            var level = server.overworld();
            var actor = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), "GV2BookProbe"),
                    ClientInformation.createDefault());
            var packets = new ArrayList<Packet<?>>();
            actor.connection = new RecordingListener(actor, packets);
            actor.initInventoryMenu();
            actor.setPos(40.5, 85, .5);
            level.players().add(actor);
            server.getPlayerList().getPlayers().add(actor);
            String failure = null;
            try {
                for (var mode : List.of(GameType.SURVIVAL, GameType.CREATIVE)) {
                    actor.setGameMode(mode);
                    for (var hand : InteractionHand.values()) {
                        for (var name : StoryRecipeMigration.BOOK_RECIPES) {
                            var book = new ItemStack(Items.KNOWLEDGE_BOOK, hand == InteractionHand.MAIN_HAND ? 1 : 4);
                            var recipes = StoryRecipeMigration.bookRecipes(name);
                            book.set(DataComponents.RECIPES, recipes);
                            var before = book.copy();
                            actor.setItemInHand(hand, book);
                            for (int repeat = 0; repeat < 2; repeat++) {
                                packets.clear();
                                require(Items.KNOWLEDGE_BOOK.use(level, actor, hand).consumesAction(), "use success");
                                require(ItemStack.matches(before, actor.getItemInHand(hand)), "book/components/count preserved");
                                require(recipes.stream().allMatch(actor.getRecipeBook()::contains), "native recipe unlocks");
                                var slots = packets.stream().filter(ClientboundSetPlayerInventoryPacket.class::isInstance)
                                        .map(ClientboundSetPlayerInventoryPacket.class::cast).toList();
                                require(slots.size() == 1 && slots.getFirst().slot() == (hand == InteractionHand.MAIN_HAND ? 0 : 40)
                                        && ItemStack.matches(before, slots.getFirst().contents()), "client consumption corrected in used hand");
                                var particles = packets.stream().filter(ClientboundLevelParticlesPacket.class::isInstance)
                                        .map(ClientboundLevelParticlesPacket.class::cast).toList();
                                require(particles.size() == 1, "one particle burst");
                                var p = particles.getFirst();
                                require(p.particle() == ParticleTypes.HAPPY_VILLAGER && p.count() == 20
                                        && p.x() == actor.getX() && p.y() == actor.getY() + 1 && p.z() == actor.getZ()
                                        && p.xDist() == .4f && p.yDist() == .7f && p.zDist() == .4f
                                        && p.xMaxSpeed() == 0 && p.yMaxSpeed() == 0 && p.zMaxSpeed() == 0, "particle position/spread/count");
                                var sounds = packets.stream().filter(ClientboundSoundPacket.class::isInstance)
                                        .map(ClientboundSoundPacket.class::cast).toList();
                                require(sounds.size() == 1 && sounds.getFirst().getSound().value() == SoundEvents.PLAYER_LEVELUP,
                                        "single native levelup sound");
                            }
                        }
                        var empty = new ItemStack(Items.KNOWLEDGE_BOOK);
                        actor.setItemInHand(hand, empty);
                        packets.clear();
                        require(!Items.KNOWLEDGE_BOOK.use(level, actor, hand).consumesAction(), "empty book fails");
                        require(actor.getItemInHand(hand).getCount() == 1, "failed use preserves book");
                        require(packets.stream().noneMatch(p -> p instanceof ClientboundLevelParticlesPacket
                                || p instanceof ClientboundSoundPacket), "failed use has no effect/sound");
                    }
                }
            } catch (Throwable error) { failure = error.toString(); error.printStackTrace(); }
            finally {
                level.players().remove(actor);
                server.getPlayerList().getPlayers().remove(actor);
                actor.getInventory().clearContent();
            }
            try {
                Files.writeString(Path.of(System.getProperty("gv2.bookResult")),
                        "{\"pass\":" + (failure == null) + ",\"checks\":" + checks + "}");
            } catch (java.io.IOException error) { throw new RuntimeException(error); }
            System.out.println("GV2_KNOWLEDGE_BOOK_PROBE " + (failure == null ? "PASS " + checks : "FAIL " + failure));
            server.halt(false);
        });
    }
    private void require(boolean result, String message) {
        if (!result) throw new AssertionError(message);
        checks++;
    }
    private static final class RecordingListener extends ServerGamePacketListenerImpl implements UntrackedPacketListener {
        private final List<Packet<?>> packets;
        RecordingListener(ServerPlayer actor, List<Packet<?>> packets) {
            super(actor.level().getServer(), new Connection(PacketFlow.SERVERBOUND), actor,
                    CommonListenerCookie.createInitial(actor.getGameProfile(), false));
            this.packets = packets;
        }
        @Override public void send(Packet<?> packet) { packets.add(packet); }
        @Override public void send(Packet<?> packet, io.netty.channel.ChannelFutureListener listener) { packets.add(packet); }
    }
}
