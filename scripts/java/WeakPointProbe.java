package dev.govnoshevanie2;

import com.google.gson.Gson;
import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.*;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.*;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import java.nio.file.*;
import java.util.*;

/** Native combat/enchantment regression plus a real-client mark and three-tick flash fixture. */
public final class WeakPointProbe implements ModInitializer {
    final List<String> checks = new ArrayList<>(); final List<Entity> spawned = new ArrayList<>();
    final Map<BlockPos,BlockState> saved = new LinkedHashMap<>(); final List<Long> forced = new ArrayList<>();
    ServerLevel world; ServerPlayer caster, victim, viewer; Zombie target, visual;
    int ticks, age, visualAge; boolean done, basicDone, visualDone; long expiry;
    final long started=System.currentTimeMillis();
    double beforeSpeed; Vec3 initial; final Path work = Path.of(System.getProperty("gv2.weakWork"));
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            world = server.overworld();
            for (int z=0;z<=1;z++) { long key = net.minecraft.world.level.ChunkPos.pack(0,z);
                if (!world.getForceLoadedChunks().contains(key)) { forced.add(key); world.setChunkForced(0,z,true); }
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || world == null || ++ticks < 60) return;
            try {
                if (!basicDone) { basic(); basicDone = true; Files.writeString(work.resolve("weak-native-ready"),"ready"); return; }
                caster.getCooldowns().tick(); victim.getCooldowns().tick(); age++;
                if (age == 10) {
                    require(WeakPoints.stunned(target) && WeakPoints.stunned(victim), "mob/player remain stunned for the first 40 ticks");
                    require(target.getY() < initial.y && target.position().subtract(initial).horizontalDistance() > .1,
                            "stunned mob retains gravity and external horizontal knockback");
                    require(target.getTarget() == null && !target.isNoAi(), "stun clears aggro without changing persistent NoAI");
                    target.setTarget(caster); require(target.getTarget() == null, "stunned mob cannot reacquire its target");
                }
                if (age == 41) {
                    require(!WeakPoints.stunned(target) && !WeakPoints.stunned(victim), "base stun expires after 40 actual world ticks");
                    require(target.getAttributeValue(Attributes.MOVEMENT_SPEED) == beforeSpeed
                            && victim.getAttributeValue(Attributes.MOVEMENT_SPEED) > 0, "stun restores native attributes");
                    require(!target.isNoAi(), "mob restores its original AI setting after stun");
                    target.setTarget(caster); require(target.getTarget() == caster, "mob targeting works after recovery");
                    target.setNoAi(true);
                }
                if (age == 85) require(!WeakPoints.stunned(visual), "Knockback II stun has expired after 80 ticks");
                if (!visualDone && viewer == null) {
                    viewer = server.getPlayerList().getPlayers().stream().filter(p -> p.getGameProfile().name().equals("GV2RenderTest")).findFirst().orElse(null);
                    var ready=work.resolve("weak-client-render-ready");
                    if(viewer!=null && (!Files.exists(ready) || Files.getLastModifiedTime(ready).toMillis()<started))viewer=null;
                    if (viewer != null) prepareVisual();
                } else if (!visualDone) tickVisual();
                if (world.getGameTime() >= expiry && !WeakPoints.bounds(target).isEmpty()) throw new AssertionError("minute-old marks remain");
                if (age == 1199) require(!WeakPoints.bounds(target).isEmpty(), "unused mark remains until the last tick of its minute");
                if (age > 1202 && visualDone) { require(WeakPoints.bounds(target).isEmpty(), "unused marks expire after one minute"); finish(""); }
                if (ticks > 2400) throw new AssertionError("weak point fixture timeout");
            } catch (Throwable failure) { failure.printStackTrace(); finish(failure.toString()); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> { if (!done && world != null) finish("stopped early"); });
    }
    Zombie zombie(double x, double y, double z) {
        var mob = EntityTypes.ZOMBIE.create(world, EntitySpawnReason.COMMAND); mob.setPos(x,y,z); mob.setPersistenceRequired();
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100); mob.getAttribute(Attributes.ARMOR).setBaseValue(0);
        mob.setHealth(100); mob.setNoAi(true);
        world.addFreshEntity(mob); spawned.add(mob); return mob;
    }
    void aim(ServerPlayer player, Vec3 point) {
        var d = point.subtract(player.getEyePosition());
        player.setYRot((float) Math.toDegrees(Math.atan2(-d.x,d.z)));
        player.setXRot((float) -Math.toDegrees(Math.atan2(d.y,Math.sqrt(d.x*d.x+d.z*d.z))));
    }
    void align(ServerPlayer player, Vec3 point) { player.setPos(point.x,point.y-player.getEyeHeight(),point.z-2); aim(player,point); }
    void basic() {
        for(var pos:BlockPos.betweenClosed(new BlockPos(4,247,4),new BlockPos(16,247,14))){var p=pos.immutable();saved.put(p,world.getBlockState(p));world.setBlock(p,Blocks.STONE.defaultBlockState(),3);}
        caster=ProbeActors.create(world,new GameProfile(UUID.randomUUID(),"GV2WeakCaster")); caster.initInventoryMenu();
        var victimProfile=new GameProfile(UUID.randomUUID(),"GV2WeakVictim");
        ProbeActors.create(world,victimProfile).discard();
        victim=new ServerPlayer(world.getServer(),world,victimProfile,ClientInformation.createDefault());
        new ProbePackets(victim); victim.initInventoryMenu();
        victim.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        victim.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        caster.setPos(8,250,8); victim.setPos(10,250,8); victim.setHealth(20);
        var base = new ItemStack(Content.GOODWILL_SCEPTER); caster.setItemInHand(InteractionHand.MAIN_HAND,base);
        require(base.getMaxDamage()==250,"scepter has 250 native durability");
        require(!WeakPoints.apply(caster,caster,base),"scepter never marks its own caster");
        target=zombie(8,250,12);
        beforeSpeed=target.getAttributeValue(Attributes.MOVEMENT_SPEED);
        require(WeakPoints.apply(caster,target,base) && WeakPoints.bounds(target).size()==1,"base cast creates one mark");
        AABB mark=WeakPoints.bounds(target).getFirst(), body=target.getBoundingBox();
        require(Math.abs(mark.getXsize()-.3)<1E-5 && body.contains(mark.getCenter()) && mark.minX>=body.minX && mark.maxY<=body.maxY,
                "zombie mark is half the shortest edge and lies inside the body");
        require(mark.minX==body.minX || mark.maxX==body.maxX || mark.minY==body.minY || mark.maxY==body.maxY || mark.minZ==body.minZ || mark.maxZ==body.maxZ,
                "mark touches an inner hitbox surface");
        require(!WeakPoints.apply(caster,target,base),"recasting does not stack marks on an already marked entity");
        require(WeakPoints.hit(target,BloodWandItem.damageSource(caster,base))==null,"blood-wand circles cannot activate marks despite projectile damage tags");
        require(WeakPoints.hit(target,world.damageSources().explosion(caster,caster))==null,"explosion damage cannot activate a mark");
        align(caster,mark.getCenter());
        target.setNoAi(false);
        float hp=target.getHealth();
        try(var ignored=WeakPoints.melee(caster,target)){ target.hurtServer(world,world.damageSources().playerAttack(caster),3); }
        require(Math.abs(hp-target.getHealth()-6)<.01,"native melee ray doubles raw damage");
        require(WeakPoints.bounds(target).isEmpty() && WeakPoints.stunned(target),"successful hit consumes its mark and stuns the mob");
        initial=target.position(); target.setDeltaMovement(.3,.1,0);
        require(WeakPoints.apply(caster,target,base),"consumed mark can immediately be applied again"); expiry=world.getGameTime()+1200;
        // Miss a marked player, then use an actual projectile trajectory to hit it.
        require(WeakPoints.apply(caster,victim,base),"other players can receive marks");
        var playerMark=WeakPoints.bounds(victim).getFirst();
        var arrow=new Arrow(world,caster,new ItemStack(Items.ARROW),null);
        arrow.setPos(playerMark.getCenter().add(2,0,-1)); arrow.setDeltaMovement(0,0,2);
        require(WeakPoints.hit(victim,world.damageSources().arrow(arrow,caster))==null,"projectile trajectory missing the cube does not activate it");
        arrow.setPos(playerMark.getCenter().add(0,0,-1));
        var explosion=world.damageSources().explosion(arrow,caster);
        require(WeakPoints.hit(victim,explosion)==null,"projectile-owned explosion is not a projectile hit");
        hp=victim.getHealth(); victim.hurtServer(world,world.damageSources().arrow(arrow,caster),2);
        require(Math.abs(hp-victim.getHealth()-4)<.01 && WeakPoints.bounds(victim).isEmpty(),"native arrow damage crossing the cube doubles and consumes it (damage="+(hp-victim.getHealth())+", marks="+WeakPoints.bounds(victim).size()+")");
        require(victim.getAttributeValue(Attributes.MOVEMENT_SPEED)==0 && victim.getAttributeValue(Attributes.ATTACK_DAMAGE)==0
                && victim.getAttributeValue(Attributes.JUMP_STRENGTH)==0 && victim.hasEffect(MobEffects.BLINDNESS),"player stun locks speed, attack and jump, and applies blindness");
        var physical = zombie(12,250,6); WeakPoints.apply(caster,physical,base);
        align(caster,WeakPoints.bounds(physical).getFirst().getCenter()); caster.setOnGround(true);caster.resetFallDistance();
        caster.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY); caster.attack(physical);
        require(WeakPoints.bounds(physical).isEmpty(),"native Player.attack enters the physical-melee context and consumes a hit mark");physical.discard();
        Zombie farFace = null;
        for (int seed = 0; seed < 64; seed++) {
            var candidate = zombie(12,250,12); candidate.getRandom().setSeed(seed);
            WeakPoints.apply(caster,candidate,base);
            var candidateMark = WeakPoints.bounds(candidate).getFirst();
            if (candidateMark.maxZ >= candidate.getBoundingBox().maxZ - 1.0E-5) { farFace = candidate; break; }
            candidate.discard();
        }
        if (farFace == null) throw new AssertionError("could not generate a far-face melee regression mark");
        var farMark = WeakPoints.bounds(farFace).getFirst(); var farBody = farFace.getBoundingBox();
        double meleeReach = caster.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE);
        caster.setPos(farMark.getCenter().x,farMark.getCenter().y-caster.getEyeHeight(),farBody.minZ-meleeReach+.05);
        caster.setYRot(0);caster.setXRot(0);caster.setOnGround(true);caster.resetFallDistance();
        require(farBody.clip(caster.getEyePosition(),caster.getEyePosition().add(caster.getLookAngle().scale(meleeReach))).isPresent()
                        && farMark.clip(caster.getEyePosition(),caster.getEyePosition().add(caster.getLookAngle().scale(meleeReach))).isEmpty(),
                "far-face regression ray reaches the body within melee reach but the marked surface lies beyond reach");
        caster.attack(farFace);
        require(WeakPoints.bounds(farFace).isEmpty(),"native Player.attack continues through the target body and consumes a far-face mark");
        farFace.discard();
        Zombie movingMarkTarget = null;
        for (int seed = 0; seed < 64; seed++) {
            var candidate = zombie(12,250,12); candidate.getRandom().setSeed(seed);
            WeakPoints.apply(caster,candidate,base);
            var candidateMark = WeakPoints.bounds(candidate).getFirst();
            if (candidateMark.maxZ >= candidate.getBoundingBox().maxZ - 1.0E-5) { movingMarkTarget = candidate; break; }
            candidate.discard();
        }
        if (movingMarkTarget == null) throw new AssertionError("could not generate a moving far-face interpolation mark");
        var visibleMark = WeakPoints.bounds(movingMarkTarget).getFirst(); var bodyBeforeMove = movingMarkTarget.getBoundingBox();
        double lateral = visibleMark.getCenter().x - bodyBeforeMove.getCenter().x;
        double moveX = Math.copySign(.2,lateral==0?1:lateral);
        caster.setPos(visibleMark.getCenter().x,visibleMark.getCenter().y-caster.getEyeHeight(),bodyBeforeMove.minZ-meleeReach+.05);
        caster.setYRot(0);caster.setXRot(0);caster.setOnGround(true);caster.resetFallDistance();
        movingMarkTarget.setPos(movingMarkTarget.getX()+moveX,movingMarkTarget.getY(),movingMarkTarget.getZ());
        var bodyAfterMove = movingMarkTarget.getBoundingBox(); var currentMark = WeakPoints.bounds(movingMarkTarget).getFirst();
        var moveRayStart=caster.getEyePosition();var moveRayEnd=moveRayStart.add(caster.getLookAngle().scale(meleeReach+Math.sqrt(
                bodyAfterMove.getXsize()*bodyAfterMove.getXsize()+bodyAfterMove.getYsize()*bodyAfterMove.getYsize()+bodyAfterMove.getZsize()*bodyAfterMove.getZsize())));
        require(bodyAfterMove.clip(moveRayStart,moveRayStart.add(caster.getLookAngle().scale(meleeReach))).isPresent()
                        && visibleMark.clip(moveRayStart,moveRayEnd).isPresent() && currentMark.clip(moveRayStart,moveRayEnd).isEmpty(),
                "recent mark position matches the visible ray while the current body remains inside reach");
        caster.resetAttackStrengthTicker();caster.attack(movingMarkTarget);
        require(WeakPoints.bounds(movingMarkTarget).isEmpty(),"native Player.attack accepts a visible mark during the three-tick display interpolation");
        movingMarkTarget.discard();
        var projectileTarget = zombie(12,250,12);WeakPoints.apply(caster,projectileTarget,base);
        var crossing=WeakPoints.bounds(projectileTarget).getFirst().getCenter();
        var movingArrow=new Arrow(world,caster,new ItemStack(Items.ARROW),null);movingArrow.setPos(crossing.add(0,0,-1.2));movingArrow.setDeltaMovement(0,0,2);
        world.addFreshEntity(movingArrow);spawned.add(movingArrow);movingArrow.tick();
        require(WeakPoints.bounds(projectileTarget).isEmpty(),"native Arrow.tick collision crosses and consumes the mark");projectileTarget.discard();movingArrow.discard();
        caster.setItemInHand(InteractionHand.MAIN_HAND,base);
        enchantments(base);
        // Check real item-use aim selection and cooldown, without bypassing the acquisition query.
        var near=zombie(8,260,8); var far=zombie(11,260,8); align(caster,near.getBoundingBox().getCenter());
        WeakPoints.use(caster,InteractionHand.MAIN_HAND);
        require(WeakPoints.bounds(near).size()==1 && WeakPoints.bounds(far).isEmpty(),"one cast marks only the nearest mob at the aim point");
        int damage=base.getDamageValue(); WeakPoints.use(caster,InteractionHand.MAIN_HAND);
        require(base.getDamageValue()==damage && caster.getCooldowns().isOnCooldown(base),"ten-tick cooldown rejects repeated use without spending durability");
        near.discard();far.discard();
    }
    void enchantments(ItemStack base) {
        var registry=world.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var keys=List.of(Enchantments.UNBREAKING,Enchantments.MENDING,Enchantments.EFFICIENCY,Enchantments.POWER,Enchantments.FORTUNE,Enchantments.KNOCKBACK);
        for(var key:keys){var holder=registry.getOrThrow(key);require(holder.value().isSupportedItem(base),"scepter supports "+key.identifier());
            var menu=new AnvilMenu(31,caster.getInventory(),ContainerLevelAccess.NULL);var book=new ItemStack(Items.ENCHANTED_BOOK);var builder=new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);builder.set(holder,1);book.set(DataComponents.STORED_ENCHANTMENTS,builder.toImmutable());menu.getSlot(0).set(base.copy());menu.getSlot(1).set(book);
            require(EnchantmentHelper.getItemEnchantmentLevel(holder,menu.getSlot(2).getItem())==1,"native anvil applies "+key.identifier());}
        require(!registry.getOrThrow(Enchantments.SILK_TOUCH).value().isSupportedItem(base),"Fortune support does not accidentally enable Silk Touch");
        var seen=new HashSet<net.minecraft.resources.ResourceKey<Enchantment>>();
        for(int seed=0;seed<256;seed++)for(var instance:EnchantmentHelper.selectEnchantment(RandomSource.create(seed),base,30,java.util.stream.StreamSupport.stream(registry.getTagOrEmpty(EnchantmentTags.IN_ENCHANTING_TABLE).spliterator(),false)))instance.enchantment().unwrapKey().ifPresent(seen::add);
        require(seen.containsAll(List.of(Enchantments.UNBREAKING,Enchantments.EFFICIENCY,Enchantments.POWER,Enchantments.FORTUNE,Enchantments.KNOCKBACK))&&!seen.contains(Enchantments.MENDING),"table offers five allowed enchantments; Mending remains anvil-only");
        var enhanced=base.copy();enhanced.enchant(registry.getOrThrow(Enchantments.FORTUNE),3);enhanced.enchant(registry.getOrThrow(Enchantments.POWER),2);enhanced.enchant(registry.getOrThrow(Enchantments.KNOCKBACK),2);
        visual=zombie(14,250,12);for(int seed=0;seed<100;seed++){caster.getRandom().setSeed(seed);if(WeakPoints.apply(caster,visual,enhanced)&&WeakPoints.bounds(visual).size()==4)break;visual.discard();visual=zombie(14,250,12);}
        require(WeakPoints.bounds(visual).size()==4,"Fortune III can independently roll all three bonus marks");
        var center=WeakPoints.bounds(visual).getFirst().getCenter();align(caster,center);var hitSource=world.damageSources().playerAttack(caster);float hp=visual.getHealth();
        try(var ignored=WeakPoints.melee(caster,visual)){visual.hurtServer(world,hitSource,2);}
        require(Math.abs(hp-visual.getHealth()-5.2)<.01 && WeakPoints.bounds(visual).size()==3,"Power II multiplies by 2.6 and consumes only one overlapping candidate");
        var sturdy=base.copy();sturdy.enchant(registry.getOrThrow(Enchantments.UNBREAKING),3);caster.getRandom().setSeed(8);for(int i=0;i<30;i++)sturdy.hurtAndBreak(1,caster,EquipmentSlot.MAINHAND);require(sturdy.getDamageValue()<30,"native Unbreaking reduces durability use");
    }
    void prepareVisual() throws Exception {
        viewer.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        for(var pos:BlockPos.betweenClosed(new BlockPos(4,279,4),new BlockPos(12,279,12))){var p=pos.immutable();saved.put(p,world.getBlockState(p));world.setBlock(p,Blocks.STONE.defaultBlockState(),3);}
        visual=zombie(8.5,280,8.5); align(viewer,visual.getBoundingBox().getCenter().add(0,0,-.8));
        viewer.teleportTo(world,8.5,280,5.5,Set.of(),0,8,false);
        viewer.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Content.GOODWILL_SCEPTER));
        // Face toward the viewer so the mark is easy to inspect while keeping a native random surface placement.
        for(int i=0;i<30;i++){var candidate=zombie(8.5,280,8.5);WeakPoints.apply(caster,candidate,new ItemStack(Content.GOODWILL_SCEPTER));var box=WeakPoints.bounds(candidate).getFirst();if(box.minZ==candidate.getBoundingBox().minZ&&box.getCenter().y>280.4){visual.discard();visual=candidate;break;}candidate.discard();}
        if(WeakPoints.bounds(visual).isEmpty())WeakPoints.apply(caster,visual,new ItemStack(Content.GOODWILL_SCEPTER));
        visual.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.NETHERITE_HELMET));
        WeakPoints.use(viewer,InteractionHand.MAIN_HAND);
        Files.writeString(work.resolve("weak-visual-ready"),"ready");
    }
    void tickVisual() throws Exception {
        visualAge++; viewer.setDeltaMovement(Vec3.ZERO);
        if (visualAge >= 20 && visualAge <= 40) visual.setPos(visual.position().add(0,0,.03));
        if(visualAge==60){var mark=WeakPoints.bounds(visual).getFirst();align(caster,mark.getCenter());
            try(var ignored=WeakPoints.melee(caster,visual)){visual.hurtServer(world,world.damageSources().playerAttack(caster),1);}
        }
        if(visualAge==80){visualDone=true;viewer.connection.disconnect(net.minecraft.network.chat.Component.literal("Probe complete"));viewer=null;}
    }
    void require(boolean valid,String message){if(!valid)throw new AssertionError(message);checks.add(message);}
    void finish(String error){if(done)return;done=true;try{Files.writeString(work.resolve("weak-server-result.json"),new Gson().toJson(Map.of("status",error.isEmpty()?"PASS":"FAIL","checks",checks,"error",error)));}catch(Exception failure){throw new RuntimeException(failure);}finally{for(var entity:spawned)entity.discard();if(caster!=null)caster.discard();if(victim!=null)victim.discard();saved.forEach((p,state)->world.setBlock(p,state,3));for(long key:forced){var chunk=net.minecraft.world.level.ChunkPos.unpack(key);world.setChunkForced(chunk.x(),chunk.z(),false);}}}
}
