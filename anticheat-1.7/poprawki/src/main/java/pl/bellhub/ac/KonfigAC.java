package pl.bellhub.ac;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ObjDoubleConsumer;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import pl.bellhub.ac.check.CheckType;

/**
 * Konfiguracja antycheata Vexorac:
 *  - mozg.yml              - centralny config: nazwa, bany, alerty, kary, progi,
 *  - wykrywanie/checki.yml - wszystkie checki w jednym pliku (wlaczony, progi, ban),
 *  - anticheat.yml         - ustawienia globalne (nazwa, ban, alerty).
 * To samo ustawienie moze byc w dwoch plikach. Zeby zmiana w "nie tym" pliku nie przepadala bez sladu,
 * pamietamy ostatnio uzyte wartosci: wygrywa plik, w ktorym cos zmieniono, i drugi jest wyrownywany.
 *
 * Czytane przy starcie i przy /ac reload; detektory czytaja gotowe pola (bez plikow w ticku).
 */
public final class KonfigAC {
    private final File plik;
    private final File plikMozg;
    private final File plikChecki;
    private final File plikNauka;
    private final File plikOstatnie;
    private final File folderWykryw;
    private final File folderKopie;
    private final Logger log;

    // --- kary ---
    public volatile int progBan;
    public volatile double wygasanieSek;
    public volatile int dniBana;
    public volatile String banKomenda;
    public volatile String unbanKomenda;
    public volatile boolean alertKazdaBlokada;
    public volatile long blokadaThrottleMs;             // 0 = pokazuj KAZDE cofniecie
    public volatile String nazwaAC = "Vexorac";
    public volatile boolean zamrozenieWlaczone;
    public volatile long zamrozenieMs;
    public volatile int zamrozenieOdVl;
    // --- webhook na Discorda ---
    public volatile String webhookUrl = "";
    public volatile boolean webhookWejscia = true, webhookWykrycia = true, webhookBany = true;
    public volatile int webhookOdVl = 1;

    // --- walka ---
    public volatile double reachMax;                    // z ilu kratek gracz moze uderzyc
    public volatile double hitboxTolGracz;
    public volatile double hitboxTolOgolna;

    // --- ruch (opis kazdego progu jest w pliku mozg.yml) ---
    public volatile double flyMaxWzniesienie, flyNaPoziomJump, flyCzasSek;
    public volatile int flyProgWznos;
    public volatile double elytraDowod;
    public volatile double speedZiemia, speedPowietrze, speedLod, speedNadmiar;
    public volatile double timerDeny, timerBan;
    public volatile double stepMax;
    public volatile int phasePod, waterPod;
    public volatile double climbMax;
    public volatile int climbPod;
    public volatile double nofallMin, nofallFalldistMax;
    public volatile double airAccelMax;
    public volatile int airPod;
    public volatile int scaffoldMin;
    public volatile long scaffoldOknoMs;

    // odrzut, celownik, ekwipunek, stawianie i kopanie
    /** Od ilu ciosow przez pajeczyne w ciagu minuty liczy sie wykrycie (0 = nie sprawdza). */
    public volatile int ciosyPrzezPajeczyne, auraRazem;
    public volatile double jazdaZapas, kbMin, kbCzesc, krysztalZapas, skokBlokada, auraDryf, auraPunkt, aimBezCiosow, auraPewnosc, auraSkok, aimBlad, aimPewnosc, aimBlokada, aimBlokada2, triggerPewnosc, triggerBlokada, triggerBlokada2, webPredkosc, noslowNadmiar, strafeNadmiar, speedWoda, blokZapas, blokChybienie, blokBlokada, kopCzas, nukerZapas;
    public volatile int kbIle, kbOddaj, auraCele, skokIle, auraProste, auraPion, totemReakcja, totemKliki, zbrojaKliki, blinkPaczka, nukerBloki, sprintIle, krokIle, skrzyniaNaraz, skrzyniaNaSekunde, skrzyniaReakcja,
            badIle, kolejnoscIle, machanieIle, sprintTicki, rzutyNaSekunde, czatWBiegu, czatPowtorki, czatNaraz, czatRowno;
    public volatile double lodkaUnosi, lodkaZakaz, czatOkno, czatCisza;
    public volatile long kbZapasMs;
    // gracze z lagiem
    public volatile boolean lagLagodniej;
    public volatile int lagPing, lagCoKtore;
    public volatile long lagMs;

    /** Jeden prog liczbowy: gdzie jest w pliku, wartosc domyslna, rozsadny zakres i stare wartosci domyslne. */
    private record Prog(String sciezka, double domyslna, double min, double max, ObjDoubleConsumer<KonfigAC> ustaw, double... stare) {}

    private static final Prog[] PROGI = {
        new Prog("checki.reach.max-bloki", 3.01, 2.9, 6.0, (k, v) -> k.reachMax = v, 3.1),
        new Prog("checki.fly.max-wzniesienie-krat", 1.5, 1.3, 10.0, (k, v) -> k.flyMaxWzniesienie = v),
        new Prog("checki.fly.na-poziom-jumpboost", 0.75, 0.65, 3.0, (k, v) -> k.flyNaPoziomJump = v),
        new Prog("checki.fly.elytra-dokladnosc", 0.35, 0.2, 100, (k, v) -> k.elytraDowod = v),
        new Prog("checki.fly.prog-wznoszenia-tickow", 9, 3, 100, (k, v) -> k.flyProgWznos = (int) v),
        new Prog("checki.fly.czas-lotu-sekund", 2.0, 0.5, 60.0, (k, v) -> k.flyCzasSek = v),
        new Prog("checki.speed.ziemia", 0.32, 0.29, 2.0, (k, v) -> k.speedZiemia = v, 0.45),
        new Prog("checki.speed.powietrze", 0.36, 0.33, 2.0, (k, v) -> k.speedPowietrze = v, 0.62),
        new Prog("checki.speed.lod", 0.45, 0.35, 3.0, (k, v) -> k.speedLod = v, 0.70),
        new Prog("checki.speed.nadmiar", 0.35, 0.15, 5.0, (k, v) -> k.speedNadmiar = v),
        new Prog("checki.speed.woda", 0.15, 0.05, 5, (k, v) -> k.speedWoda = v),
        new Prog("checki.timer.deny-ratio", 1.05, 1.02, 3.0, (k, v) -> k.timerDeny = v, 1.22),
        new Prog("checki.timer.ban-ratio", 1.20, 1.04, 5.0, (k, v) -> k.timerBan = v, 1.45),
        new Prog("checki.step.max-wysokosc", 0.70, 0.61, 5.0, (k, v) -> k.stepMax = v),
        new Prog("checki.phase.ticki-w-bloku", 5, 2, 100, (k, v) -> k.phasePod = (int) v),
        new Prog("checki.waterwalk.ticki-na-wodzie", 7, 3, 100, (k, v) -> k.waterPod = (int) v),
        new Prog("checki.fastclimb.max-predkosc", 0.20, 0.13, 3.0, (k, v) -> k.climbMax = v, 0.24),
        new Prog("checki.fastclimb.ticki", 4, 2, 100, (k, v) -> k.climbPod = (int) v),
        new Prog("checki.nofall.min-upadek", 4.0, 3.0, 50.0, (k, v) -> k.nofallMin = v),
        new Prog("checki.nofall.max-falldistance", 3.0, 0.5, 50.0, (k, v) -> k.nofallFalldistMax = v),
        new Prog("checki.strafe.max-przyspieszenie", 0.20, 0.08, 3.0, (k, v) -> k.airAccelMax = v),
        new Prog("checki.strafe.nadmiar", 0.10, 0.03, 5, (k, v) -> k.strafeNadmiar = v),
        new Prog("checki.strafe.ticki", 3, 2, 100, (k, v) -> k.airPod = (int) v),
        new Prog("checki.scaffold.min-blokow", 4, 3, 100, (k, v) -> k.scaffoldMin = (int) v),
        new Prog("checki.scaffold.okno-ms", 1600, 200, 20000, (k, v) -> k.scaffoldOknoMs = (long) v),
        new Prog("checki.velocity.min-odrzut", 0.25, 0.1, 2, (k, v) -> k.kbMin = v),
        new Prog("checki.velocity.ile-musi-przyjac", 0.35, 0.05, 0.9, (k, v) -> k.kbCzesc = v),
        new Prog("checki.velocity.po-ilu-odrzutach", 4, 2, 50, (k, v) -> k.kbIle = (int) v),
        new Prog("checki.velocity.oddaj-od", 2, 0, 50, (k, v) -> k.kbOddaj = (int) v),
        new Prog("checki.velocity.czas-na-reakcje-ms", 450, 250, 3000, (k, v) -> k.kbZapasMs = (long) v),
        new Prog("checki.multiaura.cele-naraz", 2, 2, 20, (k, v) -> k.auraCele = (int) v),
        new Prog("checki.wallhit.ciosy-przez-pajeczyne", 2, 0, 20, (k, v) -> k.ciosyPrzezPajeczyne = (int) v),
        new Prog("checki.crystal.zapas-zasiegu", 0.15, 0, 3, (k, v) -> k.krysztalZapas = v),
        new Prog("checki.aimlock.ile-skokow", 3, 2, 20, (k, v) -> k.skokIle = (int) v),
        new Prog("checki.aimlock.blokada-ciosow-sekund", 3.0, 0, 60, (k, v) -> k.skokBlokada = v),
        new Prog("checki.aimlock.ciosy-z-przelaczanym-sprintem", 2, 1, 20, (k, v) -> k.sprintIle = (int) v),
        new Prog("checki.aimlock.kroki-w-inna-strone", 8, 5, 16, (k, v) -> k.krokIle = (int) v),
        new Prog("checki.aimlock.proste-tory-celownika", 5, 3, 30, (k, v) -> k.auraProste = (int) v),
        new Prog("checki.aimlock.ruchy-tylko-w-pionie", 2, 1, 30, (k, v) -> k.auraPion = (int) v),
        new Prog("checki.aimlock.dowod-wyliczonego-punktu", 14.0, 11, 60, (k, v) -> k.auraPunkt = v),
        new Prog("checki.aimlock.pewnosc-aury", 0.7, 0.6, 10, (k, v) -> k.auraPewnosc = v),
        new Prog("checki.aimlock.wspolny-licznik", 1, 0, 1, (k, v) -> k.auraRazem = (int) v),
        new Prog("checki.aimlock.pewnosc-kamery", 1.0, 0.9, 10, (k, v) -> k.auraSkok = v),
        new Prog("checki.aimlock.max-dryf-celownika", 0.075, 0.02, 0.09, (k, v) -> k.auraDryf = v),
        new Prog("checki.cheststealer.przedmioty-naraz", 3, 2, 54, (k, v) -> k.skrzyniaNaraz = (int) v),
        new Prog("checki.cheststealer.przedmioty-na-sekunde", 15, 5, 100, (k, v) -> k.skrzyniaNaSekunde = (int) v),
        new Prog("checki.cheststealer.min-reakcja-ms", 100, 0, 120, (k, v) -> k.skrzyniaReakcja = (int) v),
        new Prog("checki.aim.max-blad-stopni", 0.35, 0.05, 1, (k, v) -> k.aimBlad = v),
        new Prog("checki.aim.dowod-bez-ciosow", 14.0, 11, 60, (k, v) -> k.aimBezCiosow = v),
        new Prog("checki.aim.pewnosc", 9.0, 7.2, 50, (k, v) -> k.aimPewnosc = v),
        new Prog("checki.aim.blokada-ciosow-sekund", 4.0, 0, 60, (k, v) -> k.aimBlokada = v),
        new Prog("checki.aim.kolejna-blokada-sekund", 15.0, 0, 300, (k, v) -> k.aimBlokada2 = v),
        new Prog("checki.triggerbot.pewnosc", 10.0, 7.5, 60, (k, v) -> k.triggerPewnosc = v),
        new Prog("checki.triggerbot.blokada-ciosow-sekund", 5.0, 0, 60, (k, v) -> k.triggerBlokada = v),
        new Prog("checki.triggerbot.kolejna-blokada-sekund", 20.0, 0, 300, (k, v) -> k.triggerBlokada2 = v),
        new Prog("checki.autototem.min-reakcja-ms", 90, 0, 150, (k, v) -> k.totemReakcja = (int) v),
        new Prog("checki.autototem.klikniecia-naraz", 2, 2, 10, (k, v) -> k.totemKliki = (int) v),
        new Prog("checki.autoarmor.klikniecia-naraz", 3, 2, 10, (k, v) -> k.zbrojaKliki = (int) v),
        new Prog("checki.webbypass.max-predkosc", 0.13, 0.13, 2, (k, v) -> k.webPredkosc = v),
        new Prog("checki.noslow.nadmiar", 0.15, 0.08, 5, (k, v) -> k.noslowNadmiar = v),
        new Prog("checki.blink.max-ruchow-naraz", 16, 14, 100, (k, v) -> k.blinkPaczka = (int) v),
        new Prog("checki.scaffold.zapas-zasiegu", 0.12, 0, 3, (k, v) -> k.blokZapas = v),
        new Prog("checki.scaffold.max-chybienie", 0.08, 0.05, 1, (k, v) -> k.blokChybienie = v),
        new Prog("checki.scaffold.blokada-stawiania-sekund", 3.0, 0, 60, (k, v) -> k.blokBlokada = v),
        new Prog("checki.speedmine.min-czas-kopania", 0.92, 0.3, 0.97, (k, v) -> k.kopCzas = v),
        new Prog("checki.nuker.bloki-naraz", 2, 2, 50, (k, v) -> k.nukerBloki = (int) v),
        new Prog("checki.nuker.zapas-zasiegu", 0.15, 0, 3, (k, v) -> k.nukerZapas = v),
        new Prog("checki.badpackets.po-ilu-razach", 2, 1, 100, (k, v) -> k.badIle = (int) v),
        new Prog("checki.packetorder.po-ilu-razach", 2, 1, 100, (k, v) -> k.kolejnoscIle = (int) v),
        new Prog("checki.noswing.po-ilu-razach", 2, 1, 100, (k, v) -> k.machanieIle = (int) v),
        new Prog("checki.sprint.ticki", 8, 4, 200, (k, v) -> k.sprintTicki = (int) v),
        new Prog("checki.fastuse.rzuty-na-sekunde", 16, 10, 100, (k, v) -> k.rzutyNaSekunde = (int) v),
        new Prog("checki.boatfly.unoszenie-krat", 0.35, 0.15, 5, (k, v) -> k.lodkaUnosi = v),
        new Prog("checki.boatfly.zakaz-wsiadania-sekund", 10, 0, 300, (k, v) -> k.lodkaZakaz = v),
        new Prog("checki.boatfly.zapas-predkosci", 1.1, 1, 5, (k, v) -> k.jazdaZapas = v),
        new Prog("checki.spammer.powtorki", 3, 2, 50, (k, v) -> k.czatPowtorki = (int) v),
        new Prog("checki.spammer.powtorki-okno-sekund", 60, 5, 180, (k, v) -> k.czatOkno = v),
        new Prog("checki.spammer.wiadomosci-na-10-sekund", 6, 2, 50, (k, v) -> k.czatNaraz = (int) v),
        new Prog("checki.spammer.rowny-odstep", 6, 0, 30, (k, v) -> k.czatRowno = v > 0 && v < 4 ? 4 : (int) v),
        new Prog("checki.spammer.bez-otwierania-czatu", 3, 0, 30, (k, v) -> k.czatWBiegu = (int) v),
        new Prog("checki.spammer.wyciszenie-sekund", 30, 0, 3600, (k, v) -> k.czatCisza = v),
    };

    /** Ustawienia z anticheat.yml, ktore sa tez w mozg.yml. */
    private static final String[] GLOBALNE = {
        "nazwa", "ban.prog-naruszen", "ban.wygasanie-sekund", "ban.dni-bana", "ban.komenda", "ban.unban-komenda",
        "alerty.kazda-blokada", "alerty.throttle-blokady-ms", "kara.zamrozenie", "kara.zamrozenie-ms", "kara.zamrozenie-od-vl",
        "discord.webhook-url", "discord.wejscia", "discord.wykrycia", "discord.bany", "discord.od-ilu-naruszen"
    };

    /** Pola z dawnych wersji, ktore nic juz nie zmieniaja (liczy je fizyka gry) - znikaja przy przenoszeniu pliku. */
    private static final Set<String> WYCOFANE = Set.of(
        "checki.speed.slime", "checki.highjump.bazowa-wysokosc", "checki.highjump.na-poziom-jumpboost", "checki.highjump.margines",
        "checki.spider.ticki-przy-scianie", "checki.inventorymove.max-ruch-blink", "checki.boatfly.ticki-w-powietrzu");

    /** Checki, ktorych dawniej nie bylo w panelu: blokowaly po cichu. Pierwszy stan bierzemy ze starych plikow. */
    private static final Set<String> NOWE_W_PANELU = Set.of("velocity", "wallhit", "multitask", "weaponswap", "crystal", "anchor",
        "nuker", "fastplace", "airplace", "ghosthand", "cheststealer", "fastuse");

    /** 1.7.108 (i TriggerBot z 1.7.110): te wykrycia doszly teraz i od razu maja dzialac (stary panel.yml ich nie zna, wiec go nie pytamy). */
    private static final Set<String> NOWE_4 = Set.of("aimlock", "aim", "criticals", "autototem", "autoarmor", "blink", "autotrap",
        "autoweb", "selftrap", "speedmine", "triggerbot",
        // 1.7.114
        "packetorder", "noswing", "sprint", "boatfly", "badpackets", "packetspam",
        // 1.7.123
        "spammer",
        // 1.7.115
        "noslow");

    /** Wykrycia z listy cheatow Mateusza: przy przejsciu na 1.7.108 wlaczamy je takze tam, gdzie byly wylaczone. */
    private static final Set<String> WLACZ_4 = Set.of("scaffold", "timer", "crystal", "anchor", "nuker", "hitbox", "multiaura", "reach",
        "fly", "nofall", "webbypass", "ghosthand", "weaponswap", "fastuse");

    /** Checki, ktore do 1.7.107 tylko zgadywaly po szybkosci, wiec mialy "banowac: false". Teraz maja pewne dowody. */
    private static final Set<String> BAN_4 = Set.of("crystal", "anchor", "nuker", "ghosthand", "weaponswap", "fastuse");

    /** Dawne osobne pliki wykrywanie/<check>.yml. */
    private static final String[] DAWNE_PLIKI = {
        "reach", "fly", "speed", "timer", "highjump", "step", "spider", "phase",
        "waterwalk", "fastclimb", "nofall", "strafe", "inventorymove", "scaffold", "webbypass"
    };

    // --- per check ---
    /** Czy check jest wlaczony (klucz -> stan z pliku). Nakladane na panel przy wczytaniu. */
    public final Map<String, Boolean> wlaczone = new ConcurrentHashMap<String, Boolean>();
    /** Sekcje, ktorych nie bylo w pliku: stan bierzemy z panelu, zeby nie zmienic wyborow admina. */
    private final Set<String> zPanelu = ConcurrentHashMap.newKeySet();
    /** Checki pierwszy raz pokazane w panelu: respektujemy ich dawne "enabled: false" ze starych plikow. */
    private final Set<String> zeStarych = ConcurrentHashMap.newKeySet();
    private final Map<String, Boolean> banCheck = new ConcurrentHashMap<String, Boolean>();
    private final Map<String, Integer> progCheck = new ConcurrentHashMap<String, Integer>();
    private final Map<String, Integer> dniCheck = new ConcurrentHashMap<String, Integer>();
    private final Map<String, Double> wygasCheck = new ConcurrentHashMap<String, Double>();
    private final Map<String, String> komendaCheck = new ConcurrentHashMap<String, String>();
    private final Map<String, String> wiadomoscCheck = new ConcurrentHashMap<String, String>();
    private final Map<String, String> nazwyFallback = new ConcurrentHashMap<String, String>();
    private final Map<String, TreeMap<Integer, String>> punishmenty = new ConcurrentHashMap<String, TreeMap<Integer, String>>();

    public KonfigAC(File dataFolder, Logger log) {
        this.plik = new File(dataFolder, "anticheat.yml");
        this.plikMozg = new File(dataFolder, "mozg.yml");
        this.folderWykryw = new File(dataFolder, "wykrywanie");
        this.plikChecki = new File(this.folderWykryw, "checki.yml");
        this.plikNauka = new File(dataFolder, "nauka.yml");
        this.folderKopie = new File(dataFolder, "kopie");
        this.plikOstatnie = new File(this.folderKopie, "ostatnie-ustawienia.yml");
        this.log = log;
        this.domyslne();
    }

    // ===================== ODCZYT USTAWIEN CHECKA =====================

    /** Czy banowac za dany check (domyslnie tak). */
    public boolean banujeFor(CheckType t) { return this.banCheck.getOrDefault(t.key(), Boolean.TRUE); }
    /** Po ilu wykryciach tego checka ban. */
    public int progFor(CheckType t) { return Math.max(1, this.progCheck.getOrDefault(t.key(), this.progBan)); }
    /** Wygasanie naruszen tego checka w ms. */
    public long wygasMsFor(CheckType t) { return (long) Math.max(1000.0, this.wygasCheck.getOrDefault(t.key(), this.wygasanieSek) * 1000.0); }
    /** Dni bana za dany check (0 = na zawsze). */
    public int dniFor(CheckType t) { return Math.max(0, this.dniCheck.getOrDefault(t.key(), this.dniBana)); }
    /** Komenda bana za dany check. */
    public String komendaFor(CheckType t) { return this.komendaCheck.getOrDefault(t.key(), this.banKomenda); }
    /** Wlasna wiadomosc alertu dla checka; null = domyslny format. */
    public String wiadomoscFor(CheckType t) { return this.wiadomoscCheck.get(t.key()); }
    /** Komenda do wykonania przy DOKLADNIE tym poziomie naruszen, lub null. */
    public String punishmentFor(CheckType t, int vl) {
        TreeMap<Integer, String> m = t == null ? null : this.punishmenty.get(t.key());
        return m == null ? null : m.get(vl);
    }
    /** Nazwa checka, ktora NIGDY nie jest pusta: mozg.yml (nazwy:) -> nazwaAlert() -> klucz. */
    public String nazwaBezpieczna(CheckType t) {
        if (t == null) return "Cheat";
        String m = this.nazwyFallback.get(t.key());
        if (m != null) return m;
        String n = t.nazwaAlert();
        return n != null && !n.trim().isEmpty() ? n : t.key();
    }
    public long wygasanieMs() { return (long) Math.max(1000.0, this.wygasanieSek * 1000.0); }
    public long flyCzasMs() { return (long) Math.max(500.0, this.flyCzasSek * 1000.0); }

    // ===================== WCZYTYWANIE =====================

    /** Przed kazdym wczytaniem wracamy do wartosci domyslnych, zeby usuniecie linii z pliku naprawde ja wylaczalo. */
    private void domyslne() {
        this.progBan = 5;
        this.wygasanieSek = 45.0;
        this.dniBana = 7;
        this.banKomenda = "tempban {gracz} {dni}d Cheaty - Vexorac";
        this.unbanKomenda = "pardon {gracz}";
        this.alertKazdaBlokada = true;
        this.blokadaThrottleMs = 0L;
        this.nazwaAC = "Vexorac";
        this.zamrozenieWlaczone = true;
        this.zamrozenieMs = 2000L;
        this.zamrozenieOdVl = 2;
        this.webhookUrl = "";
        this.webhookWejscia = this.webhookWykrycia = this.webhookBany = true;
        this.webhookOdVl = 1;
        this.hitboxTolGracz = 0.04;
        this.hitboxTolOgolna = 0.2;
        this.lagLagodniej = true;
        this.lagPing = 250;
        this.lagMs = 400L;
        this.lagCoKtore = 3;
        this.naukaWlaczona = true;
        this.naukaMargines = 1.12;
        this.naukaMinProbek = 3000;
        for (Prog p : PROGI) p.ustaw.accept(this, p.domyslna);
        this.wlaczone.clear();
        this.banCheck.clear(); this.progCheck.clear(); this.dniCheck.clear(); this.wygasCheck.clear();
        this.komendaCheck.clear(); this.wiadomoscCheck.clear(); this.nazwyFallback.clear(); this.punishmenty.clear();
    }

    static YamlConfiguration zTekstu(String tekst) {
        YamlConfiguration c = new YamlConfiguration();
        try { c.loadFromString(tekst); }
        catch (InvalidConfigurationException e) { throw new IllegalStateException(e); }
        return c;
    }

    /** Czyta plik. Gdy ma literowke, zwraca null: zostaja poprzednie ustawienia, a pliku nie nadpisujemy. */
    private YamlConfiguration czytaj(File f) {
        YamlConfiguration c = new YamlConfiguration();
        try {
            c.load(f);
            return c;
        } catch (IOException | InvalidConfigurationException e) {
            this.log.severe("Jest błąd w pliku " + f.getName() + ", więc zostają poprzednie ustawienia. Popraw go i wpisz /ac reload. "
                    + String.valueOf(e.getMessage()).lines().limit(4L).reduce("", (a, b) -> a + "\n  " + b));
            return null;
        }
    }

    private void zapisz(YamlConfiguration c, File f) {
        try {
            Pliki.zapisz(f.toPath(), c.saveToString());
        } catch (IOException e) {
            this.log.warning("Nie mogę zapisać " + f.getName() + ": " + e.getMessage());
        }
    }

    private void utworz(File f, String tresc) throws IOException {
        Pliki.zapisz(f.toPath(), tresc);
    }

    private void kopia(File f) {
        try {
            this.folderKopie.mkdirs();
            String kiedy = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
            Files.copy(f.toPath(), new File(this.folderKopie, kiedy + "_" + f.getName()).toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            this.log.warning("Nie mogę zrobić kopii " + f.getName() + ": " + e.getMessage());
        }
    }

    /** Wczytaj wszystkie pliki. Zwraca nazwy plikow z bledem (pusta lista = wszystko dobrze). */
    public synchronized List<String> wczytaj() {
        List<String> bledy = new ArrayList<String>();
        try {
            boolean noweChecki = !this.plikChecki.exists();
            if (!this.plik.exists()) this.utworz(this.plik, Szablony.ANTICHEAT);
            boolean nowyMozg = !this.plikMozg.exists();
            if (nowyMozg) this.utworz(this.plikMozg, Szablony.MOZG);
            if (noweChecki) {
                this.utworz(this.plikChecki, Szablony.CHECKI);
                for (String k : zTekstu(Szablony.CHECKI).getConfigurationSection("checki").getKeys(false)) {
                    if (NOWE_4.contains(k)) continue;
                    (NOWE_W_PANELU.contains(k) ? this.zeStarych : this.zPanelu).add(k);
                }
            }
            YamlConfiguration g = this.czytaj(this.plik), m = this.czytaj(this.plikMozg), c = this.czytaj(this.plikChecki);
            if (g == null) bledy.add("anticheat.yml");
            if (m == null) bledy.add("mozg.yml");
            if (c == null) bledy.add("wykrywanie/checki.yml");
            if (!bledy.isEmpty()) return bledy;

            boolean zmG = false, zmM = false, zmC = false;
            if (noweChecki && this.przeniesDawnePliki(c)) zmC = true;
            boolean staryMozg = m.getInt("wersja-configu", 1) < Szablony.WERSJA;
            boolean stareChecki = c.getInt("wersja-configu", 1) < Szablony.WERSJA;
            if (staryMozg || stareChecki) {
                YamlConfiguration[] nowe = this.nowyUklad(m, c, staryMozg, stareChecki);
                m = nowe[0];
                c = nowe[1];
                zmM = zmC = true;
            }
            if (staryMozg) {
                // nowe ustawienia globalne (np. sekcja discord) maja sie pojawic takze w anticheat.yml
                // i z nowymi opisami; wartosci wpisane przez admina zostaja
                YamlConfiguration fab = zTekstu(Szablony.MOZG), ng = zTekstu(Szablony.ANTICHEAT);
                this.kopia(this.plik);
                this.przepisz(g, ng);
                for (String kl : GLOBALNE) {
                    if (!g.isSet(kl) && fab.isSet(kl)) ng.set(kl, m.isSet(kl) ? m.get(kl) : fab.get(kl));
                }
                g = ng;
                zmG = true;
            }
            YamlConfiguration ost = this.plikOstatnie.exists() ? this.czytaj(this.plikOstatnie) : null;
            if (ost == null) ost = new YamlConfiguration();
            boolean[] zm = this.wyrownaj(g, m, c, ost);
            zmG |= zm[0]; zmM |= zm[1]; zmC |= zm[2];

            this.domyslne();
            this.czytajGlobalne(g);
            this.czytajGlobalne(m);
            this.czytajChecki(c);
            this.czytajChecki(m);
            this.wczytajNauke();
            if (this.poprawNazwe()) {
                m.set("nazwa", this.nazwaAC);
                m.set("ban.komenda", this.banKomenda);
                if (g.isSet("nazwa")) g.set("nazwa", this.nazwaAC);
                if (g.isSet("ban.komenda")) g.set("ban.komenda", this.banKomenda);
                zmG = zmM = true;
            }

            if (zmG) this.zapisz(g, this.plik);
            if (zmM) this.zapisz(m, this.plikMozg);
            if (zmC) this.zapisz(c, this.plikChecki);
            this.zapamietaj(m, c, ost);
            this.widok = liscie(c, g, m);
        } catch (Exception e) {
            this.log.warning("Nie mogę wczytać ustawień: " + e);
            bledy.add(String.valueOf(e.getMessage()));
        }
        return bledy;
    }

    private void czytajGlobalne(YamlConfiguration c) {
        this.nazwaAC = c.getString("nazwa", this.nazwaAC);
        this.progBan = Math.max(1, c.getInt("ban.po-ilu-wykryciach", c.getInt("ban.prog-naruszen", this.progBan)));
        this.wygasanieSek = c.getDouble("ban.wygasanie-sekund", this.wygasanieSek);
        this.dniBana = c.getInt("ban.dni-bana", this.dniBana);
        String b = c.getString("ban.komenda", ""), u = c.getString("ban.unban-komenda", "");
        if (b != null && !b.isBlank()) this.banKomenda = b.trim();
        if (u != null && !u.isBlank()) this.unbanKomenda = u.trim();
        this.alertKazdaBlokada = c.getBoolean("alerty.kazda-blokada", this.alertKazdaBlokada);
        this.blokadaThrottleMs = c.getLong("alerty.throttle-blokady-ms", this.blokadaThrottleMs);
        this.zamrozenieWlaczone = c.getBoolean("kara.zamrozenie", this.zamrozenieWlaczone);
        this.zamrozenieMs = c.getLong("kara.zamrozenie-ms", this.zamrozenieMs);
        this.zamrozenieOdVl = c.getInt("kara.zamrozenie-od-vl", this.zamrozenieOdVl);
        String wh = c.getString("discord.webhook-url", "");
        if (wh != null && !wh.isBlank()) this.webhookUrl = wh.trim();
        this.webhookWejscia = c.getBoolean("discord.wejscia", this.webhookWejscia);
        this.webhookWykrycia = c.getBoolean("discord.wykrycia", this.webhookWykrycia);
        this.webhookBany = c.getBoolean("discord.bany", this.webhookBany);
        this.webhookOdVl = Math.max(1, c.getInt("discord.od-ilu-naruszen", this.webhookOdVl));
        this.hitboxTolGracz = c.getDouble("hitbox.tolerancja-gracz", this.hitboxTolGracz);
        this.hitboxTolOgolna = c.getDouble("hitbox.tolerancja-ogolna", this.hitboxTolOgolna);
        this.lagLagodniej = c.getBoolean("lag.lagodniej", this.lagLagodniej);
        this.lagPing = Math.max(80, c.getInt("lag.od-pingu", this.lagPing));
        this.lagMs = Math.max(200L, c.getLong("lag.od-zaciecia-ms", this.lagMs));
        this.lagCoKtore = Math.max(0, c.getInt("lag.co-ktore-liczyc", this.lagCoKtore));
        this.naukaWlaczona = c.getBoolean("nauka.wlaczona", this.naukaWlaczona);
        this.naukaMargines = Math.max(1.02, c.getDouble("nauka.margines", this.naukaMargines));
        this.naukaMinProbek = Math.max(200, c.getInt("nauka.min-probek", this.naukaMinProbek));
        ConfigurationSection ns = c.getConfigurationSection("nazwy");
        if (ns != null) {
            for (String k : ns.getKeys(false)) {
                String v = ns.getString(k, "");
                if (v != null && !v.isBlank()) this.nazwyFallback.put(k.trim().toLowerCase(Locale.ROOT), v.trim());
            }
        }
    }

    private void czytajChecki(YamlConfiguration c) {
        for (Prog p : PROGI) {
            if (!c.isSet(p.sciezka)) continue;
            Object o = c.get(p.sciezka);
            double v = o instanceof Number n ? n.doubleValue() : Double.NaN;
            if (Double.isNaN(v)) {
                this.log.warning(p.sciezka + ": \"" + o + "\" to nie jest liczba, używam " + p.domyslna);
                v = p.domyslna;
            } else if (v < p.min || v > p.max) {
                double ok = Math.max(p.min, Math.min(p.max, v));
                this.log.warning(p.sciezka + ": " + v + " jest poza zakresem " + p.min + " - " + p.max + ", używam " + ok);
                v = ok;
            }
            p.ustaw.accept(this, v);
        }
        ConfigurationSection root = c.getConfigurationSection("checki");
        if (root == null) return;
        for (String nazwa : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(nazwa);
            if (s == null) continue;
            String k = nazwa.trim().toLowerCase(Locale.ROOT);
            if (s.isSet("wlaczony")) this.wlaczone.put(k, s.getBoolean("wlaczony", true));
            String w = s.getString("wiadomosc-alertu", "");
            if (w != null && !w.isBlank()) this.wiadomoscCheck.put(k, w);
            ConfigurationSection b = s.getConfigurationSection("ban");
            if (b != null) {
                if (b.isSet("banowac")) this.banCheck.put(k, b.getBoolean("banowac", true));
                if (b.isSet("prog-naruszen")) this.progCheck.put(k, b.getInt("prog-naruszen", this.progBan));
                if (b.isSet("po-ilu-wykryciach")) this.progCheck.put(k, b.getInt("po-ilu-wykryciach", this.progBan));
                if (b.isSet("dni-bana")) this.dniCheck.put(k, b.getInt("dni-bana", this.dniBana));
                if (b.isSet("wygasanie-sekund")) this.wygasCheck.put(k, b.getDouble("wygasanie-sekund", this.wygasanieSek));
                String km = b.getString("komenda", "");
                if (km != null && !km.isBlank()) this.komendaCheck.put(k, km.trim());
            }
            ConfigurationSection p = s.getConfigurationSection("punishments");
            if (p != null) {
                TreeMap<Integer, String> mapa = new TreeMap<Integer, String>();
                for (String vl : p.getKeys(false)) {
                    try {
                        String kom = p.getString(vl, "");
                        if (kom != null && !kom.isBlank()) mapa.put(Integer.parseInt(vl.trim()), kom.trim());
                    } catch (NumberFormatException e) {
                        this.log.warning("checki." + k + ".punishments: \"" + vl + "\" to nie jest poziom naruszeń (liczba)");
                    }
                }
                if (!mapa.isEmpty()) this.punishmenty.put(k, mapa);
            }
        }
    }

    /** Stara nazwa "BellHubAC" z dawnych configow nie ma sie juz nigdzie pokazywac. */
    private boolean poprawNazwe() {
        boolean zmiana = false;
        if (this.nazwaAC == null || this.nazwaAC.isBlank() || this.nazwaAC.trim().equalsIgnoreCase("BellHubAC")) {
            this.nazwaAC = "Vexorac";
            zmiana = true;
        }
        if (this.banKomenda.contains("BellHubAC")) {
            this.banKomenda = this.banKomenda.replace("BellHubAC", "Vexorac");
            zmiana = true;
        }
        return zmiana;
    }

    // ===================== PRZENOSZENIE STARYCH PLIKOW =====================

    /** Dawny uklad: osobny plik na kazdy check. Wartosci ida do checki.yml, a pliki do folderu kopie/. */
    private boolean przeniesDawnePliki(YamlConfiguration cc) {
        boolean cokolwiek = false;
        for (String klucz : DAWNE_PLIKI) {
            File stary = new File(this.folderWykryw, klucz + ".yml");
            if (!stary.exists()) continue;
            YamlConfiguration os = this.czytaj(stary);
            if (os == null) continue;
            for (String k : os.getKeys(true)) {
                String cel = "checki." + klucz + "." + k;
                if (os.isConfigurationSection(k) || this.zbedna(cel, os.get(k))) continue;
                cc.set(cel, os.get(k));
            }
            this.zPanelu.remove(klucz);     // plik niesie wybor admina, wiec wygrywa z panelem
            this.kopia(stary);
            if (!stary.delete()) this.log.warning("Nie mogę usunąć " + stary.getName());
            cokolwiek = true;
        }
        if (cokolwiek) this.log.info("Scalono stare pliki wykrywanie/*.yml w jeden checki.yml (kopie w folderze kopie/).");
        return cokolwiek;
    }

    /** Czy wartosc ze starego pliku pominac: pole juz nic nie robi albo to stara wartosc domyslna, a nie wybor admina. */
    private boolean zbedna(String sciezka, Object v) {
        if (WYCOFANE.contains(sciezka)) return true;
        if (sciezka.startsWith("checki.") && sciezka.contains(".ban.")) {
            String pole = sciezka.substring(sciezka.lastIndexOf('.') + 1);
            return switch (pole) {
                case "po-ilu-wykryciach" -> Objects.equals(v, 5);
                case "dni-bana" -> Objects.equals(v, 7);
                case "wygasanie-sekund" -> v instanceof Number n && n.doubleValue() == 45.0;
                case "komenda" -> v == null || v.toString().isBlank();
                default -> false;
            };
        }
        for (Prog p : PROGI) {
            if (!p.sciezka.equals(sciezka) || !(v instanceof Number n)) continue;
            for (double s : p.stare) if (Math.abs(n.doubleValue() - s) < 1.0E-9) return true;
        }
        return false;
    }

    /** Przepisuje mozg.yml i checki.yml do obecnego ukladu: nowy opis i progi, a ustawienia admina zostaja. */
    private YamlConfiguration[] nowyUklad(YamlConfiguration m, YamlConfiguration c, boolean staryMozg, boolean stareChecki) {
        // dawniej mozg.yml wygrywal zawsze, wiec o tym, co NAPRAWDE dzialalo, decydowal on
        Map<String, Object> progi = new LinkedHashMap<String, Object>();
        for (Prog p : PROGI) {
            Object v = m.isSet(p.sciezka) ? m.get(p.sciezka) : c.get(p.sciezka);
            if (p.sciezka.equals("checki.reach.max-bloki") && !m.isSet(p.sciezka) && m.isSet("reach.max-bloki")) v = m.get("reach.max-bloki");
            if (v != null && !this.zbedna(p.sciezka, v)) progi.put(p.sciezka, v);
        }
        YamlConfiguration nm = m, nc = c;
        if (staryMozg) {
            this.kopia(this.plikMozg);
            nm = zTekstu(Szablony.MOZG);
            this.przepisz(m, nm);
            nm.set("reach", null);          // zasieg jest teraz w jednym miejscu: checki.reach.max-bloki
        }
        if (stareChecki) {
            this.kopia(this.plikChecki);
            nc = zTekstu(Szablony.CHECKI);
            ConfigurationSection stare = c.getConfigurationSection("checki");
            for (String k : nc.getConfigurationSection("checki").getKeys(false)) {
                if (NOWE_4.contains(k) || stare != null && stare.isSet(k + ".wlaczony")) continue;
                (NOWE_W_PANELU.contains(k) ? this.zeStarych : this.zPanelu).add(k);
            }
            this.przepisz(c, nc);
            if (c.getInt("wersja-configu", 1) < 4) {
                List<String> wl = new ArrayList<String>();
                for (String k : WLACZ_4) {
                    String kl = "checki." + k + ".wlaczony";
                    if (nm.isSet(kl) && !nm.getBoolean(kl)) nm.set(kl, true);
                    this.zPanelu.remove(k);
                    if (nc.getBoolean(kl, true)) continue;
                    nc.set(kl, true);
                    wl.add(k);
                }
                for (String k : BAN_4) nc.set("checki." + k + ".ban.banowac", true);
                if (!wl.isEmpty()) this.log.info("Vexorac 1.7.108: włączone wykrywanie " + String.join(", ", wl) + " (wyłączysz je w /ac gui).");
            }
        }
        for (Map.Entry<String, Object> e : progi.entrySet()) {
            nm.set(e.getKey(), e.getValue());
            nc.set(e.getKey(), e.getValue());
        }
        for (Prog p : PROGI) {
            if (progi.containsKey(p.sciezka)) continue;
            Object d = zTekstu(Szablony.MOZG).get(p.sciezka);
            nm.set(p.sciezka, d);
            nc.set(p.sciezka, d);
        }
        this.log.info("mozg.yml i wykrywanie/checki.yml przeniesione do nowego układu. Stare wersje są w folderze kopie/.");
        return new YamlConfiguration[]{nm, nc};
    }

    private void przepisz(YamlConfiguration z, YamlConfiguration doc) {
        for (String k : z.getKeys(true)) {
            if (z.isConfigurationSection(k) || k.equals("wersja-configu") || this.zbedna(k, z.get(k))) continue;
            doc.set(k, z.get(k));
        }
    }

    // ===================== TO SAMO USTAWIENIE W DWOCH PLIKACH =====================

    /** Pola, ktore moga byc w obu plikach naraz. */
    private static Set<String> wspolneChecki(YamlConfiguration m, YamlConfiguration c) {
        Set<String> w = new LinkedHashSet<String>();
        for (Prog p : PROGI) w.add(p.sciezka);
        ConfigurationSection s = m.getConfigurationSection("checki");
        if (s != null) for (String k : s.getKeys(false)) w.add("checki." + k + ".wlaczony");
        w.removeIf(k -> !m.isSet(k) || !c.isSet(k));
        return w;
    }

    private static boolean rowne(Object a, Object b) {
        if (a instanceof Number x && b instanceof Number y) return Math.abs(x.doubleValue() - y.doubleValue()) < 1.0E-9;
        return Objects.equals(a, b);
    }

    /** Wyrownuje pliki: wygrywa ten, w ktorym cos zmieniono od ostatniego wczytania. Zwraca {anticheat, mozg, checki} zmienione. */
    private boolean[] wyrownaj(YamlConfiguration g, YamlConfiguration m, YamlConfiguration c, YamlConfiguration ost) {
        boolean[] zm = new boolean[3];
        YamlConfiguration fabryka = zTekstu(Szablony.MOZG);
        for (String k : GLOBALNE) this.para(k, m, g, ost, fabryka, zm, 0);
        for (String k : wspolneChecki(m, c)) this.para(k, m, c, ost, fabryka, zm, 2);
        return zm;
    }

    private void para(String k, YamlConfiguration m, YamlConfiguration inny, YamlConfiguration ost, YamlConfiguration fabryka, boolean[] zm, int ktory) {
        if (!m.isSet(k) || !inny.isSet(k)) return;
        Object vm = m.get(k), vi = inny.get(k);
        if (rowne(vm, vi)) return;
        boolean wygrywaInny;
        if (ost.isSet(k)) wygrywaInny = rowne(vm, ost.get(k)) && !rowne(vi, ost.get(k));
        else wygrywaInny = rowne(vm, fabryka.get(k));     // pierwszy raz: wartosc wpisana przez admina wygrywa z domyslna
        if (wygrywaInny) { m.set(k, vi); zm[1] = true; }
        else { inny.set(k, vm); zm[ktory] = true; }
        String nazwa = ktory == 0 ? "anticheat.yml" : "checki.yml";
        if (k.endsWith("webhook-url")) {        // kto ma ten link, moze pisac na Discordzie, a konsole ludzie wklejaja na forum
            this.log.info("Link do Discorda w mozg.yml był inny niż w " + nazwa + ". Używam tego z " + (wygrywaInny ? nazwa : "mozg.yml") + ".");
            return;
        }
        this.log.info("Ustawienie " + k + ": w mozg.yml było " + vm + ", w " + nazwa + " " + vi + ". Używam " + (wygrywaInny ? vi : vm) + ".");
    }

    private void zapamietaj(YamlConfiguration m, YamlConfiguration c, YamlConfiguration ost) {
        YamlConfiguration n = new YamlConfiguration();
        n.options().setHeader(List.of("Plik pomocniczy - nie edytuj. Dzięki niemu antycheat wie, w którym pliku ostatnio coś zmieniono."));
        for (String k : GLOBALNE) if (m.isSet(k)) n.set(k, m.get(k));
        for (String k : wspolneChecki(m, c)) n.set(k, m.get(k));
        if (!n.saveToString().equals(ost.saveToString())) this.zapisz(n, this.plikOstatnie);
    }

    /** Zapis z gry (GUI, /ac nazwa, kalibracja): do kazdego pliku, w ktorym to ustawienie jest. */
    private synchronized void zapiszUstawienia(Map<String, Object> zmiany, boolean globalne) {
        YamlConfiguration m = this.czytaj(this.plikMozg);
        File drugi = globalne ? this.plik : this.plikChecki;
        YamlConfiguration d = this.czytaj(drugi);
        YamlConfiguration ost = this.plikOstatnie.exists() ? this.czytaj(this.plikOstatnie) : new YamlConfiguration();
        boolean zmM = false;
        for (Map.Entry<String, Object> e : zmiany.entrySet()) {
            boolean stan = e.getKey().endsWith(".wlaczony") || e.getKey().endsWith(".banowac");
            if (m != null && (!stan || m.isSet(e.getKey()))) { m.set(e.getKey(), e.getValue()); zmM = true; }
            if (d != null) d.set(e.getKey(), e.getValue());
            if (ost != null) ost.set(e.getKey(), e.getValue());
        }
        if (zmM) this.zapisz(m, this.plikMozg);
        if (d != null) this.zapisz(d, drugi);
        if (ost != null) this.zapisz(ost, this.plikOstatnie);
        this.doWidoku(zmiany);
    }

    // ===================== ZMIANY Z GRY (/ac gui, /ac ustaw) =====================

    /** Co jest teraz w plikach (sciezka -> wartosc), zeby panel nie czytal ich przy kazdym kliknieciu. */
    private volatile Map<String, Object> widok = Map.of();
    public Map<String, Object> widok() { return this.widok; }

    private static Map<String, Object> liscie(YamlConfiguration... pliki) {
        Map<String, Object> w = new ConcurrentHashMap<String, Object>();
        for (YamlConfiguration y : pliki) for (String k : y.getKeys(true)) if (!y.isConfigurationSection(k) && y.get(k) != null) w.put(k, y.get(k));
        return w;
    }

    private void doWidoku(Map<String, Object> zmiany) {
        Map<String, Object> w = new ConcurrentHashMap<String, Object>(this.widok);
        for (Map.Entry<String, Object> e : zmiany.entrySet()) if (e.getValue() == null) w.remove(e.getKey()); else w.put(e.getKey(), e.getValue());
        this.widok = w;
    }

    /** Dozwolone zakresy wszystkich progow. */
    static Map<String, double[]> zakresy() {
        Map<String, double[]> z = new LinkedHashMap<String, double[]>();
        for (Prog p : PROGI) z.put(p.sciezka, new double[]{p.min, p.max});
        return z;
    }

    synchronized void kopie() { for (File f : new File[]{this.plik, this.plikMozg, this.plikChecki}) if (f.exists()) this.kopia(f); }

    /** Ta sama rzecz pod dawna nazwa: gdyby zostala w pliku, wygralaby z nowa wartoscia. */
    private static String dawna(String k) {
        return k.equals("ban.prog-naruszen") ? "ban.po-ilu-wykryciach"
                : k.startsWith("checki.") && k.endsWith(".ban.po-ilu-wykryciach") ? k.replace("po-ilu-wykryciach", "prog-naruszen") : null;
    }

    /** Zapisuje ustawienia tam, gdzie ich miejsce, i od razu je wlacza. Wartosc null usuwa linie z pliku. @return null albo blad */
    synchronized String zapiszPola(Map<String, Object> zmiany) {
        YamlConfiguration m = this.czytaj(this.plikMozg), g = this.czytaj(this.plik), c = this.czytaj(this.plikChecki);
        if (m == null || g == null || c == null) return "jest błąd w pliku " + (m == null ? "mozg.yml" : g == null ? "anticheat.yml" : "wykrywanie/checki.yml") + ", najpierw go popraw";
        YamlConfiguration ost = this.plikOstatnie.exists() ? this.czytaj(this.plikOstatnie) : null;
        if (ost == null) ost = new YamlConfiguration();
        YamlConfiguration fm = zTekstu(Szablony.MOZG), fc = zTekstu(Szablony.CHECKI), teraz = new YamlConfiguration();
        Set<String> globalne = Set.of(GLOBALNE);
        boolean zmM = false, zmG = false, zmC = false, proste = true;
        for (Map.Entry<String, Object> e : zmiany.entrySet()) {
            String k = e.getKey(), d = dawna(k);
            Object v = e.getValue();
            if (d != null) {
                if (m.isSet(d)) { m.set(d, null); zmM = true; }
                if (g.isSet(d)) { g.set(d, null); zmG = true; }
                if (c.isSet(d)) { c.set(d, null); zmC = true; }
            }
            boolean wM = m.isSet(k) || v != null && fm.isSet(k), wG = g.isSet(k) || v != null && globalne.contains(k);
            boolean wC = c.isSet(k) || v != null && k.startsWith("checki.") && (fc.isSet(k) || !wM);
            if (wM) { m.set(k, v); zmM = true; }
            if (wG) { g.set(k, v); zmG = true; }
            if (wC) { c.set(k, v); zmC = true; }
            if (ost.isSet(k)) ost.set(k, v);
            proste &= v instanceof Number || v instanceof Boolean;
            teraz.set(k, v);
        }
        if (zmM) this.zapisz(m, this.plikMozg);
        if (zmG) this.zapisz(g, this.plik);
        if (zmC) this.zapisz(c, this.plikChecki);
        this.zapisz(ost, this.plikOstatnie);
        if (!proste) {
            this.wczytaj();
            return null;
        }
        this.czytajGlobalne(teraz);
        this.czytajChecki(teraz);
        this.doWidoku(zmiany);
        return null;
    }

    /** Zmiana nazwy antycheata w locie (/ac nazwa). */
    public void ustawNazwa(String nowa) {
        if (nowa == null || nowa.isBlank()) return;
        this.nazwaAC = nowa.trim();
        this.zapiszUstawienia(Map.of("nazwa", this.nazwaAC), true);
    }

    /** Zapis przelacznikow z /ac gui - przezywaja restart i /ac reload. */
    public void ustawWlaczone(Map<CheckType, Boolean> stany) {
        Map<String, Object> zmiany = new LinkedHashMap<String, Object>();
        for (Map.Entry<CheckType, Boolean> e : stany.entrySet()) {
            this.wlaczone.put(e.getKey().key(), e.getValue());
            zmiany.put("checki." + e.getKey().key() + ".wlaczony", e.getValue());
        }
        if (!zmiany.isEmpty()) this.zapiszUstawienia(zmiany, false);
    }

    /** Czy ma banowac za ten check (prawy klik w /ac gui). */
    public void ustawBanowanie(CheckType t, boolean ban) {
        this.banCheck.put(t.key(), ban);
        this.zapiszUstawienia(Map.of("checki." + t.key() + ".ban.banowac", ban), false);
    }

    /** Naloz "wlaczony" z plikow na panel. Sekcje, ktorych w pliku nie bylo, przejmuja dotychczasowy stan panelu. */
    public void zastosujPanel(Vexorac plugin) {
        Map<CheckType, Boolean> stany = new EnumMap<CheckType, Boolean>(CheckType.class);
        Map<CheckType, Boolean> doPliku = new EnumMap<CheckType, Boolean>(CheckType.class);
        for (Map.Entry<String, Boolean> e : this.wlaczone.entrySet()) {
            CheckType t = CheckType.odKlucza(e.getKey());
            if (t == null) continue;
            boolean stan = e.getValue();
            boolean ma = stan;
            if (this.zPanelu.contains(e.getKey())) ma = plugin.panelAktywny(t);
            else if (this.zeStarych.contains(e.getKey())) ma = stan && plugin.settings().check(t).b("enabled", true);
            if (ma != stan) doPliku.put(t, ma);
            stany.put(t, ma);
        }
        this.zPanelu.clear();
        this.zeStarych.clear();
        plugin.ustawPanel(stany);
        this.ustawWlaczone(doPliku);
    }

    // ===================== KALIBRACJA =====================

    /** Ustaw progi z testu czysty/cheat. Zwraca czytelny raport (co ustawiono i czego nie da sie rozroznic). */
    public List<String> zastosujKalibracje(Kalibracja kal) {
        List<String> raport = new ArrayList<String>();
        Map<String, Object> zmiany = new LinkedHashMap<String, Object>();
        this.zTestu(kal, raport, zmiany, "speed-ziemia", "checki.speed.ziemia", "Speed (ziemia)", "kr/tick");
        this.zTestu(kal, raport, zmiany, "speed-powietrze", "checki.speed.powietrze", "Speed (powietrze)", "kr/tick");
        this.zTestu(kal, raport, zmiany, "speed-nadmiar", "checki.speed.nadmiar", "Speed (nadmiar)", "kratki");
        this.zTestu(kal, raport, zmiany, "skok-wysokosc", "checki.fly.max-wzniesienie-krat", "Fly (wysokość)", "kratki");
        this.zTestu(kal, raport, zmiany, "timer-ratio", "checki.timer.ban-ratio", "Timer", "x");
        Object ban = zmiany.get("checki.timer.ban-ratio");
        if (ban != null) zmiany.put("checki.timer.deny-ratio", zaokr(Math.max(1.03, 1.0 + (((Double) ban) - 1.0) * 0.5)));
        if (!zmiany.isEmpty()) {
            this.zapiszUstawienia(zmiany, false);
            this.wczytaj();
        }
        if (raport.isEmpty()) raport.add("Nie ma danych. Najpierw zrób test czysty i test cheat.");
        return raport;
    }

    private void zTestu(Kalibracja kal, List<String> raport, Map<String, Object> zmiany, String metryka, String sciezka, String nazwa, String jedn) {
        if (kal.czysteProbki(metryka) <= 0L) return;
        double cz = kal.czystyMax(metryka), ch = kal.cheatMax(metryka);
        if (!kal.rozroznialna(metryka)) {
            raport.add(nazwa + ": bez zmian, bo nie widać różnicy (czysty " + zaokr(cz) + ", cheat " + zaokr(ch) + ")");
            return;
        }
        double prog = kal.proponowanyProg(metryka);
        for (Prog p : PROGI) if (p.sciezka.equals(sciezka)) prog = Math.max(p.min, Math.min(p.max, prog));
        zmiany.put(sciezka, zaokr(prog));
        raport.add(nazwa + ": " + zaokr(prog) + " " + jedn + " (czysty " + zaokr(cz) + ", cheat " + zaokr(ch) + ")");
    }

    private static double zaokr(double v) { return Math.round(v * 1000.0) / 1000.0; }

    // ===================== SAMOUCZENIE =====================
    // Uczymy sie, jak szybko biegaja CZYSCI gracze na tym serwerze (tylko z ruchu zgodnego z fizyka gry).
    // Wynik jest zacisniety do [podloga, prog z configu], wiec nauka moze najwyzej ZAOSTRZYC wykrywanie.
    // Cheater nie nauczy antycheata, ze jego cheat jest normalny.
    public volatile boolean naukaWlaczona;
    public volatile double naukaMargines;
    public volatile int naukaMinProbek;
    private static final double NAUKA_ZANIK = 0.9999925;
    private static final int NAUKA_WERSJA = 2;
    private final Map<String, double[]> nauka = new ConcurrentHashMap<String, double[]>();     // metryka -> {szczyt, probki}
    private volatile boolean naukaDirty;

    /** Zapamietaj CZYSTA probke ruchu. */
    public void ucz(String metryka, double wartosc) {
        if (!this.naukaWlaczona || Double.isNaN(wartosc) || Double.isInfinite(wartosc) || wartosc <= 0.0) return;
        double[] d = this.nauka.computeIfAbsent(metryka, k -> new double[2]);
        d[0] = Math.max(wartosc, d[0] * NAUKA_ZANIK);
        d[1] += 1.0;
        this.naukaDirty = true;
    }

    /** Prog po nauce: czysty szczyt * margines, zawsze w [podloga, sufit z configu]. Za malo danych = sufit. */
    public double limitNauka(String metryka, double sufit, double podloga) {
        if (!this.naukaWlaczona) return sufit;
        double[] d = this.nauka.get(metryka);
        if (d == null || d[1] < this.naukaMinProbek) return sufit;
        return Math.min(sufit, Math.max(podloga, d[0] * this.naukaMargines));
    }

    private void wczytajNauke() {
        if (!this.nauka.isEmpty() || !this.plikNauka.exists()) return;     // przy /ac reload zostaje to, co juz w pamieci
        YamlConfiguration c = this.czytaj(this.plikNauka);
        // dawny pomiar byl skazony odrzutami i efektami, wiec uczymy sie od nowa
        if (c == null || c.getInt("wersja", 1) < NAUKA_WERSJA) return;
        ConfigurationSection b = c.getConfigurationSection("baza");
        if (b == null) return;
        for (String k : b.getKeys(false)) {
            double szczyt = b.getDouble(k + ".szczyt", 0.0);
            if (szczyt > 0.0) this.nauka.put(k, new double[]{szczyt, b.getDouble(k + ".probki", 0.0)});
        }
    }

    /** Zapis nauczonej bazy (co jakis czas i przy wylaczeniu). */
    public synchronized void zapiszNauke() {
        if (!this.naukaDirty) return;
        this.naukaDirty = false;
        YamlConfiguration c = new YamlConfiguration();
        c.options().setHeader(List.of("Vexorac - czego antycheat nauczył się o zwykłym ruchu na tym serwerze.",
                "Ustawienia nauki są w mozg.yml (sekcja nauka). Usuń ten plik, żeby uczył się od nowa."));
        c.set("wersja", NAUKA_WERSJA);
        for (Map.Entry<String, double[]> e : this.nauka.entrySet()) {
            c.set("baza." + e.getKey() + ".szczyt", e.getValue()[0]);
            c.set("baza." + e.getKey() + ".probki", (long) e.getValue()[1]);
        }
        this.zapisz(c, this.plikNauka);
    }
}
