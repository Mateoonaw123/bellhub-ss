/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.bukkit.Bukkit
 *  org.bukkit.FluidCollisionMode
 *  org.bukkit.GameMode
 *  org.bukkit.Location
 *  org.bukkit.Material
 *  org.bukkit.attribute.Attribute
 *  org.bukkit.attribute.AttributeInstance
 *  org.bukkit.entity.LivingEntity
 *  org.bukkit.entity.Player
 *  org.bukkit.event.EventHandler
 *  org.bukkit.event.EventPriority
 *  org.bukkit.event.Listener
 *  org.bukkit.event.entity.EntityDamageByEntityEvent
 *  org.bukkit.event.entity.EntityDamageEvent$DamageCause
 *  org.bukkit.event.player.PlayerAnimationEvent
 *  org.bukkit.event.player.PlayerAnimationType
 *  org.bukkit.event.player.PlayerItemHeldEvent
 *  org.bukkit.inventory.ItemStack
 *  org.bukkit.permissions.Permissible
 *  org.bukkit.util.BoundingBox
 *  org.bukkit.util.RayTraceResult
 *  org.bukkit.util.Vector
 */
package pl.bellhub.ac.check;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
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
import org.bukkit.permissions.Permissible;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.Settings;
import pl.bellhub.ac.check.CheckType;

public final class CombatExtraCheck
implements Listener {
    private final BellHubAC plugin;

    public CombatExtraCheck(BellHubAC bellHubAC) {
        this.plugin = bellHubAC;
    }

    private boolean skip(Player player) {
        return player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR || BellHubAC.bypass((Permissible)player);
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onSwing(PlayerAnimationEvent playerAnimationEvent) {
        if (playerAnimationEvent.getAnimationType() != PlayerAnimationType.ARM_SWING) {
            return;
        }
        this.plugin.data((Player)playerAnimationEvent.getPlayer()).lastSwingTick = Bukkit.getCurrentTick();
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void onSlot(PlayerItemHeldEvent playerItemHeldEvent) {
        Player player = playerItemHeldEvent.getPlayer();
        PlayerData playerData = this.plugin.data(player);
        int n = Bukkit.getCurrentTick();
        if (playerData.swapHitTick > 0 && n - playerData.swapHitTick <= 2 && playerItemHeldEvent.getNewSlot() == playerData.swapFromSlot) {
            playerData.swapHitTick = -1000;
            Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.WEAPONSWAP);
            if (n - playerData.swapCountTick > 400) {
                playerData.swapCount = 0;
            }
            playerData.swapCountTick = n;
            int n2 = ++playerData.swapCount;
            int n3 = (int)checkSettings.d("swaps", 3.0);
            this.plugin.debug(player, "<red>[swap] zmiana broni + cios + powrot w " + (n - playerData.slotTick + 0) + " tickach (licznik " + n2 + "/" + n3 + ")");
            if (n2 >= n3) {
                playerData.swapCount = 0;
                playerData.swapBlockUntil = n + (int)checkSettings.d("block-ticks", 200.0);
                this.plugin.violations().flag(player, playerData, CheckType.WEAPONSWAP, "automatyczna zmiana broni do ciosu (" + playerData.swapWeapon + ")");
            }
        }
        playerData.prevSlot = playerItemHeldEvent.getPreviousSlot();
        playerData.slotTick = n;
    }

    @EventHandler(priority=EventPriority.HIGH, ignoreCancelled=true)
    public void onAttack(EntityDamageByEntityEvent entityDamageByEntityEvent) {
        Player player;
        Object object;
        block10: {
            block9: {
                if (entityDamageByEntityEvent.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
                    return;
                }
                object = entityDamageByEntityEvent.getDamager();
                if (!(object instanceof Player)) break block9;
                player = (Player)object;
                object = entityDamageByEntityEvent.getEntity();
                if (object instanceof LivingEntity) break block10;
            }
            return;
        }
        LivingEntity livingEntity = (LivingEntity)object;
        if (this.skip(player)) {
            return;
        }
        object = this.plugin.data(player);
        int n = Bukkit.getCurrentTick();
        if (!((PlayerData)object).realHit(livingEntity.getEntityId(), n)) {
            return;
        }
        if (this.wallHit(player, (PlayerData)object, livingEntity, n)) {
            entityDamageByEntityEvent.setCancelled(true);
        }
        if (this.weaponSwap(player, (PlayerData)object, livingEntity, n)) {
            entityDamageByEntityEvent.setCancelled(true);
        }
        if (this.triggerBot(player, (PlayerData)object, livingEntity, n)) {
            entityDamageByEntityEvent.setCancelled(true);
        }
    }

    private boolean wallHit(Player player, PlayerData playerData, LivingEntity livingEntity, int n) {
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.WALLHIT);
        if (!checkSettings.enabled || player.getPing() > this.plugin.settings().maxPing) {
            return false;
        }
        Location location = player.getEyeLocation();
        ArrayList<BoundingBox> arrayList = new ArrayList<BoundingBox>();
        arrayList.add(livingEntity.getBoundingBox());
        if (livingEntity instanceof Player) {
            PlayerData.Snapshot snapshot;
            Player player2 = (Player)livingEntity;
            Iterator iterator = this.plugin.data((Player)player2).history.descendingIterator();
            long l = System.currentTimeMillis();
            long l2 = Math.min(400, player.getPing()) + 250;
            int n2 = 0;
            while (iterator.hasNext() && l - (snapshot = (PlayerData.Snapshot)iterator.next()).timeMs() <= l2) {
                if (n2 % 2 == 1) {
                    arrayList.add(snapshot.box());
                }
                ++n2;
            }
        }
        for (BoundingBox boundingBox : arrayList) {
            if (CombatExtraCheck.hidden(player, location, boundingBox)) continue;
            return false;
        }
        if (n - playerData.wallTick > 200) {
            playerData.wallCount = 0;
        }
        playerData.wallTick = n;
        int n3 = ++playerData.wallCount;
        int n4 = (int)checkSettings.d("hits", 3.0);
        this.plugin.debug(player, "<red>[\u015bcian\u0105] cios w cel calkiem zasloniety blokami - zablokowany (licznik " + n3 + "/" + n4 + ")");
        if (n3 >= n4) {
            this.plugin.violations().flag(player, playerData, CheckType.WALLHIT, "bije przez \u015bcian\u0119", (double)n3 >= checkSettings.d("blatant-hits", 6.0));
        }
        return checkSettings.b("cancel-hits", true);
    }

    static boolean hidden(Player player, Location location, BoundingBox boundingBox) {
        Vector vector = location.toVector();
        if (boundingBox.contains(vector)) {
            return false;
        }
        BoundingBox boundingBox2 = boundingBox.clone().expand(-0.02);
        for (int i = 4; i >= 0; --i) {
            for (int j = 0; j < 3; ++j) {
                for (int k = 0; k < 3; ++k) {
                    Vector vector2 = new Vector(boundingBox2.getMinX() + boundingBox2.getWidthX() * (double)j / 2.0, boundingBox2.getMinY() + boundingBox2.getHeight() * (double)i / 4.0, boundingBox2.getMinZ() + boundingBox2.getWidthZ() * (double)k / 2.0).subtract(vector);
                    double d = vector2.length();
                    if (d < 0.01) {
                        return false;
                    }
                    RayTraceResult rayTraceResult = player.getWorld().rayTraceBlocks(location, vector2.normalize(), d, FluidCollisionMode.NEVER, true);
                    if (rayTraceResult != null && rayTraceResult.getHitBlock() != null && !(rayTraceResult.getHitPosition().distance(vector) < 0.05)) continue;
                    return false;
                }
            }
        }
        return true;
    }

    private boolean weaponSwap(Player player, PlayerData playerData, LivingEntity livingEntity, int n) {
        boolean bl;
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.WEAPONSWAP);
        if (!checkSettings.enabled) {
            return false;
        }
        ItemStack itemStack = player.getInventory().getItemInMainHand();
        String string = itemStack.getType().name();
        boolean bl2 = string.endsWith("_AXE");
        boolean bl3 = bl = itemStack.getType() == Material.MACE;
        if (playerData.slotTick == n && (bl2 || bl)) {
            Player player2;
            playerData.swapHitTick = n;
            playerData.swapFromSlot = playerData.prevSlot;
            playerData.swapWeapon = bl ? "mace" : (livingEntity instanceof Player && (player2 = (Player)livingEntity).isBlocking() ? "siekiera na tarcze" : "siekiera");
            this.plugin.debug(player, "<yellow>[swap] " + playerData.swapWeapon + " wyjeta w ticku ciosu");
        }
        if (n < playerData.swapBlockUntil && playerData.slotTick >= n - 1 && (bl2 || bl)) {
            this.plugin.debug(player, "<red>[swap] cios zablokowany (wykryta automatyczna zmiana broni)");
            return true;
        }
        return false;
    }

    public void tick(Player player, PlayerData playerData, int n) {
        boolean bl;
        if (playerData.trigTarget == null || n - playerData.trigTargetTick > 100) {
            playerData.trigOnSince = -1;
            return;
        }
        LivingEntity livingEntity = (LivingEntity)playerData.trigTarget.get();
        if (livingEntity == null || livingEntity.isDead() || livingEntity.getWorld() != player.getWorld()) {
            playerData.trigOnSince = -1;
            return;
        }
        Vector vector = player.getEyeLocation().toVector();
        BoundingBox boundingBox = livingEntity.getBoundingBox();
        boolean bl2 = bl = boundingBox.contains(vector) || boundingBox.rayTrace(vector, player.getLocation().getDirection(), 6.0) != null;
        if (bl && playerData.trigOnSince < 0) {
            playerData.trigOnSince = n;
        }
        if (!bl) {
            playerData.trigOnSince = -1;
        }
    }

    private boolean triggerBot(Player player, PlayerData playerData, LivingEntity livingEntity, int n2) {
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.TRIGGERBOT);
        boolean bl2 = false;
        if (checkSettings.enabled && playerData.trigTarget != null && playerData.trigTarget.get() == livingEntity && playerData.trigOnSince >= 0 && player.getPing() <= this.plugin.settings().maxPing) {
            AttributeInstance attributeInstance = player.getAttribute(Attribute.ATTACK_SPEED);
            double d = attributeInstance == null ? 12.0 : 20.0 / Math.max(0.1, attributeInstance.getValue());
            int n3 = playerData.lastSwingTick + (int)Math.ceil(d);
            if (false) { // 1.7.6: wylaczone - lapalo spam-klikajacych graczy
                playerData.trigEnter.addLast(n2 - playerData.trigOnSince <= 1);
                while (playerData.trigEnter.size() > 10) {
                    playerData.trigEnter.removeFirst();
                }
                if (playerData.trigEnter.size() == 10 && playerData.trigEnter.stream().filter(bl -> bl).count() >= 9L) {
                    playerData.trigEnter.clear();
                    playerData.trigBlockUntil = n2 + (int)checkSettings.d("block-ticks", 100.0);
                    this.plugin.violations().flag(player, playerData, CheckType.TRIGGERBOT, "bije w chwili, gdy celownik dotknie celu");
                }
            }
            if (d >= 8.0 && playerData.trigOnSince <= n3 - 5 && n2 >= n3 - 1) {
                int n4 = n2 - n3;
                playerData.trigDelays.addLast(n4);
                while (playerData.trigDelays.size() > Math.max(20, (int)checkSettings.d("samples", 12.0))) {
                    playerData.trigDelays.removeFirst();
                }
                long l = playerData.trigDelays.stream().filter(n -> n >= -1 && n <= 1).count();
                this.plugin.debug(player, "<gray>[trigger] cios " + n4 + " tick po na\u0142adowaniu broni (idealnych " + l + "/" + playerData.trigDelays.size() + ")");
                if (playerData.trigDelays.size() >= Math.max(20, (int)checkSettings.d("samples", 12.0)) && (double)l >= Math.max(19.0, checkSettings.d("perfect", 11.0))) {
                    playerData.trigDelays.clear();
                    this.plugin.violations().flag(player, playerData, CheckType.TRIGGERBOT, "ciosy zawsze idealnie w momencie na\u0142adowania");
                }
            }
        }
        if (n2 < playerData.trigBlockUntil) {
            this.plugin.debug(player, "<red>[trigger] cios zablokowany (wykryty TriggerBot)");
            bl2 = true;
        }
        playerData.trigTarget = new WeakReference<LivingEntity>(livingEntity);
        playerData.trigTargetTick = n2;
        return bl2;
    }
}

