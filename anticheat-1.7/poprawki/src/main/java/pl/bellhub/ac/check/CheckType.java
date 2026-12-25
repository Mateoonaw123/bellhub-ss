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
   ELYTRA("elytra", "AntyKomar (elytra)"),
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
   WALLHIT("wallhit", "KillAura (przez ścianę)"),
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
   PACKETSPAM("packetspam", "Crash (spam pakietów)"),
   SPIN("spin", "SpinBot"),
   WEBBYPASS("webbypass", "WebBypass (pajęczyna)"),
   AIMLOCK("aimlock", "KillAura (AimLock / TriggerBot)"),
   SPIDER("spider", "Spider (po ścianie)"),
   PHASE("phase", "Phase / NoClip"),
   HIGHJUMP("highjump", "HighJump"),
   AIRWALK("airwalk", "AirWalk"),
   AUTOTRAP("autotrap", "AutoTrap"),
   AUTOWEB("autoweb", "AutoWeb"),
   SELFTRAP("selftrap", "SelfTrap / Surround"),
   AUTOARMOR("autoarmor", "AutoArmor"),
   SPEEDMINE("speedmine", "SpeedMine / FastBreak"),
   // 1.7.114
   BADPACKETS("badpackets", "BadPackets (niemożliwe pakiety)"),
   PACKETORDER("packetorder", "PacketOrder (cios po ruchu)"),
   SPRINT("sprint", "Sprint / OmniSprint"),
   // 1.7.123
   SPAMMER("spammer", "Spammer (czat)");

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

   /** Krotka, kanoniczna nazwa cheata do alertu [NAZWA] Gracz: X | Check: &lt;to&gt; | Alert: Z/5.
    *  Warianty KillAura skladaja sie do "KillAura", odrzut do "AntiKB" itd. */
   public String nazwaAlert() {
      switch (this) {
         case REACH: return "Reach";
         case HITBOX:
         case MULTIAURA:
         case AIMLOCK: return "KillAura";
         case SPEED: return "Speed";
         case FLY: return "Fly";
         case NOFALL: return "NoFall";
         case VELOCITY: return "AntiKB";
         case TIMER: return "Timer";
         case SPIDER: return "Spider";
         case HIGHJUMP: return "Jump";
         case AIRWALK: return "AirWalk";
         case INVMOVE: return "InventoryMove";
         case BADPACKETS: return "BadPackets";
         case PACKETORDER: return "PacketOrder";
         case PACKETSPAM: return "Crash";
         case SPRINT: return "Sprint";
         case SPAMMER: return "Spammer";
         default: return this.display;
      }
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
