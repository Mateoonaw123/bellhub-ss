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
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.util.Collision;

/** Nuker i GhostHand (otwieranie skrzynek przez sciane). */
public final class WorldCheck implements Listener {

    private final BellHubAC plugin;

    public WorldCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    /** Bloki i swiaty z listy w configu (np. generatory) nie sa sprawdzane przez FastBreak i Nuker. */
    private boolean ignored(Block block) {
        var cs = plugin.settings().check(CheckType.NUKER);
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

    /**
     * Nuker / AutoMine. Uczciwy gracz (nawet z Efficiency 40 na generatorze) niszczy
     * najwyzej 1 blok na tick, ten na ktory patrzy, w zasiegu reki i nie za sciana.
     */
    /** Glebokosc zagniezdzenia - pluginy typu Treecapitator/VeinMiner wywoluja kolejne zdarzenia w srodku. */
    private final java.util.Map<java.util.UUID, Integer> depth = new java.util.HashMap<>();

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreakEnter(BlockBreakEvent e) {
        depth.merge(e.getPlayer().getUniqueId(), 1, Integer::sum);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreakExit(BlockBreakEvent e) {
        depth.computeIfPresent(e.getPlayer().getUniqueId(), (k, v) -> v <= 1 ? null : v - 1);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (skip(p)) return;
        if (depth.getOrDefault(p.getUniqueId(), 0) > 1) return; // blok niszczony przez inny plugin (np. scinanie drzewa)
        var nuker = plugin.settings().check(CheckType.NUKER);
        if (!nuker.enabled) return;
        PlayerData d = plugin.data(p);
        Block block = e.getBlock();
        int tick = Bukkit.getCurrentTick();
        if (ignored(block)) {
            plugin.debug(p, "<gray>kopanie: blok/swiat na liscie ignorowanych");
            return;
        }

        String reason = null;

        // 1) ile blokow w tym samym ticku (gra: 1, zapas na lag: 2)
        if (d.breakTick == tick) d.breaksThisTick++;
        else {
            d.breakTick = tick;
            d.breaksThisTick = 1;
        }
        int maxPerTick = (int) nuker.d("max-blocks-per-tick", 2);
        if (d.breaksThisTick > maxPerTick) reason = d.breaksThisTick + " bloki w jednym ticku";

        // 2) zasieg (gra: 4.5 kratki do bloku)
        Vector eye = p.getEyeLocation().toVector();
        BoundingBox exact = BoundingBox.of(block);
        double dist = Collision.distance(eye.getX(), eye.getY(), eye.getZ(), exact);
        double maxDist = nuker.d("max-distance", 5.3);
        if (reason == null && dist > maxDist) reason = String.format("blok z %.1f kratki", dist);

        // 3) patrzenie na blok (obecny obrot + 2 poprzednie ticki)
        if (reason == null) {
            BoundingBox box = exact.clone().expand(0.4);
            boolean looking = box.contains(eye) || box.rayTrace(eye, p.getEyeLocation().getDirection(), 7) != null
                    || (d.curLookDir != null && box.rayTrace(eye, d.curLookDir, 7) != null)
                    || (d.prevLookDir != null && box.rayTrace(eye, d.prevLookDir, 7) != null);
            if (!looking) reason = "blok, na ktory nie patrzy";
        }

        // 4) blok schowany za innymi blokami
        if (reason == null && hidden(p, block)) reason = "blok za sciana";

        plugin.debug(p, String.format("<gray>kopanie: %s z %.1f kratki - %s", block.getType().name().toLowerCase(), dist,
                reason == null ? "<green>ok" : "<red>" + reason));
        if (reason != null) {
            e.setCancelled(true); // blok zostaje
            double buf = d.addBuffer(CheckType.NUKER, 1);
            if (buf >= 3) {
                d.setBuffer(CheckType.NUKER, 1);
                plugin.violations().flag(p, d, CheckType.NUKER, "niszczy " + reason, d.breaksThisTick >= 4 || dist >= 7.0);
            }
        } else {
            d.addBuffer(CheckType.NUKER, -0.1);
        }
    }

    /** Czy z oczu gracza nie widac zadnego punktu bloku (srodek + 8 naroznikow). */
    private boolean hidden(Player p, Block target) {
        Location eye = p.getEyeLocation();
        BoundingBox box = BoundingBox.of(target).expand(-0.05);
        double[][] pts = {
                {box.getCenterX(), box.getCenterY(), box.getCenterZ()},
                {box.getMinX(), box.getMinY(), box.getMinZ()}, {box.getMaxX(), box.getMinY(), box.getMinZ()},
                {box.getMinX(), box.getMaxY(), box.getMinZ()}, {box.getMaxX(), box.getMaxY(), box.getMinZ()},
                {box.getMinX(), box.getMinY(), box.getMaxZ()}, {box.getMaxX(), box.getMinY(), box.getMaxZ()},
                {box.getMinX(), box.getMaxY(), box.getMaxZ()}, {box.getMaxX(), box.getMaxY(), box.getMaxZ()}};
        for (double[] pt : pts) {
            Vector to = new Vector(pt[0], pt[1], pt[2]).subtract(eye.toVector());
            double len = to.length();
            if (len < 0.01) return false;
            RayTraceResult r = p.getWorld().rayTraceBlocks(eye, to.normalize(), len, FluidCollisionMode.NEVER, true);
            if (r == null || r.getHitBlock() == null || r.getHitBlock().equals(target)) return false;
        }
        return true;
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
