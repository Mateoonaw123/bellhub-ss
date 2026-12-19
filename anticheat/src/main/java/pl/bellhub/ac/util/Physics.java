package pl.bellhub.ac.util;

/** Proste symulacje fizyki skoku z vanilli, zeby wiedziec ile legalnie mozna wzleciec. */
public final class Physics {
    private Physics() {}

    public static final double DRAG = 0.98;

    private record Key(double v, double g, int w) {}
    private static final java.util.Map<Key, double[]> CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    /** Wyniki dla danej sily skoku liczone raz i zapamietywane: {wysokosc, ticki wznoszenia, okno}. */
    public static double[] limits(double jumpVelocity, double gravity, int window) {
        return CACHE.computeIfAbsent(new Key(jumpVelocity, gravity, window), k -> new double[]{
                maxJumpHeight(k.v(), k.g()), riseTicks(k.v(), k.g()), maxWindowGain(k.v(), k.g(), k.w())});
    }

    /** Kolejne pozycje Y (wzgledem ziemi) po n tickach od wybicia. ys[0] = 0. */
    public static double[] simulateJump(double jumpVelocity, double gravity, int ticks) {
        double[] ys = new double[ticks + 1];
        double v = jumpVelocity;
        double y = 0;
        for (int i = 1; i <= ticks; i++) {
            y += v;
            ys[i] = y;
            v = (v - gravity) * DRAG;
        }
        return ys;
    }

    public static double maxJumpHeight(double jumpVelocity, double gravity) {
        double[] ys = simulateJump(jumpVelocity, gravity, 80);
        double max = 0;
        for (double y : ys) max = Math.max(max, y);
        return max;
    }

    /** Ile tickow pod rzad gracz moze legalnie sie wznosic. */
    public static int riseTicks(double jumpVelocity, double gravity) {
        double v = jumpVelocity;
        int ticks = 0;
        while (v > 1.0E-4 && ticks < 200) {
            ticks++;
            v = (v - gravity) * DRAG;
        }
        return ticks;
    }

    /**
     * Najwieksza (najmniej ujemna) zmiana wysokosci w oknie "window" tickow w powietrzu,
     * liczona od drugiego ticka po wybiciu. Legalny gracz nigdy jej nie przekroczy.
     */
    public static double maxWindowGain(double jumpVelocity, double gravity, int window) {
        double[] ys = simulateJump(jumpVelocity, gravity, window + 80);
        double best = Double.NEGATIVE_INFINITY;
        for (int t = window + 2; t < ys.length; t++) {
            best = Math.max(best, ys[t] - ys[t - window]);
        }
        return best;
    }
}
