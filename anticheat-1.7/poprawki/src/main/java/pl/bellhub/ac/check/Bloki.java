package pl.bellhub.ac.check;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToDoubleBiFunction;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.bellhub.ac.Vexorac;

/**
 * Wszystko, co gracz robi z blokami: Scaffold, AutoTrap, AutoWeb, SelfTrap, AutoCrystal, AutoAnchor, Nuker i SpeedMine.
 *
 * Zwykly klient nie wybiera bloku dowolnie: puszcza promien z oczu i klika dokladnie w punkt, w ktory trafil. Cheat
 * punkt WYMYSLA (najczesciej rowny srodek sciany), nie patrzy tam, klika kilka blokow w jednym ticku albo sciane,
 * ktorej nie widac. Kazda z tych rzeczy jest w zwyklej grze niemozliwa, wiec blokujemy ja od pierwszego razu.
 */
public final class Bloki implements Listener {
    /** Predkosc kopania bloku na tick (podmieniane w symulatorze). */
    public static ToDoubleBiFunction<Block, Player> predkoscKopania = (b, p) -> b.getBreakSpeed(p);

    private static final class Stawiony {
        final Block blok; final BlockState przed; final Material typ; final ItemStack item; final long ms;
        Stawiony(Block blok, BlockState przed, ItemStack item, long ms) {
            this.blok = blok;
            this.przed = przed;
            this.typ = blok.getType();
            this.item = item;
            this.ms = ms;
        }
    }

    private static final class Stan {
        long blokadaDo, blokadaAlert;
        CheckType blokadaTyp;
        final ArrayDeque<Stawiony> postawione = new ArrayDeque<Stawiony>();
        final Map<String, ArrayDeque<Long>> slady = new HashMap<String, ArrayDeque<Long>>();
        // obroty miedzy kolejnymi blokami
        final ArrayDeque<double[]> seria = new ArrayDeque<double[]>();
        // kopanie
        Block zlyStop;
        long zlyStopDo;
        String zlyStopNuker;            // powod, gdy to Nuker, a nie SpeedMine
        Block kop;
        long kopBlokadaDo, siatkaOst, siatkaPewna;
        final Map<Block, Long> kopGotowe = new HashMap<Block, Long>();      // bloki, ktore klient juz skopal, i do kiedy serwer moze o tym nie wiedziec
        long kopNr;                     // tick klienta, w ktorym zaczal kopac
        final ArrayDeque<Pakiety.Akcja> kopane = new ArrayDeque<Pakiety.Akcja>();   // konce kopania ostatnich blokow
        double kopV, kopNaj, kopDlug;   // kopNaj: predkosc, gdyby stal na ziemi i poza woda (klient i serwer widza to czasem o tick inaczej)
        Pakiety.Akcja startAkcja;       // ostatnie uderzenie w blok i tick serwera, w ktorym przyszlo
        int startTick;
        Material kopNarzedzie;
        Block kotwica;                  // ostatnio postawiona kotwica i kiedy (tick klienta, czas)
        long kotwicaNr, kotwicaMs;

        /** Ile razy ten slad pojawil sie w oknie czasu (razem z tym razem). */
        int ileSladow(String co, long okno) {
            ArrayDeque<Long> q = this.slady.get(co);
            if (q == null) return 0;
            long od = System.currentTimeMillis() - okno;
            int n = 0;
            for (long t : q) if (t >= od) ++n;
            return n;
        }

        int slad(String co, long okno) {
            long t = System.currentTimeMillis();
            ArrayDeque<Long> q = this.slady.computeIfAbsent(co, k -> new ArrayDeque<Long>());
            q.addLast(t);
            while (t - q.peekFirst() > okno) q.removeFirst();
            return q.size();
        }
    }

    private final Vexorac plugin;
    private final Zaufanie zaufanie;
    private final Map<UUID, Stan> stany = new HashMap<UUID, Stan>();

    private final Zasady zasady;

    public Bloki(Vexorac plugin, Zaufanie zaufanie, Zasady zasady) {
        this.plugin = plugin;
        this.zasady = zasady;
        this.zaufanie = zaufanie;
    }

    private Stan stan(Player p) { return this.stany.computeIfAbsent(p.getUniqueId(), k -> new Stan()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) { this.zapomnij(e.getPlayer().getUniqueId()); }

    void zapomnij(UUID id) { this.stany.remove(id); }

    static boolean pomijaj(Player p) {
        GameMode g = p.getGameMode();
        return g == GameMode.CREATIVE || g == GameMode.SPECTATOR || Vexorac.bypass(p) || Pakiety.bedrock(p) || p.isInsideVehicle() || p.isDead();
    }

    // ==================================================================================
    //  KLIKNIECIE W BLOK
    // ==================================================================================

    @EventHandler(priority = EventPriority.LOW)
    public void onKlik(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null) return;
        if (e.getAction() == Action.LEFT_CLICK_BLOCK) { this.kopStart(e, b); return; }
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        final int sciana = numer(e.getBlockFace());
        Pakiety.Akcja a = str == null ? null : str.wez(Pakiety.Typ.BLOK, q -> q.tenBlok(b) && q.sciana == sciana);
        if (pomijaj(p)) return;
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        Material m = e.getItem() == null ? Material.AIR : e.getItem().getType();
        boolean stawia = m.isBlock() && !m.isAir() || m == Material.END_CRYSTAL;
        if (now < s.blokadaDo && stawia) {
            this.odmow(e);
            this.przypomnij(p, s, now);
            return;
        }
        if (a == null) {
            if (str != null) return;                    // klikniecie zrobione przez inny plugin, a nie przez gracza
            a = this.zeZdarzenia(p, e, b, sciana);
            if (a == null) return;
        }
        CheckType typ = this.typ(p, b, e.getBlockFace(), m);
        if (str != null && this.zasady.odmow(p, a, stawia ? "stawia blok" : "klika blok")) { this.odmow(e); return; }
        if (!this.plugin.panelAktywny(typ)) return;
        String zle = this.ocen(p, s, a, b, e.getBlockFace(), typ);
        if (zle == null && typ == CheckType.ANCHOR) zle = this.kotwica(p, s, a, b, e.getBlockFace(), m, str);
        if (zle == null) return;
        if (this.test(p, typ, zle)) return;
        this.odmow(e);
        this.zglos(p, s, typ, zle, stawia);
    }

    /** AutoAnchor: czlowiek musi po postawieniu kotwicy dwa razy zmienic slot i dwa razy kliknac, a na to 3 ticki nie wystarcza. */
    private String kotwica(Player p, Stan s, Pakiety.Akcja a, Block b, BlockFace f, Material m, Pakiety.Strumien str) {
        boolean ticki = str != null && str.prawdziweTicki();
        if (b.getType() == Material.RESPAWN_ANCHOR && m != Material.GLOWSTONE) {
            if (!b.equals(s.kotwica)) return null;
            boolean szybko = ticki ? a.klatka.nr - s.kotwicaNr <= 3L : a.ms - s.kotwicaMs <= 150L && this.lag(p) < 150L;
            if (szybko && this.zaufanie.zle("kotwica", p.getUniqueId())) return "stawia, ładuje i odpala kotwicę szybciej, niż potrafi człowiek";
            return null;
        }
        if (m == Material.RESPAWN_ANCHOR) {
            s.kotwica = zastepowalny(b) ? b : b.getRelative(f);
            s.kotwicaNr = a.klatka.nr;
            s.kotwicaMs = a.ms;
        }
        return null;
    }

    private void odmow(PlayerInteractEvent e) {
        e.setUseInteractedBlock(Event.Result.DENY);
        e.setUseItemInHand(Event.Result.DENY);
        e.setCancelled(true);
    }

    private Pakiety.Akcja zeZdarzenia(Player p, PlayerInteractEvent e, Block b, int sciana) {
        Location h = e.getInteractionPoint();
        if (h == null) return null;
        Pakiety.Akcja a = new Pakiety.Akcja(Pakiety.Typ.BLOK, new Pakiety.Klatka(0L, 0L), System.currentTimeMillis());
        a.x = b.getX(); a.y = b.getY(); a.z = b.getZ(); a.sciana = sciana;
        a.hx = h.getX(); a.hy = h.getY(); a.hz = h.getZ();
        a.yawPrzed = p.getLocation().getYaw();
        a.pitchPrzed = p.getLocation().getPitch();
        return a;
    }

    /** Powod, dla ktorego to klikniecie nie moglo wyjsc ze zwyklej gry (null = w porzadku). */
    private String ocen(Player p, Stan s, Pakiety.Akcja a, Block b, BlockFace f, CheckType typ) {
        UUID id = p.getUniqueId();
        Pakiety.Klatka k = a.klatka;
        double u = a.hx - b.getX(), v = a.hy - b.getY(), w = a.hz - b.getZ();
        if (k.wieloruch()) return "w jednej chwili obraca się na blok i z powrotem";
        if (k.blokiRozne >= 2) {
            if (k.koniec) return "klika " + pl.bellhub.ac.Slowa.ile(k.blokiRozne, "blok", "bloki", "bloków") + " naraz";
            // starszy klient nie konczy ticku pakietem: liczymy dopiero powtorke i tylko bez laga
            if (this.lag(p) < 150L && s.slad("wiele-blokow", 8000L) >= 3) return "klika kilka bloków naraz";
        }
        if (k.koniec && k.ataki > 0) return "bije i stawia blok w tej samej chwili";
        if (k.slotWrocil) return "wyciąga blok tylko na ułamek sekundy, żeby go postawić";
        if (a.wewnatrz || this.wTeleporcie(p, a)) return null;

        // punkt klikniecia wymyslony przez program: rowny srodek sciany albo siatka co 0.05 kratki
        boolean pion = f == BlockFace.UP || f == BlockFace.DOWN;
        double c1 = f == BlockFace.EAST || f == BlockFace.WEST ? v : u, c2 = pion ? w : f == BlockFace.EAST || f == BlockFace.WEST ? w : v;
        boolean prostoWDol = pion && Math.abs(a.obrotPo ? a.pitchPo : a.pitchPrzed) > 89.0f;
        if (siatka(c1) && siatka(c2) && !prostoWDol && this.zaufanie.zle("srodek-sciany", id)) return "klika w punkt bloku wyliczony przez program";

        Spojrzenie oko = Spojrzenie.z(p, a.yawPrzed, a.pitchPrzed, a.obrotPo, a.yawPo, a.pitchPo);
        double daleko = oko.odleglosc(a.hx, a.hy, a.hz), zasieg = Spojrzenie.zasiegBlokow(p);
        if (daleko > zasieg + this.plugin.konfigAC().blokZapas && this.zaufanie.zle("zasieg-blokow", id)) {
            return String.format(Locale.US, "sięga bloku z %.1f kratki, to za daleko", daleko);
        }
        if (oko.zaSciana(a.hx, a.hy, a.hz, f.getModX(), f.getModY(), f.getModZ()) && this.zaufanie.zle("niewidoczna-sciana", id)) {
            return "klika ścianę bloku, której nie widzi";
        }
        if (b.getType().isOccluding()) {
            double os = pion ? v : f == BlockFace.EAST || f == BlockFace.WEST ? u : w;
            double ma = f == BlockFace.UP || f == BlockFace.EAST || f == BlockFace.SOUTH ? 1.0 : 0.0;
            if (Math.abs(os - ma) > 0.004 && s.slad("poza-sciana", 8000L) >= 2 && this.zaufanie.zle("poza-sciana", id)) return "klika obok ściany bloku";
        }
        double blad = oko.odPromienia(a.hx, a.hy, a.hz);
        if (blad > this.plugin.konfigAC().blokChybienie) {
            if (k.koniec || a.obrotPo) {
                if (this.zaufanie.zle("wzrok", id)) return String.format(Locale.US, "klika blok, na który nie patrzy (celownik jest %.1f kratki obok)", blad);
            } else this.sprawdzPotem(p, a, b, typ);
        } else {
            this.zaufanie.dobrze("wzrok", id);
            this.zaufanie.dobrze("srodek-sciany", id);
            this.zaufanie.dobrze("zasieg-blokow", id);
            this.zaufanie.dobrze("niewidoczna-sciana", id);
            this.zaufanie.dobrze("poza-sciana", id);
        }
        if (oko.zasloniete(p.getWorld(), b, this.gotowe(s), a.hx, a.hy, a.hz)) {
            // sam klient moze jeszcze nie wiedziec o nowym bloku, wiec blokujemy, ale liczymy dopiero powtorki
            return s.slad("zza-sciany", 10000L) >= 3 ? "klika przez ścianę" : "?klika przez ścianę";
        }

        // skok celownika prosto w srodek bloku
        if (a.obrotPo && b.getType().isOccluding()) {
            double skok = Pakiety.kat(a.yawPrzed, a.pitchPrzed, a.yawPo, a.pitchPo);
            if (skok >= 45.0 && Math.abs(c1 - 0.5) < 0.06 && Math.abs(c2 - 0.5) < 0.06) {
                String pw = String.format(Locale.US, "celownik przeskakuje o %.0f stopni prosto w środek bloku", skok);
                return s.slad("skok-w-srodek", 10000L) >= 2 ? pw : "?" + pw;
            }
        }
        // kilka blokow pod rzad, kazdy z innym mocnym obrotem
        float yaw = a.obrotPo ? a.yawPo : a.yawPrzed, pitch = a.obrotPo ? a.pitchPo : a.pitchPrzed;
        double[] ost = s.seria.peekLast();
        double obrot = ost == null ? 0.0 : Pakiety.kat((float) ost[1], (float) ost[2], yaw, pitch);
        s.seria.addLast(new double[]{a.ms, yaw, pitch, obrot});
        while (a.ms - s.seria.peekFirst()[0] > 600.0) s.seria.removeFirst();
        int mocne = 0;
        for (double[] q : s.seria) if (q[3] >= 20.0) ++mocne;
        if (mocne >= 5) {
            s.seria.clear();
            return "obudowuje blokami szybciej, niż potrafi człowiek";
        }
        return null;
    }

    private static boolean siatka(double c) {
        if (c < 0.02 || c > 0.98) return false;
        double q = c * 20.0;
        return Math.abs(q - Math.rint(q)) < 4.0E-4;
    }

    /** Starszy klient (albo pakiety rozdzielone przez siec): obrot moze dojsc chwile po kliknieciu. */
    private void sprawdzPotem(Player p, Pakiety.Akcja a, Block b, CheckType typ) { this.sprawdzPotem(p, a, p.getLocation(), typ, 0); }

    private void sprawdzPotem(Player p, Pakiety.Akcja a, Location oczy, CheckType typ, int proba) {
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (!p.isOnline() || pomijaj(p)) return;
            if (!a.obrotPo && !a.bezObrotu) {
                // ruch z tego samego ticku jeszcze nie doszedl; gracz, ktory stoi bez ruchu, nie wysle go wcale
                if (proba < 6) { this.sprawdzPotem(p, a, oczy, typ, proba + 1); return; }
                if (this.lag(p) > 250L) return;
            }
            boolean po = a.obrotPo;
            double blad = promien(oczy, p, a, po ? a.yawPo : a.yawPrzed, po ? a.pitchPo : a.pitchPrzed);
            if (blad <= this.plugin.konfigAC().blokChybienie + 0.04) return;
            Stan s = this.stan(p);
            if (s.slad("wzrok-potem", 6000L) < 2 || !this.zaufanie.zle("wzrok", p.getUniqueId())) return;
            String pw = String.format(Locale.US, "klika blok, na który nie patrzy (celownik jest %.1f kratki obok)", blad);
            if (this.test(p, typ, pw)) return;
            this.zglos(p, s, typ, pw, true);
        }, 2L);
    }

    private static double promien(Location skad, Player p, Pakiety.Akcja a, float yaw, float pitch) {
        double naj = Double.MAX_VALUE;
        Vector k = Spojrzenie.kierunek(yaw, pitch), k0 = Spojrzenie.kierunek(a.yawPrzed, a.pitchPrzed);
        for (double o : new double[]{1.62, 1.27, 0.4, 1.54}) {
            for (Vector q : new Vector[]{k, k0}) {
                double dx = a.hx - skad.getX(), dy = a.hy - skad.getY() - o, dz = a.hz - skad.getZ();
                double t = Math.max(0.0, dx * q.getX() + dy * q.getY() + dz * q.getZ());
                naj = Math.min(naj, Math.sqrt(Math.pow(dx - t * q.getX(), 2) + Math.pow(dy - t * q.getY(), 2) + Math.pow(dz - t * q.getZ(), 2)));
            }
        }
        return naj;
    }

    /** Ktory to cheat: zalezy od tego, co i gdzie stawia. */
    private CheckType typ(Player p, Block b, BlockFace f, Material m) {
        if (m == Material.END_CRYSTAL) return CheckType.CRYSTAL;
        if (m == Material.RESPAWN_ANCHOR || b.getType() == Material.RESPAWN_ANCHOR) return CheckType.ANCHOR;
        if (!m.isBlock() || m.isAir()) return CheckType.GHOSTHAND;
        if (m == Material.COBWEB) return CheckType.AUTOWEB;
        boolean zastepuje = !b.getType().isSolid() && zastepowalny(b);
        double x = b.getX() + 0.5 + (zastepuje ? 0 : f.getModX()), y = b.getY() + (zastepuje ? 0 : f.getModY()), z = b.getZ() + 0.5 + (zastepuje ? 0 : f.getModZ());
        Location l = p.getLocation();
        double swoj = Math.hypot(x - l.getX(), z - l.getZ());
        double obcy = 99.0;
        for (Player o : p.getWorld().getPlayers()) {
            if (o == p || o.getGameMode() == GameMode.SPECTATOR) continue;
            Location q = o.getLocation();
            if (y > q.getY() + 3.0 || y < q.getY() - 1.5) continue;
            obcy = Math.min(obcy, Math.hypot(x - q.getX(), z - q.getZ()));
        }
        boolean podNogami = y < Math.floor(l.getY() + 0.01) - 0.5;
        if (obcy <= 2.2 && (!podNogami || obcy < swoj)) return CheckType.AUTOTRAP;
        if (podNogami) return CheckType.SCAFFOLD;
        return swoj <= 1.9 && y <= l.getY() + 2.6 ? CheckType.SELFTRAP : CheckType.SCAFFOLD;
    }

    private static boolean zastepowalny(Block b) {
        try { return b.isReplaceable(); } catch (RuntimeException | LinkageError e) { return b.isLiquid(); }
    }

    private static int numer(BlockFace f) {
        return switch (f) { case DOWN -> 0; case UP -> 1; case NORTH -> 2; case SOUTH -> 3; case WEST -> 4; case EAST -> 5; default -> -1; };
    }

    // ==================================================================================
    //  POSTAWIONY BLOK
    // ==================================================================================

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlok(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        if (pomijaj(p)) return;
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        if (now < s.blokadaDo) {
            e.setCancelled(true);
            this.przypomnij(p, s, now);
            return;
        }
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        double[] sk = str == null ? null : str.skokNaRaz(now);
        if (sk != null && this.plugin.panelAktywny(CheckType.PHASE)) {
            Block b = e.getBlockPlaced();
            boolean wNim = sk[0] + 0.3 > b.getX() && sk[0] - 0.3 < b.getX() + 1 && sk[2] + 0.3 > b.getZ() && sk[2] - 0.3 < b.getZ() + 1 && sk[1] + 1.8 > b.getY() && sk[1] < b.getY() + 0.99;
            String pw = "wbudowuje się w blok, w którym stoi (Burrow)";
            if (wNim) {
                if (this.test(p, CheckType.PHASE, pw)) return;
                e.setCancelled(true);
                this.zglos(p, s, CheckType.PHASE, pw, true);
                Location l = p.getLocation();
                l.setX(sk[0]); l.setY(sk[1]); l.setZ(sk[2]);
                this.plugin.getServer().getScheduler().runTask(this.plugin, () -> { if (p.isOnline() && !p.isDead() && p.getWorld() == l.getWorld()) p.teleport(l); });
                return;
            }
        }
        // biegnie sprintem do tylu po ziemi i doklada bloki pod nogi: sprint dziala tylko do przodu
        if (e.getBlockPlaced().getY() < p.getLocation().getY() - 0.4 && this.plugin.panelAktywny(CheckType.SCAFFOLD)
                && this.plugin.ruch().sprintTylem(p) && s.slad("sprint-tylem", 5000L) >= 2) {
            String pw = "buduje most, biegnąc sprintem tyłem";
            if (this.test(p, CheckType.SCAFFOLD, pw)) return;
            e.setCancelled(true);
            this.zglos(p, s, CheckType.SCAFFOLD, pw, true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPostawiony(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        if (pomijaj(p)) return;
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        ItemStack item = e.getItemInHand().clone();
        item.setAmount(1);
        s.postawione.addLast(new Stawiony(e.getBlockPlaced(), e.getBlockReplacedState(), item, now));
        while (s.postawione.size() > 40 || now - s.postawione.peekFirst().ms > 3000L) s.postawione.removeFirst();
    }

    /** Zdejmij bloki postawione przed chwila przez cheata (gracz dostaje je z powrotem do ekwipunku). */
    private void cofnijBloki(Player p, Stan s, long ile) {
        long now = System.currentTimeMillis();
        for (Iterator<Stawiony> i = s.postawione.descendingIterator(); i.hasNext(); ) {
            Stawiony b = i.next();
            if (now - b.ms > ile) break;
            i.remove();
            if (b.blok.getType() != b.typ || b.blok.getState() instanceof TileState) continue;
            BlockData dane = b.blok.getBlockData();
            if (dane instanceof Bisected || dane instanceof Bed) continue;      // drzwi i lozka maja druga polowe
            b.przed.update(true, false);
            // krzesiwo, motyka i wiadro nie znikaja po uzyciu, wiec oddanie ich mnozyloby przedmioty
            Material m = b.item.getType();
            if (m.getMaxDurability() > 0 || m.name().endsWith("_BUCKET")) continue;
            for (ItemStack reszta : p.getInventory().addItem(b.item).values()) p.getWorld().dropItem(p.getLocation(), reszta);     // pelny ekwipunek
        }
    }

    // ==================================================================================
    //  KOPANIE
    // ==================================================================================

    private void kopStart(PlayerInteractEvent e, Block b) {
        Player p = e.getPlayer();
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        Pakiety.Akcja a = str == null ? null : str.wez(Pakiety.Typ.KOP_START, q -> q.tenBlok(b));
        if (pomijaj(p)) return;
        Stan s = this.stan(p);
        // klient ma juz dziure tam, gdzie skonczyl kopac, a serwer przy lagach dolicza jeszcze kilka tickow albo w ogole odmowil
        if (a != null && s.kop != null && !b.equals(s.kop) && (s.kopNaj >= 1.0 || (a.klatka.nr - s.kopNr + 1L) * s.kopV >= 0.65)) this.gotowy(p, s, s.kop);
        if (a != null) s.kopNr = a.klatka.nr;
        s.kop = b;
        s.kopV = predkosc(b, p);
        s.kopNaj = s.kopV * (naZiemi(p) ? 1.0 : 5.0) * (p.isInWater() ? 5.0 : 1.0);
        s.kopNarzedzie = p.getInventory().getItemInMainHand().getType();
        if (a != null && s.kopNaj >= 1.0 && s.kopV < 1.0) this.plugin.ruch().odmowaBloku(p);
        // samo uderzenie w blok nic nie robi, wiec nigdy go nie oceniamy: liczy sie dopiero zniszczony blok (onZniszczenie)
        s.startAkcja = a;
        s.startTick = this.plugin.tickNow();
    }

    @SuppressWarnings("deprecation")
    private static boolean naZiemi(Player p) { return p.isOnGround(); }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onZniszczenie(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Block b = e.getBlock();
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        // starszy check (WorldCheck) liczy bloki na tick i zgaduje po rogach bloku, czy go widac: mylil sie przy szybkim kopaniu w podlodze
        if (str != null) this.plugin.data(p).dug.remove(b.getBlockKey());
        Pakiety.Akcja a = str == null ? null : str.wez(Pakiety.Typ.KOP_STOP, q -> q.tenBlok(b));
        if (pomijaj(p)) return;
        Stan s = this.stan(p);
        boolean odRazu = a == null && s.startAkcja != null && s.startAkcja.tenBlok(b) && s.startTick == this.plugin.tickNow();
        if (odRazu) a = s.startAkcja;               // blok zniszczony od jednego uderzenia
        if (a == null) {
            // gra dokonczyla kopanie sama. Zwykle to w porzadku, ale nie po sfalszowanym koncu kopania (SpeedMine)
            if (b.equals(s.zlyStop) && System.currentTimeMillis() < s.zlyStopDo) {
                e.setCancelled(true);
                this.plugin.violations().blokada(p, this.plugin.data(p), s.zlyStopNuker != null ? CheckType.NUKER : CheckType.SPEEDMINE,
                        s.zlyStopNuker != null ? s.zlyStopNuker : "niszczy blok, nie trzymając przycisku myszki");
            }
            return;
        }
        this.gotowy(p, s, b);
        if (this.zasady.odmow(p, a, "niszczy blok")) { e.setCancelled(true); return; }
        String zle;
        if (this.plugin.panelAktywny(CheckType.NUKER) && (zle = this.nuker(p, s, a, b)) != null && !this.test(p, CheckType.NUKER, zle)) {
            e.setCancelled(true);
            this.zglos(p, s, CheckType.NUKER, zle, false);
            return;
        }
        if (!odRazu && this.plugin.panelAktywny(CheckType.SPEEDMINE) && (zle = this.zaSzybko(p, s, a, b)) != null && !this.test(p, CheckType.SPEEDMINE, zle)) {
            e.setCancelled(true);
            this.zglos(p, s, CheckType.SPEEDMINE, zle, false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPoza(org.bukkit.event.entity.EntityPoseChangeEvent e) {
        if (e.getEntity() instanceof Player p && (niska(p.getPose()) || niska(e.getPose()))) Spojrzenie.lezal(p);
    }

    private static boolean niska(org.bukkit.entity.Pose q) {
        return q == org.bukkit.entity.Pose.SWIMMING || q == org.bukkit.entity.Pose.FALL_FLYING || q == org.bukkit.entity.Pose.SPIN_ATTACK;
    }

    private static final String KOPANIE_STOP = "?próbuje kopać, choć ma na chwilę zabrane kopanie";

    private String nuker(Player p, Stan s, Pakiety.Akcja a, Block b) {
        long now = System.currentTimeMillis();
        boolean stop = now < s.kopBlokadaDo;
        String zle = this.wSiatke(p, s, a);
        if (zle != null && (!stop || !zle.startsWith("?") && now - s.siatkaOst >= 1500L)) {
            s.siatkaOst = now;
            return zle;
        }
        return stop ? KOPANIE_STOP : this.ocenKopanie(p, s, a, b);
    }

    private String ocenKopanie(Player p, Stan s, Pakiety.Akcja a, Block b) {
        Pakiety.Klatka k = a.klatka;
        // koniec kopania przychodzi w innym ticku niz poczatek, wiec patrzymy tez, ile blokow zaczal naraz
        int naraz = a.typ == Pakiety.Typ.KOP_STOP && a.zrodlo != null ? Math.max(k.starty, a.zrodlo.klatka.starty) : k.starty;
        if (naraz >= this.plugin.konfigAC().nukerBloki) {
            // nowy klient konczy kazdy tick pakietem, wiec dwa bloki w jednej klatce to dowod, zanim jeszcze ten pakiet dojdzie
            Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
            if (k.koniec || str != null && str.prawdziweTicki()) return "kopie " + pl.bellhub.ac.Slowa.ile(naraz, "blok", "bloki", "bloków") + " naraz";
            // starszy klient nie konczy ticku pakietem, wiec dopiero powtorka i tylko bez laga
            if (!this.plugin.zacina(p) && s.slad("wiele-kopania", 8000L) >= 3) return "kopie kilka bloków naraz";
        }
        if (k.wieloruch()) return "w jednej chwili obraca się na blok i z powrotem";
        if (this.wTeleporcie(p, a)) return null;
        Spojrzenie oko = Spojrzenie.z(p, a.yawPrzed, a.pitchPrzed, a.obrotPo, a.yawPo, a.pitchPo);
        double zasieg = Spojrzenie.zasiegBlokow(p) + this.plugin.konfigAC().nukerZapas;
        int widzi = oko.widzi(p.getWorld(), b, this.gotowe(s), zasieg);
        if (widzi != Spojrzenie.WIDAC && !k.koniec && !a.obrotPo) {      // nie znamy jeszcze obrotu z tego ticku
            this.kopaniePotem(p, a, b, p.getLocation(), 0);
            // przed chwila zniszczyl juz taki blok, wiec tego nie oddajemy, a do bana liczymy dopiero po sprawdzeniu obrotu
            return s.ileSladow("kopanie-potem", KOPANIE_POTEM) > 0 && this.lag(p) <= 250L ? "?kopie blok, na który nie patrzy" : null;
        }
        if (widzi == Spojrzenie.MIMO) return this.zaufanie.zle("wzrok-kopanie", p.getUniqueId()) ? "kopie blok, na który nie patrzy" : null;
        this.zaufanie.dobrze("wzrok-kopanie", p.getUniqueId());
        if (widzi == Spojrzenie.ZASLONIETY) {
            return s.slad("kopie-zza-sciany", 10000L) >= 3 ? "kopie blok za ścianą" : "?kopie blok za ścianą";
        }
        return null;
    }

    /** Obsydian kopie sie kilka sekund, wiec dwa takie bloki rzadko mieszcza sie w krotszym oknie. */
    private static final long KOPANIE_POTEM = 20000L;

    private static final double[] SIATKA = {0.0, 0.2, 0.4, 0.5, 0.6, 0.8, 1.0};
    private static final double SIATKA_BLAD = 0.0004;

    /**
     * Nuker liczy kat prosto na wybrany punkt bloku (rog, srodek albo wielokrotnosc 0.2 kratki) i trafia w niego co do
     * setnych milimetra. Czlowiekowi zdarza sie to raz na kilka tysiecy blokow, wiec dwa z czterech ostatnich to juz program.
     * Obrot z tego samego ticku moze dojsc chwile po kopaniu, dlatego za kazdym razem liczymy od nowa takze poprzednie bloki.
     */
    private String wSiatke(Player p, Stan s, Pakiety.Akcja a) {
        if (a.wTeleporcie || Double.isNaN(a.px)) return null;
        s.kopane.removeIf(q -> a.ms - q.ms > 30000L);
        s.kopane.addLast(a);
        while (s.kopane.size() > 5) s.kopane.removeFirst();
        double skala = 1.0;
        try { skala = Math.max(0.05, p.getEyeHeight(true) / 1.62); } catch (Throwable stareApi) { }
        int ile = 0, zCzterech = 0, nr = s.kopane.size();
        boolean teraz = false;
        float yaw = Float.NaN, pitch = Float.NaN;
        for (Pakiety.Akcja q : s.kopane) {
            --nr;
            // obrot sprzed kopania albo ten, ktory doszedl zaraz po nim w tym samym ticku
            boolean przed = wSiatce(q, q.yawPrzed, q.pitchPrzed, skala);
            if (!przed && !(q.obrotPo && wSiatce(q, q.yawPo, q.pitchPo, skala))) continue;
            float y = przed ? q.yawPrzed : q.yawPo, t = przed ? q.pitchPrzed : q.pitchPo;
            boolean tenSam = y == yaw && t == pitch;            // bez ruchu myszka to dalej to samo spojrzenie
            yaw = y; pitch = t;
            if (tenSam) continue;
            ++ile;
            if (nr < 4) ++zCzterech;
            teraz |= nr < 2;
        }
        if (!teraz || zCzterech < 2 || !this.zaufanie.zle("kopie-w-siatke", p.getUniqueId())) return null;
        long now = System.currentTimeMillis();
        // cheat juz raz potwierdzony i dalej wlaczony: kopanie zostaje zabrane na dluzej
        s.kopBlokadaDo = now + (long) (this.plugin.konfigAC().blokBlokada * (now - s.siatkaPewna < 60000L ? 4000.0 : 1000.0));
        if (ile >= 3) s.siatkaPewna = now;
        return (ile >= 3 ? "" : "?") + "kopie blok po bloku, celując w punkty wyliczone przez program";
    }

    private static boolean wSiatce(Pakiety.Akcja a, float yaw, float pitch, double skala) {
        // prosto w dol albo rowno na strone swiata patrzy takze ktos, kogo serwer wlasnie przeniosl na srodek bloku
        if (Math.abs(pitch) > 89.0f || Math.abs(Math.IEEEremainder(yaw, 90.0)) < 0.01) return false;
        Vector k = Spojrzenie.kierunek(yaw, pitch);
        for (double oczy : new double[]{1.62 * skala, 1.27 * skala}) {
            if (wSiatce(a, a.px, a.py + oczy, a.pz, k) || !Double.isNaN(a.qx) && (a.qx != a.px || a.qy != a.py || a.qz != a.pz) && wSiatce(a, a.qx, a.qy + oczy, a.qz, k)) return true;
        }
        return false;
    }

    private static boolean wSiatce(Pakiety.Akcja a, double ox, double oy, double oz, Vector k) {
        for (double u : SIATKA) for (double v : SIATKA) for (double w : SIATKA) {
            double dx = a.x + u - ox, dy = a.y + v - oy, dz = a.z + w - oz, t = dx * k.getX() + dy * k.getY() + dz * k.getZ();
            if (t <= 0.0) continue;
            double e = Math.abs(dx - t * k.getX()) + Math.abs(dy - t * k.getY()) + Math.abs(dz - t * k.getZ());
            if (e < SIATKA_BLAD) return true;
        }
        return false;
    }

    /** Klient skopal ten blok i u siebie juz go nie ma. Serwer moze go jeszcze miec: dolicza ticki albo odmowil, o czym klient dowie sie po czasie pingu. */
    private void gotowy(Player p, Stan s, Block b) {
        s.kopGotowe.put(b, System.currentTimeMillis() + Math.min(2000L, this.plugin.ping(p)) + 600L);
    }

    private java.util.Set<Block> gotowe(Stan s) {
        long now = System.currentTimeMillis();
        s.kopGotowe.values().removeIf(t -> t < now);
        return s.kopGotowe.keySet();
    }

    private boolean wTeleporcie(Player p, Pakiety.Akcja a) {
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        return str != null && str.wTeleporcie(a);
    }

    /** Lacze rozdzielilo kopanie od obrotu z tego samego ticku: czekamy na obrot i dopiero wtedy oceniamy. */
    private void kopaniePotem(Player p, Pakiety.Akcja a, Block b, Location oczy, int proba) {
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (!p.isOnline() || pomijaj(p)) return;
            if (!a.obrotPo && !a.bezObrotu) {
                if (proba < 6) { this.kopaniePotem(p, a, b, oczy, proba + 1); return; }
                if (this.lag(p) > 250L) return;
            }
            Spojrzenie oko = Spojrzenie.z(p, oczy, a.yawPrzed, a.pitchPrzed, a.obrotPo, a.yawPo, a.pitchPo);
            if (this.wTeleporcie(p, a)) return;
            Stan s = this.stan(p);
            int widzi = oko.widzi(p.getWorld(), b, this.gotowe(s), Spojrzenie.zasiegBlokow(p) + 0.5);
            if (widzi == Spojrzenie.WIDAC || s.slad("kopanie-potem", KOPANIE_POTEM) < 2) return;
            if (widzi == Spojrzenie.MIMO && !this.zaufanie.zle("wzrok-kopanie", p.getUniqueId())) return;
            String pw = widzi == Spojrzenie.MIMO ? "kopie blok, na który nie patrzy" : "kopie blok za ścianą";
            if (this.test(p, CheckType.NUKER, pw)) return;
            s.kopBlokadaDo = System.currentTimeMillis() + (long) (this.plugin.konfigAC().blokBlokada * 1000.0);
            this.zglos(p, s, CheckType.NUKER, pw, false);
        }, 2L);
    }

    private String zaSzybko(Player p, Stan s, Pakiety.Akcja a, Block b) {
        if (a.klatka.slotWrocil) return "wyciąga narzędzie tylko na ułamek sekundy, żeby zniszczyć blok";
        Pakiety.Akcja z = a.zrodlo;
        // z otwartym ekwipunkiem nie da sie kopac, wiec w chwili zniszczenia bloku nie ma prawa byc klikniecia w slot
        if (a.klatka.kliki > 0 && (a.klatka.koniec || z != null && z.klatka != a.klatka && this.lag(p) < 150L) && this.zaufanie.zle("klik-w-kopaniu", p.getUniqueId())) {
            return (s.slad("klik-w-kopaniu", 60000L) >= 2 ? "" : "?") + "przekłada narzędzie z ekwipunku w chwili zniszczenia bloku";
        }
        if (z == null) return null;
        if (!z.tenBlok(b)) return a.klatka.koniec ? "niszczy blok, którego wcale nie kopał" : null;
        if (!b.equals(s.kop)) return null;
        Material wRece = p.getInventory().getItemInMainHand().getType();
        if (wRece != s.kopNarzedzie) return s.slad("inne-narzedzie", 10000L) >= 2 ? "podmienia narzędzie w trakcie kopania" : "?podmienia narzędzie w trakcie kopania";
        s.kopV = Math.max(s.kopV, predkosc(b, p));
        if (s.kopV <= 0.0 || s.kopV >= 1.0) return null;
        // zaczal i w tej samej chwili przerwal, a blok i tak skopal: czlowiekowi musialby raz drgnac przycisk, a nie przy kazdym bloku
        if (z.odRazuPrzerwal) {
            int razy = s.slad("przerwany-start", 20000L);
            if (razy >= 3 && this.zaufanie.zle("przerwany-start", p.getUniqueId())) return (razy >= 4 ? "" : "?") + "kopie, nie trzymając przycisku myszki";
        }
        if (!a.klatka.koniec) return this.zaSzybkoStarszy(p, s, a, z);
        long ticki = a.klatka.nr - z.klatka.nr + 1L;
        double trzeba = 1.0 / s.kopV;
        String staly = this.staleSzybciej(p, s, trzeba, ticki, 0.0);
        if (staly != null) return staly;
        if (trzeba - ticki < 1.5 || ticki * s.kopV >= this.plugin.konfigAC().kopCzas) return null;
        String pw = String.format(Locale.US, "kopie %.1f raza za szybko (%.2f s zamiast %.2f s)", trzeba / ticki, ticki / 20.0, Math.ceil(trzeba) / 20.0);
        return s.slad("szybkie-kopanie", 20000L) >= 2 ? pw : "?" + pw;
    }

    /**
     * Starszy klient nie liczy nam tickow, wiec mierzymy czas, a ten zalezy od lacza. Pojedyncza roznica nic nie znaczy,
     * ale u zwyklego gracza roznice sie znosza, a u cheatera z kazdym blokiem rosna.
     */
    private String zaSzybkoStarszy(Player p, Stan s, Pakiety.Akcja a, Pakiety.Akcja z) {
        long lag = this.lag(p);
        if (lag < 0L || lag >= 150L) { s.kopDlug = 0.0; return null; }
        // nierowne lacze przysuwa poczatek i koniec kopania do siebie o tyle, o ile skacze ping
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        double drga = str == null ? 0.0 : Math.max(0.0, str.pingMax(a.ms) - str.pingMin(a.ms)) / 50.0;
        double trzeba = 1.0 / s.kopV, bylo = (a.ms - z.ms) / 50.0 + 1.0, brak = trzeba - bylo;
        String staly = this.staleSzybciej(p, s, trzeba, bylo, drga);
        if (staly != null) return staly;
        if (brak < 1.5 + drga || bylo * s.kopV >= this.plugin.konfigAC().kopCzas - 0.07) return null;
        int ile = s.slad("szybkie-kopanie", 20000L);
        if (s.kopDlug < 4.5 && ile < 3) return null;
        String pw = String.format(Locale.US, "kopie %.1f raza za szybko (%.1f s zamiast %.1f s)", trzeba / Math.max(1.0, bylo), bylo / 20.0, trzeba / 20.0);
        return ile >= 3 ? pw : "?" + pw;
    }

    /**
     * Zwykla gra konczy blok po tylu tickach, ile trzeba, i jeszcze jednym (tym, w ktorym zaczela). SpeedMine urywa po trochu
     * z kazdego bloku: pojedynczo to tyle, co drgniecie lacza, ale u zwyklego gracza dlug maleje o tick na blok, a tu tylko rosnie.
     */
    private String staleSzybciej(Player p, Stan s, double trzeba, double bylo, double drga) {
        double brak = trzeba - bylo;
        s.kopDlug = Math.max(0.0, Math.min(12.0, s.kopDlug + Math.max(-1.5, brak)));
        if (brak < 0.5 || s.kopDlug < 3.0 + 2.0 * drga || !this.zaufanie.zle("stale-szybciej", p.getUniqueId())) return null;
        return (s.slad("stale-szybciej", 20000L) >= 3 ? "" : "?") + String.format(Locale.US, "każdy blok kopie trochę za szybko (%.2f s zamiast %.2f s)", bylo / 20.0, (Math.ceil(trzeba) + 1.0) / 20.0);
    }

    private static double predkosc(Block b, Player p) {
        try { return predkoscKopania.applyAsDouble(b, p); } catch (Throwable t) { return 0.0; }
    }

    // ==================================================================================
    //  CO TICK
    // ==================================================================================

    /** Celownik skoczyl na blok tylko na chwile stawiania; predkosc kopania probkowana, bo efekty i skok ja zmieniaja. */
    void powrot(Player p, Pakiety.Akcja w) {
        Pakiety.Akcja a = w.zrodlo;
        if (pomijaj(p)) return;
        Stan s = this.stan(p);
        Block b = p.getWorld().getBlockAt(a.x, a.y, a.z);
        BlockFace[] sciany = {BlockFace.DOWN, BlockFace.UP, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST};
        if (a.sciana < 0 || a.sciana > 5) return;
        Material m = p.getInventory().getItemInMainHand().getType();
        CheckType typ = this.typ(p, b, sciany[a.sciana], m.isBlock() ? m : Material.STONE);
        if (!this.plugin.panelAktywny(typ) || s.slad("powrot", 8000L) < (w.kat >= 60.0 ? 2 : 3)) return;
        String pw = String.format(Locale.US, "celownik przeskakuje na blok i od razu wraca (o %.0f stopni)", w.kat);
        if (this.test(p, typ, pw)) return;
        this.zglos(p, s, typ, pw, true);
    }

    /** Koniec kopania, po ktorym blok NIE zniknal: zwykla gra wysyla go dopiero, gdy blok jest skopany w calosci. */
    private void koniecBezSkutku(Player p, Stan s, Pakiety.Akcja a) {
        if (pomijaj(p) || a.zrodlo == null) return;
        Block b = p.getWorld().getBlockAt(a.x, a.y, a.z);
        if (b.getType().isAir()) return;
        // serwer dokonczy ten blok sam za kilka tickow, wiec patrzenie na blok trzeba ocenic teraz, a nie przy zniszczeniu
        String zle = this.plugin.panelAktywny(CheckType.NUKER) ? this.nuker(p, s, a, b) : null;
        if (zle != null && !this.test(p, CheckType.NUKER, zle)) {
            s.zlyStop = b;
            s.zlyStopDo = System.currentTimeMillis() + 5000L;
            s.zlyStopNuker = zle.startsWith("?") ? zle.substring(1) : zle;
            this.zglos(p, s, CheckType.NUKER, zle, false);
            return;
        }
        if (!this.plugin.panelAktywny(CheckType.SPEEDMINE)) return;
        zle = this.zaSzybko(p, s, a, b);
        if (zle == null) this.gotowy(p, s, b);
        if (zle == null || this.test(p, CheckType.SPEEDMINE, zle)) return;
        s.zlyStop = b;
        s.zlyStopDo = System.currentTimeMillis() + 15000L;
        s.zlyStopNuker = null;
        this.zglos(p, s, CheckType.SPEEDMINE, zle, false);
    }

    private long lag(Player p) {
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        return str == null ? 0L : str.lagMs(System.currentTimeMillis());
    }

    public void tick(Player p) {
        Stan s = this.stany.get(p.getUniqueId());
        if (s == null) return;
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        if (str != null) for (Pakiety.Akcja a; (a = str.wez(Pakiety.Typ.KOP_STOP)) != null; ) this.koniecBezSkutku(p, s, a);
        if (s.kop == null) return;
        if (s.kop.getType().isAir()) { s.kop = null; return; }
        if (s.kop.getWorld() == p.getWorld()) s.kopV = Math.max(s.kopV, p.getInventory().getItemInMainHand().getType() == s.kopNarzedzie ? predkosc(s.kop, p) : 0.0);
    }

    // ==================================================================================
    //  REAKCJA
    // ==================================================================================

    private boolean test(Player p, CheckType t, String pw) {
        if (!this.plugin.kalibracja().testuje(p)) return false;
        this.plugin.debug(p, "<aqua>[test]</aqua> " + t.nazwaAlert() + ": " + pw);
        return true;
    }

    /** Powod zaczynajacy sie od "?" = blokujemy i pokazujemy, ale jeszcze nie liczymy do bana. */
    private void zglos(Player p, Stan s, CheckType t, String pw, boolean blokuj) {
        if (pw.startsWith("?")) {
            this.plugin.violations().blokada(p, this.plugin.data(p), t, pw.substring(1));
            return;
        }
        if (blokuj) {
            s.blokadaDo = System.currentTimeMillis() + (long) (this.plugin.konfigAC().blokBlokada * 1000.0);
            s.blokadaAlert = System.currentTimeMillis();
            s.blokadaTyp = t;
            this.cofnijBloki(p, s, 1500L);      // to, co zdazyl postawic chwile wczesniej, tez znika
        }
        this.plugin.violations().alertRuchBan(p, this.plugin.data(p), t, pw);
    }

    private void przypomnij(Player p, Stan s, long now) {
        if (now - s.blokadaAlert < 500L) return;
        s.blokadaAlert = now;
        this.plugin.violations().blokada(p, this.plugin.data(p), s.blokadaTyp, "próbuje stawiać, choć ma na chwilę zabrane stawianie");
    }
}
