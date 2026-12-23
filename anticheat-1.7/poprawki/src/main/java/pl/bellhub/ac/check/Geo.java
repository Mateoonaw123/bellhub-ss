package pl.bellhub.ac.check;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

/**
 * Geometria blokow dla silnika ruchu (RuchMonitor). Wszystko liczone z PRAWDZIWEGO ksztaltu
 * kolizji bloku (plyta, schody, plot, dywan...), a nie z samego "czy material jest lity".
 */
final class Geo {
    static final int WODA = 1;          // woda, lawa, babelki, bloki zalane
    static final int PAJECZYNA = 2;
    static final int KRZAK = 4;
    static final int SNIEG = 8;         // sypki snieg
    static final int DRABINA = 16;      // blok do wspinania w miejscu stop
    static final int MIOD = 32;         // zjezdzanie po scianie z miodu
    static final int RUSZTOWANIE = 64;
    static final int NIEZALADOWANY = 128;
    static final int TLOK = 256;
    /** Srodowiska, w ktorych zwykla grawitacja nie obowiazuje. */
    static final int BEZ_GRAWITACJI = WODA | PAJECZYNA | KRZAK | SNIEG | DRABINA | MIOD | RUSZTOWANIE | NIEZALADOWANY | TLOK;

    private Geo() {}

    private static int f(double d) { return (int) Math.floor(d); }

    /** Pudelka kolizji bloku we wspolrzednych swiata. */
    static List<BoundingBox> ksztalt(Block b) {
        ArrayList<BoundingBox> wynik = new ArrayList<BoundingBox>(2);
        Material m = b.getType();
        if (m.isAir()) return wynik;
        int x = b.getX(), y = b.getY(), z = b.getZ();
        try {
            for (BoundingBox bb : b.getCollisionShape().getBoundingBoxes()) {
                wynik.add(bb.clone().shift((double) x, (double) y, (double) z));
            }
        } catch (Throwable t) {
            // serwer bez ksztaltow kolizji: blok lity = pelna kostka
            if (m.isSolid()) {
                double wys = m.name().endsWith("_SLAB") ? 0.5 : 1.0;
                wynik.add(new BoundingBox(x, y, z, x + 1.0, y + wys, z + 1.0));
            }
        }
        return wynik;
    }

    static boolean koliduje(World w, BoundingBox box) {
        int x1 = f(box.getMinX()), x2 = f(box.getMaxX());
        int y1 = Math.max(w.getMinHeight(), f(box.getMinY()) - 1), y2 = Math.min(w.getMaxHeight() - 1, f(box.getMaxY()));
        int z1 = f(box.getMinZ()), z2 = f(box.getMaxZ());
        for (int x = x1; x <= x2; ++x) {
            for (int z = z1; z <= z2; ++z) {
                if (!w.isChunkLoaded(x >> 4, z >> 4)) return true;
                for (int y = y1; y <= y2; ++y) {
                    Block b = w.getBlockAt(x, y, z);
                    if (b.getType().isAir()) continue;
                    for (BoundingBox bb : ksztalt(b)) if (bb.overlaps(box)) return true;
                }
            }
        }
        return false;
    }

    static BoundingBox gracz(double x, double y, double z, double pol, double wys) {
        return new BoundingBox(x - pol, y, z - pol, x + pol, y + wys, z + pol);
    }

    /** Czy pod stopami (do 0.07 kratki) jest realne podparcie. Nie ufa temu, co mowi klient. */
    static boolean podparty(World w, double x, double y, double z, double pol) {
        return koliduje(w, new BoundingBox(x - pol + 1.0E-6, y - 0.07, z - pol + 1.0E-6, x + pol - 1.0E-6, y + 0.001, z + pol - 1.0E-6));
    }

    /** Czy cos litego jest tuz nad glowa (niski sufit przyspiesza skakanie). */
    static boolean sufit(World w, double x, double y, double z, double pol, double wys) {
        return koliduje(w, new BoundingBox(x - pol, y + wys + 0.01, z - pol, x + pol, y + wys + 0.6, z + pol));
    }

    /** Czy gracz dotyka bokiem litej sciany (na wysokosci nog lub tulowia). */
    static boolean przyScianie(World w, double x, double y, double z, double pol) {
        BoundingBox b = new BoundingBox(x - pol - 0.08, y + 0.1, z - pol - 0.08, x + pol + 0.08, y + 1.4, z + pol + 0.08);
        return koliduje(w, b);
    }

    /** Czy srodek ciala jest w srodku litego bloku (przechodzenie przez sciany). */
    static boolean wBloku(World w, double x, double y, double z, double wys) {
        // kto pelza (np. po ladowaniu na elytrze w niskim przejsciu), ma tylko 0.6 kratki wysokosci
        return koliduje(w, new BoundingBox(x - 0.1, y + 0.2, z - 0.1, x + 0.1, y + Math.min(1.4, Math.max(0.3, wys - 0.2)), z + 0.1));
    }

    /** Czy gracz zmiesci sie w tym miejscu (cofniecie nie moze wepchnac go w blok). */
    static boolean wolne(World w, double x, double y, double z, double pol, double wys) {
        return !koliduje(w, new BoundingBox(x - pol + 0.01, y + 0.01, z - pol + 0.01, x + pol - 0.01, y + wys - 0.05, z + pol - 0.01));
    }

    /** Suma flag srodowiska dla pudelka gracza. Jeden przebieg po najwyzej kilkunastu blokach. */
    static int srodowisko(World w, double x, double y, double z, double pol, double wys) {
        int r = 0;
        int x1 = f(x - pol - 0.06), x2 = f(x + pol + 0.06);
        int z1 = f(z - pol - 0.06), z2 = f(z + pol + 0.06);
        int y1 = Math.max(w.getMinHeight(), f(y)), y2 = Math.min(w.getMaxHeight() - 1, f(y + wys - 0.001));
        for (int bx = x1; bx <= x2; ++bx) {
            for (int bz = z1; bz <= z2; ++bz) {
                if (!w.isChunkLoaded(bx >> 4, bz >> 4)) return r | NIEZALADOWANY;
                boolean wPudle = bx + 1 > x - pol && bx < x + pol && bz + 1 > z - pol && bz < z + pol;
                for (int by = y1; by <= y2; ++by) {
                    Block b = w.getBlockAt(bx, by, bz);
                    Material m = b.getType();
                    if (m.isAir()) continue;
                    if (m == Material.HONEY_BLOCK) { r |= MIOD; continue; }
                    if (m == Material.MOVING_PISTON || m == Material.PISTON_HEAD) { r |= TLOK; continue; }
                    if (!wPudle) continue;
                    switch (m) {
                        case WATER: case LAVA: case BUBBLE_COLUMN: case KELP: case KELP_PLANT:
                        case SEAGRASS: case TALL_SEAGRASS:
                            // powierzchnia wody jest na ~0.89 kratki; wyzej = gracz jest NAD woda
                            if (y < by + 0.9) r |= WODA;
                            continue;
                        case COBWEB: r |= PAJECZYNA; continue;
                        case SWEET_BERRY_BUSH: r |= KRZAK; continue;
                        case POWDER_SNOW: r |= SNIEG; continue;
                        case SCAFFOLDING: r |= RUSZTOWANIE; continue;
                        default: break;
                    }
                    if (!m.isOccluding()) {
                        try {
                            BlockData bd = b.getBlockData();
                            if (bd instanceof Waterlogged && ((Waterlogged) bd).isWaterlogged() && y < by + 0.9) r |= WODA;
                        } catch (Throwable ignore) {}
                    }
                }
            }
        }
        if (wspinaczka(w.getBlockAt(f(x), f(y), f(z)))) r |= DRABINA;
        return r;
    }

    static boolean wspinaczka(Block b) {
        Material m = b.getType();
        if (m.isAir()) return false;
        String n = m.name();
        if (n.equals("LADDER") || n.contains("VINE")) return !n.equals("GLOW_LICHEN");
        if (n.endsWith("TRAPDOOR")) return b.getRelative(0, -1, 0).getType() == Material.LADDER;
        return false;
    }

    /** Najwieksza sliskosc pod stopami (lod 0.98, blue ice 0.989, slime 0.8, reszta 0.6). */
    static double sliskosc(World w, double x, double y, double z, double pol) {
        double naj = 0.6;
        int by = f(y - 0.5000010);
        for (int i = 0; i < 5; ++i) {
            double ox = i == 0 ? 0.0 : ((i & 1) == 0 ? pol : -pol);
            double oz = i == 0 ? 0.0 : (i > 2 ? pol : -pol);
            naj = Math.max(naj, sliskoscBloku(w.getBlockAt(f(x + ox), by, f(z + oz)).getType()));
        }
        return naj;
    }

    private static double sliskoscBloku(Material m) {
        switch (m) {
            case BLUE_ICE: return 0.989;
            case ICE: case PACKED_ICE: case FROSTED_ICE: return 0.98;
            case SLIME_BLOCK: return 0.8;
            default: return 0.6;
        }
    }

    /** Blok, ktory po upadku odbija do gory (slime, lozko). */
    static boolean odbija(World w, double x, double y, double z, double pol) {
        for (int i = 0; i < 5; ++i) {
            double ox = i == 0 ? 0.0 : ((i & 1) == 0 ? pol : -pol);
            double oz = i == 0 ? 0.0 : (i > 2 ? pol : -pol);
            Material m = w.getBlockAt(f(x + ox), f(y - 0.1), f(z + oz)).getType();
            if (m == Material.SLIME_BLOCK || m.name().endsWith("_BED")) return true;
        }
        return false;
    }

    /** Woda do 0.6 kratki pod stopami (chodzenie po wodzie). */
    static boolean wodaTuzPod(World w, double x, double y, double z) {
        return w.getBlockAt(f(x), f(y - 0.05), f(z)).getType() == Material.WATER
                || w.getBlockAt(f(x), f(y - 0.6), f(z)).getType() == Material.WATER;
    }

    /**
     * Blok o niepelnym ksztalcie tuz pod stopami. Starszy klient (ViaVersion) moze widziec go
     * z innym ksztaltem niz serwer, wiec gracz stoi "w powietrzu" zupelnie legalnie.
     */
    static boolean niepelnyPod(World w, double x, double y, double z, double pol) {
        for (int bx = f(x - pol); bx <= f(x + pol); ++bx) {
            for (int bz = f(z - pol); bz <= f(z + pol); ++bz) {
                for (int by = f(y - 1.0); by <= f(y); ++by) {
                    Block b = w.getBlockAt(bx, by, bz);
                    Material m = b.getType();
                    if (m.isAir() || m.isOccluding() || !m.isSolid()) continue;
                    return true;
                }
            }
        }
        return false;
    }

    /** Lodka, wagonik, shulker albo szczesliwy ghast, na ktorym gracz realnie stoi. */
    static boolean stoiNaBycie(Player p, double x, double y, double z) {
        try {
            for (Entity en : p.getNearbyEntities(3.5, 5.0, 3.5)) {
                String n = en.getType().name();
                if (!n.contains("BOAT") && !n.contains("RAFT") && !n.contains("MINECART") && !n.equals("SHULKER")
                        && !n.equals("HAPPY_GHAST") && !n.equals("FALLING_BLOCK")) continue;
                BoundingBox b = en.getBoundingBox();
                if (x < b.getMinX() - 0.5 || x > b.getMaxX() + 0.5 || z < b.getMinZ() - 0.5 || z > b.getMaxZ() + 0.5) continue;
                if (y > b.getMaxY() - 0.6 && y < b.getMaxY() + 0.4) return true;
            }
        } catch (Throwable ignore) {}
        return false;
    }

    static boolean lod(World w, double x, double y, double z, double pol) {
        return sliskosc(w, x, y, z, pol) > 0.9;
    }

    static Location kopia(World w, double x, double y, double z, Location kamera) {
        return new Location(w, x, y, z, kamera.getYaw(), kamera.getPitch());
    }
}
