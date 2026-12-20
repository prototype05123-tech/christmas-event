package dev.riftbound.gifthunt;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class GiftHuntPlugin extends JavaPlugin {

    public enum State { IDLE, COUNTDOWN, RUNNING, ENDED }

    private static final String BAR = "\u2501".repeat(30);

    private State state = State.IDLE;
    private long endMillis;
    private Location startLocation;

    private GiftManager gifts;
    private HuntItems items;
    private SidebarManager sidebars;
    private File stateFile;
    private BukkitRunnable countdownTask;

    private final Map<Tier, TierInfo> tiers = new EnumMap<>(Tier.class);
    private final Set<UUID> bypassOff = new HashSet<>();
    private final Set<UUID> hiddenViewers = new HashSet<>();
    private final Map<UUID, Long> featherCooldown = new HashMap<>();
    private final Map<UUID, Long> visibilityCooldown = new HashMap<>();

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onEnable() {
        saveDefaultConfig();
        stateFile = new File(getDataFolder(), "state.yml");
        loadTiers();

        gifts = new GiftManager(this);
        gifts.load();
        items = new HuntItems(this);
        sidebars = new SidebarManager(this);
        loadState();

        getServer().getPluginManager().registerEvents(new HuntListener(this), this);
        getServer().getPluginManager().registerEvents(new LockdownListener(this), this);

        HuntCommands commands = new HuntCommands(this);
        for (String name : new String[]{"gift", "event"}) {
            PluginCommand c = getCommand(name);
            if (c != null) {
                c.setExecutor(commands);
                c.setTabCompleter(commands);
            }
        }

        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
        for (Player p : Bukkit.getOnlinePlayers()) onJoin(p);
    }

    @Override
    public void onDisable() {
        if (countdownTask != null) countdownTask.cancel();
        if (gifts != null) gifts.save();
        saveState();
        if (sidebars != null) sidebars.removeAll();
    }

    public void loadTiers() {
        reloadConfig();
        tiers.clear();
        for (Tier t : Tier.values()) {
            tiers.put(t, TierInfo.fromConfig(t, getConfig().getConfigurationSection("tiers." + t.key)));
        }
    }

    private void loadState() {
        if (!stateFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(stateFile);
        try {
            state = State.valueOf(y.getString("state", "IDLE"));
        } catch (IllegalArgumentException ex) {
            state = State.IDLE;
        }
        if (state == State.COUNTDOWN) state = State.IDLE;
        endMillis = y.getLong("end", 0L);
        startLocation = y.getLocation("start");
    }

    public void saveState() {
        if (stateFile == null) return;
        YamlConfiguration y = new YamlConfiguration();
        y.set("state", state.name());
        y.set("end", endMillis);
        y.set("start", startLocation);
        try {
            y.save(stateFile);
        } catch (IOException ex) {
            getLogger().warning("Could not save event state: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ accessors

    public GiftManager gifts() { return gifts; }
    public HuntItems items() { return items; }
    public SidebarManager sidebars() { return sidebars; }
    public State state() { return state; }
    public long endMillis() { return endMillis; }
    public Location startLocation() { return startLocation; }

    public void setStartLocation(Location l) {
        this.startLocation = l.clone();
        saveState();
    }

    public TierInfo tier(Tier t) {
        return tiers.get(t);
    }

    /** Staff (gifthunt.admin) skip the lockdown unless they switched bypass off to test as a player. */
    public boolean bypass(Player p) {
        return p.hasPermission("gifthunt.admin") && !bypassOff.contains(p.getUniqueId());
    }

    public boolean toggleBypass(Player p) {
        if (bypassOff.remove(p.getUniqueId())) return true;
        bypassOff.add(p.getUniqueId());
        return false;
    }

    public boolean isShowingPlayers(Player p) {
        return !hiddenViewers.contains(p.getUniqueId());
    }

    // ------------------------------------------------------------------ main loop

    private void tick() {
        if (state == State.RUNNING && System.currentTimeMillis() >= endMillis) {
            endEvent();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (state != State.IDLE) items.ensure(p);
            gifts.applyHiding(p);
            if (hiddenViewers.contains(p.getUniqueId())) {
                for (Player other : Bukkit.getOnlinePlayers()) {
                    if (other != p && p.canSee(other)) p.hideEntity(this, other);
                }
            }
            sidebars.update(p);
        }
        gifts.saveIfDirty();
    }

    // ------------------------------------------------------------------ player hooks

    public void onJoin(Player p) {
        sidebars.ensure(p);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!p.isOnline()) return;
            if (state != State.IDLE) items.ensure(p);
            gifts.applyHiding(p);
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                if (viewer != p && hiddenViewers.contains(viewer.getUniqueId())) {
                    viewer.hideEntity(this, p);
                }
            }
            sidebars.update(p);
        }, 5L);
    }

    public void onQuit(Player p) {
        hiddenViewers.remove(p.getUniqueId());
        featherCooldown.remove(p.getUniqueId());
        visibilityCooldown.remove(p.getUniqueId());
        sidebars.remove(p);
    }

    public void afterRespawn(Player p) {
        if (!p.isOnline()) return;
        if (state != State.IDLE) items.ensure(p);
        gifts.applyHiding(p);
        sidebars.update(p);
    }

    // ------------------------------------------------------------------ gifts

    public void claim(Player p, GiftManager.Gift g) {
        if (state != State.RUNNING) {
            String text = state == State.ENDED ? "The event is over!" : "The event hasn't started yet.";
            p.sendActionBar(Component.text(text, NamedTextColor.RED));
            return;
        }
        if (gifts.hasClaimed(p.getUniqueId(), g.id)) return;

        TierInfo info = tier(g.tier);
        gifts.addClaim(p, g, info.points, System.currentTimeMillis());
        gifts.hideFrom(p, g);

        Location l = p.getLocation();
        p.playSound(l, getConfig().getString("sounds.claim", "minecraft:entity.item.pickup"),
                SoundCategory.MASTER,
                (float) getConfig().getDouble("sounds.claim-volume", 1.0),
                (float) getConfig().getDouble("sounds.claim-pitch", 1.0));
        p.playSound(l, info.sound, SoundCategory.MASTER, info.volume, info.pitch);

        p.sendMessage(Component.text("You found a ", NamedTextColor.GRAY)
                .append(Component.text(info.label + " gift", info.color, TextDecoration.BOLD))
                .append(Component.text(" (+" + info.points + ")", NamedTextColor.GOLD)));
        sidebars.update(p);
    }

    // ------------------------------------------------------------------ items

    public void useFeather(Player p) {
        long now = System.currentTimeMillis();
        long cooldown = getConfig().getLong("items.feather.cooldown-ms", 1000L);
        Long last = featherCooldown.get(p.getUniqueId());
        if (last != null && now - last < cooldown) return;
        featherCooldown.put(p.getUniqueId(), now);

        double up = getConfig().getDouble("items.feather.upward", 0.75);
        double forward = getConfig().getDouble("items.feather.forward", 0.4);
        Vector dir = p.getLocation().getDirection().setY(0);
        Vector velocity = new Vector(0, up, 0);
        if (dir.lengthSquared() > 1.0E-4) {
            dir.normalize().multiply(forward);
            velocity.setX(dir.getX());
            velocity.setZ(dir.getZ());
        }
        p.setVelocity(velocity);
        p.setFallDistance(0f);
        p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 12, 0.25, 0.05, 0.25, 0.02);
        p.playSound(p.getLocation(), Sound.ENTITY_BAT_TAKEOFF, SoundCategory.PLAYERS, 0.7f, 1.3f);
        p.setCooldown(Material.FEATHER, (int) Math.max(1, cooldown / 50));
    }

    public void toggleVisibility(Player p) {
        long now = System.currentTimeMillis();
        long cooldown = getConfig().getLong("items.visibility.cooldown-ms", 5000L);
        Long last = visibilityCooldown.get(p.getUniqueId());
        if (last != null && now - last < cooldown) {
            long left = (cooldown - (now - last) + 999) / 1000;
            p.sendActionBar(Component.text("Visibility recharging (" + left + "s)", NamedTextColor.RED));
            return;
        }
        visibilityCooldown.put(p.getUniqueId(), now);

        if (hiddenViewers.remove(p.getUniqueId())) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other != p && !p.canSee(other)) p.showEntity(this, other);
            }
            p.sendActionBar(Component.text("Other players are now visible", NamedTextColor.GREEN));
        } else {
            hiddenViewers.add(p.getUniqueId());
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other != p) p.hideEntity(this, other);
            }
            p.sendActionBar(Component.text("Other players are now hidden", NamedTextColor.RED));
        }
        items.ensure(p);
        int ticks = (int) Math.max(1, cooldown / 50);
        p.setCooldown(items.visibilityMaterial(true), ticks);
        p.setCooldown(items.visibilityMaterial(false), ticks);
    }

    // ------------------------------------------------------------------ event flow

    /** Returns an error message, or null when the countdown started. */
    public String startEvent(int minutes) {
        if (state == State.COUNTDOWN || state == State.RUNNING) return "An event is already running.";
        if (state == State.ENDED) return "The last event has ended. Use /event reset confirm first.";
        if (startLocation == null) return "Set the start point first with /event setstart.";

        state = State.COUNTDOWN;
        saveState();

        for (Player p : Bukkit.getOnlinePlayers()) {
            p.teleport(startLocation);
            p.setFoodLevel(20);
            p.setSaturation(20f);
            items.ensure(p);
            sidebars.update(p);
        }

        final int total = Math.max(1, getConfig().getInt("event.countdown-seconds", 10));
        countdownTask = new BukkitRunnable() {
            int left = total;

            @Override
            public void run() {
                if (left <= 0) {
                    cancel();
                    beginEvent(minutes);
                    return;
                }
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.showTitle(Title.title(
                            Component.text(String.valueOf(left), NamedTextColor.GOLD, TextDecoration.BOLD),
                            Component.text("Get ready!", NamedTextColor.GRAY),
                            Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(100))));
                    p.playSound(p.getLocation(), "minecraft:block.note_block.hat", SoundCategory.MASTER, 1f, 1f);
                }
                left--;
            }
        };
        countdownTask.runTaskTimer(this, 0L, 20L);
        return null;
    }

    private void beginEvent(int minutes) {
        state = State.RUNNING;
        endMillis = System.currentTimeMillis() + minutes * 60_000L;
        saveState();
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(Title.title(
                    Component.text("GO!", NamedTextColor.GREEN, TextDecoration.BOLD),
                    Component.text("Find the hidden gifts", NamedTextColor.YELLOW),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(1500), Duration.ofMillis(300))));
            p.playSound(p.getLocation(), "minecraft:entity.player.levelup", SoundCategory.MASTER, 1f, 1f);
            sidebars.update(p);
        }
    }

    /** Ends a running event (announces winners) or aborts a countdown. */
    public void endEvent() {
        if (state == State.COUNTDOWN) {
            if (countdownTask != null) countdownTask.cancel();
            state = State.IDLE;
            saveState();
            return;
        }
        if (state != State.RUNNING) return;

        state = State.ENDED;
        endMillis = System.currentTimeMillis();
        saveState();
        gifts.save();

        List<GiftManager.Standing> ranking = gifts.ranking();
        Bukkit.broadcast(buildBanner(ranking));

        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!ranking.isEmpty()) {
                GiftManager.Standing w = ranking.get(0);
                p.showTitle(Title.title(
                        Component.text("WINNER", TextColor.color(0xFFD700), TextDecoration.BOLD),
                        Component.text(w.name() + " - " + w.points() + " pts", NamedTextColor.WHITE),
                        Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ofSeconds(1))));
            } else {
                p.showTitle(Title.title(
                        Component.text("EVENT OVER", NamedTextColor.RED, TextDecoration.BOLD),
                        Component.text("No gifts were found", NamedTextColor.GRAY)));
            }
            p.playSound(p.getLocation(), "minecraft:ui.toast.challenge_complete", SoundCategory.MASTER, 1f, 1f);

            for (int i = 0; i < ranking.size(); i++) {
                GiftManager.Standing s = ranking.get(i);
                if (s.uuid().equals(p.getUniqueId())) {
                    p.sendMessage(Component.text("You finished #" + (i + 1) + " with " + s.points()
                            + " points (" + s.count() + " gifts).", NamedTextColor.GOLD));
                }
            }
            sidebars.update(p);
        }
    }

    private Component buildBanner(List<GiftManager.Standing> ranking) {
        MiniMessage mm = MiniMessage.miniMessage();
        List<Component> lines = new ArrayList<>();
        Component bar = mm.deserialize("<gradient:#ff4d4d:#3ddc84>" + BAR + "</gradient>");

        lines.add(bar);
        lines.add(mm.deserialize("  <gold>\u2744</gold> <bold><gradient:#ff4d4d:#ffd700:#3ddc84>RIFTBOUND SMP</gradient></bold>"
                + " <red>Christmas Event</red> <gold>\u2744</gold>"));
        lines.add(mm.deserialize("  <yellow>Winners are...</yellow>"));
        lines.add(Component.empty());

        if (ranking.isEmpty()) {
            lines.add(Component.text("  Nobody found a gift this time!", NamedTextColor.GRAY));
        } else {
            String[] labels = {"1st", "2nd", "3rd"};
            TextColor[] colors = {TextColor.color(0xFFD700), TextColor.color(0xC0C0C0), TextColor.color(0xCD7F32)};
            for (int i = 0; i < Math.min(3, ranking.size()); i++) {
                GiftManager.Standing s = ranking.get(i);
                lines.add(Component.text("  ")
                        .append(Component.text(labels[i], colors[i], TextDecoration.BOLD))
                        .append(Component.text("  "))
                        .append(Component.text(s.name(), NamedTextColor.WHITE, TextDecoration.BOLD))
                        .append(Component.text("  -  " + s.points() + " pts", NamedTextColor.YELLOW))
                        .append(Component.text("  (" + s.count() + " gifts)", NamedTextColor.GRAY)));
            }
        }
        lines.add(Component.empty());
        lines.add(bar);
        return Component.join(JoinConfiguration.newlines(), lines);
    }

    /** Back to a clean slate: claims wiped, items removed, gifts visible again. */
    public void resetAll() {
        if (countdownTask != null) countdownTask.cancel();
        state = State.IDLE;
        endMillis = 0L;
        saveState();
        gifts.clearClaims();
        gifts.save();
        hiddenViewers.clear();
        featherCooldown.clear();
        visibilityCooldown.clear();

        for (Player p : Bukkit.getOnlinePlayers()) {
            items.removeAll(p);
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other != p && !p.canSee(other)) p.showEntity(this, other);
            }
            gifts.showAll(p);
            p.setCooldown(Material.FEATHER, 0);
            p.setCooldown(items.visibilityMaterial(true), 0);
            p.setCooldown(items.visibilityMaterial(false), 0);
            sidebars.update(p);
        }
    }
}
