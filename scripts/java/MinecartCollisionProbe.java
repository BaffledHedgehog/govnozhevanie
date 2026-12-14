package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.entity.vehicle.minecart.NewMinecartBehavior;
import net.minecraft.world.entity.vehicle.minecart.OldMinecartBehavior;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Console-only artificial fixture validating native minecart contact damage. */
public final class MinecartCollisionProbe implements ModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<Entity> fixtures = new ArrayList<>();
    private final java.util.Map<BlockPos,net.minecraft.world.level.block.state.BlockState> originalBlocks = new java.util.LinkedHashMap<>();
    private MinecraftServer server;
    private ServerLevel level;
    private ServerPlayer rider;
    private boolean forcedBefore, forced, finished, prepared;
    private int ticks;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            level = s.overworld();
            ServerTickEvents.END_SERVER_TICK.register(ticking -> {
                if (finished || ticking != server || ++ticks < 80) return;
                try {
                    if (!prepared) {
                        BlockPos spawn = level.getRespawnData().pos();
                        int cx=spawn.getX()>>4, cz=spawn.getZ()>>4;
                        long packed=net.minecraft.world.level.ChunkPos.pack(cx,cz);
                        forcedBefore=level.getForceLoadedChunks().contains(packed);
                        if(!forcedBefore)forced=level.setChunkForced(cx,cz,true);
                        level.getChunk(cx,cz);prepared=true;return;
                    }
                    if (!level.isPositionEntityTicking(level.getRespawnData().pos())) {
                        if(ticks>240)throw new AssertionError("fixture chunk never became entity ticking");
                        return;
                    }
                    run(); finish(null);
                }
                catch (Throwable failure) { failure.printStackTrace(); finish(failure.toString()); }
            });
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (!finished) finish("server stopped early"); });
    }

    private void run() {
        checkMath();
        BlockPos spawn = level.getLevelData().getRespawnData().pos();

        var profile = new GameProfile(UUID.randomUUID(), "GV2MinecartProbe");
        ProbeActors.create(level, profile); // Initialize Ledger's identity for the native player.
        rider = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
        rider.connection = new net.fabricmc.fabric.impl.event.interaction.FakePlayerPacketListener(rider);
        rider.initInventoryMenu();
        rider.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        rider.updateOptions(new ClientInformation("en_us", 2, net.minecraft.world.entity.player.ChatVisiblity.FULL,
                true, 0, net.minecraft.world.entity.HumanoidArm.RIGHT, false, true,
                net.minecraft.server.level.ParticleStatus.ALL));
        rider.setNoGravity(true);
        rider.getAbilities().invulnerable = true;
        rider.setPos(spawn.getX() + .5, spawn.getY() + 2, spawn.getZ() + .5);
        level.addNewPlayer(rider);

        AbstractMinecart cart = cart(spawn, 0.0);
        checkNativeDamage(cart, spawn, .499999, 0.0F);
        checkNativeDamage(cart, spawn, .5, 1.0F);
        checkNativeDamage(cart, spawn, .75, 2.25F);
        checkNativeDamage(cart, spawn, 1.0, 4.0F);
        checkNativeDamage(cart, spawn, 1.5, 9.0F);
        checkNativeDamage(cart, spawn, 2.0, 16.0F);
        checks.add("native_behavior_quadratic_damage_half_block_threshold=true");
        checkManualFastMount(cart, spawn);
        checkPassengerImmunityAndBehaviorPaths(cart, spawn);
        checkOccupiedNativeContact(cart, spawn);
        checkChickenContact(cart);
        checkTrainMomentum(spawn.east(8));
        checkNativeMove(spawn.east(8));
        checkSolidWall(spawn.east(8));

        checkArmor(cart, spawn);
        checkNativeKnockback(cart, spawn);
        checkRiderDeathAttribution(cart, spawn);
        checkNonLivingAndArmorStand(cart, spawn);
    }

    private void checkMath() {
        require(MinecartCollision.damage(.499999) == 0.0F, "below-threshold math");
        require(MinecartCollision.damage(.5) == 1.0F && MinecartCollision.damage(.75) == 2.25F
                && MinecartCollision.damage(1.0) == 4.0F && MinecartCollision.damage(1.5) == 9.0F
                && MinecartCollision.damage(2.0) == 16.0F, "quadratic damage boundaries");
        require(MinecartCollision.damage(Double.NaN) == 0.0F
                && MinecartCollision.damage(Double.POSITIVE_INFINITY) == 0.0F, "non-finite velocity math");
        Vec3 impulse = MinecartCollision.knockback(new Vec3(2, 0, 0));
        require(close(impulse.length(), 2.0) && close(Math.toDegrees(Math.atan2(impulse.y,
                impulse.horizontalDistance())), 30.0) && impulse.x > 0 && close(impulse.z, 0),
                "knockback norm, heading, or 30-degree rise");
        Vec3 reversed = MinecartCollision.knockback(new Vec3(-2, 0, 0));
        require(reversed.x < 0 && close(reversed.length(), 2.0), "negative heading");
        checks.add("bounded_math_thresholds_sign_finite=true");
    }

    private void checkNativeDamage(AbstractMinecart cart, BlockPos anchor, double speed, float expected) {
        LivingEntity victim = zombie(anchor, 20.0F);
        victim.setPos(cart.getX() + .3, cart.getY(), cart.getZ());
        cart.setDeltaMovement(speed, 0, 0);
        float before = victim.getHealth();
        cart.getBehavior().pushAndPickupEntities();
        float lost = before - victim.getHealth();
        require(close(lost, expected), "native push speed=" + speed + " expected damage=" + expected + " got=" + lost);
        require(expected > 0.0F ? victim.getVehicle() != cart : victim.getVehicle() == cart,
                "native pickup was not canceled only for fast impact");
        victim.stopRiding();
        victim.discard();
    }

    private void checkManualFastMount(AbstractMinecart cart, BlockPos anchor) {
        AbstractMinecart separateCart = cart(anchor, 2.0);
        LivingEntity boarder = zombie(anchor, 20.0F);
        boarder.setPos(separateCart.getX(), separateCart.getY(), separateCart.getZ());
        require(boarder.startRiding(separateCart), "manual mount fixture failed");
        require(close(boarder.getHealth(), 20.0F), "manual high-speed boarding incorrectly caused collision damage");
        checks.add("manual_fast_mount_not_damaged=true");
        boarder.discard(); separateCart.discard(); fixtures.remove(separateCart);
    }

    private void checkPassengerImmunityAndBehaviorPaths(AbstractMinecart cart, BlockPos anchor) {
        Vec3 fastVelocity = new Vec3(2.0, 0.0, 0.0);
        cart.setDeltaMovement(Vec3.ZERO);
        rider.getAbilities().invulnerable = false;
        rider.setHealth(20.0F);
        require(rider.startRiding(cart), "fixture player could not mount for passenger immunity");
        cart.setDeltaMovement(fastVelocity);
        cart.push(rider);
        rider.push(cart);
        require(close(rider.getHealth(), 20.0F) && rider.getLastDamageSource() == null,
                "fast cart push paths do not damage their own player passenger");
        require(cart.getDeltaMovement().equals(fastVelocity), "player passenger contacts preserve cart velocity");
        rider.stopRiding();
        rider.getAbilities().invulnerable = true;

        cart.setDeltaMovement(Vec3.ZERO);
        LivingEntity mobPassenger = zombie(anchor, 20.0F);
        mobPassenger.setPos(cart.getX(), cart.getY(), cart.getZ());
        require(mobPassenger.startRiding(cart), "fixture mob could not mount for passenger immunity");
        cart.setDeltaMovement(fastVelocity);
        cart.push(mobPassenger);
        mobPassenger.push(cart);
        require(close(mobPassenger.getHealth(), 20.0F) && mobPassenger.getLastDamageSource() == null,
                "fast cart push paths do not damage their own mob passenger");
        require(cart.getDeltaMovement().equals(fastVelocity), "mob passenger contacts preserve cart velocity");
        mobPassenger.stopRiding();
        mobPassenger.discard();

        LivingEntity fromCartPush = zombie(anchor, 20.0F);
        fromCartPush.setPos(cart.getX() + .3, cart.getY(), cart.getZ());
        cart.setDeltaMovement(fastVelocity);
        cart.push(fromCartPush);
        require(close(20.0F - fromCartPush.getHealth(), 16.0F)
                        && cart.getDeltaMovement().equals(fastVelocity),
                "external target is damaged and cart velocity survives AbstractMinecart.push");
        fromCartPush.discard();

        LivingEntity fromEntityPush = zombie(anchor, 20.0F);
        fromEntityPush.setPos(cart.getX() + .3, cart.getY(), cart.getZ());
        cart.setDeltaMovement(fastVelocity);
        fromEntityPush.push(cart);
        require(close(20.0F - fromEntityPush.getHealth(), 16.0F)
                        && cart.getDeltaMovement().equals(fastVelocity),
                "external target is damaged and cart velocity survives entity-side push");
        fromEntityPush.discard();

        for (boolean oldBehavior : new boolean[]{true, false}) {
            LivingEntity target = zombie(anchor, 20.0F);
            target.setPos(cart.getX() + .3, cart.getY(), cart.getZ());
            cart.setDeltaMovement(fastVelocity);
            boolean result = oldBehavior
                    ? new OldMinecartBehavior(cart).pushAndPickupEntities()
                    : new NewMinecartBehavior(cart).pushAndPickupEntities();
            require(close(20.0F - target.getHealth(), 16.0F) && target.getVehicle() != cart
                            && cart.getDeltaMovement().equals(fastVelocity),
                    (oldBehavior ? "old" : "new") + " native auto-pickup damages external target and preserves cart velocity");
            target.discard();
        }
        checks.add("own_player_and_mob_passengers_immune_both_push_paths=true");
        checks.add("both_native_behaviors_damage_external_targets_without_cart_slowdown=true");
    }

    private void checkArmor(AbstractMinecart cart, BlockPos anchor) {
        LivingEntity armored = zombie(anchor, 20.0F);
        armored.setPos(cart.getX() + 4, cart.getY(), cart.getZ());
        armored.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        armored.tick(); // Apply native equipment attribute changes before measuring damage.
        armored.setPos(cart.getX() + .3, cart.getY(), cart.getZ());
        cart.setDeltaMovement(2.0, 0, 0);
        float before = armored.getHealth();
        cart.push(armored);
        float loss = before - armored.getHealth();
        require(loss > 0 && loss < 16.0F, "native damage ignored armor: " + loss);
        checks.add("armor_reduces_native_impact_damage=true");
        armored.discard();
    }

    private void checkOccupiedNativeContact(AbstractMinecart cart, BlockPos anchor) {
        require(rider.startRiding(cart, true, false), "rider mounts contact fixture");
        for (boolean oldBehavior : new boolean[]{true, false}) {
            LivingEntity target = zombie(anchor, 20.0F);
            target.setPos(cart.getX() + .3, cart.getY(), cart.getZ());
            cart.horizontalCollision = false; cart.verticalCollision = false;
            cart.setDeltaMovement(2, 0, 0);
            if (oldBehavior) new OldMinecartBehavior(cart).pushAndPickupEntities();
            else new NewMinecartBehavior(cart).pushAndPickupEntities();
            require(close(20-target.getHealth(),16), (oldBehavior?"old":"new")
                    + " occupied cart hits a mob without a hard-collision flag; damage="+(20-target.getHealth()));
            require(cart.getDeltaMovement().equals(new Vec3(2,0,0)), "occupied impact preserves cart momentum");
            require(close(rider.getHealth(),20), "occupied native contact never damages rider");
            target.discard();
        }
        rider.stopRiding();
        checks.add("occupied_cart_hits_mobs_without_hard_collision_both_behaviors=true");
    }

    private void checkChickenContact(AbstractMinecart cart) {
        require(rider.startRiding(cart, true, false), "rider mounts chicken fixture");
        for (boolean oldBehavior : new boolean[]{true, false}) {
            var chicken = EntityTypes.CHICKEN.create(level, EntitySpawnReason.COMMAND);
            require(chicken != null, "chicken fixture available");
            chicken.setNoAi(true);
            chicken.setPos(cart.getX()+.3,cart.getY(),cart.getZ());
            level.addFreshEntity(chicken); fixtures.add(chicken);
            cart.horizontalCollision=false;cart.verticalCollision=false;
            cart.setDeltaMovement(1,0,0);
            if(oldBehavior)new OldMinecartBehavior(cart).pushAndPickupEntities();
            else new NewMinecartBehavior(cart).pushAndPickupEntities();
            require(chicken.isDeadOrDying(), "occupied cart kills chicken with native impact");
            require(close(cart.getDeltaMovement().x,1), "chicken cannot stop occupied cart");
            chicken.discard();
        }
        rider.stopRiding();
        var storage=EntityTypes.CHEST_MINECART.create(level,EntitySpawnReason.COMMAND);
        require(storage!=null,"storage cart fixture available");
        storage.setPos(cart.getX()+6,cart.getY(),cart.getZ());level.addFreshEntity(storage);fixtures.add(storage);
        var victim=EntityTypes.CHICKEN.create(level,EntitySpawnReason.COMMAND);
        require(victim!=null,"storage victim available");victim.setNoAi(true);
        victim.setPos(storage.getX()+.3,storage.getY(),storage.getZ());level.addFreshEntity(victim);fixtures.add(victim);
        storage.setDeltaMovement(1,0,0);new NewMinecartBehavior(storage).pushAndPickupEntities();
        require(victim.isDeadOrDying() && close(storage.getDeltaMovement().x,1),"storage cart hits mob without slowdown");
        victim.discard();storage.discard();
        checks.add("occupied_cart_kills_chicken_without_slowdown_both_behaviors=true");
    }

    private void checkTrainMomentum(BlockPos anchor) {
        for(double direction : new double[]{1,-1}) {
            for(double frontSpeed : new double[]{0,.5,3}) {
                var rear=cart(anchor,0); var front=cart(anchor,0);
                front.setPos(rear.getX()+direction*.9,rear.getY(),rear.getZ());
                rear.setDeltaMovement(2*direction,0,0);
                front.setDeltaMovement(frontSpeed*direction,0,0);
                rear.push(front);
                require(close(rear.getDeltaMovement().x,2*direction), "rear retains train momentum");
                require(close(front.getDeltaMovement().x,Math.max(2,frontSpeed)*direction),
                        "front receives full impulse without slowing an already faster cart");
                rear.discard();front.discard();
            }
            // Native collision may dispatch on the front cart instead.
            var rear=cart(anchor,0);var front=cart(anchor,0);
            front.setPos(rear.getX()+direction*.9,rear.getY(),rear.getZ());
            rear.setDeltaMovement(2*direction,0,0);front.setDeltaMovement(Vec3.ZERO);
            front.push(rear);
            require(close(rear.getDeltaMovement().x,2*direction)
                    && close(front.getDeltaMovement().x,2*direction), "reverse dispatcher transfers impulse");
            rear.discard();front.discard();
        }
        // Head-on collisions retain the vanilla collision response.
        var a=cart(anchor,0);var b=cart(anchor,0);
        b.setPos(a.getX()+.9,a.getY(),a.getZ());
        a.setDeltaMovement(2,0,0);b.setDeltaMovement(-2,0,0);
        a.push(b);
        require(a.getDeltaMovement().x<2 && b.getDeltaMovement().x>-2, "head-on remains a collision");
        a.discard();b.discard();
        checks.add("train_impulse_stationary_slow_fast_front_both_headings_and_dispatchers=true");
    }

    private void checkNativeMove(BlockPos anchor) {
        var rear=cart(anchor,0); var front=cart(anchor,0);
        ((dev.govnoshevanie2.probe.mixin.MinecartProbeAccess)rear).gv2$behavior(new NewMinecartBehavior(rear));
        front.setPos(rear.getX()+1.3,rear.getY(),rear.getZ());
        require(rider.startRiding(rear,true,false), "rider mounts movement fixture");
        rear.setDeltaMovement(2,0,0);front.setDeltaMovement(Vec3.ZERO);
        rear.move(net.minecraft.world.entity.MoverType.SELF,new Vec3(2,0,0));
        require(close(rear.getDeltaMovement().x,2) && close(front.getDeltaMovement().x,2),
                "native movement clipping retains incoming momentum and pushes front: rear="
                +rear.getDeltaMovement()+" front="+front.getDeltaMovement());
        rider.stopRiding();rear.discard();front.discard();
        checks.add("native_move_preserves_preclipping_train_impulse=true");
    }

    private void checkSolidWall(BlockPos anchor) {
        var cart=cart(anchor,0);
        ((dev.govnoshevanie2.probe.mixin.MinecartProbeAccess)cart).gv2$behavior(new NewMinecartBehavior(cart));
        BlockPos wall=cart.blockPosition().east(2);
        originalBlocks.putIfAbsent(wall,level.getBlockState(wall));
        originalBlocks.putIfAbsent(wall.above(),level.getBlockState(wall.above()));
        level.setBlock(wall,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
        level.setBlock(wall.above(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
        var mob=zombie(anchor,20);
        mob.setPos(wall.getX()+.35,cart.getY(),cart.getZ());
        cart.setDeltaMovement(3,0,0);
        cart.move(net.minecraft.world.entity.MoverType.SELF,new Vec3(3,0,0));
        require(cart.getBoundingBox().maxX<=wall.getX()+1e-5, "solid wall still clips native cart movement");
        require(close(cart.getDeltaMovement().x,0), "nearby mob cannot restore velocity clipped by wall");
        cart.discard();mob.discard();
        checks.add("solid_blocks_clip_velocity_even_with_nearby_mob=true");
    }

    private void checkNativeKnockback(AbstractMinecart cart, BlockPos anchor) {
        LivingEntity baseline = zombie(anchor, 20.0F);
        baseline.setPos(cart.getX() + .3, cart.getY(), cart.getZ());
        cart.setDeltaMovement(.5, 0, 0);
        cart.push(baseline);
        LivingEntity impacted = zombie(anchor, 20.0F);
        impacted.setPos(cart.getX() + .3, cart.getY(), cart.getZ());
        cart.setDeltaMovement(2.0, 0, 0);
        cart.push(impacted);
        Vec3 impulse = impacted.getDeltaMovement();
        require(close(impulse.length(), 2.0) && impulse.x > 0 && close(impulse.z, 0)
                        && close(Math.toDegrees(Math.atan2(impulse.y, impulse.horizontalDistance())), 30.0),
                "native impact impulse does not have speed norm and 30-degree heading: " + impulse);
        checks.add("native_knockback_norm_and_angle=true");
        baseline.discard(); impacted.discard();
    }

    private void checkRiderDeathAttribution(AbstractMinecart cart, BlockPos anchor) {
        LivingEntity victim = zombie(anchor, .5F);
        victim.setPos(cart.getX() + .3, cart.getY(), cart.getZ());
        cart.setDeltaMovement(1.0, 0, 0);
        require(rider.startRiding(cart, true, false), "fixture rider could not board before attributed contact");
        cart.push(victim);
        require(victim.isDeadOrDying(), "impact did not kill low-health fixture");
        var source = victim.getLastDamageSource();
        require(source != null && source.getEntity() == rider && source.getDirectEntity() == cart,
                "damage source did not credit minecart rider");
        require(source.getLocalizedDeathMessage(victim).getContents() instanceof TranslatableContents text
                        && text.getKey().equals("death.attack.minecart_collision.player"),
                "rider death translation key missing");
        checks.add("rider_credit_and_death_translation=true");
        victim.discard();
    }

    private void checkNonLivingAndArmorStand(AbstractMinecart cart, BlockPos anchor) {
        ItemEntity item = new ItemEntity(level, cart.getX() + .3, cart.getY(), cart.getZ(), new ItemStack(Items.STICK));
        fixtures.add(item); level.addFreshEntity(item);
        cart.setDeltaMovement(2.0, 0, 0);
        cart.push(item);
        require(item.isAlive(), "minecart collision removed an item entity");

        ArmorStand stand = EntityTypes.ARMOR_STAND.create(level, EntitySpawnReason.COMMAND);
        require(stand != null, "armor stand fixture unavailable");
        stand.setPos(cart.getX() + .3, cart.getY(), cart.getZ());
        level.addFreshEntity(stand); fixtures.add(stand);
        cart.push(stand);
        require(!MinecartCollision.validTarget(cart, stand), "armor stand classified as valid combat target");
        require(stand.getLastDamageSource() == null, "minecart collision damaged armor stand");
        checks.add("nonliving_and_armorstand_immune=true");
    }

    private AbstractMinecart cart(BlockPos anchor, double speed) {
        AbstractMinecart value = EntityTypes.MINECART.create(level, EntitySpawnReason.COMMAND);
        require(value != null, "minecart fixture unavailable");
        value.setPos(anchor.getX() + 4.5, anchor.getY() + 2, anchor.getZ() + .5);
        value.setDeltaMovement(speed, 0, 0);
        require(level.addFreshEntity(value), "minecart fixture did not join level");
        fixtures.add(value);
        return value;
    }

    private LivingEntity zombie(BlockPos anchor, float health) {
        LivingEntity value = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        require(value != null, "zombie fixture unavailable");
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        value.saveWithoutId(output);
        CompoundTag saved = output.buildResult();
        CompoundTag attachments = saved.getCompoundOrEmpty(AttachmentTarget.NBT_ATTACHMENT_KEY);
        attachments.putBoolean("govnoshevanie2:phaseleon_zombie", false);
        saved.put(AttachmentTarget.NBT_ATTACHMENT_KEY, attachments);
        value.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
        ((net.minecraft.world.entity.Mob) value).setNoAi(true);
        value.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(0);
        value.setPos(anchor.getX() + 4.5, anchor.getY() + 2, anchor.getZ() + .5);
        value.setHealth(health);
        require(level.addFreshEntity(value), "zombie fixture did not join level");
        require(!PhaseleonZombie.isPhase(value), "deterministic vanilla zombie fixture did not roll Phaseleon");
        fixtures.add(value);
        return value;
    }

    private static boolean close(double actual, double expected) { return Math.abs(actual - expected) < 1.0E-4; }
    private static void require(boolean valid, String message) { if (!valid) throw new AssertionError(message); }

    private void finish(String failure) {
        if (finished) return;
        finished = true;
        try {
            for (var entry : originalBlocks.entrySet()) level.setBlock(entry.getKey(),entry.getValue(),3);
            originalBlocks.clear();
            for (Entity entity : fixtures) if (entity != null && !entity.isRemoved()) entity.discard();
            if (rider != null) level.removePlayerImmediately(rider, Entity.RemovalReason.DISCARDED);
            int cx = level.getLevelData().getRespawnData().pos().getX() >> 4;
            int cz = level.getLevelData().getRespawnData().pos().getZ() >> 4;
            if (forced && !forcedBefore) level.setChunkForced(cx, cz, false);
        } catch (Throwable cleanup) { if (failure == null) failure = "cleanup: " + cleanup; }
        String result = "{\"status\":\"" + (failure == null ? "PASS" : "FAIL") + "\",\"checks\":[\""
                + String.join("\",\"", checks) + "\"]" + (failure == null ? "" : ",\"error\":\""
                + failure.replace('\\', '/').replace('"', '\'').replace('\n', ' ') + "\"") + "}";
        System.out.println("GV2_MINECART_COLLISION_" + (failure == null ? "PASS " : "FAIL ") + result);
        try {
            var report = System.getProperty("gv2.edgeReport");
            Files.writeString(report == null ? Path.of(System.getProperty("gv2.beamWork"), "minecart-collision.json") : Path.of(report),
                    result, StandardCharsets.UTF_8);
        } catch (Exception outputFailure) { outputFailure.printStackTrace(); }
    }
}
