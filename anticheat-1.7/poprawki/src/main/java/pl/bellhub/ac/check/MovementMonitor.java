package pl.bellhub.ac.check;

import java.util.WeakHashMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.check.CheckType;

/**
 * Pelna kategoria ruchu (jak GrimAC): STEP, HIGHJUMP, WATERWALK/Jesus, PHASE/NoClip,
 * SPIDER (po scianie), FASTCLIMB. Wszystko oparte na fizyce vanilla + geometrii blokow,
 * z setbackiem (nie zezwala na czynnosc) i liczeniem do bana po 5 (alertRuchBan).
 * Te same mocne pomijania co FlyMonitor/SpeedTimerMonitor, zeby nie falszowac na
 * cross-version + custom-knock (lod na patyku, haki, bomby).
 */
public class MovementMonitor implements Listener {
    private final BellHubAC plugin;

    // STEP: vanilla auto-step <= 0.6. Natychmiastowe wejscie wyzej bez skoku = step-cheat.
    private static final double STEP_MIN = 0.70;   // zapas na slab+dywan/lag (vanilla auto-step <=0.6, step-cheat wchodzi na 1.0)

    // HIGHJUMP: vanilla start skoku dy = 0.42 (+0.1/poziom Jump Boost). Zapas 0.12.
    private static final double JUMP_BAZA = 0.42;
    private static final double JUMP_ZAPAS = 0.30;   // zapas na ViaVersion/1.8 klienty + ping (vanilla skok dy=0.42)
    // HIGHJUMP wg WYSOKOSCI (Mateusz): 1.25 bloku bez efektu, +0.63/poziom Jump Boost, zapas na ping.
    private static final double HJ_BAZA = 1.25;
    private static final double HJ_NA_POZIOM = 0.63;
    private static final double HJ_MARGINES = 0.5;

    // WATERWALK / JESUS: chodzenie po powierzchni wody bez toniecia
    private static final int WATER_POD = 7;
    // PHASE / NOCLIP: gracz w srodku litych blokow
    private static final int PHASE_POD = 5;
    // SPIDER: wspinanie po plaskiej scianie (nie drabinie)
    private static final int SPIDER_POD = 6;
    // FASTCLIMB: na drabinie/pnaczu pionowo szybciej niz vanilla (~0.12/tick)
    private static final double CLIMB_MAX = 0.24;
    private static final int CLIMB_POD = 4;

    // NOFALL: zmierzony spadek (bloki), przy ktorym serwer MUSI juz widziec upadek
    private static final double NOFALL_MIN = 4.0;
    private static final double NOFALL_FALLDIST_MAX = 3.0;   // zapas na cross-version/ViaVersion (serwer widzi mniej = ukrywanie upadku)
    // AIR MOVEMENT (air-strafe): przyrost poziomej predkosci w powietrzu ponad vanilla (~0.02/tick)
    private static final double AIR_ACCEL_MAX = 0.20;        // 10x vanilla = wyraznie dodane
    private static final int AIR_POD = 3;
    // INVALID MOVEMENT: niemozliwa pozioma predkosc w 1 ticku bez teleportu/knockbacku (blink)
    private static final double INVALID_H = 1.25;            // sprint ~0.3; >1.25 = niemozliwe (blink), zapas na knockback/lag

    private static final long GRACE_MS = 2500L;

    private final WeakHashMap<Player, Double> lastDy = new WeakHashMap<Player, Double>();
    private final WeakHashMap<Player, Integer> waterPod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, Integer> phasePod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, Integer> spiderPod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, Integer> climbPod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, Double> spadek = new WeakHashMap<Player, Double>();        // nasz zmierzony spadek
    private final WeakHashMap<Player, Double> prevPozioma = new WeakHashMap<Player, Double>();
    private final WeakHashMap<Player, Integer> strafePod = new WeakHashMap<Player, Integer>();
    private final WeakHashMap<Player, Long> graceDo = new WeakHashMap<Player, Long>();
    // przyciaganie do ziemi (fly/highjump/invmove) - ostatnia bezpieczna pozycja na ziemi + anty-zapetlenie
    private final WeakHashMap<Player, Location> ostBezpieczna = new WeakHashMap<Player, Location>();
    private final WeakHashMap<Player, Long> ostCofniecie = new WeakHashMap<Player, Long>();
    private final WeakHashMap<Player, Long> ostGlide = new WeakHashMap<Player, Long>();  // grace po locie elytra
    private static final long GLIDE_GRACE_MS = 2000L;
    private static final long COFNIECIE_COOLDOWN_MS = 200L;
    private static final double COFNIECIE_MAX_DYST = 32.0;
    // INVENTORY MOVE: gracz ma otwarte okno kontenera (skrzynia/piec/itp.) i sie rusza
    private final WeakHashMap<Player, Boolean> ekwipunekOtwarty = new WeakHashMap<Player, Boolean>();
    private static final double INV_RUCH_MIN = 0.10;

    // SCAFFOLD: auto-stawianie blokow pod soba podczas ruchu (mostkowanie). Z samej pozycji
    // nieodrozialny od skoku (dane z logu: dy 0.42->0.08 jak skok), wiec lapiemy przez BlockPlaceEvent:
    // bloki stawiane POD/ZA nogami, w ruchu do przodu, BEZ skradania, w szybkim tempie = scaffold.
    // Reakcja: ANULUJ postawienie bloku (event.setCancelled) -> most sie nie buduje = realna blokada.
    private final WeakHashMap<Player, java.util.ArrayDeque<Long>> scaffoldCzasy = new WeakHashMap<Player, java.util.ArrayDeque<Long>>();
    private final WeakHashMap<Player, Long> ostRuchPoziomy = new WeakHashMap<Player, Long>();  // ostatni tick z realnym ruchem poziomym
    private static final int SCAFFOLD_MIN = 4;        // tyle blokow-mostu pod rzad w oknie = scaffold
    private static final long SCAFFOLD_OKNO_MS = 1600L;
    private static final long SCAFFOLD_RUCH_MS = 500L; // ruch poziomy musial byc w ostatnich 0.5s

    public MovementMonitor(BellHubAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        this.graceDo.put(e.getPlayer(), System.currentTimeMillis() + GRACE_MS);
        this.reset(e.getPlayer());
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        this.graceDo.put(e.getPlayer(), System.currentTimeMillis() + GRACE_MS);
        this.reset(e.getPlayer());
    }

    // Serwer widzi tylko otwarte KONTENERY (skrzynia/piec/itp.), nie wlasny ekwipunek gracza
    // (klawisz E) - to jest client-side i vanilla go nie zglasza. Dlatego InventoryMove lapiemy
    // tylko dla okien kontenerow, gdzie ruch z otwartym GUI jest niemozliwy w vanilla.
    @EventHandler
    public void onInvOpen(InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player)) return;
        InventoryType t = e.getInventory().getType();
        if (t != InventoryType.CRAFTING && t != InventoryType.CREATIVE) {
            this.ekwipunekOtwarty.put((Player) e.getPlayer(), Boolean.TRUE);
        }
    }

    @EventHandler
    public void onInvClose(InventoryCloseEvent e) {
        if (e.getPlayer() instanceof Player) {
            this.ekwipunekOtwarty.put((Player) e.getPlayer(), Boolean.FALSE);
        }
    }

    // ===== SCAFFOLD: auto-mostkowanie. Lapiemy na stawianiu blokow (nie z pozycji - ta jest jak skok).
    // Blok-mostu = postawiony POD/przy nogach (<= poziom stop), w promieniu ~2 krat, gdy gracz
    // RUSZA SIE poziomo i NIE skrada (manualne mostkowanie na krawedzi zwykle ze skradaniem/wolne).
    // >= SCAFFOLD_MIN takich blokow pod rzad w oknie = scaffold -> ANULUJ postawienie (most pada) +
    // alertRuchBan (licznik 5/5 -> ban). To realna blokada: bez bloku nie przejdzie nad przepascia. =====
    // ZAMROZENIE: zamrozony cheater nie moze stawiac/niszczyc blokow ani bic - nic nie zrobi.
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void zamrozBlockPlace(BlockPlaceEvent e) {
        if (this.plugin.violations().zamrozony(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void zamrozBlockBreak(org.bukkit.event.block.BlockBreakEvent e) {
        if (this.plugin.violations().zamrozony(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void zamrozAtak(org.bukkit.event.entity.EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player && this.plugin.violations().zamrozony((Player) e.getDamager())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        if (!this.plugin.panelAktywny(CheckType.SCAFFOLD)) return;
        org.bukkit.GameMode gm = p.getGameMode();
        if (gm == org.bukkit.GameMode.CREATIVE || gm == org.bukkit.GameMode.SPECTATOR) return;
        if (BellHubAC.bypass(p)) return;
        if (p.isSneaking()) return;                 // skradanie = manualne, ostrozne mostkowanie
        Long g = this.graceDo.get(p);
        if (g != null && System.currentTimeMillis() < g) return;   // po join/teleport
        if (this.plugin.lagging()) return;

        Location loc = p.getLocation();
        org.bukkit.block.Block b = e.getBlockPlaced();
        double stopY = loc.getY();
        // blok-mostu: na poziomie stop lub nizej (nie budowanie w gore), blisko poziomo (pod/za nogami)
        double dxp = (b.getX() + 0.5) - loc.getX();
        double dzp = (b.getZ() + 0.5) - loc.getZ();
        double poz = Math.sqrt(dxp * dxp + dzp * dzp);
        boolean mostowy = (b.getY() <= Math.floor(stopY)) && poz <= 2.2;
        if (!mostowy) return;
        // gracz musi sie realnie ruszac poziomo (most buduje sie idac do przodu)
        Long ruch = this.ostRuchPoziomy.get(p);
        if (ruch == null || System.currentTimeMillis() - ruch > SCAFFOLD_RUCH_MS) return;

        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        long oknoMs = kf != null ? kf.scaffoldOknoMs : SCAFFOLD_OKNO_MS;
        int minBl = kf != null ? kf.scaffoldMin : SCAFFOLD_MIN;
        long teraz = System.currentTimeMillis();
        java.util.ArrayDeque<Long> q = this.scaffoldCzasy.get(p);
        if (q == null) { q = new java.util.ArrayDeque<Long>(); this.scaffoldCzasy.put(p, q); }
        q.addLast(teraz);
        while (!q.isEmpty() && teraz - q.peekFirst() > oknoMs) q.pollFirst();
        if (q.size() >= minBl) {
            // SCAFFOLD potwierdzony -> ANULUJ postawienie (realna blokada) + wykrycie do licznika/bana
            e.setCancelled(true);
            this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.SCAFFOLD,
                    String.format("scaffold (auto-most: %d blokow/%.1fs pod nogami w ruchu)", q.size(), oknoMs / 1000.0));
        }
    }

    private void reset(Player p) {
        this.lastDy.remove(p);
        this.waterPod.put(p, 0);
        this.phasePod.put(p, 0);
        this.spiderPod.put(p, 0);
        this.climbPod.put(p, 0);
        this.spadek.put(p, 0.0);
        this.strafePod.put(p, 0);
        this.prevPozioma.remove(p);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        Player p = e.getPlayer();

        // ZAMROZENIE (lockdown): zablokowany cheater NIE MOZE sie ruszyc - trzymamy go w miejscu
        // (moze tylko rozgladac sie kamera). To realizuje "cheater stoi w miejscu i nic nie zrobi".
        if (this.plugin.violations().zamrozony(p)) {
            Location trzymaj = from.clone();
            trzymaj.setYaw(to.getYaw());
            trzymaj.setPitch(to.getPitch());
            e.setTo(trzymaj);
            p.setVelocity(new org.bukkit.util.Vector(0.0, 0.0, 0.0));
            try {
                p.sendActionBar(pl.bellhub.ac.util.Kolory.tekst(
                    pl.bellhub.ac.util.Kolory.mm("&c&l\u26D4 ZABLOKOWANY &7przez &c&lVEXORAC")));
            } catch (Exception ignore) {}
            return;
        }

        if (this.pomijaj(p)) { this.reset(p); return; }
        Long g = this.graceDo.get(p);
        if (g != null && System.currentTimeMillis() < g) { this.reset(p); return; }

        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double dy = to.getY() - from.getY();
        double pozioma = Math.sqrt(dx * dx + dz * dz);
        // zapamietaj ostatni realny ruch poziomy (do wykrycia scaffolda: most buduje sie w ruchu)
        if (pozioma > 0.12) this.ostRuchPoziomy.put(p, System.currentTimeMillis());
        // teleport / korekta serwera / setback - nie liczymy
        if (Math.abs(dy) > 4.0 || from.distanceSquared(to) > 64.0) { this.reset(p); return; }

        double prevDy = this.lastDy.containsKey(p) ? this.lastDy.get(p) : 0.0;
        this.lastDy.put(p, dy);

        // NOFALL / AIR MOVEMENT / INVALID MOVEMENT liczymy ZAWSZE (niezaleznie od dalszych
        // returnow przy drabinie/wodzie) - kazdy feeduje wspolny licznik przez flag()->alertRuchBan.
        this.sprawdzNoFall(p, to, dy);
        if (this.sprawdzAirInvalid(e, p, from, to, dx, dz, dy, pozioma)) return;

        boolean wCieczy = this.wCieczy(to);
        boolean naDrabinie = this.naDrabinie(to);

        // ---------- FASTCLIMB (drabina/pnacze) ----------
        if (naDrabinie) {
            double climbMax = kf != null ? kf.climbMax : CLIMB_MAX;
            int climbPodProg = kf != null ? kf.climbPod : CLIMB_POD;
            if (Math.abs(dy) > climbMax && this.plugin.panelAktywny(CheckType.FASTCLIMB)) {
                int c = this.climbPod.getOrDefault(p, 0) + 1;
                this.climbPod.put(p, c);
                // DENY: przytnij pionowy ruch do vanilla
                Location nowe = to.clone();
                nowe.setY(from.getY() + Math.signum(dy) * climbMax);
                e.setTo(nowe);
                this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.FASTCLIMB,
                        String.format("fastclimb (%.2f kr/tick na drabinie)", Math.abs(dy)));
                if (c >= climbPodProg) {
                    this.flag(p, CheckType.FASTCLIMB, String.format("fastclimb (%.2f kr/tick na drabinie)", Math.abs(dy)));
                    this.climbPod.put(p, 0);
                }
            } else {
                this.climbPod.put(p, 0);
            }
            // na drabinie reszta checkow ruchu nie ma sensu
            this.spiderPod.put(p, 0);
            return;
        } else {
            this.climbPod.put(p, 0);
        }

        // ---------- WATERWALK / JESUS ----------
        if (wCieczy) {
            boolean naPowierzchni = this.naPowierzchniWody(to) && dy > -0.05 && pozioma > 0.08
                    && !p.isSwimming() && !p.isRiptiding();
            if (naPowierzchni && this.plugin.panelAktywny(CheckType.WATERWALK)) {
                int c = this.waterPod.getOrDefault(p, 0) + 1;
                this.waterPod.put(p, c);
                if (c >= (kf != null ? kf.waterPod : WATER_POD)) {
                    // DENY: wepchnij w dol (zatop)
                    p.setVelocity(new Vector(0.0, -0.25, 0.0));
                    this.flag(p, CheckType.WATERWALK, "waterwalk/jesus (chodzi po wodzie)");
                    this.waterPod.put(p, 0);
                }
            } else {
                this.waterPod.put(p, 0);
            }
            // w wodzie step/highjump/spider/phase nie oceniamy
            this.spiderPod.put(p, 0);
            this.phasePod.put(p, 0);
            if (this.plugin.debugging(p)) {
                this.plugin.debug(p, String.format("[jesus] powierzchnia=%b dy=%.3f pozioma=%.3f pod=%d",
                        this.naPowierzchniWody(to), dy, pozioma, this.waterPod.getOrDefault(p, 0)));
            }
            return;
        } else {
            this.waterPod.put(p, 0);
        }

        double luka = this.lukaPodNogami(to);
        boolean wPowietrzu = luka > 0.30;

        // zapamietaj ostatnia BEZPIECZNA pozycje na ziemi (do przyciagniecia przy highjump/invmove)
        if (!wPowietrzu && dy > -0.5) {
            Location s = from.clone();
            s.setYaw(to.getYaw());
            s.setPitch(to.getPitch());
            this.ostBezpieczna.put(p, s);
        }

        // ---------- INVENTORY MOVE ---------- (ruch z otwartym oknem kontenera = niemozliwe w vanilla)
        if (Boolean.TRUE.equals(this.ekwipunekOtwarty.get(p)) && pozioma > INV_RUCH_MIN
                && !p.isInsideVehicle() && this.plugin.panelAktywny(CheckType.INVMOVE)) {
            this.flag(p, CheckType.INVMOVE,
                    String.format("inventory-move (ruch %.2f z otwartym ekwipunkiem)", pozioma));
            this.przyciagnijDoZiemi(p, e, from, to);
            return;
        }

        // ---------- PHASE / NOCLIP ---------- (gracz wewnatrz litych blokow i aktywnie sie porusza)
        if (pozioma > 0.05 && this.wLitymBloku(to) && this.plugin.panelAktywny(CheckType.PHASE)) {
            int c = this.phasePod.getOrDefault(p, 0) + 1;
            this.phasePod.put(p, c);
            if (c >= (kf != null ? kf.phasePod : PHASE_POD)) {
                // DENY: cofnij na poprzednia pozycje (byl poza blokiem)
                e.setTo(from);
                this.flag(p, CheckType.PHASE, "phase/noclip (w srodku litego bloku)");
                this.phasePod.put(p, 0);
            }
            return;
        } else {
            this.phasePod.put(p, 0);
        }

        // ---------- STEP ---------- (natychmiastowe wejscie wyzej niz 0.6 bez skoku)
        if (!wPowietrzu && dy >= (kf != null ? kf.stepMax : STEP_MIN) && dy <= 1.3 && prevDy <= 0.05 && pozioma > 0.06
                && !this.odbijajacy(from) && this.plugin.panelAktywny(CheckType.STEP)) {
            // DENY: cofnij podniesienie (zostaw na wysokosci from)
            Location nowe = to.clone();
            nowe.setY(from.getY());
            e.setTo(nowe);
            this.flag(p, CheckType.STEP, String.format("step (wszedl %.2f w gore bez skoku)", dy));
            return;
        }

        // ---------- HIGHJUMP ---------- (start skoku z ziemi wyzszy niz vanilla)
        // 1.7.81: kontrola wysokosci skoku przeniesiona DO FlyMonitor (mierzy wysokosc od startu
        // skoku, z dynamicznym limitem na Jump Boost). Wylaczone tu, by nie bylo dwoch niezaleznych
        // systemow HIGHJUMP, ktore sie bija (Mateusz: nie twórz drugiego, konfliktowego systemu).
        if (false && prevDy <= 0.0 && dy > this.maksSkok(p) && dy <= 2.0 && !this.odbijajacy(from)
                && this.plugin.panelAktywny(CheckType.HIGHJUMP)) {
            // Mateusz: highjump = PRZYCIAGNIJ DO ZIEMI od razu (nie tylko przytnij skok)
            this.flag(p, CheckType.HIGHJUMP, String.format("highjump (skok dy=%.2f, max %.2f)", dy, this.maksSkok(p)));
            this.przyciagnijDoZiemi(p, e, from, to);
            return;
        }

        // ---------- HIGHJUMP (WYSOKOSC) ---------- wg wartosci vanilla (Mateusz):
        // bez efektu 1.25 bloku, Jump Boost I 1.84, Jump Boost II 2.52 (~+0.63/poziom).
        // Mierzymy wzniesienie wzgledem ostatniej pozycji na ziemi; przekroczenie dozwolonej
        // wysokosci (z zapasem na ping/wskok na blok) = highjump -> przyciagnij do ziemi.
        // 1.7.81: ten blok wysokosci skoku rowniez wylaczony - obsluguje go teraz FlyMonitor.
        Location bezp = this.ostBezpieczna.get(p);
        if (false && bezp != null && bezp.getWorld() == to.getWorld() && wPowietrzu && dy > -0.1
                && !this.odbijajacy(from) && this.plugin.panelAktywny(CheckType.HIGHJUMP)) {
            double hjBaza = kf != null ? kf.skokBaza : HJ_BAZA;
            double hjNaPoziom = kf != null ? kf.skokNaPoziom : HJ_NA_POZIOM;
            double hjMargines = kf != null ? kf.skokMargines : HJ_MARGINES;
            double wzrost = to.getY() - bezp.getY();
            double maxWys = hjBaza + hjMargines;
            if (p.hasPotionEffect(PotionEffectType.JUMP_BOOST)) {
                int amp = p.getPotionEffect(PotionEffectType.JUMP_BOOST).getAmplifier() + 1;
                maxWys += hjNaPoziom * amp;
            }
            if (wzrost > maxWys) {
                this.flag(p, CheckType.HIGHJUMP, String.format("highjump (wznioslo %.2f bloku, max %.2f)", wzrost, maxWys));
                this.przyciagnijDoZiemi(p, e, from, to);
                return;
            }
        }

        // ---------- SPIDER ---------- (wspinanie po plaskiej scianie)
        if (wPowietrzu && dy > 0.0 && this.przyScianie(to) && this.plugin.panelAktywny(CheckType.SPIDER)) {
            int c = this.spiderPod.getOrDefault(p, 0) + 1;
            this.spiderPod.put(p, c);
            if (c >= (kf != null ? kf.spiderPod : SPIDER_POD)) {
                // DENY: sciagnij w dol
                p.setVelocity(new Vector(0.0, -0.3, 0.0));
                this.flag(p, CheckType.SPIDER, "spider (wspina sie po scianie)");
                this.spiderPod.put(p, 0);
            }
        } else {
            this.spiderPod.put(p, 0);
        }
    }

    private void flag(Player p, CheckType typ, String powod) {
        this.plugin.violations().alertRuchBan(p, this.plugin.data(p), typ, powod);
    }

    /**
     * NOFALL: mierzymy wlasny spadek (sumę opadania). Gdy gracz spadl juz sporo (>= NOFALL_MIN
     * bloku) a serwer wciaz nie widzi upadku (getFallDistance ~0 = klient oklamuje onGround, by
     * uniknac obrazen) i dalej leci w dol -> nofall. Pomijamy wode/lawe/drabine/pajeczyne/
     * slow_falling/levitation/elytre/pojazd (tam brak obrazen jest legalny).
     */
    private void sprawdzNoFall(Player p, Location to, double dy) {
        if (!this.plugin.panelAktywny(CheckType.NOFALL)) { this.spadek.put(p, 0.0); return; }
        if (this.wCieczy(to) || this.naDrabinie(to) || p.isGliding() || p.isInsideVehicle()
                || p.hasPotionEffect(PotionEffectType.SLOW_FALLING)
                || p.hasPotionEffect(PotionEffectType.LEVITATION)
                || this.spowalniaFall(to)) { this.spadek.put(p, 0.0); return; }
        double luka = this.lukaPodNogami(to);
        if (luka <= 0.30) { this.spadek.put(p, 0.0); return; }   // na/przy ziemi - zeruj
        if (dy < -0.1) {
            this.spadek.put(p, this.spadek.getOrDefault(p, 0.0) + (-dy));
        }
        double s = this.spadek.getOrDefault(p, 0.0);
        pl.bellhub.ac.KonfigAC kfn = this.plugin.konfigAC();
        double nfMin = kfn != null ? kfn.nofallMin : NOFALL_MIN;
        double nfFall = kfn != null ? kfn.nofallFalldistMax : NOFALL_FALLDIST_MAX;
        if (s >= nfMin && p.getFallDistance() < nfFall && dy < -0.3) {
            this.flag(p, CheckType.NOFALL,
                    String.format("nofall (spadek %.1f bloku, serwer widzi tylko %.1f)", s, p.getFallDistance()));
            this.spadek.put(p, 0.0);
        }
    }

    /**
     * INVALID MOVEMENT: pozioma predkosc w JEDNYM ticku niemozliwa bez teleportu/knockbacku
     * (blink/teleport-hack) -> INVMOVE. AIR MOVEMENT: przyrost poziomej predkosci W POWIETRZU
     * ponad vanilla (air-strafe/air-accel) przez kilka ticikow -> STRAFE. Oba pomijaja knockback
     * (noDamageTicks), riptide, elytre, pojazd, wode.
     */
    private boolean sprawdzAirInvalid(PlayerMoveEvent e, Player p, Location from, Location to, double dx, double dz, double dy, double pozioma) {
        double prevH = this.prevPozioma.getOrDefault(p, pozioma);
        this.prevPozioma.put(p, pozioma);
        boolean knock = p.getNoDamageTicks() > 0 || p.isRiptiding() || p.isInsideVehicle() || p.isGliding();
        pl.bellhub.ac.KonfigAC kfa = this.plugin.konfigAC();

        // INVALID MOVEMENT (blink/teleport bez eventu teleportu) - Mateusz: przyciagnij do ziemi
        if (this.plugin.panelAktywny(CheckType.INVMOVE) && !knock && pozioma > (kfa != null ? kfa.invalidH : INVALID_H)) {
            this.flag(p, CheckType.INVMOVE,
                    String.format("invalid-move (%.2f kratki poziomo w 1 tick bez powodu)", pozioma));
            this.strafePod.put(p, 0);
            this.przyciagnijDoZiemi(p, e, from, to);
            return true;
        }

        // AIR MOVEMENT (air-strafe): przyspieszenie poziome w powietrzu
        double luka = this.lukaPodNogami(to);
        boolean wPowietrzu = luka > 0.40;
        if (this.plugin.panelAktywny(CheckType.STRAFE) && wPowietrzu && !knock && !p.isInWater()
                && pozioma > 0.20 && (pozioma - prevH) > (kfa != null ? kfa.airAccelMax : AIR_ACCEL_MAX)) {
            int c = this.strafePod.getOrDefault(p, 0) + 1;
            this.strafePod.put(p, c);
            if (c >= (kfa != null ? kfa.airPod : AIR_POD)) {
                this.flag(p, CheckType.STRAFE,
                        String.format("air-move (przyspieszenie w powietrzu +%.2f kr/tick)", pozioma - prevH));
                this.strafePod.put(p, 0);
            }
        } else {
            this.strafePod.put(p, 0);
        }
        return false;
    }

    /** Przyciagnij gracza do ostatniej bezpiecznej pozycji na ziemi (anty-zapetlenie 200ms). */
    private void przyciagnijDoZiemi(Player p, PlayerMoveEvent e, Location from, Location to) {
        long now = System.currentTimeMillis();
        Long ost = this.ostCofniecie.get(p);
        boolean wCooldown = ost != null && now - ost < COFNIECIE_COOLDOWN_MS;
        Location safe = this.ostBezpieczna.get(p);
        // BEZPIECZNY SETBACK: nie teleportuj gracza w srodek bloku. Cel musi miec przepuszczalne
        // nogi i glowe; inaczej przypnij na from (legalna poprzednia pozycja), a gdy i to zablokowane
        // - nie cofaj wcale (sam alert), by nie zabugowac gracza w scianie.
        boolean safeOk = !wCooldown && safe != null && safe.getWorld() == to.getWorld()
                && safe.distanceSquared(to) <= COFNIECIE_MAX_DYST * COFNIECIE_MAX_DYST
                && this.wolne(safe);
        if (safeOk) {
            this.ostCofniecie.put(p, now);
            Location cel = safe.clone();
            cel.setYaw(to.getYaw());
            cel.setPitch(to.getPitch());
            e.setTo(cel);
            p.setVelocity(new Vector(0.0, 0.0, 0.0));
        } else if (this.wolne(from)) {
            e.setTo(from.clone());
            p.setVelocity(new Vector(0.0, -0.5, 0.0));
        }
    }

    // Czy pozycja jest wolna (nogi i glowa przepuszczalne) - inaczej nie cofamy tam gracza.
    private boolean wolne(Location loc) {
        try {
            return loc.getBlock().isPassable() && loc.clone().add(0, 1, 0).getBlock().isPassable();
        } catch (Throwable t) {
            return true;
        }
    }

    /** Bloki ktore legalnie spowalniaja/anuluja spadek (nie nofall). */
    private boolean spowalniaFall(Location loc) {
        for (int dyy = 0; dyy <= 1; dyy++) {
            String n = loc.clone().add(0, dyy, 0).getBlock().getType().name();
            if (n.contains("COBWEB") || n.contains("POWDER_SNOW") || n.contains("SWEET_BERRY")
                    || n.contains("SCAFFOLDING") || n.contains("HONEY") || n.contains("SLIME")) {
                return true;
            }
        }
        return false;
    }

    /** Vanilla start skoku: 0.42 + 0.1/poziom Jump Boost, z zapasem. */
    private double maksSkok(Player p) {
        double max = JUMP_BAZA + JUMP_ZAPAS;
        if (p.hasPotionEffect(PotionEffectType.JUMP_BOOST)) {
            int amp = p.getPotionEffect(PotionEffectType.JUMP_BOOST).getAmplifier() + 1;
            max += 0.1 * amp;
        }
        return max;
    }

    /** Blok pod graczem, ktory odbija/wyrzuca legalnie (nie highjump/step). */
    private boolean odbijajacy(Location loc) {
        for (double d = 0.02; d <= 1.0; d += 0.5) {
            Material m = loc.clone().subtract(0, d, 0).getBlock().getType();
            String n = m.name();
            if (n.contains("SLIME") || n.contains("BED") || n.contains("HONEY")) return true;
        }
        return false;
    }

    private boolean wCieczy(Location loc) {
        Material m = loc.getBlock().getType();
        return m == Material.WATER || m == Material.LAVA;
    }

    /** Stoi NA powierzchni wody: pod nogami woda, a sam blok nog nie jest litym podparciem. */
    private boolean naPowierzchniWody(Location loc) {
        Material feet = loc.getBlock().getType();
        if (feet == Material.LILY_PAD) return false;          // lilia = legalne
        Material pod = loc.clone().subtract(0, 0.2, 0).getBlock().getType();
        if (pod == Material.WATER && (feet == Material.AIR || feet == Material.WATER)) {
            // nie jest podparty litym blokiem tuz pod woda w zasiegu nog
            return true;
        }
        return false;
    }

    private boolean naDrabinie(Location loc) {
        return this.climb(loc.getBlock().getType())
                || this.climb(loc.clone().add(0, 1, 0).getBlock().getType());
    }

    private boolean climb(Material m) {
        String n = m.name();
        return n.equals("LADDER") || n.contains("VINE") || n.contains("SCAFFOLDING")
                || n.contains("TWISTING_VINES") || n.contains("WEEPING_VINES");
    }

    /** Czy nogi I glowa gracza sa w nieprzepuszczalnym (litym) bloku = noclip. */
    private boolean wLitymBloku(Location loc) {
        Block feet = loc.getBlock();
        Block head = loc.clone().add(0, 1, 0).getBlock();
        return this.lity(feet) && this.lity(head);
    }

    private boolean lity(Block b) {
        Material m = b.getType();
        if (m == Material.AIR || m.isAir()) return false;
        if (!m.isSolid()) return false;
        // Block.isPassable() false = nie da sie przez niego przejsc (pelny lity blok)
        try {
            if (b.isPassable()) return false;
        } catch (Throwable t) {
            // starsze API - zostajemy przy isSolid
        }
        // odrzuc bloki ktore sa "solid" ale wchodzi sie w nie czesciowo
        String n = m.name();
        if (n.contains("SLAB") || n.contains("STAIRS") || n.contains("FENCE") || n.contains("WALL")
                || n.contains("DOOR") || n.contains("GATE") || n.contains("CARPET") || n.contains("SNOW")
                || n.contains("PANE") || n.contains("CHAIN") || n.contains("BARS")
                || n.contains("CANDLE") || n.contains("SIGN") || n.contains("BANNER")) return false;
        return true;
    }

    /** Odleglosc od nog do najblizszego solidnego bloku w dol. */
    private double lukaPodNogami(Location loc) {
        double[] off = {-0.3, 0.0, 0.3};
        for (double d = 0.0; d <= 3.0; d += 0.25) {
            for (double ox : off) {
                for (double oz : off) {
                    int bx = (int) Math.floor(loc.getX() + ox);
                    int by = (int) Math.floor(loc.getY() - 0.02 - d);
                    int bz = (int) Math.floor(loc.getZ() + oz);
                    Material m = loc.getWorld().getBlockAt(bx, by, bz).getType();
                    if (m.isSolid() || this.climb(m)) return d;
                }
            }
        }
        return 3.5;
    }

    /** Czy tuz obok gracza (w poziomie) jest lita, nie-wspinaczkowa sciana. */
    private boolean przyScianie(Location loc) {
        double[][] kier = {{0.32, 0}, {-0.32, 0}, {0, 0.32}, {0, -0.32}};
        for (double dyLvl = 0.1; dyLvl <= 1.1; dyLvl += 1.0) {
            for (double[] k : kier) {
                int bx = (int) Math.floor(loc.getX() + k[0]);
                int by = (int) Math.floor(loc.getY() + dyLvl);
                int bz = (int) Math.floor(loc.getZ() + k[1]);
                Material m = loc.getWorld().getBlockAt(bx, by, bz).getType();
                if (m.isSolid() && !this.climb(m)) return true;
            }
        }
        return false;
    }

    private boolean pomijaj(Player p) {
        // ELYTRA: w locie pomijamy; po zmianie elytry na napiersnik grace, by ped lotu/przejscie
        // w zwykle opadanie nie bylo brane za step/highjump/invalid i nie cofalo gracza.
        if (p.isGliding()) { this.ostGlide.put(p, System.currentTimeMillis()); return true; }
        Long gl = this.ostGlide.get(p);
        if (gl != null && System.currentTimeMillis() - gl < GLIDE_GRACE_MS) return true;
        if (p.isFlying() || p.getAllowFlight()) return true;
        if (p.isInsideVehicle()) return true;
        if (p.isRiptiding()) return true;
        if (p.getNoDamageTicks() > 0) return true;
        if (p.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        if (p.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return true;
        if (p.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE)) return true;
        if (this.plugin.lagging()) return true;
        if (this.plugin.violations().podEventowka(this.plugin.data(p))) return true;
        for (Entity ent : p.getNearbyEntities(6.0, 6.0, 6.0)) {
            if (ent instanceof LivingEntity && ((LivingEntity) ent).hasPotionEffect(PotionEffectType.LEVITATION)) {
                return true;
            }
        }
        return false;
    }
}
