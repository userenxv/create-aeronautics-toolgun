package com.enxv.aeronauticsstructuretool.blueprint.lifecycle;

import com.enxv.aeronauticsstructuretool.ToolgunConstraintTracker;
import com.enxv.aeronauticsstructuretool.compat.simulated.SimulatedRopeRemovalBridge;
import com.enxv.aeronauticsstructuretool.server.ServerServices;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import com.enxv.aeronauticsstructuretool.blueprint.geometry.PlotBlockTransform;
import com.enxv.aeronauticsstructuretool.AeronauticsStructureToolMod;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

public final class SubLevelRemovalCoordinator {
    private SubLevelRemovalCoordinator() {
    }

    public static void remove(
            ServerLevel level,
            ServerSubLevelContainer container,
            Collection<ServerSubLevel> targets
    ) {
        Set<ServerSubLevel> existing = new LinkedHashSet<>();
        for (ServerSubLevel target : targets) {
            if (target != null && container.getSubLevel(target.getUniqueId()) == target) {
                existing.add(target);
            }
        }
        if (existing.isEmpty()) {
            return;
        }

        Set<UUID> subLevelIds = new LinkedHashSet<>();
        for (ServerSubLevel target : existing) {
            subLevelIds.add(target.getUniqueId());
        }
        SimulatedRopeRemovalBridge.removeForSubLevels(level, subLevelIds);
        ServerServices.DRIVEBYWIRE_SUBLEVEL_LIFECYCLE.beforeRemoval(level, subLevelIds);
        unregisterTracks(level, existing);

        for (ServerSubLevel target : existing) {
            ToolgunConstraintTracker.removeConstraintsForSubLevel(level, target.getUniqueId());
            container.removeSubLevel(target, SubLevelRemovalReason.REMOVED);
        }
        ServerServices.DRIVEBYWIRE_SUBLEVEL_LIFECYCLE.afterRemoval(level);
    }

    // Bits 'n' Tracks 1.0.3.1 removes stale entries while iterating its live physics set.
    private static void unregisterTracks(ServerLevel level, Set<ServerSubLevel> targets) {
        if (!ModList.get().isLoaded("bits_n_tracks")) {
            return;
        }
        try {
            var registry = Class.forName("dev.qwxon.bitsntracks.physics.BntPhysicsRegistry");
            Collection<?> wheels = (Collection<?>) registry.getMethod("getEnabled", ServerLevel.class).invoke(null, level);
            for (ServerSubLevel target : targets) {
                if (wheels.isEmpty()) {
                    return;
                }
                for (BlockEntity entity : PlotBlockTransform.capture(target).findBlockEntities(level)) {
                    wheels.remove(entity);
                }
            }
        } catch (ReflectiveOperationException | LinkageError error) {
            AeronauticsStructureToolMod.LOGGER.warn("Could not unregister Bits 'n' Tracks physics entries", error);
        }
    }
}
