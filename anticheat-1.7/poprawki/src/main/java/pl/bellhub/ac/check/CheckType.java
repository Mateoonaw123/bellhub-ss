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
   WALLHIT("wallhit", "KillAura (przez sciane)"),
   MULTITASK("multitask", "KillAura (Multitask)"),
   CRYSTAL("crystal", "CrystalAura"),
   ANCHOR("anchor", "AnchorAura"),
   FASTUSE("fastuse", "FastUse"),
   AIRPLACE("airplace", "AirPlace"),
   TELEPORT("teleport", "ClickTP / MaceKill"),
   ELYTRAFLY("elytrafly", "ElytraFly"),
   BOATFLY("boatfly", "BoatFly"),
   FASTCLIMB("fastclimb", "FastClimb"),
   BLINK("blink", "Blink / FakeLag"),
   PACKETSPAM("packetspam", "Spam pakietów"),
   SPIN("spin", "SpinBot"),
   WEBBYPASS("webbypass", "Web Bypass (pajeczyna)"),
   AIMLOCK("aimlock", "KillAura (AimLock / TriggerBot)"),
   SPIDER("spider", "Spider (po scianie)"),
   PHASE("phase", "Phase / NoClip"),
   HIGHJUMP("highjump", "HighJump");

   private final String key;
   private final String display;

   private CheckType(String string2, String string3) {
      this.key = string2;
      this.display = string3;
   }

   public String key() {
      return this.key;
   }

   public String display() {
      return this.display;
   }

   /** Znajdz typ po kluczu (np. "fly"), ignorujac wielkosc liter. null gdy brak. */
   public static CheckType odKlucza(String klucz) {
      if (klucz == null) return null;
      for (CheckType t : values()) {
         if (t.key.equalsIgnoreCase(klucz)) return t;
      }
      try {
         return valueOf(klucz.toUpperCase());
      } catch (IllegalArgumentException e) {
         return null;
      }
   }
}
