package pl.bellhub.ac;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import pl.bellhub.ac.util.Kolory;

/**
 * Lista zbanowanych (/ac list) z pliku historia.log: kto, za co i kiedy. Lewy klik pokazuje na czacie, co gracz
 * robil przed banem, a prawy (dwa razy, zeby nie odbanowac przypadkiem) zdejmuje bana i zeruje naruszenia.
 * Odbanowani znikaja z listy.
 */
public final class BanListaGui implements Listener {
    private static final Pattern LINIA = Pattern.compile("^\\[(.*?)\\]\\s+(\\S+)\\s+\\(([^)]*)\\)\\s+\\|\\s+(.*)$");
    private static final int NA_STRONE = 45, S_WSTECZ = 45, S_PANEL = 49, S_DALEJ = 53;

    private static final DateTimeFormatter CZAS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** koniec = null: ban na zawsze. */
    private record Ban(String nick, UUID uuid, String check, String powod, String kiedy, LocalDateTime koniec) {}

    private final Vexorac plugin;

    public BanListaGui(Vexorac plugin) {
        this.plugin = plugin;
    }

    private static final class Holder implements InventoryHolder {
        final List<Ban> bany;
        final int strona;
        int doOdbanowania = -1;
        Inventory inv;

        Holder(List<Ban> bany, int strona) {
            this.bany = bany;
            this.strona = strona;
        }

        @Override
        public Inventory getInventory() { return this.inv; }
    }

    /** Bany, ktore jeszcze trwaja: najnowsze pierwsze, kazdy gracz raz. Czyta cala historie, wiec tylko poza glownym watkiem. */
    private List<Ban> bany() {
        LocalDateTime teraz = LocalDateTime.now();
        List<String> linie = this.plugin.violations().liniaHistorii();
        List<Ban> wynik = new ArrayList<Ban>();
        Set<String> byli = new HashSet<String>();
        for (int i = linie.size() - 1; i >= 0; --i) {
            String linia = linie.get(i);
            boolean ban = linia.contains("| AUTOMATIC BAN"), odban = linia.endsWith("| ODBANOWANY");
            if (!ban && !odban) continue;
            Matcher m = LINIA.matcher(linia);
            if (!m.find() || !byli.add(m.group(2).toLowerCase(java.util.Locale.ROOT)) || odban) continue;
            String[] pola = m.group(4).split("\\s+\\|\\s+");
            UUID uuid = null;
            try { uuid = UUID.fromString(m.group(3)); } catch (IllegalArgumentException ignore) {}
            LocalDateTime koniec = this.koniec(m.group(1), pola[pola.length - 1]);
            if (koniec != null && koniec.isBefore(teraz)) continue;
            wynik.add(new Ban(m.group(2), uuid, pola[0], pola.length > 2 ? pola[2] : "", m.group(1), koniec));
        }
        return wynik;
    }

    /** Kiedy konczy sie ban z tej linii. Wpisy sprzed 1.7.124 nie maja liczby dni, wtedy liczy sie ta z ustawien. */
    private LocalDateTime koniec(String kiedy, String ostatniePole) {
        int dni = this.plugin.konfigAC().dniBana;
        try {
            if (ostatniePole.startsWith("Dni: ")) dni = Integer.parseInt(ostatniePole.substring(5).trim());
            return dni <= 0 ? null : LocalDateTime.parse(kiedy, CZAS).plusDays(dni);
        } catch (RuntimeException zlaLinia) { return null; }
    }

    /** Historia ma nawet kilkanascie MB, wiec czytamy ja w tle, a okno otwieramy, gdy jest gotowa. */
    private <T> void wTle(java.util.function.Supplier<T> czytaj, java.util.function.Consumer<T> potem) {
        Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
            T wynik = czytaj.get();
            if (this.plugin.isEnabled()) Bukkit.getScheduler().runTask(this.plugin, () -> potem.accept(wynik));
        });
    }

    public void otworz(Player p) { this.wczytaj(p, 0); }

    private void wczytaj(Player p, int strona) {
        this.wTle(this::bany, bany -> { if (p.isOnline()) this.otworz(p, bany, strona); });
    }

    private void otworz(Player p, List<Ban> bany, int strona) {
        int stron = Math.max(1, (bany.size() + NA_STRONE - 1) / NA_STRONE);
        Holder h = new Holder(bany, Math.max(0, Math.min(strona, stron - 1)));
        h.inv = Bukkit.createInventory(h, 54, Kolory.tekst("<gradient:#ff5f6d:#ffc371><bold>" + GuiMenu.esc(this.plugin.konfigAC().nazwaAC)
                + "</bold></gradient> <dark_gray>» zbanowani (" + bany.size() + ")"));
        this.rysuj(h, stron);
        p.openInventory(h.inv);
    }

    private void rysuj(Holder h, int stron) {
        ItemStack ramka = GuiMenu.item(Material.RED_STAINED_GLASS_PANE, " ", List.of(), false);
        for (int i = NA_STRONE; i < 54; ++i) h.inv.setItem(i, ramka);
        if (h.bany.isEmpty()) h.inv.setItem(22, GuiMenu.item(Material.LIME_DYE, "<green><bold>Nikt nie jest zbanowany", List.of("<gray>Tu pojawią się bany od antycheata"), false));
        for (int i = 0; i < NA_STRONE && h.strona * NA_STRONE + i < h.bany.size(); ++i) h.inv.setItem(i, this.glowa(h, i));
        if (h.strona > 0) h.inv.setItem(S_WSTECZ, GuiMenu.item(Material.ARROW, "<white><bold>Nowsze", List.of(), false));
        if (h.strona < stron - 1) h.inv.setItem(S_DALEJ, GuiMenu.item(Material.ARROW, "<white><bold>Starsze", List.of(), false));
        h.inv.setItem(S_PANEL, GuiMenu.item(Material.NETHER_STAR, "<white><bold>Panel", List.of("<gray>Wróć do panelu"), false));
    }

    private ItemStack glowa(Holder h, int slot) {
        Ban b = h.bany.get(h.strona * NA_STRONE + slot);
        boolean pewny = h.doOdbanowania == slot;
        List<String> lore = new ArrayList<String>();
        lore.add("<gray>Za: <red>" + GuiMenu.esc(b.check()));
        if (!b.powod().isBlank()) lore.add("<gray>Co robił: <white>" + GuiMenu.esc(b.powod().length() > 60 ? b.powod().substring(0, 57) + "..." : b.powod()));
        lore.add("<gray>Kiedy: <white>" + b.kiedy());
        lore.add("<gray>Do kiedy: <white>" + (b.koniec() == null ? "na zawsze" : b.koniec().format(CZAS)));
        lore.add("");
        lore.add("<yellow>Lewy klik:</yellow> <gray>pokaż historię na czacie");
        lore.add(pewny ? "<red><bold>Na pewno? Kliknij prawym jeszcze raz" : "<yellow>Prawy klik:</yellow> <gray>odbanuj");
        ItemStack it = GuiMenu.item(Material.PLAYER_HEAD, (pewny ? "<red>" : "<white>") + "<bold>" + b.nick(), lore, pewny);
        // z UUID, bo szukanie po samym nicku potrafi zatrzymac serwer na zapytanie do Mojanga
        if (b.uuid() != null && it.getItemMeta() instanceof SkullMeta meta) {
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(b.uuid()));
            it.setItemMeta(meta);
        }
        return it;
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (!(top.getHolder(false) instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player admin)) return;
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= 54) return;
        if (slot == S_PANEL) { this.plugin.gui().otworz(admin); return; }
        if (slot == S_WSTECZ && h.strona > 0) { this.otworz(admin, h.bany, h.strona - 1); return; }
        if (slot == S_DALEJ && (h.strona + 1) * NA_STRONE < h.bany.size()) { this.otworz(admin, h.bany, h.strona + 1); return; }
        int i = h.strona * NA_STRONE + slot;
        if (slot >= NA_STRONE || i >= h.bany.size()) return;
        Ban b = h.bany.get(i);
        if (e.isLeftClick()) {
            this.pokazHistorie(admin, b.nick());
        } else if (e.isRightClick()) {
            int poprzedni = h.doOdbanowania;
            if (poprzedni != slot) {
                h.doOdbanowania = slot;
                if (poprzedni >= 0) h.inv.setItem(poprzedni, this.glowa(h, poprzedni));
                h.inv.setItem(slot, this.glowa(h, slot));
                return;
            }
            this.plugin.violations().odbanuj(b.nick(), b.uuid());
            admin.sendMessage(Kolory.tekst(this.plugin.settings().prefix + "<green>Odbanowano <white>" + b.nick()
                    + "</white>. Licznik wykryć tego gracza zaczyna od zera."));
            this.wczytaj(admin, h.strona);
        }
    }

    /** Ostatnie wykrycia gracza na czacie - zeby zobaczyc, czy ban byl sluszny. */
    void pokazHistorie(org.bukkit.command.CommandSender komu, String nick) {
        this.wTle(() -> this.plugin.violations().historiaGracza(nick, 400), linie -> this.pokazHistorie(komu, nick, linie));
    }

    private void pokazHistorie(org.bukkit.command.CommandSender komu, String nick, List<String> linie) {
        String prefix = this.plugin.settings().prefix;
        if (linie.isEmpty()) {
            GuiMenu.powiedz(komu, prefix + "<gray>Antycheat nic nie ma na gracza <white>" + GuiMenu.esc(nick));
            return;
        }
        Map<String, Integer> ile = new HashMap<String, Integer>();
        List<String> ostatnie = new ArrayList<String>();
        for (String l : linie) {
            Matcher m = LINIA.matcher(l);
            if (!m.find()) continue;
            String[] pola = m.group(4).split("\\s+\\|\\s+");
            if (pola.length < 3) {
                ostatnie.add("<dark_gray>" + m.group(1) + " <green>" + GuiMenu.esc(pola[0].toLowerCase(java.util.Locale.ROOT)));
                continue;
            }
            ile.merge(pola[0], 1, Integer::sum);
            ostatnie.add("<dark_gray>" + m.group(1) + " <red>" + GuiMenu.esc(pola[0]) + (pola[1].equals("AUTOMATIC BAN") ? " <dark_red><bold>BAN</bold></dark_red>" : "")
                    + " <gray>" + GuiMenu.esc(pola[2]));
        }
        StringBuilder suma = new StringBuilder();
        ile.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(6)
                .forEach(x -> suma.append(suma.length() == 0 ? "" : ", ").append(GuiMenu.esc(x.getKey())).append(" x").append(x.getValue()));
        GuiMenu.powiedz(komu, prefix + "<white><bold>" + GuiMenu.esc(nick) + "</bold></white> <gray>- " + suma);
        for (String s : ostatnie.subList(Math.max(0, ostatnie.size() - 10), ostatnie.size())) GuiMenu.powiedz(komu, s);
    }
}
