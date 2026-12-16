package pl.bellhub.ac.check;

import io.papermc.paper.event.player.PlayerArmSwingEvent;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.RayTraceResult;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageAbortEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;

/** AutoClicker: za duzo CPS albo zbyt rowne odstepy miedzy klikami. */
public final class ClickCheck implements Listener {

    private static final int SAMPLE = 30;
    private final BellHubAC plugin;

    public ClickCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDig(BlockDamageEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        d.digging = true;
        d.lastDig = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDigAbort(BlockDamageAbortEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        d.digging = false;
        d.lastDig = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreak(BlockBreakEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        d.digging = false;
        d.lastDig = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() == Action.LEFT_CLICK_BLOCK) plugin.data(e.getPlayer()).lastDig = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(PlayerArmSwingEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        PlayerData sd = plugin.data(p);
        if (!sd.pendingSwings.isEmpty()) {
            sd.pendingSwings.remove(0);
            sd.addBuffer(CheckType.NOSWING, -0.5);
        }
        if (!plugin.settings().check(CheckType.AUTOCLICKER).enabled) return;
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return;

        PlayerData d = plugin.data(p);
        long now = System.currentTimeMillis();
        // kopanie blokow wysyla machniecie co tick - to nie klikanie
        if (d.digging || now - d.lastDig < 350 || lookingAtBlock(p)) {
            d.intervals.clear();
            d.lastClick = 0;
            return;
        }

        d.clicks.addLast(now);
        while (!d.clicks.isEmpty() && now - d.clicks.peekFirst() > 1000) d.clicks.removeFirst();
        int cps = d.clicks.size();

        if (d.lastClick != 0) {
            long gap = now - d.lastClick;
            if (gap > 400) d.intervals.clear();
            else d.intervals.add(gap);
        }
        d.lastClick = now;

        var cs = plugin.settings().check(CheckType.AUTOCLICKER);
        int maxCps = (int) cs.d("max-cps", 20);
        if (cps > maxCps && now - d.lastCpsFlag > 1000) {
            d.lastCpsFlag = now;
            double buf = d.addBuffer(CheckType.AUTOCLICKER, 1);
            if (buf >= 2) {
                plugin.violations().flag(p, d, CheckType.AUTOCLICKER, cps + " CPS (limit " + maxCps + ")", cps >= 30);
            }
        }

        if (d.intervals.size() >= SAMPLE) {
            double mean = 0;
            for (long v : d.intervals) mean += v;
            mean /= d.intervals.size();
            double var = 0;
            for (long v : d.intervals) var += (v - mean) * (v - mean);
            double dev = Math.sqrt(var / d.intervals.size());
            d.intervals.clear();

            if (mean < 100 && dev < cs.d("min-deviation-ms", 12)) {
                plugin.violations().flag(p, d, CheckType.AUTOCLICKER,
                        String.format("rowne klikanie: %.1f CPS, odchylenie %.1fms", 1000 / mean, dev));
            } else {
                d.addBuffer(CheckType.AUTOCLICKER, -0.5);
            }
        }
    }

    /** Tak jak klient: jesli celownik trafia najpierw w blok (a nie w gracza/moba), to jest kopanie. */
    private boolean lookingAtBlock(Player p) {
        RayTraceResult r = p.getWorld().rayTrace(p.getEyeLocation(), p.getEyeLocation().getDirection(), 4.5,
                FluidCollisionMode.NEVER, true, 0.0, e -> e != p && e instanceof LivingEntity);
        return r != null && r.getHitBlock() != null;
    }

    public int cps(PlayerData d) {
        long now = System.currentTimeMillis();
        int c = 0;
        for (long t : d.clicks) if (now - t <= 1000) c++;
        return c;
    }
}
