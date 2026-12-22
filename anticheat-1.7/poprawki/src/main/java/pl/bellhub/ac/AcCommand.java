package pl.bellhub.ac;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.util.Kolory;

/**
 * 1.7.59: caly antycheat w GUI (/bellhubac gui). Zostaja TYLKO dwie komendy licencji,
 * bo sa potrzebne do wdrazania na innych serwerach:
 *   /ac id            - pokazuje ID serwera (do wygenerowania licencji)
 *   /ac acces <klucz> - aktywuje plugin licencja
 * Wszystko inne (checki, tryb nauki, reload, alerty, bossbar) jest w GUI.
 */
public final class AcCommand implements TabExecutor {
    private final BellHubAC plugin;

    public AcCommand(BellHubAC bellHubAC) {
        this.plugin = bellHubAC;
    }

    private String msg(String string, String string2) {
        return this.plugin.settings().message(string, string2);
    }

    private void send(CommandSender commandSender, String string) {
        commandSender.sendMessage(Kolory.tekst(this.plugin.settings().prefix + string));
    }

    private boolean can(CommandSender s, String perm) {
        return s.hasPermission("bellhubac.command." + perm) || s.hasPermission("bellhubac.admin");
    }

    public boolean onCommand(CommandSender commandSender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase();

        // /ac id - pokaz ID serwera (do generowania licencji)
        if (sub.equals("id")) {
            if (!this.can(commandSender, "id")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            String idSerwera = this.plugin.licencja().serverId();
            this.send(commandSender, "<gray>ID tego serwera: <click:copy_to_clipboard:'" + idSerwera
                    + "'><hover:show_text:'<green>Kliknij, aby skopiowac'><white><u>" + idSerwera + "</u></white></hover></click>");
            this.send(commandSender, "<gray>Kliknij ID powyzej - skopiuje sie samo. Wyslij je wlascicielowi do licencji.");
            return true;
        }

        // /ac acces <klucz> - aktywuj licencja
        if (sub.equals("acces") || sub.equals("access")) {
            if (!this.can(commandSender, "acces")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            if (args.length < 2) {
                this.send(commandSender, "<gray>U\u017cycie: <white>/ac acces <klucz></white>");
                this.send(commandSender, "<gray>ID tego serwera: <white>" + this.plugin.licencja().serverId());
                return true;
            }
            if (this.plugin.licencja().aktywny()) {
                this.send(commandSender, "<green>Licencja jest ju\u017c aktywna. Plugin dzia\u0142a.");
                return true;
            }
            String klucz = String.join("", Arrays.copyOfRange(args, 1, args.length)).replaceAll("\\s+", "");
            String err = this.plugin.licencja().zastosuj(klucz);
            if (err != null) {
                this.send(commandSender, "<red>Licencja odrzucona: <white>" + err);
                return true;
            }
            this.plugin.aktywuj();
            this.send(commandSender, "<green>Licencja OK! BellHubAC w\u0142\u0105czony na tym serwerze. Checki dzialaja.");
            return true;
        }

        // ===== Panel administratora: /anticheat info|violations|reset|reload|alerts =====
        if (sub.equals("reload")) {
            if (!this.can(commandSender, "reload") && !commandSender.hasPermission("bellhubac.admin")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            this.plugin.reloadConfig();
            this.send(commandSender, "<green>Przeladowano konfiguracje (config + anticheat.yml).");
            return true;
        }
        if (sub.equals("alerts") || sub.equals("alerty")) {
            if (!(commandSender instanceof Player)) {
                this.send(commandSender, "<gray>Alerty on/off dziala tylko w grze.");
                return true;
            }
            if (!commandSender.hasPermission("bellhubac.admin") && !commandSender.hasPermission("bellhubac.alerts")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            java.util.UUID uid = ((Player) commandSender).getUniqueId();
            boolean wlacz = args.length >= 2 ? args[1].equalsIgnoreCase("on")
                    : this.plugin.violations().alertsDisabled.contains(uid);
            if (wlacz) {
                this.plugin.violations().alertsDisabled.remove(uid);
                this.send(commandSender, "<green>Alerty antycheata: WLACZONE.");
            } else {
                this.plugin.violations().alertsDisabled.add(uid);
                this.send(commandSender, "<yellow>Alerty antycheata: WYLACZONE.");
            }
            return true;
        }
        if (sub.equals("violations") || sub.equals("vl") || sub.equals("info")) {
            if (!commandSender.hasPermission("bellhubac.admin") && !this.can(commandSender, "violations")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            if (args.length < 2) {
                this.send(commandSender, "<gray>Uzycie: <white>/anticheat " + sub + " <gracz>");
                return true;
            }
            Player cel = org.bukkit.Bukkit.getPlayerExact(args[1]);
            java.util.UUID uid = cel != null ? cel.getUniqueId()
                    : org.bukkit.Bukkit.getOfflinePlayer(args[1]).getUniqueId();
            String nick = cel != null ? cel.getName() : args[1];
            if (sub.equals("info")) {
                this.send(commandSender, "<gray>Gracz <white>" + nick + "</white> | aktywny antycheat: "
                        + (this.plugin.aktywowany() ? "<green>TAK" : "<red>NIE")
                        + " <gray>| online: " + (cel != null ? "<green>tak" : "<gray>nie"));
            }
            java.util.Map<pl.bellhub.ac.check.CheckType, Integer> vl = this.plugin.violations().naruszeniaMapa(uid);
            if (vl.isEmpty()) {
                this.send(commandSender, "<gray>Naruszenia <white>" + nick + "</white>: <green>brak (0).");
            } else {
                StringBuilder sb = new StringBuilder();
                for (java.util.Map.Entry<pl.bellhub.ac.check.CheckType, Integer> en : vl.entrySet()) {
                    if (sb.length() > 0) sb.append("<gray>, ");
                    sb.append("<white>").append(en.getKey().display()).append(" <yellow>").append(en.getValue());
                }
                this.send(commandSender, "<gray>Naruszenia <white>" + nick + "</white>: " + sb);
            }
            return true;
        }
        if (sub.equals("reset")) {
            if (!commandSender.hasPermission("bellhubac.admin") && !this.can(commandSender, "reset")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            if (args.length < 2) {
                this.send(commandSender, "<gray>Uzycie: <white>/anticheat reset <gracz>");
                return true;
            }
            Player cel = org.bukkit.Bukkit.getPlayerExact(args[1]);
            java.util.UUID uid = cel != null ? cel.getUniqueId()
                    : org.bukkit.Bukkit.getOfflinePlayer(args[1]).getUniqueId();
            String nick = cel != null ? cel.getName() : args[1];
            this.plugin.violations().resetNaruszenia(uid);
            this.send(commandSender, "<green>Zresetowano naruszenia (VL) gracza <white>" + nick + "</white>.");
            return true;
        }
        if (sub.equals("history") || sub.equals("historia")) {
            if (!commandSender.hasPermission("bellhubac.admin") && !this.can(commandSender, "history")
                    && !this.can(commandSender, "violations")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            if (args.length < 2) {
                this.send(commandSender, "<gray>Uzycie: <white>/anticheat history <gracz>");
                return true;
            }
            java.util.List<String> h = this.plugin.violations().historiaGracza(args[1], 10);
            if (h.isEmpty()) {
                this.send(commandSender, "<gray>Historia <white>" + args[1] + "</white>: <green>brak wpisow.");
            } else {
                this.send(commandSender, "<gray>Ostatnie alerty <white>" + args[1] + "</white> (" + h.size() + "):");
                for (String l : h) this.send(commandSender, "<dark_gray>- <gray>" + l);
            }
            return true;
        }
        if (sub.equals("unban") || sub.equals("odban")) {
            if (!commandSender.hasPermission("bellhubac.admin") && !this.can(commandSender, "unban")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            if (args.length < 2) {
                this.send(commandSender, "<gray>Uzycie: <white>/anticheat unban <gracz>");
                return true;
            }
            Player cel = org.bukkit.Bukkit.getPlayerExact(args[1]);
            java.util.UUID uid = cel != null ? cel.getUniqueId()
                    : org.bukkit.Bukkit.getOfflinePlayer(args[1]).getUniqueId();
            String nick = cel != null ? cel.getName() : args[1];
            this.plugin.violations().odbanuj(nick, uid);
            this.send(commandSender, "<green>Odbanowano <white>" + nick + "</white> i wyczyszczono liczniki.");
            return true;
        }

        // wszystko inne (brak argumentu lub 'gui') -> otworz panel GUI
        if (!(commandSender instanceof Player)) {
            this.send(commandSender, "<gray>Panel otworzysz w grze: <white>/bellhubac gui");
            return true;
        }
        Player player = (Player)commandSender;
        if (!(player.hasPermission("bellhubac.admin")
                || player.hasPermission("bellhubac.command.id")
                || player.hasPermission("bellhubac.command.reload")
                || player.hasPermission("bellhubac.bossbar"))) {
            this.send(player, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
            return true;
        }
        if (!this.plugin.aktywowany()) {
            this.send(player, "<red><bold>BellHubAC nie jest aktywny - brak licencji!</bold></red> Plugin nikogo nie sprawdza.");
            this.send(player, "<gray>Pokaz ID: <white>/ac id</white> -> wyslij wlascicielowi -> aktywuj <white>/ac acces <klucz>");
            return true;
        }
        if (this.plugin.gui() == null) {
            this.send(player, "<red>Panel jeszcze si\u0119 nie uruchomi\u0142. Spr\u00f3buj za chwil\u0119.");
            return true;
        }
        this.plugin.gui().otworz(player);
        return true;
    }

    public List<String> onTabComplete(CommandSender commandSender, Command command, String label, String[] args) {
        ArrayList<String> lista = new ArrayList<String>();
        if (args.length == 1) {
            for (String s : List.of("gui", "info", "violations", "reset", "history", "unban", "reload", "alerts", "id", "acces")) {
                if (s.startsWith(args[0].toLowerCase())) lista.add(s);
            }
        } else if (args.length == 2) {
            String s0 = args[0].toLowerCase();
            if (s0.equals("alerts") || s0.equals("alerty")) {
                for (String s : List.of("on", "off")) if (s.startsWith(args[1].toLowerCase())) lista.add(s);
            } else if (s0.equals("info") || s0.equals("violations") || s0.equals("vl") || s0.equals("reset")
                    || s0.equals("history") || s0.equals("historia") || s0.equals("unban") || s0.equals("odban")) {
                for (Player pl : org.bukkit.Bukkit.getOnlinePlayers()) {
                    if (pl.getName().toLowerCase().startsWith(args[1].toLowerCase())) lista.add(pl.getName());
                }
            }
        }
        return lista;
    }
}
