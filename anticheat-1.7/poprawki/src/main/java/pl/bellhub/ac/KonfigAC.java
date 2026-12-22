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

    // --- MOZG OPERACJI: centralny config walki (mozg.yml) ---
    public volatile double reachMax = 3.1;              // z ilu kratek gracz moze hitnac
    public volatile double hitboxTolGracz = 0.04;       // o ile powiekszony hitbox GRACZA tolerowany
    public volatile double hitboxTolOgolna = 0.2;       // tolerancja dla mobow/reszty

    // --- per-check: wlasna wiadomosc alertu (opcja "wiadomosc-alertu" w pliku checka) ---
    private final Map<String, String> wiadomoscCheck = new ConcurrentHashMap<String, String>();
    /** Wlasna wiadomosc alertu dla checka (placeholdery {gracz} {check} {x} {prog}); null = domyslny format. */
    public String wiadomoscFor(pl.bellhub.ac.check.CheckType t) {
        return this.wiadomoscCheck.get(t.key());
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

    public KonfigAC(File dataFolder, Logger log) {
        this.plik = new File(dataFolder, "anticheat.yml");
        this.folderWykryw = new File(dataFolder, "wykrywanie");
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

    /** Wczytaj/utworz plik per-check w wykrywanie/<klucz>.yml. */
    private YamlConfiguration perCheck(String klucz, String domyslny) {
        File f = new File(this.folderWykryw, klucz + ".yml");
        try {
            if (!f.exists()) {
                this.folderWykryw.mkdirs();
                // kazdy plik dostaje tez pelna sekcje bana (Mateusz: WSZYSTKO o checku w jego pliku)
                Files.write(f.toPath(), (domyslny + BAN_SEKCJA).getBytes(StandardCharsets.UTF_8));
                this.nowoutworzone.add(klucz);   // nowy plik -> przy migracji zachowaj stan panelu
            } else {
                // MIGRACJA starszych plikow (1.7.94 bez sekcji ban): dopisz sekcje bana, by gracz
                // mial pelna kontrole w kazdym pliku bez usuwania plikow.
                YamlConfiguration ist = YamlConfiguration.loadConfiguration(f);
                if (!ist.isSet("ban.banowac")) {
                    Files.write(f.toPath(), BAN_SEKCJA.getBytes(StandardCharsets.UTF_8),
                            java.nio.file.StandardOpenOption.APPEND);
                }
            }
        } catch (Exception e) {
            this.log.warning("Nie moge utworzyc/zmigrowac wykrywanie/" + klucz + ".yml: " + e.getMessage());
        }
        return YamlConfiguration.loadConfiguration(f);
    }

    /** Zapisz wlaczony: do pliku wykrywanie/<klucz>.yml (uzywane przez GUI, by toggle byl trwaly). */
    public void ustawWlaczony(pl.bellhub.ac.check.CheckType t, boolean on) {
        if (t == null) return;
        this.wlaczone.put(t.key(), Boolean.valueOf(on));
        File f = new File(this.folderWykryw, t.key() + ".yml");
        if (!f.exists()) return;   // plik tylko dla checkow ktore maja swoj config
        try {
            YamlConfiguration c = YamlConfiguration.loadConfiguration(f);
            c.set("wlaczony", Boolean.valueOf(on));
            c.save(f);
        } catch (Exception e) {
            this.log.warning("Nie moge zapisac wlaczony do wykrywanie/" + t.key() + ".yml: " + e.getMessage());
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
        } catch (Exception e) {
            this.log.warning("Nie moge wczytac anticheat.yml: " + e.getMessage());
        }

        // --- per-check pliki w wykrywanie/ ---
        try {
            this.folderWykryw.mkdirs();
            // wyczysc per-check ban (reload ma odzwierciedlic usuniete nadpisania -> wroc do globalnych)
            this.banCheck.clear(); this.progCheck.clear(); this.dniCheck.clear();
            this.wygasCheck.clear(); this.komendaCheck.clear(); this.wiadomoscCheck.clear();

            YamlConfiguration r = perCheck("reach", REACH_YML);
            // zasieg (max-bloki) jest w mozg.yml; reach.yml steruje tylko wlaczeniem + banem.
            // backward-compat: jesli ktos ma max-bloki w reach.yml, uszanuj je (mozg nadpisze gdy ustawione).
            if (r.isSet("max-bloki")) this.reachMax = r.getDouble("max-bloki", this.reachMax);
            this.wlaczone.put("reach", r.getBoolean("wlaczony", true));
            this.wczytajBan(r, "reach");

            YamlConfiguration fl = perCheck("fly", FLY_YML);
            this.flyMaxWzniesienie = fl.getDouble("max-wzniesienie-krat", this.flyMaxWzniesienie);
            this.flyNaPoziomJump = fl.getDouble("na-poziom-jumpboost", this.flyNaPoziomJump);
            this.flyProgWznos = fl.getInt("prog-wznoszenia-tickow", this.flyProgWznos);
            this.flyCzasSek = fl.getDouble("czas-lotu-sekund", this.flyCzasSek);
            this.wlaczone.put("fly", fl.getBoolean("wlaczony", true));
            this.wczytajBan(fl, "fly");

            YamlConfiguration sp = perCheck("speed", SPEED_YML);
            this.speedZiemia = sp.getDouble("ziemia", this.speedZiemia);
            this.speedPowietrze = sp.getDouble("powietrze", this.speedPowietrze);
            this.speedSlime = sp.getDouble("slime", this.speedSlime);
            this.speedLod = sp.getDouble("lod", this.speedLod);
            this.wlaczone.put("speed", sp.getBoolean("wlaczony", true));
            this.wczytajBan(sp, "speed");

            YamlConfiguration tm = perCheck("timer", TIMER_YML);
            this.timerDeny = tm.getDouble("deny-ratio", this.timerDeny);
            this.timerBan = tm.getDouble("ban-ratio", this.timerBan);
            this.wlaczone.put("timer", tm.getBoolean("wlaczony", true));
            this.wczytajBan(tm, "timer");

            YamlConfiguration hj = perCheck("highjump", HIGHJUMP_YML);
            this.skokBaza = hj.getDouble("bazowa-wysokosc", this.skokBaza);
            this.skokNaPoziom = hj.getDouble("na-poziom-jumpboost", this.skokNaPoziom);
            this.skokMargines = hj.getDouble("margines", this.skokMargines);
            this.wlaczone.put("highjump", hj.getBoolean("wlaczony", true));
            this.wczytajBan(hj, "highjump");

            YamlConfiguration st = perCheck("step", STEP_YML);
            this.stepMax = st.getDouble("max-wysokosc", this.stepMax);
            this.wlaczone.put("step", st.getBoolean("wlaczony", true));
            this.wczytajBan(st, "step");

            YamlConfiguration spi = perCheck("spider", SPIDER_YML);
            this.spiderPod = spi.getInt("ticki-przy-scianie", this.spiderPod);
            this.wlaczone.put("spider", spi.getBoolean("wlaczony", true));
            this.wczytajBan(spi, "spider");

            YamlConfiguration ph = perCheck("phase", PHASE_YML);
            this.phasePod = ph.getInt("ticki-w-bloku", this.phasePod);
            this.wlaczone.put("phase", ph.getBoolean("wlaczony", true));
            this.wczytajBan(ph, "phase");

            YamlConfiguration ww = perCheck("waterwalk", WATERWALK_YML);
            this.waterPod = ww.getInt("ticki-na-wodzie", this.waterPod);
            this.wlaczone.put("waterwalk", ww.getBoolean("wlaczony", true));
            this.wczytajBan(ww, "waterwalk");

            YamlConfiguration fc = perCheck("fastclimb", FASTCLIMB_YML);
            this.climbMax = fc.getDouble("max-predkosc", this.climbMax);
            this.climbPod = fc.getInt("ticki", this.climbPod);
            this.wlaczone.put("fastclimb", fc.getBoolean("wlaczony", true));
            this.wczytajBan(fc, "fastclimb");

            YamlConfiguration nf = perCheck("nofall", NOFALL_YML);
            this.nofallMin = nf.getDouble("min-upadek", this.nofallMin);
            this.nofallFalldistMax = nf.getDouble("max-falldistance", this.nofallFalldistMax);
            this.wlaczone.put("nofall", nf.getBoolean("wlaczony", true));
            this.wczytajBan(nf, "nofall");

            YamlConfiguration am = perCheck("strafe", STRAFE_YML);
            this.airAccelMax = am.getDouble("max-przyspieszenie", this.airAccelMax);
            this.airPod = am.getInt("ticki", this.airPod);
            this.wlaczone.put("strafe", am.getBoolean("wlaczony", true));
            this.wczytajBan(am, "strafe");

            YamlConfiguration im = perCheck("inventorymove", INVMOVE_YML);
            this.invalidH = im.getDouble("max-ruch-blink", this.invalidH);
            this.wlaczone.put("inventorymove", im.getBoolean("wlaczony", true));
            this.wczytajBan(im, "inventorymove");

            YamlConfiguration sc = perCheck("scaffold", SCAFFOLD_YML);
            this.scaffoldMin = sc.getInt("min-blokow", this.scaffoldMin);
            this.scaffoldOknoMs = sc.getLong("okno-ms", this.scaffoldOknoMs);
            this.wlaczone.put("scaffold", sc.getBoolean("wlaczony", true));
            this.wczytajBan(sc, "scaffold");

            YamlConfiguration wb = perCheck("webbypass", WEBBYPASS_YML);
            this.wlaczone.put("webbypass", wb.getBoolean("wlaczony", true));
            this.wczytajBan(wb, "webbypass");
        } catch (Exception e) {
            this.log.warning("Nie moge wczytac plikow per-check (wykrywanie/): " + e.getMessage());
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
            this.reachMax = mc.getDouble("reach.max-bloki", this.reachMax);
            this.hitboxTolGracz = mc.getDouble("hitbox.tolerancja-gracz", this.hitboxTolGracz);
            this.hitboxTolOgolna = mc.getDouble("hitbox.tolerancja-ogolna", this.hitboxTolOgolna);
        } catch (Exception e) {
            this.log.warning("Nie moge wczytac mozg.yml: " + e.getMessage());
        }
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
      + "# =============== KARA (anticheat.yml: sekcja ban:) ===================\n"
      + "#   po 5 wykryciach TEGO SAMEGO checka = tempban 7 dni (wygasanie 45 s).\n"
      + "#   Kazdy check moze miec wlasna sekcje ban: w swoim pliku (nadrzedna).\n"
      + "#\n"
      + "# ######################################################################\n"
      + "# #   AKTYWNE OPCJE WALKI (te ponizej naprawde dzialaja - edytuj je)    #\n"
      + "# ######################################################################\n\n"
      + "reach:\n"
      + "  max-bloki: 3.1            # z ILU kratek gracz moze hitnac gracza (powyzej = cios blokowany)\n\n"
      + "hitbox:\n"
      + "  # jak bardzo powiekszony hitbox jest jeszcze tolerowany (wiecej = luzniej, mniej falszywek):\n"
      + "  tolerancja-gracz: 0.04   # dla trafien w GRACZA (hitbox-cheat bije w powiekszony model)\n"
      + "  tolerancja-ogolna: 0.2   # dla mobow / reszty\n\n"
      + "# Mozesz tu dopisac WLASNE opcje (np. moje-ustawienie: 5) - plik sie nie zepsuje,\n"
      + "# ale wymyslona nazwa zadziala dopiero jak podepne ja do kodu. Powiedz czego chcesz.\n"
      + "# Wlasna wiadomosc alertu dziala juz teraz - pole 'wiadomosc-alertu' w pliku checka.\n";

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
