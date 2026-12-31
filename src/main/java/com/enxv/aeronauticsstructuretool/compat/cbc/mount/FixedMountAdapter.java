package com.enxv.aeronauticsstructuretool.compat.cbc.mount;

import com.enxv.aeronauticsstructuretool.compat.cbc.CbcContraptionTransform;
import com.enxv.aeronauticsstructuretool.compat.cbc.CbcMountAdapter;
import com.enxv.aeronauticsstructuretool.compat.cbc.CbcReflectionBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class FixedMountAdapter implements CbcMountAdapter {
    @Override
    public String blockClassName() {
        return "rbasamoyai.createbigcannons.cannon_control.fixed_cannon_mount.FixedCannonMountBlock";
    }

    @Override
    public BlockPos anchor(BlockPos controller, BlockState state) {
        Direction facing = state.getOptionalValue(BlockStateProperties.FACING)
                .or(() -> state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING))
                .orElseThrow(() -> new IllegalArgumentException("CBC fixed mount has no facing at " + controller));
        return controller.relative(facing);
    }

    @Override
    public void configureMount(BlockEntity mount, CbcContraptionTransform pose) throws ReflectiveOperationException {
        CbcReflectionBridge.setFixedMountAngles(mount, pose.yaw(), pose.mountPitch());
    }
}
