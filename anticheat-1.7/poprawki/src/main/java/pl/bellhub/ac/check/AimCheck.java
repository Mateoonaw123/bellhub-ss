package pl.bellhub.ac.check;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import pl.bellhub.ac.BellHubAC;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.PlayerData.Klatka;
import pl.bellhub.ac.PlayerData.Snapshot;
import pl.bellhub.ac.Settings.CheckSettings;

public final class AimCheck implements Listener {
   // 18.12 Mateusz: wykrywacz zamrozonego aima (aimlock/triggerbot) z nagrania cheatera.
   // Stan per gracz: {ostatni yaw, licznik zamrozonych klatek z rzedu}. WeakHashMap = bez wyciekow.
   private final java.util.Map<PlayerData, double[]> aimlockStan = new java.util.WeakHashMap<>();
   // Ile klatek yaw musi byc IDENTYCZNY co do bitu w aktywnej walce, zeby zglosic (ok. 20 klatek = 1s).
   private static final int AIMLOCK_PROG = 60;
   private static final double MIN_STEP = 0.001;
   private final BellHubAC plugin;

   public AimCheck(BellHubAC bellHubAC) {
      this.plugin = bellHubAC;
   }

   private boolean active(Player player) {
      CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
      return checkSettings.enabled
         && player.getGameMode() != GameMode.CREATIVE
         && player.getGameMode() != GameMode.SPECTATOR
         && !BellHubAC.bypass(player)
         && player.getPing() <= this.plugin.settings().maxPing;
   }

   @EventHandler(
      priority = EventPriority.MONITOR,
      ignoreCancelled = true
   )
   public void onLook(PlayerMoveEvent playerMoveEvent) {
      Player player = playerMoveEvent.getPlayer();
      float f = playerMoveEvent.getFrom().getPitch();
      float f2 = playerMoveEvent.getTo().getPitch();
      double d = Math.abs(Sledzenie.wrap((double)(playerMoveEvent.getTo().getYaw() - playerMoveEvent.getFrom().getYaw())));
      double d2 = (double)Math.abs(f2 - f);
      if ((!(d < 0.01) || !(d2 < 0.01)) && this.active(player)) {
         CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
         if (checkSettings.b("gcd-enabled", true)) {
            PlayerData playerData = this.plugin.data(player);
            int n = Bukkit.getCurrentTick();
            boolean bl = n - playerData.aimTargetTick <= 60;
            if (d2 >= 0.01 && d2 <= 20.0 && (double)Math.abs(f2) <= 89.5 && (double)Math.abs(f) <= 89.5) {
               this.step(player, playerData, n, bl, bl ? playerData.aimPitch : playerData.aimPitchCalm, d2, false, checkSettings);
            }

            if (d >= 0.01 && d <= 12.0) {
               this.step(player, playerData, n, bl, bl ? playerData.aimYaw : playerData.aimYawCalm, d, true, checkSettings);
            }
         }
      }
   }

   private void step(Player player, PlayerData playerData, int n, boolean bl, ArrayDeque<Double> arrayDeque, double d, boolean bl2, CheckSettings checkSettings) {
      arrayDeque.addLast(d);
      if (arrayDeque.size() >= (int)checkSettings.d("gcd-samples", 25.0)) {
         boolean bl3 = mouseStep(arrayDeque) > 0.0;
         arrayDeque.clear();
         int n2 = bl2 ? 1 : 0;
         if (!bl) {
            playerData.aimClean[n2] = bl3 ? Math.min(20, playerData.aimClean[n2] + 1) : 0;
         } else if (bl3) {
            playerData.aimFails[n2] = Math.max(0, playerData.aimFails[n2] - 1);
         } else {
            int n5;
            playerData.aimFails[n2] = n5 = playerData.aimFails[n2] + 1;
            int n7 = (int)Math.max(6.0, checkSettings.d("gcd-fails", 3.0));
            boolean bl4 = playerData.aimClean[n2] >= 4;
            this.plugin
               .debug(
                  player,
                  "<red>[aim] obroty w "
                     + (bl2 ? "bok" : "pionie")
                     + " nie pasują do myszki (licznik "
                     + n5
                     + "/"
                     + n7
                     + (bl4 ? ", poza walką pasują" : "")
                     + ")"
               );
            if (n5 >= n7) {
               playerData.aimFails[n2] = 0;
               if (bl4) {
                  this.flag(player, playerData, n, "aim assist: w walce obroty nie są z myszki", true);
               } else if (!bl2) {
                  this.flag(player, playerData, n, "obroty bez kroku myszki (wyliczane przez cheata)", false);
               }
            }
         }
      }
   }

   static double[][] cele(PlayerData playerData) {
      double[][] dArrayArray = new double[Math.min(11, playerData.history.size())][];
      Iterator<Snapshot> iterator = playerData.history.descendingIterator();

      for (int i = 0; i < dArrayArray.length; i++) {
         BoundingBox boundingBox = iterator.next().box();
         dArrayArray[i] = new double[]{boundingBox.getCenterX(), boundingBox.getCenterZ()};
      }

      return dArrayArray;
   }

   private void assist(Player player, PlayerData playerData, LivingEntity livingEntity, int n) {
      CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
      if (checkSettings.b("assist-enabled", true) && livingEntity instanceof Player player2) {
         double[][] dArray = cele(this.plugin.data(player2));
         Location location = player.getLocation();
         double d = Math.hypot(location.getX() - player2.getX(), location.getZ() - player2.getZ());
         if (!(d < 1.5) && !(d > 6.0)) {
            int n2 = playerData.aimAssist
               .tick(
                  location.getX(),
                  location.getZ(),
                  (double)location.getYaw(),
                  dArray,
                  checkSettings.d("assist-min-move", 3.0),
                  checkSettings.d("assist-error", 0.8)
               );
            if (n2 >= 0 && n % 20 == 0) {
               this.plugin.debug(player, "<gray>[aim] dokładność w ruchu: " + n2 + "/" + playerData.aimAssist.prob());
            }

            if ((double)n2 >= Math.max(57.0, checkSettings.d("assist-hits", 54.0))) {
               playerData.aimAssist.reset();
               this.flag(player, playerData, n, "aim assist: celownik klei się do gracza (" + n2 + "/" + playerData.aimAssist.prob() + ")", true);
            }
         } else {
            playerData.aimAssist.przerwa();
         }
      }
   }

   static double mouseStep(Collection<Double> collection) {
      double[] dArray = collection.stream().mapToDouble(Double::doubleValue).sorted().toArray();

      double d;
      for (int i = 0; i < Math.min(3, dArray.length); i++) {
         for (int j = 1; j <= 20 && !((d = dArray[i] / (double)j) < 0.001); j++) {
            int n = 0;

            for (double d2 : dArray) {
               double d3 = d2 / d;
               if (Math.abs(d3 - Math.rint(d3)) < 0.05) {
                  n++;
               }
            }

            if ((double)n >= 0.85 * (double)dArray.length) {
               return d;
            }
         }
      }

      return -1.0;
   }

   public boolean onAttack(Player player, PlayerData playerData, LivingEntity livingEntity, int n) {
      if (!this.active(player)) {
         return false;
      } else {
         CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
         if (playerData.aimTarget != livingEntity.getEntityId()) {
            playerData.aimTarget = livingEntity.getEntityId();
            playerData.aimLock.clear();
            playerData.aimPrevToTarget = null;
            playerData.aimAssist.reset();
         }

         playerData.aimTargetTick = n;
         boolean bl = false;
         if (!player.isGliding() && playerData.curLookDir != null) {
            Vector vector = player.getEyeLocation().getDirection();
            double d2 = Math.toDegrees((double)vector.angle(playerData.curLookDir));
            if (d2 >= Math.max(80.0, checkSettings.d("snap-angle", 45.0))) {
               playerData.aimSnapDir = vector.clone();
               playerData.aimSnapTick = n;
               this.plugin.debug(player, "<yellow>[aim] celownik skoczył na cel o " + (int)d2 + "° przy ciosie");
               if (d2 >= Math.max(150.0, checkSettings.d("snap-cancel-angle", 90.0)) && playerData.aimSnapBacks > 0 && n - playerData.aimSnapBackTick <= 200) {
                  bl = true;
                  this.plugin.debug(player, "<red>[aim] cios zablokowany (skok celownika " + (int)d2 + "°)");
               }
            }
         }

         if (n < playerData.aimBlockUntil) {
            bl = true;
            this.plugin.debug(player, "<red>[aim] cios zablokowany (wykryta aura)");
         }

         return bl;
      }
   }

   private void flag(Player player, PlayerData playerData, int n, String string, boolean bl) {
      CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
      long l = System.currentTimeMillis();
      if (l - playerData.lastAimFlag >= 1000L) {
         playerData.lastAimFlag = l;
         this.plugin.violations().flag(player, playerData, CheckType.AIM, string, bl);
      }
   }

   private void reakcja(Player player, PlayerData playerData, int n, boolean bl) {
      CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
      Player player3 = null;
      if (checkSettings.b("reaction-enabled", true)
         && this.active(player)
         && !bl
         && n - playerData.hitTick <= 60
         && (!player.isGliding() || this.plugin.debugging(player))) {
         for (Player player22 : player.getWorld().getPlayers()) {
            if (player22.getEntityId() == playerData.hitEntity) {
               player3 = player22;
               break;
            }
         }
      }

      int n2 = player3 == null ? -1 : player3.getEntityId();
      if (n2 != playerData.aimCel) {
         playerData.aimCel = n2;
         playerData.klatki.clear();
         playerData.reakcja.przerwa();
         playerData.reakcjaPoz = null;
         double[] stReset = this.aimlockStan.get(playerData);
         if (stReset != null) {
            stReset[0] = Double.NaN;
            stReset[1] = 0.0;
         }
      }

      if (player3 != null) {
         ArrayList<Snapshot> player22h = new ArrayList<>(this.plugin.data(player3).history);
         int n4 = this.plugin.tickNow();

         for (Klatka klatka = playerData.klatki.poll(); klatka != null; klatka = playerData.klatki.poll()) {
            if (klatka.widok().cel() == n2) {
               double[] dArray2 = Widok.pozycja(klatka.widok(), arg_0 -> cfrL_reakcja_0(player22h, n4, arg_0), n4);
               double[] dArray = playerData.reakcjaPoz;
               playerData.reakcjaPoz = dArray2;
               double d = dArray2 == null ? 0.0 : Math.hypot(dArray2[0] - klatka.x(), dArray2[2] - klatka.z());
               Klatka klatka2 = playerData.reakcjaKlatka;
               playerData.reakcjaKlatka = klatka;
               if (dArray != null && klatka2 != null && !(d < 0.5) && !(d > 6.0)) {
                  double d2 = kat(dArray2, klatka);
                  double d3 = kat(dArray, klatka);
                  double d4 = kat(dArray, klatka2);
                  playerData.reakcja.tick((double)klatka.yaw(), d2, d3, d4);
                  if (this.plugin.debugging(player)) {
                     this.nagraj(player, playerData, (double)klatka.yaw(), d2, d3, d4, d);
                  }
                  // --- wykrywacz zamrozonego aima (aimlock/triggerbot) ---
                  // W aktywnej walce (cel 0.5-6 kratek, swiezy cios) yaw NIE MOZE byc identyczny co do bitu
                  // przez wiele klatek - czlowiek zawsze mikro-drga. Tylko ALERT (bez bana), bo alt-tab bywa podobny.
                  double yawTeraz = (double)klatka.yaw();
                  double[] st = this.aimlockStan.computeIfAbsent(playerData, k -> new double[]{Double.NaN, 0.0});
                  if (st[0] == yawTeraz) {
                     st[1] += 1.0;
                     if (st[1] >= (double)AIMLOCK_PROG) {
                        this.plugin.violations().alertOnly(player, playerData, CheckType.AIMLOCK,
                           "celownik zamrozony co do tysiecznej " + (int)st[1] + " klatek w walce (mozliwy aimlock/trigger - sprawdz)");
                        st[1] = 0.0;
                     }
                  } else {
                     st[0] = yawTeraz;
                     st[1] = 1.0;
                  }
               } else {
                  playerData.reakcja.przerwa();
                  double[] st = this.aimlockStan.get(playerData);
                  if (st != null) {
                     st[0] = Double.NaN;
                     st[1] = 0.0;
                  }
               }
            }
         }

         if (n % 20 == 0) {
            double d = playerData.reakcja.wzor();
            if (d >= Math.max(0.995, checkSettings.d("formula", 0.99))) {
               playerData.reakcja.reset();
               playerData.reakcjaPoz = null;
               this.flag(player, playerData, n, "aim assist: celownik prowadzony przez program", true);
            } else if (playerData.reakcja.ile() >= 100) {
               double[] dArray = playerData.reakcja.wynik();
               this.plugin
                  .debug(
                     player,
                     "<gray>[aim] reakcja: "
                        + Math.round(dArray[0] * 100.0)
                        + "% od razu, pewność "
                        + (double)Math.round(dArray[1] * 10.0) / 10.0
                        + ", wzór "
                        + (double)Math.round(d * 1000.0) / 1000.0
                  );
               if (!(dArray[1] < Math.max(12.0, checkSettings.d("reaction-certainty", 8.0))) && !(dArray[0] < checkSettings.d("reaction-part", 0.5))) {
                  playerData.reakcja.reset();
                  playerData.reakcjaPoz = null;
                  this.flag(player, playerData, n, "aim assist: celownik reaguje szybciej niż człowiek", true);
               }
            }
         }
      }
   }

   private void nagraj(Player player, PlayerData playerData, double d, double d2, double d3, double d4, double d5) {
      playerData.nagranie.append(String.format(Locale.US, "%d;%.3f;%.3f;%.3f;%.3f;%.2f%n", this.plugin.tickNow(), d, d2, d3, d4, d5));
      if (playerData.nagranie.length() >= 800) {
         String string = playerData.nagranie.toString();
         String string2 = player.getName().replaceAll("[^A-Za-z0-9_]", "_");
         playerData.nagranie.setLength(0);
         Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
            try {
               Path path = this.plugin.getDataFolder().toPath().resolve("nagrania").resolve(string2 + ".csv");
               Files.createDirectories(path.getParent());
               if (Files.exists(path) && Files.size(path) > 5000000L) {
                  return;
               }

               Files.writeString(path, string, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException var4) {
               this.plugin.getLogger().warning("Nie zapisano nagrania: " + var4.getMessage());
            }
         });
      }
   }

   private static double kat(double[] dArray, Klatka klatka) {
      return Math.toDegrees(Math.atan2(-(dArray[0] - klatka.x()), dArray[2] - klatka.z()));
   }

   public void tick(Player player, PlayerData playerData, int n, boolean bl2) {
      this.reakcja(player, playerData, n, bl2);
      if (this.active(player) && !bl2 && n - playerData.aimTargetTick <= 60) {
         CheckSettings checkSettings = this.plugin.settings().check(CheckType.AIM);
         Vector vector = player.getLocation().getDirection();
         if (playerData.aimSnapDir != null && n - playerData.aimSnapTick >= 1) {
            double d2 = Math.toDegrees((double)vector.angle(playerData.aimSnapDir));
            if (d2 >= Math.max(80.0, checkSettings.d("snap-angle", 45.0)) * 0.75) {
               if (n - playerData.aimSnapBackTick > 200) {
                  playerData.aimSnapBacks = 0;
               }

               playerData.aimSnapBackTick = n;
               int n2 = ++playerData.aimSnapBacks;
               int n3 = (int)Math.max(5.0, checkSettings.d("snap-backs", 3.0));
               this.plugin.debug(player, "<red>[aim] celownik wrócił po ciosie o " + (int)d2 + "° (licznik " + n2 + "/" + n3 + ")");
               if (n2 >= n3) {
                  playerData.aimSnapBacks = 0;
                  this.flag(player, playerData, n, "celownik skacze na cel tylko na cios (silent aim)", true);
               }
            }

            playerData.aimSnapDir = null;
         }

         if (player.isGliding()) {
            playerData.aimPrevToTarget = null;
         } else {
            Entity entity = null;

            for (Entity entity2 : player.getNearbyEntities(7.0, 7.0, 7.0)) {
               if (entity2.getEntityId() == playerData.aimTarget) {
                  entity = entity2;
                  break;
               }
            }

            LivingEntity livingEntity;
            if (entity instanceof LivingEntity && !(livingEntity = (LivingEntity)entity).isDead()) {
               this.assist(player, playerData, livingEntity, n);
               Vector vector2 = livingEntity.getBoundingBox().getCenter().subtract(player.getEyeLocation().toVector());
               double d3 = vector2.length();
               if (!(d3 < 1.0) && !(d3 > 6.0)) {
                  Vector vector3 = vector2.normalize();
                  if (playerData.aimPrevToTarget != null) {
                     double d2 = Math.toDegrees((double)vector3.angle(playerData.aimPrevToTarget));
                     if (d2 >= checkSettings.d("lock-min-target-move", 5.0)) {
                        double d4 = Math.toDegrees((double)vector.angle(vector3));
                        playerData.aimLock.addLast(d4 <= Math.min(1.0, checkSettings.d("lock-max-error", 1.5)));

                        while (playerData.aimLock.size() > 20) {
                           playerData.aimLock.removeFirst();
                        }

                        long l = playerData.aimLock.stream().filter(bl -> bl).count();
                        if (playerData.aimLock.size() >= 15 && (double)l >= Math.max(14.0, checkSettings.d("lock-ticks", 12.0))) {
                           playerData.aimLock.clear();
                           this.flag(player, playerData, n, "celownik przyklejony do środka celu (" + l + " ticków)", true);
                        }
                     }
                  }

                  playerData.aimPrevToTarget = vector3;
               } else {
                  playerData.aimPrevToTarget = null;
               }
            } else {
               playerData.aimPrevToTarget = null;
            }
         }
      } else {
         playerData.aimLock.clear();
         playerData.aimPrevToTarget = null;
         playerData.aimSnapDir = null;
      }
   }

   private static double[] cfrL_reakcja_0(ArrayList arrayList, int n, int n2) {
      int n3 = arrayList.size() - 1 - (n - n2);
      if (n3 >= 0 && n3 < arrayList.size()) {
         BoundingBox boundingBox = ((Snapshot)arrayList.get(n3)).box();
         return new double[]{boundingBox.getCenterX(), boundingBox.getMinY(), boundingBox.getCenterZ()};
      } else {
         return null;
      }
   }
}
