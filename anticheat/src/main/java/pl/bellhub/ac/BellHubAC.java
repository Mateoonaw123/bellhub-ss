package pl.bellhub.ac;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import pl.bellhub.ac.check.BlockCheck;
import pl.bellhub.ac.check.ClickCheck;
import pl.bellhub.ac.check.InventoryCheck;
import pl.bellhub.ac.check.WorldCheck;
import pl.bellhub.ac.check.CombatCheck;
import pl.bellhub.ac.check.AimCheck;
import pl.bellhub.ac.check.CombatExtraCheck;
import pl.bellhub.ac.check.ElytraCheck;
import pl.bellhub.ac.check.NoSlowCheck;
import pl.bellhub.ac.check.MovementCheck;

import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class BellHubAC extends JavaPlugin implements Listener {

    private final Map<UUID, PlayerData> data = new HashMap<>();
    private Settings settings;
    private ViolationManager violations;
    private MovementCheck movement;
    private CombatCheck combat;
    private ClickCheck clicks;
    private ElytraCheck elytra;
    private AimCheck aim;
    private CombatExtraCheck combatExtra;
    private BossBarManager bossBar;
    private NoSlowCheck noSlow;
    private InventoryCheck inventory;
    private int decayTaskId = -1;
    /** Historia pozycji mobow blisko graczy (do reach/hitbox na mobach). */
    private final Map<Integer, ArrayDeque<PlayerData.Snapshot>> mobHistory = new HashMap<>();
    private final Map<Integer, Integer> mobSeen = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        updateConfigIfOld();
        settings = new Settings(getConfig());
        violations = new ViolationManager(this);
        bossBar = new BossBarManager(this);
        movement = new MovementCheck(this);
        combat = new CombatCheck(this);
        clicks = new ClickCheck(this);
        elytra = new ElytraCheck(this);
        noSlow = new NoSlowCheck(this);
        aim = new AimCheck(this);
        combatExtra = new CombatExtraCheck(this);

        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(movement, this);
        Bukkit.getPluginManager().registerEvents(combat, this);
        Bukkit.getPluginManager().registerEvents(clicks, this);
        Bukkit.getPluginManager().registerEvents(new BlockCheck(this), this);
        Bukkit.getPluginManager().registerEvents(new WorldCheck(this), this);
        inventory = new InventoryCheck(this);
        Bukkit.getPluginManager().registerEvents(inventory, this);
        Bukkit.getPluginManager().registerEvents(elytra, this);
        Bukkit.getPluginManager().registerEvents(aim, this);
        Bukkit.getPluginManager().registerEvents(combatExtra, this);

        AcCommand cmd = new AcCommand(this);
        var command = getCommand("ac");
        if (command != null) {
            command.setExecutor(cmd);
            command.setTabCompleter(cmd);
        }

        for (Player p : Bukkit.getOnlinePlayers()) join(p);

        Bukkit.getScheduler().runTaskTimer(this, this::tick, 1L, 1L);
        scheduleDecay();
        bossBar.start();
        getLogger().info("BellHubAC wlaczony.");
    }

    /** Stary config z poprzedniej wersji jest odkladany jako config-stary.yml i zastepowany nowym. */
    private void updateConfigIfOld() {
        int current = getConfig().getDefaults() == null ? 0 : getConfig().getDefaults().getInt("config-version", 0);
        if (getConfig().getInt("config-version", 0) >= current) return;
        java.io.File file = new java.io.File(getDataFolder(), "config.yml");
        java.io.File old = new java.io.File(getDataFolder(), "config-stary.yml");
        old.delete();
        var prev = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        if (file.renameTo(old)) {
            saveDefaultConfig();
            reloadConfig();
            // nazwa, prefix, powod bana i wiadomosci ustawione przez wlasciciela przechodza do nowego configu
            boolean changed = false;
            for (String path : java.util.List.of("name", "prefix", "ban.reason")) {
                String v = prev.getString(path);
                // stare domyslne wartosci (z wpisana nazwa) zastepujemy nowymi z %name%
                if (v == null || v.equals("<dark_gray>[<red>BellHubAC</red>]</dark_gray> ") || v.equals("Cheaty - BellHubAC")) continue;
                getConfig().set(path, v);
                changed = true;
            }
            var msgs = prev.getConfigurationSection("messages");
            if (msgs != null) for (String k : msgs.getKeys(false)) {
                if (msgs.isString(k)) { getConfig().set("messages." + k, msgs.getString(k)); changed = true; }
            }
            if (changed) saveConfig();
            getLogger().info("Wgrano nowy config.yml (stary zapisany jako config-stary.yml).");
        }
    }

    @Override
    public void onDisable() {
        data.clear();
    }

    public void reload() {
        reloadConfig();
        settings = new Settings(getConfig());
        scheduleDecay();
        bossBar.start();
    }

    private void scheduleDecay() {
        if (decayTaskId != -1) Bukkit.getScheduler().cancelTask(decayTaskId);
        long period = settings.decayEverySeconds * 20L;
        decayTaskId = Bukkit.getScheduler().runTaskTimer(this, () -> violations.decay(), period, period).getTaskId();
    }

    private void tick() {
        int tick = Bukkit.getCurrentTick();
        boolean lagging = Bukkit.getTPS()[0] < settings.minTps;
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            for (Entity e : p.getNearbyEntities(7, 4, 7)) {
                if (!(e instanceof LivingEntity) || e instanceof Player) continue;
                mobSeen.put(e.getEntityId(), tick);
                ArrayDeque<PlayerData.Snapshot> h = mobHistory.computeIfAbsent(e.getEntityId(), k -> new ArrayDeque<>());
                if (h.isEmpty() || h.peekLast().timeMs() != now) {
                    h.addLast(new PlayerData.Snapshot(now, e.getBoundingBox()));
                    while (h.size() > 30) h.removeFirst();
                }
            }
            PlayerData d = data(p);
            d.history.addLast(new PlayerData.Snapshot(now, p.getBoundingBox()));
            while (d.history.size() > 40) d.history.removeFirst();
            try {
                movement.tick(p, d, tick, lagging);
                combat.tick(p, d, tick);
                elytra.tick(p, d, tick, lagging);
                aim.tick(p, d, tick, lagging);
                combatExtra.tick(p, d, tick);
                noSlow.tick(p, d, tick, lagging);
                inventory.tick(p, d, tick);
            } catch (RuntimeException ex) {
                getLogger().warning("Blad sprawdzania " + p.getName() + ": " + ex);
            }
        }
    }

    public ArrayDeque<PlayerData.Snapshot> mobHistory(int entityId) {
        return mobHistory.get(entityId);
    }

    private void join(Player p) {
        PlayerData d = data(p);
        d.exemptUntil = Bukkit.getCurrentTick() + 60;
        d.lastGroundLoc = p.getLocation().clone();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        join(e.getPlayer());
        bossBar.refreshViewer(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        data.remove(e.getPlayer().getUniqueId());
        bossBar.quit(e.getPlayer());
    }

    public PlayerData data(Player p) {
        return data.computeIfAbsent(p.getUniqueId(), PlayerData::new);
    }

    public Collection<PlayerData> allData() {
        return data.values();
    }

    private final java.util.Set<UUID> debug = new java.util.HashSet<>();
    public java.util.Set<UUID> debugPlayers() { return debug; }

    public ElytraCheck elytraCheck() { return elytra; }
    public AimCheck aimCheck() { return aim; }
    public BossBarManager bossBar() { return bossBar; }

    public void debug(Player p, String msg) {
        if (debug.contains(p.getUniqueId())) {
            p.sendMessage(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
                    .deserialize(settings.message("debug-prefix", "<dark_gray>[AC debug]</dark_gray> ") + msg));
        }
    }

    public Settings settings() { return settings; }
    public ViolationManager violations() { return violations; }
    public ClickCheck clicks() { return clicks; }
}
