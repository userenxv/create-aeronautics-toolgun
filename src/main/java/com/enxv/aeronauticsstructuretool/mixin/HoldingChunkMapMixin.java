package com.enxv.aeronauticsstructuretool.mixin;

import com.enxv.aeronauticsstructuretool.vehicle.storage.AccessibleChunkMap;
import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.UUID;

@Mixin(SubLevelHoldingChunkMap.class)
public abstract class HoldingChunkMapMixin implements AccessibleChunkMap {
    @Shadow
    @Final
    private Object2ObjectMap<UUID, HoldingSubLevel> allHoldingSubLevels;

    @Unique
    public final Object2ObjectMap<UUID, HoldingSubLevel> aeroToolGun$getAllHoldingSubLevels() {
        return this.allHoldingSubLevels;
    }
}
