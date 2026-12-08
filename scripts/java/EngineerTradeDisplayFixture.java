package dev.govnoshevanie2;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.Items;

import java.nio.file.Files;
import java.nio.file.Path;

/** Opens a real lost engineer for the vanilla client trade-cost display regression. */
public final class EngineerTradeDisplayFixture implements ModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.bloomWork"));
    private ServerPlayer player;
    private Villager engineer;
    private int ticks;
    private boolean opened;

    @Override public void onInitialize() {
        eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils.addModAssets("gv2_bloom_server");
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                if (player == null) {
                    player = server.getPlayerList().getPlayerByName("GV2BloomCheck");
                    if (player == null) return;
                }
                if (++ticks > 1200) throw new AssertionError("engineer trade fixture timeout");
                Path request = work.resolve("request.txt");
                if (opened || !Files.exists(request) || !Files.readString(request).trim().equals("open")) return;

                var level = player.level();
                engineer = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
                if (engineer == null) throw new AssertionError("could not create fixture villager");
                var tag = new CompoundTag();
                LostEngineer.prepareSummon(tag);
                tag.putBoolean("Invulnerable",true);
                tag.putBoolean("NoGravity",true);
                engineer.load(net.minecraft.world.level.storage.TagValueInput.create(
                        net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), tag));
                engineer.setPos(player.getX(), player.getY(), player.getZ() + 2.0);
                engineer.setNoAi(true);
                engineer.setVillagerData(engineer.getVillagerData()
                        .withProfession(level.registryAccess(), VillagerProfession.TOOLSMITH)
                        .withLevel(5));
                level.addFreshEntity(engineer);
                LostEngineer.reconcileOffers(engineer, level);
                engineer.mobInteract(player, InteractionHand.MAIN_HAND);
                Files.writeString(work.resolve("ready.txt"), "open");
                opened = true;
            } catch (Exception exception) {
                throw new RuntimeException(exception);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (engineer != null && engineer.isAlive()) engineer.discard();
        });
    }
}
