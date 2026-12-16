package pl.bellhub.ac;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import pl.bellhub.ac.check.CheckType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * BossBar dla administracji. Kilka stron zmienianych co kilka sekund:
 * podsumowanie, najbardziej podejrzany gracz, ostatnie wykrycie, stan serwera.
 * Kolor i wypelnienie paska zaleza od liczby wykryc w ostatnim oknie czasu.
 */
public final class BossBarManager {

    /** Jedno zdarzenie: wykrycie (punkt), ostrzezenie (bez punktu) albo ban. */
    private record Event(long time, UUID player, String name, CheckType type, boolean blatant, boolean warning, String info) {}

    private final BellHubAC plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private final ArrayDeque<Event> events = new ArrayDeque<>();
    private final Set<UUID> viewers = new HashSet<>();
    private final Set<UUID> optedOut = new HashSet<>();
    private final Set<UUID> optedIn = new HashSet<>();
    private final BossBar bar = BossBar.bossBar(Component.empty(), 0f, BossBar.Color.GREEN, BossBar.Overlay.NOTCHED_10);
    private Event last;
    private int bansSession;
    private long detectionsSession;
    private int taskId = -1;
    private int tickCounter;

    public BossBarManager(BellHubAC plugin) {
        this.plugin = plugin;
    }

    private ConfigurationSection cfg() {
        return plugin.getConfig().getConfigurationSection("bossbar");
    }

    private double d(String path, double def) {
        var c = cfg();
        return c == null ? def : c.getDouble(path, def);
    }

    private boolean b(String path, boolean def) {
        var c = cfg();
        return c == null ? def : c.getBoolean(path, def);
    }

    // ---------------- zdarzenia z ViolationManager
    public void detection(Player p, CheckType type, boolean blatant, String info) {
        add(new Event(System.currentTimeMillis(), p.getUniqueId(), p.getName(), type, blatant, false, info));
        detectionsSession++;
    }

    public void warning(Player p, CheckType type, String info) {
        add(new Event(System.currentTimeMillis(), p.getUniqueId(), p.getName(), type, false, true, info));
    }

    public void ban(Player p) {
        bansSession++;
    }

    private void add(Event e) {
        events.addLast(e);
        last = e;
        while (events.size() > 2000) events.removeFirst();
    }

    // ---------------- widocznosc
    public void start() {
        stop();
        if (!b("enabled", true)) {
            for (UUID id : new ArrayList<>(viewers)) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) p.hideBossBar(bar);
            }
            viewers.clear();
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) refreshViewer(p);
        long interval = Math.max(5, (long) d("update-interval-ticks", 20));
        taskId = Bukkit.getScheduler().runTaskTimer(plugin, this::update, 1L, interval).getTaskId();
    }

    public void stop() {
        if (taskId != -1) Bukkit.getScheduler().cancelTask(taskId);
        taskId = -1;
    }

    /** Czy gracz powinien widziec pasek (permisja + jego wybor). */
    public void refreshViewer(Player p) {
        boolean want = b("enabled", true) && p.hasPermission("bellhubac.bossbar")
                && !optedOut.contains(p.getUniqueId())
                && (b("visible-by-default", true) || optedIn.contains(p.getUniqueId()));
        if (want && viewers.add(p.getUniqueId())) p.showBossBar(bar);
        if (!want && viewers.remove(p.getUniqueId())) p.hideBossBar(bar);
    }

    public void quit(Player p) {
        viewers.remove(p.getUniqueId());
    }

    /** /ac bossbar [on|off] - zwraca nowy stan. */
    public boolean toggle(Player p, String mode) {
        boolean on = mode == null ? !viewers.contains(p.getUniqueId()) : mode.equalsIgnoreCase("on");
        if (on) { optedOut.remove(p.getUniqueId()); optedIn.add(p.getUniqueId()); }
        else { optedIn.remove(p.getUniqueId()); optedOut.add(p.getUniqueId()); }
        refreshViewer(p);
        return viewers.contains(p.getUniqueId());
    }

    // ---------------- odswiezanie
    private void update() {
        // permisje moga sie zmienic w trakcie gry (LuckPerms) - sprawdzamy na biezaco
        for (Player p : Bukkit.getOnlinePlayers()) refreshViewer(p);
        if (viewers.isEmpty()) return;
        long now = System.currentTimeMillis();
        long window = (long) d("window-seconds", 120) * 1000L;
        while (!events.isEmpty() && now - events.peekFirst().time() > Math.max(window, 600_000L)) events.removeFirst();

        int detections = 0, blatant = 0, warnings = 0;
        Map<UUID, Integer> perPlayer = new HashMap<>();
        Map<UUID, String> names = new HashMap<>();
        Map<UUID, Map<CheckType, Integer>> perCheck = new HashMap<>();
        Map<CheckType, Integer> checksTotal = new HashMap<>();
        for (Event e : events) {
            if (now - e.time() > window) continue;
            if (e.warning()) { warnings++; continue; }
            detections++;
            if (e.blatant()) blatant++;
            int weight = e.blatant() ? 3 : 1;
            perPlayer.merge(e.player(), weight, Integer::sum);
            names.put(e.player(), e.name());
            perCheck.computeIfAbsent(e.player(), k -> new HashMap<>()).merge(e.type(), 1, Integer::sum);
            checksTotal.merge(e.type(), 1, Integer::sum);
        }
        int suspectsMin = (int) d("suspect-detections", 2);
        long suspects = perPlayer.values().stream().filter(v -> v >= suspectsMin).count();

        // najbardziej podejrzany gracz w oknie
        UUID top = perPlayer.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
        String topName = "-", topCheck = "-", topPing = "-", topCps = "-", topScore = "0", topChecks = "-";
        if (top != null) {
            topName = names.get(top);
            topScore = String.valueOf(perPlayer.get(top));
            var checks = perCheck.get(top);
            topCheck = checks.entrySet().stream().max(Map.Entry.comparingByValue()).map(en -> en.getKey().display()).orElse("-");
            List<String> parts = new ArrayList<>();
            checks.entrySet().stream().sorted((a, c) -> c.getValue() - a.getValue()).limit(3)
                    .forEach(en -> parts.add(en.getKey().display() + " x" + en.getValue()));
            topChecks = String.join(", ", parts);
            Player tp = Bukkit.getPlayer(top);
            if (tp != null) {
                topPing = String.valueOf(tp.getPing());
                topCps = String.valueOf(plugin.clicks().cps(plugin.data(tp)));
            } else {
                topPing = "offline";
                topCps = "-";
            }
        }
        String topCheckServer = checksTotal.entrySet().stream().max(Map.Entry.comparingByValue())
                .map(en -> en.getKey().display() + " x" + en.getValue()).orElse("-");

        int yellow = (int) d("yellow-detections", 3);
        int red = (int) d("red-detections", 10);
        String status;
        BossBar.Color color;
        if (blatant > 0 || detections >= red) { status = msg("status-red", "<red><bold>ALARM"); color = BossBar.Color.RED; }
        else if (detections >= yellow) { status = msg("status-yellow", "<yellow>PODEJRZANE"); color = BossBar.Color.YELLOW; }
        else { status = msg("status-green", "<green>SPOKOJNIE"); color = BossBar.Color.GREEN; }

        double tps = Math.min(20.0, Bukkit.getTPS()[0]);
        String tpsColor = tps >= 19 ? "<green>" : tps >= 17 ? "<yellow>" : "<red>";
        String lastText = last == null ? "-" : last.name() + " - " + last.type().display();
        String lastAgo = last == null ? "-" : ago(now - last.time());

        Map<String, String> ph = new HashMap<>();
        ph.put("%name%", plugin.settings().name);
        ph.put("%status%", status);
        ph.put("%detections%", String.valueOf(detections));
        ph.put("%blatant%", String.valueOf(blatant));
        ph.put("%warnings%", String.valueOf(warnings));
        ph.put("%suspects%", String.valueOf(suspects));
        ph.put("%window%", String.valueOf(window / 1000));
        ph.put("%top_player%", topName);
        ph.put("%top_check%", topCheck);
        ph.put("%top_checks%", topChecks);
        ph.put("%top_score%", topScore);
        ph.put("%top_ping%", topPing);
        ph.put("%top_cps%", topCps);
        ph.put("%server_top_check%", topCheckServer);
        ph.put("%last%", lastText);
        ph.put("%last_info%", last == null ? "-" : last.info());
        ph.put("%last_ago%", lastAgo);
        ph.put("%tps%", tpsColor + String.format("%.1f", tps));
        ph.put("%online%", String.valueOf(Bukkit.getOnlinePlayers().size()));
        ph.put("%bans%", String.valueOf(bansSession));
        ph.put("%total%", String.valueOf(detectionsSession));

        List<String> pages = cfg() == null ? List.of() : cfg().getStringList("pages");
        if (pages.isEmpty()) pages = List.of("<gold><bold>%name%</bold></gold> <dark_gray>|</dark_gray> %status%");
        // strona "top" ma sens tylko, gdy ktos jest podejrzany - inaczej pomijamy strony z %top_
        List<String> usable = new ArrayList<>();
        for (String pg : pages) if (top != null || !pg.contains("%top_")) usable.add(pg);
        if (usable.isEmpty()) usable = pages;
        int pageTicks = (int) Math.max(20, d("page-seconds", 5) * 20);
        long interval = Math.max(5, (long) d("update-interval-ticks", 20));
        tickCounter += (int) interval;
        String page = usable.get((tickCounter / pageTicks) % usable.size());
        for (var en : ph.entrySet()) {
            String v = en.getKey().equals("%status%") || en.getKey().equals("%tps%") ? en.getValue() : mm.escapeTags(en.getValue());
            page = page.replace(en.getKey(), v);
        }
        bar.name(mm.deserialize(page));
        bar.color(color);
        bar.progress((float) Math.max(0.0, Math.min(1.0, detections / (double) Math.max(1, red))));
    }

    private String msg(String key, String def) {
        var c = cfg();
        return c == null ? def : c.getString("status." + key.replace("status-", ""), def);
    }

    private static String ago(long ms) {
        long s = ms / 1000;
        if (s < 60) return s + "s temu";
        if (s < 3600) return (s / 60) + " min temu";
        return (s / 3600) + " h temu";
    }
}
