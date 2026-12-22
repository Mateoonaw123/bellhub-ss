package pl.bellhub.ac;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * KALIBRACJA: labeled uczenie z dwoch testow.
 *  1) /ac test czysty  -> admin lata/biega BEZ cheatow, zbieramy "czyste" metryki.
 *  2) /ac test cheat   -> admin wlacza cheaty, zbieramy "cheat" metryki.
 *  3) /ac test wynik   -> porownanie: dla kazdej metryki prog = czysty_szczyt * margines,
 *     o ile cheat realnie przebija ten prog (czyli da sie rozroznic).
 *  4) /ac test zastosuj-> zapisuje policzone progi do configu (blokuje cheaty, nie czystych).
 *
 * Zbieramy max dla kazdej metryki osobno w kubelku CZYSTY i CHEAT. To daje twarde, mierzalne
 * progi "co blokowac na TYM serwerze" - dokladnie o to prosil Mateusz.
 */
public final class Kalibracja {
    public enum Tryb { WYLACZONY, CZYSTY, CHEAT }

    private volatile Tryb tryb = Tryb.WYLACZONY;
    // metryka -> [max, liczba_probek]
    private final Map<String, double[]> czysty = new ConcurrentHashMap<String, double[]>();
    private final Map<String, double[]> cheat = new ConcurrentHashMap<String, double[]>();

    // margines nad czystym szczytem (zapas anty-falszywka). Prog = czysty_max * MARGINES.
    public static final double MARGINES = 1.08;

    // metryki ktore kalibrujemy i ich czytelne nazwy
    public static final String[] METRYKI = {
        "speed-ziemia", "speed-powietrze", "skok-wysokosc", "timer-ratio"
    };

    public Tryb tryb() { return this.tryb; }

    public void ustawTryb(Tryb t) { this.tryb = t == null ? Tryb.WYLACZONY : t; }

    public void wyczysc(boolean czysteTez, boolean cheatTez) {
        if (czysteTez) this.czysty.clear();
        if (cheatTez) this.cheat.clear();
    }

    /** Wrzuc probke metryki do aktywnego kubelka (nic nie robi gdy tryb WYLACZONY). */
    public void probka(String metryka, double wartosc) {
        if (this.tryb == Tryb.WYLACZONY) return;
        if (Double.isNaN(wartosc) || Double.isInfinite(wartosc) || wartosc <= 0.0) return;
        Map<String, double[]> cel = this.tryb == Tryb.CZYSTY ? this.czysty : this.cheat;
        double[] d = cel.get(metryka);
        if (d == null) { d = new double[]{0.0, 0.0}; cel.put(metryka, d); }
        if (wartosc > d[0]) d[0] = wartosc;
        d[1] = d[1] + 1.0;
    }

    public double czystyMax(String m) { double[] d = this.czysty.get(m); return d == null ? 0.0 : d[0]; }
    public double cheatMax(String m)  { double[] d = this.cheat.get(m);  return d == null ? 0.0 : d[0]; }
    public long czysteProbki(String m){ double[] d = this.czysty.get(m); return d == null ? 0L : (long) d[1]; }
    public long cheatProbki(String m) { double[] d = this.cheat.get(m);  return d == null ? 0L : (long) d[1]; }

    /** Proponowany prog dla metryki: czysty_szczyt * margines. 0 gdy brak danych czystych. */
    public double proponowanyProg(String m) {
        double cz = czystyMax(m);
        if (cz <= 0.0) return 0.0;
        return cz * MARGINES;
    }

    /** Czy metryka pozwala rozroznic cheat od czystego (cheat przebija proponowany prog). */
    public boolean rozroznialna(String m) {
        double prog = proponowanyProg(m);
        double ch = cheatMax(m);
        return prog > 0.0 && ch > prog;
    }
}
