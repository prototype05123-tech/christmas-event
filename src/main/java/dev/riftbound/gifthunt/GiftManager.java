package dev.riftbound.gifthunt;

import org.bukkit.Bukkit;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntConsumer;

/** Stores gifts, spawns their entities and keeps every player's claims. */
public final class GiftManager {

    public static final class Gift {
        public final String id;
        public final Tier tier;
        public final UUID worldId;
        public final double x;
        public final double y;
        public final double z;
        public UUID display;
        public UUID hitbox;

        Gift(String id, Tier tier, UUID worldId, double x, double y, double z) {
            this.id = id;
            this.tier = tier;
            this.worldId = worldId;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public Location location() {
            World w = Bukkit.getWorld(worldId);
            return w == null ? null : new Location(w, x, y, z);
        }
    }

    public record Claim(int points, long time) {}

    public record Standing(UUID uuid, String name, int points, int count, long last) {}

    private final GiftHuntPlugin plugin;
    private final NamespacedKey giftKey;
    private final Map<String, Gift> gifts = new LinkedHashMap<>();
    private final Map<UUID, Map<String, Claim>> claims = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final File giftFile;
    private final File claimFile;
    private boolean dirty;

    public GiftManager(GiftHuntPlugin plugin) {
        this.plugin = plugin;
        this.giftKey = new NamespacedKey(plugin, "gift_id");
        this.giftFile = new File(plugin.getDataFolder(), "gifts.yml");
        this.claimFile = new File(plugin.getDataFolder(), "claims.yml");
    }

    // ------------------------------------------------------------------ storage

    public void load() {
        gifts.clear();
        claims.clear();
        names.clear();

        YamlConfiguration g = YamlConfiguration.loadConfiguration(giftFile);
        ConfigurationSection gs = g.getConfigurationSection("gifts");
        if (gs != null) {
            for (String id : gs.getKeys(false)) {
                ConfigurationSection s = gs.getConfigurationSection(id);
                if (s == null) continue;
                Tier tier = Tier.fromString(s.getString("tier"));
                if (tier == null) continue;
                UUID world = parseUuid(s.getString("world"));
                if (world == null) continue;
                Gift gift = new Gift(id, tier, world, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"));
                gift.display = parseUuid(s.getString("display"));
                gift.hitbox = parseUuid(s.getString("hitbox"));
                gifts.put(id, gift);
            }
        }

        YamlConfiguration c = YamlConfiguration.loadConfiguration(claimFile);
        ConfigurationSection ps = c.getConfigurationSection("players");
        if (ps != null) {
            for (String key : ps.getKeys(false)) {
                UUID uuid = parseUuid(key);
                if (uuid == null) continue;
                names.put(uuid, ps.getString(key + ".name", "Unknown"));
                ConfigurationSection cs = ps.getConfigurationSection(key + ".claims");
                if (cs == null) continue;
                Map<String, Claim> map = new HashMap<>();
                for (String giftId : cs.getKeys(false)) {
                    String raw = cs.getString(giftId, "");
                    String[] parts = raw.split(":");
                    if (parts.length != 2) continue;
                    try {
                        map.put(giftId, new Claim(Integer.parseInt(parts[0]), Long.parseLong(parts[1])));
                    } catch (NumberFormatException ignored) {
                        // skip a damaged entry
                    }
                }
                claims.put(uuid, map);
            }
        }
        dirty = false;
    }

    public void saveIfDirty() {
        if (dirty) save();
    }

    public void save() {
        YamlConfiguration g = new YamlConfiguration();
        for (Gift gift : gifts.values()) {
            String p = "gifts." + gift.id + ".";
            g.set(p + "tier", gift.tier.key);
            g.set(p + "world", gift.worldId.toString());
            g.set(p + "x", gift.x);
            g.set(p + "y", gift.y);
            g.set(p + "z", gift.z);
            g.set(p + "display", gift.display == null ? null : gift.display.toString());
            g.set(p + "hitbox", gift.hitbox == null ? null : gift.hitbox.toString());
        }
        YamlConfiguration c = new YamlConfiguration();
        for (Map.Entry<UUID, Map<String, Claim>> e : claims.entrySet()) {
            String p = "players." + e.getKey() + ".";
            c.set(p + "name", names.getOrDefault(e.getKey(), "Unknown"));
            for (Map.Entry<String, Claim> cl : e.getValue().entrySet()) {
                c.set(p + "claims." + cl.getKey(), cl.getValue().points() + ":" + cl.getValue().time());
            }
        }
        try {
            g.save(giftFile);
            c.save(claimFile);
            dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save gift data: " + ex.getMessage());
        }
    }

    private static UUID parseUuid(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    // ------------------------------------------------------------------ gifts

    public Gift get(String id) {
        return gifts.get(id);
    }

    public List<Gift> all() {
        return new ArrayList<>(gifts.values());
    }

    public int count() {
        return gifts.size();
    }

    public int count(Tier tier) {
        int n = 0;
        for (Gift g : gifts.values()) if (g.tier == tier) n++;
        return n;
    }

    public String giftId(Entity e) {
        if (e == null) return null;
        return e.getPersistentDataContainer().get(giftKey, PersistentDataType.STRING);
    }

    public Gift add(Tier tier, Location center) {
        String id = UUID.randomUUID().toString().substring(0, 8);
        Gift gift = new Gift(id, tier, center.getWorld().getUID(), center.getX(), center.getY(), center.getZ());
        gifts.put(id, gift);
        spawnEntities(gift);
        dirty = true;
        return gift;
    }

    public Gift nearest(Location from, double maxDistance) {
        Gift best = null;
        double bestDist = maxDistance * maxDistance;
        for (Gift g : gifts.values()) {
            if (!g.worldId.equals(from.getWorld().getUID())) continue;
            double dx = g.x - from.getX();
            double dy = g.y - from.getY();
            double dz = g.z - from.getZ();
            double d = dx * dx + dy * dy + dz * dz;
            if (d <= bestDist) {
                bestDist = d;
                best = g;
            }
        }
        return best;
    }

    public void remove(Gift gift) {
        removeEntities(gift);
        gifts.remove(gift.id);
        for (Map<String, Claim> m : claims.values()) m.remove(gift.id);
        dirty = true;
    }

    public void spawnEntities(Gift g) {
        Location at = g.location();
        if (at == null) return;
        World w = at.getWorld();
        w.getChunkAt(at);

        TierInfo info = plugin.tier(g.tier);
        ItemStack shown = giftItem(info);
        float scale = (float) visualSize(g.tier);
        float boxWidth = (float) plugin.getConfig().getDouble("gift.hitbox-width", 0.5);
        float boxHeight = (float) plugin.getConfig().getDouble("gift.hitbox-height", 0.45);

        Location base = new Location(w, g.x, g.y, g.z,
                (float) (ThreadLocalRandom.current().nextDouble() * 360.0), 0f);

        ItemDisplay display = w.spawn(base, ItemDisplay.class, e -> {
            e.setItemStack(shown);
            e.setTransformation(new Transformation(
                    new Vector3f(), new AxisAngle4f(), new Vector3f(scale, scale, scale), new AxisAngle4f()));
            e.setPersistent(true);
            e.setInvulnerable(true);
            e.getPersistentDataContainer().set(giftKey, PersistentDataType.STRING, g.id);
        });

        Location boxBase = base.clone().add(0, -boxHeight / 2.0, 0);
        Interaction hitbox = w.spawn(boxBase, Interaction.class, e -> {
            e.setInteractionWidth(boxWidth);
            e.setInteractionHeight(boxHeight);
            e.setResponsive(true);
            e.setPersistent(true);
            e.setInvulnerable(true);
            e.getPersistentDataContainer().set(giftKey, PersistentDataType.STRING, g.id);
        });

        g.display = display.getUniqueId();
        g.hitbox = hitbox.getUniqueId();
        dirty = true;
    }

    /** Rough size of a gift in blocks. Heads and the fallback blocks have separate scales in config.yml. */
    public double visualSize(Tier tier) {
        boolean head = !plugin.tier(tier).headTexture.isBlank();
        return head
                ? plugin.getConfig().getDouble("gift.head-scale", 0.5)
                : plugin.getConfig().getDouble("gift.scale", 0.35);
    }

    /** A player head with the tier's texture, or the fallback block when no texture is set. */
    private ItemStack giftItem(TierInfo info) {
        String tex = info.headTexture == null ? "" : info.headTexture.trim();
        if (tex.isEmpty()) return new ItemStack(info.material);
        String value = toTextureValue(tex);
        try {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            PlayerProfile profile = Bukkit.createProfile(
                    UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)), null);
            profile.setProperty(new ProfileProperty("textures", value));
            meta.setPlayerProfile(profile);
            head.setItemMeta(meta);
            return head;
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Bad head-texture for tier " + info.tier.key + ": " + ex.getMessage());
            return new ItemStack(info.material);
        }
    }

    /** Accepts a texture URL, a bare texture hash, or the ready-made base64 "Value" from minecraft-heads.com. */
    private String toTextureValue(String s) {
        String url = null;
        if (s.startsWith("http")) {
            url = s;
        } else if (s.matches("[0-9a-fA-F]{30,70}")) {
            url = "http://textures.minecraft.net/texture/" + s;
        }
        if (url == null) return s;
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"" + url + "\"}}}";
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    public void removeEntities(Gift g) {
        for (UUID u : new UUID[]{g.display, g.hitbox}) {
            if (u == null) continue;
            Entity e = Bukkit.getEntity(u);
            if (e != null) e.remove();
        }
        Location l = g.location();
        if (l != null) {
            for (Entity e : l.getWorld().getNearbyEntities(l, 1, 1, 1)) {
                if (g.id.equals(giftId(e))) e.remove();
            }
        }
        g.display = null;
        g.hitbox = null;
        dirty = true;
    }

    /**
     * Recreates gifts whose display or hitbox is missing. With force, every gift is rebuilt
     * (used to apply a new look). Loads chunks first, then works a second later.
     */
    public void repair(boolean force, IntConsumer done) {
        List<int[]> tickets = new ArrayList<>();
        List<World> ticketWorlds = new ArrayList<>();
        for (Gift g : gifts.values()) {
            Location l = g.location();
            if (l == null) continue;
            int cx = l.getBlockX() >> 4;
            int cz = l.getBlockZ() >> 4;
            l.getWorld().addPluginChunkTicket(cx, cz, plugin);
            l.getWorld().getChunkAt(cx, cz);
            tickets.add(new int[]{cx, cz});
            ticketWorlds.add(l.getWorld());
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            int fixed = 0;
            for (Gift g : gifts.values()) {
                if (g.location() == null) continue;
                if (force || !alive(g.display) || !alive(g.hitbox)) {
                    removeEntities(g);
                    spawnEntities(g);
                    fixed++;
                }
            }
            for (int i = 0; i < tickets.size(); i++) {
                ticketWorlds.get(i).removePluginChunkTicket(tickets.get(i)[0], tickets.get(i)[1], plugin);
            }
            done.accept(fixed);
        }, 20L);
    }

    private boolean alive(UUID u) {
        if (u == null) return false;
        Entity e = Bukkit.getEntity(u);
        return e != null && e.isValid();
    }

    // ------------------------------------------------------------------ claims

    public boolean hasClaimed(UUID player, String giftId) {
        Map<String, Claim> m = claims.get(player);
        return m != null && m.containsKey(giftId);
    }

    public void addClaim(Player p, Gift g, int points, long time) {
        claims.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(g.id, new Claim(points, time));
        names.put(p.getUniqueId(), p.getName());
        dirty = true;
    }

    public int score(UUID player) {
        Map<String, Claim> m = claims.get(player);
        if (m == null) return 0;
        int total = 0;
        for (Claim c : m.values()) total += c.points();
        return total;
    }

    public int claimCount(UUID player) {
        Map<String, Claim> m = claims.get(player);
        return m == null ? 0 : m.size();
    }

    public List<Standing> ranking() {
        List<Standing> list = new ArrayList<>();
        for (Map.Entry<UUID, Map<String, Claim>> e : claims.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            int points = 0;
            long last = 0;
            for (Claim c : e.getValue().values()) {
                points += c.points();
                last = Math.max(last, c.time());
            }
            String name = names.get(e.getKey());
            if (name == null) {
                name = Bukkit.getOfflinePlayer(e.getKey()).getName();
                if (name == null) name = "Unknown";
            }
            list.add(new Standing(e.getKey(), name, points, e.getValue().size(), last));
        }
        // most points first; on a tie, whoever reached that score first (earliest last claim) wins
        list.sort(Comparator.comparingInt(Standing::points).reversed().thenComparingLong(Standing::last));
        return list;
    }

    public void clearClaims() {
        claims.clear();
        dirty = true;
    }

    // ------------------------------------------------------------------ per-player visibility

    public void hideFrom(Player p, Gift g) {
        for (UUID u : new UUID[]{g.display, g.hitbox}) {
            if (u == null) continue;
            Entity e = Bukkit.getEntity(u);
            if (e != null && p.canSee(e)) p.hideEntity(plugin, e);
        }
    }

    /** Re-hides every gift this player already claimed (entities reload, players rejoin, etc.). */
    public void applyHiding(Player p) {
        Map<String, Claim> mine = claims.get(p.getUniqueId());
        if (mine == null || mine.isEmpty()) return;
        for (String id : mine.keySet()) {
            Gift g = gifts.get(id);
            if (g != null) hideFrom(p, g);
        }
    }

    public void showAll(Player p) {
        for (Gift g : gifts.values()) {
            for (UUID u : new UUID[]{g.display, g.hitbox}) {
                if (u == null) continue;
                Entity e = Bukkit.getEntity(u);
                if (e != null && !p.canSee(e)) p.showEntity(plugin, e);
            }
        }
    }
}
