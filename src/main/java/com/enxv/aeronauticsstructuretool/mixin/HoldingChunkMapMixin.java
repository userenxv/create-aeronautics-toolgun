package com.enxv.aeronauticsstructuretool.mixin;

import com.enxv.aeronauticsstructuretool.vehicle.storage.AccessibleChunkMap;
import com.enxv.aeronauticsstructuretool.vehicle.storage.StoredSubLevelData;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(SubLevelHoldingChunkMap.class) @SuppressWarnings("UnstableApiUsage")
public abstract class HoldingChunkMapMixin implements AccessibleChunkMap {
    @Shadow
    @Final
    private Object2ObjectMap<UUID, HoldingSubLevel> allHoldingSubLevels;

    @Shadow
    @Final
    private Long2ObjectMap<SubLevelHoldingChunk> loadedHoldingChunks;

    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    @Final
    private ServerSubLevelContainer container;

    @Shadow
    @Final
    private ObjectSet<GlobalSavedSubLevelPointer> queuedDeletion;

    @Unique
    public boolean aeroToolGun$isDeletionQueued(GlobalSavedSubLevelPointer pointer) {
        return this.queuedDeletion.contains(pointer);
    }

    @Unique
    public final Object2ObjectMap<UUID, HoldingSubLevel> aeroToolGun$getAllHoldingSubLevels() {
        return this.allHoldingSubLevels;
    }

    @Unique
    public Long2ObjectMap<SubLevelHoldingChunk> aeroToolGun$getLoadedHoldingChunks() {
        return this.loadedHoldingChunks;
    }

    @Inject(method = "queueDeletion", at = @At("HEAD"))
    private void aeroToolGun$removeSubLevel(ServerSubLevel subLevel, CallbackInfo ci) {
        StoredSubLevelData.getOrCreate(this.level).removeStoredSubLevel(subLevel.getUniqueId());
    }

    @Inject(method = "moveToUnloaded", at = @At("HEAD"))
    private void aeroToolGun$recordLastSeen(ServerSubLevel subLevel, ChunkPos pos, CallbackInfo ci) {
        StoredSubLevelData data = StoredSubLevelData.getOrCreate(this.level);
        for (ServerSubLevel stored : SubLevelHelper.getLoadingDependencyChain(subLevel)) {
            if (stored == null) {
                continue;
            }
            data.recordLastSeen(
                    stored.getUniqueId(),
                    stored.getName(),
                    stored.logicalPose().position(),
                    pos
            );
        }
    }

    @Inject(method = "saveAll", at = @At("RETURN"))
    private void aeroToolGun$recordSavedSubLevels(CallbackInfo ci) {
        StoredSubLevelData data = StoredSubLevelData.getOrCreate(this.level);
        for (ServerSubLevel subLevel : this.container.getAllSubLevels()) {
            if (subLevel == null) {
                continue;
            }
            Vector3d pos = subLevel.logicalPose().position();
            ChunkPos chunkPos = subLevel.getLastSerializationPointer() == null
                    ? new ChunkPos(BlockPos.containing(pos.x, pos.y, pos.z))
                    : subLevel.getLastSerializationPointer().chunkPos();
            data.recordLastSeen(subLevel.getUniqueId(), subLevel.getName(), pos, chunkPos);
        }
        for (HoldingSubLevel holdingSubLevel : this.allHoldingSubLevels.values()) {
            if (holdingSubLevel == null || holdingSubLevel.pointer() == null) {
                continue;
            }
            data.recordLastSeen(
                    holdingSubLevel.data().uuid(),
                    holdingSubLevel.data().fullTag().getString("display_name"),
                    holdingSubLevel.data().pose().position(),
                    holdingSubLevel.pointer().chunkPos()
            );
        }
    }
}
