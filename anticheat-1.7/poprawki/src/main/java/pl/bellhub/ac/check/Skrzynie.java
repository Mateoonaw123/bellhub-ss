package pl.bellhub.ac.check;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import pl.bellhub.ac.KonfigAC;
import pl.bellhub.ac.Vexorac;

/**
 * ChestStealer: program oproznia skrzynie za gracza. Czlowiek musi najechac myszka na kazdy przedmiot, wiec zabiera
 * najwyzej kilka na sekunde. Program bierze wszystkie w jednej chwili albo po kolei co ulamek sekundy, a pierwszy
 * juz w momencie, w ktorym skrzynia sie otwiera.
 */
final class Skrzynie implements Listener {
    private static final class Stan {
        long otwarto;                   // kiedy serwer otworzyl to okno (0 = pierwsze klikniecie juz bylo)
        long stopDo, alert;
        Pakiety.Klatka klatka;          // ostatnio oceniona chwila i jej wynik
        String ocena;
        long ostMs;                     // kiedy zabral z poprzedniego slotu
        int skoki;                      // ile razy w tej skrzyni zawrocil do dalekiego slotu szybciej, niz da sie zawrocic myszka
        int ruchX, ruchY;               // o ile slotow przesunal sie poprzednio
        int ostSlot = -1, kolej;        // kolej: ile slotow po kolei zabral od chwili otwarcia
        ItemStack ostSzybki;            // co i kiedy zabral ostatnio z shiftem (dwuklik z shiftem zabiera wszystkie takie same)
        long ostSzybkiMs;
        final ArrayDeque<Long> zabrane = new ArrayDeque<Long>(), odRazu = new ArrayDeque<Long>();
    }

    private final Vexorac plugin;
    private final Map<UUID, Stan> stany = new HashMap<UUID, Stan>();

    Skrzynie(Vexorac plugin) { this.plugin = plugin; }

    private Stan stan(Player p) { return this.stany.computeIfAbsent(p.getUniqueId(), k -> new Stan()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) { this.zapomnij(e.getPlayer().getUniqueId()); }

    void zapomnij(UUID id) { this.stany.remove(id); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOtwarcie(InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        Stan s = this.stan(p);
        s.otwarto = System.currentTimeMillis();
        s.stopDo = 0L;
        s.ostSlot = -1;
        s.skoki = s.skoki >= 2 ? 1 : 0;
        s.ruchX = s.ruchY = 0;
    }

    /** Co jest nie tak z zabraniem tego przedmiotu ("?" na poczatku = blokada bez naruszenia) albo null. */
    String ocen(InventoryClickEvent e, Player p, Pakiety.Strumien str, Pakiety.Akcja a) {
        InventoryView okno = e.getView();
        InventoryType typ = okno.getTopInventory().getType();
        int slot = e.getRawSlot(), ile = okno.getTopInventory().getSize();
        if (typ == InventoryType.CRAFTING || typ == InventoryType.CREATIVE || slot < 0 || slot >= ile || !zabiera(e.getClick())) return null;
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        if (now < s.stopDo) return "?próbuje brać dalej, choć skrzynia jest na chwilę zablokowana";
        ItemStack co = e.getCurrentItem();
        if (pusty(co)) return null;
        long lag = str == null ? -1L : str.lagMs(now);
        // w menu z pluginu ktos moze klikac bez przerwy ten sam przycisk na kolejnych stronach, wiec tam liczy sie tylko "naraz"
        boolean skrzynia = typ == InventoryType.ENDER_CHEST || okno.getTopInventory().getLocation() != null;
        int ping = str == null ? -1 : str.pingMin(now);
        boolean start = a != null && ping >= 0 && s.otwarto != 0L && a.ms - s.otwarto < ping + this.plugin.konfigAC().skrzyniaReakcja;
        String zle = a == null ? null : this.naraz(okno, ile, s, a.klatka, start, lag);
        boolean pierwszy = s.otwarto != 0L, poKolei = pierwszyPelny(okno, slot);
        if (zle == null && start && skrzynia && poKolei) zle = this.odRazu(s, now);
        s.otwarto = 0L;
        // od razu po otwarciu trzy pierwsze pelne sloty jeden po drugim: czlowiek nie zdazyl nawet zobaczyc, co tam lezy
        s.kolej = !poKolei || !skrzynia ? 0 : pierwszy ? start ? 1 : 0 : s.kolej > 0 ? s.kolej + 1 : 0;
        if (zle == null && s.kolej >= 3) zle = "opróżnia skrzynię slot po slocie od chwili otwarcia";
        if (zle != null) {
            s.stopDo = now + 1000L;
            this.zamknij(p);
            return zle;
        }
        boolean takieSame = e.isShiftClick() && s.ostSzybki != null && now - s.ostSzybkiMs < 1500L && s.ostSzybki.isSimilar(co);
        if (e.isShiftClick()) {
            s.ostSzybki = co.clone();
            s.ostSzybkiMs = now;
        }
        if (takieSame || slot == s.ostSlot) return null;
        // Kto przeciaga myszka po rzedach, jedzie szybko, ale caly czas w jedna strone. Program skacze raz w lewo, raz w prawo.
        // Ponizej 55 ms to juz nie osobne klikniecia, tylko przeciaganie (albo "naraz", ocenione wyzej).
        int dx = s.ostSlot < 0 ? 0 : slot % 9 - s.ostSlot % 9, dy = s.ostSlot < 0 ? 0 : slot / 9 - s.ostSlot / 9;
        long kiedy = a == null ? now : a.ms, po = kiedy - s.ostMs;
        if (po >= 95L || lag < 0L || lag >= 150L) s.skoki = Math.max(0, s.skoki - 1);
        else if (po >= 55L && Math.abs(dx) + Math.abs(dy) >= 3 && dx * s.ruchX + dy * s.ruchY < 0) ++s.skoki;
        s.ruchX = dx;
        s.ruchY = dy;
        s.ostMs = kiedy;
        s.ostSlot = slot;
        if (skrzynia && s.skoki >= 3) {
            s.skoki = 0;
            s.stopDo = now + 1000L;
            this.zamknij(p);
            return "bierze z różnych stron skrzyni szybciej, niż da się ruszać myszką";
        }
        while (!s.zabrane.isEmpty() && now - s.zabrane.peekFirst() > 1000L) s.zabrane.removeFirst();
        if (lag >= 150L) s.zabrane.clear();             // po zacieciu lacza klikniecia z calej sekundy przychodza razem
        if (skrzynia && s.zabrane.size() >= this.plugin.konfigAC().skrzyniaNaSekunde) return "?zabiera ze skrzyni szybciej, niż potrafi człowiek";
        s.zabrane.addLast(now);
        return null;
    }

    /**
     * Kilka roznych slotow w jednej chwili. Tuz po otwarciu to na pewno program. Pozniej moze to byc mod do przeciagania
     * myszka po skrzyni przy rwacym sie laczu, wiec mala liczbe przedmiotow tylko blokujemy, bez naruszenia.
     */
    private String naraz(InventoryView okno, int ile, Stan s, Pakiety.Klatka k, boolean start, long lag) {
        if (s.klatka == k) return s.ocena;
        s.klatka = k;
        s.ocena = null;
        int prog = this.plugin.konfigAC().skrzyniaNaraz;
        List<Integer> sloty = start ? k.zabraneZ : k.przelozone;
        if (sloty.size() < prog) return null;
        int pelne = 0;
        List<ItemStack> rodzaje = new ArrayList<ItemStack>();
        for (int nr : sloty) {
            ItemStack i = nr < 0 || nr >= ile ? null : okno.getItem(nr);
            if (pusty(i)) continue;
            ++pelne;
            if (rodzaje.stream().noneMatch(r -> r.isSimilar(i))) rodzaje.add(i);
        }
        // zaciete lacze skleja razem klikniecia z ulamka sekundy, ale nigdy tyle, ile bierze program z pelnej skrzyni
        int duzo = Math.max(prog, 10);
        if (pelne < (start || lag >= 0L && lag < 150L ? prog : duzo)) return null;
        // shift i dwuklik: sama gra przeklada naraz wszystkie przedmioty jednego rodzaju
        if (rodzaje.size() == 1 && !start) return null;
        return s.ocena = (start || pelne >= duzo ? "" : "?") + "zabiera ze skrzyni " + pl.bellhub.ac.Slowa.ile(pelne, "przedmiot", "przedmioty", "przedmiotów") + " naraz";
    }

    /** Pierwszy przedmiot zabrany w chwili otwarcia, zanim czlowiek zobaczylby skrzynie. Raz moze sie trafic komus, kto klika bez przerwy. */
    private String odRazu(Stan s, long now) {
        s.odRazu.addLast(now);
        while (now - s.odRazu.peekFirst() > 600000L) s.odRazu.removeFirst();
        int n = s.odRazu.size();
        return n < 2 ? null : (n == 2 ? "?" : "") + "zabiera ze skrzyni w tej samej chwili, w której ją otworzył";
    }

    /** Program bierze po kolei, od pierwszego slotu, w ktorym cos lezy. */
    private static boolean pierwszyPelny(InventoryView okno, int slot) {
        for (int i = 0; i < slot; ++i) if (!pusty(okno.getItem(i))) return false;
        return true;
    }

    private static boolean zabiera(ClickType c) {
        return c.isShiftClick() || c == ClickType.LEFT || c == ClickType.RIGHT || c == ClickType.NUMBER_KEY || c == ClickType.SWAP_OFFHAND
                || c == ClickType.DROP || c == ClickType.CONTROL_DROP;
    }

    private static boolean pusty(ItemStack i) { return i == null || i.getType().isAir(); }

    /** Zamykamy skrzynie, zeby program nie mial juz z czego brac. */
    private void zamknij(Player p) {
        this.plugin.getServer().getScheduler().runTask(this.plugin, () -> { if (p.isOnline()) p.closeInventory(); });
    }

    /** Alert o kolejnych zablokowanych kliknieciach najwyzej dwa razy na sekunde (program probuje kilkadziesiat razy naraz). */
    boolean cicho(Player p, String zle) {
        Stan s = this.stan(p);
        long now = System.currentTimeMillis();
        if (now - s.alert < 500L) return true;
        s.alert = now;
        return false;
    }
}
