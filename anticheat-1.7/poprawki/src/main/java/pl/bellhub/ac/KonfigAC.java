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

    // --- reach (bloki) ---
    public volatile double reachMax = 3.1;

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
                Files.write(f.toPath(), domyslny.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            this.log.warning("Nie moge utworzyc wykrywanie/" + klucz + ".yml: " + e.getMessage());
        }
        return YamlConfiguration.loadConfiguration(f);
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

            YamlConfiguration r = perCheck("reach", REACH_YML);
            this.reachMax = r.getDouble("max-bloki", this.reachMax);
            this.wlaczone.put("reach", r.getBoolean("wlaczony", true));

            YamlConfiguration fl = perCheck("fly", FLY_YML);
            this.flyMaxWzniesienie = fl.getDouble("max-wzniesienie-krat", this.flyMaxWzniesienie);
            this.flyNaPoziomJump = fl.getDouble("na-poziom-jumpboost", this.flyNaPoziomJump);
            this.flyProgWznos = fl.getInt("prog-wznoszenia-tickow", this.flyProgWznos);
            this.flyCzasSek = fl.getDouble("czas-lotu-sekund", this.flyCzasSek);
            this.wlaczone.put("fly", fl.getBoolean("wlaczony", true));

            YamlConfiguration sp = perCheck("speed", SPEED_YML);
            this.speedZiemia = sp.getDouble("ziemia", this.speedZiemia);
            this.speedPowietrze = sp.getDouble("powietrze", this.speedPowietrze);
            this.speedSlime = sp.getDouble("slime", this.speedSlime);
            this.speedLod = sp.getDouble("lod", this.speedLod);
            this.wlaczone.put("speed", sp.getBoolean("wlaczony", true));

            YamlConfiguration tm = perCheck("timer", TIMER_YML);
            this.timerDeny = tm.getDouble("deny-ratio", this.timerDeny);
            this.timerBan = tm.getDouble("ban-ratio", this.timerBan);
            this.wlaczone.put("timer", tm.getBoolean("wlaczony", true));

            YamlConfiguration hj = perCheck("highjump", HIGHJUMP_YML);
            this.skokBaza = hj.getDouble("bazowa-wysokosc", this.skokBaza);
            this.skokNaPoziom = hj.getDouble("na-poziom-jumpboost", this.skokNaPoziom);
            this.skokMargines = hj.getDouble("margines", this.skokMargines);
            this.wlaczone.put("highjump", hj.getBoolean("wlaczony", true));

            YamlConfiguration st = perCheck("step", STEP_YML);
            this.stepMax = st.getDouble("max-wysokosc", this.stepMax);
            this.wlaczone.put("step", st.getBoolean("wlaczony", true));

            YamlConfiguration spi = perCheck("spider", SPIDER_YML);
            this.spiderPod = spi.getInt("ticki-przy-scianie", this.spiderPod);
            this.wlaczone.put("spider", spi.getBoolean("wlaczony", true));

            YamlConfiguration ph = perCheck("phase", PHASE_YML);
            this.phasePod = ph.getInt("ticki-w-bloku", this.phasePod);
            this.wlaczone.put("phase", ph.getBoolean("wlaczony", true));

            YamlConfiguration ww = perCheck("waterwalk", WATERWALK_YML);
            this.waterPod = ww.getInt("ticki-na-wodzie", this.waterPod);
            this.wlaczone.put("waterwalk", ww.getBoolean("wlaczony", true));

            YamlConfiguration fc = perCheck("fastclimb", FASTCLIMB_YML);
            this.climbMax = fc.getDouble("max-predkosc", this.climbMax);
            this.climbPod = fc.getInt("ticki", this.climbPod);
            this.wlaczone.put("fastclimb", fc.getBoolean("wlaczony", true));

            YamlConfiguration nf = perCheck("nofall", NOFALL_YML);
            this.nofallMin = nf.getDouble("min-upadek", this.nofallMin);
            this.nofallFalldistMax = nf.getDouble("max-falldistance", this.nofallFalldistMax);
            this.wlaczone.put("nofall", nf.getBoolean("wlaczony", true));

            YamlConfiguration am = perCheck("strafe", STRAFE_YML);
            this.airAccelMax = am.getDouble("max-przyspieszenie", this.airAccelMax);
            this.airPod = am.getInt("ticki", this.airPod);
            this.wlaczone.put("strafe", am.getBoolean("wlaczony", true));

            YamlConfiguration im = perCheck("inventorymove", INVMOVE_YML);
            this.invalidH = im.getDouble("max-ruch-blink", this.invalidH);
            this.wlaczone.put("inventorymove", im.getBoolean("wlaczony", true));

            YamlConfiguration sc = perCheck("scaffold", SCAFFOLD_YML);
            this.scaffoldMin = sc.getInt("min-blokow", this.scaffoldMin);
            this.scaffoldOknoMs = sc.getLong("okno-ms", this.scaffoldOknoMs);
            this.wlaczone.put("scaffold", sc.getBoolean("wlaczony", true));

            YamlConfiguration wb = perCheck("webbypass", WEBBYPASS_YML);
            this.wlaczone.put("webbypass", wb.getBoolean("wlaczony", true));
        } catch (Exception e) {
            this.log.warning("Nie moge wczytac plikow per-check (wykrywanie/): " + e.getMessage());
        }
    }

    /** Nakladamy "wlaczony" z plikow na panel checkow (plik = zrodlo prawdy przy starcie/reload). */
    public void zastosujPanel(BellHubAC plugin) {
        if (plugin == null) return;
        for (Map.Entry<String, Boolean> e : this.wlaczone.entrySet()) {
            pl.bellhub.ac.check.CheckType t = pl.bellhub.ac.check.CheckType.odKlucza(e.getKey());
            if (t != null) {
                try { plugin.setCheckAktywny(t, e.getValue().booleanValue()); } catch (Exception ignore) {}
            }
        }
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
      + "# wlaczony: false = ten check calkowicie wylaczony.\n\n";

    private static final String REACH_YML = NAG
      + "wlaczony: true\n"
      + "max-bloki: 3.1            # maks. zasieg ataku; powyzej = cios blokowany, powtarzane = VL do bana\n";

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
