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
            this.send(commandSender, "<green>Licencja OK! Vexorac w\u0142\u0105czony na tym serwerze. Checki dzialaja.");
            return true;
        }

        // /ac flydebug [nick] - wlacz/wylacz podglad wartosci Fly na czacie (diagnostyka).
        // Mozna z konsoli z nickiem (gdy latasz na koncie bez OP): /ac flydebug TwojNick
        if (sub.equals("flydebug") || sub.equals("debug")) {
            boolean adminOk = commandSender.hasPermission("bellhubac.admin")
                    || this.can(commandSender, "reload") || !(commandSender instanceof Player);
            if (!adminOk) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            org.bukkit.entity.Player cel;
            if (args.length >= 2) {
                cel = org.bukkit.Bukkit.getPlayerExact(args[1]);
                if (cel == null) {
                    this.send(commandSender, "<red>Nie ma online gracza: <white>" + args[1]);
                    return true;
                }
            } else if (commandSender instanceof Player) {
                cel = (Player) commandSender;
            } else {
                this.send(commandSender, "<gray>Z konsoli podaj nick: <white>/ac flydebug <nick>");
                return true;
            }
            java.util.UUID id = cel.getUniqueId();
            java.util.Set<java.util.UUID> dbg = this.plugin.debugPlayers();
            if (dbg.contains(id)) {
                dbg.remove(id);
                this.send(commandSender, "<gray>Fly debug dla <white>" + cel.getName() + "<gray>: <red>WYLACZONY");
            } else {
                dbg.add(id);
                this.send(commandSender, "<gray>Fly debug dla <white>" + cel.getName()
                        + "<gray>: <green>WLACZONY <gray>- niech lata i patrzy na czat, zrob screena.");
                cel.sendMessage(pl.bellhub.ac.util.Kolory.tekst("<gray>[AC] Fly debug wlaczony - lataj, obserwuj czat."));
            }
            return true;
        }

        // ===== Komendy (Mateusz): id, gui, list, nazwa, alerts, bossbar (+ ukryte acces/reload) =====

        // /ac list - GUI zbanowanych graczy (za co i kiedy); klik = odbanuj
        if (sub.equals("list") || sub.equals("lista") || sub.equals("bany")) {
            if (!(commandSender instanceof Player)) {
                this.send(commandSender, "<gray>Liste otworzysz w grze: <white>/ac list");
                return true;
            }
            if (!commandSender.hasPermission("bellhubac.admin") && !this.can(commandSender, "list")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            if (this.plugin.banLista() == null) {
                this.send(commandSender, "<red>Lista jeszcze niegotowa, sprobuj za chwile.");
                return true;
            }
            this.plugin.banLista().otworz((Player) commandSender);
            return true;
        }

        // /ac nazwa <nazwa> - ustaw nazwe antycheata (alerty, ban) i zapisz do configu
        if (sub.equals("nazwa") || sub.equals("name")) {
            if (!commandSender.hasPermission("bellhubac.admin") && !this.can(commandSender, "nazwa")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            if (args.length < 2) {
                String teraz = this.plugin.konfigAC() != null ? this.plugin.konfigAC().nazwaAC : "Vexorac";
                this.send(commandSender, "<gray>Obecna nazwa: <white>" + teraz
                        + "</white> <gray>| Uzycie: <white>/ac nazwa <nowa nazwa>");
                return true;
            }
            String nowa = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
            if (this.plugin.konfigAC() == null) {
                this.send(commandSender, "<red>Konfiguracja niegotowa.");
                return true;
            }
            this.plugin.konfigAC().ustawNazwa(nowa);
            // ustaw tez na zywo nazwe na bossbarze (%name% = settings.name) i w prefixie
            this.plugin.zastosujNazwe();
            this.send(commandSender, "<green>Nazwa antycheata ustawiona na <white>" + nowa
                    + "</white><green>. Widac ja w alertach, powodzie bana i na bossbarze.");
            return true;
        }

        // /ac alerts [on|off] - pokazuj alerty na chacie
        if (sub.equals("alerts") || sub.equals("alerty")) {
            if (!(commandSender instanceof Player)) {
                this.send(commandSender, "<gray>Alerty on/off dziala tylko w grze.");
                return true;
            }
            if (!commandSender.hasPermission("bellhubac.admin") && !commandSender.hasPermission("bellhubac.alerts")
                    && !this.can(commandSender, "alerts")) {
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

        // /ac bossbar [on|off] - wlacz/wylacz bossbar dla siebie
        if (sub.equals("bossbar") || sub.equals("boss")) {
            if (!(commandSender instanceof Player)) {
                this.send(commandSender, "<gray>Bossbar dziala tylko w grze.");
                return true;
            }
            if (!commandSender.hasPermission("bellhubac.admin") && !commandSender.hasPermission("bellhubac.bossbar")
                    && !this.can(commandSender, "bossbar")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            boolean widoczny = this.plugin.bossBar().toggle((Player) commandSender,
                    args.length >= 2 ? args[1] : null);
            this.send(commandSender, widoczny ? "<green>Bossbar: WLACZONY." : "<yellow>Bossbar: WYLACZONY.");
            return true;
        }

        // /ac reload - UKRYTE (nie w liscie), przeladowuje config/anticheat.yml
        if (sub.equals("reload")) {
            if (!this.can(commandSender, "reload") && !commandSender.hasPermission("bellhubac.admin")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            this.plugin.reloadConfig();
            this.send(commandSender, "<green>Przeladowano konfiguracje (config + anticheat.yml).");
            return true;
        }

        // KALIBRACJA: test czysty vs test cheat -> AC sam policzy co blokowac
        if (sub.equals("test") || sub.equals("kalibracja")) {
            boolean ok = commandSender.hasPermission("bellhubac.admin")
                    || this.can(commandSender, "reload") || !(commandSender instanceof Player);
            if (!ok) { this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144.")); return true; }
            pl.bellhub.ac.Kalibracja kal = this.plugin.kalibracja();
            String tryb = args.length >= 2 ? args[1].toLowerCase() : "";
            if (tryb.equals("czysty") || tryb.equals("clean")) {
                kal.wyczysc(true, false);
                kal.ustawTryb(pl.bellhub.ac.Kalibracja.Tryb.CZYSTY);
                this.send(commandSender, "<green><bold>TEST CZYSTY</bold></green> <gray>- lataj/biegaj BEZ cheatow. Potem: <white>/ac test cheat");
                return true;
            }
            if (tryb.equals("cheat") || tryb.equals("cheaty")) {
                kal.wyczysc(false, true);
                kal.ustawTryb(pl.bellhub.ac.Kalibracja.Tryb.CHEAT);
                this.send(commandSender, "<red><bold>TEST CHEAT</bold></red> <gray>- wlacz cheaty i uzywaj ich. Potem: <white>/ac test wynik");
                return true;
            }
            if (tryb.equals("stop")) {
                kal.ustawTryb(pl.bellhub.ac.Kalibracja.Tryb.WYLACZONY);
                this.send(commandSender, "<gray>Test zatrzymany. <white>/ac test wynik</white> pokaze porownanie.");
                return true;
            }
            if (tryb.equals("wynik") || tryb.equals("porownaj")) {
                kal.ustawTryb(pl.bellhub.ac.Kalibracja.Tryb.WYLACZONY);
                this.send(commandSender, "<gold><bold>── Kalibracja: czysty vs cheat ──");
                for (String m : pl.bellhub.ac.Kalibracja.METRYKI) {
                    if (kal.czysteProbki(m) <= 0 && kal.cheatProbki(m) <= 0) continue;
                    boolean r = kal.rozroznialna(m);
                    this.send(commandSender, (r ? "<green>[OK] " : "<red>[X] ") + "<white>" + m + "</white> <gray>czysty="
                            + String.format("%.2f", kal.czystyMax(m)) + " cheat=" + String.format("%.2f", kal.cheatMax(m))
                            + (r ? " <gray>-> prog <yellow>" + String.format("%.2f", kal.proponowanyProg(m)) : " <red>(nierozroznialne)"));
                }
                this.send(commandSender, "<gray>Zastosuj progi: <white>/ac test zastosuj");
                return true;
            }
            if (tryb.equals("zastosuj") || tryb.equals("apply")) {
                kal.ustawTryb(pl.bellhub.ac.Kalibracja.Tryb.WYLACZONY);
                java.util.List<String> rap = this.plugin.konfigAC().zastosujKalibracje(kal);
                this.send(commandSender, "<green><bold>Zastosowano kalibracje:");
                for (String l : rap) this.send(commandSender, "<gray>- " + l);
                return true;
            }
            this.send(commandSender, "<gold>Kalibracja:</gold> <white>/ac test czysty</white> -> <white>/ac test cheat</white> -> <white>/ac test wynik</white> -> <white>/ac test zastosuj");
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
            this.send(player, "<red><bold>Vexorac nie jest aktywny - brak licencji!</bold></red> Plugin nikogo nie sprawdza.");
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
            for (String s : List.of("id", "gui", "list", "nazwa", "alerts", "bossbar", "test", "reload")) {
                if (s.startsWith(args[0].toLowerCase())) lista.add(s);
            }
        } else if (args.length == 2) {
            String s0 = args[0].toLowerCase();
            if (s0.equals("alerts") || s0.equals("alerty") || s0.equals("bossbar") || s0.equals("boss")) {
                for (String s : List.of("on", "off")) if (s.startsWith(args[1].toLowerCase())) lista.add(s);
            } else if (s0.equals("test") || s0.equals("kalibracja")) {
                for (String s : List.of("czysty", "cheat", "stop", "wynik", "zastosuj")) if (s.startsWith(args[1].toLowerCase())) lista.add(s);
            }
        }
        return lista;
    }
}
