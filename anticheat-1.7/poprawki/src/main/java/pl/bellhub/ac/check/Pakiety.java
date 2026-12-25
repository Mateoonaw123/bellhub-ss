package pl.bellhub.ac.check;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.Vexorac;

/**
 * Co klient zrobil w JEDNYM swoim ticku. Zwykla gra w ticku raz wybiera, na co patrzy, raz wysyla ruch i obrot,
 * a potem konczy tick. Cheat w tym samym ticku obraca sie na blok, stawia go i wraca, klika kilka slotow naraz,
 * bije i stawia jednoczesnie. Z samych zdarzen Bukkita tego nie widac, wiec czytamy kolejnosc pakietow.
 *
 * Pakiety, ktore cos robia (klik w blok, cios, kopanie, ekwipunek), czekaja tu do konca ticku klienta (zwykle
 * ulamek milisekundy). Dzieki temu blokada dziala juz przy PIERWSZEJ probie, a nie po fakcie.
 */
public final class Pakiety implements Listener {
    private static final String NAZWA = "vexorac_klient";
    private static final long KEEPALIVE = 0x5645584F00000000L;
    private static final long ZYWY_CEL = 0x5645585000000000L;
    private static final int PING_CEL = 0x5AD00000;
    private static final long ZYWY_PRZED = 0x5645585200000000L;
    private static final int PING_PRZED = 0x5AB00000;
    private static final long ZYWY_ODRZUT = 0x5645585100000000L;
    private static final int PING_ODRZUT = 0x5AE00000;

    public enum Typ { BLOK, UZYCIE, ATAK, KOP_START, KOP_STOP, KLIK, SWAP, POWROT, WIELORUCH, BLINK }

    /** Jeden tick klienta. */
    public static final class Klatka {
        public final long nr;
        public final long ms;
        public volatile int ruchy, obroty, bloki, blokiRozne, ataki, atakiRozne, machniecia, uzycia, starty, sloty, zamkniecia, kliki, klikiRozne;
        public volatile boolean teleport;           // potwierdzenie teleportu dokłada do ticku jeszcze jeden ruch
        public volatile boolean koniec;             // widzielismy koniec ticku, wiec klatka jest kompletna
        public volatile boolean slotWrocil;         // slot zmieniony i przywrocony w tym samym ticku
        public volatile boolean poprzedniaWalka;    // tick wczesniej jeszcze celowal albo bil (czyli nie mial otwartego ekwipunku)
        /** Sloty okna, z ktorych w tej chwili cos zabieral albo przekladal (ChestStealer bierze wszystko naraz). */
        public volatile List<Integer> przelozone = List.of();
        /** Wszystkie sloty, z ktorych zabral cos w tym ticku. */
        public final List<Integer> zabraneZ = new java.util.concurrent.CopyOnWriteArrayList<Integer>();
        private List<Integer> seria = new ArrayList<Integer>();
        private long seriaMs;
        // Gra wysyla zmiane sprintu najwyzej raz w ticku i dopiero PO ciosach, a w ticku, w ktorym gracz opuszcza tarcze,
        // nie da sie juz uderzyc. Aura robi to wszystko dookola swojego ciosu.
        public volatile boolean ciosPoSprincie, sprintWrocil, ciosPoTarczy, tarczaWrocila;
        private long sprintMs, tarczaMs;
        private int sprinty;
        int slotPrzed = -1, slotTeraz = -1;
        boolean naInnym;                            // zrobil cos, trzymajac przez chwile inny slot
        Akcja pierwszyBlok, pierwszyStart;
        int pierwszyAtak = Integer.MIN_VALUE, pierwszyKlik = Integer.MIN_VALUE;
        boolean poRuchu;                            // bil, stawial albo kopal PO wyslaniu ruchu z tego ticku

        Klatka(long nr, long ms) { this.nr = nr; this.ms = ms; }

        /** Dwa ruchy w jednym ticku: zwykly klient wysyla dokladnie jeden. */
        public boolean wieloruch() { return this.koniec && !this.teleport && this.ruchy >= 2; }
    }

    /** Jedna czynnosc klienta razem z tym, gdzie wtedy patrzyl. */
    public static final class Akcja {
        public final Typ typ;
        public final Klatka klatka;
        public final long ms;
        public int x, y, z, sciana;
        public double hx, hy, hz;
        public boolean wewnatrz;
        public int encja;
        public int slot, przycisk;
        public float yawPrzed, pitchPrzed;
        public volatile float yawPo, pitchPo;
        public volatile boolean obrotPo;            // obrot, ktory klient wyslal zaraz po tej czynnosci
        public volatile boolean bezObrotu;          // klient skonczyl ten tick, nie obracajac sie: patrzyl tak jak przed czynnoscia
        public double kat;                          // POWROT: o ile stopni skoczyl celownik
        public boolean szybko;                      // POWROT: tam i z powrotem w ulamku jednego ticku
        public boolean idealnie;                    // POWROT: wrocil dokladnie w to samo miejsce (w bok i w pionie)
        public Akcja zrodlo;                        // POWROT: czynnosc, dla ktorej celownik skoczyl; KOP_STOP: ostatni poczatek kopania
        boolean wTeleporcie;                        // wyslana, zanim klient dowiedzial sie o teleporcie
        /** Wyslana po ruchu z tego samego ticku. Zwykla gra najpierw klika, a dopiero potem sie rusza. */
        public boolean poRuchu;
        public int slotReki = -1;                   // ktory slot gracz trzymal wedlug pakietow
        public double przysp;                       // KLIK: o ile gracz tuz przed nim przyspieszyl sam z siebie (wcisniete klawisze)
        public double px, py, pz;                   // BLINK: gdzie stal, zanim przestal nadawac; KOP: gdzie stal wedlug ostatniego ruchu
        public double qx, qy, qz;                   // KOP: gdzie stal jeden ruch wczesniej
        double znane = Double.NaN;                  // ATAK: wszystko, co serwer wyslal przed ta chwila, klient juz na pewno widzial
        public volatile boolean odRazuPrzerwal;     // KOP_START: w tej samej chwili przerwal to kopanie
        public boolean wOknie;                      // klikal w oknie i jeszcze go nie zamknal, a zwykla gra z otwartym oknem nie bije i nie kopie
        public int ile;

        Akcja(Typ typ, Klatka klatka, long ms) { this.typ = typ; this.klatka = klatka; this.ms = ms; }

        public boolean tenBlok(org.bukkit.block.Block b) { return b != null && b.getX() == this.x && b.getY() == this.y && b.getZ() == this.z; }
    }

    // ==================================================================================
    //  STRUMIEN: z kolejnych pakietow sklada ticki klienta (jeden watek sieciowy na gracza)
    // ==================================================================================

    public static final class Strumien {
        private final Map<Typ, ConcurrentLinkedQueue<Akcja>> kolejki = new EnumMap<Typ, ConcurrentLinkedQueue<Akcja>>(Typ.class);
        /** Starszy klient (przed 1.21.2) nie mowi, kiedy konczy tick: granica jest ruch albo chwila ciszy. */
        public volatile boolean stary;
        private Klatka klatka = new Klatka(0L, 0L);
        private long nr;
        private long ostMs;
        private boolean maObrot;
        private float yaw, pitch;
        private double x = Double.NaN, y, z;
        private final List<Akcja> bezObrotu = new ArrayList<Akcja>();
        private boolean teleportCzeka;
        private final java.util.concurrent.atomic.AtomicInteger teleporty = new java.util.concurrent.atomic.AtomicInteger();
        private volatile long wolneDo;

        // skoki celownika: tam, czynnosc, z powrotem
        private float yawKlatki, pitchKlatki;       // obrot na koncu poprzedniej klatki
        private boolean skok;
        private Akcja skokAkcja;
        private float skokYaw, skokPitch;
        private double skokKat;
        private long skokMs;

        // cisza (blink): klient zyje, ale nic nie nadaje
        public volatile int paczka = 16;            // 10 nadrabianych tickow + 3 zwykle + zapas (checki.blink.max-ruchow-naraz)
        private long ciszaOd;
        private int zywyWCiszy;
        private double cx = Double.NaN, cy, cz;
        private int poCiszy;
        private long poCiszyMs, ciszaMs;
        private boolean blinkZgloszony;

        // lag wedlug odpowiedzi na nasze pingi
        private volatile long ostPong;
        private final ArrayDeque<long[]> dziury = new ArrayDeque<long[]>();
        private volatile long lagMs = -1L, lagKiedy;
        /** Odrzut dokladnie taki, jaki serwer wyslal klientowi, i chwila, od ktorej klient juz go zna (0 = jeszcze w drodze). */
        static final class Odrzut {
            final int nr;
            final double vx, vy, vz, vh;
            final long ms;
            final boolean dodaje;       // wybuch: klient DODAJE te predkosc do swojej, zwykly odrzut ja zastepuje
            volatile long doszedl;

            Odrzut(int nr, double vx, double vy, double vz, boolean dodaje, long ms) {
                this.nr = nr; this.vx = vx; this.vy = vy; this.vz = vz; this.vh = Math.hypot(vx, vz); this.dodaje = dodaje; this.ms = ms;
            }
        }

        /** Widzimy pakiety odrzutu. Zdarzenie Bukkita przy zwyklym ciosie podaje predkosc SPRZED odrzutu, wiec wtedy mu nie ufamy. */
        public volatile boolean widziOdrzut;
        private final ConcurrentLinkedQueue<Odrzut> odrzuty = new ConcurrentLinkedQueue<Odrzut>(), wDrodze = new ConcurrentLinkedQueue<Odrzut>();
        private int nrOdrzutu;

        /** Zwraca numer pytania, ktore trzeba wyslac zaraz za odrzutem. */
        public int odrzutWyslany(double vx, double vy, double vz, long ms) { return this.odrzutWyslany(vx, vy, vz, false, ms); }

        public int odrzutWyslany(double vx, double vy, double vz, boolean dodaje, long ms) {
            Odrzut o = new Odrzut(this.nrOdrzutu = this.nrOdrzutu + 1 & 0xFFFFF, vx, vy, vz, dodaje, ms);
            if (this.zapis != null) this.zapis.pisz('v', ms, vx, vy, vz, dodaje, o.nr);
            this.wDrodze.add(o);
            this.odrzuty.add(o);
            while (this.wDrodze.size() > 100) this.wDrodze.poll();
            while (this.odrzuty.size() > 100) this.odrzuty.poll();
            return o.nr;
        }

        /** Klient odpowiedzial na pytanie po odrzucie: ten i wszystkie wczesniejsze juz go popchnely. */
        public void odrzutDoszedl(int nr, long ms) {
            if (this.zapis != null) this.zapis.pisz('V', ms, nr);
            boolean jest = false;
            for (Odrzut o : this.wDrodze) jest |= o.nr == nr;
            if (!jest) return;
            for (Odrzut o; (o = this.wDrodze.poll()) != null; ) {
                this.dostal(o, ms);
                if (o.nr == nr) return;
            }
        }

        private final ConcurrentLinkedQueue<Odrzut> przedRuchem = new ConcurrentLinkedQueue<Odrzut>();

        /**
         * Na keep-alive odpowiada watek sieciowy klienta, takze gdy gra akurat wisi (alt-tab). Wtedy odrzut zadziala
         * dopiero z pierwszym ruchem po odwieszeniu. Na zwykle pytanie odpowiada sama gra, wiec juz go zna.
         */
        private void dostal(Odrzut o, long ms) {
            if (this.falszywePongi) this.przedRuchem.add(o);
            else o.doszedl = ms;
        }

        Odrzut nowyOdrzut() { return this.odrzuty.poll(); }

        /** Jest odrzut wyslany przed ta chwila, o ktorym gracz jeszcze niczym nie dal znac. */
        boolean staryOdrzut(long przed) {
            Odrzut o = this.odrzuty.peek();
            return o != null && o.ms < przed;
        }

        private int odKamery = 1000;                // ile tickow temu gracz ostatnio ruszyl kamera
        private long ruszylKameraMs;
        private final java.util.concurrent.ConcurrentLinkedDeque<Object[]> napisane = new java.util.concurrent.ConcurrentLinkedDeque<Object[]>();

        /** Klient wyslal wiadomosc albo komende: zapamietujemy, czy tuz przed nia rozgladal sie (z otwartym czatem sie nie da). */
        void pisze(String tresc, long ms) {
            // starszy klient nie mowi o tickach, w ktorych stoi, wiec u niego zostaje sam zegar (o ile nie laguje)
            int ile = this.prawdziweTicki() ? Math.max(0, this.odKamery) : ms - this.ruszylKameraMs <= 110L && this.lagMs(ms) >= 0L && this.lagMs(ms) < 100L ? 0 : 1000;
            this.napisane.addLast(new Object[]{tresc, ile});
            while (this.napisane.size() > 20) this.napisane.pollFirst();
        }

        /** Ile tickow przed ta wiadomoscia gracz ruszyl kamera, -1 = nie wiadomo. */
        int odRuchuKamery(String tresc) {
            for (java.util.Iterator<Object[]> i = this.napisane.iterator(); i.hasNext(); ) {
                Object[] n = i.next();
                if (!tresc.equals(n[0])) continue;
                i.remove();
                return (Integer) n[1];
            }
            return -1;
        }

        /** Pojazd, ktorym gracz kieruje (-1 = zadnym), i jego ruchy: po jednym na kazdy tick klienta. */
        volatile int pojazd = -1;
        volatile long pojazdPchniety;       // kiedy serwer nadal mu predkosc (wybuch, wedka)
        volatile double[] pojazdCofniety;   // dokad serwer ostatnio go cofnal
        final java.util.concurrent.ConcurrentLinkedQueue<double[]> ruchyPojazdu = new java.util.concurrent.ConcurrentLinkedQueue<double[]>();
        private final java.util.concurrent.atomic.AtomicInteger ruchowPojazdu = new java.util.concurrent.atomic.AtomicInteger();

        void pojazd(double[] gdzie) {
            if (this.ruchowPojazdu.get() >= 400) return;
            this.ruchowPojazdu.incrementAndGet();
            this.ruchyPojazdu.add(gdzie);
        }

        double[] ruchPojazdu() {
            double[] r = this.ruchyPojazdu.poll();
            if (r != null) this.ruchowPojazdu.decrementAndGet();
            return r;
        }

        /** Celownik w walce (aim assist). */
        volatile Celownik celownik = new Celownik(), przymiarka = new Celownik(true);

        /** Zebrane dotad slady celowania ida w niepamiec (tylko glowny watek serwera). */
        void celownikOdNowa() {
            Celownik c = new Celownik();
            c.zapis = this.zapis;
            this.przymiarka = new Celownik(true);
            this.celownik = c;
        }
        /** Nagranie walki (/ac nagraj) albo null. */
        volatile Nagranie zapis;
        /** Pakiety, ktorych zwykla gra nie wysyla; to, co znalazl watek sieciowy, odbiera watek glowny. */
        final Protokol protokol;
        final ConcurrentLinkedQueue<Protokol.Zly> zle = new ConcurrentLinkedQueue<Protokol.Zly>();
        /** Ile razy ten klient zrobil to tak, jak zwykla gra. Dopoki tego nie widzielismy, nie zakladamy, ze umie. */
        volatile int dobraKolejnosc, dobreMachniecia, zlaKolejnosc, zleMachniecia;

        void zglos(Protokol.Zly z) {
            if (z == null) return;
            this.zle.add(z);
            if (this.zle.size() > 50) this.zle.poll();
        }

        /** Czy idzie tam, dokad patrzy (cicha aura). */
        final Krok krok = new Krok();
        private double xPrzed = Double.NaN, yPrzed, zPrzed, pongPrzed;
        private boolean ziemia, spadal, lecial, machal;     // stan po poprzednim ticku

        public Strumien() { this(Integer.MIN_VALUE); }

        public Strumien(int ja) {
            this.protokol = new Protokol(ja);
            for (Typ t : Typ.values()) this.kolejki.put(t, new ConcurrentLinkedQueue<Akcja>());
        }

        /** Nastepna czynnosc danego typu pasujaca do zdarzenia; starsze, ktorych serwer nie obsluzyl, znikaja. */
        public Akcja wez(Typ t, Predicate<Akcja> pasuje) {
            ConcurrentLinkedQueue<Akcja> q = this.kolejki.get(t);
            for (Akcja a : q) {
                if (!pasuje.test(a)) continue;
                Akcja b;
                while ((b = q.poll()) != null && b != a) { }
                return a;
            }
            return null;
        }

        public Akcja wez(Typ t) { return this.kolejki.get(t).poll(); }

        private static final Typ[] ZE_ZDARZENIEM = {Typ.BLOK, Typ.KOP_START, Typ.ATAK, Typ.KLIK, Typ.SWAP, Typ.UZYCIE};
        private long tickPrzed, tickJeszczeWczesniej;

        /**
         * Co tick serwera. Nie kazdy pakiet konczy sie zdarzeniem (blok za daleko, gracz w trakcie teleportu), a taki
         * zapomniany wpis zostalby dopasowany do pozniejszego klikniecia w to samo miejsce, ze spojrzeniem sprzed kilku sekund.
         */
        public void zapomnijStare(long teraz) {
            for (Typ t : ZE_ZDARZENIEM) {
                ConcurrentLinkedQueue<Akcja> q = this.kolejki.get(t);
                for (Akcja a; (a = q.peek()) != null && a.ms < this.tickJeszczeWczesniej; ) q.poll();
            }
            this.tickJeszczeWczesniej = this.tickPrzed;
            this.tickPrzed = teraz;
        }

        private void dodaj(Akcja a) {
            ConcurrentLinkedQueue<Akcja> q = this.kolejki.get(a.typ);
            q.add(a);
            if (q.size() > 120) q.poll();
        }

        /** Najwieksza dziura w odpowiedziach klienta z ostatnich 3 s (lag albo zawieszony klient). -1 = nie wiadomo. */
        public long lagMs(long teraz) { return this.lagMs(teraz, 3000L); }

        long lagMs(long teraz, long okno) {
            long o = this.ostPong;
            if (o == 0L) return -1L;
            long l = Math.max(0L, teraz - o - this.okres);
            return Math.max(l, teraz - this.lagKiedy < okno ? this.lagMs : 0L);
        }

        public Klatka klatka() { return this.klatka; }

        private Akcja nowa(Typ t, long ms) {
            Akcja a = new Akcja(t, this.klatka, ms);
            a.yawPrzed = this.yaw;
            a.pitchPrzed = this.pitch;
            a.slotReki = this.klatka.slotTeraz;
            a.wTeleporcie = this.teleporty.get() > 0;
            if (t == Typ.BLOK || t == Typ.ATAK || t == Typ.KOP_START || t == Typ.KOP_STOP) {
                a.poRuchu = this.klatka.ruchy > 0 && !this.klatka.teleport && this.prawdziweTicki();
                this.klatka.poRuchu |= a.poRuchu;
                a.wOknie = this.poKliku >= 0 && ms - this.klikMs < 10000L;
                a.px = this.x; a.py = this.y; a.pz = this.z;
                a.qx = this.qx; a.qy = this.qy; a.qz = this.qz;
                a.znane = this.falszywePongi ? Double.NaN : this.pongWyslany;
            }
            if (t != Typ.KLIK && this.klatka.sloty > 0 && this.klatka.slotTeraz != this.klatka.slotPrzed) this.klatka.naInnym = true;
            return a;
        }

        private long luka, lukaMs, ostRuchMs;               // ile ostatnio trwala cisza (kilka zaciec z rzedu sie sumuje) i kiedy przyszedl ostatni ruch
        private int paczkaRuchow;

        private void luka(long ms) {
            long l = this.ostMs == 0L ? 3000L : ms - this.ostMs;
            if (l < 60L) return;
            if (ms - this.lukaMs >= 3000L) this.luka = 0L;
            if (l < 250L && l < this.luka) return;
            this.luka = l < 250L ? l : Math.min(5000L, this.luka + l);
            this.lukaMs = ms;
        }

        /** BowPop i podobne: dziesiatki ruchow w jednej milisekundzie. Po zacieciu gry albo lacza przychodzi naraz tylko tyle, ile trwala cisza, i 10 tickow. */
        private void paczkaRuchow(long ms) {
            this.paczkaRuchow = ms - this.ostRuchMs <= 2L ? this.paczkaRuchow + 1 : 1;
            this.ostRuchMs = ms;
            if (this.paczkaRuchow == 16 + (int) (ms - this.lukaMs < 3000L ? this.luka / 50L : 0L)) this.zglos(this.protokol.paczkaRuchow(ms));
        }

        /** Przed kazdym pakietem: starszy klient, ktory chwile milczal, zaczal juz nastepny tick. */
        private void czas(long ms) {
            if (this.stary && this.ostMs != 0L && ms - this.ostMs > 15L) {
                this.zalegle = razem(this.zalegle, this.czyn());     // cios doszedl osobno, a ruch z tego samego ticku dopiero dojdzie
                this.zamknij(ms, false);
            }
            this.luka(ms);
            this.ostMs = ms;
        }

        private void zamknij(long ms, boolean znacznik) {
            Klatka k = this.klatka;
            // znacznikom konca ticku ufamy dopiero, gdy klient wyslal kilka PUSTYCH tickow. ViaVersion moze dorabiac je
            // starszym klientom przy kazdym ruchu i wtedy jeden "tick" to tak naprawde kilka.
            if (znacznik && k.ruchy == 0 && this.puste < 3) ++this.puste;
            k.koniec = znacznik && this.puste >= 3;
            if (k.wieloruch()) {
                Akcja a = new Akcja(Typ.WIELORUCH, k, ms);
                a.ile = k.ruchy;
                this.dodaj(a);
            }
            this.nawyki(k);
            this.powrot(k, ms);
            if (znacznik) {
                if (k.koniec) for (Akcja a : this.bezObrotu) a.bezObrotu = true;
                this.bezObrotu.clear();
            }
            else if (this.bezObrotu.size() > 40) this.bezObrotu.clear();
            this.yawKlatki = this.yaw;
            this.pitchKlatki = this.pitch;
            if (this.odKamery < 1000) ++this.odKamery;
            Klatka n = new Klatka(++this.nr, ms);
            n.slotPrzed = n.slotTeraz = k.slotTeraz;
            n.poprzedniaWalka = k.obroty > 0 || k.ataki > 0 || k.bloki > 0;
            this.klatka = n;
        }

        /** Uczymy sie, czy ten klient klika przed ruchem i macha reka przy kazdym uderzeniu, tak jak zwykla gra. */
        private void nawyki(Klatka k) {
            if (!k.koniec || k.teleport) return;
            boolean uderzyl = k.ataki > 0 || k.starty > 0;
            if (uderzyl) { if (k.machniecia > 0) ++this.dobreMachniecia; else ++this.zleMachniecia; }
            if (k.poRuchu) ++this.zlaKolejnosc;
            else if (k.ruchy == 1 && (uderzyl || k.bloki > 0)) ++this.dobraKolejnosc;
        }

        /**
         * Celownik skoczyl na cel, cos zrobil i po chwili jednym skokiem wrocil tam, gdzie byl. Liczymy czas, a nie klatki:
         * u starszego klienta jeden tick to czasem dwie klatki (cios osobno, ruch osobno).
         */
        private void powrot(Klatka k, long ms) {
            Akcja a = k.pierwszyBlok != null ? k.pierwszyBlok : this.atakKlatki;
            this.atakKlatki = null;
            if (!this.maObrot) return;
            if (k.teleport) {               // obrocil go serwer (odrodzenie, spawn): takie same katy nic nie znacza
                this.skok = false;
                this.skokAkcja = null;
                this.kameraMs = 0L;
                this.wrocilaDo = null;
                return;
            }
            if (a != null) this.ostCzyn = a;
            double krok = kat(this.yawKlatki, this.pitchKlatki, this.yaw, this.pitch);
            // po powrocie kamera dalej stoi: czlowiek, ktory przypadkiem trafil w to samo miejsce, zaraz znow ruszy myszka
            if (this.wrocilaDo != null && ms - this.wrocilaMs >= 150L) {
                this.powrocil(k, this.wrocilaDo, this.kameraKat, ms).idealnie = true;
                this.wrocilaDo = null;
            } else if (krok > 0.0) this.wrocilaDo = null;
            if (krok >= 5.0) this.idealny(k, krok, ms);
            if (krok > 0.0) this.obrotMs = ms;
            long od = ms - this.skokMs;
            if (this.skok && a != null && this.skokAkcja == null && od <= 260L) this.skokAkcja = a;
            if (this.skok && krok >= 0.6 * this.skokKat && kat(this.skokYaw, this.skokPitch, this.yaw, this.pitch) <= 0.35 * this.skokKat) {
                if (this.skokAkcja != null) {
                    long lag = this.lagMs(ms);
                    this.powrocil(k, this.skokAkcja, this.skokKat, ms).szybko = od <= 20L && lag >= 0L && lag < 150L;
                }
                this.skok = false;
                this.skokAkcja = null;
                return;
            }
            if (this.skok && od > 420L) { this.skok = false; this.skokAkcja = null; }
            if (krok >= 30.0 && (!this.skok || this.skokAkcja == null)) {
                this.skok = true;
                this.skokAkcja = null;
                this.skokYaw = this.yawKlatki;
                this.skokPitch = this.pitchKlatki;
                this.skokKat = krok;
                this.skokMs = ms;
            }
            if (this.skok && a != null && this.skokAkcja == null && ms - this.skokMs <= 260L) this.skokAkcja = a;
        }

        private Akcja powrocil(Klatka k, Akcja zrodlo, double kat, long ms) {
            Akcja w = new Akcja(Typ.POWROT, k, ms);
            w.kat = kat;
            w.zrodlo = zrodlo;
            this.dodaj(w);
            return w;
        }

        private Akcja ostCzyn;
        private long obrotMs, kameraMs;
        private float kameraYaw, kameraPitch;       // gdzie stala nieruchoma kamera, zanim celownik z niej zeskoczyl
        private double kameraKat;
        private Akcja wrocilaDo;                    // czynnosc, po ktorej celownik wrocil idealnie na miejsce, i kiedy to bylo
        private long wrocilaMs;

        /**
         * Kamera stala, celownik zeskoczyl z niej na cel, cos zrobil i jednym skokiem wrocil co do setnej stopnia w to samo
         * miejsce, w bok i w pionie. Reka tak nie trafi: to kamera, ktorej nikt nie ruszal, a na cel patrzyl program.
         */
        private void idealny(Klatka k, double krok, long ms) {
            if (this.kameraMs != 0L && ms - this.kameraMs <= 15000L && this.ostCzyn != null && this.ostCzyn.ms >= this.kameraMs && Math.abs(this.kameraPitch) < 89.9f
                    && Math.abs(this.pitch - this.pitchKlatki) >= 0.3f && Math.abs(Sledzenie.wrap(this.yaw - this.yawKlatki)) >= 0.3
                    && kat(this.kameraYaw, this.kameraPitch, this.yaw, this.pitch) < 0.01) {
                this.wrocilaDo = this.ostCzyn;
                this.wrocilaMs = ms;
                this.kameraMs = 0L;
                this.ostCzyn = null;
                return;
            }
            if (ms - this.obrotMs < 180L) return;       // kamera juz sie ruszala
            this.kameraYaw = this.yawKlatki;
            this.kameraPitch = this.pitchKlatki;
            this.kameraKat = krok;
            this.kameraMs = ms;
        }

        private Akcja atakKlatki;
        private Akcja ostStart;
        private volatile int puste;

        /**
         * Czy koniec ticku mowi nam sam klient. Starszym klientom ViaVersion dorabia go po KAZDYM pakiecie ruchu, takze po
         * powtorzonej pozycji, ktora gra 1.17-1.20.6 wysyla przed kazdym uzyciem przedmiotu - to nie sa ticki bez ruchu.
         * Gdy ViaVersion stoi na proxy, nie znamy wersji gracza, ale wtedy nie widac tez ani jednego pustego ticku.
         */
        public boolean prawdziweTicki() { return !this.stary && this.puste >= 3; }

        private final ConcurrentLinkedQueue<double[]> kroki = new ConcurrentLinkedQueue<double[]>();

        /**
         * Wszystkie pozycje, ktore klient wyslal az do tej (wlacznie). O ruchu krotszym niz 1/16 kratki serwer nie mowi
         * pluginom, wiec jedno zdarzenie ruchu to czasem kilka tickow. Czwarta liczba: czy klient twierdzi, ze stoi. null = tej pozycji nie bylo w pakietach.
         */
        // ---------------------------------------------------------------- okno i klawisze

        /** Ile ruchow minelo od klikniecia w oknie, ktorego klient jeszcze nie zamknal; -1 = okno zamkniete. */
        private int poKliku = -1;
        private long klikMs;                 // ostatnie klikniecie w oknie; po 10 s ciszy nie zakladamy juz, ze okno dalej jest otwarte
        private double qx = Double.NaN, qy, qz;             // pozycja sprzed ostatniego ruchu
        private double ddx = Double.NaN, ddz, przysp;       // ostatni krok w bok i ile w nim bylo ponad sam rozped
        private long przyspMs;
        private volatile long oknoZmienione;                // kiedy serwer sam otworzyl albo zamknal graczowi okno

        /** O ile krok (dx, dz) jest dluzszy, niz wynika z samego rozpedu po kroku (px, pz). Sciana moze go tylko skrocic. */
        static double ponadPoslizg(double dx, double dz, double px, double pz, double tarcie) {
            double nx = tarcie * px, nz = tarcie * pz;
            return Math.hypot(dx - Math.max(Math.min(nx, 0.0), Math.min(Math.max(nx, 0.0), dx)), dz - Math.max(Math.min(nz, 0.0), Math.min(Math.max(nz, 0.0), dz)));
        }

        /** Serwer zmienia graczowi okno (albo caly swiat). Dopoki klient o tym nie wie, jego klikniecia nic nie mowia. */
        void oknoOdSerwera(long ms) { this.oknoZmienione = ms; this.poKliku = -1; }

        List<double[]> krokiDo(double x, double y, double z) {
            boolean jest = false;
            for (double[] k : this.kroki) if (k[0] == x && k[1] == y && k[2] == z) { jest = true; break; }
            if (!jest) return null;
            List<double[]> wynik = new ArrayList<double[]>(4);
            for (double[] k; (k = this.kroki.poll()) != null; ) {
                wynik.add(k);
                if (k[0] == x && k[1] == y && k[2] == z) break;
            }
            return wynik;
        }

        // ---------------------------------------------------------------- pakiety

        /** @return false = ten ruch jest nadprogramowy (drugi w jednym ticku) i serwer nie powinien go w ogole dostac */
        public boolean ruch(boolean maPoz, double nx, double ny, double nz, boolean maObrot, float nyaw, float npitch, boolean naZiemi, long ms) {
            if (this.zapis != null) this.zapis.pisz('r', ms, maPoz, nx, ny, nz, maObrot, nyaw, npitch, naZiemi);
            this.czas(ms);
            if (!(maPoz && nx == this.x && ny == this.y && nz == this.z)) this.paczkaRuchow(ms);      // powtorzona pozycja to klikniecie u starszej gry
            for (Odrzut o; (o = this.przedRuchem.poll()) != null; ) o.doszedl = ms;
            Klatka k = this.klatka;
            if (this.teleportCzeka) {
                // odpowiedz na teleport: dodatkowy ruch, ktorego wymaga sama gra
                this.teleportCzeka = false;
                k.teleport = true;
            }
            if (ms < this.wolneDo) k.teleport = true;
            ++k.ruchy;
            // Pytanie doszlo przed naszym keep-alive, na ktory klient juz odpowiedzial, a on od tej pory normalnie sie rusza.
            // Zywa gra odpowiedzialaby na nie przed pierwszym takim ruchem: ktos polyka pytania, zeby udawac laga.
            if (this.brakNr >= 0 && maPoz && ++this.brakRuchy >= 6) {
                if (this.brakNr == this.ostNr && !this.falszywePongi) {
                    this.falszywePongi = true;          // od teraz czas liczymy z keep-alive, tak jak u najstarszych klientow
                    this.szybkie = 20;
                    this.zglos(this.protokol.pominalPytania(ms));
                }
                this.brakNr = -1;
            }
            // gra 1.17-1.20.6 przed uzyciem przedmiotu wysyla dodatkowy ruch z ta sama pozycja: to nie jest nowy tick
            boolean nowyTick = k.teleport || !(maPoz && nx == this.x && ny == this.y && nz == this.z);
            if (this.stary && !k.teleport && nowyTick) this.zegarStarszy(ms);
            if (maPoz) {
                if (nowyTick) {
                    if (this.poKliku >= 0) this.poKliku = ms - this.klikMs < 10000L ? this.poKliku + 1 : -1;
                    double ddx = nx - this.x, ddz = nz - this.z;
                    this.qx = this.x; this.qy = this.y; this.qz = this.z;
                    this.przysp = k.teleport || Double.isNaN(this.ddx) ? 0.0 : ponadPoslizg(ddx, ddz, this.ddx, this.ddz, 0.91);
                    this.ddx = k.teleport ? Double.NaN : ddx;
                    this.ddz = ddz;
                    this.przyspMs = ms;
                    this.kroki.add(new double[]{nx, ny, nz, naZiemi ? 1.0 : 0.0, this.poKliku});
                    if (this.kroki.size() > 200) this.kroki.poll();
                }
                if (k.teleport || !(ny > this.y)) this.wGore = 0;
                else if (nowyTick && this.wGore++ == 0) this.zanimWstal = new double[]{this.x, this.y, this.z};
                this.x = nx; this.y = ny; this.z = nz;
            }
            this.ziemia = naZiemi;
            this.zglos(this.protokol.obrot(maObrot, nyaw, npitch, !k.teleport && this.prawdziweTicki(), ms));
            if (maObrot) {
                if (this.maObrot && (nyaw != this.yaw || npitch != this.pitch)) {
                    ++k.obroty;
                    if (!k.teleport) { this.odKamery = -1; this.ruszylKameraMs = ms; }        // koniec tego ticku podniesie to do zera
                }
                this.yaw = nyaw;
                this.pitch = npitch;
                if (!this.maObrot) { this.yawKlatki = nyaw; this.pitchKlatki = npitch; }
                this.maObrot = true;
                for (Akcja a : this.bezObrotu) { a.yawPo = nyaw; a.pitchPo = npitch; a.obrotPo = true; }
                this.bezObrotu.clear();
            } else if (!k.teleport) {
                for (Akcja a : this.bezObrotu) a.bezObrotu = true;
                this.bezObrotu.clear();
            }
            if (this.stary) {
                if (nowyTick) {
                    // starszy klient nie wysyla pustych tickow: gdy miedzy ruchami minely dwa pingi, czegos brakuje
                    this.celuj(!k.teleport && (this.falszywePongi ? this.cisza < 150L : this.pongWyslany - this.pongPrzed < 160.0));
                    this.pongPrzed = this.pongWyslany;
                }
                this.zamknij(ms, false);
                this.ozywienie(ms);
                return true;
            }
            return k.teleport || k.ruchy < 2 || this.puste < 3;
        }

        /** Program liczy obrot z miejsca przed ruchem gracza albo tuz po nim, zawsze dla celu, ktorego widzi w tym ticku. */
        private void celuj(boolean ciagla) {
            if (this.maObrot && !Double.isNaN(this.xPrzed)) this.celownik.tick(this.ostMs, this.xPrzed, this.yPrzed, this.zPrzed, this.x, this.y, this.z, this.yaw, this.pitch, ciagla, this.spadal, this.lecial, razem(this.zalegle, this.czyn()), this.biegnie);
            if (this.maObrot && !Double.isNaN(this.xPrzed)) this.przymiarka.tick(this.ostMs, this.xPrzed, this.yPrzed, this.zPrzed, this.x, this.y, this.z, this.yaw, this.pitch, ciagla, this.spadal, this.lecial, Spust.NIC, this.biegnie);
            if (this.maObrot && !Double.isNaN(this.xPrzed)) this.krok.tick(this.x - this.xPrzed, this.z - this.zPrzed, this.yaw, this.ziemia, ciagla, this.ostMs);
            this.zalegle = Spust.NIC;
            this.spadal = !this.ziemia && this.y < this.yPrzed;
            this.lecial = !this.ziemia && this.y >= this.yPrzed;
            this.machal = this.klatka.machniecia > 0;
            this.xPrzed = this.x;
            this.yPrzed = this.y;
            this.zPrzed = this.z;
        }

        /** Co gracz zrobil lewym przyciskiem w tym ticku. Kopanie macha reka bez przerwy, wiec liczy sie tylko pierwszy zamach. */
        private int zalegle = Spust.NIC;

        private static int razem(int a, int b) {
            if (a == Spust.CIOS || b == Spust.CIOS) return Spust.CIOS;
            if (a == Spust.INNE || b == Spust.INNE) return Spust.INNE;
            return Math.max(a, b);
        }

        private int czyn() {
            Klatka k = this.klatka;
            if (k.ataki > 0) return k.pierwszyAtak == this.celownik.cel ? Spust.CIOS : Spust.INNE;
            if (k.sloty > 0 && k.slotTeraz != k.slotPrzed) return Spust.INNE;
            return k.machniecia > 0 && !this.machal && k.bloki == 0 && k.uzycia == 0 ? Spust.PUDLO : Spust.NIC;
        }

        public void machniecie(long ms) {
            if (this.zapis != null) this.zapis.pisz('m', ms);
            this.czas(ms);
            ++this.klatka.machniecia;
        }

        /** Kiedy klient ostatnio powiedzial, ze rozwija elytre (0 = jeszcze nigdy). */
        volatile long rozwinalElytre;

        public void rozwija(long ms) {
            if (this.zapis != null) this.zapis.pisz('e', ms);
            this.rozwinalElytre = ms;
        }

        public void koniecTicku(long ms) {
            if (this.zapis != null) this.zapis.pisz('t', ms);
            this.luka(ms);
            this.ostMs = ms;
            this.celuj(!this.klatka.teleport);
            this.zamknij(ms, true);
            this.ozywienie(ms);
        }

        /** Serwer wyslal teleport / obrot: klient odpowie na niego dodatkowym ruchem. */
        public void teleportWyslany() {
            if (this.zapis != null) this.zapis.pisz('T', System.currentTimeMillis());
            this.teleporty.incrementAndGet();
            ++this.wyslaneTeleporty;
            this.teleportKiedy = System.currentTimeMillis();
            this.protokol.odNowa(false, this.teleportKiedy);
        }

        private volatile long teleportKiedy;
        /** Ile razy serwer przestawil gracza (takze po cichu, bez zdarzenia dla pluginow: "moved wrongly"). */
        volatile int wyslaneTeleporty;

        /** Serwer juz przeniosl gracza, a on jeszcze o tym nie wie: robi swoje ze starego miejsca. Najwyzej 3 s, zeby nie dalo sie tego przeciagac. */
        public boolean wTeleporcie(Akcja a) {
            return (this.teleporty.get() > 0 || a != null && a.wTeleporcie) && System.currentTimeMillis() - this.teleportKiedy < 3000L;
        }

        public void obrotWyslany(long ms) {
            if (this.zapis != null) this.zapis.pisz('O', ms);
            this.wolneDo = ms + 2000L; this.protokol.odNowa(false, ms);
        }

        /** Potwierdzenie teleportu. Bez teleportu od serwera nic nie znaczy (cheat moglby tak wylaczyc liczenie ruchow). */
        public void teleport() {
            if (this.zapis != null) this.zapis.pisz('A', System.currentTimeMillis());
            if (this.teleporty.get() <= 0) return;
            this.teleporty.decrementAndGet();
            this.teleportCzeka = true;
            this.klatka.teleport = true;
        }

        public void slotPoczatkowy(int s) { this.klatka.slotPrzed = this.klatka.slotTeraz = s; }

        private int wGore;                                  // ile ruchow w gore z rzedu od ostatniej odpowiedzi klienta na nasz ping
        private double[] zanimWstal;                        // gdzie stal przed pierwszym z nich
        private volatile double[] skokNaRaz;                // {x, y, z, ruchy, ms}

        /**
         * Burrow: program wysyla caly skok (0.42, 0.75, 1.01, 1.16) w jednej chwili, stawia blok tam, gdzie stoi, i "spada" w nim.
         * Prawdziwy skok na wysokosc bloku trwa co najmniej 3 ticki. Gra, ktora na chwile stanela, nadrabia ticki naraz, ale wtedy
         * spoznia sie tez jej odpowiedz na ping; dlatego liczymy, ile tickow moglo minac od ostatniej odpowiedzi.
         */
        private void burrow(long ms) {
            if (this.wGore < 4 || this.zanimWstal == null || this.falszywePongi || this.ostPong == 0L || this.pingMin < 0 || this.y - this.zanimWstal[1] < 0.99) return;
            double spoznienie = this.ostRtt - this.pingMin;
            if (spoznienie > 60.0 || this.wGore <= (ms - this.ostPong + spoznienie + 10.0) / 50.0 + 1.0) return;
            this.skokNaRaz = new double[]{this.zanimWstal[0], this.zanimWstal[1], this.zanimWstal[2], this.wGore, ms};
        }

        /** Skok wyslany na raz tuz przed postawieniem bloku; null = nie bylo. */
        double[] skokNaRaz(long teraz) {
            double[] d = this.skokNaRaz;
            this.skokNaRaz = null;
            return d == null || teraz - d[4] > 1500.0 ? null : d;
        }

        public void blok(int bx, int by, int bz, int sciana, double hx, double hy, double hz, boolean wewnatrz, long ms) {
            if (this.zapis != null) this.zapis.pisz('b', ms, bx, by, bz, sciana, hx, hy, hz, wewnatrz);
            this.czas(ms);
            this.burrow(ms);
            Klatka k = this.klatka;
            Akcja a = this.nowa(Typ.BLOK, ms);
            a.x = bx; a.y = by; a.z = bz; a.sciana = sciana; a.hx = hx; a.hy = hy; a.hz = hz; a.wewnatrz = wewnatrz;
            ++k.bloki;
            Akcja p = k.pierwszyBlok;
            if (p == null) k.pierwszyBlok = a;
            else if (p.x != bx || p.y != by || p.z != bz || p.sciana != sciana) k.blokiRozne = Math.max(2, k.blokiRozne + 1);
            this.bezObrotu.add(a);
            this.dodaj(a);
        }

        /** Czynnosci z jednego ticku przychodza razem; dalej od siebie to juz mogly byc dwa ticki starszego klienta. */
        private static final long NARAZ_MS = 10L, SERIA_MS = 5L;

        private boolean biegnie;

        /** Klient mowi, ze zaczal albo skonczyl sprint. */
        public void sprint(boolean start, long ms) {
            if (this.zapis != null) this.zapis.pisz('s', ms, start);
            this.czas(ms);
            this.zglos(this.protokol.sprint(start, ms));
            this.biegnie = start;
            Klatka k = this.klatka;
            if (++k.sprinty == 1) k.sprintMs = ms;
            else k.sprintWrocil |= k.ciosPoSprincie && ms - k.sprintMs <= NARAZ_MS;
        }

        /** Klient opuszcza tarcze (albo przestaje uzywac innego przedmiotu). */
        public void puszcza(long ms) {
            if (this.zapis != null) this.zapis.pisz('p', ms);
            this.czas(ms);
            this.klatka.tarczaMs = ms;
        }

        public void uzycie(long ms) {
            if (this.zapis != null) this.zapis.pisz('u', ms);
            this.czas(ms);
            ++this.klatka.uzycia;
            this.klatka.tarczaWrocila |= this.klatka.ciosPoTarczy && ms - this.klatka.tarczaMs <= NARAZ_MS;
            this.dodaj(this.nowa(Typ.UZYCIE, ms));
        }

        public void atak(int encja, long ms) {
            if (this.zapis != null) this.zapis.pisz('a', ms, encja);
            this.czas(ms);
            Klatka k = this.klatka;
            Akcja a = this.nowa(Typ.ATAK, ms);
            a.encja = encja;
            ++k.ataki;
            k.ciosPoSprincie |= k.sprinty > 0;
            k.sprintWrocil |= k.sprinty >= 2 && ms - k.sprintMs <= NARAZ_MS;
            k.ciosPoTarczy |= k.tarczaMs != 0L;
            if (k.pierwszyAtak == Integer.MIN_VALUE) k.pierwszyAtak = encja;
            else if (k.pierwszyAtak != encja) k.atakiRozne = Math.max(2, k.atakiRozne + 1);
            if (this.atakKlatki == null) this.atakKlatki = a;
            this.bezObrotu.add(a);
            this.dodaj(a);
        }

        public void kopanie(boolean start, int bx, int by, int bz, int sciana, long ms) {
            if (this.zapis != null) this.zapis.pisz('k', ms, start, bx, by, bz, sciana);
            this.czas(ms);
            Klatka k = this.klatka;
            Akcja a = this.nowa(start ? Typ.KOP_START : Typ.KOP_STOP, ms);
            a.x = bx; a.y = by; a.z = bz; a.sciana = sciana;
            if (start) {
                Akcja p = k.pierwszyStart;
                if (p == null) { k.pierwszyStart = a; k.starty = 1; }
                else if (p.x != bx || p.y != by || p.z != bz) ++k.starty;
                this.ostStart = a;
            } else {
                a.zrodlo = this.ostStart;
                this.skopal(bx, by, bz, ms);
            }
            this.bezObrotu.add(a);
            this.dodaj(a);
        }

        /** Klient przerywa kopanie. Czlowiek robi to dopiero, gdy pusci przycisk albo spojrzy gdzie indziej. */
        public void przerywa(int bx, int by, int bz, long ms) {
            if (this.zapis != null) this.zapis.pisz('q', ms, bx, by, bz);
            this.czas(ms);
            Akcja z = this.ostStart;
            if (z != null && z.klatka == this.klatka && ms - z.ms <= NARAZ_MS && z.x == bx && z.y == by && z.z == bz) z.odRazuPrzerwal = true;
        }

        public void slot(int s, long ms) {
            if (this.zapis != null) this.zapis.pisz('l', ms, s);
            this.czas(ms);
            this.zglos(this.protokol.tenSamSlot(s, ms));
            Klatka k = this.klatka;
            ++k.sloty;
            if (k.naInnym && s == k.slotPrzed) k.slotWrocil = true;
            k.slotTeraz = s;
        }

        public void swap(long ms) {
            if (this.zapis != null) this.zapis.pisz('w', ms);
            this.czas(ms);
            this.dodaj(this.nowa(Typ.SWAP, ms));
        }

        public void klik(int slot, int przycisk, boolean zwykly, long ms) { this.klik(slot, przycisk, zwykly, zwykly, ms); }

        /** @param zabiera klikniecie, ktore cos zabiera ze slotu (nie: rozkladanie przeciaganiem i zbieranie dwuklikiem) */
        public void klik(int slot, int przycisk, boolean zwykly, boolean zabiera, long ms) {
            if (this.zapis != null) this.zapis.pisz('c', ms, slot, przycisk, zwykly, zabiera);
            this.czas(ms);
            Klatka k = this.klatka;
            if (zabiera) {
                if (!k.zabraneZ.contains(slot)) k.zabraneZ.add(slot);
                // klikniecia z jednej klatki gry przychodza razem, a przy szybkim przeciaganiu myszka co kilka milisekund
                if (ms - k.seriaMs > SERIA_MS) k.seria = new ArrayList<Integer>();
                k.seriaMs = ms;
                if (!k.seria.contains(slot)) k.seria.add(slot);
                if (k.seria.size() > k.przelozone.size()) k.przelozone = List.copyOf(k.seria);
            }
            this.klikMs = ms;
            if (this.poKliku < 0 && !this.nieWie(this.oknoZmienione)) this.poKliku = 0;
            Akcja a = this.nowa(Typ.KLIK, ms);
            if (ms - this.przyspMs <= 120L) a.przysp = this.przysp;
            a.slot = slot; a.przycisk = przycisk;
            ++k.kliki;
            if (zwykly) {
                if (k.pierwszyKlik == Integer.MIN_VALUE) { k.pierwszyKlik = slot; k.klikiRozne = 1; }
                else if (k.pierwszyKlik != slot) ++k.klikiRozne;
            }
            this.dodaj(a);
        }

        public void zamkniecie(long ms) {
            if (this.zapis != null) this.zapis.pisz('z', ms);
            this.czas(ms);
            ++this.klatka.zamkniecia;
            this.poKliku = -1;
        }

        // ---------------------------------------------------------------- zegar starszych klientow

        /** Do ktorej chwili klient na pewno juz dogral (w czasie serwera), liczac jego ruchy i odpowiedzi na pingi. */
        private double zegar = Double.NaN;
        private volatile double pongWyslany = Double.NaN;    // kiedy serwer wyslal ping, na ktory klient ostatnio odpowiedzial
        private int czekaj;
        private long ostStarszy, cisza, nadrabiaDo;
        private volatile long okres;
        private final long[] pingi = new long[1024];
        private final java.util.concurrent.atomic.AtomicInteger nadmiar = new java.util.concurrent.atomic.AtomicInteger();

        /**
         * Starszy klient nie mowi o pustych tickach, ale kazdy jego ruch to jeden tick, wiec przesuwa zegar o 50 ms.
         * Zegar nie moze byc pozniej, niz klient naprawde gra: odpowiedz na ping dowodzi, ze dozyl chwili jego wyslania,
         * dlatego samo stanie w miejscu nie daje zapasu na pozniejsze przyspieszenie. Lag opoznia odpowiedzi tak samo
         * jak ruchy, wiec sam sie rozlicza. Po zawieszeniu gra nadrabia do 10 tickow i wtedy zegara nie podnosimy.
         */
        private void zegarStarszy(long ms) {
            this.cisza = ms - this.ostStarszy;
            this.ostStarszy = ms;
            if (Double.isNaN(this.pongWyslany)) return;
            // keep-alive wraca takze z zawieszonej gry, wiec tu przerwe w grze widac tylko po ruchach
            // (nadrabiane ticki przychodza naraz, wiec wystarczy chwila)
            if (this.falszywePongi && this.cisza > 150L) this.nadrabiaDo = ms + 100L;
            if (Double.isNaN(this.zegar)) this.zegar = this.pongWyslany - 250.0;
            if (this.czekaj > 0) --this.czekaj;
            else if (ms <= this.nadrabiaDo) { }
            else this.zegar = Math.max(this.zegar, this.pongWyslany - 120.0);
            this.zegar += 49.85;
            if (this.zegar <= ms + 100.0) return;
            this.zegar -= 50.0;
            this.nadmiar.incrementAndGet();
        }

        /** Serwer wysyla ping o tym numerze. */
        public void ping(int nr, long ms) {
            if (this.zapis != null) this.zapis.pisz('i', ms, nr);
            synchronized (this.pingi) { this.pingi[nr & 1023] = ms; }
        }

        /**
         * Gracze na 1.16.5 nie znaja pingow: ViaBackwards odpowiada za nich od razu na serwerze. Taka odpowiedz nic nie
         * mowi o laczu, wiec u nich liczymy czas z naszych keep-alive.
         */
        volatile boolean falszywePongi;
        private long ostRtt;
        private int szybkie, ostNr = -1, brakNr = -1, brakRuchy;
        private final long[] zywe = new long[256];
        private long ostZywy, lukaKiedy;        // kiedy ostatnio takze keep-alive utknal w lagu

        public void pong(int nr, long ms) {
            if (this.zapis != null) this.zapis.pisz('o', ms, nr);
            long w;
            synchronized (this.pingi) { w = this.pingi[nr & 1023]; }
            if (w == 0L) return;
            this.szybkie = Math.max(0, Math.min(20, this.szybkie + (ms - w <= 1L ? 1 : -2)));
            if (this.szybkie >= 12) this.falszywePongi = true;
            else if (this.szybkie == 0) this.falszywePongi = false;
            if (!this.falszywePongi) {
                this.odpowiedz(w, ms, 0L);
                // gra odpowiada na kazde pytanie po kolei; kto wybiera, na ktore odpowie, ten udaje laga
                if (this.ostNr >= 0 && (nr - this.ostNr & 0xFFFFF) > 1 && (nr - this.ostNr & 0xFFFFF) < 200) {
                    Protokol.Zly z = this.protokol.pominalPytania(ms);
                    if (z != null) this.zle.add(z);
                }
                this.ostNr = nr & 0xFFFFF;
            } else this.ostNr = -1;
        }

        /** Wysylamy nasz keep-alive o tym numerze. */
        public void zywyWyslany(int nr, long ms) {
            if (this.zapis != null) this.zapis.pisz('I', ms, nr);
            synchronized (this.zywe) { this.zywe[nr & 255] = ms; }
        }

        public void zywy(int nr, long ms) {
            if (this.zapis != null) this.zapis.pisz('J', ms, nr);
            long w;
            synchronized (this.zywe) { w = this.zywe[nr & 255]; }
            if (this.falszywePongi && w != 0L) this.odpowiedz(w, ms, 250L);
            else if (this.ostNr >= 0 && this.brakNr < 0) {
                long p;
                synchronized (this.pingi) { p = this.pingi[this.ostNr + 1 & 1023]; }
                if (p != 0L && p < w && w - p < 30000L) { this.brakNr = this.ostNr; this.brakRuchy = 0; }
            }
            if (this.ostZywy != 0L && ms - this.ostZywy > 430L) this.lukaKiedy = ms;
            this.ostZywy = ms;
            this.zywy(ms);
        }

        /** @param okres co ile wysylamy pytania, poza zwyklymi dwoma tickami */
        private void odpowiedz(long w, long ms, long okres) {
            this.okres = okres;
            this.czasDrogi(ms, (int) Math.min(60000L, Math.max(0L, ms - w)));
            // pakiety ida po kolei: kto odpowiada na pozniejsze pytanie, odrzut dostal juz wczesniej (nie da sie tego przeciagac)
            for (Odrzut o; (o = this.wDrodze.peek()) != null && o.ms < w; ) { this.wDrodze.poll(); this.dostal(o, ms); }
            if (!Double.isNaN(this.pongWyslany) && w - this.pongWyslany > 150.0 + okres || this.ostPong != 0L && ms - this.ostPong > 150L + okres) this.czekaj = 14;
            this.pongWyslany = Double.isNaN(this.pongWyslany) ? w : Math.max(this.pongWyslany, w);
            long o = this.ostPong;
            this.ostPong = ms;
            this.ostRtt = ms - w;
            this.wGore = 0;
            if (o != 0L && ms - o > 180L + okres) {
                this.lagMs = ms - this.lagKiedy < 3000L ? Math.max(this.lagMs, ms - o) : ms - o;
                this.lagKiedy = ms;
            }
        }

        private final ArrayDeque<long[]> drogi = new ArrayDeque<long[]>();
        private volatile int pingMin = -1, pingMax = -1;
        private volatile long pingKiedy;

        /** Czas tam i z powrotem zmierzony na naszych pytaniach; najmniejszy i najwiekszy z ostatnich 3 s. */
        private void czasDrogi(long ms, int ile) {
            this.drogi.addLast(new long[]{ms, ile});
            while (this.drogi.size() > 60 || ms - this.drogi.peekFirst()[0] > 3000L) this.drogi.pollFirst();
            int a = Integer.MAX_VALUE, b = 0;
            for (long[] d : this.drogi) { a = Math.min(a, (int) d[1]); b = Math.max(b, (int) d[1]); }
            this.pingMin = a; this.pingMax = b; this.pingKiedy = ms;
        }

        /** -1 = nie zmierzony. */
        public int pingMin(long teraz) { return teraz - this.pingKiedy > 5000L ? -1 : this.pingMin; }

        public int pingMax(long teraz) { return teraz - this.pingKiedy > 5000L ? -1 : this.pingMax; }

        /** Czy klient na pewno nie wie jeszcze o tym, co serwer wyslal w tej chwili (nie odpowiedzial na zadne pozniejsze pytanie). */
        boolean nieWie(long wyslane) { return this.pongWyslany < wyslane; }

        /** Pajeczyny, ktore pojawily sie niedawno: miejsce i chwila, w ktorej serwer wyslal je klientowi. */
        private final Map<Long, Long> pajeczyny = new ConcurrentHashMap<Long, Long>();

        /** Bloki, ktore klient przed chwila skopal do konca. */
        private final Map<Long, Long> skopane = new ConcurrentHashMap<Long, Long>();
        /** Nie wiemy, kiedy klient dostaje nowe pajeczyny (nieznana wersja serwera). */
        volatile boolean bezPajeczyn;

        private void skopal(int x, int y, int z, long ms) {
            if (this.skopane.size() > 50) this.skopane.values().removeIf(t -> ms - t > 5000L);
            this.skopane.put(miejsce(x, y, z), ms);
        }

        private static long miejsce(int x, int y, int z) { return (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL; }

        /** Serwer wyslal klientowi nowa pajeczyne w tym miejscu. */
        public void pajeczyna(int x, int y, int z, long ms) {
            if (this.pajeczyny.size() > 300) this.pajeczyny.values().removeIf(t -> ms - t > 10000L);
            if (this.pajeczyny.putIfAbsent(miejsce(x, y, z), ms) != null) return;
            this.ostPajeczyna = ms;
            if (this.zapis != null) this.zapis.pisz('+', ms, x, y, z);
        }

        private volatile long ostPajeczyna;

        /** Czy ktoras nowa pajeczyna mogla jeszcze nie dojsc do klienta. */
        boolean swiezaPajeczyna(long ms) {
            long t = this.ostPajeczyna;
            return t != 0L && ms - t < 3000L && (this.falszywePongi || Double.isNaN(this.pongWyslany) ? ms - t < 300L + 2L * Math.max(0, this.pingMax) : this.pongWyslany < t + 100.0);
        }

        /** Serwer wyslal klientowi, ze w tym miejscu jest teraz cos innego. */
        public void bezPajeczyny(int x, int y, int z) {
            if (this.pajeczyny.isEmpty() || this.pajeczyny.remove(miejsce(x, y, z)) == null) return;
            if (this.zapis != null) this.zapis.pisz('-', System.currentTimeMillis(), x, y, z);
        }

        /** Czy w chwili tego ciosu klient na pewno mial juz te pajeczyne u siebie. */
        boolean znaPajeczyne(Akcja a, int x, int y, int z) {
            long m = miejsce(x, y, z);
            Long t = this.skopane.get(m);
            if (t != null && a.ms - t < 600L + 2L * Math.max(0, this.pingMax)) return false;       // u siebie juz ja skopal, a serwer jeszcze liczy
            t = this.pajeczyny.get(m);
            if (t == null) return true;
            if (!Double.isNaN(a.znane)) return a.znane > t;
            return a.ms - t > 300L + 2L * Math.max(0, this.pingMax);
        }

        /** Ile tickow ponad norme przybylo od ostatniego pytania (tylko starsze wersje gry). */
        int nadmiarTickow() { return this.nadmiar.getAndSet(0); }

        // ---------------------------------------------------------------- blink

        /** Nasz keep-alive wrocil: polaczenie dziala. Jesli mimo to nie ma zadnego ticku, klient je zatrzymuje. */
        public void zywy(long ms) {
            if (this.ostMs == 0L) return;
            if (ms - this.ostMs < 400L) { this.zywyWCiszy = 0; return; }
            if (this.zywyWCiszy == 0) {
                this.ciszaOd = this.ostMs;
                this.cx = this.x; this.cy = this.y; this.cz = this.z;
            }
            ++this.zywyWCiszy;
        }

        /**
         * Koniec ciszy. Zawieszony klient po odwieszeniu nadrabia najwyzej 10 tickow (tak dziala sama gra), a blink
         * oddaje WSZYSTKIE zatrzymane ticki naraz. Lag lacza nie wchodzi w gre, bo keep-alive caly czas wracal.
         */
        private void ozywienie(long ms) {
            if (this.zywyWCiszy >= 2 && this.poCiszy == 0) {
                this.ciszaMs = ms - this.ciszaOd;
                this.poCiszyMs = ms;
                this.poCiszy = 1;
                this.blinkZgloszony = false;
                this.zywyWCiszy = 0;
                return;
            }
            if (this.poCiszy == 0) return;
            if (ms - this.poCiszyMs > 150L) { this.poCiszy = 0; return; }
            ++this.poCiszy;
            // starszy klient milczy tez, gdy gracz po prostu stoi; jesli potem utknal takze keep-alive, to byl zwykly lag
            if (this.stary && this.lukaKiedy != 0L && ms - this.lukaKiedy < 1000L) { this.poCiszy = 0; return; }
            if (!this.blinkZgloszony && this.poCiszy > this.paczka) {
                this.blinkZgloszony = true;
                Akcja a = new Akcja(Typ.BLINK, this.klatka, ms);
                a.px = this.cx; a.py = this.cy; a.pz = this.cz;
                a.ile = (int) (this.ciszaMs / 50L);
                this.dodaj(a);
            }
        }

        /** Czy wlasnie wysypuje zatrzymane pakiety (ciosy z takiej paczki nie licza sie). */
        public boolean wysypuje() { return this.poCiszy > this.paczka; }
    }

    /** Kat miedzy dwoma kierunkami patrzenia w stopniach. */
    static double kat(float y1, float p1, float y2, float p2) {
        double a = Math.toRadians(p1), b = Math.toRadians(p2), d = Math.toRadians(y1 - y2);
        double c = Math.sin(a) * Math.sin(b) + Math.cos(a) * Math.cos(b) * Math.cos(d);
        return Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, c))));
    }

    // ==================================================================================
    //  GRACZE
    // ==================================================================================

    private final Vexorac plugin;
    private final Map<UUID, Strumien> gracze = new ConcurrentHashMap<UUID, Strumien>();
    private Klasy klasy;
    private boolean zepsute;
    /** O kazdym rodzaju bledu mowimy raz, zeby nie zasypac konsoli. */
    private final java.util.Set<String> znaneBledy = ConcurrentHashMap.newKeySet();

    public Pakiety(Vexorac plugin) { this.plugin = plugin; }

    /** Strumien gracza albo null, gdy na tym serwerze nie da sie czytac pakietow (zostaja checki ze zdarzen). */
    public Strumien strumien(Player p) { return this.gracze.get(p.getUniqueId()); }

    /** Do testow w symulatorze: strumien karmiony recznie zamiast przez siec. */
    public void podlacz(Player p, Strumien s) { this.gracze.put(p.getUniqueId(), s); }

    @EventHandler(priority = EventPriority.LOW)
    public void onJoin(PlayerJoinEvent e) { this.dodaj(e.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) { this.gracze.remove(e.getPlayer().getUniqueId()); }

    public void dodaj(Player p) {
        if (this.zepsute || bedrock(p)) return;
        try {
            Channel kanal = kanal(p);
            if (this.klasy == null) this.klasy = new Klasy(p.getClass().getClassLoader(), "net.minecraft.");
            PlayerData d = this.plugin.data(p);
            Strumien s = new Strumien(p.getEntityId());
            s.protokol.odNowa(true, System.currentTimeMillis());
            s.stary = d.staraGra;
            s.slotPoczatkowy(p.getInventory().getHeldItemSlot());
            this.gracze.put(p.getUniqueId(), s);
            s.widziOdrzut = this.klasy.odrzut != null;
            Obsluga o = new Obsluga(this.klasy, s, () -> d.staraGra, this.plugin::tickNow, p.getEntityId());
            String nick = p.getName();
            o.blad = (co, bez) -> {
                if (bez) this.gracze.remove(p.getUniqueId(), s);       // dalej pilnuja go checki ze zdarzen serwera
                if (bez || this.znaneBledy.add(co)) this.plugin.getLogger().warning("Vexorac: nie umiem odczytać pakietu gracza " + nick + " (" + co + "). "
                        + (bez ? "Zdarza się to za często, więc sprawdzam tego gracza prostszym sposobem." : "Pomijam ten jeden pakiet."));
            };
            kanal.eventLoop().execute(() -> {
                ChannelPipeline rura = kanal.pipeline();
                if (rura.get(NAZWA) != null) rura.remove(NAZWA);
                String przed = rura.get(STRAZNIK) != null ? STRAZNIK : "packet_handler";
                if (rura.get(przed) != null) rura.addBefore(przed, NAZWA, o);
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            this.zepsute = true;
            this.gracze.clear();
            this.plugin.getLogger().warning("Vexorac: na tej wersji serwera nie mogę czytać kolejności pakietów, działa zwykłe sprawdzanie: " + e);
        }
    }

    private static final String STRAZNIK = "vexorac_straznik";

    public void stop() {
        if (this.zepsute) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                Channel kanal = kanal(p);
                kanal.eventLoop().execute(() -> { if (kanal.pipeline().get(NAZWA) != null) kanal.pipeline().remove(NAZWA); });
            } catch (ReflectiveOperationException | RuntimeException ignore) {}
        }
    }

    /** Gracz z telefonu przez Geysera (takze z polaczonym kontem Java): jego galka porusza go pod dowolnym katem. */
    static boolean geyser(Player p) {
        try {
            String marka = p.getClientBrandName();
            return marka != null && marka.toLowerCase(java.util.Locale.ROOT).contains("geyser");
        } catch (Throwable stareApi) { return false; }
    }

    static boolean bedrock(Player p) { return p.getUniqueId().getMostSignificantBits() == 0L; }

    private static Channel kanal(Player p) throws ReflectiveOperationException {
        Object o = p.getClass().getMethod("getHandle").invoke(p);
        return (Channel) pole(pole(pole(o, "connection"), "connection"), "channel");
    }

    private static Object pole(Object o, String nazwa) throws ReflectiveOperationException {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(nazwa);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException dalej) { }
        }
        throw new NoSuchFieldException(nazwa);
    }

    // ==================================================================================
    //  CZYTANIE PAKIETOW SERWERA
    // ==================================================================================

    static final class Klasy {
        final Class<?> ruch, tick, teleport, blok, uzycie, atak, machniecie, polecenie, kopanie, klik, zamkniecie, slot, pong, zywy;
        final Field rx, ry, rz, ryaw, rpitch, rMaPoz, rMaObrot, rZiemia;
        final Field atakId, atakAkcja, pongId;
        final Object atakStala;
        final Method polecenieAkcja, hit, hitPoz, hitSciana, hitMiejsce, hitWewnatrz, px, py, pz;
        final Field vx, vy, vz;
        final Method kopAkcja, kopPoz, kopSciana, slotNr, klikSlot, klikPrzycisk, klikTryb, zywyId;
        final Constructor<?> nowyZywy, nowyPing;
        final Class<?> obrotSerwera, teleportSerwera, ping;
        final Field pingId;
        private final Class<?> eRuch, eMiejsce, eTeleport;
        private final Field eRuchId, eRuchPoz, eMiejsceId, eTeleportId;
        /** Ruch lodki albo wierzchowca, ktorym gracz kieruje. */
        final Class<?> pojazd, pojazdCofniety;
        private final Method[] pojazdMiejsce, cofnieteMiejsce;
        /** Pakiet odrzutu albo null, gdy ta wersja serwera zapisuje go inaczej (wtedy zostaje zdarzenie Bukkita). */
        final Class<?> odrzut;
        private Field odrzutId;
        private Method odrzutX, odrzutY, odrzutZ, odrzutWektor;
        /** Pakiet wybuchu: niesie wlasny odrzut gracza, o ktorym nie mowi zadne zdarzenie, gdy wybuch nie niszczy blokow. */
        final Class<?> wybuch;
        private Method wybuchOdrzut, wybuchX, wybuchY, wybuchZ;
        final Protokol.Pola inne;
        final Class<?> odrodzenie;
        final java.util.Map<Class<?>, Method> czat = new java.util.HashMap<Class<?>, Method>();     // wiadomosci i komendy: skad wziac tresc
        final java.util.Set<Class<?>> okna = new java.util.HashSet<Class<?>>();     // pakiety serwera, po ktorych gra sama zamyka albo zmienia okno

        Klasy(ClassLoader cl, String p) throws ReflectiveOperationException {
            String g = p + "network.protocol.game.", c = p + "network.protocol.common.";
            this.ruch = Class.forName(g + "ServerboundMovePlayerPacket", true, cl);
            this.rx = f(this.ruch, "x"); this.ry = f(this.ruch, "y"); this.rz = f(this.ruch, "z");
            this.ryaw = f(this.ruch, "yRot"); this.rpitch = f(this.ruch, "xRot");
            this.rMaPoz = f(this.ruch, "hasPos"); this.rMaObrot = f(this.ruch, "hasRot"); this.rZiemia = f(this.ruch, "onGround");
            this.tick = opcja(cl, g + "ServerboundClientTickEndPacket");             // od 1.21.2
            this.pojazd = opcja(cl, g + "ServerboundMoveVehiclePacket");
            this.pojazdCofniety = opcja(cl, g + "ClientboundMoveVehiclePacket");
            this.teleport = Class.forName(g + "ServerboundAcceptTeleportationPacket", true, cl);
            this.blok = Class.forName(g + "ServerboundUseItemOnPacket", true, cl);
            this.hit = m(this.blok, "getHitResult");
            Class<?> bhr = this.hit.getReturnType();
            this.hitPoz = m(bhr, "getBlockPos");
            this.hitSciana = m(bhr, "getDirection");
            this.hitMiejsce = m(bhr, "getLocation");
            this.hitWewnatrz = m(bhr, "isInside");
            Class<?> bp = this.hitPoz.getReturnType();
            this.px = m(bp, "getX"); this.py = m(bp, "getY"); this.pz = m(bp, "getZ");
            Class<?> v = this.hitMiejsce.getReturnType();
            this.vx = f(v, "x"); this.vy = f(v, "y"); this.vz = f(v, "z");
            this.pojazdMiejsce = miejsce(this.pojazd);
            this.cofnieteMiejsce = miejsce(this.pojazdCofniety);
            this.uzycie = Class.forName(g + "ServerboundUseItemPacket", true, cl);
            this.atak = Class.forName(g + "ServerboundInteractPacket", true, cl);
            this.machniecie = Class.forName(g + "ServerboundSwingPacket", true, cl);
            this.polecenie = Class.forName(g + "ServerboundPlayerCommandPacket", true, cl);
            this.polecenieAkcja = m(this.polecenie, "getAction", "action");
            this.atakId = f(this.atak, "entityId");
            this.atakAkcja = f(this.atak, "action");
            this.atakStala = f(this.atak, "ATTACK_ACTION").get(null);
            this.kopanie = Class.forName(g + "ServerboundPlayerActionPacket", true, cl);
            this.kopAkcja = m(this.kopanie, "getAction");
            this.kopPoz = m(this.kopanie, "getPos");
            this.kopSciana = m(this.kopanie, "getDirection");
            this.slot = Class.forName(g + "ServerboundSetCarriedItemPacket", true, cl);
            this.slotNr = m(this.slot, "getSlot");
            this.klik = Class.forName(g + "ServerboundContainerClickPacket", true, cl);
            this.klikSlot = m(this.klik, "getSlotNum", "slotNum");
            this.klikPrzycisk = m(this.klik, "getButtonNum", "buttonNum");
            this.klikTryb = m(this.klik, "getClickType", "clickType");
            this.zamkniecie = Class.forName(g + "ServerboundContainerClosePacket", true, cl);
            this.pong = Class.forName(c + "ServerboundPongPacket", true, cl);
            this.pongId = f(this.pong, "id");
            this.ping = Class.forName(c + "ClientboundPingPacket", true, cl);
            this.pingId = f(this.ping, "id");
            this.nowyPing = this.ping.getConstructor(Integer.TYPE);
            this.eRuch = Class.forName(g + "ClientboundMoveEntityPacket", true, cl);
            this.eRuchId = f(this.eRuch, "entityId"); this.eRuchPoz = f(this.eRuch, "hasPos");
            this.eMiejsce = opcja(cl, g + "ClientboundEntityPositionSyncPacket");    // od 1.21.2
            this.eMiejsceId = this.eMiejsce == null ? null : f(this.eMiejsce, "id");
            this.eTeleport = Class.forName(g + "ClientboundTeleportEntityPacket", true, cl);
            this.eTeleportId = f(this.eTeleport, "id");
            this.zywy = Class.forName(c + "ServerboundKeepAlivePacket", true, cl);
            this.zywyId = m(this.zywy, "getId", "id");
            this.nowyZywy = Class.forName(c + "ClientboundKeepAlivePacket", true, cl).getConstructor(Long.TYPE);
            Class<?> os = null;
            try { os = Class.forName(g + "ClientboundPlayerRotationPacket", true, cl); } catch (ClassNotFoundException brak) { }
            this.obrotSerwera = os;
            this.teleportSerwera = Class.forName(g + "ClientboundPlayerPositionPacket", true, cl);
            Class<?> od = null;
            try {
                od = Class.forName(g + "ClientboundSetEntityMotionPacket", true, cl);
                this.odrzutId = f(od, "id");
                try {
                    this.odrzutX = m(od, "getXa"); this.odrzutY = m(od, "getYa"); this.odrzutZ = m(od, "getZa");
                    if (this.odrzutX.getReturnType() != Double.TYPE) od = null;
                } catch (NoSuchMethodException nowszaGra) {
                    this.odrzutWektor = m(od, "getMovement", "movement");
                    if (this.odrzutWektor.getReturnType() != v) od = null;
                }
            } catch (ReflectiveOperationException brak) { od = null; }
            this.odrzut = od;
            Class<?> wy = null;
            try {
                wy = Class.forName(g + "ClientboundExplodePacket", true, cl);
                try {
                    this.wybuchOdrzut = m(wy, "playerKnockback");
                    if (this.wybuchOdrzut.getReturnType() != java.util.Optional.class) wy = null;
                } catch (NoSuchMethodException starszaGra) {        // do 1.21.1 trzy osobne liczby
                    this.wybuchX = m(wy, "getKnockbackX"); this.wybuchY = m(wy, "getKnockbackY"); this.wybuchZ = m(wy, "getKnockbackZ");
                }
            } catch (ReflectiveOperationException brak) { wy = null; }
            this.wybuch = wy;
            this.inne = new Protokol.Pola(cl, p);
            this.bloki(cl, g);
            for (String n : new String[]{"ServerboundChatPacket", "ServerboundChatCommandPacket", "ServerboundChatCommandSignedPacket"}) {
                Class<?> w = klasa(cl, g + n);
                if (w != null) this.czat.put(w, m(w, n.contains("Command") ? "command" : "message"));
            }
            Class<?> odr = null;
            try { odr = Class.forName(g + "ClientboundRespawnPacket", true, cl); } catch (ClassNotFoundException brak) { }
            this.odrodzenie = odr;
            for (String n : new String[]{g + "ClientboundOpenScreenPacket", g + "ClientboundContainerClosePacket", g + "ClientboundOpenBookPacket", g + "ClientboundOpenSignEditorPacket",
                    g + "ClientboundHorseScreenOpenPacket", g + "ClientboundMountScreenOpenPacket", c + "ClientboundShowDialogPacket"}) {
                Class<?> o = klasa(cl, n);
                if (o != null) this.okna.add(o);
            }
        }

        // zmiany blokow wysylane do klienta: interesuja nas tylko pajeczyny
        private Class<?> zmianaBloku, zmianaBlokow;
        private Field zbPoz, zbStan, zsSekcja, zsMiejsca, zsStany;
        private Object stanPajeczyny;

        private void bloki(ClassLoader cl, String g) {
            try {
                Object pajeczyna = Class.forName("net.minecraft.world.level.block.Blocks", true, cl).getField("COBWEB").get(null);
                this.stanPajeczyny = m(pajeczyna.getClass(), "defaultBlockState").invoke(pajeczyna);
                Class<?> a = Class.forName(g + "ClientboundBlockUpdatePacket", true, cl), b = Class.forName(g + "ClientboundSectionBlocksUpdatePacket", true, cl);
                this.zbPoz = f(a, "pos"); this.zbStan = f(a, "blockState");
                this.zsSekcja = f(b, "sectionPos"); this.zsMiejsca = f(b, "positions"); this.zsStany = f(b, "states");
                this.zmianaBloku = a; this.zmianaBlokow = b;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException brak) { this.zmianaBloku = this.zmianaBlokow = null; }
        }

        /** Czy da sie sledzic nowe pajeczyny. Bez tego nie wiadomo, czy gracz juz je widzi, wiec ciosow przez nie nie oceniamy. */
        boolean znaPajeczyny() { return this.zmianaBloku != null; }

        /** Zapisuje pajeczyny, ktore serwer wlasnie postawil albo zabral u klienta. */
        void bloki(Object o, Strumien s, long ms) {
            Class<?> c = o.getClass();
            if (c != this.zmianaBloku && c != this.zmianaBlokow) return;
            try {
                if (c == this.zmianaBloku) {
                    Object p = this.zbPoz.get(o);
                    this.blok(s, this.zbStan.get(o), (Integer) this.px.invoke(p), (Integer) this.py.invoke(p), (Integer) this.pz.invoke(p), ms);
                    return;
                }
                Object sekcja = this.zsSekcja.get(o);
                int x = (Integer) this.px.invoke(sekcja) << 4, y = (Integer) this.py.invoke(sekcja) << 4, z = (Integer) this.pz.invoke(sekcja) << 4;
                short[] gdzie = (short[]) this.zsMiejsca.get(o);
                Object[] stany = (Object[]) this.zsStany.get(o);
                for (int i = 0; i < gdzie.length; ++i) this.blok(s, stany[i], x + (gdzie[i] >>> 8 & 15), y + (gdzie[i] & 15), z + (gdzie[i] >>> 4 & 15), ms);
            } catch (ReflectiveOperationException | RuntimeException e) { this.zmianaBloku = this.zmianaBlokow = null; }
        }

        private void blok(Strumien s, Object stan, int x, int y, int z, long ms) {
            if (stan == this.stanPajeczyny) s.pajeczyna(x, y, z, ms);
            else s.bezPajeczyny(x, y, z);
        }

        private static Class<?> klasa(ClassLoader cl, String n) {
            try { return Class.forName(n, true, cl); } catch (ClassNotFoundException | LinkageError brak) { return null; }
        }

        /** O ile wybuch popchnie gracza albo null, gdy go nie dosiegnal. */
        double[] wybuch(Object o) {
            try {
                double[] v;
                if (this.wybuchOdrzut == null) {
                    v = new double[]{(Float) this.wybuchX.invoke(o), (Float) this.wybuchY.invoke(o), (Float) this.wybuchZ.invoke(o)};
                } else {
                    Object w = ((java.util.Optional<?>) this.wybuchOdrzut.invoke(o)).orElse(null);
                    if (w == null) return null;
                    v = new double[]{this.vx.getDouble(w), this.vy.getDouble(w), this.vz.getDouble(w)};
                }
                return v[0] * v[0] + v[1] * v[1] + v[2] * v[2] < 1.0E-6 ? null : v;
            } catch (ReflectiveOperationException | RuntimeException e) { return null; }
        }

        /** Miejsce w pakiecie ruchu pojazdu: jedna metoda, a do 1.21.3 trzy osobne liczby. */
        private static Method[] miejsce(Class<?> c) throws ReflectiveOperationException {
            if (c == null) return null;
            try { return new Method[]{m(c, "position")}; } catch (NoSuchMethodException starszaGra) { return new Method[]{m(c, "getX"), m(c, "getY"), m(c, "getZ")}; }
        }

        /** Gdzie klient postawil swoj pojazd (albo gdzie serwer go cofnal): x, y, z. */
        double[] pojazd(Object o) throws ReflectiveOperationException {
            Method[] g = o.getClass() == this.pojazd ? this.pojazdMiejsce : this.cofnieteMiejsce;
            if (g.length == 3) return new double[]{(Double) g[0].invoke(o), (Double) g[1].invoke(o), (Double) g[2].invoke(o)};
            Object w = g[0].invoke(o);
            return new double[]{this.vx.getDouble(w), this.vy.getDouble(w), this.vz.getDouble(w)};
        }

        /** Predkosc z pakietu odrzutu, jesli dotyczy tej istoty, inaczej null. */
        double[] odrzut(Object o, int istota) {
            try {
                if (this.odrzutId.getInt(o) != istota) return null;
                if (this.odrzutWektor == null) return new double[]{(Double) this.odrzutX.invoke(o), (Double) this.odrzutY.invoke(o), (Double) this.odrzutZ.invoke(o)};
                Object w = this.odrzutWektor.invoke(o);
                return new double[]{this.vx.getDouble(w), this.vy.getDouble(w), this.vz.getDouble(w)};
            } catch (ReflectiveOperationException e) { return null; }
        }

        /** Numer istoty, ktorej nowe miejsce niesie ten pakiet, albo -1. */
        int czyjRuch(Object o) {
            try {
                if (this.eRuch.isInstance(o)) return this.eRuchPoz.getBoolean(o) ? this.eRuchId.getInt(o) : -1;
                if (o.getClass() == this.eMiejsce) return this.eMiejsceId.getInt(o);
                return o.getClass() == this.eTeleport ? this.eTeleportId.getInt(o) : -1;
            } catch (IllegalAccessException e) { return -1; }
        }

        /** Pakiet, ktorego starsze wersje serwera jeszcze nie znaja. */
        private static Class<?> opcja(ClassLoader cl, String n) {
            try { return Class.forName(n, true, cl); } catch (ClassNotFoundException brak) { return null; }
        }

        private static Field f(Class<?> c, String n) throws ReflectiveOperationException {
            Field f = c.getDeclaredField(n);
            f.setAccessible(true);
            return f;
        }

        /** Mojang zamienia czesc pakietow na rekordy (getSlotNum -> slotNum), wiec probujemy obu nazw. */
        private static Method m(Class<?> c, String... nazwy) throws ReflectiveOperationException {
            for (String n : nazwy) {
                try {
                    Method m = c.getMethod(n);
                    m.setAccessible(true);
                    return m;
                } catch (NoSuchMethodException dalej) { }
            }
            throw new NoSuchMethodException(c.getName() + "." + nazwy[0]);
        }
    }

    static final class Obsluga extends ChannelDuplexHandler {
        private final Klasy k;
        private final Strumien s;
        private final java.util.function.BooleanSupplier stary;
        private final java.util.function.IntSupplier tick;
        private final ArrayList<Object> czeka = new ArrayList<Object>();
        private int partia;
        private long ostZywy;
        private int nrZywy;
        /** Dostaje opis bledu i to, czy przestajemy analizowac pakiety tego gracza. */
        java.util.function.BiConsumer<String, Boolean> blad = (co, bez) -> {};
        private int bledy, pakiety;
        private boolean bez;
        private final int ja;

        Obsluga(Klasy k, Strumien s, java.util.function.BooleanSupplier stary, java.util.function.IntSupplier tick, int ja) {
            this.ja = ja;
            this.tick = tick;
            this.k = k;
            this.s = s;
            this.stary = stary;
        }

        /** Jeden dziwny pakiet pomijamy. Dopiero gdy nie rozumiemy duzej czesci pakietow, analiza tego gracza sie konczy. */
        private void zlicz(Object o, Exception e) {
            this.bez |= ++this.bledy >= 50 && this.bledy * 5 > this.pakiety;
            try {
                this.blad.accept(o.getClass().getSimpleName() + ", " + e, this.bez);
            } catch (RuntimeException ignore) {}
        }

        /** Zaraz za ruchem przeciwnika idzie pytanie: odpowiedz mowi, od ktorego ticku gracz widzi go w nowym miejscu. */
        private void pytaj(ChannelHandlerContext ctx, Celownik c, long zywy, int ping) {
            int nr = c.wyslano(this.tick.getAsInt());
            try {
                ctx.write(this.s.falszywePongi ? this.k.nowyZywy.newInstance(zywy | (long) nr) : this.k.nowyPing.newInstance(ping | nr), ctx.newPromise());
            } catch (ReflectiveOperationException | RuntimeException e) {
                c.cel = -1;
            }
        }

        /** Raz na 250 ms wlasny keep-alive: klient odpowiada na niego od razu, nawet gdy blink zatrzymuje cala reszte. */
        private void zywy(ChannelHandlerContext ctx, long ms) {
            if (ms - this.ostZywy < 250L) return;
            this.ostZywy = ms;
            try {
                this.s.zywyWyslany(++this.nrZywy, ms);
                ctx.write(this.k.nowyZywy.newInstance(KEEPALIVE | (long) (this.nrZywy & 0x7FFFFFFF)), ctx.newPromise());
            } catch (ReflectiveOperationException | RuntimeException e) {
                this.ostZywy = Long.MAX_VALUE;
            }
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object o, ChannelPromise obietnica) throws Exception {
            if (this.bez) {
                super.write(ctx, o, obietnica);
                return;
            }
            long ms = System.currentTimeMillis();
            int czyj = -1, nrOdrzutu = -1;
            int[] cele = {-1, -1};
            try {
                czyj = this.czyj(o, cele);
                nrOdrzutu = this.podejrzyj(o, ms);
            } catch (ReflectiveOperationException | RuntimeException e) {
                this.zlicz(o, e);       // pakiet i tak musi dojsc do gracza
            }
            super.write(ctx, o, obietnica);
            if (nrOdrzutu != -1) try {
                ctx.write(this.s.falszywePongi ? this.k.nowyZywy.newInstance(ZYWY_ODRZUT | (long) nrOdrzutu) : this.k.nowyPing.newInstance(PING_ODRZUT | nrOdrzutu), ctx.newPromise());
            } catch (ReflectiveOperationException | RuntimeException e) { this.s.odrzutDoszedl(nrOdrzutu, ms); }
            if (czyj != -1 && czyj == cele[0]) this.pytaj(ctx, this.s.celownik, ZYWY_CEL, PING_CEL);
            if (czyj != -1 && czyj == cele[1]) this.pytaj(ctx, this.s.przymiarka, ZYWY_PRZED, PING_PRZED);
            this.zywy(ctx, ms);
        }

        /** Kogo dotyczy ten ruch (-1 = nikogo waznego); w cele zapisuje obecny cel i nastepny. */
        private int czyj(Object o, int[] cele) throws ReflectiveOperationException {
            cele[0] = this.s.celownik.cel;
            cele[1] = this.s.przymiarka.cel;
            return cele[0] == -1 && cele[1] == -1 ? -1 : this.k.czyjRuch(o);
        }

        /** Co serwer wlasnie wysyla graczowi. Zwraca numer odrzutu, o ktory trzeba potem zapytac klienta, albo -1. */
        private int podejrzyj(Object o, long ms) throws ReflectiveOperationException {
            if (o.getClass() == this.k.teleportSerwera) this.s.teleportWyslany();
            else if (o.getClass() == this.k.obrotSerwera) this.s.obrotWyslany(ms);
            else if (o.getClass() == this.k.pojazdCofniety) this.s.pojazdCofniety = this.k.pojazd(o);
            else if (o.getClass() == this.k.odrodzenie) { this.s.protokol.odNowa(true, ms); this.s.oknoOdSerwera(ms); }
            else if (this.k.okna.contains(o.getClass())) this.s.oknoOdSerwera(ms);
            else if (o.getClass() == this.k.ping) {
                int nr = this.k.pingId.getInt(o);
                if ((nr & 0xFFF00000) == 0x5AC00000) this.s.ping(nr, ms);
            }
            if (this.k.znaPajeczyny()) this.k.bloki(o, this.s, ms);
            else this.s.bezPajeczyn = true;
            boolean wybuch = this.k.odrzut != null && o.getClass() == this.k.wybuch;
            double[] v = wybuch ? this.k.wybuch(o) : this.k.odrzut != null && o.getClass() == this.k.odrzut ? this.k.odrzut(o, this.ja) : null;
            if (v == null && !wybuch && this.s.pojazd != -1 && this.k.odrzut != null && o.getClass() == this.k.odrzut) {
                double[] w = this.k.odrzut(o, this.s.pojazd);
                if (w != null && w[0] * w[0] + w[1] * w[1] + w[2] * w[2] > 0.0025) this.s.pojazdPchniety = ms;
            }
            return v == null ? -1 : this.s.odrzutWyslany(v[0], v[1], v[2], wybuch, ms);
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object o) throws Exception {
            Class<?> c = o.getClass();
            long ms = System.currentTimeMillis();
            boolean koniec = false, trzymaj = false, nasz = false;
            ++this.pakiety;
            // odpowiedzi na nasze wlasne pytania lapiemy zawsze: serwer wyrzucilby gracza za keep-alive, o ktory nie prosil
            try {
                if (c == this.k.zywy) {
                    long id = ((Number) this.k.zywyId.invoke(o)).longValue();
                    if (id >>> 32 == KEEPALIVE >>> 32 || id >>> 32 == ZYWY_CEL >>> 32 || id >>> 32 == ZYWY_PRZED >>> 32 || id >>> 32 == ZYWY_ODRZUT >>> 32) {
                        nasz = true;
                        if (id >>> 32 == KEEPALIVE >>> 32) this.s.zywy((int) id, ms);
                        else if (id >>> 32 == ZYWY_ODRZUT >>> 32) this.s.odrzutDoszedl((int) id & 0xFFFFF, ms);
                        else (id >>> 32 == ZYWY_CEL >>> 32 ? this.s.celownik : this.s.przymiarka).potwierdzono((int) id & 0xFFFFF);
                        ReferenceCountUtil.release(o);
                        return;
                    }
                } else if (c == this.k.pong) {
                    int nr = this.k.pongId.getInt(o);
                    if ((nr & 0xFFF00000) == PING_CEL || (nr & 0xFFF00000) == PING_PRZED) {
                        nasz = true;
                        ((nr & 0xFFF00000) == PING_CEL ? this.s.celownik : this.s.przymiarka).potwierdzono(nr & 0xFFFFF);
                        ReferenceCountUtil.release(o);
                        return;
                    }
                    if ((nr & 0xFFF00000) == PING_ODRZUT) {
                        nasz = true;
                        this.s.odrzutDoszedl(nr & 0xFFFFF, ms);
                        ReferenceCountUtil.release(o);
                        return;
                    }
                    if ((nr & 0xFFF00000) == 0x5AC00000) this.s.pong(nr, ms);
                } else if (!this.bez) {
                    this.s.stary = this.stary.getAsBoolean();
                    Protokol.Zly zly = this.niemozliwy(c, o, ms);
                    if (zly != null) {
                        this.s.zglos(zly);
                        ReferenceCountUtil.release(o);
                        return;
                    }
                    if (c == this.k.tick) {
                        if (!this.s.stary) { this.s.koniecTicku(ms); koniec = true; }
                    } else if (this.k.ruch.isAssignableFrom(c)) {
                        boolean wpusc = this.s.ruch(this.k.rMaPoz.getBoolean(o), this.k.rx.getDouble(o), this.k.ry.getDouble(o), this.k.rz.getDouble(o),
                                this.k.rMaObrot.getBoolean(o), this.k.ryaw.getFloat(o), this.k.rpitch.getFloat(o), this.k.rZiemia.getBoolean(o), ms);
                        if (!wpusc) {
                            ReferenceCountUtil.release(o);
                            return;
                        }
                        koniec = this.s.stary;
                    } else if (c == this.k.pojazd) this.s.pojazd(this.k.pojazd(o));
                    else if (this.k.czat.containsKey(c)) this.s.pisze((String) this.k.czat.get(c).invoke(o), ms);
                    else trzymaj = this.czynnosc(c, o, ms);
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                this.zlicz(o, e);       // nigdy nie zatrzymujemy gry gracza przez wlasny blad
                if (nasz) {
                    ReferenceCountUtil.release(o);
                    return;
                }
                koniec = true;
            }
            if (this.czeka.isEmpty() && !trzymaj) {
                ctx.fireChannelRead(o);
                return;
            }
            this.czeka.add(o);
            if (koniec || this.czeka.size() >= 60) this.oddaj(ctx);
            else if (this.czeka.size() == 1) {
                int n = this.partia;
                ctx.executor().schedule(() -> { if (n == this.partia) this.oddaj(ctx); }, this.s.stary ? 15L : 150L, TimeUnit.MILLISECONDS);
            }
        }

        /** Pakiet, ktorego serwer w ogole nie powinien zobaczyc (null = w porzadku). */
        private Protokol.Zly niemozliwy(Class<?> c, Object o, long ms) throws ReflectiveOperationException {
            Protokol r = this.s.protokol;
            if (!r.wlaczony && !r.crash) return null;
            if (this.k.ruch.isAssignableFrom(c)) {
                return r.ruch(this.k.rMaPoz.getBoolean(o), this.k.rx.getDouble(o), this.k.ry.getDouble(o), this.k.rz.getDouble(o),
                        this.k.rMaObrot.getBoolean(o), this.k.ryaw.getFloat(o), this.k.rpitch.getFloat(o), ms);
            }
            if (c == this.k.blok) {
                Object h = this.k.hit.invoke(o), b = this.k.hitPoz.invoke(h), v = this.k.hitMiejsce.invoke(h);
                return r.klik(this.k.vx.getDouble(v) - (Integer) this.k.px.invoke(b), this.k.vy.getDouble(v) - (Integer) this.k.py.invoke(b),
                        this.k.vz.getDouble(v) - (Integer) this.k.pz.invoke(b), ms);
            }
            if (c == this.k.atak) return r.atak(this.k.atakId.getInt(o), ms);
            if (c == this.k.slot) return r.slot((Integer) this.k.slotNr.invoke(o), ms);
            if (c == this.k.kopanie) {
                String a = ((Enum<?>) this.k.kopAkcja.invoke(o)).name();
                if (!a.equals("RELEASE_USE_ITEM") && !a.equals("SWAP_ITEM_WITH_OFFHAND") && !a.startsWith("DROP_")) return null;
                Object b = this.k.kopPoz.invoke(o);
                return r.bezBloku((Integer) this.k.px.invoke(b), (Integer) this.k.py.invoke(b), (Integer) this.k.pz.invoke(b), ((Enum<?>) this.k.kopSciana.invoke(o)).ordinal(), ms);
            }
            if (c == this.k.klik) return r.klikOkna(((Enum<?>) this.k.klikTryb.invoke(o)).name(), ((Number) this.k.klikPrzycisk.invoke(o)).intValue(), ms);
            return r.inne(c, o, this.k.inne, ms);
        }

        private boolean czynnosc(Class<?> c, Object o, long ms) throws ReflectiveOperationException {
            if (c == this.k.blok) {
                Object h = this.k.hit.invoke(o), b = this.k.hitPoz.invoke(h), v = this.k.hitMiejsce.invoke(h);
                this.s.blok((Integer) this.k.px.invoke(b), (Integer) this.k.py.invoke(b), (Integer) this.k.pz.invoke(b),
                        ((Enum<?>) this.k.hitSciana.invoke(h)).ordinal(), this.k.vx.getDouble(v), this.k.vy.getDouble(v), this.k.vz.getDouble(v),
                        (Boolean) this.k.hitWewnatrz.invoke(h), ms);
                return true;
            }
            if (c == this.k.atak) {
                if (this.k.atakAkcja.get(o) != this.k.atakStala) return false;
                this.s.atak(this.k.atakId.getInt(o), ms);
                return true;
            }
            if (c == this.k.kopanie) {
                String a = ((Enum<?>) this.k.kopAkcja.invoke(o)).name();
                if (a.equals("SWAP_ITEM_WITH_OFFHAND")) {
                    this.s.swap(ms);
                    return true;
                }
                if (a.equals("RELEASE_USE_ITEM")) {
                    this.s.puszcza(ms);
                    return false;
                }
                boolean start = a.equals("START_DESTROY_BLOCK");
                boolean przerywa = a.equals("ABORT_DESTROY_BLOCK");
                if (!start && !przerywa && !a.equals("STOP_DESTROY_BLOCK")) return false;
                Object b = this.k.kopPoz.invoke(o);
                if (przerywa) {
                    this.s.przerywa((Integer) this.k.px.invoke(b), (Integer) this.k.py.invoke(b), (Integer) this.k.pz.invoke(b), ms);
                    return false;
                }
                this.s.kopanie(start, (Integer) this.k.px.invoke(b), (Integer) this.k.py.invoke(b), (Integer) this.k.pz.invoke(b),
                        ((Enum<?>) this.k.kopSciana.invoke(o)).ordinal(), ms);
                return true;
            }
            if (c == this.k.klik) {
                String t = ((Enum<?>) this.k.klikTryb.invoke(o)).name();
                this.s.klik(((Number) this.k.klikSlot.invoke(o)).intValue(), ((Number) this.k.klikPrzycisk.invoke(o)).intValue(),
                        t.equals("PICKUP") || t.equals("SWAP"), t.equals("QUICK_MOVE") || t.equals("PICKUP") || t.equals("SWAP") || t.equals("THROW"), ms);
                return true;
            }
            if (c == this.k.uzycie) { this.s.uzycie(ms); return true; }
            if (c == this.k.machniecie) { this.s.machniecie(ms); return false; }
            if (c == this.k.polecenie) {
                String a = ((Enum<?>) this.k.polecenieAkcja.invoke(o)).name();
                if (a.equals("START_FALL_FLYING")) this.s.rozwija(ms);
                else if (a.endsWith("_SPRINTING")) this.s.sprint(a.startsWith("START"), ms);
                return false;
            }
            if (c == this.k.slot) { this.s.slot((Integer) this.k.slotNr.invoke(o), ms); return false; }
            if (c == this.k.zamkniecie) { this.s.zamkniecie(ms); return false; }
            if (c == this.k.teleport) this.s.teleport();
            return false;
        }

        private void oddaj(ChannelHandlerContext ctx) {
            ++this.partia;
            Object[] t = this.czeka.toArray();
            this.czeka.clear();
            for (Object o : t) ctx.fireChannelRead(o);
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            this.oddaj(ctx);
            super.channelInactive(ctx);
        }

        @Override
        public void handlerRemoved(ChannelHandlerContext ctx) {
            if (!this.czeka.isEmpty() && ctx.channel().isActive()) this.oddaj(ctx);
        }
    }
}
