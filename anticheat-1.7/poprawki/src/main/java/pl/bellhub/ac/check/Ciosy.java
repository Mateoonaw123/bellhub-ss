package pl.bellhub.ac.check;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.bellhub.ac.Vexorac;

/**
 * Ciosy, ktorych zwykla gra nie potrafi zadac: obrot na cel i z powrotem w jednym ticku (Aura), dwa cele naraz,
 * krytyk bez skoku (Criticals), krysztal, na ktory gracz nie patrzy (AutoCrystal), oraz paczki zatrzymanych
 * pakietow (Blink).
 */
public final class Ciosy implements Listener {
    /** Slad, ktory przestal rosnac, zostal z wczesniejszej walki: sam nie moze dalej zabierac ciosow. */
    private static final class Swiezy {
        private double poprzedni;
        private long ms = Long.MIN_VALUE / 2;

        boolean rosnie(double slad, long now) {
            if (slad > this.poprzedni) this.ms = now;
            this.poprzedni = slad;
            return now - this.ms < 3000L;
        }
    }

    private static final class Stan {
        final Swiezy obaSwiezy = new Swiezy(), trzymaSwiezy = new Swiezy(), prostoSwiezy = new Swiezy();
        long blokadaDo, blokadaAlert, celMs, aimMs, triggerMs, krokiMs, trzymaMs, pionMs, punktMs, przedMs, bezCiosuMs, obaMs, auraMs, razemMs;
        double razem, przed;
        int aimIle, triggerIle, auraIle;
        int cel = -1;
        CheckType blokadaTyp = CheckType.AIMLOCK;
        final ArrayDeque<Long> powroty = new ArrayDeque<Long>(), krytyki = new ArrayDeque<Long>(), sprinty = new ArrayDeque<Long>(), idealne = new ArrayDeque<Long>(), krysztaly = new ArrayDeque<Long>(), pajeczyny = new ArrayDeque<Long>();
    }

    private final Vexorac plugin;
    private final Zaufanie zaufanie;
    private final Map<UUID, Stan> stany = new HashMap<UUID, Stan>();

    private final Zasady zasady;

    public Ciosy(Vexorac plugin, Zaufanie zaufanie, Zasady zasady) {
        this.plugin = plugin;
        this.zasady = zasady;
        this.zaufanie = zaufanie;
    }

    private Stan stan(Player p) { return this.stany.computeIfAbsent(p.getUniqueId(), k -> new Stan()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) { this.zapomnij(e.getPlayer().getUniqueId()); }

    void zapomnij(UUID id) { this.stany.remove(id); }

    private static int slad(ArrayDeque<Long> q, long okno) {
        long t = System.currentTimeMillis();
        q.addLast(t);
        while (t - q.peekFirst() > okno) q.removeFirst();
        return q.size();
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCios(PrePlayerAttackEntityEvent e) {
        Player p = e.getPlayer();
        Entity cel = e.getAttacked();
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        final int nr = cel.getEntityId();
        Pakiety.Akcja a = str == null ? null : str.wez(Pakiety.Typ.ATAK, q -> q.encja == nr);
        boolean pomin = Bloki.pomijaj(p);
        if (pomin && this.plugin.nagranie(p) == null) return;
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        if (cel instanceof Player) { s.cel = nr; s.celMs = now; }
        if (pomin) return;      // nagrywanego i tak sledzimy, zeby w nagraniu bylo widac, na kogo celuje
        if (cel instanceof Player && str != null && str.celownik.cel != nr && this.punkt(p, s, str.celownik, this.przedCiosem(p, str, nr, now), now)) {
            e.setCancelled(true);
            return;
        }
        if (now < s.blokadaDo) {
            e.setCancelled(true);
            if (now - s.blokadaAlert > 500L) {
                s.blokadaAlert = now;
                this.plugin.violations().blokada(p, this.plugin.data(p), s.blokadaTyp, "ciosy zabrane jeszcze na " + (s.blokadaDo - now + 999L) / 1000L + " s za wcześniejsze wykrycie");
            }
            return;
        }
        if (str != null && str.wysypuje() && this.plugin.panelAktywny(CheckType.BLINK) && !this.plugin.kalibracja().testuje(p)) {
            e.setCancelled(true);
            this.plugin.violations().blokada(p, this.plugin.data(p), CheckType.BLINK, "bije pakietami, które wcześniej zatrzymał");
            return;
        }
        CheckType typ = null;
        String zle = null;
        if (a != null) {
            Pakiety.Klatka k = a.klatka;
            if (k.wieloruch()) {
                typ = k.obroty > 0 ? CheckType.AIMLOCK : CheckType.CRITICALS;
                zle = k.obroty > 0 ? "obraca się na cel i z powrotem w jednej chwili" : "udaje podskok, żeby każdy cios był krytykiem";
            } else if (k.koniec && k.atakiRozne >= this.plugin.konfigAC().auraCele) {
                typ = CheckType.MULTIAURA;
                zle = "bije " + pl.bellhub.ac.Slowa.ile(k.atakiRozne, "cel", "cele", "celów") + " naraz";
            } else if (k.koniec ? k.ciosPoSprincie : k.sprintWrocil) {
                typ = CheckType.AIMLOCK;
                zle = this.wokolCiosu(s, k, str, "sprint-przy-ciosie", p, "wyłącza i włącza sprint dokładnie w chwili ciosu");
            } else if (k.koniec ? k.ciosPoTarczy : k.tarczaWrocila) {
                typ = CheckType.AIMLOCK;
                zle = this.wokolCiosu(s, k, str, "tarcza-przy-ciosie", p, "opuszcza tarczę tylko na chwilę ciosu");
            } else if (k.slotWrocil) {
                typ = CheckType.WEAPONSWAP;
                zle = "wyciąga broń tylko na ułamek sekundy, żeby uderzyć";
            }
        }
        if (zle != null && !this.plugin.panelAktywny(typ)) zle = null;
        if (zle == null && cel instanceof EnderCrystal && this.plugin.panelAktywny(CheckType.CRYSTAL)) {
            typ = CheckType.CRYSTAL;
            zle = this.krysztal(p, s, a, cel);
        }
        int przezSiec = this.plugin.konfigAC().ciosyPrzezPajeczyne;
        if (zle == null && przezSiec > 0 && (cel instanceof Player || cel instanceof EnderCrystal) && this.plugin.panelAktywny(CheckType.WALLHIT) && Pajeczyna.zaslania(this.plugin, p, str, a, cel)) {
            typ = CheckType.WALLHIT;
            // cios jest zablokowany zawsze, od pierwszego razu; liczy sie dopiero powtorka
            zle = (slad(s.pajeczyny, 60000L) >= przezSiec ? "" : "?") + (cel instanceof Player ? "bije gracza przez pajęczynę" : "niszczy kryształ przez pajęczynę");
        }
        if (zle == null && this.zasady.odmow(p, a, "bije")) { e.setCancelled(true); return; }
        if (zle == null || this.test(p, typ, zle)) return;
        e.setCancelled(true);
        if (typ == CheckType.AIMLOCK && !zle.startsWith("?")) this.zablokuj(s, typ, (long) (this.plugin.konfigAC().skokBlokada * 1000.0));
        this.zglos(p, typ, zle);
    }

    /**
     * Aura robi cos dookola swojego ciosu w jednym ticku. Klient 1.21.2+ sam mowi, gdzie konczy sie tick, wiec jeden raz
     * wystarcza. U starszego "jedna chwila" to pakiety z tej samej milisekundy: cios blokujemy, a liczymy dopiero powtorke.
     */
    private String wokolCiosu(Stan s, Pakiety.Klatka k, Pakiety.Strumien str, String regula, Player p, String pw) {
        long lag = str.lagMs(System.currentTimeMillis());
        if (!k.koniec && (lag < 0L || lag >= 150L)) return null;
        if (!this.zaufanie.zle(regula, p.getUniqueId())) return null;
        int n = slad(s.sprinty, 60000L);
        return (k.koniec || n >= this.plugin.konfigAC().sprintIle ? "" : "?") + pw;
    }

    /** Krysztal stoi nieruchomo, wiec klient i serwer widza go w tym samym miejscu: celownik musi w niego trafiac. */
    private String krysztal(Player p, Stan s, Pakiety.Akcja a, Entity cel) {
        Location l = cel.getLocation();
        BoundingBox b = new BoundingBox(l.getX() - 1.0, l.getY(), l.getZ() - 1.0, l.getX() + 1.0, l.getY() + 2.0, l.getZ() + 1.0).expand(0.1);
        float yaw = p.getLocation().getYaw(), pitch = p.getLocation().getPitch();
        boolean po = a != null && a.obrotPo;
        Spojrzenie oko = a == null ? Spojrzenie.z(p, yaw, pitch, false, 0f, 0f) : Spojrzenie.z(p, a.yawPrzed, a.pitchPrzed, po, a.yawPo, a.pitchPo);
        Vector w = oko.wejscie(b, 8.0);
        UUID id = p.getUniqueId();
        if (w == null) {
            Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
            if (str != null && str.wTeleporcie(a) || !this.zaufanie.zle("wzrok-krysztal", id)) return null;
            boolean pewne = a != null && (a.klatka.koniec || po);
            if (!pewne && slad(s.krysztaly, 5000L) < 2) return "?niszczy kryształ, na który nie patrzy";
            return "niszczy kryształ, na który nie patrzy";
        }
        this.zaufanie.dobrze("wzrok-krysztal", id);
        double d = oko.odleglosc(w.getX(), w.getY(), w.getZ()), zasieg = Spojrzenie.zasiegCiosu(p);
        return d > zasieg + this.plugin.konfigAC().krysztalZapas ? String.format(Locale.US, "niszczy kryształ z %.1f kratki, to za daleko", d) : null;
    }

    // ==================================================================================
    //  CRITICALS
    // ==================================================================================

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onKrytyk(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !e.isCritical() || Bloki.pomijaj(p)) return;
        if (!this.plugin.panelAktywny(CheckType.CRITICALS) || !this.plugin.ruch().udawanySkok(p)) return;
        String pw = "zadaje krytyka bez skoku";
        if (this.test(p, CheckType.CRITICALS, pw)) return;
        e.setCancelled(true);
        this.zglos(p, CheckType.CRITICALS, slad(this.stan(p).krytyki, 30000L) >= 2 ? pw : "?" + pw);
    }

    // ==================================================================================
    //  CO TICK
    // ==================================================================================

    /** Celownik skoczyl na cel, uderzyl i wrocil. Czlowiek tak nie potrafi raz za razem. */
    void powrot(Player p, Pakiety.Akcja w) {
        if (Bloki.pomijaj(p) || !this.plugin.panelAktywny(CheckType.AIMLOCK)) return;
        Stan s = this.stan(p);
        String pw = String.format(Locale.US, "celownik przeskakuje na gracza tylko na chwilę ciosu (o %.0f stopni)", w.kat);
        if (w.idealnie) {
            // raz na sto walk moze sie to udac przypadkiem, wiec pierwszy raz tylko zabieramy ciosy
            if (slad(s.idealne, 60000L) < 2) pw = "?" + pw;
        } else {
            if (slad(s.powroty, 10000L) < this.plugin.konfigAC().skokIle && !w.szybko) return;
            s.powroty.clear();
        }
        if (this.test(p, CheckType.AIMLOCK, pw)) return;
        this.zablokuj(s, CheckType.AIMLOCK, (long) (this.plugin.konfigAC().skokBlokada * 1000.0));
        this.zglos(p, CheckType.AIMLOCK, pw);
    }

    private void zablokuj(Stan s, CheckType t, long ile) {
        long now = System.currentTimeMillis();
        s.blokadaDo = Math.max(s.blokadaDo, now + ile);
        s.blokadaAlert = now;
        s.blokadaTyp = t;
    }

    /** Miejsca graczy z ostatnich 64 tickow serwera: [tick, x, z, y, wysokosc]. */
    private final Map<Integer, double[][]> miejsca = new HashMap<Integer, double[][]>();
    private int miejscaTick = -1;

    private void zapiszMiejsca(int tick) {
        if (this.miejscaTick == tick) return;
        this.miejscaTick = tick;
        for (Player q : org.bukkit.Bukkit.getOnlinePlayers()) {
            Location l = q.getLocation();
            this.miejsca.computeIfAbsent(q.getEntityId(), k -> new double[64][])[tick & 63] = new double[]{tick, l.getX(), l.getZ(), l.getY(), q.getHeight()};
        }
        if (tick % 200 == 0) this.miejsca.values().removeIf(m -> m[tick & 63] == null || m[tick & 63][0] != tick);
    }

    /** Aim assist i TriggerBot: porownanie celownika i ciosow z tym, co gracz widzi, przez cala walke. */
    void celownik(Player p, Pakiety.Strumien str) {
        int tick = this.plugin.tickNow();
        this.zapiszMiejsca(tick);
        this.przymiarka(p, str, tick);
        Celownik c = str.celownik;
        Stan s = this.stany.get(p.getUniqueId());
        if (s == null || s.cel == -1 && c.cel == -1) return;
        if (s.cel != -1 && System.currentTimeMillis() - s.celMs > 5000L) s.cel = -1;
        c.zmienCel(s.cel);
        double[][] m = this.miejsca.get(s.cel);
        if (m == null) return;
        c.oko = p.getEyeHeight();
        c.zasieg = Spojrzenie.zasiegCiosu(p);
        c.spust.ladowanie(Spojrzenie.ladowanie(p));
        boolean licz = !Bloki.pomijaj(p) && !p.isGliding() && !p.isInsideVehicle() && !this.plugin.lagging();
        Nagranie n = this.plugin.nagranie(p);
        if (n != null) n.pisz('G', System.currentTimeMillis(), tick, s.cel, c.oko, c.zasieg, Spojrzenie.ladowanie(p), licz);
        c.licz(miejsce(m), licz);
        this.punkt(p, s, c, c.wezPunkt(), System.currentTimeMillis());
        if ((tick + p.getEntityId()) % 5 == 0) this.aura(p, s, str);
        if ((tick + p.getEntityId()) % 10 != 0) return;
        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        long now = System.currentTimeMillis();
        // kogo juz raz zlapalismy, temu przez 3 minuty wystarcza slabsze dowody
        double ile = now - Math.max(s.obaMs, Math.max(s.aimMs, s.triggerMs)) < 180000L ? 0.65 : 1.0;
        String pw = c.wyrok(kf.aimBlad, kf.aimPewnosc * ile);
        if (pw == null && this.obaNaraz(p, s, c, kf, now)) return;
        this.trigger(p, s, c.spust, ile);
        if (pw == null || !this.plugin.panelAktywny(CheckType.AIM) || this.test(p, CheckType.AIM, pw)) return;
        s.aimIle = now - s.aimMs < 180000L ? s.aimIle + 1 : 0;
        long naIle = naIle(kf.aimBlokada, kf.aimBlokada2, s.aimIle);
        s.aimMs = now;
        this.zlapany(p, s, CheckType.AIM, pw, ile, naIle, kf, now);
    }

    /**
     * Jedna i ta sama aura raz wyglada jak AimAssist, raz jak TriggerBot, a raz jak KillAura, zaleznie od tego, co akurat robi
     * przeciwnik. Osobno zaden licznik nie doszedlby do bana, dlatego dowody sie sumuja: pierwsze wykrycie ma swoja nazwe, a kazde
     * kolejne w ciagu 3 minut liczy sie jako KillAura. "Waga" to czesc pelnego dowodu (po wykryciu wystarczaja slabsze).
     */
    private void zlapany(Player p, Stan s, CheckType t, String pw, double waga, long naIle, pl.bellhub.ac.KonfigAC kf, long now) {
        if (kf.auraRazem > 0 && now - s.razemMs < 180000L && this.plugin.panelAktywny(CheckType.AIMLOCK)) {
            s.razem += waga;
            if (s.razem >= 0.999) {
                s.razem -= 1.0;
                t = CheckType.AIMLOCK;
            }
        } else s.razem = 0.0;
        s.razemMs = now;
        this.zablokuj(s, t, naIle);
        this.zglos(p, t, pw);
    }

    /** Aura z plynna kamera: obraca sie za celem bez ludzkiego opoznienia i bije co do ticku, gdy tylko moze. */
    private boolean obaNaraz(Player p, Stan s, Celownik c, pl.bellhub.ac.KonfigAC kf, long now) {
        double slad = c.obaNaraz(kf.auraSkok);
        boolean swiezy = s.obaSwiezy.rosnie(slad, now);
        if (slad < 0.75 * kf.auraPewnosc || !this.plugin.panelAktywny(CheckType.AIMLOCK)) return false;
        long ile = (long) (kf.skokBlokada * 1000.0);
        // najpierw tylko zabieramy ciosy, a do bana liczymy dopiero dwa razy mocniejszy slad (albo powtorke w ciagu 3 minut)
        boolean pewne = slad >= 2.0 * kf.auraPewnosc || slad >= kf.auraPewnosc && now - Math.max(s.obaMs, kf.auraRazem > 0 ? s.razemMs : 0L) < 180000L;
        if (!pewne && !swiezy) return false;
        if (!pewne && now < s.blokadaDo && s.blokadaTyp == CheckType.AIMLOCK) {
            if (now - s.celMs < 2000L) s.blokadaDo = Math.max(s.blokadaDo, now + ile);
            return true;
        }
        String pw = (pewne ? "" : "?") + "obraca się za graczem bez ludzkiego opóźnienia i bije co do ticku";
        if (this.test(p, CheckType.AIMLOCK, pw)) return true;
        if (pewne) {
            s.obaMs = now;
            c.policzOba();
            ile = Math.max(ile, this.kolejna(s, kf, now));
        }
        this.zablokuj(s, CheckType.AIMLOCK, ile);
        this.zglos(p, CheckType.AIMLOCK, pw);
        return true;
    }

    /** Na ile zabrac ciosy po policzonym wykryciu aury: kto po nim gra na niej dalej, traci je za kazdym razem na dluzej. */
    private long kolejna(Stan s, pl.bellhub.ac.KonfigAC kf, long now) {
        s.auraIle = now - s.auraMs < 180000L ? s.auraIle + 1 : 0;
        s.auraMs = s.razemMs = now;
        return naIle(kf.triggerBlokada, kf.triggerBlokada2, s.auraIle);
    }

    /** Te cheaty nie daja bana, wiec kto po wykryciu gra na nich dalej, za kazdym razem traci ciosy na dluzej (najwyzej 3x druga blokada). */
    private static long naIle(double pierwsza, double kolejna, int ktora) {
        return (long) (1000.0 * (ktora <= 0 ? pierwsza : kolejna * Math.min(3, ktora)));
    }

    private boolean prosta(Pakiety.Strumien str, int ile) {
        int[] w = str.celownik.plynie.wynik();
        return w[0] >= ile && w[0] * 3 >= w[1];
    }

    /** Aura z plynnym celownikiem (tryb Track): trzyma sie ciala, ktore przeskakuje, albo gracz idzie gdzie indziej, niz patrzy. */
    private void aura(Player p, Stan s, Pakiety.Strumien str) {
        if (!this.plugin.panelAktywny(CheckType.AIMLOCK) || Bloki.pomijaj(p) || p.isGliding() || p.isInsideVehicle()) return;
        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        long now = System.currentTimeMillis(), ile = (long) (kf.skokBlokada * 1000.0);
        // cheat dalej wlaczony: ciosy zostaja zablokowane, a do bana liczy sie to najwyzej raz na jedna blokade
        boolean trwa = now < s.blokadaDo && s.blokadaTyp == CheckType.AIMLOCK;
        if (this.pion(p, s, str.celownik, kf, now, ile)) return;
        String pw = null;
        // po potwierdzonym wykryciu przez minute wystarcza slabszy slad, zeby ciosy zostaly zablokowane
        boolean trzyma = s.trzymaSwiezy.rosnie(str.celownik.trzyma.nowych(), now), prosto = s.prostoSwiezy.rosnie(str.celownik.plynie.wynik()[0], now);
        double dryf = str.celownik.wyrokTrzymania(now - s.trzymaMs < 60000L ? kf.auraDryf * 1.35 : kf.auraDryf, 15);
        if (dryf >= 0.0 && trzyma) {
            // po pierwszych 15 probach tylko zabieramy ciosy, a liczymy dopiero, gdy potwierdzi to drugie tyle
            boolean pewne = str.celownik.trzyma.nowych() >= 30 && str.celownik.wyrokTrzymania(kf.auraDryf, 30) >= 0.0;
            if (!pewne && trwa) {
                if (now - s.celMs < 2000L) s.blokadaDo = Math.max(s.blokadaDo, now + ile);
                return;
            }
            pw = String.format(Locale.US, "%scelownik przyklejony do jednego punktu na graczu (rusza się o %.0f cm, u człowieka 20 i więcej)", pewne ? "" : "?", Math.max(1.0, dryf));
            if (pewne) {
                str.celownik.trzyma.policz();
                s.trzymaMs = now;
            }
        } else if (prosto && this.prosta(str, kf.auraProste)) {
            boolean pewne = this.prosta(str, 2 * kf.auraProste);
            if (!pewne && trwa) {
                if (now - s.celMs < 2000L) s.blokadaDo = Math.max(s.blokadaDo, now + ile);
                return;
            }
            int[] w = str.celownik.plynie.wynik();
            pw = (pewne ? "" : "?") + "celownik sunie po graczu idealnie prosto, bez drgań ręki (" + w[0] + " pkt)";
            if (pewne) str.celownik.plynie.policz();
        } else if (s.cel != -1) {
            int kroki = str.krok.wyrok(kf.krokIle, now);
            if (kroki > 0 && trwa && now - s.krokiMs < ile) {
                s.blokadaDo = now + ile;
                return;
            }
            if (kroki > 0 && this.zaufanie.zle("krok-w-bok", p.getUniqueId())) pw = "patrzy w jedną stronę, a idzie w drugą (ukryty celownik aury, " + kroki + " kroków)";
        }
        if (pw == null || this.test(p, CheckType.AIMLOCK, pw)) return;
        s.krokiMs = now;
        if (!pw.startsWith("?")) ile = Math.max(ile, this.kolejna(s, kf, now));
        this.zablokuj(s, CheckType.AIMLOCK, ile);
        this.zglos(p, CheckType.AIMLOCK, pw);
    }

    /** Aura celuje w gracza, zanim go uderzy, wiec juz przy pierwszym ciosie widac, czy kamera szla za wyliczonym punktem. */
    private double przedCiosem(Player p, Pakiety.Strumien str, int nr, long now) {
        double[][] m = this.miejsca.get(nr);
        if (m == null || p.isGliding() || p.isInsideVehicle() || this.plugin.lagging()) return 0.0;
        Stan s = this.stan(p);
        double wczesniej = str.przymiarka.cel == nr && now - s.przedMs < 1500L ? s.przed : 0.0;
        return Math.max(wczesniej, str.celownik.przedCiosem(miejsce(m), this.miejscaTick, now, (int) Math.round(Math.max(0, p.getPing()) / 50.0), p.getEyeHeight()));
    }

    private static Celownik.Miejsce miejsce(double[][] m) {
        return t -> m[t & 63] != null && m[t & 63][0] == t ? java.util.Arrays.copyOfRange(m[t & 63], 1, 5) : null;
    }

    /** Zanim padnie pierwszy cios, sledzimy tego gracza, na ktorego ten patrzy z bliska. */
    private void przymiarka(Player p, Pakiety.Strumien str, int tick) {
        Celownik c = str.przymiarka;
        if ((tick + p.getEntityId()) % 5 == 0) {
            int kto = -1;
            if ((this.plugin.panelAktywny(CheckType.AIMLOCK) || this.plugin.panelAktywny(CheckType.AIM)) && !Bloki.pomijaj(p) && !p.isGliding() && !p.isInsideVehicle()) {
                Location l = p.getLocation();
                double naj = 45.0;
                for (Player q : p.getWorld().getPlayers()) {
                    if (q == p || q.getEntityId() == str.celownik.cel) continue;
                    Location w = q.getLocation();
                    double dx = w.getX() - l.getX(), dz = w.getZ() - l.getZ(), dy = w.getY() - l.getY();
                    if (dx * dx + dz * dz > 42.0 || Math.abs(dy) > 5.0) continue;
                    double kat = Math.abs(Sledzenie.wrap(l.getYaw() - Celownik.kat(w.getX(), w.getZ(), l.getX(), l.getZ()))) - (q.getEntityId() == c.cel ? 15.0 : 0.0);
                    if (kat < naj) { naj = kat; kto = q.getEntityId(); }
                }
            }
            if (kto != c.cel) this.stan(p).przed = 0.0;
            c.zmienCel(kto);
        }
        double[][] m = c.cel == -1 ? null : this.miejsca.get(c.cel);
        if (m == null) return;
        c.oko = p.getEyeHeight();
        c.licz(miejsce(m), !Bloki.pomijaj(p) && !p.isGliding() && !p.isInsideVehicle() && !this.plugin.lagging());
        double d = c.wezPunkt();
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        if (d < 5.0) return;
        if (d >= s.przed || now - s.przedMs >= 1500L) {
            s.przed = d;
            s.przedMs = now;
        }
        this.bezCiosu(p, s, c, d, now);
    }

    /** Aim assist u kogos, kto tylko chodzi: kamera co do kroku myszy idzie za punktem na graczu, chociaz nikt nikogo nie bije. */
    private void bezCiosu(Player p, Stan s, Celownik c, double dowod, long now) {
        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        if (dowod < kf.aimBezCiosow || now - s.bezCiosuMs < 1500L || !this.plugin.panelAktywny(CheckType.AIM) || Pakiety.geyser(p)) return;
        String pw = "celownik sam idzie za graczem co do kroku myszy (jeszcze przed ciosem)";
        s.bezCiosuMs = now;
        c.punkt.policz();
        if (this.test(p, CheckType.AIM, pw)) return;
        s.aimIle = now - s.aimMs < 180000L ? s.aimIle + 1 : 0;
        s.aimMs = s.punktMs = now;
        this.zablokuj(s, CheckType.AIM, naIle(kf.aimBlokada, kf.aimBlokada2, s.aimIle));
        this.zglos(p, CheckType.AIM, pw);
    }

    /**
     * Celownik co do kroku myszy idzie za punktem, ktory da sie wyliczyc ze wzoru (check/Punkt). Najlepsi udawani ludzie
     * dochodza w godzinach walki do dowodu 8.5, aura z nagrania ma 15 juz przed pierwszym ciosem.
     */
    private boolean punkt(Player p, Stan s, Celownik c, double dowod, long now) {
        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        // po pewnym wykryciu przez 3 minuty wystarcza dowod, do jakiego nie dochodza nawet najlepsi udawani ludzie
        double prog = (now - s.punktMs < 180000L ? 0.6 : 1.0) * kf.auraPunkt;
        if (dowod < Math.min(prog, 0.7 * kf.auraPunkt) || !this.plugin.panelAktywny(CheckType.AIMLOCK) || Bloki.pomijaj(p) || Pakiety.geyser(p)) return false;
        long ile = (long) (kf.skokBlokada * 1000.0);
        boolean pewne = dowod >= prog && now - s.punktMs >= 1000L;
        if (!pewne && now < s.blokadaDo && s.blokadaTyp == CheckType.AIMLOCK) {
            if (now - s.celMs < 2000L) s.blokadaDo = Math.max(s.blokadaDo, now + ile);
            return true;
        }
        String pw = (pewne ? "" : "?") + "celownik co do kroku myszy idzie za punktem wyliczonym na ciele gracza";
        if (this.test(p, CheckType.AIMLOCK, pw)) return true;
        if (pewne) {
            c.punkt.policz();
            s.punktMs = now;
            ile = Math.max(ile, this.kolejna(s, kf, now));
        }
        this.zablokuj(s, CheckType.AIMLOCK, ile);
        this.zglos(p, CheckType.AIMLOCK, pw);
        return true;
    }

    /** Aura, ktora osobno celuje w pionie i w poziomie: kamera szybko jezdzi w gore i w dol, a w bok ani drgnie. */
    private boolean pion(Player p, Stan s, Celownik c, pl.bellhub.ac.KonfigAC kf, long now, long ile) {
        int punkty = Pakiety.geyser(p) ? 0 : c.pion.ile(now);
        if (punkty == 0 || now - s.pionMs < 1000L) return false;
        // pojedynczy taki ruch nic nie znaczy: czlowiekowi tez sie zdarza. Po wykryciu przez 3 minuty liczy sie juz kazdy
        if (punkty < kf.auraPion && now - s.pionMs >= 180000L) return false;
        String pw = "celownik jeździ szybko w pionie, a w poziomie nie drgnie ani o krok myszy";
        if (this.test(p, CheckType.AIMLOCK, pw)) return true;
        c.pion.policz();
        s.pionMs = now;
        this.zablokuj(s, CheckType.AIMLOCK, Math.max(ile, this.kolejna(s, kf, now)));
        this.zglos(p, CheckType.AIMLOCK, pw);
        return true;
    }

    /** Przy kazdym ticku: predkosc gracza do liczenia krokow i to, czy w poblizu jest kogo bic. */
    void krok(Player p, Pakiety.Strumien str) {
        org.bukkit.attribute.AttributeInstance a = p.getAttribute(org.bukkit.attribute.Attribute.MOVEMENT_SPEED);
        str.krok.predkosc = a == null || p.isInsideVehicle() || p.isGliding() || Pakiety.geyser(p) ? 0.0 : a.getValue();
        if ((this.plugin.tickNow() + p.getEntityId()) % 10 != 0) return;
        Location l = p.getLocation();
        boolean sam = true;
        for (Player q : p.getWorld().getPlayers()) sam &= q == p || q.getLocation().distanceSquared(l) > 144.0;
        str.krok.sam = sam;
        if (this.plugin.debugging(p)) this.plugin.debug(p, "[kroki] " + str.krok.stan());
    }

    /** TriggerBot: ciosy padaja za kazdym razem dokladnie wtedy, gdy staja sie mozliwe. */
    private void trigger(Player p, Stan s, Celownik.Zegarek spust, double ile) {
        if (!this.plugin.panelAktywny(CheckType.TRIGGERBOT)) return;
        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        String pw = spust.wyrok(kf.triggerPewnosc * ile);
        if (pw == null || this.test(p, CheckType.TRIGGERBOT, pw)) return;
        long now = System.currentTimeMillis();
        s.triggerIle = now - s.triggerMs < 180000L ? s.triggerIle + 1 : 0;
        s.triggerMs = now;
        this.zlapany(p, s, CheckType.TRIGGERBOT, pw, ile, naIle(kf.triggerBlokada, kf.triggerBlokada2, s.triggerIle), kf, now);
    }

    private boolean test(Player p, CheckType t, String pw) {
        if (!this.plugin.kalibracja().testuje(p)) return false;
        this.plugin.debug(p, "<aqua>[test]</aqua> " + t.nazwaAlert() + ": " + pw);
        return true;
    }

    private void zglos(Player p, CheckType t, String pw) {
        if (pw.startsWith("?")) this.plugin.violations().blokada(p, this.plugin.data(p), t, pw.substring(1));
        else this.plugin.violations().alertRuchBan(p, this.plugin.data(p), t, pw);
    }
}
