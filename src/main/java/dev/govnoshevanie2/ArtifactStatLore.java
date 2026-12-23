package dev.govnoshevanie2;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;

/** One white-named stat row; rarity colors apply only to its normalized bonus values. */
final class ArtifactStatLore {
    static final String PREFIX = "artifact.effect."; // Shipped legacy keys remain valid.
    private ArtifactStatLore() {}

    /** Practical bonus sizes, independent of the sampled value or generator's tiny coefficients. */
    static double strength(String id,double value,boolean relative){
        var stat=ArtifactStats.find(id);if(stat==null||!(value>0))return 0;
        double unit=relative?.25:switch(ArtifactStats.canonical(id)){
            case "max_health"->4;case "armor","attack_damage","critical_bonus"->2;
            case "armor_toughness","fortune","looting","enchantment_strength","potion_strength","multishot","extra_jumps","projectile_ricochets","ability_charges","mending"->1;
            case "attack_speed","step_height","block_interaction_range","entity_interaction_range","protection",
                    "void_protection","electric_protection","melee_protection","projectile_protection","fire_protection","explosion_protection","magic_protection"->.5;
            case "movement_speed"->.02;case "jump_strength"->.05;
            case "safe_fall_distance","oxygen_bonus","vein_blocks"->4;
            case "mining_efficiency","flame_duration","melee_fire","firework_duration"->5;
            case "pickup_radius","experience_pickup_radius","kill_absorption"->2;
            case "critical_chance","lifesteal","knockback_resistance","explosion_knockback_resistance"->.05;
            default->stat.percent()?.25:1;
        };
        return Math.min(Double.MAX_VALUE,value/unit);
    }
    static Component bonus(String id,double value,boolean relative){
        String sign=value==0?"":ArtifactStats.canonical(id).equals("harmful_duration_reduction")?"-":"+";
        String number=NexusRelicLore.n(value*(relative?100:1));
        String unit=relative?"%":ArtifactStats.canonical(id).equals("critical_bonus")?" HP":"";
        return Component.literal(sign+number+unit)
                .withStyle(NexusArtifacts.qualityColor(strength(id,value,relative))).withStyle(style->style.withItalic(false));
    }
    static Component row(String id,Double flat,Double relative){
        return row(id,flat,relative,false);
    }
    static Component row(String id,Double flat,Double relative,boolean main){
        var values=Component.empty();
        if(flat!=null)values.append(bonus(id,flat,false));
        if(relative!=null){if(flat!=null)values.append("; ");values.append(bonus(id,relative,true));}
        var translated=Component.translatable("artifact.stat."+ArtifactStats.canonical(id)).withStyle(ChatFormatting.WHITE).withStyle(style->style.withItalic(false));
        Component name=main?Component.literal("★ ").append(translated).withStyle(ChatFormatting.WHITE):translated;
        return Content.description("artifact.stat_line",name,values).copy().withStyle(ChatFormatting.WHITE);
    }
    static List<Component> describe(String id,double value,boolean relative){
        return List.of(row(id,relative?null:value,relative?value:null));
    }
}
