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
import pl.bellhub.ac.check.InventoryCheck;
import pl.bellhub.ac.check.MovementCheck;
import pl.bellhub.ac.check.NoSlowCheck;
import pl.bellhub.ac.check.PacketCheck;
import pl.bellhub.ac.check.SpinCheck;
import pl.bellhub.ac.check.Widok;
import pl.bellhub.ac.check.WorldCheck;
import pl.bellhub.ac.util.Kolory;

public final class Vexorac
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
    private KonfigAC konfigAC;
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
    // --- panel zdalny (ApiServer) ---
    private ApiServer api;
    private volatile int onlineCount;
    private int flagiDzis;
    private int banyDzis;
    private java.time.LocalDate dzien;
    private WyborAdminow wybor;

    /** Kto wylaczyl sobie alerty albo bossbar (zostaje po restarcie). */
    public WyborAdminow wybor() { return this.wybor; }
    private String wersjaCache = "";
    private int panelPort = 8765;
    private String panelToken = "";
    private final java.util.Set<pl.bellhub.ac.check.CheckType> panelAktywne = new java.util.concurrent.CopyOnWriteArraySet<pl.bellhub.ac.check.CheckType>();
    // Checki pokazywane w panelu (reszta zawsze pomijana). Domyslnie aktywne tylko te co realnie dzialaja.
    private static final pl.bellhub.ac.check.CheckType[] PANEL_CHECKI = {
        pl.bellhub.ac.check.CheckType.HITBOX, pl.bellhub.ac.check.CheckType.REACH,
        pl.bellhub.ac.check.CheckType.MULTIAURA, pl.bellhub.ac.check.CheckType.ELYTRA,
        pl.bellhub.ac.check.CheckType.SPEED, pl.bellhub.ac.check.CheckType.FLY,
        pl.bellhub.ac.check.CheckType.TIMER, pl.bellhub.ac.check.CheckType.WEBBYPASS,
        pl.bellhub.ac.check.CheckType.AUTOCLICKER,
        pl.bellhub.ac.check.CheckType.SCAFFOLD,
        // pelna kategoria ruchu (1.7.53) - jak GrimAC
        pl.bellhub.ac.check.CheckType.STEP, pl.bellhub.ac.check.CheckType.HIGHJUMP,
        pl.bellhub.ac.check.CheckType.WATERWALK, pl.bellhub.ac.check.CheckType.PHASE,
        pl.bellhub.ac.check.CheckType.SPIDER, pl.bellhub.ac.check.CheckType.FASTCLIMB,
        // 1.7.64: NoFall / Air Movement (strafe) / Invalid Movement
        pl.bellhub.ac.check.CheckType.NOFALL, pl.bellhub.ac.check.CheckType.STRAFE,
        pl.bellhub.ac.check.CheckType.INVMOVE, pl.bellhub.ac.check.CheckType.AIRWALK,
        // 1.7.105: te checki blokowaly juz wczesniej, ale po cichu i nie dalo sie ich wylaczyc
        pl.bellhub.ac.check.CheckType.VELOCITY, pl.bellhub.ac.check.CheckType.WALLHIT,
        pl.bellhub.ac.check.CheckType.MULTITASK, pl.bellhub.ac.check.CheckType.WEAPONSWAP,
        pl.bellhub.ac.check.CheckType.CRYSTAL, pl.bellhub.ac.check.CheckType.ANCHOR,
        pl.bellhub.ac.check.CheckType.NUKER, pl.bellhub.ac.check.CheckType.FASTPLACE,
        pl.bellhub.ac.check.CheckType.AIRPLACE, pl.bellhub.ac.check.CheckType.GHOSTHAND,
        pl.bellhub.ac.check.CheckType.CHESTSTEALER, pl.bellhub.ac.check.CheckType.FASTUSE,
        // 1.7.108: wszystko, co ma na liscie zwykly cheat (Aura, aim assist, AutoTotem, AutoTrap, Blink...)
        pl.bellhub.ac.check.CheckType.AIM, pl.bellhub.ac.check.CheckType.AIMLOCK, pl.bellhub.ac.check.CheckType.CRITICALS,
        pl.bellhub.ac.check.CheckType.AUTOTOTEM, pl.bellhub.ac.check.CheckType.AUTOARMOR, pl.bellhub.ac.check.CheckType.AUTOTRAP, pl.bellhub.ac.check.CheckType.AUTOWEB,
        pl.bellhub.ac.check.CheckType.SELFTRAP, pl.bellhub.ac.check.CheckType.SPEEDMINE, pl.bellhub.ac.check.CheckType.BLINK,
        pl.bellhub.ac.check.CheckType.TRIGGERBOT,
        // 1.7.114: zasady samej gry (niemozliwe pakiety, kolejnosc, machanie reka, sprint, lodka, crash)
        pl.bellhub.ac.check.CheckType.PACKETORDER, pl.bellhub.ac.check.CheckType.NOSWING, pl.bellhub.ac.check.CheckType.SPRINT, pl.bellhub.ac.check.CheckType.BOATFLY,
        pl.bellhub.ac.check.CheckType.BADPACKETS, pl.bellhub.ac.check.CheckType.PACKETSPAM, pl.bellhub.ac.check.CheckType.SPAMMER,
        // 1.7.115
        pl.bellhub.ac.check.CheckType.NOSLOW
    };
    private static final Set<pl.bellhub.ac.check.CheckType> W_PANELU = Set.of(PANEL_CHECKI);
    private pl.bellhub.ac.check.RuchMonitor ruch;
    /** Silnik ruchu (null, dopoki plugin nie jest aktywny). */
    public pl.bellhub.ac.check.RuchMonitor ruch() { return this.ruch; }

    private pl.bellhub.ac.check.Pakiety pakiety;
    private pl.bellhub.ac.check.Straz straz;
    private final pl.bellhub.ac.check.Nagrania nagrania = new pl.bellhub.ac.check.Nagrania(this);

    /** Nagrywanie walk (/ac nagraj). */
    public pl.bellhub.ac.check.Nagrania nagrania() { return this.nagrania; }

    /** Trwajace nagranie tego gracza albo null. */
    public pl.bellhub.ac.check.Nagranie nagranie(Player p) { return this.nagrania.trwa(p); }

    /** Kolejnosc pakietow kazdego gracza (null, dopoki plugin nie jest aktywny). */
    public pl.bellhub.ac.check.Pakiety pakiety() { return this.pakiety; }

    /**
     * Ping do wyliczania wyjatkow. Ping z serwera rosnie po wejsciu dopiero po kilkudziesieciu sekundach (serwer mierzy
     * go co 15 s i usrednia), a o zacieciach lacza nie mowi wcale, wiec bierzemy tez najgorszy pomiar z ostatnich 3 s.
     */
    public int ping(Player p) {
        pl.bellhub.ac.check.Pakiety.Strumien s = this.pakiety == null ? null : this.pakiety.strumien(p);
        return Math.max(0, Math.max(p.getPing(), s == null ? 0 : s.pingMax(System.currentTimeMillis())));
    }

    /** Gracz, ktorego antycheat traktuje lagodniej: wysoki ping albo zaciecie lacza w ostatnich 3 sekundach. */
    public boolean laguje(Player p) {
        KonfigAC k = this.konfigAC();
        if (k == null || !k.lagLagodniej) return false;
        pl.bellhub.ac.check.Pakiety.Strumien s = this.pakiety == null ? null : this.pakiety.strumien(p);
        long t = System.currentTimeMillis();
        return this.ping(p) >= k.lagPing || s != null && s.lagMs(t) >= k.lagMs;
    }

    /** Lacze tnie na tyle, ze kilka czynnosci z roznych chwil moglo dojsc do serwera w jednym ticku. */
    public boolean zacina(Player p) {
        pl.bellhub.ac.check.Pakiety.Strumien s = this.pakiety == null ? null : this.pakiety.strumien(p);
        long t = System.currentTimeMillis();
        return s != null && (s.lagMs(t) >= 150L || s.pingMax(t) - s.pingMin(t) >= 100);
    }

    /** Najkrotszy czas, w jakim gracz mogl cokolwiek zobaczyc i na to odpowiedziec. */
    public int pingNajmniejszy(Player p) {
        pl.bellhub.ac.check.Pakiety.Strumien s = this.pakiety == null ? null : this.pakiety.strumien(p);
        int m = s == null ? -1 : s.pingMin(System.currentTimeMillis());
        return m >= 0 ? m : Math.max(0, p.getPing());
    }

    private Webhook webhook;

    public Webhook webhook() { return this.webhook; }
    private static final pl.bellhub.ac.check.CheckType[] PANEL_DOMYSLNE = {
        pl.bellhub.ac.check.CheckType.HITBOX, pl.bellhub.ac.check.CheckType.REACH,
        pl.bellhub.ac.check.CheckType.MULTIAURA, pl.bellhub.ac.check.CheckType.ELYTRA,
        pl.bellhub.ac.check.CheckType.FLY, pl.bellhub.ac.check.CheckType.SPEED,
        pl.bellhub.ac.check.CheckType.TIMER, pl.bellhub.ac.check.CheckType.WEBBYPASS,
        pl.bellhub.ac.check.CheckType.STEP, pl.bellhub.ac.check.CheckType.HIGHJUMP,
        pl.bellhub.ac.check.CheckType.WATERWALK, pl.bellhub.ac.check.CheckType.PHASE,
        pl.bellhub.ac.check.CheckType.SPIDER, pl.bellhub.ac.check.CheckType.FASTCLIMB,
        pl.bellhub.ac.check.CheckType.NOFALL, pl.bellhub.ac.check.CheckType.STRAFE,
        pl.bellhub.ac.check.CheckType.INVMOVE, pl.bellhub.ac.check.CheckType.AIRWALK,
        pl.bellhub.ac.check.CheckType.SCAFFOLD,
        pl.bellhub.ac.check.CheckType.VELOCITY,
        pl.bellhub.ac.check.CheckType.WALLHIT,
        pl.bellhub.ac.check.CheckType.MULTITASK,
        pl.bellhub.ac.check.CheckType.WEAPONSWAP,
        pl.bellhub.ac.check.CheckType.CRYSTAL,
        pl.bellhub.ac.check.CheckType.ANCHOR,
        pl.bellhub.ac.check.CheckType.NUKER,
        pl.bellhub.ac.check.CheckType.FASTPLACE,
        pl.bellhub.ac.check.CheckType.AIRPLACE,
        pl.bellhub.ac.check.CheckType.GHOSTHAND,
        pl.bellhub.ac.check.CheckType.CHESTSTEALER,
        pl.bellhub.ac.check.CheckType.FASTUSE,
        pl.bellhub.ac.check.CheckType.AIM,
        pl.bellhub.ac.check.CheckType.AIMLOCK,
        pl.bellhub.ac.check.CheckType.CRITICALS,
        pl.bellhub.ac.check.CheckType.AUTOTOTEM,
        pl.bellhub.ac.check.CheckType.AUTOARMOR,
        pl.bellhub.ac.check.CheckType.AUTOTRAP,
        pl.bellhub.ac.check.CheckType.AUTOWEB,
        pl.bellhub.ac.check.CheckType.SELFTRAP,
        pl.bellhub.ac.check.CheckType.SPEEDMINE,
        pl.bellhub.ac.check.CheckType.BLINK,
        pl.bellhub.ac.check.CheckType.TRIGGERBOT,
        pl.bellhub.ac.check.CheckType.PACKETORDER, pl.bellhub.ac.check.CheckType.NOSWING, pl.bellhub.ac.check.CheckType.SPRINT, pl.bellhub.ac.check.CheckType.BOATFLY,
        pl.bellhub.ac.check.CheckType.BADPACKETS, pl.bellhub.ac.check.CheckType.PACKETSPAM, pl.bellhub.ac.check.CheckType.SPAMMER,
        // 1.7.115
        pl.bellhub.ac.check.CheckType.NOSLOW
    };

    /**
     * Plugin nazywa sie teraz Vexorac, wiec serwer da mu folder plugins/Vexorac. Stare ustawienia
     * (plugins/BellHubAC z licencja, configami i historia) przenosimy, zeby nic nie przepadlo.
     */
    @Override
    public void onLoad() {
        this.getLogger().setFilter(r -> { r.setMessage(Slowa.konsola(r.getMessage())); return true; });
        try {
            java.io.File nowy = this.getDataFolder();
            java.io.File stary = new java.io.File(nowy.getParentFile(), "BellHubAC");
            if (!nowy.exists() && stary.isDirectory()) {
                if (stary.renameTo(nowy)) {
                    this.getLogger().info("Vexorac: ustawienia przeniesione z plugins/BellHubAC do plugins/" + nowy.getName() + ".");
                } else {
                    this.getLogger().warning("Vexorac: nie mogę przenieść plugins/BellHubAC do plugins/" + nowy.getName()
                            + ". Przenieś ten folder ręcznie, inaczej plugin zacznie od pustych ustawień.");
                }
            }
        } catch (RuntimeException e) {
            this.getLogger().warning("Vexorac: błąd przy przenoszeniu starego folderu: " + e);
        }
    }

    public void onEnable() {
        this.wersjaCache = this.getDescription().getVersion();
        for (org.bukkit.plugin.Plugin inny : Bukkit.getPluginManager().getPlugins()) {
            if (inny != this && inny.getName().equalsIgnoreCase("BellHubAC")) {
                this.getLogger().warning("UWAGA: na serwerze jest jeszcze stary plugin BellHubAC. Usuń jego plik z folderu plugins i zrestartuj serwer.");
            }
        }
        // Guard NIE wylacza juz calego pluginu (bo /ac id musi zawsze dzialac). Przy problemie
        // z podpisem tylko ostrzega i nie wlacza checkow (jak brak licencji). Komendy dzialaja zawsze.
        String guardErr = Guard.check(this);
        this.integralnoscOk = guardErr == null;
        if (!this.integralnoscOk) {
            // UWAGA: na zywym Paper/Purpur jar bywa remapowany, wiec podpis moze sie nie zgadzac
            // mimo oryginalnego pliku. Dlatego ochrona plikow NIE blokuje juz checkow - tylko ostrzega.
            this.getLogger().warning("Vexorac: nie udało się sprawdzić podpisu pliku (" + guardErr + "). Serwer mógł sam przerobić plik i to jest normalne. Antycheat działa dalej.");
        }
        this.konfig = new Konfig(this.getDataFolder(), arg_0 -> ((Vexorac)this).getResource(arg_0), this.getLogger());
        this.konfig.wczytaj();
        this.konfigAC = new KonfigAC(this.getDataFolder(), this.getLogger());
        this.webhook = new Webhook(this);
        this.konfigAC.wczytaj();
        this.settings = new Settings(this.getConfig());
        // nazwa antycheata z anticheat.yml (nazwaAC) jest JEDNYM zrodlem prawdy: nadpisuje
        // settings.name, ktore zasila %name% na bossbarze i w prefixie. Dzieki temu /ac nazwa
        // zmienia i alerty, i bossbar, i przezywa restart.
        this.zastosujNazwe();
        this.violations = new ViolationManager(this);
        this.violations.wczytajNauke();
        this.violations.wczytajNaruszenia();
        this.bossBar = new BossBarManager(this);
        this.wybor = new WyborAdminow(this);
        this.movement = new MovementCheck(this);
        this.combat = new CombatCheck(this);
        this.clicks = new ClickCheck(this);
        this.elytra = new ElytraCheck(this);
        this.noSlow = new NoSlowCheck(this);
        this.aim = new AimCheck(this);
        this.combatExtra = new CombatExtraCheck(this);
        this.licencja = new Licencja(this);
        this.licencja.loadStored();
        this.licencja.serverId();
        this.ustawienia = new Ustawienia(this);
        AcCommand acCommand = new AcCommand(this);
        this.gui = new pl.bellhub.ac.GuiMenu(this);
        this.banLista = new pl.bellhub.ac.BanListaGui(this);
        this.zawsze();
        for (String string : List.of("ac", "alerts")) {
            PluginCommand pluginCommand = this.getCommand(string);
            if (pluginCommand == null) continue;
            pluginCommand.setExecutor((CommandExecutor)acCommand);
            pluginCommand.setTabCompleter((TabCompleter)acCommand);
        }
        Bukkit.getScheduler().runTask((Plugin)this, this::takeLabel);
        // 18.12: serwer Mateusza (BellHub) dziala BEZ licencji - auto-aktywacja po ID serwera.
        // Inne serwery dalej wymagaja /ac acces <klucz>. ID stale w plugins/Vexorac/id.txt.
        boolean wlascicielBellHub = this.licencja.serwerWlasciciela();
        if (this.licencja.aktywny() || wlascicielBellHub) {
            this.aktywuj();
            if (wlascicielBellHub && !this.licencja.aktywny()) {
                this.getLogger().info("Vexorac: to jest znany serwer, więc klucz licencji nie jest potrzebny.");
            } else this.getLogger().info("Vexorac: licencja " + this.licencja.doKiedy() + ".");
        } else this.brakLicencjiWKonsoli();
    }

    private void brakLicencjiWKonsoli() {
        this.getLogger().warning("==================================================");
        this.getLogger().warning(this.licencja.minela() ? "Licencja Vexoraca " + this.licencja.doKiedy() + ". Antycheat jest wyłączony i nikogo nie sprawdza."
                : "Vexorac nie ma licencji, więc na razie nikogo nie sprawdza.");
        this.getLogger().warning("ID tego serwera: " + this.licencja.serverId());
        this.getLogger().warning("Gdy dostaniesz klucz, wpisz w grze albo w konsoli: /ac acces <klucz>");
        this.getLogger().warning("Klucz do tego ID wydaje właściciel pluginu.");
        this.getLogger().warning("==================================================");
    }

    /** To dziala takze bez licencji: panel (sam odmawia), ochrona plikow licencji i pilnowanie jej konca. */
    private void zawsze() {
        Bukkit.getPluginManager().registerEvents((Listener)this.gui, (Plugin)this);
        Bukkit.getPluginManager().registerEvents((Listener)this.banLista, (Plugin)this);
        Bukkit.getScheduler().runTaskTimerAsynchronously((Plugin)this, this.licencja::pilnuj, 400L, 400L);
        Bukkit.getScheduler().runTaskTimer((Plugin)this, this::pilnujKonca, 20L, 20L);
    }

    private long przypomnienie;

    /** Raz na sekunde: czy licencja wlasnie sie skonczyla. W ostatnich dniach raz na dobe przypomina o tym w konsoli i na czacie. */
    private void pilnujKonca() {
        if (!this.zarejestrowano) {
            if (this.licencja.aktywny()) this.aktywuj();       // ktos podmienil klucz w licencja.txt na nowy
            return;
        }
        if (this.licencja.minela()) {
            this.wylacz();
            return;
        }
        int dni = this.licencja.zostaloDni();
        long now = System.currentTimeMillis();
        if (dni < 0 || dni > Licencja.PRZYPOMNIENIE_DNI || now - this.przypomnienie < 86400000L) return;
        this.przypomnienie = now;
        this.getLogger().warning(Slowa.konsola("Licencja Vexoraca kończy się " + this.licencja.doKiedy().replaceFirst("^do ", "") + ". Potem antycheat sam się wyłączy. Nowy klucz do ID "
                + this.licencja.serverId() + " wydaje właściciel pluginu."));
        for (Player p : Bukkit.getOnlinePlayers()) if (p.hasPermission("vexorac.admin")) p.sendMessage(pl.bellhub.ac.util.Kolory.tekst(this.settings.prefix + this.koniecBlisko()));
    }

    /** Przypomnienie dla administratora. */
    String koniecBlisko() {
        return "<yellow>Licencja kończy się <white>" + this.licencja.doKiedy().replaceFirst("^do ", "") + "</white>. <gray>Potem antycheat sam się wyłączy. Wpisz <white>/ac id</white> i poproś właściciela o nowy klucz.";
    }

    /** Koniec licencji: wszystkie checki, alerty, bany i panel zdalny przestaja dzialac od razu, bez restartu. /ac acces wlacza je z powrotem. */
    private void wylacz() {
        this.zarejestrowano = false;
        try {
            Bukkit.getScheduler().cancelTasks((Plugin)this);
            org.bukkit.event.HandlerList.unregisterAll((Plugin)this);
            this.zatrzymaj();
        } finally {
            this.zawsze();      // cokolwiek sie stanie, nowy klucz musi dac sie wpisac bez restartu
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            org.bukkit.inventory.Inventory okno = p.getOpenInventory().getTopInventory();
            if (okno != null && okno.getHolder() != null && okno.getHolder().getClass().getName().startsWith("pl.bellhub.ac.")) p.closeInventory();
        }
        this.brakLicencjiWKonsoli();
        for (Player p : Bukkit.getOnlinePlayers()) if (p.hasPermission("vexorac.admin")) {
            p.sendMessage(pl.bellhub.ac.util.Kolory.tekst(this.settings.prefix + "<red><bold>Licencja się skończyła.</bold></red> <gray>Antycheat jest wyłączony i nikogo nie sprawdza. Wpisz <white>/ac id</white>, poproś właściciela o nowy klucz, a potem wpisz <white>/ac acces \\<klucz>"));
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
        Bukkit.getPluginManager().registerEvents((Listener)new pl.bellhub.ac.check.EventowkaCheck(this), (Plugin)this);
        // zamrozenie przed silnikiem ruchu; caly ruch (fly, speed, timer, jesus, most...) liczy jeden RuchMonitor
        Bukkit.getPluginManager().registerEvents((Listener)new pl.bellhub.ac.check.Zamrozenie(this), (Plugin)this);
        this.ruch = new pl.bellhub.ac.check.RuchMonitor(this);
        Bukkit.getPluginManager().registerEvents((Listener)this.ruch, (Plugin)this);
        this.pakiety = new pl.bellhub.ac.check.Pakiety(this);
        Bukkit.getPluginManager().registerEvents((Listener)this.pakiety, (Plugin)this);
        this.straz = new pl.bellhub.ac.check.Straz(this);
        Bukkit.getPluginManager().registerEvents((Listener)this.nagrania, (Plugin)this);
        this.packets = new PacketCheck(this);
        Bukkit.getPluginManager().registerEvents((Listener)this.packets, (Plugin)this);
        Bukkit.getOnlinePlayers().forEach(this.packets::add);
        Bukkit.getOnlinePlayers().forEach(this.pakiety::dodaj);
        for (Player pl : Bukkit.getOnlinePlayers()) {
            this.join(pl);
        }
        Bukkit.getScheduler().runTaskTimer((Plugin)this, this::tick, 1L, 1L);
        this.scheduleDecay();
        Bukkit.getScheduler().runTaskTimerAsynchronously((Plugin)this, this.violations::flushLog, 40L, 40L);
        // Discord: paczka wpisow najwyzej raz na 2 s, zawsze poza glownym watkiem
        Bukkit.getScheduler().runTaskTimerAsynchronously((Plugin)this, () -> { if (this.webhook != null) this.webhook.wyslijCzekajace(); }, 60L, 40L);
        // trwaly licznik naruszen zapisywany co 10 s (jesli cos sie zmienilo) - przezywa restart
        Bukkit.getScheduler().runTaskTimerAsynchronously((Plugin)this, this.violations::zapiszNaruszenia, 200L, 200L);
        // samouczenie: nauczona baza czystego ruchu zapisywana co 30 s (przezywa restart)
        Bukkit.getScheduler().runTaskTimerAsynchronously((Plugin)this, () -> { if (this.konfigAC != null) this.konfigAC.zapiszNauke(); }, 600L, 600L);
        this.bossBar.start();
        Bukkit.getScheduler().runTaskAsynchronously((Plugin)this, this::wczytajDzis);
        this.getLogger().info("Vexorac działa i pilnuje serwera.");
        Bukkit.getScheduler().runTask((Plugin)this, () -> this.getLogger().info(this.violations.banInfo()));
        this.loadPanel();
        // "wlaczony" z mozg.yml / wykrywanie/checki.yml nakladamy na panel
        this.konfigAC.zastosujPanel(this);
        this.api = new ApiServer(this, this.panelPort, this.panelToken);
        this.api.start();
        this.getLogger().info("==================================================");
        this.getLogger().info("Vexorac: panel zdalny");
        this.getLogger().info("  Port API: " + this.panelPort + "   Token: " + this.panelToken);
        this.getLogger().info("  W aplikacji wpisz IP serwera, ten port i token.");
        this.getLogger().info("  Port musi być dodany w panelu hostingu.");
        this.getLogger().info("==================================================");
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
            this.getLogger().warning("Komendę /ac zajmuje inny plugin. Używaj /vexorac.");
            return;
        }
        map.put("ac", pluginCommand);
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.updateCommands();
        }
        this.getLogger().info("Komenda /ac otwiera teraz Vexorac.");
    }

    public FileConfiguration getConfig() {
        return this.konfig.razem();
    }

    public void reloadConfig() {
        this.reload();
    }

    /** Nazwa antycheata (nazwaAC) jest zrodlem prawdy: nadpisuje settings.name (= %name% na
     *  bossbarze i w prefixie) oraz usuwa stara nazwe "BellHubAC" z prefixu, gdyby byla wpisana
     *  literalnie w jego configu. Dzieki temu nazwa jest "wszedzie" ta sama. */
    public void zastosujNazwe() {
        if (this.konfigAC == null || this.settings == null) return;
        String n = this.konfigAC.nazwaAC;
        if (n == null || n.trim().isEmpty()) return;
        this.settings.name = n;
        if (this.settings.prefix != null && this.settings.prefix.contains("BellHubAC")) {
            this.settings.prefix = this.settings.prefix.replace("BellHubAC", n);
        }
    }

    public void saveConfig() {
    }

    public Konfig konfig() {
        return this.konfig;
    }

    public KonfigAC konfigAC() {
        return this.konfigAC;
    }

    private final pl.bellhub.ac.Kalibracja kalibracja = new pl.bellhub.ac.Kalibracja();
    public pl.bellhub.ac.Kalibracja kalibracja() {
        return this.kalibracja;
    }

    private Ustawienia ustawienia;
    /** Wszystko, co mozna zmienic z gry. */
    public Ustawienia ustawienia() { return this.ustawienia; }

    /** Gracze, ktorych administrator kazal przez jakis czas nie sprawdzac (/ac pomin). Po restarcie lista jest pusta. */
    private static final Map<UUID, Long> POMIJANI = new java.util.concurrent.ConcurrentHashMap<UUID, Long>();

    public void pomin(UUID id, long ms) { if (ms <= 0L) POMIJANI.remove(id); else POMIJANI.put(id, System.currentTimeMillis() + ms); }

    /** Ile jeszcze milisekund gracz nie jest sprawdzany (0 = jest pilnowany). */
    public static long pomijany(UUID id) {
        Long d = POMIJANI.get(id);
        if (d == null) return 0L;
        long zostalo = d - System.currentTimeMillis();
        if (zostalo > 0L) return zostalo;
        POMIJANI.remove(id, d);
        return 0L;
    }

    /** /ac reset: licznik wykryc na zero i koniec wszystkich blokad. */
    public void wyczysc(UUID id) {
        this.violations.resetNaruszenia(id);
        if (this.straz != null) this.straz.zapomnij(id);
    }

    public BossBarManager bossBar() {
        return this.bossBar;
    }

    public void onDisable() {
        this.zatrzymaj();
        if (this.webhook != null) this.webhook.zamknij();
        if (this.licencja != null) this.licencja.pilnuj();
    }

    /** Konczy wszystko, co wlaczylo aktywuj(), i zapisuje liczniki. */
    private void zatrzymaj() {
        if (this.api != null) {
            this.api.stop();
        }
        this.nagrania.stopWszystkie();
        if (this.packets != null) {
            this.packets.stop();
        }
        if (this.pakiety != null) {
            this.pakiety.stop();
        }
        if (this.bossBar != null) {
            this.bossBar.stop();
        }
        if (this.violations != null) {
            this.violations.flushLog();
            this.violations.zapiszNaruszenia();
        }
        if (this.konfigAC != null) this.konfigAC.zapiszNauke();
        this.data.clear();
        this.mobHistory.clear();
        this.mobSeen.clear();
        this.remembered.clear();
    }

    /** Pelne przeladowanie wszystkich plikow (/ac reload i przycisk w GUI). Zwraca pliki z bledem. */
    public List<String> reload() {
        this.konfig.wczytaj();
        List<String> bledy = new ArrayList<String>(this.konfig.bledy());
        bledy.addAll(this.konfigAC.wczytaj());
        this.settings = new Settings(this.getConfig());
        this.zastosujNazwe();
        if (this.zarejestrowano) {
            this.konfigAC.zastosujPanel(this);
            this.scheduleDecay();
            this.bossBar.start();
        }
        return bledy;
    }

    // ================= PANEL ZDALNY (API) =================
    public int onlineCount() { return this.onlineCount; }
    public String wersja() { return this.wersjaCache; }
    public int flagiDzis() { return this.dzis(0, 0)[0]; }
    public int banyDzis() { return this.dzis(0, 0)[1]; }
    public void markFlaga() { this.dzis(1, 0); }
    public void markBan() { this.dzis(0, 1); }

    /** Wykrycia i bany z dzisiaj; o polnocy licza sie od nowa. */
    private synchronized int[] dzis(int flagi, int bany) {
        java.time.LocalDate d = java.time.LocalDate.now();
        if (!d.equals(this.dzien)) {
            this.dzien = d;
            this.flagiDzis = this.banyDzis = 0;
        }
        this.flagiDzis += flagi;
        this.banyDzis += bany;
        return new int[]{this.flagiDzis, this.banyDzis};
    }

    /** Po restarcie serwera liczniki "dzis" odtwarza z historii. */
    private void wczytajDzis() {
        String dzis = "[" + java.time.LocalDate.now();
        int flagi = 0, bany = 0;
        for (String l : this.violations.liniaHistorii()) {
            if (!l.startsWith(dzis)) continue;
            if (l.contains("| AUTOMATIC BAN |")) ++bany;
            else if (l.contains("| Violations: ")) ++flagi;
        }
        this.dzis(flagi, bany);
    }

    private pl.bellhub.ac.GuiMenu gui;
    public pl.bellhub.ac.GuiMenu gui() { return this.gui; }
    private pl.bellhub.ac.BanListaGui banLista;
    public pl.bellhub.ac.BanListaGui banLista() { return this.banLista; }
    /** Czy plugin jest aktywny (licencja OK / auto-aktywacja). Bez tego checki sa wylaczone. */
    public boolean aktywowany() { return this.zarejestrowano; }
    public pl.bellhub.ac.check.CheckType[] panelChecki() { return PANEL_CHECKI; }
    public boolean panelAktywny(pl.bellhub.ac.check.CheckType ct) { return this.panelAktywne.contains(ct); }
    public java.util.Set<pl.bellhub.ac.check.CheckType> panelAktywne() { return this.panelAktywne; }

    public void setCheckAktywny(pl.bellhub.ac.check.CheckType ct, boolean on) {
        this.przelacz(java.util.Collections.singletonMap(ct, on));
    }

    public void setWszystkieAktywne(boolean on) {
        Map<pl.bellhub.ac.check.CheckType, Boolean> stany = new java.util.EnumMap<pl.bellhub.ac.check.CheckType, Boolean>(pl.bellhub.ac.check.CheckType.class);
        for (pl.bellhub.ac.check.CheckType ct : PANEL_CHECKI) stany.put(ct, on);
        this.przelacz(stany);
    }

    /** Przelaczenie z GUI/panelu zdalnego: od razu dziala i zostaje po restarcie oraz /ac reload. */
    private void przelacz(Map<pl.bellhub.ac.check.CheckType, Boolean> stany) {
        this.ustawPanel(stany);
        this.konfigAC.ustawWlaczone(stany);
    }

    /** Ustaw stan checkow i jednym zapisem zachowaj panel.yml. */
    void ustawPanel(Map<pl.bellhub.ac.check.CheckType, Boolean> stany) {
        for (Map.Entry<pl.bellhub.ac.check.CheckType, Boolean> e : stany.entrySet()) {
            if (e.getValue()) this.panelAktywne.add(e.getKey()); else this.panelAktywne.remove(e.getKey());
        }
        this.wylaczNieaktywne();
        this.savePanel();
    }

    /**
     * Stare checki patrza na settings.enabled, a nie na panel - dlatego wylaczony w GUI Reach dalej blokowal ciosy.
     * Tu panel staje sie jedynym wlacznikiem, a stare checki ruchu sa zgaszone na stale (liczy je RuchMonitor).
     */
    private void wylaczNieaktywne() {
        for (pl.bellhub.ac.check.CheckType ct : pl.bellhub.ac.check.CheckType.values()) {
            Settings.CheckSettings cs = this.settings.check(ct);
            if (cs == null) continue;
            // straznik zalewania pakietami jest stary, ale dziala dalej i patrzy na to ustawienie
            if (ct == pl.bellhub.ac.check.CheckType.PACKETSPAM) cs.enabled = this.panelAktywne.contains(ct);
            else if (ViolationManager.SILNIK_RUCHU.contains(ct)) cs.enabled = false;
            else if (W_PANELU.contains(ct)) cs.enabled = this.panelAktywne.contains(ct);
        }
    }

    private java.io.File panelPlik() {
        return new java.io.File(this.getDataFolder(), "panel.yml");
    }

    private void loadPanel() {
        try {
            java.io.File f = this.panelPlik();
            org.bukkit.configuration.file.YamlConfiguration y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(f);
            boolean nowy = !f.exists();
            this.panelPort = y.getInt("port", 8765);
            this.panelToken = y.getString("token", "");
            if (this.panelToken == null || this.panelToken.isEmpty()) {
                this.panelToken = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            }
            this.panelAktywne.clear();
            java.util.List<String> lista = y.getStringList("aktywne");
            if (nowy || !y.isSet("aktywne")) {
                for (pl.bellhub.ac.check.CheckType ct : PANEL_DOMYSLNE) this.panelAktywne.add(ct);
            } else {
                for (String s : lista) {
                    try { this.panelAktywne.add(pl.bellhub.ac.check.CheckType.valueOf(s.trim().toUpperCase())); }
                    catch (Exception ignored) {}
                }
            }
            this.savePanel();
        } catch (Exception e) {
            this.getLogger().warning("Vexorac: nie mogę wczytać panel.yml (" + e.getMessage() + "). Używam domyślnych.");
            this.panelAktywne.clear();
            for (pl.bellhub.ac.check.CheckType ct : PANEL_DOMYSLNE) this.panelAktywne.add(ct);
        }
    }

    private synchronized void savePanel() {
        try {
            org.bukkit.configuration.file.YamlConfiguration y = new org.bukkit.configuration.file.YamlConfiguration();
            y.set("port", this.panelPort);
            y.set("token", this.panelToken);
            java.util.List<String> lista = new java.util.ArrayList<String>();
            for (pl.bellhub.ac.check.CheckType ct : this.panelAktywne) lista.add(ct.name());
            y.set("aktywne", lista);
            Pliki.zapisz(this.panelPlik().toPath(), y.saveToString());
        } catch (Exception e) {
            this.getLogger().warning("Vexorac: nie mogę zapisać panel.yml (" + e.getMessage() + ").");
        }
    }
    public int panelPort() { return this.panelPort; }
    public String panelToken() { return this.panelToken; }
    // ================= /PANEL =================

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
        if (n3 % 20 == 0) {
            this.onlineCount = Bukkit.getOnlinePlayers().size();
        }
        this.world.newTick();
        this.tickMs = 1000.0 / (double)Math.max(1.0f, Bukkit.getServerTickManager().getTickRate());
        if (n3 % 2 == 0) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                Runnable puls = this.data(player).puls;
                try {
                    if (puls != null) puls.run();
                } catch (RuntimeException e) {      // lacze tego gracza wlasnie sie zamyka; reszty graczy to nie dotyczy
                    this.data(player).puls = null;
                }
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
            // osobno, zeby blad w starszym checku nie wylaczal zegara, blokad scaffolda, aury itd.
            try {
                this.movement.timer((Player)object2, playerData2, n3);
                this.straz.tick((Player)object2);
            }
            catch (RuntimeException runtimeException) {
                this.getLogger().warning("Vexorac: błąd przy sprawdzaniu gracza " + object2.getName() + ": " + String.valueOf(runtimeException));
            }
            try {
                this.movement.tick((Player)object2, playerData2, n3, this.lagging);
                this.combat.tick((Player)object2, playerData2, n3);
                this.elytra.tick((Player)object2, playerData2, n3, this.lagging);
                this.spin.tick((Player)object2, playerData2, n3, this.lagging);
                this.aim.tick((Player)object2, playerData2, n3, this.lagging);
                this.combatExtra.tick((Player)object2, playerData2, n3);
                this.noSlow.tick((Player)object2, playerData2, n3, this.lagging);
                this.inventory.tick((Player)object2, playerData2, n3);
                this.cheats.tick((Player)object2, playerData2, n3, this.lagging);
            }
            catch (RuntimeException runtimeException) {
                this.getLogger().warning("Vexorac: błąd przy sprawdzaniu gracza " + object2.getName() + ": " + String.valueOf(runtimeException));
            }
        }
    }

    public ArrayDeque<PlayerData.Snapshot> mobHistory(int n) {
        return this.mobHistory.get(n);
    }

    private void join(Player player) {
        PlayerData playerData = this.data(player);
        this.wybor.wejscie(player);
        playerData.exemptUntil = Bukkit.getCurrentTick() + 60;
        playerData.lastGroundLoc = player.getLocation().clone();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent playerJoinEvent) {
        this.join(playerJoinEvent.getPlayer());
        this.bossBar.refreshViewer(playerJoinEvent.getPlayer());
        if (this.webhook != null) this.webhook.wejscie(playerJoinEvent.getPlayer());
        if (ViolationManager.trybNauki && playerJoinEvent.getPlayer().hasPermission("vexorac.admin")) {
            Bukkit.getScheduler().runTaskLater((Plugin)this, () -> {
                if (ViolationManager.trybNauki) playerJoinEvent.getPlayer().sendMessage(Kolory.tekst(this.settings.prefix
                        + "<yellow>Włączony jest tryb nauki, więc nikt nie dostaje bana. <gray>Wyłączysz go w <white>/ac gui</white>."));
            }, 60L);
        }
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
        if (!POMIJANI.isEmpty() && permissible instanceof Player p && pomijany(p.getUniqueId()) > 0L) return true;
        return permissible.hasPermission("vexorac.bypass") && !permissible.hasPermission("vexorac.gwiazdka.test");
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

