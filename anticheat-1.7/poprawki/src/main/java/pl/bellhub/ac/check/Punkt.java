package pl.bellhub.ac.check;

import java.util.Locale;

/**
 * Celownik, ktory w kazdym ticku trafia co do kroku myszy w punkt wyliczony wzorem: najblizsze oczom miejsce na (troche
 * zmniejszonym) hitboxie przeciwnika. Z nagrania prawdziwej aury: kamera przejechala 25 stopni i ani razu nie pomylila sie
 * o wiecej niz 0.03 stopnia. Najlepszy czlowiek myli sie w ruchu o 0.5-3 stopnie, wiec kilka tickow wystarcza.
 *
 * Liczy sie tylko ruch: kto trzyma mysz nieruchomo, nie zbiera zadnych dowodow, nawet gdy celuje idealnie.
 */
final class Punkt {
    /** Tyle miejsc, w ktorych program mogl widziec cel: na ekranie tick wczesniej i teraz, a u serwera teraz, o jeden ruch i o jeden tick wczesniej. */
    static final int MIEJSC = 5;
    private static final int PAMIEC = 14;
    /** O ile od srodka ciala siega hitbox, w ktory celuje program: srodek, zmniejszony o 0.2, o 0.1 i caly. */
    private static final double[] POL = {0.0, 0.1, 0.2, 0.3};
    private static final double MIN_ODLEGLOSC = 0.5, MAX_ODLEGLOSC = 6.5;

    /** Tick klienta: oczy przed ruchem i po nim, kamera i cele: x, z, wysokosc stop. */
    private final double[][] okno = new double[PAMIEC][];
    private int ile;
    private double dowod, najlepszy;
    private int tickow;

    void przerwa() { this.ile = 0; this.dowod = 0.0; this.tickow = 0; }

    /** Nowy tick. Zwraca, jak mocny jest dowod konczacy sie na nim: logarytm z tego, jak malo prawdopodobny jest taki przypadek. */
    double tick(double krok, double x, double oko, double z, double px, double poko, double pz, float yaw, float pitch, double... cele) {
        double[] w = new double[8 + 3 * MIEJSC];
        w[0] = x; w[1] = oko; w[2] = z; w[3] = px; w[4] = poko; w[5] = pz; w[6] = yaw; w[7] = pitch;
        System.arraycopy(cele, 0, w, 8, 3 * MIEJSC);
        this.okno[this.ile++ % PAMIEC] = w;
        this.dowod = 0.0;
        this.tickow = 0;
        if (this.ile < 3 || Math.abs(pitch) > 85.0) return 0.0;
        double tol = 0.6 * krok + 0.01;
        for (int o = 0; o < 6; o += 3) for (int c = 0; c < MIEJSC; ++c) {
            if (c > 0 && this.tenSam(c)) continue;
            for (double pol : POL) this.sprawdz(o, 8 + 3 * c, pol, tol);
        }
        this.najlepszy = Math.max(this.najlepszy, this.dowod);
        return this.dowod;
    }

    /** Cel stoi, wiec to miejsce jest takie samo jak pierwsze. */
    private boolean tenSam(int c) {
        for (int i = 0; i < Math.min(this.ile, PAMIEC); ++i) for (int j = 0; j < 3; ++j) if (this.okno[i][8 + j] != this.okno[i][8 + 3 * c + j]) return false;
        return true;
    }

    /** Ile tickow wstecz kamera trzymala sie tego wzoru, osobno w poziomie i w pionie. */
    private void sprawdz(int o, int c, double pol, double tol) {
        int n = Math.min(this.ile, PAMIEC);
        boolean poziom = true, pion = true;
        double suma = 0.0, wys = Double.NaN, pyaw = 0.0, ppitch = 0.0, droga = 0.0;
        int ruchow = 0;
        for (int i = 0; i < n && (poziom || pion); ++i) {
            double[] w = this.okno[Math.floorMod(this.ile - 1 - i, PAMIEC)];
            double cx = Math.max(w[c] - pol, Math.min(w[c] + pol, w[o])), cz = Math.max(w[c + 1] - pol, Math.min(w[c + 1] + pol, w[o + 2]));
            double d = Math.hypot(cx - w[o], cz - w[o + 2]);
            if (d < MIN_ODLEGLOSC || d > MAX_ODLEGLOSC) break;
            poziom = poziom && Math.abs(Sledzenie.wrap(w[6] - Celownik.kat(cx, cz, w[o], w[o + 2]))) <= tol;
            if (pion) {
                // wysokosci na ciele nie znamy, wiec bierzemy ja z ostatniego ticku: we wczesniejszych musi byc ta sama
                if (i == 0) {
                    wys = w[o + 1] - w[c + 2] - d * Math.tan(Math.toRadians(w[7]));
                    pion = wys > 0.0 && wys < 2.0;
                } else pion = Math.abs(w[7] - Math.toDegrees(Math.atan2(w[o + 1] - w[c + 2] - wys, d))) <= 2.0 * tol;
            }
            if (i > 0) {
                double dy = Math.abs(Sledzenie.wrap(pyaw - w[6])), dp = Math.abs(ppitch - w[7]), ile = 0.0;
                if (poziom) ile += dowod(dy, tol);
                if (pion) ile += dowod(dp, 2.0 * tol);
                if (ile > 0.0) { ++ruchow; droga += (poziom ? dy : 0.0) + (pion ? dp : 0.0); }
                suma += ile;
            }
            pyaw = w[6];
            ppitch = w[7];
        }
        if (ruchow < 3 || droga < 6.0 || suma <= this.dowod) return;
        this.dowod = suma;
        this.tickow = ruchow;
    }

    /** Czlowiek po ruchu o tyle stopni myli sie o 10% drogi i drzenie reki. */
    private static double dowod(double ruch, double tol) {
        if (ruch < 0.05) return 0.0;
        double s = Math.sqrt(0.0225 + 0.01 * ruch * ruch);
        return Math.min(3.0, Math.max(0.0, -Math.log(Math.min(1.0, 0.8 * tol / s))));
    }

    int tickow() { return this.tickow; }
    double dowod() { return this.dowod; }
    void policz() { this.przerwa(); }

    /** Najmocniejszy dowod od ostatniego pytania (do nagran i podgladu). */
    String stan() {
        String s = String.format(Locale.US, "%.1f", this.najlepszy);
        this.najlepszy = 0.0;
        return s;
    }
}
