package pl.bellhub.ac.check;

public enum CheckType {
    REACH("reach", "Reach"),
    HITBOX("hitbox", "KillAura (Hitbox)"),
    MULTIAURA("multiaura", "KillAura (Multi)"),
    AUTOCLICKER("autoclicker", "AutoClicker"),
    SPEED("speed", "Speed"),
    FLY("fly", "Fly"),
    NOFALL("nofall", "NoFall"),
    VELOCITY("velocity", "AntiKB"),
    ELYTRA("elytra", "Elytra (Komar)"),
    NOSLOW("noslow", "NoSlow"),
    TIMER("timer", "Timer"),
    FASTPLACE("fastplace", "FastPlace"),
    SCAFFOLD("scaffold", "Scaffold"),
    NUKER("nuker", "Nuker"),
    GHOSTHAND("ghosthand", "GhostHand"),
    CHESTSTEALER("cheststealer", "ChestStealer"),
    AUTOTOTEM("autototem", "AutoTotem"),
    INVMOVE("inventorymove", "InventoryMove"),
    STEP("step", "Step"),
    WATERWALK("waterwalk", "WaterWalk / Jesus"),
    NOSWING("noswing", "NoSwing"),
    CRITICALS("criticals", "Criticals"),
    WATERSPEED("waterspeed", "WaterSpeed"),
    STRAFE("strafe", "Strafe"),
    AIM("aim", "KillAura (Silent Aim)"),
    TRIGGERBOT("triggerbot", "TriggerBot"),
    WEAPONSWAP("weaponswap", "ShieldBreaker / MaceSwap"),
    WALLHIT("wallhit", "KillAura (przez sciane)");

    private final String key;
    private final String display;

    CheckType(String key, String display) {
        this.key = key;
        this.display = display;
    }

    public String key() { return key; }
    public String display() { return display; }
}
