package pl.bellhub.ac.check;

import java.util.WeakHashMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.check.CheckType;

/**
 * Wykrywacz FLY odporny na oszustwa. NIE ufa p.isOnGround() (fly klamie onGround=true).
 * Opiera sie na fizyce i realnym bloku pod nogami. Lapie 3 niemozliwe-w-vanilla wzorce,
 * ignoruje skok, elytre, custom-knock, wode, drabiny, knockback, lag.
 *
 * Sygnaly:
 *  A) WZNOSZENIE: dy > ~0 przez >= PROG_WZNOS ticikow z rzedu. W vanilla skok ma max ~5 ticikow
 *     dodatniego dy; ciagle wznoszenie = tylko fly (creative/motion fly trzyma spacje).
 *  B) HOVER: realnie w powietrzu (luka pod nogami) i |dy| male (nie spada) przez >= PROG_HOVER.
 *  C) BRAK GRAWITACJI: w powietrzu >= PROG_NOGRAV ticikow i ANI RAZU nie spadl mocno
 *     (min dy > -0.3). Prawdziwy spadek szybko osiaga dy << -0.3; fly nigdy.
 *
 * Reakcja: setback - sciaga gracza w dol (nie zezwala na lot) + alert + liczy do bana po 5.
 */
public class FlyMonitor implements Listener {
    private final BellHubAC plugin;

    private static final int PROG_WZNOS = 9;       // ticikow ciaglego wznoszenia = fly (vanilla skok ~5, skok+boost ~7)
    private static final int PROG_HOVER = 24;     // ticikow hoveru w powietrzu = fly
    private static final int PROG_NOGRAV = 30;    // ticikow w powietrzu bez realnego spadku
    private static final int PROG_ANTIGRAV = 7;   // ticikow bez grawitacji (predykcja) = fly - najszybszy sygnal
    private static final int PROG_AIRWALK = 10;   // ticikow ruchu poziomego w powietrzu na stalej wysokosci = airwalk
    private static final double AIRWALK_POZIOM = 0.08;  // min ruch poziomy, by liczyc jako "chodzenie"
    private static final double GRAW = 0.08;      // vanilla: przyspieszenie grawitacyjne (kr/tick^2)
    private static final double DRAG = 0.98;      // vanilla: opor pionowy
    private static final double LUKA = 0.30;      // tyle musi byc wolnej przestrzeni pod nogami = "w powietrzu"
    private static final double SKAN_DOL = 4.0;   // jak gleboko szukamy podlogi
    private static final long GRACE_MS = 2500L;

    private final WeakHashMap<Player, Integer> wznos = new WeakHashMap<Player, Integer>();   // ticki wznoszenia
    private final WeakHashMap<Player, Integer> airT = new WeakHashMap<Player, Integer>();     // ticki w powietrzu
    private final WeakHashMap<Player, Integer> hoverT = new WeakHashMap<Player, Integer>();   // ticki hoveru
    private final WeakHashMap<Player, Double> minDy = new WeakHashMap<Player, Double>();       // najnizsze dy w serii lotu
    private final WeakHashMap<Player, Double> lastDy = new WeakHashMap<Player, Double>();      // dy z poprzedniego ticka (predykcja)
    private final WeakHashMap<Player, Integer> antiGrav = new WeakHashMap<Player, Integer>();  // ticki lamania grawitacji
    private final WeakHashMap<Player, Integer> airWalk = new WeakHashMap<Player, Integer>();   // ticki chodzenia w powietrzu (poziomo, stale Y)
    private final WeakHashMap<Player, Long> graceDo = new WeakHashMap<Player, Long>();
    private final WeakHashMap<Player, Location> ostBezpieczna = new WeakHashMap<Player, Location>(); // ostatnia pozycja na ziemi
    private final WeakHashMap<Player, Long> ostCofniecie = new WeakHashMap<Player, Long>();     // antyzapetlenie cofania
    private static final long COFNIECIE_COOLDOWN_MS = 200L;  // nie teleportuj czesciej (anty-flicker)
    private static final double COFNIECIE_MAX_DYST = 32.0;   // dalej niz tyle - nie teleportuj, tylko przypnij

    public FlyMonitor(BellHubAC plugin) {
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

    private void reset(Player p) {
        this.wznos.put(p, 0);
        this.airT.put(p, 0);
        this.hoverT.put(p, 0);
        this.minDy.put(p, 0.0);
        this.antiGrav.put(p, 0);
        this.airWalk.put(p, 0);
        this.lastDy.remove(p);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        Player p = e.getPlayer();

        if (this.pomijaj(p)) { this.reset(p); return; }
        Long g = this.graceDo.get(p);
        if (g != null && System.currentTimeMillis() < g) { this.reset(p); return; }

        double dy = to.getY() - from.getY();
        double dxh = to.getX() - from.getX();
        double dzh = to.getZ() - from.getZ();
        double pozioma = Math.sqrt(dxh * dxh + dzh * dzh);   // ruch w osiach X/Z (poziom)
        // ogromny skok pozycji = teleport/korekta/setback, nie lot - zerujemy serie
        if (Math.abs(dy) > 4.0 || from.distanceSquared(to) > 64.0) { this.reset(p); return; }
        // ===== A) WZNOSZENIE (RDZEN, niezalezne od wykrywania ziemi) =====
        // W vanilla wznoszenie po skoku trwa max ~5-6 ticikow (luk skoku), potem grawitacja
        // ciagnie w dol. CIAGLE wznoszenie dluzej = tylko fly. Liczone z samej pozycji
        // (serwer widzi rosnace Y) -> odporne na cross-version i spoof onGround, dziala
        // identycznie nisko i wysoko. Reset gdy przestaje rosnac (apex/spadek) -> zwykly skok
        // (5 ticikow) ani schody (dy skacze) nie uzbieraja progu.
        // prevDy z poprzedniego ticka (do odroznienia lotu od balistycznego skoku/odbicia)
        double prevDyW = this.lastDy.containsKey(p) ? this.lastDy.get(p) : dy;
        // Fly ascend trzyma dy ~stale (ciagly wznos), a skok/odbicie slime HAMUJE ~0.08/tick
        // (balistyka). Liczymy wiec tylko wznoszenie, ktore NIE hamuje jak balistyka -> skok i
        // odbicie nie uzbieraja progu, a trzymanie spacji w fly tak.
        boolean balistyczne = dy < prevDyW - 0.04;   // dy wyraznie maleje = normalny luk skoku/odbicia
        if (dy > 0.02 && !p.isOnGround() && !balistyczne) {
            this.wznos.put(p, this.wznos.getOrDefault(p, 0) + 1);
        } else {
            this.wznos.put(p, 0);
        }
        pl.bellhub.ac.KonfigAC kf = this.plugin.konfigAC();
        int progWznos = kf != null ? Math.max(3, kf.flyProgWznos) : PROG_WZNOS;
        boolean wznosFly = this.wznos.getOrDefault(p, 0) >= progWznos;

        double luka = this.lukaPodNogami(to);
        boolean wPowietrzu = luka > LUKA;

        boolean fly = wznosFly;
        String powod = wznosFly ? ("fly (wznosi sie " + this.wznos.get(p) + " ticikow z rzedu)") : null;

        // ===== Sygnaly zalezne od bycia w powietrzu (hover / anty-grawitacja / brak opadania) =====
        if (wPowietrzu) {
            int air = this.airT.getOrDefault(p, 0) + 1;
            this.airT.put(p, air);
            this.minDy.put(p, Math.min(this.minDy.getOrDefault(p, 0.0), dy));
            // B) hover
            if (Math.abs(dy) < 0.08) {
                this.hoverT.put(p, this.hoverT.getOrDefault(p, 0) + 1);
            } else {
                this.hoverT.put(p, 0);
            }
            // B2) AIRWALK: ruch POZIOMY (X/Z) w powietrzu przy ~stalej wysokosci (dy ~0) =
            // chodzenie w powietrzu (w lewo/prawo/przod/tyl). Vanilla: w locie skoku Y wyraznie
            // rosnie/maleje; plaski ruch poziomy bez trajektorii skoku = tylko fly. Liczymy po
            // kilku ticikach w powietrzu (air>3), by minac szczyt zwyklego skoku.
            if (air > 3 && pozioma > AIRWALK_POZIOM && Math.abs(dy) < 0.12) {
                this.airWalk.put(p, this.airWalk.getOrDefault(p, 0) + 1);
            } else {
                this.airWalk.put(p, 0);
            }
            // D) predykcja grawitacji: dy MUSI maleć wg dy*0.98-0.08; jesli zostaje wyzej = fly
            boolean maPrev = this.lastDy.containsKey(p);
            double prevDy = maPrev ? this.lastDy.get(p) : dy;
            if (maPrev) {
                double oczekiwane = prevDy * DRAG - GRAW;
                if (dy > oczekiwane + 0.06 && dy > -0.5) {
                    this.antiGrav.put(p, this.antiGrav.getOrDefault(p, 0) + 1);
                } else {
                    this.antiGrav.put(p, 0);
                }
            }
            // E) air-jump: nagly impuls w gore gdy juz od kilku ticikow w powietrzu
            boolean airJump = maPrev && prevDy <= 0.0 && dy > 0.25 && air > 3 && luka > 0.6;
            this.lastDy.put(p, dy);

            if (this.plugin.debugging(p) && air % 5 == 0) {
                this.plugin.debug(p, String.format("[fly] luka=%.2f dy=%.3f powietrze=%ds wznos=%d hover=%d antigrav=%d minDy=%.2f",
                        luka, dy, air / 20, this.wznos.getOrDefault(p, 0), this.hoverT.getOrDefault(p, 0),
                        this.antiGrav.getOrDefault(p, 0), this.minDy.getOrDefault(p, 0.0)));
            }

            if (!fly && airJump) {
                fly = true; powod = "fly (skok w powietrzu - niemozliwy w vanilla)";
            } else if (!fly && this.airWalk.getOrDefault(p, 0) >= PROG_AIRWALK) {
                fly = true; powod = "fly (airwalk - chodzi w powietrzu " + this.airWalk.get(p) + " ticikow)";
            } else if (!fly && this.antiGrav.getOrDefault(p, 0) >= PROG_ANTIGRAV) {
                fly = true; powod = "fly (lamie grawitacje " + this.antiGrav.get(p) + " ticikow)";
            } else if (!fly && this.hoverT.getOrDefault(p, 0) >= PROG_HOVER) {
                fly = true; powod = "fly (wisi w powietrzu " + (this.hoverT.get(p) / 20) + "s)";
            } else if (!fly && air >= PROG_NOGRAV && this.minDy.getOrDefault(p, 0.0) > -0.3) {
                fly = true; powod = "fly (w powietrzu " + (air / 20) + "s bez opadania)";
            }
        } else {
            // blisko ziemi: zeruj liczniki powietrzne (ale NIE wznos - ten jest niezalezny)
            this.airT.put(p, 0);
            this.hoverT.put(p, 0);
            this.antiGrav.put(p, 0);
            this.airWalk.put(p, 0);
            this.minDy.put(p, 0.0);
            this.lastDy.put(p, dy);
            // ZAPAMIETAJ ostatnia BEZPIECZNA pozycje na ziemi (stoi/idzie po podlodze, nie spada mocno).
            // Do tej pozycji cofniemy gracza przy wykryciu fly (powrot na ziemie, nie w powietrze).
            if (dy > -0.5) {
                Location safe = from.clone();
                safe.setYaw(to.getYaw());
                safe.setPitch(to.getPitch());
                this.ostBezpieczna.put(p, safe);
            }
        }

        if (fly && this.plugin.panelAktywny(CheckType.FLY)) {
            // potwierdzone fly -> alert + wspolny licznik 5/5 + historia (naliczNaruszenie)
            this.plugin.violations().alertRuchBan(p, this.plugin.data(p), CheckType.FLY, powod);
            // AKTYWNE ZAPOBIEGANIE: cofnij gracza do OSTATNIEJ BEZPIECZNEJ POZYCJI NA ZIEMI.
            // Anty-zapetlenie: teleport najwyzej raz na COFNIECIE_COOLDOWN_MS; miedzy - tylko
            // przypnij (zostaw na from), zeby nie migac teleportami. Gdy brak bezpiecznej pozycji
            // albo za daleko - cofnij na from + opadanie (bezpieczne na kazdej wysokosci).
            long nowMs = System.currentTimeMillis();
            Long ost = this.ostCofniecie.get(p);
            boolean wCooldown = ost != null && nowMs - ost < COFNIECIE_COOLDOWN_MS;
            Location safe = this.ostBezpieczna.get(p);
            if (!wCooldown && safe != null && safe.getWorld() == to.getWorld()
                    && safe.distanceSquared(to) <= COFNIECIE_MAX_DYST * COFNIECIE_MAX_DYST) {
                this.ostCofniecie.put(p, nowMs);
                Location cel = safe.clone();
                cel.setYaw(to.getYaw());
                cel.setPitch(to.getPitch());
                e.setTo(cel);
                p.setVelocity(new Vector(0.0, 0.0, 0.0));
            } else {
                // brak/zbyt daleka bezpieczna pozycja albo cooldown: przypnij na from + opadanie
                e.setTo(from.clone());
                p.setVelocity(new Vector(0.0, -0.5, 0.0));
            }
            this.wznos.put(p, Math.max(0, PROG_WZNOS - 1));
            this.antiGrav.put(p, Math.max(0, PROG_ANTIGRAV - 2));
            this.hoverT.put(p, Math.max(0, PROG_HOVER - 6));
            this.airT.put(p, Math.max(0, PROG_NOGRAV - 6));
            this.airWalk.put(p, Math.max(0, PROG_AIRWALK - 3));
        }
    }

    private boolean pomijaj(Player p) {
        // LEGALNE LATANIE: Creative/Spectator pomijane (maja wbudowany lot) - nie cofamy ich
        org.bukkit.GameMode gm = p.getGameMode();
        if (gm == org.bukkit.GameMode.CREATIVE || gm == org.bukkit.GameMode.SPECTATOR) return true;
        // Staff/zaufani z uprawnieniem bypass (np. /fly z innego pluginu) - pomijani.
        if (BellHubAC.bypass(p)) return true;
        // UWAGA: w SURVIVAL/ADVENTURE NIE pomijamy po isFlying()/getAllowFlight()!
        // Fly-cheaty wlasnie wlaczaja te zdolnosc (abilities packet), wiec wczesniejsze
        // pomijanie ich = fly byl niewidoczny. Lot creative/spectator juz wylaczony wyzej,
        // a legalny /fly staffa laduje pod bypass. Elytra (gliding) nadal pomijana.
        if (p.isGliding()) return true;
        if (p.isInsideVehicle()) return true;
        if (p.isRiptiding()) return true;
        if (p.getNoDamageTicks() > 0) return true;
        if (p.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        if (p.hasPotionEffect(PotionEffectType.SLOW_FALLING)) return true;
        if (p.isInWater() || p.isInLava()) return true;
        if (this.plugin.lagging()) return true;
        // custom-knock / eventowki serwera (lod na patyku, hak, bomba) - launch nie jest cheatem
        if (this.plugin.violations().podEventowka(this.plugin.data(p))) return true;
        // sasiad z lewitacja = ktos obok uzyl lodu na patyku, moze nas tez wyrzucic
        for (org.bukkit.entity.Entity ent : p.getNearbyEntities(6.0, 6.0, 6.0)) {
            if (ent instanceof org.bukkit.entity.LivingEntity) {
                org.bukkit.entity.LivingEntity le = (org.bukkit.entity.LivingEntity) ent;
                if (le.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
            }
        }
        return false;
    }

    /** Odleglosc od nog do najblizszego solidnego bloku w dol. Duza = w powietrzu. NIE ufa onGround. */
    private double lukaPodNogami(Location loc) {
        Material feet = loc.getBlock().getType();
        if (this.climb(feet)) return 0.0;
        Material glowa = loc.clone().add(0, 1, 0).getBlock().getType();
        if (this.climb(glowa)) return 0.0;
        double[] offx = {-0.3, 0.0, 0.3};
        double[] offz = {-0.3, 0.0, 0.3};
        for (double d = 0.0; d <= SKAN_DOL; d += 0.25) {
            for (double ox : offx) {
                for (double oz : offz) {
                    int bx = (int) Math.floor(loc.getX() + ox);
                    int by = (int) Math.floor(loc.getY() - 0.02 - d);
                    int bz = (int) Math.floor(loc.getZ() + oz);
                    Block b = loc.getWorld().getBlockAt(bx, by, bz);
                    Material m = b.getType();
                    if (m.isSolid() || this.climb(m)) return d;
                }
            }
        }
        return SKAN_DOL + 1.0;
    }

    private boolean climb(Material m) {
        String n = m.name();
        return n.equals("LADDER") || n.contains("VINE") || n.contains("SCAFFOLDING")
                || n.contains("TWISTING_VINES") || n.contains("WEEPING_VINES");
    }
}
