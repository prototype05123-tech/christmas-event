package dev.riftbound.gifthunt;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

/** The two locked event items: the jump feather and the player visibility toggle. */
public final class HuntItems {

    public static final String FEATHER = "feather";
    public static final String VISIBILITY = "visibility";

    private final GiftHuntPlugin plugin;
    private final NamespacedKey key;

    public HuntItems(GiftHuntPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "hunt_item");
    }

    public int featherSlot() {
        return clampSlot(plugin.getConfig().getInt("items.feather.slot", 5));
    }

    public int visibilitySlot() {
        return clampSlot(plugin.getConfig().getInt("items.visibility.slot", 9));
    }

    private int clampSlot(int oneBased) {
        return Math.max(1, Math.min(9, oneBased)) - 1;
    }

    public Material visibilityMaterial(boolean showing) {
        String name = plugin.getConfig().getString(
                showing ? "items.visibility.shown-material" : "items.visibility.hidden-material",
                showing ? "LIME_CONCRETE" : "RED_CONCRETE");
        Material m = Material.matchMaterial(name);
        if (m == null) m = showing ? Material.LIME_CONCRETE : Material.RED_CONCRETE;
        return m;
    }

    /** Returns "feather", "visibility" or null if the stack is not an event item. */
    public String typeOf(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    public ItemStack feather() {
        ItemStack it = new ItemStack(Material.FEATHER);
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text("Jump Feather", NamedTextColor.WHITE, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(
                Component.text("Right-click to double jump", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false)));
        m.getPersistentDataContainer().set(key, PersistentDataType.STRING, FEATHER);
        it.setItemMeta(m);
        return it;
    }

    public ItemStack visibility(boolean showing) {
        ItemStack it = new ItemStack(visibilityMaterial(showing));
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text(showing ? "Players: Visible" : "Players: Hidden",
                        showing ? NamedTextColor.GREEN : NamedTextColor.RED, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(
                Component.text("Right-click to " + (showing ? "hide" : "show") + " other players",
                        NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        m.getPersistentDataContainer().set(key, PersistentDataType.STRING, VISIBILITY);
        it.setItemMeta(m);
        return it;
    }

    /** Makes sure the player has exactly one of each item, in the right slot, and nowhere else. */
    public void ensure(Player p) {
        PlayerInventory inv = p.getInventory();
        int featherSlot = featherSlot();
        int visSlot = visibilitySlot();

        for (int i = 0; i < inv.getSize(); i++) {
            String t = typeOf(inv.getItem(i));
            if (t == null) continue;
            int want = FEATHER.equals(t) ? featherSlot : visSlot;
            if (i != want) inv.setItem(i, null);
        }
        if (typeOf(p.getItemOnCursor()) != null) p.setItemOnCursor(null);

        if (!FEATHER.equals(typeOf(inv.getItem(featherSlot)))) {
            place(p, featherSlot, feather());
        }
        boolean showing = plugin.isShowingPlayers(p);
        ItemStack cur = inv.getItem(visSlot);
        if (!VISIBILITY.equals(typeOf(cur)) || cur.getType() != visibilityMaterial(showing)) {
            place(p, visSlot, visibility(showing));
        }
    }

    private void place(Player p, int slot, ItemStack item) {
        PlayerInventory inv = p.getInventory();
        ItemStack old = inv.getItem(slot);
        inv.setItem(slot, item);
        if (old != null && typeOf(old) == null) {
            inv.addItem(old).values().forEach(rest ->
                    p.getWorld().dropItemNaturally(p.getLocation(), rest));
        }
    }

    public void removeAll(Player p) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (typeOf(inv.getItem(i)) != null) inv.setItem(i, null);
        }
        if (typeOf(p.getItemOnCursor()) != null) p.setItemOnCursor(null);
    }
}
