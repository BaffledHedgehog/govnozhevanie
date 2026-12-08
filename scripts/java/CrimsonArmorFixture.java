package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

/** Small real-client scene for Crimson Wither Skeleton equipment presentation. */
public final class CrimsonArmorFixture implements ModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.bloomWork"));
    private ServerPlayer player;
    private WitherSkeleton skeleton;
    private net.minecraft.world.phys.Vec3 oldPosition;
    private float oldYaw, oldPitch;
    private GameType oldGameMode;
    private boolean oldFlying, prepared, done;
    private int ticks, activeStage = -1, stageAge;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> tick(server));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> cleanup());
    }

    private void tick(net.minecraft.server.MinecraftServer server) {
        if (done) return;
        try {
            if (++ticks > 1200) throw new AssertionError("Crimson armor fixture timed out");
            if (player == null || player.isRemoved()) {
                player = server.getPlayerList().getPlayerByName("GV2BloomCheck");
                if (player == null) return;
            }
            Files.createDirectories(work);
            if (!prepared) prepare(server);
            Path request = work.resolve("request.txt");
            if (!Files.exists(request)) return;
            int requested = Integer.parseInt(Files.readString(request).trim());
            if (requested < 0 || requested > 3) throw new IllegalArgumentException("invalid Crimson stage " + requested);
            if (requested != activeStage) {
                applyStage(requested);
                stageAge = 0;
                return;
            }
            if (++stageAge == 5) writeActive(requested);
        } catch (Throwable failure) {
            try {
                Files.writeString(work.resolve("server-result.json"),
                        new GsonBuilder().setPrettyPrinting().create().toJson(Map.of("error", failure.toString())));
            } catch (Exception ignored) { }
            failure.printStackTrace();
            done = true;
        }
    }

    private void prepare(net.minecraft.server.MinecraftServer server) throws Exception {
        prepared = true;
        for (String file : new String[]{"request.txt", "scene-ready.txt", "stage-active.json", "client-result.json", "server-result.json"})
            Files.deleteIfExists(work.resolve(file));
        oldPosition = player.position();
        oldYaw = player.getYRot(); oldPitch = player.getXRot();
        oldGameMode = player.gameMode.getGameModeForPlayer();
        oldFlying = player.getAbilities().flying;
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.teleportTo(player.level(), 0.5, 200, 4.5, Set.of(), 0, 0, false);

        String command = "summon gv2:crimson_wither_skeleton 0 200 8 "
                + "{NoAI:1b,NoGravity:1b,PersistenceRequired:1b}";
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
        skeleton = player.level().getEntitiesOfClass(WitherSkeleton.class,
                new net.minecraft.world.phys.AABB(-2, 198, 6, 2, 204, 10)).stream()
                .filter(CrimsonWitherSkeleton::isCrimson).findFirst().orElseThrow(
                        () -> new IllegalStateException("summon command did not create the Crimson variant"));
        skeleton.setNoAi(true);
        skeleton.setNoGravity(true);
        skeleton.setYRot(180);
        skeleton.setYHeadRot(180);
        equip(ItemStack.EMPTY);
        Files.writeString(work.resolve("scene-ready.txt"), Integer.toString(skeleton.getId()));
    }

    private void applyStage(int stage) throws Exception {
        if(stage==3){
            player.teleportTo(player.level(),4.5,200,8,Set.of(),90,0,false);
            activeStage=stage;return;
        }
        ItemStack armor = stage == 1 ? new ItemStack(Items.IRON_HELMET)
                : stage == 2 ? new ItemStack(Items.DIAMOND_HELMET) : ItemStack.EMPTY;
        ItemStack chest = stage == 1 ? new ItemStack(Items.IRON_CHESTPLATE)
                : stage == 2 ? new ItemStack(Items.DIAMOND_CHESTPLATE) : ItemStack.EMPTY;
        ItemStack legs = stage == 1 ? new ItemStack(Items.IRON_LEGGINGS)
                : stage == 2 ? new ItemStack(Items.DIAMOND_LEGGINGS) : ItemStack.EMPTY;
        ItemStack feet = stage == 1 ? new ItemStack(Items.IRON_BOOTS)
                : stage == 2 ? new ItemStack(Items.DIAMOND_BOOTS) : ItemStack.EMPTY;
        skeleton.setItemSlot(EquipmentSlot.HEAD, armor);
        skeleton.setItemSlot(EquipmentSlot.CHEST, chest);
        skeleton.setItemSlot(EquipmentSlot.LEGS, legs);
        skeleton.setItemSlot(EquipmentSlot.FEET, feet);
        activeStage = stage;
        Files.writeString(work.resolve("request.txt"), Integer.toString(stage));
    }

    private void equip(ItemStack stack) {
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST,
                EquipmentSlot.LEGS, EquipmentSlot.FEET}) skeleton.setItemSlot(slot, stack.copy());
    }

    private void writeActive(int stage) throws Exception {
        JsonObject json = new JsonObject();
        json.addProperty("stage", stage);
        json.addProperty("entity_id", skeleton.getId());
        json.addProperty("tick", ticks);
        Files.writeString(work.resolve("stage-active.json"), new GsonBuilder().setPrettyPrinting().create().toJson(json));
    }

    private void cleanup() {
        if (skeleton != null && !skeleton.isRemoved()) skeleton.discard();
        if (player == null || oldPosition == null || player.isRemoved()) return;
        player.teleportTo(player.level(), oldPosition.x, oldPosition.y, oldPosition.z, Set.of(),
                oldYaw, oldPitch, false);
        player.setGameMode(oldGameMode);
        player.getAbilities().flying = oldFlying;
        player.onUpdateAbilities();
    }
}
