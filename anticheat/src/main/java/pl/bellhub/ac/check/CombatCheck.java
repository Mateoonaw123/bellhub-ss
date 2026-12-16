package pl.bellhub.ac.check;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.ComplexEntityPart;
import org.bukkit.entity.ComplexLivingEntity;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.util.Collision;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Reach, Hitbox (bicie bez patrzenia) i Multi-aura. */
public final class CombatCheck implements Listener {

    private final BellHubAC plugin;

    public CombatCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        if (!(e.getDamager() instanceof Player attacker)) return;
        if (!(e.getEntity() instanceof LivingEntity victim)) return;
        if (attacker.getGameMode() == GameMode.CREATIVE || attacker.getGameMode() == GameMode.SPECTATOR) return;
        if (attacker.hasPermission("bellhubac.bypass")) return;

        PlayerData d = plugin.data(attacker);
        int tick = Bukkit.getCurrentTick();
        d.attackedInAir = true;

        checkMultiAura(attacker, d, victim, tick);

        if (victim instanceof ComplexLivingEntity || victim instanceof ComplexEntityPart) return; // smok
        if (attacker.isInsideVehicle() || victim.isInsideVehicle()) return;
        LivingEntity target = victim;

        Location eyeLoc = attacker.getEyeLocation();
        Vector eye = eyeLoc.toVector();
        List<BoundingBox> boxes = candidateBoxes(attacker, target);

        // ---------------- Reach
        double best = Double.MAX_VALUE;
        for (BoundingBox b : boxes) {
            best = Math.min(best, Collision.distance(eye.getX(), eye.getY(), eye.getZ(), b));
        }
        Settings reach = new Settings(plugin, CheckType.REACH);
        if (reach.enabled()) {
            double alertFrom = reach.d("max-distance", 3.1);
            double max = alertFrom + reach.d("leniency", 0.3);
            String info = String.format("%.2f kratki (ping %d)", best, attacker.getPing());
            if (best > max) {
                // wyraznie za daleko: liczy sie do bana
                double buf = d.addBuffer(CheckType.REACH, 1);
                if (reach.b("cancel-hits", true)) e.setCancelled(true);
                if (buf >= 2) {
                    plugin.violations().flag(attacker, d, CheckType.REACH, info);
                } else {
                    plugin.violations().alertOnly(attacker, d, CheckType.REACH, info);
                }
            } else if (best > alertFrom) {
                // troche ponad 3.1: tylko alert dla adminow, bez punktow (moze to byc lag)
                plugin.violations().alertOnly(attacker, d, CheckType.REACH, info + " - tylko ostrzezenie");
                d.addBuffer(CheckType.REACH, -0.1);
            } else {
                d.addBuffer(CheckType.REACH, -0.25);
            }
        }

        // ---------------- Hitbox
        Settings hitbox = new Settings(plugin, CheckType.HITBOX);
        if (hitbox.enabled() && best > 1.0) {
            double expand = hitbox.d("expand", 0.25);
            List<BoundingBox> expanded = new ArrayList<>(boxes.size());
            for (BoundingBox b : boxes) expanded.add(b.clone().expand(expand));
            if (!looksAt(eye, eyeLoc.getDirection(), expanded)) {
                // klient wysyla atak przed obrotem z tego samego ticka - sprawdzamy jeszcze 2 kolejne ticki
                d.pendingHitboxes.add(new PlayerData.PendingHitbox(eye, expanded, tick + 2, (target instanceof Player tp ? tp.getName() : "moba " + target.getType().name().toLowerCase())));
            } else {
                d.addBuffer(CheckType.HITBOX, -0.2);
            }
        }
    }

    /** Wywolywane co tick - konczy sprawdzanie odlozonych uderzen. */
    public void tick(Player p, PlayerData d, int tick) {
        if (d.pendingHitboxes.isEmpty()) return;
        Vector dir = p.getLocation().getDirection();
        Iterator<PlayerData.PendingHitbox> it = d.pendingHitboxes.iterator();
        while (it.hasNext()) {
            PlayerData.PendingHitbox ph = it.next();
            if (looksAt(ph.eye(), dir, ph.boxes())) {
                it.remove();
                d.addBuffer(CheckType.HITBOX, -0.2);
            } else if (tick >= ph.deadlineTick()) {
                it.remove();
                double buf = d.addBuffer(CheckType.HITBOX, 1);
                if (buf >= 3) {
                    plugin.violations().flag(p, d, CheckType.HITBOX, "uderzyl " + ph.victim() + " nie patrzac na niego");
                }
            }
        }
    }

    private void checkMultiAura(Player attacker, PlayerData d, LivingEntity victim, int tick) {
        Settings multi = new Settings(plugin, CheckType.MULTIAURA);
        Vector to = victim.getLocation().toVector().subtract(attacker.getLocation().toVector());
        double yaw = Math.toDegrees(Math.atan2(-to.getX(), to.getZ()));
        if (multi.enabled() && d.lastAttackTick == tick && d.lastAttackEntity != victim.getEntityId()) {
            double diff = Math.abs(((yaw - d.lastAttackYaw) % 360 + 540) % 360 - 180);
            if (diff > multi.d("min-angle", 70)) {
                plugin.violations().flag(attacker, d, CheckType.MULTIAURA,
                        String.format("2 cele w 1 ticku, kat %.0f°", diff));
            }
        }
        d.lastAttackTick = tick;
        d.lastAttackEntity = victim.getEntityId();
        d.lastAttackYaw = yaw;
    }

    /** Pozycje celu, ktore atakujacy mogl widziec przy swoim pingu. */
    private List<BoundingBox> candidateBoxes(Player attacker, LivingEntity target) {
        List<BoundingBox> list = new ArrayList<>();
        long now = System.currentTimeMillis();
        long window = attacker.getPing() + 250;
        Iterable<PlayerData.Snapshot> history = target instanceof Player tp
                ? plugin.data(tp).history : plugin.mobHistory(target.getEntityId());
        if (history != null) {
            for (PlayerData.Snapshot s : history) {
                if (now - s.timeMs() <= window) list.add(s.box());
            }
        }
        list.add(target.getBoundingBox());
        if (!(target instanceof Player) && history == null) {
            // brak historii (mob dopiero sie pojawil) - dajemy zapas na jego ruch
            list.add(target.getBoundingBox().expand(0.6, 0.3, 0.6));
        }
        return list;
    }

    private boolean looksAt(Vector eye, Vector dir, List<BoundingBox> boxes) {
        for (BoundingBox b : boxes) {
            if (b.contains(eye) || b.rayTrace(eye, dir, 7.0) != null) return true;
        }
        return false;
    }

    /** Male opakowanie na ustawienia jednego checku. */
    private record Settings(BellHubAC plugin, CheckType type) {
        boolean enabled() { return plugin.settings().check(type).enabled; }
        double d(String path, double def) { return plugin.settings().check(type).d(path, def); }
        boolean b(String path, boolean def) { return plugin.settings().check(type).b(path, def); }
    }
}
