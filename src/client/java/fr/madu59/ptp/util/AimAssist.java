package fr.madu59.ptp.util;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import fr.madu59.ptp.Ptp;
import fr.madu59.ptp.PtpClient;
import fr.madu59.ptp.config.SettingsManager;
import fr.madu59.ptp.physics.PhysicsStep;
import fr.madu59.ptp.physics.PreviewImpact;
import fr.madu59.ptp.physics.ProjectileData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Predictive aim assist: while the middle mouse button is held, steers the crosshair
 * toward the entity nearest to the current impact point, leading both the player's
 * and the target's motion.
 */
public final class AimAssist {

    private static final boolean DEBUG = true;
    private static final int MAX_TICKS = 150;
    private static final float ANGLE_EPSILON = 0.5F;
    private static final float MAX_STEP_DEGREES = 8.0F;
    private static final float SMOOTHING = 0.75F;
    private static final double SEARCH_RADIUS = 24.0;

    private AimAssist() {}

    public static void update(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (player == null || mc.level == null || player.isSpectator()) return;

        ProjectileData data = PtpClient.getActiveProjectileData(player);
        if (data == null) {
            debug("no projectile");
            return;
        }

        float tickProgress = PtpClient.getTickProgress();
        Vec3 start = data.position == null ? player.getEyePosition(tickProgress) : data.position;
        PreviewImpact current = PtpClient.calculateTrajectory(start, player, data, true);

        Entity target = findNearestEntity(mc, current.position, start, player);
        if (target == null) {
            debug("no target near impact " + fmt(current.position));
            return;
        }

        float yaw0 = player.getYRot();
        float pitch0 = player.getXRot();
        setRotation(player, yaw0, pitch0);

        Approach base = simulateApproach(player, target, start);
        if (base == null) {
            debug("no approach target=" + name(target));
            return;
        }
        Vec3 miss = base.targetPoint().subtract(base.trajectoryPoint());
        if (base.hit() || miss.length() < 0.05) {
            debug("LOCKED target=" + name(target) + " impact=" + fmt(current.position));
            return;
        }

        setRotation(player, Mth.wrapDegrees(yaw0 + ANGLE_EPSILON), pitch0);
        Approach yawSample = simulateApproach(player, target, start);
        setRotation(player, yaw0, Math.clamp(pitch0 + ANGLE_EPSILON, -90.0F, 90.0F));
        Approach pitchSample = simulateApproach(player, target, start);
        setRotation(player, yaw0, pitch0);

        if (yawSample == null || pitchSample == null) {
            debug("sample failed target=" + name(target));
            return;
        }

        Vec3 dMissDYaw = yawSample.targetPoint().subtract(yawSample.trajectoryPoint())
            .subtract(miss).scale(1.0 / ANGLE_EPSILON);
        Vec3 dMissDPitch = pitchSample.targetPoint().subtract(pitchSample.trajectoryPoint())
            .subtract(miss).scale(1.0 / ANGLE_EPSILON);

        // Least-squares solve of  dMiss/dYaw * dYaw + dMiss/dPitch * dPitch = -miss
        double a11 = dMissDYaw.dot(dMissDYaw);
        double a12 = dMissDYaw.dot(dMissDPitch);
        double a22 = dMissDPitch.dot(dMissDPitch);
        double det = a11 * a22 - a12 * a12;
        if (det < 1.0E-6) {
            debug("det=" + d2(det) + " gap=" + d2(miss.length()) + " target=" + name(target));
            return;
        }

        Vec3 negMiss = miss.scale(-1.0);
        double b1 = dMissDYaw.dot(negMiss);
        double b2 = dMissDPitch.dot(negMiss);

        double dYaw = (b1 * a22 - b2 * a12) / det;
        double dPitch = (b2 * a11 - b1 * a12) / det;
        if (!Double.isFinite(dYaw) || !Double.isFinite(dPitch)) {
            debug("non-finite target=" + name(target));
            return;
        }

        dYaw = Math.clamp(dYaw * SMOOTHING, -MAX_STEP_DEGREES, MAX_STEP_DEGREES);
        dPitch = Math.clamp(dPitch * SMOOTHING, -MAX_STEP_DEGREES, MAX_STEP_DEGREES);

        setRotation(player, Mth.wrapDegrees(yaw0 + (float) dYaw),
            Math.clamp(pitch0 + (float) dPitch, -90.0F, 90.0F));

        debug("target=" + name(target) + " gap=" + d2(miss.length())
            + " dyaw=" + d2(dYaw) + " dpitch=" + d2(dPitch)
            + " rot=" + d1(player.getYRot()) + "/" + d1(player.getXRot())
            + " center=" + SettingsManager.AIM_ASSIST_CENTER.getValue()
            + " los=" + SettingsManager.AIM_ASSIST_ONLY_VISIBLE.getValue());
    }

    /** Sets both current and previous-tick rotation so getViewYRot/XRot(partialTick) always sees it. */
    private static void setRotation(LocalPlayer player, float yaw, float pitch) {
        player.setYRot(yaw);
        player.setXRot(pitch);
        player.yRotO = yaw;
        player.xRotO = pitch;
    }

    private static Entity findNearestEntity(Minecraft mc, Vec3 impactPos, Vec3 origin, LocalPlayer player) {
        AABB searchBox = new AABB(impactPos, impactPos).inflate(SEARCH_RADIUS);
        List<Entity> entities = mc.level.getEntitiesOfClass(Entity.class, searchBox,
            e -> !e.isSpectator() && e.isAlive()
                && SettingsManager.isEntityAllowedAsAimTarget(player, e)
                && !(e instanceof Projectile)
                && !(e instanceof ItemEntity)
                && !(e instanceof ExperienceOrb)
                && !(e instanceof EnderDragon));
        entities.sort(Comparator.comparingDouble(e -> e.getBoundingBox().distanceToSqr(impactPos)));

        boolean requireLineOfSight = SettingsManager.AIM_ASSIST_ONLY_VISIBLE.getValue();
        for (Entity entity : entities) {
            if (!requireLineOfSight || !isBehindWall(mc, origin, entity)) {
                return entity;
            }
        }
        return null;
    }

    private static boolean isBehindWall(Minecraft mc, Vec3 origin, Entity entity) {
        AABB box = entity.getBoundingBox();
        Vec3 center = box.getCenter();
        Vec3 targetPoint = box.clip(origin, center).orElse(center);
        HitResult hit = mc.level.clip(
            new ClipContext(origin, targetPoint, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player)
        );
        return hit.getType() != HitResult.Type.MISS
            && origin.distanceToSqr(hit.getLocation()) < origin.distanceToSqr(targetPoint) - 1.0E-4;
    }

    /**
     * Simulates the projectile with the player's current view rotation and returns the
     * trajectory point that came closest to the target's predicted bounding box, together
     * with the target's predicted center at that tick.
     */
    private static Approach simulateApproach(LocalPlayer player, Entity target, Vec3 start) {
        ProjectileData data = PtpClient.getActiveProjectileData(player);
        if (data == null) return null;

        boolean center = SettingsManager.AIM_ASSIST_CENTER.getValue();
        float tickProgress = PtpClient.getTickProgress();
        Vec3 pos = data.position == null ? player.getEyePosition(tickProgress) : start;
        Vec3 prevPos = pos;
        Vec3 playerDelta = player.getDeltaMovement();
        Vec3 vel = data.initialVelocity.add(
            new Vec3(playerDelta.x, player.onGround() ? 0.0 : playerDelta.y, playerDelta.z)
        );
        double drag = data.drag;
        double gravity = data.gravity;

        Vec3 bestTraj = pos;
        Vec3 bestTarget = target.getBoundingBox().getCenter();
        double bestDistSq = Double.MAX_VALUE;

        for (int i = 0; i < MAX_TICKS; i++) {
            prevPos = pos;
            for (PhysicsStep order : data.order.steps()) {
                if (order == PhysicsStep.POSITION) pos = pos.add(vel);
                else if (order == PhysicsStep.DRAG) vel = vel.scale(drag);
                else if (order == PhysicsStep.GRAVITY) vel = vel.subtract(0, gravity, 0);
            }
            if (pos.y < player.level().getMinY() - 120) break;

            // Linear extrapolation of the entity's movement (velocity is in blocks/tick).
            AABB predictedBox = target.getBoundingBox()
                .move(target.getDeltaMovement().scale(i + 1))
                .inflate(center ? 0.0 : target.getPickRadius());
            Vec3 predictedCenter = predictedBox.getCenter();
            Vec3 aimPoint = center ? predictedCenter : closestPointOnBox(predictedBox, pos);
            Vec3 closestOnSegment = closestPointOnSegment(prevPos, pos, aimPoint);

            double distSq = aimPoint.distanceToSqr(closestOnSegment);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                bestTraj = closestOnSegment;
                bestTarget = aimPoint;
            }

            HitResult blockHit;
            if (data.hasWaterCollision) {
                blockHit = player.level().clip(
                    new ClipContext(prevPos, pos, ClipContext.Block.COLLIDER, ClipContext.Fluid.WATER, player)
                );
            } else {
                blockHit = player.level().clip(
                    new ClipContext(prevPos, pos, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)
                );
                if (blockHit.getType() == HitResult.Type.MISS && player.level().clip(
                    new ClipContext(prevPos, pos, ClipContext.Block.COLLIDER, ClipContext.Fluid.WATER, player)
                ).getType() != HitResult.Type.MISS) {
                    drag = data.waterDrag;
                    gravity = data.underwaterGravity;
                } else {
                    drag = data.drag;
                    gravity = data.gravity;
                }
            }

            AABB hitBox = center ? new AABB(predictedCenter, predictedCenter).inflate(0.05) : predictedBox;
            Optional<Vec3> entityHit = hitBox.clip(prevPos, pos);
            if (entityHit.isPresent() && (blockHit.getType() == HitResult.Type.MISS
                || prevPos.distanceToSqr(entityHit.get()) < prevPos.distanceToSqr(blockHit.getLocation()))) {
                return new Approach(entityHit.get(), entityHit.get(), true);
            }
            if (blockHit.getType() != HitResult.Type.MISS) break;
        }
        return new Approach(bestTraj, bestTarget, false);
    }

    private static Vec3 closestPointOnSegment(Vec3 a, Vec3 b, Vec3 p) {
        Vec3 ab = b.subtract(a);
        double lenSq = ab.lengthSqr();
        if (lenSq < 1.0E-9) return a;
        double t = Math.clamp(p.subtract(a).dot(ab) / lenSq, 0.0, 1.0);
        return a.add(ab.scale(t));
    }

    private static Vec3 closestPointOnBox(AABB box, Vec3 p) {
        return new Vec3(
            Math.clamp(p.x, box.minX, box.maxX),
            Math.clamp(p.y, box.minY, box.maxY),
            Math.clamp(p.z, box.minZ, box.maxZ)
        );
    }

    private static void debug(String message) {
        if (DEBUG) Ptp.LOGGER.info("[PTP/AIM] " + message);
    }

    private static String name(Entity entity) {
        return entity.getName().getString();
    }

    private static String fmt(Vec3 v) {
        return String.format(Locale.ROOT, "%.1f/%.1f/%.1f", v.x, v.y, v.z);
    }

    private static String d1(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static String d2(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private record Approach(Vec3 trajectoryPoint, Vec3 targetPoint, boolean hit) {}
}
