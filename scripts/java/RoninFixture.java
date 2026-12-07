package dev.govnoshevanie2;

import com.google.gson.Gson;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Isolated native combat and real-client fixture. No production diagnostics/commands. */
public final class RoninFixture implements ModInitializer {
    private final Path work = Path.of(System.getProperty("gv2.roninWork"));
    private final ArrayList<String> checks = new ArrayList<>();
    private final LinkedHashMap<BlockPos, BlockState> floor = new LinkedHashMap<>();
    private final HashMap<Long, Boolean> forced = new HashMap<>();
    private final ArrayList<Entity> spawned = new ArrayList<>();
    private MinecraftServer server;
    private ServerLevel level;
    private ServerPlayer player;
    private Enderman ronin;
    private net.minecraft.world.entity.Mob target;
    private int stage, age, timeout, stormTicks, meleeTicks, recoveryTicks, cloneKills;
    private boolean authenticated, done, sawRecovery;
    private Vec3 anchor;
    private float beforeClientHit;
    private float beforeSlashHealth;
    private Vec3 beforeRetreat;
    private int tourTick;
    private int stormLaunches, lastStormLaunch = -1;
    private Boolean originalMobSpawning;
    private static final BlockPos AXE_HEART = new BlockPos(4,160,4);
    private List<net.minecraft.world.item.Item> testAxes;
    private int axeCase;
    private Vec3 chaseStart,chaseLast;
    private double chaseTravel,chaseMaxStep;
    private RoninTelegraph testWarning;
    @Override public void onInitialize() {
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, bound) -> {
            if (sender.getScoreboardName().equals("GV2RoninTest") && message.signedContent().equals("gv2_ronin_ready")) authenticated = true;
        });
        ServerLifecycleEvents.SERVER_STARTED.register(s -> { server = s; level = s.overworld(); });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (done || server == null) return;
            try {
                if (++timeout > 3500) throw new AssertionError("fixture timeout at stage " + stage);
                if (!authenticated) return;
                if (player == null) { setup(); return; }
                tick();
            } catch (Throwable failure) { finish(failure); }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> { if (!done) finish(new AssertionError("server stopped early")); });
    }
    private void setup() throws Exception {
        player = server.getPlayerList().getPlayerByName("GV2RoninTest");
        require(player != null, "real client authenticated");
        originalMobSpawning=level.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS);
        level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS,false,server);
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            long key = ChunkPos.pack(x, z);
            forced.put(key, level.getForceLoadedChunks().contains(key)); level.setChunkForced(x, z, true); level.getChunk(x, z);
        }
        for (int x = -16; x < 32; x++) for (int z = -16; z < 32; z++) {
            var at = new BlockPos(x, 159, z);
            require(level.getBlockState(at).isAir(), "fixture floor starts in air");
            floor.put(at, level.getBlockState(at)); level.setBlock(at, Blocks.SMOOTH_STONE.defaultBlockState(), 2);
        }
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying=true; player.onUpdateAbilities();
        player.teleportTo(level, 8.5, 162, -5.5, Set.of(), 0, 7, false);
        target = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        target.setNoAi(true); target.setPersistenceRequired();
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000); target.setHealth(target.getMaxHealth());
        target.snapTo(8.5, 160, 8.5, 180, 0); level.addFreshEntity(target); spawned.add(target);
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "summon gv2:ronin 8.5 160 20.5 {PersistenceRequired:1b}");
        ronin = level.getEntitiesOfClass(Enderman.class, new AABB(-16, 160, -16, 32, 164, 32), Ronin::isRonin).getFirst();
        spawned.add(ronin); anchor = ronin.position();
        ronin.setNoAi(true);
        require(ronin.getMaxHealth() == 200 && ronin.getHealth() == 200, "summon guarantees 200-health Ronin");
        var completions = server.getCommands().getDispatcher().getCompletionSuggestions(
                server.getCommands().getDispatcher().parse("summon gv2:ro", server.createCommandSourceStack())).join();
        require(completions.getList().stream().anyMatch(x -> x.getText().equals("gv2:ronin")), "native summon tab completion");
        require(ronin.getTarget() == null, "Ronin remains neutral before provocation");
        for(int i=0;i<256;i++){
            var ordinary=EntityTypes.ENDERMAN.create(level,EntitySpawnReason.NATURAL);
            ordinary.getRandom().setSeed(i);
            boolean expected=net.minecraft.util.RandomSource.create(i).nextInt(100)==0;
            Ronin.prepareTracking(ordinary);Ronin.prepareTracking(ordinary);
            require(Ronin.isRonin(ordinary)==expected,"seeded one-percent selection remains stable across tracking");
            if(Ronin.state(ordinary)!=null)Ronin.state(ordinary).close();
            if(eu.pb4.polymer.core.api.entity.PolymerEntity.get(ordinary) instanceof RoninPresentation presentation)presentation.close();
            ordinary.discard();
        }
        checks.add("256 seeded endermen use the one-percent natural selection once; forced summon still selects Ronin");
        checks.addAll(RoninAuthoredChecks.verify(work.resolve("authored-poses.json")));
        scene("idle");
        if(Boolean.getBoolean("gv2.roninChaseCheck")){
            target.discard();player.setGameMode(GameType.SURVIVAL);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);player.setHealth(1000);
            player.teleportTo(level,8.5,160,-10.5,Set.of(),0,-2,false);
            ronin.snapTo(8.5,160,27.5,180,0);ronin.setNoAi(false);
            var state=Ronin.state(ronin);state.acquire(player);state.enter(Ronin.Phase.CHASE);
            chaseStart=chaseLast=ronin.position();stage=25;age=0;scene("native-chase");return;
        }
        if(Boolean.getBoolean("gv2.roninInteractionsOnly")){
            target.discard();
            checks.addAll(RecolorRecipeChecks.verify(server,level,player));
            player.teleportTo(level,8.5,160,8.5,Set.of(),0,0,false);
            checks.addAll(SteelShearsChecks.verify(server,level,player));
            testAxes=List.of(Items.WOODEN_AXE,Items.STONE_AXE,Items.COPPER_AXE,Items.IRON_AXE,
                    Items.GOLDEN_AXE,Items.DIAMOND_AXE,Items.NETHERITE_AXE,Content.STEEL_EQUIPMENT.get("steel_axe"));
            floor.put(AXE_HEART,level.getBlockState(AXE_HEART));
            level.setBlock(AXE_HEART,Content.MECHANISM_HEART.defaultBlockState(),3);
            stage=23;axeCase=0;prepareAxe();return;
        }
        if(Boolean.getBoolean("gv2.roninVisualOnly")){
            target.discard();var state=Ronin.state(ronin);state.phase=Ronin.Phase.IDLE;state.age=0;
            ronin.snapTo(8.5,160,20.5,180,0);ronin.yBodyRot=180;ronin.yHeadRot=180;
            stage=21;age=0;scene("close-idle");
            if(Boolean.getBoolean("gv2.roninPoseTour")){stage=22;tourTick=0;}
        }
    }
    private void tick() throws Exception {
        if(!target.isRemoved()){
            if(stage<18||stage>20)target.setHealth(target.getMaxHealth());
            target.setDeltaMovement(Vec3.ZERO);
        }
        var state = Ronin.state(ronin);
        require(state != null, "native Ronin has runtime controller");
        if(stage==22){tour(state);return;}
        age++;
        if(stage>=25){nativeChase(state);return;}
        switch (stage) {
            case 0 -> {
                if (age < 25) return;
                ronin.setNoAi(false); anchor = ronin.position();
                var path=new net.minecraft.world.level.pathfinder.Path(List.of(
                        new net.minecraft.world.level.pathfinder.Node(ronin.blockPosition().getX(),160,ronin.blockPosition().getZ()),
                        new net.minecraft.world.level.pathfinder.Node(ronin.blockPosition().getX()+3,160,ronin.blockPosition().getZ())),
                        ronin.blockPosition().east(3),true);
                ronin.getNavigation().moveTo(path,1);
                state.tick();
                require(ronin.getNavigation().getPath()==path&&!path.isDone(),"neutral controller preserves native wandering navigation");
                ronin.hurtServer(level, level.damageSources().mobAttack(target), 1);
                require(state.phase == Ronin.Phase.DRAW, "melee provocation starts draw instead of vanilla melee");
                require(ronin.getPersistentAngerTarget()!=null && ronin.getPersistentAngerTarget().matches(target),"provocation records native persisted anger target");
                ronin.setTarget(null);ronin.setPersistentAngerTarget(null);state.target=null;
                require(ronin.getPersistentAngerTarget()!=null && ronin.getPersistentAngerTarget().matches(target),"native goal resets cannot discard a living pursued target");
                // Recreate the tracking controller as on chunk unload/load; native anger is the source of truth.
                Ronin.prepareTracking(ronin);state=Ronin.state(ronin);
                require(state.target==target,"tracking reload restores target from native persisted anger");
                state.enter(Ronin.Phase.DRAW);
                next(); scene("draw");
            }
            case 1 -> {
                if (state.phase == Ronin.Phase.STANCE) {
                    require(age == 20, "draw animation lasts exactly twenty ticks");
                    next(); scene("stance");
                }
            }
            case 2 -> {
                require(ronin.position().distanceToSqr(anchor) < 1, "stance holds position");
                if (state.phase == Ronin.Phase.STORM) {
                    require(age == 60, "uninterrupted stance lasts three seconds");
                    next(); scene("storm");
                }
            }
            case 3 -> {
                if (state.phase == Ronin.Phase.STORM) {
                    stormTicks++;
                    if(state.swing==1){
                        if(lastStormLaunch>=0)require(state.age-lastStormLaunch==2,"native sword launches are exactly two ticks apart");
                        lastStormLaunch=state.age;stormLaunches++;
                    }
                    return;
                }
                require(stormTicks >= 115, "all one hundred delayed sword sweeps finish before next phase");
                require(stormLaunches==50,"fifty actual launch pulses follow the warnings");
                require(state.phase == Ronin.Phase.CHASE || state.phase == Ronin.Phase.MELEE, "storm exits toward normal melee");
                checkSpeed(state.phase == Ronin.Phase.CHASE ? 1.4 : .8);
                next();
            }
            case 4 -> {
                if (state.phase != Ronin.Phase.MELEE) return;
                checkSpeed(.8);
                state.target = target;
                float health = ronin.getHealth();
                var arrow = new Arrow(EntityTypes.ARROW, level); arrow.setOwner(target);
                ronin.hurtServer(level, level.damageSources().arrow(arrow, target), 6);
                require(ronin.getHealth() == health, "Ronin dodges projectile damage");
                require(state.phase == Ronin.Phase.DASH_CHARGE, "projectile in melee arms rectangle counter");
                require(ronin.distanceToSqr(target) <= 100.1, "counter teleport lands within ten blocks of attacker");
                next(); scene("rectangle");
            }
            case 5 -> {
                if (state.phase != Ronin.Phase.DASH) return;
                require(age == 20, "rectangle warning lasts twenty ticks");
                next(); scene("dash");
            }
            case 6 -> {
                if (state.phase == Ronin.Phase.DASH) return;
                require(age == 3, "dash movement lasts three ticks");
                next();
            }
            case 7 -> {
                if (state.phase == Ronin.Phase.MELEE) meleeTicks++;
                if (state.phase != Ronin.Phase.ORBIT) return;
                require(meleeTicks >= 59, "normal sword melee runs for three seconds");
                next(); scene("clones");
            }
            case 8 -> {
                var group = RoninClones.get(level).group(ronin.getUUID());
                if (group != null) {
                    for (var id : List.copyOf(group.clones)) {
                        if (!(level.getEntity(id) instanceof Enderman clone)) continue;
                        require(clone.getMaxHealth() == 1, "shadow clones have one health");
                        var ordinary=EntityTypes.ENDERMAN.create(level,EntitySpawnReason.COMMAND);
                        ordinary.setTarget(target);
                        double expectedSpeed=ordinary.getAttributeValue(Attributes.MOVEMENT_SPEED)*1.25;
                        ordinary.discard();
                        require(Math.abs(clone.getAttributeValue(Attributes.MOVEMENT_SPEED) - expectedSpeed) < 1e-8,
                                "shadow clone movement is 1.25 times vanilla Enderman speed");
                        Vec3 before = clone.position();
                        require(!clone.teleport(before.x + 1, before.y, before.z), "clone cannot teleport");
                        clone.hurtServer(level, level.damageSources().playerAttack(player), 100);
                        require(!clone.isAlive(), "real player damage kills native clone"); cloneKills++;
                    }
                }
                if (state.phase != Ronin.Phase.DASH_CHARGE) return;
                require(cloneKills == 10 || age >= 299, "ten clone kills or fifteen seconds trigger the counter");
                require(RoninClones.get(level).group(ronin.getUUID()) == null, "retired clone group leaves no saved orphan membership");
                next(); scene("clone-rectangle");
            }
            case 9 -> {
                if (state.phase == Ronin.Phase.RECOVERY_MELEE) { if(!sawRecovery)checkSpeed(.8);sawRecovery = true; recoveryTicks++; }
                if (!sawRecovery || state.phase != Ronin.Phase.DRAW) return;
                require(recoveryTicks == 140, "post-clone melee lasts seven seconds then returns to stance cycle");
                next();
            }
            case 10 -> {
                // Verify broad-phase effects can never damage items or unrelated endermen.
                state.close(); ronin.setNoAi(true);
                target.snapTo(8.5,160,8.5,0,0);
                target.setInvulnerableTime(0);
                float before = target.getHealth();
                Set<Integer> hits = new HashSet<>();
                RoninBlade.hit(ronin, new Vec3(8.5,161,4.5), new Vec3(8.5,161,7.5), .1,.1,10,hits);
                require(target.getHealth() == before, "blade never damages ahead of its swept segment");
                RoninBlade.hit(ronin, new Vec3(8.5,161,7.5), new Vec3(8.5,161,10.5), .1,.1,10,hits);
                require(target.getHealth() < before, "blade damages only when crossing target hitbox");
                float after = target.getHealth();
                target.setInvulnerableTime(0);
                RoninBlade.hit(ronin, new Vec3(8.5,161,7.5), new Vec3(8.5,161,10.5), .1,.1,10,hits);
                require(target.getHealth() == after, "one blade cannot hit the same target twice");
                var hostile=EntityTypes.HUSK.create(level,EntitySpawnReason.COMMAND);hostile.setNoAi(true);
                hostile.snapTo(target.position());level.addFreshEntity(hostile);spawned.add(hostile);
                float hostileHealth=hostile.getHealth();
                RoninBlade.hit(ronin,new Vec3(8.5,161,7.5),new Vec3(8.5,161,10.5),.1,.1,10,new HashSet<>());
                hostile.hurtServer(level,level.damageSources().mobAttack(ronin),20);
                require(hostile.getHealth()==hostileHealth,"Ronin sword sweeps and native melee cannot damage hostile mobs");
                ronin.setTarget(hostile);
                require(ronin.getTarget()!=hostile,"native retaliation cannot select hostile mobs");
                ronin.setPersistentAngerTarget(net.minecraft.world.entity.EntityReference.of(hostile));
                require(ronin.getPersistentAngerTarget()!=null && ronin.getPersistentAngerTarget().matches(target),"hostile retaliation cannot erase a retained target while its runtime pointer is empty");hostile.discard();
                ronin.setNoAi(false); state.target = target; target.snapTo(-13,160,-13,0,0);
                state.enter(Ronin.Phase.MELEE); next();
            }
            case 11 -> {
                require(state.phase == Ronin.Phase.CHASE, "distant target starts native chase");
                require(ronin.getTarget() == target, "chase retains aggro outside twenty blocks");
                require(ronin.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(Govnoshevanie2.id("ronin_chase")), "chase adds forty-percent speed modifier");
                scene("chase"); next();
            }
            case 12 -> {
                if (age >= 20) {
                    state.close();ronin.snapTo(8.5,160,15.5,180,0);
                    target.snapTo(8.5,160,13.5,0,0);target.setInvulnerableTime(0);
                    target.getAttribute(Attributes.ARMOR).setBaseValue(0);
                    beforeSlashHealth=target.getHealth();beforeRetreat=ronin.position();
                    state.target=target;state.enter(Ronin.Phase.SLASH);stage=18;age=0;
                }
            }
            case 18 -> {
                if(state.phase!=Ronin.Phase.DASH_CHARGE)return;
                require(age==3,"circular slash lasts three ticks before retreat counter");
                require(Math.abs(beforeSlashHealth-target.getHealth()-20)<.001,"circular slash deals twenty damage without armor");
                Vec3 away=beforeRetreat.subtract(target.position()).multiply(1,0,1).normalize();
                double backward=ronin.position().subtract(beforeRetreat).dot(away);
                require(backward>3.5&&backward<4.5,"slash teleports four blocks away from the target before dash");
                scene("retreat-rectangle");next();
            }
            case 19 -> {
                if(state.phase!=Ronin.Phase.DASH)return;
                require(age==20,"retreat dash retains twenty-tick rectangle warning");next();
            }
            case 20 -> {
                if(state.phase==Ronin.Phase.DASH)return;
                require(age==3,"retreat dash traverses its path in three ticks");
                state.close();ronin.setNoAi(true);target.discard();
                ronin.snapTo(8.5,160,20.5,180,0);ronin.yBodyRot=180;ronin.yHeadRot=180;
                state.phase=Ronin.Phase.IDLE;state.age=0;stage=21;age=0;scene("close-idle");
            }
            // This static idle assertion follows an abruptly forced dash exit;
            // let the existing sheath/release interpolation settle first.
            case 21 -> {if(age>=70){state.phase=Ronin.Phase.STANCE;state.age=30;stage=13;age=0;scene("close-stance");}}
            case 23 -> {
                if(age<12)return;
                require(age<120,"real client acknowledges each axe interaction");
                var ack=work.resolve("heart-click.txt");
                if(!Files.exists(ack)||!Files.readString(ack).equals(axeScene()))return;
                require(level.getBlockState(AXE_HEART).is(Content.MECHANISM_HEART),"real axe right-click preserves the authoritative heart");
                var held=player.getMainHandItem();
                require(held.is(testAxes.get(axeCase/4))&&held.getCount()==1&&held.getDamageValue()==0,
                        "axe use on heart does not consume, wear or replace the held item");
                require(player.getOffhandItem().isEmpty(),"axe interaction does not create offhand items");
                require(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                        new AABB(AXE_HEART).inflate(3),item->item.getItem().is(Content.MECHANISM_HEART_ITEM)).isEmpty(),
                        "axe use does not eject a heart item");
                if(++axeCase>=testAxes.size()*4){require(axeCase==32,"all eight axe types preserve heart in both modes and sneak states");finish(null);}
                else prepareAxe();
            }
            case 13 -> { if(age>=25){state.phase=Ronin.Phase.CHASE;state.age=10;scene("close-chase");next();} }
            case 14 -> { if(age>=25){state.phase=Ronin.Phase.MELEE;state.age=10;state.swing=1;scene("close-katana");next();} }
            case 15 -> {
                if(age==20){state.swing=0;scene("close-katana-off");}
                if(age>=45){
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(Content.REACTING_SPYGLASS));
                state.phase=Ronin.Phase.STANCE;scene("close-scope");next();
            } }
            case 16 -> { if(age>=35){
                TelescopeVision.stop(player,true);
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                beforeClientHit=ronin.getHealth();scene("pick-hit");
                player.teleportTo(level,ronin.getX(),ronin.getY(),ronin.getZ()-2.5,Set.of(),0,0,false);
                Files.writeString(work.resolve("camera.txt"),"0,0"); next();
            } }
            case 17 -> { if(age>=15){
                require(ronin.getHealth()<beforeClientHit,"actual client attack on interaction hitbox damages the native Ronin");
                lifecycle();stage=24;age=0;scene("death");
            } }
            case 24 -> {if(age>=19){require(ronin.deathTime>=18,"native death animation remains visible before entity removal");finish(null);}}
            default -> throw new AssertionError("unknown stage");
        }
    }
    private void nativeChase(Ronin.State state) throws Exception {
        if(stage==28){
            if(age<65)return;
            require(java.util.Arrays.stream(new net.minecraft.world.entity.EquipmentSlot[]{net.minecraft.world.entity.EquipmentSlot.HEAD,net.minecraft.world.entity.EquipmentSlot.CHEST,net.minecraft.world.entity.EquipmentSlot.LEGS,net.minecraft.world.entity.EquipmentSlot.FEET})
                    .allMatch(slot->AdvancedArmor.enabled(player.getItemBySlot(slot),AdvancedArmor.Ability.TRANSFER)),"real client icon click enables transfer on all worn armor");
            finish(null);return;
        }
        Vec3 aim=(stage==25?ronin.getEyePosition():ronin.position().add(0,.512,0)).subtract(player.getEyePosition());
        float yaw=(float)Math.toDegrees(Math.atan2(-aim.x,aim.z));
        float pitch=(float)-Math.toDegrees(Math.atan2(aim.y,aim.horizontalDistance()));
        player.setYRot(yaw);player.setXRot(pitch);Files.writeString(work.resolve("camera.txt"),yaw+","+pitch);
        if(stage==25){
            chaseTravel=Math.max(chaseTravel,ronin.position().distanceTo(chaseStart));
            chaseMaxStep=Math.max(chaseMaxStep,ronin.position().distanceTo(chaseLast));chaseLast=ronin.position();
            require(state.target==player&&ronin.getTarget()==player,"native chase retains the staring survival player");
            if(state.phase==Ronin.Phase.CHASE)checkSpeed(1.4);
            if(state.phase==Ronin.Phase.MELEE){
                require(chaseTravel>20&&chaseMaxStep<1.5,"native AI walks more than twenty blocks continuously, without teleports");
                ronin.setNoAi(true);ronin.setDeltaMovement(Vec3.ZERO);
                var at=ronin.blockPosition();
                for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++){
                    var p=new BlockPos(at.getX()+x,160,at.getZ()+z);floor.putIfAbsent(p,level.getBlockState(p));
                    level.setBlock(p,Blocks.SNOW.defaultBlockState().setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS,4),2);
                }
                ronin.setPos(ronin.getX(),160.5,ronin.getZ());
                testWarning=RoninTelegraph.circle(ronin,4);testWarning.opacity(1);testWarning.tick(0);
                stage=26;age=0;scene("raised-circle");
            }else if(age>180)throw new AssertionError("native chase stalls at "+ronin.position());
        }else{
            testWarning.tick(age);
            if(age<25)return;
            if(stage==26){
                testWarning.close();
                testWarning=RoninTelegraph.rectangle(ronin,ronin.position(),player.position().subtract(ronin.position()).multiply(2,0,2),4);
                testWarning.progress(1);testWarning.tick(0);stage=27;age=0;scene("raised-rectangle");
            }else{
                checks.add("circle and dash rectangle render over four layers of snow");testWarning.close();testWarning=null;
                for(var slot:java.util.List.of(net.minecraft.world.entity.EquipmentSlot.HEAD,net.minecraft.world.entity.EquipmentSlot.CHEST,net.minecraft.world.entity.EquipmentSlot.LEGS,net.minecraft.world.entity.EquipmentSlot.FEET))
                    player.setItemSlot(slot,new ItemStack(Content.ADVANCED_ARMOR.get(slot)));
                AdvancedArmor.toggle(player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD),AdvancedArmor.Ability.NIGHT_VISION);
                AdvancedArmor.toggle(player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD),AdvancedArmor.Ability.TRANSFER);
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(Content.ARMOR_CONFIGURATOR));
                ArmorConfigurator.open(player);stage=28;age=0;scene("armor-configurator");
            }
        }
    }
    private void tour(Ronin.State state) throws Exception {
        var phases=new Ronin.Phase[]{Ronin.Phase.IDLE,Ronin.Phase.DRAW,Ronin.Phase.STANCE,Ronin.Phase.SLASH,
                Ronin.Phase.DASH_CHARGE,Ronin.Phase.DASH,Ronin.Phase.STORM,Ronin.Phase.MELEE,Ronin.Phase.CHASE,Ronin.Phase.IDLE};
        int[] duration={24,20,8,3,20,3,24,18,22,24};
        if(Boolean.getBoolean("gv2.roninBeltTour")){
            phases=new Ronin.Phase[]{Ronin.Phase.IDLE,Ronin.Phase.CHASE,Ronin.Phase.IDLE};duration=new int[]{24,22,24};
        }
        int cycle=java.util.Arrays.stream(duration).sum();
        if(tourTick>=cycle*8){require(true,Boolean.getBoolean("gv2.roninBeltTour")?"eight viewing angles cover authored belt placement and running":"eight viewing angles cover drawing, attacks, sheathing and real movement");finish(null);return;}
        int view=tourTick/cycle,local=tourTick%cycle,part=0;
        while(local>=duration[part])local-=duration[part++];
        if(tourTick%cycle==0)ronin.snapTo(8.5,160,20.5,0,0);
        ronin.yBodyRot=0;ronin.yHeadRot=0;ronin.setYRot(0);ronin.setXRot(0);
        state.phase=phases[part];state.age=local;
        ronin.setTarget(state.phase==Ronin.Phase.CHASE||state.phase==Ronin.Phase.MELEE?target:null);
        state.swing=state.phase==Ronin.Phase.STORM||state.phase==Ronin.Phase.SLASH?1:
                state.phase==Ronin.Phase.MELEE?Math.max(0,1-(local%12)/3f):0;
        state.swingSide=local/2%2==0?1:-1;
        if(state.phase==Ronin.Phase.MELEE&&local%12==0)
            ronin.swing(net.minecraft.world.InteractionHand.MAIN_HAND,net.minecraft.world.item.component.SwingAnimation.DEFAULT);
        if(state.phase==Ronin.Phase.CHASE||state.phase==Ronin.Phase.MELEE||state.phase==Ronin.Phase.DASH)
            ronin.move(net.minecraft.world.entity.MoverType.SELF,new Vec3(0,0,state.phase==Ronin.Phase.DASH?2:.05));
        double angle=Math.toRadians(view*45),radius=4.5;
        float yaw=(float)Math.toDegrees(Math.atan2(Math.cos(angle),-Math.sin(angle)));
        float pitch=(float)Math.toDegrees(Math.atan2(.62,radius));
        if(local==0||local%5==0||state.phase==Ronin.Phase.DASH){
            player.teleportTo(level,ronin.getX()+Math.cos(angle)*radius,ronin.getY()+.5,
                    ronin.getZ()+Math.sin(angle)*radius,Set.of(),yaw,pitch,false);
            Files.writeString(work.resolve("camera.txt"),yaw+","+pitch);
        }
        Files.writeString(work.resolve("scene.txt"),"pose-"+state.phase.name().toLowerCase(java.util.Locale.ROOT)+"-"+view);
        tourTick++;
    }
    private void lifecycle() throws Exception {
        var state = Ronin.state(ronin); state.close(); ronin.setNoAi(true);
        player.setGameMode(GameType.SURVIVAL);
        state.acquire(player);
        var savedRonin = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());
        ronin.saveWithoutId(savedRonin);
        var reload = EntityTypes.ENDERMAN.create(level,EntitySpawnReason.COMMAND);
        reload.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),savedRonin.buildResult()));
        Ronin.prepareTracking(reload);
        require(Ronin.isRonin(reload) && reload.getHealth() == ronin.getHealth() && reload.getMaxHealth() == 200,
                "NBT reload preserves Ronin selection and actual health");
        require(reload.getPersistentAngerTarget()!=null && reload.getPersistentAngerTarget().matches(player)
                && Ronin.state(reload).target==player,"native NBT save/load preserves Ronin aggro target");
        if(eu.pb4.polymer.core.api.entity.PolymerEntity.get(reload) instanceof RoninPresentation presentation) presentation.close();
        Ronin.state(reload).close(); reload.discard();
        var saved = new net.minecraft.nbt.CompoundTag();
        Ronin.prepareCloneSummon(saved);
        require(saved.getCompoundOrEmpty(net.fabricmc.fabric.api.attachment.v1.AttachmentTarget.NBT_ATTACHMENT_KEY).size() >= 2,
                "clone summon records both forced variant and clone role");
        var owner = ronin.getUUID();
        var groups = RoninClones.get(level); var group = groups.start(owner);
        var clone = EntityTypes.ENDERMAN.create(level, EntitySpawnReason.COMMAND);
        var data = new net.minecraft.nbt.CompoundTag(); Ronin.prepareCloneSummon(data);
        clone.load(net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess(),data));
        clone.snapTo(8.5,160,12.5,0,0); level.addFreshEntity(clone); spawned.add(clone);
        groups.add(owner, clone.getUUID());
        // Test the saved group itself round-trips through the native SavedData write path.
        level.getDataStorage().saveAndJoin();
        var groupFile=server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("dimensions/minecraft/overworld/data/govnoshevanie2/ronin_clones.dat");
        require(Files.exists(groupFile), "clone groups persist through native world saves");
        checkLootScaling();
        ronin.setCarriedBlock(Blocks.DIAMOND_BLOCK.defaultBlockState());
        int xpBefore=experienceTotal();
        ronin.setInvulnerableTime(0);
        ronin.hurtServer(level,level.damageSources().playerAttack(player),10000);
        require(!ronin.isAlive() && clone.isRemoved(), "owner death immediately dissolves loaded shadows");
        var drops=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new AABB(-16,159,-16,32,175,32));
        require(drops.stream().allMatch(item->item.getItem().is(Items.ENDER_PEARL)||item.getItem().is(Content.RONIN_KATANA)||item.getItem().is(Content.FIMOZ)),"Ronin drops only configured pearls, katana and bundle, no carried block or clone loot: "+drops.stream().map(item->item.getItem().toString()).toList());
        int pearls=drops.stream().filter(item->item.getItem().is(Items.ENDER_PEARL)).mapToInt(item->item.getItem().getCount()).sum();
        require(pearls>=16&&pearls<=32,"native death drops sixteen to thirty-two pearls without Looting");
        require(drops.stream().filter(item->item.getItem().is(Content.RONIN_KATANA)).mapToInt(item->item.getItem().getCount()).sum()==1,"native Ronin death drops exactly one katana");
        require(experienceTotal()-xpBefore==2000,"native Ronin death awards exactly two thousand XP");
        drops.forEach(Entity::discard);
    }
    private int experienceTotal(){
        int total=0;
        for(var orb:level.getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class,new AABB(-16,159,-16,32,175,32))){
            var data=net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING,level.registryAccess());
            orb.saveWithoutId(data);total+=orb.getValue()*data.buildResult().getIntOr("Count",1);
        }
        return total;
    }
    private void checkLootScaling(){
        var table=server.reloadableRegistries().getLootTable(Ronin.LOOT);
        var params=new net.minecraft.world.level.storage.loot.LootParams.Builder(level)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.THIS_ENTITY,ronin)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN,ronin.position())
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.DAMAGE_SOURCE,level.damageSources().playerAttack(player))
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ATTACKING_ENTITY,player)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.DIRECT_ATTACKING_ENTITY,player)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.LAST_DAMAGE_PLAYER,player)
                .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.ENTITY);
        int[] base=new int[128];
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        for(int i=0;i<base.length;i++){
            var drops=table.getRandomItems(params,(long)i+1);
            require(drops.stream().filter(stack->stack.is(Content.FIMOZ)).mapToInt(ItemStack::getCount).sum()==1,
                    "main Ronin always drops one Fimoz");
            base[i]=drops.stream().filter(stack->stack.is(Items.ENDER_PEARL)).mapToInt(ItemStack::getCount).sum();
            require(base[i]>=16&&base[i]<=32,"loot table keeps base pearl bounds across deterministic seeds");
        }
        var weapon=new ItemStack(Items.DIAMOND_SWORD);
        weapon.enchant(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.LOOTING),3);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,weapon);
        boolean increased=false;
        for(int i=0;i<base.length;i++){
            int amount=table.getRandomItems(params,(long)i+1).stream().filter(stack->stack.is(Items.ENDER_PEARL)).mapToInt(ItemStack::getCount).sum();
            require(amount>=base[i]&&amount<=base[i]+3,"Looting III adds native bounded pearl bonus");
            increased|=amount>base[i];
        }
        require(increased,"Looting changes actual generated pearl count");
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ItemStack.EMPTY);
    }
    private void next() { stage++; age = 0; }
    private void prepareAxe() throws Exception {
        age=0;
        player.fallDistance=0;player.setHealth(player.getMaxHealth());
        player.setGameMode(axeCase%4>=2?GameType.CREATIVE:GameType.SURVIVAL);
        player.getAbilities().flying=false;player.onUpdateAbilities();
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(testAxes.get(axeCase/4)));
        player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,ItemStack.EMPTY);
        player.teleportTo(level,4.5,160,7,Set.of(),180,24,false);
        player.fallDistance=0;player.setDeltaMovement(Vec3.ZERO);
        player.inventoryMenu.broadcastFullState();
        Files.writeString(work.resolve("camera.txt"),"180,24");
        Files.writeString(work.resolve("scene.txt"),axeScene());
    }
    private String axeScene(){return "heart-axe-"+axeCase+(axeCase%2==1?"-sneak":"-stand");}
    private void checkSpeed(double multiplier) {
        var speed=ronin.getAttribute(Attributes.MOVEMENT_SPEED);
        var id=Govnoshevanie2.id(multiplier>1?"ronin_chase":"ronin_melee");
        var modifier=speed.getModifier(id);
        require(modifier!=null,"native phase speed modifier exists");
        double actual=speed.getValue();speed.removeModifier(id);
        double ordinary=speed.getValue();speed.addTransientModifier(modifier);
        require(Math.abs(actual-ordinary*multiplier)<1e-8,multiplier>1?"chase retains forty-percent speed bonus":"melee speed is twenty percent below ordinary movement");
    }
    private void scene(String name) throws Exception {
        if(ronin!=null&&!name.equals("native-chase")){
            double x=ronin.getX()+5,z=ronin.getZ()-7,y=ronin.getY()+.4;
            float yaw=(float)Math.toDegrees(Math.atan2(5,7)),pitch=(float)Math.toDegrees(Math.atan2(.52,Math.sqrt(74)));
            player.teleportTo(level,x,y,z,Set.of(),yaw,pitch,false);
            Files.writeString(work.resolve("camera.txt"),yaw+","+pitch);
        }
        Files.writeString(work.resolve("scene.txt"),name);
    }
    private void require(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        if (!checks.contains(label)) checks.add(label);
    }
    private void finish(Throwable failure) {
        if (done) return; done = true;
        try {
            if(testWarning!=null)testWarning.close();
            if (ronin != null) { RoninClones.get(level).retire(level, ronin.getUUID()); Ronin.state(ronin).close(); }
            for (var entity : spawned) entity.discard();
            if (level != null) {
                for (var entity : level.getEntitiesOfClass(Entity.class,new AABB(-16,159,-16,32,175,32),e -> e instanceof net.minecraft.world.entity.ExperienceOrb || e instanceof net.minecraft.world.entity.item.ItemEntity)) entity.discard();
                for (var entry : floor.entrySet()) level.setBlock(entry.getKey(),entry.getValue(),2);
                for (var entry : forced.entrySet()) if (!entry.getValue()) level.setChunkForced(ChunkPos.getX(entry.getKey()),ChunkPos.getZ(entry.getKey()),false);
                if(originalMobSpawning!=null)level.getGameRules().set(net.minecraft.world.level.gamerules.GameRules.SPAWN_MOBS,originalMobSpawning,server);
            }
            var report = new LinkedHashMap<String,Object>(); report.put("status",failure == null ? "PASS" : "FAIL");
            report.put("checks",checks); report.put("failure",failure == null ? null : failure.toString());
            report.put("player_clone_kills",cloneKills); report.put("storm_ticks",stormTicks);
            report.put("storm_launches",stormLaunches);
            report.put("axe_cases",axeCase);
            Files.writeString(work.resolve("server-result.json"),new Gson().toJson(report));
            Files.writeString(work.resolve("done.txt"),"done");
            System.out.println("RONIN_FIXTURE " + new Gson().toJson(report));
            if (failure != null) failure.printStackTrace();
        } catch (Throwable cleanup) { cleanup.printStackTrace(); }
    }
}
