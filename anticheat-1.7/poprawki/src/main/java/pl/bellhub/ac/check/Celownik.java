package pl.bellhub.ac.check;

import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Celownik w walce, tick po ticku, porownany z tym, co gracz NAPRAWDE widzial na ekranie.
 * Klient pokazuje przeciwnika z opoznieniem lacza i dociaga go przez 3 ticki; odtwarzamy to z wyslanych pakietow
 * i odpowiedzi na pingi. Czlowiek na nagly ruch przeciwnika odpowiada najwczesniej po ok. 100-150 ms, program od razu.
 */
public final class Celownik {
    /** Tick klienta: gdzie stal przed ruchem (x, z) i po nim (px, pz), gdzie patrzyl i ktory ping serwera juz znal. */
    record Klatka(double x, double y, double z, double px, double pz, float yaw, float pitch, long znany, boolean ciagla, boolean spada, boolean leci, int czyn, boolean biegnie, long ms) {}
    /** Ruch celu wyslany do klienta; zaraz za nim idzie pytanie o tym numerze. */
    private record Wyslany(long nr, int tick) {}

    // --- watek sieci ---
    volatile int cel = -1;
    private final ConcurrentLinkedQueue<Klatka> klatki = new ConcurrentLinkedQueue<Klatka>();
    private final ConcurrentLinkedQueue<Wyslany> wyslane = new ConcurrentLinkedQueue<Wyslany>();
    private long numer, znany;

    /** Serwer wyslal klientowi nowe miejsce celu. Zwraca numer pytania, ktore trzeba wyslac zaraz za nim. */
    int wyslano(int tick) {
        this.wyslane.add(new Wyslany(++this.numer, tick));
        return (int) (this.numer & 0xFFFFF);
    }

    /** Klient odpowiedzial, czyli wszystko do tego numeru juz widzi. */
    void potwierdzono(int nr) {
        long n = this.numer & ~0xFFFFFL | nr;
        if (n > this.numer) n -= 0x100000L;
        this.znany = Math.max(this.znany, n);
    }

    void tick(double x, double z, double px, double pz, float yaw, boolean ciagla) { this.tick(System.currentTimeMillis(), x, Double.NaN, z, px, pz, yaw, 0f, ciagla, false, false, Spust.NIC, false); }

    /** @param y wysokosc przed ruchem (NaN = nie znamy); @param spada czy przed tym tickiem opadal; @param leci czy lecial w gore; @param czyn co zrobil (Spust); @param biegnie czy na koncu ticku mial sprint */
    void tick(long ms, double x, double y, double z, double px, double pz, float yaw, float pitch, boolean ciagla, boolean spada, boolean leci, int czyn, boolean biegnie) {
        if (this.cel == -1) return;
        this.klatki.add(new Klatka(x, y, z, px, pz, yaw, pitch, this.znany, ciagla, spada, leci, czyn, biegnie, ms));
        while (this.klatki.size() > 80) this.klatki.poll();
        while (this.wyslane.size() > 200) this.wyslane.poll();
    }

    // --- watek serwera ---
    /** Gdzie cel byl w danym ticku serwera (x, z i jesli znane: y, wysokosc) albo null. */
    interface Miejsce { double[] w(int tick); }

    private double cx = Double.NaN, cz, tx, tz;      // cel na ekranie gracza i dokad go dociaga
    private double cy, ty, pcy, wys = 1.8;
    private int kroki;
    private Klatka poprz;
    private double pcx, pcz, ppcx = Double.NaN, ppcz;
    private double stx = Double.NaN, stz, sty;          // poprzednie miejsce celu prosto z serwera
    final Reakcja reakcja = new Reakcja();
    final Przyklejenie klej = new Przyklejenie();
    final Trzymanie trzyma = new Trzymanie();
    final Plynie plynie = new Plynie();
    final Zegarek spust = new Zegarek();

    /**
     * Ciosy w czasie liczone na dwa sposoby naraz: tak, jak padly, i tak, jak zdecydowal o nich program, ktory przed ciosem
     * na jeden tick puszcza sprint ("Legit sprint"): u niego chwila ciosu to puszczenie sprintu, a nie samo uderzenie.
     */
    static final class Zegarek {
        private final Spust wprost = new Spust(), sprint = new Spust();
        private boolean[] pop;              // ciagla, na, blisko, spada, leci, biegnie: tick, ktory czeka na to, czy zaraz po nim padnie cios
        private int popCzyn;
        private boolean bieglWczesniej, zeruj;

        void ladowanie(int ile) { this.wprost.ladowanie = this.sprint.ladowanie = ile; }

        void tick(boolean ciagla, boolean na, boolean blisko, boolean spada, boolean leci, int czyn, boolean biegnie) {
            this.wprost.tick(ciagla, na, blisko, spada, leci, czyn);
            boolean[] p = this.pop;
            if (p != null) {
                // sprint zgasl w poprzednim ticku, a w tym pada cios
                boolean puscil = czyn == Spust.CIOS && this.popCzyn == Spust.NIC && this.bieglWczesniej && !p[5];
                this.sprint.tick(p[0], p[1], p[2], p[3], p[4], puscil ? Spust.CIOS : this.popCzyn);
                if (this.zeruj) this.sprint.odTeraz();
                this.zeruj = puscil;
                if (puscil) czyn = Spust.NIC;
                this.bieglWczesniej = p[5];
            }
            this.pop = new boolean[]{ciagla, na, blisko, spada, leci, biegnie};
            this.popCzyn = czyn;
        }

        double suma() { return Math.max(this.wprost.suma(), this.sprint.suma()); }
        double rytm() { return Math.max(this.wprost.rytm(), this.sprint.rytm()); }

        String wyrok(double pewne) {
            String o = this.wprost.wyrok(pewne);
            if (o == null) o = this.sprint.wyrok(pewne);
            if (o != null) this.reset();
            return o;
        }

        void przerwa() { this.wprost.przerwa(); this.sprint.przerwa(); this.pop = null; this.zeruj = this.bieglWczesniej = false; }
        void reset() { this.wprost.reset(); this.sprint.reset(); }
        String stan() { return this.wprost.stan() + " / sprint " + this.sprint.stan(); }
    }
    /** Wysokosc oczu i zasieg ciosu gracza (ustawia serwer przed licz). */
    double oko = 1.62, zasieg = 3.0;

    void zmienCel(int encja) {
        if (this.cel == encja) return;
        this.cel = encja;
        this.klatki.clear();
        this.wyslane.clear();
        this.cx = Double.NaN;
        this.poprz = null;
        this.reakcja.przerwa();
        this.klej.przerwa();
        this.trzyma.przerwa();
        this.plynie.przerwa();
        this.stx = Double.NaN;
        this.spust.przerwa();
    }

    /** Przelicza nowe ticki klienta. Zwraca, ile ich bylo. */
    int licz(Miejsce gdzie, boolean licz) {
        int n = 0;
        for (Klatka k; (k = this.klatki.poll()) != null; ++n) {
            boolean skok = false;
            for (Iterator<Wyslany> i = this.wyslane.iterator(); i.hasNext(); ) {
                Wyslany w = i.next();
                if (w.nr > k.znany) break;
                i.remove();
                double[] m = gdzie.w(w.tick);
                if (m == null) { this.cx = Double.NaN; continue; }
                if (Double.isNaN(this.cx) || Math.hypot(m[0] - this.tx, m[1] - this.tz) > 4.0) {
                    this.cx = m[0];
                    this.cz = m[1];
                    this.cy = m.length > 2 ? m[2] : 0.0;
                    skok = true;
                }
                this.stx = skok ? Double.NaN : this.tx;
                this.stz = this.tz;
                this.sty = this.ty;
                this.tx = m[0];
                this.tz = m[1];
                if (m.length > 3) { this.ty = m[2]; this.wys = m[3]; }
                this.kroki = 3;
            }
            if (Double.isNaN(this.cx)) { this.poprz = null; this.spust.przerwa(); continue; }
            if (this.kroki > 0) {
                this.cx += (this.tx - this.cx) / this.kroki;
                this.cz += (this.tz - this.cz) / this.kroki;
                this.cy += (this.ty - this.cy) / this.kroki;
                --this.kroki;
            }
            if (!Double.isNaN(k.y)) this.strzal(k, licz && !skok && k.ciagla && this.poprz != null);
            double d = Math.hypot(this.cx - k.x, this.cz - k.z);
            if (!licz || skok || !k.ciagla || this.poprz == null || d < 1.0 || d > 6.5) {
                this.reakcja.przerwa();
                this.klej.przerwa();
                this.trzyma.przerwa();
                this.plynie.przerwa();
            } else {
                double teraz = kat(this.cx, this.cz, k.x, k.z), bezCelu = kat(this.pcx, this.pcz, k.x, k.z), przed = kat(this.pcx, this.pcz, this.poprz.x, this.poprz.z);
                this.reakcja.tick(k.yaw, teraz, bezCelu, przed);
                ++this.probek;
                boolean trzeci = !Double.isNaN(this.ppcx);
                this.klej.tick(k.yaw, Sledzenie.wrap(teraz - bezCelu), teraz, bezCelu, trzeci ? kat(this.ppcx, this.ppcz, k.x, k.z) : bezCelu,
                        kat(this.cx, this.cz, k.px, k.pz), kat(this.pcx, this.pcz, k.px, k.pz),
                        kat(this.tx, this.tz, k.x, k.z), kat(this.tx, this.tz, k.px, k.pz));
                boolean stare = !Double.isNaN(this.stx) && Math.hypot(this.stx - k.x, this.stz - k.z) <= Math.hypot(this.tx - k.x, this.tz - k.z);
                this.trzyma.tick(k, this.tx, this.tz, Double.isNaN(this.stx) ? this.tx : this.stx, Double.isNaN(this.stx) ? this.tz : this.stz,
                        stare ? this.stx : this.tx, stare ? this.stz : this.tz);
                if (!Double.isNaN(k.y)) this.plynie.tick(k, k.y + this.oko, this.tx, this.tz, this.ty, 0.0, 0.0, this.cx, this.cz, this.cy, this.cx - this.pcx, this.cz - this.pcz,
                        stare ? this.stx : this.tx, stare ? this.stz : this.tz, stare ? this.sty : this.ty, 0.0, 0.0);
            }
            this.poprz = k;
            this.ppcx = this.pcx;
            this.ppcz = this.pcz;
            this.pcx = this.cx;
            this.pcz = this.cz;
            this.pcy = this.cy;
        }
        return n;
    }

    /** Gra wybiera cel na poczatku ticku: z miejsca sprzed ruchu gracza i w przeciwnika tam, gdzie byl na ekranie tick wczesniej. */
    private void strzal(Klatka k, boolean ciagla) {
        double oy = k.y + this.oko, dx = this.pcx - k.x, dz = this.pcz - k.z;
        boolean na = ciagla && promien(k.x, oy, k.z, k.yaw, k.pitch, this.pcx, this.pcy, this.pcz, this.wys) <= this.zasieg;
        boolean blisko = Math.hypot(dx, dz) < 5.0 && Math.abs(Sledzenie.wrap(k.yaw - kat(this.pcx, this.pcz, k.x, k.z))) < 35.0;
        this.spust.tick(ciagla, na, blisko, k.spada, k.leci, k.czyn, k.biegnie);
    }

    /** Odleglosc od oka do hitboxa gracza stojacego w (cx, cy, cz) wzdluz wzroku albo nieskonczonosc. */
    static double promien(double ox, double oy, double oz, float yaw, float pitch, double cx, double cy, double cz, double wys) {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        double[] o = {ox, oy, oz}, d = {-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p)};
        double[] a = {cx - 0.3, cy, cz - 0.3}, b = {cx + 0.3, cy + wys, cz + 0.3};
        double od = 0.0, dod = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 3; ++i) {
            if (Math.abs(d[i]) < 1.0E-9) {
                if (o[i] < a[i] || o[i] > b[i]) return Double.POSITIVE_INFINITY;
                continue;
            }
            double t1 = (a[i] - o[i]) / d[i], t2 = (b[i] - o[i]) / d[i];
            od = Math.max(od, Math.min(t1, t2));
            dod = Math.min(dod, Math.max(t1, t2));
        }
        return od <= dod ? od : Double.POSITIVE_INFINITY;
    }

    // Progi zmierzone na 3000 udawanych pojedynkow po 3 minuty (takze "nadludzie" z reakcja 100 ms):
    // przyklejenie: ludzie od 1.4 stopnia w gore, program do 0.23; pewnosc: ludzie do 7.1 raz i do 5.1 w dwoch oknach z rzedu.
    private static final double OD_RAZU = 0.35;
    private static final int OKNO = 400;
    private int probek;
    private double poprzednieOkno, pewnoscReakcji;

    /** Co jest nie tak z celownikiem albo null. Domyslnie blad 0.35 stopnia i pewnosc 9 (w dwoch oknach z rzedu 6). */
    String wyrok(double maxBlad, double pewne) {
        if (this.klej.ile() >= 40) {
            double q = this.klej.percentyl(0.85);
            if (q < maxBlad) {
                this.reset();
                return String.format(java.util.Locale.US, "celownik trzyma się gracza za dokładnie (myli się o %.1f stopnia)", Math.max(0.1, q));
            }
        }
        if (this.reakcja.ile() < 100) return null;
        double[] w = this.reakcja.wynik();
        double pewnosc = this.pewnoscReakcji = w[0] >= OD_RAZU ? w[1] : 0.0;
        boolean zle = pewnosc >= pewne;
        if (this.probek >= OKNO && this.reakcja.ile() >= OKNO) {
            zle |= Math.min(pewnosc, this.poprzednieOkno) >= pewne * 2.0 / 3.0;
            this.poprzednieOkno = pewnosc;
            this.probek = 0;
        }
        if (!zle) return null;
        this.reset();
        return "celownik rusza za graczem, zanim człowiek zdążyłby zareagować";
    }

    /**
     * Aura, ktora trzyma celownik na ciele tam, gdzie przeciwnika postawil serwer. Na ekranie plynie on lagodnie, a z
     * serwera przeskakuje co 2 ticki, wiec czlowiek nie moze skakac razem z nim.
     *
     * @return ile centymetrow plynie punkt na ciele przeciwnika albo -1, gdy celownik wyglada na ludzki
     */
    double wyrokTrzymania(double maxDryf, int prob) {
        double q = this.trzyma.percentyl(0.85, prob);
        if (q >= maxDryf) return -1.0;
        return q * 100.0;
    }

    /**
     * Dwa niezalezne slady naraz: celownik reaguje szybciej niz czlowiek i ciosy padaja co do ticku. Kazdy z osobna jest
     * jeszcze za slaby na wyrok, ale u czlowieka nigdy nie pojawiaja sie razem (0 na 92 zapisane walki, najblizszy mial 0).
     *
     * @return suma sladow (kazdy jako czesc wlasnego progu) albo 0
     */
    double obaNaraz() {
        double klik = this.spust.suma();
        return this.pewnoscReakcji < 1.5 || klik < 2.0 || this.reakcja.ile() < 100 ? 0.0 : this.pewnoscReakcji / 9.0 + klik / 10.0;
    }

    /** Po policzonym wykryciu oba slady zbieramy od nowa. */
    void policzOba() {
        this.reset();
        this.spust.reset();
    }

    private void reset() {
        this.pewnoscReakcji = 0.0;
        this.klej.reset();
        this.reakcja.reset();
        this.probek = 0;
        this.poprzednieOkno = 0.0;
    }

    static double kat(double cx, double cz, double x, double z) { return Math.toDegrees(Math.atan2(-(cx - x), cz - z)); }

    /** Jak daleko od srodka celu jest celownik, gdy cel szybko ucieka w bok. */
    static final class Przyklejenie {
        private static final int N = 60;
        private final double[][] blad = new double[7][N];
        private int ile, ciag;

        void przerwa() { this.ciag = 0; }
        void reset() { this.ile = 0; this.ciag = 0; }

        /**
         * @param katy katy, ktore mogl policzyc program: do celu widzianego teraz, tick i dwa ticki wczesniej z miejsca
         *             sprzed ruchu gracza, teraz i tick wczesniej z miejsca po ruchu, a na koncu do miejsca, w ktorym serwer
         *             cel postawil (cheat moze nie czekac, az gra go tam dociagnie); nie wiemy, ktory z nich liczyl
         */
        void tick(double yaw, double ruchCelu, double... katy) {
            if (++this.ciag <= 4 || Math.abs(ruchCelu) < 2.5) return;
            for (int i = 0; i < this.blad.length; ++i) this.blad[i][this.ile % N] = Math.abs(Sledzenie.wrap(yaw - katy[i]));
            ++this.ile;
        }

        int ile() { return Math.min(N, this.ile); }

        /** Percentyl bledu (stopnie) dla najlepiej pasujacego sposobu liczenia kata. */
        double percentyl(double q) {
            double naj = 999.0;
            int n = this.ile();
            for (double[] b : this.blad) {
                double[] s = java.util.Arrays.copyOf(b, n);
                java.util.Arrays.sort(s);
                naj = Math.min(naj, s[Math.min(n - 1, (int) (n * q))]);
            }
            return naj;
        }
    }

    /**
     * Celownik trzymany w jednym, najwyzej powoli plynacym miejscu na ciele przeciwnika, ktory szybko ucieka w bok. Program
     * sam wybiera ten punkt (zwykle nie srodek) i przesuwa go po trochu, zeby wygladalo to na czlowieka. Czlowiek myli sie
     * wtedy co tick o kilkanascie centymetrow, bo widzi przeciwnika z opoznieniem i dopiero go goni.
     */
    static final class Trzymanie {
        private static final int N = 30, SPOSOBOW = 3;
        private final double[][] zmiana = new double[SPOSOBOW][N];
        private final int[] ile = new int[SPOSOBOW];
        private final double[] pop = new double[SPOSOBOW];
        private final double[] popX = new double[SPOSOBOW], popZ = new double[SPOSOBOW];
        private int ciag;

        private int policzone;

        void przerwa() { this.ciag = 0; }
        /** Ile prob przybylo od ostatniego policzonego wykrycia. */
        int nowych() { return this.ile[0] - this.policzone; }
        void policz() { this.policzone = this.ile[0]; }

        /** @param cele pary (x, z): gdzie program mogl widziec przeciwnika w tym ticku */
        void tick(Klatka k, double... cele) {
            ++this.ciag;
            for (int i = 0; i < SPOSOBOW; ++i) {
                double cx = cele[2 * i], cz = cele[2 * i + 1], d = Math.hypot(cx - k.x, cz - k.z);
                double blad = Sledzenie.wrap(k.yaw - kat(cx, cz, k.x, k.z));
                double o = Math.abs(blad) < 60.0 ? Math.tan(Math.toRadians(blad)) * d : Double.NaN;      // ile kratek obok srodka celu
                if (this.ciag > 4 && !Double.isNaN(o + this.pop[i])) {
                    // o ile w bok przeskoczyl sam przeciwnik (wlasny ruch gracz zna od razu, wiec umie go wyrownac)
                    double bok = Math.toRadians(Math.abs(Sledzenie.wrap(kat(cx, cz, k.x, k.z) - kat(this.popX[i], this.popZ[i], k.x, k.z)))) * d;
                    if (bok >= MIN_BOK) this.zmiana[i][this.ile[i]++ % N] = Math.abs(o - this.pop[i]);
                }
                this.pop[i] = o;
                this.popX[i] = cx;
                this.popZ[i] = cz;
            }
        }

        private static final double MIN_BOK = 0.2;

        String stan() { return this.ile[0] + " prób, dryf " + String.format(java.util.Locale.US, "%.3f", this.percentyl(0.85, 5)); }

        /** Percentyl przesuniecia (kratki na tick) dla najlepiej pasujacego sposobu, z co najmniej tylu prob. */
        double percentyl(double q, int prob) {
            double naj = 999.0;
            for (int i = 0; i < SPOSOBOW; ++i) {
                int n = Math.min(N, this.ile[i]);
                if (n < prob) continue;
                double[] s = java.util.Arrays.copyOf(this.zmiana[i], n);
                java.util.Arrays.sort(s);
                naj = Math.min(naj, s[Math.min(n - 1, (int) (n * q))]);
            }
            return naj;
        }
    }

    /**
     * Program, ktory trzyma celownik na ciele przeciwnika, wedruje po nim punktem o STALEJ predkosci i odbija go od
     * krawedzi ciala. Z kierunku patrzenia w kolejnych tickach da sie policzyc tor tego punktu: u programu to prosta co do
     * zaokraglenia myszy (0,15 stopnia), a reka przy takim ruchu drzy i przyspiesza, wiec do prostej nie pasuje.
     */
    static final class Plynie {
        private static final int N = 16;
        private static final double KROK = 0.055, MIN_RUCH = 0.09;
        /** Stopnie: krok myszy przy zwyklej czulosci to 0.15, wiec prosta zaokraglona do niego myli sie srednio o 0.06; reka od 0.11 w gore. */
        private static final double PROSTA = 0.085;
        private final double[][] okno = new double[N][];        // [czas, ex, ey, ez, yaw, pitch, a dalej miejsca, w ktorych program mogl widziec cel: x, z, y, o ile sie przesunal (x, z)]
        private int ile;
        private long ms;
        private double czas;
        private final java.util.ArrayDeque<double[]> oceny = new java.util.ArrayDeque<double[]>();      // [ms, punkty, blad w stopniach]

        void przerwa() { this.ile = 0; }
        /** Po policzonym wykryciu zbieramy dowody od nowa. */
        void policz() { this.oceny.clear(); }

        void tick(Klatka k, double oko, double... cele) {
            long dt = k.ms - this.ms;
            this.ms = k.ms;
            this.czas += Math.max(1L, Math.round(dt / 50.0));
            if (dt > 400L) this.ile = 0;
            double[] w = new double[6 + cele.length];
            w[0] = this.czas; w[1] = k.x; w[2] = oko; w[3] = k.z; w[4] = Math.toRadians(k.yaw); w[5] = Math.toRadians(k.pitch);
            System.arraycopy(cele, 0, w, 6, cele.length);
            this.okno[this.ile++] = w;
            if (this.ile < N) return;
            double naj = 9.0;
                        double droga = 0.0;             // ile w bok uciekal przeciwnik: za takim reka nie nadazy nawet w przyblizeniu
            for (int i = 1; i < N; ++i) {
                double[] a = this.okno[i - 1], b = this.okno[i];
                droga += Math.abs((b[6] - a[6]) * Math.cos(b[4]) + (b[7] - a[7]) * Math.sin(b[4]));
            }
            boolean ucieka = droga >= 0.8;
            for (int c = 6; c < w.length; c += 5) naj = Math.min(naj, this.blad(c, ucieka));
            this.ile = 0;
            if (naj > 8.0) return;          // celownik prawie stal, wiec nic to nie mowi
            this.oceny.addLast(new double[]{k.ms, naj < PROSTA ? (ucieka ? 3.0 : 1.0) : naj < 1.4 * PROSTA && ucieka ? 3.0 : 0.0, naj});
            while (this.oceny.size() > 60 || k.ms - this.oceny.peekFirst()[0] > 60000.0) this.oceny.removeFirst();
        }

        /** O ile stopni kierunek patrzenia mija sie z najlepiej dopasowanym punktem jadacym po prostej; 9 = okno bez ruchu. */
        private double blad(int c, boolean ucieka) {
            double t0 = this.okno[0][0], dl = Math.max(1.0, this.okno[N - 1][0] - t0);
            double[][] m = new double[5][6];
            int ruch = 0;
            for (int i = 0; i < N; ++i) {
                double[] w = this.okno[i], r = wiersz(w, c, (w[0] - t0) / dl);
                for (int a = 0; a < 5; ++a) for (int b = 0; b < 6; ++b) m[a][b] += r[a] * r[b];
                if (i > 0 && (w[4] != this.okno[i - 1][4] || w[5] != this.okno[i - 1][5])) ++ruch;
            }
            if (ruch < N / 2) return 9.0;
            double[] p = rozwiaz(m);
            double suma = 0.0, od = 0.0, dod = 0.0, sy = 0.0, st = 0.0, stt = 0.0, sty = 0.0;
            for (int i = 0; i < N; ++i) {
                double[] w = this.okno[i];
                double t = (w[0] - t0) / dl, rx = p[0] + p[2] * t + p[4] * w[c + 3], rz = p[1] + p[3] * t + p[4] * w[c + 4];
                double[] r = wiersz(w, c, t);
                double bok = r[0] * p[0] + r[1] * p[1] + r[2] * p[2] + r[3] * p[3], e = bok + r[4] * p[4] - r[5];
                suma += e * e;
                if (i == 0) od = bok; else if (i == N - 1) dod = bok;
                if (Math.abs(bok) > 0.42) return 9.0;
                double ry = w[2] - Math.tan(w[5]) * Math.hypot(w[c] + rx - w[1], w[c + 1] + rz - w[3]) - w[c + 2];
                if (ry < -0.1 || ry > 2.0) return 9.0;
                sy += ry; st += t; stt += t * t; sty += t * ry;
            }
            double by = (N * sty - st * sy) / Math.max(1.0E-9, N * stt - st * st);
            if (!ucieka && Math.max(Math.abs(dod - od), Math.abs(by)) < MIN_RUCH || Math.hypot(p[2], p[3]) > KROK * dl * 1.5) return 9.0;
            double[] s = this.okno[N / 2];
            return Math.toDegrees(Math.sqrt(suma / N) / Math.max(1.0, Math.hypot(s[c] - s[1], s[c + 1] - s[3])));
        }

        /** Wzrok trafia w punkt (ax + bx t, az + bz t) na ciele celu wyprzedzonego o q jego krokow: jedno rownanie liniowe na tick. */
        private static double[] wiersz(double[] w, int c, double t) {
            double nx = Math.cos(w[4]), nz = Math.sin(w[4]);        // prostopadle do wzroku
            return new double[]{nx, nz, nx * t, nz * t, w[c + 3] * nx + w[c + 4] * nz, (w[1] - w[c]) * nx + (w[3] - w[c + 1]) * nz};
        }

        /** Uklad rownan z malutka kotwica: ruchu wzdluz wzroku i tak nie widac. */
        private static double[] rozwiaz(double[][] m) {
            int n = m.length;
            for (int i = 0; i < n; ++i) m[i][i] += i < 4 ? 1.0E-3 : 1.0E-6;
            for (int i = 0; i < n; ++i) for (int j = 0; j < n; ++j) {
                if (j == i) continue;
                double f = m[j][i] / m[i][i];
                for (int k = i; k <= n; ++k) m[j][k] -= f * m[i][k];
            }
            double[] p = new double[n];
            for (int i = 0; i < n; ++i) p[i] = m[i][n] / m[i][i];
            return p;
        }

        /** Punkty za okna z idealna prosta (3, gdy przeciwnik uciekal w bok) i liczba wszystkich okien z ostatniej minuty. */
        int[] wynik() {
            double n = 0;
            for (double[] o : this.oceny) n += o[1];
            return new int[]{(int) n, this.oceny.size()};
        }

        String stan() {
            StringBuilder b = new StringBuilder();
            for (double[] o : this.oceny) b.append(String.format(java.util.Locale.US, "%.2f%s ", o[2], o[1] > 2 ? "*" : ""));
            return b.toString();
        }
    }
}
