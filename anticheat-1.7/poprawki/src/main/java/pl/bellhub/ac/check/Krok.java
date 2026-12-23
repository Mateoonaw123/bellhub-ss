package pl.bellhub.ac.check;

/**
 * Czy gracz idzie tam, dokad patrzy. Gra popycha gracza zawsze wzgledem kierunku patrzenia: W prosto, D w prawo, a dwa
 * klawisze naraz pod katem 45 stopni. Aura z "cichym" celownikiem mowi serwerowi, ze patrzy na przeciwnika, a idzie
 * tam, dokad patrzy naprawde, wiec kierunek popchniecia nie pasuje do zadnego klawisza.
 *
 * Popchniecie to ruch z tego ticku bez rozpedu z poprzedniego. Jego sila jest dokladnie znana (predkosc gracza na ziemi,
 * 0.02 w powietrzu), wiec odrzut, sciana, lod, woda czy inny gracz od razu wypadaja z liczenia: licza sie tylko ticki,
 * w ktorych nic poza klawiszami gracza nie ruszalo.
 */
final class Krok {
    private static final double TARCIE = 0.91, NA_ZIEMI = 0.6f * 0.91f, SILA = 0.002, KAT = 1.5;
    private static final int OKNO = 16, WZOR = 40, POZA = 60;

    /** Predkosc chodzenia z serwera (moze juz zawierac sprint); 0 = nie wiadomo. */
    volatile double predkosc;
    /** W poblizu nie ma nikogo, kogo aura moglaby celowac. */
    volatile boolean sam;

    private double pdx, pdz;
    private boolean ziemia1, ziemia2;       // czy stal na ziemi po poprzednim ticku i po jeszcze wczesniejszym
    private int ciag;

    // zgodnosc: true = krok pasuje do kierunku patrzenia
    private final boolean[] ostatnie = new boolean[OKNO], wzor = new boolean[WZOR], poza = new boolean[POZA];
    private final long[] kiedy = new long[OKNO];
    private int n, nWzor, nPoza, razem, zlych;
    private boolean pewny;                  // ten klient chodzi zgodnie z patrzeniem (pad do gier albo dziwny mod nie)

    /** Tick klienta: ruch, kierunek patrzenia wyslany razem z nim i to, czy po ruchu stoi na ziemi. */
    synchronized void tick(double dx, double dz, float yaw, boolean naZiemi, boolean ciagla, long ms) {
        boolean z1 = this.ziemia1, z2 = this.ziemia2;
        double px = this.pdx, pz = this.pdz;
        this.ziemia2 = z1;
        this.ziemia1 = naZiemi;
        this.pdx = dx;
        this.pdz = dz;
        if (!ciagla) { this.ciag = 0; return; }
        if (++this.ciag < 3 || this.predkosc <= 0.0) return;
        // po dojsciu do sciany ruch w jej strone znika, a sam ped wzdluz niej wyglada jak inny kierunek
        if (Math.abs(dx) < 1.0E-3 || Math.abs(dz) < 1.0E-3 || Math.abs(px) < 1.0E-3 || Math.abs(pz) < 1.0E-3) return;
        double blad = this.blad(dx, dz, px * (z2 ? NA_ZIEMI : TARCIE), pz * (z2 ? NA_ZIEMI : TARCIE), z1, yaw);
        if (Double.isNaN(blad)) return;
        boolean zgodny = blad <= KAT;
        ++this.razem;
        if (!zgodny) ++this.zlych;
        this.ostatnie[this.n % OKNO] = zgodny;
        this.kiedy[this.n++ % OKNO] = ms;
        this.wzor[this.nWzor++ % WZOR] = zgodny;
        if (!this.pewny && this.nWzor >= WZOR && zle(this.wzor, WZOR) <= 2) this.pewny = true;
        if (this.sam) this.poza[this.nPoza++ % POZA] = zgodny;
    }

    /** O ile stopni popchniecie mija sie z najblizszym klawiszem albo NaN, gdy cos jeszcze ruszalo graczem. */
    private double blad(double dx, double dz, double vx, double vz, boolean ziemia, float yaw) {
        double naj = Double.NaN, v = this.predkosc;
        for (int c = 0; c < 2; ++c) {           // po ciosie w sprincie gra zostawia 60% rozpedu
            double f = c == 0 ? 1.0 : 0.6, rx = vx * f, rz = vz * f;
            if (Math.abs(rx) < 0.005 || Math.abs(rz) < 0.005) continue;     // tak maly rozped gra zeruje
            double ax = dx - rx, az = dz - rz, a = Math.hypot(ax, az);
            boolean pasuje = false;
            for (double s : ziemia ? new double[]{v, v * 1.3, v / 1.3} : new double[]{0.02, 0.026}) {
                pasuje |= Math.abs(a / s - 1.0) < SILA || Math.abs(a / (s * 0.98) - 1.0) < SILA;
            }
            if (!pasuje) continue;
            double k = Math.abs(Sledzenie.wrap(Math.toDegrees(Math.atan2(-ax, az)) - yaw)) % 45.0;
            k = Math.min(k, 45.0 - k);
            naj = Double.isNaN(naj) ? k : Math.min(naj, k);
        }
        return naj;
    }

    private static int zle(boolean[] t, int n) {
        int z = 0;
        for (int i = 0; i < n; ++i) if (!t[i]) ++z;
        return z;
    }

    /** Ile z ostatnich krokow poszlo w inna strone niz patrzenie albo 0, gdy to jeszcze nie dowod. */
    synchronized int wyrok(int ile, long teraz) {
        if (!this.pewny || this.nPoza >= 20 && zle(this.poza, Math.min(POZA, this.nPoza)) * 10 > Math.min(POZA, this.nPoza)) return 0;
        int z = 0, w = 0;
        for (int i = 0; i < Math.min(OKNO, this.n); ++i) {
            if (teraz - this.kiedy[i] > 8000L) continue;
            ++w;
            if (!this.ostatnie[i]) ++z;
        }
        if (z < ile || z * 2 < w) return 0;
        this.n = 0;
        return z;
    }

    synchronized String stan() {
        return "wszystkie " + this.razem + " zle " + this.zlych + ", ostatnie " + this.n + " zle " + zle(this.ostatnie, Math.min(OKNO, this.n)) + " pewny " + this.pewny + " poza " + zle(this.poza, Math.min(POZA, this.nPoza)) + "/" + this.nPoza;
    }
}
