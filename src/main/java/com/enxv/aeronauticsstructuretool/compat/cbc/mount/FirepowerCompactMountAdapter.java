package com.enxv.aeronauticsstructuretool.compat.cbc.mount;

import com.enxv.aeronauticsstructuretool.compat.cbc.CbcMountAdapter;
import com.enxv.aeronauticsstructuretool.compat.cbc.CbcReflectionBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class FirepowerCompactMountAdapter implements CbcMountAdapter {
    @Override
    public String blockClassName() {
        return "com.cbcfirepowercomponents.content.compact_cannon_mount.CompactCannonMountBlock";
    }

    @Override
    public BlockPos anchor(BlockPos controller, BlockState state) throws ReflectiveOperationException {
        // The vertical and autocannon variants override getCannonSide on the same base block.
        Direction side = CbcReflectionBridge.firepowerCannonSide(state);
        if (side == null) {
            // Older horizontal mounts did not expose getCannonSide.
            side = state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING)
                    .orElseThrow(() -> new IllegalArgumentException("Firepower mount has no facing at " + controller))
                    .getCounterClockWise();
        }
        return controller.relative(side);
    }
}
