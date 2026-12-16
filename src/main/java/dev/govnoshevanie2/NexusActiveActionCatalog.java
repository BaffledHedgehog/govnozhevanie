package dev.govnoshevanie2;

import java.util.*;
import net.minecraft.resources.Identifier;

/** Authored payloads combined with five mechanically distinct delivery modes. */
public final class NexusActiveActionCatalog {
    private NexusActiveActionCatalog() {}
    public enum Payload {
        IMPACT, ARCANE, EMBER, FROST, THUNDER, VENOM, WITHER, RUPTURE,
        EXECUTION, LIFE_SIPHON, HUNGER_SIPHON, BOUNTY, GRAVITY, REPULSION, UPLIFT, DOWNDRAFT,
        DISARM, ARMOR_REND, MOMENTUM, SKY_BREAKER, IMMOLATION, SHATTER, PURGE, STASIS,
        MEND, REJUVENATE, BULWARK, HASTE, RESILIENCE, CLEANSE, RENEWAL, FEATHER,
        VEIL, VITALITY, FORTIFY, FURY, REFLECT, RECALL, PHASE_STEP, RESUPPLY
    }
    public enum Delivery { BOLT, NOVA, CONE, CHAIN, RUNE }
    public record Definition(Identifier id,Payload payload,Delivery delivery,boolean beneficial) {
        public String nameKey(){return "item.govnoshevanie2.nexus_active."+id.getPath().substring("active/".length())+".name";}
        public String descriptionKey(){return "item.govnoshevanie2.nexus_active."+id.getPath().substring("active/".length())+".description";}
    }
    private static final List<Definition> ALL;
    private static final Map<Identifier,Definition> BY_ID;
    static {
        var all=new ArrayList<Definition>();var index=new LinkedHashMap<Identifier,Definition>();
        for(var payload:Payload.values())for(var delivery:Delivery.values()){
            var id=Govnoshevanie2.id("active/"+payload.name().toLowerCase(Locale.ROOT)+"_"+delivery.name().toLowerCase(Locale.ROOT));
            var definition=new Definition(id,payload,delivery,payload.ordinal()>=Payload.MEND.ordinal());
            if(index.put(id,definition)!=null)throw new IllegalStateException("Duplicate active action "+id);
            all.add(definition);
        }
        if(all.size()!=200)throw new IllegalStateException("Expected 200 composed active actions");
        ALL=List.copyOf(all);BY_ID=Map.copyOf(index);
    }
    public static List<Definition> all(){return ALL;}
    public static Definition find(Identifier id){return BY_ID.get(id);}
}
