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
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.Kary;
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
    private static final long EVENTOWKA_OKNO_MS = 8000L;
    public static volatile boolean trybNauki = false;
    private static final Map<CheckType, Double> WYUCZONE = new EnumMap<CheckType, Double>(CheckType.class);
    private static final Set<CheckType> BEZ_BANU = EnumSet.of(CheckType.TIMER, CheckType.WEBBYPASS, CheckType.ELYTRA);
    // Tylko te checki pokazuja alert na czacie i moga liczyc sie do bana. Reszta tylko cofa ruch (setback), bez alertu i bana.
    private static final Set<CheckType> ALERTOWE = EnumSet.of(CheckType.REACH, CheckType.HITBOX, CheckType.MULTIAURA, CheckType.ELYTRA);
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

    private static double liczbaZ(String s) {
        if (s == null) {
            return Double.NaN;
        }
        double best = Double.NaN;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); ++i) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9' || c == '.' && sb.length() > 0 && sb.indexOf(".") < 0) {
                sb.append(c);
                continue;
            }
            if (sb.length() > 0) {
                try {
                    double v = Double.parseDouble(sb.toString());
                    if (Double.isNaN(best) || v > best) {
                        best = v;
                    }
                }
                catch (NumberFormatException numberFormatException) {}
                sb.setLength(0);
            }
        }
        if (sb.length() > 0) {
            try {
                double v = Double.parseDouble(sb.toString());
                if (Double.isNaN(best) || v > best) {
                    best = v;
                }
            }
            catch (NumberFormatException numberFormatException) {}
        }
        return best;
    }

    public void wczytajNauke() {
        try {
            Path p = this.plugin.getDataFolder().toPath().resolve("nauka.yml");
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
            this.plugin.getLogger().warning("Nie moge wczytac nauka.yml: " + exception.getMessage());
        }
    }

    private void zapiszNauke() {
        try {
            Path dir = this.plugin.getDataFolder().toPath();
            Files.createDirectories(dir, new FileAttribute[0]);
            Path p = dir.resolve("nauka.yml");
            StringBuilder sb = new StringBuilder();
            sb.append("# Wyuczone (poprawne) maksymalne wartosci - tryb /ac testuj\n");
            for (Map.Entry<CheckType, Double> e : WYUCZONE.entrySet()) {
                sb.append(((CheckType)e.getKey()).name()).append(": ").append(e.getValue()).append("\n");
            }
            Files.write(p, sb.toString().getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        }
        catch (Exception exception) {
            this.plugin.getLogger().warning("Nie moge zapisac nauka.yml: " + exception.getMessage());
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
            this.plugin.getLogger().warning("Nie moge wczytac naruszenia.yml: " + e.getMessage());
        }
    }

    /** Zapisz trwaly licznik naruszen na dysk (wolane okresowo i w onDisable). */
    public synchronized void zapiszNaruszenia() {
        if (!this.naruszeniaDirty) return;
        try {
            Path dir = this.plugin.getDataFolder().toPath();
            Files.createDirectories(dir, new FileAttribute[0]);
            long now = System.currentTimeMillis();
            StringBuilder sb = new StringBuilder("# Trwaly licznik naruszen PER CHEAT (uuid|cheat: VL). Prog bana z anticheat.yml.\n");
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
            this.plugin.getLogger().warning("Nie moge zapisac naruszenia.yml: " + e.getMessage());
        }
    }

    /** Dopisz zdarzenie do historii (plik historia.log) - nick, UUID, cheat, godzina, powod, licznik. */
    private void historia(Player p, CheckType typ, String powod, int c, boolean ban) {
        try {
            Path dir = this.plugin.getDataFolder().toPath();
            Files.createDirectories(dir, new FileAttribute[0]);
            String linia = "[" + LocalDateTime.now().format(TIME) + "] " + p.getName() + " (" + p.getUniqueId() + ") | "
                    + typ.display() + " | " + (ban ? "AUTOMATIC BAN" : "blokada ruchu") + " | " + (powod == null ? "" : powod)
                    + " | Violations: " + c + "/" + this.progBan(typ) + "\n";
            Files.write(dir.resolve("historia.log"), linia.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignore) {}
    }

    /**
     * SZCZEGOLOWA historia KAZDEGO niepoprawnego zagrania (do folderu historia/zdarzenia.csv).
     * Zbiera pelny kontekst: czas, gracz, check, akcja, powod+zmierzona wartosc, VL, pozycja,
     * onGround, velocity, ping - zeby mozna bylo pozniej analizowac i POLEPSZAC wykrywanie.
     * Wolane dla kazdego wykrycia/blokady (liczone=true) ORAZ cichej blokady/setbacku (liczone=false).
     */
    public void historiaDetal(Player p, CheckType typ, String powod, double vl, boolean ban, boolean liczone) {
        try {
            Path dir = this.plugin.getDataFolder().toPath().resolve("historia");
            Files.createDirectories(dir, new FileAttribute[0]);
            Path f = dir.resolve("zdarzenia.csv");
            if (!Files.exists(f, new LinkOption[0])) {
                Files.write(f, ("czas;gracz;uuid;check;akcja;powod;vl;prog;swiat;x;y;z;onGround;velX;velY;velZ;ping\n")
                        .getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            // rotacja: gdy plik urosnie >10MB, przenies do zdarzenia-stare.csv
            if (Files.size(f) > 0xA00000L) {
                Files.move(f, dir.resolve("zdarzenia-stare.csv"), StandardCopyOption.REPLACE_EXISTING);
                Files.write(f, ("czas;gracz;uuid;check;akcja;powod;vl;prog;swiat;x;y;z;onGround;velX;velY;velZ;ping\n")
                        .getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            org.bukkit.Location loc = p.getLocation();
            org.bukkit.util.Vector v = p.getVelocity();
            String akcja = ban ? "BAN" : (liczone ? "wykrycie" : "blokada");
            String pw = powod == null ? "" : powod.replace(';', ',').replace('\n', ' ');
            String linia = LocalDateTime.now().format(TIME) + ";" + p.getName() + ";" + p.getUniqueId() + ";"
                    + typ.display() + ";" + akcja + ";" + pw + ";" + String.format(java.util.Locale.US, "%.2f", vl)
                    + ";" + this.progBan(typ) + ";" + (loc.getWorld() == null ? "?" : loc.getWorld().getName()) + ";"
                    + String.format(java.util.Locale.US, "%.2f", loc.getX()) + ";"
                    + String.format(java.util.Locale.US, "%.2f", loc.getY()) + ";"
                    + String.format(java.util.Locale.US, "%.2f", loc.getZ()) + ";" + p.isOnGround() + ";"
                    + String.format(java.util.Locale.US, "%.3f", v.getX()) + ";"
                    + String.format(java.util.Locale.US, "%.3f", v.getY()) + ";"
                    + String.format(java.util.Locale.US, "%.3f", v.getZ()) + ";" + p.getPing() + "\n";
            Files.write(f, linia.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignore) {}
    }

    /** Ostatnie wpisy historii dla gracza (po nicku), najnowsze na koncu. Do /anticheat history. */
    public java.util.List<String> historiaGracza(String nick, int max) {
        java.util.ArrayList<String> wynik = new java.util.ArrayList<String>();
        try {
            Path f = this.plugin.getDataFolder().toPath().resolve("historia.log");
            if (!Files.exists(f)) return wynik;
            java.util.List<String> linie = Files.readAllLines(f, StandardCharsets.UTF_8);
            String szukaj = " " + nick + " (";
            for (String l : linie) {
                if (l.contains(szukaj)) wynik.add(l);
            }
            if (wynik.size() > max) {
                return new java.util.ArrayList<String>(wynik.subList(wynik.size() - max, wynik.size()));
            }
        } catch (Exception ignore) {}
        return wynik;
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
        Bukkit.getScheduler().runTask((Plugin) this.plugin,
                () -> Bukkit.dispatchCommand((CommandSender) Bukkit.getConsoleSender(), fcmd));
        if (uuid != null) {
            this.resetNaruszenia(uuid);
            Player p = Bukkit.getPlayer(uuid);
            if (p != null) {
                PlayerData pd = this.plugin.data(p);
                if (pd != null) pd.banned = false;
            }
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
        Bukkit.getConsoleSender().sendMessage(c);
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
        if (p == null || BellHubAC.bypass((Permissible) p)) return false;
        Long d = this.zamrozenieDo.get(p.getUniqueId());
        return d != null && System.currentTimeMillis() < d.longValue();
    }

    /** Uruchom/odnow zamrozenie gracza na czas z configu + nalozenie Slowness (wizualnie + blokada akcji). */
    public void mroz(Player p, CheckType czemu) {
        KonfigAC kf = this.plugin.konfigAC();
        if (kf == null || !kf.zamrozenieWlaczone) return;
        if (p == null || BellHubAC.bypass((Permissible) p) || p.hasPermission("bellhubac.noban")) return;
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
                    + "</white> <gray>zbanowany za</gray> <yellow>" + this.mm.escapeTags(nazwa) + "</yellow>");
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

    private void alertSpec(Player player, CheckType checkType, int x, int prog) {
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
                    .replace("{x}", String.valueOf(x))
                    .replace("{prog}", String.valueOf(prog));
            c = Kolory.tekst(Kolory.mm(tekst));   // obsluga kodow & (np. &c) na kolory
            linia = tekst;
        } else {
        c = Kolory.tekst("<gold>[" + this.mm.escapeTags(this.nazwaAC()) + "]</gold> <gray>Gracz:</gray> <white>"
                + this.mm.escapeTags(player.getName()) + "</white> <dark_gray>|</dark_gray> <gray>Check:</gray> <red>"
                + this.mm.escapeTags(nazwa) + "</red> <dark_gray>|</dark_gray> <gray>Alert:</gray> <yellow>"
                + x + "/" + prog + "</yellow>");
        }
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (ViolationManager.seesAlerts(viewer) && !this.alertsDisabled.contains(viewer.getUniqueId())) {
                viewer.sendMessage(c);
            }
        }
        Bukkit.getConsoleSender().sendMessage(Kolory.tekst(this.mm.escapeTags(linia)));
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
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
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
        if (playerData.banned || BellHubAC.bypass((Permissible)player) || this.plugin.lagging()) {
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
        // OSOBNY licznik per cheat + wygasanie: dolicz 1 do VL TEGO typu (po uwzglednieniu wygasniecia)
        double cur = this.vlTeraz(id, checkType, now);
        double nowy = Math.min(prog, cur + 1.0);
        EnumMap<CheckType, double[]> vm = this.vlBan.computeIfAbsent(id, k -> new EnumMap<CheckType, double[]>(CheckType.class));
        vm.put(checkType, new double[]{nowy, now});
        this.naruszeniaDirty = true;
        int c = (int) Math.ceil(nowy);
        // DOKLADNY format: [NAZWA] Gracz: NICK | Check: CHEAT | Alert: X/5 (kazde wykrycie/blokada/setback)
        this.alertSpec(player, checkType, c, prog);
        this.historia(player, checkType, powod, c, false);
        this.historiaDetal(player, checkType, powod, nowy, false, true);
        // ZAMROZENIE: gdy cheater zbliza sie do bana (VL >= prog zamrozenia), unieruchom go w miejscu.
        if (kcfg != null && kcfg.zamrozenieWlaczone && c >= kcfg.zamrozenieOdVl && nowy < (double) prog) {
            this.mroz(player, checkType);
        }
        // PUNISHMENTS per-VL: komenda przypisana DOKLADNIE temu poziomowi VL (mozg.yml checki.<check>.punishments)
        if (kcfg != null) {
            String pun = kcfg.punishmentFor(checkType, c);
            if (pun != null && !pun.trim().isEmpty()) {
                final String pcmd = pun
                        .replace("{gracz}", player.getName()).replace("{player}", player.getName())
                        .replace("{dni}", String.valueOf(kcfg.dniFor(checkType)))
                        .replace("{powod}", powod == null ? "cheaty" : powod)
                        .replace("{typ}", checkType.key())
                        .replace("{vl}", String.valueOf(c)).replace("{prog}", String.valueOf(prog))
                        .replace("{uuid}", player.getUniqueId().toString());
                Bukkit.getScheduler().runTask((Plugin) this.plugin,
                        () -> Bukkit.dispatchCommand((CommandSender) Bukkit.getConsoleSender(), pcmd));
            }
        }
        if (nowy >= (double) prog && banuje) {
            if (player.hasPermission("bellhubac.noban")) {
                this.naglosnij(player.getName() + " | dostalby bana (" + prog + "/" + prog + " za " + checkType.display()
                        + "), ale ma uprawnienie bellhubac.noban");
                vm.remove(checkType);
                this.naruszeniaDirty = true;
                return false;
            }
            playerData.banned = true;
            this.plugin.markBan();
            this.plugin.bossBar().ban();
            this.naglosnij(player.getName() + " | AUTOMATIC BAN | " + prog + "/" + prog + " za " + checkType.display());
            this.historia(player, checkType, prog + "/" + prog + " naruszen (" + checkType.display() + ")", prog, true);
            this.historiaDetal(player, checkType, powod, prog, true, true);
            this.tytulBan(player, checkType);   // ladny title na ekranie adminow
            vm.remove(checkType);
            this.naruszeniaDirty = true;
            final String cmd = this.komendaBana(player, checkType, powod);
            Bukkit.getScheduler().runTask((Plugin) this.plugin,
                    () -> Bukkit.dispatchCommand((CommandSender) Bukkit.getConsoleSender(), cmd));
            return true;
        }
        return false;
    }

    /**
     * NATYCHMIASTOWY BAN za POTWIERDZONY Fly (Airborne Violation) - NIEZALEZNY od licznika 5/5.
     * Wolany przez FlyMonitor dopiero po >= flyCzasSek sekund CIAGLEJ, potwierdzonej nienaturalnej
     * fizyki lotu (nie samo przebywanie nad ziemia - FlyMonitor wymaga lamania grawitacji/airwalk).
     * Zapisuje pelen log diagnostyczny (historia pozycji + fizyka) i banuje komenda z configu z
     * powodem "Fly (Airborne Violation)". Zwraca true gdy wlasnie zbanowano.
     */
    public boolean banFlyPotwierdzony(Player player, PlayerData playerData, double sekundy, String diagnostyka) {
        if (playerData.banned || BellHubAC.bypass((Permissible) player) || this.plugin.lagging()) {
            return false;
        }
        if (player.hasPermission("bellhubac.noban")) {
            this.naglosnij(player.getName() + " | dostalby bana za Fly (Airborne Violation), ale ma bellhubac.noban");
            return false;
        }
        int dur = (int) Math.round(sekundy);
        // DOKLADNY format spec: [VEXORAC] Gracz: NICK | Check: Fly | Reason: Airborne Violation | Duration: 2s | Action: BAN
        String linia = "<gold>[" + this.mm.escapeTags(this.nazwaAC()) + "]</gold> <gray>Gracz:</gray> <white>"
                + this.mm.escapeTags(player.getName()) + "</white> <dark_gray>|</dark_gray> <gray>Check:</gray> <red>Fly</red>"
                + " <dark_gray>|</dark_gray> <gray>Reason:</gray> <red>Airborne Violation</red>"
                + " <dark_gray>|</dark_gray> <gray>Duration:</gray> <yellow>" + dur + "s</yellow>"
                + " <dark_gray>|</dark_gray> <gray>Action:</gray> <red>BAN</red>";
        Component comp = Kolory.tekst(linia);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (ViolationManager.seesAlerts(viewer) && !this.alertsDisabled.contains(viewer.getUniqueId())) {
                viewer.sendMessage(comp);
            }
        }
        Bukkit.getConsoleSender().sendMessage(comp);
        // DANE DIAGNOSTYCZNE + historia pozycji/naruszen do historia.log
        this.historiaFly(player, dur, diagnostyka);
        playerData.banned = true;
        this.plugin.markBan();
        this.plugin.bossBar().ban();
        // czyscimy ewentualny licznik Fly (ban i tak nastapil)
        EnumMap<CheckType, double[]> vm = this.vlBan.get(player.getUniqueId());
        if (vm != null) { vm.remove(CheckType.FLY); this.naruszeniaDirty = true; }
        final String cmd = this.komendaBana(player, CheckType.FLY, "Fly (Airborne Violation)");
        Bukkit.getScheduler().runTask((Plugin) this.plugin,
                () -> Bukkit.dispatchCommand((CommandSender) Bukkit.getConsoleSender(), cmd));
        return true;
    }

    /** Pelny wpis diagnostyczny bana Fly (format spec + historia pozycji/fizyki). */
    private void historiaFly(Player p, int dur, String diagnostyka) {
        try {
            Path dir = this.plugin.getDataFolder().toPath();
            Files.createDirectories(dir, new FileAttribute[0]);
            StringBuilder sb = new StringBuilder();
            sb.append("[").append(LocalDateTime.now().format(TIME)).append("] ").append(p.getName())
                    .append(" (").append(p.getUniqueId()).append(") | Fly | Reason: Airborne Violation | Duration: ")
                    .append(dur).append("s | Action: BAN\n");
            if (diagnostyka != null && !diagnostyka.isEmpty()) {
                sb.append("    diagnostyka: ").append(diagnostyka).append("\n");
            }
            Files.write(dir.resolve("historia.log"), sb.toString().getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignore) {}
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

    public ViolationManager(BellHubAC bellHubAC) {
        this.plugin = bellHubAC;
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
        // 18.12 decyzja Mateusza: w naszym pluginie zostaja TYLKO reach, hitboxy i komar.
        // Ruch/fly/speed/noslow/timer itd. obsluguje GrimAC. Kazdy inny check nic nie robi.
        // 18.12: FLY WYLACZONY - detekcja wiszenia falszowala normalnych graczy na tym serwerze
        // (zawodna detekcja podloza przy jego blokach/wersji) i z banem po 5 = masowe bany. Zostaja
        // tylko reach, hitboxy i komar. Fly wroci dopiero po dostrojeniu na nagraniu czystego gracza.
        // 18.12 PANEL ZDALNY: ktore checki sa aktywne steruje teraz panel (plik panel.yml / API).
        // Domyslnie reszta jak dotad: REACH/HITBOX/MULTIAURA/ELYTRA. Panel moze dolaczyc inne
        // (speed/fly/timer/autoclicker/scaffold), ale te i tak banuja tylko jesli sa w ALERTOWE -
        // reszta daje najwyzej podglad dla admina (ochrona przed falszywym banem za ruch).
        if (!this.plugin.panelAktywny(checkType)) {
            return;
        }
        // 18.12 Mateusz: FLY/SPEED/TIMER lapia TYLKO nowe, ostrozne wykrywacze (FlyMonitor/
        // SpeedTimerMonitor) przez alertRuchBan. Stara logika jego checkow ruchu jest nierzetelna
        // na 1.21.x cross-version + custom-knock (falszowala przy skakaniu/launchu) - blokujemy ja tu,
        // zeby nie dublowac i nie falszowac. Monitory omijaja ten blok wlasna sciezka.
        if (checkType == CheckType.FLY || checkType == CheckType.SPEED || checkType == CheckType.TIMER
                || checkType == CheckType.WEBBYPASS || checkType == CheckType.NOSLOW
                || checkType == CheckType.STEP || checkType == CheckType.WATERWALK
                || checkType == CheckType.FASTCLIMB || checkType == CheckType.SPIDER
                || checkType == CheckType.PHASE || checkType == CheckType.HIGHJUMP
                || checkType == CheckType.NOFALL || checkType == CheckType.STRAFE
                || checkType == CheckType.INVMOVE) {
            // Ruch obsluguja WYLACZNIE nowe monitory (FlyMonitor/SpeedTimerMonitor/MovementMonitor)
            // przez alertRuchBan -> naliczNaruszenie. Stare checki (FlyCheck/MovementCheck/Zegar)
            // sa tu twardo blokowane, zeby nie dublowac ani nie falszowac na cross-version.
            return;
        }
        Long evUntil = EVENTOWKA.get(playerData);
        if (evUntil != null && System.currentTimeMillis() < evUntil) {
            this.plugin.debug(player, "<gray>[eventowka] pominiete - gracz pod wplywem eventowki (" + checkType.display() + ")");
            return;
        }
        Long l2;
        Settings settings = this.plugin.settings();
        Settings.CheckSettings checkSettings = settings.check(checkType);
        if (!checkSettings.enabled || playerData.banned || BellHubAC.bypass((Permissible)player)) {
            return;
        }
        long l = System.currentTimeMillis();
        // CUSTOM KNOCK / LOD NA PATYKU: lod daje LEVITATION II na 4 s graczowi I trafionemu,
        // z polowionym knockiem poziomym (0.5x) - przez to pozycje/ruch sa nienaturalne.
        // lewitacja() lapie gdy gracz ALBO ktos w promieniu 6 kratek lewituje (teraz albo <=3 s temu).
        // Pomijamy wtedy KAZDY check (reach/hitbox/komar/fly/multiaura), bo to poprawna mechanika serwera.
        if (this.lewitacja(player, playerData, l)) {
            this.plugin.debug(player, "<gray>[knock] pominiete: lewitacja / lod na patyku (" + checkType.display() + ")");
            return;
        }
        double wartosc = ViolationManager.liczbaZ((String)object);
        if (trybNauki) {
            if (!Double.isNaN(wartosc)) {
                Double stare = WYUCZONE.get(checkType);
                if (stare == null || wartosc > stare) {
                    WYUCZONE.put(checkType, wartosc);
                    this.nauczono = true;
                    this.zapiszNauke();
                }
            }
            this.plugin.debug(player, "<aqua>[nauka] zapamietane jako POPRAWNE: " + checkType.display() + " " + (Double.isNaN(wartosc) ? "" : String.valueOf(wartosc)));
            return;
        }
        Double prog = WYUCZONE.get(checkType);
        if (prog != null && !Double.isNaN(wartosc) && wartosc <= prog + 1.0E-4) {
            this.plugin.debug(player, "<gray>[nauka] pominiete (wyuczone jako poprawne): " + checkType.display() + " " + wartosc + " <= " + prog);
            return;
        }
        if (!ALERTOWE.contains((Object)checkType)) {
            // 19.12 Mateusz: "niech wszystko daje bana jezeli jest na opcji ON". Check, ktory tu dociera,
            // jest JUZ AKTYWNY (przeszedl panelAktywny wyzej), wiec nie wyciszamy go - rejestrujemy tylko
            // setback (zeby dalej cofac/niezezwalac na ruch), a potem LECIMY DALEJ pelna sciezka ponizej:
            // alert na czacie + licznik 5 wykryc = ban. Brak juz "cichej" sciezki dla aktywnych checkow.
            ArrayDeque hist = (ArrayDeque)SETBACK_HIST.computeIfAbsent(playerData, k -> new EnumMap(CheckType.class)).computeIfAbsent(checkType, k -> new ArrayDeque());
            hist.addLast(l);
            while (!hist.isEmpty() && l - (Long)hist.peekFirst() > SETBACK_OKNO_MS) {
                hist.removeFirst();
            }
            if (bl || hist.size() >= SETBACK_PROG_SPAM) {
                SETBACK_OK.put(playerData, l + SETBACK_WAZNOSC_MS);
            }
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
                this.alertOnly(player, playerData, checkType, (String)object + (String)(checkType == CheckType.TRIGGERBOT ? " (tylko ostrzezenie)" : " (ostrzezenie " + q.size() + "/" + need + ")"));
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
        return settings.banReason.contains("%module%") ? settings.banReason.replace("%module%", string) : settings.banReason + ": " + string;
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

    // Alert FLY z nowego, ostroznego wykrywacza (FlyMonitor). Pomija twardy blok FLY w flag()
    // i sprawdzenie enabled (FLY moze nie miec configu). ALERT-ONLY: admin widzi, brak bana/VL.
    public void alertFly(Player player, PlayerData playerData, String string) {
        this.alertRuch(player, playerData, CheckType.FLY, string);
    }

    // Alert z nowych, ostroznych wykrywaczy ruchu (FlyMonitor/SpeedTimerMonitor).
    // Pomija panel/enabled i twardy blok FLY w flag(). ALERT-ONLY: admin widzi, brak bana/VL.
    public boolean alertRuch(Player player, PlayerData playerData, CheckType checkType, String string) {
        if (BellHubAC.bypass((Permissible)player)) {
            return false;
        }
        long now = System.currentTimeMillis();
        boolean pokazane = this.alert(player, playerData, checkType, playerData.vl(checkType), string, now);
        if (pokazane) {
            this.log(player, checkType, playerData.vl(checkType), string);
            this.plugin.bossBar().warning(player, checkType, string);
        }
        // Mateusz: pokaz KAZDA blokade ruchu. Gdy pelny alert zostal przytlumiony (throttle),
        // nadaj zwiezla linie "blokada ruchu" (z lekkim throttle BLOKADA_ALERT_MS, by nie zalac czatu).
        KonfigAC k = this.plugin.konfigAC();
        if ((k == null || k.alertKazdaBlokada) && !pokazane) {
            UUID id = player.getUniqueId();
            EnumMap<CheckType, Long> bm = this.blokadaOst.computeIfAbsent(id, x -> new EnumMap<CheckType, Long>(CheckType.class));
            Long lb = bm.get(checkType);
            long thr = this.plugin.konfigAC() != null ? this.plugin.konfigAC().blokadaThrottleMs : BLOKADA_ALERT_MS;
            if (lb == null || now - lb >= thr) {
                bm.put(checkType, now);
                // kazda blokada ruchu na alertach, w formacie spec (biezacy licznik X/5)
                this.alertSpec(player, checkType, (int) Math.ceil(this.vlTeraz(id, checkType, now)), this.progBan(checkType));
                this.historiaDetal(player, checkType, string, this.vlTeraz(id, checkType, now), false, false);
            }
        }
        return pokazane;
    }

    // Alert z monitorow ruchu (Fly/Speed/Timer/Web/...). Pokazuje szczegolowy alert (throttle 400ms)
    // i - gdy alert faktycznie poszedl - dolicza do WSPOLNEGO, TRWALEGO licznika naruszen (5 = ban),
    // z komunikatem "[ANTICHEAT] nick | Cheat | blokada ruchu | Violations: X/5". Liczymy tylko
    // widoczne wykrycia, wiec jeden ciagly ruch nie nalicza co tick (ochrona przed falszywym banem).
    public void alertRuchBan(Player player, PlayerData playerData, CheckType checkType, String string) {
        if (BellHubAC.bypass((Permissible) player)) {
            return;
        }
        long now = System.currentTimeMillis();
        // Throttle 400ms jak w alert() - decyduje, czy to zdarzenie liczymy (ochrona przed
        // naliczaniem co tick ciaglego ruchu). Gdy liczymy, naliczNaruszenie nadaje JEDEN alert
        // w formacie spec (post-inkrement X/5); nie dublujemy wiec osobnego alertu detekcji.
        Long la = playerData.lastAlert.get(checkType);
        boolean pokazane = (la == null || now - la > 400L);
        if (pokazane) {
            playerData.lastAlert.put(checkType, now);
            this.log(player, checkType, playerData.vl(checkType), string);
            this.plugin.bossBar().warning(player, checkType, string);
            this.naliczNaruszenie(player, playerData, checkType, string, true);
            return;
        }
        // Zdarzenie przytlumione przez throttle: pokaz zwiezla blokade (spec, biezacy X/5),
        // throttle BLOKADA_ALERT_MS, by nie zalac czatu - "nie pomijaj powiadomien".
        KonfigAC k = this.plugin.konfigAC();
        if (k == null || k.alertKazdaBlokada) {
            UUID id = player.getUniqueId();
            EnumMap<CheckType, Long> bm = this.blokadaOst.computeIfAbsent(id, x -> new EnumMap<CheckType, Long>(CheckType.class));
            Long lb = bm.get(checkType);
            long thr = this.plugin.konfigAC() != null ? this.plugin.konfigAC().blokadaThrottleMs : BLOKADA_ALERT_MS;
            if (lb == null || now - lb >= thr) {
                bm.put(checkType, now);
                this.alertSpec(player, checkType, (int) Math.ceil(this.vlTeraz(id, checkType, now)), this.progBan(checkType));
                this.historiaDetal(player, checkType, string, this.vlTeraz(id, checkType, now), false, false);
            }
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
        // DOKLADNY format wg specyfikacji: [NAZWA] Gracz: NICK | Check: CHEAT | Alert: X/5.
        // X = postep do bana (VL tego typu po wygasaniu), prog = prog-naruszen z configu.
        // Hover (ping) i klik-teleport zostaja jako wygoda admina - nie sa polami w linii.
        int prog = this.progBan(checkType);
        int x = (int) Math.ceil(this.vlTeraz(player.getUniqueId(), checkType, l));
        String linia = "<gold>[" + this.mm.escapeTags(this.nazwaAC()) + "]</gold> <gray>Gracz:</gray> <white>"
                + this.mm.escapeTags(player.getName()) + "</white> <dark_gray>|</dark_gray> <gray>Check:</gray> <red>"
                + this.mm.escapeTags(checkType.nazwaAlert()) + "</red> <dark_gray>|</dark_gray> <gray>Alert:</gray> <yellow>"
                + x + "/" + prog + "</yellow>";
        String hover = "<gray>Ping: <white>" + player.getPing() + "ms</white>\n<gray>Powod: <white>"
                + this.mm.escapeTags(string == null ? "" : string) + "</white>\n<gray>Kliknij, aby si\u0119 przeteleportowa\u0107";
        Component component = Kolory.tekst(linia)
                .hoverEvent((HoverEventSource)HoverEvent.showText((Component)Kolory.tekst(hover)))
                .clickEvent(ClickEvent.runCommand((String)("/tp " + player.getName())));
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
            this.plugin.getLogger().warning("Nie moge zapisac violations.log: " + iOException.getMessage());
        }
    }
}

