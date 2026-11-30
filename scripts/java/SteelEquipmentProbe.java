package dev.govnoshevanie2;

import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShieldDecorationRecipe;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.GameType;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Console-only integration probe. Loaded only by the isolated probe launcher. */
public final class SteelEquipmentProbe implements ModInitializer {
    private static final Path RESULT = Path.of(System.getProperty("gv2.steelResult", "../.tools/steel-equipment-result.json"));
    private static final int STARTUP_GRACE = 80;
    private final List<String> checks = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private int ticks;
    private int stage;
    private boolean done;
    private BlockPos anchor;
    private int chunkX, chunkZ;
    private long chunkKey;
    private boolean forcedBefore;
    private ServerPlayer bowActor;
    private SteelBowItem steelBow;
    private ItemStack shotBow;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> ServerTickEvents.END_SERVER_TICK.register(ticking -> {
            if (done || ticking != server || ++ticks <= STARTUP_GRACE) return;
            try {
                if (stage == 0) {
                    prepareProbeChunk(server.overworld());
                    run(server.overworld());
                    stage = 1;
                    return;
                }
                if (stage == 1) {
                    checkFullDrawArrow(server.overworld());
                    stage = 2;
                    return;
                }
                checkPartialDrawArrow(server.overworld());
                finish();
            } catch (Throwable error) {
                failures.add(error.getClass().getSimpleName() + ": " + error.getMessage());
                System.err.println("[steel-equipment-probe] FAIL " + error);
                finish();
            }
        }));
    }

    private void prepareProbeChunk(ServerLevel level) {
        probeLevel = level;
        anchor = level.getLevelData().getRespawnData().pos();
        chunkX = anchor.getX() >> 4;
        chunkZ = anchor.getZ() >> 4;
        chunkKey = new net.minecraft.world.level.ChunkPos(chunkX, chunkZ).pack();
        forcedBefore = level.getForceLoadedChunks().contains(chunkKey);
        if (!forcedBefore) level.setChunkForced(chunkX, chunkZ, true);
        level.getChunk(chunkX, chunkZ);
    }

    private void finish() {
        done = true;
        try {
            if (!forcedBefore && probeLevel != null && probeLevel.getForceLoadedChunks().contains(chunkKey)) {
                probeLevel.setChunkForced(chunkX, chunkZ, false);
            }
        } catch (Throwable error) {
            failures.add("force-load cleanup: " + error);
        }
        var report = new LinkedHashMap<String, Object>();
        report.put("status", failures.isEmpty() ? "PASS" : "FAIL");
        report.put("checks", checks);
        report.put("failures", failures);
        report.put("ticks", ticks);
        try {
            Path parent = RESULT.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(RESULT, new GsonBuilder().setPrettyPrinting().create().toJson(report));
        } catch (Throwable error) {
            failures.add("write report: " + error);
        }
        System.out.println("GV2_STEEL_EQUIPMENT " + report);
    }

    private ServerLevel probeLevel;

    private void run(ServerLevel level) {
        probeLevel = level;
        var steel = Content.STEEL_EQUIPMENT;
        for (String id : List.of("steel_sword", "steel_pickaxe", "steel_axe", "steel_shovel", "steel_hoe")) {
            ItemStack custom = new ItemStack(steel.get(id));
            ItemStack nativeTool = new ItemStack(nativeTool(id));
            require(custom.get(DataComponents.MAX_DAMAGE) == 2640, id + " max damage is not +30% netherite");
            require(custom.get(DataComponents.ENCHANTABLE).value() == 14, id + " enchantability is not iron");
            require(custom.get(DataComponents.ATTRIBUTE_MODIFIERS).equals(nativeTool.get(DataComponents.ATTRIBUTE_MODIFIERS)),
                    id + " native netherite combat attributes differ");
            require(custom.get(DataComponents.DAMAGE_RESISTANT).equals(nativeTool.get(DataComponents.DAMAGE_RESISTANT)),
                    id + " lost netherite fire resistance");
            if (id.equals("steel_pickaxe")) checkMiningTier(custom);
            if (!id.equals("steel_sword")) require(custom.get(DataComponents.REPAIRABLE)
                    .isValidRepairItem(new ItemStack(Content.STEEL_INGOT)), id + " repair tag excludes steel ingot");
            else require(custom.get(DataComponents.REPAIRABLE).isValidRepairItem(new ItemStack(Content.STEEL_INGOT)),
                    "steel sword repair tag excludes steel ingot");
            pass(id + " durability/enchantability/attributes/repair");
        }

        for (String id : List.of("helmet", "chestplate", "leggings", "boots")) {
            ItemStack custom = new ItemStack(steel.get("steel_" + id));
            ItemStack nativePiece = new ItemStack(nativeArmor(id));
            require(custom.get(DataComponents.MAX_DAMAGE) == Math.round(
                    nativePiece.get(DataComponents.MAX_DAMAGE) * 1.3f), id + " armor max damage is not rounded +30%");
            require(custom.get(DataComponents.ENCHANTABLE).value() == 9, id + " enchantability is not iron armor");
            require(custom.get(DataComponents.ATTRIBUTE_MODIFIERS).equals(nativePiece.get(DataComponents.ATTRIBUTE_MODIFIERS)),
                    id + " netherite armor/toughness/knockback attributes differ");
            require(custom.get(DataComponents.DAMAGE_RESISTANT).equals(nativePiece.get(DataComponents.DAMAGE_RESISTANT)),
                    id + " lost native netherite fire resistance");
            require(custom.get(DataComponents.EQUIPPABLE).assetId().orElseThrow().identifier()
                    .equals(Govnoshevanie2.id("steel")), id + " equipment asset namespace/path mismatch");
            require(custom.get(DataComponents.REPAIRABLE).isValidRepairItem(new ItemStack(Content.STEEL_INGOT)),
                    id + " repair tag excludes steel ingot");
            pass("steel_" + id + " armor properties and asset id");
        }

        checkBow(level);
        checkSpear();
        checkFishingRod(level);
        checkShieldBlocking(level);
        checkShieldDecorationRecipe(level);
        checkShieldBannerSerialization(level);
    }

    private void checkMiningTier(ItemStack pickaxe) {
        Tool tool = pickaxe.get(DataComponents.TOOL);
        require(tool != null && tool.isCorrectForDrops(Blocks.ANCIENT_DEBRIS.defaultBlockState()),
                "steel pickaxe no longer has netherite mining tier");
        require(!new ItemStack(Items.IRON_PICKAXE).get(DataComponents.TOOL)
                .isCorrectForDrops(Blocks.ANCIENT_DEBRIS.defaultBlockState()),
                "iron comparison unexpectedly mines ancient debris");
        pass("steel pickaxe netherite mining tier");
    }

    private void checkBow(ServerLevel level) {
        steelBow = (SteelBowItem) Content.STEEL_EQUIPMENT.get("steel_bow");
        ItemStack stack = new ItemStack(steelBow);
        require(stack.get(DataComponents.MAX_DAMAGE).equals(Items.BOW.components().get(DataComponents.MAX_DAMAGE)),
                "steel bow durability differs from vanilla bow");
        require(stack.get(DataComponents.ENCHANTABLE).value() == 14, "steel bow enchantability is not iron");
        require(stack.is(enchantableTag("bow")) && stack.is(enchantableTag("durability")),
                "steel bow missing native bow/durability enchantment tags");
        require(SteelBowItem.normalizeDrawTicks(30) == 20 && SteelBowItem.normalizeDrawTicks(15) == 10,
                "steel bow draw-time mapping is not 30 ticks to native 20-tick power curve");
        require(SteelBowItem.scaledProjectileVelocity(3.0f) == 7.5f,
                "steel bow full-draw arrow velocity is not 2.5x vanilla maximum");

        var enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        enchantments.set(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.POWER), 5);
        stack.set(DataComponents.ENCHANTMENTS, enchantments.toImmutable());
        Arrow arrow = new Arrow(level, 0, 80, 0, new ItemStack(Items.ARROW), stack);
        DamageSource source = level.damageSources().arrow(arrow, null);
        float powered = net.minecraft.world.item.enchantment.EnchantmentHelper.modifyDamage(
                level, stack, arrow, source, 2.0f);
        require(powered > 2.0f, "native Power V bonus did not apply to steel bow arrow damage");
        arrow.discard();

        bowActor = actor(level, "SteelBowProbe");
        shotBow = new ItemStack(steelBow);
        bowActor.setItemSlot(EquipmentSlot.MAINHAND, shotBow);
        bowActor.getInventory().add(new ItemStack(Items.ARROW));
        steelBow.use(level, bowActor, InteractionHand.MAIN_HAND);
        require(steelBow.releaseUsing(shotBow, level, bowActor,
                steelBow.getUseDuration(shotBow, bowActor) - 30), "native full draw did not release a shot");
    }

    private void checkFullDrawArrow(ServerLevel level) {
        var fired = arrowsOwnedBy(level, bowActor);
        if (fired.isEmpty()) {
            var owned = level.getEntitiesOfClass(Arrow.class, around(bowActor),
                    candidate -> candidate.getOwner() == bowActor);
            throw new IllegalStateException("steel bow failed to spawn/find a native arrow at 30-tick full draw; owned="
                    + owned.stream().map(candidate -> "weapon=" + candidate.getWeaponItem().getItem()
                    + ", speed=" + candidate.getDeltaMovement().length()).toList());
        }
        require(Math.abs(fired.getFirst().getDeltaMovement().length() - 7.5) < 0.6,
                "steel bow full-draw native arrow speed is not about 7.5 blocks/tick");
        fired.forEach(Arrow::discard);
        bowActor.getInventory().add(new ItemStack(Items.ARROW));
        steelBow.use(level, bowActor, InteractionHand.MAIN_HAND);
        require(steelBow.releaseUsing(shotBow, level, bowActor,
                steelBow.getUseDuration(shotBow, bowActor) - 15), "native partial draw did not release a shot");
    }

    private void checkPartialDrawArrow(ServerLevel level) {
        var partial = arrowsOwnedBy(level, bowActor);
        require(!partial.isEmpty() && partial.getFirst().getDeltaMovement().length() > 2.5
                        && partial.getFirst().getDeltaMovement().length() < 4.0,
                "steel bow partial draw did not retain and scale the native power curve");
        partial.forEach(Arrow::discard);
        pass("steel bow 30-tick pull, 2.5x launch velocity, unchanged base damage, native Power and durability");
    }

    private List<Arrow> arrowsOwnedBy(ServerLevel level, ServerPlayer owner) {
        return level.getEntitiesOfClass(Arrow.class, around(owner),
                candidate -> candidate.getOwner() == owner && candidate.getWeaponItem().is(steelBow));
    }

    private static AABB around(ServerPlayer actor) { return actor.getBoundingBox().inflate(16.0); }

    private void checkFishingRod(ServerLevel level) {
        var steelRod = (SteelFishingRodItem) Content.STEEL_EQUIPMENT.get("steel_fishing_rod");
        ItemStack stack = new ItemStack(steelRod);
        require(stack.get(DataComponents.MAX_DAMAGE) == null, "steel fishing rod still has MAX_DAMAGE");
        require(stack.has(DataComponents.UNBREAKABLE), "steel fishing rod lacks UNBREAKABLE");
        require(stack.get(DataComponents.ENCHANTABLE).value() == 14, "steel fishing rod enchantability is not iron");
        require(stack.is(ItemTags.FISHING_ENCHANTABLE), "steel fishing rod missing native fishing enchantment tag");
        var actor = actor(level, "SteelRodProbe");
        var enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var lureLuck = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        lureLuck.set(enchantments.getOrThrow(Enchantments.LURE), 1);
        lureLuck.set(enchantments.getOrThrow(Enchantments.LUCK_OF_THE_SEA), 1);
        stack.set(DataComponents.ENCHANTMENTS, lureLuck.toImmutable());
        require(net.minecraft.world.item.enchantment.EnchantmentHelper.getFishingLuckBonus(level, stack, actor) > 0,
                "native Luck of the Sea is unsupported on steel fishing rod");
        require(net.minecraft.world.item.enchantment.EnchantmentHelper.getFishingTimeReduction(level, stack, actor) > 0,
                "native Lure is unsupported on steel fishing rod");
        actor.setItemSlot(EquipmentSlot.MAINHAND, stack);
        steelRod.use(level, actor, InteractionHand.MAIN_HAND);
        FishingHook hook = actor.fishing;
        require(hook != null && hook.level() == level, "steel rod did not create the native fishing bobber");
        hook.tick();
        require(!hook.isRemoved(), "native fishing bobber rejected steel rod after owner tick");
        hook.discard();
        actor.fishing = null;
        pass("steel fishing rod unbreakable, enchantable, and native bobber");
    }

    private void checkSpear() {
        ItemStack steel = new ItemStack(Content.STEEL_EQUIPMENT.get("steel_spear"));
        ItemStack netherite = new ItemStack(Items.NETHERITE_SPEAR);
        require(steel.get(DataComponents.MAX_DAMAGE) == Math.round(netherite.get(DataComponents.MAX_DAMAGE) * 1.3f),
                "steel spear durability is not rounded +30% netherite");
        require(steel.get(DataComponents.ENCHANTABLE).value() == 14, "steel spear enchantability is not iron");
        for (var type : List.of(DataComponents.ATTRIBUTE_MODIFIERS, DataComponents.TOOL,
                DataComponents.KINETIC_WEAPON, DataComponents.PIERCING_WEAPON, DataComponents.DAMAGE_TYPE,
                DataComponents.ATTACK_RANGE)) {
            require(java.util.Objects.equals(steel.get(type), netherite.get(type)),
                    "steel spear native component differs: " + type);
        }
        for (var tag : List.of(ItemTags.SPEARS, ItemTags.DURABILITY_ENCHANTABLE,
                ItemTags.MELEE_WEAPON_ENCHANTABLE, ItemTags.LUNGE_ENCHANTABLE)) {
            require(steel.is(tag) == netherite.is(tag), "steel spear tag membership differs from netherite: " + tag);
        }
        require(!steel.is(ItemTags.TRIDENT_ENCHANTABLE) && !netherite.is(ItemTags.TRIDENT_ENCHANTABLE),
                "steel spear unexpectedly receives trident-only enchantments");
        require(steel.get(DataComponents.REPAIRABLE).isValidRepairItem(new ItemStack(Content.STEEL_INGOT)),
                "steel spear repair tag excludes steel ingot");
        pass("steel spear netherite native attack components, +30% durability, iron enchantability and repair");
    }

    private void checkShieldBlocking(ServerLevel level) {
        var actor = actor(level, "SteelShieldProbe");
        Vec3 front = actor.position().add(0, 0, 2);
        for (var damageKey : List.of(DamageTypes.EXPLOSION, DamageTypes.PLAYER_EXPLOSION,
                DamageTypes.BAD_RESPAWN_POINT)) {
            DamageSource explosion = damageSource(level, damageKey, front);
            require(explosion.is(DamageTypeTags.IS_EXPLOSION), "probe damage key lost is_explosion tag: " + damageKey);
            float vanillaBlocked = block(actor, Items.SHIELD, level, explosion);
            float steelBlocked = block(actor, Content.STEEL_EQUIPMENT.get("steel_shield"), level, explosion);
            require(vanillaBlocked == 0.0f, "vanilla shield blocked explosion " + damageKey + ": " + vanillaBlocked);
            require(steelBlocked > 0.0f, "steel shield failed to block explosion " + damageKey);
        }
        for (var damageKey : List.of(damageTypeKey("out_of_world"), DamageTypes.SONIC_BOOM)) {
            DamageSource bypass = damageSource(level, damageKey, front);
            require(bypass.is(DamageTypeTags.BYPASSES_SHIELD), "probe damage key lost native bypass-shield tag: " + damageKey);
            require(block(actor, Items.SHIELD, level, bypass) == 0.0f, "vanilla shield blocked native bypass " + damageKey);
            require(block(actor, Content.STEEL_EQUIPMENT.get("steel_shield"), level, bypass) == 0.0f,
                    "steel shield lost native bypass " + damageKey);
        }
        DamageSource ordinary = damageSource(level, DamageTypes.PLAYER_ATTACK, front);
        require(block(actor, Items.SHIELD, level, ordinary) > 0.0f, "vanilla shield stopped blocking ordinary damage");
        require(block(actor, Content.STEEL_EQUIPMENT.get("steel_shield"), level, ordinary) > 0.0f,
                "steel shield stopped blocking ordinary damage");
        pass("vanilla/steel shield typed explosion block and native bypass behavior");
    }

    private void checkShieldBannerSerialization(ServerLevel level) {
        var patterns = new BannerPatternLayers.Builder().addIfRegistered(
                level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN), BannerPatterns.STRIPE_LEFT,
                DyeColor.RED).build();
        ItemStack shield = new ItemStack(Content.STEEL_EQUIPMENT.get("steel_shield"));
        shield.set(DataComponents.BANNER_PATTERNS, patterns);
        shield.set(DataComponents.BASE_COLOR, DyeColor.BLUE);
        var client = PolymerItemUtils.getPolymerItemStack(shield, PacketContext.get(), level.registryAccess());
        require(client.is(Items.SHIELD), "steel shield did not map to native shield item");
        require(java.util.Objects.equals(patterns, client.get(DataComponents.BANNER_PATTERNS)), "banner pattern component was lost through Polymer");
        require(client.get(DataComponents.BASE_COLOR) == DyeColor.BLUE, "banner shield base color was lost through Polymer");
        require(client.get(DataComponents.BLOCKS_ATTACKS).equals(shield.get(DataComponents.BLOCKS_ATTACKS)),
                "native blocking component was lost through Polymer");
        pass("steel shield native banner components and Polymer mapping");
    }

    private void checkShieldDecorationRecipe(ServerLevel level) {
        var recipeKey = ResourceKey.<net.minecraft.world.item.crafting.Recipe<?>>create(
                Registries.RECIPE, Identifier.withDefaultNamespace("shield_decoration"));
        var holder = level.getServer().getRecipeManager().byKey(recipeKey).orElseThrow(
                () -> new IllegalStateException("native shield_decoration recipe is not registered"));
        var recipe = (ShieldDecorationRecipe) holder.value();
        ItemStack banner = new ItemStack(Items.BANNER.red());
        banner.set(DataComponents.BASE_COLOR, DyeColor.RED);
        var steelInput = CraftingInput.of(2, 1, List.of(banner,
                new ItemStack(Content.STEEL_EQUIPMENT.get("steel_shield"))));
        require(recipe.matches(steelInput, level), "native banner recipe does not match a steel shield");
        ItemStack decorated = recipe.assemble(steelInput);
        require(decorated.is(Content.STEEL_EQUIPMENT.get("steel_shield")),
                "native banner recipe changed steel shield into a vanilla shield");
        require(decorated.get(DataComponents.BASE_COLOR) == DyeColor.RED,
                "native banner recipe lost the banner base color");
        require(java.util.Objects.equals(decorated.get(DataComponents.BANNER_PATTERNS),
                        banner.get(DataComponents.BANNER_PATTERNS)),
                "native banner recipe lost banner pattern layers");

        var vanillaInput = CraftingInput.of(2, 1,
                List.of(new ItemStack(Items.BANNER.red()), new ItemStack(Items.SHIELD)));
        require(recipe.matches(vanillaInput, level) && recipe.assemble(vanillaInput).is(Items.SHIELD),
                "vanilla shield decoration behavior regressed");
        pass("native shield_decoration matches and assembles steel and vanilla shields");
    }

    private float block(ProbeServerPlayer actor, Item item, ServerLevel level, DamageSource source) {
        actor.stopUsingItem();
        ItemStack stack = new ItemStack(item);
        actor.setItemSlot(EquipmentSlot.OFFHAND, stack);
        actor.startUsingItem(InteractionHand.OFF_HAND);
        actor.advanceUseItemTicks(5); // Native shield delay is 0.25 s.
        ItemStack blocking = actor.getItemBlockingWith();
        if (!actor.isUsingItem() || blocking == null) {
            throw new IllegalStateException("shield did not become active after 5 native use ticks: using="
                    + actor.isUsingItem() + ", item=" + actor.getUseItem() + ", remaining="
                    + actor.getUseItemRemainingTicks() + ", blocks=" + stack.get(DataComponents.BLOCKS_ATTACKS));
        }
        float result = actor.applyItemBlocking(level, source, 10.0f);
        System.out.println("[steel-equipment-probe] shield item=" + item + ", remaining="
                + actor.getUseItemRemainingTicks() + ", blocking=" + blocking + ", reduction=" + result);
        return result;
    }

    private DamageSource damageSource(ServerLevel level, ResourceKey<DamageType> key, Vec3 sourcePosition) {
        Holder<DamageType> type = level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(key);
        return new DamageSource(type, sourcePosition);
    }

    private ProbeServerPlayer actor(ServerLevel level, String name) {
        var profile = new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name);
        ProbeActors.create(level, profile); // Initialize Ledger identity as for a normal login.
        var actor = new ProbeServerPlayer(level, profile);
        new ProbePackets(actor);
        actor.initInventoryMenu();
        actor.setGameMode(GameType.SURVIVAL);
        actor.setPos(anchor.getX() + 0.5, anchor.getY() + 2.0, anchor.getZ() + 0.5);
        actor.setYRot(0);
        actor.setXRot(0);
        return actor;
    }

    private static final class ProbeServerPlayer extends ServerPlayer {
        ProbeServerPlayer(ServerLevel level, GameProfile profile) {
            super(level.getServer(), level, profile, ClientInformation.createDefault());
        }

        void advanceUseItemTicks(int ticks) {
            for (int i = 0; i < ticks && isUsingItem(); i++) updateUsingItem(useItem);
        }
    }

    private static TagKey<Item> enchantableTag(String tag) {
        return TagKey.create(Registries.ITEM, Identifier.withDefaultNamespace("enchantable/" + tag));
    }

    private static ResourceKey<DamageType> damageTypeKey(String id) {
        return ResourceKey.create(Registries.DAMAGE_TYPE, Identifier.withDefaultNamespace(id));
    }

    private static Item nativeTool(String id) {
        return switch (id) {
            case "steel_sword" -> Items.NETHERITE_SWORD;
            case "steel_pickaxe" -> Items.NETHERITE_PICKAXE;
            case "steel_axe" -> Items.NETHERITE_AXE;
            case "steel_shovel" -> Items.NETHERITE_SHOVEL;
            case "steel_hoe" -> Items.NETHERITE_HOE;
            default -> throw new IllegalArgumentException(id);
        };
    }

    private static Item nativeArmor(String id) {
        return switch (id) {
            case "helmet" -> Items.NETHERITE_HELMET;
            case "chestplate" -> Items.NETHERITE_CHESTPLATE;
            case "leggings" -> Items.NETHERITE_LEGGINGS;
            case "boots" -> Items.NETHERITE_BOOTS;
            default -> throw new IllegalArgumentException(id);
        };
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
    private void pass(String message) {
        checks.add(message);
        System.out.println("[steel-equipment-probe] PASS " + message);
    }
}
