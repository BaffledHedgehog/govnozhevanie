package dev.govnoshevanie2;

import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Virtual enchantment levels sourced from a player's carried artifact bag. */
public final class ArtifactEnchanting {
    private static volatile net.minecraft.server.MinecraftServer server;
    public static void starting(net.minecraft.server.MinecraftServer value) { server=value; }
    private static final EquipmentSlot[] SLOTS = EquipmentSlot.values();
    private static final Map<ItemStack, ServerPlayer> EQUIPPED_OWNERS = new IdentityHashMap<>();
    private static final Map<ServerPlayer, Snapshot> SNAPSHOTS = new IdentityHashMap<>();
    private static final ThreadLocal<ServerPlayer> OWNER_CONTEXT = new ThreadLocal<>();
    private static final ThreadLocal<Integer> FORCED_EXTRA = new ThreadLocal<>();

    private record ModifierKey(Holder<Attribute> attribute, Identifier id, AttributeModifier.Operation operation) {}
    private static final class Snapshot {
        final ItemStack[] stacks;
        final ItemEnchantments[] enchantments;
        final double bonus;
        final Map<Holder<Attribute>, List<Identifier>> applied;
        Snapshot(ItemStack[] stacks, ItemEnchantments[] enchantments, double bonus,
                 Map<Holder<Attribute>, List<Identifier>> applied) {
            this.stacks = stacks; this.enchantments = enchantments; this.bonus = bonus; this.applied = applied;
        }
    }

    private ArtifactEnchanting() {}

    /** Reindex and refresh modifiers only when an equipped stack/component or strength changes. */
    public static void refresh(ServerPlayer player) {
        double bonus = ArtifactPassives.value(player, "enchantment_strength");
        Snapshot previous = SNAPSHOTS.get(player);
        boolean changed = previous == null || Double.doubleToLongBits(previous.bonus) != Double.doubleToLongBits(bonus);
        if (!changed) for (int i = 0; i < SLOTS.length; i++) {
            ItemStack stack = player.getItemBySlot(SLOTS[i]);
            ItemEnchantments enchants = stack.getEnchantments();
            if (previous.stacks[i] != stack || !previous.enchantments[i].equals(enchants)) { changed = true; break; }
        }
        if (!changed) return;

        if (previous != null) removeApplied(player, previous.applied);
        if(previous!=null)for(var old:previous.stacks)EQUIPPED_OWNERS.remove(old,player);
        ItemStack[] stacks = new ItemStack[SLOTS.length];
        ItemEnchantments[] enchantments = new ItemEnchantments[SLOTS.length];
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack stack = player.getItemBySlot(SLOTS[i]);
            stacks[i] = stack;
            enchantments[i] = stack.getEnchantments();
            if(!stack.isEmpty()&&bonus>0)EQUIPPED_OWNERS.put(stack,player);
        }
        Map<Holder<Attribute>, List<Identifier>> applied = bonus > 0
                ? applyVirtualModifiers(player, stacks, bonus) : Map.of();
        if (bonus <= 0 && allEmpty(stacks)) SNAPSHOTS.remove(player);
        else SNAPSHOTS.put(player, new Snapshot(stacks, enchantments, bonus, applied));
        if((previous==null?bonus>0:Double.doubleToLongBits(previous.bonus)!=Double.doubleToLongBits(bonus))) {
            EnchantmentHelper.stopLocationBasedEffects(player);
            EnchantmentHelper.runLocationChangedEffects(player.level(),player);
        }
    }

    public static void forget(ServerPlayer player) {
        Snapshot snapshot = SNAPSHOTS.remove(player);
        if (snapshot == null) return;
        for (ItemStack stack : snapshot.stacks) EQUIPPED_OWNERS.remove(stack, player);
        removeApplied(player, snapshot.applied);
    }

    private static boolean allEmpty(ItemStack[] stacks) {
        for (ItemStack stack : stacks) if (!stack.isEmpty()) return false;
        return true;
    }

    private static void removeApplied(ServerPlayer player, Map<Holder<Attribute>, List<Identifier>> applied) {
        for (var entry : applied.entrySet()) {
            AttributeInstance instance = player.getAttribute(entry.getKey());
            if (instance != null) for (Identifier id : entry.getValue()) instance.removeModifier(id);
        }
    }

    private static Map<Holder<Attribute>, List<Identifier>> applyVirtualModifiers(
            ServerPlayer player, ItemStack[] stacks, double bonus) {
        double effectiveBonus = Math.min(bonus, Integer.MAX_VALUE - 1d);
        int floorExtra = (int)Math.floor(effectiveBonus);
        double fraction = effectiveBonus - floorExtra;
        Map<Holder<Attribute>, List<Identifier>> applied = new HashMap<>();
        int serial = 0;
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack stack = stacks[i];
            if (stack.isEmpty() || stack.getEnchantments().isEmpty()) continue;
            Map<ModifierKey, Double> base = collect(player, stack, SLOTS[i], 0);
            Map<ModifierKey, Double> low = collect(player, stack, SLOTS[i], floorExtra);
            Map<ModifierKey, Double> high = fraction == 0 ? low : collect(player, stack, SLOTS[i], floorExtra + 1);
            var keys = new java.util.HashSet<ModifierKey>();
            keys.addAll(base.keySet()); keys.addAll(low.keySet()); keys.addAll(high.keySet());
            for (ModifierKey key : keys) {
                double baseline = base.getOrDefault(key, 0d);
                double expected = low.getOrDefault(key, 0d) * (1 - fraction) + high.getOrDefault(key, 0d) * fraction;
                double delta = key.operation()==AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
                        ? baseline<=-1?0:(expected-baseline)/(1+baseline) : expected-baseline;
                if (!Double.isFinite(delta) || Math.abs(delta) < 1.0e-12) continue;
                AttributeInstance instance = player.getAttribute(key.attribute());
                if (instance == null) continue;
                Identifier id = Govnoshevanie2.id("artifact/enchantment_strength/" + SLOTS[i].getName() + "/" + serial++);
                instance.addTransientModifier(new AttributeModifier(id, delta, key.operation()));
                applied.computeIfAbsent(key.attribute(), unused -> new ArrayList<>()).add(id);
            }
        }
        Map<Holder<Attribute>, List<Identifier>> immutable = new HashMap<>();
        applied.forEach((attribute, ids) -> immutable.put(attribute, List.copyOf(ids)));
        return Map.copyOf(immutable);
    }

    private static Map<ModifierKey, Double> collect(ServerPlayer player, ItemStack stack, EquipmentSlot slot, int extra) {
        Map<ModifierKey, Double> result = new HashMap<>();
        withOwner(player, () -> withForcedExtra(extra, () -> {
            EnchantmentHelper.forEachModifier(stack, slot, (attribute, modifier) ->
                    result.merge(new ModifierKey(attribute, modifier.id(), modifier.operation()), modifier.amount(), Double::sum));
            return null;
        }));
        return result;
    }

    public static <T> T withOwner(ServerPlayer player, Supplier<T> action) {
        ServerPlayer previous = OWNER_CONTEXT.get();
        OWNER_CONTEXT.set(player);
        try { return action.get(); }
        finally { if (previous == null) OWNER_CONTEXT.remove(); else OWNER_CONTEXT.set(previous); }
    }

    private static <T> T withForcedExtra(int extra, Supplier<T> action) {
        Integer previous = FORCED_EXTRA.get();
        FORCED_EXTRA.set(extra);
        try { return action.get(); }
        finally { if (previous == null) FORCED_EXTRA.remove(); else FORCED_EXTRA.set(previous); }
    }
    /** Native equipment keeps its baseline; the tracked delta supplies the virtual increase once. */
    public static <T> T nativeAttributes(Supplier<T> action) {
        return FORCED_EXTRA.get()!=null?action.get():withForcedExtra(0,action);
    }
    public static void clear() {
        for(var player:List.copyOf(SNAPSHOTS.keySet()))forget(player);
        EQUIPPED_OWNERS.clear();OWNER_CONTEXT.remove();FORCED_EXTRA.remove();
        server=null;
    }

    private static int extra(ServerPlayer player, double bonus) {
        Integer forced = FORCED_EXTRA.get();
        return forced != null ? forced : ArtifactPassives.fractional(player, bonus);
    }

    public static ServerPlayer owner(ItemStack stack) {
        var current=server;if(current==null||!current.isSameThread())return null;
        ServerPlayer contextual = OWNER_CONTEXT.get();
        return contextual != null ? contextual : EQUIPPED_OWNERS.get(stack);
    }

    /** Copy enchantments before changing levels; the source stack is never mutated. */
    public static ItemEnchantments virtual(ItemStack stack, ItemEnchantments source, LivingEntity entity) {
        ServerPlayer player = entity instanceof ServerPlayer server ? server : owner(stack);
        return virtual(source, player);
    }

    public static ItemEnchantments virtual(ItemStack stack, ItemEnchantments source) {
        return virtual(source, owner(stack));
    }

    private static ItemEnchantments virtual(ItemEnchantments source, ServerPlayer player) {
        if (player == null || source == null || source.isEmpty()) return source;
        if(!player.level().getServer().isSameThread())return source;
        double bonus = ArtifactPassives.value(player, "enchantment_strength");
        if (bonus <= 0) return source;
        ItemEnchantments.Mutable copy = new ItemEnchantments.Mutable(source);
        for (var enchantment : source.keySet()) {
            int current = source.getLevel(enchantment);
            int extra = extra(player, bonus);
            if (extra > 0) copy.set(enchantment, (int)Math.min(Integer.MAX_VALUE, (long)current + extra));
        }
        return copy.toImmutable();
    }

    public static int directLevel(int level, ItemStack stack) {
        if (level <= 0) return level;
        ServerPlayer player = owner(stack);
        if (player == null) return level;
        int added = extra(player, ArtifactPassives.value(player, "enchantment_strength"));
        return (int)Math.min(Integer.MAX_VALUE, (long)level + added);
    }
}
