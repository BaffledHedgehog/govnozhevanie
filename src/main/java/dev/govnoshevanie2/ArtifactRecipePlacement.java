package dev.govnoshevanie2;

/** Scope native inventory selection to the recipe currently being placed. */
public final class ArtifactRecipePlacement {
    public static final ThreadLocal<Boolean> ACTIVE = new ThreadLocal<>();
    private ArtifactRecipePlacement() {}
    public static boolean active() { return Boolean.TRUE.equals(ACTIVE.get()); }
}
