package dev.govnoshevanie2;

import com.google.gson.*;
import java.util.*;
import static dev.govnoshevanie2.NexusJson.*;

/** Small seed-stable action catalogue stored with each world's other definitions. */
final class NexusRewardDefinitions {
    record Action(NexusItemActions.Generated binding,JsonObject program,String item){}
    private NexusRewardDefinitions(){}
    static List<Action> actions(NexusProfile profile){
        var r=new SplittableRandom(profile.seed()^0x4e585f414354494fL);
        String[] use={"heal","self_buff","totem","blink","extinguish","frostpath","harvest"};
        String[] attack={"poison","shove","slow","weakness","flash","fire","fangs"};
        String[] items={"minecraft:amethyst_shard","minecraft:echo_shard","minecraft:prismarine_shard","minecraft:quartz"};
        var actions=new ArrayList<Action>();int count=r.nextInt(3,6);
        for(int i=0;i<count;i++){
            var trigger=i%2==0?NexusItemActions.Trigger.USE:NexusItemActions.Trigger.ATTACK;
            var kinds=trigger==NexusItemActions.Trigger.USE?use:attack;
            var operations=new JsonArray();int n=r.nextInt(1,4);
            for(int j=0;j<n;j++)operations.add(object("kind",kinds[r.nextInt(kinds.length)],"power",r.nextDouble(1,9),"duration",r.nextInt(40,161)));
            if(r.nextBoolean())operations.add(object("kind","rings","power",r.nextDouble(1,4),"duration",40));
            actions.add(new Action(NexusItemActions.generated(profile,i,trigger,r.nextInt(80,301)),
                object("chance",1,"operations",operations),items[r.nextInt(items.length)]));
        }
        return List.copyOf(actions);
    }
    static void generate(NexusCompiler compiler,NexusProfile profile){
        for(var action:actions(profile)){
            compiler.program(action.binding.programId(),action.program);
            compiler.actionDefinition(action.binding.savedDefinition());
        }
    }
    static void decorateChest(NexusProfile profile,JsonObject table){
        var wrapper=new JsonArray();wrapper.add(object("registry","minecraft:loot_table","id",profile.key("loot/0").toString(),"value",table));
        decorate(profile,wrapper);
    }
    static void decorateChest(NexusProfile profile,JsonObject table,JsonArray savedDefinitions){
        NexusArtifacts.migrateEnchantLootTable(table,savedDefinitions);
        decorateChest(profile,table);
    }
    /** Keeps terrain/registry identifiers intact and upgrades unopened saved loot tables. */
    static boolean migrate(NexusProfile profile,JsonArray definitions){
        int before=definitions.hashCode();var ids=new HashSet<String>();
        for(var definition:definitions)ids.add(definition.getAsJsonObject().get("id").getAsString());
        for(var action:actions(profile)){
            if(ids.add(action.binding.programId().toString()))definitions.add(object("registry","govnoshevanie2:enchantment_program","id",action.binding.programId().toString(),"value",action.program));
            if(ids.add(action.binding.actionId().toString()))definitions.add(action.binding.savedDefinition());
        }
        decorate(profile,definitions);
        return before!=definitions.hashCode();
    }
    private static void decorate(NexusProfile profile,JsonArray definitions){
        NexusArtifacts.migrateEnchantLoot(definitions);
        for(var action:actions(profile)){
            var b=action.binding;
            NexusItemActions.migrateSavedLoot(definitions,action.item,b.actionId(),b.programId(),b.trigger(),b.cooldownTicks(),
                NexusArtifacts.forProgram(NexusPrograms.decode(action.program),1),NexusPrograms.decode(action.program));
        }
    }
}
