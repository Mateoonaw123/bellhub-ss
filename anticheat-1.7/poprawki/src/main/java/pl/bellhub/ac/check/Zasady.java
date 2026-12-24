package pl.bellhub.ac.check;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import pl.bellhub.ac.Vexorac;

/**
 * Zasady samej gry, ktorych nie da sie zlamac bez cheata: niemozliwe pakiety (BadPackets, Crash), cios albo blok
 * wyslany po ruchu (PacketOrder), uderzenie bez machniecia reka (NoSwing), sprint do tylu albo na glodniaka (Sprint)
 * i lodka, ktora nie spada (BoatFly).
 */
public final class Zasady implements Listener {
    private static final class Stan {
        final Map<String, ArrayDeque<Long>> slady = new HashMap<String, ArrayDeque<Long>>();
        int sprintTicki, ukrytyTicki;
        Location sprintOd, ukrytyOd;    // gdzie byl, zanim zaczal tak biec: tam wraca
        long najedzonyOst = System.currentTimeMillis();
        // lodka
        UUID lodka;
        double lodkaOd;                 // wysokosc na poczatku lotu
        int lodkaTicki;
        long babelkiOst;
        // predkosc wierzchowca albo lodki
        UUID jazda;
        double jx, jz, jmax;            // gdzie byl tick temu i jak szybko najwyzej moze teraz jechac
        final ArrayDeque<double[]> droga = new ArrayDeque<double[]>();     // {x, y, z, przejechane, najwyzej} z ostatniej sekundy
        long rzutyDo;                   // do kiedy nie moze rzucac

        int slad(String co, long okno) {
            long t = System.currentTimeMillis();
            ArrayDeque<Long> q = this.slady.computeIfAbsent(co, k -> new ArrayDeque<Long>());
            q.addLast(t);
            while (t - q.peekFirst() > okno) q.removeFirst();
            return q.size();
        }
    }

    /** Dopoki klient nie pokazal tyle razy, ze robi to jak zwykla gra, nie blokujemy go: moze jego wersja robi inaczej. */
    private static final int DOWOD = 5;
    private static final long OKNO = 60000L;

    private final Vexorac plugin;
    private final Zaufanie zaufanie;
    private final Map<UUID, Stan> stany = new HashMap<UUID, Stan>();

    public Zasady(Vexorac plugin, Zaufanie zaufanie) {
        this.plugin = plugin;
        this.zaufanie = zaufanie;
    }

    private Stan stan(Player p) { return this.stany.computeIfAbsent(p.getUniqueId(), k -> new Stan()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) { this.zapomnij(e.getPlayer().getUniqueId()); }

    void zapomnij(UUID id) { this.stany.remove(id); }

    // ==================================================================================
    //  CO TICK
    // ==================================================================================

    void tick(Player p, Pakiety.Strumien str) {
        long now = System.currentTimeMillis();
        Protokol r = str.protokol;
        GameMode g = p.getGameMode();
        boolean wolny = Vexorac.bypass(p) || Pakiety.bedrock(p) || Pakiety.geyser(p), kreatywny = g == GameMode.CREATIVE || g == GameMode.SPECTATOR;
        r.ping = Math.min(3000, this.plugin.ping(p));
        if (p.getAllowFlight() || kreatywny || p.isDead()) r.wolnoLatacOst = now;
        if (kreatywny) r.kreatywnyOst = now;
        if (p.isInsideVehicle()) r.pojazdOst = now;
        r.pulpit = p.getOpenInventory().getType() == InventoryType.LECTERN;
        r.wlaczony = !wolny && !kreatywny && this.plugin.panelAktywny(CheckType.BADPACKETS);
        r.crash = !wolny && this.plugin.panelAktywny(CheckType.PACKETSPAM);
        for (Protokol.Zly z; (z = str.zle.poll()) != null; ) this.niemozliwy(p, z);
        this.nieswoj(p, str);
        this.sprint(p, str, now);
        this.lodka(p, str, now);
        this.jazda(p, str, now);
    }

    private void niemozliwy(Player p, Protokol.Zly z) {
        if (!this.plugin.panelAktywny(z.typ) || !this.zaufanie.zle("pakiet-" + z.regula, p.getUniqueId())) return;
        int ile = this.stan(p).slad(z.regula, OKNO), od = this.plugin.konfigAC().badIle;
        // te trzy sa nieszkodliwe, wiec jeden dziwny pakiet z jakiegos moda nic jeszcze nie znaczy
        boolean ciche = z.regula.startsWith("ten-sam") || z.regula.equals("sprint") || z.regula.equals("pelne-kolo");
        if (ciche && ile < od + 1) return;
        this.zglos(p, z.typ, ile >= od ? z.powod : "?" + z.powod);
    }

    // ==================================================================================
    //  KOLEJNOSC I MACHANIE REKA (pytaja o to Bloki i Ciosy)
    // ==================================================================================

    /** @return true = ta czynnosc ma nie dojsc do skutku (alert juz poszedl) */
    boolean odmow(Player p, Pakiety.Akcja a, String czynnosc) {
        if (a == null || Bloki.pomijaj(p)) return false;
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        if (str == null) return false;
        String zajety = this.zajety(p, a, str);
        if (zajety != null && this.plugin.panelAktywny(CheckType.MULTITASK) && this.zaufanie.zle(a.wOknie ? "akcja-w-oknie" : "akcja-w-jedzeniu", p.getUniqueId())) {
            return this.odmow(p, CheckType.MULTITASK, "zajety", 3, czynnosc + zajety);
        }
        if (!str.prawdziweTicki() || str.wTeleporcie(a)) return false;
        if (a.poRuchu && str.dobraKolejnosc >= DOWOD && this.plugin.panelAktywny(CheckType.PACKETORDER) && this.zaufanie.zle("kolejnosc", p.getUniqueId())) {
            return this.odmow(p, CheckType.PACKETORDER, "kolejnosc", this.plugin.konfigAC().kolejnoscIle, czynnosc + " już po wysłaniu ruchu, a zwykła gra robi to przed nim");
        }
        Pakiety.Klatka k = a.klatka;
        boolean uderza = a.typ == Pakiety.Typ.ATAK || a.typ == Pakiety.Typ.KOP_START;
        if (uderza && k.koniec && !k.teleport && k.machniecia == 0 && str.dobreMachniecia >= DOWOD
                && this.plugin.panelAktywny(CheckType.NOSWING) && this.zaufanie.zle("machanie", p.getUniqueId())) {
            return this.odmow(p, CheckType.NOSWING, "machanie", this.plugin.konfigAC().machanieIle, czynnosc + " bez machnięcia ręką");
        }
        return false;
    }

    /**
     * Zwykla gra nie bije, nie kopie i nie klika blokow, gdy ma otwarte okno albo gdy gracz je, pije lub trzyma tarcze.
     * Serwer dowiaduje sie o jedzeniu od klienta, wiec omijamy tylko sam poczatek i sam koniec.
     */
    private String zajety(Player p, Pakiety.Akcja a, Pakiety.Strumien str) {
        if (a.wOknie) return " z otwartym ekwipunkiem";
        if (a.typ == Pakiety.Typ.BLOK || !p.isHandRaised()) return null;
        long lag = str.lagMs(System.currentTimeMillis());
        if (lag < 0L || lag >= 150L || p.getActiveItemUsedTime() * 50L < this.plugin.ping(p) + 200L || p.getActiveItemRemainingTime() < 5) return null;
        String co = p.getActiveItem().getType().name();
        return co.contains("SPEAR") ? null : co.equals("SHIELD") ? " zza podniesionej tarczy" : ", jedząc, pijąc albo celując z łuku";
    }

    private boolean odmow(Player p, CheckType t, String regula, int od, String pw) {
        int ile = this.stan(p).slad(regula, OKNO);
        if (this.test(p, t, pw)) return false;
        this.zglos(p, t, ile >= od ? pw : "?" + pw);
        return true;
    }

    /**
     * Klient, ktory od wejscia ANI RAZU nie zrobil tego jak zwykla gra. Moze to cheat wlaczony od poczatku, a moze
     * nieznana wersja gry, wiec nic mu nie zabieramy: administrator tylko widzi alert.
     */
    private void nieswoj(Player p, Pakiety.Strumien str) {
        if (str.dobraKolejnosc == 0 && str.zlaKolejnosc >= 20) {
            str.zlaKolejnosc = 0;
            this.podejrzany(p, CheckType.PACKETORDER, "od wejścia na serwer bije i stawia dopiero po wysłaniu ruchu");
        }
        if (str.dobreMachniecia == 0 && str.zleMachniecia >= 20) {
            str.zleMachniecia = 0;
            this.podejrzany(p, CheckType.NOSWING, "od wejścia na serwer ani razu nie machnął ręką przy uderzeniu");
        }
    }

    /** FastUse: rzuca butelkami, sniezkami albo miksturami szybciej, niz da sie klikac. Po wykryciu przez chwile nie rzuci nic. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onRzut(org.bukkit.event.player.PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!e.getAction().isRightClick() || e.getItem() == null || !rzucane(e.getItem().getType()) || !this.plugin.panelAktywny(CheckType.FASTUSE)
                || Bloki.pomijaj(p)) return;
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        int max = this.plugin.konfigAC().rzutyNaSekunde;
        if (now >= s.rzutyDo) {
            if (s.slad("rzut", 1000L) <= max) return;
            // po lagu kilka sekund klikania przychodzi naraz
            Pakiety.Strumien str = this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
            long lag = str == null ? -1L : str.lagMs(now);
            s.slady.remove("rzut");
            if (lag < 0L || lag >= 150L || this.plugin.lagging()) return;
            String pw = "rzuca częściej niż " + max + " razy na sekundę";
            if (this.test(p, CheckType.FASTUSE, pw)) return;
            s.rzutyDo = now + 2000L;
            this.zglos(p, CheckType.FASTUSE, pw);
        }
        e.setCancelled(true);
    }

    private static boolean rzucane(Material m) {
        return switch (m) {
            case EXPERIENCE_BOTTLE, SNOWBALL, EGG, SPLASH_POTION, LINGERING_POTION -> true;
            default -> m.name().endsWith("_EGG") && !m.name().endsWith("SPAWN_EGG") && m != Material.TURTLE_EGG && m != Material.DRAGON_EGG && m != Material.SNIFFER_EGG;
        };
    }

    private void podejrzany(Player p, CheckType t, String pw) {
        if (Bloki.pomijaj(p) || !this.plugin.panelAktywny(t) || this.test(p, t, pw)) return;
        this.plugin.violations().blokada(p, this.plugin.data(p), t, pw);
    }

    // ==================================================================================
    //  SPRINT
    // ==================================================================================

    /** Sprint dziala tylko do przodu i tylko z najedzeniem powyzej 3 udek; gra sama go wtedy wylacza w tym samym ticku. */
    private void sprint(Player p, Pakiety.Strumien str, long now) {
        Stan s = this.stan(p);
        if (p.getFoodLevel() > 6) s.najedzonyOst = now;
        long lag = str.lagMs(now);
        this.ukryty(p, s, str, now, lag);
        if (!p.isSprinting() || !this.plugin.panelAktywny(CheckType.SPRINT) || Bloki.pomijaj(p) || !str.prawdziweTicki() || lag < 0L || lag >= 150L
                || p.isInWater() || p.isInLava() || p.isSwimming() || p.isGliding() || p.isRiptiding() || p.getAllowFlight() || this.plugin.lagging()) {
            s.sprintTicki = 0;
            return;
        }
        String pw = null;
        if (now - s.najedzonyOst > 1000L + 2L * this.plugin.ping(p)) pw = "biegnie sprintem, choć jest na to za głodny";
        else if (!doPrzodu(p)) pw = "biegnie sprintem bokiem albo tyłem (OmniSprint)";
        if (pw == null) { s.sprintTicki = 0; return; }
        if (++s.sprintTicki == 1) s.sprintOd = p.getLocation();
        if (s.sprintTicki < this.plugin.konfigAC().sprintTicki) return;
        s.sprintTicki = 0;
        if (this.test(p, CheckType.SPRINT, pw)) return;
        p.setSprinting(false);
        this.cofnij(p, pw, s.sprintOd);
    }

    /**
     * Biegnie z predkoscia sprintu, a serwerowi mowi, ze idzie. Zwykla gra po wylaczeniu sprintu zwalnia w 3 ticki,
     * a gdy serwer sam go wylaczy (cios, nasze wykrycie), klient biegnie dalej i nic o tym nie pisze. Dlatego liczy sie
     * to, co klient sam ostatnio powiedzial, a nie to, co mysli serwer.
     */
    private void ukryty(Player p, Stan s, Pakiety.Strumien str, long now, long lag) {
        org.bukkit.attribute.AttributeInstance a = p.getAttribute(org.bukkit.attribute.Attribute.MOVEMENT_SPEED);
        if (p.isSprinting() || str.protokol.mowiSprint() || a == null || !this.plugin.panelAktywny(CheckType.SPRINT) || Bloki.pomijaj(p) || lag < 0L || lag >= 150L
                || p.isGliding() || p.getAllowFlight() || this.plugin.lagging() || this.plugin.ruch().predkoscBiegu(p) <= CHOD * 1.13 * a.getValue()) {
            s.ukrytyTicki = 0;
            return;
        }
        if (++s.ukrytyTicki == 1) s.ukrytyOd = p.getLocation();
        if (s.ukrytyTicki < this.plugin.konfigAC().sprintTicki + this.plugin.ping(p) / 25) return;
        s.ukrytyTicki = 0;
        String pw = "biegnie tak szybko jak sprintem, a udaje, że idzie";
        if (this.test(p, CheckType.SPRINT, pw)) return;
        this.cofnij(p, pw, s.ukrytyOd);
    }

    private void cofnij(Player p, String pw, Location dokad) {
        boolean tu = dokad != null && dokad.getWorld() == p.getWorld();
        this.plugin.ruch().cofnijZa(p, CheckType.SPRINT, pw, true, tu ? dokad.getX() : Double.NaN, tu ? dokad.getY() : 0.0, tu ? dokad.getZ() : 0.0);
    }

    /** Ustalona predkosc chodzenia (kratki na tick) na jednostke atrybutu szybkosci: 0.98 / (1 - 0.6 * 0.91). */
    private static final double CHOD = 0.98 / (1.0 - 0.6 * 0.91);

    private static boolean doPrzodu(Player p) {
        try {
            Input i = p.getCurrentInput();
            return i.isForward() && !i.isBackward();
        } catch (Throwable stareApi) {
            return true;
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSprint(org.bukkit.event.player.PlayerToggleSprintEvent e) {
        Player p = e.getPlayer();
        if (!e.isSprinting() || !this.plugin.panelAktywny(CheckType.SPRINT) || Bloki.pomijaj(p) || p.getAllowFlight()) return;
        org.bukkit.potion.PotionEffect slepota = p.getPotionEffect(PotionEffectType.BLINDNESS);
        // gracz musial juz wiedziec, ze jest oslepiony: efekt trwa dluzej niz droga pakietu
        if (slepota == null) { this.stan(p).slady.remove("slepota"); return; }
        Stan s = this.stan(p);
        if (s.slad("slepota", 5000L) < 3) return;
        String pw = "włącza sprint, choć jest oślepiony";
        if (this.test(p, CheckType.SPRINT, pw)) return;
        e.setCancelled(true);
        this.zglos(p, CheckType.SPRINT, "?" + pw);
    }

    // ==================================================================================
    //  LODKA
    // ==================================================================================

    /** Lodka w powietrzu spada coraz szybciej (po sekundzie jest 8 kratek nizej). Ta, ktora wisi albo leci w gore, to BoatFly. */
    private void lodka(Player p, Pakiety.Strumien str, long now) {
        if (!(p.getVehicle() instanceof Boat v) || v.getPassengers().isEmpty() || v.getPassengers().get(0) != p) {
            Stan s = this.stany.get(p.getUniqueId());
            if (s != null) s.lodka = null;
            return;
        }
        Stan s = this.stan(p);
        double y = v.getLocation().getY();
        int oparcie = oparcie(v);
        if (oparcie == 2) s.babelkiOst = now;
        long lag = str.lagMs(now);
        if (!v.getUniqueId().equals(s.lodka) || oparcie > 0 || lag < 0L || lag >= 150L || now - s.babelkiOst < 5000L || !v.hasGravity()
                || !this.plugin.panelAktywny(CheckType.BOATFLY) || Vexorac.bypass(p) || p.getGameMode() == GameMode.CREATIVE || this.plugin.lagging()) {
            s.lodka = v.getUniqueId();
            s.lodkaOd = y;
            s.lodkaTicki = 0;
            return;
        }
        int ile = this.plugin.konfigAC().lodkaTicki;
        if (++s.lodkaTicki < ile) return;
        // z zapasem: polowa drogi, ktora lodka przeleci, spadajac przez tyle tickow ze stania
        double spadla = s.lodkaOd - y, powinna = 0.02 * ile * ile * 0.5;
        s.lodkaOd = y;
        s.lodkaTicki = 0;
        if (spadla >= powinna) return;
        String pw = String.format(java.util.Locale.US, "łódka wisi w powietrzu (przez %.1f s spadła tylko o %.1f kratki)", ile / 20.0, Math.max(0.0, spadla));
        if (this.test(p, CheckType.BOATFLY, pw)) return;
        p.leaveVehicle();
        v.setVelocity(new org.bukkit.util.Vector(0.0, -0.4, 0.0));
        this.zglos(p, CheckType.BOATFLY, pw);
    }

    /**
     * Lodka i wierzchowiec: rozped z poprzedniego ticku slabnie o tarcie, a wioslo albo nogi dokladaja tylko tyle, ile w grze.
     * Porownujemy cala sekunde naraz, bo pakiety z ruchem pojazdu nie przychodza rowno co tick serwera.
     */
    private void jazda(Player p, Pakiety.Strumien str, long now) {
        Entity v = p.getVehicle();
        boolean lodka = v instanceof Boat, zwierze = v instanceof org.bukkit.entity.LivingEntity && !(v instanceof org.bukkit.entity.Camel);
        Stan s = this.stany.get(p.getUniqueId());
        if (v == null || !lodka && !zwierze || v.getPassengers().isEmpty() || v.getPassengers().get(0) != p) {
            if (s != null && s.jazda != null) { s.jazda = null; s.droga.clear(); }
            return;
        }
        s = this.stan(p);
        Location l = v.getLocation();
        CheckType typ = lodka ? CheckType.BOATFLY : CheckType.SPEED;
        long lag = str.lagMs(now, 1200L);        // starsza przerwa nie miesci sie juz w tej sekundzie, ktora liczymy
        double krok = Math.hypot(l.getX() - s.jx, l.getZ() - s.jz);
        double[] fizyka = lodka ? lodkaFizyka(v, l) : zwierzeFizyka((org.bukkit.entity.LivingEntity) v, l);
        s.jx = l.getX(); s.jz = l.getZ();
        if (!v.getUniqueId().equals(s.jazda) || lag < 0L || lag >= 150L || krok > 30.0 || !this.plugin.panelAktywny(typ) || Vexorac.bypass(p)
                || p.getGameMode() == GameMode.CREATIVE || this.plugin.lagging()) {
            s.jazda = v.getUniqueId();
            s.droga.clear();
            s.jmax = Math.max(fizyka[1] / (1.0 - fizyka[0]), fizyka[2]);       // nie wiemy, jak bardzo byl juz rozpedzony
            return;
        }
        s.jmax = Math.max(s.jmax * fizyka[0] + fizyka[1], fizyka[2]);
        s.droga.addLast(new double[]{l.getX(), l.getY(), l.getZ(), krok, s.jmax});
        if (s.droga.size() < 20) return;
        double jest = 0.0, wolno = 0.0, naj = 0.0;
        for (double[] d : s.droga) { jest += d[3]; wolno += d[4]; naj = Math.max(naj, d[4]); }
        double[] stad = s.droga.removeFirst();
        wolno = wolno * this.plugin.konfigAC().jazdaZapas + 3.0 * naj + 1.0;
        if (jest <= wolno) return;
        String pw = String.format(java.util.Locale.US, lodka ? "łódka płynie %.1f kratki/s (gra pozwala na %.1f)" : "wierzchowiec biegnie %.1f kratki/s (gra pozwala na %.1f)", jest, wolno);
        s.droga.clear();
        if (this.test(p, typ, pw)) return;
        p.leaveVehicle();
        v.setVelocity(new org.bukkit.util.Vector(0.0, 0.0, 0.0));
        Location skad = new Location(l.getWorld(), stad[0], stad[1], stad[2], l.getYaw(), l.getPitch());
        v.teleport(skad);
        skad.setYaw(p.getLocation().getYaw());
        skad.setPitch(p.getLocation().getPitch());
        p.teleport(skad);
        this.zglos(p, typ, pw);
    }

    /** {ile rozpedu zostaje, ile dochodzi w ticku, najmniej ile wolno}. Lodka: wioslo 0.04 (reszta to prad), woda i powietrze zostawiaja 90%, lod do 98.9%. */
    private static double[] lodkaFizyka(Entity v, Location l) {
        double pol = v.getWidth() / 2.0 + 0.3;
        return new double[]{Math.max(0.9, Geo.sliskosc(l.getWorld(), l.getX(), l.getY() + 0.3, l.getZ(), pol)), 0.055, 0.5};
    }

    /** Kon i reszta zwierzat: predkosc z atrybutu, na ziemi zostaje 55% rozpedu, w powietrzu 91%. */
    private static double[] zwierzeFizyka(org.bukkit.entity.LivingEntity v, Location l) {
        double a = 0.3375;
        try {
            org.bukkit.attribute.AttributeInstance q = v.getAttribute(org.bukkit.attribute.Attribute.MOVEMENT_SPEED);
            if (q != null) a = q.getValue();
        } catch (Throwable ignore) {}
        return new double[]{0.91, 0.03, Math.max(0.3, 2.4 * a)};
    }

    /** 0 = nic pod lodka, 1 = stoi na bloku, wodzie albo innej istocie, 2 = niosa ja babelki, slime albo tlok. */
    private static int oparcie(Boat v) {
        World w = v.getWorld();
        BoundingBox b = v.getBoundingBox();
        int wynik = 0;
        for (int x = (int) Math.floor(b.getMinX() - 0.3); x <= (int) Math.floor(b.getMaxX() + 0.3); ++x) {
            for (int z = (int) Math.floor(b.getMinZ() - 0.3); z <= (int) Math.floor(b.getMaxZ() + 0.3); ++z) {
                for (int y = (int) Math.floor(b.getMinY() - 1.0); y <= (int) Math.floor(b.getMaxY() + 0.3); ++y) {
                    Block k = w.getBlockAt(x, y, z);
                    Material m = k.getType();
                    if (m.isAir()) continue;
                    if (m == Material.BUBBLE_COLUMN || m == Material.SLIME_BLOCK || m.name().contains("PISTON")) return 2;
                    if (k.isLiquid() || !k.isPassable() || m == Material.LILY_PAD) wynik = 1;
                }
            }
        }
        if (wynik == 0) for (Entity e : w.getNearbyEntities(b.clone().expand(0.3, 1.0, 0.3))) {
            if (e != v && !v.getPassengers().contains(e) && (e instanceof Boat || e instanceof org.bukkit.entity.Shulker)) return 1;
        }
        return wynik;
    }

    // ==================================================================================

    private boolean test(Player p, CheckType t, String pw) {
        if (!this.plugin.kalibracja().testuje(p)) return false;
        this.plugin.debug(p, "<aqua>[test]</aqua> " + t.nazwaAlert() + ": " + pw);
        return true;
    }

    private void zglos(Player p, CheckType t, String pw) {
        if (this.test(p, t, pw)) return;
        if (pw.startsWith("?")) this.plugin.violations().blokada(p, this.plugin.data(p), t, pw.substring(1));
        else this.plugin.violations().alertRuchBan(p, this.plugin.data(p), t, pw);
    }
}
