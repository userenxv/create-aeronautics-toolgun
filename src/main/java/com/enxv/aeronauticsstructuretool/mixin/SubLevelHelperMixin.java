package com.enxv.aeronauticsstructuretool.mixin;

import com.enxv.aeronauticsstructuretool.client.render.ClientConstraintVisualTracker;
import com.enxv.aeronauticsstructuretool.toolgun.constraint.persistence.ConstraintSavedData;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

@SuppressWarnings("UnstableApiUsage")
@Mixin(SubLevelHelper.class)
public abstract class SubLevelHelperMixin {
    // Extend each traversal after Sable marks the current node visited. Welded
    // neighbors can then contribute their own dependencies to the same traversal.
    @Inject(
            method = "getLoadingDependencyChain",
            at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/sublevel/ServerSubLevel;getLevel()Lnet/minecraft/server/level/ServerLevel;"),
            remap = false
    )
    private static void aeroToolGun$addToLoadingDependencyChain(
            ServerSubLevel root,
            CallbackInfoReturnable<Collection<ServerSubLevel>> cir,
            @Local(name = "visited") ObjectOpenHashSet<ServerSubLevel> visited,
            @Local(name = "frontier") ObjectOpenHashSet<ServerSubLevel> frontier,
            @Local(name = "current") ServerSubLevel current
    ) {
        aeroToolGun$addWeldedNeighbors(current, visited, frontier, ServerSubLevel.class);
    }

    @Inject(
            method = "getConnectedChain",
            at = @At(value = "INVOKE", target = "Ldev/ryanhcode/sable/sublevel/SubLevel;getPlot()Ldev/ryanhcode/sable/sublevel/plot/LevelPlot;"),
            remap = false
    )
    private static void aeroToolGun$addToConnectedChain(
            SubLevel root,
            CallbackInfoReturnable<Collection<SubLevel>> cir,
            @Local(name = "visited") ObjectOpenHashSet<SubLevel> visited,
            @Local(name = "frontier") ObjectOpenHashSet<SubLevel> frontier,
            @Local(name = "current") SubLevel current
    ) {
        aeroToolGun$addWeldedNeighbors(current, visited, frontier, SubLevel.class);
    }

    @Unique
    private static <T extends SubLevel> void aeroToolGun$addWeldedNeighbors(
            T current, Set<T> visited, Set<T> frontier, Class<T> type
    ) {
        Set<UUID> neighbors;
        if (current.getLevel() instanceof ServerLevel level) {
            // Runtime handles are temporarily absent during unload and restoration.
            neighbors = ConstraintSavedData.get(level).connectedSubLevels(
                    level.dimension().location().toString(), current.getUniqueId()
            );
        } else {
            neighbors = ClientConstraintVisualTracker.connectedSubLevels(current.getUniqueId());
        }
        if (neighbors.isEmpty()) {
            return;
        }
        SubLevelContainer container = SubLevelContainer.getContainer(current.getLevel());
        if (container == null) {
            return;
        }
        for (UUID id : neighbors) {
            SubLevel other = container.getSubLevel(id);
            if (type.isInstance(other) && !other.isRemoved() && !visited.contains(other)) {
                frontier.add(type.cast(other));
            }
        }
    }
}
