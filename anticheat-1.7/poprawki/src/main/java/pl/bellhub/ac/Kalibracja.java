package pl.bellhub.ac;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;

/**
 * KALIBRACJA: porownanie dwoch testow JEDNEGO gracza (testera), a nie calego serwera.
 *  1) /ac test czysty   - tester biega i skacze BEZ cheatow,
 *  2) /ac test cheat    - ten sam tester wlacza cheaty (w tym czasie nie jest cofany ani karany),
 *  3) /ac test wynik    - porownanie obu testow,
 *  4) /ac test zastosuj - progi trafiaja do mozg.yml i wykrywanie/checki.yml.
 *
 * Bierzemy wartosc, ktorej 99,5% probek nie przekracza, a nie pojedynczy rekord - jeden lag albo
 * teleport nie moze rozregulowac progu.
 */
public final class Kalibracja {
    public enum Tryb { WYLACZONY, CZYSTY, CHEAT }

    /** Zapas nad czystym wynikiem. Prog = czysty * MARGINES. */
    public static final double MARGINES = 1.08;
    /** Tester sam wraca pod kontrole po tylu minutach, nawet gdy zapomni wylaczyc testu. */
    public static final long MAKS_CZAS_MS = 10L * 60_000L;

    public static final String[] METRYKI = {
        "speed-ziemia", "speed-powietrze", "speed-nadmiar", "skok-wysokosc", "timer-ratio"
    };

    private static final int MAKS_PROBEK = 12000;

    private static final class Probki {
        private final double[] t = new double[MAKS_PROBEK];
        private long ile;

        synchronized void dodaj(double v) { this.t[(int) (this.ile++ % MAKS_PROBEK)] = v; }

        synchronized long ile() { return this.ile; }

        /** Wartosc, ktorej nie przekracza dany ulamek probek. */
        synchronized double percentyl(double q) {
            int n = (int) Math.min(this.ile, MAKS_PROBEK);
            if (n == 0) return 0.0;
            double[] k = Arrays.copyOf(this.t, n);
            Arrays.sort(k);
            return k[Math.max(0, Math.min(n - 1, (int) Math.ceil(q * n) - 1))];
        }
    }

    private volatile Tryb tryb = Tryb.WYLACZONY;
    private volatile UUID tester;
    private volatile String testerNick = "";
    private volatile long koniec;
    private final Map<String, Probki> czysty = new ConcurrentHashMap<String, Probki>();
    private final Map<String, Probki> cheat = new ConcurrentHashMap<String, Probki>();

    public Tryb tryb() {
        if (this.tryb != Tryb.WYLACZONY && System.currentTimeMillis() > this.koniec) this.stop();
        return this.tryb;
    }

    public String testerNick() { return this.testerNick; }

    public void start(Tryb t, Player kto) {
        (t == Tryb.CZYSTY ? this.czysty : this.cheat).clear();
        this.tester = kto.getUniqueId();
        this.testerNick = kto.getName();
        this.koniec = System.currentTimeMillis() + MAKS_CZAS_MS;
        this.tryb = t;
    }

    public void stop() { this.tryb = Tryb.WYLACZONY; }

    /** Czy ten gracz wlasnie robi test (mierzymy go, ale nie cofamy i nie karzemy). */
    public boolean testuje(Player p) {
        return p != null && this.tryb != Tryb.WYLACZONY && p.getUniqueId().equals(this.tester) && this.tryb() != Tryb.WYLACZONY;
    }

    public void probka(Player p, String metryka, double wartosc) {
        if (!this.testuje(p) || Double.isNaN(wartosc) || Double.isInfinite(wartosc) || wartosc <= 0.0) return;
        (this.tryb == Tryb.CZYSTY ? this.czysty : this.cheat).computeIfAbsent(metryka, k -> new Probki()).dodaj(wartosc);
    }

    private static double wynik(Map<String, Probki> m, String metryka, double q) {
        Probki p = m.get(metryka);
        return p == null ? 0.0 : p.percentyl(q);
    }

    public double czystyMax(String m) { return wynik(this.czysty, m, 0.995); }
    public double cheatMax(String m) { return wynik(this.cheat, m, 0.98); }
    public long czysteProbki(String m) { Probki p = this.czysty.get(m); return p == null ? 0L : p.ile(); }
    public long cheatProbki(String m) { Probki p = this.cheat.get(m); return p == null ? 0L : p.ile(); }

    public double proponowanyProg(String m) { return this.czystyMax(m) * MARGINES; }

    /** Czy ta miara odroznia cheat od czystej gry. Za krotki test (ponizej 100 probek) niczego nie dowodzi. */
    public boolean rozroznialna(String m) {
        double prog = this.proponowanyProg(m);
        return prog > 0.0 && this.czysteProbki(m) >= 100L && this.cheatProbki(m) >= 20L && this.cheatMax(m) > prog;
    }
}
