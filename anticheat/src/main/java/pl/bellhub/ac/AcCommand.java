package pl.bellhub.ac;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import pl.bellhub.ac.check.CheckType;

import java.util.ArrayList;
import java.util.List;

/** /ac alerts | info <gracz> | reset <gracz> | reload */
public final class AcCommand implements TabExecutor {

    private final BellHubAC plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();

    public AcCommand(BellHubAC plugin) {
        this.plugin = plugin;
    }

    private void send(CommandSender to, String text) {
        to.sendMessage(mm.deserialize(plugin.settings().prefix + text));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase();
        switch (sub) {
            case "alerts" -> {
                if (!(sender instanceof Player p) || !p.hasPermission("bellhubac.alerts")) {
                    send(sender, plugin.settings().message("no-permission", "<red>Brak uprawnien."));
                    return true;
                }
                var off = plugin.violations().alertsDisabled;
                if (off.remove(p.getUniqueId())) {
                    send(p, plugin.settings().message("alerts-on", "<green>Alerty wlaczone."));
                } else {
                    off.add(p.getUniqueId());
                    send(p, plugin.settings().message("alerts-off", "<red>Alerty wylaczone."));
                }
            }
            case "debug" -> {
                if (!(sender instanceof Player p) || !admin(sender)) return true;
                if (plugin.debugPlayers().remove(p.getUniqueId())) send(p, "<red>Debug wylaczony.");
                else {
                    plugin.debugPlayers().add(p.getUniqueId());
                    send(p, "<green>Debug wlaczony - zobaczysz analize kazdego swojego uderzenia.");
                }
            }
            case "reload" -> {
                if (!admin(sender)) return true;
                plugin.reload();
                send(sender, plugin.settings().message("reloaded", "<green>Config przeladowany."));
            }
            case "info", "reset" -> {
                if (!admin(sender)) return true;
                if (args.length < 2) {
                    send(sender, "<gray>Uzycie: <white>/ac " + sub + " <gracz>");
                    return true;
                }
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    send(sender, plugin.settings().message("player-not-found", "<red>Nie ma takiego gracza online."));
                    return true;
                }
                PlayerData d = plugin.data(target);
                if (sub.equals("reset")) {
                    d.resetViolations();
                    send(sender, plugin.settings().message("reset", "<green>Wyzerowano punkty gracza %player%.")
                            .replace("%player%", target.getName()));
                    return true;
                }
                send(sender, "<gray>Gracz: <white>" + target.getName() + "</white> | ping: <white>" + target.getPing()
                        + "ms</white> | CPS: <white>" + plugin.clicks().cps(d) + "</white> | wersja klienta: <white>"
                        + target.getClientBrandName() + "</white>");
                StringBuilder sb = new StringBuilder();
                for (CheckType t : CheckType.values()) {
                    double v = d.vl(t);
                    if (v > 0) sb.append("<red>").append(t.display()).append("</red> <yellow>")
                            .append((int) Math.floor(v)).append("</yellow>  ");
                }
                send(sender, sb.isEmpty() ? "<green>Brak naruszen." : "<gray>Naruszenia: " + sb);
            }
            default -> {
                send(sender, "<gray>/ac alerts <dark_gray>-</dark_gray> wlacz/wylacz alerty");
                send(sender, "<gray>/ac info <gracz> <dark_gray>-</dark_gray> punkty, ping, CPS gracza");
                send(sender, "<gray>/ac reset <gracz> <dark_gray>-</dark_gray> wyzeruj punkty");
                send(sender, "<gray>/ac reload <dark_gray>-</dark_gray> przeladuj config");
                send(sender, "<gray>/ac debug <dark_gray>-</dark_gray> pokazuje analize Twoich uderzen (do testow)");
            }
        }
        return true;
    }

    private boolean admin(CommandSender sender) {
        if (sender.hasPermission("bellhubac.admin")) return true;
        send(sender, plugin.settings().message("no-permission", "<red>Brak uprawnien."));
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String s : List.of("alerts", "info", "reset", "reload", "debug")) if (s.startsWith(args[0].toLowerCase())) out.add(s);
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("info") || args[0].equalsIgnoreCase("reset"))) {
            for (Player p : Bukkit.getOnlinePlayers()) if (p.getName().toLowerCase().startsWith(args[1].toLowerCase())) out.add(p.getName());
        }
        return out;
    }
}
