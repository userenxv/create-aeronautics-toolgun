package com.enxv.aeronauticsstructuretool.compat.cbc;

import com.enxv.aeronauticsstructuretool.RuntimeContraptionBlueprint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

/** The anchor block and final entity angles, independent of the controller's internal angle convention. */
public record CbcContraptionTransform(BlockPos anchor, Direction initial, float yaw, float pitch) {
    public static CbcContraptionTransform resolve(
            CbcMountAdapter adapter, RuntimeContraptionBlueprint blueprint, BlockPos controller, BlockState state
    ) throws ReflectiveOperationException {
        Direction initial = initialOrientation(blueprint);
        return new CbcContraptionTransform(
                adapter.anchor(controller, state), initial, adapter.entityYaw(initial, blueprint.yaw()), blueprint.pitch()
        );
    }

    static Direction initialOrientation(RuntimeContraptionBlueprint blueprint) {
        String name = blueprint.initialOrientation();
        if (name.isBlank()) {
            name = blueprint.contraptionTag().getString("InitialOrientation");
        }
        // CBC's AbstractMountedCannonContraption defaults to north for older tags.
        Direction initial = name.isBlank() ? Direction.NORTH : Direction.byName(name);
        if (initial == null) {
            throw new IllegalArgumentException("invalid CBC initial orientation: " + name);
        }
        return initial;
    }

    public Vec3 entityPosition() {
        return Vec3.atBottomCenterOf(anchor);
    }

    /** Inverse of the sign applied by CBC when the controller updates the entity each tick. */
    public float mountPitch() {
        boolean positive = initial.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        return positive == (initial.getAxis() == Direction.Axis.X) ? pitch : -pitch;
    }

    public Quaterniond rotation() {
        // Match PitchOrientedContraptionEntityMixin.applyLocalTransforms about the anchor's center.
        Quaterniond rotation = new Quaterniond().rotationY(Math.toRadians(initial.toYRot() - yaw));
        double radians = Math.toRadians(pitch);
        return initial.getAxis() == Direction.Axis.X ? rotation.rotateZ(radians) : rotation.rotateX(radians);
    }
}
