package pl.bellhub.ac.check;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.EnderChest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;

/** FastBreak, Nuker i GhostHand (otwieranie skrzynek przez sciane). */
public final class WorldCheck implements Listener {

    private final BellHubAC plugin;

    public WorldCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    /** Bloki i swiaty z listy w configu (np. generatory) nie sa sprawdzane przez FastBreak i Nuker. */
    private boolean ignored(Block block) {
        var cs = plugin.settings().check(CheckType.FASTBREAK);
        if (cs.section == null) return false;
        String type = block.getType().name();
        String world = block.getWorld().getName();
        return cs.section.getStringList("ignored-blocks").stream().anyMatch(type::equalsIgnoreCase)
                || cs.section.getStringList("ignored-worlds").stream().anyMatch(world::equalsIgnoreCase);
    }

    private boolean skip(Player p) {
        return p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR
                || p.hasPermission("bellhubac.bypass");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onStartBreak(BlockDamageEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.data(p);
        int tick = Bukkit.getCurrentTick();
        float speed = e.getBlock().getBreakSpeed(p);
        if (ignored(e.getBlock())) speed = 1.0f;
        // NoBreakDelay: gra robi 5 tickow przerwy po zniszczeniu bloku, zanim zacznie kopac nastepny
        var fast = plugin.settings().check(CheckType.FASTBREAK);
        if (fast.enabled && !skip(p) && d.lastBreakSlow && speed < 1.0f && tick - d.lastBreakTick < 2) {
            double buf = d.addBuffer(CheckType.FASTBREAK, 1);
            plugin.debug(p, "<gray>kopanie: brak przerwy miedzy blokami (" + (tick - d.lastBreakTick) + " tick), licznik " + (int) buf + "/3");
            if (buf >= 3) {
                d.setBuffer(CheckType.FASTBREAK, 1);
                plugin.violations().flag(p, d, CheckType.FASTBREAK, "brak przerwy miedzy kopaniem blokow");
            }
        }
        d.breakBlock = e.getBlock().getLocation();
        d.breakStartTick = tick;
        d.breakSpeedStart = speed;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (skip(p)) return;
        PlayerData d = plugin.data(p);
        Block block = e.getBlock();
        int tick = Bukkit.getCurrentTick();

        if (ignored(block)) {
            plugin.debug(p, "<gray>kopanie: blok/swiat na liscie ignorowanych");
            return;
        }

        // ---- Nuker: niszczenie blokow, na ktore gracz nie patrzy / za daleko
        var nuker = plugin.settings().check(CheckType.NUKER);
        if (nuker.enabled) {
            Vector eye = p.getEyeLocation().toVector();
            BoundingBox box = BoundingBox.of(block).expand(0.4);
            double dist = eye.distance(box.getCenter());
            // obecny obrot + 2 poprzednie ticki (szybkie przesuwanie myszka przy instamine)
            boolean looking = box.contains(eye) || box.rayTrace(eye, p.getEyeLocation().getDirection(), 7) != null
                    || (d.curLookDir != null && box.rayTrace(eye, d.curLookDir, 7) != null)
                    || (d.prevLookDir != null && box.rayTrace(eye, d.prevLookDir, 7) != null);
            if (dist > 6.5 || !looking) {
                e.setCancelled(true);
                double buf = d.addBuffer(CheckType.NUKER, 1);
                if (buf >= 3) {
                    d.setBuffer(CheckType.NUKER, 1);
                    plugin.violations().flag(p, d, CheckType.NUKER,
                            dist > 6.5 ? String.format("niszczy blok z %.1f kratki", dist) : "niszczy blok nie patrzac na niego");
                }
                return;
            }
            d.addBuffer(CheckType.NUKER, -0.25);
        }

        // ---- FastBreak: blok zniszczony szybciej niz pozwala narzedzie/efekty
        var fast = plugin.settings().check(CheckType.FASTBREAK);
        if (!fast.enabled || p.getPing() > plugin.settings().maxPing) return;
        float speed = Math.max(block.getBreakSpeed(p), d.breakSpeedStart);
        d.lastBreakTick = tick;
        d.lastBreakSlow = speed < 1.0f;
        if (speed >= 1.0f || speed <= 0f) return; // natychmiastowe niszczenie
        if (d.breakBlock == null || !d.breakBlock.equals(block.getLocation())) return;
        int expected = (int) Math.ceil(1.0 / speed);
        int took = tick - d.breakStartTick;
        double ratio = fast.d("min-ratio", 0.85);
        plugin.debug(p, "<gray>kopanie: " + block.getType().name().toLowerCase() + " w <white>" + took
                + "</white> tickow (normalnie " + expected + ", minimum " + (int) Math.ceil(expected * ratio - 2) + ")");
        if (expected >= 4 && took + 2 < expected * ratio) {
            e.setCancelled(true);
            double buf = d.addBuffer(CheckType.FASTBREAK, 1);
            if (buf >= 2) {
                d.setBuffer(CheckType.FASTBREAK, 1);
                plugin.violations().flag(p, d, CheckType.FASTBREAK,
                        block.getType().name().toLowerCase() + " w " + took + " tickow (powinno " + expected + ")");
            }
        } else {
            d.addBuffer(CheckType.FASTBREAK, -0.5);
        }
        d.breakBlock = null;
    }

    /** GhostHand: otwieranie skrzynki, ktora jest za sciana. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        Player p = e.getPlayer();
        if (skip(p) || !plugin.settings().check(CheckType.GHOSTHAND).enabled) return;
        Block target = e.getClickedBlock();
        if (!(target.getState(false) instanceof Container) && !(target.getState(false) instanceof EnderChest)) return;

        Location eye = p.getEyeLocation();
        // probujemy linie do srodka i do 8 naroznikow - jesli wszystkie przechodza przez inny blok, to sciana
        BoundingBox box = BoundingBox.of(target).expand(-0.1);
        double[][] pts = {
                {box.getCenterX(), box.getCenterY(), box.getCenterZ()},
                {box.getMinX(), box.getMinY(), box.getMinZ()}, {box.getMaxX(), box.getMinY(), box.getMinZ()},
                {box.getMinX(), box.getMaxY(), box.getMinZ()}, {box.getMaxX(), box.getMaxY(), box.getMinZ()},
                {box.getMinX(), box.getMinY(), box.getMaxZ()}, {box.getMaxX(), box.getMinY(), box.getMaxZ()},
                {box.getMinX(), box.getMaxY(), box.getMaxZ()}, {box.getMaxX(), box.getMaxY(), box.getMaxZ()}};
        for (double[] pt : pts) {
            Vector to = new Vector(pt[0], pt[1], pt[2]).subtract(eye.toVector());
            double len = to.length();
            if (len < 0.01) return;
            RayTraceResult r = p.getWorld().rayTraceBlocks(eye, to.normalize(), len, FluidCollisionMode.NEVER, true);
            if (r == null || r.getHitBlock() == null || r.getHitBlock().equals(target)) return; // widac
        }
        e.setCancelled(true);
        PlayerData d = plugin.data(p);
        double buf = d.addBuffer(CheckType.GHOSTHAND, 1);
        if (buf >= 2) {
            d.setBuffer(CheckType.GHOSTHAND, 1);
            plugin.violations().flag(p, d, CheckType.GHOSTHAND, "otwiera " + target.getType().name().toLowerCase() + " przez sciane");
        }
    }
}
