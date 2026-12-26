package com.enxv.aeronauticsstructuretool.blueprint.capture;

import com.enxv.aeronauticsstructuretool.blueprint.geometry.PlotBlockTransform;
import com.enxv.aeronauticsstructuretool.compat.coasters.CoastersBlueprintCompat;
import com.enxv.aeronauticsstructuretool.compat.letitwalk.LetItWalkBlueprintCompat;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

public final class ConnectedSubLevelCollector {
    private ConnectedSubLevelCollector() {
    }

    /**
     * @return the list of connected sub-levels
     */
    public static List<ServerSubLevel> collect(
            ServerLevel level,
            ServerSubLevel rootSubLevel,
            double maximumNeighborGap
    ) throws IOException {
        return collect(level, rootSubLevel, maximumNeighborGap, false);
    }

    public static List<ServerSubLevel> collectLoaded(
            ServerLevel level, ServerSubLevel rootSubLevel, double maximumNeighborGap
    ) throws IOException {
        return collect(level, rootSubLevel, maximumNeighborGap, true);
    }

    private static List<ServerSubLevel> collect(
            ServerLevel level, ServerSubLevel rootSubLevel, double maximumNeighborGap, boolean loadedOnly
    ) throws IOException {
        if (!Double.isFinite(maximumNeighborGap)) {
            throw new IOException("connected sublevel proximity must be a finite value");
        }
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            throw new IOException("Sable sublevel container is unavailable");
        }

        Map<UUID, ServerSubLevel> allSublevels = new LinkedHashMap<>();
        for (ServerSubLevel subLevel : container.getAllSubLevels()) {
            allSublevels.put(subLevel.getUniqueId(), subLevel);
        }

        Map<UUID, Set<UUID>> coasterConnections = CoastersBlueprintCompat.connections(allSublevels.values());
        Map<UUID, Set<UUID>> walkerConnections = LetItWalkBlueprintCompat.connections(allSublevels.values());
        Map<UUID, ServerSubLevel> discovered = new LinkedHashMap<>();
        Queue<ServerSubLevel> queue = new ArrayDeque<>();
        enqueueChain(rootSubLevel, discovered, queue);
        while (!queue.isEmpty()) {
            ServerSubLevel current = queue.remove();
            for (UUID id : coasterConnections.getOrDefault(current.getUniqueId(), Set.of())) {
                enqueueChain(allSublevels.get(id), discovered, queue);
            }
            for (UUID id : walkerConnections.getOrDefault(current.getUniqueId(), Set.of())) {
                enqueueChain(allSublevels.get(id), discovered, queue);
            }
            for (ServerSubLevel declared : findDeclaredConnections(level, current, loadedOnly)) {
                enqueueChain(declared, discovered, queue);
            }
            if (maximumNeighborGap >= 1E-7) {
                for (ServerSubLevel neighbor : findNeighbors(current, allSublevels, maximumNeighborGap)) {
                    enqueueChain(neighbor, discovered, queue);
                }
            }
        }
        return new ArrayList<>(discovered.values());
    }

    private static void enqueueChain(
            ServerSubLevel root,
            Map<UUID, ServerSubLevel> discovered,
            Queue<ServerSubLevel> queue
    ) {
        if (root == null || root.isRemoved() || discovered.putIfAbsent(root.getUniqueId(), root) != null) {
            return;
        }
        queue.add(root);
        // A proximity or compatibility edge can lead to another entire Sable chain.
        for (SubLevel connected : SubLevelHelper.getConnectedChain(root)) {
            if (connected instanceof ServerSubLevel part && !part.isRemoved()
                    && discovered.putIfAbsent(part.getUniqueId(), part) == null) {
                queue.add(part);
            }
        }
    }

    private static List<ServerSubLevel> findDeclaredConnections(
            ServerLevel level,
            ServerSubLevel current,
            boolean loadedOnly
    ) {
        LinkedHashSet<ServerSubLevel> results = new LinkedHashSet<>();
        PlotBlockTransform transform = PlotBlockTransform.capture(current);
        List<BlockEntity> blockEntities = new ArrayList<>();
        if (loadedOnly) {
            for (var holder : current.getPlot().getLoadedChunks()) {
                blockEntities.addAll(holder.getChunk().getBlockEntities().values());
            }
        } else {
            blockEntities = transform.findBlockEntities(level);
        }
        for (BlockEntity blockEntity : blockEntities) {
            if (!(blockEntity instanceof BlockEntitySubLevelActor actor)) {
                continue;
            }
            Iterable<SubLevel> dependencies = actor.sable$getConnectionDependencies();
            if (dependencies == null) {
                com.enxv.aeronauticsstructuretool.AeronauticsStructureToolMod.LOGGER.warn(
                        "Sublevel actor {} at {} returned no dependency iterable during blueprint capture",
                        blockEntity.getType(),
                        blockEntity.getBlockPos()
                );
                continue;
            }
            for (SubLevel dependency : dependencies) {
                if (dependency instanceof ServerSubLevel serverSubLevel && !serverSubLevel.equals(current)) {
                    results.add(serverSubLevel);
                }
            }
        }
        return new ArrayList<>(results);
    }

    private static List<ServerSubLevel> findNeighbors(
            ServerSubLevel current,
            Map<UUID, ServerSubLevel> allSublevels,
            double maximumGap
    ) {
        LinkedHashSet<ServerSubLevel> results = new LinkedHashSet<>();
        BoundingBox currentBounds = toMinecraftBounds(current);
        for (ServerSubLevel candidate : allSublevels.values()) {
            if (!candidate.equals(current)
                    && withinDistance(currentBounds, toMinecraftBounds(candidate), maximumGap)) {
                results.add(candidate);
            }
        }
        return new ArrayList<>(results);
    }

    private static BoundingBox toMinecraftBounds(ServerSubLevel subLevel) {
        var bounds = new BoundingBox3i(new BoundingBox3d(subLevel.boundingBox()));
        return new BoundingBox(
                bounds.minX(),
                bounds.minY(),
                bounds.minZ(),
                bounds.maxX(),
                bounds.maxY(),
                bounds.maxZ()
        );
    }

    private static boolean withinDistance(BoundingBox first, BoundingBox second, double maximumGap) {
        return axisGap(first.minX(), first.maxX(), second.minX(), second.maxX()) <= maximumGap
                && axisGap(first.minY(), first.maxY(), second.minY(), second.maxY()) <= maximumGap
                && axisGap(first.minZ(), first.maxZ(), second.minZ(), second.maxZ()) <= maximumGap;
    }

    private static double axisGap(int firstMin, int firstMax, int secondMin, int secondMax) {
        if (firstMax < secondMin) {
            return secondMin - firstMax;
        }
        if (secondMax < firstMin) {
            return firstMin - secondMax;
        }
        return 0.0D;
    }
}
