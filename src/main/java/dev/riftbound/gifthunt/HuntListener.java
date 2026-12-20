package dev.riftbound.gifthunt;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Gift claiming, the two event items, and joining/leaving. */
public final class HuntListener implements Listener {

    private final GiftHuntPlugin plugin;

    public HuntListener(GiftHuntPlugin plugin) {
        this.plugin = plugin;
    }

    /** Doors, trapdoors and fence gates stay usable even during the lockdown. */
    static boolean isUsable(Block b) {
        Material m = b.getType();
        return Tag.DOORS.isTagged(m) || Tag.TRAPDOORS.isTagged(m) || Tag.FENCE_GATES.isTagged(m);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        Entity clicked = e.getRightClicked();
        String id = plugin.gifts().giftId(clicked);
        if (id != null) {
            e.setCancelled(true);
            if (e.getHand() != EquipmentSlot.HAND) return;
            GiftManager.Gift gift = plugin.gifts().get(id);
            if (gift != null) plugin.claim(e.getPlayer(), gift);
            return;
        }
        if (!plugin.bypass(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onAttack(EntityDamageByEntityEvent e) {
        if (plugin.gifts().giftId(e.getEntity()) != null) {
            e.setCancelled(true);
            return;
        }
        if (e.getDamager() instanceof Player p && !plugin.bypass(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        Action a = e.getAction();
        boolean bypass = plugin.bypass(p);
        Block b = e.getClickedBlock();

        if (a == Action.PHYSICAL) {
            if (!bypass && b != null
                    && (b.getType() == Material.FARMLAND || b.getType() == Material.TURTLE_EGG)) {
                e.setCancelled(true);
            }
            return;
        }

        String special = plugin.items().typeOf(e.getItem());
        if (special != null) {
            boolean rightClick = a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK;
            if (e.getHand() == EquipmentSlot.HAND && rightClick) {
                if (HuntItems.FEATHER.equals(special)) plugin.useFeather(p);
                else plugin.toggleVisibility(p);
            }
            e.setUseItemInHand(Event.Result.DENY);
            if (!bypass && b != null && !(a == Action.RIGHT_CLICK_BLOCK && isUsable(b))) {
                e.setUseInteractedBlock(Event.Result.DENY);
            }
            return;
        }

        if (bypass) return;
        if (a == Action.LEFT_CLICK_BLOCK) {
            e.setCancelled(true);
        } else if (a == Action.RIGHT_CLICK_BLOCK) {
            if (b == null || !isUsable(b)) e.setCancelled(true);
            else e.setUseItemInHand(Event.Result.DENY);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        plugin.onJoin(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.onQuit(e.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Location start = plugin.startLocation();
        if (start != null && plugin.state() != GiftHuntPlugin.State.IDLE) {
            e.setRespawnLocation(start);
        }
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.afterRespawn(p), 2L);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().removeIf(item -> plugin.items().typeOf(item) != null);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.afterRespawn(p), 2L);
    }

    /** Players stand still during the countdown but can still look around. */
    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        if (plugin.state() != GiftHuntPlugin.State.COUNTDOWN) return;
        Player p = e.getPlayer();
        if (plugin.bypass(p)) return;
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        if (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY()) {
            Location fixed = from.clone();
            fixed.setYaw(to.getYaw());
            fixed.setPitch(to.getPitch());
            e.setTo(fixed);
        }
    }
}
