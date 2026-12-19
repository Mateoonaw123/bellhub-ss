/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.bukkit.GameMode
 *  org.bukkit.Location
 *  org.bukkit.Material
 *  org.bukkit.World
 *  org.bukkit.attribute.Attribute
 *  org.bukkit.attribute.AttributeInstance
 *  org.bukkit.entity.Player
 *  org.bukkit.event.player.PlayerTeleportEvent$TeleportCause
 *  org.bukkit.permissions.Permissible
 *  org.bukkit.util.BoundingBox
 */
package pl.bellhub.ac.check;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.permissions.Permissible;
import org.bukkit.util.BoundingBox;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.Settings;
import pl.bellhub.ac.check.CheckType;

public final class NoSlowCheck {
    private static final int WINDOW = 10;
    private final BellHubAC plugin;

    public NoSlowCheck(BellHubAC bellHubAC) {
        this.plugin = bellHubAC;
    }

    public void tick(Player player, PlayerData playerData, int n, boolean bl) {
        double d;
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.NOSLOW);
        Object object = null;
        if (checkSettings.enabled && !this.exempt(player, playerData, n, bl)) {
            if (this.inCobweb(player.getWorld(), player.getBoundingBox())) {
                object = "paj\u0119czyna";
            } else if (player.isHandRaised() && player.getActiveItemUsedTime() >= 10) {
                object = "u\u017cywa " + this.itemName(player);
            }
        }
        if (object == null || !((String)object).equals(playerData.noSlowMode)) {
            playerData.noSlowPath.clear();
            playerData.noSlowMode = (String)object;
            if (object == null) {
                return;
            }
        }
        playerData.noSlowPath.addLast(player.getLocation());
        while (playerData.noSlowPath.size() > 21) {
            playerData.noSlowPath.removeFirst();
        }
        if (playerData.noSlowPath.size() < 21) {
            return;
        }
        Location location = playerData.noSlowPath.peekFirst();
        Location location2 = playerData.noSlowPath.peekLast();
        double d2 = Math.hypot(location2.getX() - location.getX(), location2.getZ() - location.getZ()) * 1.0;
        AttributeInstance attributeInstance = player.getAttribute(Attribute.MOVEMENT_SPEED);
        double d3 = d = attributeInstance == null ? 0.1 : attributeInstance.getValue();
        if (player.isSprinting()) {
            d /= 1.3;
        }
        double d4 = Math.max(1.0, d / 0.1);
        double d5 = (((String)object).equals("paj\u0119czyna") ? checkSettings.d("max-speed-cobweb", 2.0) : Math.max(3.2, checkSettings.d("max-speed-using-item", 2.5))) * d4 * this.plugin.tempo();
        if (d2 > d5 + 0.3) { // 1.7.6: 3.2 kr/s przy jedzeniu dozwolone + zapas pomiaru
            double d6 = playerData.addBuffer(CheckType.NOSLOW, 1.0);
            if (d6 >= 3.0 && checkSettings.b("setback", true)) {
                Location location3 = location.clone();
                location3.setYaw(player.getLocation().getYaw());
                location3.setPitch(player.getLocation().getPitch());
                player.teleport(location3, PlayerTeleportEvent.TeleportCause.PLUGIN);
            }
            playerData.noSlowPath.clear();
            if (d6 >= 3.0) {
                playerData.setBuffer(CheckType.NOSLOW, 1.5);
                this.plugin.violations().flag(player, playerData, CheckType.NOSLOW, String.format("%s: %.1f kratki/s (max %.1f)", object, d2, d5));
            }
        } else if (n % 20 == 0) {
            playerData.addBuffer(CheckType.NOSLOW, -0.25);
        }
    }

    private boolean exempt(Player player, PlayerData playerData, int n, boolean bl) {
        GameMode gameMode = player.getGameMode();
        return gameMode == GameMode.CREATIVE || gameMode == GameMode.SPECTATOR || player.getAllowFlight() || player.isFlying() || player.isGliding() || player.isRiptiding() || player.isInsideVehicle() || player.isDead() || bl || player.getPing() > this.plugin.settings().maxPing || BellHubAC.bypass((Permissible)player) || n < playerData.exemptUntil || n < playerData.velocityExemptUntil || n < playerData.iceUntil || n < playerData.vehicleUntil || n < playerData.glideUntil || n - playerData.lastDamagedTick < 30;
    }

    private boolean inCobweb(World world, BoundingBox boundingBox) {
        BoundingBox boundingBox2 = boundingBox.clone().expand(-0.05);
        for (int i = (int)Math.floor(boundingBox2.getMinX()); i <= (int)Math.floor(boundingBox2.getMaxX()); ++i) {
            for (int j = (int)Math.floor(boundingBox2.getMinY()); j <= (int)Math.floor(boundingBox2.getMaxY()); ++j) {
                for (int k = (int)Math.floor(boundingBox2.getMinZ()); k <= (int)Math.floor(boundingBox2.getMaxZ()); ++k) {
                    if (!world.isChunkLoaded(i >> 4, k >> 4) || world.getBlockAt(i, j, k).getType() != Material.COBWEB) continue;
                    return true;
                }
            }
        }
        return false;
    }

    private String itemName(Player player) {
        Material material = player.getActiveItem().getType();
        return switch (material) {
            case Material.GOLDEN_APPLE -> "refa";
            case Material.ENCHANTED_GOLDEN_APPLE -> "koxa";
            case Material.BOW, Material.CROSSBOW -> "luku";
            case Material.SHIELD -> "tarczy";
            case Material.POTION -> "mikstury";
            default -> material.name().toLowerCase();
        };
    }
}

