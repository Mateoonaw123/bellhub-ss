package pl.bellhub.ac.check;

/**
 * Lot na elytrze. Na szybowanie gracz nie ma zadnego wplywu poza tym, gdzie patrzy, wiec z predkosci w poprzednim ticku
 * i z kierunku patrzenia wychodzi dokladnie jedna predkosc w nastepnym (ten sam wzor co LivingEntity.updateFallFlyingMovement).
 * Kto bez rakiety leci szybciej albo nie opada tyle, ile powinien, temu pomaga ElytraFly.
 */
final class Szybowiec {
    /** Roznice mniejsze niz to biora sie z zaokraglen. */
    static final double LUZ = 0.004;
    /** Jeden nieznany podmuch (np. pchniecie z innego pluginu) to jeszcze nie dowod, dlatego jeden tick daje najwyzej tyle. */
    private static final double NA_TICK = 0.12;

    int czyste;             // tyle tickow z rzedu mozna bylo policzyc
    int teleporty;
    double dowod;
    double ox, oy, oz;      // gdzie byl, zanim zaczal oszukiwac: tam wraca
    long rakietaDo, wlasneOst;

    void zeruj() { this.czyste = 0; this.dowod = 0.0; }

    /** Nie da sie policzyc tego ticku (odrzut, rakieta, woda, ziemia). */
    void przerwa() {
        this.czyste = 0;
        this.dowod = Math.max(0.0, this.dowod - 0.02);
    }

    /** @return true = zebralo sie dosc dowodow */
    boolean tick(double sx, double sy, double sz, double vx, double vy, double vz, double dy, double h, float yaw, float pitch, double g, double prog) {
        if (++this.czyste < 3) return false;
        double[] v = nastepna(vx, vy, vz, yaw, pitch, g);
        // serwer moze jeszcze nie wiedziec, ze gracz juz (albo jeszcze) nie szybuje, wiec zwykle spadanie tez jest w porzadku
        double maxDy = Math.max(v[1], (vy - g) * 0.98);
        double maxH = Math.max(Math.sqrt(v[0] * v[0] + v[2] * v[2]), Math.sqrt(vx * vx + vz * vz) * 0.91 + 0.026);
        double zysk = Math.max(0.0, dy - maxDy - LUZ) + Math.max(0.0, h - maxH - LUZ);
        if (zysk <= 0.0) { this.dowod = Math.max(0.0, this.dowod - 0.01); return false; }
        if (this.dowod <= 0.0) { this.ox = sx; this.oy = sy; this.oz = sz; }
        this.dowod += Math.min(NA_TICK, zysk);
        return this.dowod > prog;
    }

    /** Predkosc szybujacego gracza w nastepnym ticku. */
    static double[] nastepna(double x, double y, double z, float yaw, float pitch, double g) {
        double f = pitch * (Math.PI / 180.0), k = -yaw * (Math.PI / 180.0);
        double lx = Math.sin(k) * Math.cos(f), lz = Math.cos(k) * Math.cos(f);
        double poziom = Math.sqrt(lx * lx + lz * lz), h = Math.sqrt(x * x + z * z), c = Math.cos(f) * Math.cos(f);
        y += g * (-1.0 + c * 0.75);
        if (y < 0.0 && poziom > 0.0) {
            double u = y * -0.1 * c;
            x += lx * u / poziom; y += u; z += lz * u / poziom;
        }
        if (f < 0.0 && poziom > 0.0) {
            double u = h * -Math.sin(f) * 0.04;
            x -= lx * u / poziom; y += u * 3.2; z -= lz * u / poziom;
        }
        if (poziom > 0.0) {
            x += (lx / poziom * h - x) * 0.1;
            z += (lz / poziom * h - z) * 0.1;
        }
        return new double[]{x * 0.99, y * 0.98, z * 0.99};
    }
}
