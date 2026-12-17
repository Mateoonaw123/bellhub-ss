/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.kyori.adventure.text.Component
 *  net.kyori.adventure.text.event.ClickEvent
 *  net.kyori.adventure.text.event.HoverEvent
 *  net.kyori.adventure.text.event.HoverEventSource
 *  net.kyori.adventure.text.minimessage.MiniMessage
 *  org.bukkit.Bukkit
 *  org.bukkit.command.CommandSender
 *  org.bukkit.entity.Player
 *  org.bukkit.permissions.Permissible
 *  org.bukkit.plugin.Plugin
 */
package pl.bellhub.ac;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.event.HoverEventSource;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permissible;
import org.bukkit.plugin.Plugin;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.Settings;
import pl.bellhub.ac.check.CheckType;
import pl.bellhub.ac.util.Kolory;

public final class ViolationManager {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int LOG_QUEUE_MAX = 5000;
    private static final long LOG_FILE_MAX = 0xA00000L;
    private final BellHubAC plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private final ConcurrentLinkedQueue<String> logQueue = new ConcurrentLinkedQueue();
    private final AtomicInteger logSize = new AtomicInteger();
    public final Set<UUID> alertsDisabled = new HashSet<UUID>();
    private static final Set<CheckType> LAGODNE = EnumSet.of(CheckType.AIM, new CheckType[]{CheckType.INVMOVE, CheckType.BLINK, CheckType.NOFALL, CheckType.FLY, CheckType.TIMER, CheckType.REACH, CheckType.HITBOX, CheckType.WALLHIT, CheckType.PACKETSPAM, CheckType.NOSLOW, CheckType.VELOCITY, CheckType.TRIGGERBOT});

    private static final Set<CheckType> POTWIERDZ = EnumSet.of(CheckType.HITBOX, new CheckType[]{CheckType.MULTIAURA,
            CheckType.AIM, CheckType.WALLHIT, CheckType.MULTITASK, CheckType.TRIGGERBOT, CheckType.FLY, CheckType.INVMOVE, CheckType.VELOCITY, CheckType.NOSLOW});
    // 1.9.1: ELYTRA (komar) i ELYTRAFLY to checki WALKI w locie, nie ruchu - nie wolno ich pomijac
    // przy custom knocku (lewitacji), bo wtedy komar nigdy sie nie pokazywal. Zostaja tylko ruchowe.
    private static final Set<CheckType> RUCH = EnumSet.of(CheckType.VELOCITY, new CheckType[]{CheckType.FLY, CheckType.SPEED,
            CheckType.STRAFE, CheckType.NOFALL, CheckType.TIMER, CheckType.STEP, CheckType.FASTCLIMB});
    private static final java.util.Map<PlayerData, Long> LEWITACJA = new java.util.WeakHashMap<>();

    private static boolean lewituje(org.bukkit.entity.LivingEntity e) {
        return e.hasPotionEffect(org.bukkit.potion.PotionEffectType.LEVITATION)
                || e.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOW_FALLING);
    }

    private boolean lewitacja(Player player, PlayerData playerData, long l) {
        boolean teraz = lewituje(player);
        if (!teraz && Bukkit.isPrimaryThread()) {
            for (org.bukkit.entity.Entity e : player.getNearbyEntities(6.0, 6.0, 6.0)) {
                if (e instanceof org.bukkit.entity.LivingEntity le && lewituje(le)) { teraz = true; break; }
            }
        }
        if (teraz) LEWITACJA.put(playerData, l);
        Long last = LEWITACJA.get(playerData);
        return last != null && l - last < 3000L;
    }

    private static final java.util.Map<PlayerData, java.util.Map<CheckType, java.util.ArrayDeque<Long>>> OSTATNIE = new java.util.WeakHashMap<>();

    // 1.7.11 (decyzja Mateusza): ban po 5 WYKRYCIACH LACZNIE (dowolny check) w oknie 10 min.
    // Liczone sa tylko potwierdzone wykrycia (nie same ostrzezenia).
    private static final int PROG_BAN_WYKRYC = 5;
    private static final long OKNO_BAN_WYKRYC_MS = 600000L;
    private static final java.util.Map<PlayerData, java.util.ArrayDeque<Long>> WYKRYCIA = new java.util.WeakHashMap<>();

    public ViolationManager(BellHubAC bellHubAC) {
        this.plugin = bellHubAC;
    }

    public void flag(Player player, PlayerData playerData, CheckType checkType, String string) {
        this.flag(player, playerData, checkType, string, false);
    }

    public void flag(Player player, PlayerData playerData, CheckType checkType, String object, boolean bl) {
        Settings settings = this.plugin.settings();
        Settings.CheckSettings checkSettings = settings.check(checkType);
        if (!checkSettings.enabled || playerData.banned || BellHubAC.bypass((Permissible)player)) {
            return;
        }
        long l = System.currentTimeMillis();
        // 1.7.7: custom knock serwera (lod na patyku - lewitacja i mniejszy odrzut). Gdy gracz albo ktos obok
        // lewituje / ma slow falling (teraz lub w ostatnich 3 s), ruch i odrzut nie sa sprawdzane.
        if (RUCH.contains(checkType) && lewitacja(player, playerData, l)) {
            this.plugin.debug(player, "<gray>[ruch] pominiete: lewitacja / custom knock (" + checkType.display() + ")");
            return;
        }
        // 1.7.6: ochrona przed falszywkami - pierwsze wykrycia KillAury/Fly/TriggerBota w minucie to tylko ostrzezenie
        if (POTWIERDZ.contains(checkType)) {
            java.util.ArrayDeque<Long> q = OSTATNIE.computeIfAbsent(playerData, k -> new java.util.EnumMap<>(CheckType.class))
                    .computeIfAbsent(checkType, k -> new java.util.ArrayDeque<>());
            Long last = q.peekLast();
            if (last == null || l - last >= 1000L) q.addLast(l);
            while (!q.isEmpty() && l - q.peekFirst() > 60000L) q.removeFirst();
            // 1.9.1: hitbox i multiaura pokazuja sie szybciej (po 2 zamiast 3), zeby admin widzial czitera;
            // reszta dalej po 3, triggerbot tylko ostrzezenie.
            int need = checkType == CheckType.TRIGGERBOT ? Integer.MAX_VALUE
                    : (checkType == CheckType.HITBOX || checkType == CheckType.MULTIAURA) ? 2 : 3;
            if (q.size() < need) {
                this.alertOnly(player, playerData, checkType, object + (checkType == CheckType.TRIGGERBOT
                        ? " (tylko ostrzezenie)" : " (ostrzezenie " + q.size() + "/" + need + ")"));
                return;
            }
        }
        Long l2 = playerData.lastCounted.get((Object)checkType);
        if (l2 != null && l - l2 < 1000L) {
            return;
        }
        playerData.lastCounted.put(checkType, l);
        double d = playerData.vl(checkType) + 1.0;
        playerData.vl.put(checkType, d);
        this.blockHits(player, playerData, checkSettings, d);
        // 1.7.11: ban po 5 wykryciach lacznie (dowolny check) w oknie 10 min.
        if (settings.banEnabled && !BellHubAC.bypass((Permissible)player)) {
            java.util.ArrayDeque<Long> wyk = WYKRYCIA.computeIfAbsent(playerData, k -> new java.util.ArrayDeque<>());
            wyk.addLast(l);
            while (!wyk.isEmpty() && l - wyk.peekFirst() > OKNO_BAN_WYKRYC_MS) wyk.removeFirst();
            if (wyk.size() >= PROG_BAN_WYKRYC) {
                wyk.clear();
                this.alert(player, playerData, checkType, d, object + " [" + PROG_BAN_WYKRYC + " wykryc = ban]", l);
                this.log(player, checkType, d, object + " BAN za " + PROG_BAN_WYKRYC + " wykryc lacznie");
                this.ban(player, playerData, checkType, settings);
                return;
            }
        }
        if (!bl && !LAGODNE.contains((Object)checkType) && playerData.repeat(checkType, 180000L) >= 4) {
            bl = true;
        }
        boolean bl2 = false;
        if (bl) {
            if (playerData.blatantHits.isEmpty()) {
                playerData.blatantTypes.clear();
            }
            playerData.blatantTypes.remove((Object)checkType);
            playerData.blatantTypes.add(checkType);
            boolean bl3 = this.countBlatant(playerData, checkType, settings, l);
            int n = (int)checkSettings.d("ban-after", 0.0);
            if (bl3 && PlayerData.count(playerData.blatantOf, checkType, (long)settings.banWindowSeconds * 1000L) >= n && n > 0) {
                bl2 = true;
            }
            object = (String)object + (String)(bl3 ? " [ra\u017c\u0105ce " + playerData.blatantHits.size() + "/" + settings.banAfter + "]" : " [ra\u017c\u0105ce]");
        }
        if (d >= checkSettings.alertFromVl) {
            this.alert(player, playerData, checkType, d, (String)object, l);
        }
        this.log(player, checkType, d, (String)object);
        this.plugin.bossBar().detection(player, checkType, bl, (String)object);
        this.punish(player, playerData, checkType, checkSettings, d);
        if (bl && settings.banEnabled && (bl2 || playerData.blatantHits.size() >= settings.banAfter)) {
            this.ban(player, playerData, checkType, settings);
        }
    }

    public void spam(Player player, PlayerData playerData, String string, boolean bl) {
        this.flag(player, playerData, CheckType.PACKETSPAM, string, true);
        Settings settings = this.plugin.settings();
        if (bl && settings.banEnabled && !playerData.banned && settings.check((CheckType)CheckType.PACKETSPAM).enabled && !BellHubAC.bypass((Permissible)player)) {
            this.ban(player, playerData, CheckType.PACKETSPAM, settings);
        }
    }

    private void blockHits(Player player, PlayerData playerData, Settings.CheckSettings checkSettings, double d) {
        double d2 = checkSettings.d("block-hits-ticks", 0.0);
        if (d2 <= 0.0 || this.plugin.lagging()) {
            return;
        }
        int n = Bukkit.getCurrentTick() + (int)(d2 * Math.max(1.0, Math.min(4.0, Math.floor(d))));
        playerData.hitBlockUntil = Math.max(playerData.hitBlockUntil, n);
    }

    static String reason(Settings settings, PlayerData playerData, CheckType checkType) {
        ArrayList<String> arrayList = new ArrayList<String>();
        arrayList.add(checkType.display());
        for (CheckType checkType2 : playerData.blatantTypes) {
            if (checkType2 == checkType || arrayList.size() >= 5) continue;
            arrayList.add(checkType2.display());
        }
        String string = String.join((CharSequence)", ", arrayList);
        return settings.banReason.contains("%module%") ? settings.banReason.replace("%module%", string) : settings.banReason + ": " + (String)string;
    }

    public void alertOnly(Player player, PlayerData playerData, CheckType checkType, String string) {
        if (!this.plugin.settings().check((CheckType)checkType).enabled || BellHubAC.bypass((Permissible)player)) {
            return;
        }
        if (this.alert(player, playerData, checkType, playerData.vl(checkType), string, System.currentTimeMillis())) {
            this.log(player, checkType, playerData.vl(checkType), string);
            this.plugin.bossBar().warning(player, checkType, string);
        }
    }

    private boolean countBlatant(PlayerData playerData, CheckType checkType, Settings settings, long l) {
        while (!playerData.blatantHits.isEmpty() && l - playerData.blatantHits.peekFirst() > (long)settings.banWindowSeconds * 1000L) {
            playerData.blatantHits.removeFirst();
        }
        if (!settings.banEnabled || this.plugin.lagging() && checkType != CheckType.PACKETSPAM || l - playerData.lastBlatantMs < 1000L && checkType != CheckType.PACKETSPAM) {
            return false;
        }
        playerData.lastBlatantMs = l;
        playerData.blatantHits.addLast(l);
        return true;
    }

    private void ban(Player player, PlayerData playerData, CheckType checkType, Settings settings) {
        String string = ViolationManager.reason(settings, playerData, checkType);
        playerData.blatantHits.clear();
        if (player.hasPermission("bellhubac.noban")) {
            this.notifyStaff("<white>" + player.getName() + "</white> <gray>dosta\u0142by bana, ale ma</gray> <yellow>bellhubac.noban</yellow>");
            return;
        }
        playerData.banned = true;
        this.plugin.bossBar().ban();
        String string2 = playerData.vl.entrySet().stream().map(entry -> ((CheckType)((Object)((Object)entry.getKey()))).display() + " x" + (int)Math.floor((Double)entry.getValue())).collect(Collectors.joining(", "));
        this.log(player, checkType, playerData.vl(checkType), "BAN " + settings.banDays + "d (" + string + "): " + string2);
        Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> {
            if (!this.coreBan(player, playerData, settings, string)) {
                player.ban(Kolory.bez(string), Duration.ofDays(settings.banDays), Kolory.bez(settings.name), true);
            }
            this.notifyStaff(settings.message("ban-broadcast", "<red>%player%</red> <gray>zbanowany na <white>%days% dni</white> (%summary%)").replace("%player%", player.getName()).replace("%days%", String.valueOf(settings.banDays)).replace("%module%", this.mm.escapeTags(string)).replace("%summary%", this.mm.escapeTags(string2)));
        });
    }

    private boolean coreBan(Player player, PlayerData playerData, Settings settings, String string) {
        String string2 = player.getName();
        if (!this.coreReady(settings) || !string2.matches("[A-Za-z0-9_.]{1,16}")) {
            return false;
        }
        String string3 = settings.banCommand.replace("%player%", string2).replace("%days%", String.valueOf(settings.banDays)).replace("%reason%", string);
        try {
            Bukkit.dispatchCommand((CommandSender)Bukkit.getConsoleSender(), (String)string3);
        }
        catch (RuntimeException runtimeException) {
            this.plugin.getLogger().warning("Komenda bana nie zadzialala: " + String.valueOf(runtimeException));
            return false;
        }
        Bukkit.getScheduler().runTaskLater((Plugin)this.plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            playerData.banned = false;
            player.kick(Kolory.tekst("<red>" + string));
            this.notifyStaff("<yellow>Core nie przyj\u0105\u0142 bana dla <white>" + string2 + "</white>. Gracz zosta\u0142 tylko wyrzucony, sprawd\u017a konsol\u0119.");
        }, 40L);
        return true;
    }

    private boolean coreReady(Settings settings) {
        String string = settings.banCommand.split(" ", 2)[0];
        return !string.isEmpty() && Bukkit.getCommandMap().getCommand(string) != null;
    }

    public String banInfo() {
        Settings settings = this.plugin.settings();
        if (!settings.banEnabled) {
            return "Bany wy\u0142\u0105czone.";
        }
        return "Ban na " + settings.banDays + " dni po " + settings.banAfter + " ra\u017c\u0105cych wykryciach w " + settings.banWindowSeconds + " s (" + (String)(this.coreReady(settings) ? "przez /" + settings.banCommand.split(" ", 2)[0] : "zwyk\u0142y ban serwera, nie ma komendy z Core") + ").";
    }

    public static boolean seesAlerts(Player player) {
        return player.hasPermission("bellhubac.alerts") || player.hasPermission("bellhubac.command.alerts") || player.hasPermission("bellhubac.admin");
    }

    private void notifyStaff(String string) {
        Component component = Kolory.tekst(this.plugin.settings().prefix + string);
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!ViolationManager.seesAlerts(player)) continue;
            player.sendMessage(component);
        }
        Bukkit.getConsoleSender().sendMessage(component);
    }

    private boolean alert(Player player, PlayerData playerData, CheckType checkType, double d, String string, long l) {
        Long l2 = playerData.lastAlert.get((Object)checkType);
        if (l2 != null && l - l2 <= 400L) {
            return false;
        }
        playerData.lastAlert.put(checkType, l);
        Settings settings = this.plugin.settings();
        String string2 = settings.prefix + settings.message("alert", "<white>%player%</white> <gray>nie przechodzi</gray> <red>%check%</red> <gray>(VL <yellow>%vl%</yellow>)</gray> <dark_gray>%info%</dark_gray>");
        String string3 = settings.message("alert-hover", "<gray>Ping: <white>%ping%ms</white>\n<gray>Kliknij, aby si\u0119 przeteleportowa\u0107");
        Component component = Kolory.tekst(this.fill(string2, player, checkType, d, string)).hoverEvent((HoverEventSource)HoverEvent.showText((Component)Kolory.tekst(this.fill(string3, player, checkType, d, string)))).clickEvent(ClickEvent.runCommand((String)("/tp " + player.getName())));
        for (Player player2 : Bukkit.getOnlinePlayers()) {
            if (!ViolationManager.seesAlerts(player2) || this.alertsDisabled.contains(player2.getUniqueId())) continue;
            player2.sendMessage(component);
        }
        Bukkit.getConsoleSender().sendMessage(component);
        return true;
    }

    private String fill(String string, Player player, CheckType checkType, double d, String string2) {
        return string.replace("%player%", player.getName()).replace("%check%", checkType.display()).replace("%vl%", String.valueOf((int)Math.floor(d))).replace("%ping%", String.valueOf(player.getPing())).replace("%info%", this.mm.escapeTags(string2 == null ? "" : string2));
    }

    private void punish(Player player, PlayerData playerData, CheckType checkType2, Settings.CheckSettings checkSettings, double d) {
        if (checkSettings.punishments.isEmpty() || !player.getName().matches("[A-Za-z0-9_.]{1,16}")) {
            return;
        }
        Set set = playerData.punished.computeIfAbsent(checkType2, checkType -> new HashSet());
        for (Map.Entry entry : checkSettings.punishments.headMap((int)Math.floor(d), true).entrySet()) {
            if (!set.add((Integer)entry.getKey())) continue;
            for (Object stringO : (List)entry.getValue()) { String string = (String)stringO;
                String string2 = string.replace("%player%", player.getName()).replace("%vl%", String.valueOf((int)Math.floor(d))).replace("%check%", checkType2.display());
                String string3 = string2.startsWith("/") ? string2.substring(1) : string2;
                this.plugin.getLogger().info("Kara dla " + player.getName() + ": " + string3);
                Bukkit.getScheduler().runTask((Plugin)this.plugin, () -> Bukkit.dispatchCommand((CommandSender)Bukkit.getConsoleSender(), (String)string3));
            }
        }
    }

    public void decay() {
        this.plugin.cleanup();
        for (PlayerData playerData : this.plugin.allData()) {
            playerData.buffer.replaceAll((checkType, d) -> Math.max(0.0, d - 0.5));
            Iterator<Map.Entry<CheckType, Double>> iterator = playerData.vl.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<CheckType, Double> entry = iterator.next();
                double d2 = entry.getValue() - this.plugin.settings().check((CheckType)entry.getKey()).decay;
                if (d2 <= 0.0) {
                    iterator.remove();
                    playerData.punished.remove((Object)entry.getKey());
                    continue;
                }
                entry.setValue(d2);
                Set<Integer> set = playerData.punished.get((Object)entry.getKey());
                if (set == null) continue;
                set.removeIf(n -> (double)n.intValue() > d2);
            }
        }
    }

    private void log(Player player, CheckType checkType, double d, String string) {
        if (!this.plugin.settings().logToFile || this.logSize.get() >= 5000) {
            return;
        }
        this.logSize.incrementAndGet();
        this.logQueue.add("[" + LocalDateTime.now().format(TIME) + "] " + player.getName() + " " + checkType.display() + " VL=" + String.format("%.1f", d) + " ping=" + player.getPing() + " " + (string == null ? "" : string));
    }

    public synchronized void flushLog() {
        Object object;
        if (this.logQueue.isEmpty()) {
            return;
        }
        StringBuilder stringBuilder = new StringBuilder();
        while ((object = this.logQueue.poll()) != null) {
            this.logSize.decrementAndGet();
            stringBuilder.append((String)object).append(System.lineSeparator());
        }
        Path pathO = this.plugin.getDataFolder().toPath().resolve("violations.log");
        try {
            Files.createDirectories(pathO.getParent(), new FileAttribute[0]);
            if (Files.exists(pathO, new LinkOption[0]) && Files.size(pathO) > 0xA00000L) {
                Files.move(pathO, pathO.resolveSibling("violations-stare.log"), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.writeString(pathO, (CharSequence)stringBuilder, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        catch (IOException iOException) {
            this.plugin.getLogger().warning("Nie moge zapisac violations.log: " + iOException.getMessage());
        }
    }
}

