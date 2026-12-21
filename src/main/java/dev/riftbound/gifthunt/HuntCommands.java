package dev.riftbound.gifthunt;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class HuntCommands implements CommandExecutor, TabCompleter {

    private final GiftHuntPlugin plugin;

    public HuntCommands(GiftHuntPlugin plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender s, String text, NamedTextColor color) {
        s.sendMessage(Component.text(text, color));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!sender.hasPermission("gifthunt.admin")) {
            say(sender, "You don't have permission to do that.", NamedTextColor.RED);
            return true;
        }
        if (cmd.getName().equalsIgnoreCase("gift")) {
            gift(sender, args);
        } else {
            event(sender, args);
        }
        return true;
    }

    // ------------------------------------------------------------------ /gift

    private void gift(CommandSender sender, String[] args) {
        if (args.length == 0) {
            say(sender, "Usage: /gift <place <common|rare|legendary> | remove | list [page] | repair | refresh | count>",
                    NamedTextColor.YELLOW);
            return;
        }
        GiftManager gifts = plugin.gifts();
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "place" -> {
                if (!(sender instanceof Player p)) {
                    say(sender, "Only players can place gifts.", NamedTextColor.RED);
                    return;
                }
                Tier tier = args.length > 1 ? Tier.fromString(args[1]) : null;
                if (tier == null) {
                    say(sender, "Usage: /gift place <common|rare|legendary>", NamedTextColor.YELLOW);
                    return;
                }
                double half = gifts.visualSize(tier) / 2.0;
                Location center;
                RayTraceResult hit = p.rayTraceBlocks(8.0);
                if (hit != null && hit.getHitPosition() != null) {
                    Vector pos = hit.getHitPosition().clone();
                    BlockFace face = hit.getHitBlockFace();
                    Vector normal = face != null ? face.getDirection() : new Vector(0, 1, 0);
                    pos.add(normal.multiply(half));
                    center = pos.toLocation(p.getWorld());
                } else {
                    center = p.getLocation().add(0, half, 0);
                }
                GiftManager.Gift g = gifts.add(tier, center);
                say(sender, "Placed a " + tier.key + " gift (" + g.id + ") at "
                        + String.format("%.1f %.1f %.1f", g.x, g.y, g.z) + ". Total: " + gifts.count(),
                        NamedTextColor.GREEN);
            }
            case "remove" -> {
                if (!(sender instanceof Player p)) {
                    say(sender, "Only players can remove gifts.", NamedTextColor.RED);
                    return;
                }
                GiftManager.Gift g = gifts.nearest(p.getLocation(), 8.0);
                if (g == null) {
                    say(sender, "No gift within 8 blocks.", NamedTextColor.RED);
                    return;
                }
                gifts.remove(g);
                say(sender, "Removed the " + g.tier.key + " gift " + g.id + ". Total: " + gifts.count(),
                        NamedTextColor.GREEN);
            }
            case "list" -> {
                List<GiftManager.Gift> all = gifts.all();
                int pages = Math.max(1, (all.size() + 9) / 10);
                int page = 1;
                if (args.length > 1) {
                    try {
                        page = Integer.parseInt(args[1]);
                    } catch (NumberFormatException ignored) {
                        // keep page 1
                    }
                }
                page = Math.max(1, Math.min(pages, page));
                say(sender, "Gifts (page " + page + "/" + pages + ", " + all.size() + " total) - click to teleport:",
                        NamedTextColor.GOLD);
                for (int i = (page - 1) * 10; i < Math.min(all.size(), page * 10); i++) {
                    GiftManager.Gift g = all.get(i);
                    String coords = String.format(Locale.ROOT, "%.1f %.1f %.1f", g.x, g.y, g.z);
                    sender.sendMessage(Component.text(" - " + g.tier.key + " (" + g.id + ") " + coords,
                                    plugin.tier(g.tier).color)
                            .clickEvent(ClickEvent.runCommand("/tp @s " + coords)));
                }
            }
            case "repair" -> {
                say(sender, "Checking gift entities...", NamedTextColor.YELLOW);
                gifts.repair(false, fixed -> say(sender, "Repair done. Recreated " + fixed + " gift(s).",
                        NamedTextColor.GREEN));
            }
            case "refresh" -> {
                plugin.loadTiers();
                say(sender, "Rebuilding every gift with the current config...", NamedTextColor.YELLOW);
                gifts.repair(true, rebuilt -> say(sender, "Done. Rebuilt " + rebuilt + " gift(s).",
                        NamedTextColor.GREEN));
            }
            case "count" -> say(sender, "Gifts: " + gifts.count() + " total ("
                    + gifts.count(Tier.COMMON) + " common, "
                    + gifts.count(Tier.RARE) + " rare, "
                    + gifts.count(Tier.LEGENDARY) + " legendary)", NamedTextColor.GREEN);
            default -> say(sender, "Unknown subcommand. Try /gift for usage.", NamedTextColor.RED);
        }
    }

    // ------------------------------------------------------------------ /event

    private void event(CommandSender sender, String[] args) {
        if (args.length == 0) {
            say(sender, "Usage: /event <setstart | start [minutes] | stop | status | standings | bypass | reset confirm | reload>",
                    NamedTextColor.YELLOW);
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "setstart" -> {
                if (!(sender instanceof Player p)) {
                    say(sender, "Only players can set the start point.", NamedTextColor.RED);
                    return;
                }
                plugin.setStartLocation(p.getLocation());
                say(sender, "Start point set to your position.", NamedTextColor.GREEN);
            }
            case "start" -> {
                int minutes = plugin.getConfig().getInt("event.default-minutes", 90);
                if (args.length > 1) {
                    try {
                        minutes = Math.max(1, Integer.parseInt(args[1]));
                    } catch (NumberFormatException ex) {
                        say(sender, "Minutes must be a number.", NamedTextColor.RED);
                        return;
                    }
                }
                String error = plugin.startEvent(minutes);
                if (error != null) say(sender, error, NamedTextColor.RED);
                else say(sender, "Countdown started. The event will run for " + minutes + " minute(s).",
                        NamedTextColor.GREEN);
            }
            case "stop" -> {
                if (plugin.state() == GiftHuntPlugin.State.RUNNING) {
                    plugin.endEvent();
                    say(sender, "Event ended and winners announced.", NamedTextColor.GREEN);
                } else if (plugin.state() == GiftHuntPlugin.State.COUNTDOWN) {
                    plugin.endEvent();
                    say(sender, "Countdown cancelled.", NamedTextColor.GREEN);
                } else {
                    say(sender, "No event is running.", NamedTextColor.RED);
                }
            }
            case "status" -> {
                String time = "-";
                if (plugin.state() == GiftHuntPlugin.State.RUNNING) {
                    long secs = Math.max(0, (plugin.endMillis() - System.currentTimeMillis()) / 1000);
                    time = String.format("%02d:%02d left", secs / 60, secs % 60);
                }
                say(sender, "State: " + plugin.state() + " (" + time + ")", NamedTextColor.GOLD);
                say(sender, "Start point: " + (plugin.startLocation() == null ? "not set" : "set"), NamedTextColor.GRAY);
                say(sender, "Gifts placed: " + plugin.gifts().count(), NamedTextColor.GRAY);
            }
            case "standings" -> {
                List<GiftManager.Standing> r = plugin.gifts().ranking();
                if (r.isEmpty()) {
                    say(sender, "Nobody has claimed a gift yet.", NamedTextColor.GRAY);
                    return;
                }
                say(sender, "Standings (staff only):", NamedTextColor.GOLD);
                for (int i = 0; i < Math.min(10, r.size()); i++) {
                    GiftManager.Standing s = r.get(i);
                    say(sender, "#" + (i + 1) + " " + s.name() + " - " + s.points() + " pts (" + s.count() + " gifts)",
                            NamedTextColor.YELLOW);
                }
            }
            case "bypass" -> {
                if (!(sender instanceof Player p)) {
                    say(sender, "Only players can toggle bypass.", NamedTextColor.RED);
                    return;
                }
                boolean on = plugin.toggleBypass(p);
                say(sender, on ? "Lockdown bypass ON (you can build and open containers)."
                        : "Lockdown bypass OFF (you are treated like a normal player).", NamedTextColor.GREEN);
            }
            case "reset" -> {
                if (args.length < 2 || !args[1].equalsIgnoreCase("confirm")) {
                    say(sender, "This wipes all claims and scores. Run /event reset confirm to continue.",
                            NamedTextColor.RED);
                    return;
                }
                plugin.resetAll();
                say(sender, "Event reset. Claims cleared, items removed, gifts visible again.", NamedTextColor.GREEN);
            }
            case "reload" -> {
                plugin.loadTiers();
                say(sender, "Config reloaded. New settings apply to gifts placed from now on.", NamedTextColor.GREEN);
            }
            default -> say(sender, "Unknown subcommand. Try /event for usage.", NamedTextColor.RED);
        }
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (!sender.hasPermission("gifthunt.admin")) return out;
        boolean gift = cmd.getName().equalsIgnoreCase("gift");
        if (args.length == 1) {
            String[] opts = gift
                    ? new String[]{"place", "remove", "list", "repair", "refresh", "count"}
                    : new String[]{"setstart", "start", "stop", "status", "standings", "bypass", "reset", "reload"};
            for (String o : opts) if (o.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(o);
        } else if (args.length == 2) {
            if (gift && args[0].equalsIgnoreCase("place")) {
                for (Tier t : Tier.values()) if (t.key.startsWith(args[1].toLowerCase(Locale.ROOT))) out.add(t.key);
            } else if (!gift && args[0].equalsIgnoreCase("reset")) {
                out.add("confirm");
            }
        }
        return out;
    }
}
