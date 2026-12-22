package pl.bellhub.ac;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Konfiguracja antycheata Vexorac.
 * - Globalne (nazwa, ban, alerty) w pliku plugins/BellHubAC/anticheat.yml.
 * - KAZDY check ma WLASNY plik w plugins/BellHubAC/wykrywanie/<check>.yml z polem
 *   "wlaczony" oraz swoimi progami (Mateusz moze robic swoje configi per cheat).
 * Czytane raz przy starcie i przy /anticheat reload; detektory czytaja gotowe pola (bez IO na tick).
 */
public final class KonfigAC {
    private final File plik;
    private final File folderWykryw;
    private final Logger log;

    // --- system kar (anticheat.yml) ---
    public volatile int progBan = 5;
    public volatile double wygasanieSek = 45.0;
    public volatile int dniBana = 7;
    public volatile String banKomenda = "tempban {gracz} {dni}d Cheaty - Vexorac";
    public volatile String unbanKomenda = "pardon {gracz}";
    public volatile boolean alertKazdaBlokada = true;
    public volatile String nazwaAC = "Vexorac";

    // --- per-check: czy wlaczony (klucz CheckType -> bool). Nakladane na panel przy wczytaniu. ---
    public final Map<String, Boolean> wlaczone = new ConcurrentHashMap<String, Boolean>();
    // pliki per-check utworzone W TYM wczytaniu (nie istnialy wczesniej) - przy migracji
    // zachowujemy ich stan z panelu, zeby nie resetowac wyborow gracza (Mateusz: spider byl off).
    public final java.util.Set<String> nowoutworzone = ConcurrentHashMap.newKeySet();

    // --- per-check USTAWIENIA BANA (kazdy check ma WSZYSTKO w swoim pliku; brak = wartosc globalna) ---
    private final Map<String, Boolean> banCheck = new ConcurrentHashMap<String, Boolean>();   // czy banowac
    private final Map<String, Integer> progCheck = new ConcurrentHashMap<String, Integer>();  // po ilu wykryc
    private final Map<String, Integer> dniCheck = new ConcurrentHashMap<String, Integer>();   // dni bana
    private final Map<String, Double> wygasCheck = new ConcurrentHashMap<String, Double>();   // wygasanie sek
    private final Map<String, String> komendaCheck = new ConcurrentHashMap<String, String>();// komenda bana

    /** Czy banowac za dany check (per-check, fallback: true). */
    public boolean banujeFor(pl.bellhub.ac.check.CheckType t) {
        Boolean b = this.banCheck.get(t.key());
        return b == null || b.booleanValue();
    }
    /** Po ilu wykryciach tego checka ban (per-check, fallback: globalny progBan). */
    public int progFor(pl.bellhub.ac.check.CheckType t) {
        Integer i = this.progCheck.get(t.key());
        return Math.max(1, i != null ? i.intValue() : this.progBan);
    }
    /** Wygasanie VL tego checka w ms (per-check, fallback: globalne). */
    public long wygasMsFor(pl.bellhub.ac.check.CheckType t) {
        Double d = this.wygasCheck.get(t.key());
        double s = d != null ? d.doubleValue() : this.wygasanieSek;
        return (long) Math.max(1000.0, s * 1000.0);
    }
    /** Dni bana za dany check (per-check, fallback: globalne). */
    public int dniFor(pl.bellhub.ac.check.CheckType t) {
        Integer i = this.dniCheck.get(t.key());
        return i != null ? i.intValue() : this.dniBana;
    }
    /** Komenda bana za dany check (per-check niepuste, fallback: globalna). */
    public String komendaFor(pl.bellhub.ac.check.CheckType t) {
        String s = this.komendaCheck.get(t.key());
        return (s != null && !s.trim().isEmpty()) ? s : this.banKomenda;
    }

    /** Wczytaj sekcje ban: z pliku per-check do map (puste/brak = globalne). */
    private void wczytajBan(YamlConfiguration c, String klucz) {
        if (c.isSet("ban.banowac")) this.banCheck.put(klucz, Boolean.valueOf(c.getBoolean("ban.banowac", true)));
        if (c.isSet("ban.po-ilu-wykryciach")) this.progCheck.put(klucz, Integer.valueOf(c.getInt("ban.po-ilu-wykryciach", this.progBan)));
        if (c.isSet("ban.dni-bana")) this.dniCheck.put(klucz, Integer.valueOf(c.getInt("ban.dni-bana", this.dniBana)));
        if (c.isSet("ban.wygasanie-sekund")) this.wygasCheck.put(klucz, Double.valueOf(c.getDouble("ban.wygasanie-sekund", this.wygasanieSek)));
        String km = c.getString("ban.komenda", "");
        if (km != null && !km.trim().isEmpty()) this.komendaCheck.put(klucz, km);
        // wlasna wiadomosc alertu (opcja usera)
        String w = c.getString("wiadomosc-alertu", "");
        if (w != null && !w.trim().isEmpty()) this.wiadomoscCheck.put(klucz, w);
    }

    /**
     * Nadpisanie ustawien checka z sekcji mozg.yml (checki.<klucz>). mozg jest NADRZEDNY nad
     * plikami wykrywanie/*.yml i anticheat.yml - ustawiamy tylko te klucze ktore istnieja.
     * Dzieki temu mozg.yml moze byc jedynym miejscem konfiguracji, a brakujace klucze = fallback.
     */
    private void nadpiszZMozgu(org.bukkit.configuration.ConfigurationSection s, String klucz) {
        if (s == null) return;
        // enable
        if (s.isSet("wlaczony")) this.wlaczone.put(klucz, Boolean.valueOf(s.getBoolean("wlaczony", true)));
        // progi per check (te same klucze co w plikach wykrywanie/<klucz>.yml)
        if ("reach".equals(klucz) && s.isSet("max-bloki")) this.reachMax = s.getDouble("max-bloki", this.reachMax);
        if ("fly".equals(klucz)) {
            if (s.isSet("max-wzniesienie-krat")) this.flyMaxWzniesienie = s.getDouble("max-wzniesienie-krat", this.flyMaxWzniesienie);
            if (s.isSet("na-poziom-jumpboost")) this.flyNaPoziomJump = s.getDouble("na-poziom-jumpboost", this.flyNaPoziomJump);
            if (s.isSet("prog-wznoszenia-tickow")) this.flyProgWznos = s.getInt("prog-wznoszenia-tickow", this.flyProgWznos);
            if (s.isSet("czas-lotu-sekund")) this.flyCzasSek = s.getDouble("czas-lotu-sekund", this.flyCzasSek);
        }
        if ("speed".equals(klucz)) {
            if (s.isSet("ziemia")) this.speedZiemia = s.getDouble("ziemia", this.speedZiemia);
            if (s.isSet("powietrze")) this.speedPowietrze = s.getDouble("powietrze", this.speedPowietrze);
            if (s.isSet("slime")) this.speedSlime = s.getDouble("slime", this.speedSlime);
            if (s.isSet("lod")) this.speedLod = s.getDouble("lod", this.speedLod);
        }
        if ("timer".equals(klucz)) {
            if (s.isSet("deny-ratio")) this.timerDeny = s.getDouble("deny-ratio", this.timerDeny);
            if (s.isSet("ban-ratio")) this.timerBan = s.getDouble("ban-ratio", this.timerBan);
        }
        if ("highjump".equals(klucz)) {
            if (s.isSet("bazowa-wysokosc")) this.skokBaza = s.getDouble("bazowa-wysokosc", this.skokBaza);
            if (s.isSet("na-poziom-jumpboost")) this.skokNaPoziom = s.getDouble("na-poziom-jumpboost", this.skokNaPoziom);
            if (s.isSet("margines")) this.skokMargines = s.getDouble("margines", this.skokMargines);
        }
        if ("step".equals(klucz) && s.isSet("max-wysokosc")) this.stepMax = s.getDouble("max-wysokosc", this.stepMax);
        if ("spider".equals(klucz) && s.isSet("ticki-przy-scianie")) this.spiderPod = s.getInt("ticki-przy-scianie", this.spiderPod);
        if ("phase".equals(klucz) && s.isSet("ticki-w-bloku")) this.phasePod = s.getInt("ticki-w-bloku", this.phasePod);
        if ("waterwalk".equals(klucz) && s.isSet("ticki-na-wodzie")) this.waterPod = s.getInt("ticki-na-wodzie", this.waterPod);
        if ("fastclimb".equals(klucz)) {
            if (s.isSet("max-predkosc")) this.climbMax = s.getDouble("max-predkosc", this.climbMax);
            if (s.isSet("ticki")) this.climbPod = s.getInt("ticki", this.climbPod);
        }
        if ("nofall".equals(klucz)) {
            if (s.isSet("min-upadek")) this.nofallMin = s.getDouble("min-upadek", this.nofallMin);
            if (s.isSet("max-falldistance")) this.nofallFalldistMax = s.getDouble("max-falldistance", this.nofallFalldistMax);
        }
        if ("strafe".equals(klucz)) {
            if (s.isSet("max-przyspieszenie")) this.airAccelMax = s.getDouble("max-przyspieszenie", this.airAccelMax);
            if (s.isSet("ticki")) this.airPod = s.getInt("ticki", this.airPod);
        }
        if ("inventorymove".equals(klucz) && s.isSet("max-ruch-blink")) this.invalidH = s.getDouble("max-ruch-blink", this.invalidH);
        if ("scaffold".equals(klucz)) {
            if (s.isSet("min-blokow")) this.scaffoldMin = s.getInt("min-blokow", this.scaffoldMin);
            if (s.isSet("okno-ms")) this.scaffoldOknoMs = s.getLong("okno-ms", this.scaffoldOknoMs);
        }
        // ban: (nadrzedny nad plikiem per-check i globalnym)
        org.bukkit.configuration.ConfigurationSection b = s.getConfigurationSection("ban");
        if (b != null) {
            if (b.isSet("banowac")) this.banCheck.put(klucz, Boolean.valueOf(b.getBoolean("banowac", true)));
            if (b.isSet("po-ilu-wykryciach")) this.progCheck.put(klucz, Integer.valueOf(b.getInt("po-ilu-wykryciach", this.progBan)));
            if (b.isSet("prog-naruszen")) this.progCheck.put(klucz, Integer.valueOf(b.getInt("prog-naruszen", this.progBan)));
            if (b.isSet("dni-bana")) this.dniCheck.put(klucz, Integer.valueOf(b.getInt("dni-bana", this.dniBana)));
            if (b.isSet("wygasanie-sekund")) this.wygasCheck.put(klucz, Double.valueOf(b.getDouble("wygasanie-sekund", this.wygasanieSek)));
            String km = b.getString("komenda", "");
            if (km != null && !km.trim().isEmpty()) this.komendaCheck.put(klucz, km);
        }
        // wlasna wiadomosc alertu
        String w = s.getString("wiadomosc-alertu", "");
        if (w != null && !w.trim().isEmpty()) this.wiadomoscCheck.put(klucz, w);
        // punishments: {VL: komenda}
        org.bukkit.configuration.ConfigurationSection p = s.getConfigurationSection("punishments");
        if (p != null) {
            java.util.TreeMap<Integer, String> mapa = new java.util.TreeMap<Integer, String>();
            for (String k : p.getKeys(false)) {
                try {
                    int vl = Integer.parseInt(k.trim());
                    String kom = p.getString(k, "");
                    if (kom != null && !kom.trim().isEmpty()) mapa.put(Integer.valueOf(vl), kom.trim());
                } catch (NumberFormatException ignore) {}
            }
            if (!mapa.isEmpty()) this.punishmenty.put(klucz, mapa);
        }
    }

    // --- MOZG OPERACJI: centralny config walki (mozg.yml) ---
    public volatile double reachMax = 3.01;             // z ilu kratek gracz moze hitnac (3.01 = max, 3.02+ = flag)
    public volatile long blokadaThrottleMs = 0L;        // 0 = pokazuj KAZDE cofniecie (Mateusz); wyzej = rzadziej
    // ZAMROZENIE (lockdown): gdy cheater zbliza sie do bana, unieruchom go w miejscu (stoi, nic nie zrobi).
    public volatile boolean zamrozenieWlaczone = true;
    public volatile long zamrozenieMs = 2000L;          // jak dlugo trzymac zamrozonego po wykryciu
    public volatile int zamrozenieOdVl = 2;             // od ktorego VL zaczynamy mrozic (prog zwykle 5)
    public volatile double hitboxTolGracz = 0.04;       // o ile powiekszony hitbox GRACZA tolerowany
    public volatile double hitboxTolOgolna = 0.2;       // tolerancja dla mobow/reszty

    // --- per-check: wlasna wiadomosc alertu (opcja "wiadomosc-alertu" w pliku checka LUB w mozg.yml) ---
    private final Map<String, String> wiadomoscCheck = new ConcurrentHashMap<String, String>();
    /** Wlasna wiadomosc alertu dla checka (placeholdery {gracz} {check} {x} {prog} {typ} {uuid}); null = domyslny format. */
    public String wiadomoscFor(pl.bellhub.ac.check.CheckType t) {
        return this.wiadomoscCheck.get(t.key());
    }

    // --- FALLBACK NAZW cheatow (mozg.yml: nazwy:). Gdy check nie zna nazwy -> bierzemy stad, nigdy "Unknown". ---
    private final Map<String, String> nazwyFallback = new ConcurrentHashMap<String, String>();
    /** Nazwa checka z mapowania w mozg.yml (nazwy:), lub null gdy brak -> wtedy uzyj CheckType.nazwaAlert(). */
    public String nazwaFor(pl.bellhub.ac.check.CheckType t) {
        if (t == null) return null;
        return this.nazwyFallback.get(t.key());
    }
    /** Nazwa checka ktora NIGDY nie jest pusta: mapowanie z mozg.yml -> nazwaAlert() -> klucz. */
    public String nazwaBezpieczna(pl.bellhub.ac.check.CheckType t) {
        if (t == null) return "Cheat";
        String m = this.nazwyFallback.get(t.key());
        if (m != null && !m.trim().isEmpty()) return m.trim();
        String n = t.nazwaAlert();
        if (n != null && !n.trim().isEmpty()) return n;
        return t.key();
    }

    // --- PUNISHMENTS per-VL (mozg.yml: checki.<check>.punishments: {VL: komenda}). ---
    private final Map<String, java.util.TreeMap<Integer, String>> punishmenty =
            new ConcurrentHashMap<String, java.util.TreeMap<Integer, String>>();
    /** Komenda do wykonania przy DOKLADNIE tym poziomie VL dla checka (placeholdery jak w komendzie bana), lub null. */
    public String punishmentFor(pl.bellhub.ac.check.CheckType t, int vl) {
        if (t == null) return null;
        java.util.TreeMap<Integer, String> m = this.punishmenty.get(t.key());
        if (m == null) return null;
        return m.get(Integer.valueOf(vl));
    }

    // --- speed (kr/tick, gra 20/s) ---
    public volatile double speedZiemia = 0.45;
    public volatile double speedPowietrze = 0.62;
    public volatile double speedSlime = 0.55;
    public volatile double speedLod = 0.70;

    // --- timer (krotnosc normy 20/s) ---
    public volatile double timerDeny = 1.22;
    public volatile double timerBan = 1.45;

    // --- fly ---
    public volatile double flyMaxWzniesienie = 1.5;  // max krat nad ostatnia ziemia (skok ~1.25); wyzej = fly
    public volatile double flyNaPoziomJump = 0.75;   // +tyle do limitu na kazdy poziom Jump Boost
    public volatile int flyProgWznos = 9;            // ticikow ciaglego wznoszenia = fly (sygnal dodatkowy)
    public volatile double flyCzasSek = 2.0;         // po tylu sek. potwierdzonego lotu = natychmiastowy ban

    // --- highjump (wysokosc w blokach) ---
    public volatile double skokBaza = 1.25;
    public volatile double skokNaPoziom = 0.63;
    public volatile double skokMargines = 0.5;

    // --- step ---
    public volatile double stepMax = 0.70;           // max wejscie na blok w 1 tick (vanilla <=0.6)

    // --- spider ---
    public volatile int spiderPod = 6;               // ticikow przy scianie w gore = spider

    // --- phase ---
    public volatile int phasePod = 5;                // ticikow w litym bloku = phase

    // --- waterwalk / jesus ---
    public volatile int waterPod = 7;                // ticikow chodzenia po wodzie = jesus

    // --- fastclimb ---
    public volatile double climbMax = 0.24;          // max |dy| na drabinie (vanilla ~0.12)
    public volatile int climbPod = 4;

    // --- nofall ---
    public volatile double nofallMin = 4.0;          // od tylu blokow spadku sprawdzamy
    public volatile double nofallFalldistMax = 3.0;  // ponizej tego fallDistance przy duzym spadku = ukrywanie

    // --- strafe / air movement ---
    public volatile double airAccelMax = 0.20;       // max przyrost poziomej w powietrzu (vanilla ~0.02)
    public volatile int airPod = 3;

    // --- inventorymove / blink ---
    public volatile double invalidH = 1.25;          // ruch poziomy >tyle w 1 tick = blink

    // --- scaffold ---
    public volatile int scaffoldMin = 4;             // tyle blokow-mostu pod rzad = scaffold
    public volatile long scaffoldOknoMs = 1600L;

    // ===================== SAMOUCZENIE (adaptacyjna baza "czystego" ruchu) =====================
    // Idea: uczymy sie jak wyglada NORMALNY (czysty) ruch graczy i dostrajamy progi do realiow
    // serwera. BEZPIECZENSTWO: uczymy sie TYLKO z zachowan ponizej aktualnego limitu (czyste probki),
    // a wynik jest ZACISNIETY do [podloga_fizyki, sufit_z_configu] - wiec nauka moze co najwyzej
    // ZAOSTRZYC wykrywanie do realnej bazy, NIGDY rozluznic ponad config => cheater nie "nauczy" AC lotu.
    public volatile boolean naukaWlaczona = true;
    public volatile double naukaMargines = 1.12;          // ile zapasu nad czystym szczytem (anty-falszywka)
    public volatile int naukaMinProbek = 3000;            // ile czystych probek zanim nauka zacznie dzialac
    private static final double NAUKA_LEAK = 0.9999925;   // powolny zanik starego szczytu na probke
    private final Map<String, double[]> nauka = new ConcurrentHashMap<String, double[]>(); // metryka -> {szczyt, probki}
    private volatile boolean naukaDirty = false;
    private final File plikNauka;

    /** Zapamietaj CZYSTA probke ruchu (wolac tylko dla zachowan uznanych za legalne/ponizej limitu). */
    public void ucz(String metryka, double wartosc) {
        if (!this.naukaWlaczona || Double.isNaN(wartosc) || Double.isInfinite(wartosc) || wartosc <= 0.0) return;
        double[] d = this.nauka.get(metryka);
        if (d == null) { d = new double[]{0.0, 0.0}; this.nauka.put(metryka, d); }
        double szczyt = d[0] * NAUKA_LEAK;         // powolny zanik - stare rekordy blakna
        if (wartosc > szczyt) szczyt = wartosc;
        d[0] = szczyt;
        d[1] = d[1] + 1.0;
        this.naukaDirty = true;
    }

    /**
     * Adaptacyjny limit dla metryki: czysty_szczyt * margines, ale ZACISNIETY do [podloga, sufitConfig].
     * - za malo danych -> zwraca sufitConfig (zachowanie jak bez nauki).
     * - inaczej -> dostraja do realnej bazy serwera (zwykle zaciesnia), nigdy nie przekracza configu.
     */
    public double limitNauka(String metryka, double sufitConfig, double podloga) {
        if (!this.naukaWlaczona) return sufitConfig;
        double[] d = this.nauka.get(metryka);
        if (d == null || d[1] < this.naukaMinProbek) return sufitConfig;
        double adapt = d[0] * this.naukaMargines;
        if (adapt < podloga) adapt = podloga;
        if (adapt > sufitConfig) adapt = sufitConfig;
        return adapt;
    }

    /** Czysty szczyt nauczony dla metryki (0 = brak danych) - do podgladu/diagnostyki. */
    public double naukaSzczyt(String metryka) {
        double[] d = this.nauka.get(metryka);
        return d == null ? 0.0 : d[0];
    }
    public long naukaProbki(String metryka) {
        double[] d = this.nauka.get(metryka);
        return d == null ? 0L : (long) d[1];
    }

    private void wczytajNauke() {
        try {
            if (!this.plikNauka.exists()) return;
            YamlConfiguration c = YamlConfiguration.loadConfiguration(this.plikNauka);
            this.naukaWlaczona = c.getBoolean("wlaczona", this.naukaWlaczona);
            this.naukaMargines = c.getDouble("margines", this.naukaMargines);
            this.naukaMinProbek = c.getInt("min-probek", this.naukaMinProbek);
            org.bukkit.configuration.ConfigurationSection b = c.getConfigurationSection("baza");
            if (b != null) {
                for (String k : b.getKeys(false)) {
                    double szczyt = b.getDouble(k + ".szczyt", 0.0);
                    double probki = b.getDouble(k + ".probki", 0.0);
                    if (szczyt > 0.0) this.nauka.put(k, new double[]{szczyt, probki});
                }
            }
        } catch (Exception e) {
            this.log.warning("Nie moge wczytac nauki (nauka.yml): " + e.getMessage());
        }
    }

    /** Zapis nauczonej bazy do nauka.yml (wolane co jakis czas i przy wylaczeniu). */
    public void zapiszNauke() {
        if (!this.naukaDirty) return;
        try {
            YamlConfiguration c = new YamlConfiguration();
            c.set("wlaczona", Boolean.valueOf(this.naukaWlaczona));
            c.set("margines", Double.valueOf(this.naukaMargines));
            c.set("min-probek", Integer.valueOf(this.naukaMinProbek));
            c.options().header("Vexorac - SAMOUCZENIE. AC uczy sie czystego ruchu i dostraja progi.\n"
                    + "baza: metryka -> szczyt (najwyzszy czysty ruch) + probki (ile zebrano).\n"
                    + "wlaczona: false = wylacz nauke. margines = zapas nad czystym szczytem.\n"
                    + "Bezpieczne: nauka moze tylko zaostrzyc do realnej bazy, nigdy rozluznic ponad config.");
            for (Map.Entry<String, double[]> e : this.nauka.entrySet()) {
                c.set("baza." + e.getKey() + ".szczyt", Double.valueOf(e.getValue()[0]));
                c.set("baza." + e.getKey() + ".probki", Double.valueOf(e.getValue()[1]));
            }
            c.save(this.plikNauka);
            this.naukaDirty = false;
        } catch (Exception e) {
            this.log.warning("Nie moge zapisac nauki (nauka.yml): " + e.getMessage());
        }
    }

    public KonfigAC(File dataFolder, Logger log) {
        this.plik = new File(dataFolder, "anticheat.yml");
        this.folderWykryw = new File(dataFolder, "wykrywanie");
        this.plikNauka = new File(dataFolder, "nauka.yml");
        this.log = log;
    }

    public long wygasanieMs() { return (long) Math.max(1000.0, this.wygasanieSek * 1000.0); }
    public long flyCzasMs() { return (long) Math.max(500.0, this.flyCzasSek * 1000.0); }

    /** Czy check (po kluczu CheckType) jest wlaczony wg jego pliku. Domyslnie true. */
    public boolean wlaczony(String klucz) {
        Boolean b = this.wlaczone.get(klucz);
        return b == null || b.booleanValue();
    }

    /** Ustaw nazwe antycheata w locie i zapisz do anticheat.yml. */
    public void ustawNazwa(String nowa) {
        if (nowa == null || nowa.trim().isEmpty()) return;
        this.nazwaAC = nowa.trim();
        try {
            if (!this.plik.exists()) {
                this.plik.getParentFile().mkdirs();
                Files.write(this.plik.toPath(), DOMYSLNY.getBytes(StandardCharsets.UTF_8));
            }
            YamlConfiguration c = YamlConfiguration.loadConfiguration(this.plik);
            c.set("nazwa", this.nazwaAC);
            c.save(this.plik);
        } catch (Exception e) {
            this.log.warning("Nie moge zapisac nazwy do anticheat.yml: " + e.getMessage());
        }
    }

    // Wszystkie checki ktore maja config w scalonym pliku wykrywanie/checki.yml.
    private static final String[] CHECKI_KLUCZE = {
        "reach", "fly", "speed", "timer", "highjump", "step", "spider", "phase",
        "waterwalk", "fastclimb", "nofall", "strafe", "inventorymove", "scaffold", "webbypass"
    };

    /**
     * MIGRACJA: gdy tworzymy nowy scalony wykrywanie/checki.yml, przenosimy do niego wartosci
     * ze starych pojedynczych plikow wykrywanie/<check>.yml (zeby user nie stracil swoich configow),
     * po czym USUWAMY stare pliki - folder ma miec jeden plik (Mateusz: wszystko w jednym miejscu).
     */
    // checki ktorych wartosci przeniesiono ze starych plikow (maja realny wybor usera -> plik > panel).
    private final java.util.Set<String> zmigrowane = ConcurrentHashMap.newKeySet();

    private void migrujStarePliki(File fchecki) {
        this.zmigrowane.clear();
        try {
            YamlConfiguration cc = YamlConfiguration.loadConfiguration(fchecki);
            boolean cokolwiek = false;
            for (String klucz : CHECKI_KLUCZE) {
                File stary = new File(this.folderWykryw, klucz + ".yml");
                if (!stary.exists()) continue;
                YamlConfiguration os = YamlConfiguration.loadConfiguration(stary);
                for (String k : os.getKeys(true)) {
                    Object v = os.get(k);
                    if (v instanceof org.bukkit.configuration.ConfigurationSection) continue;
                    cc.set("checki." + klucz + "." + k, v);
                }
                this.zmigrowane.add(klucz);   // user mial swoj config -> NIE nadpisuj go panelem
                cokolwiek = true;
                try { stary.delete(); } catch (Exception ignore) {}
            }
            if (cokolwiek) {
                cc.save(fchecki);
                this.log.info("Vexorac: scalono stare pliki wykrywanie/*.yml w jeden checki.yml");
            }
        } catch (Exception e) {
            this.log.warning("Nie moge zmigrowac starych plikow per-check: " + e.getMessage());
        }
    }

    /**
     * ZASTOSUJ KALIBRACJE: na podstawie testu czysty vs cheat ustaw progi tak, by blokowac cheaty
     * ale nie czystych. Zwraca czytelny raport (co ustawiono / czego nie da sie rozroznic).
     */
    public java.util.List<String> zastosujKalibracje(pl.bellhub.ac.Kalibracja kal) {
        java.util.List<String> raport = new java.util.ArrayList<String>();
        try {
            File f = new File(this.folderWykryw, "checki.yml");
            if (!f.exists()) {
                this.folderWykryw.mkdirs();
                Files.write(f.toPath(), CHECKI_YML.getBytes(StandardCharsets.UTF_8));
            }
            YamlConfiguration cc = YamlConfiguration.loadConfiguration(f);
            boolean zmiana = false;
            // speed-ziemia -> checki.speed.ziemia
            zmiana |= wpiszProg(cc, kal, raport, "speed-ziemia", "checki.speed.ziemia", "Speed (ziemia)", "kr/tick");
            zmiana |= wpiszProg(cc, kal, raport, "speed-powietrze", "checki.speed.powietrze", "Speed (powietrze)", "kr/tick");
            // skok-wysokosc -> checki.fly.max-wzniesienie-krat (limit wzniesienia nad ziemia)
            zmiana |= wpiszProg(cc, kal, raport, "skok-wysokosc", "checki.fly.max-wzniesienie-krat", "Fly/Jump (wysokosc)", "bloku");
            // timer-ratio -> checki.timer.ban-ratio (oraz deny-ratio = ban-ratio*0.85)
            if (kal.rozroznialna("timer-ratio")) {
                double prog = kal.proponowanyProg("timer-ratio");
                cc.set("checki.timer.ban-ratio", Double.valueOf(round2(prog)));
                cc.set("checki.timer.deny-ratio", Double.valueOf(round2(Math.max(1.05, prog * 0.85))));
                raport.add("Timer: ban x" + round2(prog) + " (czysty x" + round2(kal.czystyMax("timer-ratio"))
                        + ", cheat x" + round2(kal.cheatMax("timer-ratio")) + ")");
                zmiana = true;
            } else if (kal.czysteProbki("timer-ratio") > 0) {
                raport.add("Timer: nie da sie rozroznic (czysty x" + round2(kal.czystyMax("timer-ratio"))
                        + ", cheat x" + round2(kal.cheatMax("timer-ratio")) + ")");
            }
            if (zmiana) { cc.save(f); this.wczytaj(); }   // zapis + przeladowanie progow
            if (raport.isEmpty()) raport.add("Brak danych - najpierw zrob test czysty i test cheat.");
        } catch (Exception e) {
            raport.add("Blad zapisu kalibracji: " + e.getMessage());
        }
        return raport;
    }

    private boolean wpiszProg(YamlConfiguration cc, pl.bellhub.ac.Kalibracja kal, java.util.List<String> raport,
                              String metryka, String sciezka, String nazwa, String jedn) {
        if (kal.czysteProbki(metryka) <= 0) return false;
        double cz = kal.czystyMax(metryka), ch = kal.cheatMax(metryka);
        if (kal.rozroznialna(metryka)) {
            double prog = round2(kal.proponowanyProg(metryka));
            cc.set(sciezka, Double.valueOf(prog));
            raport.add(nazwa + ": " + prog + " " + jedn + " (czysty " + round2(cz) + ", cheat " + round2(ch) + ")");
            return true;
        }
        raport.add(nazwa + ": nie da sie rozroznic (czysty " + round2(cz) + ", cheat " + round2(ch) + " " + jedn + ")");
        return false;
    }

    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }

    /** Zapisz wlaczony: do scalonego wykrywanie/checki.yml (uzywane przez GUI, by toggle byl trwaly). */
    public void ustawWlaczony(pl.bellhub.ac.check.CheckType t, boolean on) {
        if (t == null) return;
        this.wlaczone.put(t.key(), Boolean.valueOf(on));
        File f = new File(this.folderWykryw, "checki.yml");
        try {
            if (!f.exists()) {
                this.folderWykryw.mkdirs();
                Files.write(f.toPath(), CHECKI_YML.getBytes(StandardCharsets.UTF_8));
            }
            YamlConfiguration c = YamlConfiguration.loadConfiguration(f);
            c.set("checki." + t.key() + ".wlaczony", Boolean.valueOf(on));
            c.save(f);
        } catch (Exception e) {
            this.log.warning("Nie moge zapisac wlaczony do wykrywanie/checki.yml: " + e.getMessage());
        }
    }

    public void wczytaj() {
        try {
            if (!this.plik.exists()) {
                this.plik.getParentFile().mkdirs();
                Files.write(this.plik.toPath(), DOMYSLNY.getBytes(StandardCharsets.UTF_8));
                this.log.info("Utworzono domyslny anticheat.yml");
            }
            YamlConfiguration c = YamlConfiguration.loadConfiguration(this.plik);
            this.progBan = c.getInt("ban.prog-naruszen", this.progBan);
            this.wygasanieSek = c.getDouble("ban.wygasanie-sekund", this.wygasanieSek);
            this.dniBana = c.getInt("ban.dni-bana", this.dniBana);
            this.banKomenda = c.getString("ban.komenda", this.banKomenda);
            this.unbanKomenda = c.getString("ban.unban-komenda", this.unbanKomenda);
            this.nazwaAC = c.getString("nazwa", this.nazwaAC);
            if (this.nazwaAC == null || this.nazwaAC.trim().isEmpty()
                    || this.nazwaAC.trim().equalsIgnoreCase("BellHubAC")) {
                this.nazwaAC = "Vexorac";
                try { c.set("nazwa", this.nazwaAC); c.save(this.plik); } catch (Exception ignore) {}
            }
            if (this.banKomenda != null && this.banKomenda.contains("BellHubAC")) {
                this.banKomenda = this.banKomenda.replace("BellHubAC", "Vexorac");
                try { c.set("ban.komenda", this.banKomenda); c.save(this.plik); } catch (Exception ignore) {}
            }
            this.alertKazdaBlokada = c.getBoolean("alerty.kazda-blokada", this.alertKazdaBlokada);
            this.blokadaThrottleMs = c.getLong("alerty.throttle-blokady-ms", this.blokadaThrottleMs);
            this.zamrozenieWlaczone = c.getBoolean("kara.zamrozenie", this.zamrozenieWlaczone);
            this.zamrozenieMs = c.getLong("kara.zamrozenie-ms", this.zamrozenieMs);
            this.zamrozenieOdVl = c.getInt("kara.zamrozenie-od-vl", this.zamrozenieOdVl);
        } catch (Exception e) {
            this.log.warning("Nie moge wczytac anticheat.yml: " + e.getMessage());
        }

        // --- SCALONY plik wykrywanie/checki.yml: WSZYSTKIE checki w JEDNYM miejscu ---
        try {
            this.folderWykryw.mkdirs();
            // wyczysc per-check (reload ma odzwierciedlic usuniete nadpisania -> wroc do globalnych)
            this.banCheck.clear(); this.progCheck.clear(); this.dniCheck.clear();
            this.wygasCheck.clear(); this.komendaCheck.clear(); this.wiadomoscCheck.clear();
            this.nazwyFallback.clear(); this.punishmenty.clear();

            File fchecki = new File(this.folderWykryw, "checki.yml");
            boolean nowyScalony = !fchecki.exists();
            if (nowyScalony) {
                Files.write(fchecki.toPath(), CHECKI_YML.getBytes(StandardCharsets.UTF_8));
                this.migrujStarePliki(fchecki);  // przenies wartosci ze starych pojedynczych plikow + usun je
            }
            YamlConfiguration cc = YamlConfiguration.loadConfiguration(fchecki);
            org.bukkit.configuration.ConfigurationSection root = cc.getConfigurationSection("checki");
            for (String klucz : CHECKI_KLUCZE) {
                org.bukkit.configuration.ConfigurationSection sec = root == null ? null : root.getConfigurationSection(klucz);
                if (sec == null) { this.wlaczone.put(klucz, Boolean.TRUE); continue; }
                this.wlaczone.put(klucz, Boolean.valueOf(sec.getBoolean("wlaczony", true)));
                this.nadpiszZMozgu(sec, klucz);   // progi + ban + wiadomosc-alertu + punishments
                // nowy plik: zachowaj stan panelu TYLKO dla checkow bez zmigrowanego wyboru usera
                // (zmigrowany plik niesie realny wybor -> plik ma wygrac nad panelem, np. spider off)
                if (nowyScalony && !this.zmigrowane.contains(klucz)) this.nowoutworzone.add(klucz);
            }
        } catch (Exception e) {
            this.log.warning("Nie moge wczytac wykrywanie/checki.yml: " + e.getMessage());
        }

        // --- MOZG OPERACJI: mozg.yml (centralny config walki: reach, hitboxy) ---
        // Ladowany OSTATNI, wiec jest ZRODLEM PRAWDY dla reach (nadpisuje reach.yml).
        try {
            File mozg = new File(this.plik.getParentFile(), "mozg.yml");
            if (!mozg.exists()) {
                mozg.getParentFile().mkdirs();
                Files.write(mozg.toPath(), MOZG_YML.getBytes(StandardCharsets.UTF_8));
            }
            YamlConfiguration mc = YamlConfiguration.loadConfiguration(mozg);
            // walka (kompatybilnosc wstecz: plaskie klucze reach./hitbox.)
            this.reachMax = mc.getDouble("reach.max-bloki", this.reachMax);
            this.hitboxTolGracz = mc.getDouble("hitbox.tolerancja-gracz", this.hitboxTolGracz);
            this.hitboxTolOgolna = mc.getDouble("hitbox.tolerancja-ogolna", this.hitboxTolOgolna);

            // GLOBALNE nadpisania z mozg.yml (opcjonalne; brak klucza = zostaje z anticheat.yml)
            if (mc.isSet("nazwa")) {
                String n = mc.getString("nazwa", this.nazwaAC);
                if (n != null && !n.trim().isEmpty()) this.nazwaAC = n.trim();
            }
            org.bukkit.configuration.ConfigurationSection gb = mc.getConfigurationSection("ban");
            if (gb != null) {
                if (gb.isSet("prog-naruszen")) this.progBan = gb.getInt("prog-naruszen", this.progBan);
                if (gb.isSet("po-ilu-wykryciach")) this.progBan = gb.getInt("po-ilu-wykryciach", this.progBan);
                if (gb.isSet("wygasanie-sekund")) this.wygasanieSek = gb.getDouble("wygasanie-sekund", this.wygasanieSek);
                if (gb.isSet("dni-bana")) this.dniBana = gb.getInt("dni-bana", this.dniBana);
                String km = gb.getString("komenda", "");
                if (km != null && !km.trim().isEmpty()) this.banKomenda = km;
                String ukm = gb.getString("unban-komenda", "");
                if (ukm != null && !ukm.trim().isEmpty()) this.unbanKomenda = ukm;
            }
            if (mc.isSet("alerty.kazda-blokada")) this.alertKazdaBlokada = mc.getBoolean("alerty.kazda-blokada", this.alertKazdaBlokada);
            if (mc.isSet("alerty.throttle-blokady-ms")) this.blokadaThrottleMs = mc.getLong("alerty.throttle-blokady-ms", this.blokadaThrottleMs);
            if (mc.isSet("kara.zamrozenie")) this.zamrozenieWlaczone = mc.getBoolean("kara.zamrozenie", this.zamrozenieWlaczone);
            if (mc.isSet("kara.zamrozenie-ms")) this.zamrozenieMs = mc.getLong("kara.zamrozenie-ms", this.zamrozenieMs);
            if (mc.isSet("kara.zamrozenie-od-vl")) this.zamrozenieOdVl = mc.getInt("kara.zamrozenie-od-vl", this.zamrozenieOdVl);

            // FALLBACK NAZW: mozg.yml -> nazwy: { fly: "Fly (lot)", reach: "Reach", ... }
            org.bukkit.configuration.ConfigurationSection ns = mc.getConfigurationSection("nazwy");
            if (ns != null) {
                for (String k : ns.getKeys(false)) {
                    String v = ns.getString(k, "");
                    if (v != null && !v.trim().isEmpty()) this.nazwyFallback.put(k.trim().toLowerCase(), v.trim());
                }
            }

            // CENTRALNE nadpisania PER CHECK: mozg.yml -> checki.<klucz>.{wlaczony,progi,ban,punishments,wiadomosc-alertu}
            // mozg jest NADRZEDNY nad wykrywanie/*.yml. Dziala dla kazdego checka z listy.
            org.bukkit.configuration.ConfigurationSection checki = mc.getConfigurationSection("checki");
            if (checki != null) {
                for (String klucz : checki.getKeys(false)) {
                    this.nadpiszZMozgu(checki.getConfigurationSection(klucz), klucz.toLowerCase());
                }
            }
            // samouczenie: mozg.yml -> nauka: { wlaczona, margines, min-probek }
            if (mc.isSet("nauka.wlaczona")) this.naukaWlaczona = mc.getBoolean("nauka.wlaczona", this.naukaWlaczona);
            if (mc.isSet("nauka.margines")) this.naukaMargines = mc.getDouble("nauka.margines", this.naukaMargines);
            if (mc.isSet("nauka.min-probek")) this.naukaMinProbek = mc.getInt("nauka.min-probek", this.naukaMinProbek);
        } catch (Exception e) {
            this.log.warning("Nie moge wczytac mozg.yml: " + e.getMessage());
        }

        // --- SAMOUCZENIE: wczytaj nauczona baze (nauka.yml) ---
        this.wczytajNauke();
    }

    /**
     * Synchronizacja per-check pliku z panelem:
     * - plik NOWO UTWORZONY (migracja): NIE nadpisujemy panelu; zamiast tego zapisujemy do pliku
     *   AKTUALNY stan panelu, zeby zachowac wczesniejsze wybory gracza (np. spider wylaczony w GUI).
     * - plik ISTNIAL (gracz go edytowal): plik jest zrodlem prawdy -> nakladamy na panel.
     */
    public void zastosujPanel(BellHubAC plugin) {
        if (plugin == null) return;
        for (Map.Entry<String, Boolean> e : this.wlaczone.entrySet()) {
            pl.bellhub.ac.check.CheckType t = pl.bellhub.ac.check.CheckType.odKlucza(e.getKey());
            if (t == null) continue;
            try {
                if (this.nowoutworzone.contains(e.getKey())) {
                    boolean stanPanelu = plugin.panelAktywny(t);
                    this.ustawWlaczony(t, stanPanelu);   // zapisz realny stan do nowego pliku
                } else {
                    plugin.setCheckAktywny(t, e.getValue().booleanValue());
                }
            } catch (Exception ignore) {}
        }
        this.nowoutworzone.clear();
    }

    // ===================== DOMYSLNE TRESCI PLIKOW =====================
    private static final String DOMYSLNY =
        "# Vexorac - ustawienia GLOBALNE. Progi kazdego checka sa w osobnych plikach:\n"
      + "#   plugins/BellHubAC/wykrywanie/<check>.yml  (reach.yml, fly.yml, speed.yml, ...)\n\n"
      + "nazwa: Vexorac            # nazwa w alertach: [NAZWA] Gracz: X | Check: Y | Alert: Z/5\n\n"
      + "ban:\n"
      + "  prog-naruszen: 5        # tyle wykryc TEGO SAMEGO cheata = automatyczny ban\n"
      + "  wygasanie-sekund: 45    # co tyle sek. bez nowych wykryc spada 1 naruszenie (VL)\n"
      + "  dni-bana: 7\n"
      + "  # placeholdery: {gracz} nick, {dni} dni, {powod} powod, {typ} cheat, {uuid}\n"
      + "  komenda: \"tempban {gracz} {dni}d Cheaty - Vexorac\"\n"
      + "  unban-komenda: \"pardon {gracz}\"\n\n"
      + "alerty:\n"
      + "  kazda-blokada: true     # pokazuj na alertach KAZDE cofniecie/zablokowanie ruchu\n";

    private static final String NAG =
        "# Vexorac - config checka. Zmien wartosci i uzyj /ac reload albo zrestartuj serwer.\n"
      + "# wlaczony: false = ten check calkowicie wylaczony.\n"
      + "# Mozesz dopisac WLASNA wiadomosc alertu:  wiadomosc-alertu: \"&cNICK {gracz} - {check} {x}/{prog}\"\n"
      + "# Placeholdery: {gracz} {check} {x} {prog}. Kolory kodami & (np. &c = czerwony).\n"
      + "# Mozesz tez dopisac wlasne opcje (np. moje-ustawienie: 5) - plugin ich nie wywali.\n\n";

    // sekcja bana dolaczana do KAZDEGO pliku checka - pelna kontrola bana per kategoria.
    // Puste/usuniete = uzyj wartosci globalnej z anticheat.yml.
    private static final String BAN_SEKCJA =
        "\n# ----- ban za ten konkretny check (nadpisuje globalne z anticheat.yml) -----\n"
      + "ban:\n"
      + "  banowac: true           # false = wykrywa i blokuje, ale NIGDY nie banuje za ten check\n"
      + "  po-ilu-wykryciach: 5    # tyle wykryc TEGO checka = ban\n"
      + "  dni-bana: 7             # 0 = na zawsze (zalezy od komendy)\n"
      + "  wygasanie-sekund: 45    # co tyle sek. bez wykryc spada 1 naruszenie\n"
      + "  komenda: \"\"             # puste = globalna komenda z anticheat.yml; placeholdery {gracz} {dni} {powod} {typ} {uuid}\n";

    // Jeden scalony plik ze WSZYSTKIMI checkami (zamiast folderu wielu plikow).
    private static final String CHECKI_YML =
        "# ######################################################################\n"
      + "# #              WYKRYWANIE - wszystkie checki w JEDNYM pliku          #\n"
      + "# ######################################################################\n"
      + "# Kazdy check: wlaczony + progi + wlasna sekcja ban + opcjonalnie\n"
      + "# wiadomosc-alertu i punishments: {VL: komenda}.\n"
      + "# UWAGA: mozg.yml jest NADRZEDNY - jesli cos ustawisz tam, wygrywa z tym plikiem.\n"
      + "# Zmien i uzyj /ac reload albo zrestartuj serwer.\n"
      + "# Placeholdery wiadomosci: {gracz} {check} {x} {prog} {typ} {uuid}. Kolory kodem & (np. &c).\n"
      + "# Placeholdery komend: {gracz} {dni} {powod} {typ} {vl} {prog} {uuid}.\n\n"
      + "checki:\n"
      + "  reach:\n"
      + "    wlaczony: true\n"
      + "    # zasieg (max-bloki) ustawiasz w mozg.yml -> reach.max-bloki\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  fly:\n"
      + "    wlaczony: true\n"
      + "    max-wzniesienie-krat: 1.5\n"
      + "    na-poziom-jumpboost: 0.75\n"
      + "    prog-wznoszenia-tickow: 9\n"
      + "    czas-lotu-sekund: 2.0\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  speed:\n"
      + "    wlaczony: true\n"
      + "    ziemia: 0.45\n"
      + "    powietrze: 0.62\n"
      + "    slime: 0.55\n"
      + "    lod: 0.70\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  timer:\n"
      + "    wlaczony: true\n"
      + "    deny-ratio: 1.22\n"
      + "    ban-ratio: 1.45\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  highjump:\n"
      + "    wlaczony: true\n"
      + "    bazowa-wysokosc: 1.25\n"
      + "    na-poziom-jumpboost: 0.63\n"
      + "    margines: 0.5\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  step:\n"
      + "    wlaczony: true\n"
      + "    max-wysokosc: 0.70\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  spider:\n"
      + "    wlaczony: true\n"
      + "    ticki-przy-scianie: 6\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  phase:\n"
      + "    wlaczony: true\n"
      + "    ticki-w-bloku: 5\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  waterwalk:\n"
      + "    wlaczony: true\n"
      + "    ticki-na-wodzie: 7\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  fastclimb:\n"
      + "    wlaczony: true\n"
      + "    max-predkosc: 0.24\n"
      + "    ticki: 4\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  nofall:\n"
      + "    wlaczony: true\n"
      + "    min-upadek: 4.0\n"
      + "    max-falldistance: 3.0\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  strafe:\n"
      + "    wlaczony: true\n"
      + "    max-przyspieszenie: 0.20\n"
      + "    ticki: 3\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  inventorymove:\n"
      + "    wlaczony: true\n"
      + "    max-ruch-blink: 1.25\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  scaffold:\n"
      + "    wlaczony: true\n"
      + "    min-blokow: 4\n"
      + "    okno-ms: 1600\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "  webbypass:\n"
      + "    wlaczony: true\n"
      + "    ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n";

    private static final String MOZG_YML =
        "# ######################################################################\n"
      + "# #                        MOZG OPERACJI                               #\n"
      + "# #   Jedno miejsce z WSZYSTKIM co antycheat wie o graczu i walce.      #\n"
      + "# ######################################################################\n"
      + "# Zmien wartosc i uzyj /ac reload albo zrestartuj serwer.\n"
      + "# AKTYWNE (edytowalne) opcje walki sa na dole (sekcje reach: i hitbox:).\n"
      + "# Progi RUCHU edytujesz w folderze wykrywanie/<check>.yml - tu masz je\n"
      + "# wypisane dla podgladu (co, ile, gdzie zmienic).\n"
      + "#\n"
      + "# =============== CO GRACZ MOZE ROBIC (vanilla, bloki/tick) ============\n"
      + "# 1 blok/s = 0.05 kr/tick (20 tickow = 1 sekunda).\n"
      + "#   chod .................... 0.216 kr/tick  (~4.3 bl/s)\n"
      + "#   sprint .................. 0.281 kr/tick  (~5.6 bl/s)\n"
      + "#   sprint + skok (peak) .... 0.356 kr/tick  (chwilowo do ~0.56 na odbiciu)\n"
      + "#   lod (sprint) ............ ~0.40 kr/tick\n"
      + "#   lot creative ............ ~0.54 kr/tick\n"
      + "#   wysokosc skoku .......... 1.25 bloku\n"
      + "#   skok + Jump Boost I ..... 1.84 bloku   (II = 2.52; ~+0.63/poziom)\n"
      + "#   auto-step (wejscie) ..... <=0.60 bloku\n"
      + "#   wspinaczka (drabina) .... ~0.12 kr/tick\n"
      + "#   zasieg reki (hit) ....... 3.0 bloku (survival), tolerujemy do max ponizej\n"
      + "#\n"
      + "# =============== LIMITY RUCHU VEXORAC (gdzie zmienic) =================\n"
      + "#   SPEED  (wykrywanie/speed.yml):\n"
      + "#     ziemia 0.45 | powietrze 0.62 | slime 0.55 | lod 0.70 kr/tick\n"
      + "#   FLY    (wykrywanie/fly.yml):\n"
      + "#     max-wzniesienie 1.5 krat nad ziemia | +0.75/poziom JumpBoost\n"
      + "#     czas-lotu 2.0 s = natychmiastowy ban\n"
      + "#   HIGHJUMP (wykrywanie/highjump.yml): baza 1.25 + margines 0.5 (+0.63/poziom)\n"
      + "#   STEP (step.yml) ........ max-wysokosc 0.70 bloku\n"
      + "#   SPIDER (spider.yml) .... 6 ticikow przy scianie w powietrzu\n"
      + "#   PHASE (phase.yml) ...... 5 ticikow w litym bloku\n"
      + "#   WATERWALK (waterwalk.yml) 7 ticikow chodzenia po wodzie\n"
      + "#   FASTCLIMB (fastclimb.yml) max 0.24 kr/tick na drabinie\n"
      + "#   NOFALL (nofall.yml) .... upadek >=4 bloku a falldistance <3\n"
      + "#   STRAFE/AirMove (strafe.yml) przyspieszenie w powietrzu >0.20 kr/tick\n"
      + "#   INVENTORYMOVE (inventorymove.yml) ruch >1.25 kr/tick (blink) lub ruch z otwartym kontenerem\n"
      + "#   TIMER (timer.yml) ...... deny 1.22x | ban 1.45x normy (20 ruchow/s)\n"
      + "#   SCAFFOLD (scaffold.yml)  >=4 bloki mostu w 1.6 s\n"
      + "#   WEBBYPASS (webbypass.yml) ruch >0.13 kr/tick w pajeczynie\n"
      + "#\n"
      + "# =============== KARA ================================================\n"
      + "#   po 5 wykryciach TEGO SAMEGO checka = tempban 7 dni (wygasanie 45 s).\n"
      + "#   Globalne nizej (ban:), kazdy check moze miec wlasne (checki.<check>.ban:).\n"
      + "#\n"
      + "# ######################################################################\n"
      + "# #   AKTYWNE OPCJE (te ponizej NAPRAWDE dzialaja - to jest config)     #\n"
      + "# ######################################################################\n"
      + "# mozg.yml jest NADRZEDNY: co ustawisz tutaj, wygrywa z plikami wykrywanie/*.yml\n"
      + "# i z anticheat.yml. Czego tu NIE ma, bierze sie z tamtych (fallback).\n\n"
      + "# --- WALKA ---\n"
      + "reach:\n"
      + "  max-bloki: 3.01           # z ILU kratek gracz moze hitnac gracza (powyzej = cios blokowany)\n\n"
      + "hitbox:\n"
      + "  tolerancja-gracz: 0.04   # trafienia w GRACZA (mniej = ostrzej na hitbox-cheat)\n"
      + "  tolerancja-ogolna: 0.2   # moby / reszta\n\n"
      + "# --- NAZWA + KARA GLOBALNA (fallback dla checkow bez wlasnej sekcji ban) ---\n"
      + "nazwa: Vexorac\n"
      + "ban:\n"
      + "  prog-naruszen: 5          # tyle wykryc tego samego cheata = ban\n"
      + "  wygasanie-sekund: 45\n"
      + "  dni-bana: 7\n"
      + "  komenda: \"tempban {gracz} {dni}d Cheaty - Vexorac\"   # {gracz} {dni} {powod} {typ} {uuid}\n"
      + "  unban-komenda: \"pardon {gracz}\"\n"
      + "alerty:\n"
      + "  kazda-blokada: true       # pokazuj KAZDE cofniecie/zablokowanie ruchu\n"
      + "  throttle-blokady-ms: 0    # 0 = pokazuj doslownie kazde cofniecie; wyzej (np. 150) = rzadziej\n\n"
      + "# --- KARA / ZAMROZENIE (cheater zblizajacy sie do bana stoi w miejscu) ---\n"
      + "kara:\n"
      + "  zamrozenie: true          # true = unieruchom cheatera w miejscu az do bana\n"
      + "  zamrozenie-ms: 2000       # jak dlugo trzymac zamrozonego po wykryciu\n"
      + "  zamrozenie-od-vl: 2       # od ktorego poziomu naruszen zaczac mrozic (ban zwykle przy 5)\n\n"
      + "# --- SAMOUCZENIE (AC uczy sie czystej bazy ruchu) ---\n"
      + "nauka:\n"
      + "  wlaczona: true\n"
      + "  margines: 1.12            # zapas nad czystym szczytem\n"
      + "  min-probek: 3000          # ile czystych probek zanim nauka zacznie dzialac\n\n"
      + "# --- FALLBACK NAZW: gdy check nie zna nazwy naruszenia, bierze sie stad (nigdy puste/Unknown) ---\n"
      + "nazwy:\n"
      + "  reach: Reach\n"
      + "  hitbox: KillAura\n"
      + "  multiaura: KillAura\n"
      + "  elytra: AntyKomar\n"
      + "  fly: Fly\n"
      + "  airwalk: AirWalk\n"
      + "  speed: Speed\n"
      + "  timer: Timer\n"
      + "  webbypass: WebBypass\n"
      + "  step: Step\n"
      + "  highjump: Jump\n"
      + "  waterwalk: Jesus\n"
      + "  phase: Phase\n"
      + "  spider: Spider\n"
      + "  fastclimb: FastClimb\n"
      + "  nofall: NoFall\n"
      + "  strafe: AirMove\n"
      + "  inventorymove: InventoryMove\n"
      + "  scaffold: Scaffold\n\n"
      + "# --- CENTRALNE PROGI PER CHECK ---\n"
      + "# Odkomentuj pole, by nadpisac. 'wlaczony' zostaw zakomentowane, jesli wolisz sterowac z /ac gui\n"
      + "# (odkomentowany wlaczony: w mozg.yml WYGRYWA nad przyciskiem w GUI).\n"
      + "# Kazdy check moze miec: ban: {banowac, po-ilu-wykryciach, dni-bana, wygasanie-sekund, komenda},\n"
      + "# wiadomosc-alertu oraz punishments: {VL: komenda} (komenda przy dokladnie tym poziomie naruszen).\n"
      + "checki:\n"
      + "  reach:\n"
      + "    # wlaczony: true\n"
      + "    max-bloki: 3.01\n"
      + "    # wiadomosc-alertu: \"&cReach! {gracz} bije z dystansu ({x}/{prog})\"\n"
      + "    # ban: { banowac: true, po-ilu-wykryciach: 5, dni-bana: 7, wygasanie-sekund: 45, komenda: \"\" }\n"
      + "    # punishments:\n"
      + "    #   3: \"warn {gracz} Reach - obserwujemy\"\n"
      + "    #   5: \"tempban {gracz} 7d Reach - Vexorac\"\n"
      + "  speed:\n"
      + "    # wlaczony: true\n"
      + "    ziemia: 0.45\n"
      + "    powietrze: 0.62\n"
      + "    slime: 0.55\n"
      + "    lod: 0.70\n"
      + "  fly:\n"
      + "    max-wzniesienie-krat: 1.5\n"
      + "    na-poziom-jumpboost: 0.75\n"
      + "    prog-wznoszenia-tickow: 9\n"
      + "    czas-lotu-sekund: 2.0\n"
      + "  highjump:\n"
      + "    bazowa-wysokosc: 1.25\n"
      + "    na-poziom-jumpboost: 0.63\n"
      + "    margines: 0.5\n"
      + "  timer:\n"
      + "    deny-ratio: 1.22\n"
      + "    ban-ratio: 1.45\n"
      + "  step:\n"
      + "    max-wysokosc: 0.70\n"
      + "  spider:\n"
      + "    ticki-przy-scianie: 6\n"
      + "  phase:\n"
      + "    ticki-w-bloku: 5\n"
      + "  waterwalk:\n"
      + "    ticki-na-wodzie: 7\n"
      + "  fastclimb:\n"
      + "    max-predkosc: 0.24\n"
      + "    ticki: 4\n"
      + "  nofall:\n"
      + "    min-upadek: 4.0\n"
      + "    max-falldistance: 3.0\n"
      + "  strafe:\n"
      + "    max-przyspieszenie: 0.20\n"
      + "    ticki: 3\n"
      + "  inventorymove:\n"
      + "    max-ruch-blink: 1.25\n"
      + "  scaffold:\n"
      + "    min-blokow: 4\n"
      + "    okno-ms: 1600\n"
      + "  webbypass:\n"
      + "    # wlaczony: true\n"
      + "  hitbox:\n"
      + "    # wlaczony: true\n"
      + "  multiaura:\n"
      + "    # wlaczony: true\n"
      + "  elytra:\n"
      + "    # wlaczony: true\n";

    private static final String REACH_YML = NAG
      + "wlaczony: true\n"
      + "# UWAGA: zasieg (z ilu mozna hitnac) ustawiasz w pliku mozg.yml -> reach.max-bloki.\n"
      + "# Tu sterujesz tylko wlaczeniem checka i (nizej) banem.\n"
      + "# Wlasna wiadomosc alertu: odkomentuj ponizej.\n"
      + "# wiadomosc-alertu: \"&cReach! {gracz} bije z {x}/{prog}\"\n";

    private static final String FLY_YML = NAG
      + "wlaczony: true\n"
      + "max-wzniesienie-krat: 1.5   # ile krat nad ostatnia ziemia wolno (skok ~1.25); wyzej = FLY + cofniecie\n"
      + "na-poziom-jumpboost: 0.75   # +tyle do limitu na kazdy poziom efektu Jump Boost\n"
      + "prog-wznoszenia-tickow: 9   # tyle ticikow ciaglego wznoszenia = fly (sygnal dodatkowy)\n"
      + "czas-lotu-sekund: 2.0       # po tylu sek. potwierdzonego lotu = natychmiastowy ban\n";

    private static final String SPEED_YML = NAG
      + "wlaczony: true\n"
      + "# sufit poziomej predkosci (kr/tick = bloki/s / 20); sprint ~0.281, sprint+skok ~0.356\n"
      + "ziemia: 0.45\n"
      + "powietrze: 0.62           # bunnyhop/sprint-skok dochodzi ~0.56 - zapas na ping/ViaVersion\n"
      + "slime: 0.55\n"
      + "lod: 0.70\n";

    private static final String TIMER_YML = NAG
      + "wlaczony: true\n"
      + "# krotnosc normy 20 ruchow/s\n"
      + "deny-ratio: 1.22          # powyzej = blokuj nadmiarowe ruchy\n"
      + "ban-ratio: 1.45           # powyzej, utrzymane = do bana\n";

    private static final String HIGHJUMP_YML = NAG
      + "wlaczony: true\n"
      + "bazowa-wysokosc: 1.25     # wysokosc skoku bez efektu (bloki)\n"
      + "na-poziom-jumpboost: 0.63 # +tyle na kazdy poziom Jump Boost\n"
      + "margines: 0.5             # zapas na parkour/wskok na blok/ping\n";

    private static final String STEP_YML = NAG
      + "wlaczony: true\n"
      + "max-wysokosc: 0.70        # max wejscie na blok w 1 tick (vanilla auto-step <=0.6)\n";

    private static final String SPIDER_YML = NAG
      + "wlaczony: true\n"
      + "ticki-przy-scianie: 6     # tyle ticikow wspinania sie po scianie w gore = spider\n";

    private static final String PHASE_YML = NAG
      + "wlaczony: true\n"
      + "ticki-w-bloku: 5          # tyle ticikow z nogami i glowa w litym bloku = phase/noclip\n";

    private static final String WATERWALK_YML = NAG
      + "wlaczony: true\n"
      + "ticki-na-wodzie: 7        # tyle ticikow chodzenia po powierzchni wody = jesus/waterwalk\n";

    private static final String FASTCLIMB_YML = NAG
      + "wlaczony: true\n"
      + "max-predkosc: 0.24        # max |dy| na drabinie/pnaczu (vanilla ~0.12)\n"
      + "ticki: 4\n";

    private static final String NOFALL_YML = NAG
      + "wlaczony: true\n"
      + "min-upadek: 4.0           # od tylu blokow spadku sprawdzamy ukrywanie upadku\n"
      + "max-falldistance: 3.0     # jesli przy duzym spadku fallDistance < tyle = nofall\n";

    private static final String STRAFE_YML = NAG
      + "wlaczony: true\n"
      + "max-przyspieszenie: 0.20  # max przyrost poziomej predkosci w powietrzu (vanilla ~0.02)\n"
      + "ticki: 3\n";

    private static final String INVMOVE_YML = NAG
      + "wlaczony: true\n"
      + "max-ruch-blink: 1.25      # ruch poziomy > tyle krat w 1 tick = blink/invalid move\n";

    private static final String SCAFFOLD_YML = NAG
      + "wlaczony: true\n"
      + "min-blokow: 4             # tyle blokow-mostu pod rzad w oknie = scaffold (anuluje stawianie)\n"
      + "okno-ms: 1600             # okno czasu dla licznika blokow (ms)\n";

    private static final String WEBBYPASS_YML = NAG
      + "wlaczony: true            # szybkie przechodzenie przez pajeczyne / noslow podczas uzywania\n";
}
