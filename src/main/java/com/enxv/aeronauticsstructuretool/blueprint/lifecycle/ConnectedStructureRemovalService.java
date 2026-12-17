package com.enxv.aeronauticsstructuretool.blueprint.lifecycle;

import com.enxv.aeronauticsstructuretool.RuntimeContraptionBlueprint;
import com.enxv.aeronauticsstructuretool.blueprint.capture.ConnectedSubLevelCollector;
import com.enxv.aeronauticsstructuretool.blueprint.geometry.PlotBlockTransform;
import com.enxv.aeronauticsstructuretool.compat.synaxis.SynaxisFlapContraptionCompat;

import com.simibubi.create.content.contraptions.bearing.IBearingBlockEntity;
import com.enxv.aeronauticsstructuretool.compat.create.ControlledRuntimeContraptionCompat;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.io.IOException;
import java.util.List;

public final class ConnectedStructureRemovalService {
    private ConnectedStructureRemovalService() {
    }

    public static void removeAt(
            ServerLevel level,
            BlockPos worldPos,
            double maximumNeighborGap
    ) throws IOException {
        SubLevel containing = Sable.HELPER.getContaining(level, worldPos);
        if (!(containing instanceof ServerSubLevel rootSubLevel)) {
            throw new IOException("not a physical structure");
        }
        List<ServerSubLevel> connected = ConnectedSubLevelCollector.collect(
                level,
                rootSubLevel,
                maximumNeighborGap
        );
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            throw new IOException("Sable sublevel container is unavailable");
        }

        removeExact(level, connected);
    }

    public static void removeExact(ServerLevel level, List<ServerSubLevel> targets) throws IOException {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            throw new IOException("Sable sublevel container is unavailable");
        }
        for (ServerSubLevel target : targets) {
            if (container.getSubLevel(target.getUniqueId()) != target) {
                throw new IOException("structure changed before removal: " + target.getUniqueId());
            }
        }
        purgeRuntimeContraptions(level, targets);
        SubLevelRemovalCoordinator.remove(level, container, targets);
        for (ServerSubLevel target : targets) {
            if (container.getSubLevel(target.getUniqueId()) == target) {
                throw new IOException("structure removal did not complete: " + target.getUniqueId());
            }
        }
    }

    private static void purgeRuntimeContraptions(ServerLevel level, List<ServerSubLevel> subLevels) {
        for (ServerSubLevel subLevel : subLevels) {
            PlotBlockTransform transform = PlotBlockTransform.capture(subLevel);
            for (BlockEntity blockEntity : transform.findBlockEntities(level)) {
                if (SynaxisFlapContraptionCompat.isController(blockEntity)) {
                    var flap = SynaxisFlapContraptionCompat.attached(blockEntity);
                    if (flap != null) flap.discard();
                    continue;
                }
                if (!(blockEntity instanceof IBearingBlockEntity bearing)) {
                    continue;
                }
                Entity movedContraption = ControlledRuntimeContraptionCompat.attached(bearing);
                if (movedContraption != null && movedContraption.isAlive()) {
                    movedContraption.discard();
                }
            }
            for (Entity entity : transform.findEntities(level)) {
                if (!RuntimeContraptionBlueprint.isSupportedRuntimeEntity(entity)) {
                    continue;
                }
                BlockPos controllerPos = RuntimeContraptionBlueprint.getControllerPos(entity);
                if (controllerPos != null && transform.containsPlotAbsolute(controllerPos)) {
                    entity.discard();
                }
            }
        }
    }
}
