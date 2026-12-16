package pl.bellhub.ac.util;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.util.BoundingBox;

import java.util.EnumSet;
import java.util.Set;

/** Sprawdzanie kolizji po stronie serwera (nie ufamy temu, co mowi klient). */
public final class Collision {
    private Collision() {}

    private static final Set<Material> SPECIAL = EnumSet.of(
            Material.WATER, Material.LAVA, Material.BUBBLE_COLUMN, Material.COBWEB,
            Material.POWDER_SNOW, Material.SCAFFOLDING, Material.HONEY_BLOCK, Material.SLIME_BLOCK,
            Material.SWEET_BERRY_BUSH, Material.MOVING_PISTON, Material.PISTON_HEAD,
            Material.KELP, Material.KELP_PLANT, Material.SEAGRASS, Material.TALL_SEAGRASS,
            Material.END_PORTAL, Material.NETHER_PORTAL, Material.END_GATEWAY);

    private static final Set<Material> ICE = EnumSet.of(
            Material.ICE, Material.PACKED_ICE, Material.BLUE_ICE, Material.FROSTED_ICE);

    /** Czy pudelko nachodzi na jakikolwiek blok z kolizja. Niezaladowany chunk = traktujemy jak kolizje. */
    public static boolean collides(World world, BoundingBox box) {
        int minX = floor(box.getMinX()), maxX = floor(box.getMaxX());
        int minY = Math.max(world.getMinHeight(), floor(box.getMinY()) - 1);
        int maxY = Math.min(world.getMaxHeight() - 1, floor(box.getMaxY()));
        int minZ = floor(box.getMinZ()), maxZ = floor(box.getMaxZ());
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!world.isChunkLoaded(x >> 4, z >> 4)) return true;
                for (int y = minY; y <= maxY; y++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (block.getType().isAir()) continue;
                    for (BoundingBox bb : block.getCollisionShape().getBoundingBoxes()) {
                        if (bb.clone().shift(x, y, z).overlaps(box)) return true;
                    }
                }
            }
        }
        return false;
    }

    /** Czy gracz stoi na czyms (bloku lub "stawialnym" bycie). */
    public static boolean onGround(Player player, BoundingBox playerBox) {
        BoundingBox feet = new BoundingBox(
                playerBox.getMinX() + 0.001, playerBox.getMinY() - 0.07, playerBox.getMinZ() + 0.001,
                playerBox.getMaxX() - 0.001, playerBox.getMinY() + 0.001, playerBox.getMaxZ() - 0.001);
        return collides(player.getWorld(), feet) || nearStandableEntity(player);
    }

    public static boolean nearStandableEntity(Player player) {
        for (Entity e : player.getNearbyEntities(1.6, 2.2, 1.6)) {
            if (e instanceof Boat || e instanceof Minecart || e instanceof Shulker) return true;
        }
        return false;
    }

    /** Woda, lawa, drabiny, pajeczyny, slime itp. - wszystko co zmienia normalna fizyke. */
    public static boolean nearSpecial(World world, BoundingBox box) {
        int minX = floor(box.getMinX()), maxX = floor(box.getMaxX());
        int minY = Math.max(world.getMinHeight(), floor(box.getMinY()));
        int maxY = Math.min(world.getMaxHeight() - 1, floor(box.getMaxY()));
        int minZ = floor(box.getMinZ()), maxZ = floor(box.getMaxZ());
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!world.isChunkLoaded(x >> 4, z >> 4)) return true;
                for (int y = minY; y <= maxY; y++) {
                    Block block = world.getBlockAt(x, y, z);
                    Material m = block.getType();
                    if (m.isAir()) continue;
                    if (SPECIAL.contains(m) || Tag.CLIMBABLE.isTagged(m) || Tag.BEDS.isTagged(m)) return true;
                    BlockData data = block.getBlockData();
                    if (data instanceof Waterlogged w && w.isWaterlogged()) return true;
                }
            }
        }
        return false;
    }

    public static boolean onIce(World world, BoundingBox playerBox) {
        BoundingBox below = new BoundingBox(
                playerBox.getMinX(), playerBox.getMinY() - 1.2, playerBox.getMinZ(),
                playerBox.getMaxX(), playerBox.getMinY() - 0.01, playerBox.getMaxZ());
        int minX = floor(below.getMinX()), maxX = floor(below.getMaxX());
        int minY = floor(below.getMinY()), maxY = floor(below.getMaxY());
        int minZ = floor(below.getMinZ()), maxZ = floor(below.getMaxZ());
        for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++)
                for (int y = minY; y <= maxY; y++) {
                    if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                    if (ICE.contains(world.getBlockAt(x, y, z).getType())) return true;
                }
        return false;
    }

    public static boolean isBouncyOrSoft(Material m) {
        return m == Material.HAY_BLOCK || m == Material.SLIME_BLOCK || m == Material.HONEY_BLOCK
                || m == Material.POWDER_SNOW || m == Material.COBWEB || m == Material.SCAFFOLDING
                || m == Material.WATER || m == Material.POINTED_DRIPSTONE || Tag.BEDS.isTagged(m);
    }

    /** Najmniejsza odleglosc od punktu do pudelka. */
    public static double distance(double x, double y, double z, BoundingBox box) {
        double dx = Math.max(Math.max(box.getMinX() - x, 0), x - box.getMaxX());
        double dy = Math.max(Math.max(box.getMinY() - y, 0), y - box.getMaxY());
        double dz = Math.max(Math.max(box.getMinZ() - z, 0), z - box.getMaxZ());
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static int floor(double d) {
        return (int) Math.floor(d);
    }
}
