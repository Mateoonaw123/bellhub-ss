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
 *  org.bukkit.entity.Entity
 *  org.bukkit.entity.LivingEntity
 *  org.bukkit.entity.Player
 *  org.bukkit.permissions.Permissible
 *  org.bukkit.plugin.Plugin
 *  org.bukkit.potion.PotionEffectType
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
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
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permissible;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffectType;
import pl.bellhub.ac.Vexorac;
import pl.bellhub.ac.Kary;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.Settings;
import pl.bellhub.ac.check.CheckType;
import pl.bellhub.ac.util.Kolory;

public final class ViolationManager {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int LOG_QUEUE_MAX = 5000;
    private static final long LOG_FILE_MAX = 0xA00000L;
    private final Vexorac plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private final ConcurrentLinkedQueue<String> logQueue = new ConcurrentLinkedQueue();
    private final AtomicInteger logSize = new AtomicInteger();
    public final Set<UUID> alertsDisabled = new HashSet<UUID>();
    private static final Set<CheckType> LAGODNE = EnumSet.of(CheckType.AIM, new CheckType[]{CheckType.INVMOVE, CheckType.BLINK, CheckType.NOFALL, CheckType.FLY, CheckType.TIMER, CheckType.REACH, CheckType.HITBOX, CheckType.WALLHIT, CheckType.PACKETSPAM, CheckType.NOSLOW, CheckType.VELOCITY, CheckType.TRIGGERBOT, CheckType.WEBBYPASS});
    private static final Set<CheckType> POTWIERDZ = EnumSet.of(CheckType.HITBOX, new CheckType[]{CheckType.MULTIAURA, CheckType.AIM, CheckType.WALLHIT, CheckType.MULTITASK, CheckType.TRIGGERBOT, CheckType.FLY, CheckType.INVMOVE, CheckType.VELOCITY, CheckType.NOSLOW});
    private static final Set<CheckType> RUCH = EnumSet.of(CheckType.VELOCITY, new CheckType[]{CheckType.FLY, CheckType.SPEED, CheckType.STRAFE, CheckType.NOFALL, CheckType.TIMER, CheckType.STEP, CheckType.FASTCLIMB});
    private static final Map<PlayerData, Long> LEWITACJA = new WeakHashMap<PlayerData, Long>();
    private static final Map<PlayerData, Map<CheckType, ArrayDeque<Long>>> OSTATNIE = new WeakHashMap<PlayerData, Map<CheckType, ArrayDeque<Long>>>();
    private static final int PROG_BAN_WYKRYC = 5;
    private static final long OKNO_BAN_WYKRYC_MS = 600000L;
    private static final Map<PlayerData, ArrayDeque<Long>> WYKRYCIA = new WeakHashMap<PlayerData, ArrayDeque<Long>>();
    // ===== OSOBNY, TRWALY licznik naruszen PER CHEAT (per UUID+CheckType) z WYGASANIEM w czasie.
    // Kazdy rodzaj cheata ma wlasny licznik VL; 5 wykryc TEGO SAMEGO typu = auto-ban (prog z config).
    // VL stopniowo wygasa (ban.wygasanie-sekund) - pojedyncze anomalie/lagi nie kumuluja sie w ban.
    // Zapis do pliku naruszenia.yml (przezywa restart). double[]{wartoscVL, czasOstatniejMs}.
    // Ochrona przed podwojnym naliczaniem tego samego zdarzenia: cooldown per gracz+check.
    private final java.util.concurrent.ConcurrentHashMap<UUID, EnumMap<CheckType, double[]>> vlBan = new java.util.concurrent.ConcurrentHashMap<UUID, EnumMap<CheckType, double[]>>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, EnumMap<CheckType, Long>> ostNalicz = new java.util.concurrent.ConcurrentHashMap<UUID, EnumMap<CheckType, Long>>();
    private volatile boolean naruszeniaDirty = false;
    private static final long NALICZ_COOLDOWN_MS = 400L;
    // Mateusz: KAZDA blokada ruchu (setback/deny) ma byc widoczna na alertach. Lekki throttle
    // per gracz+check, zeby nie zalac czatu 20 liniami/s (gdy ktos jest cofany co tick).
    private final java.util.concurrent.ConcurrentHashMap<UUID, EnumMap<CheckType, Long>> blokadaOst = new java.util.concurrent.ConcurrentHashMap<UUID, EnumMap<CheckType, Long>>();
    private static final long BLOKADA_ALERT_MS = 150L;
    // 18.12 Eventowki (BellCore/MinestarEventowki, np. lod na patyku): gdy gracz uzyje eventowki,
    // on i gracze obok sa pod wplywem nienaturalnej fizyki - przez chwile NIC nie zglaszamy (to poprawne zachowanie).
    private static final Map<PlayerData, Long> EVENTOWKA = new WeakHashMap<PlayerData, Long>();
    private static final long EVENTOWKA_OKNO_MS = 2500L;
    /** Ruch i mosty liczy WYLACZNIE RuchMonitor. Stare odpowiedniki (MovementCheck, NoSlowCheck, InventoryCheck,
     *  Zegar...) sa wylaczone w calosci: potrafily po cichu cofnac gracza, czego nie bylo widac na alertach. */
    public static final Set<CheckType> SILNIK_RUCHU = EnumSet.of(CheckType.FLY, new CheckType[]{CheckType.SPEED, CheckType.TIMER,
            CheckType.WEBBYPASS, CheckType.NOSLOW, CheckType.STEP, CheckType.WATERWALK, CheckType.FASTCLIMB, CheckType.SPIDER,
            CheckType.PHASE, CheckType.HIGHJUMP, CheckType.NOFALL, CheckType.STRAFE, CheckType.INVMOVE, CheckType.AIRWALK,
            CheckType.SCAFFOLD, CheckType.VELOCITY, CheckType.WATERSPEED, CheckType.BLINK, CheckType.TELEPORT,
            // 1.7.108: licza je Bloki, Rece i Ciosy (z kolejnosci pakietow klienta)
            CheckType.AUTOTOTEM, CheckType.CRITICALS, CheckType.AIMLOCK, CheckType.AUTOTRAP, CheckType.AUTOWEB,
            CheckType.SELFTRAP, CheckType.AUTOARMOR, CheckType.SPEEDMINE,
            // 1.7.110: liczy go Spust, stary sposob (CombatExtraCheck) tylko zgadywal
            CheckType.TRIGGERBOT,
            // 1.7.112: liczy go klasa Skrzynie; stary sposob patrzyl tylko na pierwsze klikniecie w co drugiej skrzyni
            CheckType.CHESTSTEALER,
            // 1.7.114: liczy je klasa Zasady
            CheckType.NOSWING, CheckType.SPRINT, CheckType.BOATFLY, CheckType.BADPACKETS, CheckType.PACKETORDER, CheckType.PACKETSPAM,
            CheckType.SPAMMER});
    /** Wykrycia, ktore porownuja gracza z miejscem celu, a to zalezy od lacza. */
    private static final Set<CheckType> ZALEZNE_OD_LACZA = EnumSet.of(CheckType.REACH, CheckType.HITBOX, CheckType.WALLHIT);
    /** Starsze checki, ktore licza czynnosci na tick albo na sekunde: lag dowozi je naraz i kazdy wyglada wtedy jak cheat. */
    private static final Set<CheckType> LICZA_SZYBKOSC = EnumSet.of(CheckType.NUKER, new CheckType[]{CheckType.CRYSTAL, CheckType.ANCHOR,
            CheckType.WEAPONSWAP, CheckType.FASTUSE, CheckType.FASTPLACE, CheckType.AIRPLACE, CheckType.CHESTSTEALER, CheckType.MULTIAURA,
            CheckType.MULTITASK, CheckType.AUTOCLICKER, CheckType.GHOSTHAND});
    private static final Set<CheckType> TYLKO_BLOKADA = EnumSet.of(CheckType.CRYSTAL, new CheckType[]{CheckType.ANCHOR, CheckType.NUKER,
            CheckType.GHOSTHAND, CheckType.WEAPONSWAP, CheckType.FASTUSE});
    public static volatile boolean trybNauki = false;
    private static final Map<CheckType, Double> WYUCZONE = new EnumMap<CheckType, Double>(CheckType.class);
    /** Checki, dla ktorych pierwsza liczba w opisie jest zmierzona wartoscia (tylko te da sie "nauczyc"). */
    private static final Set<CheckType> UCZACE = EnumSet.of(CheckType.REACH, CheckType.AUTOCLICKER);
    private static final double NAUKA_REACH_MAX = 3.3;   // wyzej to juz cheat, nawet jesli tak "nauczono"
    // Setback dla "cichych" checkow robimy TYLKO gdy cheat jest naprawde ewidentny (razace wykrycie albo spam w krotkim czasie).
    private static final int SETBACK_PROG_SPAM = 3;        // tyle wykryc tego checka...
    private static final long SETBACK_OKNO_MS = 5000L;      // ...w tylu ms = ewidentny cheat
    private static final long SETBACK_WAZNOSC_MS = 400L;    // jak dlugo pozwolenie na setback jest wazne (cofnij wolane zaraz po flag)
    private static final Map<PlayerData, Map<CheckType, ArrayDeque<Long>>> SETBACK_HIST = new WeakHashMap<PlayerData, Map<CheckType, ArrayDeque<Long>>>();
    private static final Map<PlayerData, Long> SETBACK_OK = new WeakHashMap<PlayerData, Long>();

    /** Czy w tej chwili (zaraz po flag) wolno cofnac gracza. true tylko gdy ostatnie "ciche" wykrycie bylo ewidentne. */
    public boolean setbackDozwolony(PlayerData playerData) {
        Long u = SETBACK_OK.get(playerData);
        return u != null && System.currentTimeMillis() < u;
    }
    private boolean nauczono = false;

    private static final java.util.regex.Pattern LICZBA = java.util.regex.Pattern.compile("(\\d+)(?:[.,](\\d+))?");

    /** Zmierzona wartosc z opisu, np. "3.42 kratki (ping 80)" -> 3.42. NaN gdy check nie podaje wartosci. */
    private static double zmierzona(CheckType typ, String opis) {
        if (opis == null || !UCZACE.contains(typ)) return Double.NaN;
        java.util.regex.Matcher m = LICZBA.matcher(opis);
        if (!m.find()) return Double.NaN;
        return Double.parseDouble(m.group(1) + "." + (m.group(2) == null ? "0" : m.group(2)));
    }

    public void wczytajNauke() {
        try {
            Path p = this.plugin.getDataFolder().toPath().resolve("nauka-testuj.yml");
            if (!Files.exists(p, new LinkOption[0])) {
                return;
            }
            WYUCZONE.clear();
            for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                String t = line.trim();
                int idx;
                if (t.isEmpty() || t.startsWith("#") || (idx = t.indexOf(58)) <= 0) continue;
                String klucz = t.substring(0, idx).trim();
                String war = t.substring(idx + 1).trim();
                try {
                    CheckType ct = CheckType.valueOf((String)klucz.toUpperCase());
                    WYUCZONE.put(ct, Double.parseDouble(war));
                }
                catch (Exception exception) {}
            }
        }
        catch (Exception exception) {
            this.plugin.getLogger().warning("Nie mogę wczytać nauka-testuj.yml: " + exception.getMessage());
        }
    }

    private void zapiszNauke() {
        try {
            Path dir = this.plugin.getDataFolder().toPath();
            Files.createDirectories(dir, new FileAttribute[0]);
            Path p = dir.resolve("nauka-testuj.yml");
            StringBuilder sb = new StringBuilder();
            sb.append("# Wyuczone (poprawne) maksymalne wartości - tryb /ac testuj\n");
            for (Map.Entry<CheckType, Double> e : WYUCZONE.entrySet()) {
                sb.append(((CheckType)e.getKey()).name()).append(": ").append(e.getValue()).append("\n");
            }
            Files.write(p, sb.toString().getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        }
        catch (Exception exception) {
            this.plugin.getLogger().warning("Nie mogę zapisać nauka-testuj.yml: " + exception.getMessage());
        }
    }

    // ================= WSPOLNY, TRWALY SYSTEM NARUSZEN (ban po 5, widoczny) =================

    private int progBan() {
        KonfigAC k = this.plugin.konfigAC();
        return k != null ? Math.max(1, k.progBan) : PROG_BAN_WYKRYC;
    }

    /** Prog bana dla KONKRETNEGO checka (per-check z pliku, fallback globalny). */
    private int progBan(CheckType typ) {
        KonfigAC k = this.plugin.konfigAC();
        return k != null ? k.progFor(typ) : PROG_BAN_WYKRYC;
    }

    private long wygasMs() {
        KonfigAC k = this.plugin.konfigAC();
        return k != null ? k.wygasanieMs() : 45000L;
    }

    /** Wygasanie VL dla KONKRETNEGO checka (per-check z pliku, fallback globalny). */
    private long wygasMs(CheckType typ) {
        KonfigAC k = this.plugin.konfigAC();
        return k != null ? k.wygasMsFor(typ) : 45000L;
    }

    /** Aktualne VL danego typu PO WYGASNIECIU: spada o 1 za KAZDY pelny okres wygasMs bez
     *  nowych wykryc. Dzieki temu 5 szybkich wykryc = dokladnie 5 (ban), a pojedyncze anomalie
     *  z duzymi przerwami wygasaja (nie kumuluja sie w ban). */
    private double vlTeraz(UUID id, CheckType typ, long now) {
        EnumMap<CheckType, double[]> m = this.vlBan.get(id);
        if (m == null) return 0.0;
        double[] v = m.get(typ);
        if (v == null) return 0.0;
        double ubytek = Math.floor((double) (now - v[1]) / (double) this.wygasMs(typ));
        return Math.max(0.0, v[0] - ubytek);
    }

    /** Najwyzsze VL gracza po wszystkich typach (dla zgodnosci/bossbara). */
    public int naruszenia(UUID id) {
        long now = System.currentTimeMillis();
        EnumMap<CheckType, double[]> m = this.vlBan.get(id);
        if (m == null) return 0;
        double max = 0.0;
        for (CheckType t : m.keySet()) max = Math.max(max, this.vlTeraz(id, t, now));
        return (int) Math.floor(max);
    }

    /** Mapa VL per cheat (tylko >0) - do /anticheat violations. */
    public Map<CheckType, Integer> naruszeniaMapa(UUID id) {
        long now = System.currentTimeMillis();
        EnumMap<CheckType, Integer> out = new EnumMap<CheckType, Integer>(CheckType.class);
        EnumMap<CheckType, double[]> m = this.vlBan.get(id);
        if (m == null) return out;
        for (CheckType t : m.keySet()) {
            int v = (int) Math.floor(this.vlTeraz(id, t, now));
            if (v > 0) out.put(t, v);
        }
        return out;
    }

    /** Reczny reset VL gracza (/anticheat reset). */
    public void resetNaruszenia(UUID id) {
        this.vlBan.remove(id);
        this.zamrozenieDo.remove(id);
        this.naruszeniaDirty = true;
    }

    /** Wczytaj trwaly licznik naruszen z pliku (wolane w onEnable). Format: uuid|checkkey: wartosc. */
    public void wczytajNaruszenia() {
        try {
            Path p = this.plugin.getDataFolder().toPath().resolve("naruszenia.yml");
            if (!Files.exists(p, new LinkOption[0])) return;
            this.vlBan.clear();
            long now = System.currentTimeMillis();
            for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                String t = line.trim();
                int idx;
                if (t.isEmpty() || t.startsWith("#") || (idx = t.indexOf(58)) <= 0) continue;
                try {
                    String klucz = t.substring(0, idx).trim();
                    double val = Double.parseDouble(t.substring(idx + 1).trim());
                    int sep = klucz.indexOf('|');
                    if (sep <= 0 || val <= 0.0) continue;
                    UUID id = UUID.fromString(klucz.substring(0, sep).trim());
                    CheckType typ = CheckType.odKlucza(klucz.substring(sep + 1).trim());
                    if (typ == null) continue;
                    EnumMap<CheckType, double[]> m = this.vlBan.computeIfAbsent(id, k -> new EnumMap<CheckType, double[]>(CheckType.class));
                    m.put(typ, new double[]{Math.min(val, this.progBan(typ)), now});
                } catch (Exception ignore) {}
            }
        } catch (Exception e) {
            this.plugin.getLogger().warning("Nie mogę wczytać naruszenia.yml: " + e.getMessage());
        }
    }

    /** Zapisz trwaly licznik naruszen na dysk (wolane okresowo i w onDisable). */
    public synchronized void zapiszNaruszenia() {
        if (!this.naruszeniaDirty) return;
        try {
            Path dir = this.plugin.getDataFolder().toPath();
            Files.createDirectories(dir, new FileAttribute[0]);
            long now = System.currentTimeMillis();
            StringBuilder sb = new StringBuilder("# Trwały licznik naruszeń PER CHEAT (uuid|cheat: VL). Próg bana z anticheat.yml.\n");
            for (Map.Entry<UUID, EnumMap<CheckType, double[]>> e : this.vlBan.entrySet()) {
                for (CheckType t : e.getValue().keySet()) {
                    double v = this.vlTeraz(e.getKey(), t, now);
                    if (v > 0.05) {
                        sb.append(e.getKey()).append('|').append(t.key()).append(": ")
                          .append(String.format(java.util.Locale.US, "%.2f", v)).append('\n');
                    }
                }
            }
            Files.write(dir.resolve("naruszenia.yml"), sb.toString().getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            this.naruszeniaDirty = false;
        } catch (Exception e) {
            this.plugin.getLogger().warning("Nie mogę zapisać naruszenia.yml: " + e.getMessage());
        }
    }

    /** Dopisz zdarzenie do historii (plik historia.log) - nick, UUID, cheat, godzina, powod, licznik. */
    private void historia(Player p, CheckType typ, String powod, int c, boolean ban, boolean ruch) {
        this.dopisz("historia.log", "[" + LocalDateTime.now().format(TIME) + "] " + p.getName() + " (" + p.getUniqueId() + ") | "
                + typ.display() + " | " + (ban ? "AUTOMATIC BAN" : (ruch ? "blokada ruchu" : "wykrycie")) + " | "
                + (powod == null ? "" : powod.replace('\n', ' ')) + " | Violations: " + c + "/" + this.progBan(typ) + "\n");
    }

    private static final String CSV_NAGLOWEK = "czas;gracz;uuid;check;akcja;powod;vl;prog;swiat;x;y;z;onGround;velX;velY;velZ;ping\n";

    /**
     * SZCZEGOLOWA historia KAZDEGO niepoprawnego zagrania (historia/zdarzenia.csv): czas, gracz, check, akcja,
     * powod ze zmierzona wartoscia, VL, pozycja, predkosc, ping - do pozniejszego polepszania wykrywania.
     */
    public void historiaDetal(Player p, CheckType typ, String powod, double vl, boolean ban, boolean liczone) {
        try {
            org.bukkit.Location loc = p.getLocation();
            org.bukkit.util.Vector v = p.getVelocity();
            this.dopisz("historia/zdarzenia.csv", LocalDateTime.now().format(TIME) + ";" + p.getName() + ";" + p.getUniqueId() + ";"
                    + typ.display() + ";" + (ban ? "BAN" : (liczone ? "wykrycie" : "blokada")) + ";"
                    + (powod == null ? "" : powod.replace(';', ',').replace('\n', ' '))
                    + String.format(java.util.Locale.US, ";%.2f;%d;%s;%.2f;%.2f;%.2f;%b;%.3f;%.3f;%.3f;%d\n", vl, this.progBan(typ),
                            loc.getWorld() == null ? "?" : loc.getWorld().getName(), loc.getX(), loc.getY(), loc.getZ(),
                            p.isOnGround(), v.getX(), v.getY(), v.getZ(), p.getPing()));
        } catch (RuntimeException ignore) {}
    }

    // Wpisy czekaja w kolejce, a na dysk zapisuje je zadanie w tle (flushLog, co 2 s i przy wylaczaniu).
    // Zapis przy kazdym cofnieciu na glownym watku potrafil przycinac serwer, gdy ktos latal.
    private final ConcurrentLinkedQueue<String[]> zapisy = new ConcurrentLinkedQueue<String[]>();
    private final AtomicInteger zapisyIle = new AtomicInteger();

    private void dopisz(String plik, String linia) {
        if (this.zapisyIle.get() >= 20000) return;
        this.zapisyIle.incrementAndGet();
        this.zapisy.add(new String[]{plik, linia});
    }

    private void zapiszKolejke() {
        java.util.LinkedHashMap<String, StringBuilder> pliki = new java.util.LinkedHashMap<String, StringBuilder>();
        String[] w;
        while ((w = this.zapisy.poll()) != null) {
            this.zapisyIle.decrementAndGet();
            pliki.computeIfAbsent(w[0], k -> new StringBuilder()).append(w[1]);
        }
        for (Map.Entry<String, StringBuilder> e : pliki.entrySet()) {
            try {
                Path f = this.plugin.getDataFolder().toPath().resolve(e.getKey());
                Files.createDirectories(f.getParent());
                if (Files.exists(f) && Files.size(f) > LOG_FILE_MAX) Files.move(f, stary(f), StandardCopyOption.REPLACE_EXISTING);
                String naglowek = e.getKey().endsWith(".csv") && !Files.exists(f) ? CSV_NAGLOWEK : "";
                Files.writeString(f, naglowek + e.getValue(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException ex) {
                this.plugin.getLogger().warning("Nie mogę zapisać " + e.getKey() + ": " + ex.getMessage());
            }
        }
    }

    /** historia.log -> historia-stare.log */
    private static Path stary(Path f) {
        String n = f.getFileName().toString();
        int k = n.lastIndexOf('.');
        return f.resolveSibling(n.substring(0, k) + "-stare" + n.substring(k));
    }

    /** Cala historia (poprzedni plik + obecny), od najstarszych wpisow. */
    public List<String> liniaHistorii() {
        this.flushLog();
        ArrayList<String> wynik = new ArrayList<String>();
        Path f = this.plugin.getDataFolder().toPath().resolve("historia.log");
        for (Path p : List.of(stary(f), f)) {
            try {
                if (Files.exists(p)) wynik.addAll(Files.readAllLines(p, StandardCharsets.UTF_8));
            } catch (IOException ex) {
                this.plugin.getLogger().warning("Nie mogę odczytać " + p.getFileName() + ": " + ex.getMessage());
            }
        }
        return wynik;
    }

    /** Ostatnie wpisy historii dla gracza (po nicku), najnowsze na koncu. Do /anticheat history. */
    public java.util.List<String> historiaGracza(String nick, int max) {
        ArrayList<String> wynik = new ArrayList<String>();
        String szukaj = " " + nick + " (";
        for (String l : this.liniaHistorii()) {
            if (l.contains(szukaj)) wynik.add(l);
        }
        return wynik.size() <= max ? wynik : new ArrayList<String>(wynik.subList(wynik.size() - max, wynik.size()));
    }

    /** Odbanuj gracza: uruchom konfigurowalna komende unban + wyczysc liczniki/flage banu. */
    public void odbanuj(String nick, UUID uuid) {
        KonfigAC k = this.plugin.konfigAC();
        String wzor = (k != null && k.unbanKomenda != null && !k.unbanKomenda.trim().isEmpty())
                ? k.unbanKomenda : "pardon {gracz}";
        String cmd = wzor.replace("{gracz}", nick).replace("{player}", nick)
                .replace("{uuid}", uuid == null ? "" : uuid.toString());
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        final String fcmd = cmd;
        Bukkit.getScheduler().runTask((Plugin) this.plugin, () -> {
            this.komenda(fcmd, "unban-komenda");
            // ban mogl byc nalozony zwyklym banem serwera (gdy komenda bana nie zadzialala) - zdejmij i ten
            try {
                org.bukkit.BanList<com.destroystokyo.paper.profile.PlayerProfile> lista = Bukkit.getBanList(io.papermc.paper.ban.BanListType.PROFILE);
                com.destroystokyo.paper.profile.PlayerProfile profil = Bukkit.createProfile(uuid, nick);
                if (lista.isBanned(profil)) lista.pardon(profil);
            } catch (RuntimeException ex) {
                this.plugin.getLogger().warning("Nie mogę zdjąć bana serwera z " + nick + ": " + ex);
            }
        });
        this.dopisz("historia.log", "[" + LocalDateTime.now().format(TIME) + "] " + nick + " (" + (uuid == null ? "" : uuid) + ") | ODBANOWANY\n");
        if (uuid != null) {
            this.resetNaruszenia(uuid);
            Player p = Bukkit.getPlayer(uuid);
            if (p != null) this.plugin.data(p).banned = false;
        }
    }

    /** Rozeslij linie [ANTICHEAT] do adminow (widzacych alerty) i konsoli. */
    private void naglosnij(String tekst) {
        KonfigAC k = this.plugin.konfigAC();
        String nazwa = (k != null && k.nazwaAC != null && !k.nazwaAC.trim().isEmpty()) ? k.nazwaAC : "Vexorac";
        Component c = Kolory.tekst("<gold>[" + this.mm.escapeTags(nazwa) + "]</gold> " + this.mm.escapeTags(tekst));
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (ViolationManager.seesAlerts(viewer) && !this.alertsDisabled.contains(viewer.getUniqueId())) {
                viewer.sendMessage(c);
            }
        }
        Bukkit.getConsoleSender().sendMessage(Slowa.konsola(c));
    }

    /** Nazwa antycheata z configu (do prefixu alertow). */
    private String nazwaAC() {
        KonfigAC k = this.plugin.konfigAC();
        return (k != null && k.nazwaAC != null && !k.nazwaAC.trim().isEmpty()) ? k.nazwaAC : "Vexorac";
    }

    /** DOKLADNY format alertu wg specyfikacji:
     *  [NAZWA] Gracz: NICK | Check: CHEAT | Alert: X/5
     *  Widoczny tylko dla adminow z uprawnieniem do alertow + konsola. Bez dodatkowych pol. */
    // ZAMROZENIE (lockdown): cheater zblizajacy sie do bana jest unieruchomiony (stoi w miejscu).
    private final java.util.concurrent.ConcurrentHashMap<UUID, Long> zamrozenieDo =
            new java.util.concurrent.ConcurrentHashMap<UUID, Long>();

    /** Czy gracz jest teraz zamrozony (monitory maja go trzymac w miejscu). */
    public boolean zamrozony(Player p) {
        if (p == null || Vexorac.bypass((Permissible) p)) return false;
        Long d = this.zamrozenieDo.get(p.getUniqueId());
        return d != null && System.currentTimeMillis() < d.longValue();
    }

    /** Uruchom/odnow zamrozenie gracza na czas z configu + nalozenie Slowness (wizualnie + blokada akcji). */
    public void mroz(Player p, CheckType czemu) {
        KonfigAC kf = this.plugin.konfigAC();
        if (kf == null || !kf.zamrozenieWlaczone) return;
        if (p == null || Vexorac.bypass((Permissible) p) || p.hasPermission("vexorac.noban")) return;
        long doMs = System.currentTimeMillis() + Math.max(250L, kf.zamrozenieMs);
        this.zamrozenieDo.put(p.getUniqueId(), Long.valueOf(doMs));
        final int ticki = (int) Math.max(5L, kf.zamrozenieMs / 50L);
        Bukkit.getScheduler().runTask((Plugin) this.plugin, () -> {
            try {
                p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, ticki, 6, false, false, false));
                p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.MINING_FATIGUE, ticki, 3, false, false, false));
            } catch (Exception ignore) {}
        });
    }

    public void odmroz(Player p) {
        if (p != null) this.zamrozenieDo.remove(p.getUniqueId());
    }

    /** Ladny title na ekranie adminow przy automatycznym banie (Mateusz: piekne komunikaty na title). */
    private void tytulBan(Player winowajca, CheckType checkType) {
        try {
            String nazwa = this.plugin.konfigAC() != null ? this.plugin.konfigAC().nazwaBezpieczna(checkType) : checkType.nazwaAlert();
            net.kyori.adventure.text.Component tytul = Kolory.tekst("<red><bold>⚠ " + this.mm.escapeTags(this.nazwaAC()) + " ⚠</bold></red>");
            net.kyori.adventure.text.Component pod = Kolory.tekst("<white>" + this.mm.escapeTags(winowajca.getName())
                    + "</white> <gray>dostaje bana za</gray> <yellow>" + this.mm.escapeTags(nazwa) + "</yellow>");
            net.kyori.adventure.title.Title t = net.kyori.adventure.title.Title.title(tytul, pod,
                    net.kyori.adventure.title.Title.Times.times(java.time.Duration.ofMillis(200),
                            java.time.Duration.ofMillis(2500), java.time.Duration.ofMillis(600)));
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                if (ViolationManager.seesAlerts(viewer) && !this.alertsDisabled.contains(viewer.getUniqueId())) {
                    viewer.showTitle(t);
                }
            }
        } catch (Exception ignore) {}
    }

    private void alertSpec(Player player, CheckType checkType, int x, int prog, String powod, boolean liczy) {
        KonfigAC kf = this.plugin.konfigAC();
        // NAZWA checka z fallbackiem (mozg.yml nazwy: -> nazwaAlert() -> klucz); NIGDY pusta/"Unknown".
        String nazwa = kf != null ? kf.nazwaBezpieczna(checkType) : checkType.nazwaAlert();
        String linia = "[" + this.nazwaAC() + "] Gracz: " + player.getName()
                + " | Check: " + nazwa + " | Alert: " + x + "/" + prog;
        // WLASNA wiadomosc alertu (mozg.yml checki.<check>.wiadomosc-alertu lub plik checka), jesli ustawiona.
        String wlasna = kf != null ? kf.wiadomoscFor(checkType) : null;
        Component c;
        if (wlasna != null && !wlasna.trim().isEmpty()) {
            String tekst = wlasna
                    .replace("{gracz}", player.getName())
                    .replace("{player}", player.getName())
                    .replace("{check}", nazwa)
                    .replace("{cheat}", nazwa)
                    .replace("{typ}", checkType.key())
                    .replace("{uuid}", player.getUniqueId().toString())
                    .replace("{ping}", String.valueOf(player.getPing()))
                    .replace("{x}", String.valueOf(x))
                    .replace("{prog}", String.valueOf(prog))
                    .replace("{powod}", powod == null ? "-" : powod);
            c = Kolory.tekst(Kolory.mm(tekst));   // obsluga kodow & (np. &c) na kolory
            linia = tekst;
        } else {
        c = Kolory.tekst("<gold>[" + this.mm.escapeTags(this.nazwaAC()) + "]</gold> <gray>Gracz:</gray> <white>"
                + this.mm.escapeTags(player.getName()) + "</white> <dark_gray>|</dark_gray> <gray>Check:</gray> <red>"
                + this.mm.escapeTags(nazwa) + "</red> <dark_gray>|</dark_gray> <gray>Alert:</gray> <yellow>"
                + x + "/" + prog + "</yellow>");
        }
        // powod, ping i licznik sa po najechaniu myszka, klik teleportuje - sama linia zostaje krotka
        boolean banuje = kf == null || kf.banujeFor(checkType);
        int ping = player.getPing();
        c = c.hoverEvent((HoverEventSource) HoverEvent.showText(Kolory.tekst("<red><bold>" + this.mm.escapeTags(nazwa) + "</bold></red>"
                        + "\n<gray>Co robił: <white>" + this.mm.escapeTags(powod == null ? "-" : powod)
                        + "</white>\n<gray>Ping: " + (ping < 100 ? "<green>" : ping < 250 ? "<yellow>" : "<red>") + ping + " ms"
                        + "\n<gray>Ban: " + (!banuje ? "<yellow>nie, za to tylko blokuje" : liczy ? "<red>" + x + " z " + prog + " wykryć" : "<yellow>to nie liczy się do bana, tylko zablokowane")
                        + "\n\n<yellow>Kliknij, aby przenieść się do tego gracza")))
                .clickEvent(ClickEvent.runCommand("/tp " + player.getName()));
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (ViolationManager.seesAlerts(viewer) && !this.alertsDisabled.contains(viewer.getUniqueId())) {
                viewer.sendMessage(c);
            }
        }
        Bukkit.getConsoleSender().sendMessage(Kolory.tekst(this.mm.escapeTags(Slowa.konsola(linia))));
        Webhook wh = this.plugin.webhook();
        // ostatnie wykrycie przed banem idzie na Discorda juz jako ban (z zbanuj), zeby nie bylo dwoch wiadomosci
        boolean zarazBan = x >= prog && kf != null && kf.banujeFor(checkType) && !player.hasPermission("vexorac.noban");
        if (wh != null && !zarazBan) wh.wykrycie(player, nazwa, x, prog, powod, false);
    }

    /** Zbuduj komende bana z anticheat.yml (kazdy serwer ma inny plugin). Placeholdery:
     *  {gracz}/{player}, {dni}, {powod}, {typ}, {uuid}. */
    private String komendaBana(Player p, CheckType typ, String powod) {
        KonfigAC k = this.plugin.konfigAC();
        String wzor = (k != null) ? k.komendaFor(typ) : "tempban {gracz} {dni}d Cheaty - Vexorac";
        if (wzor == null || wzor.trim().isEmpty()) wzor = "tempban {gracz} {dni}d Cheaty - Vexorac";
        int dni = k != null ? k.dniFor(typ) : 7;
        String cmd = wzor
                .replace("{gracz}", p.getName())
                .replace("{player}", p.getName())
                .replace("{dni}", String.valueOf(dni))
                .replace("{powod}", powod == null ? "cheaty" : powod)
                .replace("{typ}", typ.display())
                .replace("{uuid}", p.getUniqueId().toString());
        return cmd;
    }

    /**
     * JEDNO wspolne miejsce naliczania naruszen dla WSZYSTKICH checkow (walka i ruch).
     * - ochrona przed podwojnym liczeniem tego samego zdarzenia (cooldown per gracz+check),
     * - +1 do wspolnego, trwalego licznika (per UUID),
     * - widoczny komunikat ZA KAZDYM naliczeniem: "nick | Cheat | blokada ruchu | Violations: X/5",
     * - przy 5 -> auto-ban RAZ (guard banned), zapis historii, reset licznika.
     * Zwraca true gdy gracz zostal wlasnie zbanowany.
     */
    public boolean naliczNaruszenie(Player player, PlayerData playerData, CheckType checkType, String powod, boolean ruch) {
        if (playerData.banned || Vexorac.bypass((Permissible)player)) {
            return false;
        }
        if (trybNauki || this.plugin.lagging() || this.plugin.kalibracja().testuje(player)) {
            // lag serwera, tryb nauki albo test: pokazujemy na alertach, ale nic sie nie liczy do bana
            this.blokada(player, playerData, checkType, powod);
            return false;
        }
        long now = System.currentTimeMillis();
        UUID id = player.getUniqueId();
        // ochrona przed wielokrotnym naliczaniem tego samego zdarzenia (to samo wykrycie co tick)
        EnumMap<CheckType, Long> m = this.ostNalicz.computeIfAbsent(id, k -> new EnumMap<CheckType, Long>(CheckType.class));
        Long last = m.get(checkType);
        if (last != null && now - last < NALICZ_COOLDOWN_MS) {
            return false;
        }
        m.put(checkType, now);
        int prog = this.progBan(checkType);
        KonfigAC kcfg = this.plugin.konfigAC();
        boolean banuje = kcfg == null || kcfg.banujeFor(checkType);  // per-check: czy w ogole banowac
        pl.bellhub.ac.check.Nagranie nag = this.plugin.nagranie(player);
        if (nag != null) {
            // nagrywany gracz ma osobny licznik i nie dostaje zadnej kary, zeby walka nagrala sie do konca
            this.alertSpec(player, checkType, nag.policz(checkType, powod, prog, this.wygasMs(checkType), banuje), prog, powod, true);
            this.historiaDetal(player, checkType, powod, 0.0, false, false);
            return false;
        }
        // OSOBNY licznik per cheat + wygasanie: dolicz 1 do VL TEGO typu (po uwzglednieniu wygasniecia)
        double cur = this.vlTeraz(id, checkType, now);
        double nowy = Math.min(prog, cur + 1.0);
        EnumMap<CheckType, double[]> vm = this.vlBan.computeIfAbsent(id, k -> new EnumMap<CheckType, double[]>(CheckType.class));
        vm.put(checkType, new double[]{nowy, now});
        this.naruszeniaDirty = true;
        int c = (int) Math.ceil(nowy);
        // DOKLADNY format: [NAZWA] Gracz: NICK | Check: CHEAT | Alert: X/5 (kazde wykrycie/blokada/setback)
        this.alertSpec(player, checkType, c, prog, powod, true);
        this.historia(player, checkType, powod, c, false, ruch);
        this.historiaDetal(player, checkType, powod, nowy, false, true);
        // ZAMROZENIE: kto zbliza sie do bana, stoi w miejscu (tylko checki, ktore moga banowac)
        if (banuje && kcfg != null && c >= kcfg.zamrozenieOdVl && nowy < (double) prog) {
            this.mroz(player, checkType);
        }
        // PUNISHMENTS per-VL (mozg.yml checki.<check>.punishments): raz na WEJSCIE na dany poziom. Check z
        // "banowac: false" stoi na najwyzszym poziomie, wiec bez tego warunku kara lecialaby co 0,4 s.
        String kara = kcfg != null && c > (int) Math.ceil(cur) ? kcfg.punishmentFor(checkType, c) : null;
        boolean koniec = nowy >= (double) prog && banuje;
        if (kara != null) {
            kara = kara.replace("{gracz}", player.getName()).replace("{player}", player.getName())
                    .replace("{dni}", String.valueOf(kcfg.dniFor(checkType)))
                    .replace("{powod}", powod == null ? "cheaty" : powod)
                    .replace("{typ}", checkType.key())
                    .replace("{vl}", String.valueOf(c)).replace("{prog}", String.valueOf(prog))
                    .replace("{uuid}", player.getUniqueId().toString());
            if (!koniec || !toBan(kara)) {
                final String pcmd = kara;
                Bukkit.getScheduler().runTask((Plugin) this.plugin, () -> this.komenda(pcmd, "checki." + checkType.key() + ".punishments"));
                kara = null;
            }
        }
        if (!koniec) return false;
        // gdy na ostatnim poziomie jest wlasna komenda bana, uzywamy jej ZAMIAST ogolnej (bez podwojnego bana)
        return this.zbanuj(player, playerData, checkType, prog + "/" + prog + " wykryć (" + checkType.display() + ")", powod, prog, kara, null);
    }

    private static String pierwszeSlowo(String cmd) {
        String c = cmd == null ? "" : cmd.trim();
        while (c.startsWith("/")) c = c.substring(1);
        return c.split(" ", 2)[0].toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean toBan(String cmd) { return pierwszeSlowo(cmd).contains("ban"); }

    private final Set<String> nieznaneKomendy = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Wykonaj komende z konsoli. false = serwer jej nie zna albo sie wysypala (wtedy jasny komunikat, a nie "Unknown command"). */
    private boolean komenda(String cmd, String skad) {
        String c = cmd == null ? "" : cmd.trim();
        while (c.startsWith("/")) c = c.substring(1);
        String nazwa = pierwszeSlowo(c);
        if (nazwa.isEmpty()) return false;
        if (Bukkit.getCommandMap().getCommand(nazwa) == null) {
            if (this.nieznaneKomendy.add(nazwa)) {
                this.plugin.getLogger().warning("Serwer nie zna komendy \"" + nazwa + "\" (ustawienie: " + skad + "). Popraw ją w pliku mozg.yml.");
            }
            return false;
        }
        try {
            return Bukkit.dispatchCommand((CommandSender) Bukkit.getConsoleSender(), c);
        } catch (RuntimeException ex) {
            this.plugin.getLogger().warning("Komenda \"" + c + "\" (ustawienie: " + skad + ") zakończyła się błędem: " + ex);
            return false;
        }
    }

    /** JEDYNA droga do automatycznego bana (licznik X/5 i potwierdzony lot). */
    private boolean zbanuj(Player player, PlayerData playerData, CheckType checkType, String opis, String powod, int prog, String wlasnaKomenda, Component ogloszenie) {
        UUID id = player.getUniqueId();
        pl.bellhub.ac.check.Nagranie nag = this.plugin.nagranie(player);
        if (nag != null) {
            nag.ban(checkType);
            return false;
        }
        if (player.hasPermission("vexorac.noban")) {
            this.naglosnij(player.getName() + " miałby teraz bana (" + opis + "), ale ma uprawnienie vexorac.noban");
            EnumMap<CheckType, double[]> vm = this.vlBan.get(id);
            if (vm != null) vm.remove(checkType);
            this.naruszeniaDirty = true;
            return false;
        }
        playerData.banned = true;
        this.plugin.markBan();
        this.plugin.bossBar().ban();
        if (ogloszenie != null) this.rozeslij(ogloszenie);
        else this.naglosnij(player.getName() + " dostaje automatycznego bana za " + checkType.display() + " (" + prog + "/" + prog + ")");
        this.historia(player, checkType, opis, prog, true, false);
        this.historiaDetal(player, checkType, powod, prog, true, true);
        this.tytulBan(player, checkType);
        Webhook wh = this.plugin.webhook();
        if (wh != null) {
            KonfigAC kn = this.plugin.konfigAC();
            wh.wykrycie(player, kn != null ? kn.nazwaBezpieczna(checkType) : checkType.display(), prog, prog, powod, true);
        }
        this.vlBan.remove(id);
        this.naruszeniaDirty = true;
        KonfigAC k = this.plugin.konfigAC();
        final int dni = k != null ? k.dniFor(checkType) : 7;
        final String cmd = wlasnaKomenda != null ? wlasnaKomenda : this.komendaBana(player, checkType, powod);
        Bukkit.getScheduler().runTask((Plugin) this.plugin, () -> {
            if (!this.komenda(cmd, "ban.komenda")) {
                this.banZapasowy(player, playerData, dni);
                return;
            }
            // komenda istnieje, ale czy naprawde wyrzucila gracza?
            Bukkit.getScheduler().runTaskLater((Plugin) this.plugin, () -> {
                Player dalej = Bukkit.getPlayer(id);
                if (dalej == null) return;
                playerData.banned = false;
                this.plugin.data(dalej).banned = false;
                if (!toBan(cmd)) return;    // ktos celowo ustawil lagodniejsza kare niz ban
                this.plugin.getLogger().warning("Komenda bana \"" + cmd + "\" nie wyrzuciła gracza " + dalej.getName() + ", więc daję zwykłego bana serwera.");
                this.banZapasowy(dalej, this.plugin.data(dalej), dni);
            }, 60L);
        });
        return true;
    }

    /** Komenda z configu nie zadzialala: sprobuj bana z BellCore, a na koncu zwyklego bana serwera. */
    private void banZapasowy(Player player, PlayerData playerData, int dni) {
        if (!player.isOnline()) return;
        Settings st = this.plugin.settings();
        String nick = player.getName();
        if (this.coreReady(st) && nick.matches("[A-Za-z0-9_.]{1,16}")
                && this.komenda(st.banCommand.replace("%player%", nick).replace("%days%", String.valueOf(dni))
                        .replace("%reason%", "Cheaty - " + this.nazwaAC()), "ustawienia/bany.yml") && !player.isOnline()) {
            return;
        }
        try {
            player.ban("Cheaty - " + this.nazwaAC(), dni > 0 ? Duration.ofDays(dni) : (Duration) null, this.nazwaAC(), true);
        } catch (RuntimeException ex) {
            playerData.banned = false;
            this.plugin.getLogger().warning("Nie udało się zbanować " + nick + ": " + ex);
        }
    }

    /**
     * NATYCHMIASTOWY BAN za POTWIERDZONY Fly (Airborne Violation) - NIEZALEZNY od licznika 5/5.
     * Wolany przez FlyMonitor dopiero po >= flyCzasSek sekund CIAGLEJ, potwierdzonej nienaturalnej
     * fizyki lotu (nie samo przebywanie nad ziemia - FlyMonitor wymaga lamania grawitacji/airwalk).
     * Zapisuje pelen log diagnostyczny (historia pozycji + fizyka) i banuje komenda z configu z
     * powodem "Fly (Airborne Violation)". Zwraca true gdy wlasnie zbanowano.
     */
    public boolean banFlyPotwierdzony(Player player, PlayerData playerData, double sekundy, String diagnostyka) {
        KonfigAC k = this.plugin.konfigAC();
        if (playerData.banned || Vexorac.bypass((Permissible) player) || this.plugin.lagging() || trybNauki
                || this.plugin.kalibracja().testuje(player) || k != null && !k.banujeFor(CheckType.FLY)) {
            return false;
        }
        int dur = (int) Math.round(sekundy);
        // DOKLADNY format spec: [NAZWA] Gracz: NICK | Check: Fly | Powód: latał bez przerwy przez 2 sekundy | Kara: BAN
        String linia = "<gold>[" + this.mm.escapeTags(this.nazwaAC()) + "]</gold> <gray>Gracz:</gray> <white>"
                + this.mm.escapeTags(player.getName()) + "</white> <dark_gray>|</dark_gray> <gray>Check:</gray> <red>Fly</red>"
                + " <dark_gray>|</dark_gray> <gray>Powód:</gray> <red>latał bez przerwy przez " + Slowa.ile(dur, "sekundę", "sekundy", "sekund") + "</red>"
                + " <dark_gray>|</dark_gray> <gray>Kara:</gray> <red><bold>BAN</bold></red>";
        boolean ban = this.zbanuj(player, playerData, CheckType.FLY, "latał bez przerwy przez " + Slowa.ile(dur, "sekundę", "sekundy", "sekund"), "latał bez przerwy przez " + Slowa.ile(dur, "sekundę", "sekundy", "sekund"),
                this.progBan(CheckType.FLY), null, Kolory.tekst(linia));
        if (ban && diagnostyka != null && !diagnostyka.isEmpty()) {
            this.dopisz("historia.log", "    diagnostyka: " + diagnostyka.replace('\n', ' ') + "\n");
        }
        return ban;
    }

    private void rozeslij(Component c) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (ViolationManager.seesAlerts(viewer) && !this.alertsDisabled.contains(viewer.getUniqueId())) viewer.sendMessage(c);
        }
        Bukkit.getConsoleSender().sendMessage(Slowa.konsola(c));
    }

    private static boolean lewituje(LivingEntity e) {
        return e.hasPotionEffect(PotionEffectType.LEVITATION) || e.hasPotionEffect(PotionEffectType.SLOW_FALLING);
    }

    private boolean lewitacja(Player player, PlayerData playerData, long l) {
        Long last;
        boolean teraz = ViolationManager.lewituje((LivingEntity)player);
        if (!teraz && Bukkit.isPrimaryThread()) {
            for (Entity e : player.getNearbyEntities(6.0, 6.0, 6.0)) {
                LivingEntity le;
                if (!(e instanceof LivingEntity) || !ViolationManager.lewituje(le = (LivingEntity)e)) continue;
                teraz = true;
                break;
            }
        }
        if (teraz) {
            LEWITACJA.put(playerData, l);
        }
        return (last = LEWITACJA.get(playerData)) != null && l - last < 3000L;
    }

    public ViolationManager(Vexorac vexorac) {
        this.plugin = vexorac;
    }

    public void flag(Player player, PlayerData playerData, CheckType checkType, String string) {
        this.flag(player, playerData, checkType, string, false);
    }

    /** Czy gracz jest teraz pod wplywem eventowki (launch z haka/bomby/lodu itp.). Dla monitorow ruchu. */
    public boolean podEventowka(PlayerData playerData) {
        Long u = EVENTOWKA.get(playerData);
        return u != null && System.currentTimeMillis() < u;
    }

    /** Oznacza gracza jako "pod wplywem eventowki" - przez EVENTOWKA_OKNO_MS zadne wykrycie go nie zglosi. */
    public void markEventowka(PlayerData playerData) {
        if (playerData == null) {
            return;
        }
        EVENTOWKA.put(playerData, System.currentTimeMillis() + EVENTOWKA_OKNO_MS);
    }

    public void flag(Player player, PlayerData playerData, CheckType checkType, String object, boolean bl) {
        // Ktore checki dzialaja, decyduje panel (/ac gui). Ruch i mosty liczy tylko RuchMonitor.
        if (!this.plugin.panelAktywny(checkType) || SILNIK_RUCHU.contains(checkType)) {
            return;
        }
        Long evUntil = EVENTOWKA.get(playerData);
        if (evUntil != null && System.currentTimeMillis() < evUntil) {
            this.plugin.debug(player, "<gray>[eventówka] pominięte, bo działa na gracza eventówka (" + checkType.display() + ")");
            return;
        }
        Long l2;
        Settings settings = this.plugin.settings();
        Settings.CheckSettings checkSettings = settings.check(checkType);
        if (!checkSettings.enabled || playerData.banned || Vexorac.bypass((Permissible)player)) {
            return;
        }
        if (LICZA_SZYBKOSC.contains(checkType) && (this.plugin.zacina(player) || this.plugin.laguje(player))) {
            this.plugin.debug(player, "<gray>[lag] pominięte: " + checkType.display() + " (" + object + ")");
            return;
        }
        // predkosc na elytrze jest liczona z tickow serwera, a po lagu kilka tickow gracza przychodzi naraz
        if (checkType == CheckType.ELYTRA && String.valueOf(object).startsWith("lot ") && (this.plugin.zacina(player) || this.plugin.laguje(player))) return;
        // Stare checki krysztalow, kopania i skrzyn zgaduja po szybkosci. Blokuja i widac je na alertach, ale do bana
        // licza sie tylko pewne dowody z Bloki / Rece / Ciosy.
        if (TYLKO_BLOKADA.contains(checkType)) {
            this.blokada(player, playerData, checkType, (String)object);
            this.blockHits(player, playerData, checkSettings, 1.0);
            return;
        }
        long l = System.currentTimeMillis();
        // przy zacinajacym sie laczu nie wiadomo, gdzie gracz widzial cel: cios jest zablokowany, ale do bana sie nie liczy
        if (ZALEZNE_OD_LACZA.contains(checkType) && this.plugin.laguje(player)) {
            this.blokada(player, playerData, checkType, object + this.przyLagu(player));
            return;
        }
        double wartosc = ViolationManager.zmierzona(checkType, (String)object);
        // CUSTOM KNOCK / LOD NA PATYKU: lod daje LEVITATION II na 4 s graczowi I trafionemu, wiec pozycje sa
        // nienaturalne i nie liczymy wtedy wykryc. Wyjatek: reach, ktorego zaden odrzut nie tlumaczy.
        KonfigAC kf = this.plugin.konfigAC();
        boolean oczywisty = checkType == CheckType.REACH && kf != null && wartosc > kf.reachMax + 0.6;
        if (!oczywisty && this.lewitacja(player, playerData, l)) {
            this.plugin.debug(player, "<gray>[odrzut] pominięte, bo działa lewitacja albo lód na patyku (" + checkType.display() + ")");
            return;
        }
        if (trybNauki) {
            if (!Double.isNaN(wartosc)) {
                Double stare = WYUCZONE.get(checkType);
                if (stare == null || wartosc > stare) {
                    WYUCZONE.put(checkType, wartosc);
                    this.nauczono = true;
                    this.zapiszNauke();
                }
            }
            this.plugin.debug(player, "<aqua>[nauka] zapamiętane jako poprawne: " + checkType.display() + " " + (Double.isNaN(wartosc) ? "" : String.valueOf(wartosc)));
            return;
        }
        Double prog = WYUCZONE.get(checkType);
        if (prog != null && checkType == CheckType.REACH) prog = Math.min(prog, NAUKA_REACH_MAX);
        if (prog != null && !Double.isNaN(wartosc) && wartosc <= prog + 1.0E-4) {
            this.plugin.debug(player, "<gray>[nauka] pominięte (wyuczone jako poprawne): " + checkType.display() + " " + wartosc + " <= " + prog);
            return;
        }
        ArrayDeque hist = (ArrayDeque)SETBACK_HIST.computeIfAbsent(playerData, k -> new EnumMap(CheckType.class)).computeIfAbsent(checkType, k -> new ArrayDeque());
        hist.addLast(l);
        while (!hist.isEmpty() && l - (Long)hist.peekFirst() > SETBACK_OKNO_MS) {
            hist.removeFirst();
        }
        if (bl || hist.size() >= SETBACK_PROG_SPAM) {
            SETBACK_OK.put(playerData, l + SETBACK_WAZNOSC_MS);
        }
        if (POTWIERDZ.contains((Object)checkType)) {
            // 18.12 Mateusz: ma sie wyswietlac CZESCIEJ. Mniej wymaganych potwierdzen:
            // hitbox/multiaura 1 (od razu), reszta 2 (bylo 2/3). Odstep miedzy potwierdzeniami 500 ms (bylo 1000).
            int need = checkType == CheckType.HITBOX || checkType == CheckType.MULTIAURA ? 1 : 2;
            int n = checkType == CheckType.TRIGGERBOT ? Integer.MAX_VALUE : need;
            ArrayDeque q = (ArrayDeque)OSTATNIE.computeIfAbsent(playerData, k -> new EnumMap(CheckType.class)).computeIfAbsent(checkType, k -> new ArrayDeque());
            Long last = (Long)q.peekLast();
            if (last == null || l - last >= 500L) {
                q.addLast(l);
            }
            while (!q.isEmpty() && l - (Long)q.peekFirst() > 60000L) {
                q.removeFirst();
            }
            if (q.size() < n) {
                this.alertOnly(player, playerData, checkType, (String)object + (String)(checkType == CheckType.TRIGGERBOT ? " (tylko ostrzeżenie)" : " (ostrzezenie " + q.size() + "/" + need + ")"));
                return;
            }
        }
        if ((l2 = playerData.lastCounted.get((Object)checkType)) != null && l - l2 < 500L) {
            return;
        }
        playerData.lastCounted.put(checkType, l);
        double d = playerData.vl(checkType) + 1.0;
        playerData.vl.put(checkType, d);
        this.plugin.markFlaga();
        this.blockHits(player, playerData, checkSettings, d);
        // WSPOLNY, TRWALY licznik naruszen: kazde wykrycie (walka tez) +1 do tego samego licznika;
        // 5 = auto-ban. Komunikat "[ANTICHEAT] nick | Cheat | ... | Violations: X/5" i historia leca
        // wewnatrz naliczNaruszenie. Zwraca true gdy wlasnie zbanowano -> konczymy.
        if (this.naliczNaruszenie(player, playerData, checkType, (String) object, false)) {
            return;
        }
        // Drugi, stary licznik ("razace wykrycia" z ustawienia/bany.yml) banowal rownolegle, z pominieciem
        // "banowac: false" i progow z mozg.yml. Zostal jeden licznik: ten w naliczNaruszenie.
        if (!bl && !LAGODNE.contains((Object)checkType) && playerData.repeat(checkType, 180000L) >= 4) {
            bl = true;
        }
        this.log(player, checkType, d, (String)object);
        this.plugin.bossBar().detection(player, checkType, bl, (String)object);
        this.punish(player, playerData, checkType, checkSettings, d);
    }

    /** Zalewa serwer pakietami: nadmiar jest juz wyrzucony, tu zostaje alert i licznik do bana. */
    public void spam(Player player, PlayerData playerData, String string, boolean bl) {
        if (playerData.banned || !this.plugin.panelAktywny(CheckType.PACKETSPAM)) return;
        String powod = "zalewa serwer pakietami (" + string + ")";
        if (bl) this.alertRuchBan(player, playerData, CheckType.PACKETSPAM, powod);
        else this.blokada(player, playerData, CheckType.PACKETSPAM, powod);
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
        return settings.banReason.contains("%module%") ? settings.banReason.replace("%module%", string) : settings.banReason + ": " + string;
    }

    public void alertOnly(Player player, PlayerData playerData, CheckType checkType, String string) {
        if (!this.plugin.settings().check((CheckType)checkType).enabled || Vexorac.bypass((Permissible)player)) {
            return;
        }
        if (this.alert(player, playerData, checkType, playerData.vl(checkType), string, System.currentTimeMillis())) {
            this.log(player, checkType, playerData.vl(checkType), string);
            this.plugin.bossBar().warning(player, checkType, string);
        }
    }

    /** Zablokowany ruch, ktory widac na alertach, ale ktory NIE liczy sie do bana (np. pojedyncze cofniecie). */
    public void blokada(Player player, PlayerData playerData, CheckType checkType, String powod) {
        if (playerData == null || playerData.banned || Vexorac.bypass((Permissible) player)) return;
        pl.bellhub.ac.check.Nagranie nag = this.plugin.nagranie(player);
        if (nag != null) nag.zablokowano(checkType, powod);
        KonfigAC k = this.plugin.konfigAC();
        if (k != null && !k.alertKazdaBlokada) return;
        long now = System.currentTimeMillis();
        UUID id = player.getUniqueId();
        EnumMap<CheckType, Long> bm = this.blokadaOst.computeIfAbsent(id, x -> new EnumMap<CheckType, Long>(CheckType.class));
        Long lb = bm.get(checkType);
        long thr = k != null ? k.blokadaThrottleMs : BLOKADA_ALERT_MS;
        if (lb != null && now - lb < thr) return;
        bm.put(checkType, now);
        double vl = this.vlTeraz(id, checkType, now);
        this.alertSpec(player, checkType, (int) Math.ceil(vl), this.progBan(checkType), powod, false);
        this.historiaDetal(player, checkType, powod, vl, false, false);
    }

    /**
     * Wykrycie z silnika ruchu: +1 do licznika (najwyzej raz na 400 ms, zeby jeden ciagly ruch nie nabil
     * bana w sekunde), a cofniecia pomiedzy nimi i tak pokazuja sie na alertach.
     */
    public void alertRuchBan(Player player, PlayerData playerData, CheckType checkType, String string) {
        if (Vexorac.bypass((Permissible) player)) {
            return;
        }
        long now = System.currentTimeMillis();
        Long la = playerData.lastAlert.get(checkType);
        if (la != null && now - la <= NALICZ_COOLDOWN_MS || this.darowane(player, checkType)) {
            if (this.plugin.laguje(player)) string += this.przyLagu(player);
            this.blokada(player, playerData, checkType, string);
            return;
        }
        playerData.lastAlert.put(checkType, now);
        this.log(player, checkType, playerData.vl(checkType), string);
        this.plugin.bossBar().warning(player, checkType, string);
        this.naliczNaruszenie(player, playerData, checkType, string, true);
    }

    private final Map<UUID, EnumMap<CheckType, Integer>> wykryciaWLagu = new java.util.concurrent.ConcurrentHashMap<UUID, EnumMap<CheckType, Integer>>();

    private String przyLagu(Player p) { return " (gracz ma laga, ping " + this.plugin.ping(p) + ")"; }

    /** Gracz z lagiem: blokujemy i pokazujemy wszystko, ale do bana liczy sie tylko co ktores wykrycie. */
    private boolean darowane(Player p, CheckType t) {
        if (!this.plugin.laguje(p)) return false;
        int co = this.plugin.konfigAC().lagCoKtore;
        return co <= 0 || this.wykryciaWLagu.computeIfAbsent(p.getUniqueId(), k -> new EnumMap<CheckType, Integer>(CheckType.class)).merge(t, 1, Integer::sum) % co != 0;
    }

    private void ban(Player player, PlayerData playerData, CheckType checkType, Settings settings) {
        String string = ViolationManager.reason(settings, playerData, checkType);
        playerData.blatantHits.clear();
        if (player.hasPermission("vexorac.noban")) {
            this.notifyStaff("<white>" + player.getName() + "</white> <gray>dosta\u0142by bana, ale ma</gray> <yellow>vexorac.noban</yellow>");
            return;
        }
        playerData.banned = true;
        this.plugin.markBan();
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
            this.plugin.getLogger().warning("Komenda bana nie zadziałała: " + String.valueOf(runtimeException));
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
        KonfigAC k = this.plugin.konfigAC();
        if (k == null) return "Bany: nie wczytano jeszcze ustawień.";
        String nazwa = pierwszeSlowo(k.banKomenda);
        boolean jest = Bukkit.getCommandMap().getCommand(nazwa) != null;
        return "Ban na " + (k.dniBana <= 0 ? "zawsze" : Slowa.dni(k.dniBana)) + " po " + Slowa.ile(k.progBan, "wykryciu", "wykryciach", "wykryciach") + " tego samego cheata, komendą \"" + nazwa + "\""
                + (jest ? "." : ". UWAGA: serwer nie zna tej komendy, więc użyję " + (this.coreReady(settings) ? "komendy z BellCore." : "zwykłego bana serwera."));
    }

    public static boolean seesAlerts(Player player) {
        return player.hasPermission("vexorac.alerts") || player.hasPermission("vexorac.command.alerts") || player.hasPermission("vexorac.admin");
    }

    private void notifyStaff(String string) {
        Component component = Kolory.tekst(this.plugin.settings().prefix + string);
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!ViolationManager.seesAlerts(player)) continue;
            player.sendMessage(component);
        }
        Bukkit.getConsoleSender().sendMessage(Slowa.konsola(component));
    }

    private boolean alert(Player player, PlayerData playerData, CheckType checkType, double d, String string, long l) {
        Long l2 = playerData.lastAlert.get((Object)checkType);
        if (l2 != null && l - l2 <= 400L) {
            return false;
        }
        playerData.lastAlert.put(checkType, l);
        double vl = this.vlTeraz(player.getUniqueId(), checkType, l);
        this.alertSpec(player, checkType, (int) Math.ceil(vl), this.progBan(checkType), string, false);
        this.historiaDetal(player, checkType, string, vl, false, false);
        return true;
    }

    private void punish(Player player, PlayerData playerData, CheckType checkType2, Settings.CheckSettings checkSettings, double d) {
        if (checkSettings.punishments.isEmpty() || this.plugin.nagranie(player) != null || !player.getName().matches("[A-Za-z0-9_.]{1,16}")) {
            return;
        }
        Set set = playerData.punished.computeIfAbsent(checkType2, checkType -> new HashSet());
        for (Map.Entry entry : checkSettings.punishments.headMap((int)Math.floor(d), true).entrySet()) {
            if (!set.add((Integer)entry.getKey())) continue;
            for (Object stringO : (List)entry.getValue()) {
                String string = (String)stringO;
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
                CheckType typ = entry.getKey();
                double d2 = entry.getValue() - this.plugin.settings().check(typ).decay;
                if (d2 <= 0.0) {
                    iterator.remove();
                    playerData.punished.remove(typ);    // po remove() z EnumMap wpisu nie wolno juz czytac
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
        this.zapiszKolejke();
        String object;
        if (this.logQueue.isEmpty()) {
            return;
        }
        StringBuilder stringBuilder = new StringBuilder();
        while ((object = this.logQueue.poll()) != null) {
            this.logSize.decrementAndGet();
            stringBuilder.append(object).append(System.lineSeparator());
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
            this.plugin.getLogger().warning("Nie mogę zapisać violations.log: " + iOException.getMessage());
        }
    }
}

