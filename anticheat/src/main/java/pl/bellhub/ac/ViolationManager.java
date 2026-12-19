package pl.bellhub.ac;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import pl.bellhub.ac.check.CheckType;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Punkty naruszen, alerty dla adminow, kary i log. */
public final class ViolationManager {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final BellHubAC plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    /** Admini, ktorzy WYLACZYLI sobie alerty (domyslnie wlaczone). */
    public final Set<UUID> alertsDisabled = new HashSet<>();

    public ViolationManager(BellHubAC plugin) {
        this.plugin = plugin;
    }

    public void flag(Player player, PlayerData data, CheckType type, String info) {
        flag(player, data, type, info, false);
    }

    /** blatant = bardzo oczywisty cheat ("duzy odpal") - tylko takie wykrycia licza sie do bana. */
    public void flag(Player player, PlayerData data, CheckType type, String info, boolean blatant) {
        data.lastBlatant = blatant;
        flag(player, data, type, blatant ? info + " [RAZACE]" : info, 1.0);
    }

    public void flag(Player player, PlayerData data, CheckType type, String info, double amount) {
        Settings.CheckSettings cs = plugin.settings().check(type);
        if (!cs.enabled || player.hasPermission("bellhubac.bypass")) return;

        // ochrona przed niesluszna kara: najwyzej 1 punkt za ten sam check na sekunde,
        // wiec jeden skok lagu nie nabije od razu kilku punktow
        long nowMs = System.currentTimeMillis();
        Long lastCounted = data.lastCounted.get(type);
        if (lastCounted != null && nowMs - lastCounted < 1000) {
            log(player, type, data.vl(type), info + " (nie liczone - za szybko)");
            return;
        }
        data.lastCounted.put(type, nowMs);
        double vl = data.vl(type) + amount;
        data.vl.put(type, vl);

        if (vl >= cs.alertFromVl) {
            long now = System.currentTimeMillis();
            Long last = data.lastAlert.get(type);
            if (last == null || now - last > 400) {
                data.lastAlert.put(type, now);
                alert(player, type, vl, info);
            }
        }
        log(player, type, vl, info);
        plugin.bossBar().detection(player, type, data.lastBlatant, info);
        punish(player, data, type, cs, vl);
        autoBan(player, data, type);
    }

    /**
     * Wbudowany ban (bez innych pluginow). Zwykle wykrycia tylko blokuja akcje.
     * Do bana licza sie wylacznie RAZACE wykrycia z ostatnich X sekund.
     */
    private void autoBan(Player player, PlayerData data, CheckType type) {
        Settings s = plugin.settings();
        if (!s.banEnabled || data.banned || !data.lastBlatant) return;
        long now = System.currentTimeMillis();
        data.blatantHits.addLast(now);
        while (!data.blatantHits.isEmpty() && now - data.blatantHits.peekFirst() > s.banWindowSeconds * 1000L) {
            data.blatantHits.removeFirst();
        }
        if (data.blatantHits.size() < s.banAfter) return;
        data.banned = true;
        plugin.bossBar().ban(player);
        String summary = data.vl.entrySet().stream()
                .map(e -> e.getKey().display() + " x" + (int) Math.floor(e.getValue()))
                .reduce((a, b) -> a + ", " + b).orElse("");
        plugin.getLogger().warning("BAN " + player.getName() + " na " + s.banDays + " dni (" + summary + ")");
        log(player, type, data.vl(type), "BAN " + s.banDays + "d: " + summary);
        Component note = mm.deserialize(s.prefix + s.message("ban-broadcast",
                        "<red>%player%</red> <gray>zbanowany na <white>%days% dni</white> (%summary%)")
                .replace("%player%", player.getName()).replace("%days%", String.valueOf(s.banDays))
                .replace("%summary%", mm.escapeTags(summary)));
        for (Player admin : Bukkit.getOnlinePlayers()) {
            if (admin.hasPermission("bellhubac.alerts")) admin.sendMessage(note);
        }
        Bukkit.getConsoleSender().sendMessage(note);
        // ban w nastepnym ticku, zeby nie wyrzucac gracza w srodku obslugi zdarzenia
        Bukkit.getScheduler().runTask(plugin, () ->
                player.ban(s.banReason, java.time.Duration.ofDays(s.banDays), s.name, true));
    }

    /** Alert dla adminow bez dodawania punktow. */
    public void alertOnly(Player player, PlayerData data, CheckType type, String info) {
        if (!plugin.settings().check(type).enabled || player.hasPermission("bellhubac.bypass")) return;
        long now = System.currentTimeMillis();
        Long last = data.lastAlert.get(type);
        if (last != null && now - last <= 400) return;
        data.lastAlert.put(type, now);
        alert(player, type, data.vl(type), info);
        log(player, type, data.vl(type), info);
        plugin.bossBar().warning(player, type, info);
    }

    private void alert(Player player, CheckType type, double vl, String info) {
        Settings s = plugin.settings();
        String raw = s.prefix + s.message("alert",
                "<white>%player%</white> <gray>nie przechodzi</gray> <red>%check%</red> <gray>(VL <yellow>%vl%</yellow>)</gray> <dark_gray>%info%</dark_gray>");
        String hover = s.message("alert-hover", "<gray>Ping: <white>%ping%ms</white>\n<gray>Kliknij, aby sie przeteleportowac");
        Component msg = mm.deserialize(fill(raw, player, type, vl, info))
                .hoverEvent(HoverEvent.showText(mm.deserialize(fill(hover, player, type, vl, info))))
                .clickEvent(ClickEvent.runCommand("/tp " + player.getName()));
        for (Player admin : Bukkit.getOnlinePlayers()) {
            if (admin.hasPermission("bellhubac.alerts") && !alertsDisabled.contains(admin.getUniqueId())) {
                admin.sendMessage(msg);
            }
        }
        Bukkit.getConsoleSender().sendMessage(msg);
    }

    private String fill(String text, Player player, CheckType type, double vl, String info) {
        return text.replace("%player%", player.getName())
                .replace("%check%", type.display())
                .replace("%vl%", String.valueOf((int) Math.floor(vl)))
                .replace("%info%", mm.escapeTags(info == null ? "" : info))
                .replace("%ping%", String.valueOf(player.getPing()));
    }

    private void punish(Player player, PlayerData data, CheckType type, Settings.CheckSettings cs, double vl) {
        Set<Integer> done = data.punished.computeIfAbsent(type, k -> new HashSet<>());
        for (Map.Entry<Integer, List<String>> entry : cs.punishments.headMap((int) Math.floor(vl), true).entrySet()) {
            if (!done.add(entry.getKey())) continue;
            for (String cmd : entry.getValue()) {
                String command = cmd.replace("%player%", player.getName())
                        .replace("%vl%", String.valueOf((int) Math.floor(vl)))
                        .replace("%check%", type.display());
                if (command.startsWith("/")) command = command.substring(1);
                plugin.getLogger().info("Kara dla " + player.getName() + ": " + command);
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
            }
        }
    }

    /** Co "decay-every-seconds" zmniejsza punkty. */
    public void decay() {
        for (PlayerData data : plugin.allData()) {
            Iterator<Map.Entry<CheckType, Double>> it = data.vl.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<CheckType, Double> e = it.next();
                double value = e.getValue() - plugin.settings().check(e.getKey()).decay;
                if (value <= 0) {
                    it.remove();
                    data.punished.remove(e.getKey());
                } else {
                    e.setValue(value);
                    Set<Integer> done = data.punished.get(e.getKey());
                    if (done != null) done.removeIf(level -> level > value);
                }
            }
        }
    }

    private void log(Player player, CheckType type, double vl, String info) {
        if (!plugin.settings().logToFile) return;
        String line = "[" + LocalDateTime.now().format(TIME) + "] " + player.getName() + " " + type.display()
                + " VL=" + String.format("%.1f", vl) + " ping=" + player.getPing() + " " + (info == null ? "" : info)
                + System.lineSeparator();
        File file = new File(plugin.getDataFolder(), "violations.log");
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            synchronized (ViolationManager.class) {
                try (BufferedWriter w = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                    w.write(line);
                } catch (IOException ignored) {
                }
            }
        });
    }
}
