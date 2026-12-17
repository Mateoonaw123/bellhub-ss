package pl.bellhub.ac;

import org.bukkit.Location;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.bellhub.ac.check.CheckType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Wszystko, co antycheat pamieta o jednym graczu. */
public final class PlayerData {

    public record Snapshot(long timeMs, BoundingBox box) {}

    public record PendingHitbox(Vector eye, List<BoundingBox> boxes, int deadlineTick, String victim) {}

    public final UUID uuid;
    public boolean banned;
    public boolean lastBlatant;
    public final ArrayDeque<Long> blatantHits = new ArrayDeque<>();
    public long lastTimerFlag;

    // --- punkty naruszen ---
    public final Map<CheckType, Double> vl = new EnumMap<>(CheckType.class);
    public final Map<CheckType, Double> buffer = new EnumMap<>(CheckType.class);
    public final Map<CheckType, Set<Integer>> punished = new EnumMap<>(CheckType.class);
    public final Map<CheckType, Long> lastAlert = new EnumMap<>(CheckType.class);
    public final Map<CheckType, Long> lastCounted = new EnumMap<>(CheckType.class);

    // --- historia pozycji (do reach / hitbox) ---
    public final ArrayDeque<Snapshot> history = new ArrayDeque<>();

    // --- ruch ---
    public Location lastLoc;
    public Location lastGroundLoc;
    public int lastGroundTick = -1000;
    public int invMoveCheckTick = -1;
    public Location invMoveFrom;
    public int invMoveCount;
    public int invMoveCountTick = -1000;
    public int exemptUntil;          // teleport, join, respawn, zmiana swiata
    public int velocityExemptUntil;  // odrzut, wybuchy, wind charge
    public int specialUntil;         // woda, drabiny, slime...
    public int iceUntil;
    public int ceilingUntil;
    public int vehicleUntil;
    public int glideUntil;
    public final ArrayDeque<Double> horizontal = new ArrayDeque<>();

    // --- timer ---
    public long lastMovePacket;
    public double timerBalance;

    // --- fly ---
    public int airTicks;
    public double airStartY;
    public double airMaxY;
    public int risingTicks;
    public int hoverTicks;
    public final ArrayDeque<Double> airYs = new ArrayDeque<>();
    public boolean attackedInAir;

    // --- nofall ---
    public double pendingFall;
    public int pendingFallTick;
    public boolean fallDamaged;
    public int lastDamagedTick;

    // --- velocity / antikb ---
    public Vector pendingVelocity;
    public int velocityEndTick;
    public double velocityBest;

    // --- klikanie ---
    public final ArrayDeque<Long> clicks = new ArrayDeque<>();
    public final List<Long> intervals = new ArrayList<>();
    public long lastClick;
    public boolean digging;
    public long lastDig;
    public long lastCpsFlag;

    // --- elytra / komar ---
    public final ArrayDeque<Long> boosts = new ArrayDeque<>();
    public final ArrayDeque<double[]> glide = new ArrayDeque<>();
    public long lastBoostFlag;
    public long lastBoostMs;
    public int komarTarget = -1;
    public int komarTargetTick = -1000;
    public double komarAz = Double.NaN;
    public final ArrayDeque<double[]> komarOrbit = new ArrayDeque<>(); // {tick, zmiana kata}
    public final ArrayDeque<Boolean> komarLock = new ArrayDeque<>();
    public org.bukkit.util.Vector komarPrevToTarget;
    public org.bukkit.util.Vector komarSnapDir;
    public int komarSnapTick = -1000;
    public int komarBlockUntil = -1000;
    public int komarSnapBacks;
    // --- aim (silent rotations) ---
    public final ArrayDeque<Double> aimPitch = new ArrayDeque<>();
    public int aimGcdFails;
    public int aimTarget = -1;
    public int aimTargetTick = -1000;
    public final ArrayDeque<Boolean> aimLock = new ArrayDeque<>();
    public org.bukkit.util.Vector aimPrevToTarget;
    public org.bukkit.util.Vector aimSnapDir;
    public int aimSnapTick = -1000;
    public int aimSnapBacks;
    public int aimSnapBackTick = -1000;
    public int aimBlockUntil = -1000;
    public long lastAimFlag;
    // --- walka: trigger / swap / sciana ---
    public int lastSwingTick = -1000;
    public java.lang.ref.WeakReference<org.bukkit.entity.LivingEntity> trigTarget;
    public int trigTargetTick = -1000;
    public int trigOnSince = -1;
    public final ArrayDeque<Integer> trigDelays = new ArrayDeque<>();
    public int trigBlockUntil = -1000;
    public int prevSlot = -1;
    public int slotTick = -1000;
    public int swapHitTick = -1000;
    public int swapFromSlot = -1;
    public String swapWeapon = "";
    public int swapCount;
    public int swapCountTick = -1000;
    public int swapBlockUntil = -1000;
    public int wallCount;
    public int wallTick = -1000;
    public int komarSnapBackTick = -1000;
    public long lastKomarFlag;

    // --- noslow ---
    public final ArrayDeque<Location> noSlowPath = new ArrayDeque<>();
    public String noSlowMode;

    // --- bloki ---
    public final ArrayDeque<Long> places = new ArrayDeque<>();
    public long lastPlaceFlag;
    public Vector prevPlaceDir;

    // --- swiat / ekwipunek ---
    public Location breakBlock;
    public int breakStartTick;
    public int breakTick;
    public int breaksThisTick;
    public int lastBreakTick;
    public boolean lastBreakSlow;
    public float breakSpeedStart;
    public Vector prevBreakDir;
    public long containerOpened;
    public int totemPopTick;
    public long totemPopMs;
    public int runningTicks;
    public int waterWalkTicks;
    public boolean wasGround;
    public int ticksOffGround;
    public double lastDx, lastDz;
    public Vector prevLookDir, curLookDir;
    public int waterTicks;
    public final ArrayDeque<Double> waterHorizontal = new ArrayDeque<>();
    public final List<Integer> pendingSwings = new ArrayList<>();

    // --- walka ---
    public int lastAttackTick = -1;
    public int lastAttackEntity = -1;
    public double lastAttackYaw;
    public final List<PendingHitbox> pendingHitboxes = new ArrayList<>();

    public PlayerData(UUID uuid) {
        this.uuid = uuid;
    }

    public double vl(CheckType type) {
        return vl.getOrDefault(type, 0.0);
    }

    public double addBuffer(CheckType type, double amount) {
        double value = Math.max(0, buffer.getOrDefault(type, 0.0) + amount);
        buffer.put(type, value);
        return value;
    }

    public void setBuffer(CheckType type, double value) {
        buffer.put(type, value);
    }

    public void resetAir(double y) {
        airTicks = 0;
        airStartY = y;
        airMaxY = y;
        risingTicks = 0;
        hoverTicks = 0;
        airYs.clear();
        attackedInAir = false;
    }

    public void resetMovement() {
        horizontal.clear();
        pendingVelocity = null;
        if (lastLoc != null) resetAir(lastLoc.getY());
    }

    public void resetViolations() {
        vl.clear();
        buffer.clear();
        punished.clear();
        banned = false;
        blatantHits.clear();
    }
}
