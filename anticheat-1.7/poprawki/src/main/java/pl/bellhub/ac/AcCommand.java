package pl.bellhub.ac;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import pl.bellhub.ac.Vexorac;
import pl.bellhub.ac.util.Kolory;

/**
 * Komendy antycheata. Wszystko da sie zrobic w /ac gui albo wpisac: /ac pomoc pokazuje liste.
 * Licencje mozna tylko pokazac (/ac id) i wlaczyc (/ac acces <klucz>), nie ma komendy, ktora ja usuwa.
 */
public final class AcCommand implements TabExecutor {
    private final Vexorac plugin;

    public AcCommand(Vexorac vexorac) {
        this.plugin = vexorac;
    }

    private String msg(String string, String string2) {
        return this.plugin.settings().message(string, string2);
    }

    private void send(CommandSender commandSender, String string) {
        GuiMenu.powiedz(commandSender, this.plugin.settings().prefix + string);
    }

    /** "on"/"tak"/"wlacz" = true, "off"/"nie"/"wylacz" = false, brak albo cos innego = null (przelacz na odwrot). */
    private static Boolean takNie(String[] args) {
        if (args.length < 2) return null;
        return switch (args[1].toLowerCase(java.util.Locale.ROOT)) {
            case "on", "tak", "wlacz", "włącz", "true" -> Boolean.TRUE;
            case "off", "nie", "wylacz", "wyłącz", "false" -> Boolean.FALSE;
            default -> null;
        };
    }

    private boolean can(CommandSender s, String perm) {
        return s.hasPermission("vexorac.command." + perm) || s.hasPermission("vexorac.admin");
    }

    public boolean onCommand(CommandSender commandSender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(java.util.Locale.ROOT);

        // /ac id - pokaz ID serwera (do generowania licencji)
        if (sub.equals("id")) {
            if (!this.can(commandSender, "id")) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            String idSerwera = this.plugin.licencja().serverId();
            this.send(commandSender, "<gray>ID tego serwera: <click:copy_to_clipboard:'" + idSerwera
                    + "'><hover:show_text:'<green>Kliknij, aby skopiować'><white><u>" + idSerwera + "</u></white></hover></click>");
            this.send(commandSender, "<gray>Kliknij ID, a skopiuje się samo. Wyślij je właścicielowi pluginu, żeby dostać klucz.");
            this.send(commandSender, "<gray>Licencja: <white>" + this.plugin.licencja().doKiedy());
            return true;
        }

        // /ac acces <klucz> - aktywuj licencja
        if (sub.equals("acces") || sub.equals("access")) {
            if (!this.can(commandSender, "acces")) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            if (args.length < 2) {
                this.send(commandSender, "<gray>Aby włączyć Vexorac, wpisz <white>/ac acces <klucz></white>");
                this.send(commandSender, "<gray>ID tego serwera: <white>" + this.plugin.licencja().serverId());
                return true;
            }
            if (this.plugin.licencja().serwerWlasciciela()) {
                this.send(commandSender, "<green>Ten serwer nie potrzebuje klucza. Vexorac pilnuje serwera.");
                return true;
            }
            String klucz = String.join("", Arrays.copyOfRange(args, 1, args.length)).replaceAll("\\s+", "");
            String err = this.plugin.licencja().zastosuj(klucz);
            if (err != null) {
                this.send(commandSender, "<red>Nie przyjęto licencji: <white>" + err);
                return true;
            }
            this.plugin.aktywuj();
            this.send(commandSender, "<green><bold>Gotowe!</bold></green> <gray>Licencja przyjęta, Vexorac pilnuje już tego serwera. Ważna: <white>" + this.plugin.licencja().doKiedy());
            return true;
        }

        // bez waznej licencji (takze po jej koncu) zadna inna komenda nic nie robi
        if (!this.plugin.aktywowany() && !List.of("pomoc", "help", "?").contains(sub)) {
            if (!this.mozeCokolwiek(commandSender)) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            this.send(commandSender, this.plugin.licencja().minela() ? "<red><bold>Licencja " + this.plugin.licencja().doKiedy() + "</bold></red><gray>. Antycheat jest wyłączony i nikogo nie sprawdza."
                    : "<red><bold>Vexorac nie ma licencji</bold></red> <gray>i nikogo nie sprawdza.");
            this.send(commandSender, "<gray>Wpisz <white>/ac id</white>, wyślij ID właścicielowi pluginu, a potem wpisz <white>/ac acces \\<klucz>");
            return true;
        }

        // /ac flydebug [nick] - wlacz/wylacz podglad wartosci Fly na czacie (diagnostyka).
        // Mozna z konsoli z nickiem (gdy latasz na koncie bez OP): /ac flydebug TwojNick
        if (sub.equals("flydebug") || sub.equals("debug")) {
            boolean adminOk = commandSender.hasPermission("vexorac.admin")
                    || this.can(commandSender, "debug") || this.can(commandSender, "reload") || !(commandSender instanceof Player);
            if (!adminOk) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            org.bukkit.entity.Player cel;
            if (args.length >= 2) {
                cel = org.bukkit.Bukkit.getPlayerExact(args[1]);
                if (cel == null) {
                    this.send(commandSender, "<red>Gracza <white>" + GuiMenu.esc(args[1]) + "</white> nie ma teraz na serwerze.");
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
                this.send(commandSender, "<gray>Podgląd ruchu gracza <white>" + cel.getName() + "</white>: <red>wyłączony");
            } else {
                dbg.add(id);
                this.send(commandSender, "<gray>Podgląd ruchu gracza <white>" + cel.getName()
                        + "</white>: <green>włączony</green>. Liczby widzi na swoim czacie, najlepiej zrobić screena.");
                cel.sendMessage(pl.bellhub.ac.util.Kolory.tekst("<gray>Podgląd ruchu włączony. Ruszaj się, a antycheat pokaże na czacie, co liczy."));
            }
            return true;
        }

        // ===== Komendy (Mateusz): id, gui, list, nazwa, alerts, bossbar (+ ukryte acces/reload) =====

        // /ac list - GUI zbanowanych graczy (za co i kiedy); klik = odbanuj
        if (sub.equals("list") || sub.equals("lista") || sub.equals("bany")) {
            if (!(commandSender instanceof Player)) {
                this.send(commandSender, "<gray>Lista banów działa tylko w grze: <white>/ac list");
                return true;
            }
            if (!commandSender.hasPermission("vexorac.admin") && !this.can(commandSender, "list")) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            if (this.plugin.banLista() == null) {
                this.send(commandSender, "<red>Lista jeszcze się wczytuje. Spróbuj za chwilę.");
                return true;
            }
            this.plugin.banLista().otworz((Player) commandSender);
            return true;
        }

        // /ac nazwa <nazwa> - ustaw nazwe antycheata (alerty, ban) i zapisz do configu
        if (sub.equals("nazwa") || sub.equals("name")) {
            if (!commandSender.hasPermission("vexorac.admin") && !this.can(commandSender, "nazwa")) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            if (args.length < 2) {
                String teraz = this.plugin.konfigAC() != null ? this.plugin.konfigAC().nazwaAC : "Vexorac";
                this.send(commandSender, "<gray>Antycheat nazywa się teraz <white>" + GuiMenu.esc(teraz)
                        + "</white>. Zmienisz to przez <white>/ac nazwa \\<nowa nazwa>");
                return true;
            }
            String nowa = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
            if (this.plugin.konfigAC() == null) {
                this.send(commandSender, "<red>Ustawienia jeszcze się wczytują. Spróbuj za chwilę.");
                return true;
            }
            if (nowa.length() > 32) {
                this.send(commandSender, "<red>Ta nazwa jest za długa. <gray>Zmieść się w 32 znakach, bo nazwa stoi na początku każdego alertu.");
                return true;
            }
            this.plugin.konfigAC().ustawNazwa(nowa);
            // ustaw tez na zywo nazwe na bossbarze (%name% = settings.name) i w prefixie
            this.plugin.zastosujNazwe();
            this.send(commandSender, "<green>Antycheat nazywa się teraz <white>" + GuiMenu.esc(nowa)
                    + "</white><green>. Nazwę widać w alertach, w panelu i na bossbarze.");
            return true;
        }

        // /ac alerts [on|off] - pokazuj alerty na chacie
        if (sub.equals("alerts") || sub.equals("alerty")) {
            if (!(commandSender instanceof Player)) {
                this.send(commandSender, "<gray>Alerty włączasz i wyłączasz dla siebie, więc tylko w grze.");
                return true;
            }
            if (!commandSender.hasPermission("vexorac.admin") && !commandSender.hasPermission("vexorac.alerts")
                    && !this.can(commandSender, "alerts")) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            if (this.plugin.wybor().alerty((Player) commandSender, takNie(args))) {
                this.send(commandSender, "<green>Alerty włączone. <gray>Zobaczysz każde wykrycie.");
            } else {
                this.send(commandSender, "<yellow>Alerty wyłączone. <gray>Dotyczy to tylko Ciebie, antycheat działa dalej.");
            }
            return true;
        }

        // /ac bossbar [on|off] - wlacz/wylacz bossbar dla siebie
        if (sub.equals("bossbar") || sub.equals("boss")) {
            if (!(commandSender instanceof Player)) {
                this.send(commandSender, "<gray>BossBar włączasz i wyłączasz dla siebie, więc tylko w grze.");
                return true;
            }
            if (!commandSender.hasPermission("vexorac.admin") && !commandSender.hasPermission("vexorac.bossbar")
                    && !this.can(commandSender, "bossbar")) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            Boolean chce = takNie(args);
            boolean widoczny = this.plugin.wybor().bossbar((Player) commandSender, chce);
            this.send(commandSender, widoczny ? "<green>BossBar włączony."
                    : !Boolean.TRUE.equals(chce) ? "<yellow>BossBar wyłączony."
                    : "<red>Nie mogę pokazać BossBara. <gray>Jest wyłączony w pliku wiadomosci/bossbar.yml albo nie masz uprawnienia vexorac.bossbar.");
            return true;
        }

        // /ac reload - UKRYTE (nie w liscie), przeladowuje config/anticheat.yml
        if (sub.equals("reload")) {
            if (!this.can(commandSender, "reload") && !commandSender.hasPermission("vexorac.admin")) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            this.plugin.gui().raportReload(commandSender);
            return true;
        }

        // KALIBRACJA: test czysty vs test cheat -> AC sam policzy co blokowac
        if (sub.equals("test") || sub.equals("kalibracja")) {
            boolean ok = commandSender.hasPermission("vexorac.admin")
                    || this.can(commandSender, "reload") || !(commandSender instanceof Player);
            if (!ok) { this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień.")); return true; }
            this.test(commandSender, args);
            return true;
        }

        // /ac nagraj <nick> [sekundy] | stop - zapis walki do pliku, z ktorego da sie dopracowac wykrywanie
        if (sub.equals("nagraj") || sub.equals("nagranie")) {
            boolean ok = commandSender.hasPermission("vexorac.admin") || this.can(commandSender, "reload") || !(commandSender instanceof Player);
            if (!ok) { this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień.")); return true; }
            this.nagraj(commandSender, args);
            return true;
        }

        // /ac historia <nick> - co gracz robil (z historia.log)
        if (sub.equals("historia") || sub.equals("history")) {
            if (!commandSender.hasPermission("vexorac.admin") && !this.can(commandSender, "list")) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            if (args.length < 2) {
                this.send(commandSender, "<gray>Podaj nick: <white>/ac historia <nick>");
                return true;
            }
            if (this.plugin.banLista() != null) this.plugin.banLista().pokazHistorie(commandSender, args[1]);
            return true;
        }

        if (sub.equals("pomoc") || sub.equals("help") || sub.equals("?")) {
            if (!GuiMenu.mozeZmieniac(commandSender) && !commandSender.hasPermission("vexorac.alerts")) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            this.pomoc(commandSender);
            return true;
        }
        if (KONTROLA.contains(sub)) {
            boolean oGraczu = sub.equals("reset") || sub.equals("info");
            if (!GuiMenu.mozeZmieniac(commandSender) && !(oGraczu && this.can(commandSender, sub))) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            if (!this.plugin.aktywowany()) {
                this.send(commandSender, "<red>Vexorac nie ma licencji i nikogo nie sprawdza. Najpierw wpisz <white>/ac acces <klucz>");
                return true;
            }
            this.kontrola(commandSender, sub, args);
            return true;
        }

        if (!sub.isEmpty() && !List.of("gui", "panel", "menu").contains(sub)) {
            if (!this.mozeCokolwiek(commandSender)) {
                this.send(commandSender, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
                return true;
            }
            String podobna = podobna(sub);
            this.send(commandSender, "<red>Nie ma komendy <white>/ac " + GuiMenu.esc(args[0]) + "</white>. <gray>"
                    + (podobna == null ? "" : "Może chodzi o <white>/ac " + podobna + "</white>? ") + "Wszystkie zobaczysz przez <white>/ac pomoc");
            return true;
        }
        // brak argumentu albo 'gui' -> otworz panel GUI
        if (!(commandSender instanceof Player)) {
            this.send(commandSender, "<gray>Panel działa tylko w grze: <white>/ac gui</white>. Z konsoli zmienisz wszystko komendami, lista: <white>/ac pomoc");
            return true;
        }
        Player player = (Player)commandSender;
        if (!(player.hasPermission("vexorac.admin")
                || player.hasPermission("vexorac.command.id")
                || player.hasPermission("vexorac.command.reload")
                || player.hasPermission("vexorac.bossbar"))) {
            this.send(player, this.msg("no-permission", "<red>Nie masz do tego uprawnień."));
            return true;
        }
        if (!this.plugin.aktywowany()) {
            this.send(player, "<red><bold>Vexorac nie ma licencji</bold></red> <gray>i nikogo nie sprawdza.");
            this.send(player, "<gray>Wpisz <white>/ac id</white>, wyślij ID właścicielowi pluginu, a potem wpisz <white>/ac acces <klucz>");
            return true;
        }
        if (this.plugin.gui() == null) {
            this.send(player, "<red>Panel jeszcze się wczytuje. Spróbuj za chwilę.");
            return true;
        }
        this.plugin.gui().otworz(player);
        return true;
    }

    // ===================== PELNA KONTROLA =====================

    private static final List<String> KONTROLA = List.of("ustaw", "wlacz", "wylacz", "fabryczne", "info", "reset", "pomin", "pilnuj");
    private static final String[][] POMOC = {
        {"gui", "panel ze wszystkimi ustawieniami"},
        {"ustaw <ustawienie> <wartość>", "zmienia dowolne ustawienie, np. /ac ustaw reach.max-bloki 3.05"},
        {"wlacz <check>", "włącza check albo wszystkie: /ac wlacz wszystko"},
        {"wylacz <check>", "wyłącza check albo wszystkie"},
        {"fabryczne <check>", "przywraca ustawienia fabryczne checka, ogólne albo wszystkie"},
        {"info <nick>", "co antycheat wie o graczu"},
        {"reset <nick>", "zeruje wykrycia gracza i zdejmuje blokady"},
        {"pomin <nick> <minuty>", "przez ten czas antycheat nie sprawdza gracza"},
        {"pilnuj <nick>", "znowu sprawdza pominiętego gracza"},
        {"list", "zbanowani gracze i odbanowanie"},
        {"historia <nick>", "co gracz robił źle"},
        {"alerts", "alerty na Twoim czacie"},
        {"bossbar", "pasek na górze ekranu"},
        {"nazwa <nazwa>", "zmienia nazwę antycheata"},
        {"test", "dopasowanie progów do Twojego serwera"},
        {"nagraj <nick>", "nagrywa walkę gracza do pliku, na podstawie którego można poprawić wykrywanie"},
        {"debug <nick>", "pokazuje na czacie, co liczy antycheat"},
        {"reload", "wczytuje zmiany z plików"},
        {"id", "ID serwera do licencji"},
    };

    private void pomoc(CommandSender s) {
        this.send(s, "<gold><bold>Komendy</bold></gold> <gray>(kliknij, aby wpisać)");
        for (String[] k : POMOC) {
            String wpis = k[0].replaceAll(" <.*", ""), arg = GuiMenu.esc(k[0]);
            s.sendMessage(Kolory.tekst(s instanceof Player
                    ? "<click:suggest_command:'/ac " + wpis + (k[0].contains("<") ? " " : "") + "'><yellow>/ac " + arg + "</yellow> <dark_gray>-</dark_gray> <gray>" + GuiMenu.esc(k[1]) + "</gray></click>"
                    : Slowa.konsola("<yellow>/ac " + arg + "</yellow> <gray>- " + GuiMenu.esc(k[1]))));
        }
        this.send(s, "<gray>Licencji nie da się usunąć ani zmienić z gry.");
    }

    /** Tresc, ktora potem wykona konsola serwera, zmienia tylko OP albo konsola: inaczej ranga z dostepem do panelu dalaby sobie OP-a. */
    static boolean mozeKomende(CommandSender s, Ustawienia.Pole p) { return !p.komenda() || !(s instanceof Player) || s.isOp(); }

    private void kontrola(CommandSender s, String sub, String[] args) {
        switch (sub) {
            case "ustaw" -> this.ustaw(s, args);
            case "wlacz", "wylacz" -> this.przelacz(s, args, sub.equals("wlacz"));
            case "fabryczne" -> this.fabryczne(s, args);
            default -> this.gracz(s, sub, args);
        }
    }

    private void ustaw(CommandSender s, String[] args) {
        if (args.length < 2) {
            this.send(s, "<gray>Wpisz <white>/ac ustaw <ustawienie> <wartość></white>. Klawisz Tab podpowiada nazwy, a <white>/ac gui</white> pokazuje je z opisem.".replace("<ustawienie>", "\\<ustawienie>").replace("<wartość>", "\\<wartość>"));
            return;
        }
        String co = args[1].toLowerCase(java.util.Locale.ROOT);
        if (co.matches("(licencja|licencje|klucz|id|panel|token|port)(\\..*)?")) {
            this.send(s, "<red>Tego nie da się zmienić z gry. <gray>Licencja i ID serwera są chronione, a plik panelu zostaje taki, jaki jest.");
            return;
        }
        Ustawienia u = this.plugin.ustawienia();
        Ustawienia.Pole p = u.znajdz(co);
        if (p == null) {
            List<String> blisko = this.podpowiedz(co);
            this.send(s, "<red>Nie ma ustawienia <white>" + GuiMenu.esc(args[1]) + "</white>." + (blisko.isEmpty() ? "" : " <gray>Może chodzi o: <white>" + String.join("</white>, <white>", blisko.subList(0, Math.min(5, blisko.size())))));
            return;
        }
        if (args.length == 2) {
            String opis = p.opis().isEmpty() ? "" : " <gray>" + GuiMenu.esc(p.opis());
            this.send(s, "<gold>" + GuiMenu.esc(p.nazwa()) + "</gold> <dark_gray>(" + p.krotka() + ")</dark_gray>" + opis);
            String zakres = p.rodzaj() == Ustawienia.Rodzaj.LICZBA ? " <gray>Zakres: <white>" + Ustawienia.liczba(p.min()) + "</white> do <white>" + Ustawienia.liczba(p.max()) + "</white>." : "";
            this.send(s, "<gray>Teraz: <white>" + GuiMenu.esc(Ustawienia.tekst(p, u.teraz(p))) + "</white>." + (p.fabryczna() == null || p.tajne() ? "" : " Fabrycznie: <white>" + GuiMenu.esc(Ustawienia.tekst(p, p.fabryczna())) + "</white>.") + zakres);
            return;
        }
        if (!mozeKomende(s, p)) {
            this.send(s, "<red>Tę komendę wykonuje konsola serwera, więc zmienić ją może tylko OP albo konsola.");
            return;
        }
        String blad = u.ustaw(p, String.join(" ", Arrays.copyOfRange(args, 2, args.length)), s.getName());
        if (blad != null) this.send(s, "<red>Nie zmieniono: " + GuiMenu.esc(blad) + ".");
        else this.send(s, "<green>Zapisane i już działa. <gray>" + GuiMenu.esc(p.nazwa()) + (p.check() != null ? " (" + GuiMenu.esc(p.check().display()) + ")" : "") + ": <white>" + GuiMenu.esc(Ustawienia.tekst(p, u.teraz(p))));
    }

    private List<String> podpowiedz(String fragment) {
        List<String> l = new ArrayList<String>();
        for (Ustawienia.Pole p : this.plugin.ustawienia().wszystkie()) if (p.krotka().contains(fragment)) l.add(p.krotka());
        return l;
    }

    private static pl.bellhub.ac.check.CheckType check(String s) {
        String k = s.toLowerCase(java.util.Locale.ROOT);
        pl.bellhub.ac.check.CheckType t = pl.bellhub.ac.check.CheckType.odKlucza(k);
        if (t != null) return t;
        for (pl.bellhub.ac.check.CheckType q : pl.bellhub.ac.check.CheckType.values()) if (q.nazwaAlert().equalsIgnoreCase(k) || q.display().equalsIgnoreCase(k)) return q;
        return null;
    }

    private static final java.util.Set<String> WSZYSTKO = java.util.Set.of("wszystko", "wszystkie", "all");

    private void przelacz(CommandSender s, String[] args, boolean on) {
        if (args.length < 2) {
            this.send(s, "<gray>Podaj check, na przykład <white>/ac " + args[0] + " fly</white>, albo <white>/ac " + args[0] + " wszystko");
            return;
        }
        if (WSZYSTKO.contains(args[1].toLowerCase(java.util.Locale.ROOT))) {
            this.plugin.setWszystkieAktywne(on);
            this.plugin.getLogger().info("Wszystkie checki " + (on ? "włączone" : "wyłączone") + " z gry (" + s.getName() + ").");
            this.send(s, on ? "<green>Wszystkie checki włączone." : "<yellow>Wszystkie checki wyłączone. <gray>Antycheat nikogo teraz nie pilnuje.");
            return;
        }
        pl.bellhub.ac.check.CheckType t = check(args[1]);
        if (t == null || !Arrays.asList(this.plugin.panelChecki()).contains(t)) {
            this.send(s, "<red>Nie ma checka <white>" + GuiMenu.esc(args[1]) + "</white>. <gray>Klawisz Tab podpowie nazwy.");
            return;
        }
        this.plugin.ustawienia().ustaw(this.plugin.ustawienia().znajdz(t.key() + ".wlaczony"), on ? "tak" : "nie", s.getName());
        this.send(s, "<white>" + t.display() + "</white> <gray>jest teraz " + (on ? "<green>włączony" : "<red>wyłączony"));
    }

    private void fabryczne(CommandSender s, String[] args) {
        String co = args.length < 2 ? "" : args[1].toLowerCase(java.util.Locale.ROOT);
        Ustawienia u = this.plugin.ustawienia();
        java.util.Collection<Ustawienia.Pole> pola = WSZYSTKO.contains(co) ? u.wszystkie() : co.equals("ogolne") || co.equals("ogólne") ? u.ogolne() : null;
        pl.bellhub.ac.check.CheckType t = pola == null && !co.isEmpty() ? check(co) : null;
        if (t != null) pola = u.checka(t);
        if (pola == null || pola.isEmpty()) {
            this.send(s, "<gray>Podaj, co przywrócić: nazwę checka, <white>ogolne</white> albo <white>wszystko</white>.");
            return;
        }
        if (args.length < 3 || !args[2].equalsIgnoreCase("potwierdz")) {
            this.send(s, "<yellow>To zmieni " + Slowa.ile(pola.size(), "ustawienie", "ustawienia", "ustawień") + ". <gray>Jeśli na pewno, wpisz <white>/ac fabryczne " + co + " potwierdz");
            return;
        }
        String blad = u.fabryczne(pola, s.getName());
        this.send(s, blad != null ? "<red>Nie zmieniono: " + GuiMenu.esc(blad) + "." : "<green>Ustawienia fabryczne przywrócone. <gray>Stare pliki są w folderze kopie, a nazwa, ogólna komenda bana i link do Discorda zostały.");
    }

    private void gracz(CommandSender s, String sub, String[] args) {
        if (args.length < 2) {
            this.send(s, "<gray>Podaj nick: <white>/ac " + sub + " \\<nick>" + (sub.equals("pomin") ? " \\<minuty>" : ""));
            return;
        }
        Player online = org.bukkit.Bukkit.getPlayerExact(args[1]);
        // z pamieci serwera, bez pytania Mojanga (to potrafi zatrzymac serwer na kilka sekund)
        org.bukkit.OfflinePlayer p = online != null ? online : org.bukkit.Bukkit.getOfflinePlayerIfCached(args[1]);
        if (p == null || p.getName() == null) {
            this.send(s, "<red>Gracza <white>" + GuiMenu.esc(args[1]) + "</white> nigdy nie było na tym serwerze.");
            return;
        }
        String nick = p.getName();
        switch (sub) {
            case "reset" -> {
                this.plugin.wyczysc(p.getUniqueId());
                this.plugin.getLogger().info("Wykrycia gracza " + nick + " wyzerowane (" + s.getName() + ").");
                this.send(s, "<green>Gotowe. <gray>Gracz <white>" + nick + "</white> zaczyna od zera, a blokady zniknęły.");
            }
            case "pomin" -> {
                int min = 10;
                if (args.length >= 3) {
                    try { min = Integer.parseInt(args[2]); } catch (NumberFormatException e) { min = 0; }
                    if (min < 1 || min > 1440) {
                        this.send(s, "<red>Podaj liczbę minut od 1 do 1440.");
                        return;
                    }
                }
                this.plugin.pomin(p.getUniqueId(), min * 60000L);
                this.plugin.getLogger().info("Gracz " + nick + " nie jest sprawdzany przez " + min + " min (" + s.getName() + ").");
                this.send(s, "<yellow>Przez " + Slowa.ile(min, "minutę", "minuty", "minut") + " antycheat nie sprawdza gracza <white>" + nick + "</white>. <gray>Wcześniej wrócisz przez <white>/ac pilnuj " + nick);
            }
            case "pilnuj" -> {
                boolean byl = Vexorac.pomijany(p.getUniqueId()) > 0L;
                this.plugin.pomin(p.getUniqueId(), 0L);
                this.send(s, byl ? "<green>Antycheat znowu pilnuje gracza <white>" + nick + "</white>." : "<gray>Gracz <white>" + nick + "</white> i tak był pilnowany.");
            }
            default -> this.info(s, p, online);
        }
    }

    private void info(CommandSender s, org.bukkit.OfflinePlayer p, Player online) {
        String nick = p.getName(), brand = online == null ? null : online.getClientBrandName();
        KonfigAC k = this.plugin.konfigAC();
        if (online == null) this.send(s, "<gold><bold>" + nick + "</bold></gold> <gray>nie ma teraz na serwerze, ostatnio: <white>"
                + (p.getLastSeen() <= 0L ? "nieznane" : new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm").format(new java.util.Date(p.getLastSeen()))));
        else this.send(s, "<gold><bold>" + nick + "</bold></gold> <gray>ping <white>" + online.getPing() + " ms</white>, gra <white>" + GuiMenu.esc(Webhook.wersja(online)) + "</white>, launcher <white>" + GuiMenu.esc(brand == null ? "nieznany" : brand));
        List<String> w = new ArrayList<String>();
        for (java.util.Map.Entry<pl.bellhub.ac.check.CheckType, Integer> e : this.plugin.violations().naruszeniaMapa(p.getUniqueId()).entrySet()) {
            w.add("<red>" + GuiMenu.esc(k.nazwaBezpieczna(e.getKey())) + " " + e.getValue() + (k.banujeFor(e.getKey()) ? "/" + k.progFor(e.getKey()) : ""));
        }
        this.send(s, "<gray>Wykrycia teraz: " + (w.isEmpty() ? "<green>brak" : String.join("<gray>, ", w)));
        long pom = Vexorac.pomijany(p.getUniqueId());
        this.send(s, "<gray>Stan: " + (pom > 0L ? "<yellow>nie jest sprawdzany jeszcze " + Slowa.ile((int) Math.ceil(pom / 60000.0), "minutę", "minuty", "minut")
                : online == null ? "<gray>zostanie sprawdzony, gdy wejdzie"
                : Vexorac.bypass(online) ? "<yellow>nie jest sprawdzany (uprawnienie vexorac.bypass)"
                : online.hasPermission("vexorac.noban") ? "<green>sprawdzany<gray>, ale bez bana (uprawnienie vexorac.noban)" : "<green>sprawdzany"));
        if (s instanceof Player) this.send(s, "<click:run_command:'/ac historia " + nick + "'><yellow>[historia]</yellow></click> <click:run_command:'/ac reset " + nick
                + "'><yellow>[wyzeruj]</yellow></click> <click:run_command:'/ac pomin " + nick + " 10'><yellow>[pomiń 10 minut]</yellow></click>");
    }

    /** /ac nagraj <nick> [sekundy] | stop - caly zapis walki jednego gracza do pliku. */
    private void nagraj(CommandSender s, String[] args) {
        pl.bellhub.ac.check.Nagrania nagrania = this.plugin.nagrania();
        if (args.length < 2) {
            this.send(s, "<gray>Wpisz <white>/ac nagraj \\<nick></white>, a potem niech ten gracz walczy z włączonym cheatem. Nagranie trwa 2 minuty, wcześniej skończysz je przez <white>/ac nagraj stop");
            return;
        }
        if (args[1].equalsIgnoreCase("stop")) {
            List<pl.bellhub.ac.check.Nagranie> l = new ArrayList<pl.bellhub.ac.check.Nagranie>(nagrania.wszystkie());
            for (pl.bellhub.ac.check.Nagranie n : l) nagrania.stop(n.gracz, false);
            if (l.isEmpty()) this.send(s, "<gray>Teraz nikt nie jest nagrywany.");
            return;
        }
        if (!this.plugin.aktywowany() || this.plugin.pakiety() == null) {
            this.send(s, "<red>Vexorac nie ma licencji i nikogo nie sprawdza. Najpierw wpisz <white>/ac acces \\<klucz>");
            return;
        }
        Player p = org.bukkit.Bukkit.getPlayerExact(args[1]);
        if (p == null) {
            this.send(s, "<red>Gracza <white>" + GuiMenu.esc(args[1]) + "</white> nie ma teraz na serwerze.");
            return;
        }
        int sek = pl.bellhub.ac.check.Nagrania.DOMYSLNIE;
        if (args.length >= 3) {
            try { sek = Integer.parseInt(args[2]); } catch (NumberFormatException e) { sek = 0; }
            if (sek < pl.bellhub.ac.check.Nagrania.NAJKROCEJ || sek > pl.bellhub.ac.check.Nagrania.NAJDLUZEJ) {
                this.send(s, "<red>Podaj liczbę sekund od " + pl.bellhub.ac.check.Nagrania.NAJKROCEJ + " do " + pl.bellhub.ac.check.Nagrania.NAJDLUZEJ + ".");
                return;
            }
        }
        try {
            nagrania.start(p, sek, m -> {
                this.send(s, m);
                if (s instanceof Player) this.plugin.getLogger().info(Slowa.konsola(m.replaceAll("<[^>]*>", "")));
            });
        } catch (java.io.IOException e) {
            this.send(s, "<red>Nie udało się utworzyć pliku nagrania: " + GuiMenu.esc(String.valueOf(e.getMessage())));
            return;
        }
        this.plugin.getLogger().info("Nagrywanie gracza " + p.getName() + " zaczęte (" + s.getName() + ").");
        this.send(s, "<green><bold>Nagrywam</bold></green> <white>" + p.getName() + "</white> <gray>przez " + Slowa.ile(sek, "sekundę", "sekundy", "sekund")
                + ". Niech teraz walczy z włączonym cheatem. W tym czasie antycheat blokuje ciosy jak zawsze, ale nie da mu bana.");
        for (String u : nagrania.uwagi(p)) this.send(s, "<yellow>Uwaga: <gray>" + GuiMenu.esc(u));
    }

    /** /ac test czysty|cheat [nick], stop, wynik, zastosuj - kalibracja progow na jednym graczu. */
    private void test(CommandSender s, String[] args) {
        Kalibracja kal = this.plugin.kalibracja();
        String co = args.length >= 2 ? args[1].toLowerCase() : "";
        switch (co) {
            case "czysty", "cheat" -> {
                Player kto = args.length >= 3 ? org.bukkit.Bukkit.getPlayerExact(args[2]) : (s instanceof Player p ? p : null);
                if (kto == null) {
                    this.send(s, args.length >= 3 ? "<red>Gracza <white>" + GuiMenu.esc(args[2]) + "</white> nie ma teraz na serwerze." : "<gray>Z konsoli podaj nick: <white>/ac test " + co + " <nick>");
                    return;
                }
                if (this.plugin.ruch() == null) {
                    this.send(s, "<red>Antycheat jest wyłączony, więc nie ma czego mierzyć.");
                    return;
                }
                boolean czysty = co.equals("czysty");
                kal.start(czysty ? Kalibracja.Tryb.CZYSTY : Kalibracja.Tryb.CHEAT, kto);
                String opis = czysty
                        ? "<green><bold>TEST CZYSTY</bold></green> <gray>Przez 1-2 minuty biegaj, skacz i walcz <white>bez cheatów</white>. Potem wpisz <white>/ac test cheat"
                        : "<red><bold>TEST CHEAT</bold></red> <gray>Włącz cheaty i używaj ich. Teraz antycheat nie cofa i nie banuje. Potem wpisz <white>/ac test wynik";
                this.send(kto, opis);
                if (kto != s) this.send(s, "<gray>Test " + co + " zaczęty dla gracza <white>" + kto.getName());
            }
            case "stop" -> {
                kal.stop();
                this.send(s, "<gray>Test zatrzymany. Porównanie zobaczysz przez <white>/ac test wynik");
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
                this.send(s, cos ? "<gray>Aby zapisać nowe progi, wpisz <white>/ac test zastosuj" : "<gray>Nie ma jeszcze danych. Zacznij od <white>/ac test czysty");
            }
            case "zastosuj" -> {
                kal.stop();
                boolean dane = false;
                for (String m : Kalibracja.METRYKI) dane |= kal.czysteProbki(m) > 0 && kal.cheatProbki(m) > 0;
                if (!dane) {
                    this.send(s, "<red>Nie ma czego zapisać. <gray>Najpierw zrób <white>/ac test czysty</white>, potem <white>/ac test cheat</white>.");
                    return;
                }
                this.send(s, "<green><bold>Nowe progi zapisane:");
                for (String l : this.plugin.konfigAC().zastosujKalibracje(kal)) this.send(s, "<gray>- " + l);
            }
            default -> this.send(s, "<gold>Dopasowanie progów:</gold> <gray>po kolei <white>/ac test czysty</white>, <white>/ac test cheat</white>, <white>/ac test wynik</white> i <white>/ac test zastosuj");
        }
    }

    private static final List<String> KOMENDY = List.of("gui", "ustaw", "wlacz", "wylacz", "fabryczne", "info", "reset", "pomin", "pilnuj", "list", "historia",
            "nazwa", "alerts", "bossbar", "test", "nagraj", "debug", "reload", "id", "pomoc");

    /** Komenda, ktora najlatwiej pomylic z wpisana (najwyzej 2 inne litery), albo null. */
    private static String podobna(String wpisana) {
        String s = java.text.Normalizer.normalize(wpisana.replace('ł', 'l'), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        String wynik = null;
        int naj = Math.min(2, Math.max(1, s.length() / 2)) + 1;
        for (String k : KOMENDY) {
            if (s.length() >= 2 && k.startsWith(s)) return k;
            int[] w = new int[k.length() + 1];
            for (int j = 0; j <= k.length(); ++j) w[j] = j;
            for (int i = 1; i <= s.length(); ++i) {
                int skos = w[0]++;
                for (int j = 1; j <= k.length(); ++j) {
                    int gora = w[j];
                    w[j] = Math.min(Math.min(w[j], w[j - 1]) + 1, skos + (s.charAt(i - 1) == k.charAt(j - 1) ? 0 : 1));
                    skos = gora;
                }
            }
            if (w[k.length()] < naj) {
                naj = w[k.length()];
                wynik = k;
            }
        }
        return wynik;
    }

    private boolean mozeCokolwiek(CommandSender s) {
        if (!(s instanceof Player) || GuiMenu.mozeZmieniac(s) || s.hasPermission("vexorac.alerts") || s.hasPermission("vexorac.bossbar")) return true;
        for (String k : List.of("id", "acces", "list", "nazwa", "alerts", "bossbar", "reload", "info", "reset", "debug")) if (this.can(s, k)) return true;
        return false;
    }

    public List<String> onTabComplete(CommandSender commandSender, Command command, String label, String[] args) {
        ArrayList<String> lista = new ArrayList<String>();
        if (!this.mozeCokolwiek(commandSender)) return lista;      // zwykly gracz nie musi wiedziec, jakie sa komendy
        if (args.length == 1) {
            for (String s : KOMENDY) {
                if (s.startsWith(args[0].toLowerCase())) lista.add(s);
            }
        } else if (args.length == 2) {
            String s0 = args[0].toLowerCase();
            if (s0.equals("alerts") || s0.equals("alerty") || s0.equals("bossbar") || s0.equals("boss")) {
                for (String s : List.of("on", "off")) if (s.startsWith(args[1].toLowerCase())) lista.add(s);
            } else if (s0.equals("test") || s0.equals("kalibracja")) {
                for (String s : List.of("czysty", "cheat", "stop", "wynik", "zastosuj")) if (s.startsWith(args[1].toLowerCase())) lista.add(s);
            } else if (s0.equals("nagraj")) {
                for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) if (p.getName().toLowerCase().startsWith(args[1].toLowerCase())) lista.add(p.getName());
                if ("stop".startsWith(args[1].toLowerCase())) lista.add("stop");
            } else if (List.of("historia", "debug", "info", "reset", "pomin", "pilnuj").contains(s0)) {
                return null;    // nicki graczy online
            } else if (!GuiMenu.mozeZmieniac(commandSender) || this.plugin.ustawienia() == null) {
                return lista;
            } else if (s0.equals("ustaw")) {
                String f = args[1].toLowerCase();
                for (Ustawienia.Pole p : this.plugin.ustawienia().wszystkie()) if (p.krotka().startsWith(f)) lista.add(p.krotka());
                if (lista.isEmpty()) lista.addAll(this.podpowiedz(f));
            } else if (s0.equals("wlacz") || s0.equals("wylacz") || s0.equals("fabryczne")) {
                lista.add("wszystko");
                if (s0.equals("fabryczne")) lista.add("ogolne");
                for (pl.bellhub.ac.check.CheckType t : this.plugin.panelChecki()) lista.add(t.key());
                lista.removeIf(x -> !x.startsWith(args[1].toLowerCase()));
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("test")) {
            return null;
        } else if (args.length == 3 && args[0].equalsIgnoreCase("nagraj")) {
            lista.addAll(List.of("60", "120", "300"));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("pomin")) {
            lista.addAll(List.of("10", "30", "60"));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("fabryczne")) {
            lista.add("potwierdz");
        } else if (args.length == 3 && args[0].equalsIgnoreCase("ustaw") && GuiMenu.mozeZmieniac(commandSender) && this.plugin.ustawienia() != null) {
            Ustawienia.Pole p = this.plugin.ustawienia().znajdz(args[1]);
            if (p != null) {
                if (p.rodzaj() == Ustawienia.Rodzaj.PRZELACZNIK) lista.addAll(List.of("tak", "nie"));
                else if (!p.tajne() && (p.rodzaj() == Ustawienia.Rodzaj.LICZBA || mozeKomende(commandSender, p))) lista.add(Ustawienia.tekst(p, this.plugin.ustawienia().teraz(p)));
                lista.add(Ustawienia.FABRYCZNIE);
                lista.removeIf(x -> !x.toLowerCase().startsWith(args[2].toLowerCase()));
            }
        }
        return lista;
    }
}
