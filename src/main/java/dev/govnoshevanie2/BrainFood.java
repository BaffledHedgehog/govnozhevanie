package dev.govnoshevanie2;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.Level;
import java.util.UUID;
import java.util.function.Supplier;

/** Native food components and owner-aware consumption for local player heads. */
public final class BrainFood {
    private static final FoodProperties FOOD = new FoodProperties(0, 0.0F, true);
    private static final java.util.Set<ServerPlayer> RESYNC=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private BrainFood() {}

    static Item.Properties prepare(Item.Properties properties) {
        return properties.component(DataComponents.FOOD, FOOD)
                .component(DataComponents.CONSUMABLE, Consumables.DEFAULT_FOOD);
    }

    public static ItemStack prepare(ItemStack stack) {
        if(!isBrain(stack))return stack;
        stack.set(DataComponents.FOOD, FOOD);
        stack.set(DataComponents.CONSUMABLE, Consumables.DEFAULT_FOOD);
        return stack;
    }

    public static boolean isBrain(ItemStack stack) {
        if (stack.is(Content.BRAIN_BLOCK)) return true;
        var profile = stack.get(DataComponents.PROFILE);
        return stack.is(net.minecraft.world.item.Items.PLAYER_HEAD) && hasBrainSkin(profile);
    }

    static boolean isBrainProfile(ResolvableProfile profile) { return hasBrainSkin(profile); }

    private static boolean hasBrainSkin(ResolvableProfile profile) {
        return profile != null && profile.skinPatch().body().isPresent()
                && profile.skinPatch().body().get().texturePath().equals(
                        Govnoshevanie2.id("textures/entity/brain_block.png"));
    }

    private static boolean ownedBy(ItemStack stack, ServerPlayer player) {
        var profile = stack.get(DataComponents.PROFILE);
        if (!hasBrainSkin(profile)) return false;
        UUID owner = profile.partialProfile().id();
        return player.getUUID().equals(owner);
    }

    public static ItemStack finish(ItemStack stack, Level level, LivingEntity entity, Supplier<ItemStack> vanilla) {
        if (!isBrain(stack)) return vanilla.get();
        if (entity instanceof ServerPlayer player && ownedBy(stack, player)) {
            ItemStack result = vanilla.get();
            Brains.restore(player);
            return result;
        }

        level.playSound(null, entity.getX(), entity.getY(), entity.getZ(), Content.VOMITING,
                SoundSource.PLAYERS, 1.0F, 1.0F);
        if (entity instanceof ServerPlayer player) {
            player.sendSystemMessage(Component.translatable("message.govnoshevanie2.not_your_brains")
                    .withStyle(ChatFormatting.RED));
            RESYNC.add(player);
        }
        entity.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 1));
        return stack;
    }

    static void initialize(){
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server->{
            if(RESYNC.isEmpty())return;
            var work=java.util.List.copyOf(RESYNC);RESYNC.clear();
            // After the native use-complete packet: undo the client's predicted
            // food shrink even though the authoritative stack never changed.
            for(var player:work)if(!player.isRemoved())player.inventoryMenu.sendAllDataToRemote();
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server->RESYNC.clear());
    }
}
