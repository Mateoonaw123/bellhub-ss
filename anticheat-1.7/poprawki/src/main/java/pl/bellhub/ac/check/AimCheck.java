/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.bukkit.Bukkit
 *  org.bukkit.GameMode
 *  org.bukkit.Location
 *  org.bukkit.entity.Entity
 *  org.bukkit.entity.LivingEntity
 *  org.bukkit.entity.Player
 *  org.bukkit.event.EventHandler
 *  org.bukkit.event.EventPriority
 *  org.bukkit.event.Listener
 *  org.bukkit.event.player.PlayerMoveEvent
 *  org.bukkit.permissions.Permissible
 *  org.bukkit.plugin.Plugin
 *  org.bukkit.util.BoundingBox
 *  org.bukkit.util.Vector
 */
package pl.bellhub.ac.check;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.permissions.Permissible;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.Settings;
import pl.bellhub.ac.check.CheckType;
import pl.bellhub.ac.check.Sledzenie;
import pl.bellhub.ac.check.Widok;

public final class AimCheck
implements Listener {
    private static final double MIN_STEP = 0.001;
    private final BellHubAC plugin;

    public AimCheck(BellHubAC bellHubAC) {
        this.plugin = bellHubAC;
    }

    private boolean active(Player player) {
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
        return checkSettings.enabled && player.getGameMode() != GameMode.CREATIVE && player.getGameMode() != GameMode.SPECTATOR && !BellHubAC.bypass((Permissible)player) && player.getPing() <= this.plugin.settings().maxPing;
    }

    @EventHandler(priority=EventPriority.MONITOR, ignoreCancelled=true)
    public void onLook(PlayerMoveEvent playerMoveEvent) {
        boolean bl;
        Player player = playerMoveEvent.getPlayer();
        float f = playerMoveEvent.getFrom().getPitch();
        float f2 = playerMoveEvent.getTo().getPitch();
        double d = Math.abs(Sledzenie.wrap(playerMoveEvent.getTo().getYaw() - playerMoveEvent.getFrom().getYaw()));
        double d2 = Math.abs(f2 - f);
        if (d < 0.01 && d2 < 0.01 || !this.active(player)) {
            return;
        }
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
        if (!checkSettings.b("gcd-enabled", true)) {
            return;
        }
        PlayerData playerData = this.plugin.data(player);
        int n = Bukkit.getCurrentTick();
        boolean bl2 = bl = n - playerData.aimTargetTick <= 60;
        if (d2 >= 0.01 && d2 <= 20.0 && (double)Math.abs(f2) <= 89.5 && (double)Math.abs(f) <= 89.5) {
            this.step(player, playerData, n, bl, bl ? playerData.aimPitch : playerData.aimPitchCalm, d2, false, checkSettings);
        }
        if (d >= 0.01 && d <= 12.0) {
            this.step(player, playerData, n, bl, bl ? playerData.aimYaw : playerData.aimYawCalm, d, true, checkSettings);
        }
    }

    private void step(Player player, PlayerData playerData, int n, boolean bl, ArrayDeque<Double> arrayDeque, double d, boolean bl2, Settings.CheckSettings checkSettings) {
        int n2;
        arrayDeque.addLast(d);
        if (arrayDeque.size() < (int)checkSettings.d("gcd-samples", 25.0)) {
            return;
        }
        boolean bl3 = AimCheck.mouseStep(arrayDeque) > 0.0;
        arrayDeque.clear();
        int n3 = n2 = bl2 ? 1 : 0;
        if (!bl) {
            playerData.aimClean[n2] = bl3 ? Math.min(20, playerData.aimClean[n2] + 1) : 0;
            return;
        }
        if (bl3) {
            playerData.aimFails[n2] = Math.max(0, playerData.aimFails[n2] - 1);
            return;
        }
        int n4 = n2;
        int n5 = playerData.aimFails[n4] + 1;
        playerData.aimFails[n4] = n5;
        int n6 = n5;
        int n7 = (int)Math.max(6.0, checkSettings.d("gcd-fails", 3.0));
        boolean bl4 = playerData.aimClean[n2] >= 4;
        this.plugin.debug(player, "<red>[aim] obroty w " + (bl2 ? "bok" : "pionie") + " nie pasuj\u0105 do myszki (licznik " + n6 + "/" + n7 + (bl4 ? ", poza walk\u0105 pasuj\u0105" : "") + ")");
        if (n6 < n7) {
            return;
        }
        playerData.aimFails[n2] = 0;
        if (bl4) {
            this.flag(player, playerData, n, "aim assist: w walce obroty nie s\u0105 z myszki", true);
        } else if (!bl2) {
            this.flag(player, playerData, n, "obroty bez kroku myszki (wyliczane przez cheata)", false);
        }
    }

    static double[][] cele(PlayerData playerData) {
        double[][] dArrayArray = new double[Math.min(11, playerData.history.size())][];
        Iterator<PlayerData.Snapshot> iterator = playerData.history.descendingIterator();
        for (int i = 0; i < dArrayArray.length; ++i) {
            BoundingBox boundingBox = iterator.next().box();
            dArrayArray[i] = new double[]{boundingBox.getCenterX(), boundingBox.getCenterZ()};
        }
        return dArrayArray;
    }

    private void assist(Player player, PlayerData playerData, LivingEntity livingEntity, int n) {
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
        if (!checkSettings.b("assist-enabled", true) || !(livingEntity instanceof Player)) {
            return;
        }
        Player player2 = (Player)livingEntity;
        double[][] dArray = AimCheck.cele(this.plugin.data(player2));
        Location location = player.getLocation();
        double d = Math.hypot(location.getX() - player2.getX(), location.getZ() - player2.getZ());
        if (d < 1.5 || d > 6.0) {
            playerData.aimAssist.przerwa();
            return;
        }
        int n2 = playerData.aimAssist.tick(location.getX(), location.getZ(), location.getYaw(), dArray, checkSettings.d("assist-min-move", 3.0), checkSettings.d("assist-error", 0.8));
        if (n2 >= 0 && n % 20 == 0) {
            this.plugin.debug(player, "<gray>[aim] dok\u0142adno\u015b\u0107 w ruchu: " + n2 + "/" + playerData.aimAssist.prob());
        }
        if ((double)n2 >= Math.max(57.0, checkSettings.d("assist-hits", 54.0))) {
            playerData.aimAssist.reset();
            this.flag(player, playerData, n, "aim assist: celownik klei si\u0119 do gracza (" + n2 + "/" + playerData.aimAssist.prob() + ")", true);
        }
    }

    static double mouseStep(Collection<Double> collection) {
        double[] dArray = collection.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        for (int i = 0; i < Math.min(3, dArray.length); ++i) {
            double d;
            for (int j = 1; j <= 20 && !((d = dArray[i] / (double)j) < 0.001); ++j) {
                int n = 0;
                for (double d2 : dArray) {
                    double d3 = d2 / d;
                    if (!(Math.abs(d3 - Math.rint(d3)) < 0.05)) continue;
                    ++n;
                }
                if (!((double)n >= 0.85 * (double)dArray.length)) continue;
                return d;
            }
        }
        return -1.0;
    }

    public boolean onAttack(Player player, PlayerData playerData, LivingEntity livingEntity, int n) {
        Vector vector;
        double d;
        if (!this.active(player)) {
            return false;
        }
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
        if (playerData.aimTarget != livingEntity.getEntityId()) {
            playerData.aimTarget = livingEntity.getEntityId();
            playerData.aimLock.clear();
            playerData.aimPrevToTarget = null;
            playerData.aimAssist.reset();
        }
        playerData.aimTargetTick = n;
        boolean bl = false;
        if (!player.isGliding() && playerData.curLookDir != null && (d = Math.toDegrees((vector = player.getEyeLocation().getDirection()).angle(playerData.curLookDir))) >= Math.max(80.0, checkSettings.d("snap-angle", 45.0))) {
            playerData.aimSnapDir = vector.clone();
            playerData.aimSnapTick = n;
            this.plugin.debug(player, "<yellow>[aim] celownik skoczy\u0142 na cel o " + (int)d + "\u00b0 przy ciosie");
            if (d >= Math.max(150.0, checkSettings.d("snap-cancel-angle", 90.0)) && playerData.aimSnapBacks > 0 && n - playerData.aimSnapBackTick <= 200) {
                bl = true;
                this.plugin.debug(player, "<red>[aim] cios zablokowany (skok celownika " + (int)d + "\u00b0)");
            }
        }
        if (n < playerData.aimBlockUntil) {
            bl = true;
            this.plugin.debug(player, "<red>[aim] cios zablokowany (wykryta aura)");
        }
        return bl;
    }

    private void flag(Player player, PlayerData playerData, int n, String string, boolean bl) {
        long l;
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
        // 1.7.6: blokade ciosow ustawia ViolationManager dopiero po potwierdzeniu
        if ((l = System.currentTimeMillis()) - playerData.lastAimFlag < 1000L) {
            return;
        }
        playerData.lastAimFlag = l;
        this.plugin.violations().flag(player, playerData, CheckType.AIM, string, bl);
    }

    private void reakcja(Player player, PlayerData playerData, int n, boolean bl) {
        double[] dArray;
        int n2;
        ArrayList player22h;
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
        Player player3 = null;
        if (checkSettings.b("reaction-enabled", true) && this.active(player) && !bl && n - playerData.hitTick <= 60 && !player.isGliding()) {
            for (Player player22 : player.getWorld().getPlayers()) {
                if (player22.getEntityId() != playerData.hitEntity) continue;
                player3 = player22;
                break;
            }
        }
        int n3 = n2 = player3 == null ? -1 : player3.getEntityId();
        if (n2 != playerData.aimCel) {
            playerData.aimCel = n2;
            playerData.klatki.clear();
            playerData.reakcja.przerwa();
            playerData.reakcjaPoz = null;
        }
        if (player3 == null) {
            return;
        }
        player22h = new ArrayList(this.plugin.data(player3).history);
        int n4 = this.plugin.tickNow();
        PlayerData.Klatka klatka = playerData.klatki.poll();
        while (klatka != null) {
            if (klatka.widok().cel() == n2) {
                double[] dArray2 = Widok.pozycja(klatka.widok(), arg_0 -> AimCheck.cfrL_reakcja_0(player22h, n4, arg_0), n4);
                dArray = playerData.reakcjaPoz;
                playerData.reakcjaPoz = dArray2;
                double d = dArray2 == null ? 0.0 : Math.hypot(dArray2[0] - klatka.x(), dArray2[2] - klatka.z());
                PlayerData.Klatka klatka2 = playerData.reakcjaKlatka;
                playerData.reakcjaKlatka = klatka;
                if (dArray == null || klatka2 == null || d < 0.5 || d > 6.0) {
                    playerData.reakcja.przerwa();
                } else {
                    double d2 = AimCheck.kat(dArray2, klatka);
                    double d3 = AimCheck.kat(dArray, klatka);
                    double d4 = AimCheck.kat(dArray, klatka2);
                    playerData.reakcja.tick(klatka.yaw(), d2, d3, d4);
                    if (this.plugin.debugging(player)) {
                        this.nagraj(player, playerData, klatka.yaw(), d2, d3, d4, d);
                    }
                }
            }
            klatka = playerData.klatki.poll();
        }
        if (n % 20 != 0) {
            return;
        }
        double d = playerData.reakcja.wzor();
        if (d >= Math.max(0.995, checkSettings.d("formula", 0.99))) {
            playerData.reakcja.reset();
            playerData.reakcjaPoz = null;
            this.flag(player, playerData, n, "aim assist: celownik prowadzony przez program", true);
            return;
        }
        if (playerData.reakcja.ile() < 100) {
            return;
        }
        dArray = playerData.reakcja.wynik();
        this.plugin.debug(player, "<gray>[aim] reakcja: " + Math.round(dArray[0] * 100.0) + "% od razu, pewno\u015b\u0107 " + (double)Math.round(dArray[1] * 10.0) / 10.0 + ", wz\u00f3r " + (double)Math.round(d * 1000.0) / 1000.0);
        if (dArray[1] < Math.max(12.0, checkSettings.d("reaction-certainty", 8.0)) || dArray[0] < checkSettings.d("reaction-part", 0.5)) {
            return;
        }
        playerData.reakcja.reset();
        playerData.reakcjaPoz = null;
        this.flag(player, playerData, n, "aim assist: celownik reaguje szybciej ni\u017c cz\u0142owiek", true);
    }

    private void nagraj(Player player, PlayerData playerData, double d, double d2, double d3, double d4, double d5) {
        playerData.nagranie.append(String.format(Locale.US, "%d;%.3f;%.3f;%.3f;%.3f;%.2f%n", this.plugin.tickNow(), d, d2, d3, d4, d5));
        if (playerData.nagranie.length() < 4000) {
            return;
        }
        String string = playerData.nagranie.toString();
        String string2 = player.getName().replaceAll("[^A-Za-z0-9_]", "_");
        playerData.nagranie.setLength(0);
        Bukkit.getScheduler().runTaskAsynchronously((Plugin)this.plugin, () -> {
            try {
                Path path = this.plugin.getDataFolder().toPath().resolve("nagrania").resolve(string2 + ".csv");
                Files.createDirectories(path.getParent(), new FileAttribute[0]);
                if (Files.exists(path, new LinkOption[0]) && Files.size(path) > 5000000L) {
                    return;
                }
                Files.writeString(path, (CharSequence)string, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            catch (IOException iOException) {
                this.plugin.getLogger().warning("Nie zapisano nagrania: " + iOException.getMessage());
            }
        });
    }

    private static double kat(double[] dArray, PlayerData.Klatka klatka) {
        return Math.toDegrees(Math.atan2(-(dArray[0] - klatka.x()), dArray[2] - klatka.z()));
    }

    public void tick(Player player, PlayerData playerData, int n, boolean bl2) {
        double d;
        this.reakcja(player, playerData, n, bl2);
        if (!this.active(player) || bl2 || n - playerData.aimTargetTick > 60) {
            playerData.aimLock.clear();
            playerData.aimPrevToTarget = null;
            playerData.aimSnapDir = null;
            return;
        }
        Settings.CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
        Vector vector = player.getLocation().getDirection();
        if (playerData.aimSnapDir != null && n - playerData.aimSnapTick >= 1) {
            double d2 = Math.toDegrees(vector.angle(playerData.aimSnapDir));
            if (d2 >= Math.max(80.0, checkSettings.d("snap-angle", 45.0)) * 0.75) {
                if (n - playerData.aimSnapBackTick > 200) {
                    playerData.aimSnapBacks = 0;
                }
                playerData.aimSnapBackTick = n;
                int n2 = ++playerData.aimSnapBacks;
                int n3 = (int)Math.max(5.0, checkSettings.d("snap-backs", 3.0));
                this.plugin.debug(player, "<red>[aim] celownik wr\u00f3ci\u0142 po ciosie o " + (int)d2 + "\u00b0 (licznik " + n2 + "/" + n3 + ")");
                if (n2 >= n3) {
                    playerData.aimSnapBacks = 0;
                    this.flag(player, playerData, n, "celownik skacze na cel tylko na cios (silent aim)", true);
                }
            }
            playerData.aimSnapDir = null;
        }
        if (player.isGliding()) {
            playerData.aimPrevToTarget = null;
            return;
        }
        Entity entity = null;
        LivingEntity livingEntity;
        java.util.Iterator<Entity> itE = player.getNearbyEntities(7.0, 7.0, 7.0).iterator();
        while (itE.hasNext()) {
            Entity entity2 = (Entity)itE.next();
            if (entity2.getEntityId() != playerData.aimTarget) continue;
            entity = entity2;
            break;
        }
        if (!(entity instanceof LivingEntity) || (livingEntity = (LivingEntity)entity).isDead()) {
            playerData.aimPrevToTarget = null;
            return;
        }
        this.assist(player, playerData, livingEntity, n);
        Vector vector2 = livingEntity.getBoundingBox().getCenter().subtract(player.getEyeLocation().toVector());
        double d3 = vector2.length();
        if (d3 < 1.0 || d3 > 6.0) {
            playerData.aimPrevToTarget = null;
            return;
        }
        Vector vector3 = vector2.normalize();
        if (playerData.aimPrevToTarget != null && (d = Math.toDegrees(vector3.angle(playerData.aimPrevToTarget))) >= checkSettings.d("lock-min-target-move", 5.0)) {
            double d4 = Math.toDegrees(vector.angle(vector3));
            playerData.aimLock.addLast(d4 <= Math.min(1.0, checkSettings.d("lock-max-error", 1.5)));
            while (playerData.aimLock.size() > 20) {
                playerData.aimLock.removeFirst();
            }
            long l = playerData.aimLock.stream().filter(bl -> bl).count();
            if (playerData.aimLock.size() >= 15 && (double)l >= Math.max(14.0, checkSettings.d("lock-ticks", 12.0))) {
                playerData.aimLock.clear();
                this.flag(player, playerData, n, "celownik przyklejony do \u015brodka celu (" + l + " tick\u00f3w)", true);
            }
        }
        playerData.aimPrevToTarget = vector3;
    }

    private static /* synthetic */ double[] cfrL_reakcja_0(ArrayList arrayList, int n, int n2) {
        int n3 = arrayList.size() - 1 - (n - n2);
        if (n3 < 0 || n3 >= arrayList.size()) {
            return null;
        }
        BoundingBox boundingBox = ((PlayerData.Snapshot)arrayList.get(n3)).box();
        return new double[]{boundingBox.getCenterX(), boundingBox.getMinY(), boundingBox.getCenterZ()};
    }
}

