package pl.bellhub.ac.check;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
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
        if (attacker.getGameMode() == GameMode.CREATIVE || attacker.getGameMode() == GameMode.SPECTATOR) {
            debug(attacker, "<gray>pominiety: jestes w kreatywie");
            return;
        }
        if (attacker.hasPermission("bellhubac.bypass")) {
            debug(attacker, "<gray>pominiety: masz bellhubac.bypass");
            return;
        }

        PlayerData d = plugin.data(attacker);
        int tick = Bukkit.getCurrentTick();
        d.attackedInAir = true;

        if (checkMultiAura(attacker, d, victim, tick)) e.setCancelled(true);
        if (plugin.elytraCheck() != null && plugin.elytraCheck().onGlideAttack(attacker, d, victim, tick)) e.setCancelled(true);
        if (plugin.aimCheck() != null && plugin.aimCheck().onAttack(attacker, d, victim, tick)) e.setCancelled(true);

        // ---------------- Criticals: cios krytyczny bez prawdziwego skoku (pakietowe krytyki)
        var crit = plugin.settings().check(CheckType.CRITICALS);
        if (crit.enabled && e.isCritical() && d.ticksOffGround < 3 && !attacker.isClimbing()
                && !attacker.isInWater() && tick >= d.specialUntil && !attacker.isInsideVehicle()) {
            double buf = d.addBuffer(CheckType.CRITICALS, 1);
            if (buf >= 3) {
                d.setBuffer(CheckType.CRITICALS, 1);
                plugin.violations().flag(attacker, d, CheckType.CRITICALS, "krytyk bez skoku");
            }
        } else if (e.isCritical()) {
            d.addBuffer(CheckType.CRITICALS, -0.5);
        }
        if (plugin.settings().check(CheckType.NOSWING).enabled) d.pendingSwings.add(tick + 3 + attacker.getPing() / 100);

        if (!(victim instanceof Player)) {
            String why = skipReason(victim);
            if (why != null) {
                debug(attacker, "<gray>pominiety mob: " + why);
                return;
            }
        }
        if (attacker.isInsideVehicle() || victim.isInsideVehicle()) {
            debug(attacker, "<gray>pominiety: pojazd");
            return;
        }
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
                    plugin.violations().flag(attacker, d, CheckType.REACH, info, best >= reach.d("blatant-distance", 4.0));
                } else {
                    plugin.violations().alertOnly(attacker, d, CheckType.REACH, info);
                }
            } else if (best > alertFrom) {
                // troche ponad 3.1: tylko alert dla adminow, bez punktow (moze to byc lag)
                // cios sie nie liczy, ale bez punktow do bana
                if (reach.b("cancel-hits", true)) e.setCancelled(true);
                plugin.violations().alertOnly(attacker, d, CheckType.REACH, info + " - tylko ostrzezenie, cios zablokowany");
                d.addBuffer(CheckType.REACH, -0.1);
            } else {
                d.addBuffer(CheckType.REACH, -0.25);
            }
        }

        // ---------------- Hitbox
        Settings hitbox = new Settings(plugin, CheckType.HITBOX);
        if (hitbox.enabled() && best > 1.0) {
            boolean isPlayer = target instanceof Player;
            // przy graczach: tylko pozycje z chwili, ktora atakujacy widzial (ping), i maly zapas
            double expand = isPlayer ? hitbox.d("expand-players", 0.1) : hitbox.d("expand", 0.25);
            List<BoundingBox> base = isPlayer ? playerHitboxBoxes(attacker, (Player) target) : boxes;
            List<BoundingBox> expanded = new ArrayList<>(base.size());
            for (BoundingBox b : base) expanded.add(b.clone().expand(expand));
            boolean look = looksAt(eye, eyeLoc.getDirection(), expanded);
            debug(attacker, String.format("<gray>cios: dystans <white>%.2f</white>, pozycji celu %d, zapas %.2f, celownik na celu: %s",
                    best, base.size(), expand, look ? "<green>tak" : "<red>NIE (sprawdzam jeszcze 2 ticki)"));
            if (!look && hitbox.b("cancel-hits", true)
                    && d.curLookDir != null && !looksAt(eye, d.curLookDir, expanded)
                    && (d.prevLookDir == null || !looksAt(eye, d.prevLookDir, expanded))) {
                // ani obecny, ani poprzedni obrot nie celuje w cel -> cios sie nie liczy
                e.setCancelled(true);
                debug(attacker, "<red>cios zablokowany (obok hitboxa)");
            }
            if (!look) {
                // klient wysyla atak przed obrotem z tego samego ticka - sprawdzamy jeszcze 2 kolejne ticki
                d.pendingHitboxes.add(new PlayerData.PendingHitbox(eye, expanded, tick + 2, (target instanceof Player tp ? tp.getName() : "moba " + target.getType().name().toLowerCase())));
            } else {
                d.addBuffer(CheckType.HITBOX, -0.2);
            }
        }
    }

    /** Wywolywane co tick - konczy sprawdzanie odlozonych uderzen. */
    public void tick(Player p, PlayerData d, int tick) {
        d.prevLookDir = d.curLookDir;
        d.curLookDir = p.getLocation().getDirection();
        if (!d.pendingSwings.isEmpty() && d.pendingSwings.get(0) <= tick) {
            d.pendingSwings.remove(0);
            double buf = d.addBuffer(CheckType.NOSWING, 1);
            if (buf >= 4) {
                d.setBuffer(CheckType.NOSWING, 1);
                plugin.violations().flag(p, d, CheckType.NOSWING, "bije bez machania reka");
            }
        }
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
                debug(p, "<red>cios obok celu</red> <gray>(licznik " + (int) buf + "/4)");
                if (buf >= 4) {
                    d.setBuffer(CheckType.HITBOX, 2);
                    plugin.violations().flag(p, d, CheckType.HITBOX, "uderzyl " + ph.victim() + " nie patrzac na niego");
                }
            }
        }
    }

    private boolean checkMultiAura(Player attacker, PlayerData d, LivingEntity victim, int tick) {
        boolean bad = false;
        Settings multi = new Settings(plugin, CheckType.MULTIAURA);
        Vector to = victim.getLocation().toVector().subtract(attacker.getLocation().toVector());
        double yaw = Math.toDegrees(Math.atan2(-to.getX(), to.getZ()));
        if (multi.enabled() && d.lastAttackTick == tick && d.lastAttackEntity != victim.getEntityId()) {
            double diff = Math.abs(((yaw - d.lastAttackYaw) % 360 + 540) % 360 - 180);
            if (diff > multi.d("min-angle", 70)) {
                // po lagu kilka ciosow potrafi dojsc w jednym ticku - liczymy dopiero powtorki
                double buf = d.addBuffer(CheckType.MULTIAURA, 1);
                bad = buf >= 2;
                if (buf >= 3) {
                    d.setBuffer(CheckType.MULTIAURA, 1);
                    plugin.violations().flag(attacker, d, CheckType.MULTIAURA,
                            String.format("2 cele w 1 ticku, kat %.0f°", diff), diff > 150);
                }
            }
        }
        d.lastAttackTick = tick;
        d.lastAttackEntity = victim.getEntityId();
        d.lastAttackYaw = yaw;
        return bad;
    }

    /**
     * Moby z nietypowym hitboxem pomijamy, zeby nie bylo falszywek:
     * smok, moby z listy w configu, moby z innych pluginow (MythicMobs, ModelEngine itp. -
     * maja wlasne dane albo nazwe), niewidzialne, z pasazerami i powiekszone/pomniejszone.
     */
    private String skipReason(LivingEntity mob) {
        var cs = plugin.settings().check(CheckType.HITBOX);
        if (!cs.b("check-mobs", true)) return "check-mobs: false";
        if (mob instanceof ComplexLivingEntity || mob instanceof ComplexEntityPart) return "smok";
        if (cs.section != null && cs.section.getStringList("ignored-mobs").stream()
                .anyMatch(n -> n.equalsIgnoreCase(mob.getType().name()))) return "na liscie ignored-mobs";
        if (mob.isInvisible()) return "niewidzialny (custom model)";
        if (mob.customName() != null) return "ma wlasna nazwe (boss / mob z pluginu)";
        if (!mob.getPassengers().isEmpty()) return "ma pasazera";
        AttributeInstance scale = mob.getAttribute(Attribute.SCALE);
        if (scale != null && Math.abs(scale.getValue() - 1.0) > 1.0E-3) return "zmieniony rozmiar";
        return null;
    }

    /** /ac debug - admin widzi analize kazdego swojego uderzenia. */
    private void debug(Player p, String msg) {
        plugin.debug(p, msg);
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

    /**
     * Do hitboxa gracza bierzemy tylko pozycje z okna wokol chwili, ktora atakujacy widzial
     * na ekranie (teraz - ping - ok. 100 ms interpolacji klienta). Szerokie okno z reacha
     * robilo z biegajacego gracza "szeroka sciane" i powiekszony hitbox przechodzil.
     */
    private List<BoundingBox> playerHitboxBoxes(Player attacker, Player target) {
        List<BoundingBox> list = new ArrayList<>();
        long now = System.currentTimeMillis();
        long seen = now - attacker.getPing() - 100;
        long from = seen - 150, to = seen + 150;
        BoundingBox closest = null;
        long closestDiff = Long.MAX_VALUE;
        for (PlayerData.Snapshot s : plugin.data(target).history) {
            if (s.timeMs() >= from && s.timeMs() <= to) list.add(s.box());
            long diff = Math.abs(s.timeMs() - seen);
            if (diff < closestDiff) { closestDiff = diff; closest = s.box(); }
        }
        if (list.isEmpty()) {
            if (closest != null) list.add(closest);
            list.add(target.getBoundingBox());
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
