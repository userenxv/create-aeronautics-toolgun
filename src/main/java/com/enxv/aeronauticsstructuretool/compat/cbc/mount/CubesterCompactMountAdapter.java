package com.enxv.aeronauticsstructuretool.compat.cbc.mount;

import com.enxv.aeronauticsstructuretool.compat.cbc.CbcContraptionTransform;
import com.enxv.aeronauticsstructuretool.compat.cbc.CbcMountAdapter;
import com.enxv.aeronauticsstructuretool.compat.cbc.CbcReflectionBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class CubesterCompactMountAdapter implements CbcMountAdapter {
    @Override
    public String blockClassName() {
        return "com.cubester.cbc_compact_mount.content.CompactCannonMountBlock";
    }

    @Override
    public BlockPos anchor(BlockPos controller, BlockState state) {
        Direction facing = state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING)
                .or(() -> state.getOptionalValue(BlockStateProperties.FACING))
                .filter(direction -> direction.getAxis().isHorizontal())
                .orElseThrow(() -> new IllegalArgumentException("CBC Compact Mount has no horizontal facing at " + controller));
        return controller.relative(facing.getClockWise());
    }

    @Override
    public float entityYaw(Direction initial, float savedYaw) {
        // This mount can only pitch. CBC resets yaw to the original barrel direction every tick.
        return initial.toYRot();
    }

    @Override
    public void configureMount(BlockEntity mount, CbcContraptionTransform pose) throws ReflectiveOperationException {
        CbcReflectionBridge.setMountPitch(mount, pose.mountPitch());
    }
}
