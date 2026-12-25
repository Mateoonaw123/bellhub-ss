package pl.bellhub.ac;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import pl.bellhub.ac.check.CheckType;
import pl.bellhub.ac.util.Kolory;

/**
 * Panel antycheata (/ac gui). Strona glowna to kategorie i przyciski, a w kazdej kategorii sa jej checki
 * z opisem, progiem i informacja o banie. Lewy klik wlacza/wylacza check, prawy wlacza/wylacza bany za niego, a Shift + klik
 * otwiera wszystkie jego ustawienia. Osobna strona ma ustawienia ogolne (ban, alerty, Discord, lagi...).
 * Wszystko zapisuje sie do plikow, wiec zostaje po restarcie i /ac reload.
 */
public class GuiMenu implements Listener {

    private enum Kategoria {
        WALKA("Walka", Material.NETHERITE_SWORD, "#ff5f6d", "Reach, KillAura, AimAssist, AntiKB, kryształy, totemy"),
        RUCH("Ruch", Material.FEATHER, "#4facfe", "Fly, Speed, Timer, NoSlow, NoFall, Jesus, Spider"),
        BLOKI("Bloki i ekwipunek", Material.GRASS_BLOCK, "#7bd88f", "Scaffold, Nuker, SpeedMine, AutoTrap, ChestStealer"),
        ZASADY("Zasady gry", Material.COMMAND_BLOCK, "#c792ea", "Fałszywe pakiety, kolejność, sprint, łódka, crash");

        final String nazwa, kolor, opis;
        final Material ikona;

        Kategoria(String nazwa, Material ikona, String kolor, String opis) {
            this.nazwa = nazwa;
            this.ikona = ikona;
            this.kolor = kolor;
            this.opis = opis;
        }
    }

    private record Opis(Kategoria kat, Material ikona, String tekst) {}

    private static final Map<CheckType, Opis> OPISY = new EnumMap<CheckType, Opis>(CheckType.class);

    static {
        opis(CheckType.REACH, Kategoria.WALKA, Material.FISHING_ROD, "Bije z większej odległości, niż pozwala gra");
        opis(CheckType.HITBOX, Kategoria.WALKA, Material.TARGET, "Trafia, choć celownik jest obok gracza");
        opis(CheckType.MULTIAURA, Kategoria.WALKA, Material.IRON_SWORD, "Bije kilku graczy naraz");
        opis(CheckType.ELYTRA, Kategoria.WALKA, Material.ELYTRA, "Niemożliwe ciosy w locie na elytrze (AntyKomar)");
        opis(CheckType.AUTOCLICKER, Kategoria.WALKA, Material.STONE_BUTTON, "Klika za szybko albo zbyt równo jak na człowieka");
        opis(CheckType.VELOCITY, Kategoria.WALKA, Material.SHIELD, "Nie odlatuje po uderzeniu (Velocity, AntiKB)");
        opis(CheckType.WALLHIT, Kategoria.WALKA, Material.BRICKS, "Bije przez ścianę albo pajęczynę");
        opis(CheckType.MULTITASK, Kategoria.WALKA, Material.GOLDEN_APPLE, "Bije w trakcie jedzenia albo z otwartą skrzynią");
        opis(CheckType.WEAPONSWAP, Kategoria.WALKA, Material.MACE, "Wyciąga broń tylko na ułamek sekundy, żeby uderzyć");
        opis(CheckType.CRYSTAL, Kategoria.WALKA, Material.END_CRYSTAL, "Stawia i wysadza kryształy szybciej, niż potrafi człowiek");
        opis(CheckType.ANCHOR, Kategoria.WALKA, Material.RESPAWN_ANCHOR, "Sam stawia, ładuje i odpala kotwice odrodzenia");
        opis(CheckType.AIMLOCK, Kategoria.WALKA, Material.NETHERITE_SWORD, "Celownik sam przeskakuje na gracza (aura)");
        opis(CheckType.AIM, Kategoria.WALKA, Material.SPYGLASS, "Program pomaga prowadzić celownik (aim assist)");
        opis(CheckType.TRIGGERBOT, Kategoria.WALKA, Material.TRIPWIRE_HOOK, "Gracz celuje, a program sam klika");
        opis(CheckType.CRITICALS, Kategoria.WALKA, Material.GOLDEN_SWORD, "Zadaje krytyki bez skakania");
        opis(CheckType.AUTOTOTEM, Kategoria.WALKA, Material.TOTEM_OF_UNDYING, "Sam wkłada totem do drugiej ręki");
        opis(CheckType.AUTOARMOR, Kategoria.WALKA, Material.DIAMOND_CHESTPLATE, "Sam zakłada zbroję w ułamku sekundy");

        opis(CheckType.FLY, Kategoria.RUCH, Material.FEATHER, "Lata, wisi w powietrzu albo spada za wolno");
        opis(CheckType.AIRWALK, Kategoria.RUCH, Material.WHITE_WOOL, "Chodzi po powietrzu na stałej wysokości");
        opis(CheckType.SPEED, Kategoria.RUCH, Material.SUGAR, "Biega szybciej, niż pozwala gra");
        opis(CheckType.TIMER, Kategoria.RUCH, Material.CLOCK, "Przyspiesza czas w swojej grze");
        opis(CheckType.HIGHJUMP, Kategoria.RUCH, Material.RABBIT_FOOT, "Skacze wyżej, niż pozwala gra");
        opis(CheckType.STEP, Kategoria.RUCH, Material.STONE_STAIRS, "Wchodzi na cały blok bez skoku");
        opis(CheckType.SPIDER, Kategoria.RUCH, Material.SPIDER_EYE, "Wspina się po zwykłej ścianie");
        opis(CheckType.PHASE, Kategoria.RUCH, Material.GLASS, "Przechodzi przez bloki");
        opis(CheckType.WATERWALK, Kategoria.RUCH, Material.LILY_PAD, "Chodzi po wodzie albo lawie (Jesus)");
        opis(CheckType.FASTCLIMB, Kategoria.RUCH, Material.LADDER, "Wspina się po drabinie za szybko");
        opis(CheckType.NOFALL, Kategoria.RUCH, Material.HAY_BLOCK, "Nie dostaje obrażeń od upadku");
        opis(CheckType.STRAFE, Kategoria.RUCH, Material.COMPASS, "Skręca w powietrzu, jakby biegł po ziemi");
        opis(CheckType.INVMOVE, Kategoria.RUCH, Material.CHEST, "Biega z otwartą skrzynią albo ekwipunkiem");
        opis(CheckType.BLINK, Kategoria.RUCH, Material.ENDER_PEARL, "Znika na chwilę i pojawia się dalej");
        opis(CheckType.WEBBYPASS, Kategoria.RUCH, Material.STRING, "Pajęczyna go nie spowalnia");
        opis(CheckType.NOSLOW, Kategoria.RUCH, Material.GOLDEN_APPLE, "Nie zwalnia, gdy je albo trzyma tarczę czy łuk");

        opis(CheckType.SCAFFOLD, Kategoria.BLOKI, Material.SCAFFOLDING, "Program sam buduje most pod nogami");
        opis(CheckType.AUTOTRAP, Kategoria.BLOKI, Material.OBSIDIAN, "Sam zamyka innego gracza w blokach");
        opis(CheckType.AUTOWEB, Kategoria.BLOKI, Material.COBWEB, "Sam zarzuca gracza pajęczynami");
        opis(CheckType.SELFTRAP, Kategoria.BLOKI, Material.CRYING_OBSIDIAN, "Sam obudowuje siebie blokami");
        opis(CheckType.SPEEDMINE, Kategoria.BLOKI, Material.DIAMOND_PICKAXE, "Kopie szybciej, niż pozwala narzędzie");
        opis(CheckType.NUKER, Kategoria.BLOKI, Material.TNT, "Niszczy wiele bloków naraz");
        opis(CheckType.FASTPLACE, Kategoria.BLOKI, Material.DISPENSER, "Stawia bloki za szybko");
        opis(CheckType.AIRPLACE, Kategoria.BLOKI, Material.LIGHT_BLUE_STAINED_GLASS, "Stawia bloki w powietrzu, bez żadnego obok");
        opis(CheckType.GHOSTHAND, Kategoria.BLOKI, Material.ENDER_CHEST, "Otwiera skrzynie przez ścianę");
        opis(CheckType.CHESTSTEALER, Kategoria.BLOKI, Material.HOPPER, "Opróżnia skrzynię szybciej, niż potrafi człowiek");
        opis(CheckType.FASTUSE, Kategoria.BLOKI, Material.HONEY_BOTTLE, "Rzuca miksturami i butelkami za szybko");

        opis(CheckType.PACKETORDER, Kategoria.ZASADY, Material.REPEATER, "Bije i stawia dopiero po wysłaniu ruchu (aura \"post\")");
        opis(CheckType.NOSWING, Kategoria.ZASADY, Material.ARMOR_STAND, "Uderza bez machnięcia ręką");
        opis(CheckType.SPRINT, Kategoria.ZASADY, Material.LEATHER_BOOTS, "Biegnie sprintem bokiem, tyłem albo głodny");
        opis(CheckType.BOATFLY, Kategoria.ZASADY, Material.OAK_BOAT, "Lata łódką albo pędzi na wierzchowcu");
        opis(CheckType.BADPACKETS, Kategoria.ZASADY, Material.BARRIER, "Wysyła pakiety, których zwykła gra nie zna");
        opis(CheckType.PACKETSPAM, Kategoria.ZASADY, Material.REDSTONE_TORCH, "Próbuje zawiesić serwer pakietami");
        opis(CheckType.SPAMMER, Kategoria.ZASADY, Material.WRITABLE_BOOK, "Program pisze za gracza na czacie");
    }

    private static void opis(CheckType t, Kategoria k, Material m, String tekst) { OPISY.put(t, new Opis(k, m, tekst)); }

    private static Opis opisOf(CheckType t) {
        return OPISY.getOrDefault(t, new Opis(Kategoria.BLOKI, Material.PAPER, t.display()));
    }

    private static final int ROZMIAR = 54;
    /** Miejsca na checki w kategorii: srodek trzech wierszy (21 sztuk), ramka zostaje wolna. */
    private static final int[] MIEJSCA = {
        10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34
    };
    private static final int S_INFO = 4, S_WALKA = 19, S_RUCH = 21, S_BLOKI = 23, S_ZASADY = 25;
    private static final int S_ON = 37, S_OFF = 38, S_NAUKA = 39, S_RELOAD = 40, S_ALERTY = 41, S_BOSSBAR = 42, S_BANY = 43;
    private static final int S_USTAWIENIA = 31, S_POWROT = 49, S_FABRYCZNE = 53;
    /** Miejsca na pojedyncze ustawienia: caly srodek (28 sztuk). */
    private static final int[] MIEJSCA_USTAWIEN = {
        10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43
    };

    private final Vexorac plugin;

    public GuiMenu(Vexorac plugin) {
        this.plugin = plugin;
    }

    private static final class Holder implements InventoryHolder {
        final Kategoria kat;          // null = strona glowna
        final boolean ustawienia;     // strona z pojedynczymi ustawieniami: checka (gdy jest) albo ogolnymi
        final CheckType check;
        final Ustawienia.Pole[] pola = new Ustawienia.Pole[ROZMIAR];
        final CheckType[] sloty = new CheckType[ROZMIAR];
        Inventory inv;
        boolean potwierdzOff;

        Holder(Kategoria kat) { this(kat, false, null); }

        Holder(Kategoria kat, boolean ustawienia, CheckType check) {
            this.kat = kat;
            this.ustawienia = ustawienia;
            this.check = check;
        }

        @Override
        public Inventory getInventory() { return this.inv; }
    }

    static boolean mozeZmieniac(org.bukkit.command.CommandSender p) {
        return p.hasPermission("vexorac.admin") || p.hasPermission("vexorac.command.reload") || p.hasPermission("vexorac.command.ustaw");
    }

    private String nazwaAC() { return this.plugin.konfigAC().nazwaAC; }

    public void otworz(Player p) { this.otworz(p, null); }

    private void otworz(Player p, Kategoria kat) {
        Holder h = new Holder(kat);
        String tytul = "<gradient:#ff5f6d:#ffc371><bold>" + esc(this.nazwaAC()) + "</bold></gradient> <dark_gray>»</dark_gray> "
                + (kat == null ? "<dark_gray>panel" : "<" + kat.kolor + ">" + kat.nazwa);
        h.inv = Bukkit.createInventory(h, ROZMIAR, Kolory.tekst(tytul));
        this.rysuj(h, p);
        p.openInventory(h.inv);
    }

    /** Strona z ustawieniami jednego checka albo ogolnymi (check = null). */
    private void otworzUstawienia(Player p, CheckType check) {
        Kategoria kat = check == null ? null : opisOf(check).kat();
        Holder h = new Holder(kat, true, check);
        h.inv = Bukkit.createInventory(h, ROZMIAR, Kolory.tekst("<gradient:#ff5f6d:#ffc371><bold>" + esc(this.nazwaAC()) + "</bold></gradient> <dark_gray>»</dark_gray> "
                + (check == null ? "<gold>ustawienia" : "<" + kat.kolor + ">" + check.display())));
        this.rysuj(h, p);
        p.openInventory(h.inv);
    }

    // ===================== RYSOWANIE =====================

    private void rysuj(Holder h, Player p) {
        ItemStack tlo = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of(), false);
        ItemStack ramka = item(h.kat == null ? Material.ORANGE_STAINED_GLASS_PANE : switch (h.kat) {
            case WALKA -> Material.RED_STAINED_GLASS_PANE;
            case RUCH -> Material.LIGHT_BLUE_STAINED_GLASS_PANE;
            case BLOKI -> Material.LIME_STAINED_GLASS_PANE;
            case ZASADY -> Material.PURPLE_STAINED_GLASS_PANE;
        }, " ", List.of(), false);
        for (int i = 0; i < ROZMIAR; ++i) {
            boolean brzeg = i < 9 || i >= ROZMIAR - 9 || i % 9 == 0 || i % 9 == 8;
            h.inv.setItem(i, brzeg ? ramka : (h.kat == null && !h.ustawienia ? tlo : null));
        }
        java.util.Arrays.fill(h.sloty, null);
        java.util.Arrays.fill(h.pola, null);
        if (h.ustawienia) this.rysujUstawienia(h);
        else if (h.kat == null) this.rysujGlowna(h, p); else this.rysujKategorie(h, p);
    }

    private void rysujGlowna(Holder h, Player p) {
        Inventory inv = h.inv;
        CheckType[] checki = this.plugin.panelChecki();
        int on = 0;
        for (CheckType t : checki) if (this.plugin.panelAktywny(t)) ++on;
        KonfigAC k = this.plugin.konfigAC();
        inv.setItem(S_INFO, item(Material.NETHER_STAR, "<gradient:#ff5f6d:#ffc371><bold>" + esc(this.nazwaAC()), List.of(
                "<gray>Wersja: <white>" + this.plugin.getPluginMeta().getVersion(),
                "<gray>Włączone checki: <white>" + on + "</white>/" + checki.length,
                "<gray>TPS serwera: <white>" + String.format(Locale.US, "%.1f", Math.min(20.0, Bukkit.getTPS()[0])),
                "<gray>Licencja: <green>" + this.plugin.licencja().doKiedy() + "</green>",
                "<gray>Dzisiaj: <white>" + Slowa.ile(this.plugin.flagiDzis(), "wykrycie", "wykrycia", "wykryć") + "</white>, <white>" + Slowa.ile(this.plugin.banyDzis(), "ban", "bany", "banów"),
                "",
                "<gray>Ban po <white>" + Slowa.ile(k.progBan, "wykryciu", "wykryciach", "wykryciach") + "</white>, na <white>" + dni(k.dniBana),
                "<gray>Cheater stoi w miejscu: " + (k.zamrozenieWlaczone ? "<green>tak</green> <gray>(od " + k.zamrozenieOdVl + ". wykrycia)" : "<red>nie")), true));
        inv.setItem(S_WALKA, this.kafelek(Kategoria.WALKA));
        inv.setItem(S_RUCH, this.kafelek(Kategoria.RUCH));
        inv.setItem(S_BLOKI, this.kafelek(Kategoria.BLOKI));
        inv.setItem(S_ZASADY, this.kafelek(Kategoria.ZASADY));

        inv.setItem(S_USTAWIENIA, item(Material.COMPARATOR, "<gold><bold>Ustawienia ogólne", List.of(
                "<gray>Bany, alerty, Discord, lagi, zamrożenie,", "<gray>samouczenie i hitboxy.",
                "", "<gray>Ustawienia jednego checka otworzysz przez", "<gray>Shift + klik na nim w kategorii.",
                "", "<yellow>Kliknij, aby otworzyć"), true));
        inv.setItem(S_ON, item(Material.LIME_DYE, "<green><bold>Włącz wszystkie", List.of("<gray>Włącza wszystkie checki naraz"), false));
        inv.setItem(S_OFF, h.potwierdzOff
                ? item(Material.REDSTONE_BLOCK, "<red><bold>Na pewno?", List.of("<gray>Kliknij jeszcze raz, a antycheat", "<gray>przestanie pilnować graczy"), true)
                : item(Material.RED_DYE, "<red><bold>Wyłącz wszystkie", List.of("<gray>Wyłącza wszystkie checki naraz"), false));
        boolean nauka = ViolationManager.trybNauki;
        inv.setItem(S_NAUKA, item(nauka ? Material.WRITABLE_BOOK : Material.BOOK, "<yellow><bold>Tryb nauki", List.of(
                nauka ? "<green>● WŁĄCZONY</green> <gray>nikt nie dostanie bana" : "<red>● WYŁĄCZONY",
                "<gray>Antycheat blokuje i pokazuje alerty,", "<gray>ale nic nie liczy do bana.",
                "",
                "<yellow>Kliknij, aby przełączyć"), nauka));
        inv.setItem(S_RELOAD, item(Material.SUNFLOWER, "<gold><bold>Przeładuj ustawienia", List.of(
                "<gray>Wczytuje zmiany z plików", "<gray>bez restartu serwera"), false));
        boolean alerty = !this.plugin.violations().alertsDisabled.contains(p.getUniqueId());
        inv.setItem(S_ALERTY, item(Material.BELL, "<aqua><bold>Twoje alerty", List.of(
                alerty ? "<green>● WŁĄCZONE" : "<red>● WYŁĄCZONE", "<gray>Wykrycia na Twoim czacie.", "", "<yellow>Kliknij, aby przełączyć"), alerty));
        inv.setItem(S_BOSSBAR, item(Material.PAINTING, "<aqua><bold>Twój BossBar", List.of(
                "<gray>Pasek z ostatnimi wykryciami.", "<gray>Widzisz go tylko Ty.", "", "<yellow>Kliknij, aby pokazać albo ukryć"), false));
        inv.setItem(S_BANY, item(Material.PLAYER_HEAD, "<red><bold>Zbanowani gracze", List.of(
                "<gray>Kto dostał bana, za co i kiedy.", "<gray>Tu też kogoś odbanujesz.", "", "<yellow>Kliknij, aby otworzyć"), false));
    }

    private ItemStack kafelek(Kategoria k) {
        int ile = 0, on = 0;
        StringBuilder off = new StringBuilder();
        for (CheckType t : this.plugin.panelChecki()) {
            if (opisOf(t).kat() != k) continue;
            ++ile;
            if (this.plugin.panelAktywny(t)) ++on;
            else off.append(off.length() == 0 ? "" : ", ").append(t.nazwaAlert());
        }
        List<String> lore = new ArrayList<String>();
        lore.add("<gray>" + k.opis);
        lore.add("");
        lore.add("<gray>Włączone: " + (on == ile ? "<green>" : (on == 0 ? "<red>" : "<yellow>")) + on + "/" + ile + "  " + pasek(on, ile));
        if (off.length() > 0) lore.add("<gray>Wyłączone: <red>" + skroc(off.toString(), 60));
        lore.add("");
        lore.add("<yellow>Kliknij, aby otworzyć");
        return item(k.ikona, "<" + k.kolor + "><bold>" + k.nazwa, lore, on > 0);
    }

    private void rysujKategorie(Holder h, Player p) {
        int i = 0;
        for (CheckType t : this.plugin.panelChecki()) {
            if (opisOf(t).kat() != h.kat || i >= MIEJSCA.length) continue;
            int slot = MIEJSCA[i++];
            h.sloty[slot] = t;
            h.inv.setItem(slot, this.kafelek(t, h.kat));
        }
        h.inv.setItem(S_POWROT, item(Material.ARROW, "<white><bold>Powrót", List.of("<gray>Wróć do strony głównej"), false));
    }

    private ItemStack kafelek(CheckType t, Kategoria kat) {
        KonfigAC k = this.plugin.konfigAC();
        Opis o = opisOf(t);
        boolean on = this.plugin.panelAktywny(t), ban = k.banujeFor(t);
        List<String> lore = new ArrayList<String>();
        lore.add(on ? "<green>● WŁĄCZONY" : "<red>● WYŁĄCZONY");
        lore.add("<gray>" + o.tekst());
        String prog = this.prog(t, k);
        if (prog != null) lore.add("<gray>Granica: <white>" + prog);
        lore.add(ban ? "<gray>Ban: <red>po " + Slowa.ile(k.progFor(t), "wykryciu", "wykryciach", "wykryciach") + "</red>, na <white>" + dni(k.dniFor(t))
                : "<gray>Ban: <yellow>nie, tylko blokuje i pokazuje alert");
        lore.add("");
        lore.add("<yellow>Lewy klik:</yellow> <gray>" + (on ? "wyłącz check" : "włącz check"));
        lore.add("<yellow>Prawy klik:</yellow> <gray>" + (ban ? "nie banuj za to" : "banuj za to"));
        lore.add("<yellow>Shift + klik:</yellow> <gray>wszystkie ustawienia");
        return item(on ? o.ikona() : Material.GRAY_DYE, (on ? "<" + kat.kolor + ">" : "<gray>") + "<bold>" + t.display(), lore, on);
    }

    private void rysujUstawienia(Holder h) {
        Ustawienia u = this.plugin.ustawienia();
        int i = 0;
        for (Ustawienia.Pole p : h.check == null ? u.ogolne() : u.checka(h.check)) {
            if (i >= MIEJSCA_USTAWIEN.length) break;
            int slot = MIEJSCA_USTAWIEN[i++];
            h.pola[slot] = p;
            h.inv.setItem(slot, this.kafelek(p, u));
        }
        h.inv.setItem(S_POWROT, item(Material.ARROW, "<white><bold>Powrót", List.of("<gray>Wróć do poprzedniej strony"), false));
        h.inv.setItem(S_FABRYCZNE, h.potwierdzOff
                ? item(Material.REDSTONE_BLOCK, "<red><bold>Na pewno?", List.of("<gray>Kliknij jeszcze raz, a wszystko na tej", "<gray>stronie wróci do wartości fabrycznych"), true)
                : item(Material.STRUCTURE_VOID, "<yellow><bold>Przywróć fabryczne", List.of("<gray>Wszystko na tej stronie wraca do początku.",
                        "<gray>Nazwa, komenda bana i link do Discorda zostają,", "<gray>a stare pliki trafiają do folderu kopie."), false));
    }

    private ItemStack kafelek(Ustawienia.Pole p, Ustawienia u) {
        Object v = u.teraz(p);
        String teraz = Ustawienia.tekst(p, v), fabr = p.fabryczna() == null ? null : p.tajne() ? "brak" : Ustawienia.tekst(p, p.fabryczna());
        List<String> lore = new ArrayList<String>();
        for (String s : zawin(p.opis(), 46)) lore.add("<gray>" + esc(s));
        if (!lore.isEmpty()) lore.add("");
        Material m;
        boolean blask = false;
        switch (p.rodzaj()) {
            case PRZELACZNIK -> {
                boolean on = Boolean.TRUE.equals(v);
                m = on ? Material.LIME_CONCRETE : Material.RED_CONCRETE;
                lore.add("<gray>Teraz: " + (on ? "<green>● tak" : "<red>● nie"));
                if (fabr != null) lore.add("<gray>Fabrycznie: <white>" + fabr);
                lore.add("");
                lore.add("<yellow>Kliknij, aby przełączyć");
            }
            case LICZBA -> {
                m = p.sciezka().matches(".*(sekund|-ms|dni|tick).*") ? Material.CLOCK : Material.COMPARATOR;
                lore.add("<gray>Teraz: <white>" + teraz + (u.wlasne(p) ? "" : "</white> <gray>(jak ogólne)"));
                if (fabr != null) lore.add("<gray>Fabrycznie: <white>" + fabr);
                lore.add("<gray>Zakres: <white>" + Ustawienia.liczba(p.min()) + "</white> do <white>" + Ustawienia.liczba(p.max()));
                lore.add("");
                String k = Ustawienia.liczba(p.krok());
                lore.add("<yellow>Lewy klik:</yellow> <gray>+" + k + "   <yellow>Prawy klik:</yellow> <gray>-" + k);
                lore.add("<yellow>Z Shiftem:</yellow> <gray>10 razy więcej");
                lore.add("<yellow>F:</yellow> <gray>wpisz dokładnie   <yellow>Q:</yellow> <gray>fabrycznie");
                blask = fabr != null && !fabr.equals(teraz);
            }
            default -> {
                m = p.komenda() ? Material.COMMAND_BLOCK : p.tajne() ? Material.PAPER : Material.NAME_TAG;
                for (String s : zawin(teraz, 46)) lore.add("<white>" + esc(s));
                if (p.komenda()) lore.add("<gray>Zmieni ją tylko OP albo konsola.");
                lore.add("");
                lore.add("<yellow>Kliknij, aby wpisać na czacie");
                if (!p.tajne()) lore.add("<yellow>Q:</yellow> <gray>fabrycznie");
            }
        }
        lore.add("<dark_gray>/ac ustaw " + p.krotka());
        return item(m, "<gold><bold>" + esc(p.nazwa()), lore, blask);
    }

    private static List<String> zawin(String s, int szer) {
        List<String> l = new ArrayList<String>();
        StringBuilder b = new StringBuilder();
        for (String w : s.trim().split("\\s+")) {
            while (w.length() > szer) {         // link albo dlugi napis bez spacji
                if (b.length() > 0) { l.add(b.toString()); b.setLength(0); }
                l.add(w.substring(0, szer));
                w = w.substring(szer);
            }
            if (b.length() > 0 && b.length() + w.length() + 1 > szer) { l.add(b.toString()); b.setLength(0); }
            if (b.length() > 0) b.append(' ');
            b.append(w);
        }
        if (b.length() > 0) l.add(b.toString());
        return l;
    }

    /** Najwazniejsza granica checka po ludzku (z pliku mozg.yml / checki.yml). */
    private String prog(CheckType t, KonfigAC k) {
        return switch (t) {
            case REACH -> l(k.reachMax) + " kratki";
            case FLY -> l(k.flyMaxWzniesienie) + " kratki w górę, " + l(k.flyCzasSek) + " s lotu = ban";
            case SPEED -> l(k.speedNadmiar) + " kratki ponad to, co pozwala gra";
            case TIMER -> "x" + l(k.timerDeny) + " cofa, x" + l(k.timerBan) + " liczy do bana";
            case NOSLOW -> l(k.noslowNadmiar) + " kratki ponad to, co pozwala gra";
            case STEP -> l(k.stepMax) + " kratki bez skoku";
            case PHASE -> Slowa.ile(k.phasePod, "tick", "ticki", "ticków") + " w bloku";
            case WATERWALK -> Slowa.ile(k.waterPod, "tick", "ticki", "ticków") + " na wodzie";
            case FASTCLIMB -> l(k.climbMax * 20.0) + " kratki na sekundę";
            case NOFALL -> "upadek od " + l(k.nofallMin) + " kratek";
            case PACKETORDER -> "liczy od " + k.kolejnoscIle + ". razu w minucie";
            case NOSWING -> "liczy od " + k.machanieIle + ". razu w minucie";
            case BADPACKETS -> "liczy od " + k.badIle + ". razu w minucie";
            case SPRINT -> Slowa.ile(k.sprintTicki, "tick", "ticki", "ticków") + " złego sprintu";
            case FASTUSE -> Slowa.ile(k.rzutyNaSekunde, "rzut", "rzuty", "rzutów") + " na sekundę";
            case SPAMMER -> "ta sama wiadomość " + Slowa.ile(k.czatPowtorki, "raz", "razy", "razy") + " w " + (int) k.czatOkno + " s";
            case BOATFLY -> l(k.lodkaUnosi) + " kratki ponad to, co pozwala gra";
            case SCAFFOLD -> Slowa.ile(k.scaffoldMin, "blok", "bloki", "bloków") + " w " + k.scaffoldOknoMs + " ms";
            default -> null;
        };
    }

    private static String l(double v) {
        String s = String.format(Locale.US, "%.2f", v);
        return s.endsWith("0") ? s.substring(0, s.length() - 1) : s;
    }

    private static String dni(int d) { return d <= 0 ? "zawsze" : Slowa.dni(d); }

    private static String skroc(String s, int max) { return s.length() <= max ? s : s.substring(0, max - 3) + "..."; }

    private static String pasek(int on, int ile) {
        int pelne = ile == 0 ? 0 : (int) Math.round(10.0 * on / ile);
        return "<green>" + "|".repeat(pelne) + "</green><dark_gray>" + "|".repeat(10 - pelne) + "</dark_gray>";
    }

    // ===================== KLIKNIECIA =====================

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (!(top.getHolder(false) instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != null && !e.getClickedInventory().equals(top)) return;
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= ROZMIAR) return;
        if (h.ustawienia) {
            this.klikUstawienia(h, p, slot, e.getClick());
        } else if (h.kat == null) {
            this.klikGlowna(h, p, slot);
        } else if (slot == S_POWROT) {
            this.klik(p);
            this.otworz(p, null);
        } else if (h.sloty[slot] != null) {
            if (!this.wolno(p)) return;
            CheckType t = h.sloty[slot];
            if (e.isShiftClick()) {
                this.klik(p);
                this.otworzUstawienia(p, t);
                return;
            }
            if (e.isRightClick()) this.plugin.konfigAC().ustawBanowanie(t, !this.plugin.konfigAC().banujeFor(t));
            else if (e.isLeftClick()) this.plugin.setCheckAktywny(t, !this.plugin.panelAktywny(t));
            else return;
            this.klik(p);
            this.rysuj(h, p);
        }
    }

    private void klikUstawienia(Holder h, Player p, int slot, org.bukkit.event.inventory.ClickType klik) {
        boolean pewny = h.potwierdzOff;
        h.potwierdzOff = false;
        if (slot == S_POWROT) {
            this.klik(p);
            this.otworz(p, h.kat);
            return;
        }
        Ustawienia u = this.plugin.ustawienia();
        Ustawienia.Pole pole = h.pola[slot];
        if (slot != S_FABRYCZNE && pole == null) {
            if (pewny) this.rysuj(h, p);
            return;
        }
        if (!this.wolno(p)) return;
        String blad = null;
        if (slot == S_FABRYCZNE) {
            if (pewny) blad = u.fabryczne(h.check == null ? u.ogolne() : u.checka(h.check), p.getName()); else h.potwierdzOff = true;
        } else if (klik == org.bukkit.event.inventory.ClickType.DROP && !pole.tajne()) {
            if (!AcCommand.mozeKomende(p, pole)) { this.tylkoOp(p); return; }
            blad = u.ustaw(pole, Ustawienia.FABRYCZNIE, p.getName());
        } else if (pole.rodzaj() == Ustawienia.Rodzaj.PRZELACZNIK) {
            blad = u.ustaw(pole, Boolean.TRUE.equals(u.teraz(pole)) ? "nie" : "tak", p.getName());
        } else if (pole.rodzaj() == Ustawienia.Rodzaj.TEKST || klik == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND) {
            if (!AcCommand.mozeKomende(p, pole)) { this.tylkoOp(p); return; }
            this.klik(p);
            p.closeInventory();
            p.sendMessage(Kolory.tekst(this.plugin.settings().prefix + "<click:suggest_command:'/ac ustaw " + pole.krotka() + " '><hover:show_text:'<gray>Kliknij, dopisz wartość i wciśnij Enter'>"
                    + "<yellow><u>Kliknij tutaj</u></yellow> <gray>i dopisz nową wartość: <white>" + esc(pole.nazwa()) + "</white></gray></hover></click>"));
            return;
        } else if (klik.isLeftClick() || klik.isRightClick()) {
            blad = u.przesun(pole, (klik.isLeftClick() ? 1 : -1) * (klik.isShiftClick() ? 10 : 1), p.getName());
        } else return;
        if (blad != null) p.sendMessage(Kolory.tekst(this.plugin.settings().prefix + "<red>Nie zmieniono: " + esc(blad) + "."));
        this.klik(p);
        this.rysuj(h, p);
    }

    private void tylkoOp(Player p) {
        p.sendMessage(Kolory.tekst(this.plugin.settings().prefix + "<red>Tę komendę wykonuje konsola serwera, więc zmienić ją może tylko OP."));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 1.0f);
    }

    private void klikGlowna(Holder h, Player p, int slot) {
        boolean pewny = h.potwierdzOff;
        h.potwierdzOff = false;
        switch (slot) {
            case S_WALKA -> { this.klik(p); this.otworz(p, Kategoria.WALKA); return; }
            case S_RUCH -> { this.klik(p); this.otworz(p, Kategoria.RUCH); return; }
            case S_BLOKI -> { this.klik(p); this.otworz(p, Kategoria.BLOKI); return; }
            case S_ZASADY -> { this.klik(p); this.otworz(p, Kategoria.ZASADY); return; }
            case S_USTAWIENIA -> { this.klik(p); this.otworzUstawienia(p, null); return; }
            case S_ALERTY -> {
                this.plugin.wybor().alerty(p, null);
            }
            case S_BOSSBAR -> this.plugin.wybor().bossbar(p, null);
            case S_ON -> {
                if (!this.wolno(p)) return;
                this.plugin.setWszystkieAktywne(true);
            }
            case S_OFF -> {
                if (!this.wolno(p)) return;
                if (pewny) this.plugin.setWszystkieAktywne(false); else h.potwierdzOff = true;
            }
            case S_NAUKA -> {
                if (!this.wolno(p)) return;
                ViolationManager.trybNauki = !ViolationManager.trybNauki;
            }
            case S_RELOAD -> {
                if (!this.wolno(p)) return;
                this.raportReload(p);
            }
            case S_BANY -> {
                if (!p.hasPermission("vexorac.admin") && !p.hasPermission("vexorac.command.list")) { this.brakPraw(p); return; }
                this.klik(p);
                this.plugin.banLista().otworz(p);
                return;
            }
            default -> { if (pewny) this.rysuj(h, p); return; }
        }
        this.klik(p);
        this.rysuj(h, p);
    }

    /** Wiadomosc dla gracza albo konsoli (konsola bez polskich liter, gdy pokazalaby pytajniki). */
    static void powiedz(org.bukkit.command.CommandSender s, String tekst) {
        s.sendMessage(Kolory.tekst(s instanceof Player ? tekst : Slowa.konsola(tekst)));
    }

    /** Przeladowanie z czytelna odpowiedzia (GUI i /ac reload). */
    void raportReload(org.bukkit.command.CommandSender s) {
        List<String> bledy = this.plugin.reload();
        String prefix = this.plugin.settings().prefix;
        if (bledy.isEmpty()) {
            powiedz(s, prefix + "<green>Gotowe, nowe ustawienia już działają.");
        } else {
            powiedz(s, prefix + "<red>Jest błąd w pliku <white>" + esc(String.join(", ", bledy))
                    + "</white>. Zostają poprzednie ustawienia, a numer linii z błędem znajdziesz w konsoli.");
        }
    }

    private boolean wolno(Player p) {
        if (mozeZmieniac(p)) return true;
        this.brakPraw(p);
        return false;
    }

    private void brakPraw(Player p) {
        p.sendMessage(Kolory.tekst(this.plugin.settings().prefix + "<red>Możesz oglądać panel, ale nie możesz w nim nic zmieniać."));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 1.0f);
    }

    private void klik(Player p) { p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.3f); }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!p.hasPermission("vexorac.admin")) return;
        if (this.plugin.aktywowany()) {
            int dni = this.plugin.licencja().zostaloDni();
            if (dni >= 0 && dni <= Licencja.PRZYPOMNIENIE_DNI) p.sendMessage(Kolory.tekst(this.plugin.settings().prefix + this.plugin.koniecBlisko()));
            return;
        }
        p.sendMessage(Kolory.tekst(this.plugin.licencja().minela()
                ? "<red><bold>Licencja Vexoraca " + this.plugin.licencja().doKiedy() + "</bold></red><white>. Antycheat jest wyłączony."
                : "<red><bold>Vexorac nie ma licencji</bold></red> <white>i nikogo nie sprawdza."));
        p.sendMessage(Kolory.tekst(
                "<gray>Wpisz <white>/ac id</white>, wyślij ID właścicielowi pluginu, a potem wpisz <white>/ac acces <klucz>"));
    }

    // ===================== PRZEDMIOTY =====================

    static ItemStack item(Material m, String nazwa, List<String> lore, boolean blask) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        if (meta == null) return it;
        meta.displayName(tekst(nazwa));
        List<Component> l = new ArrayList<Component>();
        for (String s : lore) l.add(tekst(s));
        meta.lore(l);
        if (blask) meta.setEnchantmentGlintOverride(true);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        it.setItemMeta(meta);
        return it;
    }

    static String esc(String s) { return net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().escapeTags(s); }

    static Component tekst(String s) {
        return Kolory.tekst(s).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
