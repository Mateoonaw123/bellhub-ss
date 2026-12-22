package pl.bellhub.ac.check;

import java.util.WeakHashMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.check.CheckType;

/**
 * Wykrywacz FLY odporny na oszustwa. NIE ufa p.isOnGround() (fly klamie onGround=true).
 * Opiera sie na fizyce i realnym bloku pod nogami. Lapie 3 niemozliwe-w-vanilla wzorce,
 * ignoruje skok, elytre, custom-knock, wode, drabiny, knockback, lag.
 *
 * Sygnaly:
 *  A) WZNOSZENIE: dy > ~0 przez >= PROG_WZNOS ticikow z rzedu. W vanilla skok ma max ~5 ticikow
 *     dodatniego dy; ciagle wznoszenie = tylko fly (creative/motion fly trzyma spacje).
 *  B) HOVER: realnie w powietrzu (luka pod nogami) i |dy| male (nie spada) przez >= PROG_HOVER.
 *  C) BRAK GRAWITACJI: w powietrzu >= PROG_NOGRAV ticikow i ANI RAZU nie spadl mocno
 *     (min dy > -0.3). Prawdziwy spadek szybko osiaga dy << -0.3; fly nigdy.
 *
 * Reakcja: setback - sciaga gracza w dol (nie zezwala na lot) + alert + liczy do bana po 5.
 */
public class FlyMonitor implements Listener {
    private final BellHubAC plugin;

    private static final int PROG_WZNOS = 9;       // ticikow ciaglego wznoszenia = fly (vanilla skok ~5, skok+boost ~7)
    private static final int PROG_HOVER = 24;     // ticikow hoveru w powietrzu = fly
    private static final int PROG_NOGRAV = 30;    // ticikow w powietrzu bez realnego spadku
    private static final int PROG_ANTIGRAV = 7;   // ticikow bez grawitacji (predykcja) = fly - najszybszy sygnal
    private static final int PROG_AIRWALK = 10;   // ticikow ruchu poziomego w powietrzu na stalej wysokosci = airwalk
    private static final double AIRWALK_POZIOM = 0.08;  // min ruch poziomy, by liczyc jako "chodzenie"
    // JUMP HEIGHT: max wysokosc skoku bez efektu = 1.5 bloku (vanilla ~1.25 + zapas). Mierzona
    // OD POZYCJI STARTU skoku (ostatnia ziemia), nie od poziomu swiata. +0.75/poziom Jump Boost.
    private static final double JUMP_LIMIT = 1.5;
    private static final double JUMP_NA_BOOST = 0.75;
    // TWARDA BLOKADA WZNOSZENIA: max wysokosc nad ostatnia ziemia = 2.0 bloku (vanilla skok 1.25 +
    // zapas na nierowny teren / blad referencji ziemi). Glowne lapanie lotu i tak robi impuls-dy
    // (0.54) i anty-grawitacja; nadZiemia to backstop na powolne wznoszenie. Wyzej podniesione, by
    // skok na nierownym terenie przy jedzeniu/ruchu NIE dawal falszywki (Mateusz: FLY przy jedzeniu refa).
    private static final double WZNOS_LIMIT = 2.0;
    // NATYCHMIASTOWE wykrycie lotu po IMPULSIE w gore: vanilla skok startuje z dy ~0.42 kr/tick;
    // nic naturalnego nie daje wiekszego dy w gore (slime/odbicie/knockback/levitation pomijane).
    // Cheat Flight ma dy ~0.78 -> lapany w PIERWSZYM ticku wznoszenia (zero wzniesienia). +0.1/poziom JumpBoost.
    private static final double MAX_SKOK_DV = 0.54;
    private static final double GRAW = 0.08;      // vanilla: przyspieszenie grawitacyjne (kr/tick^2)
    private static final double DRAG = 0.98;      // vanilla: opor pionowy
    private static final double LUKA = 0.30;      // tyle musi byc wolnej przestrzeni pod nogami = "w powietrzu"
    private static final double SKAN_DOL = 4.0;   // jak gleboko szukamy podlogi
    private static final long GRACE_MS = 2500L;

    private final WeakHashMap<Player, Integer> wznos = new WeakHashMap<Player, Integer>();   // ticki wznoszenia
    private final WeakHashMap<Player, Integer> airT = new WeakHashMap<Player, Integer>();     // ticki w powietrzu
    private final WeakHashMap<Player, Integer> hoverT = new WeakHashMap<Player, Integer>();   // ticki hoveru
    private final WeakHashMap<Player, Double> minDy = new WeakHashMap<Player, Double>();       // najnizsze dy w serii lotu
    private final WeakHashMap<Player, Double> lastDy = new WeakHashMap<Player, Double>();      // dy z poprzedniego ticka (predykcja)
    private final WeakHashMap<Player, Integer> antiGrav = new WeakHashMap<Player, Integer>();  // ticki lamania grawitacji
    private final WeakHashMap<Player, Integer> airWalk = new WeakHashMap<Player, Integer>();   // ticki chodzenia w powietrzu (poziomo, stale Y)
    private final WeakHashMap<Player, Long> graceDo = new WeakHashMap<Player, Long>();
    private final WeakHashMap<Player, Location> ostBezpieczna = new WeakHashMap<Player, Location>(); // ostatnia pozycja na ziemi
    private final WeakHashMap<Player, Long> ostCofniecie = new WeakHashMap<Player, Long>();     // antyzapetlenie cofania
    private final WeakHashMap<Player, Double> skokStartY = new WeakHashMap<Player, Double>();   // Y startu skoku (ostatnia ziemia) - baza pomiaru wysokosci
    private final WeakHashMap<Player, Boolean> skokOdbicie = new WeakHashMap<Player, Boolean>(); // start z bloku odbijajacego (slime/bed/honey) - pomin kontrole wysokosci
    private final WeakHashMap<Player, Long> ostGlide = new WeakHashMap<Player, Long>();        // ostatni tick lotu elytra (grace po zdjeciu/zmianie elytry)
    private final WeakHashMap<Player, Long> flyOd = new WeakHashMap<Player, Long>();           // poczatek CIAGLEGO potwierdzonego lotu (Fly Time Detection)
    private final WeakHashMap<Player, java.util.ArrayDeque<String>> histPoz = new WeakHashMap<Player, java.util.ArrayDeque<String>>(); // historia pozycji/fizyki do diagnostyki
    private final WeakHashMap<Player, Long> debugOst = new WeakHashMap<Player, Long>();           // throttle diagnostyki
    private final WeakHashMap<Player, java.io.BufferedWriter> testLog = new WeakHashMap<Player, java.io.BufferedWriter>();  // zapis testu do pliku
    private static final long GLIDE_GRACE_MS = 2000L;   // po zakonczeniu lotu elytra momentum opada ~2s - nie karz
    private static final long COFNIECIE_COOLDOWN_MS = 200L;  // nie teleportuj czesciej (anty-flicker)
    private static final double COFNIECIE_MAX_DYST = 32.0;   // dalej niz tyle - nie teleportuj, tylko przypnij

    public FlyMonitor(BellHubAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        this.graceDo.put(e.getPlayer(), System.currentTimeMillis() + GRACE_MS);
        this.reset(e.getPlayer());
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        this.graceDo.put(e.getPlayer(), System.currentTimeMillis() + GRACE_MS);
        this.reset(e.getPlayer());
    }

    private void reset(Player p) {
        this.wznos.put(p, 0);
        this.airT.put(p, 0);
        this.hoverT.put(p, 0);
        this.minDy.put(p, 0.0);
        this.antiGrav.put(p, 0);
        this.airWalk.put(p, 0);
        this.lastDy.remove(p);
        this.skokStartY.remove(p);
        this.skokOdbicie.remove(p);
        this.flyOd.remove(p);
        this.histPoz.remove(p);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        Player p = e.getPlayer();

        // ===== DIAGNOSTYKA (/ac flydebug): drukuje co 0.5s NIEZALEZNIE od pominiecia, zeby
        // bylo widac DLACZEGO nic nie leci (pomijaj? lag? fly off? luka za mala?). =====
        if (this.plugin.debugging(p)) {
            double lk = this.lukaPodNogami(p.getLocation());
            Location bezpD = this.ostBezpieczna.get(p);
            double dyD = to.getY() - from.getY();
            double dxD = to.getX() - from.getX(), dzD = to.getZ() - from.getZ();
            double pozD = Math.sqrt(dxD * dxD + dzD * dzD);
            double nadZd = bezpD != null ? to.getY() - bezpD.getY() : -999.0;
            double limD = WZNOS_LIMIT + JUMP_NA_BOOST * poziomSkoku(p);
            String powod = this.powodPomin(p);
            // ZAPIS DO PLIKU plugins/BellHubAC/flytest-<nick>.csv - KAZDY tick (do analizy cheatow)
            this.logTest(p, String.format(java.util.Locale.US,
                    "%d;%b;%.2f;%b;%.3f;%.3f;%.2f;%.2f;%b;%s;%.3f",
                    System.currentTimeMillis(), p.isOnGround(), lk, lk > LUKA, dyD, pozD, nadZd, limD,
                    this.pomijaj(p), powod, p.getVelocity().getY()));
            // CZAT - co 0.5s (zeby nie floodowac)
            long nowD = System.currentTimeMillis();
            Long lastD = this.debugOst.get(p);
            if (lastD == null || nowD - lastD > 500) {
                this.debugOst.put(p, nowD);
                String nadZ = bezpD != null ? String.format("%.2f", nadZd) : "brak";
                this.plugin.debug(p, "[fly v1.7.91] pomijaj=" + this.pomijaj(p) + "(" + powod + ") lag=" + this.plugin.lagging()
                        + " gm=" + p.getGameMode() + " flyON=" + this.plugin.panelAktywny(CheckType.FLY)
                        + " onGround=" + p.isOnGround() + " luka=" + String.format("%.2f", lk)
                        + " wPow=" + (lk > LUKA) + " dy=" + String.format("%.3f", dyD)
                        + " nadZiemia=" + nadZ + " limit=" + String.format("%.2f", limD));
            }
        }

        if (this.pomijaj(p)) { this.reset(p); return; }
        Long g = this.graceDo.get(p);
        if (g != null && System.currentTimeMillis() < g) { this.reset(p); return; }

        double dy = to.getY() - from.getY();
        double dxh = to.getX() - from.getX();
        double dzh = to.getZ() - from.getZ();
        double pozioma = Math.sqrt(dxh * dxh + dzh * dzh);   // ruch w osiach X/Z (poziom)
        // ogromny skok pozycji = teleport/korekta/setback, nie lot - zerujemy serie
        if (Math.abs(dy) > 4.0 || from.distanceSquared(to) > 64.0) { this.reset(p); return; }
        // historia pozycji/fizyki (do danych diagnostycznych przy banie Fly) - ostatnie ~20 probek
        java.util.ArrayDeque<String> hp = this.histPoz.get(p);
        if (hp == null) { hp = new java.util.ArrayDeque<String>(); this.histPoz.put(p, hp); }
        hp.addLast(String.format("y=%.2f dy=%.3f poz=%.3f", to.getY(), dy, pozioma));
        while (hp.size() > 20) hp.removeFirst();
        // ===== A) WZNOSZENIE (RDZEN, niezalezne od wykrywania ziemi) =====
        // W vanilla wznoszenie po skoku trwa max ~5-6 ticikow (luk skoku), potem grawitacja
        // ciagnie w dol. CIAGLE wznoszenie dluzej = tylko fly. Liczone z samej pozycji
        // (serwer widzi rosnace Y) -> odporne na cross-version i spoof onGround, dziala
        // identycznie nisko i wysoko. Reset gdy przestaje rosnac (apex/spadek) -> zwykly skok
        // (5 ticikow) ani schody (dy skacze) nie uzbieraja progu.
        // prevDy z poprzedniego ticka (do odroznienia lotu od balistycznego skoku/odbicia)
        double prevDyW = this.lastDy.containsKey(p) ? this.lastDy.get(p) : dy;
        // Fly ascend trzyma dy ~stale (ciagly wznos), a skok/odbicie slime HAMUJE ~0.08/tick
        // (balistyka). Liczymy wiec tylko wznoszenie, ktore NIE hamuje jak balistyka -> skok i
        // odbicie nie uzbieraja progu, a trzymanie spacji w fly tak.
        boolean balistyczne = dy < prevDyW - 0.04;   // dy wyraznie maleje = normalny luk skoku/odbicia
        if (dy > 0.02 && !p.isOnGround() && !balistyczne) {
            this.wznos.put(p, this.wznos.getOrDefault(p, 0) + 1);
        } else {
            this.wznos.put(p, 0);
        }
        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        int progWznos = kf != null ? Math.max(3, kf.flyProgWznos) : PROG_WZNOS;
        boolean wznosFly = this.wznos.getOrDefault(p, 0) >= progWznos;

        double luka = this.lukaPodNogami(to);
        boolean wPowietrzu = luka > LUKA;

        // wykryty = typ naruszenia (FLY / AIRWALK / HIGHJUMP) albo null; osobne etykiety w alertach
        CheckType wykryty = wznosFly ? CheckType.FLY : null;
        String powod = wznosFly ? ("fly (wznosi sie " + this.wznos.get(p) + " ticikow z rzedu)") : null;

        // ===== RDZEN: TWARDA BLOKADA WZNOSZENIA (Mateusz: "nie chce sie w ogole wzniesc w powietrze") =====
        // Robust na migotanie licznikow: liczymy WYSOKOSC NAD OSTATNIA ZIEMIA (nie per-tick dy).
        // Vanilla skok siega ~1.25 bloku. Gdy gracz jest w powietrzu i jest WYZEJ niz limit nad
        // miejscem, z ktorego sie wybil (bez odbicia slime/bed/honey, bez Jump Boost ponad limit)
        // = leci. Ustawiamy FLY (alert + licznik + ban po flyCzasSek) a reakcja nizej cofa go na ziemie.
        Location bezp0 = this.ostBezpieczna.get(p);
        boolean odbil0 = Boolean.TRUE.equals(this.skokOdbicie.get(p));
        // airborne = luka>0.4 LUB realnie nie na ziemi (lot nisko nad blokiem ma luka=0 ale onGround=false)
        double dyNad = to.getY() - from.getY();
        if (bezp0 != null && bezp0.getWorld() == to.getWorld() && (luka > 0.4 || !p.isOnGround()) && !odbil0
                && dyNad > -0.05) {  // tylko gdy trzyma/wznosi sie; OPADANIE ze skoku (dy<0) NIE jest lotem
            double nadZiemia = to.getY() - bezp0.getY();
            double limitWys = WZNOS_LIMIT + JUMP_NA_BOOST * poziomSkoku(p);  // 2.0 + 0.75/poziom Jump Boost
            if (nadZiemia > limitWys) {
                wykryty = CheckType.FLY;
                powod = String.format("fly (wznioslo sie %.1f bloku nad ziemie, limit %.1f)", nadZiemia, limitWys);
            }
        }
        // NATYCHMIAST (tick 1): impuls w gore wiekszy niz max skok vanilla = lot. Cheat Flight (dy~0.78)
        // lapany od razu, zanim zdazy sie wzniesc -> "wgl nie moze odleciec w gore".
        if (wykryty == null && !p.isOnGround() && !odbil0) {
            double dyTick = to.getY() - from.getY();
            double maxDv = MAX_SKOK_DV + 0.1 * poziomSkoku(p);
            if (dyTick > maxDv) {
                wykryty = CheckType.FLY;
                powod = String.format("fly (impuls w gore %.2f > max skok %.2f)", dyTick, maxDv);
            }
        }

        // ===== Sygnaly zalezne od bycia w powietrzu (hover / anty-grawitacja / brak opadania) =====
        if (wPowietrzu) {
            int air = this.airT.getOrDefault(p, 0) + 1;
            this.airT.put(p, air);
            this.minDy.put(p, Math.min(this.minDy.getOrDefault(p, 0.0), dy));
            // B) hover
            if (Math.abs(dy) < 0.08) {
                this.hoverT.put(p, this.hoverT.getOrDefault(p, 0) + 1);
            } else {
                this.hoverT.put(p, 0);
            }
            // B2) AIRWALK: ruch POZIOMY (X/Z) w powietrzu przy ~stalej wysokosci (dy ~0) =
            // chodzenie w powietrzu (w lewo/prawo/przod/tyl). Vanilla: w locie skoku Y wyraznie
            // rosnie/maleje; plaski ruch poziomy bez trajektorii skoku = tylko fly. Liczymy po
            // kilku ticikach w powietrzu (air>3), by minac szczyt zwyklego skoku.
            if (air > 3 && pozioma > AIRWALK_POZIOM && Math.abs(dy) < 0.12) {
                this.airWalk.put(p, this.airWalk.getOrDefault(p, 0) + 1);
            } else {
                this.airWalk.put(p, 0);
            }
            // D) predykcja grawitacji: dy MUSI maleć wg dy*0.98-0.08; jesli zostaje wyzej = fly
            boolean maPrev = this.lastDy.containsKey(p);
            double prevDy = maPrev ? this.lastDy.get(p) : dy;
            if (maPrev) {
                double oczekiwane = prevDy * DRAG - GRAW;
                if (dy > oczekiwane + 0.06 && dy > -0.5) {
                    this.antiGrav.put(p, this.antiGrav.getOrDefault(p, 0) + 1);
                } else {
                    this.antiGrav.put(p, 0);
                }
            }
            // E) air-jump: nagly impuls w gore gdy juz od kilku ticikow w powietrzu
            boolean airJump = maPrev && prevDy <= 0.0 && dy > 0.25 && air > 3 && luka > 0.6;
            this.lastDy.put(p, dy);

            if (this.plugin.debugging(p) && air % 5 == 0) {
                this.plugin.debug(p, String.format("[fly] luka=%.2f dy=%.3f powietrze=%ds wznos=%d hover=%d antigrav=%d minDy=%.2f",
                        luka, dy, air / 20, this.wznos.getOrDefault(p, 0), this.hoverT.getOrDefault(p, 0),
                        this.antiGrav.getOrDefault(p, 0), this.minDy.getOrDefault(p, 0.0)));
            }

            // AIRWALK ma wlasna etykiete (Check: AirWalk). Reszta sygnalow to Check: Fly.
            if (wykryty == null && this.airWalk.getOrDefault(p, 0) >= PROG_AIRWALK) {
                wykryty = CheckType.AIRWALK; powod = "airwalk (chodzi w powietrzu " + this.airWalk.get(p) + " ticikow)";
            } else if (wykryty == null && airJump) {
                wykryty = CheckType.FLY; powod = "fly (skok w powietrzu - niemozliwy w vanilla)";
            } else if (wykryty == null && this.antiGrav.getOrDefault(p, 0) >= PROG_ANTIGRAV) {
                wykryty = CheckType.FLY; powod = "fly (lamie grawitacje " + this.antiGrav.get(p) + " ticikow)";
            } else if (wykryty == null && this.hoverT.getOrDefault(p, 0) >= PROG_HOVER) {
                wykryty = CheckType.FLY; powod = "fly (wisi w powietrzu " + (this.hoverT.get(p) / 20) + "s)";
            } else if (wykryty == null && air >= PROG_NOGRAV && this.minDy.getOrDefault(p, 0.0) > -0.3) {
                wykryty = CheckType.FLY; powod = "fly (w powietrzu " + (air / 20) + "s bez opadania)";
            }

            // ===== JUMP HEIGHT: wysokosc skoku liczona OD STARTU (ostatnia ziemia), nie od Y swiata =====
            Double startY = this.skokStartY.get(p);
            boolean odbilSie = Boolean.TRUE.equals(this.skokOdbicie.get(p));
            if (wykryty == null && startY != null && !odbilSie) {
                double wysokosc = to.getY() - startY;   // ile wzniosl sie ponad poziom startu skoku
                double limit = JUMP_LIMIT + JUMP_NA_BOOST * poziomSkoku(p);  // +0.75/poziom Jump Boost
                if (wysokosc > limit) {
                    wykryty = CheckType.HIGHJUMP;
                    powod = String.format("jump (wysokosc skoku %.2f > limit %.2f bloku)", wysokosc, limit);
                }
            }
        } else {
            // blisko ziemi: zeruj liczniki powietrzne (ale NIE wznos - ten jest niezalezny)
            this.airT.put(p, 0);
            this.hoverT.put(p, 0);
            this.antiGrav.put(p, 0);
            this.airWalk.put(p, 0);
            this.minDy.put(p, 0.0);
            this.lastDy.put(p, dy);
            // ZAPAMIETAJ Y startu skoku = poziom ziemi, z ktorego gracz sie wybija. Wysokosc
            // skoku liczymy wzgledem tej wartosci (nie Y swiata), wiec skok z wiezy czy w dolku
            // jest mierzony tak samo. Zapisz tez, czy blok pod nogami odbija (slime/bed/honey):
            // wtedy pomijamy kontrole wysokosci (odbicie legalnie wyrzuca ponad 1.5 bloku).
            // WAZNE (naprawa 1.7.87): aktualizuj punkt startu skoku i BEZPIECZNA pozycje TYLKO gdy
            // gracz REALNIE stoi na ziemi (p.isOnGround()). Wczesniej wystarczalo luka<=0.30, ale
            // fly-cheat latajac NISKO nad blokiem ma luka=0.00 przy onGround=false (widac w logu:
            // onGround=false luka=0.00 dy=0.780) -> punkt "ziemi" zapisywal sie W POWIETRZU, przez
            // co nadZiemia ciagle wracalo do ~0 i blokada wznoszenia sie nie uruchamiala, a cofniecie
            // teleportowalo w powietrze (gracz dalej latal). ThunderHack Flight NIE spoofuje onGround.
            if (p.isOnGround() && dy > -0.5) {
                this.skokStartY.put(p, to.getY());
                this.skokOdbicie.put(p, this.odbijajacyBlok(to));
                Location safe = from.clone();
                safe.setYaw(to.getYaw());
                safe.setPitch(to.getPitch());
                this.ostBezpieczna.put(p, safe);
            }
        }

        // ===== FLY TIME DETECTION: po >= flyCzasSek s CIAGLEJ potwierdzonej, nienaturalnej fizyki
        // lotu (Fly lub AirWalk - NIE zwykly skok, nie Jump) -> natychmiastowy ban, niezaleznie od
        // licznika 5/5. Kazdy czysty tick (wykryty==null / ladowanie / wyjatek) ZERUJE timer, wiec
        // chwilowa falszywka nie uzbiera 2s - trzeba ciaglej, potwierdzonej anomalii fizyki. =====
        boolean lotAirborne = (wykryty == CheckType.FLY || wykryty == CheckType.AIRWALK);
        if (lotAirborne && this.plugin.panelAktywny(CheckType.FLY)) {
            long teraz = System.currentTimeMillis();
            Long od = this.flyOd.get(p);
            if (od == null) { this.flyOd.put(p, teraz); od = teraz; }
            long trwa = teraz - od;
            long progMs = kf != null ? kf.flyCzasMs() : 2000L;
            if (trwa >= progMs) {
                java.util.ArrayDeque<String> h = this.histPoz.get(p);
                String diag = "powod=" + powod + "; ostatnie pozycje: "
                        + (h == null ? "" : String.join(" -> ", h));
                boolean zbanowano = this.plugin.violations()
                        .banFlyPotwierdzony(p, this.plugin.data(p), trwa / 1000.0, diag);
                this.flyOd.remove(p);
                if (zbanowano) { e.setTo(from.clone()); this.reset(p); return; }
            }
        } else {
            // brak potwierdzonego lotu w tym ticku -> przerwij ciaglosc (timer od zera)
            this.flyOd.remove(p);
        }

        if (wykryty != null && this.plugin.panelAktywny(wykryty)) {
            // potwierdzone naruszenie -> alert z wlasna etykieta (Fly/AirWalk/Jump) + wspolny
            // licznik 5/5 + historia (naliczNaruszenie)
            this.plugin.violations().alertRuchBan(p, this.plugin.data(p), wykryty, powod);
            // AKTYWNE ZAPOBIEGANIE: cofnij gracza do OSTATNIEJ BEZPIECZNEJ POZYCJI NA ZIEMI.
            // Anty-zapetlenie: teleport najwyzej raz na COFNIECIE_COOLDOWN_MS; miedzy - tylko
            // przypnij (zostaw na from), zeby nie migac teleportami. Gdy brak bezpiecznej pozycji
            // albo za daleko - cofnij na from + opadanie (bezpieczne na kazdej wysokosci).
            long nowMs = System.currentTimeMillis();
            Location safe = this.ostBezpieczna.get(p);
            // TWARDE PRZYKLEJENIE DO ZIEMI: teleport na ostatnia ziemie KAZDY tick (bez cooldownu) -
            // gracz jest ciagle sciagany w dol, wiec FIZYCZNIE nie odleci w gore. Cel musi byc wolny
            // (nogi+glowa przepuszczalne), inaczej przypinamy nizej. Flicker teleportow nie przeszkadza
            // cheaterowi; priorytet Mateusza = zero wzniesienia.
            boolean safeOk = safe != null && safe.getWorld() == to.getWorld()
                    && safe.distanceSquared(to) <= COFNIECIE_MAX_DYST * COFNIECIE_MAX_DYST
                    && this.wolne(safe);
            if (safeOk) {
                this.ostCofniecie.put(p, nowMs);
                Location cel = safe.clone();
                cel.setYaw(to.getYaw());
                cel.setPitch(to.getPitch());
                e.setTo(cel);
                p.setVelocity(new Vector(0.0, 0.0, 0.0));
            } else {
                // Brak dobrej pozycji-ziemi (null / za daleko / cel w bloku): GWARANTOWANY brak
                // wzniesienia NIEZALEZNY od ostBezpieczna. (1) Y nie moze byc wyzej niz w poprzednim
                // ticku -> gracz NIGDY sie nie wznosi. (2) Aktywne SCIAGANIE w dol o tyle, ile jest
                // wolnego miejsca pod nogami (luka), max 0.5/tick -> ciagniemy do ziemi bez wpychania
                // w blok. Zaczynamy od X/Z gdzie klient jest (to), zeby nie teleportowac w bok.
                Location cel = to.clone();
                double limY = from.getY();
                if (safe != null && safe.getWorld() == to.getWorld()) {
                    double maxY = safe.getY() + WZNOS_LIMIT + JUMP_NA_BOOST * poziomSkoku(p);
                    if (maxY < limY) limY = maxY;  // znamy ziemie -> sciagaj jeszcze nizej
                }
                if (cel.getY() > limY) cel.setY(limY);
                double lukaCel = this.lukaPodNogami(cel);
                if (lukaCel > 0.1) cel.setY(cel.getY() - Math.min(0.5, lukaCel - 0.05));  // zejdz w wolne
                cel.setYaw(to.getYaw());
                cel.setPitch(to.getPitch());
                e.setTo(cel);
                p.setVelocity(new Vector(0.0, -0.5, 0.0));
            }
            this.wznos.put(p, Math.max(0, PROG_WZNOS - 1));
            this.antiGrav.put(p, Math.max(0, PROG_ANTIGRAV - 2));
            this.hoverT.put(p, Math.max(0, PROG_HOVER - 6));
            this.airT.put(p, Math.max(0, PROG_NOGRAV - 6));
            this.airWalk.put(p, Math.max(0, PROG_AIRWALK - 3));
        }
    }

    /** Zapis jednej linii CSV do plugins/BellHubAC/flytest-<nick>.csv (tryb testowy cheatow). */
    private void logTest(Player p, String linia) {
        try {
            java.io.BufferedWriter w = this.testLog.get(p);
            if (w == null) {
                java.io.File f = new java.io.File(this.plugin.getDataFolder(), "flytest-" + p.getName() + ".csv");
                boolean nowy = !f.exists() || f.length() == 0;
                w = new java.io.BufferedWriter(new java.io.FileWriter(f, true));
                if (nowy) { w.write("czasMs;onGround;luka;wPow;dy;pozioma;nadZiemia;limitWznos;pomijaj;powodPomin;velY"); w.newLine(); }
                this.testLog.put(p, w);
            }
            w.write(linia);
            w.newLine();
            w.flush();
        } catch (Exception ex) {
            // nie przerywaj detekcji z powodu bledu zapisu
        }
    }

    /** Diagnostyka: ktory warunek pomijaj() zadzialal (do /ac flydebug). "nie" = nie pomijamy. */
    private String powodPomin(Player p) {
        org.bukkit.GameMode gm = p.getGameMode();
        if (gm == org.bukkit.GameMode.CREATIVE || gm == org.bukkit.GameMode.SPECTATOR) return "gamemode";
        if (BellHubAC.bypass(p)) return "bypass";
        if (p.isGliding()) return "elytra";
        Long gl = this.ostGlide.get(p);
        if (gl != null && System.currentTimeMillis() - gl < GLIDE_GRACE_MS) return "elytra-grace";
        if (p.isInsideVehicle()) return "pojazd";
        if (p.isRiptiding()) return "riptide";
        if (p.getNoDamageTicks() > 0) return "knockback(noDmgTicks)";
        if (p.hasPotionEffect(PotionEffectType.LEVITATION)) return "LEVITATION";
        if (p.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return "slow_falling";
        if (p.isInWater() || p.isInLava()) return "woda/lawa";
        if (this.plugin.lagging()) return "lag";
        if (this.plugin.violations().podEventowka(this.plugin.data(p))) return "eventowka";
        for (org.bukkit.entity.Entity ent : p.getNearbyEntities(6.0, 6.0, 6.0)) {
            if (ent instanceof org.bukkit.entity.LivingEntity
                    && ((org.bukkit.entity.LivingEntity) ent).hasPotionEffect(PotionEffectType.LEVITATION)) return "sasiad-LEVITATION";
        }
        return "nie";
    }

    private boolean pomijaj(Player p) {
        // LEGALNE LATANIE: Creative/Spectator pomijane (maja wbudowany lot) - nie cofamy ich
        org.bukkit.GameMode gm = p.getGameMode();
        if (gm == org.bukkit.GameMode.CREATIVE || gm == org.bukkit.GameMode.SPECTATOR) return true;
        // Staff/zaufani z uprawnieniem bypass (np. /fly z innego pluginu) - pomijani.
        if (BellHubAC.bypass(p)) return true;
        // UWAGA: w SURVIVAL/ADVENTURE NIE pomijamy po isFlying()/getAllowFlight()!
        // Fly-cheaty wlasnie wlaczaja te zdolnosc (abilities packet), wiec wczesniejsze
        // pomijanie ich = fly byl niewidoczny. Lot creative/spectator juz wylaczony wyzej,
        // a legalny /fly staffa laduje pod bypass. Elytra (gliding) nadal pomijana.
        // ELYTRA: podczas lotu pomijamy. Po zdjeciu/zmianie elytry na napiersnik gracz przez
        // ~2s nadal niesie ped lotu i opada nienaturalnie - stemplujemy czas lotu i dajemy grace,
        // zeby legalna zmiana ekwipunku w locie nie byla brana za Fly i nie powodowala cofniecia.
        if (p.isGliding()) { this.ostGlide.put(p, System.currentTimeMillis()); return true; }
        Long gl = this.ostGlide.get(p);
        if (gl != null && System.currentTimeMillis() - gl < GLIDE_GRACE_MS) return true;
        if (p.isInsideVehicle()) return true;
        if (p.isRiptiding()) return true;
        if (p.getNoDamageTicks() > 0) return true;
        if (p.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        if (p.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return true;
        if (p.isInWater() || p.isInLava()) return true;
        if (this.plugin.lagging()) return true;
        // custom-knock / eventowki serwera (lod na patyku, hak, bomba) - launch nie jest cheatem
        if (this.plugin.violations().podEventowka(this.plugin.data(p))) return true;
        // sasiad z lewitacja = ktos obok uzyl lodu na patyku, moze nas tez wyrzucic
        for (org.bukkit.entity.Entity ent : p.getNearbyEntities(6.0, 6.0, 6.0)) {
            if (ent instanceof org.bukkit.entity.LivingEntity) {
                org.bukkit.entity.LivingEntity le = (org.bukkit.entity.LivingEntity) ent;
                if (le.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
            }
        }
        return false;
    }

    /** Odleglosc od nog do najblizszego solidnego bloku w dol. Duza = w powietrzu. NIE ufa onGround. */
    private double lukaPodNogami(Location loc) {
        Material feet = loc.getBlock().getType();
        if (this.climb(feet)) return 0.0;
        Material glowa = loc.clone().add(0, 1, 0).getBlock().getType();
        if (this.climb(glowa)) return 0.0;
        double[] offx = {-0.3, 0.0, 0.3};
        double[] offz = {-0.3, 0.0, 0.3};
        for (double d = 0.0; d <= SKAN_DOL; d += 0.25) {
            for (double ox : offx) {
                for (double oz : offz) {
                    int bx = (int) Math.floor(loc.getX() + ox);
                    int by = (int) Math.floor(loc.getY() - 0.02 - d);
                    int bz = (int) Math.floor(loc.getZ() + oz);
                    Block b = loc.getWorld().getBlockAt(bx, by, bz);
                    Material m = b.getType();
                    if (m.isSolid() || this.climb(m)) return d;
                }
            }
        }
        return SKAN_DOL + 1.0;
    }

    private boolean climb(Material m) {
        String n = m.name();
        return n.equals("LADDER") || n.contains("VINE") || n.contains("SCAFFOLDING")
                || n.contains("TWISTING_VINES") || n.contains("WEEPING_VINES");
    }

    // Czy pozycja jest "wolna" - nogi i glowa w przepuszczalnych blokach (nie wepchniemy gracza w sciane).
    private boolean wolne(Location loc) {
        try {
            Block nogi = loc.getBlock();
            Block glowa = loc.clone().add(0, 1, 0).getBlock();
            return nogi.isPassable() && glowa.isPassable();
        } catch (Throwable t) {
            // starsze API bez isPassable - pozwol (nie blokuj setbacku)
            return true;
        }
    }

    // Poziom efektu Jump Boost (0 = brak, 1 = Jump Boost I, ...). Podnosi dozwolona wysokosc skoku.
    private int poziomSkoku(Player p) {
        org.bukkit.potion.PotionEffect ef = p.getPotionEffect(PotionEffectType.JUMP_BOOST);
        return ef == null ? 0 : (ef.getAmplifier() + 1);
    }

    // Blok odbijajacy pod nogami (slime/bed/honey) - legalnie wyrzuca ponad 1.5 bloku, pomijamy
    // wtedy kontrole wysokosci skoku, by nie karac odbicia.
    private boolean odbijajacyBlok(Location loc) {
        for (double d = 0.0; d <= 1.0; d += 0.5) {
            Material m = loc.clone().add(0, -0.1 - d, 0).getBlock().getType();
            String n = m.name();
            if (n.equals("SLIME_BLOCK") || n.contains("BED") || n.equals("HONEY_BLOCK")) return true;
        }
        return false;
    }
}
