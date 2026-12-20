package dev.riftbound.gifthunt;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** A private right-side scoreboard for every player. */
public final class SidebarManager {

    private static final int LINES = 7;
    private static final String HEX = "0123456789abcdef";

    private static final class Board {
        final Scoreboard scoreboard;
        final Team[] teams = new Team[LINES];
        final Component[] last = new Component[LINES];

        Board(Scoreboard scoreboard) {
            this.scoreboard = scoreboard;
        }
    }

    private final GiftHuntPlugin plugin;
    private final Map<UUID, Board> boards = new HashMap<>();

    public SidebarManager(GiftHuntPlugin plugin) {
        this.plugin = plugin;
    }

    public void ensure(Player p) {
        if (boards.containsKey(p.getUniqueId())) {
            update(p);
            return;
        }
        Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj = sb.registerNewObjective("gifthunt", Criteria.DUMMY,
                Component.text("\u2744 CHRISTMAS EVENT \u2744", NamedTextColor.RED, TextDecoration.BOLD));
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        obj.numberFormat(NumberFormat.blank());

        Board board = new Board(sb);
        for (int i = 0; i < LINES; i++) {
            Team team = sb.registerNewTeam("line" + i);
            String entry = "\u00a7" + HEX.charAt(i);
            team.addEntry(entry);
            obj.getScore(entry).setScore(LINES - i);
            board.teams[i] = team;
        }
        boards.put(p.getUniqueId(), board);
        p.setScoreboard(sb);
        update(p);
    }

    public void update(Player p) {
        Board b = boards.get(p.getUniqueId());
        if (b == null) return;
        if (p.getScoreboard() != b.scoreboard) p.setScoreboard(b.scoreboard);

        GiftManager gifts = plugin.gifts();
        int count = gifts.claimCount(p.getUniqueId());
        int points = gifts.score(p.getUniqueId());

        Component[] now = new Component[LINES];
        now[0] = Component.empty();
        now[1] = Component.text("Player: ", NamedTextColor.GRAY)
                .append(Component.text(p.getName(), NamedTextColor.WHITE));
        now[2] = Component.empty();
        now[3] = Component.text("Ends in: ", NamedTextColor.GRAY)
                .append(Component.text(timeText(), NamedTextColor.YELLOW));
        now[4] = Component.text("Your gifts: ", NamedTextColor.GRAY)
                .append(Component.text(count + " (" + points + " pts)", NamedTextColor.GREEN));
        now[5] = Component.empty();
        now[6] = Component.text("RIFTBOUND SMP", NamedTextColor.GOLD, TextDecoration.BOLD);

        for (int i = 0; i < LINES; i++) {
            if (!now[i].equals(b.last[i])) {
                b.teams[i].prefix(now[i]);
                b.last[i] = now[i];
            }
        }
    }

    private String timeText() {
        switch (plugin.state()) {
            case RUNNING -> {
                long secs = Math.max(0, (plugin.endMillis() - System.currentTimeMillis() + 999) / 1000);
                return String.format("%02d:%02d", secs / 60, secs % 60);
            }
            case COUNTDOWN -> {
                return "Starting...";
            }
            case ENDED -> {
                return "Event over";
            }
            default -> {
                return "Not started";
            }
        }
    }

    public void remove(Player p) {
        boards.remove(p.getUniqueId());
    }

    public void removeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (boards.containsKey(p.getUniqueId())) {
                p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            }
        }
        boards.clear();
    }
}
