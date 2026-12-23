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
            this.plugin.gui().raportReload(commandSender);
            return true;
        }

        // KALIBRACJA: test czysty vs test cheat -> AC sam policzy co blokowac
        if (sub.equals("test") || sub.equals("kalibracja")) {
            boolean ok = commandSender.hasPermission("bellhubac.admin")
                    || this.can(commandSender, "reload") || !(commandSender instanceof Player);
            if (!ok) { this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144.")); return true; }
            this.test(commandSender, args);
            return true;
        }

        // /ac historia <nick> - co gracz robil (z historia.log)
        if (sub.equals("historia") || sub.equals("history")) {
            if (!commandSender.hasPermission("bellhubac.admin") && !this.can(commandSender, "list")) {
                this.send(commandSender, this.msg("no-permission", "<red>Brak uprawnie\u0144."));
                return true;
            }
            if (args.length < 2) {
                this.send(commandSender, "<gray>U\u017cycie: <white>/ac historia <nick>");
                return true;
            }
            if (this.plugin.banLista() != null) this.plugin.banLista().pokazHistorie(commandSender, args[1]);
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

    /** /ac test czysty|cheat [nick], stop, wynik, zastosuj - kalibracja progow na jednym graczu. */
    private void test(CommandSender s, String[] args) {
        Kalibracja kal = this.plugin.kalibracja();
        String co = args.length >= 2 ? args[1].toLowerCase() : "";
        switch (co) {
            case "czysty", "cheat" -> {
                Player kto = args.length >= 3 ? org.bukkit.Bukkit.getPlayerExact(args[2]) : (s instanceof Player p ? p : null);
                if (kto == null) {
                    this.send(s, args.length >= 3 ? "<red>Nie ma online gracza: <white>" + args[2] : "<gray>Z konsoli podaj nick: <white>/ac test " + co + " <nick>");
                    return;
                }
                if (this.plugin.ruch() == null) {
                    this.send(s, "<red>Antycheat nie jest aktywny, wi\u0119c nie ma czego mierzy\u0107.");
                    return;
                }
                boolean czysty = co.equals("czysty");
                kal.start(czysty ? Kalibracja.Tryb.CZYSTY : Kalibracja.Tryb.CHEAT, kto);
                String opis = czysty
                        ? "<green><bold>TEST CZYSTY</bold></green> <gray>- przez 1-2 minuty biegaj, skacz i walcz <white>BEZ cheat\u00f3w</white>. Potem <white>/ac test cheat"
                        : "<red><bold>TEST CHEAT</bold></red> <gray>- w\u0142\u0105cz cheaty i u\u017cywaj ich. Teraz nie cofam i nie banuj\u0119. Potem <white>/ac test wynik";
                this.send(kto, opis);
                if (kto != s) this.send(s, "<gray>Test (" + co + ") zacz\u0119ty dla <white>" + kto.getName());
            }
            case "stop" -> {
                kal.stop();
                this.send(s, "<gray>Test zatrzymany. Por\u00f3wnanie: <white>/ac test wynik");
            }
            case "wynik" -> {
                kal.stop();
                this.send(s, "<gold><bold>Czysty kontra cheat</bold></gold> <gray>(" + kal.testerNick() + ")");
                boolean cos = false;
                for (String m : Kalibracja.METRYKI) {
                    if (kal.czysteProbki(m) <= 0 && kal.cheatProbki(m) <= 0) continue;
                    cos = true;
                    boolean r = kal.rozroznialna(m);
                    this.send(s, (r ? "<green>[OK] " : "<red>[X] ") + "<white>" + m + "</white> <gray>czysty "
                            + String.format(java.util.Locale.US, "%.3f", kal.czystyMax(m)) + ", cheat " + String.format(java.util.Locale.US, "%.3f", kal.cheatMax(m))
                            + (r ? ", nowy pr\u00f3g <yellow>" + String.format(java.util.Locale.US, "%.3f", kal.proponowanyProg(m)) : " <red>(nie wida\u0107 r\u00f3\u017cnicy)"));
                }
                this.send(s, cos ? "<gray>Zapisz progi: <white>/ac test zastosuj" : "<gray>Brak danych. Zacznij od <white>/ac test czysty");
            }
            case "zastosuj" -> {
                kal.stop();
                this.send(s, "<green><bold>Kalibracja zapisana:");
                for (String l : this.plugin.konfigAC().zastosujKalibracje(kal)) this.send(s, "<gray>- " + l);
            }
            default -> this.send(s, "<gold>Kalibracja:</gold> <white>/ac test czysty</white>, potem <white>/ac test cheat</white>, <white>/ac test wynik</white> i <white>/ac test zastosuj");
        }
    }

    public List<String> onTabComplete(CommandSender commandSender, Command command, String label, String[] args) {
        ArrayList<String> lista = new ArrayList<String>();
        if (args.length == 1) {
            for (String s : List.of("id", "gui", "list", "historia", "nazwa", "alerts", "bossbar", "test", "reload")) {
                if (s.startsWith(args[0].toLowerCase())) lista.add(s);
            }
        } else if (args.length == 2) {
            String s0 = args[0].toLowerCase();
            if (s0.equals("alerts") || s0.equals("alerty") || s0.equals("bossbar") || s0.equals("boss")) {
                for (String s : List.of("on", "off")) if (s.startsWith(args[1].toLowerCase())) lista.add(s);
            } else if (s0.equals("test") || s0.equals("kalibracja")) {
                for (String s : List.of("czysty", "cheat", "stop", "wynik", "zastosuj")) if (s.startsWith(args[1].toLowerCase())) lista.add(s);
            } else if (s0.equals("historia") || s0.equals("debug")) {
                return null;    // nicki graczy online
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("test")) {
            return null;
        }
        return lista;
    }
}
