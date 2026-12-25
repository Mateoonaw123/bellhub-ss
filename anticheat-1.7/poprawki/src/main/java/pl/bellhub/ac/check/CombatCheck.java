package pl.bellhub.ac.check;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.ComplexEntityPart;
import org.bukkit.entity.ComplexLivingEntity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import pl.bellhub.ac.Vexorac;
import pl.bellhub.ac.PlayerData;
import pl.bellhub.ac.util.Collision;

public final class CombatCheck implements Listener {
   private final Vexorac plugin;
   private int zgodne = 20;
   /** Kamera, która przyszła zaraz po właśnie sprawdzanym ciosie (null, gdy gracz nie ruszył myszą). */
   private Vector poCiosie;
   private int niezgodne;
   private boolean ostrzezone;

   public CombatCheck(Vexorac var1) {
      this.plugin = var1;
   }

   @EventHandler(
      priority = EventPriority.HIGH,
      ignoreCancelled = true
   )
   public void onAttack(EntityDamageByEntityEvent var1) {
      if (var1.getDamager() instanceof Player var2) {
         if (Bukkit.getCurrentTick() < this.plugin.data(var2).hitBlockUntil && !Vexorac.bypass(var2)) {
            var1.setCancelled(true);
            this.debug(var2, "<red>cios zablokowany (chwilę temu wykryty cheat)");
         }

         if (var1.getCause() == DamageCause.ENTITY_ATTACK) {
            if (var1.getEntity() instanceof LivingEntity var26) {
               if (var2.getGameMode() == GameMode.CREATIVE || var2.getGameMode() == GameMode.SPECTATOR) {
                  this.debug(var2, "<gray>pominięty: jesteś w kreatywie");
               } else if (Vexorac.bypass(var2)) {
                  this.debug(var2, "<gray>pominięty: masz vexorac.bypass");
               } else {
                  PlayerData var27 = this.plugin.data(var2);
                  int var5 = Bukkit.getCurrentTick();
                  if (var27.realHit(var26.getEntityId(), var5)) {
                     var27.attackedInAir = true;
                     if (this.checkMultiAura(var2, var27, var26, var5)) {
                        var1.setCancelled(true);
                     }

                     if (this.plugin.elytraCheck() != null && this.plugin.elytraCheck().onGlideAttack(var2, var27, var26, var5)) {
                        var1.setCancelled(true);
                     }

                     if (this.plugin.aimCheck() != null && this.plugin.aimCheck().onAttack(var2, var27, var26, var5)) {
                        var1.setCancelled(true);
                     }

                     pl.bellhub.ac.Settings.CheckSettings var6 = this.plugin.settings().check(CheckType.CRITICALS);
                     if (var6.enabled
                        && var1.isCritical()
                        && var27.ticksOffGround < 3
                        && !var2.isClimbing()
                        && !var2.isInWater()
                        && var5 >= var27.specialUntil
                        && !var2.isInsideVehicle()) {
                        double var7 = var27.addBuffer(CheckType.CRITICALS, 1.0);
                        if (var7 >= 3.0) {
                           var27.setBuffer(CheckType.CRITICALS, 1.0);
                           this.plugin.violations().flag(var2, var27, CheckType.CRITICALS, "zadaje krytyka bez skoku");
                        }
                     } else if (var1.isCritical()) {
                        var27.addBuffer(CheckType.CRITICALS, -0.5);
                     }

                     if (this.plugin.settings().check(CheckType.NOSWING).enabled) {
                        var27.pendingSwings.add(var5 + 3 + this.plugin.ping(var2) / 100);
                     }

                     if (!(var26 instanceof Player)) {
                        String var28 = this.skipReason(var26);
                        if (var28 != null) {
                           this.debug(var2, "<gray>pominięty mob: " + var28);
                           return;
                        }
                     }

                     if (!var2.isInsideVehicle() && !var26.isInsideVehicle()) {
                        Location var8 = var2.getEyeLocation();
                        Vector var9 = var8.toVector();
                        List var10 = this.candidateBoxes(var2, var26);
                        double var11 = Double.MAX_VALUE;

                        for (BoundingBox var14 : (java.util.List<BoundingBox>)var10) {
                           var11 = Math.min(var11, Collision.distance(var9.getX(), var9.getY(), var9.getZ(), var14));
                        }

                        CombatCheck.Settings var29 = new CombatCheck.Settings(this.plugin, CheckType.REACH);
                        if (var29.enabled()) {
                           AttributeInstance var30 = var2.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
                           double var15 = var30 == null ? 0.0 : Math.max(0.0, var30.getValue() - 3.0);
                           pl.bellhub.ac.KonfigAC var_kf = this.plugin.konfigAC();
                           double var_reachMax = var_kf != null ? var_kf.reachMax : var29.d("max-distance", 3.1);
                           double var17 = var_reachMax + var15 + this.fast(var26);
                           double var19 = var17 + var29.d("leniency", 0.3);
                           String var21 = String.format("bije z %.2f kratki (ping %d)", var11, var2.getPing());
                           if (var11 > var19) {
                              double var22 = var27.addBuffer(CheckType.REACH, 1.0);
                              if (var29.b("cancel-hits", true)) {
                                 var1.setCancelled(true);
                              }

                              if (var22 >= 2.0) {
                                 this.plugin
                                    .violations()
                                    .flag(
                                       var2,
                                       var27,
                                       CheckType.REACH,
                                       var21,
                                       var11 >= var29.d("blatant-distance", 3.6) + var15 + this.fast(var26) || var27.repeat(CheckType.REACH, 60000L) >= 3
                                    );
                              } else {
                                 this.plugin.violations().alertOnly(var2, var27, CheckType.REACH, var21);
                              }
                           } else if (var11 > var17) {
                              boolean var36 = var26 instanceof Player;
                              if (var36 && var29.b("cancel-hits", true)) {
                                 var1.setCancelled(true);
                              }

                              if (var36 && var27.addBuffer(CheckType.REACH, 0.5) >= var29.d("low-reach-hits", 4.0) * 0.5) {
                                 var27.setBuffer(CheckType.REACH, 0.5);
                                 this.plugin
                                    .violations()
                                    .flag(var2, var27, CheckType.REACH, var21 + ", raz za razem", var27.repeat(CheckType.REACH, 60000L) >= 3);
                              } else {
                                 this.plugin.violations().alertOnly(var2, var27, CheckType.REACH, var21 + " - cios zablokowany");
                              }
                           } else {
                              var27.addBuffer(CheckType.REACH, -0.25);
                           }
                        }

                        CombatCheck.Settings var31 = new CombatCheck.Settings(this.plugin, CheckType.HITBOX);
                        this.poCiosie = null;
                        if (var31.enabled() && var26 instanceof Player var32 && this.dokladnie(var2, var27, var32, var9, var31, var5, var1)) {
                           return;
                        }

                        if (var31.enabled() && var11 > (var26 instanceof Player ? 0.3 : 1.0)) {
                           boolean var33 = var26 instanceof Player;
                           pl.bellhub.ac.KonfigAC var_kfh = this.plugin.konfigAC();
                           double var16 = var33
                                   ? (var_kfh != null ? var_kfh.hitboxTolGracz : var31.d("expand-players", 0.04))
                                   : (var_kfh != null ? var_kfh.hitboxTolOgolna : var31.d("expand", 0.2));
                           AttributeInstance var18 = var2.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
                           double var34 = var33 ? 3.4 + (var18 == null ? 0.0 : Math.max(0.0, var18.getValue() - 3.0)) + this.fast(var26) : 7.0;
                           List var35 = var33 ? this.playerHitboxBoxes(var2, (Player)var26) : var10;
                           ArrayList var37 = new ArrayList(var35.size());

                           for (BoundingBox var24 : (java.util.List<BoundingBox>)var35) {
                              var37.add(var24.clone().expand(var16));
                           }

                           World var38 = var33 && this.plugin.settings().check(CheckType.WALLHIT).enabled ? var2.getWorld() : null;
                           // gra wysyła cios przed ruchem myszy z tego samego ticku, więc liczy się też kamera, która przyszła zaraz po ciosie
                           Vector poCiosie = this.poCiosie;
                           boolean var39 = looksAt(var38, var9, var8.getDirection(), var37, var34) || poCiosie != null && looksAt(var38, var9, poCiosie, var37, var34);
                           this.debug(
                              var2,
                              String.format(
                                 "<gray>cios: dystans <white>%.2f</white>, pozycji celu %d, zapas %.2f, celownik na celu: %s",
                                 var11,
                                 var35.size(),
                                 var16,
                                 var39 ? "<green>tak" : "<red>NIE (sprawdzam jeszcze 2 ticki)"
                              )
                           );
                           if (!var39
                              && var31.b("cancel-hits", true)
                              && var27.buffer.getOrDefault(CheckType.HITBOX, 0.0) >= 0.5
                              && var27.curLookDir != null
                              && !looksAt(var38, var9, var27.curLookDir, var37, var34)
                              && (var27.prevLookDir == null || !looksAt(var38, var9, var27.prevLookDir, var37, var34))) {
                              var1.setCancelled(true);
                              this.debug(var2, "<red>cios zablokowany (obok hitboxa)");
                              // 18.12 Mateusz: ludzie bija przez pajeczyny/na powiekszonych hitboxach.
                              // Kazdy taki zablokowany cios (ghost hit) ma sie TERAZ wyswietlac na AC I liczyc do bana.
                              // flag() -> HITBOX jest w ALERTOWE (alert) + POTWIERDZ need=1 (od razu) + liczy sie do 5 wykryc = tempban 7d.
                              // Bramka buffer>=0.5 ponizej chroni przed pojedyncza falszywka (musi byc juz wczesniejszy chybiony cios).
                              // Tu trafiają ciosy, których dokładne sprawdzenie nie objęło (lag, teleport celu), a pozycja celu jest znana co do ticku, nie co do klatki.
                              // Tuż przy krawędzi pokazujemy więc sam alert, do bana liczy się wyraźne pudło albo czwarte takie w minucie.
                              if (tuzObok(var37, var9, var34, var8.getDirection(), var27.curLookDir, poCiosie) && var27.repeat(CheckType.HITBOX, 60000L) < 4) {
                                 this.plugin.violations().alertOnly(var2, var27, CheckType.HITBOX, "trafia tuż obok gracza - cios zablokowany");
                              } else {
                                 this.plugin.violations().flag(var2, var27, CheckType.HITBOX, "trafia obok gracza (powiększony hitbox)");
                              }
                           }

                           if (!var39) {
                              var27.pendingHitboxes
                                 .add(
                                    new PlayerData.PendingHitbox(
                                       var9,
                                       var37,
                                       var5 + 2,
                                       var26 instanceof Player var25 ? var25.getName() : "moba " + var26.getType().name().toLowerCase(),
                                       var34,
                                       var38 != null
                                    )
                                 );
                           } else {
                              var27.addBuffer(CheckType.HITBOX, -0.1);
                           }
                        }
                     } else {
                        this.debug(var2, "<gray>pominięty: pojazd");
                     }
                  }
               }
            }
         }
      }
   }

   /** Czy celownik minął cel o włos (do 15 cm). */
   private static boolean tuzObok(List<BoundingBox> cel, Vector oko, double zasieg, Vector... kierunki) {
      ArrayList<BoundingBox> szersze = new ArrayList<>(cel.size());
      for (BoundingBox b : cel) {
         szersze.add(b.clone().expand(0.15));
      }

      for (Vector k : kierunki) {
         if (k != null && looksAt(null, oko, k, szersze, zasieg)) {
            return true;
         }
      }

      return false;
   }

   private boolean dokladnie(Player var1, PlayerData var2, Player var3, Vector var4, CombatCheck.Settings var5, int var6, EntityDamageByEntityEvent var7) {
      Widok.Strzal var8 = var2.strzal;
      var2.strzal = null;
      this.poCiosie = var8 != null && var8.obrot && var8.cel() == var3.getEntityId() ? dir(var1.getEyeLocation(), var8.yaw, var8.pitch) : null;
      if (var8 != null && var5.b("precise", true) && var6 >= var2.exemptUntil && !this.plugin.lagging() && var8.cel() == var3.getEntityId()) {
         PlayerData var9 = this.plugin.data(var3);
         if (var6 < var9.exemptUntil) {
            return false;
         } else {
            ArrayList var10 = new ArrayList<>(var9.history);
            int var11 = this.plugin.tickNow();
            double[] var12 = Widok.pozycja(var8, var2x -> {
               int var3x = var10.size() - 1 - (var11 - var2x);
               if (var3x >= 0 && var3x < var10.size()) {
                  BoundingBox var4x = ((PlayerData.Snapshot)var10.get(var3x)).box();
                  return new double[]{var4x.getCenterX(), var4x.getMinY(), var4x.getCenterZ()};
               } else {
                  return null;
               }
            }, var11);
            if (var12 == null) {
               return false;
            } else {
               double var13 = var3.getWidth() / 2.0;
               double var15 = var3.getHeight();

               for (int var17 = Math.max(0, var10.size() - 12); var17 < var10.size(); var17++) {
                  var15 = Math.max(var15, ((PlayerData.Snapshot)var10.get(var17)).box().getHeight());
               }

               BoundingBox var35 = new BoundingBox(var12[0] - var13, var12[1], var12[2] - var13, var12[0] + var13, var12[1] + var15, var12[2] + var13);
               AttributeInstance var18 = var1.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
               double var19 = var18 == null ? 3.0 : var18.getValue();
               double var21 = var5.d("precise-margin", 0.03);
               ArrayList var23 = new ArrayList<>(List.of(var4));
               if (var6 - var2.pozaTick < 10) {
                  for (double var27 : new double[]{1.62, 1.27, 0.4}) {
                     var23.add(var4.clone().setY(var1.getLocation().getY() + var27));
                  }
               }

               Location var36 = var1.getEyeLocation();
               ArrayList var37 = new ArrayList<>(List.of(var36.getDirection()));
               if (var8.obrot) {
                  var37.add(dir(var36, var8.yaw, var8.pitch));
                  var37.add(dir(var36, var36.getYaw(), var8.pitch));
               }

               World var38 = this.plugin.settings().check(CheckType.WALLHIT).enabled ? var1.getWorld() : null;
               boolean var39 = trafia(var38, var23, var37, var35, var21, var19 + var21);
               if (trafia(null, var23, var37, ((PlayerData.Snapshot)var10.get(var10.size() - 1)).box(), -0.15, var19)
                  && trafia(null, var23, var37, var35, 0.5, var19 + 0.5)) {
                  if (trafia(null, var23, var37, var35, 0.1, var19 + 0.1)) {
                     this.zgodne++;
                  } else {
                     this.niezgodne++;
                  }

                  if (this.zgodne + this.niezgodne > 400) {
                     this.zgodne /= 2;
                     this.niezgodne /= 2;
                  }
               }

               boolean var28 = (double)this.niezgodne <= (double)this.zgodne * 0.1;
               if (!var28 && this.zgodne + this.niezgodne >= 40 && !this.ostrzezone) {
                  this.ostrzezone = true;
                  this.plugin
                     .getLogger()
                     .warning(
                        "Dokładne hitboxy nie zgadzają się z grą (" + this.niezgodne + "/" + (this.zgodne + this.niezgodne) + "), zostaje zwykłe sprawdzanie."
                     );
               }

               this.debug(
                  var1,
                  "<gray>dokładny hitbox: "
                     + (var39 ? "<green>trafiony" : "<red>OBOK")
                     + "</"
                     + (var39 ? "green" : "red")
                     + "> (zgodność "
                     + this.zgodne
                     + "/"
                     + (this.zgodne + this.niezgodne)
                     + (var28 ? "" : ", jeszcze nie blokuje")
                     + ")"
               );
               if (!var28) {
                  return false;
               } else {
                  boolean var29 = !var39 && trafia(var38, var23, var37, var35, 0.15, var19 + 0.15);
                  var2.obok.addLast(var39 ? 0.0 : (var29 ? 0.6 : 1.0));

                  while (var2.obok.size() > 14) {
                     var2.obok.removeFirst();
                  }

                  if (var39) {
                     return true;
                  } else {
                     if (var5.b("cancel-hits", true)) {
                        var7.setCancelled(true);
                     }

                     double var30 = 0.0;

                     for (double var33 : var2.obok) {
                        var30 += var33;
                     }

                     if (var30 < var5.d("precise-misses", 3.0)) {
                        return true;
                     } else {
                        var2.obok.clear();
                        boolean var40 = trafia(var38, var23, var37, var35, var21, 6.0);
                        boolean var41 = !var40 && trafia(null, var23, var37, var35, var21, var19 + var21);
                        CheckType var34 = var40 ? CheckType.REACH : (var41 ? CheckType.WALLHIT : CheckType.HITBOX);
                        this.plugin
                           .violations()
                           .flag(
                              var1,
                              var2,
                              var34,
                              var40 ? "bije ze zbyt dużej odległości" : (var41 ? "bije przez blok" : (var29 ? "lekko powiększony hitbox" : "bije obok gracza")),
                              var2.repeat(var34, 120000L) >= 2
                           );
                        return true;
                     }
                  }
               }
            }
         }
      } else {
         return false;
      }
   }

   private static Vector dir(Location var0, float var1, float var2) {
      Location var3 = var0.clone();
      var3.setYaw(var1);
      var3.setPitch(var2);
      return var3.getDirection();
   }

   private static boolean trafia(World var0, List<Vector> var1, List<Vector> var2, BoundingBox var3, double var4, double var6) {
      List var8 = List.of(var3.clone().expand(var4));

      for (Vector var10 : var1) {
         for (Vector var12 : var2) {
            if (looksAt(var0, var10, var12, var8, var6)) {
               return true;
            }
         }
      }

      return false;
   }

   public void tick(Player var1, PlayerData var2, int var3) {
      var2.prevLookDir = var2.curLookDir;
      var2.curLookDir = var1.getLocation().getDirection();
      if (!var2.pendingSwings.isEmpty() && var2.pendingSwings.get(0) <= var3) {
         var2.pendingSwings.remove(0);
         double var4 = var2.addBuffer(CheckType.NOSWING, 1.0);
         if (var4 >= 4.0) {
            var2.setBuffer(CheckType.NOSWING, 1.0);
            this.plugin.violations().flag(var1, var2, CheckType.NOSWING, "bije bez machania ręką");
         }
      }

      if (!var2.pendingHitboxes.isEmpty()) {
         Vector var9 = var1.getLocation().getDirection();
         Iterator var5 = var2.pendingHitboxes.iterator();

         while (var5.hasNext()) {
            PlayerData.PendingHitbox var6 = (PlayerData.PendingHitbox)var5.next();
            if (looksAt(var6.wall() ? var1.getWorld() : null, var6.eye(), var9, var6.boxes(), var6.far())) {
               var5.remove();
               var2.addBuffer(CheckType.HITBOX, -0.1);
            } else if (var3 >= var6.deadlineTick()) {
               var5.remove();
               double var7 = var2.addBuffer(CheckType.HITBOX, 1.0);
               this.debug(var1, "<red>cios obok celu</red> <gray>(licznik " + (int)var7 + "/2)");
               if (var7 >= 2.0 && var6.wall() && looksAt(null, var6.eye(), var9, var6.boxes(), var6.far())) {
                  this.plugin
                     .violations()
                     .flag(var1, var2, CheckType.WALLHIT, "bije " + var6.victim() + " przez blok", var2.repeat(CheckType.WALLHIT, 60000L) >= 2);
               } else if (var7 >= 2.0) {
                  this.plugin
                     .violations()
                     .flag(
                        var1,
                        var2,
                        CheckType.HITBOX,
                        "uderzył " + var6.victim() + " nie patrząc na niego",
                        angle(var6, var9) > 60.0 || var2.repeat(CheckType.HITBOX, 60000L) >= 3
                     );
               }
            }
         }
      }
   }

   private boolean checkMultiAura(Player var1, PlayerData var2, LivingEntity var3, int var4) {
      boolean var5 = false;
      CombatCheck.Settings var6 = new CombatCheck.Settings(this.plugin, CheckType.MULTIAURA);
      Vector var7 = var3.getLocation().toVector().subtract(var1.getLocation().toVector());
      double var8 = Math.toDegrees(Math.atan2(-var7.getX(), var7.getZ()));
      if (var6.enabled() && var2.lastAttackTick == var4 && var2.lastAttackEntity != var3.getEntityId()) {
         double var10 = Math.abs(((var8 - var2.lastAttackYaw) % 360.0 + 540.0) % 360.0 - 180.0);
         if (var10 > var6.d("min-angle", 70.0)) {
            var5 = true;
            if (var2.addBuffer(CheckType.MULTIAURA, 1.0) >= 2.0) {
               this.plugin.violations().flag(var1, var2, CheckType.MULTIAURA, String.format("bije 2 cele w jednym ticku (kąt %.0f°)", var10), var10 > 120.0);
            }
         }
      }

      var2.lastAttackTick = var4;
      var2.lastAttackEntity = var3.getEntityId();
      var2.lastAttackYaw = var8;
      return var5;
   }

   private String skipReason(LivingEntity var1) {
      pl.bellhub.ac.Settings.CheckSettings var2 = this.plugin.settings().check(CheckType.HITBOX);
      if (!var2.b("check-mobs", true)) {
         return "check-mobs: false";
      } else if (!(var1 instanceof ComplexLivingEntity) && !(var1 instanceof ComplexEntityPart)) {
         if (var2.section != null && var2.section.getStringList("ignored-mobs").stream().anyMatch(var1x -> var1x.equalsIgnoreCase(var1.getType().name()))) {
            return "na liście ignored-mobs";
         } else if (var1.isInvisible()) {
            return "niewidzialny (custom model)";
         } else if (var1.customName() != null) {
            return "ma własną nazwę (boss / mob z pluginu)";
         } else if (!var1.getPassengers().isEmpty()) {
            return "ma pasażera";
         } else {
            AttributeInstance var3 = var1.getAttribute(Attribute.SCALE);
            return var3 != null && Math.abs(var3.getValue() - 1.0) > 0.001 ? "zmieniony rozmiar" : null;
         }
      } else {
         return "smok";
      }
   }

   private void debug(Player var1, String var2) {
      this.plugin.debug(var1, var2);
   }

   private List<BoundingBox> candidateBoxes(Player var1, LivingEntity var2) {
      ArrayList var3 = new ArrayList();
      long var4 = System.currentTimeMillis();
      long var6 = (long)Math.min(400, this.plugin.ping(var1));
      long var8 = var6 + 250L;
      long var10 = var2 instanceof Player ? Math.max(0L, var6 / 2L - 50L) : 0L;
      ArrayDeque var12 = var2 instanceof Player var13 ? this.plugin.data(var13).history : this.plugin.mobHistory(var2.getEntityId());
      if (var12 != null) {
         for (PlayerData.Snapshot var14 : (java.util.Collection<PlayerData.Snapshot>)var12) {
            long var15 = var4 - var14.timeMs();
            if (var15 <= var8 && var15 >= var10) {
               var3.add(var14.box());
            }
         }
      }

      if (var10 == 0L || var3.isEmpty()) {
         var3.add(var2.getBoundingBox());
      }

      // przy zacieciu lacza gracz widzi cel w miejscu, ktorego w tym oknie czasu moze juz nie byc
      BoundingBox widziany = var2 instanceof Player cel ? this.widziany(var1, cel) : null;
      if (widziany != null) {
         var3.add(widziany);
      }

      if (!(var2 instanceof Player) && var12 == null) {
         var3.add(var2.getBoundingBox().expand(0.6, 0.3, 0.6));
      }

      return var3;
   }

   /** Miejsce, w ktorym bijacy naprawde widzial cel w chwili ciosu, wyliczone z potwierdzonych pakietow. */
   private BoundingBox widziany(Player p, Player cel) {
      Widok.Strzal strzal = this.plugin.data(p).strzal;
      if (strzal == null || strzal.cel() != cel.getEntityId()) {
         return null;
      }

      ArrayList<PlayerData.Snapshot> historia = new ArrayList<>(this.plugin.data(cel).history);
      int teraz = this.plugin.tickNow();
      double[] poz = Widok.pozycja(strzal, tick -> {
         int i = historia.size() - 1 - (teraz - tick);
         if (i < 0 || i >= historia.size()) {
            return null;
         }
         BoundingBox b = historia.get(i).box();
         return new double[]{b.getCenterX(), b.getMinY(), b.getCenterZ()};
      }, teraz);
      if (poz == null) {
         return null;
      }

      double pol = cel.getWidth() / 2.0;
      return new BoundingBox(poz[0] - pol, poz[1], poz[2] - pol, poz[0] + pol, poz[1] + cel.getHeight(), poz[2] + pol);
   }

   private List<BoundingBox> playerHitboxBoxes(Player var1, Player var2) {
      return gdzieWidzi(this.plugin, var1, var2);
   }

   /** Wszystkie miejsca, w ktorych bijacy mogl widziec cel w chwili ciosu. */
   static List<BoundingBox> gdzieWidzi(Vexorac plugin, Player var1, Player var2) {
      ArrayList var3 = new ArrayList();
      long var4 = System.currentTimeMillis();
      // gra podaje ping usredniony z ostatniej minuty, wiec liczy sie tez najmniejszy i najwiekszy zmierzony przed chwila
      Pakiety.Strumien str = plugin.pakiety() == null ? null : plugin.pakiety().strumien(var1);
      int naj = str == null ? -1 : str.pingMin(var4);
      long odPing = naj < 0 ? var1.getPing() : Math.min(naj, var1.getPing());
      long doPing = Math.max(odPing, Math.min(plugin.ping(var1), odPing + 300L));
      long var6 = var4 - (odPing + doPing) / 2L - 100L;
      long var8 = var4 - doPing - 210L;
      long var10 = var4 - odPing + 10L;
      BoundingBox var12 = null;
      long var13 = Long.MAX_VALUE;

      for (PlayerData.Snapshot var16 : plugin.data(var2).history) {
         if (var16.timeMs() >= var8 && var16.timeMs() <= var10) {
            var3.add(var16.box());
         }

         long var17 = Math.abs(var16.timeMs() - var6);
         if (var17 < var13) {
            var13 = var17;
            var12 = var16.box();
         }
      }

      if (var3.isEmpty()) {
         if (var12 != null) {
            var3.add(var12);
         }

         var3.add(var2.getBoundingBox());
      }

      return var3;
   }

   private double fast(LivingEntity var1) {
      if (var1 instanceof Player var2) {
         double var3 = 0.0;
         BoundingBox var5 = null;

         for (PlayerData.Snapshot var7 : this.plugin.data(var2).history) {
            if (var5 != null) {
               var3 = Math.max(var3, var7.box().getCenter().distance(var5.getCenter()));
            }

            var5 = var7.box();
         }

         return var3 <= 0.45 ? 0.0 : Math.min(1.5, var3);
      } else {
         return 0.0;
      }
   }

   private static double angle(PlayerData.PendingHitbox var0, Vector var1) {
      double var2 = 180.0;

      for (BoundingBox var5 : var0.boxes()) {
         Vector var6 = var5.getCenter().subtract(var0.eye());
         if (var6.lengthSquared() < 2.25) {
            return 0.0;
         }

         var2 = Math.min(var2, Math.toDegrees((double)var6.angle(var1)));
      }

      return var2;
   }

   static boolean looksAt(World var0, Vector var1, Vector var2, List<BoundingBox> var3, double var4) {
      double var6 = Double.MAX_VALUE;

      for (BoundingBox var9 : var3) {
         if (var9.contains(var1)) {
            return true;
         }

         RayTraceResult var10 = var9.rayTrace(var1, var2, var4);
         if (var10 != null) {
            var6 = Math.min(var6, var10.getHitPosition().distance(var1));
         }
      }

      if (var6 == Double.MAX_VALUE) {
         return false;
      } else if (var0 != null && !(var6 < 0.1)) {
         RayTraceResult var11 = var0.rayTraceBlocks(var1.toLocation(var0), var2, var6, FluidCollisionMode.NEVER, true);
         if (var11 != null && var11.getHitBlock() != null) {
            double var12 = var11.getHitPosition().distance(var1);
            return var12 < 0.05 || var12 > var6 - 0.1;
         } else {
            return true;
         }
      } else {
         return true;
      }
   }

   private static record Settings(Vexorac plugin, CheckType type) {
      boolean enabled() {
         return this.plugin.settings().check(this.type).enabled;
      }

      double d(String var1, double var2) {
         return this.plugin.settings().check(this.type).d(var1, var2);
      }

      boolean b(String var1, boolean var2) {
         return this.plugin.settings().check(this.type).b(var1, var2);
      }
   }
}
