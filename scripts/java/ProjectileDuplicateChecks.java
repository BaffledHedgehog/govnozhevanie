package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.*;

/** Native projectile creation, full native arrow impact, protections and both persistence boundaries. */
public final class ProjectileDuplicateChecks {
    private ProjectileDuplicateChecks(){}
    public static void run(ServerLevel level,List<String> checks){
        level.getChunk(0,0);
        var shooter=ProbeActors.create(level,new GameProfile(UUID.randomUUID(),"GV2DupShots"));
        shooter.setPos(8.5,160,8.5);shooter.setGameMode(GameType.SURVIVAL);
        var victim=EntityTypes.COW.create(level,EntitySpawnReason.COMMAND);
        if(victim==null)throw new AssertionError("native projectile victim");victim.setPos(8.5,160,12.5);victim.setNoAi(true);
        try{
            hits(level,shooter,victim,checks);
            volleys(level,shooter,checks);
        }finally{
            for(var projectile:projectiles(level,shooter))projectile.discard();
            ArtifactPassives.refresh(shooter,List.of(),false);shooter.getInventory().clearContent();victim.discard();shooter.discard();
        }
    }
    private static void hits(ServerLevel level,ServerPlayer shooter,LivingEntity victim,List<String> checks){
        var ordinary=new NativeArrow(level,shooter);var blocked=new NativeArrow(level,shooter);var extra=new NativeArrow(level,shooter);
        extra.addTag(ArtifactExtraProjectiles.TAG);
        try{
            victim.setHealth(victim.getMaxHealth());victim.damageCooldownTime=0;
            ordinary.impact(victim);float afterFirst=victim.getHealth();
            require(afterFirst<victim.getMaxHealth()&&victim.damageCooldownTime==20,"ordinary primary native arrow retains normal hit/cooldown");
            blocked.impact(victim);require(close(victim.getHealth(),afterFirst),"second ordinary same-tick arrow must remain blocked by native damage cooldown");
            extra.impact(victim);require(close(victim.getHealth(),afterFirst-4),"marked extra same-tick native arrow must apply full damage instead of being lost to cooldown");
            var armor=victim.getAttribute(Attributes.ARMOR);double old=armor.getBaseValue();
            try{
                armor.setBaseValue(20);victim.setHealth(victim.getMaxHealth());victim.damageCooldownTime=20;
                var armored=new NativeArrow(level,shooter);armored.addTag(ArtifactExtraProjectiles.TAG);armored.impact(victim);
                float loss=victim.getMaxHealth()-victim.getHealth();require(loss>0&&loss<4,"duplicate cooldown exception must preserve native armor reduction");armored.discard();
            }finally{armor.setBaseValue(old);}
            victim.setHealth(victim.getMaxHealth());victim.setPermanentlyInvulnerable(true);
            var immune=new NativeArrow(level,shooter);immune.addTag(ArtifactExtraProjectiles.TAG);immune.impact(victim);
            require(close(victim.getHealth(),victim.getMaxHealth()),"duplicate projectile must not bypass native entity invulnerability");immune.discard();victim.setPermanentlyInvulnerable(false);
            var creative=new ServerPlayer(level.getServer(),level,new GameProfile(UUID.randomUUID(),"GV2CreativeDup"),ClientInformation.createDefault());
            new ProbePackets(creative);
            try{
                creative.setPos(10.5,160,12.5);creative.setGameMode(GameType.CREATIVE);
                require(creative.getAbilities().invulnerable,"native creative actor must have actual creative invulnerability");
                float creativeHealth=creative.getHealth();var protectedArrow=new NativeArrow(level,shooter);protectedArrow.addTag(ArtifactExtraProjectiles.TAG);
                protectedArrow.impact(creative);require(close(creative.getHealth(),creativeHealth),"duplicate projectile must not bypass native ServerPlayer creative immunity");protectedArrow.discard();
            }finally{creative.discard();}

            victim.setHealth(victim.getMaxHealth());victim.damageCooldownTime=0;
            victim.setItemSlot(EquipmentSlot.OFFHAND,Items.SHIELD.getDefaultInstance());victim.setYRot(0);
            victim.startUsingItem(InteractionHand.OFF_HAND);for(int i=0;i<8;i++)victim.tick();
            require(victim.isBlocking(),"native victim must actually raise its shield before duplicate impact");
            var shielded=new NativeArrow(level,shooter);shielded.setPos(victim.position().add(0,1,4));shielded.addTag(ArtifactExtraProjectiles.TAG);
            victim.damageCooldownTime=20;float before=victim.getHealth();shielded.impact(victim);
            require(close(victim.getHealth(),before),"marked duplicate must still be blocked by native raised shield");shielded.discard();victim.stopUsingItem();victim.setItemSlot(EquipmentSlot.OFFHAND,ItemStack.EMPTY);

            victim.setHealth(victim.getMaxHealth());victim.damageCooldownTime=0;
            var machinegun=new NativeArrow(level,shooter);machinegun.addTag(Machinegun.ARROW_TAG);machinegun.impact(victim);
            require(victim.damageCooldownTime==14&&!machinegun.entityTags().contains(ArtifactExtraProjectiles.TAG),"ordinary Machinegun keeps native four-tick rule and receives no duplicate exception");machinegun.discard();
            checks.add("Projectile duplication: actual native arrow impacts apply ordinary first hit and marked same-tick extra, reject ordinary second; native armor/shield/entity invulnerability/native creative ServerPlayer and Machinegun four-tick rule preserved");
        }finally{victim.stopUsingItem();victim.setPermanentlyInvulnerable(false);victim.setItemSlot(EquipmentSlot.OFFHAND,ItemStack.EMPTY);ordinary.discard();blocked.discard();extra.discard();}
    }
    private static void volleys(ServerLevel level,ServerPlayer shooter,List<String> checks){
        var vanilla=Items.CROSSBOW.getDefaultInstance();vanilla.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MULTISHOT),1);
        var normal=load(level,shooter,vanilla);require(normal.size()==3&&normal.stream().noneMatch(ArtifactExtraProjectiles::markedAmmunition),"vanilla-only Multishot never obtains generated duplicate exception");
        shooter.stopUsingItem();
        var machinegun=Items.CROSSBOW.getDefaultInstance();machinegun.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Content.MACHINEGUN),2);
        var sequential=load(level,shooter,machinegun);require(sequential.size()==3&&sequential.stream().noneMatch(ArtifactExtraProjectiles::markedAmmunition),"Machinegun-only loaded ammunition remains unmarked");shooter.stopUsingItem();

        ArtifactPassives.refresh(shooter,List.of(multishotArtifact()),true);shooter.getRandom().setSeed(3791);
        var artifactBow=Items.CROSSBOW.getDefaultInstance();var artifactRows=load(level,shooter,artifactBow);
        require(artifactRows.size()==3&&!ArtifactExtraProjectiles.markedAmmunition(artifactRows.getFirst())&&artifactRows.subList(1,3).stream().allMatch(ArtifactExtraProjectiles::markedAmmunition),"actual artifact proc marks exactly two extras, never primary");
        shootAndPersist(level,shooter,artifactBow,2,checks);ArtifactPassives.refresh(shooter,List.of(),false);

        var batch=NexusRegistries.begin(level.getServer());var id=Govnoshevanie2.id("nexus/duplicate_check/enchantment/count");
        var value=NexusJson.object("description",NexusJson.object("text","Duplicate count fixture"),"supported_items",NexusJson.array("minecraft:crossbow"),"weight",1,"max_level",1,
                "min_cost",NexusJson.object("base",1,"per_level_above_first",0),"max_cost",NexusJson.object("base",30,"per_level_above_first",0),"anvil_cost",1,"slots",NexusJson.array("mainhand"),
                "effects",NexusJson.object("minecraft:projectile_count",NexusJson.array(NexusJson.object("effect",NexusJson.object("type","minecraft:add","value",2)))));
        var enchantment=batch.edit(Registries.ENCHANTMENT).register(ResourceKey.create(Registries.ENCHANTMENT,id),Enchantment.DIRECT_CODEC.parse(batch.ops(),value).getOrThrow(),RegistrationInfo.BUILT_IN);batch.finish();
        var generated=Items.CROSSBOW.getDefaultInstance();generated.enchant(enchantment,1);var generatedRows=load(level,shooter,generated);
        require(generatedRows.size()==3&&!ArtifactExtraProjectiles.markedAmmunition(generatedRows.getFirst())&&generatedRows.subList(1,3).stream().allMatch(ArtifactExtraProjectiles::markedAmmunition),"actual generated Nexus projectile_count effect marks its native extras");
        shootAndPersist(level,shooter,generated,2,checks);
        checks.add("Projectile duplication creation: native crossbow draw distinguishes vanilla-only and Machinegun-only from real artifact proc and generated Nexus count; primary remains ordinary");
    }
    private static List<ItemStack> load(ServerLevel level,ServerPlayer shooter,ItemStack crossbow){
        shooter.stopUsingItem();shooter.getInventory().clearContent();shooter.setItemInHand(InteractionHand.MAIN_HAND,crossbow);shooter.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.ARROW,10));
        crossbow.use(level,shooter,InteractionHand.MAIN_HAND);
        crossbow.getItem().onUseTick(level,shooter,crossbow,crossbow.getUseDuration(shooter)-CrossbowItem.getChargeDuration(crossbow,shooter));
        return crossbow.getOrDefault(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.EMPTY).itemCopies().toList();
    }
    private static void shootAndPersist(ServerLevel level,ServerPlayer shooter,ItemStack weapon,int expected,List<String> checks){
        var ops=level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var restored=ItemStack.CODEC.parse(ops,ItemStack.CODEC.encodeStart(ops,weapon).getOrThrow()).getOrThrow();
        require(restored.get(DataComponents.CHARGED_PROJECTILES).itemCopies().filter(ArtifactExtraProjectiles::markedAmmunition).count()==expected,"loaded extra-ammunition marker must survive native crossbow item NBT");
        shooter.stopUsingItem();shooter.setItemInHand(InteractionHand.MAIN_HAND,restored);restored.use(level,shooter,InteractionHand.MAIN_HAND);
        var arrows=projectiles(level,shooter);require(arrows.size()==expected+1&&arrows.stream().filter(p->p.entityTags().contains(ArtifactExtraProjectiles.TAG)).count()==expected,"actual crossbow creation transfers marker to exactly native extra projectile entities");
        for(var projectile:arrows){
            require(projectile instanceof AbstractArrow,"native arrow ammunition must create arrows");var arrow=(AbstractArrow)projectile;
            require(!ArtifactExtraProjectiles.markedAmmunition(arrow.getPickupItemStackOrigin()),"recovered native arrow must never retain reusable extra-ammunition marker");
            var output=TagValueOutput.createWithContext(ProblemReporter.DISCARDING,level.registryAccess());projectile.saveWithoutId(output);
            var copy=EntityTypes.ARROW.create(level,EntitySpawnReason.LOAD);require(copy!=null,"arrow native reload");
            try{copy.load(TagValueInput.create(ProblemReporter.DISCARDING,level.registryAccess(),output.buildResult()));
                require(copy.entityTags().contains(ArtifactExtraProjectiles.TAG)==projectile.entityTags().contains(ArtifactExtraProjectiles.TAG),"native entity save/load must preserve exact duplicate marker");
                require(!ArtifactExtraProjectiles.markedAmmunition(copy.getPickupItemStackOrigin()),"reloaded arrow pickup must remain clean");
            }finally{copy.discard();projectile.discard();}
        }
        checks.add("Projectile duplication persistence: native loaded crossbow NBT, actual native arrow creation and arrow NBT conserve marker; ordinary and restored pickup stacks contain no reusable exception");
    }
    private static List<Projectile> projectiles(ServerLevel level,LivingEntity owner){return level.getEntitiesOfClass(Projectile.class,new AABB(0,145,0,16,180,16),p->p.getOwner()==owner);}
    private static ItemStack multishotArtifact(){
        var stack=ArtifactItems.create(4,2381);CustomData.update(DataComponents.CUSTOM_DATA,stack,root->{var tag=root.getCompoundOrEmpty("gv2_passive_artifact").copy();
            tag.putInt("substats",2);for(int i=0;i<3;i++){tag.putString("stat_"+i,i==0?"multishot":i==1?"max_health":"protection");tag.putDouble("base_"+i,i==0?1000000:0);tag.putBoolean("relative_"+i,false);}root.put("gv2_passive_artifact",tag);});ArtifactItems.refresh(stack);return stack;
    }
    private static final class NativeArrow extends Arrow {
        NativeArrow(ServerLevel level,LivingEntity owner){super(level,owner,Items.ARROW.getDefaultInstance(),Items.BOW.getDefaultInstance());setDeltaMovement(0,0,1);setBaseDamage(4);}
        void impact(Entity victim){super.onHitEntity(new EntityHitResult(victim));}
    }
    private static boolean close(float a,float b){return Math.abs(a-b)<.001f;}
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
}
