package dev.govnoshevanie2;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;

/** One white-named stat row; rarity colors apply only to its normalized bonus values. */
final class ArtifactStatLore {
    static final String PREFIX = "artifact.effect."; // Shipped legacy keys remain valid.
    private ArtifactStatLore() {}

    /** Invert the generation scale: the same underlying roll strength has the same color for every stat. */
    static double strength(String id,double value,boolean relative){
        var stat=ArtifactStats.find(id);if(stat==null||!(value>0))return 0;
        double unit=stat.rolledBase(1,relative);if(!(unit>0))return 0;
        double ratio=value/unit;
        return Math.min(Double.MAX_VALUE,ratio*ratio);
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
