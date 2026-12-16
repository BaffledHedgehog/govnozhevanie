package dev.govnoshevanie2;

/** Entity limits and selection rates shared by managed ecology and opt-in spawners. */
public final class NexusEntitySpawnRules {
    private NexusEntitySpawnRules() {}
    public static boolean allowed(String id) {
        String p=id.substring(id.indexOf(':')+1);
        return !java.util.Set.of("player","player_corpse","fishing_bobber","command_block_minecart","mannequin","painting","cushion","leash_knot","ominous_item_spawner","block_display","item_display","text_display","interaction","marker").contains(p);
    }
    public static int cap(String id,boolean mob) {
        if(mob)return NexusEcologyRules.variantCap(id);
        id=id.substring(id.indexOf(':')+1);
        if(id.contains("spawner_minecart"))return 1;
        if(id.contains("minecart"))return 2;
        if(id.contains("boat")||id.contains("raft"))return 3;
        if(id.equals("item"))return 16;
        if(id.equals("experience_orb"))return 8;
        if(id.contains("frame"))return 2;
        if(id.contains("cloud")||id.equals("tnt"))return 4;
        return 12;
    }
    public static double chance(String id,boolean mob) {
        if(mob)return 1;
        id=id.substring(id.indexOf(':')+1);
        if(id.contains("spawner_minecart"))return .001;
        if(id.contains("minecart"))return .005;
        if(id.contains("chest_boat")||id.contains("chest_raft"))return .008;
        if(id.contains("boat")||id.contains("raft"))return .015;
        if(id.contains("frame"))return .002;
        if(id.equals("armor_stand"))return .01;
        if(id.equals("item"))return .02;
        if(id.equals("experience_orb"))return .015;
        if(id.equals("end_crystal"))return .01;
        return .12;
    }
    public static int lifetime(String id,boolean mob) {
        id=id.substring(id.indexOf(':')+1);
        if(mob||id.contains("boat")||id.contains("raft")||id.contains("minecart")||id.contains("frame")||id.equals("armor_stand")||id.equals("end_crystal"))return 0;
        return id.equals("item")?1200:id.equals("experience_orb")?600:400;
    }
}
