package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.minecraft.nbt.NbtOps;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Grim-enabled, private-client registry-context and real chest-transfer regression. */
public final class NexusGrimRegistryContextProbe implements ModInitializer {
    private static final Path WORK = Path.of(System.getProperty("gv2.nexusWork"));
    private static final String PLAYER_NAME = "GV2NexusGrimTest";
    private static final int FIRST_ID = 870001;
    private static final int SECOND_ID = 870002;

    private final List<String> checks = new ArrayList<>();
    private final List<ItemStack> chestBaseline = new ArrayList<>();
    private final List<ItemStack> inventoryBaseline = new ArrayList<>();
    private MinecraftServer server;
    private NexusWorlds nexus;
    private ServerPlayer player;
    private NexusProfile firstProfile, secondProfile;
    private Holder<net.minecraft.world.item.enchantment.Enchantment> firstEnchantment, secondEnchantment;
    private Zombie probeMob;
    private ChestBlockEntity chest;
    private BlockPos chestPos;
    private PacketContext firstContext;
    private net.minecraft.core.RegistryAccess firstRegistryAccess, secondRegistryAccess;
    private boolean chunkWasForced;
    private int stage, joins, age, joinsBeforeReconfigure, joinsBeforeRelogin;
    private boolean finished, reconfigurationKeptContextIdentity;

    @Override public void onInitialize() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, current) -> {
            if (!handler.player.getGameProfile().name().equals(PLAYER_NAME)) return;
            joins++;
            player = handler.player;
        });
        ServerTickEvents.END_SERVER_TICK.register(current -> {
            if (finished) return;
            server = current;
            try {
                if (++age > 7200) throw new AssertionError("Grim registry-context probe timed out at stage " + stage);
                if (Files.exists(WORK.resolve("fail.txt"))) throw new AssertionError(Files.readString(WORK.resolve("fail.txt")));
                tick();
            } catch (Throwable failure) {
                failure.printStackTrace();
                finish(failure.toString());
            }
        });
    }

    private void tick() throws Exception {
        switch (stage) {
            case 0 -> {
                nexus = NexusRuntimeProbeAccess.nexus$servers().get(server);
                if (nexus == null) return;
                firstProfile = compileWorld(FIRST_ID, 870001L, FIRST_ID, 0);
                firstEnchantment = findEnchantment(firstProfile);
                stage = 1;
            }
            case 1 -> {
                if (player == null) return;
                require(player.connection.isAcceptingMessages(), "first player connection is active");
                PacketContext context = ((PacketContextProvider) player).getPacketContext();
                PacketContext connectionContext = ((PacketContextProvider) player.connection).getPacketContext();
                require(context == connectionContext,
                        "ServerPlayer Fabric provider delegates to its current connection context");
                firstRegistryAccess = context.get(PacketContext.REGISTRY_ACCESS);
                require(firstRegistryAccess == server.registryAccess(), "login context starts on the first published registry access");
                firstRegistryAccess.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(firstEnchantment.unwrapKey().orElseThrow());
                checks.add("first generated Nexus enchantment is present at login");
                createChestAndLoot();
                chest.setItem(0, enchantedBook(firstEnchantment, 3));
                chest.setItem(1, enchantedItem(Items.PACKED_ICE, firstEnchantment, 4));
                chest.setItem(4, vanillaControlSword());
                chest.setItem(5, highPotion(1000));
                chest.setItem(6, highPotion(Integer.MAX_VALUE));
                player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.HASTE,12000,1000));
                player.getInventory().setItem(0, enchantedItem(Items.SHULKER_SPAWN_EGG, firstEnchantment, 2));
                player.getInventory().setSelectedSlot(8);
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket(8));
                probeMob = new Zombie(EntityTypes.ZOMBIE, server.overworld());
                probeMob.setNoAi(true);
                probeMob.setPersistenceRequired();
                probeMob.setNoGravity(true);
                probeMob.setSilent(true);
                probeMob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
                probeMob.setPos(chestPos.getX() + 3.5, chestPos.getY(), chestPos.getZ() + .5);
                probeMob.setItemSlot(EquipmentSlot.MAINHAND,
                        enchantedItem(Items.IRON_SWORD, firstEnchantment, 2));
                probeMob.setItemSlot(EquipmentSlot.OFFHAND,
                        enchantedItem(Items.IRON_AXE, firstEnchantment, 4));
                require(server.overworld().addFreshEntity(probeMob), "native zombie equipment control spawned");
                refreshArtifactComponents();
                captureBaseline();
                writePhase("before_second_world", List.of(0, 1, 4, 5, 6, 8));
                checks.add("first generated Nexus enchantment is in a chest, book, inventory, mob equipment, and vanilla-loot control chest");
                stage = 2;
            }
            case 2 -> {
                if (!consumeCommand("first_transfer_done")) return;
                assertConserved("initial connected transfer");
                PacketContextProvider provider = (PacketContextProvider) player;
                firstContext = provider.getPacketContext();
                require(firstContext == ((PacketContextProvider) player.connection).getPacketContext(),
                        "pre-reconfiguration ServerPlayer provider and connection share one context");
                require(firstContext.get(PacketContext.REGISTRY_ACCESS) == server.registryAccess(), "pre-reconfiguration context points at first registry publication");

                secondProfile = compileWorld(SECOND_ID, 870002L, FIRST_ID, 1);
                secondEnchantment = findEnchantment(secondProfile);
                require(!secondEnchantment.unwrapKey().orElseThrow().identifier()
                                .equals(firstEnchantment.unwrapKey().orElseThrow().identifier()),
                        "second Nexus world contributes a distinct generated enchantment key");
                chest.setItem(2, enchantedItem(Items.SHULKER_SPAWN_EGG, secondEnchantment, 5));
                chest.setItem(3, enchantedBook(secondEnchantment, 6));
                probeMob.setItemSlot(EquipmentSlot.OFFHAND,
                        enchantedItem(Items.IRON_AXE, secondEnchantment, 7));
                player.getInventory().setItem(1, enchantedItem(Items.PACKED_ICE, secondEnchantment, 7));
                refreshArtifactComponents();
                captureBaseline();

                secondRegistryAccess = server.registryAccess();
                require(secondRegistryAccess != firstRegistryAccess, "publishing the second Nexus world replaced the registry-access identity");
                require(firstContext.get(PacketContext.REGISTRY_ACCESS) == firstRegistryAccess,
                        "connection context still exposes its pre-publication access before reconfiguration");
                joinsBeforeReconfigure = joins;
                player.connection.switchToConfig();
                PacketContext switched = ((PacketContextProvider) player).getPacketContext();
                require(switched == ((PacketContextProvider) player.connection).getPacketContext(),
                        "post-switch ServerPlayer provider exposes the updated connection context");
                reconfigurationKeptContextIdentity = switched == firstContext;
                require(switched == firstContext, "reconfiguration keeps the same connection context object");
                require(switched.get(PacketContext.REGISTRY_ACCESS) == secondRegistryAccess,
                        "switchToConfig refreshes the context to the new registry-access identity");
                checks.add("connection registry context changed from old to new identity before config packets");
                stage = 3;
            }
            case 3 -> {
                if (joins <= joinsBeforeReconfigure || player == null) return;
                require(probeMob.isAlive() && !probeMob.isRemoved(), "probe mob remains present after reconfiguration");
                require(((PacketContextProvider) player).getPacketContext().get(PacketContext.REGISTRY_ACCESS) == server.registryAccess(),
                        "post-reconfiguration play listener exposes the current registry access");
                require(server.registryAccess() == secondRegistryAccess, "reconfigured client and server retain the second registry publication");
                writePhase("after_reconfiguration", List.of(0, 1, 2, 3, 4, 5, 6, 8));
                checks.add("player completed native CONFIGURATION re-entry with the refreshed registry context");
                stage = 4;
            }
            case 4 -> {
                if (!consumeCommand("reconfiguration_transfer_done")) return;
                assertConserved("after live reconfiguration");
                joinsBeforeRelogin = joins;
                writePhase("relogin_wait", List.of());
                player.connection.disconnect(net.minecraft.network.chat.Component.literal("Probe reconnect"));
                stage = 5;
            }
            case 5 -> {
                if (joins <= joinsBeforeRelogin || player == null) return;
                require(probeMob.isAlive() && !probeMob.isRemoved(), "probe mob remains present after relogin");
                PacketContext rejoined = ((PacketContextProvider) player).getPacketContext();
                require(rejoined == ((PacketContextProvider) player.connection).getPacketContext(),
                        "relogin ServerPlayer provider exposes its new connection context");
                require(rejoined != firstContext, "relogin creates a new connection context object");
                require(rejoined.get(PacketContext.REGISTRY_ACCESS) == server.registryAccess(),
                        "new login context starts on the latest registry-access identity");
                require(server.registryAccess() == secondRegistryAccess, "relogin retains the second world's generated registry data");
                writePhase("after_relogin", List.of(0, 1, 2, 3, 4, 5, 6, 8));
                checks.add("relogin creates a current per-connection registry view while preserving both world enchantments");
                stage = 6;
            }
            case 6 -> {
                if (!consumeCommand("relogin_transfer_done")) return;
                assertConserved("after reconnect");
                finish("");
            }
        }
    }

    private NexusProfile compileWorld(long id, long seed, long root, int depth) {
        NexusProfile profile = NexusProfile.create(id, seed, root, depth);
        var compiled = NexusCompiler.compile(server, profile, null);
        NexusRuntimeProbeAccess access = (NexusRuntimeProbeAccess) (Object) nexus;
        access.nexus$worlds().put(id, new NexusWorlds.World(profile, compiled.definitions(),
                new NexusWorlds.Endpoint(Level.OVERWORLD, BlockPos.ZERO)));
        access.nexus$open(access.nexus$worlds().get(id));
        return profile;
    }

    private Holder<net.minecraft.world.item.enchantment.Enchantment> findEnchantment(NexusProfile profile) {
        String prefix = profile.key("enchantment/").getPath();
        return server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).listElements()
                .filter(holder -> holder.key().identifier().getPath().startsWith(prefix))
                .findFirst().orElseThrow(() -> new AssertionError("generated enchantment missing for " + profile.dimension()));
    }

    private void createChestAndLoot() {
        chestPos = player.blockPosition().offset(2, 0, 0);
        ServerLevel level = server.overworld();
        int chunkX = chestPos.getX() >> 4;
        int chunkZ = chestPos.getZ() >> 4;
        // The runner creates a fresh, owned fixture world for every run.
        chunkWasForced = false;
        level.setChunkForced(chunkX, chunkZ, true);
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
        chest = (ChestBlockEntity) level.getBlockEntity(chestPos);
        if (chest == null) throw new AssertionError("native regression chest failed to create");
        var lootKey = ResourceKey.create(Registries.LOOT_TABLE,
                net.minecraft.resources.Identifier.withDefaultNamespace("chests/simple_dungeon"));
        LootTable table = server.reloadableRegistries().getLootTable(lootKey);
        require(table != LootTable.EMPTY, "vanilla simple-dungeon loot table is loaded");
        var params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(chestPos))
                .create(LootContextParamSets.CHEST);
        var loot = table.getRandomItems(params, 98117L);
        if (loot.isEmpty()) throw new AssertionError("vanilla simple-dungeon loot table returned no control items");
        for (int i = 0; i < Math.min(loot.size(), 12); i++) chest.setItem(8 + i, loot.get(i));
        player.teleportTo(chestPos.getX() - 1.5, chestPos.getY(), chestPos.getZ() + .5);
        player.setYRot(-90);
        player.setXRot(0);
    }

    private ItemStack enchantedBook(Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment, int level) {
        ItemStack stack = new ItemStack(Items.ENCHANTED_BOOK);
        stack.set(DataComponents.STORED_ENCHANTMENTS, enchantments(enchantment, level));
        generatedComponents(stack,level);
        return stack;
    }

    private ItemStack highPotion(int amplifier) {
        ItemStack stack=Items.POTION.getDefaultInstance();
        stack.set(DataComponents.POTION_CONTENTS,new net.minecraft.world.item.alchemy.PotionContents(
                java.util.Optional.empty(),java.util.Optional.empty(),java.util.List.of(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.HASTE,1200,amplifier)),java.util.Optional.empty()));
        return stack;
    }

    private ItemStack vanillaControlSword() {
        var registry = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        mutable.set(registry.getOrThrow(Enchantments.SHARPNESS), 5);
        mutable.set(registry.getOrThrow(Enchantments.MENDING), 1);
        ItemStack stack = new ItemStack(Items.DIAMOND_SWORD);
        stack.set(DataComponents.ENCHANTMENTS, mutable.toImmutable());
        return stack;
    }

    private ItemStack enchantedItem(net.minecraft.world.item.Item item,
                                    Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment, int level) {
        ItemStack stack = new ItemStack(item, 1);
        stack.set(DataComponents.ENCHANTMENTS, enchantments(enchantment, level));
        generatedComponents(stack,level);
        return stack;
    }

    private void generatedComponents(ItemStack stack,int level) {
        var random=net.minecraft.util.RandomSource.create(81721L+level);
        NexusItemComponentGenerator.apply(stack,random,1,.5);
        var ability=NexusItemAbilityGenerator.apply(stack,random,1,.5);
        var conditions=ability.conditions();
        // This fixture tests storage and client projection. Keep its actual
        // generated program inert during inventory transfers and mob tracking.
        stack.set(Content.NEXUS_ABILITY,new NexusAbility(ability.trigger(),
                new NexusAbility.Conditions(0,conditions.minHealth(),conditions.maxHealth(),conditions.minAmount(),conditions.flag()),
                ability.effects(),ability.cooldownTicks()));
        require(stack.has(Content.NEXUS_ABILITY),"generated typed program component present before native transfer");
    }

    private ItemEnchantments enchantments(Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment, int level) {
        var mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        mutable.set(enchantment, level);
        return mutable.toImmutable();
    }

    private void captureBaseline() {
        chestBaseline.clear();
        for (int slot = 0; slot < chest.getContainerSize(); slot++) chestBaseline.add(chest.getItem(slot).copy());
        inventoryBaseline.clear();
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++)
            inventoryBaseline.add(player.getInventory().getItem(slot).copy());
    }

    private void refreshArtifactComponents() {
        for (int slot = 0; slot < chest.getContainerSize(); slot++)
            NexusArtifacts.refreshLegacy(chest.getItem(slot), server);
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++)
            NexusArtifacts.refreshLegacy(player.getInventory().getItem(slot), server);
    }

    private void assertConserved(String label) {
        for (int slot = 0; slot < chestBaseline.size(); slot++)
            require(matchesAcrossRegistryPublication(chestBaseline.get(slot), chest.getItem(slot)),
                    label + " chest slot " + slot + " unchanged");
        for (int slot = 0; slot < inventoryBaseline.size(); slot++)
            require(matchesAcrossRegistryPublication(inventoryBaseline.get(slot), player.getInventory().getItem(slot)),
                    label + " inventory slot " + slot + " unchanged; expected=" + chestBaselineLabel(inventoryBaseline.get(slot))
                            + " actual=" + chestBaselineLabel(player.getInventory().getItem(slot)));
        checks.add(label + " conserved every chest and player-inventory stack including generated vanilla loot");
    }

    private boolean matchesAcrossRegistryPublication(ItemStack expected, ItemStack actual) {
        if (expected.getItem() != actual.getItem() || expected.getCount() != actual.getCount()) return false;
        if (!sameEnchantmentComponent(expected, actual, DataComponents.ENCHANTMENTS)
                || !sameEnchantmentComponent(expected, actual, DataComponents.STORED_ENCHANTMENTS)) return false;
        ItemStack expectedOther = expected.copy(), actualOther = actual.copy();
        expectedOther.remove(DataComponents.ENCHANTMENTS);
        expectedOther.remove(DataComponents.STORED_ENCHANTMENTS);
        actualOther.remove(DataComponents.ENCHANTMENTS);
        actualOther.remove(DataComponents.STORED_ENCHANTMENTS);
        return ItemStack.matches(expectedOther, actualOther);
    }

    private boolean sameEnchantmentComponent(ItemStack expected, ItemStack actual,
                                               net.minecraft.core.component.DataComponentType<ItemEnchantments> type) {
        ItemEnchantments left = expected.get(type), right = actual.get(type);
        if (left == null || right == null) return left == right;
        if (left.size() != right.size()) return false;
        var leftEntries = new java.util.HashMap<net.minecraft.resources.Identifier, Integer>();
        for (var entry : left.entrySet()) {
            var key = entry.getKey().unwrapKey();
            if (key.isEmpty()) return false;
            leftEntries.put(key.get().identifier(), entry.getIntValue());
        }
        var rightEntries = new java.util.HashMap<net.minecraft.resources.Identifier, Integer>();
        for (var entry : right.entrySet()) {
            var key = entry.getKey().unwrapKey();
            if (key.isEmpty()) return false;
            rightEntries.put(key.get().identifier(), entry.getIntValue());
        }
        return leftEntries.equals(rightEntries);
    }

    private String chestBaselineLabel(ItemStack stack) {
        return stack.getItem() + " x" + stack.getCount() + " " + stack.getComponents();
    }

    private void writePhase(String phase, List<Integer> slots) throws Exception {
        JsonObject json = new JsonObject();
        json.addProperty("phase", phase);
        json.addProperty("x", chestPos.getX());
        json.addProperty("y", chestPos.getY());
        json.addProperty("z", chestPos.getZ());
        json.addProperty("player", PLAYER_NAME);
        if (probeMob != null) json.addProperty("probe_mob_id", probeMob.getId());
        json.addProperty("vanilla_sharpness", "minecraft:sharpness");
        json.addProperty("vanilla_mending", "minecraft:mending");
        json.addProperty("first_enchantment", firstEnchantment.unwrapKey().orElseThrow().identifier().toString());
        json.addProperty("first_level", 3);
        if (secondEnchantment != null) {
            json.addProperty("second_enchantment", secondEnchantment.unwrapKey().orElseThrow().identifier().toString());
            json.addProperty("second_level", 6);
        }
        var array = json.getAsJsonArray("slots");
        if (array == null) array = new com.google.gson.JsonArray();
        slots.forEach(array::add);
        json.add("slots", array);
        Path temporary = WORK.resolve("phase.tmp");
        Files.writeString(temporary, new Gson().toJson(json));
        Files.move(temporary, WORK.resolve("phase.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private boolean consumeCommand(String expected) throws Exception {
        Path command = WORK.resolve("command.txt");
        if (!Files.exists(command) || !Files.readString(command).equals(expected)) return false;
        Files.delete(command);
        return true;
    }

    private void require(boolean condition, String check) {
        if (!condition) throw new AssertionError(check);
        checks.add(check);
    }

    private void finish(String error) {
        finished = true;
        try {
            if (server != null && chestPos != null && !chunkWasForced)
                server.overworld().setChunkForced(chestPos.getX() >> 4, chestPos.getZ() >> 4, false);
            Files.writeString(WORK.resolve("server-result.json"), new Gson().toJson(Map.of(
                    "passed", error.isEmpty(), "error", error, "checks", checks,
                    "first_registry_identity", System.identityHashCode(firstRegistryAccess),
                    "second_registry_identity", System.identityHashCode(secondRegistryAccess),
                    "reconfiguration_context_identity_preserved", reconfigurationKeptContextIdentity)));
        } catch (Exception failure) {
            throw new RuntimeException(failure);
        }
    }
}
