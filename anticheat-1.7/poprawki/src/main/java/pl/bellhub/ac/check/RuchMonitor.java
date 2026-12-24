package pl.bellhub.ac.check;

import io.papermc.paper.event.packet.ClientTickEndEvent;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import pl.bellhub.ac.Vexorac;
import pl.bellhub.ac.KonfigAC;
import pl.bellhub.ac.PlayerData;

/**
 * SILNIK RUCHU Vexorac. Jeden wykrywacz zamiast trzech osobnych, ktore przeszkadzaly sobie nawzajem.
 *
 * Zasada: z fizyki gry wiadomo, gdzie gracz NAJWYZEJ moze byc w tym ticku i jak szybko NAJWYZEJ moze
 * sie poruszac. Liczymy te granice od ostatniej prawdziwej ziemi i od ostatniej predkosci. Kto ja
 * przekracza, jest cofany. Odrzut, wybuchy, tloki, slime, woda, drabiny, efekty i teleporty sa
 * wliczone w granice, wiec nie trzeba na ich czas wylaczac wykrywania.
 *
 * Nic tu nie ufa temu, co mowi klient (onGround), poza jednym wyjatkiem na niepelne bloki.
 */
public final class RuchMonitor implements Listener {
    private static final double GRAWITACJA = 0.08;
    private static final double OPOR = 0.98;
    private static final double SPRINT_SKOK = 0.2;       // jednorazowy kop do przodu przy sprint-skoku
    private static final double PRZYSP_POWIETRZE = 0.026;
    private static final double ZAPAS_WYSOKOSCI = 0.12;
    private static final long ZAPAS_TIMERA_MS = 600L;

    /** Pamiec o jednym graczu. */
    private static final class Stan {
        // ostatnia znana pozycja (po naszym ewentualnym cofnieciu)
        boolean ma;
        double x, y, z;
        double dx, dy, dz, h;
        boolean ziemia;
        int nZiemia;                    // ile tickow z rzedu na ziemi
        int env;

        // obwiednia wysokosci
        double bazaY;
        boolean wPow;
        int nPow;
        double limitT;                  // najwyzsze wzniesienie nad ziemie z chwili wybicia (Jump Boost moze sie skonczyc w locie)
        double szczyt, symV;            // aktualna gorna granica wysokosci i jej predkosc opadania
        int trzymaj;                    // ile tickow granica stoi na szczycie
        boolean czysteWybicie;          // zwykly skok z ziemi (bez odrzutu, slime, wody...)
        boolean poWyjsciu = true;       // wejscie w powietrze z wody/drabiny/teleportu, a nie z ziemi
        double maxSpad;                 // najszybszy spadek w tym locie (odbicie od slime)
        double antyG;                   // suma "za wolnego spadania"
        int tolerancja;
        int obrotyWPowietrzu;
        int stoiN;                      // ile razy klient bez wlasnych tickow powtorzyl w powietrzu te sama pozycje
        long stoiOd, stoiOst;
        int nadWoda;
        final Szybowiec szyb = new Szybowiec();
        int plasko;                    // ile tickow z rzedu sunie po wodzie na idealnie stalej wysokosci

        // odrzut
        long kbDo;
        double kbV, kbH;
        int tokV, tokH;
        long wybuchLotDo, wybuchOst;                 // ostatni wybuch obok (ze zdarzenia)
        long pakKb;                     // ostatni odrzut z pakietu i predkosc, jaka klient moze od takich odrzutow miec
        double pakV, pakH;

        // ostatnia bezpieczna ziemia
        boolean maBezp;
        double bx, by, bz;

        // poziom
        double nadmiar;
        double strafe;
        double predMax;
        long predMaxDo;
        int bezSkoku = 100;             // ticki od ostatniego sprint-skoku
        final ArrayDeque<Long> skoki = new ArrayDeque<Long>();

        // timer
        double saldo = -ZAPAS_TIMERA_MS;
        long ostRuch = System.currentTimeMillis(), ostPakiet = ostRuch;
        long przerwaDo, lagOst;
        double przerwaMs;
        final ArrayDeque<Long> okno = new ArrayDeque<Long>();
        final ArrayDeque<Long> odrzucone = new ArrayDeque<Long>();

        // reszta
        double spadek;
        long nofallOst;
        int climb, phase, web, webObecny, inv;
        double use;                     // o ile szybszy byl z przedmiotem w uzyciu, niz pozwala gra
        long useOst;
        double kx = Double.NaN, ky, kz; // ostatnia pozycja z pakietu
        double vKrok, vPrzed;           // predkosc w bok w ostatnim i przedostatnim ticku klienta
        final java.util.ArrayList<double[]> kroki = new java.util.ArrayList<double[]>();     // {bok, pion} kazdego ticku tego zdarzenia
        double phaseDroga;
        long oknoOd;                    // kiedy otwarto skrzynie/menu
        long lotOd, lotOst;             // ciagly potwierdzony lot
        long cofnietoOst;

        // wyjatki czasowe
        long graceDo, glideOst, wolnyDo, efektDo, blokiDo, czekajDo;
        long odmowaOst;                 // kiedy serwer ostatnio nie zniszczyl bloku, ktory u gracza juz zniknal
        int tpZnane;
        long mialElytre;                // plugin nie pozwolil rozwinac elytry, ktora gracz mial na sobie
        long rozwinal, szybujeDo;       // klient sam zaczal szybowac, a serwer mu odmowil: do kiedy klient jeszcze o tym nie wie
        double odmowy;                  // ile czasu (ms) dostal juz na takie szybowanie
        long koniecLotu;                // serwer skonczyl albo odrzucil lot, a klient jeszcze tego nie potwierdzil (0 = potwierdzil)
        boolean koniecOdmowa;
        long odmowyKiedy;
        double vSkokuStare;
        boolean skokPoCof;              // po cofnieciu w powietrzu zwykly klient moze jeszcze raz odbic sie "z ziemi", na ktorej juz stal
        long skokPoCofOst;
        long jesusOst;
        boolean wlasne;                 // nastepny teleport to NASZE cofniecie
        boolean ruchWTicku;

        // dla innych checkow
        double hPop;                    // predkosc pozioma tick wczesniej
        int tylem;                      // ile tickow z rzedu biegnie sprintem po ziemi tylem do kierunku patrzenia
        double lotOdY = Double.NaN, lotMaxY;    // z jakiej wysokosci zaczal obecny lot i jak wysoko doszedl
        final ArrayDeque<Long> dokladne = new ArrayDeque<Long>();

        // scaffold
        final ArrayDeque<double[]> most = new ArrayDeque<double[]>();
        final ArrayDeque<Long> mostZly = new ArrayDeque<Long>();
        long mostBlokadaDo;

        // diagnostyka
        final ArrayDeque<double[]> hist = new ArrayDeque<double[]>();
        long debugOst;

        // antiKB: czy klient w ogole reaguje na odrzut
        long abkDo;
        double abkV, abkMax;
        final java.util.ArrayDeque<Pakiety.Strumien.Odrzut> wDrodze = new java.util.ArrayDeque<Pakiety.Strumien.Odrzut>();   // odrzuty, ktorych klient jeszcze nie potwierdzil
        Pakiety.Strumien.Odrzut abkOdrzut;
        int abkZycie, abkZle;
        long rzutOst;
    }

    private final Vexorac plugin;
    private final Map<UUID, Stan> stany = new HashMap<UUID, Stan>();
    private final DziennikRuchu dziennik;

    public RuchMonitor(Vexorac plugin) {
        this.plugin = plugin;
        this.dziennik = new DziennikRuchu(plugin);
    }

    private Stan stan(Player p) {
        Stan s = this.stany.get(p.getUniqueId());
        if (s == null) {
            s = new Stan();
            s.graceDo = System.currentTimeMillis() + 2000L;
            this.stany.put(p.getUniqueId(), s);
        }
        return s;
    }

    private int pingTicki(Player p) { return Math.min(20, this.plugin.ping(p) / 50); }

    private long pingMs(Player p) { return Math.min(1500L, this.plugin.ping(p)); }

    // ==================================================================================
    //  RUCH
    // ==================================================================================

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom(), to = e.getTo();
        if (to == null || from.getWorld() != to.getWorld()) return;
        Player p = e.getPlayer();
        Stan s = this.stan(p);
        s.wlasne = false;
        s.czekajDo = 0L;
        this.cisza(p, s, this.noweOdrzuty(p, s));
        this.odrzuty(p, s);
        this.elytra(p, s);
        ++s.abkZycie;
        boolean ruszyl = from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ();
        if (this.plugin.violations().zamrozony(p)) {
            this.zamrozony(e, p, s, from, to, ruszyl);
            return;
        }
        if (!ruszyl) {
            this.samObrot(p, s, to);
            return;
        }
        s.ruchWTicku = true;
        s.obrotyWPowietrzu = 0;
        if (!s.ma) this.ustaw(s, p, from);
        double hPop = s.h;
        if (Double.isNaN(s.lotOdY)) s.lotOdY = s.lotMaxY = s.y;
        this.cicheLadowanie(p, s, to);
        this.krok(p, s, to, e);
        s.hPop = hPop;
        double yaw = Math.toRadians(to.getYaw());
        boolean tylem = s.ziemia && s.nZiemia >= 4 && s.h > 0.2 && p.isSprinting()
                && (-Math.sin(yaw) * s.dx + Math.cos(yaw) * s.dz) / s.h < -0.2;
        s.tylem = tylem ? s.tylem + 1 : 0;
        // przy ladowaniu serwer ma jeszcze stary znacznik "w powietrzu", dlatego liczy sie tez samo zejscie na blok
        if (s.ziemia && (p.isOnGround() || to.getY() <= from.getY())) s.lotOdY = s.lotMaxY = s.y;
        else s.lotMaxY = Math.max(s.lotMaxY, s.y);
    }

    // ==================================================================================
    //  DLA INNYCH CHECKOW
    // ==================================================================================

    /** Biegnie sprintem w strone przeciwna do patrzenia. Sprint dziala tylko do przodu, a rozped na ziemi znika w 2 ticki. */
    boolean sprintTylem(Player p) {
        Stan s = this.stany.get(p.getUniqueId());
        if (s == null || s.tylem < 4) return false;
        long now = System.currentTimeMillis();
        return this.zwyklaZiemia(p, s, now) && this.popychanie(p) <= 0.0;
    }

    /**
     * Rowny bieg po ziemi w ostatnim ticku, czyli wcisniete klawisze. Po otwarciu ekwipunku gra puszcza klawisze i juz
     * NASTEPNY ruch jest o polowe wolniejszy, wiec kto biegnie rowno, nie ma otwartego ekwipunku.
     */
    boolean rownyBieg(Player p) {
        Stan s = this.stany.get(p.getUniqueId());
        if (s == null) return false;
        long now = System.currentTimeMillis();
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        long lag = str == null ? -1L : str.lagMs(now);
        if (lag < 0L || lag > 150L || now - s.ostRuch > 75L) return false;
        return s.nZiemia >= 5 && s.h > 0.1 && s.hPop > 0.1 && s.h >= 0.9 * s.hPop && this.zwyklaZiemia(p, s, now) && this.popychanie(p) <= 0.0;
    }

    /** Predkosc rownego biegu po zwyklej ziemi w ostatnim ticku; 0 = nie biegnie rowno albo cos go popycha. */
    double predkoscBiegu(Player p) {
        Stan s = this.stany.get(p.getUniqueId());
        return s != null && this.rownyBieg(p) && System.currentTimeMillis() >= s.efektDo ? s.h : 0.0;
    }

    private boolean zwyklaZiemia(Player p, Stan s, long now) {
        return s.ziemia && now >= s.kbDo && now >= s.blokiDo && s.tokH == 0 && (s.env & Geo.BEZ_GRAWITACJI) == 0
                && this.powodWolny(p, s, now) == null && Geo.sliskosc(p.getWorld(), s.x, s.y, s.z, this.pol(p)) < 0.7;
    }

    /** Krytyk po "podskoku", ktorego nie bylo: zwykly skok unosi gracza o 1.25 kratki, a cheat wysyla falszywe 0.06-0.2. */
    boolean udawanySkok(Player p) {
        Stan s = this.stany.get(p.getUniqueId());
        if (s == null) s = this.stan(p);
        // caly czas stoi, wiec nie bylo jeszcze ani jednego zdarzenia ruchu (podskoki ponizej 1/16 kratki go nie wywoluja)
        if (!s.ma) this.ustaw(s, p, p.getLocation());
        if (Double.isNaN(s.lotOdY)) s.lotOdY = s.lotMaxY = s.y;
        long now = System.currentTimeMillis();
        if (now < s.kbDo || now < s.blokiDo || now < s.efektDo || (s.env & Geo.BEZ_GRAWITACJI) != 0 || this.powodWolny(p, s, now) != null
                || p.hasPotionEffect(PotionEffectType.LEVITATION) || p.hasPotionEffect(PotionEffectType.SLOW_FALLING) || p.isInWater()) return false;
        World w = p.getWorld();
        double pol = this.pol(p), wys = this.wys(p);
        if (s.lotMaxY - s.lotOdY >= 0.25 || s.y < s.lotOdY - 0.05 || p.getFallDistance() >= 0.3f) return false;
        return Geo.podparty(w, s.x, s.lotOdY, s.z, pol) && !Geo.odbija(w, s.x, s.lotOdY, s.z, pol) && !Geo.stoiNaBycie(p, s.x, s.lotOdY, s.z)
                && Geo.wolne(w, s.x, s.lotOdY + 0.01, s.z, pol, Math.max(wys, 1.8) + 0.45);     // pod niskim sufitem skok naprawde jest krotki
    }

    /** Dokladny zegar klienta (1.21.2+): kazdy tick ponad 20 na sekunde to przyspieszona gra. */
    void nadmiarTickow(Player p, int ile) {
        Stan s = this.stany.get(p.getUniqueId());
        if (s == null || ile <= 0) return;
        long now = System.currentTimeMillis();
        GameMode gm = p.getGameMode();
        if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR || !s.ma || p.isDead()) return;
        for (int i = 0; i < Math.min(ile, 20); ++i) s.dokladne.addLast(now);
        while (!s.dokladne.isEmpty() && now - s.dokladne.peekFirst() > 5000L) s.dokladne.removeFirst();
        int n = s.dokladne.size();
        if (n < 2 || Vexorac.bypass(p) && !this.plugin.kalibracja().testuje(p)) return;
        this.wykryj(p, s, null, p.getLocation(), CheckType.TIMER, "gra szybciej niz normalnie (" + n + " tickow za duzo w 5 s)", false, n >= 4);
    }

    /** Cofniecie na zadanie innego checku; z pozycja = powrot tam, gdzie gracz byl, zanim przestal nadawac (blink). */
    void cofnijZa(Player p, CheckType t, String powod, boolean licz, double x, double y, double z) {
        Stan s = this.stan(p);
        if (!s.ma) this.ustaw(s, p, p.getLocation());
        double ox = s.x, oy = s.y, oz = s.z;
        World w = p.getWorld();
        double dd = Double.isNaN(x) ? 0.0 : (x - ox) * (x - ox) + (y - oy) * (y - oy) + (z - oz) * (z - oz);
        if (dd > 0.09 && dd < 90.0 * 90.0 && Geo.wolne(w, x, y, z, this.pol(p), this.wys(p))) { s.x = x; s.y = y; s.z = z; }
        if (!this.wykryj(p, s, null, p.getLocation(), t, powod, false, licz)) { s.x = ox; s.y = oy; s.z = oz; }
    }

    /**
     * Lag gracza: przez chwile nic nie przychodzi, a potem wszystko naraz. To, co go w tym czasie popchnelo (odrzut,
     * efekt, zmiana bloku), zobaczymy dopiero po tej ciszy, wiec o tyle przedluzamy jeszcze niewykorzystane wyjatki.
     */
    private void cisza(Player p, Stan s, boolean nowyOdrzut) {
        long now = System.currentTimeMillis(), ost = s.ostPakiet;
        s.ostPakiet = now;
        long luka = now - ost;
        if (ost == 0L || luka < 150L) return;
        // starszy klient po prostu nic nie wysyla, gdy gracz stoi. To nie lag, jesli na nasze pingi odpowiada na czas
        Pakiety.Strumien str = this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
        long lag = str == null ? -1L : str.lagMs(now);
        if (lag >= 0L && lag < 180L) return;
        luka = Math.min(luka, 3000L);
        if (s.kbDo > ost) {
            if (!nowyOdrzut) s.kbDo = Math.min(s.kbDo + luka, now + 3000L);
            if (s.wPow && s.tokV > 0) s.trzymaj += (int) (luka / 50L);
        }
        if (s.efektDo > ost) s.efektDo = Math.min(s.efektDo + luka, now + 3000L);
        if (s.blokiDo > ost) s.blokiDo = Math.min(s.blokiDo + luka, now + 3000L);
        if (s.wolnyDo > ost) s.wolnyDo = Math.min(s.wolnyDo + luka, now + 1500L);
        if (s.szybujeDo > ost) s.szybujeDo = Math.min(s.szybujeDo + luka, now + 1500L);
        if (ost - s.glideOst < 1200L + pingMs(p)) s.glideOst += luka;       // ladowanie na elytrze w czasie laga
        if (s.graceDo > ost) s.graceDo = Math.min(s.graceDo + luka, now + 700L);
        if (!nowyOdrzut && s.abkDo > ost) s.abkDo += luka;
        if (s.predMaxDo > ost) s.predMaxDo = Math.min(s.predMaxDo + luka, now + 3000L);     // efekt Speed skonczyl sie w czasie laga
    }

    /**
     * Klient 1.21.2+ mowi serwerowi o KAZDYM swoim ticku, takze gdy sie nie rusza. Dzieki temu lapiemy
     * tez wiszenie bez ruchu. Zamrozony klient (alt-tab, lag) tych pakietow nie wysyla, wiec nie jest karany.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onTickKlienta(ClientTickEndEvent e) {
        Player p = e.getPlayer();
        Stan s = this.stany.get(p.getUniqueId());
        if (s == null) return;
        this.cisza(p, s, this.noweOdrzuty(p, s));
        this.odrzuty(p, s);
        this.elytra(p, s);
        boolean ruch = s.ruchWTicku;
        s.ruchWTicku = false;
        if (ruch) { s.stoiN = 0; return; }
        // po karencji (teleport, wejscie) wPow jest jeszcze false, wiec pytamy tez o brak ziemi - inaczej mozna bylo wisiec bez kary
        if (!s.ma || s.ziemia || (s.env & Geo.BEZ_GRAWITACJI) != 0 || System.currentTimeMillis() < s.czekajDo) return;
        if (this.plugin.violations().zamrozony(p)) return;
        Pakiety.Strumien str = this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
        PlayerData d = this.plugin.data(p);
        if (str != null ? str.prawdziweTicki() : d.dokladnyTimer && !d.staraGra) this.krok(p, s, p.getLocation(), null);
        else this.stoi(p, s);
    }

    /**
     * Starszy klient powtorzyl swoja pozycje. Raz to nic nie znaczy (robi tak przed kazdym uzyciem przedmiotu), ale kto
     * przez poltorej sekundy powtarza w powietrzu jedno i to samo miejsce, ten wisi.
     */
    private void stoi(Player p, Stan s) {
        long now = System.currentTimeMillis();
        if (s.stoiN > 0 && now - s.stoiOst < 250L) return;      // obie rece w jednym ticku albo kilka pakietow naraz po lagu
        s.stoiOst = now;
        if (s.stoiN++ == 0) s.stoiOd = now;
        if (s.stoiN < 3 || now - s.stoiOd < 1500L) return;
        s.stoiN = 0;
        this.wisi(p, s, p.getLocation(), now);
    }

    /** Sam obrot kamery. W powietrzu gracz ZAWSZE zmienia wysokosc, wiec 14 obrotow bez ruchu = wisi. */
    private void samObrot(Player p, Stan s, Location to) {
        if (!s.ma || s.ziemia || (s.env & Geo.BEZ_GRAWITACJI) != 0) { s.obrotyWPowietrzu = 0; return; }
        if (++s.obrotyWPowietrzu < 14) return;
        s.obrotyWPowietrzu = 0;
        this.wisi(p, s, to, System.currentTimeMillis());
    }

    private void wisi(Player p, Stan s, Location to, long now) {
        if (this.powodWolny(p, s, now) != null || p.hasPotionEffect(PotionEffectType.LEVITATION)
                || Geo.podparty(to.getWorld(), s.x, s.y, s.z, 0.3) || this.usprawiedliwiony(p, s, to, now)) return;
        this.lot(p, s, null, to, 0.0, 0.0, "wisi w miejscu", now);
    }

    /** Machanie reka w powietrzu bez zmiany wysokosci: tak samo jak obrot (starsze klienty nie wysylaja pustych tickow). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onMachniecie(PlayerAnimationEvent e) {
        Stan s = this.stany.get(e.getPlayer().getUniqueId());
        if (s == null || s.ziemia || System.currentTimeMillis() < s.czekajDo || this.plugin.violations().zamrozony(e.getPlayer())) return;
        this.samObrot(e.getPlayer(), s, e.getPlayer().getLocation());
    }

    private void ustaw(Stan s, Player p, Location l) {
        s.ma = true;
        s.x = l.getX(); s.y = l.getY(); s.z = l.getZ();
        s.dx = s.dy = s.dz = s.h = 0.0;
        double pol = this.pol(p);
        s.ziemia = Geo.podparty(l.getWorld(), s.x, s.y, s.z, pol);
        s.env = Geo.srodowisko(l.getWorld(), s.x, s.y, s.z, pol, this.wys(p));
        s.nZiemia = s.ziemia ? 1 : 0;
        s.wPow = false;
        s.poWyjsciu = !s.ziemia;
        if (s.ziemia) s.bazaY = s.y;
        s.antyG = 0.0;
        s.spadek = 0.0;
    }

    private double pol(Player p) {
        double w = p.getWidth();
        return w > 0.05 && w < 20.0 ? w / 2.0 : 0.3;
    }

    private double wys(Player p) {
        double w = p.getHeight();
        return w > 0.05 && w < 40.0 ? w : 1.8;
    }

    /**
     * Klient rozwija elytre sam i od razu szybuje. Gdy serwer sie nie zgodzi (lewitacja po lodzie na patyku, plugin
     * blokujacy elytre w walce), gracz dowie sie o tym dopiero po pingu, a do tej chwili leci jak na elytrze.
     */
    private void elytra(Player p, Stan s) {
        Pakiety.Strumien str = this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
        if (str == null) return;
        long now = System.currentTimeMillis();
        if (s.koniecLotu != 0L) {
            if (p.isGliding() || now - s.koniecLotu > 6000L || !str.nieWie(s.koniecLotu + 100L)) s.koniecLotu = 0L;
            else if (!s.koniecOdmowa) s.glideOst = Math.max(s.glideOst, now - 750L);
            else this.pozwolSzybowac(s, now, now + 450L);
        }
        if (str.rozwinalElytre == s.rozwinal) return;
        s.rozwinal = str.rozwinalElytre;
        if (p.isGliding() || now - s.mialElytre > 1000L && !maElytre(p)) return;
        s.koniecLotu = now;
        s.koniecOdmowa = true;
        this.pozwolSzybowac(s, now, now + pingMs(p) + 300L);
    }

    /** Ciagle proszenie o lot nie moze dac ciaglego spokoju: najwyzej 4 s zapasu, ktory odnawia sie w tempie 1 s na 3 s. */
    private void pozwolSzybowac(Stan s, long now, long doKiedy) {
        long ile = doKiedy - Math.max(now, s.szybujeDo);
        if (ile <= 0L) return;
        s.odmowy = Math.max(0.0, s.odmowy - (now - s.odmowyKiedy) / 3.0);
        s.odmowyKiedy = now;
        if (s.odmowy + ile > 4000.0) return;
        s.odmowy += ile;
        s.szybujeDo = doKiedy;
    }

    /** Blok zniknal u gracza od jednego uderzenia, a serwer uwaza, ze trzeba go kopac dluzej (inaczej liczy, czy gracz stoi na ziemi). */
    void odmowaBloku(Player p) {
        Stan s = this.stany.get(p.getUniqueId());
        if (s == null) return;
        long now = System.currentTimeMillis();
        s.odmowaOst = now;
        s.blokiDo = Math.max(s.blokiDo, now + pingMs(p) * 3L / 2L + 600L);
    }

    /** Poczatek i koniec lotu, takze gdy miescily sie miedzy dwoma ruchami. Koniec "lotu", ktorego nie bylo, nic nie daje. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onSzybowanie(EntityToggleGlideEvent e) {
        if (!(e.getEntity() instanceof Player p) || !e.isGliding() && !p.isGliding()) return;
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        if (e.isCancelled()) { s.mialElytre = now; return; }
        s.glideOst = now;
        s.koniecLotu = e.isGliding() ? 0L : now;
        s.koniecOdmowa = false;
    }

    private static boolean maElytre(Player p) {
        ItemStack i = p.getInventory().getChestplate();
        if (i == null) return false;
        if (i.getType() == Material.ELYTRA) return true;
        try { return i.hasItemMeta() && i.getItemMeta().isGlider(); }
        catch (Throwable starszySerwer) { return false; }
    }

    /** Powod, dla ktorego ruchu w ogole nie oceniamy (null = oceniamy). */
    private String powodWolny(Player p, Stan s, long now) {
        GameMode gm = p.getGameMode();
        if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) return "tryb gry";
        if (Vexorac.bypass(p) && !this.plugin.kalibracja().testuje(p)) return "bypass";
        if (p.isDead()) return "nie zyje";
        if (p.isInsideVehicle()) return "pojazd";
        if (p.isGliding()) { s.glideOst = now; return "elytra"; }
        if (now - s.glideOst < 1200L + pingMs(p)) return "tuz po elytrze";
        if (now < s.szybujeDo && Math.abs(s.h) < 3.0) return "elytra odrzucona przez serwer";
        if (p.isRiptiding()) { s.wolnyDo = Math.max(s.wolnyDo, now + 700L + pingMs(p)); return "trojzab"; }
        // serwer sam pozwolil latac (/fly dla rangi) - klient nie umie tego podrobic
        if (p.getAllowFlight() || p.isFlying()) { s.wolnyDo = Math.max(s.wolnyDo, now + 500L + pingMs(p)); return "dozwolony lot"; }
        if (now < s.graceDo) return "po teleporcie";
        if (now < s.wolnyDo) return "chwilowy wyjatek";
        if (!p.hasGravity()) return "bez grawitacji";
        return null;
    }

    /**
     * O ruchu mniejszym niz 0.0625 kratki serwer nie mowi pluginom. Jesli takim ruchem gracz wyladowal (spadl tuz przy
     * krawedzi i gra postawila go na bloku), to teraz stoi, chociaz ostatni widziany ruch byl w powietrzu. Klient od
     * 1.21.2 pokazuje to koncem ticku, starszy nie, wiec pytamy serwer o pozycje sprzed tego ruchu.
     */
    private void cicheLadowanie(Player p, Stan s, Location to) {
        if (s.ziemia) return;
        Location l = p.getLocation();
        if (s.dy > 0.0 && l.getY() >= s.y) return;      // dalej leci w gore; nizej = minal szczyt skoku i usiadl na bloku
        if (l.getWorld() != to.getWorld() || l.getX() == to.getX() && l.getY() == to.getY() && l.getZ() == to.getZ()) return;
        double dx = l.getX() - s.x, dy = l.getY() - s.y, dz = l.getZ() - s.z, d2 = dx * dx + dy * dy + dz * dz;
        if (d2 == 0.0 || d2 > 1.0 / 256.0 + 1.0E-6) return;
        double pol = this.pol(p);
        if (!Geo.podparty(l.getWorld(), l.getX(), l.getY(), l.getZ(), pol) || !Geo.wolne(l.getWorld(), l.getX(), l.getY(), l.getZ(), pol, this.wys(p))) return;
        this.zapisz(s, l.getX(), l.getY(), l.getZ(), dx, 0.0, dz, Math.sqrt(dx * dx + dz * dz), true, s.env);
        s.wPow = false;
        s.poWyjsciu = false;
        s.antyG = 0.0;
        s.bazaY = l.getY();
        s.spadek = 0.0;
    }

    /** Glowny krok: jeden tick gracza. e == null oznacza tick bez zdarzenia ruchu. */
    private void krok(Player p, Stan s, Location to, PlayerMoveEvent e) {
        long now = System.currentTimeMillis();
        World w = to.getWorld();
        double x = to.getX(), y = to.getY(), z = to.getZ();
        double dx = x - s.x, dy = y - s.y, dz = z - s.z;
        double h = Math.sqrt(dx * dx + dz * dz);
        double pol = this.pol(p), wys = this.wys(p);
        // gra najpierw opuszcza gracza, a dopiero potem przesuwa go w bok: krawedz bloku liczy sie jeszcze jako
        // ziemia w ticku, w ktorym gracz z niej zjechal (i wolno mu z niej skoczyc)
        boolean zTo = Geo.podparty(w, x, y, z, pol) || dy <= 0.0 && h > 0.0 && h < 1.5 && Geo.podparty(w, s.x, y, s.z, pol);
        if (zTo && s.wPow && dy > 0.02 && s.dy > 0.02) zTo = false;     // tylko mija blok, lecac w gore
        if (zTo && s.ziemia && dy > 0.6 && dy <= s.maxSpad + 0.1 && Geo.odbija(w, s.x, s.y, s.z, pol)) zTo = false;    // odbity od slime mija krawedz bloku obok
        int env = Geo.srodowisko(w, x, y, z, pol, wys);
        String wolny = this.powodWolny(p, s, now);

        Pakiety.Strumien str = this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
        if (str != null && str.wyslaneTeleporty != s.tpZnane) {
            s.tpZnane = str.wyslaneTeleporty;
            // Gracz wpadl w dziure, ktorej serwer nie uznal, wiec serwer po cichu go odstawia i u gracza spadanie zaczyna sie od nowa.
            if (now - s.odmowaOst < 5000L && !zTo) {
                s.wPow = false;
                s.poWyjsciu = true;
                s.antyG = 0.0;
                s.dy = 0.0;
                s.nadWoda = 0;
                s.plasko = 0;
                s.blokiDo = Math.max(s.blokiDo, now + pingMs(p) * 3L / 2L + 600L);
            }
        }

        s.hist.addLast(new double[]{y, dy, h});
        if (s.hist.size() > 20) s.hist.removeFirst();
        if (this.plugin.debugging(p)) this.podglad(p, s, now, y, dy, h, zTo, env, wolny);

        if (e != null) this.rozbij(s, str, to, dy, h);
        if (this.szybowanie(p, s, e, to, dy, h, zTo, env, wolny, str, now)) return;
        if (wolny != null) {
            s.abkDo = 0L;
            if (e != null) this.timerSaldo(p, s, now);      // czas laga w trakcie karencji tez sie liczy na korzysc gracza
            s.saldo = Math.min(s.saldo, -ZAPAS_TIMERA_MS);
            s.okno.clear();
            s.nadmiar = 0.0;
            s.strafe = 0.0;
            // upadek po teleporcie liczymy od razu, inaczej NoFall dzialalby po kazdym teleporcie w powietrze
            if (!wolny.equals("po teleporcie")) s.spadek = 0.0;
            else if (e != null && dy > -4.0) this.spadek(p, s, dy, zTo, env, now);
            s.antyG = 0.0;
            s.wPow = false;
            s.poWyjsciu = true;
            s.maxSpad = dy < 0.0 ? Math.max(s.maxSpad, -dy) : 0.0;     // odbicie od slime zaraz po teleporcie
            this.zapisz(s, x, y, z, dx, dy, dz, h, zTo, env);
            return;
        }

        if (e != null) this.timerSaldo(p, s, now);
        this.nofall(p, s, y, dy, zTo, env, now);
        this.antyOdrzut(p, s, to, dy, env, now);

        boolean cofniety = this.phase(p, s, e, to, h, now)
                || this.krokNaBlok(p, s, e, to, dy, zTo, env, now)
                || this.drabina(p, s, e, to, dy, env, now)
                || this.pion(p, s, e, to, dy, h, zTo, env, now);
        if (!cofniety && e != null) {
            cofniety = this.siec(p, s, e, to, dy, h, env, now)
                    || this.uzywanie(p, s, e, to, zTo, env, now)
                    || this.menu(p, s, e, to, h, zTo, env, now)
                    || this.poziom(p, s, e, to, dx, dy, dz, h, zTo, env, now)
                    || this.timer(p, s, e, to, now);
        }
        if (cofniety) return;   // pozycja i predkosc sa juz ustawione przez cofnij()
        this.zapisz(s, x, y, z, dx, dy, dz, h, zTo, env);
        if (zTo && dy > -1.0 && (env & Geo.BEZ_GRAWITACJI) == 0 && s.nZiemia >= 2 && s.phase == 0) {
            s.maBezp = true;
            s.bx = x; s.by = y; s.bz = z;
        }
    }

    /** ElytraFly: lot, ktory nie zgadza sie ze wzorem gry. Cofa i zwija elytre, ale nie banuje. */
    private boolean szybowanie(Player p, Stan s, PlayerMoveEvent e, Location to, double dy, double h, boolean zTo, int env, String wolny,
                               Pakiety.Strumien str, long now) {
        Szybowiec q = s.szyb;
        if (str == null || wolny == null || !wolny.equals("elytra") && !wolny.equals("tuz po elytrze")) { q.zeruj(); return false; }
        if (q.teleporty != str.wyslaneTeleporty) {
            q.teleporty = str.wyslaneTeleporty;
            if (now - q.wlasneOst > 1000L + 2L * pingMs(p)) { q.zeruj(); q.czyste = -3 - pingTicki(p); }     // perla zostawia graczowi predkosc, ktorej nie znamy
        }
        if (zTo || s.ziemia || now < s.kbDo || !s.wDrodze.isEmpty() || now < q.rakietaDo || now < s.efektDo || now < s.czekajDo
                || ((env | s.env) & (Geo.BEZ_GRAWITACJI | Geo.TLOK)) != 0 || p.isRiptiding() || p.getAllowFlight() || !p.hasGravity()
                || Pakiety.bedrock(p) || Pakiety.geyser(p) || p.hasPotionEffect(PotionEffectType.LEVITATION)) {
            q.przerwa();
            return false;
        }
        double g = this.grawitacja(p);
        if (s.dy <= 0.0 && p.hasPotionEffect(PotionEffectType.SLOW_FALLING)) g = Math.min(g, 0.01);
        double prog = this.plugin.konfigAC().elytraDowod;
        if (!q.tick(s.x, s.y, s.z, s.dx, s.dy, s.dz, dy, h, to.getYaw(), to.getPitch(), g, prog)) return false;
        if (this.popychanie(p) > 0.0 || this.maRakiete(p) || !this.plugin.panelAktywny(CheckType.FLY)) { q.zeruj(); return false; }
        World w = to.getWorld();
        double x = s.x, y = s.y, z = s.z, dd = (q.ox - x) * (q.ox - x) + (q.oy - y) * (q.oy - y) + (q.oz - z) * (q.oz - z);
        if (dd < 90.0 * 90.0 && Geo.wolne(w, q.ox, q.oy, q.oz, this.pol(p), this.wys(p))) { s.x = q.ox; s.y = q.oy; s.z = q.oz; }
        if (!this.wykryj(p, s, e, to, CheckType.FLY, "leci na elytrze szybciej albo wyzej, niz pozwala gra", false, false)) {
            s.x = x; s.y = y; s.z = z;
            q.zeruj();
            return false;
        }
        q.wlasneOst = now;
        q.czyste = 0;
        q.dowod = prog * 0.6;
        if (p.isGliding()) p.setGliding(false);
        return true;
    }

    private boolean maRakiete(Player p) {
        for (Entity en : p.getNearbyEntities(6.0, 6.0, 6.0)) {
            if (en instanceof org.bukkit.entity.Firework f && p.equals(f.getAttachedTo())) return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRakieta(com.destroystokyo.paper.event.player.PlayerElytraBoostEvent e) {
        int ticki = 52;
        try { ticki = Math.max(20, Math.min(400, e.getFirework().getTicksToDetonate())); } catch (Throwable ignore) {}
        Szybowiec q = this.stan(e.getPlayer()).szyb;
        q.rakietaDo = Math.max(q.rakietaDo, System.currentTimeMillis() + ticki * 50L + 2L * pingMs(e.getPlayer()) + 400L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTrojzab(org.bukkit.event.player.PlayerRiptideEvent e) {
        Szybowiec q = this.stan(e.getPlayer()).szyb;
        q.rakietaDo = Math.max(q.rakietaDo, System.currentTimeMillis() + 1500L + 2L * pingMs(e.getPlayer()));
    }

    private void zapisz(Stan s, double x, double y, double z, double dx, double dy, double dz, double h, boolean ziemia, int env) {
        s.x = x; s.y = y; s.z = z;
        s.dx = dx; s.dy = dy; s.dz = dz; s.h = h;
        s.ziemia = ziemia;
        s.nZiemia = ziemia ? s.nZiemia + 1 : 0;
        s.env = env;
    }

    // ==================================================================================
    //  PION: fly, airwalk, skok, spider, chodzenie po wodzie
    // ==================================================================================

    private double vSkoku(Player p, Stan s, long now) {
        double v = 0.42;
        try {
            AttributeInstance a = p.getAttribute(Attribute.JUMP_STRENGTH);
            if (a != null && a.getValue() > 0.0) v = Math.max(v, a.getValue());
        } catch (Throwable ignore) {}
        PotionEffect jb = p.getPotionEffect(PotionEffectType.JUMP_BOOST);
        if (jb != null) v += 0.1 * (jb.getAmplifier() + 1);
        return now < s.efektDo ? Math.max(v, s.vSkokuStare) : v;
    }

    private double grawitacja(Player p) {
        try {
            AttributeInstance a = p.getAttribute(Attribute.GRAVITY);
            if (a != null) return a.getValue();
        } catch (Throwable ignore) {}
        return GRAWITACJA;
    }

    /** {wysokosc, liczba tickow} lotu w gore od predkosci v. */
    private static double[] lotWGore(double v, double g) {
        double suma = 0.0;
        int n = 0;
        while (v > 0.0 && n < 200) {
            suma += v;
            v = (v - g) * OPOR;
            ++n;
        }
        return new double[]{suma, n};
    }

    /** Ile gracz zdazy sie wzniesc przez n tickow, lecac w gore z predkoscia v. */
    private static double wznios(double v, int n) {
        double suma = 0.0;
        for (; n > 0 && v > 0.0; --n) {
            suma += v;
            v = (v - GRAWITACJA) * OPOR;
        }
        return suma;
    }

    /**
     * Gracz spadl tuz przy krawedzi bloku i gra postawila go na nim ruchem mniejszym niz 0.0625 kratki. O tak malym
     * ruchu serwer nie mowi pluginom, wiec widac tylko nastepny tick: zwykly skok "z powietrza". Liczy sie wylacznie
     * wierzch bloku, na ktorym gracz sie miesci (gladka sciana nie jest krawedzia).
     */
    private boolean skokZKrawedzi(World w, Stan s, Location to, double yz, double pol, double wys) {
        if (yz < s.y - 0.02 || yz > s.y + 0.07) return false;
        double szer = pol + 0.0625;
        return Geo.podparty(w, s.x, yz, s.z, szer) && Geo.wolne(w, s.x, yz, s.z, szer, wys)
                || Geo.podparty(w, to.getX(), yz, to.getZ(), pol) && Geo.wolne(w, to.getX(), yz, to.getZ(), pol, wys);
    }

    private boolean pion(Player p, Stan s, PlayerMoveEvent e, Location to, double dy, double h, boolean zTo, int env, long now) {
        World w = to.getWorld();
        double y = to.getY();
        double pol = this.pol(p);
        if ((env & Geo.BEZ_GRAWITACJI) != 0) {
            s.wPow = false;
            s.poWyjsciu = true;
            s.antyG = 0.0;
            s.maxSpad = Math.max(0.0, -dy);
            s.tolerancja = 0;
            s.nadWoda = 0;
            return this.poPowierzchni(p, s, e, to, dy, h, zTo, env, now);
        }
        s.plasko = 0;
        if (zTo) {
            if (dy < 0.0) s.maxSpad = Math.max(s.maxSpad, -dy);
            else if (s.nZiemia > 3) s.maxSpad = 0.0;
            s.wPow = false;
            s.poWyjsciu = false;
            s.antyG = 0.0;
            s.bazaY = y;
            s.tolerancja = 0;
            s.nadWoda = 0;
            return false;
        }

        // ---------------- gracz jest w powietrzu ----------------
        double g = this.grawitacja(p);
        double v0 = this.vSkoku(p, s, now);
        int pt = pingTicki(p);
        boolean odrzut = now < s.kbDo;
        PotionEffect lew = p.getPotionEffect(PotionEffectType.LEVITATION);
        boolean wolneOpadanie = p.hasPotionEffect(PotionEffectType.SLOW_FALLING);

        if (s.wPow && s.dy <= 0.0 && dy >= v0 - 0.01 && dy <= v0 + 0.07 && this.skokZKrawedzi(w, s, to, y - v0, pol, this.wys(p))) {
            s.wPow = false;
            s.poWyjsciu = false;
            s.bazaY = y - v0;
        }

        if (!s.wPow) {
            // wlasnie oderwal sie od ziemi (albo wyszedl z wody / drabiny / teleportu)
            s.wPow = true;
            s.nPow = 0;
            s.antyG = 0.0;
            KonfigAC kf = this.plugin.konfigAC();
            s.limitT = kf.flyMaxWzniesienie + kf.flyNaPoziomJump * Math.ceil(Math.max(0.0, v0 - 0.4201) * 10.0);
            double v = v0;
            double baza;
            boolean slime = false;
            if (s.poWyjsciu) {
                baza = s.y;
                v = Math.max(v, Math.max(0.0, s.dy) + 0.1);
            } else {
                baza = s.bazaY;
            }
            if (s.maxSpad > 0.1 && Geo.odbija(w, s.x, s.y, s.z, pol)) {
                v = Math.max(v, s.maxSpad + 0.1);
                slime = true;
            }
            double[] lot = lotWGore(v, g);
            s.szczyt = baza + lot[0];
            s.trzymaj = (int) lot[1] + (s.poWyjsciu ? 2 : 0);
            s.symV = 0.0;
            // wyrzucony gracz, ktory w locie w gore musnie krawedz bloku, tez "wybija sie z ziemi", ale to nie jest skok
            s.czysteWybicie = !s.poWyjsciu && !slime && !odrzut && dy <= v + 0.05;
            if (odrzut && s.tokV > 0) {
                double[] kb = lotWGore(Math.max(0.0, s.kbV), g);
                s.szczyt += kb[0] * s.tokV;
                s.trzymaj += (int) kb[1] * s.tokV + pt + 8;
                s.czysteWybicie = false;
            }
            s.maxSpad = 0.0;
            // pierwszy tick skoku: szybciej w gore niz pozwala gra
            double maxStart = v + 0.05;
            if (dy > maxStart && lew == null && now >= s.efektDo) {
                if (odrzut && s.tokV > 0 && dy <= Math.max(s.kbV, 0.0) + v + 0.15) {
                    --s.tokV;
                } else if (!this.usprawiedliwiony(p, s, to, now)) {
                    CheckType t = dy <= v + 0.45 && this.plugin.panelAktywny(CheckType.HIGHJUMP) ? CheckType.HIGHJUMP : CheckType.FLY;
                    String pw = t == CheckType.HIGHJUMP
                            ? String.format(Locale.US, "za mocny skok (%.2f, max %.2f)", dy, v)
                            : String.format(Locale.US, "wystrzelil w gore (%.2f, max %.2f)", dy, v);
                    if (this.wykryj(p, s, e, to, t, pw, true, true)) return true;
                }
            }
        }

        ++s.nPow;
        if (dy < 0.0) s.maxSpad = Math.max(s.maxSpad, -dy);
        // granica wysokosci: najpierw stoi na szczycie skoku, potem spada zgodnie z grawitacja
        double gSpad = wolneOpadanie ? Math.min(g, 0.01) : g;
        if (s.trzymaj > 0) {
            --s.trzymaj;
        } else {
            s.szczyt += s.symV;
            s.symV = (s.symV - gSpad) * OPOR;
        }

        if (now < s.efektDo) {
            // efekt (np. lewitacja) skonczyl sie na serwerze, ale gracz jeszcze go czuje: granica idzie razem z nim
            double[] lot = lotWGore(Math.max(dy, 0.0), g);
            double odKb = odrzut && s.tokV > 0 ? s.tokV * lotWGore(Math.max(0.0, s.kbV), g)[0] : 0.0;
            s.szczyt = Math.max(s.szczyt, y + lot[0] + odKb);
            s.symV = 0.0;
            s.trzymaj = Math.max(s.trzymaj, (int) lot[1] + (odKb > 0.0 ? 12 : 2));
        }

        // sprawdzenie "za wolno spada": predkosc musi malec o grawitacje w kazdym ticku
        // (drugi tick po wyjsciu z wody: gra wypycha gracza na brzeg z predkoscia 0.3)
        if (s.nPow >= 2 && !(s.nPow == 2 && s.poWyjsciu && dy <= 0.35)) {
            double pred;
            if (lew != null) pred = (s.dy + (0.05 * (lew.getAmplifier() + 1) - s.dy) * 0.2) * OPOR;
            else pred = (s.dy - (s.dy <= 0.0 ? gSpad : g)) * OPOR;
            double blad = dy - pred;
            if (blad > 0.015) {
                if (now < s.efektDo) { /* zmiana efektu jeszcze nie dotarla do gracza */ }
                else if (s.skokPoCof && dy > 0.0 && dy <= v0 + 0.05) s.skokPoCof = false;
                else if (s.antyG + blad > 0.08 && odrzut && s.tokV > 0 && dy <= Math.max(s.kbV, s.dy) + 0.2) --s.tokV;
                else s.antyG += blad;
            } else {
                s.antyG = Math.max(0.0, s.antyG - 0.03);
            }
        }

        double nadZiemia = y - s.bazaY;
        KonfigAC kf = this.plugin.konfigAC();
        if (s.czysteWybicie && nadZiemia > 0.0) this.plugin.kalibracja().probka(p, "skok-wysokosc", nadZiemia);

        String powod = null;
        double zapas = Math.max(ZAPAS_WYSOKOSCI, kf.flyMaxWzniesienie - 1.38);
        boolean lewZakres = lew != null || now < s.efektDo;
        // chodzenie po wodzie liczymy osobno (prog w configu: ticki-na-wodzie)
        if (!lewZakres && Math.abs(dy) < 0.03 && Geo.wodaTuzPod(w, to.getX(), y, to.getZ())) ++s.nadWoda; else s.nadWoda = 0;

        if (!lewZakres && s.czysteWybicie && !odrzut && nadZiemia > s.limitT) {
            powod = String.format(Locale.US, "wzniosl sie %.2f nad ziemie (max %.2f)", nadZiemia, s.limitT);
        } else if (!lewZakres && y > s.szczyt + zapas + 2.0 * Math.abs(s.symV)) {
            powod = String.format(Locale.US, "jest o %.2f za wysoko (%d tickow w powietrzu)", y - s.szczyt, s.nPow);
        } else if (s.antyG > 0.0588 * Math.max(3, kf.flyProgWznos)) {
            powod = dy > 0.05 ? "wznosi sie bez skoku" : (dy > -0.05 ? "wisi w powietrzu" : "za wolno spada");
        } else if (s.nadWoda >= Math.max(3, kf.waterPod) && this.plugin.panelAktywny(CheckType.WATERWALK)) {
            powod = "chodzi po wodzie";
        }
        if (powod == null) return false;
        if (this.usprawiedliwiony(p, s, to, now)) return false;
        return this.lot(p, s, e, to, dy, h, powod, now);
    }

    /** Ostatnia szansa przed wykryciem lotu: drozsze sprawdzenia legalnych powodow. */
    private boolean usprawiedliwiony(Player p, Stan s, Location to, long now) {
        World w = to.getWorld();
        double x = to.getX(), y = to.getY(), z = to.getZ();
        if (Geo.stoiNaBycie(p, x, y, z)) {
            s.wPow = false;
            s.poWyjsciu = true;
            s.antyG = 0.0;
            return true;
        }
        // blok pod nogami wlasnie zniknal albo jego postawienie anulowano - klient dowie sie po swoim pingu
        if (now < s.blokiDo && s.tolerancja < pingTicki(p) + 8) {
            // gracz widzial wtedy inny blok niz serwer: skutki tego nie moga mu ciazyc przez reszte spadania
            s.tolerancja += 3;
            double g = this.grawitacja(p);
            double dy = y - s.y;
            double[] lot = lotWGore(Math.min(Math.max(dy, 0.0), 0.42), g);
            s.antyG = 0.0;
            s.szczyt = Math.max(s.szczyt, y + lot[0]);
            s.symV = Math.min(dy, 0.0);
            s.trzymaj = Math.max(s.trzymaj, (int) lot[1]);
            return true;
        }
        if (p.isOnGround() && Geo.niepelnyPod(w, x, y, z, this.pol(p))) return true;
        return false;
    }

    /** Wykryty lot: dobierz nazwe, cofnij, a przy dlugim locie zbanuj od razu. */
    private boolean lot(Player p, Stan s, PlayerMoveEvent e, Location to, double dy, double h, String powod, long now) {
        World w = to.getWorld();
        CheckType t = CheckType.FLY;
        if (s.nadWoda >= 3 || (Math.abs(dy) < 0.1 || now - s.jesusOst < 2000L) && Geo.wodaTuzPod(w, to.getX(), to.getY(), to.getZ())) {
            t = CheckType.WATERWALK;
            s.jesusOst = now;
        }
        else if (dy > 0.05 && Geo.przyScianie(w, to.getX(), to.getY(), to.getZ(), this.pol(p))) t = CheckType.SPIDER;
        else if (Math.abs(dy) < 0.12 && h > 0.08) t = CheckType.AIRWALK;
        if (!this.plugin.panelAktywny(t)) t = CheckType.FLY;
        if (!this.plugin.panelAktywny(t)) return false;
        boolean mocny = to.getY() - s.bazaY > 0.6 || h > 0.1;
        KonfigAC kf = this.plugin.konfigAC();
        if (mocny && t != CheckType.WATERWALK) {
            if (now - s.lotOst > 1000L + pingMs(p)) s.lotOd = now;
            s.lotOst = now;
            if (!this.plugin.kalibracja().testuje(p) && !bedrock(p) && now - s.lotOd >= kf.flyCzasMs()
                    && this.plugin.panelAktywny(CheckType.FLY) && this.banLotu(p, s, powod, now)) {
                this.cofnij(p, s, e, to, true);
                return true;
            }
        }
        return this.wykryj(p, s, e, to, t, powod, true, true);
    }

    private boolean banLotu(Player p, Stan s, String powod, long now) {
        StringBuilder diag = new StringBuilder("powod=" + powod + "; ping=" + p.getPing() + "; ostatnie ticki (y, dy, bok):");
        for (double[] t : s.hist) diag.append(String.format(Locale.US, " %.2f %.3f %.3f |", t[0], t[1], t[2]));
        double sek = (now - s.lotOd) / 1000.0;
        s.lotOd = now;
        return this.plugin.violations().banFlyPotwierdzony(p, this.plugin.data(p), sek, diag.toString());
    }

    // ==================================================================================
    //  POZIOM: speed, strafe
    // ==================================================================================

    /** Predkosc chodzenia ze sprintem wg serwera (efekt Speed, soul speed, itemy). Pamieta wyzsza przez chwile. */
    private double chod(Player p, Stan s, long now) {
        double v = 0.13;
        try {
            AttributeInstance a = p.getAttribute(Attribute.MOVEMENT_SPEED);
            if (a != null) v = p.isSprinting() ? a.getValue() : a.getValue() * 1.3;
        } catch (Throwable ignore) {}
        if (v >= s.predMax || now > s.predMaxDo) {
            s.predMax = v;
            s.predMaxDo = now + 1000L + pingMs(p);
        }
        return Math.max(v, s.predMax);
    }

    private boolean poziom(Player p, Stan s, PlayerMoveEvent e, Location to, double dx, double dy, double dz, double h,
                           boolean zTo, int env, long now) {
        World w = to.getWorld();
        double pol = this.pol(p);
        if (++s.bezSkoku > 1000) s.bezSkoku = 1000;
        double chod = this.chod(p, s, now);
        double skala = Math.max(1.0, chod / 0.13);
        if ((env & s.env & Geo.WODA) != 0 && ((env | s.env) & Geo.TLOK) == 0 && now >= s.kbDo) return this.woda(p, s, e, to, h, skala);
        if (((env | s.env) & (Geo.WODA | Geo.PAJECZYNA | Geo.SNIEG | Geo.TLOK | Geo.NIEZALADOWANY)) != 0) {
            s.nadmiar = Math.max(0.0, s.nadmiar - 0.05);
            s.strafe = 0.0;
            return false;
        }
        boolean odrzut = now < s.kbDo;
        double wPowietrzu = s.h * 0.91 + PRZYSP_POWIETRZE;
        double pred;
        if (s.ziemia) {
            double slip = Geo.sliskosc(w, s.x, s.y, s.z, pol);
            double a = chod * 0.98 * (0.21600002 / (slip * slip * slip));
            pred = s.h * slip * 0.91 + a;
            // pierwszy tick po ladowaniu: klient mogl byc jeszcze ulamek kratki nad ziemia
            // (tarcie jeszcze powietrzne, a przyspieszenie juz z ziemi - tak dziala ciagly sprint-skok)
            if (s.nZiemia <= 1) pred = Math.max(pred, s.h * 0.91 + a);
            boolean wybicie = dy > 0.1 || !zTo && dy > 0.0;
            if (!wybicie && s.bezSkoku >= 9 && h > pred && Geo.sufit(w, s.x, s.y, s.z, pol, this.wys(p))) wybicie = true;
            if (wybicie) {
                pred += SPRINT_SKOK;
                s.bezSkoku = 0;
            }
        } else {
            pred = wPowietrzu;
            if (p.isOnGround()) pred = Math.max(pred, s.h * 0.546 + chod);
        }
        KonfigAC kf = this.plugin.konfigAC();
        double prog = kf.speedNadmiar + Math.min(0.2, pingMs(p) / 1500.0);
        // odrzut zuzywamy dopiero wtedy, gdy jest naprawde potrzebny (drobne roznice zbiera nadmiar)
        if (odrzut && s.tokH > 0 && h > pred + 0.03 && s.nadmiar + h - pred > kf.speedNadmiar * 0.8) {
            double zOdrzutu = s.kbH + chod + SPRINT_SKOK + 0.1;
            if (h <= zOdrzutu) {
                pred = Math.max(pred, zOdrzutu);
                --s.tokH;
            }
        }
        double ponad = h - pred;
        if (ponad > 0.01 && ponad < 0.25) ponad -= this.popychanie(p);
        double przed = s.nadmiar;
        if (ponad > 0.003) s.nadmiar += ponad;
        else s.nadmiar = Math.min(prog * 0.9, Math.max(0.0, s.nadmiar - 0.004 - Math.min(0.02, Math.max(0.0, -ponad) * 0.1)));     // po lagu prog znow maleje

        boolean slisko = s.ziemia && Geo.lod(w, s.x, s.y, s.z, pol);
        double podloga = (slisko ? kf.speedLod : (s.ziemia && zTo ? kf.speedZiemia : kf.speedPowietrze));
        String metryka = s.ziemia && zTo ? "speed-ziemia" : "speed-powietrze";
        if (!odrzut) {
            this.plugin.kalibracja().probka(p, metryka, h / skala);
            this.plugin.kalibracja().probka(p, "speed-nadmiar", s.nadmiar);
            if (kf.naukaWlaczona && !slisko) {
                // nauka tylko z ruchu zgodnego z fizyka; moze zaostrzyc prog, nigdy poluzowac
                if (ponad <= 0.003 && h > 0.05) kf.ucz(metryka, h / skala);
                podloga = kf.limitNauka(metryka, podloga, s.ziemia && zTo ? 0.30 : 0.36);
            }
        }
        podloga *= skala;
        if (h <= podloga) s.nadmiar = Math.min(s.nadmiar, prog * 0.9);

        if (s.nadmiar > prog && h > podloga && this.plugin.panelAktywny(CheckType.SPEED)) {
            boolean jeden = przed < 0.12;   // caly nadmiar w jednym ticku = skok pozycji (blink)
            boolean licz = true;
            if (jeden) {
                while (!s.skoki.isEmpty() && now - s.skoki.peekFirst() > 8000L) s.skoki.removeFirst();
                s.skoki.addLast(now);
                licz = s.skoki.size() >= 2;
            }
            String pw = jeden ? String.format(Locale.US, "skok pozycji %.2f kratki w 1 tick (max %.2f)", h, pred)
                    : String.format(Locale.US, "%.2f kr/tick (max %.2f)", h, pred);
            s.nadmiar = prog * 0.7;
            if (this.wykryj(p, s, e, to, CheckType.SPEED, pw, false, licz)) {
                s.nadmiar = prog * 0.7;
                return true;
            }
        }

        // STRAFE: w powietrzu nie da sie gwaltownie skrecic bez utraty predkosci
        if (!s.ziemia && !zTo && s.nPow >= 2 && !odrzut && h > 0.2 && s.h > 0.2) {
            double rx = dx - 0.91 * s.dx, rz = dz - 0.91 * s.dz;
            double skret = Math.sqrt(rx * rx + rz * rz);
            double prog1 = Math.max(0.05, kf.airAccelMax * 0.5);
            if (skret > prog1 && h >= 0.82 * s.h && !Geo.przyScianie(w, to.getX(), to.getY(), to.getZ(), pol)
                    && !Geo.przyScianie(w, s.x, s.y, s.z, pol) && this.popychanie(p) == 0.0) {
                s.strafe += skret;
                if (s.strafe > prog1 * Math.max(2, kf.airPod) * 1.5 && this.plugin.panelAktywny(CheckType.STRAFE)) {
                    s.strafe = 0.0;
                    if (this.wykryj(p, s, e, to, CheckType.STRAFE,
                            String.format(Locale.US, "ostry skret w powietrzu bez utraty predkosci (%.2f)", skret), false, true)) return true;
                }
            } else {
                s.strafe = Math.max(0.0, s.strafe - 0.02);
            }
        }
        return false;
    }

    /**
     * Jesus zanurzony o wlos: gra uznaje, ze gracz jest w wodzie, wiec grawitacja prawie nie dziala, ale i tak w kazdym
     * ticku lekko go topi (albo skok wypycha w gore). Rowna wysokosc przez wiele tickow w ruchu daje tylko cheat.
     */
    private boolean poPowierzchni(Player p, Stan s, PlayerMoveEvent e, Location to, double dy, double h, boolean zTo, int env, long now) {
        boolean plasko = (env & Geo.BEZ_GRAWITACJI) == Geo.WODA && (s.env & Geo.WODA) != 0 && !zTo && Math.abs(dy) < 0.002 && h > 0.05
                && !p.isSwimming() && now >= s.kbDo && now >= s.efektDo && now >= s.blokiDo
                && !p.hasPotionEffect(PotionEffectType.LEVITATION) && !p.hasPotionEffect(PotionEffectType.SLOW_FALLING);
        if (!plasko) { s.plasko = 0; return false; }
        if (++s.plasko < Math.max(8, this.plugin.konfigAC().waterPod + 3)) return false;
        s.plasko = 0;
        if (!this.plugin.panelAktywny(CheckType.WATERWALK) || Geo.stoiNaBycie(p, to.getX(), to.getY(), to.getZ())) return false;
        // skok trzymany pod sufitem (tunel z woda) tez daje rowna wysokosc
        if (!Geo.wolne(to.getWorld(), to.getX(), to.getY() + 0.1, to.getZ(), this.pol(p), this.wys(p))) return false;
        s.jesusOst = now;
        return this.wykryj(p, s, e, to, CheckType.WATERWALK, "sunie po wodzie jak po ziemi", true, true);
    }

    /** Plywanie: najwyzej ok. 0.28 kr/tick z najlepszymi butami, z pradem troche wiecej. Rozped z ladu szybko znika. */
    private boolean woda(Player p, Stan s, PlayerMoveEvent e, Location to, double h, double skala) {
        s.strafe = 0.0;
        if (p.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE)) { s.nadmiar = 0.0; return false; }
        double ponad = h - Math.max(0.45 * skala, s.h * 0.91 + 0.04);
        if (ponad <= 0.0) { s.nadmiar = Math.max(0.0, s.nadmiar - 0.05); return false; }
        s.nadmiar += ponad;
        double prog = this.plugin.konfigAC().speedNadmiar + Math.min(0.2, pingMs(p) / 1500.0);
        if (s.nadmiar <= prog) return false;
        s.nadmiar = prog * 0.7;
        return this.wykryj(p, s, e, to, CheckType.SPEED, String.format(Locale.US, "%.2f kr/tick w wodzie", h), false, true);
    }

    /** Inni gracze i moby wpychaja sie w siebie (do 0.05 na tick od kazdego). */
    private double popychanie(Player p) {
        int ile = 0;
        try {
            for (Entity en : p.getNearbyEntities(0.7, 0.5, 0.7)) {
                if (en instanceof LivingEntity && ++ile >= 3) break;
            }
        } catch (Throwable ignore) {}
        return ile * 0.06;
    }

    // ==================================================================================
    //  TIMER: ile czasu gry wykorzystal klient wobec prawdziwego zegara
    // ==================================================================================

    private void timerSaldo(Player p, Stan s, long now) {
        long minelo = now - s.ostRuch;
        s.ostRuch = now;
        // dluga cisza = postoj albo lag; zalegle pakiety przyjda naraz, wiec dajemy kredyt, ktory szybko znika
        if (minelo > 75L) {
            s.przerwaMs = Math.min(5000.0, minelo + (now - minelo < s.przerwaDo ? s.przerwaMs : 0.0));     // lag bywa poszarpany na kilka przerw
            s.przerwaDo = Math.max(s.przerwaDo, now + Math.min(1500L, 200L + 2L * minelo));     // krotka przerwa = krotki kredyt
        }
        if (minelo > 250L) { s.okno.clear(); s.lagOst = now; }
        // sam postoj nie daje kredytu, tylko prawdziwy lag, a ten widac po odpowiedziach na nasze pingi. Inaczej cheat
        // stawal na chwile i dostawal kilka sekund przyspieszenia za darmo
        Pakiety.Strumien str = this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
        long lag = str == null ? -1L : str.lagMs(now);
        double przerwa = lag < 0L ? s.przerwaMs : Math.min(s.przerwaMs, lag + 250.0);
        if (minelo > 250L && lag >= 0L && lag < 180L) s.lagOst = 0L;
        double kredyt = ZAPAS_TIMERA_MS + (now < s.przerwaDo ? przerwa : 0.0);
        s.saldo = Math.max(-kredyt, s.saldo - minelo) + 49.75;
        s.okno.addLast(now);
        while (!s.okno.isEmpty() && now - s.okno.peekFirst() > 3000L) s.okno.removeFirst();
        if (this.plugin.lagging()) { s.saldo = Math.min(s.saldo, -ZAPAS_TIMERA_MS); s.okno.clear(); }
    }

    /** Czy tempo gry liczymy z samych pakietow (dokladnie). Wtedy to przyblizone liczenie ze zdarzen nie jest potrzebne. */
    private boolean dokladnyZegar(Player p, long now) {
        Pakiety.Strumien str = this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
        return str != null && str.lagMs(now) >= 0L && (str.stary || this.plugin.data(p).dokladnyTimer);
    }

    private boolean timer(Player p, Stan s, PlayerMoveEvent e, Location to, long now) {
        double okno = s.okno.isEmpty() ? 0.0 : now - s.okno.peekFirst();
        double tempo = okno >= 1500.0 ? (s.okno.size() - 1) * 50.0 / okno : 0.0;
        if (tempo > 0.0) this.plugin.kalibracja().probka(p, "timer-ratio", tempo);
        if (s.saldo <= 60.0 || !this.plugin.panelAktywny(CheckType.TIMER) || this.dokladnyZegar(p, now)) return false;
        KonfigAC kf = this.plugin.konfigAC();
        if (tempo > 0.0 && tempo < kf.timerDeny) return false;
        s.saldo -= 50.0;
        while (!s.odrzucone.isEmpty() && now - s.odrzucone.peekFirst() > 5000L) s.odrzucone.removeFirst();
        s.odrzucone.addLast(now);
        boolean poLagu = now - s.lagOst < 4500L;
        boolean licz = !poLagu && (tempo >= kf.timerBan || s.odrzucone.size() >= 8);
        String pw = tempo > 0.0 ? String.format(Locale.US, "gra x%.2f szybciej niz normalnie", tempo)
                : String.format(Locale.US, "wysyla ruchy za szybko (%.1f s do przodu)", (s.saldo + ZAPAS_TIMERA_MS) / 1000.0);
        return this.wykryj(p, s, e, to, CheckType.TIMER, pw, false, licz);
    }

    // ==================================================================================
    //  RESZTA CHECKOW RUCHU
    // ==================================================================================

    /** Serwer musi widziec ten sam upadek co my. Klient klamiacy "stoje na ziemi" zeruje go w locie. */
    private void nofall(Player p, Stan s, double y, double dy, boolean zTo, int env, long now) {
        if (this.bezUpadku(p, s, env, now)) {
            s.spadek = 0.0;
            return;
        }
        KonfigAC kf = this.plugin.konfigAC();
        double widzi = p.getFallDistance();
        if (s.spadek >= kf.nofallMin && widzi < Math.min(kf.nofallFalldistMax, s.spadek - 2.0) && dy < -0.3
                && this.plugin.panelAktywny(CheckType.NOFALL) && !this.usprawiedliwiony(p, s, new Location(p.getWorld(), s.x, s.y, s.z), now)) {
            // oddajemy prawdziwy upadek: gra sama zada nalezne obrazenia
            boolean tester = this.plugin.kalibracja().testuje(p);
            if (!tester) p.setFallDistance((float) s.spadek);
            if (!tester && now - s.nofallOst > 700L) {
                s.nofallOst = now;
                String pw = String.format(Locale.US, "ukrywa upadek (spadl %.1f, serwer widzial %.1f)", s.spadek, widzi);
                if (bedrock(p)) this.plugin.violations().blokada(p, this.plugin.data(p), CheckType.NOFALL, pw);
                else this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.NOFALL, pw);
            }
        }
        this.spadek(p, s, dy, zTo, env, now);
    }

    private boolean bezUpadku(Player p, Stan s, int env, long now) {
        return (env & Geo.BEZ_GRAWITACJI) != 0 || p.hasPotionEffect(PotionEffectType.SLOW_FALLING)
                || p.hasPotionEffect(PotionEffectType.LEVITATION) || now < s.efektDo;
    }

    /** Dolicza ten ruch do upadku tak samo, jak robi to serwer. */
    private void spadek(Player p, Stan s, double dy, boolean zTo, int env, long now) {
        // serwer tez zeruje upadek, gdy gracz rusza w gore (np. dostal cios w locie)
        if (zTo || dy > 0.0 || this.bezUpadku(p, s, env, now)) s.spadek = 0.0;
        else s.spadek -= dy;
    }

    /**
     * AntiKB. Po odrzucie z sila w gore klient MUSI w ktoryms ticku ruszyc w gore z mniej wiecej ta sila -
     * gracz nie ma na to wplywu. Kto cztery razy ani drgnal (a w tym czasie normalnie sie ruszal), blokuje odrzut.
     */
    private void antyOdrzut(Player p, Stan s, Location to, double dy, int env, long now) {
        if (s.abkDo == 0L) return;
        if ((env & Geo.BEZ_GRAWITACJI) != 0 || this.plugin.lagging()) { s.abkDo = 0L; return; }
        s.abkMax = Math.max(s.abkMax, dy);
        KonfigAC kf = this.plugin.konfigAC();
        if (s.abkMax >= kf.kbCzesc * s.abkV) {
            s.abkDo = 0L;
            s.abkZle = Math.max(0, s.abkZle - 1);
            return;
        }
        if (now <= s.abkDo) return;
        boolean pewne = now - s.abkDo < 200L && s.abkZycie >= 6
                && !Geo.sufit(to.getWorld(), to.getX(), to.getY(), to.getZ(), this.pol(p), this.wys(p));
        s.abkDo = 0L;
        if (!pewne || ++s.abkZle < kf.kbIle || !this.plugin.panelAktywny(CheckType.VELOCITY)) return;
        s.abkZle = kf.kbIle / 2;
        this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.VELOCITY,
                String.format(Locale.US, "ignoruje odrzut (powinno go podrzucic %.2f, ruszyl sie %.2f)", s.abkV, Math.max(0.0, s.abkMax)));
    }

    private boolean phase(Player p, Stan s, PlayerMoveEvent e, Location to, double h, long now) {
        if (e == null || h < 0.02) return false;
        if (!Geo.wBloku(to.getWorld(), to.getX(), to.getY(), to.getZ(), this.wys(p)) || now < s.blokiDo) {
            s.phase = 0;
            s.phaseDroga = 0.0;
            return false;
        }
        ++s.phase;
        s.phaseDroga += h;
        if (s.phase < Math.max(2, this.plugin.konfigAC().phasePod) || s.phaseDroga < 1.0 || !this.plugin.panelAktywny(CheckType.PHASE)) return false;
        s.phase = Math.max(1, this.plugin.konfigAC().phasePod - 1);     // kolejny krok w bloku = od razu cofniecie
        s.phaseDroga = 1.0;
        return this.wykryj(p, s, e, to, CheckType.PHASE, "przechodzi przez bloki", true, true);
    }

    private boolean krokNaBlok(Player p, Stan s, PlayerMoveEvent e, Location to, double dy, boolean zTo, int env, long now) {
        if (e == null || !zTo || !s.ziemia || dy < 0.6 || !this.plugin.panelAktywny(CheckType.STEP)) return false;
        if (((env | s.env) & Geo.BEZ_GRAWITACJI) != 0 || now < s.kbDo && s.tokV > 0) return false;
        double max = this.plugin.konfigAC().stepMax;
        try {
            AttributeInstance a = p.getAttribute(Attribute.STEP_HEIGHT);
            if (a != null) max = Math.max(max, a.getValue() + 0.1);
        } catch (Throwable ignore) {}
        if (dy <= max || s.maxSpad > 0.1 && Geo.odbija(to.getWorld(), s.x, s.y, s.z, this.pol(p))) return false;
        if (this.usprawiedliwiony(p, s, to, now)) return false;
        return this.wykryj(p, s, e, to, CheckType.STEP, String.format(Locale.US, "wszedl na %.2f kratki bez skoku", dy), false, true);
    }

    private boolean drabina(Player p, Stan s, PlayerMoveEvent e, Location to, double dy, int env, long now) {
        KonfigAC kf = this.plugin.konfigAC();
        if (e == null || (env & s.env & Geo.DRABINA) == 0 || (env & (Geo.WODA | Geo.RUSZTOWANIE)) != 0 || dy <= kf.climbMax
                || dy < s.dy - 0.02 || now < s.kbDo || p.hasPotionEffect(PotionEffectType.LEVITATION)) {
            s.climb = 0;
            return false;
        }
        if (++s.climb < Math.max(2, kf.climbPod) || !this.plugin.panelAktywny(CheckType.FASTCLIMB)) return false;
        s.climb = 0;
        return this.wykryj(p, s, e, to, CheckType.FASTCLIMB, String.format(Locale.US, "za szybko po drabinie (%.2f, normalnie 0.12)", dy), false, true);
    }

    private boolean siec(Player p, Stan s, PlayerMoveEvent e, Location to, double dy, double h, int env, long now) {
        if ((env & Geo.PAJECZYNA) == 0) { s.web = 0; s.webObecny = 0; return false; }
        ++s.webObecny;
        double max = this.plugin.konfigAC().webPredkosc * Math.max(1.0, this.chod(p, s, now) / 0.13);
        boolean weaving = false;
        try {
            for (PotionEffect pe : p.getActivePotionEffects()) if (pe.getType().getKey().getKey().equals("weaving")) weaving = true;
        } catch (Throwable ignore) {}
        if (weaving) max *= 2.0;
        if (s.webObecny <= 3 || Math.abs(dy) > 0.08 || h <= max || now < s.kbDo) { s.web = 0; return false; }
        if (++s.web < 4 || !this.plugin.panelAktywny(CheckType.WEBBYPASS)) return false;
        s.web = 2;
        return this.wykryj(p, s, e, to, CheckType.WEBBYPASS, String.format(Locale.US, "biegnie w pajeczynie (%.2f kr/tick)", h), false, true);
    }

    /** Zdarzenie ruchu laczy czasem kilka drobnych tickow w jeden. Z pakietow wiemy, jak szybki byl kazdy z nich. */
    private void rozbij(Stan s, Pakiety.Strumien str, Location to, double dy, double h) {
        List<double[]> poz = str == null ? null : str.krokiDo(to.getX(), to.getY(), to.getZ());
        s.vPrzed = s.vKrok;
        s.kroki.clear();
        if (poz != null && poz.size() <= 8 && !Double.isNaN(s.kx)) {
            double x = s.kx, y = s.ky, z = s.kz;
            for (double[] k : poz) {
                s.kroki.add(new double[]{Math.hypot(k[0] - x, k[2] - z), k[1] - y});
                x = k[0]; y = k[1]; z = k[2];
            }
        } else {
            s.kroki.add(new double[]{h, dy});
            if (Double.isNaN(s.kx)) s.vPrzed = s.h;
        }
        s.vKrok = s.kroki.get(s.kroki.size() - 1)[0];
        s.kx = to.getX(); s.ky = to.getY(); s.kz = to.getZ();
    }

    /**
     * NoSlow: jedzenie, picie, tarcza, luk czy kusza zostawiaja graczowi 20% sily nog. Rozped sprzed uzycia i zwykly
     * sprint-skok sa w porzadku (gra na nie pozwala), dlatego liczy sie samo przyspieszenie: tyle, ile gracz przybral
     * ponad to, co wynika z poprzedniego ticku.
     */
    private boolean uzywanie(Player p, Stan s, PlayerMoveEvent e, Location to, boolean zTo, int env, long now) {
        if (!p.isHandRaised() || !this.plugin.panelAktywny(CheckType.NOSLOW)) { s.use = Math.max(0.0, s.use - 0.02); return false; }
        try {
            // przedmiot, ktorego uzycia klient sam nie zaczal, spowalnia go dopiero, gdy serwer mu o tym powie
            if (p.getActiveItemUsedTime() * 50L < pingMs(p) + 150L || p.getActiveItem().getType().name().contains("SPEAR")) return false;
        } catch (Throwable ignore) {}
        if (now < s.kbDo || now < s.blokiDo || bedrock(p)
                || ((env | s.env) & (Geo.WODA | Geo.PAJECZYNA | Geo.SNIEG | Geo.TLOK | Geo.NIEZALADOWANY)) != 0) return false;
        World w = to.getWorld();
        double slip = Geo.sliskosc(w, s.x, s.y, s.z, this.pol(p));
        double nogi = 0.98 * 0.2 * 1.4143;          // na ukos sily obu klawiszy sie dodaja
        double naZiemi = this.chod(p, s, now) * nogi * (0.21600002 / (slip * slip * slip)), wPow = PRZYSP_POWIETRZE * nogi;
        double v = s.vPrzed, najw = 0.0, dozw = 0.0, tlok = -1.0;
        for (int i = 0; i < s.kroki.size(); ++i) {
            double h = s.kroki.get(i)[0], dy = s.kroki.get(i)[1], pred;
            boolean ziemia = i == 0 ? s.ziemia : zTo, wybicie = false;
            if (ziemia) {
                pred = v * slip * 0.91 + naZiemi;
                if (s.nZiemia <= 1) pred = Math.max(pred, v * 0.91 + naZiemi);
                if (dy > 0.1 || !zTo && dy > 0.0 || s.bezSkoku >= 9 && h > pred + 0.05 && Geo.sufit(w, s.x, s.y, s.z, this.pol(p), this.wys(p))) {
                    pred += SPRINT_SKOK;
                    wybicie = true;
                }
            } else {
                pred = v * 0.91 + wPow;
                if (p.isOnGround()) pred = Math.max(pred, v * slip * 0.91 + naZiemi);
            }
            double ponad = h - pred;
            if (ponad > 0.002) {
                if (tlok < 0.0) tlok = this.popychanie(p);
                ponad -= tlok;
            }
            if (ponad > 0.002) s.use += ponad;
            else if (!wybicie) s.use = Math.max(0.0, s.use - 0.003 - Math.min(0.02, Math.max(0.0, -ponad) * 0.1));
            if (h > najw) { najw = h; dozw = pred; }
            v = h;
        }
        this.plugin.kalibracja().probka(p, "noslow-nadmiar", s.use);
        double prog = this.plugin.konfigAC().noslowNadmiar + Math.min(0.1, pingMs(p) / 3000.0);
        if (s.use <= prog) return false;
        s.use = prog * 0.8;
        if (now - s.useOst < 5000L && !this.plugin.kalibracja().testuje(p)) {
            try { p.clearActiveItem(); } catch (Throwable ignore) {}        // drugi raz: przerywamy tez samo jedzenie
        }
        s.useOst = now;
        return this.wykryj(p, s, e, to, CheckType.NOSLOW, String.format(Locale.US, "biegnie, uzywajac przedmiotu (%.2f kr/tick, max %.2f)", najw, dozw), false, true);
    }

    /**
     * Ruch z otwarta skrzynia/menu. Klient bez cheatow zatrzymuje sie po otwarciu okna, wiec liczy sie
     * tylko RÓWNY bieg po ziemi dlugo po otwarciu, a nie poslizg z rozpedu.
     */
    private boolean menu(Player p, Stan s, PlayerMoveEvent e, Location to, double h, boolean zTo, int env, long now) {
        if (s.oknoOd == 0L) { s.inv = 0; return false; }
        InventoryType t;
        try { t = p.getOpenInventory().getTopInventory().getType(); }
        catch (Throwable x) { t = InventoryType.CRAFTING; }
        if (t == InventoryType.CRAFTING || t == InventoryType.CREATIVE) { s.oknoOd = 0L; s.inv = 0; return false; }
        if (now - s.oknoOd < 700L + 2L * pingMs(p) || now < s.kbDo || !zTo || !s.ziemia || h < 0.15 || h < s.h * 0.95
                || (env & (Geo.WODA | Geo.TLOK)) != 0 || this.popychanie(p) > 0.0) { s.inv = 0; return false; }
        if (++s.inv < 6 || !this.plugin.panelAktywny(CheckType.INVMOVE)) return false;
        s.inv = 0;
        return this.wykryj(p, s, e, to, CheckType.INVMOVE, String.format(Locale.US, "biegnie z otwartym oknem (%.2f kr/tick)", h), false, true);
    }

    // ==================================================================================
    //  REAKCJA
    // ==================================================================================

    private static boolean bedrock(Player p) { return p.getUniqueId().getMostSignificantBits() == 0L; }

    /**
     * Pokaz wykrycie i cofnij gracza.
     * @param naZiemie cofnij na ostatnia prawdziwa ziemie (lot), inaczej na poprzednia pozycje
     * @param licz     czy wykrycie liczy sie do bana (false = samo cofniecie widoczne na alertach)
     */
    private boolean wykryj(Player p, Stan s, PlayerMoveEvent e, Location to, CheckType t, String powod, boolean naZiemie, boolean licz) {
        if (!this.plugin.panelAktywny(t)) return false;
        if (this.plugin.kalibracja().testuje(p)) {
            // trwa test cheatow: mierzymy, ale nie przeszkadzamy i nie karzemy
            this.plugin.debug(p, "<aqua>[test]</aqua> " + t.nazwaAlert() + ": " + powod);
            s.antyG = 0.0;
            return false;
        }
        if (licz && !bedrock(p)) this.plugin.violations().alertRuchBan(p, this.plugin.data(p), t, powod);
        else this.plugin.violations().blokada(p, this.plugin.data(p), t, powod);
        this.cofnij(p, s, e, to, naZiemie);
        return true;
    }

    private void cofnij(Player p, Stan s, PlayerMoveEvent e, Location to, boolean naZiemie) {
        World w = to.getWorld();
        double pol = this.pol(p), wys = this.wys(p);
        double cx = s.x, cy = s.y, cz = s.z;
        boolean ziemia = false;
        if (naZiemie) {
            double ddx = s.bx - to.getX(), ddz = s.bz - to.getZ();
            boolean blisko = s.maBezp && ddx * ddx + ddz * ddz < 24.0 * 24.0;
            // kto jest PONIZEJ ostatniej ziemi (spada w przepasc), nie dostaje darmowego powrotu na gore
            if (blisko && to.getY() >= s.by - 0.5 && Geo.podparty(w, s.bx, s.by, s.bz, pol) && Geo.wolne(w, s.bx, s.by, s.bz, pol, wys)) {
                cx = s.bx; cy = s.by; cz = s.bz;
                ziemia = true;
            } else if (Geo.wolne(w, cx, cy - 0.6, cz, pol, wys + 0.6)) {
                cy -= 0.6;
            }
        }
        Location cel = Geo.kopia(w, cx, cy, cz, to);
        long now = System.currentTimeMillis();
        s.wlasne = true;
        if (e != null) {
            e.setTo(cel);
        } else {
            p.teleport(cel, PlayerTeleportEvent.TeleportCause.PLUGIN);
            s.wlasne = false;
        }
        s.czekajDo = now + 2L * pingMs(p) + 300L;
        s.cofnietoOst = now;
        s.x = cx; s.y = cy; s.z = cz;
        s.dx = s.dy = s.dz = s.h = 0.0;
        s.kx = Double.NaN;
        s.vKrok = 0.0;
        s.ruchWTicku = true;
        s.ziemia = ziemia || Geo.podparty(w, cx, cy, cz, pol);
        s.nZiemia = s.ziemia ? 1 : 0;
        s.env = Geo.srodowisko(w, cx, cy, cz, pol, wys);
        if (naZiemie || s.ziemia) s.antyG = 0.0;    // cofniecie w bok nie kasuje dowodow na wiszenie
        s.skokPoCof = false;
        s.nadWoda = 0;
        s.plasko = 0;
        s.strafe = 0.0;
        s.tokV = s.tokH = 0;
        s.abkDo = 0L;
        s.maxSpad = 0.0;
        s.tolerancja = 0;
        s.spadek = 0.0;
        if (s.ziemia) {
            s.wPow = false;
            s.poWyjsciu = false;
            s.bazaY = cy;
        } else {
            // zostaje w powietrzu: od tej chwili moze juz tylko spadac
            s.wPow = true;
            s.nPow = 1;
            s.szczyt = cy;
            s.symV = 0.0;
            s.trzymaj = 1;
            s.czysteWybicie = false;
            if (!naZiemie && now - s.skokPoCofOst > 1500L) {
                double[] lot = lotWGore(this.vSkoku(p, s, now), this.grawitacja(p));
                s.skokPoCof = true;
                s.skokPoCofOst = now;
                s.szczyt = cy + lot[0];
                s.trzymaj = (int) lot[1] + pingTicki(p) + 3;
            }
        }
    }

    /** Zamrozony gracz stoi w miejscu; dalsze proby lotu nadal licza sie do bana za lot. */
    private void zamrozony(PlayerMoveEvent e, Player p, Stan s, Location from, Location to, boolean ruszyl) {
        if (!s.ma) this.ustaw(s, p, from);
        s.abkDo = 0L;
        if (ruszyl) {
            long now = System.currentTimeMillis();
            double dy = to.getY() - from.getY();
            boolean wPowietrzu = !Geo.podparty(to.getWorld(), to.getX(), to.getY(), to.getZ(), this.pol(p))
                    && (Geo.srodowisko(to.getWorld(), to.getX(), to.getY(), to.getZ(), this.pol(p), this.wys(p)) & Geo.BEZ_GRAWITACJI) == 0;
            // po cofnieciu zwykly gracz co najwyzej podskoczy albo spada; lot trzyma wysokosc lub idzie wyzej
            if (wPowietrzu && !s.ziemia && dy >= -0.02 && now - s.lotOst < 1000L + pingMs(p)
                    && !p.hasPotionEffect(PotionEffectType.LEVITATION)) {
                s.lotOst = now;
                if (now - s.lotOd >= this.plugin.konfigAC().flyCzasMs() && this.plugin.panelAktywny(CheckType.FLY)) {
                    this.banLotu(p, s, "leci mimo zablokowania", now);
                }
            }
            s.wlasne = true;
            e.setTo(Geo.kopia(from.getWorld(), from.getX(), from.getY(), from.getZ(), to));
            this.ustaw(s, p, from);
            if (!s.ziemia) { s.wPow = true; s.nPow = 1; s.szczyt = from.getY(); s.symV = 0.0; s.trzymaj = 1; s.czysteWybicie = false; }
            s.czekajDo = now + 2L * pingMs(p) + 300L;
        }
        try {
            p.sendActionBar(pl.bellhub.ac.util.Kolory.tekst(pl.bellhub.ac.util.Kolory.mm(
                    "&c&l\u26D4 ZABLOKOWANY &7przez &c&l" + this.plugin.konfigAC().nazwaAC.toUpperCase())));
        } catch (Exception ignore) {}
    }

    // ==================================================================================
    //  ZDARZENIA, KTORE LEGALNIE ZMIENIAJA RUCH
    // ==================================================================================

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        this.stany.remove(e.getPlayer().getUniqueId());
        this.stan(e.getPlayer());       // karencja liczy sie od wejscia, a nie od pierwszego ruchu
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        this.stany.remove(e.getPlayer().getUniqueId());
        this.dziennik.zamknij(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) { this.nowaPozycja(e.getPlayer(), 1500L); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwiat(PlayerChangedWorldEvent e) { this.nowaPozycja(e.getPlayer(), 1500L); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTryb(PlayerGameModeChangeEvent e) { this.stan(e.getPlayer()).wolnyDo = System.currentTimeMillis() + 800L + pingMs(e.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWysiadka(VehicleExitEvent e) {
        if (e.getExited() instanceof Player) {
            Player p = (Player) e.getExited();
            this.stan(p).wolnyDo = System.currentTimeMillis() + 700L + pingMs(p);
        }
    }

    private void nowaPozycja(Player p, long grace) {
        Stan s = this.stan(p);
        s.ma = false;
        s.abkDo = 0L;
        s.maBezp = false;
        s.wPow = false;
        s.poWyjsciu = true;
        s.nadmiar = 0.0;
        s.antyG = 0.0;
        s.spadek = 0.0;
        s.graceDo = Math.max(s.graceDo, System.currentTimeMillis() + grace + 2L * pingMs(p));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        Stan s = this.stan(p);
        if (s.wlasne) {          // to nasze cofniecie - cheater nie dostaje za nie ani chwili spokoju
            s.wlasne = false;
            return;
        }
        Location to = e.getTo();
        long now = System.currentTimeMillis();
        s.czekajDo = now + 2L * pingMs(p) + 300L;
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.UNKNOWN && s.ma && to != null && to.getWorld() == p.getWorld()
                && Math.abs(to.getX() - s.x) < 2.0 && Math.abs(to.getY() - s.y) < 2.0 && Math.abs(to.getZ() - s.z) < 2.0) {
            // drobna korekta samej gry ("moved wrongly") - bez taryfy ulgowej, tylko nowa pozycja
            boolean pow = s.wPow;
            double szczyt = s.szczyt, symV = s.symV, baza = s.bazaY;
            int trzymaj = s.trzymaj, n = s.nPow;
            this.ustaw(s, p, to);
            if (!s.ziemia && pow) {
                s.wPow = true; s.poWyjsciu = false; s.szczyt = szczyt; s.symV = symV; s.trzymaj = trzymaj; s.nPow = Math.min(n, 1); s.bazaY = baza;
            }
            return;
        }
        this.nowaPozycja(p, 700L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVelocity(PlayerVelocityEvent e) {
        Vector v = e.getVelocity();
        Player p = e.getPlayer();
        // przy zwyklym ciosie to zdarzenie niesie predkosc sprzed odrzutu; prawdziwa jest w pakiecie
        Pakiety.Strumien str = this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
        if (str != null && str.widziOdrzut) return;
        this.odepchniety(p, this.stan(p), v.getY(), Math.sqrt(v.getX() * v.getX() + v.getZ() * v.getZ()), null);
    }

    private void odepchniety(Player p, Stan s, double vy, double vh, Pakiety.Strumien.Odrzut o) {
        this.odrzut(p, vy, vh, 1);
        KonfigAC kf = this.plugin.konfigAC();
        if (vy < kf.kbMin || !s.ma || s.abkDo != 0L) return;
        s.abkDo = System.currentTimeMillis() + pingMs(p) * 3L / 2L + kf.kbZapasMs;
        s.abkV = vy;
        s.abkMax = 0.0;
        s.abkZycie = 0;
        s.abkOdrzut = o;
    }

    /** Odrzuty wyslane od ostatniego pakietu gracza. Liczymy je PRZED cisza(), bo wazne jest, jak dlugo gracz juz milczal. */
    private boolean noweOdrzuty(Player p, Stan s) {
        Pakiety.Strumien str = this.plugin.pakiety() == null ? null : this.plugin.pakiety().strumien(p);
        if (str == null || !str.widziOdrzut) return false;
        boolean sa = false;
        for (Pakiety.Strumien.Odrzut o; (o = str.nowyOdrzut()) != null; sa = true) {
            boolean trwa = !s.wDrodze.isEmpty() || o.ms - s.pakKb < 150L;      // poprzedni moze byc jeszcze w drodze
            double v0 = trwa ? s.pakV : 0.0, h0 = trwa ? s.pakH : 0.0;
            s.pakKb = o.ms;
            if (o.dodaje) {
                s.pakV = Math.min(4.0, o.vy + Math.max(Math.max(0.42, s.dy), v0));
                s.pakH = Math.min(4.0, o.vh + Math.max(s.h, h0));
                this.wybuchl(p, s, o);
            } else {
                s.pakV = Math.max(o.vy, v0);
                s.pakH = Math.max(o.vh, h0);
                this.odepchniety(p, s, o.vy, o.vh, o);
            }
            s.wDrodze.add(o);
        }
        return sa;
    }

    /**
     * Odrzut z pakietu wybuchu. Klient dodaje go do predkosci, ktora juz ma, takze do skoku zaczetego przed chwila. Wybuch
     * z pluginu (bomba z eventowki), ktory nie niszczy blokow, nie wywoluje zadnego zdarzenia - widac go tylko tutaj.
     */
    private void wybuchl(Player p, Stan s, Pakiety.Strumien.Odrzut o) {
        if (o.vh > 0.5 && p.isGliding()) s.wybuchLotDo = o.ms + 4000L;
        if (o.vy < 0.0) s.abkDo = 0L;       // dociska do ziemi, wiec poprzedni odrzut moze nie poderwac gracza
        // zwykly wybuch (TNT, krysztal) dolicza juz odrzutWokol
        if (o.ms - s.wybuchOst < 250L && s.pakV <= s.kbV && s.pakH <= s.kbH) return;
        this.odrzut(p, s.pakV, s.pakH, 1);
    }

    /** Odrzuty z pakietow: wyjatek trwa, dopoki klient nie potwierdzi, ze go dostal, i jeszcze chwile potem. */
    private void odrzuty(Player p, Stan s) {
        long now = System.currentTimeMillis();
        if (now < s.wybuchLotDo) this.plugin.data(p).glide.clear();     // rozpedzony wybuchem w locie: elytra wytraca to powoli
        if (s.wDrodze.isEmpty()) return;
        for (java.util.Iterator<Pakiety.Strumien.Odrzut> i = s.wDrodze.iterator(); i.hasNext(); ) {
            Pakiety.Strumien.Odrzut o = i.next();
            long doKiedy = o.doszedl != 0L ? o.doszedl + 450L : now + 300L, zapas = this.plugin.konfigAC().kbZapasMs;
            if (o.doszedl != 0L || now - o.ms > 6000L) i.remove();
            if (o.doszedl == 0L && now - o.ms > 6000L) continue;
            s.kbDo = Math.max(s.kbDo, doKiedy);
            if (s.abkDo != 0L && s.abkOdrzut == o) s.abkDo = Math.max(s.abkDo, o.doszedl != 0L ? o.doszedl + zapas : now + 300L);
        }
    }

    /**
     * Gracz uzyl eventowki (hak, bomba, lod na patyku...). Zamiast wylaczac wykrywanie na kilka sekund
     * podnosimy granice o jednorazowy mocny rzut; samo klikanie eventowka nie pozwala wiec latac.
     */
    public void rzut(Player p) {
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        if (now - s.rzutOst < 1500L) return;
        s.rzutOst = now;
        this.odrzut(p, 1.2, 1.6, 2);
        s.kbDo = Math.max(s.kbDo, now + 1500L + pingMs(p));
    }

    /** Cos popchnelo gracza: podnies granice wysokosci i predkosci o tyle, ile ta sila moze dac. */
    private void odrzut(Player p, double vy, double vh, int ile) {
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        boolean trwa = now < s.kbDo || s.kbDo > s.ostPakiet && now - s.ostPakiet > 150L;   // w czasie laga poprzedni odrzut tez jeszcze czeka
        double kbStare = s.kbV;
        int tokStare = s.tokV;
        s.kbV = trwa ? Math.max(s.kbV, vy) : vy;
        s.kbH = trwa ? Math.max(s.kbH, vh) : vh;
        s.tokV = Math.min(6, (trwa ? s.tokV : 0) + ile);
        s.tokH = Math.min(7, (trwa ? s.tokH : 0) + ile + 1);
        s.kbDo = now + pingMs(p) * 3L / 2L + 500L;
        if (s.wPow) {
            double y0 = p.getLocation().getY();
            double[] lot = lotWGore(Math.max(0.0, vy), this.grawitacja(p));
            // zanim odrzut dojdzie do gracza, zdazy on jeszcze poleciec z dotychczasowa predkoscia
            int n = pingTicki(p) + 4 + (int) Math.min(60L, (now - s.ostPakiet) / 50L);
            double droga = wznios(s.dy, n) + (trwa ? tokStare * wznios(kbStare, n) : 0.0);
            double baza = Math.max(y0, Math.min(s.szczyt, y0 + Math.max(1.3, droga)));
            // slabszy odrzut w trakcie mocnego lotu nie moze obnizyc granicy, bo klient jeszcze o nim nie wie
            s.szczyt = Math.max(s.szczyt, baza + lot[0]);
            s.symV = 0.0;
            s.trzymaj = Math.max(s.trzymaj, (int) lot[1] + pingTicki(p) + 8);
            s.czysteWybicie = false;
        }
    }

    private void odrzutWokol(Location l, double r, double vy, double vh) {
        if (l == null || l.getWorld() == null) return;
        for (Player p : l.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(l) > r * r) continue;
            this.odrzut(p, vy, vh, 2);
            this.stan(p).wybuchOst = System.currentTimeMillis();
        }
    }

    private void zmianaBlokow(Location l) {
        if (l == null || l.getWorld() == null) return;
        long now = System.currentTimeMillis();
        for (Player p : l.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(l) > 36.0) continue;
            Stan s = this.stany.get(p.getUniqueId());
            if (s != null) s.blokiDo = now + pingMs(p) * 3L / 2L + 400L;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWybuch(EntityExplodeEvent e) {
        this.odrzutWokol(e.getLocation(), 10.0, 1.6, 1.8);
        if (!e.blockList().isEmpty()) this.zmianaBlokow(e.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWybuchBloku(BlockExplodeEvent e) {
        this.odrzutWokol(e.getBlock().getLocation(), 12.0, 1.6, 1.8);
        this.zmianaBlokow(e.getBlock().getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPocisk(ProjectileHitEvent e) {
        if (e.getEntity().getType().name().contains("WIND_CHARGE")) this.odrzutWokol(e.getEntity().getLocation(), 6.0, 1.6, 1.5);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBulawa(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player)) return;
        Player p = (Player) e.getDamager();
        try {
            if (p.getInventory().getItemInMainHand().getType() != Material.MACE) return;
        } catch (Throwable t) { return; }
        this.stan(p).spadek = 0.0;      // uderzenie bulawa zeruje upadek
        this.odrzutWokol(e.getEntity().getLocation(), 5.0, 2.2, 1.5);
        this.odrzut(p, 2.2, 1.5, 2);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWedka(PlayerFishEvent e) {
        if (e.getCaught() instanceof Player) this.odrzut((Player) e.getCaught(), 1.0, 1.6, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEfekt(EntityPotionEffectEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        PotionEffectType t = e.getModifiedType();
        if (!t.equals(PotionEffectType.LEVITATION) && !t.equals(PotionEffectType.SLOW_FALLING) && !t.equals(PotionEffectType.JUMP_BOOST)) return;
        Player p = (Player) e.getEntity();
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        s.vSkokuStare = this.vSkoku(p, s, now);
        s.efektDo = now + pingMs(p) * 3L / 2L + 400L;
        if (s.wPow) {
            // po zmianie efektu licz wysokosc od nowa z obecnego miejsca
            s.wPow = false;
            s.poWyjsciu = true;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTlok(BlockPistonExtendEvent e) { this.tlok(e.getBlock().getLocation()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTlokCofka(BlockPistonRetractEvent e) { this.tlok(e.getBlock().getLocation()); }

    private void tlok(Location l) {
        World w = l.getWorld();
        if (w == null) return;
        for (Player p : w.getPlayers()) {
            if (p.getLocation().distanceSquared(l) < 200.0) {
                this.odrzut(p, 1.2, 1.2, 2);
                Stan s = this.stan(p);
                s.blokiDo = System.currentTimeMillis() + pingMs(p) * 3L / 2L + 600L;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onZniszczenie(BlockBreakEvent e) { this.zmianaBlokow(e.getBlock().getLocation()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPostawienie(BlockPlaceEvent e) { this.zmianaBlokow(e.getBlock().getLocation()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSpadajacyBlok(EntityChangeBlockEvent e) { this.zmianaBlokow(e.getBlock().getLocation()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOkno(InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player)) return;
        InventoryType t = e.getInventory().getType();
        if (t == InventoryType.CRAFTING || t == InventoryType.CREATIVE) return;
        this.stan((Player) e.getPlayer()).oknoOd = System.currentTimeMillis();
    }

    // ==================================================================================
    //  SCAFFOLD: most stawiany bez patrzenia na bloki
    // ==================================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMost(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        if (!this.plugin.panelAktywny(CheckType.SCAFFOLD) || this.plugin.pakiety().strumien(p) != null) return;     // dokladniej liczy to Bloki
        GameMode gm = p.getGameMode();
        if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR || Vexorac.bypass(p) || p.isSneaking()) return;
        final Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        if (now < s.graceDo) return;
        Location l = p.getLocation();
        Block b = e.getBlockPlaced();
        double ox = b.getX() + 0.5 - l.getX(), oz = b.getZ() + 0.5 - l.getZ();
        if (b.getY() > Math.floor(l.getY() - 0.4) || ox * ox + oz * oz > 2.6 * 2.6) return;
        KonfigAC kf = this.plugin.konfigAC();
        if (now < s.mostBlokadaDo) {
            e.setCancelled(true);
            this.zglosMost(p, s);
            return;
        }
        s.most.addLast(new double[]{now, l.getX(), l.getZ()});
        while (!s.most.isEmpty() && now - s.most.peekFirst()[0] > kf.scaffoldOknoMs) s.most.removeFirst();
        while (!s.mostZly.isEmpty() && now - s.mostZly.peekFirst() > 4000L) s.mostZly.removeFirst();
        double[] pierwszy = s.most.peekFirst();
        double droga = Math.sqrt((l.getX() - pierwszy[1]) * (l.getX() - pierwszy[1]) + (l.getZ() - pierwszy[2]) * (l.getZ() - pierwszy[2]));
        if (s.most.size() < Math.max(3, kf.scaffoldMin) || droga < 1.5) return;

        // sprint do tylu: biegnie w jedna strone, patrzy w druga (gra na to nie pozwala)
        boolean zly = false;
        if (p.isSprinting() && s.h > 0.2) {
            double yaw = Math.toRadians(l.getYaw());
            double cos = (-Math.sin(yaw) * s.dx + Math.cos(yaw) * s.dz) / s.h;
            if (cos < -0.2) zly = true;
        }
        if (zly) { this.zlyBlok(p, s, now); return; }
        // celownik musi wskazywac blok, do ktorego doklada (sprawdzamy tez 2 ticki pozniej, bo obrot przychodzi po kliknieciu)
        final Vector oko = p.getEyeLocation().toVector();
        final org.bukkit.util.BoundingBox cel = org.bukkit.util.BoundingBox.of(e.getBlockAgainst()).expand(0.35);
        if (patrzy(oko, l.getDirection(), cel)) return;
        final Player pp = p;
        this.plugin.getServer().getScheduler().runTaskLater(this.plugin, () -> {
            if (!pp.isOnline() || patrzy(oko, pp.getLocation().getDirection(), cel)) return;
            this.zlyBlok(pp, s, System.currentTimeMillis());
        }, 2L);
    }

    private static boolean patrzy(Vector oko, Vector kierunek, org.bukkit.util.BoundingBox cel) {
        return cel.contains(oko) || cel.rayTrace(oko, kierunek, 6.0) != null;
    }

    private void zlyBlok(Player p, Stan s, long now) {
        s.mostZly.addLast(now);
        if (s.mostZly.size() < 3) return;
        s.mostZly.clear();
        s.mostBlokadaDo = now + 3000L;
        this.zglosMost(p, s);
    }

    private void zglosMost(Player p, Stan s) {
        if (this.plugin.kalibracja().testuje(p)) return;
        this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.SCAFFOLD, "automatyczny most (stawia bloki, na ktore nie patrzy)");
    }

    // ==================================================================================
    //  PODGLAD (/ac flydebug <nick>)
    // ==================================================================================

    private void podglad(Player p, Stan s, long now, double y, double dy, double h, boolean zTo, int env, String wolny) {
        String linia = String.format(Locale.US, "%d;%b;%b;%d;%.3f;%.3f;%.3f;%.3f;%.3f;%.3f;%.0f;%d;%d;%s", now, p.isOnGround(), zTo, env,
                y, dy, h, s.wPow ? s.szczyt : s.bazaY, s.antyG, s.nadmiar, s.saldo, Math.max(0L, s.kbDo - now), s.tokV, wolny == null ? "" : wolny);
        this.dziennik.zapisz(p, linia);
        if (now - s.debugOst < 500L) return;
        s.debugOst = now;
        this.plugin.debug(p, String.format(Locale.US,
                "<gray>ziemia:<white>%s</white> dy:<white>%.3f</white> bok:<white>%.3f</white> granica Y:<white>%.2f</white> antyG:<white>%.2f</white> nadmiar:<white>%.2f</white> timer:<white>%.0f</white> %s",
                zTo ? "tak" : "nie", dy, h, s.wPow ? s.szczyt : s.bazaY, s.antyG, s.nadmiar, s.saldo,
                wolny == null ? "" : "<yellow>pomijam: " + wolny));
    }
}
