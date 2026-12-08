package dev.govnoshevanie2;

import eu.pb4.polymer.core.api.entity.PolymerEntity;
import eu.pb4.polymer.core.api.entity.PolymerEntityUtils;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import com.mojang.datafixers.util.Pair;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/** Persistent crimson skeleton variant with server-owned danmaku and client equipment cosmetics. */
public final class CrimsonWitherSkeleton {
    private static final MobVariant VARIANT = new MobVariant("crimson_wither_skeleton", "crimson_health_initialized", EntityTypes.WITHER_SKELETON);
    private static final net.minecraft.resources.Identifier SPEED = Govnoshevanie2.id("crimson_speed");
    private static final IdentityHashMap<ServerLevel, IdentityHashMap<WitherSkeleton, State>> ACTIVE = new IdentityHashMap<>();
    public static final ResourceKey<LootTable> LOOT = ResourceKey.create(Registries.LOOT_TABLE,
            Govnoshevanie2.id("entities/crimson_wither_skeleton"));
    private CrimsonWitherSkeleton() {}
    public static boolean isCrimson(Entity entity) { return VARIANT.matches(entity); }
    public static void prepareSummon(CompoundTag data) { VARIANT.prepareSummon(data); }

    public static void prepareTracking(Entity entity) {
        if (!(entity instanceof WitherSkeleton skeleton) || !VARIANT.select(skeleton)) return;
        VARIANT.health(skeleton, 60);
        var speed = skeleton.getAttribute(Attributes.MOVEMENT_SPEED);
        if(!speed.hasModifier(SPEED))speed.addPermanentModifier(new AttributeModifier(SPEED,-.3,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        skeleton.getAttribute(Attributes.ARMOR).setBaseValue(20);
        var oldHead = skeleton.getItemBySlot(EquipmentSlot.HEAD);
        if (isCrimsonHeadCosmetic(oldHead)) {
            skeleton.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
            skeleton.setDropChance(EquipmentSlot.HEAD, .085f);
        }
        var oldChest = skeleton.getItemBySlot(EquipmentSlot.CHEST);
        if (isCrimsonChestCosmetic(oldChest)) {
            skeleton.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            skeleton.setDropChance(EquipmentSlot.CHEST, .085f);
        }
        if(!skeleton.getMainHandItem().is(Items.NETHERITE_SWORD))
            skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
        if (!(PolymerEntity.get(skeleton) instanceof CrimsonPresentation))
            PolymerEntityUtils.setPolymerEntity(skeleton, new CrimsonPresentation(skeleton));
        var states = ACTIVE.computeIfAbsent((ServerLevel) skeleton.level(), ignored -> new IdentityHashMap<>());
        var previous = states.put(skeleton, new State(skeleton));
        if (previous != null) previous.close();
    }

    public static void initialize() {
        PolymerEntityUtils.registerPolymerEntityConstructor(EntityTypes.WITHER_SKELETON,
                skeleton -> isCrimson(skeleton) ? new CrimsonPresentation(skeleton) : null);
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) -> canDamage(source.getEntity(), victim));
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            var states = ACTIVE.get(level);
            if (states == null) return;
            var iterator = states.entrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                if (entry.getKey().isRemoved() || !entry.getKey().isAlive()) { entry.getValue().close(); iterator.remove(); }
                else entry.getValue().tick();
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            var states = ACTIVE.get(level);
            if (states != null && entity instanceof WitherSkeleton skeleton) {
                var state = states.remove(skeleton);
                if (state != null) state.close();
            }
        });
        ServerLevelEvents.UNLOAD.register((server, level) -> {
            var states = ACTIVE.remove(level);
            if (states != null) states.values().forEach(State::close);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ACTIVE.clear());
    }

    private static boolean isCrimsonHeadCosmetic(ItemStack stack) {
        return stack.is(Items.STICK)
                && Govnoshevanie2.id("crimson_skeleton_head").equals(stack.get(DataComponents.ITEM_MODEL));
    }

    private static boolean isCrimsonChestCosmetic(ItemStack stack) {
        var equippable = stack.get(DataComponents.EQUIPPABLE);
        var asset = ResourceKey.create(EquipmentAssets.ROOT_ID, Govnoshevanie2.id("crimson_wither_skeleton"));
        return stack.is(Items.STICK) && equippable != null && equippable.assetId().filter(asset::equals).isPresent();
    }

    private static final class CrimsonPresentation implements PolymerEntity {
        private final WitherSkeleton skeleton;
        private CrimsonPresentation(WitherSkeleton skeleton) { this.skeleton = skeleton; }

        @Override public net.minecraft.world.entity.EntityType<?> getPolymerEntityType(PacketContext context) {
            return EntityTypes.WITHER_SKELETON;
        }

        @Override public List<Pair<EquipmentSlot, ItemStack>> getPolymerVisibleEquipment(
                List<Pair<EquipmentSlot, ItemStack>> items,
                net.minecraft.server.level.ServerPlayer viewer) {
            var result = new ArrayList<>(items);
            boolean hasHead = false, hasChest = false;
            for (int i = 0; i < result.size(); i++) {
                var pair = result.get(i);
                if (pair.getFirst() == EquipmentSlot.HEAD) {
                    hasHead = true;
                    if (pair.getSecond().isEmpty()) result.set(i, Pair.of(EquipmentSlot.HEAD, crimsonHead()));
                    else result.set(i, Pair.of(EquipmentSlot.HEAD, crimsonHelmet(pair.getSecond())));
                } else if (pair.getFirst() == EquipmentSlot.CHEST) {
                    hasChest = true;
                    if (pair.getSecond().isEmpty()) result.set(i, Pair.of(EquipmentSlot.CHEST, crimsonChest()));
                    else result.set(i, Pair.of(EquipmentSlot.CHEST, crimsonBodyArmor(pair.getSecond())));
                } else if ((pair.getFirst() == EquipmentSlot.LEGS || pair.getFirst() == EquipmentSlot.FEET)
                        && !pair.getSecond().isEmpty()) {
                    result.set(i, Pair.of(pair.getFirst(), crimsonBodyArmor(pair.getSecond())));
                }
            }
            // Equipment packets can contain only the changed hand. Never overwrite actual
            // armor in omitted slots while supplying otherwise absent cosmetic layers.
            if (!hasHead && skeleton.getItemBySlot(EquipmentSlot.HEAD).isEmpty())
                result.add(Pair.of(EquipmentSlot.HEAD, crimsonHead()));
            if (!hasChest && skeleton.getItemBySlot(EquipmentSlot.CHEST).isEmpty())
                result.add(Pair.of(EquipmentSlot.CHEST, crimsonChest()));
            return result;
        }

        private static ItemStack crimsonHelmet(ItemStack original) {
            var equippable = original.get(DataComponents.EQUIPPABLE);
            String material = crimsonArmorMaterial(equippable);
            if (material == null) {
                ItemStack visible = original.copy();
                visible.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("crimson_skeleton_head"));
                return visible;
            }
            ItemStack visible = original.copy();
            visible.remove(DataComponents.EQUIPPABLE);
            visible.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("crimson_" + material + "_helmet"));
            return visible;
        }

        private static ItemStack crimsonBodyArmor(ItemStack original) {
            var equippable = original.get(DataComponents.EQUIPPABLE);
            String material = crimsonArmorMaterial(equippable);
            if (material == null) return original;
            var asset = ResourceKey.create(EquipmentAssets.ROOT_ID, Govnoshevanie2.id("crimson_" + material));
            ItemStack visible = original.copy();
            visible.set(DataComponents.EQUIPPABLE, new Equippable(equippable.slot(), equippable.equipSound(),
                    java.util.Optional.of(asset), equippable.cameraOverlay(), equippable.allowedEntities(),
                    equippable.dispensable(), equippable.swappable(), equippable.damageOnHurt(),
                    equippable.equipOnInteract(), equippable.canBeSheared(), equippable.shearingSound()));
            return visible;
        }

        private static String crimsonArmorMaterial(Equippable equippable) {
            if (equippable == null || equippable.assetId().isEmpty()) return null;
            var id = equippable.assetId().orElseThrow().identifier();
            if ("minecraft".equals(id.getNamespace())) return switch (id.getPath()) {
                case "gold" -> "golden";
                case "leather", "chainmail", "copper", "iron", "diamond", "netherite" -> id.getPath();
                default -> null;
            };
            if (Govnoshevanie2.ID.equals(id.getNamespace())) return switch (id.getPath()) {
                case "steel", "advanced", "dragon" -> id.getPath();
                default -> null;
            };
            return null;
        }

        private static ItemStack crimsonHead() {
            var item = new ItemStack(Items.STICK);
            item.set(DataComponents.ITEM_MODEL, Govnoshevanie2.id("crimson_skeleton_head"));
            return item;
        }

        private static ItemStack crimsonChest() {
            var item = new ItemStack(Items.STICK);
            item.set(DataComponents.EQUIPPABLE, Equippable.builder(EquipmentSlot.CHEST)
                    .setAsset(ResourceKey.create(EquipmentAssets.ROOT_ID, Govnoshevanie2.id("crimson_wither_skeleton")))
                    .setDamageOnHurt(false).build());
            return item;
        }
    }

    static boolean canDamage(Entity attacker, Entity victim) {
        return victim.getType() != EntityTypes.ZOMBIFIED_PIGLIN
                || !(attacker instanceof WitherSkeleton) || !isCrimson(attacker);
    }

    private static CrimsonPatterns.Point point(Entity entity) {
        return new CrimsonPatterns.Point(entity.getX(), entity.getZ());
    }

    static final class State implements AutoCloseable {
        final WitherSkeleton skeleton;
        final ArrayList<Sequence> sequences = new ArrayList<>(2);
        LivingEntity target;
        int activeTicks, nextPattern;
        private WorldEffect cast;
        private eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement castStar;
        private ItemStack[] castFrames;
        private int castPulse;
        State(WitherSkeleton skeleton) { this.skeleton = skeleton; }

        void tick() {
            if (WeakPoints.stunned(skeleton)) { close(); return; }
            var victim = MobVariant.attackTarget(skeleton);
            if (victim == null) { close(); return; }
            if (target != victim) { close(); target = victim; }
            if (activeTicks++ % 100 == 0) sequences.add(new Sequence(nextPattern++ % 7));
            for (int i = sequences.size() - 1; i >= 0; i--)
                if (sequences.get(i).tick(this)) sequences.remove(i);
            castTick();
        }

        void circle(CrimsonPatterns.Point at, double radius, double referenceY) {
            var center = AttackSurface.find((ServerLevel) skeleton.level(), new Vec3(at.x(), referenceY, at.z()));
            if (center != null) {
                WorldAttacks.add((ServerLevel) skeleton.level(), new CrimsonCircle(skeleton, center, radius));
                if(cast==null){
                    cast=new WorldEffect(skeleton);
                    castStar=cast.model("crimson_cast_star",new Vector3f(3,3,3));
                    castStar.setTranslation(new Vector3f(0,skeleton.getBbHeight()+.5f,0));
                    castStar.setDisplaySize(0,0);castStar.setInterpolationDuration(1);castStar.setTeleportDuration(1);
                    if(castFrames==null){
                        castFrames=new ItemStack[6];
                        for(int i=0;i<castFrames.length;i++){
                            var frame=castStar.getItem().copy();
                            int tint=0xFF00FE|((int)Math.round(i*255.0/5)<<8);
                            frame.set(DataComponents.CUSTOM_MODEL_DATA,new net.minecraft.world.item.component.CustomModelData(
                                    List.of(),List.of(),List.of(),List.of(tint)));
                            castFrames[i]=frame;
                        }
                    }
                }
                castPulse=5;
            }
        }

        void lines(List<CrimsonPatterns.Segment> segments, double referenceY) {
            if (!segments.isEmpty()) WorldAttacks.add((ServerLevel) skeleton.level(), new Decoration((ServerLevel) skeleton.level(), segments, referenceY));
        }

        private void castTick(){
            if(cast==null)return;
            castStar.setItem(castFrames[castPulse]);
            if(castPulse==0){cast.close();cast=null;castStar=null;return;}
            float t=activeTicks;
            castStar.setLeftRotation(new Quaternionf().rotationYXZ(t*.05f,.35f+(float)Math.sin(t*.02)*.15f,(float)Math.cos(t*.03)*.2f));
            castStar.setRightRotation(new Quaternionf().rotationY(t*.12f));
            castStar.startInterpolation();
            cast.tick(castPulse==5?0:activeTicks);
            castPulse--;
        }

        @Override public void close() {
            sequences.clear(); target = null; activeTicks = 0;
            if(cast!=null){cast.close();cast=null;castStar=null;}
        }
    }

    private static final class Sequence {
        final int pattern;
        int age, emitted;
        double angle;
        CrimsonPatterns.Point triangleCenter;
        List<CrimsonPatterns.Point> chain;
        List<CrimsonPatterns.Point> previousArc;
        double tentacleY;
        int tentacleCount;
        int nextTentacleEmission;
        Sequence(int pattern) { this.pattern = pattern; }
        boolean tick(State state) {
            var player = state.target;
            var owner = state.skeleton;
            var random = owner.getRandom();
            int interval = switch (pattern) { case 2, 6 -> 10; case 4 -> 4; case 5 -> 2; default -> 1; };
            if (age++ % interval != 0) return false;
            switch (pattern) {
                case 0 -> {
                    var center = point(player);
                    for (var offset : CrimsonPatterns.STAR) state.circle(center.add(offset), 2, player.getY());
                    WorldAttacks.add((ServerLevel) owner.level(), new Decoration((ServerLevel) owner.level(), player.position()));
                    return true;
                }
                case 1 -> {
                    if (chain == null) {
                        if (tentacleCount > 0 && (age - 1) % CrimsonPatterns.TENTACLE_LAUNCH_INTERVAL != 0) return false;
                        var start = point(owner).add(CrimsonPatterns.polar(random.nextDouble() * Math.PI * 2,
                                Math.sqrt(random.nextDouble()) * 7));
                        var target = point(player);
                        tentacleY = player.getY();
                        double dx=target.x()-start.x(),dz=target.z()-start.z(),distance=Math.hypot(dx,dz);
                        double fraction=.25+random.nextDouble()*.5;
                        double bend=(random.nextBoolean()?1:-1)*(.15+random.nextDouble()*.2)*Math.min(16,distance);
                        var middle=new CrimsonPatterns.Point(start.x()+dx*fraction-dz/Math.max(distance,1e-9)*bend,
                                start.z()+dz*fraction+dx/Math.max(distance,1e-9)*bend);
                        chain = CrimsonPatterns.tentacle(start, middle, target);
                        emitted = 0;
                        tentacleCount++;
                        nextTentacleEmission = age;
                    }
                    if (age < nextTentacleEmission) return false;
                    var at = chain.get(emitted++);
                    state.circle(at, 2, tentacleY);
                    if (emitted > 1) state.lines(List.of(new CrimsonPatterns.Segment(chain.get(emitted - 2), at)), tentacleY);
                    nextTentacleEmission += 2;
                    if (emitted == CrimsonPatterns.TENTACLE_CIRCLES) {
                        chain = null;
                        return tentacleCount == CrimsonPatterns.TENTACLE_COUNT;
                    }
                    return false;
                }
                case 2 -> {
                    var arc = CrimsonPatterns.arc(point(owner), point(player), CrimsonPatterns.ARC_OFFSETS[emitted]);
                    for (var at : arc)
                        state.circle(at, 2, player.getY());
                    state.lines(CrimsonPatterns.consecutive(arc), player.getY());
                    if (previousArc != null) state.lines(CrimsonPatterns.between(previousArc, arc), player.getY());
                    previousArc = arc;
                    return ++emitted == 8;
                }
                case 3 -> {
                    var center = point(owner);
                    state.circle(center, 6, owner.getY());
                    state.lines(CrimsonPatterns.pentagram(center, 6), owner.getY());
                    return true;
                }
                case 4 -> {
                    var velocity = player.getKnownMovement();
                    state.circle(point(player).add(new CrimsonPatterns.Point(velocity.x * CrimsonCircle.CHARGE_TICKS,
                            velocity.z * CrimsonCircle.CHARGE_TICKS)), 2, player.getY());
                    return ++emitted == 20;
                }
                case 5 -> {
                    if (emitted == 0) angle = random.nextDouble() * Math.PI * 2;
                    if (emitted % 3 == 0) triangleCenter = point(player);
                    int triangle = emitted / 3;
                    var vertices = CrimsonPatterns.triangle(triangleCenter, angle, triangle);
                    state.circle(vertices.get(emitted % 3), 2, player.getY());
                    if (emitted % 3 == 2) {
                        state.lines(CrimsonPatterns.complete(vertices), player.getY());
                    }
                    return ++emitted == 60;
                }
                default -> {
                    double x = Math.floor(player.getX()) + .5, z = Math.floor(player.getZ()) + .5;
                    var square = List.of(new CrimsonPatterns.Point(x - 1.5, z - 1.5), new CrimsonPatterns.Point(x + 1.5, z - 1.5),
                            new CrimsonPatterns.Point(x - 1.5, z + 1.5), new CrimsonPatterns.Point(x + 1.5, z + 1.5));
                    for (var at : square) state.circle(at, 2, player.getY());
                    state.lines(CrimsonPatterns.complete(square), player.getY());
                    return ++emitted == 8;
                }
            }
        }
    }

    private static final class Decoration implements WorldAttacks.Effect {
        final WorldEffect effect;
        int age;
        Decoration(ServerLevel level, Vec3 anchor) {
            var center = AttackSurface.find(level, anchor);
            if (center == null) center = anchor;
            effect = new WorldEffect(level, center);
            effect.model("crimson_ring", new Vector3f(20, 1, 20));
            for (int i = 0; i < 5; i++) {
                var from = CrimsonPatterns.STAR.get(i * 2);
                var to = CrimsonPatterns.STAR.get(((i + 2) % 5) * 2);
                var line = effect.model("crimson_line", new Vector3f((float) from.distance(to), 1, .04f));
                line.setTranslation(new Vector3f((float) (from.x() + to.x()) * .5f, 0, (float) (from.z() + to.z()) * .5f));
                line.setLeftRotation(new Quaternionf().rotationY((float) -Math.atan2(to.z() - from.z(), to.x() - from.x())));
            }
            effect.tick(0);
        }
        Decoration(ServerLevel level, List<CrimsonPatterns.Segment> segments, double referenceY) {
            double centerX = segments.stream().mapToDouble(s -> (s.from().x() + s.to().x()) * .5).average().orElse(0);
            double centerZ = segments.stream().mapToDouble(s -> (s.from().z() + s.to().z()) * .5).average().orElse(0);
            var center = AttackSurface.find(level, new Vec3(centerX, referenceY, centerZ));
            if (center == null) center = new Vec3(centerX, referenceY, centerZ);
            effect = new WorldEffect(level, center);
            for (var segment : segments) {
                double dx = segment.to().x() - segment.from().x(), dz = segment.to().z() - segment.from().z();
                float length = (float) Math.hypot(dx, dz);
                if (length < .001f) continue;
                var line = effect.model("crimson_line", new Vector3f(length, 1, .04f));
                line.setTranslation(new Vector3f((float) ((segment.from().x() + segment.to().x()) * .5 - center.x()),
                        0, (float) ((segment.from().z() + segment.to().z()) * .5 - center.z())));
                line.setLeftRotation(new Quaternionf().rotationY((float) -Math.atan2(dz, dx)));
            }
            effect.tick(0);
        }
        @Override public boolean tick() { effect.tick(++age); return age > CrimsonCircle.CHARGE_TICKS; }
        @Override public void close() { effect.close(); }
    }
}
