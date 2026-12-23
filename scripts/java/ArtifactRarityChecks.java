package dev.govnoshevanie2;

import java.util.function.BiConsumer;

/** Practical tooltip tiers: neither original item value nor tiny generation units select a color. */
final class ArtifactRarityChecks {
    static void run(BiConsumer<Boolean,String> require){
        require.accept(color("max_health",1,false)==0xAAAAAA,"one addedHP does not become a high-rarity bonus");
        require.accept(color("max_health",8,false)==0x55FF55,"eight addedHP reaches a practical green tier");
        require.accept(color("max_health",300,false)==0xFF5555,"exceptional300HP can still reach the red tier");
        require.accept(color("attack_speed",1.961,true)==0x5555FF,"reported196percent attack speed has a blue practical tier, independent of39600 item value");
        require.accept(color("multishot",1.651,false)==0xFFFFFF,"reported1.651 additional shots are white rather than automatically red");
        require.accept(color("protection",5.731,false)==0xAA00AA,"reported protection5.731 has a purple practical tier");
        require.accept(color("movement_speed",.5922,true)==0x55FF55,"reported59percent movement modifier has a green practical tier");
        for(var stat:ArtifactStats.catalog())for(boolean relative:new boolean[]{false,true}){
            double previous=0;
            for(double magnitude:new double[]{.001,.01,.1,1,10,100,1000,1e100}){
                double rating=ArtifactStatLore.strength(stat.id(),magnitude,relative);
                require.accept(Double.isFinite(rating)&&rating>previous,"practical artifact color scale is monotonic for "+stat.id()+" / relative="+relative);previous=rating;
            }
        }
    }
    private static int color(String id,double value,boolean relative){return ArtifactStatLore.bonus(id,value,relative).getStyle().getColor().getValue();}
}
