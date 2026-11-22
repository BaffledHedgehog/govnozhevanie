package dev.govnoshevanie2;

/** Decode old saved IDs into the new namespace without registering duplicate content. */
public final class LegacyNamespace {
    private static final String OLD_PREFIX = "serenoteny:";
    private LegacyNamespace() {}
    public static String upgrade(String id) {
        return id.startsWith(OLD_PREFIX) ? "govnoshevanie2:" + id.substring(OLD_PREFIX.length()) : id;
    }
}
