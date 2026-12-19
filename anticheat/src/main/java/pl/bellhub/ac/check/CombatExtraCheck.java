package pl.bellhub.ac.check;

import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;

/**
 * Dodatkowe checki walki:
 *  - TriggerBot: cios zawsze dokladnie w ticku, w ktorym bron sie naladowala, choc celownik byl na celu wczesniej,
 *  - WeaponSwap (ShieldBreaker / MaceSwap): zmiana broni w tym samym ticku co cios i powrot zaraz po nim,
 *  - WallHit: cios w gracza, ktorego w ogole nie widac (caly zasloniety blokami).
 */
public final class CombatExtraCheck implements Listener {

    private final BellHubAC plugin;

    public CombatExtraCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    private boolean skip(Player p) {
        return p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR
                || p.hasPermission("bellhubac.bypass");
    }

    // ---------------- zapamietywanie machniec i zmian slotu
    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(PlayerAnimationEvent e) {
        if (e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        plugin.data(e.getPlayer()).lastSwingTick = Bukkit.getCurrentTick();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSlot(PlayerItemHeldEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.data(p);
        int tick = Bukkit.getCurrentTick();
        // powrot do poprzedniej broni zaraz po "zamiennym" ciosie
        if (d.swapHitTick > 0 && tick - d.swapHitTick <= 2 && e.getNewSlot() == d.swapFromSlot) {
            d.swapHitTick = -1000;
            var cs = plugin.settings().check(CheckType.WEAPONSWAP);
            if (tick - d.swapCountTick > 400) d.swapCount = 0;
            d.swapCountTick = tick;
            int n = ++d.swapCount;
            int need = (int) cs.d("swaps", 3);
            plugin.debug(p, "<red>[swap] zmiana broni + cios + powrot w " + (tick - d.slotTick + 0) + " tickach (licznik " + n + "/" + need + ")");
            if (n >= need) {
                d.swapCount = 0;
                d.swapBlockUntil = tick + (int) cs.d("block-ticks", 200);
                plugin.violations().flag(p, d, CheckType.WEAPONSWAP, "automatyczna zmiana broni do ciosu (" + d.swapWeapon + ")");
            }
        }
        d.prevSlot = e.getPreviousSlot();
        d.slotTick = tick;
    }

    // ---------------- cios
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity target)) return;
        if (skip(p)) return;
        PlayerData d = plugin.data(p);
        int tick = Bukkit.getCurrentTick();

        if (wallHit(p, d, target, tick)) e.setCancelled(true);
        if (weaponSwap(p, d, target, tick)) e.setCancelled(true);
        if (triggerBot(p, d, target, tick)) e.setCancelled(true);
    }

    // ---------------- WallHit
    private boolean wallHit(Player p, PlayerData d, LivingEntity target, int tick) {
        var cs = plugin.settings().check(CheckType.WALLHIT);
        if (!cs.enabled || p.getPing() > plugin.settings().maxPing) return false;
        Location eye = p.getEyeLocation();
        // obecna pozycja i 2 poprzednie (lag) - cel musi byc calkiem zasloniety we wszystkich
        java.util.List<BoundingBox> boxes = new java.util.ArrayList<>();
        boxes.add(target.getBoundingBox());
        if (target instanceof Player tp) {
            var h = plugin.data(tp).history;
            var it = h.descendingIterator();
            for (int i = 0; i < 4 && it.hasNext(); i++) {
                var s = it.next();
                if (i % 2 == 1) boxes.add(s.box());
            }
        }
        for (BoundingBox b : boxes) {
            if (!hidden(p, eye, b)) return false;
        }
        if (tick - d.wallTick > 200) d.wallCount = 0;
        d.wallTick = tick;
        int n = ++d.wallCount;
        int need = (int) cs.d("hits", 3);
        plugin.debug(p, "<red>[sciana] cios w cel calkiem zasloniety blokami - zablokowany (licznik " + n + "/" + need + ")");
        if (n >= need) {
            plugin.violations().flag(p, d, CheckType.WALLHIT, "bije przez sciane", n >= cs.d("blatant-hits", 6));
        }
        return cs.b("cancel-hits", true);
    }

    /** true = zaden z 9 punktow hitboxa (srodek + rogi) nie jest widoczny z oczu gracza. */
    private boolean hidden(Player p, Location eye, BoundingBox box) {
        BoundingBox b = box.clone().expand(-0.05);
        double[][] pts = {
                {b.getCenterX(), b.getCenterY(), b.getCenterZ()},
                {b.getMinX(), b.getMinY(), b.getMinZ()}, {b.getMaxX(), b.getMinY(), b.getMinZ()},
                {b.getMinX(), b.getMinY(), b.getMaxZ()}, {b.getMaxX(), b.getMinY(), b.getMaxZ()},
                {b.getMinX(), b.getMaxY(), b.getMinZ()}, {b.getMaxX(), b.getMaxY(), b.getMinZ()},
                {b.getMinX(), b.getMaxY(), b.getMaxZ()}, {b.getMaxX(), b.getMaxY(), b.getMaxZ()},
        };
        Vector from = eye.toVector();
        if (box.contains(from)) return false;
        for (double[] pt : pts) {
            Vector to = new Vector(pt[0], pt[1], pt[2]).subtract(from);
            double len = to.length();
            if (len < 0.01) return false;
            RayTraceResult r = p.getWorld().rayTraceBlocks(eye, to.normalize(), len, FluidCollisionMode.NEVER, true);
            if (r == null || r.getHitBlock() == null) return false;
            Material m = r.getHitBlock().getType();
            // przez szklo / liscie / kraty / plotki klient tez nie bije, ale nie chcemy falszywek na dziwnych blokach
            if (!m.isOccluding()) return false;
        }
        return true;
    }

    // ---------------- ShieldBreaker / MaceSwap
    private boolean weaponSwap(Player p, PlayerData d, LivingEntity target, int tick) {
        var cs = plugin.settings().check(CheckType.WEAPONSWAP);
        if (!cs.enabled) return false;
        ItemStack hand = p.getInventory().getItemInMainHand();
        String name = hand.getType().name();
        boolean axe = name.endsWith("_AXE");
        boolean mace = hand.getType() == Material.MACE;
        if (d.slotTick == tick && (axe || mace)) {
            // bron wyjeta w tym samym ticku co cios - sprawdzimy, czy zaraz wroci do poprzedniego slotu
            d.swapHitTick = tick;
            d.swapFromSlot = d.prevSlot;
            d.swapWeapon = mace ? "mace" : (target instanceof Player tp && tp.isBlocking() ? "siekiera na tarcze" : "siekiera");
            plugin.debug(p, "<yellow>[swap] " + d.swapWeapon + " wyjeta w ticku ciosu");
        }
        if (tick < d.swapBlockUntil && d.slotTick >= tick - 1 && (axe || mace)) {
            plugin.debug(p, "<red>[swap] cios zablokowany (wykryta automatyczna zmiana broni)");
            return true;
        }
        return false;
    }

    // ---------------- TriggerBot
    /** Wywolywane co tick - zapamietuje, od kiedy celownik jest na ostatnim celu. */
    public void tick(Player p, PlayerData d, int tick) {
        if (d.trigTarget == null || tick - d.trigTargetTick > 100) { d.trigOnSince = -1; return; }
        LivingEntity t = d.trigTarget.get();
        if (t == null || t.isDead() || t.getWorld() != p.getWorld()) { d.trigOnSince = -1; return; }
        Vector eye = p.getEyeLocation().toVector();
        BoundingBox box = t.getBoundingBox();
        boolean on = box.contains(eye) || box.rayTrace(eye, p.getLocation().getDirection(), 6) != null;
        if (on && d.trigOnSince < 0) d.trigOnSince = tick;
        if (!on) d.trigOnSince = -1;
    }

    private boolean triggerBot(Player p, PlayerData d, LivingEntity target, int tick) {
        var cs = plugin.settings().check(CheckType.TRIGGERBOT);
        boolean result = false;
        if (cs.enabled && d.trigTarget != null && d.trigTarget.get() == target && d.trigOnSince >= 0
                && p.getPing() <= plugin.settings().maxPing) {
            AttributeInstance speed = p.getAttribute(Attribute.ATTACK_SPEED);
            double cooldown = speed == null ? 12 : 20.0 / Math.max(0.1, speed.getValue());
            int ready = d.lastSwingTick + (int) Math.ceil(cooldown);
            // liczymy tylko ciosy, gdzie celownik byl na celu co najmniej 3 ticki przed naladowaniem broni
            // (wtedy czlowiek reaguje z opoznieniem, a trigger bot bije dokladnie w ticku naladowania)
            if (d.trigOnSince <= ready - (int) cs.d("aim-before-ticks", 5) && tick >= ready - 1) {
                int delay = tick - ready;
                d.trigDelays.addLast(delay);
                while (d.trigDelays.size() > (int) cs.d("samples", 20)) d.trigDelays.removeFirst();
                long perfect = d.trigDelays.stream().filter(x -> x >= -1 && x <= 1).count();
                plugin.debug(p, "<gray>[trigger] cios " + delay + " tick po naladowaniu broni (idealnych " + perfect + "/" + d.trigDelays.size() + ")");
                if (d.trigDelays.size() >= (int) cs.d("samples", 20) && perfect >= cs.d("perfect", 19)) {
                    d.trigDelays.clear();
                    d.trigBlockUntil = tick + (int) cs.d("block-ticks", 0);
                    plugin.violations().flag(p, d, CheckType.TRIGGERBOT, "ciosy zawsze idealnie w momencie naladowania");
                }
            }
        }
        if (tick < d.trigBlockUntil) {
            plugin.debug(p, "<red>[trigger] cios zablokowany (wykryty TriggerBot)");
            result = true;
        }
        d.trigTarget = new java.lang.ref.WeakReference<>(target);
        d.trigTargetTick = tick;
        return result;
    }
}
