package dev.riftbound.gifthunt;

public enum Tier {
    COMMON("common"),
    RARE("rare"),
    LEGENDARY("legendary");

    public final String key;

    Tier(String key) {
        this.key = key;
    }

    public static Tier fromString(String s) {
        if (s == null) return null;
        for (Tier t : values()) {
            if (t.key.equalsIgnoreCase(s)) return t;
        }
        return null;
    }
}
