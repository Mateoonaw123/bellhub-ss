/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  io.papermc.paper.event.entity.EntityKnockbackEvent
 *  io.papermc.paper.event.packet.ClientTickEndEvent
 *  org.bukkit.Bukkit
 *  org.bukkit.GameMode
 *  org.bukkit.Location
 *  org.bukkit.Material
 *  org.bukkit.World
 *  org.bukkit.attribute.Attribute
 *  org.bukkit.attribute.AttributeInstance
 *  org.bukkit.entity.Entity
 *  org.bukkit.entity.LivingEntity
 *  org.bukkit.entity.Player
 *  org.bukkit.event.EventHandler
 *  org.bukkit.event.EventPriority
 *  org.bukkit.event.Listener
 *  org.bukkit.event.block.Action
 *  org.bukkit.event.entity.EntityDamageByEntityEvent
 *  org.bukkit.event.entity.EntityDamageEvent
 *  org.bukkit.event.entity.EntityDamageEvent$DamageCause
 *  org.bukkit.event.player.PlayerInteractEvent
 *  org.bukkit.event.player.PlayerMoveEvent
 *  org.bukkit.event.player.PlayerVelocityEvent
 *  org.bukkit.permissions.Permissible
 *  org.bukkit.potion.PotionEffect
 *  org.bukkit.potion.PotionEffectType
 *  org.bukkit.util.BoundingBox
 */
package pl.bellhub.ac.check;

import io.papermc.paper.event.entity.EntityKnockbackEvent;
import io.papermc.paper.event.packet.ClientTickEndEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.permissions.Permissible;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import pl.bellhub.ac.Vexorac;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.check.CheckType;
import pl.bellhub.ac.util.Collision;

public final class FlyCheck
implements Listener {
    private final Vexorac plugin;

    public FlyCheck(Vexorac vexorac) {
        this.plugin = vexorac;
    }

    static double pion(double d, double d2) {
        if (Double.isNaN(d)) {
            return 0.0;
        }
        if (d2 > -0.1 && d2 < -0.095) {
            return 0.0;
        }
        double d3 = d2 - (d - 0.08) * 0.98;
        return d3 <= 0.03 ? 0.0 : Math.min(4.0, d3 / 0.078);
    }

    static double poziom(double d, double d2) {
        if (Double.isNaN(d) || d2 < 0.3) {
            return 0.0;
        }
        double d3 = d2 - (d * 0.91 + 0.026);
        return d3 <= 0.03 ? 0.0 : Math.min(3.0, d3 / 0.05);
    }

    static double start(double d, double d2, double d3) {
        if (d3 <= 0.0 || d <= 0.03) {
            return 0.0;
        }
        if (d < d2 - 0.05) {
            return 1.5;
        }
        return d <= d3 + 0.05 ? 0.0 : Math.min(4.0, (d - d3) / 0.078);
    }

    public static double[] ruch(PlayerData playerData, double d, double d2, boolean bl, boolean bl2, int n, double d3, double d4) {
        double[] dArray = new double[]{0.0, 0.0};
        if (bl || bl2) {
            playerData.airMoves = 0;
            if (bl && !bl2) {
                dArray[0] = FlyCheck.start(d, d3, d4);
                if (dArray[0] > 0.0 && playerData.velCount > 0 && n <= playerData.velUntil && d <= playerData.velY + 0.05) {
                    --playerData.velCount;
                    dArray[0] = 0.0;
                }
            }
        } else {
            ++playerData.airMoves;
            dArray[0] = FlyCheck.pion(playerData.lastDy, d);
            if (dArray[0] > 0.0 && playerData.velCount > 0 && n <= playerData.velUntil && d <= Math.max(playerData.velY, (playerData.lastDy - 0.08) * 0.98 + playerData.velY) + 0.05) {
                --playerData.velCount;
                dArray[0] = 0.0;
            }
            if (playerData.airMoves >= 2) {
                dArray[1] = FlyCheck.poziom(playerData.lastH, d2);
            }
        }
        playerData.lastDy = d;
        playerData.lastH = d2;
        return dArray;
    }

    static boolean laduje(World world, BoundingBox boundingBox, double d, double d2, double d3) {
        return Collision.standing(world, boundingBox.clone().shift(0.0, d2, 0.0)) || Collision.standing(world, boundingBox.clone().shift(d, d2, d3));
    }

    private static void push(PlayerData playerData, Player player, double d) {
        int n = Bukkit.getCurrentTick();
        playerData.velY = n <= playerData.velUntil ? Math.max(playerData.velY, d) : d;
        playerData.velCount = Math.min(3, n <= playerData.velUntil ? playerData.velCount + 1 : 1);
        playerData.velUntil = n + Math.min(20, player.getPing() / 50) + 10;
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void onVelocity(PlayerVelocityEvent playerVelocityEvent) {
        FlyCheck.push(this.plugin.data(playerVelocityEvent.getPlayer()), playerVelocityEvent.getPlayer(), playerVelocityEvent.getVelocity().getY());
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void onKnockback(EntityKnockbackEvent entityKnockbackEvent) {
        Entity entity = entityKnockbackEvent.getEntity();
        if (entity instanceof Player) {
            Player player = (Player)entity;
            FlyCheck.push(this.plugin.data(player), player, Math.max(0.5, entityKnockbackEvent.getKnockback().getY()));
        }
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onExplosion(EntityDamageEvent entityDamageEvent) {
        Entity entity = entityDamageEvent.getEntity();
        if (entity instanceof Player) {
            Player player = (Player)entity;
            if (entityDamageEvent.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION || entityDamageEvent.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION) {
                FlyCheck.push(this.plugin.data(player), player, 2.0);
            }
        }
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void onMace(EntityDamageByEntityEvent entityDamageByEntityEvent) {
        Player player;
        Entity entity = entityDamageByEntityEvent.getDamager();
        if (entity instanceof Player && (player = (Player)entity).getInventory().getItemInMainHand().getType() == Material.MACE) {
            FlyCheck.push(this.plugin.data(player), player, 2.5);
        }
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onUse(PlayerInteractEvent playerInteractEvent) {
        if (playerInteractEvent.getAction() == Action.RIGHT_CLICK_BLOCK && playerInteractEvent.getMaterial().isBlock() && !playerInteractEvent.getMaterial().isAir()) {
            this.plugin.data((Player)playerInteractEvent.getPlayer()).placeTryTick = Bukkit.getCurrentTick();
        }
    }

    private boolean free(Player player, PlayerData playerData, int n) {
        GameMode gameMode = player.getGameMode();
        if (gameMode == GameMode.CREATIVE || gameMode == GameMode.SPECTATOR || player.getAllowFlight() || player.isFlying()) {
            playerData.flyFree = n + 10;
        } else if (player.isGliding() || player.isRiptiding() || player.isInsideVehicle() || player.isDead() || player.isSleeping() || player.hasPotionEffect(PotionEffectType.LEVITATION) || player.hasPotionEffect(PotionEffectType.SLOW_FALLING)) {
            playerData.flyFree = n + 8;
        }
        if (n < playerData.flyFree || n < playerData.specialUntil || n < playerData.exemptUntil || Vexorac.bypass((Permissible)player)) {
            return true;
        }
        AttributeInstance attributeInstance = player.getAttribute(Attribute.GRAVITY);
        return attributeInstance != null && Math.abs(attributeInstance.getValue() - 0.08) > 1.0E-4;
    }

    private static void forget(PlayerData playerData) {
        playerData.lastH = Double.NaN;
        playerData.lastDy = Double.NaN;
        playerData.edgeGround = false;
        playerData.still = 0;
        playerData.airMoves = 0;
        playerData.speedPoints = 0.0;
        playerData.flyPoints = 0.0;
        playerData.goodLoc = null;
    }

    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void onMove(PlayerMoveEvent playerMoveEvent) {
        boolean bl;
        Location location = playerMoveEvent.getFrom();
        Location location2 = playerMoveEvent.getTo();
        if (location.getWorld() != location2.getWorld()) {
            return;
        }
        double d = location2.getX() - location.getX();
        double d2 = location2.getY() - location.getY();
        double d3 = location2.getZ() - location.getZ();
        if (d == 0.0 && d2 == 0.0 && d3 == 0.0) {
            return;
        }
        Player player = playerMoveEvent.getPlayer();
        PlayerData playerData = this.plugin.data(player);
        int n = Bukkit.getCurrentTick();
        boolean bl2 = this.plugin.settings().check((CheckType)CheckType.FLY).enabled;
        boolean bl3 = this.plugin.settings().check((CheckType)CheckType.SPEED).enabled;
        if (!bl2 && !bl3 || this.free(player, playerData, n)) {
            FlyCheck.forget(playerData);
            return;
        }
        playerData.still = 0;
        if (Collision.collides(player.getWorld(), player.getBoundingBox().clone().expand(-0.05))) {
            FlyCheck.forget(playerData);
            return;
        }
        BoundingBox boundingBox = player.getBoundingBox();
        boundingBox.shift(location.getX() - boundingBox.getCenterX(), location.getY() - boundingBox.getMinY(), location.getZ() - boundingBox.getCenterZ());
        boolean bl4 = Collision.standing(player.getWorld(), boundingBox) || this.maBlokPonizej(player) || playerData.edgeGround && Math.abs(location.getY() - playerData.edgeY) < 0.001;
        double d4 = 0.42;
        double d5 = 0.0;
        if (d2 > 0.03) {
            AttributeInstance attributeInstance = player.getAttribute(Attribute.JUMP_STRENGTH);
            double d6 = attributeInstance == null ? 0.42 : attributeInstance.getValue();
            PotionEffect potionEffect = player.getPotionEffect(PotionEffectType.JUMP_BOOST);
            d4 = Math.min(0.42, d6);
            d5 = Math.max(0.42, d6) + (potionEffect == null ? 0.0 : 0.1 * (double)(potionEffect.getAmplifier() + 1));
            if (!bl4 && d2 >= d4 - 0.12 && d2 <= d5 + 0.05 && Collision.onGround(player.getWorld(), boundingBox)) {
                bl4 = true;
                d5 = 0.0;
            } else if (bl4 && d2 < d4 - 0.05) {
                BoundingBox boundingBox2 = new BoundingBox(boundingBox.getMinX(), boundingBox.getMaxY() - 0.1, boundingBox.getMinZ(), boundingBox.getMaxX(), boundingBox.getMaxY() + 0.5, boundingBox.getMaxZ());
                if (Collision.collides(player.getWorld(), boundingBox2.union(boundingBox2.clone().shift(d, 0.0, d3)))) {
                    d5 = 0.0;
                }
            }
        }
        playerData.edgeGround = bl = FlyCheck.laduje(player.getWorld(), boundingBox, d, d2, d3);
        playerData.edgeY = location2.getY();
        double[] dArray = FlyCheck.ruch(playerData, d2, Math.hypot(d, d3), bl4, bl, n, d4, d5);
        if ((bl4 || bl) && dArray[0] == 0.0) {
            playerData.flyPoints = Math.max(0.0, playerData.flyPoints - 0.2);
            playerData.speedPoints = Math.max(0.0, playerData.speedPoints - 0.3);
            return;
        }
        if (dArray[0] > 0.0 && bl2 && !Collision.nearStandableEntity(player)) {
            playerData.flyPoints += dArray[0];
            if (playerData.flyPoints >= (double)this.need(player, playerData, n)) {
                this.caught(player, playerData, n, d2);
                return;
            }
        } else {
            playerData.flyPoints = Math.max(0.0, playerData.flyPoints - 0.25);
        }
        if (dArray[1] > 0.0 && bl3 && n >= playerData.velocityExemptUntil && !this.pushed(player)) {
            playerData.speedPoints += dArray[1];
            if (playerData.speedPoints >= (double)(5 + Math.min(4, this.plugin.ping(player) / 100))) {
                playerData.speedPoints = 0.0;
                this.plugin.violations().flag(player, playerData, CheckType.SPEED, "przyspiesza w powietrzu");
                if (this.plugin.settings().check(CheckType.SPEED).b("setback", true)) {
                    this.plugin.movement().cofnij(player, playerData);
                }
            }
        } else {
            playerData.speedPoints = Math.max(0.0, playerData.speedPoints - 0.3);
        }
        if (playerData.flyPoints == 0.0 && playerData.speedPoints == 0.0) {
            playerData.goodLoc = location.clone();
        }
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onClientTick(ClientTickEndEvent clientTickEndEvent) {
        Player player = clientTickEndEvent.getPlayer();
        PlayerData playerData = this.plugin.data(player);
        Location location = player.getLocation();
        double d32 = location.getX() - playerData.stillX;
        double d22 = location.getY() - playerData.stillY;
        double d = location.getZ() - playerData.stillZ;
        if (d32 * d32 + d22 * d22 + d * d > 0.0064) {
            playerData.stillX = location.getX();
            playerData.stillY = location.getY();
            playerData.stillZ = location.getZ();
            playerData.still = 0;
            return;
        }
        if (++playerData.still % 10 != 0 || !this.plugin.settings().check((CheckType)CheckType.FLY).enabled) {
            return;
        }
        int n = Bukkit.getCurrentTick();
        if (this.free(player, playerData, n) || this.maBlokPonizej(player) || Collision.standing(player.getWorld(), player.getBoundingBox()) || Collision.nearStandableEntity(player) || Collision.collides(player.getWorld(), player.getBoundingBox().clone().expand(0.3, 0.1, 0.3))) {
            playerData.still = 0;
            return;
        }
        // 18.12: prog wiszenia podniesiony 30->100 tickow (~5 s), zeby przejsc PONAD
        // 4 s lodu na patyku (lewitacja - i tak pomijana w free) ORAZ 4 s sputania (gracz
        // zamrozony w powietrzu bez lewitacji). Prawdziwy fly wisi dluzej niz 5 s -> nadal lapany.
        // Alt-tab / zamrozony klient: ClientTickEndEvent przestaje przychodzic, wiec licznik
        // sam staje i nie zglasza. Dodatkowo pomijamy przy lagu serwera (ochrona przed falszywka).
        if (playerData.still >= 100 + Math.min(40, this.plugin.ping(player) / 50) && !this.plugin.lagging()) {
            this.caught(player, playerData, n, 0.0);
        }
    }

    /** Dodatkowe, pewne sprawdzenie podloza: czy pod graczem (do 2 kratek) jest jakikolwiek staly blok.
     *  Chroni przed falszywym "wisi w powietrzu", gdy gracz po prostu stoi na ziemi, a wbudowana
     *  detekcja kolizji zawiedzie (inne bloki serwera / Purpur). Sprawdza rogi hitboxa (~0.6 szer). */
    private boolean maBlokPonizej(Player player) {
        Location loc = player.getLocation();
        World w = loc.getWorld();
        if (w == null) {
            return false;
        }
        double[] off = new double[]{-0.3, 0.0, 0.3};
        for (int dy = 0; dy >= -1; --dy) {
            for (double ox : off) {
                for (double oz : off) {
                    int bx = (int)Math.floor(loc.getX() + ox);
                    int by = (int)Math.floor((loc.getY() - 0.02) + (double)dy);
                    int bz = (int)Math.floor(loc.getZ() + oz);
                    Material m = w.getBlockAt(bx, by, bz).getType();
                    if (!m.isAir() && m.isSolid()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private int need(Player player, PlayerData playerData, int n) {
        while (!playerData.flyCaught.isEmpty() && n - playerData.flyCaught.peekFirst() > 200) {
            playerData.flyCaught.removeFirst();
        }
        int n2 = (playerData.flyCaught.isEmpty() ? 6 : 3) + Math.min(8, this.plugin.ping(player) / 50);
        if (n - playerData.placeTryTick < 20) {
            n2 += 4;
        }
        return n2;
    }

    private boolean pushed(Player player) {
        for (Entity entity : player.getNearbyEntities(0.6, 0.6, 0.6)) {
            if (!(entity instanceof LivingEntity)) continue;
            return true;
        }
        return false;
    }

    private void caught(Player player, PlayerData playerData, int n, double d) {
        playerData.flyPoints = 0.0;
        playerData.still = 0;
        playerData.flyCaught.addLast(n);
        while (n - playerData.flyCaught.peekFirst() > 200) {
            playerData.flyCaught.removeFirst();
        }
        int n2 = playerData.flyCaught.size();
        this.plugin.violations().flag(player, playerData, CheckType.FLY, d > 0.05 ? "wznosi si\u0119 w powietrzu" : (d > -0.05 ? "wisi w powietrzu" : "za wolno spada"), n2 >= 3);
        if (this.plugin.settings().check(CheckType.FLY).b("setback", true)) {
            this.plugin.movement().cofnij(player, playerData);
        }
    }
}

