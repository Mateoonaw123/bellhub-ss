package pl.bellhub.ac.check;

import java.util.ArrayDeque;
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
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.check.CheckType;

/**
 * Wykrywacz SPEED, TIMER i NOSLOW/WEB. Wszystkie z setbackiem (nie zezwalaja na czynnosc)
 * oraz alertem i liczeniem do bana po 5. Wysokie progi + pomijanie legalnych przyczyn,
 * zeby minimalizowac falszywki na cross-version + custom-knock.
 */
public class SpeedTimerMonitor implements Listener {
    private final BellHubAC plugin;

    // SPEED - model PREDYKCJI PREDKOSCI z fizyki vanilla (rdzen jak Grim), nie staly prog.
    // Vanilla: v_next = v_prev * tarcie + przyspieszenie, gdzie tarcie = slipperiness(blok)*0.91
    // na ziemi, a w powietrzu 0.91. Przyspieszenie zalezy od stanu (sprint/skok/efekt Speed).
    // Dzieki temu rozpedzanie (sprint-jump, lod) jest LEGALNE bo wynika z poprzedniej predkosci,
    // a cheat ktory "wskakuje" na wysoka predkosc od razu lamie te zaleznosc i jest lapany.
    private static final double ACCEL_ZIEMIA = 0.18;  // maks. przyrost/tik na ziemi (sprint-jump + zapas)
    private static final double ACCEL_POWIETRZE = 0.06;  // maks. przyrost/tik w powietrzu
    private static final double TOL = 0.10;              // tolerancja (ping/zaokraglenia)
    private static final int SPEED_POD_RZAD = 6;
    // skok poziomej predkosci >0.4 kr/tick w 1 ticku = odrzut/knockback (nie input gracza) -> pomin
    private static final double KNOCKBACK_DELTA = 0.4;
    // Sprint-jump/bunnyhop: w chwili odbicia od ziemi gra dodaje jednorazowy "kop" do przodu
    // (~0.2 kr/tick). Bez tego predykcja by sie lamala przy KAZDYM legalnym sprint-skoku.
    private static final double SPRINT_SKOK_BOOST = 0.22;

    // TIMER - BALANS CZASU (jak NCP/Grim): porownujemy liczbe ticikow ruchu do czasu rzeczywistego.
    // norma 20 ticikow/s (50 ms/tik). ratio = ticki / (okno/50). Okno 2 s wygladza jitter pingu.
    private static final int TIMER_OKNO_MS = 2000;   // dluzsze okno = mniej falszywek z jittera
    // Mateusz: zablokuj przyspieszenie operacji po stronie klienta. Vanilla = 20 ruchow/s (ratio 1.0).
    // DENY tniemy mocniej (blokujemy nadmiarowe ruchy od timer-hacka), BAN zostaje ostrozny (dlugie
    // okno 2s + 3 oceny z rzedu), zeby lag/ping nie banowal niewinnych.
    private static final double TIMER_DENY_RATIO = 1.22;  // >22% ponad norme przez 2s = blokuj nadmiar
    private static final double TIMER_BAN_RATIO = 1.45;   // >45% ponad norme utrzymane = timer-hack do bana
    private static final int TIMER_SEK = 3;

    // NOSLOW / WEB (pajeczyna): vanilla ~0.021 kr/tick w cobweb
    private static final double WEB_PROG = 0.13;
    private static final int WEB_POD_RZAD = 4;
    private static final int WEB_WEJSCIE = 3;   // ignoruj pierwsze ticki w pajeczynie (wejscie z pedem skoku)
    // NOSLOW podczas uzywania przedmiotu (jedzenie/picie/tarcza/luk): vanilla zwalnia do skradania
    // (~0.052 kr/tick) i NIE da sie sprintowac. Szybki ruch w trakcie uzywania = noslow.
    private static final double USE_PROG = 0.13;
    private static final int USE_POD_RZAD = 4;

    private static final long GRACE_MS = 2500L;

    private final WeakHashMap<Player, Integer> speedPod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, Double> prevPoz = new WeakHashMap<Player, Double>();  // pozioma predkosc z poprzedniego ticka
    private final WeakHashMap<Player, Integer> webPod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, Integer> webObecny = new WeakHashMap<Player, Integer>();   // ticki z rzedu w pajeczynie
    private final WeakHashMap<Player, Integer> usePod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, ArrayDeque<Long>> ruchy = new WeakHashMap<Player, ArrayDeque<Long>>();
    private final WeakHashMap<Player, Integer> timerPod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, Long> ostTimerSek = new WeakHashMap<Player, Long>();
    private final WeakHashMap<Player, Long> graceDo = new WeakHashMap<Player, Long>();
    private final WeakHashMap<Player, Boolean> bylNaZiemi = new WeakHashMap<Player, Boolean>();  // czy w poprzednim ruchu gracz byl na ziemi
    private final WeakHashMap<Player, Integer> ziemiaCiag = new WeakHashMap<Player, Integer>();  // ticki z rzedu na ziemi (ped skoku opada)
    private static final int USE_ZIEMIA_CIAG = 3;  // noslow-jedzenie liczony dopiero po 3 tickach ciaglego stania (po skoku ped opadl)
    private final WeakHashMap<Player, Long> ostGlide = new WeakHashMap<Player, Long>();  // ostatni tick lotu elytra (grace po zmianie elytry)
    private static final long GLIDE_GRACE_MS = 2000L;  // po elytrze ped opada ~2s - nie karz za speed
    // Jedzenie/picie: dopiero po kilku tickach uzywania predkosc spada do skradania. Start jedzenia
    // w biegu niesie ped sprintu - nie liczymy pierwszych ticikow uzywania jako noslow.
    private static final int USE_START_TICKI = 10;

    public SpeedTimerMonitor(BellHubAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        this.graceDo.put(e.getPlayer(), System.currentTimeMillis() + GRACE_MS);
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        this.graceDo.put(e.getPlayer(), System.currentTimeMillis() + GRACE_MS);
        this.speedPod.put(e.getPlayer(), 0);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        Player p = e.getPlayer();

        Long g = this.graceDo.get(p);
        boolean wGrace = g != null && System.currentTimeMillis() < g;
        // Gracze z bypass (zwykle op/admin) sa calkowicie pomijani - ani blokady, ani alertu.
        // Bez tego op mial "zablokowany ruch" za timer, ale nie pokazywal sie na alertach.
        boolean pomin = this.pomijaj(p) || BellHubAC.bypass(p);
        boolean lag = this.plugin.lagging();
        long now = System.currentTimeMillis();

        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double pozioma = Math.sqrt(dx * dx + dz * dz);

        // ---------- TIMER ---------- liczymy tylko REALNE przemieszczenie (nie samo obracanie kamera!)
        double dyMove = to.getY() - from.getY();
        boolean ruszylSie = (Math.abs(dx) + Math.abs(dz) + Math.abs(dyMove)) > 0.003;
        if (!wGrace && !lag && ruszylSie) {
            ArrayDeque<Long> q = this.ruchy.computeIfAbsent(p, k -> new ArrayDeque<Long>());
            q.addLast(now);
            while (!q.isEmpty() && now - q.peekFirst() > TIMER_OKNO_MS) q.removeFirst();
            // ile czasu realnie obejmuje okno (do rozgrzania liczymy od pierwszego ruchu)
            long oknoMs = Math.max(TIMER_OKNO_MS / 4, now - q.peekFirst() + 50);
            double oczekTickow = oknoMs / 50.0;        // 20/s = 1 tik / 50 ms
            double ratio = q.size() / Math.max(1.0, oczekTickow);
            if (q.size() >= 20) this.plugin.kalibracja().probka("timer-ratio", ratio);  // kalibracja timera
            pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
            double denyRatio = kf != null ? kf.timerDeny : TIMER_DENY_RATIO;
            double banRatio = kf != null ? kf.timerBan : TIMER_BAN_RATIO;
            // DENY: tempo za wysokie -> odrzuc nadmiarowy ruch (gracz nic nie zyskuje na timerze)
            if (ratio > denyRatio && !pomin && this.plugin.panelAktywny(CheckType.TIMER)) {
                e.setTo(from);
                this.powiadom(p, CheckType.TIMER, String.format("timer (tempo x%.2f normy)", ratio));
            }
            // ALERT/BAN: ocena raz na sekunde
            Long ost = this.ostTimerSek.get(p);
            if (ost == null || now - ost >= 1000L) {
                this.ostTimerSek.put(p, now);
                if (this.plugin.debugging(p)) {
                    this.plugin.debug(p, String.format("[timer] tempo x%.2f (deny>%.2f, ban>=%.2f)",
                            ratio, denyRatio, banRatio));
                }
                if (ratio >= banRatio && q.size() >= 20 && !pomin && this.plugin.panelAktywny(CheckType.TIMER)) {
                    int c = this.timerPod.getOrDefault(p, 0) + 1;
                    this.timerPod.put(p, c);
                    if (c >= TIMER_SEK) {
                        this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.TIMER,
                                String.format("timer (tempo x%.2f normy)", ratio));
                        this.timerPod.put(p, 0);
                    }
                } else {
                    this.timerPod.put(p, 0);
                }
            }
        }

        if (wGrace || pomin) { this.speedPod.put(p, 0); this.webPod.put(p, 0); this.webObecny.put(p, 0); this.prevPoz.put(p, pozioma); return; }
        // ogromny skok w jednym ruchu = teleport/korekta serwera/setback, NIE speed - pomijamy
        if (pozioma > 8.0) { this.speedPod.put(p, 0); this.webPod.put(p, 0); this.webObecny.put(p, 0); this.prevPoz.put(p, 0.0); return; }

        // ---------- NOSLOW / WEB (pajeczyna) ----------
        if (this.wPajeczynie(to) && this.plugin.panelAktywny(CheckType.WEBBYPASS)) {
            int wt = this.webObecny.getOrDefault(p, 0) + 1;
            this.webObecny.put(p, wt);
            // Wskok/opadanie w pajeczyne niesie ped skoku przez chwile - to NIE jest noslow.
            // Liczymy tylko gdy: juz kilka ticikow w pajeczynie (minal ped wejscia) ORAZ
            // ruch jest w zasadzie poziomy (|dy| male - gracz utrzymuje sie i sunie bokiem).
            boolean wchodzi = Math.abs(dyMove) > 0.08;      // skok/spadanie = wejscie z pedem
            boolean poWejsciu = wt > WEB_WEJSCIE;
            if (!wchodzi && poWejsciu && pozioma > WEB_PROG) {
                // DENY: przytnij do predkosci pajeczyny
                double skala = 0.04 / Math.max(pozioma, 1.0E-4);
                Location nowe = to.clone();
                nowe.setX(from.getX() + dx * skala);
                nowe.setZ(from.getZ() + dz * skala);
                e.setTo(nowe);
                this.powiadom(p, CheckType.WEBBYPASS, String.format("noslow/web (%.2f kr/tick w pajeczynie)", pozioma));
                int c = this.webPod.getOrDefault(p, 0) + 1;
                this.webPod.put(p, c);
                if (c >= WEB_POD_RZAD) {
                    this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.WEBBYPASS,
                            String.format("noslow/web (%.2f kr/tick w pajeczynie)", pozioma));
                    this.webPod.put(p, 0);
                }
            } else {
                this.webPod.put(p, 0);
            }
            // w pajeczynie nie oceniamy zwyklego speeda (inna fizyka)
            this.prevPoz.put(p, pozioma);
            return;
        } else {
            this.webObecny.put(p, 0);
            this.webPod.put(p, 0);
        }

        // ---------- NOSLOW podczas uzywania przedmiotu ----------
        // WAZNE (naprawa): gdy gracz ZACZYNA jesc/pic w biegu, przez pierwsze ~10 ticikow nadal
        // niesie ped sprintu (fizyka opoznienia) - to NIE jest noslow i nie wolno go wtedy cofac.
        // Liczymy dopiero gdy przedmiot jest uzywany >= USE_START_TICKI (ped juz opadl do skradania).
        // WAZNE (naprawa 1.7.85): gdy gracz je/pije i SKACZE, skok niesie legalny ped poziomy
        // przez cale lukiem (bezwladnosc powietrzna) - to NIE jest noslow. Noslow w vanilla da sie
        // wykryc tylko NA ZIEMI (sprint trzymany mimo jedzenia). W powietrzu nie oceniamy.
        int uzywaneTicki = p.getActiveItemUsedTime();
        // licznik ciaglego stania na ziemi (zeruje sie gdy w powietrzu = po skoku ped jeszcze niesie)
        boolean naZiemiTeraz = this.naZiemi(to);
        int zc = naZiemiTeraz ? this.ziemiaCiag.getOrDefault(p, 0) + 1 : 0;
        this.ziemiaCiag.put(p, zc);
        if ((p.isHandRaised() || p.isBlocking()) && uzywaneTicki >= USE_START_TICKI && pozioma > USE_PROG
                && zc >= USE_ZIEMIA_CIAG
                && this.plugin.panelAktywny(CheckType.WEBBYPASS)) {
            int c = this.usePod.getOrDefault(p, 0) + 1;
            this.usePod.put(p, c);
            // DENY: przytnij do predkosci skradania
            double skala = 0.06 / Math.max(pozioma, 1.0E-4);
            Location nowe = to.clone();
            nowe.setX(from.getX() + dx * skala);
            nowe.setZ(from.getZ() + dz * skala);
            e.setTo(nowe);
            this.powiadom(p, CheckType.WEBBYPASS, String.format("noslow (%.2f kr/tick podczas uzywania przedmiotu)", pozioma));
            if (c >= USE_POD_RZAD) {
                this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.WEBBYPASS,
                        String.format("noslow (%.2f kr/tick podczas uzywania przedmiotu)", pozioma));
                this.usePod.put(p, 0);
            }
            this.prevPoz.put(p, pozioma);
            return;
        } else {
            this.usePod.put(p, 0);
        }

        // ---------- SPEED ---------- PREDYKCJA z fizyki: v_max = v_prev*tarcie + przyspieszenie
        double prevH = this.prevPoz.getOrDefault(p, pozioma);
        double prog = this.predMaxPozioma(p, to, prevH);
        // Sprint-skok/bunnyhop: tick odbicia od ziemi (byl na ziemi, teraz w powietrzu, leci w gore)
        // dostaje jednorazowy kop do przodu - doliczamy go do predykcji, by nie falszowac legalnego skoku.
        boolean bylZiemia = Boolean.TRUE.equals(this.bylNaZiemi.get(p));
        boolean odbicie = bylZiemia && !this.naZiemi(to) && dyMove > 0.0;
        if (odbicie) prog += SPRINT_SKOK_BOOST;
        this.bylNaZiemi.put(p, this.naZiemi(to));
        double limit = prog * (1.0 + TOL);
        if (this.plugin.debugging(p) && pozioma > 0.15) {
            this.plugin.debug(p, String.format("[speed] %.3f kr/tick (pred %.3f, prev %.3f)", pozioma, prog, prevH));
        }
        // Dodatkowy BEZPIECZNIK: oprocz zlamania predykcji, realna predkosc musi tez przekroczyc
        // hojny sufit absolutny. Chroni czystego gracza - drobne przekroczenia predykcji z ViaVersion
        // / jittera pingu / skoku NIE flaguja (czysty sprint ~0.29, sprint-jump ~0.4, lod ~0.4).
        // Flaguje dopiero realnie szybki ruch (speed-hack).
        double absCap = this.absCap(p, to);
        // SAMOUCZENIE: dostroj sufit do realnej, czystej bazy serwera. Metryka per powierzchnia.
        // Uczymy sie TYLKO z czystych probek (ponizej configowego sufitu, bez odrzutu) i limit jest
        // zaciskany do [podloga_fizyki, sufitConfig] - nauka moze zaostrzyc, nigdy rozluznic ponad config.
        // KALIBRACJA: probka predkosci do aktywnego testu (czysty/cheat) - no-op gdy test wylaczony.
        boolean odrzutK = (pozioma - prevH) > KNOCKBACK_DELTA;
        if (!odrzutK && pozioma > 0.05) {
            this.plugin.kalibracja().probka(this.naZiemi(to) ? "speed-ziemia" : "speed-powietrze", pozioma);
        }
        pl.bellhub.ac.KonfigAC kfn = this.plugin.konfigAC();
        if (kfn != null && kfn.naukaWlaczona) {
            boolean ziemiaN = this.naZiemi(to);
            String metr = ziemiaN ? "speed-ziemia" : "speed-powietrze";
            double podloga = ziemiaN ? 0.42 : 0.60;   // nad realnym szczytem legalnego ruchu (anty-falszywka)
            boolean odrzutN = (pozioma - prevH) > KNOCKBACK_DELTA;
            if (!odrzutN && pozioma > 0.05 && pozioma <= absCap) {
                kfn.ucz(metr, pozioma);   // czysta probka (ponizej configowego sufitu)
            }
            absCap = kfn.limitNauka(metr, absCap, podloga);   // adaptacyjny sufit
        }
        // ANTY-FALSZYWKA ODRZUTU/KNOCKBACKA: skok poziomej predkosci o >0.4 kr/tick w JEDNYM ticku jest
        // fizycznie niemozliwy z samego inputu (max przyspieszenie gracza ~0.2/tick) = zewnetrzna sila:
        // odrzut po trafieniu, custom-knock "lod na patyku", velocity-event. NIE jest to speed-hack
        // (ten rozpedza sie w granicach fizyki). Pomijamy ten tick (bez DENY, bez licznika) - pamietamy
        // realna predkosc, by bezwladnosc w kolejnych tickach byla legalnie wygaszona. (Mateusz: falszywy
        // SPEED 0.66 z 0.04 podczas jedzenia refa gdy dostal knockback.)
        boolean odrzut = (pozioma - prevH) > KNOCKBACK_DELTA;
        if (odrzut) {
            this.speedPod.put(p, 0);
            this.prevPoz.put(p, pozioma);
            return;
        }
        if (pozioma > limit && pozioma > absCap && this.plugin.panelAktywny(CheckType.SPEED)) {
            int c = this.speedPod.getOrDefault(p, 0) + 1;
            this.speedPod.put(p, c);
            // DENY: przytnij ruch do przewidzianej predkosci
            double skala = prog / pozioma;
            Location nowe = to.clone();
            nowe.setX(from.getX() + dx * skala);
            nowe.setZ(from.getZ() + dz * skala);
            e.setTo(nowe);
            this.powiadom(p, CheckType.SPEED, String.format("speed (%.2f kr/tick, przewidziano max %.2f)", pozioma, prog));
            // po przycieciu zapamietaj przewidziana (nie oryginalna) predkosc
            this.prevPoz.put(p, prog);
            if (c >= SPEED_POD_RZAD) {
                this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.SPEED,
                        String.format("speed (%.2f kr/tick, przewidziano max %.2f)", pozioma, prog));
                this.speedPod.put(p, 0);
            }
        } else {
            this.speedPod.put(p, 0);
            this.prevPoz.put(p, pozioma);
        }
    }

    // Alert przy KAZDYM cofnieciu (DENY) - I liczy do bana po 5 (Mateusz: kazde wykrycie x5 = ban).
    // alertRuchBan liczy tylko WIDOCZNE wykrycia (throttle 400ms), wiec sustained cheat = ~2s -> ban.
    private void powiadom(Player p, CheckType typ, String powod) {
        this.plugin.violations().alertRuchBan(p, this.plugin.data(p), typ, powod);
    }

    /** Sufit absolutny predkosci poziomej, dostrojony do wartosci vanilla (Mateusz):
     *  chod 0.216 / sprint 0.281 / sprint+skok ~0.356 kr/tick (7.127 kr/s). Sufit ustawiony
     *  tuz nad sprint+skok z zapasem na ping/ViaVersion; lod/slime wyzej (bezwladnosc poslizgu).
     *  Przekroczenie (razem ze zlamaniem predykcji) = realny speed-hack. */
    private double absCap(Player p, Location to) {
        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        double cZiemia = kf != null ? kf.speedZiemia : 0.45;
        double cPowietrze = kf != null ? kf.speedPowietrze : 0.48;
        double cSlime = kf != null ? kf.speedSlime : 0.55;
        double cLod = kf != null ? kf.speedLod : 0.70;
        double cap;
        if (this.naZiemi(to)) {
            double slip = this.slipperiness(to);
            // lod: poslizg niesie duzo (sprint-jump po lodzie) -> wyzej; slime posrednio; reszta tuz nad sprint+skok
            cap = slip >= 0.9 ? cLod : (slip >= 0.75 ? cSlime : cZiemia);
        } else {
            cap = cPowietrze;  // w powietrzu bezwladnosc sprint-skoku + kontrola
        }
        if (p.hasPotionEffect(PotionEffectType.SPEED)) {
            int amp = p.getPotionEffect(PotionEffectType.SPEED).getAmplifier() + 1;
            cap *= (1.0 + 0.20 * amp);   // Speed I +20%, Speed II +40% ... (jak w vanilla)
        }
        return cap;
    }

    private boolean wPajeczynie(Location loc) {
        return this.blokSpowalniajacy(loc.getBlock().getType())
                || this.blokSpowalniajacy(loc.clone().add(0, 1, 0).getBlock().getType());
    }

    /** Bloki ktore vanilla mocno spowalniaja - szybki ruch w nich = noslow. */
    private boolean blokSpowalniajacy(Material m) {
        return m == Material.COBWEB || m == Material.SWEET_BERRY_BUSH || m == Material.POWDER_SNOW;
    }

    /**
     * PREDYKCJA maks. poziomej predkosci z fizyki vanilla (rdzen jak Grim):
     *   v_max = v_prev * tarcie + przyspieszenie
     * tarcie = slipperiness(blok pod nogami) * 0.91 na ziemi, 0.91 w powietrzu.
     * Dzieki temu bezwladnosc (sprint-jump, slizg po lodzie) jest legalna, a skokowe
     * "wskoczenie" na wysoka predkosc (speed-cheat) lamie zaleznosc i jest lapane.
     */
    private double predMaxPozioma(Player p, Location to, double prevH) {
        boolean ziemia = this.naZiemi(to);
        double tarcie = (ziemia ? this.slipperiness(to) : 1.0) * 0.91;
        double accel = ziemia ? ACCEL_ZIEMIA : ACCEL_POWIETRZE;
        if (p.hasPotionEffect(PotionEffectType.SPEED)) {
            int amp = p.getPotionEffect(PotionEffectType.SPEED).getAmplifier() + 1;
            accel *= (1.0 + 0.20 * amp);  // Speed ~+20% ruchu na poziom
        }
        return prevH * tarcie + accel;
    }

    /** Czy pod nogami jest lite podparcie (nie ufamy isOnGround - fly klamie). */
    private boolean naZiemi(Location loc) {
        double[] off = {-0.3, 0.0, 0.3};
        for (double ox : off) for (double oz : off) {
            int bx = (int) Math.floor(loc.getX() + ox);
            int by = (int) Math.floor(loc.getY() - 0.1);
            int bz = (int) Math.floor(loc.getZ() + oz);
            if (loc.getWorld().getBlockAt(bx, by, bz).getType().isSolid()) return true;
        }
        return false;
    }

    /** Slipperiness bloku pod nogami: lod 0.98, slime 0.8, reszta 0.6 (vanilla). */
    private double slipperiness(Location loc) {
        Material m = loc.clone().subtract(0, 0.1, 0).getBlock().getType();
        String n = m.name();
        if (n.equals("ICE") || n.contains("PACKED_ICE") || n.contains("BLUE_ICE") || n.contains("FROSTED_ICE")) return 0.98;
        if (n.contains("SLIME")) return 0.8;
        return 0.6;
    }

    private boolean pomijaj(Player p) {
        // ELYTRA: w locie pomijamy; po zmianie elytry na napiersnik grace, by ped lotu nie byl speedem.
        if (p.isGliding()) { this.ostGlide.put(p, System.currentTimeMillis()); return true; }
        Long gl = this.ostGlide.get(p);
        if (gl != null && System.currentTimeMillis() - gl < GLIDE_GRACE_MS) return true;
        if (p.isFlying() || p.getAllowFlight()) return true;
        if (p.isInsideVehicle()) return true;
        if (p.isRiptiding()) return true;
        if (p.getNoDamageTicks() > 0) return true;
        if (p.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        if (p.isInWater() || p.isInLava()) return true;
        if (this.plugin.violations().podEventowka(this.plugin.data(p))) return true;
        for (org.bukkit.entity.Entity ent : p.getNearbyEntities(6.0, 6.0, 6.0)) {
            if (ent instanceof org.bukkit.entity.LivingEntity
                    && ((org.bukkit.entity.LivingEntity) ent).hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        }
        return false;
    }

    /** Czy pod nogami jest lod (sprint po lodzie jest szybszy - podnosimy prog speed). */
    private boolean naLodzie(Location loc) {
        for (double d = 0.02; d <= 1.0; d += 0.5) {
            Material m = loc.clone().subtract(0, d, 0).getBlock().getType();
            String n = m.name();
            if (n.equals("ICE") || n.contains("PACKED_ICE") || n.contains("BLUE_ICE") || n.contains("FROSTED_ICE")) return true;
        }
        return false;
    }
}
