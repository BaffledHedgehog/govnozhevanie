package dev.govnoshevanie2;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.damagesource.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;

/** Only carried bag contents enter this cache. All work is bounded per player/action. */
public final class ArtifactPassives {
    private static final Map<String,Holder<Attribute>> CUSTOM = new LinkedHashMap<>();
    public static void registerAttributes() {
        if (!CUSTOM.isEmpty()) return;
        for (var stat : ArtifactStats.catalog()) {
            if (BuiltInRegistries.ATTRIBUTE.get(Identifier.withDefaultNamespace(nativeId(stat.id()))).isPresent()) continue;
            CUSTOM.put(stat.id(), Content.attribute("artifact_"+stat.id(),
                    new RangedAttribute(stat.key(),0,0,Double.MAX_VALUE)));
        }
    }
    public static Collection<Holder<Attribute>> customAttributes() {
        return CUSTOM.values();
    }
    /** Bag ratings are not part of the generic native-attribute item draw. */
    public static boolean isBagAttribute(Holder<Attribute> attribute) {
        var key=attribute.unwrapKey();if(key.isEmpty())return false;
        var id=key.get().identifier();
        return id.getNamespace().equals(Govnoshevanie2.ID)&&id.getPath().startsWith("artifact_");
    }
    private static String nativeId(String id) {
        return switch(id) {
            case "fall_damage_reduction" -> "fall_damage_multiplier";
            case "burning_time_reduction" -> "burning_time";
            case "gravity_reduction" -> "gravity";
            default -> id;
        };
    }
    public static boolean relativeUsefulAlone(String id) {
        if(id.equals("critical_bonus"))return true;
        return BuiltInRegistries.ATTRIBUTE.get(Identifier.withDefaultNamespace(nativeId(id)))
                .map(holder->holder.value().getDefaultValue()>0).orElse(false);
    }
    private static final Map<ServerPlayer, State> ACTIVE = new IdentityHashMap<>();
    private static final class State {
        Map<String,Double> values = Map.of();
        double foodCredit, mendCredit;
        boolean mining;
        int cursor;
        VeinTask vein;
        BlockPos breakingPos;
        ItemStack breakingTool;
        boolean breakingBareHand;
    }
    private record VeinCell(int x0,int y0,int z0,int x1,int y1,int z1,long distance) {
        static VeinCell of(BlockPos center,int x0,int y0,int z0,int x1,int y1,int z1){
            long dx=Math.max(x0-center.getX(),Math.max(0,center.getX()-x1));
            long dy=Math.max(y0-center.getY(),Math.max(0,center.getY()-y1));
            long dz=Math.max(z0-center.getZ(),Math.max(0,center.getZ()-z1));
            return new VeinCell(x0,y0,z0,x1,y1,z1,dx*dx+dy*dy+dz*dz);
        }
        boolean leaf(){return x0==x1&&y0==y1&&z0==z1;}
    }
    private static final class VeinTask {
        final BlockPos center;
        final BlockState original;
        final net.minecraft.server.level.ServerLevel level;
        ItemStack tool;
        final boolean bareHand;
        final PriorityQueue<VeinCell> cells=new PriorityQueue<>(Comparator.comparingLong(VeinCell::distance)
                .thenComparingInt(VeinCell::x0).thenComparingInt(VeinCell::y0).thenComparingInt(VeinCell::z0));
        long remaining;
        int ring,ringStep,section;
        boolean ringLoaded,discovering=true;
        net.minecraft.world.level.chunk.LevelChunk inspecting;
        VeinTask(ServerPlayer player,BlockPos center,BlockState original,long count,ItemStack tool,boolean bareHand) {
            this.center=center.immutable();this.original=original;this.level=player.level();this.tool=tool;this.bareHand=bareHand;this.remaining=count;
        }
        boolean sameTool(ServerPlayer player) {
            var held=player.getMainHandItem();
            if(bareHand)return held.isEmpty();
            if(held.isEmpty()||!ItemStack.isSameItemSameComponents(held,tool))return false;
            tool=held; // Equivalent native stack replacements must not cancel an in-flight wave.
            return true;
        }
        long undiscoveredDistance(){
            if(!discovering)return Long.MAX_VALUE;
            if(ring==0)return 0;
            int cx=center.getX()>>4,cz=center.getZ()>>4;
            long near=Math.min(Math.min(((long)cx+ring)*16-center.getX(),center.getX()-(((long)cx-ring)*16+15)),
                    Math.min(((long)cz+ring)*16-center.getZ(),center.getZ()-(((long)cz-ring)*16+15)));
            return near*near;
        }
        /** One chunk lookup OR one native section-palette check per unit of the shared scan budget. */
        void discover(){
            if(inspecting!=null){
                if(level.getChunkSource().getChunkNow(inspecting.getPos().x(),inspecting.getPos().z())!=inspecting){inspecting=null;return;}
                if(section<inspecting.getSections().length){
                    int index=section++;var part=inspecting.getSections()[index];
                    if(!part.hasOnlyAir()&&part.maybeHas(state->state.is(original.getBlock()))){
                        int x=inspecting.getPos().getMinBlockX(),z=inspecting.getPos().getMinBlockZ();
                        int y=level.getSectionYFromSectionIndex(index)<<4;
                        cells.add(VeinCell.of(center,x,y,z,x+15,y+15,z+15));
                    }
                    return;
                }
                inspecting=null;
            }
            int size=ring==0?1:8*ring;
            if(ringStep==size){
                if(ring>0&&!ringLoaded){discovering=false;return;}
                ring++;ringStep=0;ringLoaded=false;
            }
            int dx=0,dz=0;
            if(ring>0){int side=2*ring,edge=ringStep/side,step=ringStep%side;
                switch(edge){case 0->{dx=-ring+step;dz=-ring;}case 1->{dx=ring;dz=-ring+step;}
                    case 2->{dx=ring-step;dz=ring;}default->{dx=-ring;dz=ring-step;}}
            }
            ringStep++;
            inspecting=level.getChunkSource().getChunkNow((center.getX()>>4)+dx,(center.getZ()>>4)+dz);
            if(inspecting!=null){ringLoaded=true;section=0;}
        }
        void split(VeinCell cell){
            int dx=cell.x1-cell.x0,dy=cell.y1-cell.y0,dz=cell.z1-cell.z0;
            if(dx>=dy&&dx>=dz){int middle=cell.x0+dx/2;
                cells.add(VeinCell.of(center,cell.x0,cell.y0,cell.z0,middle,cell.y1,cell.z1));
                cells.add(VeinCell.of(center,middle+1,cell.y0,cell.z0,cell.x1,cell.y1,cell.z1));
            }else if(dy>=dz){int middle=cell.y0+dy/2;
                cells.add(VeinCell.of(center,cell.x0,cell.y0,cell.z0,cell.x1,middle,cell.z1));
                cells.add(VeinCell.of(center,cell.x0,middle+1,cell.z0,cell.x1,cell.y1,cell.z1));
            }else{int middle=cell.z0+dz/2;
                cells.add(VeinCell.of(center,cell.x0,cell.y0,cell.z0,cell.x1,cell.y1,middle));
                cells.add(VeinCell.of(center,cell.x0,cell.y0,middle+1,cell.x1,cell.y1,cell.z1));
            }
        }
        boolean finished(){return !discovering&&cells.isEmpty();}
    }
    private ArtifactPassives() {}
    public static void initialize() {
        ServerLifecycleEvents.SERVER_STARTING.register(ArtifactEnchanting::starting);
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((victim,source)->{
            ArtifactAbilityPassives.killed(victim,source);
            if(victim instanceof ServerPlayer player)refresh(player,List.of(),false);
        });
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer,newPlayer,alive)->{
            ACTIVE.remove(oldPlayer);ArtifactEnchanting.forget(oldPlayer);ArtifactAbilityPassives.forget(oldPlayer);
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> { ACTIVE.remove(handler.player);ArtifactEnchanting.forget(handler.player);ArtifactAbilityPassives.forget(handler.player); });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> { for(var player:ACTIVE.keySet())ArtifactAbilityPassives.forget(player);ArtifactEnchanting.clear();ACTIVE.clear(); });
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, block, entity) -> {
            State state=player instanceof ServerPlayer serverPlayer?ACTIVE.get(serverPlayer):null;
            if(state!=null&&!state.mining&&!player.isCreative()&&value(player,"vein_blocks")>0) {
                state.breakingPos=pos.immutable();state.breakingTool=player.getMainHandItem();
                state.breakingBareHand=state.breakingTool.isEmpty();
            }
            return true;
        });
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, entity) -> {
            if (player instanceof ServerPlayer serverPlayer) vein(serverPlayer, pos, state);
        });
    }
    public static double value(LivingEntity entity, String id) {
        State state = entity instanceof ServerPlayer player ? ACTIVE.get(player) : null;
        var attribute = CUSTOM.get(id);
        if (attribute != null && entity.getAttribute(attribute) != null) return finite(entity.getAttributeValue(attribute));
        if (state == null) return 0;
        return state.values.getOrDefault(id, 0d)+state.values.getOrDefault(id+"%",0d);
    }
    public static void refresh(ServerPlayer player, List<ItemStack> artifacts, boolean bagPresent) {
        ArtifactEnchanting.refresh(player);
        ArtifactAbilityPassives.track(player);
        Map<String,Double> sum = new HashMap<>();
        if (bagPresent) for (ItemStack stack : artifacts) for (var entry : ArtifactItems.bonuses(stack).entrySet()) {
            if (ArtifactStats.find(entry.getKey()) != null && Double.isFinite(entry.getValue()) && entry.getValue() > 0)
                sum.merge(entry.getKey(), entry.getValue(), (a,b) -> finite(a+b));
        }
        State state = ACTIVE.get(player);
        if (state != null && state.values.equals(sum)) return;
        if (state == null && sum.isEmpty()) return;
        if (state == null) { state = new State(); ACTIVE.put(player,state); }
        var speed=player.getAttribute(Attributes.MOVEMENT_SPEED);
        if(speed!=null)speed.removeModifier(Govnoshevanie2.id("artifact/passive/soul_speed_active"));
        state.values = Map.copyOf(sum);
        for (var stat : ArtifactStats.catalog()) {
            var holder = Optional.ofNullable(CUSTOM.get(stat.id())).or(() ->
                    BuiltInRegistries.ATTRIBUTE.get(Identifier.withDefaultNamespace(nativeId(stat.id()))).map(h -> (Holder<Attribute>)h));
            if (holder.isEmpty()) continue;
            var instance = player.getAttribute(holder.get());
            if (instance == null) continue;
            var modifierId = Govnoshevanie2.id("artifact/passive/" + stat.id());
            instance.removeModifier(modifierId);
            double amount = sum.getOrDefault(stat.id(),0d);
            boolean reduction = !CUSTOM.containsKey(stat.id()) && stat.id().endsWith("_reduction");
            if (reduction) amount = -amount;
            if (amount > 0 || reduction && amount < 0) instance.addTransientModifier(new AttributeModifier(modifierId, amount,
                AttributeModifier.Operation.ADD_VALUE));
            var relativeId=Govnoshevanie2.id("artifact/passive/"+stat.id()+"/percent");
            instance.removeModifier(relativeId);
            double relative=sum.getOrDefault(stat.id()+"%",0d);
            if(relative>0)instance.addTransientModifier(new AttributeModifier(relativeId,reduction?-Math.min(1,relative):relative,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        if (sum.isEmpty()) {ACTIVE.remove(player);ArtifactAbilityPassives.forget(player);}
        if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
        ArtifactEnchanting.refresh(player);
    }
    public static double finite(double n) { return Double.isFinite(n) ? Math.max(0,n) : Double.MAX_VALUE; }
    /** Odds become probabilities with diminishing returns, with no value cap. */
    public static double probability(double odds) { return odds > 0 ? 1 - 1 / (1 + odds) : 0; }
    public static float number(double n) { return (float)Math.min(Float.MAX_VALUE, finite(n)); }
    public static int fractional(ServerPlayer player, double levels) {
        if (levels >= Integer.MAX_VALUE - 1) return Integer.MAX_VALUE - 1;
        int whole = (int)levels;
        return whole + (player.getRandom().nextDouble() < levels-whole ? 1 : 0);
    }
    public static void tick(ServerPlayer player) {
        ArtifactEnchanting.refresh(player);
        State state = ACTIVE.get(player);
        if (state == null || !player.isAlive() || player.isSpectator()) return;
        mineQueued(player,state);
        if(player.tickCount%5==0) {
            double soul=value(player,"soul_speed");
            var speed=player.getAttribute(Attributes.MOVEMENT_SPEED);
            var id=Govnoshevanie2.id("artifact/passive/soul_speed_active");
            boolean ground=soul>0 && player.level().hasChunkAt(player.blockPosition().below())
                    && player.level().getBlockState(player.blockPosition().below()).is(net.minecraft.tags.BlockTags.SOUL_SPEED_BLOCKS);
            double amount=ground?soul:0;
            var old=speed==null?null:speed.getModifier(id);
            if(speed!=null && (old==null?amount>0:old.amount()!=amount)) {
                speed.removeModifier(id);
                if(amount>0)speed.addTransientModifier(new AttributeModifier(id,amount,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
        }
        if (player.tickCount % 20 == 0) {
            player.heal(number(value(player,"regeneration")));
            state.foodCredit += value(player,"food_regeneration");
            if (state.foodCredit >= 1) {
                int food = (int)Math.min(20,state.foodCredit);
                player.getFoodData().setFoodLevel(Math.min(20,player.getFoodData().getFoodLevel()+food));
                state.foodCredit -= Math.floor(state.foodCredit);
            }
            var food = player.getFoodData();
            food.setSaturation(Math.min(food.getFoodLevel(),food.getSaturationLevel()+number(value(player,"saturation_regeneration"))));
        }
        ArtifactAbilityPassives.tick(player);
    }
    public static float damage(LivingEntity victim, DamageSource source, float damage) {
        if (damage <= 0) return damage;
        double result = damage;
        boolean melee = source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO) || source.is(DamageTypes.SPEAR);
        if (melee && source.getEntity() instanceof ServerPlayer attacker) {
            ItemStack held = attacker.getMainHandItem();
            String type = held.isEmpty() ? "barehand_damage" : held.is(ItemTags.AXES) ? "axe_damage" : held.is(ItemTags.SWORDS) ? "sword_damage" : "";
            result *= 1 + value(attacker,type);
            if(victim.typeHolder().is(net.minecraft.tags.EntityTypeTags.SENSITIVE_TO_SMITE))result*=1+value(attacker,"undead_damage");
            if(victim.typeHolder().is(net.minecraft.tags.EntityTypeTags.SENSITIVE_TO_BANE_OF_ARTHROPODS))result*=1+value(attacker,"arthropod_damage");
            if(victim.typeHolder().is(net.minecraft.tags.EntityTypeTags.SENSITIVE_TO_IMPALING))result*=1+value(attacker,"aquatic_damage");
            if(held.is(net.minecraft.world.item.Items.MACE))result+=Math.max(0,attacker.fallDistance-1.5)*value(attacker,"mace_density");
        }
        result=ArtifactAbilityPassives.outgoing(victim,source,result);
        if(source.getEntity() instanceof ServerPlayer attacker && (melee || source.is(DamageTypeTags.IS_PROJECTILE)||source.getDirectEntity() instanceof Projectile)
                && attacker.getRandom().nextDouble()<probability(value(attacker,"critical_chance")))
            result=ArtifactCombat.criticalDamage(result,attacker.getAttribute(CUSTOM.get("critical_bonus")));
        return ArtifactCombat.applies(victim,source)?number(result):protect(victim,source,number(result));
    }
    public static float protect(LivingEntity victim,DamageSource source,float result) {
        boolean melee = source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypes.MOB_ATTACK)
                || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO) || source.is(DamageTypes.SPEAR);
        double protection = value(victim,"protection");
        if (melee) protection += value(victim,"melee_protection");
        if (source.is(DamageTypeTags.IS_PROJECTILE)) protection += value(victim,"projectile_protection");
        if (source.is(DamageTypeTags.IS_FIRE)) protection += value(victim,"fire_protection");
        if (source.is(DamageTypeTags.IS_EXPLOSION)) protection += value(victim,"explosion_protection");
        if (source.is(DamageTypes.FELL_OUT_OF_WORLD)) protection += value(victim,"void_protection");
        if (ElectricDamage.isElectric(source)) protection += value(victim,"electric_protection");
        if (source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC) || source.is(DamageTypes.WITHER)) protection += value(victim,"magic_protection");
        return number(result / (1 + protection));
    }
    public static void dealt(LivingEntity victim, DamageSource source, float healthBefore) {
        if(victim.getHealth()>=healthBefore)return;
        ArtifactAbilityPassives.dealt(victim,source);
        if (source.getEntity() instanceof ServerPlayer player && player != victim) {
            player.heal(number((healthBefore-victim.getHealth()) * probability(value(player,"lifesteal"))));
            if(source.getDirectEntity()==player && value(player,"melee_fire")>0)victim.igniteForSeconds(number(value(player,"melee_fire")));
        }
        if(victim instanceof ServerPlayer player && !source.is(DamageTypes.THORNS) && source.getEntity() instanceof LivingEntity attacker && attacker!=victim && value(player,"thorns")>0)
            attacker.hurtServer(player.level(),player.damageSources().thorns(player),number(value(player,"thorns")));
    }
    public static void launch(Projectile projectile) {
        if (!(projectile.getOwner() instanceof ServerPlayer player)) return;
        double speed = value(player,"thrown_speed");
        if (speed > 0) projectile.setDeltaMovement(projectile.getDeltaMovement().scale(Math.min(1+speed,Float.MAX_VALUE)));
    }
    /** Queue a count of matching neighbors, visited in increasing spherical distance. */
    private static void vein(ServerPlayer player, BlockPos center, BlockState original) {
        State state = ACTIVE.get(player);
        if (state == null || state.mining || player.isCreative() || value(player,"vein_blocks") <= 0) return;
        // Capture before native wear: a broken pick must not become a new bare-hand batch.
        boolean captured=center.equals(state.breakingPos)&&state.breakingTool!=null;
        var tool=captured?state.breakingTool:player.getMainHandItem();
        boolean bareHand=captured?state.breakingBareHand:tool.isEmpty();
        state.breakingPos=null;state.breakingTool=null;
        if(original.getDestroySpeed(player.level(),center)<0)return;
        long count=veinCount(value(player,"vein_blocks"),player.getRandom().nextDouble());
        if(count>0)state.vein=new VeinTask(player,center,original,count,tool,bareHand);
    }
    static long veinCount(double value,double random){
        if(!(value>0))return 0;
        if(value>=Long.MAX_VALUE)return Long.MAX_VALUE;
        long whole=(long)value;return whole+(random<value-whole?1:0);
    }
    static boolean veinPending(ServerPlayer player){var state=ACTIVE.get(player);return state!=null&&state.vein!=null;}
    private static void mineQueued(ServerPlayer player,State state) {
        VeinTask task=state.vein;
        if(task==null)return;
        if(player.level()!=task.level || !task.sameTool(player)) {state.vein=null;return;}
        int broken=0;
        state.mining = true;
        try {
            for (int i=0;i<256 && broken<32 && task.remaining>0 && !task.finished() && task.sameTool(player);i++) {
                if(task.discovering&&(task.cells.isEmpty()||task.cells.peek().distance()>=task.undiscoveredDistance())){task.discover();continue;}
                var cell=task.cells.poll();if(cell==null)break;
                if(!cell.leaf()){task.split(cell);continue;}
                BlockPos pos=new BlockPos(cell.x0(),cell.y0(),cell.z0());
                if(pos.equals(task.center)||player.level().getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null)continue;
                var target=player.level().getBlockState(pos);
                if (target.is(task.original.getBlock()) && target.getDestroySpeed(player.level(),pos)>=0 && player.gameMode.destroyBlock(pos)) {broken++;task.remaining--;}
            }
        } finally { state.mining=false; }
        if(task.remaining<=0 || task.finished() || !task.sameTool(player))state.vein=null;
    }
    private static void freeze(ServerPlayer player,State state) {
        double strength=value(player,"frost_walker");
        int radius=(int)Math.min(8,2+Math.sqrt(strength));
        BlockPos center=player.blockPosition().below();
        int side=2*radius+1,volume=side*side;
        for(int i=0;i<Math.min(32,volume);i++) {
            int index=Math.floorMod(state.cursor++,volume),dx=index%side-radius,dz=index/side-radius;
            if(dx*dx+dz*dz>radius*radius || player.getRandom().nextDouble()>=probability(strength))continue;
            BlockPos pos=center.offset(dx,0,dz);
            if(!player.level().hasChunkAt(pos) || !player.level().hasChunkAt(pos.above()) || !player.mayUseItemAt(pos,net.minecraft.core.Direction.UP,player.getMainHandItem()))continue;
            var water=player.level().getBlockState(pos);
            if(water.is(Blocks.WATER) && water.getFluidState().isSource() && player.level().getBlockState(pos.above()).isAir()) {
                player.level().setBlockAndUpdate(pos,Blocks.FROSTED_ICE.defaultBlockState());
                player.level().scheduleTick(pos,Blocks.FROSTED_ICE,60+player.getRandom().nextInt(61));
            }
        }
    }
    /** Repairs otherwise unenchanted carried tools from XP left after native Mending. */
    public static int mend(ServerPlayer player,int xp) {
        State state=ACTIVE.get(player);
        double rate=value(player,"mending");
        if(state==null || rate<=0 || xp<=0)return xp;
        for(int i=0;i<player.getInventory().getContainerSize() && xp>0;i++) {
            var stack=player.getInventory().getItem(i);
            if(!stack.isDamaged() || ArtifactItems.isArtifact(stack))continue;
            int spent=(int)Math.min(xp,Math.ceil(Math.max(0,stack.getDamageValue()-state.mendCredit)/rate));
            state.mendCredit=finite(state.mendCredit+spent*rate);
            int repair=(int)Math.min(stack.getDamageValue(),Math.floor(state.mendCredit));
            stack.setDamageValue(stack.getDamageValue()-repair);
            state.mendCredit-=repair;
            xp-=spent;
        }
        return xp;
    }
}
