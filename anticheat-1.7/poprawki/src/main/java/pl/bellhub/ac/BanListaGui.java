package pl.bellhub.ac;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import pl.bellhub.ac.util.Kolory;

/**
 * GUI listy zbanowanych graczy (/ac list). Czyta plik historia.log (wpisy AUTOMATIC BAN):
 * pokazuje KTO, ZA CO i KIEDY. Klik w gracza = odbanowanie (komenda unban z configu) +
 * wyczyszczenie licznikow naruszen. Trzyma dane w wlasnym InventoryHolder, wiec klik jest
 * bezpieczny (dziala tylko w tym GUI).
 */
public final class BanListaGui implements Listener {
    private final BellHubAC plugin;
    // wpis bana: [0]=nick, [1]=uuid (moze byc ""), [2]=za co (check), [3]=kiedy
    private static final Pattern LINIA = Pattern.compile(
            "^\\[(.*?)\\]\\s+(\\S+)\\s+\\(([^)]*)\\)\\s+\\|\\s+(.*?)\\s+\\|\\s+AUTOMATIC BAN");

    public BanListaGui(BellHubAC plugin) {
        this.plugin = plugin;
    }

    static final class Holder implements InventoryHolder {
        final List<String[]> wpisy = new ArrayList<String[]>();
        private Inventory inv;
        public Inventory getInventory() { return this.inv; }
        void set(Inventory i) { this.inv = i; }
    }

    /** Wczytaj ostatnie bany z historia.log (najnowsze pierwsze), max 45. */
    private List<String[]> wczytajBany() {
        List<String[]> wynik = new ArrayList<String[]>();
        try {
            Path f = this.plugin.getDataFolder().toPath().resolve("historia.log");
            if (!Files.exists(f)) return wynik;
            List<String> linie = Files.readAllLines(f, StandardCharsets.UTF_8);
            Collections.reverse(linie);
            for (String l : linie) {
                Matcher m = LINIA.matcher(l);
                if (m.find()) {
                    wynik.add(new String[]{ m.group(2), m.group(3), m.group(4), m.group(1) });
                    if (wynik.size() >= 45) break;
                }
            }
        } catch (Exception ignore) {}
        return wynik;
    }

    public void otworz(Player p) {
        Holder h = new Holder();
        h.wpisy.addAll(this.wczytajBany());
        String nazwa = this.plugin.konfigAC() != null ? this.plugin.konfigAC().nazwaAC : "Vexorac";
        int rozmiar = Math.max(9, Math.min(54, ((h.wpisy.size() + 8) / 9) * 9));
        if (h.wpisy.isEmpty()) rozmiar = 9;
        Inventory inv = Bukkit.createInventory(h, rozmiar,
                Kolory.tekst("<red>" + nazwa + " - zbanowani"));
        h.set(inv);
        if (h.wpisy.isEmpty()) {
            inv.setItem(4, prosty(Material.PAPER, "<gray>Brak zbanowanych graczy", null, null));
        } else {
            for (int i = 0; i < h.wpisy.size() && i < 45; i++) {
                String[] w = h.wpisy.get(i);
                List<String> lore = new ArrayList<String>();
                lore.add("<gray>Za: <red>" + w[2]);
                lore.add("<gray>Kiedy: <white>" + w[3]);
                lore.add("");
                lore.add("<yellow>Kliknij, aby odbanowac");
                inv.setItem(i, prosty(Material.PLAYER_HEAD, "<white>" + w[0], lore, w[0]));
            }
        }
        p.openInventory(inv);
    }

    private ItemStack prosty(Material mat, String nazwa, List<String> lore, String glowaGracza) {
        ItemStack is = new ItemStack(mat);
        ItemMeta meta = is.getItemMeta();
        if (meta != null) {
            meta.displayName(Kolory.tekst(nazwa));
            if (lore != null) {
                List<net.kyori.adventure.text.Component> l = new ArrayList<net.kyori.adventure.text.Component>();
                for (String s : lore) l.add(Kolory.tekst(s));
                meta.lore(l);
            }
            if (glowaGracza != null && meta instanceof org.bukkit.inventory.meta.SkullMeta) {
                try {
                    ((org.bukkit.inventory.meta.SkullMeta) meta)
                            .setOwningPlayer(Bukkit.getOfflinePlayer(glowaGracza));
                } catch (Exception ignore) {}
            }
            is.setItemMeta(meta);
        }
        return is;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player)) return;
        Player admin = (Player) e.getWhoClicked();
        Holder h = (Holder) e.getInventory().getHolder();
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= h.wpisy.size()) return;
        String[] w = h.wpisy.get(slot);
        String nick = w[0];
        UUID uuid = null;
        try { if (w[1] != null && !w[1].isEmpty()) uuid = UUID.fromString(w[1]); } catch (Exception ignore) {}
        this.plugin.violations().odbanuj(nick, uuid);
        admin.sendMessage(Kolory.tekst(this.plugin.settings().prefix + "<green>Odbanowano <white>" + nick
                + "</white> i wyczyszczono liczniki."));
        this.otworz(admin); // odswiez liste
    }
}
