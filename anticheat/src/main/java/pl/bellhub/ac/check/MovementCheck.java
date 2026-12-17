package pl.bellhub.ac.check;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.util.Collision;
import pl.bellhub.ac.util.Physics;

/**
 * Speed, Fly, NoFall i AntiKB.
 * Pozycje probkujemy raz na tick serwera i patrzymy na dluzsze okna czasu,
 * dzieki czemu skoki pingu / zgubione pakiety nie daja falszywych alertow.
 */
public final class MovementCheck implements Listener {

    private static final double VANILLA_GRAVITY = 0.08;
    private static final double VANILLA_JUMP = 0.42;
    private static final int WINDOW = 20;

    private final BellHubAC plugin;

    public MovementCheck(BellHubAC plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ zdarzenia

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTeleport(PlayerTeleportEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        d.timerBalance = 0;
        // korekta serwera ("moved too quickly/wrongly") - nie zwalnia z checkow, tylko nie liczymy tego skoku
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.UNKNOWN && e.getTo() != null
                && e.getFrom().getWorld() == e.getTo().getWorld() && e.getFrom().distanceSquared(e.getTo()) < 64) {
            d.lastLoc = e.getTo().clone();
            return;
        }
        d.exemptUntil = Bukkit.getCurrentTick() + 10 + e.getPlayer().getPing() / 50;
        d.lastLoc = null;
        if (e.getTo() != null) d.lastGroundLoc = e.getTo().clone();
    }

    /**
     * Timer: klient wysyla wiecej tickow ruchu niz 20 na sekunde.
     * Liczymy "balans" czasu: kazdy pakiet ruchu to 50 ms gry, porownane z prawdziwym czasem.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.data(p);
        long now = System.nanoTime();
        if (d.lastMovePacket == 0) {
            d.lastMovePacket = now;
            return;
        }
        double elapsed = (now - d.lastMovePacket) / 1_000_000.0;
        d.lastMovePacket = now;
        var cs = plugin.settings().check(CheckType.TIMER);
        int tick = Bukkit.getCurrentTick();
        if (!cs.enabled || p.getGameMode() == GameMode.SPECTATOR || p.isInsideVehicle()
                || tick < d.exemptUntil || Bukkit.getTPS()[0] < plugin.settings().minTps) {
            d.timerBalance = 0;
            return;
        }
        d.timerBalance += 50.0 - elapsed;
        if (d.timerBalance < -1000) d.timerBalance = -1000; // zapas po lagu / staniu w miejscu
        double max = cs.d("max-ahead-ms", 300);
        if (d.timerBalance > max) {
            d.timerBalance = 0;
            long nowMs = System.currentTimeMillis();
            // dwa wykrycia w 1.5 s = gra wyraznie przyspieszona (Timer x1.2 i wiecej)
            boolean blatant = nowMs - d.lastTimerFlag < 1500;
            d.lastTimerFlag = nowMs;
            plugin.violations().flag(p, d, CheckType.TIMER, "gra szybciej niz 20 tickow/s", blatant);
            if (cs.b("setback", true)) setback(p, d, CheckType.TIMER, "timer");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        d.exemptUntil = Bukkit.getCurrentTick() + 40;
        d.lastLoc = null;
        d.lastGroundLoc = e.getRespawnLocation().clone();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        d.exemptUntil = Bukkit.getCurrentTick() + 40;
        d.lastLoc = null;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onGamemode(PlayerGameModeChangeEvent e) {
        plugin.data(e.getPlayer()).exemptUntil = Bukkit.getCurrentTick() + 40;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onToggleFlight(PlayerToggleFlightEvent e) {
        plugin.data(e.getPlayer()).exemptUntil = Bukkit.getCurrentTick() + 40;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onVehicleExit(VehicleExitEvent e) {
        if (e.getExited() instanceof Player p) plugin.data(p).vehicleUntil = Bukkit.getCurrentTick() + 40;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVelocity(PlayerVelocityEvent e) {
        Player p = e.getPlayer();
        PlayerData d = plugin.data(p);
        Vector v = e.getVelocity();
        exemptForVelocity(p, d, v);

        double horizontal = Math.hypot(v.getX(), v.getZ());
        if (horizontal >= 0.2 && horizontal < 4.0) {
            d.pendingVelocity = v.clone();
            d.velocityBest = Double.NEGATIVE_INFINITY;
            d.velocityEndTick = Bukkit.getCurrentTick() + p.getPing() / 50 + 6;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKnockback(EntityKnockbackEvent e) {
        if (e.getEntity() instanceof Player p) {
            exemptForVelocity(p, plugin.data(p), e.getKnockback());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        PlayerData d = plugin.data(p);
        d.lastDamagedTick = Bukkit.getCurrentTick();
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL) d.fallDamaged = true;
        if (e.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION) {
            d.velocityExemptUntil = Math.max(d.velocityExemptUntil, Bukkit.getCurrentTick() + 60);
        }
    }

    private void exemptForVelocity(Player p, PlayerData d, Vector v) {
        int ticks = p.getPing() / 50 + 10;
        if (v.getY() > 0) ticks += Physics.riseTicks(v.getY(), VANILLA_GRAVITY) * 2;
        ticks += (int) Math.min(60, Math.hypot(v.getX(), v.getZ()) * 20);
        d.velocityExemptUntil = Math.max(d.velocityExemptUntil, Bukkit.getCurrentTick() + ticks);
    }

    // ------------------------------------------------------------------ co tick

    public void tick(Player p, PlayerData d, int tick, boolean lagging) {
        Location now = p.getLocation();
        Location prev = d.lastLoc;
        d.lastLoc = now.clone();
        if (prev == null || prev.getWorld() != now.getWorld()) {
            d.resetMovement();
            return;
        }

        double dx = now.getX() - prev.getX();
        double dy = now.getY() - prev.getY();
        double dz = now.getZ() - prev.getZ();
        double horizontal = Math.hypot(dx, dz);
        boolean positionChanged = dx != 0 || dy != 0 || dz != 0;
        boolean rotationChanged = now.getYaw() != prev.getYaw() || now.getPitch() != prev.getPitch();

        BoundingBox box = p.getBoundingBox();

        // stany, ktore zmieniaja normalna fizyke
        if (p.isInsideVehicle()) d.vehicleUntil = tick + 40;
        if (p.isGliding() || p.isRiptiding()) d.glideUntil = tick + 60;
        boolean onEntity = Collision.nearStandableEntity(p);
        if (onEntity || p.isClimbing() || p.isInWater() || p.isInLava() || p.isInPowderedSnow() || p.isSwimming()
                || Collision.nearSpecial(p.getWorld(), box.clone().expand(0.4, 0.6, 0.4))) {
            d.specialUntil = tick + 15;
        }
        if (Collision.onIce(p.getWorld(), box)) d.iceUntil = tick + 50;
        BoundingBox head = new BoundingBox(box.getMinX(), box.getMaxY(), box.getMinZ(),
                box.getMaxX(), box.getMaxY() + 0.6, box.getMaxZ());
        if (Collision.collides(p.getWorld(), head)) d.ceilingUntil = tick + 30;

        boolean exempt = isExempt(p, d, tick, lagging);
        boolean ground = onEntity || Collision.onGround(p.getWorld(), box);
        d.ticksOffGround = ground ? 0 : d.ticksOffGround + 1;
        checkWaterSpeed(p, d, tick, horizontal, exempt);

        // ---------------- AntiKB
        checkVelocity(p, d, tick, dx, dz, box, exempt);

        if (exempt) {
            d.lastDx = 0;
            d.lastDz = 0;
            d.horizontal.clear();
            d.resetAir(now.getY());
            d.pendingFall = 0;
            if (ground) { d.lastGroundLoc = now.clone(); d.lastGroundTick = tick; }
            return;
        }

        // ---------------- Speed
        checkSpeed(p, d, tick, horizontal, positionChanged);
        checkStrafe(p, d, tick, dx, dz, box);

        // ---------------- Step: wejscie na wysoki blok bez skoku (z ziemi na ziemie)
        if (ground && d.wasGround && dy > 1.05 && tick >= d.specialUntil && tick >= d.velocityExemptUntil
                && plugin.settings().check(CheckType.STEP).enabled) {
            double buf = d.addBuffer(CheckType.STEP, 1);
            if (buf >= 2) {
                d.setBuffer(CheckType.STEP, 1);
                plugin.violations().flag(p, d, CheckType.STEP, String.format("wszedl %.2f kratki w gore bez skoku", dy));
                setback(p, d, CheckType.STEP, "step");
            }
        }
        d.wasGround = ground;

        // ---------------- WaterWalk / Jesus: chodzenie po wodzie
        checkWaterWalk(p, d, now, box, ground, horizontal);

        // ---------------- Fly + NoFall
        if (ground) {
            if (d.airTicks > 0) onLanding(p, d, tick, now);
            d.resetAir(now.getY());
            d.lastGroundLoc = now.clone();
            d.lastGroundTick = tick;
        } else if (tick < d.specialUntil || tick < d.velocityExemptUntil) {
            d.resetAir(now.getY());
        } else {
            checkAir(p, d, tick, now, dy, horizontal, positionChanged, rotationChanged);
        }

        checkPendingFall(p, d, tick);
    }

    /**
     * Strafe: w powietrzu gra pozwala tylko lekko skrecac (ok. 0.026 kratki/tick przyspieszenia).
     * Cheat obraca caly ped w miejscu - kierunek ruchu skacze o duzy kat z ticka na tick.
     */
    private void checkStrafe(Player p, PlayerData d, int tick, double dx, double dz, BoundingBox box) {
        double pdx = d.lastDx, pdz = d.lastDz;
        boolean moved = dx != 0 || dz != 0;
        if (moved) {
            d.lastDx = dx;
            d.lastDz = dz;
        }
        var cs = plugin.settings().check(CheckType.STRAFE);
        if (!cs.enabled || !moved || d.ticksOffGround < 3 || tick < d.velocityExemptUntil || tick < d.specialUntil) return;
        double v = Math.hypot(dx, dz), pv = Math.hypot(pdx, pdz);
        if (v < 0.15 || pv < 0.15) return;
        // przy scianie ped sie legalnie odbija/slizga
        if (Collision.collides(p.getWorld(), box.clone().expand(0.15, -0.05, 0.15))) return;
        double cos = (dx * pdx + dz * pdz) / (v * pv);
        double angle = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos))));
        AttributeInstance attr = p.getAttribute(Attribute.MOVEMENT_SPEED);
        double factor = Math.max(1.0, (attr == null ? 0.1 : attr.getValue()) / 0.13);
        // legalny maksymalny skret pedu w powietrzu w jednym ticku (z duzym zapasem)
        double maxAngle = Math.max(cs.d("min-angle", 20), Math.toDegrees(Math.asin(Math.min(1, 0.06 * factor / Math.min(v, pv)))) * 2);
        if (angle > maxAngle) {
            double buf = d.addBuffer(CheckType.STRAFE, 1);
            plugin.debug(p, String.format("<gray>strafe: skret pedu w powietrzu <red>%.0f°</red> (max %.0f°), licznik %d/6", angle, maxAngle, (int) buf));
            if (buf >= 6) {
                d.setBuffer(CheckType.STRAFE, 1);
                plugin.violations().flag(p, d, CheckType.STRAFE, String.format("skret w powietrzu o %.0f°", angle), angle > 100);
                setback(p, d, CheckType.STRAFE, String.format("strafe %.0f°", angle));
            }
        } else {
            d.addBuffer(CheckType.STRAFE, -0.1);
        }
    }

    /** WaterSpeed: plywanie szybciej niz pozwala gra. */
    private void checkWaterSpeed(Player p, PlayerData d, int tick, double horizontal, boolean exempt) {
        var cs = plugin.settings().check(CheckType.WATERSPEED);
        ItemStack boots = p.getInventory().getBoots();
        boolean allowed = cs.enabled && !exempt && p.isInWater() && tick >= d.velocityExemptUntil
                && !p.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE)
                && (boots == null || !boots.containsEnchantment(Enchantment.DEPTH_STRIDER));
        if (!allowed) {
            d.waterHorizontal.clear();
            return;
        }
        d.waterHorizontal.addLast(horizontal);
        while (d.waterHorizontal.size() > WINDOW) d.waterHorizontal.removeFirst();
        if (d.waterHorizontal.size() < WINDOW) return;
        double sum = 0;
        for (double h : d.waterHorizontal) sum += h;
        AttributeInstance attr = p.getAttribute(Attribute.MOVEMENT_SPEED);
        double speed = attr == null ? 0.1 : attr.getValue();
        if (p.isSprinting()) speed /= 1.3;
        double limit = cs.d("max-speed", 7.0) * Math.max(1.0, speed / 0.1);
        if (sum > limit) {
            d.waterHorizontal.clear();
            plugin.violations().flag(p, d, CheckType.WATERSPEED, String.format("%.1f kratki/s w wodzie (max %.1f)", sum, limit));
            setback(p, d, CheckType.WATERSPEED, "waterspeed");
        }
    }

    private void checkWaterWalk(Player p, PlayerData d, Location now, BoundingBox box, boolean ground, double horizontal) {
        if (!plugin.settings().check(CheckType.WATERWALK).enabled || ground || p.isInWater() || p.isSwimming()
                || Collision.nearStandableEntity(p)) {
            d.waterWalkTicks = 0;
            return;
        }
        org.bukkit.block.Block below = now.clone().subtract(0, 0.1, 0).getBlock();
        org.bukkit.block.Block feet = now.getBlock();
        boolean onWater = (below.getType() == Material.WATER || below.getType() == Material.LAVA)
                && feet.getType().isAir() && now.getY() - Math.floor(now.getY()) < 0.15;
        if (onWater && horizontal > 0.05) {
            if (++d.waterWalkTicks > 20) {
                d.waterWalkTicks = 0;
                plugin.violations().flag(p, d, CheckType.WATERWALK, "chodzi po " + (below.getType() == Material.LAVA ? "lawie" : "wodzie"));
                setback(p, d, CheckType.WATERWALK, "waterwalk");
            }
        } else if (!onWater) {
            d.waterWalkTicks = 0;
        }
    }

    private boolean isExempt(Player p, PlayerData d, int tick, boolean lagging) {
        GameMode gm = p.getGameMode();
        if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) return true;
        if (p.getAllowFlight() || p.isFlying()) return true;
        if (p.isDead() || p.isSleeping() || p.hasPermission("bellhubac.bypass")) return true;
        if (lagging || p.getPing() > plugin.settings().maxPing) return true;
        if (tick < d.exemptUntil || tick < d.vehicleUntil || tick < d.glideUntil) return true;
        if (p.hasPotionEffect(PotionEffectType.LEVITATION) || p.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return true;
        if (!p.getLocation().getChunk().isLoaded()) return true;
        AttributeInstance gravity = p.getAttribute(Attribute.GRAVITY);
        return gravity != null && Math.abs(gravity.getValue() - VANILLA_GRAVITY) > 1.0E-4;
    }

    // ------------------------------------------------------------------ Speed

    private void checkSpeed(Player p, PlayerData d, int tick, double horizontal, boolean positionChanged) {
        if (!plugin.settings().check(CheckType.SPEED).enabled) return;
        if (tick < d.velocityExemptUntil || tick - d.lastDamagedTick < 20 || p.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE)) {
            d.horizontal.clear();
            return;
        }
        d.horizontal.addLast(horizontal);
        while (d.horizontal.size() > WINDOW) d.horizontal.removeFirst();
        if (d.horizontal.size() < WINDOW) return;

        double sum = 0;
        for (double h : d.horizontal) sum += h;

        AttributeInstance attr = p.getAttribute(Attribute.MOVEMENT_SPEED);
        double speed = attr == null ? 0.1 : attr.getValue();
        if (p.isSprinting()) speed /= 1.3;
        speed = Math.max(speed, 0.1);

        double limit = 8.0 * (speed / 0.1) * plugin.settings().check(CheckType.SPEED).d("multiplier", 1.0) + 0.6;
        if (tick < d.iceUntil) limit *= 2.8;
        if (tick < d.ceilingUntil) limit *= 1.5;
        if (tick < d.specialUntil) limit *= 1.4;
        ItemStack boots = p.getInventory().getBoots();
        if (boots != null && boots.containsEnchantment(Enchantment.SOUL_SPEED)) limit *= 1.6;

        if (tick % 20 == 0) plugin.debug(p, String.format("<gray>predkosc: <white>%.1f</white> kratki/s (limit %.1f)", sum, limit));
        if (sum > limit) {
            double buf = d.addBuffer(CheckType.SPEED, 1);
            plugin.debug(p, String.format("<yellow>[ruch] speed ponad limit: %.1f/%.1f (licznik %d/4)", sum, limit, (int) buf));
            if (buf >= 4) {
                d.setBuffer(CheckType.SPEED, 0);
                d.horizontal.clear();
                plugin.violations().flag(p, d, CheckType.SPEED,
                        String.format("%.1f/%.1f bloku/s", sum, limit), sum > limit * 1.6);
                // cofamy tylko przy wyraznym speedzie, nie przy granicznych wartosciach (lag, efekty z pluginow)
                if (sum > limit * 1.15) setback(p, d, CheckType.SPEED, String.format("speed %.1f/%.1f", sum, limit));
            }
        } else {
            d.addBuffer(CheckType.SPEED, -0.05);
        }
    }

    // ------------------------------------------------------------------ Fly

    private void checkAir(Player p, PlayerData d, int tick, Location now, double dy, double horizontal,
                          boolean positionChanged, boolean rotationChanged) {
        if (!plugin.settings().check(CheckType.FLY).enabled) return;

        d.airTicks++;
        d.airMaxY = Math.max(d.airMaxY, now.getY());
        d.airYs.addLast(now.getY());
        while (d.airYs.size() > WINDOW + 1) d.airYs.removeFirst();

        double jumpVelocity = jumpVelocity(p);
        double[] lim = Physics.limits(jumpVelocity, VANILLA_GRAVITY, WINDOW);
        String reason = null;
        boolean blatant = false;

        // 1) za wysoki skok
        double maxHeight = lim[0] + 0.2;
        if (now.getY() - d.airStartY > maxHeight) {
            blatant = now.getY() - d.airStartY > maxHeight + 2.0;
            reason = String.format("wysokosc %.2f > %.2f", now.getY() - d.airStartY, maxHeight);
        }

        // 2) za dlugie wznoszenie sie
        if (dy > 1.0E-4) d.risingTicks++;
        else if (dy < -1.0E-4) d.risingTicks = 0;
        int maxRise = (int) lim[1] + 3;
        if (reason == null && d.risingTicks > maxRise) {
            reason = "wznoszenie " + d.risingTicks + " tickow";
        }

        // 3) za wolne spadanie / wiszenie w powietrzu (glide, hover)
        if (reason == null && d.airYs.size() == WINDOW + 1 && d.airTicks >= WINDOW + 2) {
            double gain = d.airYs.peekLast() - d.airYs.peekFirst();
            double legit = lim[2] + 3.0;
            if (gain > legit) {
                reason = String.format("szybowanie %.2f > %.2f", gain, legit);
                blatant = gain > -0.5; // przez sekunde w powietrzu prawie nie spada = latanie
            }
        }

        // 4) stoi w powietrzu, ale sie rozglada (czyli pakiety dochodza)
        if (!positionChanged && rotationChanged) d.hoverTicks++;
        else if (positionChanged) d.hoverTicks = 0;
        // blok tuz pod stopami (krawedz, plotek, murek, glowa itp.) - to nie jest wiszenie w powietrzu
        BoundingBox below = p.getBoundingBox().clone().expand(0.3, 0, 0.3).shift(0, -0.6, 0);
        boolean nearBlock = Collision.collides(p.getWorld(), below);
        if (nearBlock) d.hoverTicks = 0;
        if (reason == null && d.hoverTicks > 12) {
            reason = "wisi w powietrzu";
            blatant = true;
        }

        if (reason != null && tick - d.lastDamagedTick < 20) reason = null; // trafienie / odrzut z pluginu
        if (reason != null) {
            double buf = d.addBuffer(CheckType.FLY, 1);
            plugin.debug(p, "<yellow>[ruch] fly: " + reason + " (licznik " + (int) buf + "/3)");
            if (buf >= 3) {
                d.setBuffer(CheckType.FLY, 0);
                plugin.violations().flag(p, d, CheckType.FLY, reason, blatant);
                setback(p, d, CheckType.FLY, "fly: " + reason);
            }
            d.resetAir(now.getY());
        } else if (d.airTicks % 20 == 0) {
            d.addBuffer(CheckType.FLY, -0.5);
        }
    }

    private double jumpVelocity(Player p) {
        AttributeInstance strength = p.getAttribute(Attribute.JUMP_STRENGTH);
        double v = strength == null ? VANILLA_JUMP : Math.max(VANILLA_JUMP, strength.getValue());
        PotionEffect boost = p.getPotionEffect(PotionEffectType.JUMP_BOOST);
        if (boost != null) v += 0.1 * (boost.getAmplifier() + 1);
        return v;
    }

    // ------------------------------------------------------------------ NoFall

    private void onLanding(Player p, PlayerData d, int tick, Location now) {
        if (!plugin.settings().check(CheckType.NOFALL).enabled) return;
        double fall = d.airMaxY - now.getY();
        AttributeInstance safeAttr = p.getAttribute(Attribute.SAFE_FALL_DISTANCE);
        double safe = safeAttr == null ? 3.0 : safeAttr.getValue();
        PotionEffect boost = p.getPotionEffect(PotionEffectType.JUMP_BOOST);
        if (boost != null) safe += boost.getAmplifier() + 1;
        if (fall < safe + 2.0) return;
        if (d.attackedInAir || p.isInvulnerable()) return;
        if (Boolean.FALSE.equals(p.getWorld().getGameRuleValue(GameRule.FALL_DAMAGE))) return;
        Material below = now.clone().subtract(0, 0.2, 0).getBlock().getType();
        if (Collision.isBouncyOrSoft(below)) return;

        d.pendingFall = fall - safe;
        d.pendingFallTick = tick + p.getPing() / 50 + 6;
        d.fallDamaged = false;
    }

    private void checkPendingFall(Player p, PlayerData d, int tick) {
        if (d.pendingFall <= 0 || tick < d.pendingFallTick) return;
        double damage = d.pendingFall;
        d.pendingFall = 0;
        if (d.fallDamaged || tick - d.lastDamagedTick < 20 || p.getNoDamageTicks() > 0) return;
        if (tick < d.specialUntil) return;
        plugin.violations().flag(p, d, CheckType.NOFALL, String.format("brak obrazen po upadku %.1f bloku", damage + 3));
        if (plugin.settings().check(CheckType.NOFALL).b("apply-damage", true)) {
            p.damage(Math.ceil(damage));
        }
    }

    // ------------------------------------------------------------------ AntiKB

    private void checkVelocity(Player p, PlayerData d, int tick, double dx, double dz, BoundingBox box, boolean exempt) {
        Vector v = d.pendingVelocity;
        if (v == null) return;
        if (!plugin.settings().check(CheckType.VELOCITY).enabled || exempt || tick < d.specialUntil) {
            d.pendingVelocity = null;
            return;
        }
        double h = Math.hypot(v.getX(), v.getZ());
        double nx = v.getX() / h, nz = v.getZ() / h;

        // sciana za plecami = odrzut zablokowany legalnie
        BoundingBox pushed = box.clone().shift(nx * 0.6, 0.05, nz * 0.6);
        if (Collision.collides(p.getWorld(), pushed)) {
            d.pendingVelocity = null;
            return;
        }

        double projection = dx * nx + dz * nz;
        d.velocityBest = Math.max(d.velocityBest, projection);

        if (tick >= d.velocityEndTick) {
            d.pendingVelocity = null;
            double ratio = plugin.settings().check(CheckType.VELOCITY).d("min-ratio", 0.3);
            if (d.velocityBest < h * ratio) {
                double buf = d.addBuffer(CheckType.VELOCITY, 1);
                if (buf >= 2) {
                    d.setBuffer(CheckType.VELOCITY, 1);
                    int percent = (int) Math.round(Math.max(0, d.velocityBest) / h * 100);
                    plugin.violations().flag(p, d, CheckType.VELOCITY, "przyjal " + percent + "% odrzutu");
                }
            } else {
                d.addBuffer(CheckType.VELOCITY, -0.5);
            }
        }
    }

    // ------------------------------------------------------------------ cofanie

    /**
     * Cofniecie na ostatnie miejsce na ziemi - ale tylko gdy jest blisko i swieze.
     * Stare/odlegle miejsce = brak cofniecia (bylo odczuwalne jak "bug" przy legalnej grze).
     */
    private void setback(Player p, PlayerData d, CheckType type, String why) {
        if (!plugin.settings().check(type).b("setback", true)) return;
        Location target = d.lastGroundLoc;
        int tick = Bukkit.getCurrentTick();
        if (target == null || target.getWorld() != p.getWorld()) return;
        double max = plugin.settings().check(type).d("max-setback-distance", 6);
        if (target.distanceSquared(p.getLocation()) > max * max || tick - d.lastGroundTick > 60) {
            plugin.debug(p, "<gray>[ruch] " + why + " - bez cofania (ostatnia ziemia za daleko / za dawno)");
            return;
        }
        Location to = target.clone();
        to.setYaw(p.getLocation().getYaw());
        to.setPitch(p.getLocation().getPitch());
        plugin.debug(p, "<red>[ruch] cofniety: " + why);
        p.teleport(to, PlayerTeleportEvent.TeleportCause.PLUGIN);
    }
}
