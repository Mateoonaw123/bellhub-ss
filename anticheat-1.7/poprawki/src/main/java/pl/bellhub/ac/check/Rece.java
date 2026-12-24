package pl.bellhub.ac.check;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Input;
import org.bukkit.Material;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import pl.bellhub.ac.Vexorac;

/**
 * Ekwipunek robiony przez program: AutoTotem i AutoArmor (oraz podmiana przedmiotu na ulamek sekundy).
 *
 * Zeby czlowiek mogl cos przelozyc, musi OTWORZYC ekwipunek, a wtedy gra puszcza mu klawisze chodzenia i sprint
 * jeszcze w tym samym ticku. Cheat klika bez otwierania, wiec dalej biegnie. Do tego robi kilka klikniec w jednej
 * chwili. Zadnej z tych rzeczy nie da sie zrobic recznie, wiec przelozenie blokujemy od pierwszego razu.
 */
public final class Rece implements Listener {
    private static final class Stan {
        long pop;                       // kiedy pekl totem
        long swapOst;                   // ostatnia zamiana rak (F)
        boolean swapPrzedPop;
        long podejrzany;                // ostatnie "miekkie" podejrzenie
        long wBieguOst;                 // ostatnie klikniecie w ekwipunku bez zatrzymania sie
        long szybkoOst, totemStopDo;
        int szybkieTotemy;              // ile razy pod rzad mial nowy totem prawie natychmiast
    }

    private final Vexorac plugin;
    private final Zaufanie zaufanie;
    private final Map<UUID, Stan> stany = new HashMap<UUID, Stan>();
    final Skrzynie skrzynie;

    public Rece(Vexorac plugin, Zaufanie zaufanie) {
        this.plugin = plugin;
        this.zaufanie = zaufanie;
        this.skrzynie = new Skrzynie(plugin);
    }

    private Stan stan(Player p) { return this.stany.computeIfAbsent(p.getUniqueId(), k -> new Stan()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) { this.zapomnij(e.getPlayer().getUniqueId()); }

    void zapomnij(UUID id) { this.stany.remove(id); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTotem(EntityResurrectEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Stan s = this.stan(p);
        s.pop = System.currentTimeMillis();
        s.swapPrzedPop = s.pop - s.swapOst < 700L;
    }

    // ==================================================================================
    //  KLIKNIECIA W EKWIPUNKU
    // ==================================================================================

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onKlik(InventoryClickEvent e) {
        HumanEntity kto = e.getWhoClicked();
        if (!(kto instanceof Player p)) return;
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        final int slot = e.getRawSlot();
        Pakiety.Akcja a = str == null ? null : str.wez(Pakiety.Typ.KLIK, q -> q.slot == slot);
        if (Bloki.pomijaj(p)) return;
        if (this.plugin.panelAktywny(CheckType.CHESTSTEALER)) {
            String zle = this.skrzynie.ocen(e, p, str, a);
            if (zle != null && !this.test(p, CheckType.CHESTSTEALER, zle)) {
                e.setCancelled(true);
                if (this.skrzynie.cicho(p, zle)) return;
                this.odswiez(p);
                this.zglos(p, CheckType.CHESTSTEALER, zle);
                return;
            }
        }
        CheckType typ = co(e, p);
        if (this.plugin.panelAktywny(CheckType.INVMOVE) && this.plugin.ruch().klikaWBiegu(p, str, a) && this.zaufanie.zle("klik-w-biegu", p.getUniqueId())) {
            Stan q = this.stan(p);
            long teraz = System.currentTimeMillis();
            boolean powtorka = teraz - q.wBieguOst < 30000L;
            CheckType jako = typ != null && this.plugin.panelAktywny(typ) ? typ : CheckType.INVMOVE;
            String zle = (powtorka ? "" : "?") + "klika w ekwipunku i jednocześnie biegnie";
            if (!this.test(p, jako, zle)) {
                q.wBieguOst = teraz;
                e.setCancelled(true);
                this.odswiez(p);
                this.zglos(p, jako, zle);
                return;
            }
        }
        if (typ == null || !this.plugin.panelAktywny(typ)) return;
        Stan s = this.stan(p);
        String zle = this.ocen(p, s, str, a, typ, e.getView().getTopInventory().getType() == InventoryType.CRAFTING);
        if (zle == null || this.test(p, typ, zle)) return;
        e.setCancelled(true);
        this.odswiez(p);
        this.zglos(p, typ, zle);
    }

    /** Czy to klikniecie wklada totem do drugiej reki albo zaklada zbroje (null = zwykle przekladanie). */
    private static CheckType co(InventoryClickEvent e, Player p) {
        boolean wlasny = e.getView().getTopInventory().getType() == InventoryType.CRAFTING;
        ClickType c = e.getClick();
        ItemStack tu = e.getCurrentItem(), kursor = e.getCursor();
        if (c == ClickType.SWAP_OFFHAND) return totem(tu) ? CheckType.AUTOTOTEM : null;
        if (!wlasny) return null;
        ItemStack wklada = c == ClickType.NUMBER_KEY && e.getHotbarButton() >= 0 ? p.getInventory().getItem(e.getHotbarButton()) : kursor;
        if (e.getRawSlot() == 45) return totem(wklada) ? CheckType.AUTOTOTEM : null;
        if (e.getRawSlot() >= 5 && e.getRawSlot() <= 8) return zbroja(wklada) != null ? CheckType.AUTOARMOR : null;
        if (c.isShiftClick() && tu != null) {
            EquipmentSlot z = zbroja(tu);
            if (z != null && pusto(p.getInventory().getItem(z))) return CheckType.AUTOARMOR;
        }
        return null;
    }

    private static boolean totem(ItemStack i) { return i != null && i.getType() == Material.TOTEM_OF_UNDYING; }

    private static boolean pusto(ItemStack i) { return i == null || i.getType().isAir(); }

    private static EquipmentSlot zbroja(ItemStack i) {
        if (i == null) return null;
        String n = i.getType().name();
        if (n.endsWith("_HELMET")) return EquipmentSlot.HEAD;
        if (n.endsWith("_CHESTPLATE") || n.equals("ELYTRA")) return EquipmentSlot.CHEST;
        if (n.endsWith("_LEGGINGS")) return EquipmentSlot.LEGS;
        return n.endsWith("_BOOTS") ? EquipmentSlot.FEET : null;
    }

    private String ocen(Player p, Stan s, Pakiety.Strumien str, Pakiety.Akcja a, CheckType typ, boolean wlasny) {
        String rzecz = typ == CheckType.AUTOTOTEM ? "totem" : "zbroję";
        UUID id = p.getUniqueId();
        if (wlasny) {
            // otwarty ekwipunek puszcza klawisze i konczy sprint w tym samym ticku
            boolean bieg = p.isSprinting() && !p.isInWater() && !p.isGliding() && !p.isSwimming() && !p.isRiptiding();
            boolean klawisze = str != null && !str.stary && klawisze(p);
            if ((bieg || klawisze || this.plugin.ruch().rownyBieg(p)) && this.zaufanie.zle("ekwipunek-w-biegu", id)) {
                return "przekłada " + rzecz + " w biegu, bez otwierania ekwipunku";
            }
            if (!bieg && !klawisze) this.zaufanie.dobrze("ekwipunek-w-biegu", id);
        }
        long now = System.currentTimeMillis();
        if (a != null) {
            Pakiety.Klatka k = a.klatka;
            boolean plynnie = a.ms - k.ms <= 90L && str.lagMs(now) < 150L;      // zawieszony klient oddaje klikniecia naraz
            if (k.slotWrocil) return "podmienia " + rzecz + " w ułamku sekundy";
            if (k.koniec && plynnie && k.klikiRozne >= (typ == CheckType.AUTOTOTEM ? this.plugin.konfigAC().totemKliki : this.plugin.konfigAC().zbrojaKliki)) {
                return "przekłada " + rzecz + " " + k.kliki + " kliknięciami naraz";
            }
            // starszy klient: "jedna chwila" to paczka pakietow, ktora moglo zlozyc lacze, wiec liczymy dopiero powtorke
            if (!k.koniec && plynnie && typ == CheckType.AUTOTOTEM && k.klikiRozne >= this.plugin.konfigAC().totemKliki) {
                boolean powtorka = now - s.podejrzany < 60000L;
                s.podejrzany = now;
                return (powtorka ? "" : "?") + "przekłada totem kilkoma kliknięciami naraz";
            }
            // Dwa rozne sloty i zamkniecie okna w jednej paczce: reka musialaby kliknac, przejechac myszka, kliknac i nacisnac E w kilka milisekund
            if (!k.koniec && plynnie && wlasny && k.klikiRozne >= 2 && k.zamkniecia > 0) {
                boolean powtorka = now - s.podejrzany < 60000L;
                s.podejrzany = now;
                return (powtorka ? "" : "?") + "przekłada " + rzecz + " szybciej, niż da się otworzyć ekwipunek";
            }
            // dwa slady, ktore osobno zdarzaja sie bardzo szybkim graczom: klik i zamkniecie naraz, celowanie tuz przed klikiem
            int slady = (k.zamkniecia > 0 ? 1 : 0) + (k.poprzedniaWalka ? 1 : 0) + (k.klikiRozne >= 2 ? 1 : 0);
            if (k.koniec && plynnie && wlasny && slady >= 2) {
                boolean powtorka = now - s.podejrzany < 60000L;
                s.podejrzany = now;
                return (powtorka ? "" : "?") + "przekłada " + rzecz + " szybciej, niż da się otworzyć ekwipunek";
            }
        }
        return typ == CheckType.AUTOTOTEM ? this.poPeknieciu(p, s, a == null ? now : a.ms) : null;
    }

    /** Nowy totem w rece szybciej, niz czlowiek zdazylby w ogole zobaczyc, ze poprzedni pekl. */
    private String poPeknieciu(Player p, Stan s, long now) {
        if (now < s.totemStopDo) return "?próbuje włożyć totem, choć ma to na chwilę zabrane";      // program ponawia probe co tick
        if (s.pop == 0L) return null;
        long po = now - s.pop;
        int ping = this.plugin.pingNajmniejszy(p);
        s.pop = 0L;
        int prog = ping + this.plugin.konfigAC().totemReakcja;
        // raz ktos moze akurat nacisnac F w chwili pekniecia, ale trzy razy pod rzad tuz po nim zdazy tylko program
        s.szybkieTotemy = !s.swapPrzedPop && ping <= 200 && po < prog + 60 ? s.szybkieTotemy + 1 : 0;
        if (s.swapPrzedPop || ping > 200 || po >= prog && s.szybkieTotemy < 3) return null;
        boolean powtorka = now - s.szybkoOst < 300000L;
        s.szybkoOst = now;
        s.totemStopDo = now + (powtorka ? 1000L : 300L);
        return (powtorka ? "" : "?") + "wkłada nowy totem już " + po + " ms po pęknięciu starego";
    }

    private static boolean klawisze(Player p) {
        try {
            Input i = p.getCurrentInput();
            return i.isForward() || i.isBackward() || i.isLeft() || i.isRight() || i.isJump();
        } catch (Throwable stareApi) {
            return false;
        }
    }

    // ==================================================================================
    //  TOTEM KLAWISZEM F I PODMIANA PRZEDMIOTU NA CHWILE
    // ==================================================================================

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        Pakiety.Akcja a = str == null ? null : str.wez(Pakiety.Typ.SWAP);
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        boolean totem = totem(e.getOffHandItem());
        String zle = null;
        if (totem && !Bloki.pomijaj(p) && this.plugin.panelAktywny(CheckType.AUTOTOTEM)) {
            if (a != null && a.klatka.slotWrocil) zle = "podmienia totem w ułamku sekundy";
            else zle = this.poPeknieciu(p, s, a == null ? now : a.ms);
        }
        s.swapOst = now;
        if (zle == null || this.test(p, CheckType.AUTOTOTEM, zle)) return;
        e.setCancelled(true);
        this.odswiez(p);
        this.zglos(p, CheckType.AUTOTOTEM, zle);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUzycie(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR || e.getHand() == EquipmentSlot.OFF_HAND) return;
        Player p = e.getPlayer();
        Pakiety.Strumien str = this.plugin.pakiety().strumien(p);
        Pakiety.Akcja a = str == null ? null : str.wez(Pakiety.Typ.UZYCIE);
        if (a == null || !a.klatka.slotWrocil || Bloki.pomijaj(p)) return;
        boolean zbroja = zbroja(e.getItem()) != null;
        CheckType typ = zbroja ? CheckType.AUTOARMOR : CheckType.FASTUSE;
        if (!this.plugin.panelAktywny(typ)) return;
        String zle = zbroja ? "zakłada zbroję w ułamku sekundy" : "używa przedmiotu, którego nie trzyma w ręce";
        if (this.test(p, typ, zle)) return;
        e.setUseItemInHand(Event.Result.DENY);
        e.setCancelled(true);
        this.odswiez(p);
        this.zglos(p, typ, zle);
    }

    // ==================================================================================

    private void odswiez(Player p) {
        this.plugin.getServer().getScheduler().runTask(this.plugin, () -> { if (p.isOnline()) p.updateInventory(); });
    }

    private boolean test(Player p, CheckType t, String pw) {
        if (!this.plugin.kalibracja().testuje(p)) return false;
        this.plugin.debug(p, "<aqua>[test]</aqua> " + t.nazwaAlert() + ": " + pw);
        return true;
    }

    private void zglos(Player p, CheckType t, String pw) {
        if (pw.startsWith("?")) this.plugin.violations().blokada(p, this.plugin.data(p), t, pw.substring(1));
        else this.plugin.violations().alertRuchBan(p, this.plugin.data(p), t, pw);
    }
}
