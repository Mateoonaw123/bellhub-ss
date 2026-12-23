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
    record Klatka(double x, double y, double z, double px, double pz, float yaw, float pitch, long znany, boolean ciagla, boolean spada, int czyn) {}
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

    void tick(double x, double z, double px, double pz, float yaw, boolean ciagla) { this.tick(x, Double.NaN, z, px, pz, yaw, 0f, ciagla, false, Spust.NIC); }

    /** @param y wysokosc przed ruchem (NaN = nie znamy); @param spada czy przed tym tickiem opadal; @param czyn co zrobil (Spust) */
    void tick(double x, double y, double z, double px, double pz, float yaw, float pitch, boolean ciagla, boolean spada, int czyn) {
        if (this.cel == -1) return;
        this.klatki.add(new Klatka(x, y, z, px, pz, yaw, pitch, this.znany, ciagla, spada, czyn));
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
    private double stx = Double.NaN, stz;           // poprzednie miejsce celu prosto z serwera
    final Reakcja reakcja = new Reakcja();
    final Przyklejenie klej = new Przyklejenie();
    final Trzymanie trzyma = new Trzymanie();
    final Spust spust = new Spust();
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
        this.spust.tick(ciagla, na, blisko, k.spada, k.czyn);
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
    private double poprzednieOkno;

    /** Co jest nie tak z celownikiem albo null. Domyslnie blad 0.35 stopnia i pewnosc 9 (w dwoch oknach z rzedu 6). */
    String wyrok(double maxBlad, double pewne) {
        if (this.klej.ile() >= 40) {
            double q = this.klej.percentyl(0.85);
            if (q < maxBlad) {
                this.reset();
                return String.format(java.util.Locale.US, "celownik przyklejony do gracza (blad %.1f stopnia)", Math.max(0.1, q));
            }
        }
        if (this.reakcja.ile() < 100) return null;
        double[] w = this.reakcja.wynik();
        double pewnosc = w[0] >= OD_RAZU ? w[1] : 0.0;
        boolean zle = pewnosc >= pewne;
        if (this.probek >= OKNO && this.reakcja.ile() >= OKNO) {
            zle |= Math.min(pewnosc, this.poprzednieOkno) >= pewne * 2.0 / 3.0;
            this.poprzednieOkno = pewnosc;
            this.probek = 0;
        }
        if (!zle) return null;
        this.reset();
        return "celownik rusza za graczem szybciej, niz czlowiek zdazy zareagowac";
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

    private void reset() {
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
}
