package pl.bellhub.ac;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.configuration.file.YamlConfiguration;
import pl.bellhub.ac.check.CheckType;

/**
 * Spis wszystkich ustawien, ktore mozna zmienic z gry: w /ac gui i przez /ac ustaw. Nazwy, zakresy i opisy sa takie same
 * jak w mozg.yml i wykrywanie/checki.yml. Licencji (id.txt, licencja.txt) i panel.yml celowo tu nie ma.
 */
public final class Ustawienia {
    enum Rodzaj { PRZELACZNIK, LICZBA, TEKST }

    /**
     * @param plik     null = mozg.yml / checki.yml / anticheat.yml, inaczej plik w folderze pluginu, w ktorym jest klucz
     * @param check    checka tego dotyczy (null = ustawienie ogolne)
     * @param komenda  wpisana tresc uruchamia konsola serwera, wiec zmienic ja moze tylko OP albo konsola
     * @param tajne    wartosci nie pokazujemy na czacie
     */
    record Pole(String sciezka, String nazwa, String opis, Rodzaj rodzaj, boolean calkowita, double min, double max,
                Object fabryczna, CheckType check, String plik, String klucz, boolean komenda, boolean tajne) {

        /** Sciezka do wpisania w komendzie: "reach.max-bloki" zamiast "checki.reach.max-bloki". */
        String krotka() { return this.sciezka.startsWith("checki.") ? this.sciezka.substring(7) : this.sciezka; }

        /** O ile zmienia wartosc jedno klikniecie. */
        double krok() {
            double f = this.fabryczna instanceof Number n ? Math.abs(n.doubleValue()) : 1.0;
            if (this.calkowita) return this.max >= 5000.0 && f < 100.0 && this.sciezka.endsWith("-ms") ? 50.0 : f >= 1000.0 ? 100.0 : f >= 100.0 ? 10.0 : 1.0;
            if (this.max - this.min < 0.1) return 0.001;
            return f >= 1.3 && Math.abs(f * 10.0 - Math.rint(f * 10.0)) < 1.0E-9 ? 0.1 : 0.01;
        }
    }

    private record Ogolne(String sciezka, String nazwa, double min, double max) {}

    /** Ustawienia ogolne w kolejnosci, w jakiej pokazuje je panel. */
    private static final Ogolne[] OGOLNE = {
        new Ogolne("nazwa", "Nazwa antycheata", 0, 0),
        new Ogolne("ban.prog-naruszen", "Po ilu wykryciach ban", 1, 1000),
        new Ogolne("ban.dni-bana", "Na ile dni ban", 0, 3650),
        new Ogolne("ban.wygasanie-sekund", "Po ilu sekundach spada wykrycie", 1, 86400),
        new Ogolne("ban.komenda", "Komenda bana", 0, 0),
        new Ogolne("ban.unban-komenda", "Komenda odbanowania", 0, 0),
        new Ogolne("alerty.kazda-blokada", "Alert o każdej blokadzie", 0, 0),
        new Ogolne("alerty.throttle-blokady-ms", "Przerwa między alertami", 0, 60000),
        new Ogolne("kara.zamrozenie", "Cheater stoi w miejscu", 0, 0),
        new Ogolne("kara.zamrozenie-ms", "Jak długo stoi w miejscu", 0, 60000),
        new Ogolne("kara.zamrozenie-od-vl", "Od którego wykrycia stoi", 1, 1000),
        new Ogolne("discord.webhook-url", "Link do Discorda", 0, 0),
        new Ogolne("discord.wejscia", "Discord: wejścia graczy", 0, 0),
        new Ogolne("discord.wykrycia", "Discord: wykrycia", 0, 0),
        new Ogolne("discord.bany", "Discord: bany", 0, 0),
        new Ogolne("discord.od-ilu-naruszen", "Discord: od którego wykrycia", 1, 1000),
        new Ogolne("lag.lagodniej", "Łagodniej dla graczy z lagiem", 0, 0),
        new Ogolne("lag.od-pingu", "Od jakiego pingu łagodniej", 80, 5000),
        new Ogolne("lag.od-zaciecia-ms", "Od jakiego zacięcia łagodniej", 200, 10000),
        new Ogolne("lag.co-ktore-liczyc", "Które wykrycie liczy w lagu", 0, 100),
        new Ogolne("nauka.wlaczona", "Samouczenie", 0, 0),
        new Ogolne("nauka.margines", "Samouczenie: zapas", 1.02, 3),
        new Ogolne("nauka.min-probek", "Samouczenie: ile próbek", 200, 1000000),
        new Ogolne("hitbox.tolerancja-gracz", "Hitbox gracza: zapas", 0, 1),
        new Ogolne("hitbox.tolerancja-ogolna", "Hitbox mobów: zapas", 0, 2),
    };

    private static final String F_OGOLNE = "ustawienia/ogolne.yml", F_BOSSBAR = "wiadomosci/bossbar.yml", F_WIADOMOSCI = "wiadomosci/wiadomosci.yml";

    private final Vexorac plugin;
    private final Map<String, Pole> pola = new LinkedHashMap<String, Pole>();

    Ustawienia(Vexorac plugin) {
        this.plugin = plugin;
        YamlConfiguration m = KonfigAC.zTekstu(Szablony.MOZG), c = KonfigAC.zTekstu(Szablony.CHECKI);
        for (Ogolne o : OGOLNE) {
            CheckType t = o.sciezka.startsWith("hitbox.") ? CheckType.HITBOX : null;
            String zPliku = opis(m, o.sciezka);
            this.dodaj(o.sciezka, o.nazwa, zPliku.isEmpty() ? NazwyUstawien.opis(o.sciezka) : zPliku, m.get(o.sciezka), o.min, o.max, t, null, o.sciezka);
        }
        this.dodaj("prefix", "Początek wiadomości", "To, co stoi przed każdą wiadomością antycheata. %name% to jego nazwa.",
                this.zJara(F_OGOLNE).getString("prefix", "&8[&c%name%&8] "), 0, 0, null, F_OGOLNE, "prefix");
        for (CheckType t : plugin.panelChecki()) this.dodajCheck(t, m, c);
        YamlConfiguration b = this.zJara(F_BOSSBAR), w = this.zJara(F_WIADOMOSCI);
        for (String k : b.getKeys(true)) {
            if (b.isConfigurationSection(k) || b.isList(k)) continue;
            this.dodaj("bossbar." + k, NazwyUstawien.nazwa("bossbar." + k), NazwyUstawien.opis("bossbar." + k), b.get(k), 0, 100000, null, F_BOSSBAR, k);
        }
        for (String k : List.of("no-permission", "ban-broadcast")) this.dodaj("wiadomosci." + k, NazwyUstawien.nazwa("wiadomosci." + k), NazwyUstawien.opis("wiadomosci." + k), w.get(k), 0, 0, null, F_WIADOMOSCI, k);
    }

    private void dodajCheck(CheckType t, YamlConfiguration m, YamlConfiguration c) {
        String k = t.key(), s = "checki." + k + ".";
        this.dodaj(s + "wlaczony", "Włączony", "Czy antycheat w ogóle tego pilnuje.", c.getBoolean(s + "wlaczony", true), 0, 0, t, null, s + "wlaczony");
        for (Map.Entry<String, double[]> p : KonfigAC.zakresy().entrySet()) {
            if (!p.getKey().startsWith(s)) continue;
            String o = NazwyUstawien.opis(p.getKey());
            if (o.isEmpty()) o = opis(c, p.getKey());
            this.dodaj(p.getKey(), NazwyUstawien.nazwa(p.getKey()), o.isEmpty() ? opis(m, p.getKey()) : o,
                    m.isSet(p.getKey()) ? m.get(p.getKey()) : c.get(p.getKey()), p.getValue()[0], p.getValue()[1], t, null, p.getKey());
        }
        this.dodaj(s + "ban.banowac", "Ban za to", "Tak = po kilku wykryciach ban. Nie = tylko blokuje i pokazuje alert.", c.getBoolean(s + "ban.banowac", true), 0, 0, t, null, s + "ban.banowac");
        this.wspolne(t, s + "ban.po-ilu-wykryciach", "Po ilu wykryciach ban", 1, 1000);
        this.wspolne(t, s + "ban.dni-bana", "Na ile dni ban", 0, 3650);
        this.wspolne(t, s + "ban.wygasanie-sekund", "Po ilu sekundach spada wykrycie", 1, 86400);
        this.pola.put(s + "ban.komenda", new Pole(s + "ban.komenda", "Komenda bana", "Osobna komenda bana tylko za ten cheat.", Rodzaj.TEKST, false, 0, 0, null, t, null, s + "ban.komenda", true, false));
        this.pola.put(s + "wiadomosc-alertu", new Pole(s + "wiadomosc-alertu", "Własny alert", "Możesz użyć {gracz} {check} {powod} {ping} {x} {prog}.", Rodzaj.TEKST, false, 0, 0, null, t, null, s + "wiadomosc-alertu", false, false));
        this.dodaj("nazwy." + k, "Nazwa w alertach", "Tak ten check nazywa się w alertach i na liście banów.", m.getString("nazwy." + k, t.nazwaAlert()), 0, 0, t, null, "nazwy." + k);
    }

    /** Ustawienie bana, ktore bez wlasnej wartosci bierze ogolna. */
    private void wspolne(CheckType t, String sciezka, String nazwa, double min, double max) {
        this.pola.put(sciezka, new Pole(sciezka, nazwa, "Bez własnej wartości działa ustawienie ogólne.", Rodzaj.LICZBA, true, min, max, null, t, null, sciezka, false, false));
    }

    private void dodaj(String sciezka, String nazwa, String opis, Object fabryczna, double min, double max, CheckType t, String plik, String klucz) {
        Rodzaj r = fabryczna instanceof Boolean ? Rodzaj.PRZELACZNIK : fabryczna instanceof Number ? Rodzaj.LICZBA : Rodzaj.TEKST;
        this.pola.put(sciezka, new Pole(sciezka, nazwa, opis, r, fabryczna instanceof Integer || fabryczna instanceof Long, min, max, fabryczna, t, plik, klucz,
                sciezka.endsWith("komenda"), sciezka.equals("discord.webhook-url")));
    }

    private YamlConfiguration zJara(String plik) {
        java.io.InputStream in = this.plugin.getResource(plik);
        return in == null ? new YamlConfiguration() : YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    private static String opis(YamlConfiguration c, String k) {
        List<String> o = new ArrayList<String>(c.getInlineComments(k));
        if (o.isEmpty()) o.addAll(c.getComments(k));
        o.removeIf(x -> x == null || x.isBlank() || x.contains("---") || x.contains("==="));
        String s = String.join(" ", o).replaceAll("\\s+", " ").replaceAll("\\btrue\\b", "tak").replaceAll("\\bfalse\\b", "nie").trim();
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1) + (s.matches(".*[.!?)]") ? "" : ".");
    }

    // ===================== ODCZYT =====================

    Collection<Pole> wszystkie() { return this.pola.values(); }

    /** Strona "ustawienia ogolne" w panelu. */
    List<Pole> ogolne() {
        List<Pole> l = new ArrayList<Pole>();
        for (Ogolne o : OGOLNE) l.add(this.pola.get(o.sciezka));
        l.add(1, this.pola.get("prefix"));
        l.add(this.pola.get("bossbar.enabled"));
        l.removeIf(java.util.Objects::isNull);
        return l;
    }

    List<Pole> checka(CheckType t) {
        List<Pole> l = new ArrayList<Pole>();
        for (Pole p : this.pola.values()) if (p.check == t) l.add(p);
        return l;
    }

    /** Ustawienie po pelnej albo skroconej sciezce; null = nie ma takiego. */
    Pole znajdz(String sciezka) {
        String s = sciezka.trim().toLowerCase(Locale.ROOT);
        Pole p = this.pola.get(s);
        if (p == null) p = this.pola.get("checki." + s);
        if (p != null) return p;
        // checki.<check>.punishments.<ktore wykrycie>: tych pol nie da sie wypisac z gory
        String[] c = (s.startsWith("checki.") ? s.substring(7) : s).split("\\.");
        if (c.length != 3 || !c[1].equals("punishments") || !c[2].matches("[1-9][0-9]{0,2}")) return null;
        CheckType t = CheckType.odKlucza(c[0]);
        if (t == null || !this.pola.containsKey("checki." + c[0] + ".wlaczony")) return null;
        String k = "checki." + c[0] + ".punishments." + c[2];
        return new Pole(k, "Komenda przy " + c[2] + ". wykryciu", "Komenda, którą konsola wykona dokładnie przy tym wykryciu.", Rodzaj.TEKST, false, 0, 0, null, t, null, k, true, false);
    }

    /** Czy to ustawienie ma wlasna wartosc (a nie bierze ogolnej). */
    boolean wlasne(Pole p) { return p.plik != null || p.fabryczna != null || this.plugin.konfigAC().widok().containsKey(p.klucz); }

    Object teraz(Pole p) {
        KonfigAC k = this.plugin.konfigAC();
        if (p.plik != null) {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(new File(this.plugin.getDataFolder(), p.plik));
            return y.isSet(p.klucz) ? y.get(p.klucz) : p.fabryczna;
        }
        if (p.check != null && p.sciezka.startsWith("checki.")) {
            String pole = p.sciezka.substring(p.sciezka.indexOf('.', 7) + 1);
            switch (pole) {
                case "wlaczony": return this.plugin.panelAktywny(p.check);
                case "ban.banowac": return k.banujeFor(p.check);
                case "ban.po-ilu-wykryciach": return k.progFor(p.check);
                case "ban.dni-bana": return k.dniFor(p.check);
                case "ban.wygasanie-sekund": return (int) (k.wygasMsFor(p.check) / 1000L);
                default: break;
            }
        }
        Object v = k.widok().get(p.klucz);
        return v == null ? p.fabryczna : v;
    }

    /** Liczby i przelaczniki inne niz fabryczne (do nagran walk). Bez komend, tekstow i linkow. */
    public List<String> zmienione() {
        List<String> w = new ArrayList<String>();
        for (Pole p : this.pola.values()) {
            if (p.plik != null || p.rodzaj == Rodzaj.TEKST || p.tajne || p.fabryczna == null) continue;
            String teraz = tekst(p, this.teraz(p)), fabryczna = tekst(p, p.fabryczna);
            if (!teraz.equals(fabryczna)) w.add(p.krotka() + " = " + teraz + " (fabrycznie " + fabryczna + ")");
        }
        return w;
    }

    /** Wartosc do pokazania graczowi. */
    static String tekst(Pole p, Object v) {
        if (v == null || v.toString().isBlank()) return p.rodzaj == Rodzaj.TEKST ? "brak" : "jak ogólne";
        if (p.tajne) return "ustawiony";
        if (v instanceof Boolean b) return b ? "tak" : "nie";
        if (v instanceof Number n) return liczba(n.doubleValue());
        return v.toString();
    }

    static String liczba(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1.0E9) return String.valueOf((long) v);
        String s = String.format(Locale.US, "%.4f", v);
        return s.replaceAll("0+$", "");
    }

    // ===================== ZMIANA =====================

    static final String FABRYCZNIE = "fabrycznie";

    /** Zmienia ustawienie i od razu zapisuje je w plikach. @return null, gdy gotowe, a inaczej powod po polsku */
    String ustaw(Pole p, String tekst, String kto) {
        String s = tekst.trim();
        if (p.sciezka.equals("prefix") && !s.isEmpty()) s += " ";       // czat obcina spacje z konca, a bez niej tekst przykleja sie do nazwy
        if (s.trim().equalsIgnoreCase(FABRYCZNIE) || s.trim().equalsIgnoreCase("domyslnie") || s.trim().equalsIgnoreCase("domyślnie")) return this.zapisz(p, p.fabryczna, kto);
        switch (p.rodzaj) {
            case PRZELACZNIK: {
                Boolean b = switch (s.toLowerCase(Locale.ROOT)) {
                    case "tak", "true", "on", "wlacz", "włącz", "1" -> Boolean.TRUE;
                    case "nie", "false", "off", "wylacz", "wyłącz", "0" -> Boolean.FALSE;
                    default -> null;
                };
                return b == null ? "wpisz tak albo nie" : this.zapisz(p, b, kto);
            }
            case LICZBA: {
                double v;
                try { v = Double.parseDouble(s.replace(',', '.')); }
                catch (NumberFormatException e) { return "\"" + s + "\" to nie jest liczba"; }
                if (!Double.isFinite(v)) return "\"" + s + "\" to nie jest liczba";
                if (p.calkowita && v != Math.rint(v)) return "tu musi być liczba całkowita";
                if (v < p.min || v > p.max) return "dozwolone jest od " + liczba(p.min) + " do " + liczba(p.max);
                return this.zapisz(p, p.calkowita ? (Object) (int) v : (Object) zaokr(v), kto);
            }
            default: {
                boolean puste = s.isBlank() || s.trim().equalsIgnoreCase("brak");
                if (p.tajne && !puste && !s.matches("https://\\S+/api/webhooks/\\S+")) return "to nie wygląda na link do webhooka z Discorda";
                if (p.komenda) s = s.replaceFirst("^/+", "");
                // tych tekstow nie da sie miec pustych, wiec "brak" przywraca fabryczny
                return this.zapisz(p, puste ? (p.tajne ? "" : p.fabryczna) : s, kto);
            }
        }
    }

    /** Klikniecie w panelu: o tyle krokow w gore albo w dol, zawsze w dozwolonym zakresie. */
    String przesun(Pole p, int ile, String kto) {
        double v = this.teraz(p) instanceof Number n ? n.doubleValue() : p.min;
        v = zaokr(Math.max(p.min, Math.min(p.max, v + ile * p.krok())));
        return this.zapisz(p, p.calkowita ? (Object) (int) Math.round(v) : (Object) v, kto);
    }

    private static double zaokr(double v) { return Math.round(v * 10000.0) / 10000.0; }

    private String zapisz(Pole p, Object v, String kto) {
        String przed = tekst(p, this.teraz(p));
        if (p.plik != null) {
            String blad = this.doPliku(p, v);
            if (blad != null) return blad;
        } else if (p.sciezka.endsWith(".wlaczony") && p.check != null) {
            this.plugin.setCheckAktywny(p.check, (Boolean) v);
        } else {
            Map<String, Object> z = new LinkedHashMap<String, Object>();
            z.put(p.klucz, v);
            String blad = this.plugin.konfigAC().zapiszPola(z);
            if (blad != null) return blad;
            if (p.sciezka.equals("nazwa")) this.plugin.zastosujNazwe();
        }
        String po = tekst(p, this.teraz(p));
        if (!po.equals(przed)) this.plugin.getLogger().info("Ustawienie " + p.sciezka + " zmienione z gry (" + kto + "): " + przed + " -> " + po);
        return null;
    }

    private String doPliku(Pole p, Object v) {
        File f = new File(this.plugin.getDataFolder(), p.plik);
        YamlConfiguration y = new YamlConfiguration();
        try {
            if (f.exists()) y.load(f);
            y.set(p.klucz, v);
            f.getParentFile().mkdirs();
            y.save(f);
        } catch (Exception e) {
            return "nie mogę zapisać pliku " + p.plik + " (sprawdź, czy nie ma w nim błędu)";
        }
        this.plugin.reload();
        return null;
    }

    /** Przywraca wartosci fabryczne. Pliki sprzed zmiany zostaja w folderze kopie/. Nazwy, komend i linku do Discorda nie rusza. */
    String fabryczne(Collection<Pole> ktore, String kto) {
        Map<String, Object> z = new LinkedHashMap<String, Object>();
        for (Pole p : ktore) {
            if (p.plik != null || p.tajne || p.sciezka.equals("nazwa") || p.fabryczna != null && p.komenda) continue;
            z.put(p.klucz, p.fabryczna);
        }
        this.plugin.konfigAC().kopie();
        String blad = this.plugin.konfigAC().zapiszPola(z);
        if (blad != null) return blad;
        this.plugin.reload();
        this.plugin.getLogger().info("Ustawienia fabryczne przywrócone z gry (" + kto + "): " + Slowa.ile(z.size(), "ustawienie", "ustawienia", "ustawień") + ".");
        return null;
    }
}
