package dev.govnoshevanie2;

import dev.govnoshevanie2.probe.mixin.OrbExpiryProbeAccess;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Native /give overflow and collectible expiry-conversion regression; no blocks or clock changes. */
public final class OrbExpiryProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<ItemStack> oldInventory = new ArrayList<>();
    private ServerLevel level;
    private ServerPlayer player;
    private ItemEntity overflowOrb, giveSuspensionFake, legacySuspensionFake, actualOverflowOrb, expiringOrb;
    private int age;
    private boolean done, started;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> level = server.overworld());
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (!done) finish(new AssertionError("server stopped before orb expiry probe completed"));
        });
    }

    private void tick(MinecraftServer server) {
        if (done || level == null || ++age < 20) return;
        try {
            if (!started) {
                started = true;
                setupNativeGive(server);
                setupExpiringOrb();
                return;
            }
            int elapsed = age - 20;
            if (elapsed == 1) {
                check(overflowOrb.isRemoved() && overflowOrb.getItem().is(Content.OBSCENE_BALL),
                        "native /give orb proxy expires as a fake item without conversion");
                check(giveSuspensionFake.isRemoved(),"native /give suspension proxy is discarded instead of immortalized");
                check(legacySuspensionFake.isRemoved(),"legacy converted fake suspension is discarded on its next server tick");
                check(!actualOverflowOrb.isRemoved() && actualOverflowOrb.getItem().is(Content.OBSCENE_BALL)
                                && !actualOverflowOrb.hasPickUpDelay(),
                        "full-inventory /give overflow remains a real pickable orb entity");
            }
            if (elapsed < 50) return;

            check(overflowOrb.isRemoved() && overflowOrb.getItem().is(Content.OBSCENE_BALL),
                    "fake /give overflow drop never becomes a real suspension");
            check(!actualOverflowOrb.isRemoved() && actualOverflowOrb.getItem().is(Content.OBSCENE_BALL),
                    "real full-inventory /give drop remains an orb through the expiry window");
            check(!expiringOrb.isRemoved() && expiringOrb.getItem().is(Content.DRILLING_SUSPENSION)
                            && expiringOrb.getAge() == -32_768,
                    "an aged collectible orb converts only at expiry and gains unlimited lifetime");

            clearInventory();
            actualOverflowOrb.playerTouch(player);
            check(actualOverflowOrb.isRemoved() && inventoryCount(Content.OBSCENE_BALL) == 1,
                    "a real full-inventory /give orb can be picked up after inventory space opens");
            expiringOrb.playerTouch(player);
            check(expiringOrb.isRemoved() && inventoryCount(Content.DRILLING_SUSPENSION) == 1,
                    "the converted real server item remains pickable by a player");
            finish(null);
        } catch (Throwable failure) {
            finish(failure);
        }
    }

    private void setupNativeGive(MinecraftServer server) {
        if (level.getChunkSource().getChunkNow(0, 0) == null) {
            throw new IllegalStateException("fixture chunk is not already loaded for bounded orb test");
        }
        player = FakePlayer.get(level, new GameProfile(UUID.randomUUID(), "GV2OrbExpiry"));
        player.setPos(8.5, 100, 8.5);
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            oldInventory.add(player.getInventory().getItem(slot).copy());
            player.getInventory().setItem(slot, ItemStack.EMPTY);
        }

        server.getCommands().performPrefixedCommand(
                player.createCommandSourceStack().withPermission(PermissionSet.ALL_PERMISSIONS),
                "give @s govnoshevanie2:obscene_ball 1");
        overflowOrb = level.getEntitiesOfClass(ItemEntity.class,
                        new net.minecraft.world.phys.AABB(player.position(), player.position()).inflate(2),
                        item -> item.getItem().is(Content.OBSCENE_BALL))
                .stream().findFirst().orElseThrow(() -> new AssertionError("native /give did not spawn its full-inventory overflow item"));
        check(overflowOrb.getAge() == 5_999 && overflowOrb.hasPickUpDelay(),
                "native GiveCommand overflow uses the non-pickup age-5999 fake-item sentinel");
        server.getCommands().performPrefixedCommand(
                player.createCommandSourceStack().withPermission(PermissionSet.ALL_PERMISSIONS),
                "give @s govnoshevanie2:drilling_suspension 1");
        giveSuspensionFake = level.getEntitiesOfClass(ItemEntity.class,
                        new net.minecraft.world.phys.AABB(player.position(), player.position()).inflate(2),
                        item -> item.getItem().is(Content.DRILLING_SUSPENSION))
                .stream().findFirst().orElseThrow(() -> new AssertionError("native /give did not spawn its suspension overflow item"));
        check(giveSuspensionFake.getAge() == 5_999 && giveSuspensionFake.hasPickUpDelay(),
                "native GiveCommand suspension overflow uses the same non-pickup sentinel");
        check(inventoryCount(Content.OBSCENE_BALL) == 1 && inventoryCount(Content.DRILLING_SUSPENSION) == 1,
                "native /give inserts the requested orb and suspension into the player's inventory");

        legacySuspensionFake = new ItemEntity(level, player.getX(), player.getY(), player.getZ(),
                new ItemStack(Content.DRILLING_SUSPENSION));
        legacySuspensionFake.makeFakeItem();
        legacySuspensionFake.setUnlimitedLifetime();
        if (!level.addFreshEntity(legacySuspensionFake)) throw new IllegalStateException("legacy fake suspension could not enter the world");

        clearInventory();
        for (int slot = 0; slot < 36; slot++) player.getInventory().setItem(slot, new ItemStack(Items.STONE, 64));
        server.getCommands().performPrefixedCommand(
                player.createCommandSourceStack().withPermission(PermissionSet.ALL_PERMISSIONS),
                "give @s govnoshevanie2:obscene_ball 1");
        actualOverflowOrb = level.getEntitiesOfClass(ItemEntity.class,
                        new net.minecraft.world.phys.AABB(player.position(), player.position()).inflate(2),
                        item -> item.getItem().is(Content.OBSCENE_BALL) && item.getAge() == 0 && !item.hasPickUpDelay())
                .stream().findFirst().orElseThrow(() -> new AssertionError("full-inventory /give did not create its real orb drop"));
        check(actualOverflowOrb.getAge() == 0 && !actualOverflowOrb.hasPickUpDelay(),
                "full-inventory GiveCommand uses an ordinary item entity rather than the age-5999 fake sentinel");
    }

    private void setupExpiringOrb() {
        var pos = player.position().add(4, 3, 0);
        expiringOrb = new ItemEntity(level, pos.x, pos.y, pos.z, new ItemStack(Content.OBSCENE_BALL));
        expiringOrb.setNoGravity(true);
        expiringOrb.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        expiringOrb.setNoPickUpDelay();
        ((OrbExpiryProbeAccess) (Object) expiringOrb).gv2$setAge(5_950);
        if (!level.addFreshEntity(expiringOrb)) throw new IllegalStateException("expiry fixture item could not enter the world");
    }

    private void clearInventory() {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            player.getInventory().setItem(slot, ItemStack.EMPTY);
        }
    }

    private int inventoryCount(net.minecraft.world.item.Item item) {
        int count = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            var stack = player.getInventory().getItem(slot);
            if (stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks.add(message);
    }

    private void finish(Throwable failure) {
        if (done) return;
        done = true;
        try {
            if (player != null) {
                for (int slot = 0; slot < Math.min(oldInventory.size(), player.getInventory().getContainerSize()); slot++) {
                    player.getInventory().setItem(slot, oldInventory.get(slot));
                }
                player.discard();
            }
            if (overflowOrb != null && !overflowOrb.isRemoved()) overflowOrb.discard();
            if (giveSuspensionFake != null && !giveSuspensionFake.isRemoved()) giveSuspensionFake.discard();
            if (legacySuspensionFake != null && !legacySuspensionFake.isRemoved()) legacySuspensionFake.discard();
            if (actualOverflowOrb != null && !actualOverflowOrb.isRemoved()) actualOverflowOrb.discard();
            if (expiringOrb != null && !expiringOrb.isRemoved()) expiringOrb.discard();
            Files.writeString(Path.of(System.getProperty("gv2.edgeReport")),
                    new GsonBuilder().setPrettyPrinting().create().toJson(java.util.Map.of(
                            "status", failure == null ? "PASS" : "FAIL", "checks", checks,
                            "error", failure == null ? "" : failure.toString())));
        } catch (Exception error) {
            throw new RuntimeException(error);
        }
    }
}
