package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.GameType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Server-only food ownership and lifecycle fixture. */
public final class BrainsFoodProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>(), failures = new ArrayList<>();
    private ServerLevel level;
    private ServerPlayer owner, foreign;
    private ProbePackets ownerPackets, foreignPackets;
    private boolean forced, done;
    private int age;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            level = server.overworld();
            forced = !level.getForceLoadedChunks().contains(0);
            if (forced) level.setChunkForced(0, 0, true);
            level.getChunk(0, 0);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++age < 40) return;
            try {
                if (age == 40) {
                    owner = actor("GV2BrainFoodOwn");
                    foreign = actor("GV2BrainFoodForeign");
                    ownerPackets = new ProbePackets(owner);
                    foreignPackets = new ProbePackets(foreign);
                    owner.setPos(8.5, 240, 8.5); foreign.setPos(8.5, 240, 8.5);
                    owner.setNoGravity(true); foreign.setNoGravity(true);
                    owner.setGameMode(GameType.SURVIVAL); foreign.setGameMode(GameType.SURVIVAL);
                    server.getPlayerList().getPlayers().add(owner);server.getPlayerList().getPlayers().add(foreign);
                    level.addNewPlayer(owner); level.addNewPlayer(foreign);
                    return;
                }
                if (age < 45) return;
                run("brain head is edible at full hunger and restores owner state", this::ownerConsumption);
                run("foreign brain preserves stack and rejects forged names", this::foreignConsumption);
                run("native player head with brain profile uses same ownership rule", this::nativeHeadConsumption);
                run("ordinary player head is not food", this::ordinaryHead);
            } catch (Throwable failure) {
                failure.printStackTrace(); failures.add("probe setup: " + failure);
            } finally {
                if (age >= 45) { cleanup(); finish(); }
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) { cleanup(); failures.add("server stopped before probe setup completed"); finish(); }
        });
    }

    private ServerPlayer actor(String name) {
        return ProbeActors.create(level, new GameProfile(UUID.randomUUID(), name));
    }

    private void ownerConsumption() {
        Brains.take(owner);
        owner.getFoodData().setFoodLevel(20);
        owner.getFoodData().setSaturation(8.0f);
        ItemStack brain = BrainFood.prepare(BrainBlockItem.forPlayer(owner));
        require(BrainFood.isBrain(brain), "brain profile recognized");
        owner.getInventory().setItem(owner.getInventory().getSelectedSlot(), brain);
        var use = brain.use(level, owner, InteractionHand.MAIN_HAND);
        require(use.consumesAction() && owner.isUsingItem(), "food can start while hunger is full");
        ItemStack returned = brain.finishUsingItem(level, owner);
        require(owner.getFoodData().getFoodLevel() == 20, "food level remains capped at 20");
        require(!Brains.missing(owner), "eating own brain restores MISSING");
        require(Brains.harvested(owner), "eating own brain leaves HARVESTED set this life");
        require(returned.isEmpty(), "one brain is consumed");
        owner.stopUsingItem();
        require(!Brains.harvest(foreign,owner),"curing the debuff does not permit another harvest this life");
        checks.add("full-hunger native consumption clears MISSING and preserves per-life HARVESTED");
    }

    private void foreignConsumption() {
        Brains.take(foreign);
        ItemStack source = BrainBlockItem.forPlayer(owner);
        source.setCount(2);
        source.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("forged owner name"));
        ItemStack brain = BrainFood.prepare(source);
        ItemStack before = brain.copy();
        foreignPackets.sent.clear();
        ItemStack returned = brain.finishUsingItem(level, foreign);
        require(ItemStack.matches(before, brain), "foreign brain retains exact stack components and count");
        require(ItemStack.matches(before, returned), "foreign finish returns unchanged stack");
        var poison = foreign.getEffect(MobEffects.POISON);
        require(poison != null && poison.getAmplifier() == 1 && poison.getDuration() <= 60 && poison.getDuration() > 0,
                "foreign eater receives Poison II for 60 ticks");
        require(foreignPackets.sent.stream().anyMatch(p -> p instanceof ClientboundSoundPacket sound
                        && sound.getSound().value().equals(Content.VOMITING)), "foreign eater receives vomiting sound packet");
        require(foreignPackets.sent.stream().anyMatch(p -> p instanceof ClientboundSystemChatPacket chat
                        && chat.content().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
                        && text.getKey().equals("message.govnoshevanie2.not_your_brains")
                        && chat.content().getStyle().getColor() != null
                        && chat.content().getStyle().getColor().getValue() == 0xFF5555), "foreign rejection sends red translation-key feedback");
        checks.add("forged custom name cannot override the profile UUID; foreign item is preserved");
    }

    private void nativeHeadConsumption() {
        ItemStack projected = BrainBlockItem.forPlayer(owner);
        ResolvableProfile profile = projected.get(DataComponents.PROFILE);
        ItemStack nativeHead = new ItemStack(Items.PLAYER_HEAD);
        nativeHead.set(DataComponents.PROFILE, profile);
        owner.setItemInHand(InteractionHand.MAIN_HAND,nativeHead);
        nativeHead.use(level,owner,InteractionHand.MAIN_HAND);
        ItemStack brain = nativeHead;
        require(BrainFood.isBrain(brain), "native player head with packaged brain profile recognized");
        Brains.take(owner);
        ItemStack result = brain.finishUsingItem(level, owner);
        require(result.isEmpty(), "native player head brain consumed");
        require(!Brains.missing(owner) && Brains.harvested(owner), "native form restores MISSING without resetting HARVESTED");
        checks.add("native player-head form follows the same UUID-bound consumption behavior");
    }

    private void ordinaryHead() {
        ItemStack head = BrainFood.prepare(new ItemStack(Items.PLAYER_HEAD));
        require(!BrainFood.isBrain(head), "plain player head has no brain marker");
        require(head.get(DataComponents.CONSUMABLE) == null, "plain player head has no consumable component");
        ItemStack before = head.copy();
        ItemStack result = head.finishUsingItem(level, foreign);
        require(ItemStack.matches(before, result), "ordinary head stack remains unchanged");
        checks.add("unmarked player heads remain ordinary items");
    }

    private void run(String name, Runnable test) {
        try { test.run(); } catch (Throwable failure) { failure.printStackTrace(); failures.add(name + ": " + failure); }
    }
    private static void require(boolean valid, String message) { if (!valid) throw new AssertionError(message); }
    private void cleanup() {
        if (owner != null){level.getServer().getPlayerList().getPlayers().remove(owner);owner.remove(RemovalReason.DISCARDED);}
        if (foreign != null){level.getServer().getPlayerList().getPlayers().remove(foreign);foreign.remove(RemovalReason.DISCARDED);}
        if (forced && level != null) level.setChunkForced(0, 0, false);
    }
    private void finish() {
        if (done) return;
        done = true;
        try { Files.writeString(Path.of(System.getProperty("gv2.edgeReport")), new Gson().toJson(Map.of(
                "status", failures.isEmpty() ? "PASS" : "FAIL", "checks", checks, "failures", failures))); }
        catch (Exception failure) { throw new RuntimeException(failure); }
    }
}
