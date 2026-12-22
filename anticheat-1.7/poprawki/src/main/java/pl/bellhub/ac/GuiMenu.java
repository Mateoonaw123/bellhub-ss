package pl.bellhub.ac;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
import org.bukkit.inventory.meta.SkullMeta;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.ViolationManager;
import pl.bellhub.ac.check.CheckType;

/**
 * Jedno GUI do sterowania antycheatem (zamiast komend). Otwierane przez /bellhubac gui.
 * Strona glowna: wlacz/wylacz kazdy check + przyciski (wszystko on/off, tryb nauki, reload,
 * alerty, bossbar, gracze). Strona graczy: debug/nagrywanie i zerowanie punktow per gracz.
 */
public class GuiMenu implements Listener {
    private final BellHubAC plugin;

    // sloty przyciskow na stronie glownej
    private static final int SLOT_ALL_ON = 45;
    private static final int SLOT_ALL_OFF = 46;
    private static final int SLOT_NAUKA = 48;
    private static final int SLOT_RELOAD = 49;
    private static final int SLOT_ALERTY = 50;
    private static final int SLOT_BOSSBAR = 51;
    private static final int SLOT_GRACZE = 53;

    public GuiMenu(BellHubAC plugin) {
        this.plugin = plugin;
    }

    private static final class Holder implements InventoryHolder {
        String strona;
        Inventory inv;
        public Inventory getInventory() { return this.inv; }
    }

    private int slotChecka(int i) {
        return 10 + (i / 7) * 9 + (i % 7);
    }

    public void otworz(Player p) {
        Holder h = new Holder();
        h.strona = "main";
        Inventory inv = Bukkit.createInventory((InventoryHolder)h, 54, Component.text("BellHubAC - panel"));
        h.inv = inv;
        this.wypelnijMain(inv);
        p.openInventory(inv);
    }

    private void otworzGraczy(Player p) {
        Holder h = new Holder();
        h.strona = "players";
        Inventory inv = Bukkit.createInventory((InventoryHolder)h, 54, Component.text("BellHubAC - gracze"));
        h.inv = inv;
        this.wypelnijGraczy(inv);
        p.openInventory(inv);
    }

    private void wypelnijMain(Inventory inv) {
        inv.clear();
        CheckType[] checki = this.plugin.panelChecki();
        for (int i = 0; i < checki.length; ++i) {
            CheckType ct = checki[i];
            boolean on = this.plugin.panelAktywny(ct);
            ItemStack it = this.item(on ? Material.LIME_WOOL : Material.RED_WOOL,
                    (on ? "<green>" : "<red>") + ct.display(),
                    List.of(on ? "<green>WLACZONY (serwer wykrywa)" : "<red>WYLACZONY (pomijany)",
                            "<gray>Kliknij, aby " + (on ? "wylaczyc" : "wlaczyc")));
            inv.setItem(this.slotChecka(i), it);
        }
        inv.setItem(SLOT_ALL_ON, this.item(Material.EMERALD_BLOCK, "<green>Wlacz wszystkie",
                List.of("<gray>Wszystkie checki ON")));
        inv.setItem(SLOT_ALL_OFF, this.item(Material.REDSTONE_BLOCK, "<red>Wylacz wszystkie",
                List.of("<gray>Wszystkie checki OFF")));
        inv.setItem(SLOT_NAUKA, this.item(ViolationManager.trybNauki ? Material.WRITABLE_BOOK : Material.BOOK,
                (ViolationManager.trybNauki ? "<green>" : "<gray>") + "Tryb nauki",
                List.of(ViolationManager.trybNauki ? "<green>WLACZONY - nikt nie dostaje bana," : "<gray>WYLACZONY",
                        "<gray>antycheat uczy sie poprawnego ruchu.", "<gray>Kliknij, aby przelaczyc")));
        inv.setItem(SLOT_RELOAD, this.item(Material.SUNFLOWER, "<yellow>Przeladuj config",
                List.of("<gray>Kliknij, aby zrobic reload")));
        inv.setItem(SLOT_ALERTY, this.item(Material.BELL, "<gold>Alerty (dla Ciebie)",
                List.of("<gray>Kliknij, aby wlaczyc/wylaczyc", "<gray>pokazywanie alertow Tobie")));
        inv.setItem(SLOT_BOSSBAR, this.item(Material.PAINTING, "<aqua>BossBar (dla Ciebie)",
                List.of("<gray>Kliknij, aby pokazac/ukryc pasek")));
        inv.setItem(SLOT_GRACZE, this.item(Material.PLAYER_HEAD, "<white>Gracze (debug / reset)",
                List.of("<gray>Podglad wartosci ruchu i zerowanie punktow")));
    }

    private void wypelnijGraczy(Inventory inv) {
        inv.clear();
        int slot = 0;
        for (Player cel : Bukkit.getOnlinePlayers()) {
            if (slot >= 45) break;
            boolean dbg = this.plugin.debugPlayers().contains(cel.getUniqueId());
            PlayerData pd = this.plugin.data(cel);
            List<String> lore = new ArrayList<String>();
            lore.add("<gray>ping: <white>" + cel.getPing() + "ms");
            try { lore.add("<gray>CPS: <white>" + this.plugin.clicks().cps(pd)); } catch (Throwable t) {}
            lore.add(dbg ? "<green>DEBUG WLACZONY" : "<gray>debug wylaczony");
            lore.add("<yellow>LPM: wlacz/wylacz debug");
            lore.add("<yellow>PPM: wyzeruj punkty");
            ItemStack it = this.glowa(cel, (dbg ? "<green>" : "<white>") + cel.getName(), lore);
            inv.setItem(slot++, it);
        }
        inv.setItem(49, this.item(Material.ARROW, "<white>Powrot", List.of("<gray>Wroc do panelu")));
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        InventoryHolder h = top.getHolder();
        if (!(h instanceof Holder)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player)) return;
        Player p = (Player)e.getWhoClicked();
        if (e.getClickedInventory() == null || !e.getClickedInventory().equals(top)) return;
        Holder holder = (Holder)h;
        int slot = e.getRawSlot();
        if ("main".equals(holder.strona)) {
            this.klikMain(p, top, slot);
        } else if ("players".equals(holder.strona)) {
            this.klikGracze(p, top, slot, e.isRightClick());
        }
    }

    private void klikMain(Player p, Inventory inv, int slot) {
        CheckType[] checki = this.plugin.panelChecki();
        for (int i = 0; i < checki.length; ++i) {
            if (this.slotChecka(i) == slot) {
                boolean on = !this.plugin.panelAktywny(checki[i]);
                this.plugin.setCheckAktywny(checki[i], on);
                this.wypelnijMain(inv);
                return;
            }
        }
        switch (slot) {
            case SLOT_ALL_ON: this.plugin.setWszystkieAktywne(true); this.wypelnijMain(inv); break;
            case SLOT_ALL_OFF: this.plugin.setWszystkieAktywne(false); this.wypelnijMain(inv); break;
            case SLOT_NAUKA: ViolationManager.trybNauki = !ViolationManager.trybNauki; this.wypelnijMain(inv); break;
            case SLOT_RELOAD: this.plugin.reload(); p.sendMessage(Component.text("BellHubAC: config przeladowany.", NamedTextColor.GREEN)); break;
            case SLOT_ALERTY: {
                UUID u = p.getUniqueId();
                if (this.plugin.violations().alertsDisabled.remove(u)) {
                    p.sendMessage(Component.text("Alerty wlaczone.", NamedTextColor.GREEN));
                } else {
                    this.plugin.violations().alertsDisabled.add(u);
                    p.sendMessage(Component.text("Alerty wylaczone.", NamedTextColor.RED));
                }
                break;
            }
            case SLOT_BOSSBAR: this.plugin.bossBar().toggle(p, null); break;
            case SLOT_GRACZE: this.otworzGraczy(p); break;
        }
    }

    private void klikGracze(Player p, Inventory inv, int slot, boolean prawy) {
        if (slot == 49) { this.otworz(p); return; }
        List<Player> online = new ArrayList<Player>(Bukkit.getOnlinePlayers());
        if (slot < 0 || slot >= online.size() || slot >= 45) return;
        Player cel = online.get(slot);
        if (prawy) {
            PlayerData pd = this.plugin.data(cel);
            if (pd != null) pd.resetViolations();
            p.sendMessage(Component.text("Wyzerowano punkty gracza " + cel.getName() + ".", NamedTextColor.GREEN));
        } else {
            UUID u = cel.getUniqueId();
            if (this.plugin.debugPlayers().remove(u)) {
                p.sendMessage(Component.text("Debug gracza " + cel.getName() + " wylaczony.", NamedTextColor.RED));
            } else {
                this.plugin.debugPlayers().add(u);
                p.sendMessage(Component.text("Debug gracza " + cel.getName() + " wlaczony - w czacie widac wartosci ruchu.", NamedTextColor.GREEN));
            }
        }
        this.wypelnijGraczy(inv);
    }

    private ItemStack item(Material m, String nazwa, List<String> lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.displayName(pl.bellhub.ac.util.Kolory.tekst(nazwa).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            if (lore != null) {
                List<Component> l = new ArrayList<Component>();
                for (String s : lore) l.add(pl.bellhub.ac.util.Kolory.tekst(s).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
                meta.lore(l);
            }
            it.setItemMeta(meta);
        }
        return it;
    }

    private ItemStack glowa(Player cel, String nazwa, List<String> lore) {
        ItemStack it = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta meta = it.getItemMeta();
        if (meta instanceof SkullMeta) {
            try { ((SkullMeta)meta).setOwningPlayer(cel); } catch (Throwable t) {}
        }
        if (meta != null) {
            meta.displayName(pl.bellhub.ac.util.Kolory.tekst(nazwa).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            List<Component> l = new ArrayList<Component>();
            for (String s : lore) l.add(pl.bellhub.ac.util.Kolory.tekst(s).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            meta.lore(l);
            it.setItemMeta(meta);
        }
        return it;
    }
}
