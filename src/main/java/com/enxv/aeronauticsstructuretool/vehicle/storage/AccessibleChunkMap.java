package com.enxv.aeronauticsstructuretool.vehicle.storage;

import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;

import java.util.UUID;

public interface AccessibleChunkMap {
    Object2ObjectMap<UUID, HoldingSubLevel> aeroToolGun$getAllHoldingSubLevels();

    Long2ObjectMap<SubLevelHoldingChunk> aeroToolGun$getLoadedHoldingChunks();
}
