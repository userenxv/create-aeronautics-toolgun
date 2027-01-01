package com.enxv.aeronauticsstructuretool.toolgun.magnetic;

import com.enxv.aeronauticsstructuretool.compat.sable.SableConstraintApiBridge;
import com.enxv.aeronauticsstructuretool.SurvivalToolgunConfig;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.constraint.ConstraintJointAxis;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.io.IOException;

public final class MagneticDragPhysics {
    public static final double MAX_LINEAR_SPEED = 8.0D;
    private static final double MIN_LIFT_VERTICAL_SPEED = 0.5D;
    private static final double MIN_DRAG_ACCELERATION = 20.0D;
    private static final double MIN_DISTANCE = 2.5D;
    private static final double ROTATION_ONLY_ANGULAR_MOTOR_SCALE = 0.1D;
    private static final double RELEASE_VELOCITY_FACTOR = 0.15D;
    private static final double MAX_RELEASE_LINEAR_SPEED = 5.0D;

    private MagneticDragPhysics() {
    }

    public static PhysicsConstraintHandle createDragConstraint(
            PhysicsPipeline pipeline,
            ServerSubLevel subLevel,
            Vector3dc localGrabPoint,
            Vector3dc targetGrabPoint,
            Quaterniondc targetOrientation,
            Profile profile,
            boolean rotationOnly
    ) throws IOException {
        Quaterniond orientation = new Quaterniond(targetOrientation).normalize();
        PhysicsConstraintHandle constraint = SableConstraintApiBridge.addFree(
                pipeline,
                subLevel,
                new Vector3d(),
                new Vector3d(localGrabPoint),
                orientation
        );
        try {
            ConstraintTuning tuning = profile.tuning;
            double mass = subLevel.getMassTracker().getMass();
            double linearMaxForce = linearMaxForce(profile, mass);
            double angularMaxForce = angularMaxForce(profile);
            double linearDamping = linearDampingForMass(
                    mass,
                    profile
            );
            double angularMotorScale = angularMotorScale(rotationOnly);
            for (ConstraintJointAxis axis : ConstraintJointAxis.ANGULAR) {
                constraint.setMotor(
                        axis,
                        0.0D,
                        tuning.angularStiffness * angularMotorScale,
                        tuning.angularDamping,
                        angularMaxForce * angularMotorScale > 0.0D,
                        angularMaxForce * angularMotorScale
                );
            }

            Vector3d jointTarget = jointLinearTarget(targetGrabPoint, orientation, new Vector3d());
            constraint.setMotor(
                    ConstraintJointAxis.LINEAR_X,
                    jointTarget.x,
                    tuning.linearStiffness,
                    linearDamping,
                    linearMaxForce > 0.0D,
                    linearMaxForce
            );
            constraint.setMotor(
                    ConstraintJointAxis.LINEAR_Y,
                    jointTarget.y,
                    tuning.linearStiffness,
                    linearDamping,
                    linearMaxForce > 0.0D,
                    linearMaxForce
            );
            constraint.setMotor(
                    ConstraintJointAxis.LINEAR_Z,
                    jointTarget.z,
                    tuning.linearStiffness,
                    linearDamping,
                    linearMaxForce > 0.0D,
                    linearMaxForce
            );
            return constraint;
        } catch (RuntimeException exception) {
            try {
                constraint.remove();
            } catch (RuntimeException removalFailure) {
                exception.addSuppressed(removalFailure);
            }
            throw new IOException("failed to configure magnetic drag constraint", exception);
        }
    }

    static Vector3d jointLinearTarget(
            Vector3dc worldTarget,
            Quaterniondc constraintOrientation,
            Vector3d destination
    ) {
        destination.set(worldTarget);
        constraintOrientation.transformInverse(destination);
        return destination;
    }

    public static void launch(ServerSubLevel subLevel, Vec3 lookDirection, Profile profile, double power) {
        if (profile != Profile.STANDARD) {
            return;
        }
        MassData massData = subLevel.getMassTracker();
        if (massData.isInvalid() || massData.getMass() <= 0.0D) {
            return;
        }
        double mass = massData.getMass();
        ConstraintTuning tuning = profile.tuning;
        double launchSpeed = launchSpeedForMass(mass, profile);

        RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
        Vector3d desiredVelocity = new Vector3d(lookDirection.x, lookDirection.y, lookDirection.z)
                .normalize()
                .mul(launchSpeed * Math.max(0.0D, Math.min(1.0D, power)));
        Vector3d deltaVelocity = desiredVelocity.sub(handle.getLinearVelocity(new Vector3d()));
        Vector3d worldImpulse = deltaVelocity.mul(mass);
        clampLength(worldImpulse, tuning.maximumLaunchImpulse);
        Vector3d localImpulse = subLevel.logicalPose().transformNormalInverse(worldImpulse, new Vector3d());
        handle.applyLinearImpulse(localImpulse);
        clampLinearVelocity(subLevel);
    }

    public static void maintainMinimumLiftSpeed(ServerSubLevel subLevel, boolean liftRequested) {
        if (!liftRequested) {
            return;
        }
        RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
        Vector3d currentVelocity = handle.getLinearVelocity(new Vector3d());
        Vector3d liftVelocity = minimumLiftVelocity(currentVelocity, new Vector3d());
        handle.addLinearAndAngularVelocity(liftVelocity.sub(currentVelocity), new Vector3d());
    }

    static Vector3d minimumLiftVelocity(Vector3dc velocity, Vector3d destination) {
        destination.set(velocity);
        if (destination.y >= MIN_LIFT_VERTICAL_SPEED) {
            return destination;
        }

        double maximumHorizontalSpeed = Math.sqrt(
                Math.max(0.0D, MAX_LINEAR_SPEED * MAX_LINEAR_SPEED
                        - MIN_LIFT_VERTICAL_SPEED * MIN_LIFT_VERTICAL_SPEED)
        );
        Vector3d horizontalVelocity = new Vector3d(destination.x, 0.0D, destination.z);
        clampLength(horizontalVelocity, maximumHorizontalSpeed);
        return destination.set(horizontalVelocity.x, MIN_LIFT_VERTICAL_SPEED, horizontalVelocity.z);
    }

    static void clampLinearVelocity(ServerSubLevel subLevel) {
        RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
        Vector3d currentVelocity = handle.getLinearVelocity(new Vector3d());
        Vector3d clampedVelocity = clampLength(new Vector3d(currentVelocity), MAX_LINEAR_SPEED);
        if (clampedVelocity.lengthSquared() < currentVelocity.lengthSquared()) {
            handle.addLinearAndAngularVelocity(
                    clampedVelocity.sub(currentVelocity),
                    new Vector3d()
            );
        }
    }

    public static void stopMotion(ServerSubLevel subLevel) {
        RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
        handle.addLinearAndAngularVelocity(
                handle.getLinearVelocity(new Vector3d()).negate(),
                handle.getAngularVelocity(new Vector3d()).negate()
        );
    }

    public static void slowMotion(ServerSubLevel subLevel) {
        RigidBodyHandle handle = RigidBodyHandle.of(subLevel);
        Vector3d linearVelocity = handle.getLinearVelocity(new Vector3d())
                .mul(RELEASE_VELOCITY_FACTOR);
        Vector3d angularVelocity = handle.getAngularVelocity(new Vector3d());
        clampLength(linearVelocity, MAX_RELEASE_LINEAR_SPEED);
        Vector3d currentLinearVelocity = handle.getLinearVelocity(new Vector3d());
        handle.addLinearAndAngularVelocity(
                linearVelocity.sub(currentLinearVelocity),
                angularVelocity.mul(RELEASE_VELOCITY_FACTOR - 1.0D)
        );
    }

    static double releaseVelocityFactor() {
        return RELEASE_VELOCITY_FACTOR;
    }

    static double maxReleaseLinearSpeed() {
        return MAX_RELEASE_LINEAR_SPEED;
    }

    public static double clampDistance(double distance, Profile profile) {
        return Math.clamp(distance, MIN_DISTANCE, profile.tuning.maxDistance);
    }

    public static double maxTrackingError(Profile profile) {
        return profile.tuning.maxDistance * 2.0D + 8.0D;
    }

    public static double precisionTargetSpeed(Profile profile) {
        return profile.tuning.precisionTargetSpeed;
    }

    static double launchSpeedForMass(double mass, Profile profile) {
        ConstraintTuning tuning = profile.tuning;
        double speed = tuning.launchSpeed / Math.sqrt(
                Math.max(1.0D, Math.max(0.0D, mass) / tuning.launchReferenceMass)
        );
        return Math.clamp(
            Math.min(tuning.launchSpeed, speed),
            tuning.minimumLaunchSpeed,
            MAX_LINEAR_SPEED
        );
    }

    static ConstraintTuning tuning(Profile profile) {
        return profile.tuning;
    }

    static double linearMaxForce(Profile profile) {
        return profile == Profile.STANDARD
                ? SurvivalToolgunConfig.magneticLinearMaxForce() : profile.tuning.linearMaxForce;
    }

    static double linearMaxForce(Profile profile, double mass) {
        double configuredMaxForce = linearMaxForce(profile);
        if (profile != Profile.STANDARD || !Double.isFinite(mass) || mass <= 0.0D) {
            return configuredMaxForce;
        }
        return Math.max(configuredMaxForce, mass * MIN_DRAG_ACCELERATION);
    }

    static double angularMaxForce(Profile profile) {
        return profile == Profile.STANDARD
                ? SurvivalToolgunConfig.magneticAngularMaxForce() : profile.tuning.angularMaxForce;
    }

    static double angularMotorScale(boolean rotationOnly) {
        return rotationOnly ? ROTATION_ONLY_ANGULAR_MOTOR_SCALE : 1.0D;
    }

    static double linearDampingForMass(double mass, Profile profile) {
        ConstraintTuning tuning = profile.tuning;
        if (profile == Profile.CREATIVE || !Double.isFinite(mass) || mass <= 0.0D) {
            return tuning.linearDamping;
        }
        double criticalDamping = 2.0D * Math.sqrt(tuning.linearStiffness * mass);
        return Math.max(tuning.linearDamping, criticalDamping * 1.1D);
    }

    static Vector3d clampLength(Vector3d vector, double maxLength) {
        double lengthSquared = vector.lengthSquared();
        double safeMaximum = Math.max(0.0D, maxLength);
        if (lengthSquared > safeMaximum * safeMaximum && lengthSquared > 1.0E-8D) {
            vector.normalize(safeMaximum);
        }
        return vector;
    }

    public enum Profile {
        STANDARD(new ConstraintTuning(
                24.0D,
                2300.0D,
                125.0D,
                5500.0D,
                9000.0D,
                800.0D,
                24_000.0D,
                7.0D,
                42.0D,
                4.0D,
                0.0D,
                25_000.0D
        )),
        CREATIVE(new ConstraintTuning(
                256.0D,
                2650.0D,
                125.0D,
                0.0D,
                10_000.0D,
                850.0D,
                0.0D,
                7.0D,
                0.0D,
                1.0D,
                0.0D,
                0.0D
        ));

        private final ConstraintTuning tuning;

        Profile(ConstraintTuning tuning) {
            this.tuning = tuning;
        }
    }

    record ConstraintTuning(
            double maxDistance,
            double linearStiffness,
            double linearDamping,
            double linearMaxForce,
            double angularStiffness,
            double angularDamping,
            double angularMaxForce,
            double precisionTargetSpeed,
            double launchSpeed,
            double launchReferenceMass,
            double minimumLaunchSpeed,
            double maximumLaunchImpulse
    ) {
    }
}
