package dev.govnoshevanie2;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.*;
import java.util.List;

/** Native player bases, useful directions and the native tooltip's numeric precision. */
public final class NexusItemAttributeGenerator {
    private NexusItemAttributeGenerator() {}
    private static final List<Holder.Reference<Attribute>> CANDIDATES=BuiltInRegistries.ATTRIBUTE.listElements()
            .filter(holder->!ArtifactPassives.isBagAttribute(holder))
            .filter(holder->DefaultAttributes.getSupplier(EntityTypes.PLAYER).hasAttribute(holder))
            .filter(NexusItemAttributeGenerator::usefulForPlayer)
            .filter(holder->direction(holder)!=0).toList();
    /** Flight AI speed does not move survival players; an absorption cap grants no hearts. */
    static boolean usefulForPlayer(Holder<Attribute> attribute) {
        return !attribute.equals(Attributes.FLYING_SPEED) && !attribute.equals(Attributes.MAX_ABSORPTION);
    }
    public record Roll(Holder<Attribute> attribute,AttributeModifier modifier) {}
    public static double base(Holder<Attribute> attribute) {
        return DefaultAttributes.getSupplier(EntityTypes.PLAYER).getBaseValue(attribute);
    }
    private static int direction(Holder<Attribute> attribute) {
        var id=BuiltInRegistries.ATTRIBUTE.getKey(attribute.value());
        // Ambiguous changes such as size/gravity/camera are not authored as beneficial bonuses.
        if(NexusAbilityMetrics.attribute(id,1,AttributeModifier.Operation.ADD_VALUE)>0)return 1;
        if(NexusAbilityMetrics.attribute(id,-1,AttributeModifier.Operation.ADD_VALUE)>0)return -1;
        return 0;
    }
    public static Roll roll(RandomSource random,double strength) {
        var attribute=CANDIDATES.get(random.nextInt(CANDIDATES.size()));
        var id=BuiltInRegistries.ATTRIBUTE.getKey(attribute.value());
        double base=base(attribute);int direction=direction(attribute);
        boolean relative=base>0&&(base<1||id.getPath().equals("attack_speed")||direction<0);
        var operation=relative?(random.nextBoolean()?AttributeModifier.Operation.ADD_MULTIPLIED_BASE:
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL):AttributeModifier.Operation.ADD_VALUE;
        double quantum=relative?.01:switch(id.getPath()) {
            case "max_health","attack_damage","max_absorption"->.25;
            case "oxygen_bonus"->1;
            case "armor","armor_toughness","luck","mining_efficiency","safe_fall_distance",
                    "block_interaction_range","entity_interaction_range","step_height"->.1;
            default->.01;
        };
        double scale=relative?.1:.1*Math.max(1,base);
        double sampled=NexusRarity.sample(random::nextDouble,Math.min(Double.MAX_VALUE,scale*(1+strength)),4);
        double amount=direction*Math.max(quantum,Math.floor(sampled/quantum)*quantum);
        double desired=relative?base*(1+amount):base+amount;
        double bounded=attribute.value().sanitizeValue(desired);
        amount=relative?(bounded-base)/base:bounded-base;
        if(!Double.isFinite(amount)||amount==0)throw new IllegalStateException("No useful native attribute room for "+id);
        return new Roll(attribute,new AttributeModifier(Govnoshevanie2.id("artifact/"+
                Long.toUnsignedString(random.nextLong(),36)),amount,operation));
    }
}
