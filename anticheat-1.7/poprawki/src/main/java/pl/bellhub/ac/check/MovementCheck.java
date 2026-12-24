/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  io.papermc.paper.event.entity.EntityKnockbackEvent
 *  org.bukkit.Bukkit
 *  org.bukkit.FluidCollisionMode
 *  org.bukkit.GameMode
 *  org.bukkit.GameRule
 *  org.bukkit.Location
 *  org.bukkit.Material
 *  org.bukkit.attribute.Attribute
 *  org.bukkit.attribute.AttributeInstance
 *  org.bukkit.block.Block
 *  org.bukkit.enchantments.Enchantment
 *  org.bukkit.entity.Entity
 *  org.bukkit.entity.LivingEntity
 *  org.bukkit.entity.Player
 *  org.bukkit.event.EventHandler
 *  org.bukkit.event.EventPriority
 *  org.bukkit.event.Listener
 *  org.bukkit.event.entity.EntityDamageEvent
 *  org.bukkit.event.entity.EntityDamageEvent$DamageCause
 *  org.bukkit.event.player.PlayerChangedWorldEvent
 *  org.bukkit.event.player.PlayerGameModeChangeEvent
 *  org.bukkit.event.player.PlayerMoveEvent
 *  org.bukkit.event.player.PlayerRespawnEvent
 *  org.bukkit.event.player.PlayerTeleportEvent
 *  org.bukkit.event.player.PlayerTeleportEvent$TeleportCause
 *  org.bukkit.event.player.PlayerToggleFlightEvent
 *  org.bukkit.event.player.PlayerVelocityEvent
 *  org.bukkit.event.vehicle.VehicleExitEvent
 *  org.bukkit.inventory.ItemStack
 *  org.bukkit.permissions.Permissible
 *  org.bukkit.potion.PotionEffect
 *  org.bukkit.potion.PotionEffectType
 *  org.bukkit.util.BoundingBox
 *  org.bukkit.util.RayTraceResult
 *  org.bukkit.util.Vector
 */
package pl.bellhub.ac.check;

import io.papermc.paper.event.entity.EntityKnockbackEvent;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.Permissible;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import pl.bellhub.ac.Vexorac;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.Settings;
import pl.bellhub.ac.check.CheckType;
import pl.bellhub.ac.util.Collision;
import pl.bellhub.ac.util.Physics;

public final class MovementCheck
implements Listener {
    private static final double VANILLA_GRAVITY = 0.08;
    private static final double VANILLA_JUMP = 0.42;
    private static final int WINDOW = 20;
    private final Vexorac plugin;

    public MovementCheck(Vexorac vexorac) {
        this.plugin = vexorac;
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onTeleport(PlayerTeleportEvent playerTeleportEvent) {
        PlayerData playerData = this.plugin.data(playerTeleportEvent.getPlayer());
        if (!playerData.ownSetback) {
            playerData.timerBalance = 0.0;
        }
        if (playerTeleportEvent.getCause() == PlayerTeleportEvent.TeleportCause.UNKNOWN && playerTeleportEvent.getTo() != null && playerTeleportEvent.getFrom().getWorld() == playerTeleportEvent.getTo().getWorld() && playerTeleportEvent.getFrom().distanceSquared(playerTeleportEvent.getTo()) < 64.0) {
            playerData.lastLoc = playerTeleportEvent.getTo().clone();
            return;
        }
        playerData.lastH = Double.NaN;
        playerData.lastDy = Double.NaN;
        playerData.goodLoc = null;
        playerData.exemptUntil = Bukkit.getCurrentTick() + (playerData.ownSetback ? 2 : 10 + Math.min(20, this.plugin.ping(playerTeleportEvent.getPlayer()) / 50));
        if (playerData.ownSetback) {
            playerData.setbackUntil = playerData.exemptUntil;
        }
        playerData.lastLoc = null;
        if (playerTeleportEvent.getTo() != null) {
            playerData.lastGroundLoc = playerTeleportEvent.getTo().clone();
        }
    }

    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void onMove(PlayerMoveEvent playerMoveEvent) {
        Player player = playerMoveEvent.getPlayer();
        PlayerData playerData = this.plugin.data(player);
        long l = System.nanoTime();
        if (playerData.lastMovePacket == 0L) {
            playerData.lastMovePacket = l;
            return;
        }
        double d = (double)(l - playerData.lastMovePacket) / 1000000.0;
        playerData.lastMovePacket = l;
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.TIMER);
        int n = Bukkit.getCurrentTick();
        if (!checkSettings.enabled || player.getGameMode() == GameMode.SPECTATOR || player.isInsideVehicle() || n < playerData.exemptUntil && playerData.exemptUntil != playerData.setbackUntil || this.plugin.lagging()) {
            playerData.timerBalance = 0.0;
            return;
        }
        if (playerData.movesTick != n) {
            playerData.movesTick = n;
            playerData.movesInTick = 0;
            playerData.silenceMs = d;
        }
        if (++playerData.movesInTick > 8) {
            boolean bl;
            boolean bl2 = bl = n - playerData.burstTick > 60;
            if (bl) {
                playerData.burstTick = n;
                this.blink(player, playerData, n);
            }
            if (n - playerData.burstTick <= 3) {
                playerData.timerBalance = Math.min(0.0, playerData.timerBalance);
                return;
            }
        }
        if (playerData.dokladnyTimer) {
            if (playerData.nadmiarCofaj > 0 && !Vexorac.bypass((Permissible)player)) {
                --playerData.nadmiarCofaj;
                playerMoveEvent.setCancelled(true);
            }
            return;
        }
        Location location = playerMoveEvent.getFrom();
        Location location2 = playerMoveEvent.getTo();
        boolean bl = location.getX() != location2.getX() || location.getY() != location2.getY() || location.getZ() != location2.getZ();
        playerData.timerBalance = playerData.timerBalance + ((bl ? 49.75 : 0.0) - d);
        if (playerData.timerBalance < -2000.0) {
            playerData.timerBalance = -2000.0;
        }
        if (n < playerData.timerBlockUntil && playerData.timerBalance > checkSettings.d("block-ahead-ms", 100.0) && !Vexorac.bypass((Permissible)player)) {
            playerData.timerBalance = playerData.timerBalance - (bl ? 50.0 : 0.0);
            ++playerData.timerExtra;
            playerMoveEvent.setCancelled(true);
            if (playerData.timerExtra < 10) {
                return;
            }
            playerData.timerExtra = 0;
            playerData.timerBlockUntil = n + (int)checkSettings.d("block-ticks", 100.0);
            playerData.lastTimerFlag = System.currentTimeMillis();
            this.plugin.violations().flag(player, playerData, CheckType.TIMER, "dalej przyspiesza gr\u0119 mimo blokady");
            return;
        }
        double d2 = checkSettings.d("max-ahead-ms", 300.0);
        if (playerData.timerBalance > d2) {
            long l2;
            playerData.timerBalance = 0.0;
            playerData.lastTimerFlag = l2 = System.currentTimeMillis();
            playerData.timerExtra = 0;
            playerData.timerBlockUntil = n + (int)checkSettings.d("block-ticks", 100.0);
            this.plugin.violations().flag(player, playerData, CheckType.TIMER, "gra szybciej ni\u017c 20 tick\u00f3w/s");
            if (checkSettings.b("setback", true)) {
                this.setback(player, playerData, CheckType.TIMER);
            }
        }
    }

    public void timer(Player player, PlayerData playerData, int n) {
        int n2 = playerData.nadmiar.getAndSet(0);
        if (n2 == 0) {
            return;
        }
        this.plugin.ruch().nadmiarTickow(player, n2);
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.TIMER);
        if (!checkSettings.enabled || Vexorac.bypass((Permissible)player)) {
            return;
        }
        if (this.plugin.lagging() || n < playerData.exemptUntil && playerData.exemptUntil != playerData.setbackUntil) {
            playerData.nadmiarSekundy.clear();
            playerData.nadmiarCofaj = 0;
            return;
        }
        while (!playerData.nadmiarSekundy.isEmpty() && n - playerData.nadmiarSekundy.peekFirst() > 200) {
            playerData.nadmiarSekundy.removeFirst();
        }
        if (playerData.nadmiarSekundy.isEmpty()) {
            playerData.nadmiarSuma = 0;
            playerData.nadmiarCofaj = 0;
        }
        if (playerData.nadmiarSekundy.isEmpty() || n - playerData.nadmiarSekundy.peekLast() >= 20) {
            playerData.nadmiarSekundy.addLast(n);
        }
        playerData.nadmiarSuma += n2;
        int n3 = (int)checkSettings.d("seconds", 5.0);
        if (playerData.nadmiarSekundy.size() >= 3) {
            playerData.nadmiarCofaj = Math.min(40, playerData.nadmiarCofaj + n2);
        }
        this.plugin.debug(player, "<red>[timer] +" + n2 + " tick\u00f3w za du\u017co (sekundy " + playerData.nadmiarSekundy.size() + "/" + n3 + ")");
        if (playerData.nadmiarSekundy.size() < n3 || (double)playerData.nadmiarSuma < checkSettings.d("precise-ticks", 4.0)) {
            return;
        }
        playerData.nadmiarSekundy.clear();
        playerData.nadmiarSuma = 0;
        playerData.timerWykrycia.addLast(n);
        while (n - playerData.timerWykrycia.peekFirst() > 1200) {
            playerData.timerWykrycia.removeFirst();
        }
        int n4 = playerData.timerWykrycia.size();
        this.plugin.violations().flag(player, playerData, CheckType.TIMER, n4 > 1 ? "dalej przyspiesza gr\u0119" : "gra szybciej ni\u017c 20 tick\u00f3w/s", n4 >= 3);
        if (checkSettings.b("setback", true) && !player.isInsideVehicle()) {
            this.setback(player, playerData, CheckType.TIMER);
        }
    }

    private void blink(Player player, PlayerData playerData, int n) {
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.BLINK);
        if (!checkSettings.enabled || playerData.silenceMs < 400.0 || (double)this.plugin.ping(player) > checkSettings.d("max-ping", 120.0) || n - playerData.lastAttackTick > 100) {
            return;
        }
        playerData.blinks.addLast(n);
        while (n - playerData.blinks.peekFirst() > 1200) {
            playerData.blinks.removeFirst();
        }
        if ((double)playerData.blinks.size() < checkSettings.d("count", 6.0)) {
            return;
        }
        playerData.blinks.clear();
        this.plugin.violations().flag(player, playerData, CheckType.BLINK, "w walce ci\u0105gle znika i nadrabia ruchy naraz");
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent playerRespawnEvent) {
        PlayerData playerData = this.plugin.data(playerRespawnEvent.getPlayer());
        playerData.exemptUntil = Bukkit.getCurrentTick() + 40;
        playerData.lastLoc = null;
        playerData.lastGroundLoc = playerRespawnEvent.getRespawnLocation().clone();
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent playerChangedWorldEvent) {
        PlayerData playerData = this.plugin.data(playerChangedWorldEvent.getPlayer());
        playerData.exemptUntil = Bukkit.getCurrentTick() + 40;
        playerData.lastLoc = null;
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onGamemode(PlayerGameModeChangeEvent playerGameModeChangeEvent) {
        this.plugin.data((Player)playerGameModeChangeEvent.getPlayer()).exemptUntil = Bukkit.getCurrentTick() + 40;
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onToggleFlight(PlayerToggleFlightEvent playerToggleFlightEvent) {
        this.plugin.data((Player)playerToggleFlightEvent.getPlayer()).exemptUntil = Bukkit.getCurrentTick() + 40;
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onVehicleExit(VehicleExitEvent vehicleExitEvent) {
        LivingEntity livingEntity = vehicleExitEvent.getExited();
        if (livingEntity instanceof Player) {
            Player player = (Player)livingEntity;
            this.plugin.data((Player)player).vehicleUntil = Bukkit.getCurrentTick() + 40;
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void onVelocity(PlayerVelocityEvent playerVelocityEvent) {
        Player player = playerVelocityEvent.getPlayer();
        PlayerData playerData = this.plugin.data(player);
        Vector vector = playerVelocityEvent.getVelocity();
        this.exemptForVelocity(player, playerData, vector);
        double d = Math.hypot(vector.getX(), vector.getZ());
        if (d >= 0.2 && d < 4.0) {
            playerData.pendingVelocity = vector.clone();
            playerData.velocityBestY = Double.NEGATIVE_INFINITY;
            playerData.velocityBest = Double.NEGATIVE_INFINITY;
            playerData.velocityEndTick = Bukkit.getCurrentTick() + this.plugin.ping(player) / 50 + 6;
        }
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onKnockback(EntityKnockbackEvent entityKnockbackEvent) {
        Entity entity = entityKnockbackEvent.getEntity();
        if (entity instanceof Player) {
            Player player = (Player)entity;
            this.exemptForVelocity(player, this.plugin.data(player), entityKnockbackEvent.getKnockback());
        }
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onDamage(EntityDamageEvent entityDamageEvent) {
        org.bukkit.entity.Entity entity = entityDamageEvent.getEntity();
        if (!(entity instanceof Player)) {
            return;
        }
        Player player = (Player)entity;
        PlayerData pd = this.plugin.data(player);
        pd.lastDamagedTick = Bukkit.getCurrentTick();
        if (entityDamageEvent.getCause() == EntityDamageEvent.DamageCause.FALL) {
            pd.fallDamaged = true;
        }
        if (entityDamageEvent.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION || entityDamageEvent.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION) {
            pd.velocityExemptUntil = Math.max(pd.velocityExemptUntil, Bukkit.getCurrentTick() + 60);
        }
    }

    private void exemptForVelocity(Player player, PlayerData playerData, Vector vector) {
        int n = Math.min(10, this.plugin.ping(player) / 50) + 10;
        if (vector.getY() > 0.0) {
            n += Physics.riseTicks(vector.getY(), 0.08) * 2;
        }
        playerData.velocityExemptUntil = Math.max(playerData.velocityExemptUntil, Bukkit.getCurrentTick() + (n += (int)Math.min(60.0, Math.hypot(vector.getX(), vector.getZ()) * 20.0)));
    }

    public void tick(Player player, PlayerData playerData, int n, boolean bl) {
        double d;
        boolean bl2;
        Location location = player.getLocation();
        Location location2 = playerData.lastLoc;
        playerData.lastLoc = location.clone();
        if (location2 == null || location2.getWorld() != location.getWorld()) {
            playerData.resetMovement();
            return;
        }
        double d2 = location.getX() - location2.getX();
        double d3 = location.getY() - location2.getY();
        double d4 = location.getZ() - location2.getZ();
        double d5 = Math.hypot(d2, d4);
        boolean bl3 = d2 != 0.0 || d3 != 0.0 || d4 != 0.0;
        boolean bl4 = location.getYaw() != location2.getYaw() || location.getPitch() != location2.getPitch();
        BoundingBox boundingBox = player.getBoundingBox();
        if (player.isInsideVehicle()) {
            playerData.vehicleUntil = n + 40;
        }
        if (player.isGliding() || player.isRiptiding()) {
            playerData.glideUntil = n + 60;
        }
        if ((bl2 = Collision.nearStandableEntity(player)) || player.isClimbing() || player.isInWater() || player.isInLava() || player.isInPowderedSnow() || player.isSwimming() || Collision.nearSpecial(player.getWorld(), boundingBox.clone().expand(0.4, 0.6, 0.4))) {
            playerData.specialUntil = n + 15;
        }
        if (Collision.onIce(player.getWorld(), boundingBox)) {
            playerData.iceUntil = n + 50;
        }
        BoundingBox boundingBox2 = new BoundingBox(boundingBox.getMinX(), boundingBox.getMaxY(), boundingBox.getMinZ(), boundingBox.getMaxX(), boundingBox.getMaxY() + 0.6, boundingBox.getMaxZ());
        if (Collision.collides(player.getWorld(), boundingBox2)) {
            playerData.ceilingUntil = n + 30;
        }
        boolean bl5 = this.isExempt(player, playerData, n, bl);
        boolean bl6 = bl2 || Collision.onGround(player.getWorld(), boundingBox);
        playerData.ticksOffGround = bl6 ? 0 : playerData.ticksOffGround + 1;
        this.checkWaterSpeed(player, playerData, n, d5, bl5);
        this.checkVelocity(player, playerData, n, d2, d3, d4, boundingBox, bl5);
        if (bl5) {
            playerData.lastDx = 0.0;
            playerData.lastDz = 0.0;
            playerData.horizontal.clear();
            playerData.resetAir(location.getY());
            playerData.pendingFall = 0.0;
            if (bl6 && (bl2 || Collision.standing(player.getWorld(), boundingBox))) {
                playerData.lastGroundLoc = location.clone();
            }
            return;
        }
        this.checkSpeed(player, playerData, n, d5, bl3);
        this.checkStrafe(player, playerData, n, d2, d4, boundingBox);
        AttributeInstance attributeInstance = player.getAttribute(Attribute.STEP_HEIGHT);
        double d6 = Math.max(1.05, (attributeInstance == null ? 0.6 : attributeInstance.getValue()) + 0.45);
        if (bl6 && playerData.wasGround && d3 > d6 && n >= playerData.specialUntil && n >= playerData.velocityExemptUntil && this.plugin.settings().check((CheckType)CheckType.STEP).enabled && (d = playerData.addBuffer(CheckType.STEP, 1.0)) >= 2.0) {
            playerData.setBuffer(CheckType.STEP, 1.0);
            this.plugin.violations().flag(player, playerData, CheckType.STEP, String.format("wszed\u0142 %.2f kratki w g\u00f3r\u0119 bez skoku", d3));
            this.setback(player, playerData, CheckType.STEP);
        }
        playerData.wasGround = bl6;
        this.checkWaterWalk(player, playerData, location, boundingBox, bl6, d5);
        if (bl6) {
            if (playerData.airTicks > 0) {
                this.onLanding(player, playerData, n, location);
            }
            playerData.resetAir(location.getY());
            if (bl2 || Collision.standing(player.getWorld(), boundingBox)) {
                playerData.lastGroundLoc = location.clone();
            }
        } else if (n < playerData.specialUntil || n < playerData.velocityExemptUntil) {
            playerData.resetAir(location.getY());
        } else {
            this.checkAir(player, playerData, n, location, d3, d5, bl3, bl4);
        }
        this.checkPendingFall(player, playerData, n);
    }

    private void checkStrafe(Player player, PlayerData playerData, int n, double d, double d2, BoundingBox boundingBox) {
        boolean bl;
        double d3 = playerData.lastDx;
        double d4 = playerData.lastDz;
        boolean bl2 = bl = d != 0.0 || d2 != 0.0;
        if (bl) {
            playerData.lastDx = d;
            playerData.lastDz = d2;
        }
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.STRAFE);
        if (!checkSettings.enabled || !bl || this.plugin.tempo() > 1.1 || playerData.ticksOffGround < 3 || n < playerData.velocityExemptUntil || n < playerData.specialUntil) {
            return;
        }
        double d5 = Math.hypot(d, d2);
        double d6 = Math.hypot(d3, d4);
        if (d5 < 0.15 || d6 < 0.15) {
            return;
        }
        if (Collision.collides(player.getWorld(), boundingBox.clone().expand(0.15, -0.05, 0.15))) {
            return;
        }
        double d7 = (d * d3 + d2 * d4) / (d5 * d6);
        double d8 = Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, d7))));
        AttributeInstance attributeInstance = player.getAttribute(Attribute.MOVEMENT_SPEED);
        double d9 = Math.max(1.0, (attributeInstance == null ? 0.1 : attributeInstance.getValue()) / 0.13);
        double d10 = Math.max(checkSettings.d("min-angle", 20.0), Math.toDegrees(Math.asin(Math.min(1.0, 0.06 * d9 / Math.min(d5, d6)))) * 2.0);
        if (d8 > d10) {
            double d11 = playerData.addBuffer(CheckType.STRAFE, 1.0);
            this.plugin.debug(player, String.format("<gray>strafe: skręt pędu w powietrzu <red>%.0f\u00b0</red> (max %.0f\u00b0), licznik %d/4", d8, d10, (int)d11));
            if (d11 >= 4.0) {
                playerData.setBuffer(CheckType.STRAFE, 1.0);
                this.plugin.violations().flag(player, playerData, CheckType.STRAFE, String.format("skręt w powietrzu o %.0f\u00b0", d8), d8 > 100.0);
                this.setback(player, playerData, CheckType.STRAFE);
            }
        } else {
            playerData.addBuffer(CheckType.STRAFE, -0.1);
        }
    }

    private void checkWaterSpeed(Player player, PlayerData playerData, int n, double d, boolean bl) {
        double d2;
        double d3;
        boolean bl2;
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.WATERSPEED);
        ItemStack itemStack = player.getInventory().getBoots();
        boolean bl3 = bl2 = checkSettings.enabled && !bl && player.isInWater() && n >= playerData.velocityExemptUntil && !player.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE) && (itemStack == null || !itemStack.containsEnchantment(Enchantment.DEPTH_STRIDER));
        if (!bl2) {
            playerData.waterHorizontal.clear();
            return;
        }
        playerData.waterHorizontal.addLast(d);
        while (playerData.waterHorizontal.size() > 20) {
            playerData.waterHorizontal.removeFirst();
        }
        if (playerData.waterHorizontal.size() < 20) {
            return;
        }
        double d4 = 0.0;
        java.util.Iterator<Double> itW = playerData.waterHorizontal.iterator();
        while (itW.hasNext()) {
            d3 = itW.next();
            d4 += d3;
        }
        AttributeInstance attributeInstance = player.getAttribute(Attribute.MOVEMENT_SPEED);
        double d5 = d3 = attributeInstance == null ? 0.1 : attributeInstance.getValue();
        if (player.isSprinting()) {
            d3 /= 1.3;
        }
        if (d4 > (d2 = checkSettings.d("max-speed", 7.0) * Math.max(1.0, d3 / 0.1) * this.plugin.tempo())) {
            playerData.waterHorizontal.clear();
            this.plugin.violations().flag(player, playerData, CheckType.WATERSPEED, String.format("%.1f kratki/s w wodzie (max %.1f)", d4, d2));
            this.setback(player, playerData, CheckType.WATERSPEED);
        }
    }

    private void checkWaterWalk(Player player, PlayerData playerData, Location location, BoundingBox boundingBox, boolean bl, double d) {
        boolean bl2;
        if (!this.plugin.settings().check((CheckType)CheckType.WATERWALK).enabled || bl || player.isInWater() || player.isSwimming() || Collision.nearStandableEntity(player)) {
            playerData.waterWalkTicks = 0;
            return;
        }
        Block block = location.clone().subtract(0.0, 0.1, 0.0).getBlock();
        Block block2 = location.getBlock();
        boolean bl3 = bl2 = (block.getType() == Material.WATER || block.getType() == Material.LAVA) && block2.getType().isAir() && location.getY() - Math.floor(location.getY()) < 0.15;
        if (bl2 && d > 0.05) {
            if (++playerData.waterWalkTicks > 20) {
                playerData.waterWalkTicks = 0;
                this.plugin.violations().flag(player, playerData, CheckType.WATERWALK, "chodzi po " + (block.getType() == Material.LAVA ? "lawie" : "wodzie"));
                this.setback(player, playerData, CheckType.WATERWALK);
            }
        } else if (!bl2) {
            playerData.waterWalkTicks = 0;
        }
    }

    private boolean isExempt(Player player, PlayerData playerData, int n, boolean bl) {
        GameMode gameMode = player.getGameMode();
        if (gameMode == GameMode.CREATIVE || gameMode == GameMode.SPECTATOR) {
            return true;
        }
        if (player.getAllowFlight() || player.isFlying()) {
            return true;
        }
        if (player.isDead() || player.isSleeping() || Vexorac.bypass((Permissible)player)) {
            return true;
        }
        if (bl) {
            return true;
        }
        if (n < playerData.exemptUntil || n < playerData.vehicleUntil || n < playerData.glideUntil) {
            return true;
        }
        if (player.hasPotionEffect(PotionEffectType.LEVITATION) || player.hasPotionEffect(PotionEffectType.SLOW_FALLING)) {
            return true;
        }
        if (!player.getLocation().getChunk().isLoaded()) {
            return true;
        }
        AttributeInstance attributeInstance = player.getAttribute(Attribute.GRAVITY);
        return attributeInstance != null && Math.abs(attributeInstance.getValue() - 0.08) > 1.0E-4;
    }

    private void checkSpeed(Player player, PlayerData playerData, int n, double d, boolean bl) {
        ItemStack itemStack;
        double d2;
        if (!this.plugin.settings().check((CheckType)CheckType.SPEED).enabled) {
            return;
        }
        if (n < playerData.velocityExemptUntil || player.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE)) {
            playerData.horizontal.clear();
            return;
        }
        playerData.horizontal.addLast(d);
        while (playerData.horizontal.size() > 20) {
            playerData.horizontal.removeFirst();
        }
        if (playerData.horizontal.size() < 20) {
            return;
        }
        double d3 = 0.0;
        java.util.Iterator<Double> itH = playerData.horizontal.iterator();
        while (itH.hasNext()) {
            d2 = itH.next();
            d3 += d2;
        }
        AttributeInstance attributeInstance = player.getAttribute(Attribute.MOVEMENT_SPEED);
        double d4 = d2 = attributeInstance == null ? 0.1 : attributeInstance.getValue();
        if (player.isSprinting()) {
            d2 /= 1.3;
        }
        d2 = Math.max(d2, 0.1);
        double d5 = 7.6 * (d2 / 0.1) * this.plugin.settings().check(CheckType.SPEED).d("multiplier", 1.0) + 0.6;
        d5 *= this.plugin.tempo();
        if (this.plugin.ping(player) > 400) {
            d5 *= 1.25;
        }
        if (n < playerData.iceUntil) {
            d5 *= 2.8;
        }
        if (n < playerData.ceilingUntil) {
            d5 *= 1.5;
        }
        if (n < playerData.specialUntil) {
            d5 *= 1.4;
        }
        if ((itemStack = player.getInventory().getBoots()) != null && itemStack.containsEnchantment(Enchantment.SOUL_SPEED)) {
            d5 *= 1.6;
        }
        if (n % 20 == 0) {
            this.plugin.debug(player, String.format("<gray>pr\u0119dko\u015b\u0107: <white>%.1f</white> kratki/s (limit %.1f)", d3, d5));
        }
        if (d3 > d5) {
            double d6 = playerData.addBuffer(CheckType.SPEED, 1.0);
            if (d6 >= 3.0) {
                playerData.setBuffer(CheckType.SPEED, 0.0);
                playerData.horizontal.clear();
                this.plugin.violations().flag(player, playerData, CheckType.SPEED, String.format("%.1f/%.1f bloku/s", d3, d5), d3 > d5 * 1.6);
                this.setback(player, playerData, CheckType.SPEED);
            }
        } else {
            playerData.addBuffer(CheckType.SPEED, -0.05);
        }
    }

    private void checkAir(Player player, PlayerData playerData, int n, Location location, double d, double d2, boolean bl, boolean bl2) {
        double d3;
        double d4;
        if (!this.plugin.settings().check((CheckType)CheckType.FLY).enabled) {
            return;
        }
        ++playerData.airTicks;
        playerData.airMaxY = Math.max(playerData.airMaxY, location.getY());
        playerData.airYs.addLast(location.getY());
        while (playerData.airYs.size() > 21) {
            playerData.airYs.removeFirst();
        }
        double d5 = this.jumpVelocity(player);
        double[] dArray = Physics.limits(d5, 0.08, 20);
        Object object = null;
        boolean bl3 = false;
        double d6 = dArray[0] + 0.2;
        if (location.getY() - playerData.airStartY > d6) {
            bl3 = location.getY() - playerData.airStartY > d6 + 2.0;
            object = String.format("wysoko\u015b\u0107 %.2f > %.2f", location.getY() - playerData.airStartY, d6);
        }
        if (d > 1.0E-4) {
            ++playerData.risingTicks;
        } else if (d < -1.0E-4) {
            playerData.risingTicks = 0;
        }
        int n2 = (int)dArray[1] + 3;
        if (object == null && playerData.risingTicks > n2) {
            object = "wznoszenie " + playerData.risingTicks + " tick\u00f3w";
        }
        if (object == null && playerData.airYs.size() == 21 && playerData.airTicks >= 22 && (d4 = playerData.airYs.peekLast() - playerData.airYs.peekFirst()) > (d3 = dArray[2] + 3.0)) {
            object = String.format("szybowanie %.2f > %.2f", d4, d3);
            boolean bl4 = bl3 = d4 > -0.5;
        }
        if (!bl && bl2) {
            ++playerData.hoverTicks;
        } else if (bl) {
            playerData.hoverTicks = 0;
        }
        if (object == null && playerData.hoverTicks > 8) {
            object = "wisi w powietrzu";
            bl3 = true;
        }
        if (object != null) {
            d4 = playerData.addBuffer(CheckType.FLY, 1.0);
            if (d4 >= 2.0) {
                playerData.setBuffer(CheckType.FLY, 0.0);
                this.plugin.violations().flag(player, playerData, CheckType.FLY, (String)object, bl3);
                this.setback(player, playerData, CheckType.FLY);
            }
            playerData.resetAir(location.getY());
        } else if (playerData.airTicks % 20 == 0) {
            playerData.addBuffer(CheckType.FLY, -0.5);
        }
    }

    private double jumpVelocity(Player player) {
        AttributeInstance attributeInstance = player.getAttribute(Attribute.JUMP_STRENGTH);
        double d = attributeInstance == null ? 0.42 : Math.max(0.42, attributeInstance.getValue());
        PotionEffect potionEffect = player.getPotionEffect(PotionEffectType.JUMP_BOOST);
        if (potionEffect != null) {
            d += 0.1 * (double)(potionEffect.getAmplifier() + 1);
        }
        return d;
    }

    private void onLanding(Player player, PlayerData playerData, int n, Location location) {
        if (!this.plugin.settings().check((CheckType)CheckType.NOFALL).enabled) {
            return;
        }
        double d = playerData.airMaxY - location.getY();
        AttributeInstance attributeInstance = player.getAttribute(Attribute.SAFE_FALL_DISTANCE);
        double d2 = attributeInstance == null ? 3.0 : attributeInstance.getValue();
        PotionEffect potionEffect = player.getPotionEffect(PotionEffectType.JUMP_BOOST);
        if (potionEffect != null) {
            d2 += (double)(potionEffect.getAmplifier() + 1);
        }
        if (d < d2 + 2.0) {
            return;
        }
        if (playerData.attackedInAir || player.isInvulnerable()) {
            return;
        }
        AttributeInstance attributeInstance2 = player.getAttribute(Attribute.FALL_DAMAGE_MULTIPLIER);
        if (attributeInstance2 != null && attributeInstance2.getValue() < 1.0) {
            return;
        }
        if (Boolean.FALSE.equals(player.getWorld().getGameRuleValue(GameRule.FALL_DAMAGE))) {
            return;
        }
        Material material = location.clone().subtract(0.0, 0.2, 0.0).getBlock().getType();
        if (Collision.isBouncyOrSoft(material)) {
            return;
        }
        playerData.pendingFall = d - d2;
        playerData.pendingFallTick = n + Math.min(20, this.plugin.ping(player) / 50) + 6;
        playerData.fallDamaged = false;
    }

    private void checkPendingFall(Player player, PlayerData playerData, int n) {
        if (playerData.pendingFall <= 0.0 || n < playerData.pendingFallTick) {
            return;
        }
        double d = playerData.pendingFall;
        playerData.pendingFall = 0.0;
        if (playerData.fallDamaged || n - playerData.lastDamagedTick < 20 || player.getNoDamageTicks() > 0) {
            return;
        }
        if (n < playerData.specialUntil) {
            return;
        }
        this.plugin.violations().flag(player, playerData, CheckType.NOFALL, String.format("brak obra\u017ce\u0144 po upadku %.1f bloku", d + 3.0));
        if (this.plugin.settings().check(CheckType.NOFALL).b("apply-damage", true)) {
            player.damage(Math.ceil(d));
        }
    }

    private void checkVelocity(Player player, PlayerData playerData, int n, double d, double d2, double d3, BoundingBox boundingBox, boolean bl) {
        Vector vector = playerData.pendingVelocity;
        if (vector == null) {
            return;
        }
        if (!this.plugin.settings().check((CheckType)CheckType.VELOCITY).enabled || bl || n < playerData.specialUntil) {
            playerData.pendingVelocity = null;
            return;
        }
        double d4 = Math.hypot(vector.getX(), vector.getZ());
        double d5 = vector.getX() / d4;
        double d6 = vector.getZ() / d4;
        BoundingBox boundingBox2 = boundingBox.clone().shift(d5 * 0.6, 0.05, d6 * 0.6);
        if (Collision.collides(player.getWorld(), boundingBox2)) {
            playerData.pendingVelocity = null;
            return;
        }
        double d7 = d * d5 + d3 * d6;
        playerData.velocityBest = Math.max(playerData.velocityBest, d7);
        playerData.velocityBestY = Math.max(playerData.velocityBestY, d2);
        if (n >= playerData.velocityEndTick) {
            boolean bl2;
            playerData.pendingVelocity = null;
            double d8 = this.plugin.settings().check(CheckType.VELOCITY).d("min-ratio", 0.3);
            boolean bl3 = bl2 = vector.getY() >= 0.25 && playerData.velocityBestY < vector.getY() * 0.4 && n >= playerData.ceilingUntil;
            if (playerData.velocityBest < d4 * d8 || bl2) {
                double d9 = playerData.addBuffer(CheckType.VELOCITY, 1.0);
                if (d9 >= 2.0) {
                    playerData.setBuffer(CheckType.VELOCITY, 1.0);
                    int n2 = (int)Math.round(Math.max(0.0, bl2 ? playerData.velocityBestY / vector.getY() : playerData.velocityBest / d4) * 100.0);
                    this.plugin.violations().flag(player, playerData, CheckType.VELOCITY, "przyj\u0105\u0142 " + n2 + "% odrzutu");
                }
            } else {
                playerData.addBuffer(CheckType.VELOCITY, -0.5);
            }
        }
    }

    private void setback(Player player, PlayerData playerData, CheckType checkType) {
        if (this.plugin.settings().check(checkType).b("setback", true)) {
            this.cofnij(player, playerData);
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public void cofnij(Player player, PlayerData playerData) {
        // SETBACK WYLACZONY CALKOWICIE (18.12, decyzja Mateusza "tak nie moze byc").
        // Checki ruchu (fly/speed/itd.) na kliencie 1.21.11 + serwerze 1.21.4 daja falszywki,
        // wiec cofaly legalnego gracza (czasem w blok). Zadne cofanie ruchu juz sie nie wykonuje.
        // Alerty za reach/hitbox/komar dzialaja dalej (patrz ViolationManager). Mozna wlaczyc z powrotem.
        if (Boolean.TRUE) {
            return;
        }
        // Cichy setback (fly/speed/itd.) wykonujemy TYLKO gdy ostatnie wykrycie bylo naprawde ewidentne.
        // Dla checkow alertowych (reach/hitbox/komar) i tak tu nie wchodzimy. Patrz ViolationManager.setbackDozwolony.
        if (!this.plugin.violations().setbackDozwolony(playerData)) {
            return;
        }
        RayTraceResult rayTraceResult;
        Location location = player.getLocation();
        Location location2 = playerData.lastGroundLoc;
        if (location2 == null || location2.getWorld() != player.getWorld() || location2.distanceSquared(location) > 900.0) {
            if (playerData.goodLoc != null && playerData.goodLoc.getWorld() == player.getWorld()) {
                location2 = playerData.goodLoc;
            } else if (location2 == null || location2.getWorld() != player.getWorld()) {
                location2 = location;
            }
        }
        if (location2 == null) {
            return;
        }
        Location location3 = location2.clone();
        int n = Bukkit.getCurrentTick();
        playerData.setbacks.addLast(n);
        while (n - playerData.setbacks.peekFirst() > 200) {
            playerData.setbacks.removeFirst();
        }
        if (playerData.setbacks.size() >= 3 && (rayTraceResult = player.getWorld().rayTraceBlocks(location3.clone().add(0.0, 0.1, 0.0), new Vector(0, -1, 0), 128.0, FluidCollisionMode.ALWAYS, true)) != null) {
            location3.setY(rayTraceResult.getHitPosition().getY());
        }
        location3.setYaw(player.getLocation().getYaw());
        location3.setPitch(player.getLocation().getPitch());
        // Nie teleportuj gracza do srodka bloku - to powodowalo "zabugowanie w bloku" na 1.21.x.
        // Jesli docelowe miejsce (nogi lub glowa) jest w bloku nie-przepuszczalnym, odpuszczamy setback.
        org.bukkit.block.Block blokNog = location3.getBlock();
        org.bukkit.block.Block blokGlowy = location3.clone().add(0.0, 1.0, 0.0).getBlock();
        if (!blokNog.isPassable() || !blokGlowy.isPassable()) {
            this.plugin.debug(player, "<gray>[cichy] setback pominięty - cel w bloku");
            return;
        }
        playerData.ownSetback = true;
        try {
            player.teleport(location3, PlayerTeleportEvent.TeleportCause.PLUGIN);
        }
        finally {
            playerData.ownSetback = false;
        }
    }
}

