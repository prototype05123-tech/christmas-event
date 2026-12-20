package dev.riftbound.gifthunt;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

public final class TierInfo {
    public final Tier tier;
    public final String label;
    public final Material material;
    public final int points;
    public final String sound;
    public final float volume;
    public final float pitch;
    public final TextColor color;
    public final String headTexture;

    private TierInfo(Tier tier, String label, Material material, int points, String sound,
                     float volume, float pitch, TextColor color, String headTexture) {
        this.tier = tier;
        this.label = label;
        this.material = material;
        this.points = points;
        this.sound = sound;
        this.volume = volume;
        this.pitch = pitch;
        this.color = color;
        this.headTexture = headTexture;
    }

    public static TierInfo fromConfig(Tier t, ConfigurationSection s) {
        String defMat;
        String defColor;
        String defSound;
        int defPoints;
        switch (t) {
            case UNCOMMON -> {
                defMat = "GREEN_SHULKER_BOX";
                defColor = "#00AA00";
                defSound = "minecraft:block.note_block.chime";
                defPoints = 2;
            }
            case RARE -> {
                defMat = "BLUE_SHULKER_BOX";
                defColor = "#5555FF";
                defSound = "minecraft:entity.firework_rocket.twinkle";
                defPoints = 3;
            }
            default -> {
                defMat = "LIME_SHULKER_BOX";
                defColor = "#55FF55";
                defSound = "minecraft:block.note_block.bell";
                defPoints = 1;
            }
        }
        String matName = s != null ? s.getString("material", defMat) : defMat;
        Material m = Material.matchMaterial(matName);
        if (m == null) m = Material.matchMaterial(defMat);
        if (m == null) m = Material.CHEST;

        String colorName = s != null ? s.getString("color", defColor) : defColor;
        TextColor c = TextColor.fromHexString(colorName);
        if (c == null) c = NamedTextColor.WHITE;

        int points = s != null ? s.getInt("points", defPoints) : defPoints;
        String sound = s != null ? s.getString("sound", defSound) : defSound;
        float volume = s != null ? (float) s.getDouble("volume", 1.0) : 1.0f;
        float pitch = s != null ? (float) s.getDouble("pitch", 1.0) : 1.0f;

        String head = s != null ? s.getString("head-texture", "") : "";

        String key = t.key;
        String label = Character.toUpperCase(key.charAt(0)) + key.substring(1);
        return new TierInfo(t, label, m, points, sound, volume, pitch, c, head == null ? "" : head);
    }
}
