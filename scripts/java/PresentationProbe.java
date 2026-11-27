package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import eu.pb4.polymer.core.api.entity.PolymerEntityUtils;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemLore;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Dev-only server check. Creates no world entities, blocks, players or forced chunks. */
public final class PresentationProbe implements ModInitializer {
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> {
            PhaseEcho image = null;
            String result;
            try {
                var level = server.overworld();
                var profile = new GameProfile(UUID.nameUUIDFromBytes("Govnoshevanie2MachineProbe"
                        .getBytes(StandardCharsets.UTF_8)), "GV2MachineProbe");
                var player = FakePlayer.get(level, profile);
                var source = new Zombie(level);
                source.setPos(0, 100, 0);
                source.yBodyRot = 31; source.yHeadRot = 64; source.setXRot(-14);
                var presentation = new PhaseleonPresentation(source);
                PolymerEntityUtils.setPolymerEntity(source, presentation);
                var codec = new net.minecraft.network.protocol.game.VecDeltaCodec();
                codec.setBase(source.position());
                for (int i = 0; i < 8; i++) {
                    source.tickCount++;
                    source.setPos(source.getX() + .17, 100, 0);
                    presentation.beforeEntityTrackerTick(Set.of(player.connection));
                    var delta = codec.tryEncode(source.position());
                    codec.setBase(source.position());
                    presentation.onEntityPacketSent(packet -> {},
                            new net.minecraft.network.protocol.game.ClientboundMoveEntityPacket.Pos(
                                    source.getId(), delta, true));
                }
                var pose = presentation.captureEchoPose();
                require(Math.abs(pose[HumanoidPose.RIGHT_LEG].xRot()) > .05f, "walk pose missing");
                image = new PhaseEcho(source);
                require(image.holder.getElements().size() == 6, "six echo parts missing");
                var models = new HashSet<>();
                var rotations = new Quaternionf[6]; var translations = new Vector3f[6];
                for (int i = 0; i < 6; i++) {
                    var display = (ItemDisplayElement)image.holder.getElements().get(i);
                    models.add(display.getItem().get(DataComponents.ITEM_MODEL));
                    require(display.getScale().x() > 0 && display.getScale().y() > 0 && display.getScale().z() > 0,
                            "echo would invert face culling");
                    rotations[i] = new Quaternionf(display.getLeftRotation());
                    translations[i] = new Vector3f(display.getTranslation());
                }
                require(models.size() == 6, "echo part item models are not distinct");
                source.yHeadRot = -80; source.tickCount += 8; source.setPos(5, 100, 5);
                presentation.beforeEntityTrackerTick(Set.of(player.connection));
                image.opacity(.5f);
                for (int i = 0; i < 6; i++) {
                    var display = (ItemDisplayElement)image.holder.getElements().get(i);
                    require(rotations[i].equals(display.getLeftRotation()) && translations[i].equals(display.getTranslation()),
                            "echo pose changed while fading");
                    require(models.contains(display.getItem().get(DataComponents.ITEM_MODEL)), "fade lost part model");
                }
                for (Item item : new Item[]{Content.TRANSFORMING_LENS, Content.REACTING_SPYGLASS, Content.PHANTOM_ENDER_PEARL,
                        Content.OBSCENE_BALL, Content.MECHANISM_HEART_ITEM, Content.MINER_CORE_ITEM}) {
                    var lore = item.getDefaultInstance().getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
                    require(!lore.lines().isEmpty(), "item description missing");
                    for (var line : lore.lines()) require(Boolean.FALSE.equals(line.getStyle().isItalic())
                            && line.getStyle().getColor() != null && line.getStyle().getColor().getValue() == 0xFFFFFF,
                            "description is not white/nonitalic");
                }
                // Scope geometry has no distance cutoff, and runs preserve exactly the ore voxels.
                var ores = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
                for (int x = 0; x < 8; x++) ores.add(net.minecraft.core.BlockPos.asLong(x, 100, 511));
                ores.add(net.minecraft.core.BlockPos.asLong(0, 100, -511));
                var runs = ScopeOres.runs(ores, new net.minecraft.world.phys.Vec3(0, 100, 0),
                        new net.minecraft.world.phys.Vec3(0, 0, 1));
                require(runs.size() == 1 && runs.get(net.minecraft.core.BlockPos.asLong(0, 100, 511)) == 8,
                        "far ore was clipped or adjacent ore runs were not coalesced");
                var oreMarker = ScopeOres.createMarker(net.minecraft.core.BlockPos.asLong(0, 100, 511), 8, 16);
                require(oreMarker.getOverridePos().equals(new net.minecraft.world.phys.Vec3(4, 100.5, 511.5))
                        && oreMarker.getScale().equals(new Vector3f(8, 1, 1)) && oreMarker.getViewRange() == 16,
                        "ore volume is not fixed in world space or view distance is capped");
                require(oreMarker.getGlowColorOverride() == 0xFF55FF, "ore mask cannot share the scope spiral");
                var scopeHolder = new eu.pb4.polymer.virtualentity.api.ElementHolder();
                scopeHolder.addElement(oreMarker);
                final var anchor = new net.minecraft.world.phys.Vec3[1]; anchor[0] = player.position();
                new eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment(scopeHolder, level, () -> anchor[0]);
                scopeHolder.startWatching(player);
                require(scopeHolder.getWatchingPlayers().size() == 1, "ore proxy is not private to its viewer");
                anchor[0] = new net.minecraft.world.phys.Vec3(40, 90, -40); scopeHolder.tick();
                require(oreMarker.getCurrentPos().equals(oreMarker.getOverridePos()), "holder movement moved the ore");
                scopeHolder.destroy();
                require(scopeHolder.getWatchingPlayers().isEmpty(), "ore proxy watcher leaked after stop");
                var packetContext = ((net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider)player.connection).getPacketContext();
                var clientMarker = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(
                        oreMarker.getItem(), packetContext, level.registryAccess());
                require(Govnoshevanie2.id("scope_ore_marker").equals(clientMarker.get(DataComponents.ITEM_MODEL)),
                        "Polymer replaced the private ore cube with the controller model");
                var scope = new net.minecraft.world.item.ItemStack(Content.REACTING_SPYGLASS);
                var clientScope = eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(
                        scope, packetContext, level.registryAccess());
                require(!clientScope.is(net.minecraft.world.item.Items.SPYGLASS)
                                && clientScope.has(DataComponents.CONSUMABLE), "client still applies the hardcoded 0.1 spyglass FOV");
                var previousHand = player.getMainHandItem();
                try {
                    player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, scope);
                    Content.REACTING_SPYGLASS.use(level, player, net.minecraft.world.InteractionHand.MAIN_HAND);
                    require(player.isUsingItem() && player.getPostEffects().contains(Govnoshevanie2.id("scope_zoom")),
                            "air use did not enable the private scope zoom");
                    player.releaseUsingItem();
                    require(!player.getPostEffects().contains(Govnoshevanie2.id("scope_zoom")), "scope zoom leaked after release");
                } finally {
                    TelescopeVision.stop(player, true);
                    player.stopUsingItem();
                    player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, previousHand);
                }
                var advancement = server.getAdvancements().get(Govnoshevanie2.id("recipes/unlock_custom_recipes"));
                require(advancement != null, "recipe-book advancement did not load");
                // Fabric FakePlayer intentionally suppresses recipe awards. Exercise the actual
                // ServerPlayer implementation with an inert connection, without joining the world.
                var recipePlayer = new net.minecraft.server.level.ServerPlayer(server, level, profile,
                        net.minecraft.server.level.ClientInformation.createDefault());
                recipePlayer.connection = player.connection;
                recipePlayer.getAdvancements().setPlayer(recipePlayer);
                recipePlayer.getAdvancements().revoke(advancement, "joined_world");
                recipePlayer.getAdvancements().award(advancement, "joined_world");
                for (var recipe : new String[]{"reacting_spyglass", "mechanism_heart", "miner_core", "living_drill",
                        "serenotenous_orb_from_shards"}) require(recipePlayer.getRecipeBook().contains(
                                ResourceKey.create(Registries.RECIPE, Govnoshevanie2.id(recipe))), "book did not unlock " + recipe);
                result = "{\"status\":\"PASS\",\"echo_parts\":6,\"pose_frozen\":true,\"positive_culling\":true,"
                        + "\"ore_through_wall_volume\":true,\"ore_range_test\":511,\"private_proxy_cleanup\":true,\"recipe_book_unlocks\":5,\"white_nonitalic_descriptions\":true}";
            } catch (Throwable failure) {
                failure.printStackTrace();
                result = "{\"status\":\"FAIL\"}";
            } finally {
                if (image != null) image.holder.destroy();
            }
            System.out.println("GV2_PRESENTATION_PROBE " + result);
            try { Files.writeString(Path.of("../.tools/presentation-probe-result.json"), result); }
            catch (Exception failure) { throw new RuntimeException(failure); }
        }));
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
