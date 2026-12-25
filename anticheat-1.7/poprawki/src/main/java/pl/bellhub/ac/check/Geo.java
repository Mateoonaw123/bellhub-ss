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
import org.bukkit.inventory.ItemStack;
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

    /** W skorzanych butach stoi sie na wierzchu sypkiego sniegu, choc dla serwera ten blok nie ma scian. */
    static boolean naSniegu(Player p, double x, double y, double z, double pol) {
        int by = f(y + 0.001) - 1;
        if (y - by - 1.0 > 0.07) return false;
        ItemStack buty = p.getInventory().getBoots();
        if (buty == null || buty.getType() != Material.LEATHER_BOOTS) return false;
        World w = p.getWorld();
        for (int bx = f(x - pol); bx <= f(x + pol); ++bx) {
            for (int bz = f(z - pol); bz <= f(z + pol); ++bz) {
                if (w.isChunkLoaded(bx >> 4, bz >> 4) && w.getBlockAt(bx, by, bz).getType() == Material.POWDER_SNOW) return true;
            }
        }
        return false;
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

    /** Sliskosc, gdy gracz stoi w calosci na piasku dusz, miodzie albo slime (wszystkie zabieraja rozped); 0 = nie stoi. */
    static double lepkie(World w, double x, double y, double z, double pol) {
        Material naj = null;
        for (int i = 0; i < 5; ++i) {
            Material m = w.getBlockAt(f(x + (i == 0 ? 0.0 : i % 2 == 0 ? pol : -pol)), f(y - 0.2), f(z + (i == 0 ? 0.0 : i > 2 ? pol : -pol))).getType();
            if (m != Material.SOUL_SAND && m != Material.HONEY_BLOCK && m != Material.SLIME_BLOCK || naj != null && m != naj) return 0.0;
            naj = m;
        }
        return naj == Material.SLIME_BLOCK ? 0.8 : 0.6;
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

    /** Glebinowy Wedrowiec na butach: 0 = brak, 1 = poziom III. */
    static double glebinowy(Player p) {
        double v = 0.0;
        try {
            org.bukkit.inventory.ItemStack b = p.getInventory().getBoots();
            if (b != null) v = Math.min(1.0, b.getEnchantmentLevel(org.bukkit.enchantments.Enchantment.DEPTH_STRIDER) / 3.0);
            org.bukkit.attribute.AttributeInstance a = p.getAttribute(org.bukkit.attribute.Attribute.WATER_MOVEMENT_EFFICIENCY);
            if (a != null) v = Math.max(v, Math.min(1.0, a.getValue()));
        } catch (Throwable ignore) {}
        return v;
    }

    /** Czy woda (albo lawa), ktorej gracz dotyka, moze plynac: plynaca, z babelkami albo z pustym miejscem obok. */
    static boolean prad(World w, double x, double y, double z, double pol) {
        for (int by = f(y); by <= f(y + 1.8); ++by) {
            for (int bx = f(x - pol) - 1; bx <= f(x + pol) + 1; ++bx) {
                for (int bz = f(z - pol) - 1; bz <= f(z + pol) + 1; ++bz) {
                    if (!w.isChunkLoaded(bx >> 4, bz >> 4)) return true;
                    Block b = w.getBlockAt(bx, by, bz);
                    Material m = b.getType();
                    if (m == Material.BUBBLE_COLUMN) return true;
                    if (m == Material.WATER || m == Material.LAVA) {
                        if (b.getBlockData() instanceof org.bukkit.block.data.Levelled lv && lv.getLevel() != 0) return true;
                    } else if (!m.isSolid() && w.getBlockAt(bx, by - 1, bz).isLiquid() && by == f(y)) return true;      // brzeg wodospadu
                }
            }
        }
        return false;
    }

    /** Jak gleboko (kratki) stopy sa pod powierzchnia wody w tym slupie; 0 = nie sa w wodzie. */
    static double glebokosc(World w, double x, double y, double z) {
        int bx = f(x), bz = f(z), by = f(y);
        if (!w.isChunkLoaded(bx >> 4, bz >> 4)) return 0.0;
        double wierzch = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 3; ++i) {
            Block b = w.getBlockAt(bx, by + i, bz);
            Material m = b.getType();
            double h = 8.0 / 9.0;
            if (m == Material.WATER) {
                int l = b.getBlockData() instanceof org.bukkit.block.data.Levelled lv ? lv.getLevel() : 0;
                if (l > 0 && l < 8) h = (8 - l) / 9.0;
            } else if (m != Material.KELP && m != Material.KELP_PLANT && m != Material.SEAGRASS && m != Material.TALL_SEAGRASS
                    && !(b.getBlockData() instanceof Waterlogged wl && wl.isWaterlogged())) break;
            wierzch = by + i + h;
        }
        return Math.max(0.0, wierzch - y);
    }

    private static boolean znaPrad = true;

    /**
     * Ile kratek na tick prad moze dolozyc graczowi, ktory plynie w strone (hx, hz): dodatnie z pradem, ujemne pod prad.
     * Gra liczy srednia ze wszystkich dotykanych kratek wody, my bierzemy najkorzystniejsza dla gracza.
     */
    static double pomocPradu(World w, double x, double y, double z, double pol, double hx, double hz) {
        double naj = Double.NEGATIVE_INFINITY, d = Math.hypot(hx, hz);
        if (d < 1.0E-6 || !znaPrad) return SILA_PRADU;
        for (int bx = f(x - pol); bx <= f(x + pol); ++bx) {
            for (int bz = f(z - pol); bz <= f(z + pol); ++bz) {
                if (!w.isChunkLoaded(bx >> 4, bz >> 4)) return SILA_PRADU;
                for (int by = f(y); by <= f(y + 1.8); ++by) {
                    Block b = w.getBlockAt(bx, by, bz);
                    Material m = b.getType();
                    if (m == Material.BUBBLE_COLUMN || m == Material.LAVA) return SILA_PRADU;
                    if (m != Material.WATER) continue;
                    try {
                        org.bukkit.util.Vector v = w.getFluidData(bx, by, bz).computeFlowDirection(b.getLocation());
                        double l = v.length();
                        naj = Math.max(naj, l < 1.0E-6 ? 0.0 : (v.getX() * hx + v.getZ() * hz) / l / d);
                    } catch (Throwable t) {
                        znaPrad = false;        // serwer bez tego API: jak dawniej, prad pomaga w kazda strone
                        return SILA_PRADU;
                    }
                }
            }
        }
        return naj == Double.NEGATIVE_INFINITY ? 0.0 : naj * SILA_PRADU;
    }

    static final double SILA_PRADU = 0.0145;

    /** Stopy dokladnie na wierzchu bloku (co do stutysiecznej czesci kratki). */
    static boolean naWierzchu(World w, double x, double y, double z, double pol) {
        return koliduje(w, new BoundingBox(x - pol, y - 1.0E-5, z - pol, x + pol, y - 1.0E-7, z + pol)) && wolne(w, x, y + 1.0E-5, z, pol, 0.5);
    }

    /** Siano i miod zabieraja 80% obrazen od upadku. */
    static boolean miekko(World w, Location l) {
        Material m = w.getBlockAt(f(l.getX()), f(l.getY() - 0.2), f(l.getZ())).getType();
        return m == Material.HAY_BLOCK || m == Material.HONEY_BLOCK;
    }

    /** Miod pod stopami (z niego skacze sie o polowe nizej). */
    static boolean miod(World w, double x, double y, double z, double pol) {
        for (int i = 0; i < 5; ++i) {
            double ox = i == 0 ? 0.0 : ((i & 1) == 0 ? pol : -pol), oz = i == 0 ? 0.0 : (i > 2 ? pol : -pol);
            if (w.getBlockAt(f(x + ox), f(y - 0.5000010), f(z + oz)).getType() == Material.HONEY_BLOCK
                    || w.getBlockAt(f(x + ox), f(y), f(z + oz)).getType() == Material.HONEY_BLOCK) return true;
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
