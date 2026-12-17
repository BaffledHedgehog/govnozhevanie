package dev.govnoshevanie2;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import java.util.UUID;
import java.util.function.Function;

/** Owner-scoped furnace ratings; no machine, player-inventory or chunk scans. */
public final class ArtifactSmelting {
    public record Ratings(double output,double experience,double speed){
        public Ratings { output=finite(output);experience=finite(experience);speed=finite(speed); }
        private static double finite(double n){return Double.isNaN(n)?0:Math.max(0,Math.min(Double.MAX_VALUE,n));}
        public static final Ratings ZERO=new Ratings(0,0,0);
        public Ratings add(Ratings other){return new Ratings(output+other.output,experience+other.experience,speed+other.speed);}
    }
    public interface Access {
        UUID gv2$smeltingOwner();
        void gv2$bindSmelting(UUID owner);
        void gv2$refreshSmeltingSpeed();
        void gv2$smeltingBurn(net.minecraft.world.item.ItemStack result,float recipeExperience);
        double gv2$pendingSmeltingExperience();
    }
    private static final java.util.List<net.minecraft.world.entity.EquipmentSlot> EQUIPMENT=java.util.List.of(net.minecraft.world.entity.EquipmentSlot.MAINHAND,net.minecraft.world.entity.EquipmentSlot.OFFHAND,net.minecraft.world.entity.EquipmentSlot.HEAD,net.minecraft.world.entity.EquipmentSlot.CHEST,net.minecraft.world.entity.EquipmentSlot.LEGS,net.minecraft.world.entity.EquipmentSlot.FEET);
    private static Function<ServerPlayer,Ratings> relics=ArtifactSmelting::equipmentRelics;
    private record Cached(long tick,Ratings ratings){}
    private static final java.util.Map<ServerPlayer,Cached> CACHE=new java.util.WeakHashMap<>();
    public static void invalidate(ServerPlayer player){CACHE.remove(player);}
    public static Ratings equipmentRelics(ServerPlayer player){
        double output=0,experience=0,speed=0;
        for(var slot:EQUIPMENT){
            var stack=player.getItemBySlot(slot);var ability=stack.get(Content.NEXUS_ABILITY);
            if(ability==null||!ability.trigger().equals("smelt")||!ability.conditions().equals(NexusAbility.Conditions.ALWAYS))continue;
            for(var effect:ability.effects()){
                double power=effect.action().parameters().power();
                switch(effect.action().kind().name()){
                    case "SMELT_OUTPUT" -> output+=power;
                    case "SMELT_EXPERIENCE" -> experience+=power;
                    case "SMELT_SPEED" -> speed+=power;
                    default -> {}
                }
            }
        }
        return new Ratings(output,experience,speed);
    }
    private static final ScopedValue<AbstractFurnaceBlockEntity> CURRENT=ScopedValue.newInstance();
    private ArtifactSmelting(){}
    /** Register a bounded held/equipped relic evaluator; ratings are read before cooking. */
    public static void registerRelicRatings(Function<ServerPlayer,Ratings> evaluator){relics=java.util.Objects.requireNonNull(evaluator);CACHE.clear();}
    public static Ratings ratings(AbstractFurnaceBlockEntity furnace){
        if(!(furnace.getLevel() instanceof net.minecraft.server.level.ServerLevel level))return Ratings.ZERO;
        var owner=((Access)furnace).gv2$smeltingOwner();
        var player=owner==null?null:level.getServer().getPlayerList().getPlayer(owner);
        if(player==null||!player.isAlive()||player.isSpectator())return Ratings.ZERO;
        long tick=level.getGameTime();var cached=CACHE.get(player);
        if(cached==null||cached.tick()!=tick){cached=new Cached(tick,new Ratings(ArtifactPassives.value(player,"smelting_output"),ArtifactPassives.value(player,"smelting_experience"),ArtifactPassives.value(player,"smelting_speed")).add(relics.apply(player)));CACHE.put(player,cached);}
        return cached.ratings();
    }
    public static void bind(AbstractFurnaceBlockEntity furnace,ServerPlayer player){
        ((ElapsedMachine)furnace).catchUpBeforeInteraction();
        ((Access)furnace).gv2$bindSmelting(player.getUUID());
        ((Access)furnace).gv2$refreshSmeltingSpeed();
    }
    public static void withFurnace(AbstractFurnaceBlockEntity furnace,Runnable action){
        ScopedValue.where(CURRENT,furnace).run(action);
    }
    public static AbstractFurnaceBlockEntity current(){return CURRENT.isBound()?CURRENT.get():null;}
    public static int cookTime(AbstractFurnaceBlockEntity furnace,int vanilla){return Math.max(1,(int)Math.ceil(vanilla/(1+Math.max(0,ratings(furnace).speed()))));}
}
