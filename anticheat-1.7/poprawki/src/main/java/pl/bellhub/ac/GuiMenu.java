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
 * z opisem, progiem i informacja o banie. Lewy klik wlacza/wylacza check, prawy wlacza/wylacza bany za niego.
 * Wszystko zapisuje sie do plikow, wiec zostaje po restarcie i /ac reload.
 */
public class GuiMenu implements Listener {

    private enum Kategoria {
        WALKA("Walka", Material.NETHERITE_SWORD, "#ff5f6d", "Zasieg, hitboxy, KillAura, AntiKB, krysztaly"),
        RUCH("Ruch", Material.FEATHER, "#4facfe", "Fly, Speed, Timer, NoFall, Jesus, Spider"),
        BLOKI("Bloki i ekwipunek", Material.GRASS_BLOCK, "#7bd88f", "Scaffold, Nuker, FastPlace, ChestStealer"),
        ZASADY("Zasady gry", Material.COMMAND_BLOCK, "#c792ea", "Niemozliwe pakiety, kolejnosc, sprint, lodka, crash");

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
        opis(CheckType.REACH, Kategoria.WALKA, Material.FISHING_ROD, "Bije z wiekszej odleglosci niz pozwala gra");
        opis(CheckType.HITBOX, Kategoria.WALKA, Material.TARGET, "Trafia, choc nie celuje w gracza");
        opis(CheckType.MULTIAURA, Kategoria.WALKA, Material.IRON_SWORD, "Bije kilku graczy naraz");
        opis(CheckType.ELYTRA, Kategoria.WALKA, Material.ELYTRA, "AntyKomar: niemozliwe ciosy w locie na elytrze");
        opis(CheckType.AUTOCLICKER, Kategoria.WALKA, Material.STONE_BUTTON, "Klika za szybko albo za rowno");
        opis(CheckType.VELOCITY, Kategoria.WALKA, Material.SHIELD, "AntiKB: odrzut na niego nie dziala");
        opis(CheckType.WALLHIT, Kategoria.WALKA, Material.BRICKS, "Bije przez sciane");
        opis(CheckType.MULTITASK, Kategoria.WALKA, Material.GOLDEN_APPLE, "Bije w trakcie jedzenia albo z otwarta skrzynia");
        opis(CheckType.WEAPONSWAP, Kategoria.WALKA, Material.MACE, "Zmienia bron w tym samym momencie, w ktorym bije");
        opis(CheckType.CRYSTAL, Kategoria.WALKA, Material.END_CRYSTAL, "Stawia i wybucha krysztaly szybciej niz czlowiek");
        opis(CheckType.ANCHOR, Kategoria.WALKA, Material.RESPAWN_ANCHOR, "Automatyczne kotwice odrodzenia");
        opis(CheckType.AIMLOCK, Kategoria.WALKA, Material.NETHERITE_SWORD, "Aura: celownik sam skacze na gracza");
        opis(CheckType.AIM, Kategoria.WALKA, Material.SPYGLASS, "Aim assist: program prowadzi celownik");
        opis(CheckType.TRIGGERBOT, Kategoria.WALKA, Material.TRIPWIRE_HOOK, "TriggerBot: gracz celuje, a program sam klika");
        opis(CheckType.CRITICALS, Kategoria.WALKA, Material.GOLDEN_SWORD, "Krytyki bez skakania");
        opis(CheckType.AUTOTOTEM, Kategoria.WALKA, Material.TOTEM_OF_UNDYING, "Sam wklada totem do drugiej reki");
        opis(CheckType.AUTOARMOR, Kategoria.WALKA, Material.DIAMOND_CHESTPLATE, "Sam zaklada zbroje");

        opis(CheckType.FLY, Kategoria.RUCH, Material.FEATHER, "Lata, wisi w powietrzu albo opada za wolno");
        opis(CheckType.AIRWALK, Kategoria.RUCH, Material.WHITE_WOOL, "Chodzi po powietrzu na stalej wysokosci");
        opis(CheckType.SPEED, Kategoria.RUCH, Material.SUGAR, "Biega szybciej, niz pozwala gra");
        opis(CheckType.TIMER, Kategoria.RUCH, Material.CLOCK, "Przyspiesza cala swoja gre");
        opis(CheckType.HIGHJUMP, Kategoria.RUCH, Material.RABBIT_FOOT, "Skacze za wysoko");
        opis(CheckType.STEP, Kategoria.RUCH, Material.STONE_STAIRS, "Wchodzi na caly blok bez skoku");
        opis(CheckType.SPIDER, Kategoria.RUCH, Material.SPIDER_EYE, "Wspina sie po zwyklej scianie");
        opis(CheckType.PHASE, Kategoria.RUCH, Material.GLASS, "Przechodzi przez bloki");
        opis(CheckType.WATERWALK, Kategoria.RUCH, Material.LILY_PAD, "Jesus: chodzi po wodzie albo lawie");
        opis(CheckType.FASTCLIMB, Kategoria.RUCH, Material.LADDER, "Wchodzi po drabinie za szybko");
        opis(CheckType.NOFALL, Kategoria.RUCH, Material.HAY_BLOCK, "Nie dostaje obrazen od upadku");
        opis(CheckType.STRAFE, Kategoria.RUCH, Material.COMPASS, "Skreca w powietrzu, jakby stal na ziemi");
        opis(CheckType.INVMOVE, Kategoria.RUCH, Material.CHEST, "Biega z otwarta skrzynia");
        opis(CheckType.BLINK, Kategoria.RUCH, Material.ENDER_PEARL, "Znika na chwile i pojawia sie dalej");
        opis(CheckType.WEBBYPASS, Kategoria.RUCH, Material.STRING, "Szybki w pajeczynie");
        opis(CheckType.NOSLOW, Kategoria.RUCH, Material.GOLDEN_APPLE, "Biegnie, jedzac albo trzymajac tarcze czy luk");

        opis(CheckType.SCAFFOLD, Kategoria.BLOKI, Material.SCAFFOLDING, "Automatycznie buduje most pod nogami");
        opis(CheckType.AUTOTRAP, Kategoria.BLOKI, Material.OBSIDIAN, "Sam obudowuje gracza blokami");
        opis(CheckType.AUTOWEB, Kategoria.BLOKI, Material.COBWEB, "Sam zarzuca gracza pajeczynami");
        opis(CheckType.SELFTRAP, Kategoria.BLOKI, Material.CRYING_OBSIDIAN, "Sam obudowuje sie blokami");
        opis(CheckType.SPEEDMINE, Kategoria.BLOKI, Material.DIAMOND_PICKAXE, "Kopie szybciej, niz pozwala narzedzie");
        opis(CheckType.NUKER, Kategoria.BLOKI, Material.TNT, "Niszczy wiele blokow naraz");
        opis(CheckType.FASTPLACE, Kategoria.BLOKI, Material.DISPENSER, "Stawia bloki za szybko");
        opis(CheckType.AIRPLACE, Kategoria.BLOKI, Material.LIGHT_BLUE_STAINED_GLASS, "Stawia bloki w powietrzu");
        opis(CheckType.GHOSTHAND, Kategoria.BLOKI, Material.ENDER_CHEST, "Otwiera skrzynie przez sciane");
        opis(CheckType.CHESTSTEALER, Kategoria.BLOKI, Material.HOPPER, "Oproznia skrzynie za gracza: wszystko naraz albo szybciej niz czlowiek");
        opis(CheckType.FASTUSE, Kategoria.BLOKI, Material.HONEY_BOTTLE, "Je, pije albo rzuca butelkami za szybko");

        opis(CheckType.PACKETORDER, Kategoria.ZASADY, Material.REPEATER, "Bije i stawia po wyslaniu ruchu (aura post)");
        opis(CheckType.NOSWING, Kategoria.ZASADY, Material.ARMOR_STAND, "Uderza bez machniecia reka");
        opis(CheckType.SPRINT, Kategoria.ZASADY, Material.LEATHER_BOOTS, "Sprint do tylu, na boki albo na glodniaka");
        opis(CheckType.BOATFLY, Kategoria.ZASADY, Material.OAK_BOAT, "Lata lodka");
        opis(CheckType.BADPACKETS, Kategoria.ZASADY, Material.BARRIER, "Wysyla pakiety, ktorych gra nigdy nie wysyla");
        opis(CheckType.PACKETSPAM, Kategoria.ZASADY, Material.REDSTONE_TORCH, "Probuje zawiesic serwer albo zalewa go pakietami");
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
    private static final int S_POWROT = 49;

    private final Vexorac plugin;

    public GuiMenu(Vexorac plugin) {
        this.plugin = plugin;
    }

    private static final class Holder implements InventoryHolder {
        final Kategoria kat;          // null = strona glowna
        final CheckType[] sloty = new CheckType[ROZMIAR];
        Inventory inv;
        boolean potwierdzOff;

        Holder(Kategoria kat) { this.kat = kat; }

        @Override
        public Inventory getInventory() { return this.inv; }
    }

    private static boolean mozeZmieniac(Player p) {
        return p.hasPermission("vexorac.admin") || p.hasPermission("vexorac.command.reload");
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
            h.inv.setItem(i, brzeg ? ramka : (h.kat == null ? tlo : null));
        }
        java.util.Arrays.fill(h.sloty, null);
        if (h.kat == null) this.rysujGlowna(h, p); else this.rysujKategorie(h, p);
    }

    private void rysujGlowna(Holder h, Player p) {
        Inventory inv = h.inv;
        CheckType[] checki = this.plugin.panelChecki();
        int on = 0;
        for (CheckType t : checki) if (this.plugin.panelAktywny(t)) ++on;
        KonfigAC k = this.plugin.konfigAC();
        inv.setItem(S_INFO, item(Material.NETHER_STAR, "<gradient:#ff5f6d:#ffc371><bold>" + esc(this.nazwaAC()), List.of(
                "<gray>Wersja: <white>" + this.plugin.getPluginMeta().getVersion(),
                "<gray>Wlaczone checki: <white>" + on + "</white>/" + checki.length,
                "<gray>TPS serwera: <white>" + String.format(Locale.US, "%.1f", Math.min(20.0, Bukkit.getTPS()[0])),
                "",
                "<gray>Ban po <white>" + k.progBan + "</white> wykryciach, na <white>" + dni(k.dniBana),
                "<gray>Zamrozenie cheatera: " + (k.zamrozenieWlaczone ? "<green>tak</green> <gray>(od " + k.zamrozenieOdVl + " wykrycia)" : "<red>nie")), true));
        inv.setItem(S_WALKA, this.kafelek(Kategoria.WALKA));
        inv.setItem(S_RUCH, this.kafelek(Kategoria.RUCH));
        inv.setItem(S_BLOKI, this.kafelek(Kategoria.BLOKI));
        inv.setItem(S_ZASADY, this.kafelek(Kategoria.ZASADY));

        inv.setItem(S_ON, item(Material.LIME_DYE, "<green><bold>Wlacz wszystkie", List.of("<gray>Wlacza kazdy check w panelu"), false));
        inv.setItem(S_OFF, h.potwierdzOff
                ? item(Material.REDSTONE_BLOCK, "<red><bold>Na pewno?", List.of("<gray>Kliknij jeszcze raz, a antycheat", "<gray>przestanie pilnowac graczy"), true)
                : item(Material.RED_DYE, "<red><bold>Wylacz wszystkie", List.of("<gray>Wylacza kazdy check w panelu"), false));
        boolean nauka = ViolationManager.trybNauki;
        inv.setItem(S_NAUKA, item(nauka ? Material.WRITABLE_BOOK : Material.BOOK, "<yellow><bold>Tryb nauki", List.of(
                nauka ? "<green>● WLACZONY</green> <gray>- nikt nie dostaje bana" : "<red>● WYLACZONY",
                "<gray>Antycheat tylko patrzy i pokazuje alerty.",
                "",
                "<yellow>Kliknij, aby przelaczyc"), nauka));
        inv.setItem(S_RELOAD, item(Material.SUNFLOWER, "<gold><bold>Przeladuj ustawienia", List.of(
                "<gray>Wczytuje mozg.yml, checki.yml", "<gray>i anticheat.yml bez restartu serwera"), false));
        boolean alerty = !this.plugin.violations().alertsDisabled.contains(p.getUniqueId());
        inv.setItem(S_ALERTY, item(Material.BELL, "<aqua><bold>Twoje alerty", List.of(
                alerty ? "<green>● WLACZONE" : "<red>● WYLACZONE", "<gray>Dotyczy tylko Ciebie", "", "<yellow>Kliknij, aby przelaczyc"), alerty));
        inv.setItem(S_BOSSBAR, item(Material.PAINTING, "<aqua><bold>Twoj BossBar", List.of(
                "<gray>Pasek z ostatnimi wykryciami,", "<gray>dotyczy tylko Ciebie", "", "<yellow>Kliknij, aby pokazac/ukryc"), false));
        inv.setItem(S_BANY, item(Material.PLAYER_HEAD, "<red><bold>Zbanowani gracze", List.of(
                "<gray>Kto, za co i kiedy.", "<gray>Tam tez odbanujesz niewinnego.", "", "<yellow>Kliknij, aby otworzyc"), false));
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
        lore.add("<gray>Wlaczone: " + (on == ile ? "<green>" : (on == 0 ? "<red>" : "<yellow>")) + on + "/" + ile + "  " + pasek(on, ile));
        if (off.length() > 0) lore.add("<gray>Wylaczone: <red>" + skroc(off.toString(), 60));
        lore.add("");
        lore.add("<yellow>Kliknij, aby otworzyc");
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
        h.inv.setItem(S_POWROT, item(Material.ARROW, "<white><bold>Powrot", List.of("<gray>Do strony glownej"), false));
    }

    private ItemStack kafelek(CheckType t, Kategoria kat) {
        KonfigAC k = this.plugin.konfigAC();
        Opis o = opisOf(t);
        boolean on = this.plugin.panelAktywny(t), ban = k.banujeFor(t);
        List<String> lore = new ArrayList<String>();
        lore.add(on ? "<green>● WLACZONY" : "<red>● WYLACZONY");
        lore.add("<gray>" + o.tekst());
        String prog = this.prog(t, k);
        if (prog != null) lore.add("<gray>Granica: <white>" + prog);
        lore.add(ban ? "<gray>Ban: <red>po " + k.progFor(t) + " wykryciach</red>, na <white>" + dni(k.dniFor(t))
                : "<gray>Ban: <yellow>nie, tylko blokada i alert");
        lore.add("");
        lore.add("<yellow>Lewy klik:</yellow> <gray>" + (on ? "wylacz check" : "wlacz check"));
        lore.add("<yellow>Prawy klik:</yellow> <gray>" + (ban ? "nie banuj za to" : "banuj za to"));
        return item(on ? o.ikona() : Material.GRAY_DYE, (on ? "<" + kat.kolor + ">" : "<gray>") + "<bold>" + t.display(), lore, on);
    }

    /** Najwazniejsza granica checka po ludzku (z pliku mozg.yml / checki.yml). */
    private String prog(CheckType t, KonfigAC k) {
        return switch (t) {
            case REACH -> l(k.reachMax) + " kratki";
            case FLY -> l(k.flyMaxWzniesienie) + " kratki w gore, " + l(k.flyCzasSek) + " s lotu = ban";
            case SPEED -> l(k.speedNadmiar) + " kratki ponad to, co pozwala gra";
            case TIMER -> "x" + l(k.timerDeny) + " cofa, x" + l(k.timerBan) + " liczy do bana";
            case NOSLOW -> l(k.noslowNadmiar) + " kratki ponad to, co pozwala gra";
            case STEP -> l(k.stepMax) + " kratki bez skoku";
            case PHASE -> k.phasePod + " ticki w bloku";
            case WATERWALK -> k.waterPod + " tickow na wodzie";
            case FASTCLIMB -> l(k.climbMax) + " kratki na tick";
            case NOFALL -> "upadek od " + l(k.nofallMin) + " kratek";
            case PACKETORDER -> "liczy od " + k.kolejnoscIle + ". razu w minucie";
            case NOSWING -> "liczy od " + k.machanieIle + ". razu w minucie";
            case BADPACKETS -> "liczy od " + k.badIle + ". razu w minucie";
            case SPRINT -> k.sprintTicki + " tickow zlego sprintu";
            case FASTUSE -> k.rzutyNaSekunde + " rzutow na sekunde";
            case BOATFLY -> k.lodkaTicki + " tickow w powietrzu";
            case SCAFFOLD -> k.scaffoldMin + " bloki w " + k.scaffoldOknoMs + " ms";
            default -> null;
        };
    }

    private static String l(double v) {
        String s = String.format(Locale.US, "%.2f", v);
        return s.endsWith("0") ? s.substring(0, s.length() - 1) : s;
    }

    private static String dni(int d) { return d <= 0 ? "zawsze" : (d == 1 ? "1 dzien" : d + " dni"); }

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
        if (h.kat == null) {
            this.klikGlowna(h, p, slot);
        } else if (slot == S_POWROT) {
            this.klik(p);
            this.otworz(p, null);
        } else if (h.sloty[slot] != null) {
            if (!this.wolno(p)) return;
            CheckType t = h.sloty[slot];
            if (e.isRightClick()) this.plugin.konfigAC().ustawBanowanie(t, !this.plugin.konfigAC().banujeFor(t));
            else if (e.isLeftClick()) this.plugin.setCheckAktywny(t, !this.plugin.panelAktywny(t));
            else return;
            this.klik(p);
            this.rysuj(h, p);
        }
    }

    private void klikGlowna(Holder h, Player p, int slot) {
        boolean pewny = h.potwierdzOff;
        h.potwierdzOff = false;
        switch (slot) {
            case S_WALKA -> { this.klik(p); this.otworz(p, Kategoria.WALKA); return; }
            case S_RUCH -> { this.klik(p); this.otworz(p, Kategoria.RUCH); return; }
            case S_BLOKI -> { this.klik(p); this.otworz(p, Kategoria.BLOKI); return; }
            case S_ZASADY -> { this.klik(p); this.otworz(p, Kategoria.ZASADY); return; }
            case S_ALERTY -> {
                UUID u = p.getUniqueId();
                if (!this.plugin.violations().alertsDisabled.remove(u)) this.plugin.violations().alertsDisabled.add(u);
            }
            case S_BOSSBAR -> this.plugin.bossBar().toggle(p, null);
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

    /** Przeladowanie z czytelna odpowiedzia (GUI i /ac reload). */
    void raportReload(org.bukkit.command.CommandSender s) {
        List<String> bledy = this.plugin.reload();
        String prefix = this.plugin.settings().prefix;
        if (bledy.isEmpty()) {
            s.sendMessage(Kolory.tekst(prefix + "<green>Ustawienia przeladowane."));
        } else {
            s.sendMessage(Kolory.tekst(prefix + "<red>Blad w pliku: <white>" + esc(String.join(", ", bledy))
                    + "</white>. Dzialaja poprzednie ustawienia, a dokladna linia z bledem jest w konsoli."));
        }
    }

    private boolean wolno(Player p) {
        if (mozeZmieniac(p)) return true;
        this.brakPraw(p);
        return false;
    }

    private void brakPraw(Player p) {
        p.sendMessage(Kolory.tekst(this.plugin.settings().prefix + "<red>Mozesz ogladac panel, ale nie masz uprawnien do zmian."));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 1.0f);
    }

    private void klik(Player p) { p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.3f); }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (this.plugin.aktywowany() || !p.hasPermission("vexorac.admin")) return;
        p.sendMessage(Kolory.tekst(
                "<red><bold>Vexorac: BRAK LICENCJI!</bold></red> <white>Plugin jest WYLACZONY - nikt nie jest sprawdzany."));
        p.sendMessage(Kolory.tekst(
                "<gray>Aktywuj: <white>/ac id</white> (pokaz ID serwera), wyslij je wlascicielowi, a potem <white>/ac acces <klucz>"));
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
