package dev.govnoshevanie2;

import java.util.*;
import net.fabricmc.fabric.api.event.player.*;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Real server events and explicitly named contextual variants. No polling of blocks or worlds. */
public final class NexusAbilityTriggers {
    private static final Set<String> NAMES = new LinkedHashSet<>();
    private static final Set<String> CARRIERS = new HashSet<>();
    private static final List<String> PERIODIC = List.of(("tick tick_inventory tick_held tick_equipped tick_day tick_night tick_rain tick_thunder tick_clear "
            +"tick_overworld tick_nether tick_end tick_water tick_underwater tick_lava tick_fire tick_ground tick_airborne tick_sprinting tick_sneaking "
            +"tick_swimming tick_elytra tick_riptide tick_mounted tick_sleeping tick_powder_snow tick_climbing tick_full_health tick_low_health "
            +"tick_moving tick_still tick_full_hunger tick_low_hunger").split(" "));
    static {
        add("use_air use_block use_entity attack_entity mine_start block_break hit_entity kill_entity hurt shield_block death dimension_change jump land heal totem_save tick tick_inventory tick_held tick_equipped");
        carriers("use_air use_block use_entity attack_entity mine_start block_break");
        for (String event : List.of("use_air", "use_block", "use_entity", "attack_entity", "mine_start", "block_break")) {
            add(event + "_sneaking " + event + "_sprinting");
            carriers(event + "_sneaking " + event + "_sprinting");
        }
        carriers("consume eat drink release_use charge bow_charge crossbow_charge trident_charge crossbow_load craft durability_loss item_break equip unequip pickup drop block_place strip scrape unwax till flatten ignite wax shear brush horn spyglass");
        add("projectile_launch projectile_hit_entity projectile_hit_block projectile_hit critical_hit enchantment_hit teleport");
        carriers("smelt anvil repair enchant smithing");
        for (String base : List.of("hurt", "hit_entity"))
            for (String kind : List.of("fire", "projectile", "explosion", "fall", "drowning", "freezing", "lightning", "magic", "melee", "player", "mob", "mace", "armor_bypass")) add(base + "_" + kind);
        for (String state : List.of("sprint", "sneak", "swim", "elytra", "riptide", "mount", "submerged", "burning", "sleep", "climb")) add(state + "_start " + state + "_stop");
        add("tick_day tick_night tick_rain tick_thunder tick_clear tick_overworld tick_nether tick_end tick_water tick_underwater tick_lava tick_fire tick_ground tick_airborne tick_sprinting tick_sneaking tick_swimming tick_elytra tick_riptide tick_mounted tick_sleeping tick_climbing tick_powder_snow tick_full_health tick_low_health tick_full_hunger tick_low_hunger tick_moving tick_still");
        NAMES.remove("login");
        CARRIERS.retainAll(NAMES);
    }
    private NexusAbilityTriggers() {}
    private static void add(String words) { NAMES.addAll(List.of(words.split(" "))); }
    private static void carriers(String words) { add(words); CARRIERS.addAll(List.of(words.split(" "))); }
    public static Set<String> allNames() { return Collections.unmodifiableSet(NAMES); }
    /** Events supporting dispatch to the actual carrier; recipe operations additionally notify equipped gear. */
    public static boolean carrierEvent(String event) { return CARRIERS.contains(event); }
    /** These saved trigger names are dispatched on the native twenty-tick cadence. */
    public static boolean periodicEvent(String event) { return PERIODIC.contains(event); }
    public static long minimumTimerTicks(int cooldownTicks) { return Math.max(20L,((Math.max(0L,cooldownTicks)+19)/20)*20); }

    public static boolean projectileEvent(String event){
        return Set.of("projectile_launch","projectile_hit","projectile_hit_entity","projectile_hit_block").contains(event);
    }
    /** Capabilities of the item itself, rather than a projectile fired by another held item. */
    public static boolean projectileCarrier(String event,ItemStack stack){
        if(stack.isEmpty())return false;
        var item=stack.getItem();
        if(item instanceof ProjectileWeaponItem||item instanceof TridentItem||item instanceof EnderpearlItem)return true;
        // Rods/rockets construct their projectile directly, without Projectile.shoot.
        // Their native collision callback can fire hit events, but not our launch event.
        if(item instanceof FishingRodItem||item instanceof FireworkRocketItem)return !event.equals("projectile_launch");
        // Arrow ammunition and fire charges only become projectiles through another
        // launcher/dispenser. The interface also covers modded throwable subclasses.
        return item instanceof ProjectileItem&&!(item instanceof ArrowItem)&&!(item instanceof FireChargeItem);
    }

    public static boolean compatible(String event, ItemStack stack) {
        if (!NAMES.contains(event) || stack.isEmpty() || !NexusRelicPolicy.allowsTrigger(stack,event)) return false;
        Item item = stack.getItem();
        return switch (event) {
            case "consume" -> stack.has(DataComponents.CONSUMABLE);
            case "eat" -> stack.getUseAnimation() == ItemUseAnimation.EAT;
            case "drink" -> stack.getUseAnimation() == ItemUseAnimation.DRINK;
            case "durability_loss", "item_break" -> stack.isDamageableItem();
            case "block_place" -> item instanceof BlockItem;
            case "strip", "scrape", "unwax" -> stack.is(net.minecraft.tags.ItemTags.AXES);
            case "till" -> stack.is(net.minecraft.tags.ItemTags.HOES);
            case "flatten" -> stack.is(net.minecraft.tags.ItemTags.SHOVELS);
            case "ignite" -> item instanceof FlintAndSteelItem || item instanceof FireChargeItem;
            case "wax" -> item == Items.HONEYCOMB;
            case "shear" -> item instanceof ShearsItem;
            case "brush" -> item instanceof BrushItem;
            case "horn" -> item instanceof InstrumentItem;
            case "spyglass" -> item instanceof SpyglassItem;
            case "bow_charge" -> item instanceof BowItem;
            case "crossbow_charge", "crossbow_load" -> item instanceof CrossbowItem;
            case "trident_charge" -> item instanceof TridentItem;
            case "charge", "release_use" -> stack.getUseAnimation() != ItemUseAnimation.NONE;
            case "equip", "unequip" -> stack.has(DataComponents.EQUIPPABLE);
            case "shield_block" -> stack.has(DataComponents.BLOCKS_ATTACKS);
            case "projectile_launch", "projectile_hit", "projectile_hit_entity", "projectile_hit_block" -> projectileCarrier(event,stack);
            default -> true;
        };
    }
    /** Repeated entries are intentional weights: native tool/food/ranged triggers dominate their carriers. */
    public static List<String> candidates(ItemStack stack) {
        var result = new ArrayList<String>();
        for (String event : NAMES) if (compatible(event, stack)) result.add(event);
        for (String event : List.of("consume", "eat", "drink", "bow_charge", "crossbow_charge", "crossbow_load", "trident_charge", "strip", "till", "flatten", "block_place", "durability_loss", "equip", "shield_block"))
            if (compatible(event, stack)) for (int i = 0; i < 12; i++) result.add(event);
        if (stack.has(DataComponents.TOOL)&&compatible("block_break",stack)) for (int i = 0; i < 18; i++) { result.add("block_break"); result.add("mine_start"); }
        if (NexusRelicPolicy.weapon(stack)) for(int i=0;i<18;i++){if(compatible("hit_entity",stack))result.add("hit_entity");if(compatible("attack_entity",stack))result.add("attack_entity");}
        if (stack.has(DataComponents.EQUIPPABLE)) for (int i = 0; i < 15; i++) result.add("hurt");
        return List.copyOf(result);
    }

    /** Only events the native creature can produce; no player recipe/use callbacks. */
    public static List<String> mobCandidates(Mob mob){
        var names=new ArrayList<String>();
        for(String event:NAMES){
            if(event.equals("death"))continue;
            boolean owner=event.equals("hit_entity")||event.startsWith("hit_entity_")||event.equals("hurt")||event.startsWith("hurt_")||event.equals("kill_entity")||event.equals("death")||event.equals("heal")||event.equals("land")||event.equals("jump")||event.equals("tick")||event.equals("tick_equipped")||event.equals("tick_held")||event.startsWith("tick_")||event.startsWith("mount_")||event.startsWith("swim_")||event.startsWith("submerged_")||event.startsWith("burning_")||event.startsWith("climb_");
            if(!owner||event.equals("tick_inventory")||event.contains("hunger")||event.contains("sneak")||event.contains("sprint")||event.contains("sleep")||event.contains("riptide"))continue;
            if(event.equals("tick_overworld")&&mob.level().dimension()!=Level.OVERWORLD||event.equals("tick_nether")&&mob.level().dimension()!=Level.NETHER||event.equals("tick_end")&&mob.level().dimension()!=Level.END)continue;
            if((event.equals("tick_elytra")||event.startsWith("elytra_"))&&!mob.getItemBySlot(EquipmentSlot.CHEST).has(DataComponents.GLIDER))continue;
            if(event.equals("shield_block")&&!mob.getMainHandItem().has(DataComponents.BLOCKS_ATTACKS)&&!mob.getOffhandItem().has(DataComponents.BLOCKS_ATTACKS))continue;
            names.add(event);
        }
        if(mob instanceof net.minecraft.world.entity.monster.RangedAttackMob){names.add("projectile_launch");names.add("projectile_hit");names.add("projectile_hit_entity");names.add("projectile_hit_block");}
        return List.copyOf(names);
    }

    public static void initialize() {
        UseItemCallback.EVENT.register((p, level, hand) -> {
            contextual("use_air", p, null, p.getEyePosition().add(p.getLookAngle().scale(5)), p.getItemInHand(hand));
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((p, level, hand, hit) -> {
            contextual("use_block", p, null, hit.getLocation(), p.getItemInHand(hand)); return InteractionResult.PASS;
        });
        UseEntityCallback.EVENT.register((p, level, hand, target, hit) -> {
            contextual("use_entity", p, target, target.position(), p.getItemInHand(hand)); return InteractionResult.PASS;
        });
        AttackEntityCallback.EVENT.register((p, level, hand, target, hit) -> {
            contextual("attack_entity", p, target, target.position(), p.getItemInHand(hand)); return InteractionResult.PASS;
        });
        AttackBlockCallback.EVENT.register((p, level, hand, pos, direction) -> {
            contextual("mine_start", p, null, Vec3.atCenterOf(pos), p.getItemInHand(hand)); return InteractionResult.PASS;
        });
        PlayerBlockBreakEvents.AFTER.register((level, p, pos, state, be) -> contextual("block_break", p, null, Vec3.atCenterOf(pos), p.getMainHandItem()));
        ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, damage, blocked) -> {
            if (blocked) fire("shield_block", victim, source.getEntity(), victim.position(), victim.getUseItem());
            if (damage <= 0) return;
            damage("hurt", victim, source.getEntity(), source, damage);
            if (source.getEntity() instanceof LivingEntity attacker) damage("hit_entity", attacker, victim, source, damage);
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((victim, source) -> {
            fire("death", victim, source.getEntity(), victim.position(), null);
            if (source.getEntity() instanceof LivingEntity killer) fire("kill_entity", killer, victim, victim.position(), null);
        });
    }
    public static void fire(String event, LivingEntity actor, Entity target, Vec3 at, ItemStack item) {
        if (actor.level() instanceof ServerLevel && (!(actor instanceof Player p) || !p.isSpectator()))
            NexusAbilityRuntime.fire(event, actor, target, at, item);
    }
    /** A recipe operation can activate carried gear and a component-bearing result. Shared cooldowns deduplicate it. */
    public static void operation(String event, LivingEntity actor, ItemStack result) {
        fire(event, actor, null, actor.position(), null);
        fire(event, actor, null, actor.position(), result);
    }
    public static void contextual(String event, LivingEntity actor, Entity target, Vec3 at, ItemStack item) {
        fire(event, actor, target, at, item);
        if (actor.isShiftKeyDown()) fire(event + "_sneaking", actor, target, at, item);
        if (actor.isSprinting()) fire(event + "_sprinting", actor, target, at, item);
    }
    private static void damage(String base, LivingEntity actor, Entity target, DamageSource source, float amount) {
        NexusAbilityRuntime.fire(base, actor, target, target == null ? actor.position() : target.position(), null, amount);
        var kinds = new ArrayList<String>(4);
        if (source.is(DamageTypeTags.IS_FIRE)) kinds.add("fire");
        if (source.is(DamageTypeTags.IS_PROJECTILE)) kinds.add("projectile");
        if (source.is(DamageTypeTags.IS_EXPLOSION)) kinds.add("explosion");
        if (source.is(DamageTypeTags.IS_FALL)) kinds.add("fall");
        if (source.is(DamageTypeTags.IS_DROWNING)) kinds.add("drowning");
        if (source.is(DamageTypeTags.IS_FREEZING)) kinds.add("freezing");
        if (source.is(DamageTypeTags.IS_LIGHTNING)) kinds.add("lightning");
        if (source.is(DamageTypeTags.WITCH_RESISTANT_TO)) kinds.add("magic");
        if (source.is(DamageTypeTags.IS_MACE_SMASH)) kinds.add("mace");
        if (source.is(DamageTypeTags.BYPASSES_ARMOR)) kinds.add("armor_bypass");
        if (source.getEntity() instanceof Player) kinds.add("player");
        else if (source.getEntity() instanceof Mob) kinds.add("mob");
        if (source.getDirectEntity() instanceof LivingEntity && !source.is(DamageTypeTags.IS_EXPLOSION)) kinds.add("melee");
        for (String kind : kinds) NexusAbilityRuntime.fire(base + "_" + kind, actor, target, target == null ? actor.position() : target.position(), null, amount);
    }

    /** Called every 20 ticks by each living owner's native tick, only when abilities exist. */
    public static void timers(LivingEntity actor) {
        for(var event:PERIODIC)if(NAMES.contains(event)&&periodicActive(actor,event))fire(event,actor,null,actor.position(),null);
    }
    /** Shared by timer dispatch and incoming-effect interception; conditions never drift. */
    public static boolean periodicActive(LivingEntity actor,String event){
        var level=actor.level();return switch(event){
            case "tick","tick_inventory","tick_held","tick_equipped"->true;
            case "tick_day"->level.isBrightOutside();case "tick_night"->level.isDarkOutside();
            case "tick_rain"->level.isRainingAt(actor.blockPosition());case "tick_thunder"->level.isThundering();case "tick_clear"->!level.isRaining();
            case "tick_overworld"->level.dimension()==Level.OVERWORLD;case "tick_nether"->level.dimension()==Level.NETHER;case "tick_end"->level.dimension()==Level.END;
            case "tick_water"->actor.isInWater();case "tick_underwater"->actor.isUnderWater();case "tick_lava"->actor.isInLava();case "tick_fire"->actor.isOnFire();
            case "tick_ground"->actor.onGround();case "tick_airborne"->!actor.onGround();case "tick_sprinting"->actor.isSprinting();case "tick_sneaking"->actor.isShiftKeyDown();
            case "tick_swimming"->actor.isSwimming();case "tick_elytra"->actor.isFallFlying();case "tick_riptide"->actor.isAutoSpinAttack();case "tick_mounted"->actor.isPassenger();
            case "tick_sleeping"->actor.isSleeping();case "tick_climbing"->actor.onClimbable();case "tick_powder_snow"->actor.isInPowderSnow;
            case "tick_full_health"->actor.getHealth()>=actor.getMaxHealth();case "tick_low_health"->actor.getHealth()<=actor.getMaxHealth()*.25F;
            case "tick_moving"->actor.getDeltaMovement().horizontalDistanceSqr()>.0025;case "tick_still"->actor.getDeltaMovement().horizontalDistanceSqr()<=.0025;
            case "tick_full_hunger"->actor instanceof Player p&&p.getFoodData().getFoodLevel()==20;case "tick_low_hunger"->actor instanceof Player p&&p.getFoodData().getFoodLevel()<=6;
            default->false;
        };
    }
    public static int state(LivingEntity a) {
        boolean[] flags = {a.isSprinting(), a.isShiftKeyDown(), a.isSwimming(), a.isFallFlying(), a.isAutoSpinAttack(), a.isPassenger(), a.isUnderWater(), a.isOnFire(), a.isSleeping(), a.onClimbable()};
        int bits = 0; for (int i = 0; i < flags.length; i++) if (flags[i]) bits |= 1 << i; return bits;
    }
    public static void transitions(LivingEntity a, int old, int now) {
        String[] names = {"sprint", "sneak", "swim", "elytra", "riptide", "mount", "submerged", "burning", "sleep", "climb"};
        for (int i = 0; i < names.length; i++) if (((old ^ now) & (1 << i)) != 0) fire(names[i] + ((now & (1 << i)) != 0 ? "_start" : "_stop"), a, a.getVehicle(), a.position(), null);
    }
}
