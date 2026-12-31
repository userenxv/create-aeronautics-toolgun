package com.enxv.aeronauticsstructuretool.compat.cbc.mount;

import com.enxv.aeronauticsstructuretool.compat.cbc.CbcMountAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class CannonMountAdapter implements CbcMountAdapter {
    @Override
    public String blockClassName() {
        return "rbasamoyai.createbigcannons.cannon_control.cannon_mount.CannonMountBlock";
    }

    @Override
    public BlockPos anchor(BlockPos controller, BlockState state) {
        Direction vertical = state.getOptionalValue(BlockStateProperties.VERTICAL_DIRECTION)
                .orElseThrow(() -> new IllegalArgumentException("CBC cannon mount has no vertical direction at " + controller));
        return controller.relative(vertical, -2);
    }
}
