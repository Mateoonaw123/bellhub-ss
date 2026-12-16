package pl.bellhub.ac;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import pl.bellhub.ac.check.CheckType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * /ac alerts | info | reset | reload | debug | name | prefix | reason | message
 * Kazda komenda ma osobna permisje (pod LuckPerms): bellhubac.command.<komenda>.
 */
public final class AcCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("alerts", "info", "reset", "reload", "debug",
            "name", "prefix", "reason", "message", "bossbar");
    private final BellHubAC plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();

    public AcCommand(BellHubAC plugin) {
        this.plugin = plugin;
    }

    private String msg(String key, String def) {
        return plugin.settings().message(key, def);
    }

    private void send(CommandSender to, String text) {
        to.sendMessage(mm.deserialize(plugin.settings().prefix + text));
    }

    /** Permisja komendy. Stare bellhubac.admin dalej daje wszystkie komendy. */
    private boolean can(CommandSender s, String sub) {
        return s.hasPermission("bellhubac.command." + sub) || s.hasPermission("bellhubac.admin");
    }

    private boolean check(CommandSender s, String sub) {
        if (can(s, sub)) return true;
        send(s, msg("no-permission", "<red>Brak uprawnien."));
        return false;
    }

    private static String join(String[] args, int from) {
        return String.join(" ", Arrays.copyOfRange(args, from, args.length));
    }

    /** Zapisuje wartosc w config.yml i przeladowuje plugin. */
    private void save(String path, String value) {
        plugin.getConfig().set(path, value);
        plugin.saveConfig();
        plugin.reload();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase();
        switch (sub) {
            case "alerts" -> {
                if (!(sender instanceof Player p)) return true;
                if (!p.hasPermission("bellhubac.alerts") && !can(p, "alerts")) {
                    send(p, msg("no-permission", "<red>Brak uprawnien."));
                    return true;
                }
                var off = plugin.violations().alertsDisabled;
                if (off.remove(p.getUniqueId())) send(p, msg("alerts-on", "<green>Alerty wlaczone."));
                else {
                    off.add(p.getUniqueId());
                    send(p, msg("alerts-off", "<red>Alerty wylaczone."));
                }
            }
            case "debug" -> {
                if (!(sender instanceof Player p) || !check(sender, sub)) return true;
                if (plugin.debugPlayers().remove(p.getUniqueId())) send(p, msg("debug-off", "<red>Debug wylaczony."));
                else {
                    plugin.debugPlayers().add(p.getUniqueId());
                    send(p, msg("debug-on", "<green>Debug wlaczony - zobaczysz analize kazdego swojego uderzenia."));
                }
            }
            case "bossbar" -> {
                if (!(sender instanceof Player p) || !check(sender, sub)) return true;
                if (!p.hasPermission("bellhubac.bossbar")) {
                    send(p, msg("no-permission", "<red>Brak uprawnien."));
                    return true;
                }
                boolean on = plugin.bossBar().toggle(p, args.length > 1 ? args[1] : null);
                send(p, on ? msg("bossbar-on", "<green>BossBar wlaczony.") : msg("bossbar-off", "<red>BossBar wylaczony."));
            }
            case "reload" -> {
                if (!check(sender, sub)) return true;
                plugin.reload();
                send(sender, msg("reloaded", "<green>Config przeladowany."));
            }
            case "name" -> {
                if (!check(sender, sub)) return true;
                if (args.length < 2) {
                    send(sender, "<gray>Uzycie: <white>/ac name <nazwa></white> <dark_gray>(teraz: " + mm.escapeTags(plugin.settings().name) + ")");
                    return true;
                }
                save("name", join(args, 1));
                send(sender, msg("changed", "<green>Zmieniono. Tak to teraz wyglada."));
            }
            case "prefix" -> {
                if (!check(sender, sub)) return true;
                if (args.length < 2) {
                    send(sender, "<gray>Uzycie: <white>/ac prefix <tekst></white> - kolory jak w MiniMessage, np. "
                            + mm.escapeTags("<dark_gray>[<gold>%name%</gold>]</dark_gray> ") + " albo /ac prefix reset");
                    return true;
                }
                String v = join(args, 1);
                if (v.equalsIgnoreCase("reset")) v = "<dark_gray>[<red>%name%</red>]</dark_gray> ";
                else if (!v.endsWith(" ")) v = v + " ";
                save("prefix", v);
                send(sender, msg("changed", "<green>Zmieniono. Tak to teraz wyglada."));
            }
            case "reason" -> {
                if (!check(sender, sub)) return true;
                if (args.length < 2) {
                    send(sender, "<gray>Uzycie: <white>/ac reason <powod bana></white> <dark_gray>(teraz: " + mm.escapeTags(plugin.settings().banReason) + ")");
                    return true;
                }
                save("ban.reason", join(args, 1));
                send(sender, msg("changed", "<green>Zmieniono. Tak to teraz wyglada."));
            }
            case "message" -> {
                if (!check(sender, sub)) return true;
                var sec = plugin.getConfig().getConfigurationSection("messages");
                List<String> keys = sec == null ? List.of() : new ArrayList<>(sec.getKeys(false));
                if (args.length < 3 || !keys.contains(args[1])) {
                    send(sender, "<gray>Uzycie: <white>/ac message <klucz> <tekst></white>");
                    send(sender, "<gray>Klucze: <white>" + String.join(", ", keys));
                    return true;
                }
                save("messages." + args[1], join(args, 2));
                send(sender, msg("changed", "<green>Zmieniono. Tak to teraz wyglada."));
            }
            case "info", "reset" -> {
                if (!check(sender, sub)) return true;
                if (args.length < 2) {
                    send(sender, "<gray>Uzycie: <white>/ac " + sub + " <gracz>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    send(sender, msg("player-not-found", "<red>Nie ma takiego gracza online."));
                    return true;
                }
                PlayerData d = plugin.data(target);
                if (sub.equals("reset")) {
                    d.resetViolations();
                    send(sender, msg("reset", "<green>Wyzerowano punkty gracza %player%.").replace("%player%", target.getName()));
                    return true;
                }
                send(sender, "<gray>Gracz: <white>" + target.getName() + "</white> | ping: <white>" + target.getPing()
                        + "ms</white> | CPS: <white>" + plugin.clicks().cps(d) + "</white> | klient: <white>"
                        + mm.escapeTags(String.valueOf(target.getClientBrandName())) + "</white>");
                StringBuilder sb = new StringBuilder();
                for (CheckType t : CheckType.values()) {
                    double v = d.vl(t);
                    if (v > 0) sb.append("<red>").append(t.display()).append("</red> <yellow>")
                            .append((int) Math.floor(v)).append("</yellow>  ");
                }
                send(sender, sb.isEmpty() ? msg("no-violations", "<green>Brak naruszen.") : "<gray>Naruszenia: " + sb);
            }
            default -> {
                boolean any = false;
                for (String[] h : new String[][]{
                        {"alerts", "/ac alerts", "wlacz/wylacz alerty"},
                        {"info", "/ac info <gracz>", "punkty, ping, CPS gracza"},
                        {"reset", "/ac reset <gracz>", "wyzeruj punkty"},
                        {"reload", "/ac reload", "przeladuj config"},
                        {"debug", "/ac debug", "analiza Twoich uderzen (do testow)"},
                        {"bossbar", "/ac bossbar [on|off]", "pokaz/ukryj BossBar antycheata"},
                        {"name", "/ac name <nazwa>", "zmien nazwe antycheata"},
                        {"prefix", "/ac prefix <tekst>", "zmien prefix wiadomosci"},
                        {"reason", "/ac reason <tekst>", "zmien powod bana"},
                        {"message", "/ac message <klucz> <tekst>", "zmien dowolna wiadomosc"}}) {
                    if (can(sender, h[0]) || (h[0].equals("alerts") && sender.hasPermission("bellhubac.alerts"))) {
                        send(sender, "<gray>" + mm.escapeTags(h[1]) + " <dark_gray>-</dark_gray> " + h[2]);
                        any = true;
                    }
                }
                if (!any) send(sender, msg("no-permission", "<red>Brak uprawnien."));
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String s : SUBS) if (s.startsWith(args[0].toLowerCase()) && (can(sender, s)
                    || (s.equals("alerts") && sender.hasPermission("bellhubac.alerts")))) out.add(s);
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("info") || args[0].equalsIgnoreCase("reset"))) {
            for (Player p : Bukkit.getOnlinePlayers()) if (p.getName().toLowerCase().startsWith(args[1].toLowerCase())) out.add(p.getName());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("bossbar")) {
            for (String s : List.of("on", "off")) if (s.startsWith(args[1].toLowerCase())) out.add(s);
        } else if (args.length == 2 && args[0].equalsIgnoreCase("message")) {
            var sec = plugin.getConfig().getConfigurationSection("messages");
            if (sec != null) for (String k : sec.getKeys(false)) if (k.startsWith(args[1])) out.add(k);
        }
        return out;
    }
}
