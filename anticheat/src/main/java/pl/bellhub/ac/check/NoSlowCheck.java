package pl.bellhub.ac.check;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.BoundingBox;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;

/**
 * NoSlow: normalne chodzenie w pajeczynie albo w trakcie jedzenia (refy, koxy),
 * picia, napinania luku czy blokowania tarcza. Za szybki gracz jest cofany.
 */
public final class NoSlowCheck {

    private static final int WINDOW = 10;
    private final BellHubAC plugin;

    public NoSlowCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    public void tick(Player p, PlayerData d, int tick, boolean lagging) {
        var cs = plugin.settings().check(CheckType.NOSLOW);
        String mode = null;
        if (cs.enabled && !exempt(p, d, tick, lagging)) {
            if (inCobweb(p.getWorld(), p.getBoundingBox())) mode = "pajeczyna";
            else if (p.isHandRaised() && p.getActiveItemUsedTime() >= 6) mode = "uzywa " + itemName(p);
        }
        if (mode == null || !mode.equals(d.noSlowMode)) {
            d.noSlowPath.clear();
            d.noSlowMode = mode;
            if (mode == null) return;
        }

        d.noSlowPath.addLast(p.getLocation());
        while (d.noSlowPath.size() > WINDOW + 1) d.noSlowPath.removeFirst();
        if (d.noSlowPath.size() < WINDOW + 1) return;

        Location from = d.noSlowPath.peekFirst();
        Location to = d.noSlowPath.peekLast();
        double perSecond = Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ()) * (20.0 / WINDOW);

        AttributeInstance attr = p.getAttribute(Attribute.MOVEMENT_SPEED);
        double speed = attr == null ? 0.1 : attr.getValue();
        if (p.isSprinting()) speed /= 1.3;
        double factor = Math.max(1.0, speed / 0.1);
        double limit = (mode.equals("pajeczyna") ? cs.d("max-speed-cobweb", 2.0) : cs.d("max-speed-using-item", 3.2)) * factor;

        // zapas na pomiar (skoki, lag) - zeby rowno 3.2 nigdy nie dawalo alertu
        if (perSecond > limit + cs.d("leniency", 0.3)) {
            // cofamy od razu, punkt dopiero gdy sie powtarza
            if (cs.b("setback", true)) {
                Location back = from.clone();
                back.setYaw(p.getLocation().getYaw());
                back.setPitch(p.getLocation().getPitch());
                p.teleport(back, PlayerTeleportEvent.TeleportCause.PLUGIN);
            }
            d.noSlowPath.clear();
            double buf = d.addBuffer(CheckType.NOSLOW, 1);
            if (buf >= 2) {
                d.setBuffer(CheckType.NOSLOW, 0);
                plugin.violations().flag(p, d, CheckType.NOSLOW,
                        String.format("%s: %.1f kratki/s (max %.1f)", mode, perSecond, limit));
            }
        } else if (tick % 20 == 0) {
            d.addBuffer(CheckType.NOSLOW, -0.25);
        }
    }

    private boolean exempt(Player p, PlayerData d, int tick, boolean lagging) {
        GameMode gm = p.getGameMode();
        return gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR || p.getAllowFlight() || p.isFlying()
                || p.isGliding() || p.isRiptiding() || p.isInsideVehicle() || p.isDead() || lagging
                || p.getPing() > plugin.settings().maxPing || p.hasPermission("bellhubac.bypass")
                || tick < d.exemptUntil || tick < d.velocityExemptUntil || tick < d.iceUntil
                || tick < d.vehicleUntil || tick < d.glideUntil;
    }

    private boolean inCobweb(World world, BoundingBox box) {
        BoundingBox b = box.clone().expand(-0.05);
        for (int x = (int) Math.floor(b.getMinX()); x <= (int) Math.floor(b.getMaxX()); x++)
            for (int y = (int) Math.floor(b.getMinY()); y <= (int) Math.floor(b.getMaxY()); y++)
                for (int z = (int) Math.floor(b.getMinZ()); z <= (int) Math.floor(b.getMaxZ()); z++) {
                    if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                    if (world.getBlockAt(x, y, z).getType() == Material.COBWEB) return true;
                }
        return false;
    }

    private String itemName(Player p) {
        Material m = p.getActiveItem().getType();
        return switch (m) {
            case GOLDEN_APPLE -> "refa";
            case ENCHANTED_GOLDEN_APPLE -> "koxa";
            case BOW, CROSSBOW -> "luku";
            case SHIELD -> "tarczy";
            case POTION -> "mikstury";
            default -> m.name().toLowerCase();
        };
    }
}
