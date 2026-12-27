package com.enxv.aeronauticsstructuretool.compat.cbc;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Geometry is evaluated in either blueprint-local or allocated plot coordinates. */
public interface CbcMountAdapter {
    String blockClassName();

    default String blockEntityClassName() {
        return blockClassName() + "Entity";
    }

    BlockPos anchor(BlockPos controller, BlockState state) throws ReflectiveOperationException;

    default float entityYaw(Direction initial, float savedYaw) {
        return savedYaw;
    }

    default void configureMount(BlockEntity mount, CbcContraptionTransform pose) throws ReflectiveOperationException {
        CbcReflectionBridge.setRotatingMountAngles(mount, pose.yaw(), pose.mountPitch());
    }
}
