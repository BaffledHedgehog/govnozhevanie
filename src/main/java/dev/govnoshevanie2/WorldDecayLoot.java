package dev.govnoshevanie2;

/** Additional native pool rolls, scoped strictly to filling a block/entity container. */
public final class WorldDecayLoot {
    public static final ScopedValue<Integer> BONUS=ScopedValue.newInstance();
    public static final ScopedValue<Integer> TABLE_DEPTH=ScopedValue.newInstance();
    private WorldDecayLoot() {}
    public static int bonus(){return BONUS.isBound() && TABLE_DEPTH.isBound() && TABLE_DEPTH.get()==1?BONUS.get():0;}
}
