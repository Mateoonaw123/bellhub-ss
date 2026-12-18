/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  io.papermc.paper.event.player.PrePlayerAttackEntityEvent
 *  org.bukkit.Bukkit
 *  org.bukkit.command.Command
 *  org.bukkit.command.CommandExecutor
 *  org.bukkit.command.PluginCommand
 *  org.bukkit.command.TabCompleter
 *  org.bukkit.configuration.file.FileConfiguration
 *  org.bukkit.entity.Entity
 *  org.bukkit.entity.LivingEntity
 *  org.bukkit.entity.Player
 *  org.bukkit.event.EventHandler
 *  org.bukkit.event.EventPriority
 *  org.bukkit.event.Listener
 *  org.bukkit.event.player.PlayerJoinEvent
 *  org.bukkit.event.player.PlayerQuitEvent
 *  org.bukkit.permissions.Permissible
 *  org.bukkit.plugin.Plugin
 *  org.bukkit.plugin.java.JavaPlugin
 */
package pl.bellhub.ac;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.AbstractSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.Permissible;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import pl.bellhub.ac.AcCommand;
import pl.bellhub.ac.BossBarManager;
import pl.bellhub.ac.Konfig;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.Settings;
import pl.bellhub.ac.ViolationManager;
import pl.bellhub.ac.check.AimCheck;
import pl.bellhub.ac.check.BlockCheck;
import pl.bellhub.ac.check.CheatCheck;
import pl.bellhub.ac.check.ClickCheck;
import pl.bellhub.ac.check.CombatCheck;
import pl.bellhub.ac.check.CombatExtraCheck;
import pl.bellhub.ac.check.ElytraCheck;
import pl.bellhub.ac.check.FlyCheck;
import pl.bellhub.ac.check.InventoryCheck;
import pl.bellhub.ac.check.MovementCheck;
import pl.bellhub.ac.check.NoSlowCheck;
import pl.bellhub.ac.check.PacketCheck;
import pl.bellhub.ac.check.SpinCheck;
import pl.bellhub.ac.check.Widok;
import pl.bellhub.ac.check.WorldCheck;
import pl.bellhub.ac.util.Kolory;

public final class BellHubAC
extends JavaPlugin
implements Listener {
    private final Map<UUID, PlayerData> data = new HashMap<UUID, PlayerData>();
    private Settings settings;
    private ViolationManager violations;
    private MovementCheck movement;
    private CombatCheck combat;
    private ClickCheck clicks;
    private ElytraCheck elytra;
    private AimCheck aim;
    private CombatExtraCheck combatExtra;
    private CheatCheck cheats;
    private NoSlowCheck noSlow;
    private InventoryCheck inventory;
    private int decayTaskId = -1;
    private boolean lagging;
    private long lastTickNano;
    private int spikeUntil;
    private final Map<UUID, PlayerData> remembered = new HashMap<UUID, PlayerData>();
    private WorldCheck world;
    private BossBarManager bossBar;
    private Konfig konfig;
    private final Map<Integer, ArrayDeque<PlayerData.Snapshot>> mobHistory = new HashMap<Integer, ArrayDeque<PlayerData.Snapshot>>();
    private final Map<Integer, Integer> mobSeen = new HashMap<Integer, Integer>();
    private volatile int tickNow;
    private volatile double tickMs = 50.0;
    private PacketCheck packets;
    private final SpinCheck spin = new SpinCheck(this);
    private final Set<UUID> debug = new HashSet<UUID>();
    private Licencja licencja;
    private boolean zarejestrowano;
    private boolean integralnoscOk = true;

    public void onEnable() {
        // Guard NIE wylacza juz calego pluginu (bo /ac id musi zawsze dzialac). Przy problemie
        // z podpisem tylko ostrzega i nie wlacza checkow (jak brak licencji). Komendy dzialaja zawsze.
        String guardErr = Guard.check(this);
        this.integralnoscOk = guardErr == null;
        if (!this.integralnoscOk) {
            // UWAGA: na zywym Paper/Purpur jar bywa remapowany, wiec podpis moze sie nie zgadzac
            // mimo oryginalnego pliku. Dlatego ochrona plikow NIE blokuje juz checkow - tylko ostrzega.
            this.getLogger().warning("BellHubAC: ochrona plikow nie potwierdzila podpisu (" + guardErr + "). To normalne na remapowanym serwerze. Checki dzialaja dalej.");
        }
        this.konfig = new Konfig(this.getDataFolder(), arg_0 -> ((BellHubAC)this).getResource(arg_0), this.getLogger());
        this.konfig.wczytaj();
        this.settings = new Settings(this.getConfig());
        this.violations = new ViolationManager(this);
        this.violations.wczytajNauke();
        this.bossBar = new BossBarManager(this);
        this.movement = new MovementCheck(this);
        this.combat = new CombatCheck(this);
        this.clicks = new ClickCheck(this);
        this.elytra = new ElytraCheck(this);
        this.noSlow = new NoSlowCheck(this);
        this.aim = new AimCheck(this);
        this.combatExtra = new CombatExtraCheck(this);
        this.licencja = new Licencja(this);
        this.licencja.loadStored();
        AcCommand acCommand = new AcCommand(this);
        for (String string : List.of("ac", "alerts")) {
            PluginCommand pluginCommand = this.getCommand(string);
            if (pluginCommand == null) continue;
            pluginCommand.setExecutor((CommandExecutor)acCommand);
            pluginCommand.setTabCompleter((TabCompleter)acCommand);
        }
        Bukkit.getScheduler().runTask((Plugin)this, this::takeLabel);
        // 18.12: serwer Mateusza (BellHub) dziala BEZ licencji - auto-aktywacja po ID serwera.
        // Inne serwery dalej wymagaja /ac acces <klucz>. ID stale w plugins/BellHubAC/id.txt.
        boolean wlascicielBellHub = "ecc74fa5-bd46-4d47-9ef5-f07d97015fe6".equals(this.licencja.serverId());
        if (this.licencja.aktywny() || wlascicielBellHub) {
            this.aktywuj();
            if (wlascicielBellHub && !this.licencja.aktywny()) {
                this.getLogger().info("BellHubAC: serwer BellHub - aktywny bez licencji (ID rozpoznane).");
            }
        } else {
            this.getLogger().warning("==================================================");
            this.getLogger().warning("BellHubAC: BRAK LICENCJI - plugin jest uspiony (nie sprawdza nikogo).");
            this.getLogger().warning("ID tego serwera: " + this.licencja.serverId());
            this.getLogger().warning("Wpisz w grze/konsoli:  /ac acces <klucz>");
            this.getLogger().warning("Klucz generuje wlasciciel (Mateusz / BellHub) dla tego ID.");
            this.getLogger().warning("==================================================");
        }
    }

    /** Rejestruje checki i uruchamia zadania. Wywolywane tylko gdy licencja jest wazna. */
    public void aktywuj() {
        if (this.zarejestrowano) return;
        this.zarejestrowano = true;
        Bukkit.getPluginManager().registerEvents((Listener)this, (Plugin)this);
        Bukkit.getPluginManager().registerEvents((Listener)this.movement, (Plugin)this);
        Bukkit.getPluginManager().registerEvents((Listener)this.combat, (Plugin)this);
        Bukkit.getPluginManager().registerEvents((Listener)this.clicks, (Plugin)this);
        Bukkit.getPluginManager().registerEvents((Listener)new BlockCheck(this), (Plugin)this);
        this.world = new WorldCheck(this);
        Bukkit.getPluginManager().registerEvents((Listener)this.world, (Plugin)this);
        this.inventory = new InventoryCheck(this);
        Bukkit.getPluginManager().registerEvents((Listener)this.inventory, (Plugin)this);
        Bukkit.getPluginManager().registerEvents((Listener)this.elytra, (Plugin)this);
        Bukkit.getPluginManager().registerEvents((Listener)this.aim, (Plugin)this);
        Bukkit.getPluginManager().registerEvents((Listener)this.combatExtra, (Plugin)this);
        this.cheats = new CheatCheck(this);
        Bukkit.getPluginManager().registerEvents((Listener)this.cheats, (Plugin)this);
        Bukkit.getPluginManager().registerEvents((Listener)new FlyCheck(this), (Plugin)this);
        Bukkit.getPluginManager().registerEvents((Listener)new pl.bellhub.ac.check.WebCheck(this), (Plugin)this);
        Bukkit.getPluginManager().registerEvents((Listener)new pl.bellhub.ac.check.EventowkaCheck(this), (Plugin)this);
        this.packets = new PacketCheck(this);
        Bukkit.getPluginManager().registerEvents((Listener)this.packets, (Plugin)this);
        Bukkit.getOnlinePlayers().forEach(this.packets::add);
        for (Player pl : Bukkit.getOnlinePlayers()) {
            this.join(pl);
        }
        Bukkit.getScheduler().runTaskTimer((Plugin)this, this::tick, 1L, 1L);
        this.scheduleDecay();
        Bukkit.getScheduler().runTaskTimerAsynchronously((Plugin)this, this.violations::flushLog, 40L, 40L);
        this.bossBar.start();
        this.getLogger().info("BellHubAC aktywny (licencja OK).");
        Bukkit.getScheduler().runTask((Plugin)this, () -> this.getLogger().info(this.violations.banInfo()));
    }

    public Licencja licencja() {
        return this.licencja;
    }

    public boolean integralnoscOk() {
        return this.integralnoscOk;
    }

    private void takeLabel() {
        PluginCommand pluginCommand = this.getCommand("ac");
        Map map = Bukkit.getCommandMap().getKnownCommands();
        Command command = (Command)map.get("ac");
        if (pluginCommand == null || command == pluginCommand) {
            return;
        }
        if (command != null && command.getName().equalsIgnoreCase("ac")) {
            this.getLogger().warning("/ac zajmuje inny plugin. Uzywaj /bac albo /bellhubac.");
            return;
        }
        map.put("ac", pluginCommand);
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.updateCommands();
        }
        this.getLogger().info("/ac otwiera teraz antycheat.");
    }

    public FileConfiguration getConfig() {
        return this.konfig.razem();
    }

    public void reloadConfig() {
        this.konfig.wczytaj();
    }

    public void saveConfig() {
    }

    public Konfig konfig() {
        return this.konfig;
    }

    public BossBarManager bossBar() {
        return this.bossBar;
    }

    public void onDisable() {
        if (this.packets != null) {
            this.packets.stop();
        }
        if (this.bossBar != null) {
            this.bossBar.stop();
        }
        if (this.violations != null) {
            this.violations.flushLog();
        }
        this.data.clear();
        this.mobHistory.clear();
        this.mobSeen.clear();
        this.remembered.clear();
    }

    public void reload() {
        this.reloadConfig();
        this.settings = new Settings(this.getConfig());
        this.scheduleDecay();
        this.bossBar.start();
    }

    private void scheduleDecay() {
        if (this.decayTaskId != -1) {
            Bukkit.getScheduler().cancelTask(this.decayTaskId);
        }
        long l = (long)this.settings.decayEverySeconds * 20L;
        this.decayTaskId = Bukkit.getScheduler().runTaskTimer((Plugin)this, () -> this.violations.decay(), l, l).getTaskId();
    }

    private void tick() {
        PlayerData playerData2;
        Object object;
        int n3 = Bukkit.getCurrentTick();
        long l = System.nanoTime();
        if (this.lastTickNano != 0L && l - this.lastTickNano > 250000000L) {
            this.spikeUntil = n3 + 40;
        }
        this.lastTickNano = l;
        this.lagging = n3 < this.spikeUntil || Bukkit.getTPS()[0] < this.settings.minTps;
        this.tickNow = n3;
        this.world.newTick();
        this.tickMs = 1000.0 / (double)Math.max(1.0f, Bukkit.getServerTickManager().getTickRate());
        if (n3 % 2 == 0) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                Runnable puls = this.data(player).puls;
                if (puls != null) puls.run();
            }
        }
        if (n3 % 5 == 0) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                ArrayList<Player> near = new ArrayList<Player>();
                for (Player other : player.getWorld().getPlayers()) {
                    if (other == player || !(other.getLocation().distanceSquared(player.getLocation()) < 144.0)) continue;
                    near.add(other);
                }
                if (near.size() > 6) {
                    near.sort(Comparator.comparingDouble(pp -> pp.getLocation().distanceSquared(player.getLocation())));
                }
                HashSet<Integer> ids = new HashSet<Integer>();
                for (int i = 0; i < Math.min(6, near.size()); ++i) {
                    ids.add(near.get(i).getEntityId());
                }
                PlayerData pd = this.data(player);
                if (!ids.equals(pd.blisko)) pd.blisko = Set.copyOf(ids);
            }
        }
        if (n3 % 20 == 0 && !this.mobSeen.isEmpty()) {
            this.mobSeen.values().removeIf(n2 -> n3 - n2 > 20);
            this.mobHistory.keySet().retainAll(this.mobSeen.keySet());
        }
        long l2 = System.currentTimeMillis();
        for (Player object2 : Bukkit.getOnlinePlayers()) {
            playerData2 = this.data(object2);
            if (n3 - playerData2.lastAttackTick < 200) {
                for (Entity entity : object2.getNearbyEntities(7.0, 4.0, 7.0)) {
                    if (!(entity instanceof LivingEntity) || entity instanceof Player) continue;
                    this.mobSeen.put(entity.getEntityId(), n3);
                    ArrayDeque arrayDeque = this.mobHistory.computeIfAbsent(entity.getEntityId(), n -> new ArrayDeque());
                    if (!arrayDeque.isEmpty() && ((PlayerData.Snapshot)arrayDeque.peekLast()).timeMs() == l2) continue;
                    arrayDeque.addLast(new PlayerData.Snapshot(l2, entity.getBoundingBox()));
                    while (arrayDeque.size() > 30) {
                        arrayDeque.removeFirst();
                    }
                }
            }
            playerData2.history.addLast(new PlayerData.Snapshot(l2, object2.getBoundingBox()));
            while (playerData2.history.size() > 40) {
                playerData2.history.removeFirst();
            }
            if (object2.getPose() != playerData2.poza) {
                playerData2.poza = object2.getPose();
                playerData2.pozaTick = n3;
            }
            try {
                this.movement.tick((Player)object2, playerData2, n3, this.lagging);
                this.combat.tick((Player)object2, playerData2, n3);
                this.elytra.tick((Player)object2, playerData2, n3, this.lagging);
                this.spin.tick((Player)object2, playerData2, n3, this.lagging);
                this.aim.tick((Player)object2, playerData2, n3, this.lagging);
                this.movement.timer((Player)object2, playerData2, n3);
                this.combatExtra.tick((Player)object2, playerData2, n3);
                this.noSlow.tick((Player)object2, playerData2, n3, this.lagging);
                this.inventory.tick((Player)object2, playerData2, n3);
                this.cheats.tick((Player)object2, playerData2, n3, this.lagging);
            }
            catch (RuntimeException runtimeException) {
                this.getLogger().warning("Blad sprawdzania " + object2.getName() + ": " + String.valueOf(runtimeException));
            }
        }
    }

    public ArrayDeque<PlayerData.Snapshot> mobHistory(int n) {
        return this.mobHistory.get(n);
    }

    private void join(Player player) {
        PlayerData playerData = this.data(player);
        playerData.exemptUntil = Bukkit.getCurrentTick() + 60;
        playerData.lastGroundLoc = player.getLocation().clone();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent playerJoinEvent) {
        this.join(playerJoinEvent.getPlayer());
        this.bossBar.refreshViewer(playerJoinEvent.getPlayer());
    }

    @EventHandler(priority=EventPriority.LOWEST)
    public void onRealHit(PrePlayerAttackEntityEvent prePlayerAttackEntityEvent) {
        PlayerData playerData = this.data(prePlayerAttackEntityEvent.getPlayer());
        playerData.hitTick = Bukkit.getCurrentTick();
        playerData.hitEntity = prePlayerAttackEntityEvent.getAttacked().getEntityId();
        playerData.strzal = null;
        long l = System.currentTimeMillis();
        Widok.Strzal strzal = playerData.strzaly.poll();
        while (strzal != null) {
            if (strzal.cel() == playerData.hitEntity && l - strzal.ms() < 400L) {
                playerData.strzal = strzal;
                break;
            }
            strzal = playerData.strzaly.poll();
        }
    }

    @EventHandler(priority=EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent playerQuitEvent) {
        UUID uUID = playerQuitEvent.getPlayer().getUniqueId();
        this.debug.remove(uUID);
        this.bossBar.quit(playerQuitEvent.getPlayer());
        PlayerData playerData = this.data.remove(uUID);
        if (playerData != null && !playerData.banned && !playerData.blatantHits.isEmpty()) {
            this.remembered.put(uUID, playerData);
        }
    }

    public PlayerData data(Player player) {
        PlayerData playerData = this.data.get(player.getUniqueId());
        if (playerData != null) {
            return playerData;
        }
        playerData = new PlayerData(player.getUniqueId());
        PlayerData playerData2 = this.remembered.remove(playerData.uuid);
        if (playerData2 != null) {
            playerData.blatantHits.addAll(playerData2.blatantHits);
            playerData.blatantTypes.addAll(playerData2.blatantTypes);
            playerData.blatantOf.putAll(playerData2.blatantOf);
        }
        this.data.put(playerData.uuid, playerData);
        return playerData;
    }

    public int tickNow() {
        return this.tickNow;
    }

    public double tickMs() {
        return this.tickMs;
    }

    public boolean lagging() {
        return this.lagging;
    }

    public double tempo() {
        return Math.max(1.0, 20.0 / Math.max(5.0, Bukkit.getTPS()[0]));
    }

    public static boolean bypass(Permissible permissible) {
        return permissible.hasPermission("bellhubac.bypass") && !permissible.hasPermission("bellhubac.gwiazdka.test");
    }

    void cleanup() {
        this.data.keySet().removeIf(uUID -> Bukkit.getPlayer((UUID)uUID) == null);
        long l = System.currentTimeMillis() - (long)this.settings.banWindowSeconds * 1000L;
        this.remembered.values().removeIf(playerData -> playerData.blatantHits.isEmpty() || playerData.blatantHits.peekLast() < l);
    }

    public Collection<PlayerData> allData() {
        return this.data.values();
    }

    public Set<UUID> debugPlayers() {
        return this.debug;
    }

    public ElytraCheck elytraCheck() {
        return this.elytra;
    }

    public MovementCheck movement() {
        return this.movement;
    }

    public AimCheck aimCheck() {
        return this.aim;
    }

    public boolean debugging(Player player) {
        return this.debug.contains(player.getUniqueId());
    }

    public void debug(Player player, String string) {
        if (this.debug.contains(player.getUniqueId())) {
            player.sendMessage(Kolory.tekst(this.settings.message("debug-prefix", "<dark_gray>[AC debug]</dark_gray> ") + string));
        }
    }

    public Settings settings() {
        return this.settings;
    }

    public ViolationManager violations() {
        return this.violations;
    }

    public ClickCheck clicks() {
        return this.clicks;
    }
}

