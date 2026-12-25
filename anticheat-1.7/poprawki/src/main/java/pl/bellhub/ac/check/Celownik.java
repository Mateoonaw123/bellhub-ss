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
    record Klatka(double x, double y, double z, double px, double py, double pz, float yaw, float pitch, long znany, boolean ciagla, boolean spada, boolean leci, int czyn, boolean biegnie, long ms) {}
    /** Ruch celu wyslany do klienta; zaraz za nim idzie pytanie o tym numerze. */
    private record Wyslany(long nr, int tick) {}

    /** Sledzi gracza, ktorego ten dopiero moze uderzyc: liczy samo Punkt, zeby juz pierwszy cios aury byl zablokowany. */
    private final boolean przymiarka;

    Celownik() { this(false); }
    Celownik(boolean przymiarka) { this.przymiarka = przymiarka; }

    // --- watek sieci ---
    volatile int cel = -1;
    volatile Nagranie zapis;        // nagranie walki (/ac nagraj) albo null
    private final ConcurrentLinkedQueue<Klatka> klatki = new ConcurrentLinkedQueue<Klatka>();
    private final ConcurrentLinkedQueue<Wyslany> wyslane = new ConcurrentLinkedQueue<Wyslany>();
    private long numer, znany;
    final Krok krokMyszy = new Krok();
    /** Ostatnie ticki klienta takze sprzed pierwszego ciosu: aura celuje w gracza, zanim go uderzy. */
    private final ConcurrentLinkedQueue<Klatka> ostatnie = new ConcurrentLinkedQueue<Klatka>();

    /** Serwer wyslal klientowi nowe miejsce celu. Zwraca numer pytania, ktore trzeba wyslac zaraz za nim. */
    int wyslano(int tick) {
        this.wyslane.add(new Wyslany(++this.numer, tick));
        if (this.zapis != null) this.zapis.pisz('x', System.currentTimeMillis(), tick, this.numer & 0xFFFFFL);
        return (int) (this.numer & 0xFFFFF);
    }

    /** Klient odpowiedzial, czyli wszystko do tego numeru juz widzi. */
    void potwierdzono(int nr) {
        if (this.zapis != null) this.zapis.pisz('y', System.currentTimeMillis(), nr);
        long n = this.numer & ~0xFFFFFL | nr;
        if (n > this.numer) n -= 0x100000L;
        this.znany = Math.max(this.znany, n);
    }

    void tick(double x, double z, double px, double pz, float yaw, boolean ciagla) { this.tick(System.currentTimeMillis(), x, Double.NaN, z, px, Double.NaN, pz, yaw, 0f, ciagla, false, false, Spust.NIC, false); }

    /** @param y wysokosc przed ruchem (NaN = nie znamy); @param py i po nim; @param spada czy przed tym tickiem opadal; @param leci czy lecial w gore; @param czyn co zrobil (Spust); @param biegnie czy na koncu ticku mial sprint */
    void tick(long ms, double x, double y, double z, double px, double py, double pz, float yaw, float pitch, boolean ciagla, boolean spada, boolean leci, int czyn, boolean biegnie) {
        this.krokMyszy.tick(yaw, pitch);
        Klatka k = new Klatka(x, y, z, px, py, pz, yaw, pitch, this.znany, ciagla, spada, leci, czyn, biegnie, ms);
        if (!this.przymiarka) {
            this.ostatnie.add(k);
            while (this.ostatnie.size() > 12) this.ostatnie.poll();
        }
        if (this.cel == -1) return;
        this.klatki.add(k);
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
    private double wtx, wtz, wty;                       // gdzie serwer postawil cel, wedlug klienta tick wczesniej
    final Reakcja reakcja = new Reakcja();
    final Przyklejenie klej = new Przyklejenie();
    final Trzymanie trzyma = new Trzymanie();
    final Plynie plynie = new Plynie();
    final Zegarek spust = new Zegarek();
    final Skok skok = new Skok();
    final Bok bok = new Bok();
    final Zwroty zwroty = new Zwroty();
    final Pion pion = new Pion();
    final Punkt punkt = new Punkt();
    private double dowodPunktu;

    /**
     * Ciosy w czasie liczone na dwa sposoby naraz: tak, jak padly, i tak, jak zdecydowal o nich program, ktory przed ciosem
     * na jeden tick puszcza sprint ("Legit sprint"): u niego chwila ciosu to puszczenie sprintu, a nie samo uderzenie.
     */
    static final class Zegarek {
        private final Spust wprost = new Spust(), sprint = new Spust();
        private boolean[] pop;              // ciagla, na, blisko, spada, leci, biegnie: tick, ktory czeka na to, czy zaraz po nim padnie cios
        private int popCzyn;
        private boolean bieglWczesniej, zeruj;
        private double puszcza;             // sprint zgasl rowno tick przed ciosem: raz za razem robi to tylko program
        private int odBiegu = 99;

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
                this.odBiegu = this.bieglWczesniej ? 0 : Math.min(99, this.odBiegu + 1);
                if (czyn == Spust.CIOS && this.popCzyn == Spust.NIC && (p[5] || this.odBiegu < 10))
                    this.puszcza = Math.max(0.0, Math.min(14.0, this.puszcza + (puscil ? PUSCIL : p[5] ? BIEGNIE : WCZESNIEJ)));
                if (puscil) czyn = Spust.NIC;
                this.bieglWczesniej = p[5];
            }
            this.pop = new boolean[]{ciagla, na, blisko, spada, leci, biegnie};
            this.popCzyn = czyn;
        }

        private static final double PUSCIL = 0.9, BIEGNIE = -1.6, WCZESNIEJ = -1.0;
        double puszcza() { return this.puszcza; }
        double suma() { return Math.max(this.wprost.suma(), this.sprint.suma()); }
        double rytm() { return Math.max(this.wprost.rytm(), this.sprint.rytm()); }

        String wyrok(double pewne) {
            String o = this.wprost.wyrok(pewne);
            if (o == null) o = this.sprint.wyrok(pewne);
            if (o != null) this.reset();
            return o;
        }

        void przerwa() { this.wprost.przerwa(); this.sprint.przerwa(); this.pop = null; this.zeruj = this.bieglWczesniej = false; }
        void reset() { this.wprost.reset(); this.sprint.reset(); this.puszcza = 0.0; }
        String stan() { return this.wprost.stan() + " / sprint " + this.sprint.stan() + String.format(java.util.Locale.US, " / rytm %.1f puszcza %.1f", this.rytm(), this.puszcza); }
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
        this.skok.przerwa();
        this.bok.przerwa();
        this.pion.przerwa();
        this.punkt.przerwa();
        this.dowodPunktu = 0.0;
    }

    /**
     * Pierwszy cios w tego gracza: czy celownik juz przed ciosem szedl za punktem wyliczonym na jego ciele.
     *
     * @param opoznienie ile tickow temu serwer wyslal to, co klient widzial, gdy wysylal swoj ruch
     */
    double przedCiosem(Miejsce gdzie, int tick, long now, int opoznienie, double oko) {
        Punkt p = new Punkt();
        double krok = this.krokMyszy.ile(), naj = 0.0;
        for (Klatka k : this.ostatnie) {
            if (!k.ciagla || Double.isNaN(k.y) || Double.isNaN(k.py)) { p.przerwa(); continue; }
            int t = tick - (int) ((now - k.ms) / 50L) - opoznienie;
            double[] cele = new double[3 * Punkt.MIEJSC];
            boolean jest = true;
            for (int i = 0; i < Punkt.MIEJSC && jest; ++i) {
                double[] m = gdzie.w(t - i);
                jest = m != null && m.length > 3;
                if (jest) { cele[3 * i] = m[0]; cele[3 * i + 1] = m[1]; cele[3 * i + 2] = m[2]; }
            }
            if (!jest) { p.przerwa(); continue; }
            naj = Math.max(naj, p.tick(krok, k.x, k.y + oko, k.z, k.px, k.py + oko, k.pz, k.yaw, k.pitch, cele));
        }
        return naj;
    }

    /** Najmocniejszy dowod z tickow policzonych od ostatniego pytania. */
    double wezPunkt() {
        double d = this.dowodPunktu;
        this.dowodPunktu = 0.0;
        return d;
    }

    /** Przelicza nowe ticki klienta. Zwraca, ile ich bylo. */
    int licz(Miejsce gdzie, boolean licz) {
        int n = 0;
        double krok = this.krokMyszy.ile();
        for (Klatka k; (k = this.klatki.poll()) != null; ++n) {
            if (licz && k.ciagla) this.pion.tick(k.ms, k.yaw, k.pitch, krok); else this.pion.przerwa();
            this.wtx = this.tx;
            this.wtz = this.tz;
            this.wty = this.ty;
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
            if (this.przymiarka) {
                this.punkt(k, krok, licz && !skok && k.ciagla && this.poprz != null);
                this.zapamietaj(k);
                continue;
            }
            if (!Double.isNaN(k.y)) this.strzal(k, licz && !skok && k.ciagla && this.poprz != null);
            double d = Math.hypot(this.cx - k.x, this.cz - k.z);
            this.punkt(k, krok, licz && !skok && k.ciagla && this.poprz != null);
            if (Double.isNaN(k.py) || !licz || skok || !k.ciagla || this.poprz == null || d < 1.0 || d > 6.5) {
                this.skok.przerwa();
                this.bok.przerwa();
            } else {
                this.bok.tick(k, this.cx, this.cz, this.pcx, this.pcz, this.tx, this.tz);
                this.skok.tick(k.ms, k.spada || k.leci, k.pitch, k.y + this.oko, k.py + this.oko, d, this.cy, Math.hypot(this.pcx - k.x, this.pcz - k.z), this.pcy, Math.hypot(this.tx - k.x, this.tz - k.z), this.ty);
            }
            if (!licz || skok || !k.ciagla || this.poprz == null || d < 1.0 || d > 6.5) {
                this.reakcja.przerwa();
                this.zwroty.przerwa();
                this.klej.przerwa();
                this.trzyma.przerwa();
                this.plynie.przerwa();
            } else {
                double teraz = kat(this.cx, this.cz, k.x, k.z), bezCelu = kat(this.pcx, this.pcz, k.x, k.z), przed = kat(this.pcx, this.pcz, this.poprz.x, this.poprz.z);
                this.reakcja.tick(k.yaw, teraz, bezCelu, przed);
                this.zwroty.tick(k, Sledzenie.wrap(teraz - bezCelu), Sledzenie.wrap(bezCelu - przed), this.cx, this.cz, this.pcx, this.pcz, this.tx, this.tz);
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
            this.zapamietaj(k);
        }
        return n;
    }

    private void zapamietaj(Klatka k) {
        this.poprz = k;
        this.ppcx = this.pcx;
        this.ppcz = this.pcz;
        this.pcx = this.cx;
        this.pcz = this.cz;
        this.pcy = this.cy;
    }

    private void punkt(Klatka k, double krok, boolean ciagla) {
        if (!ciagla || Double.isNaN(k.y) || Double.isNaN(k.py)) { this.punkt.przerwa(); return; }
        boolean st = !Double.isNaN(this.stx);
        this.dowodPunktu = Math.max(this.dowodPunktu, this.punkt.tick(krok, k.x, k.y + this.oko, k.z, k.px, k.py + this.oko, k.pz, k.yaw, k.pitch,
                this.pcx, this.pcz, this.pcy, this.cx, this.cz, this.cy, this.tx, this.tz, this.ty,
                st ? this.stx : this.tx, st ? this.stz : this.tz, st ? this.sty : this.ty, this.wtx, this.wtz, this.wty));
    }

    private static final double DALEJ = 0.65;
    private int dalekie;

    /** Gra wybiera cel na poczatku ticku: z miejsca sprzed ruchu gracza i w przeciwnika tam, gdzie byl na ekranie tick wczesniej. */
    private void strzal(Klatka k, boolean ciagla) {
        double oy = k.y + this.oko, dx = this.pcx - k.x, dz = this.pcz - k.z;
        double r = ciagla ? promien(k.x, oy, k.z, k.yaw, k.pitch, this.pcx, this.pcy, this.pcz, this.wys) : 99.0;
        // cios z dalej niz pozwala gra: program ma wydluzony zasieg, wiec jego okazje licza sie od tej dluzszej odleglosci
        if (k.czyn == Spust.CIOS && r > this.zasieg + 0.02 && r <= this.zasieg + DALEJ) this.dalekie = Math.min(6, this.dalekie + 2);
        else if (k.czyn == Spust.PUDLO && r > this.zasieg && r <= this.zasieg + DALEJ) this.dalekie = Math.max(0, this.dalekie - 3);
        boolean na = r <= this.zasieg + (this.dalekie >= 4 ? DALEJ : 0.0);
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
     * Niezalezne slady tego samego programu: celownik reaguje szybciej niz czlowiek, ciosy padaja co do ticku, kamera wyrownuje
     * kazdy skok co do ticku, a sprint gasnie rowno tick przed ciosem. Kazdy z osobna jest jeszcze za slaby na wyrok, ale u
     * czlowieka nie pojawiaja sie razem.
     *
     * @param pewnoscSkoku ile dowodow na sama kamere (skok albo bieg dookola celu) wystarcza bez innych sladow
     * @return suma sladow (kazdy jako czesc wlasnego progu) albo 0, gdy jest tylko jeden slaby
     */
    double obaNaraz(double pewnoscSkoku) {
        double[] w = {this.reakcja.ile() < 100 ? 0.0 : this.pewnoscReakcji / 9.0, Math.max(this.spust.suma() / 10.0, this.spust.rytm() / 6.0), Math.max(this.skok.slad(), this.bok.slad()), this.spust.puszcza() / 7.0};
        double suma = 0.0, sam = Math.max(Math.max(this.skok.sam(), this.bok.sam()), this.zwroty.slad() / 1.4) / pewnoscSkoku;
        int ile = 0;
        for (int i = 0; i < w.length; ++i) {
            if (w[i] < OD_ILU[i]) continue;
            ++ile;
            suma += w[i];
        }
        suma = ile >= 2 ? 0.7 * suma : 0.0;
        // reakcja celownika i rytm ciosow razem: sprawdzone najdluzej, wiec wystarcza slabsze
        double patrzy = Math.max(w[0], this.zwroty.slad() - 0.3);      // cztery udane zwroty z rzedu to jeszcze przypadek
        if (patrzy >= 1.5 / 9.0 && w[1] >= 0.2) suma = Math.max(suma, patrzy + w[1]);
        return Math.max(suma, sam >= 1.0 ? 0.7 * sam : 0.0);
    }

    /** Od ilu slad w ogole sie liczy (najwiecej u czystych graczy przez 2 minuty: rytm 0.5, skok 1.3, sprint 0.4, ale nigdy naraz). */
    private static final double[] OD_ILU = {1.5 / 9.0, 0.4, 0.3, 0.45};

    double pewnosc() { return this.pewnoscReakcji / 9.0; }

    /** Po policzonym wykryciu oba slady zbieramy od nowa. */
    void policzOba() {
        this.reset();
        this.spust.reset();
        this.skok.reset();
        this.bok.reset();
        this.zwroty.reset();
    }

    private void reset() {
        this.pewnoscReakcji = 0.0;
        this.klej.reset();
        this.reakcja.reset();
        this.probek = 0;
        this.poprzednieOkno = 0.0;
    }

    static double kat(double cx, double cz, double x, double z) { return Math.toDegrees(Math.atan2(-(cx - x), cz - z)); }

    /**
     * W czasie skoku oczy gracza ida w gore i w dol, wiec program, ktory prowadzi kamere, w kazdym ticku przesuwa ja w pionie
     * dokladnie o tyle, o ile trzeba, zeby dalej patrzec w to samo miejsce na przeciwniku. Czlowiek w skoku mysza prawie nie
     * rusza, a gdy to robi, to plynnie: nie trafi w skok o 8 stopni w ticku wybicia i w hamowanie co do ticku.
     *
     * Model programu: zmiana kamery = czesc drogi (stala) do najblizszego miejsca na wysokosci od "lo" do "hi" ciala.
     */
    static final class Skok {
        static final int N = 48;
        private static final int WYS = 17, SPOSOBOW = 12;
        private static final double MIN_SYGNAL = 1.5, MAX_BLAD = 1.0;
        private final double[][] okno = new double[N][];        // [pitch przed, zmiana, a dalej pary: oko nad stopami celu, odleglosc]
        private final double[][] pion = new double[WYS][N];
        private int ile, nowe, odZiemi = 99;
        private long pierwszy;
        private double pop = Double.NaN;
        private double blad = 9.0, poprzedni = 9.0;             // jaka czesc ruchu kamery nie pasuje do programu: ostatnie okno i to przed nim
        private double razem;                                   // ile razy z rzedu bylo za dokladnie

        void przerwa() { this.pop = Double.NaN; }
        void reset() { this.ile = this.nowe = 0; this.blad = this.poprzedni = 9.0; this.razem = 0.0; }

        /** @param cele pary: odleglosc w poziomie i wysokosc stop celu tam, gdzie program mogl go widziec */
        void tick(long ms, boolean powietrze, double pitch, double okoPrzed, double okoPo, double... cele) {
            double p = this.pop;
            this.pop = pitch;
            this.odZiemi = powietrze ? 0 : this.odZiemi + 1;
            if (Double.isNaN(p) || this.odZiemi > 2 || Math.abs(pitch) > 80.0) return;
            if (this.nowe == 0) this.pierwszy = ms;
            double[] w = new double[2 + SPOSOBOW * 2];
            w[0] = p;
            w[1] = pitch - p;
            for (int i = 0, n = 2; i < 3; ++i) for (int j = 0; j < 4; ++j) {
                w[n++] = (j < 2 ? okoPrzed : okoPo) - cele[2 * i + 1];
                w[n++] = Math.max(0.6, cele[2 * i] - (j % 2 == 0 ? 0.0 : 0.3));       // srodek ciala albo najblizsza sciana
            }
            this.okno[this.ile++ % N] = w;
            if (++this.nowe < N) return;
            this.nowe = 0;
            // okna sie nie zazebiaja, wiec dwa z rzedu to dwa osobne dowody
            this.poprzedni = this.blad;
            this.blad = ms - this.pierwszy > 60000L ? 9.0 : this.licz();
            this.razem = Math.max(0.0, Math.min(8.0, this.razem + jeden(this.blad) - ODJAC));
        }

        private double licz() {
            double naj = 9.0;
            double ruch = 0.0;
            for (double[] w : this.okno) ruch += w[1] * w[1];
            if (ruch < MIN_SYGNAL * MIN_SYGNAL * N) return naj;       // myszka w pionie prawie stala, nie ma czego liczyc
            for (int c = 0; c < SPOSOBOW; ++c) {
                for (int h = 0; h < WYS; ++h) for (int i = 0; i < N; ++i) {
                    double e = this.okno[i][2 + 2 * c];
                    this.pion[h][i] = Math.toDegrees(Math.atan2(e - Math.min(0.2 + 0.1 * h, e), this.okno[i][3 + 2 * c]));
                }
                for (int hi = 0; hi < WYS; ++hi) for (int lo = 0; lo <= hi; ++lo) {
                    double ss = 0.0, sc = 0.0, cc = 0.0;
                    for (int i = 0; i < N; ++i) {
                        double p = this.okno[i][0], z = this.okno[i][1], cel = Math.max(this.pion[hi][i], Math.min(this.pion[lo][i], p)) - p;
                        ss += cel * cel; sc += cel * z; cc += z * z;
                    }
                    double f = ss < 1.0E-6 ? 0.0 : Math.max(0.0, Math.min(1.1, sc / ss)), sygnal = f * Math.sqrt(ss / N), blad = Math.sqrt(Math.max(0.0, cc - 2.0 * f * sc + f * f * ss) / N);
                    if (sygnal >= MIN_SYGNAL && blad <= MAX_BLAD) naj = Math.min(naj, blad / sygnal);
                }
            }
            return naj;
        }

        // Progi z 6000 udawanych graczy, ktorzy skacza bez przerwy i wyrownuja mysz z wyprzedzeniem: jedno okno do 2.2, razem do 1.3.
        private static final double ODJAC = 0.9, SAM = 1.6;

        /** Dowod do polaczenia z innymi: 1 = kamera wyrownuje skoki z bledem 18% ruchu. */
        double slad() { return Math.min(2.0, jeden(this.blad) + (this.poprzedni < 0.3 ? jeden(this.poprzedni) : 0.0)); }
        /** Dowod, ktory wystarcza sam (od 1 w gore). */
        double sam() { return this.razem / SAM; }
        private static double jeden(double b) { return b >= 0.18 ? Math.max(0.0, (0.36 - b) / 0.18) : 1.0 + (0.18 - b) / 0.06; }

        String stan() { return String.format(java.util.Locale.US, "%.2f, wcześniej %.2f", this.blad, this.poprzedni); }
    }

    /**
     * To samo w poziomie: gracz biega dookola przeciwnika, a kamera w kazdym ticku odwraca sie dokladnie o tyle, zeby dalej
     * patrzec w to samo miejsce. Reka robi to z bledem kilkunastu procent, program z dokladnoscia do kroku myszy.
     */
    static final class Bok {
        private static final int N = 40, SPOSOBOW = 6, BOKI = 7;
        private static final double MIN_SYGNAL = 1.5, MAX_BLAD = 0.35;
        private final double[][] okno = new double[N][];        // [zmiana, a dalej trojki: kat do srodka celu i do najblizszego punktu wzgledem kamery sprzed ticku, odleglosc]
        private final double[][] kat = new double[BOKI][N];
        private int ile;
        private long pierwszy;
        private double pop = Double.NaN, blad = 9.0, poprzedni = 9.0, razem;

        void przerwa() { this.pop = Double.NaN; }
        void reset() { this.ile = 0; this.blad = this.poprzedni = 9.0; this.razem = 0.0; }

        void tick(Klatka k, double... cele) {
            double p = this.pop;
            this.pop = k.yaw;
            if (Double.isNaN(p)) return;
            if (this.ile == 0) this.pierwszy = k.ms;
            double[] w = new double[1 + SPOSOBOW * 3];
            w[0] = Sledzenie.wrap(k.yaw - p);
            for (int i = 0, n = 1; i < 3; ++i) for (int j = 0; j < 2; ++j) {
                double x = j == 0 ? k.x : k.px, z = j == 0 ? k.z : k.pz, cx = cele[2 * i], cz = cele[2 * i + 1];
                w[n++] = Sledzenie.wrap(Celownik.kat(cx, cz, x, z) - p);
                double nx = Math.max(cx - 0.3, Math.min(cx + 0.3, x)), nz = Math.max(cz - 0.3, Math.min(cz + 0.3, z));
                w[n++] = Sledzenie.wrap(Celownik.kat(nx, nz, x, z) - p);
                w[n++] = Math.max(0.6, Math.hypot(cx - x, cz - z));
            }
            this.okno[this.ile++] = w;
            if (this.ile < N) return;
            this.ile = 0;
            this.poprzedni = this.blad;
            this.blad = k.ms - this.pierwszy > 20000L ? 9.0 : this.licz();
            this.razem = Math.max(0.0, Math.min(6.0, this.razem + jeden(this.blad) - 0.5));
        }

        private double licz() {
            double naj = 9.0;
            double ruch = 0.0;
            for (double[] w : this.okno) ruch += w[0] * w[0];
            if (ruch < MIN_SYGNAL * MIN_SYGNAL * N) return naj;
            for (int c = 0; c < SPOSOBOW; ++c) {
                for (int b = 0; b < BOKI; ++b) for (int i = 0; i < N; ++i)
                    this.kat[b][i] = this.okno[i][1 + 3 * c] + Math.toDegrees(Math.atan2(0.1 * (b - 3), this.okno[i][3 + 3 * c]));
                for (int hi = 0; hi < BOKI; ++hi) for (int lo = 0; lo <= hi; ++lo) naj = Math.min(naj, this.dopasuj(this.kat[lo], this.kat[hi], -1));
                naj = Math.min(naj, this.dopasuj(null, null, 2 + 3 * c));
            }
            return naj;
        }

        private double dopasuj(double[] od, double[] dod, int kolumna) {
            double ss = 0.0, sc = 0.0, cc = 0.0;
            for (int i = 0; i < N; ++i) {
                double z = this.okno[i][0], cel = kolumna > 0 ? this.okno[i][kolumna] : Math.max(od[i], Math.min(dod[i], 0.0));
                ss += cel * cel; sc += cel * z; cc += z * z;
            }
            double f = ss < 1.0E-6 ? 0.0 : Math.max(0.0, Math.min(1.1, sc / ss)), sygnal = f * Math.sqrt(ss / N), blad = Math.sqrt(Math.max(0.0, cc - 2.0 * f * sc + f * f * ss) / N);
            return sygnal >= MIN_SYGNAL && blad <= MAX_BLAD ? blad / sygnal : 9.0;
        }

        /** 1 = blad 5% ruchu kamery (najlepszy czlowiek ok. 10%). */
        double slad() { return Math.min(2.0, jeden(this.blad) + (this.poprzedni < 0.09 ? jeden(this.poprzedni) : 0.0)); }
        double sam() { return this.razem / 2.0; }
        private static double jeden(double b) { return Math.max(0.0, (0.1 - b) / 0.05); }

        String stan() { return String.format(java.util.Locale.US, "%.2f, wcześniej %.2f", this.blad, this.poprzedni); }
    }

    /**
     * Przeciwnik nagle zmienia kierunek, a celownik ani na chwile z niego nie schodzi. Czlowiek zauwaza zwrot dopiero po
     * 2-5 tickach i przez ten czas celuje obok (najlepszy utrzymuje sie na celu przy co drugim zwrocie), program prawie nigdy.
     * Licza sie tylko zwroty, po ktorych kamera bez poprawki zeszlaby z przeciwnika.
     */
    static final class Zwroty {
        private static final int OKNO = 6;
        private static final double UTRZYMAL = 0.5, ZGUBIL = -1.9;
        private double srednio, stad;           // jak szybko cel ostatnio uciekal w bok (stopnie na tick); kamera, ktora nie zauwazyla zwrotu
        private int od = 99, ciag;
        private boolean caly, trudny;
        private double suma;
        int dobrych, wszystkich;

        void przerwa() { this.ciag = 0; this.od = 99; this.srednio = 0.0; }
        void reset() { this.przerwa(); this.suma = 0.0; }

        /** @param ruch o ile stopni przesunal sie sam cel; @param wlasny o ile przesunal sie obraz przez ruch gracza; @param cele pary (x, z): gdzie program mogl widziec cel */
        void tick(Klatka k, double ruch, double wlasny, double... cele) {
            ++this.ciag;
            this.stad += wlasny;
            if (this.ciag > 4 && Math.abs(this.srednio) > 1.5 && Math.abs(ruch) > 0.7 && ruch * this.srednio < 0.0) {
                this.koniec();
                this.od = 0;
                this.stad = k.yaw;
                this.caly = true;
                this.trudny = false;
                this.srednio = ruch;
            } else this.srednio += 0.4 * (ruch - this.srednio);
            if (this.od >= OKNO) return;
            this.caly &= trafia(k, k.yaw, cele);
            this.trudny |= !trafia(k, this.stad, cele);
            if (++this.od == OKNO) this.koniec();
        }

        private void koniec() {
            if (this.od < 3 || this.od > OKNO) return;
            this.od = 99;
            if (!this.trudny) return;
            ++this.wszystkich;
            if (this.caly) ++this.dobrych;
            this.suma = Math.max(0.0, Math.min(14.0, this.suma + (this.caly ? UTRZYMAL : ZGUBIL)));
        }

        private static boolean trafia(Klatka k, double yaw, double[] cele) {
            double r = Math.toRadians(yaw), dx = -Math.sin(r), dz = Math.cos(r);
            for (int c = 0; c < cele.length; c += 2) for (int i = 0; i < 2; ++i) {
                double x = cele[c] - (i == 0 ? k.x : k.px), z = cele[c + 1] - (i == 0 ? k.z : k.pz);
                double a = (x - 0.3) / dx, b = (x + 0.3) / dx, e = (z - 0.3) / dz, f = (z + 0.3) / dz;
                if (Math.max(0.0, Math.max(Math.min(a, b), Math.min(e, f))) <= Math.min(Math.max(a, b), Math.max(e, f))) return true;
            }
            return false;
        }

        double slad() { return this.suma / 7.0; }
        String stan() { return String.format(java.util.Locale.US, "%.2f (%d z %d)", this.slad(), this.dobrych, this.wszystkich); }
    }

    /** O ile stopni obraca sie kamera przy najmniejszym ruchu myszy (zalezy od czulosci); liczone z ostatnich ruchow. */
    static final class Krok {
        private static final int PAMIEC = 40;
        private final double[] zmiany = new double[PAMIEC];
        private int ile;
        private volatile double ostatni = 0.15;     // czulosci prawie nikt nie zmienia w trakcie walki
        private float yaw = Float.NaN, pitch;

        void tick(float y, float p) {
            if (!Float.isNaN(this.yaw)) {
                if (y != this.yaw) this.zmiany[this.ile++ % PAMIEC] = Math.abs(y - this.yaw);
                if (p != this.pitch) this.zmiany[this.ile++ % PAMIEC] = Math.abs(p - this.pitch);
            }
            this.yaw = y;
            this.pitch = p;
        }

        /** Gdy ruchy nie sa wielokrotnosciami zadnego kroku, zostaje poprzedni (na poczatku zwykla czulosc). */
        double ile() {
            int n = Math.min(this.ile, PAMIEC);
            double min = 9.0;
            for (int i = 0; i < n; ++i) if (this.zmiany[i] > 0.008) min = Math.min(min, this.zmiany[i]);
            if (n < 12) return Math.max(0.15, Math.min(0.6, min));
            for (int d = 1; d <= 4; ++d) {
                double k = min / d;
                int pasuje = 0, malych = 0;
                for (int i = 0; i < n; ++i) {
                    if (this.zmiany[i] > 40.0 * k) continue;            // przy duzym ruchu zaokraglenia zlewaja sie z krokiem
                    ++malych;
                    if (Math.abs(this.zmiany[i] / k - Math.rint(this.zmiany[i] / k)) < 0.12) ++pasuje;
                }
                if (k >= 0.009 && malych >= 6 && pasuje >= 0.8 * malych) return this.ostatni = Math.min(0.6, k);
            }
            return this.ostatni;
        }
    }

    /**
     * Kamera jezdzi szybko w gore i w dol, a w bok nie rusza sie ani o jeden krok myszy. Reka tak nie umie: przy ruchu o 40
     * krokow w pionie mysz zawsze zjedzie choc o krok w bok. Aura liczy obie osie osobno, wiec gdy w poziomie juz celuje
     * w cialo, przestaje nia ruszac, a w pionie dalej poprawia. (Z nagrania prawdziwej walki: 122 stopnie drogi w 128 tickach.)
     */
    static final class Pion {
        private static final int MIN_KROKOW = 12, MIN_TICKOW = 8;
        private static final double DOWOD = 1.0;
        private float yaw = Float.NaN, pitch;
        private double dowod;                                   // ile dowodow od ostatniego ruchu w bok
        private int mocnych;                                    // ile z tych tickow mialo szybki ruch w pionie
        private double wPionie, pionProsto, wPoziomie, poziomProsto;    // mysz z "angle snapping" prostuje obie osie
        private final java.util.ArrayDeque<double[]> punkty = new java.util.ArrayDeque<double[]>();     // [ms, dowod]

        void przerwa() { this.yaw = Float.NaN; this.dowod = 0.0; this.mocnych = 0; }
        void policz() { this.punkty.clear(); }

        void tick(long ms, float y, float p, double krok) {
            float dy = y - this.yaw, dp = p - this.pitch;
            boolean pierwszy = Float.isNaN(this.yaw);
            this.yaw = y;
            this.pitch = p;
            if (pierwszy || dy == 0f && dp == 0f) return;
            double kp = Math.abs(dp) / krok, ky = Math.abs(dy) / krok;
            if (kp >= MIN_KROKOW) { this.wPionie = this.wPionie * 0.99 + 1.0; this.pionProsto = this.pionProsto * 0.99 + (dy == 0f ? 1.0 : 0.0); }
            if (ky >= MIN_KROKOW) { this.wPoziomie = this.wPoziomie * 0.99 + 1.0; this.poziomProsto = this.poziomProsto * 0.99 + (dp == 0f ? 1.0 : 0.0); }
            if (dy != 0f) { this.dowod = 0.0; this.mocnych = 0; return; }
            if (kp < MIN_KROKOW) return;
            ++this.mocnych;
            this.dowod += Math.min(DOWOD, -Math.log(szansa(kp)));
            double trzeba = this.prostujeMysz() ? 4.0 * CALY : CALY;
            if (this.mocnych < MIN_TICKOW || this.dowod < trzeba) return;
            this.punkty.addLast(new double[]{ms, 1.0});
            while (this.punkty.size() > 50 || ms - this.punkty.peekFirst()[0] > 60000.0) this.punkty.removeFirst();
            this.dowod = 0.0;
            this.mocnych = 0;
        }

        /**
         * Od tylu dowodow ruch liczy sie jako jeden pewny. Z nagran prawdziwych walk: czlowiek z dobrym aimem w 18 sekund mial
         * prosto w pionie 9 z 324 szybkich tickow, najwyzej 3 z rzedu (po jednym takim ticku nastepny jest prosty w 1/3
         * przypadkow, wiec jeden tick to tylko ok. 1 dowodu), a aura 241 z 846, do 23 z rzedu.
         */
        private static final double CALY = 8.0;

        /** Szansa, ze przy ruchu o tyle krokow w pionie mysz nie zjedzie w bok nawet o krok: reka chwieje sie o 5% drogi. */
        private static double szansa(double krokow) {
            double s = Math.sqrt(0.09 + 0.0025 * krokow * krokow);
            return Math.max(1.0E-3, Math.min(1.0, 0.399 / s));
        }

        /** Mysz, ktora sama prostuje ruchy ("angle snapping"), robi to w obu osiach. Dopoki tego nie wiemy, tez jestesmy ostrozni. */
        private boolean prostujeMysz() { return this.wPoziomie < 15.0 || this.poziomProsto > 0.25 * this.wPoziomie; }

        int ile(long now) {
            int n = 0;
            for (double[] d : this.punkty) if (now - d[0] <= 60000.0) ++n;
            return n;
        }

        String stan(long now) { return String.format(java.util.Locale.US, "%d (w pionie prosto %.0f%% z %.0f, w poziomie %.0f%% z %.0f)", this.ile(now),
                100.0 * this.pionProsto / Math.max(1.0, this.wPionie), this.wPionie, 100.0 * this.poziomProsto / Math.max(1.0, this.wPoziomie), this.wPoziomie); }
    }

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
        /** Kratki: o tyle najwyzej moze sie mylic prosta w pionie, zeby uznac ja za ruch programu. */
        private static final double PION = 0.04;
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
            double by = (N * sty - st * sy) / Math.max(1.0E-9, N * stt - st * st), ay = (sy - by * st) / N, sr = 0.0;
            for (int i = 0; i < N; ++i) {
                double[] w = this.okno[i];
                double t = (w[0] - t0) / dl, ry = w[2] - Math.tan(w[5]) * Math.hypot(w[c] + p[0] + p[2] * t + p[4] * w[c + 3] - w[1], w[c + 1] + p[1] + p[3] * t + p[4] * w[c + 4] - w[3]) - w[c + 2];
                sr += (ry - ay - by * t) * (ry - ay - by * t);
            }
            if (Math.sqrt(sr / N) > PION) by = 0.0;         // w pionie reka drzala, a nie jechala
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
