package com.enxv.aeronauticsstructuretool.vehicle.storage;

import com.enxv.aeronauticsstructuretool.AeronauticsStructureToolMod;
import com.enxv.aeronauticsstructuretool.blueprint.lifecycle.SubLevelRemovalCoordinator;
import com.enxv.aeronauticsstructuretool.compat.sable.SableHoldingStorageAccess;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelStorage;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@SuppressWarnings("UnstableApiUsage")
public final class StoredVehicleRepository {
    private static final DateTimeFormatter RECOVERY_BACKUP_TIME =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS");
    private static final String RECOVERY_BACKUP_FOLDER = "ast_vehicle_recovery_backups";

    private StoredVehicleRepository() {
    }

    public static void move(ServerSubLevelContainer container, UUID subLevelId, Vector3d pos) throws IOException {
        SubLevel subLevel = tryLoadSubLevel(container, subLevelId);
        if (!(subLevel instanceof ServerSubLevel serverSubLevel)) throw new IllegalStateException("No sub-level for " + subLevelId.toString());

        Collection<SubLevel> relatedSublLevels = SubLevelHelper.getConnectedChain(subLevel);
        relatedSublLevels.remove(subLevel);
        SubLevelPhysicsSystem physicsSystem = SubLevelPhysicsSystem.get(container.getLevel());
        RigidBodyHandle physicsHandle = physicsSystem.getPhysicsHandle(serverSubLevel);
        Vector3d subLevelPos = serverSubLevel.logicalPose().position();
        for (SubLevel relatedSublevel : relatedSublLevels) {
            Vector3d relativePos = relatedSublevel.logicalPose().position().sub(subLevelPos, new Vector3d());
            RigidBodyHandle physicsHandle1 = physicsSystem.getPhysicsHandle((ServerSubLevel) relatedSublevel);
            physicsHandle1.teleport(pos.add(relativePos, new Vector3d()), relatedSublevel.logicalPose().orientation());
            physicsHandle1.addLinearAndAngularVelocity(physicsHandle1.getLinearVelocity(new Vector3d()).negate(), physicsHandle1.getAngularVelocity(new Vector3d()).negate());
        }
        physicsHandle.teleport(pos, subLevel.logicalPose().orientation());
        physicsHandle.addLinearAndAngularVelocity(physicsHandle.getLinearVelocity(new Vector3d()).negate(), physicsHandle.getAngularVelocity(new Vector3d()).negate());
    }

    public static void rename(ServerSubLevelContainer container, UUID subLevelId, String name) throws IOException {
        SubLevel subLevel = tryLoadSubLevel(container, subLevelId);
        if (!(subLevel instanceof ServerSubLevel serverSubLevel)) throw new IllegalStateException("No sub-level for " + subLevelId.toString());

        subLevel.setName(name);
        Vector3d pos = subLevel.logicalPose().position();
        container.getHoldingChunkMap().moveToUnloaded(serverSubLevel, new ChunkPos(BlockPos.containing(pos.x, pos.y, pos.z)));
    }

    public static void delete(ServerSubLevelContainer container, UUID subLevelId) throws IOException {
        SubLevel subLevel = tryLoadSubLevel(container, subLevelId);
        if (!(subLevel instanceof ServerSubLevel serverSubLevel)) throw new IllegalStateException("No sub-level for " + subLevelId.toString());

        SubLevelRemovalCoordinator.remove(container.getLevel(), container, List.of(serverSubLevel));
    }

    public static List<StoredVehicleSnapshot> snapshots(ServerSubLevelContainer container) throws IOException {
        SubLevelHoldingChunkMap chunkMap = container.getHoldingChunkMap();
        StoredVehicleView view = storedVehicleView(container);
        Map<UUID, StoredVehicleSnapshot> snapshots = new LinkedHashMap<>();
        if (chunkMap instanceof AccessibleChunkMap) {
            Object2ObjectMap<UUID, HoldingSubLevel> holdingSubLevels = ((AccessibleChunkMap) chunkMap).aeroToolGun$getAllHoldingSubLevels();
            for (UUID subLevelId : holdingSubLevels.keySet()) {
                HoldingSubLevel holdingSubLevel = holdingSubLevels.get(subLevelId);

                if (holdingSubLevel == null) continue;

                SubLevelData data = holdingSubLevel.data();
                String fullName = resolveName(data);
                Vector3d pos = data.pose().position();
                snapshots.put(subLevelId, new StoredVehicleSnapshot(subLevelId,
                        displayName(fullName, data.uuid()),
                        fullName,
                        pos, view.brokenIds().contains(data.uuid())));
            }
        }
        StoredSubLevelData stored = StoredSubLevelData.getOrCreate(container.getLevel());
        for (StoredSubLevelData.StoredSubLevelInfo info : stored.getStoredSubLevels()) {
            if (snapshots.containsKey(info.subLevelId())) {
                continue;
            }
            String fullName = info.name().isBlank() ? info.subLevelId().toString() : info.name();
            snapshots.put(info.subLevelId(), new StoredVehicleSnapshot(
                    info.subLevelId(),
                    displayName(fullName, info.subLevelId()),
                    fullName,
                    new Vector3d(info.pos()),
                    view.brokenIds().contains(info.subLevelId())
            ));
        }
        return List.copyOf(snapshots.values());
    }

    public static StoredVehicleSnapshot findSnapshot(ServerSubLevelContainer container, UUID subLevelId) throws IOException {
        if (subLevelId == null) return null;
        HoldingSubLevel holdingSubLevel = resolveHoldingSubLevel(container, subLevelId);
        if (holdingSubLevel == null) return null;
        SubLevelData data = holdingSubLevel.data();
        Vector3d pos = data.pose().position();
        String fullName = resolveName(data);
        return new StoredVehicleSnapshot(subLevelId, displayName(fullName, data.uuid()), fullName, pos, false);
    }

    public static SubLevelData findData(ServerSubLevelContainer container, UUID subLevelId) throws IOException {
        if (subLevelId == null) {
            return null;
        }
        HoldingSubLevel holdingSubLevel = resolveHoldingSubLevel(container, subLevelId);
        if (holdingSubLevel != null) {
            return holdingSubLevel.data();
        }
        return null;
    }

    public static RecoveryResult recover(
            ServerSubLevelContainer container,
            UUID subLevelId
    ) throws Exception {
        SubLevelStorage storage = container.getHoldingChunkMap().getStorage();
        StoredVehicleView view = storedVehicleView(container, storage);
        StoredVehicleIndex.Snapshot index = view.index();
        Map<UUID, HoldingSubLevel> inMemory = view.inMemory();
        StoredVehicleSnapshot snapshot = snapshotFor(view, subLevelId);
        if (snapshot == null) {
            throw new IOException("vehicle is no longer present in Sable storage");
        }
        if (!snapshot.broken()) {
            throw new IOException("vehicle storage is already healthy");
        }

        List<StoredSubLevelRecord> records = collectRecoverableChain(subLevelId, index, inMemory);
        StoredSubLevelRecord root = records.stream()
                .filter(record -> subLevelId.equals(record.data().uuid()))
                .findFirst()
                .orElseThrow(() -> new IOException("cached root vehicle data is missing"));
        ChunkPos targetChunk = chunkAt(root.data().pose().position());
        Set<ChunkPos> affectedChunks = new LinkedHashSet<>();
        affectedChunks.add(targetChunk);
        for (StoredSubLevelRecord record : records) {
            if (record.pointer() != null) {
                affectedChunks.add(record.pointer().chunkPos());
            }
        }
        storage.flush();
        Path backup = createStorageBackup(storage, affectedChunks, subLevelId, "recover");
        List<RecoveryWrite> writes = new ArrayList<>();
        RecoveryTransaction transaction = null;
        boolean committed = false;
        try {
            for (StoredSubLevelRecord record : records) {
                SubLevelData data = record.data();
                ChunkPos oldOriginLoadedChunk = data.getOriginLoadedChunk();
                data.setOriginLoadedChunk(targetChunk);
                GlobalSavedSubLevelPointer newPointer = storage.attemptSaveSubLevel(targetChunk, data);
                if (newPointer == null) {
                    data.setOriginLoadedChunk(oldOriginLoadedChunk);
                    throw new IOException("failed to allocate replacement storage for " + data.uuid());
                }
                writes.add(new RecoveryWrite(
                        data,
                        record.pointer(),
                        newPointer,
                        oldOriginLoadedChunk,
                        canReplaceOldPointer(storage, index, data.uuid(), record.pointer())
                ));
                SubLevelData verification = storage.attemptLoadSubLevel(
                        newPointer.chunkPos(),
                        newPointer.local()
                );
                if (verification == null || !data.uuid().equals(verification.uuid())) {
                    throw new IOException("replacement storage verification failed for " + data.uuid());
                }
            }

            transaction = prepareRecoveryTransaction(
                    container,
                    storage,
                    targetChunk,
                    writes,
                    inMemory
            );
            applyRecoveryTransaction(container, storage, transaction);
            storage.flush();
            verifyRecoveryWrites(storage, transaction);
            committed = true;

            try {
                for (RecoveryWrite write : writes) {
                    if (shouldRetireOldPointer(write, writes)
                            && !write.oldPointer().equals(write.newPointer())) {
                        storage.attemptSaveSubLevel(write.oldPointer(), null);
                    }
                }
                storage.flush();
            } catch (Exception cleanupFailure) {
                AeronauticsStructureToolMod.LOGGER.warn(
                        "Recovered ghost vehicle {}, but old Sable storage slots could not be fully cleaned",
                        subLevelId,
                        cleanupFailure
                );
            }
            StoredVehicleIndex.invalidate(storage);
            try {
                container.getHoldingChunkMap().processChanges();
            } catch (RuntimeException loadFailure) {
                AeronauticsStructureToolMod.LOGGER.warn(
                        "Recovered ghost vehicle {}, but Sable did not immediately process the repaired holding chunk",
                        subLevelId,
                        loadFailure
                );
            }
            AeronauticsStructureToolMod.LOGGER.warn(
                    "Rebuilt Sable storage for ghost vehicle {} and {} sublevel(s); backup is at {}",
                    subLevelId,
                    records.size(),
                    backup
            );
            return new RecoveryResult(records.size(), backup);
        } catch (Exception failure) {
            if (!committed) {
                rollbackRecovery(container, storage, transaction, writes);
            }
            StoredVehicleIndex.invalidate(storage);
            AeronauticsStructureToolMod.LOGGER.error(
                    "Failed to rebuild Sable storage for ghost vehicle {}; backup is at {}",
                    subLevelId,
                    backup,
                    failure
            );
            throw failure;
        }
    }

    public static GhostCreationResult createGhost(
            ServerSubLevelContainer container,
            UUID subLevelId
    ) throws Exception {
        SubLevelStorage storage = container.getHoldingChunkMap().getStorage();
        StoredVehicleSnapshot snapshot = findSnapshot(container, subLevelId);
        if (snapshot == null) {
            throw new IOException("vehicle is no longer present in Sable storage");
        }
        if (snapshot.broken()) {
            throw new IOException("vehicle is already a ghost vehicle");
        }

        StoredSubLevelRecord record = findRecord(container, subLevelId);
        if (record == null || !isUsableData(record.data()) || record.pointer() == null) {
            throw new IOException("vehicle has no recoverable cached storage record");
        }
        SubLevelData stored = storage.attemptLoadSubLevel(
                record.pointer().chunkPos(),
                record.pointer().local()
        );
        if (stored == null || !subLevelId.equals(stored.uuid())) {
            throw new IOException("vehicle storage pointer is not healthy enough for the test");
        }

        storage.flush();
        Path backup = createStorageBackup(
                storage,
                Set.of(record.pointer().chunkPos()),
                subLevelId,
                "create_ghost"
        );
        SubLevelHoldingChunk holdingChunk = SableHoldingStorageAccess.getOrLoadHoldingChunk(
                container,
                record.pointer().chunkPos(),
                true
        );
        if (holdingChunk == null) {
            throw new IOException("failed to load the Sable holding chunk");
        }
        HoldingSubLevel holding = new HoldingSubLevel(record.data(), record.pointer());
        if (!holdingChunk.getSubLevelPointers().contains(record.pointer().local())) {
            holdingChunk.getSubLevelPointers().add(record.pointer().local());
        }
        holdingChunk.acceptHoldingSubLevel(holding);
        SableHoldingStorageAccess.registerHoldingSubLevel(container, holding);
        storage.attemptSaveHoldingChunk(record.pointer().chunkPos(), holdingChunk);
        SableHoldingStorageAccess.markHoldingChunkDirty(container, record.pointer().chunkPos());
        storage.flush();

        try {
            storage.attemptSaveSubLevel(record.pointer(), null);
            storage.flush();
            if (storage.attemptLoadSubLevel(record.pointer().chunkPos(), record.pointer().local()) != null) {
                throw new IOException("Sable storage slot could not be cleared");
            }
        } catch (Exception failure) {
            storage.attemptSaveSubLevel(record.pointer(), record.data());
            storage.flush();
            throw failure;
        }

        StoredVehicleIndex.invalidate(storage);
        AeronauticsStructureToolMod.LOGGER.warn(
                "Intentionally created Sable ghost vehicle {} at pointer {}; backup is at {}",
                subLevelId,
                record.pointer(),
                backup
        );
        return new GhostCreationResult(backup);
    }

    public static GhostCreationResult createGhostFromLoaded(
            ServerSubLevelContainer container,
            ServerSubLevel root
    ) throws Exception {
        if (root == null || root.isRemoved()) {
            throw new IOException("target physical structure is no longer available");
        }

        Map<UUID, ServerSubLevel> uniqueChain = new LinkedHashMap<>();
        for (ServerSubLevel subLevel : SubLevelHelper.getLoadingDependencyChain(root)) {
            if (subLevel != null) {
                uniqueChain.put(subLevel.getUniqueId(), subLevel);
            }
        }
        uniqueChain.putIfAbsent(root.getUniqueId(), root);

        UUID rootId = root.getUniqueId();
        Set<UUID> chainIds = new LinkedHashSet<>(uniqueChain.keySet());
        ChunkPos holdingChunkPos = chunkAt(root.logicalPose().position());
        var holdingMap = container.getHoldingChunkMap();
        SubLevelStorage storage = holdingMap.getStorage();

        // Persist the exact live state before deliberately breaking its storage pointer.
        holdingMap.saveAll();
        StoredVehicleIndex.invalidate(storage);
        for (ServerSubLevel subLevel : uniqueChain.values()) {
            GlobalSavedSubLevelPointer pointer = subLevel.getLastSerializationPointer();
            if (pointer == null) {
                throw new IOException("Sable did not assign a storage pointer to " + subLevel.getUniqueId());
            }
            SubLevelData saved = storage.attemptLoadSubLevel(pointer.chunkPos(), pointer.local());
            if (saved == null || !subLevel.getUniqueId().equals(saved.uuid())) {
                throw new IOException("Sable did not save a verifiable copy of " + subLevel.getUniqueId());
            }
        }

        try {
            holdingMap.moveToUnloaded(root, holdingChunkPos);
            GhostCreationResult result = createGhost(container, rootId);
            detachLoadedHoldingChain(container, chainIds, holdingChunkPos);
            return result;
        } catch (Exception failure) {
            boolean anyUnloaded = chainIds.stream().anyMatch(id -> container.getSubLevel(id) == null);
            if (anyUnloaded) {
                try {
                    restoreLoadedGhostCreation(container, chainIds, holdingChunkPos);
                } catch (Exception rollbackFailure) {
                    AeronauticsStructureToolMod.LOGGER.error(
                            "Failed to restore loaded vehicle {} after ghost creation failed",
                            rootId,
                            rollbackFailure
                    );
                    failure.addSuppressed(rollbackFailure);
                }
            }
            throw failure;
        }
    }

    private static void detachLoadedHoldingChain(
            ServerSubLevelContainer container,
            Set<UUID> chainIds,
            ChunkPos holdingChunkPos
    ) throws Exception {
        Set<ChunkPos> chunks = holdingChunkPositions(container, chainIds, holdingChunkPos);
        for (ChunkPos chunkPos : chunks) {
            SubLevelHoldingChunk holdingChunk = SableHoldingStorageAccess.getOrLoadHoldingChunk(
                    container,
                    chunkPos,
                    false
            );
            if (holdingChunk == null) {
                continue;
            }
            for (UUID id : chainIds) {
                SableHoldingStorageAccess.removeLoadedHoldingSubLevel(holdingChunk, id);
            }
        }
    }

    private static Set<ChunkPos> holdingChunkPositions(
            ServerSubLevelContainer container,
            Set<UUID> chainIds,
            ChunkPos holdingChunkPos
    ) throws IOException {
        Set<ChunkPos> chunks = new LinkedHashSet<>();
        chunks.add(holdingChunkPos);
        for (UUID id : chainIds) {
            HoldingSubLevel holding = container.getHoldingChunkMap().getHoldingSubLevel(id);
            if (holding == null || holding.pointer() == null) {
                throw new IOException("Sable did not retain the unloaded data for " + id);
            }
            chunks.add(holding.pointer().chunkPos());
        }
        return chunks;
    }

    private static void restoreLoadedGhostCreation(
            ServerSubLevelContainer container,
            Set<UUID> chainIds,
            ChunkPos holdingChunkPos
    ) throws Exception {
        var holdingMap = container.getHoldingChunkMap();
        SubLevelStorage storage = holdingMap.getStorage();
        Map<UUID, HoldingSubLevel> holdings = new LinkedHashMap<>();
        Set<ChunkPos> chunks = new LinkedHashSet<>();
        chunks.add(holdingChunkPos);

        for (UUID id : chainIds) {
            if (container.getSubLevel(id) instanceof ServerSubLevel) {
                continue;
            }
            HoldingSubLevel holding = holdingMap.getHoldingSubLevel(id);
            if (holding == null || holding.pointer() == null) {
                throw new IOException("cannot restore missing cached data for " + id);
            }
            holdings.put(id, holding);
            chunks.add(holding.pointer().chunkPos());
        }
        if (holdings.isEmpty()) {
            return;
        }

        for (ChunkPos chunkPos : chunks) {
            SubLevelHoldingChunk holdingChunk = SableHoldingStorageAccess.getOrLoadHoldingChunk(
                    container,
                    chunkPos,
                    chunkPos.equals(holdingChunkPos)
            );
            if (holdingChunk == null) {
                continue;
            }
            for (UUID id : chainIds) {
                SableHoldingStorageAccess.removeLoadedHoldingSubLevel(holdingChunk, id);
            }
        }
        SubLevelHoldingChunk reloadChunk = SableHoldingStorageAccess.getOrLoadHoldingChunk(
                container,
                holdingChunkPos,
                true
        );
        if (reloadChunk == null) {
            throw new IOException("failed to prepare Sable rollback holding chunk");
        }
        for (HoldingSubLevel holding : holdings.values()) {
            GlobalSavedSubLevelPointer pointer = holding.pointer();
            storage.attemptSaveSubLevel(pointer, holding.data());
            SubLevelHoldingChunk pointerChunk = SableHoldingStorageAccess.getOrLoadHoldingChunk(
                    container,
                    pointer.chunkPos(),
                    true
            );
            if (pointerChunk == null) {
                throw new IOException("failed to restore Sable pointer chunk for " + holding.data().uuid());
            }
            if (!pointerChunk.getSubLevelPointers().contains(pointer.local())) {
                pointerChunk.getSubLevelPointers().add(pointer.local());
            }
            reloadChunk.acceptHoldingSubLevel(holding);
            SableHoldingStorageAccess.registerHoldingSubLevel(container, holding);
        }
        for (ChunkPos chunkPos : chunks) {
            SubLevelHoldingChunk holdingChunk = SableHoldingStorageAccess.getOrLoadHoldingChunk(
                    container,
                    chunkPos,
                    true
            );
            storage.attemptSaveHoldingChunk(chunkPos, holdingChunk);
            SableHoldingStorageAccess.markHoldingChunkDirty(container, chunkPos);
        }
        storage.flush();
        StoredVehicleIndex.invalidate(storage);
        holdingMap.processChanges();
    }

    private static List<StoredSubLevelRecord> collectRecoverableChain(
            UUID rootSubLevelId,
            StoredVehicleIndex.Snapshot index,
            Map<UUID, HoldingSubLevel> inMemory
    ) throws IOException {
        Map<UUID, StoredSubLevelRecord> records = new LinkedHashMap<>();
        List<UUID> queue = new ArrayList<>();
        queue.add(rootSubLevelId);
        for (int i = 0; i < queue.size(); i++) {
            UUID subLevelId = queue.get(i);
            if (records.containsKey(subLevelId)) {
                continue;
            }
            StoredSubLevelRecord record = resolveRecoverableRecord(subLevelId, index, inMemory);
            if (record == null) {
                throw new IOException("cached dependency data is missing for " + subLevelId);
            }
            if (!isUsableData(record.data())) {
                throw new IOException("cached pose, bounds, or NBT is invalid for " + subLevelId);
            }
            records.put(subLevelId, record);
            List<UUID> dependencies = record.data().dependencies();
            for (UUID dependency : dependencies) {
                if (dependency == null) {
                    throw new IOException("cached dependency UUID is missing for " + subLevelId);
                }
                if (!records.containsKey(dependency) && !queue.contains(dependency)) {
                    queue.add(dependency);
                }
            }
        }
        return new ArrayList<>(records.values());
    }

    private static StoredSubLevelRecord resolveRecoverableRecord(
            UUID subLevelId,
            StoredVehicleIndex.Snapshot index,
            Map<UUID, HoldingSubLevel> inMemory
    ) {
        HoldingSubLevel holding = inMemory.get(subLevelId);
        if (holding != null) {
            return new StoredSubLevelRecord(holding.data(), holding.pointer());
        }
        StoredVehicleIndex.Entry indexed = index.entries().get(subLevelId);
        return indexed == null ? null : new StoredSubLevelRecord(indexed.data(), indexed.pointer());
    }

    private static boolean canReplaceOldPointer(
            SubLevelStorage storage,
            StoredVehicleIndex.Snapshot index,
            UUID expectedId,
            GlobalSavedSubLevelPointer pointer
    ) {
        if (pointer == null) {
            return false;
        }
        for (Map.Entry<UUID, StoredVehicleIndex.Entry> entry : index.entries().entrySet()) {
            if (pointer.equals(entry.getValue().pointer()) && !expectedId.equals(entry.getKey())) {
                return false;
            }
        }
        SubLevelData stored = storage.attemptLoadSubLevel(pointer.chunkPos(), pointer.local());
        return stored == null || expectedId.equals(stored.uuid());
    }

    private static boolean shouldRetireOldPointer(
            RecoveryWrite write,
            List<RecoveryWrite> writes
    ) {
        if (!write.replaceOldPointer() || write.oldPointer() == null) {
            return false;
        }
        for (RecoveryWrite other : writes) {
            if (other != write && write.oldPointer().equals(other.newPointer())) {
                return false;
            }
        }
        return true;
    }

    private static ChunkPos chunkAt(Vector3d position) {
        return new ChunkPos(BlockPos.containing(position.x, position.y, position.z));
    }

    private static Path createStorageBackup(
            SubLevelStorage storage,
            Collection<ChunkPos> chunks,
            UUID subLevelId,
            String operation
    ) throws IOException {
        Path folder = storage.getFolder().toAbsolutePath().normalize();
        Path backup = folder.resolve(RECOVERY_BACKUP_FOLDER).resolve(
                RECOVERY_BACKUP_TIME.format(LocalDateTime.now())
                        + "_" + operation + "_" + subLevelId
        );
        Files.createDirectories(backup);
        Set<String> regionPrefixes = new LinkedHashSet<>();
        for (ChunkPos chunk : chunks) {
            regionPrefixes.add("r." + (chunk.x >> 5) + "." + (chunk.z >> 5));
        }
        try (var paths = Files.list(folder)) {
            for (Path source : paths.filter(Files::isRegularFile).toList()) {
                String fileName = source.getFileName().toString();
                boolean relevant = regionPrefixes.stream().anyMatch(prefix ->
                        fileName.equals(prefix + ".slvlr")
                                || (fileName.startsWith(prefix + ".") && fileName.endsWith(".slvls"))
                );
                if (relevant) {
                    Files.copy(
                            source,
                            backup.resolve(fileName),
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.COPY_ATTRIBUTES
                    );
                }
            }
        }
        return backup;
    }

    private static RecoveryTransaction prepareRecoveryTransaction(
            ServerSubLevelContainer container,
            SubLevelStorage storage,
            ChunkPos targetChunk,
            List<RecoveryWrite> writes,
            Map<UUID, HoldingSubLevel> inMemory
    ) throws Exception {
        Set<ChunkPos> chunkPositions = new LinkedHashSet<>();
        chunkPositions.add(targetChunk);
        for (RecoveryWrite write : writes) {
            if (write.oldPointer() != null) {
                chunkPositions.add(write.oldPointer().chunkPos());
            }
        }

        Map<ChunkPos, HoldingChunkSnapshot> chunks = new LinkedHashMap<>();
        for (ChunkPos chunkPos : chunkPositions) {
            SubLevelHoldingChunk holdingChunk = SableHoldingStorageAccess.getOrLoadHoldingChunk(
                    container,
                    chunkPos,
                    chunkPos.equals(targetChunk)
            );
            if (holdingChunk == null) {
                holdingChunk = storage.attemptLoadHoldingChunk(chunkPos);
            }
            if (holdingChunk != null) {
                chunks.put(chunkPos, new HoldingChunkSnapshot(
                        holdingChunk,
                        List.copyOf(holdingChunk.getSubLevelPointers())
                ));
            }
        }
        if (!chunks.containsKey(targetChunk)) {
            throw new IOException("failed to prepare the replacement Sable holding chunk");
        }

        Map<UUID, HoldingSubLevel> originalHolding = new LinkedHashMap<>();
        for (RecoveryWrite write : writes) {
            HoldingSubLevel original = container.getHoldingChunkMap().getHoldingSubLevel(write.data().uuid());
            if (original == null) {
                original = inMemory.get(write.data().uuid());
            }
            if (original != null) {
                originalHolding.put(write.data().uuid(), original);
            }
        }
        return new RecoveryTransaction(targetChunk, writes, chunks, originalHolding);
    }

    private static void applyRecoveryTransaction(
            ServerSubLevelContainer container,
            SubLevelStorage storage,
            RecoveryTransaction transaction
    ) throws Exception {
        SubLevelHoldingChunk target = transaction.chunks().get(transaction.targetChunk()).chunk();
        for (RecoveryWrite write : transaction.writes()) {
            if (shouldRetireOldPointer(write, transaction.writes())) {
                HoldingChunkSnapshot oldChunk = transaction.chunks().get(write.oldPointer().chunkPos());
                if (oldChunk != null) {
                    oldChunk.chunk().getSubLevelPointers().remove(write.oldPointer().local());
                    SableHoldingStorageAccess.removeLoadedHoldingSubLevel(
                            oldChunk.chunk(),
                            write.data().uuid()
                    );
                }
            }
            if (!target.getSubLevelPointers().contains(write.newPointer().local())) {
                target.getSubLevelPointers().add(write.newPointer().local());
            }
            HoldingSubLevel replacement = new HoldingSubLevel(write.data(), write.newPointer());
            target.acceptHoldingSubLevel(replacement);
            SableHoldingStorageAccess.registerHoldingSubLevel(container, replacement);
        }
        saveRecoveryHoldingChunks(container, storage, transaction.chunks());
    }

    private static void verifyRecoveryWrites(
            SubLevelStorage storage,
            RecoveryTransaction transaction
    ) throws IOException {
        SubLevelHoldingChunk target = transaction.chunks().get(transaction.targetChunk()).chunk();
        for (RecoveryWrite write : transaction.writes()) {
            if (!target.getSubLevelPointers().contains(write.newPointer().local())) {
                throw new IOException("replacement pointer was not saved for " + write.data().uuid());
            }
            SubLevelData data = storage.attemptLoadSubLevel(
                    write.newPointer().chunkPos(),
                    write.newPointer().local()
            );
            if (data == null || !write.data().uuid().equals(data.uuid())) {
                throw new IOException("replacement data became unreadable for " + write.data().uuid());
            }
        }
    }

    private static void rollbackRecovery(
            ServerSubLevelContainer container,
            SubLevelStorage storage,
            RecoveryTransaction transaction,
            List<RecoveryWrite> writes
    ) {
        try {
            if (transaction != null) {
                for (HoldingChunkSnapshot snapshot : transaction.chunks().values()) {
                    List<SavedSubLevelPointer> pointers = snapshot.chunk().getSubLevelPointers();
                    pointers.clear();
                    pointers.addAll(snapshot.originalPointers());
                    for (RecoveryWrite write : transaction.writes()) {
                        SableHoldingStorageAccess.removeLoadedHoldingSubLevel(
                                snapshot.chunk(),
                                write.data().uuid()
                        );
                    }
                }
                for (RecoveryWrite write : transaction.writes()) {
                    UUID id = write.data().uuid();
                    SableHoldingStorageAccess.unregisterHoldingSubLevel(container, id);
                    HoldingSubLevel original = transaction.originalHolding().get(id);
                    if (original != null) {
                        if (original.pointer() != null) {
                            HoldingChunkSnapshot originalChunk = transaction.chunks().get(
                                    original.pointer().chunkPos()
                            );
                            if (originalChunk != null) {
                                originalChunk.chunk().acceptHoldingSubLevel(original);
                            }
                        }
                        SableHoldingStorageAccess.registerHoldingSubLevel(container, original);
                    }
                }
                saveRecoveryHoldingChunks(container, storage, transaction.chunks());
            }
            for (RecoveryWrite write : writes) {
                write.data().setOriginLoadedChunk(write.oldOriginLoadedChunk());
                storage.attemptSaveSubLevel(write.newPointer(), null);
            }
            storage.flush();
        } catch (Exception rollbackFailure) {
            AeronauticsStructureToolMod.LOGGER.error(
                    "Failed to roll back a Sable ghost-vehicle recovery transaction",
                    rollbackFailure
            );
        }
    }

    private static void saveRecoveryHoldingChunks(
            ServerSubLevelContainer container,
            SubLevelStorage storage,
            Map<ChunkPos, HoldingChunkSnapshot> chunks
    ) throws Exception {
        for (Map.Entry<ChunkPos, HoldingChunkSnapshot> entry : chunks.entrySet()) {
            storage.attemptSaveHoldingChunk(entry.getKey(), entry.getValue().chunk());
            SableHoldingStorageAccess.markHoldingChunkDirty(container, entry.getKey());
        }
    }

    public static String resolveName(SubLevelData data) {
        String name = data.fullTag().getString("display_name");
        if (!name.isBlank()) {
            return name;
        }
        return data.uuid().toString();
    }

    private static String displayName(String fullName, UUID subLevelId) {
        return fullName.equals(subLevelId.toString()) ? fullName.substring(0, 14) : fullName;
    }

    public static void clearCache() {
        StoredVehicleIndex.clear();
    }

    private static StoredVehicleSnapshot snapshotFor(StoredVehicleView view, UUID subLevelId) {
        StoredSubLevelRecord record = view.records().get(subLevelId);
        if (record == null || record.data() == null) {
            return null;
        }
        SubLevelData data = record.data();
        Vector3d position = safePosition(data, record.pointer());
        String fullName = resolveName(data);
        String displayName = fullName.equals(data.uuid().toString()) ? fullName.substring(0, 14) : fullName;
        return new StoredVehicleSnapshot(
                data.uuid(),
                displayName,
                fullName,
                position,
                view.brokenIds().contains(data.uuid())
        );
    }

    private static StoredVehicleView storedVehicleView(
            ServerSubLevelContainer container
    ) throws IOException {
        return storedVehicleView(container, container.getHoldingChunkMap().getStorage());
    }

    private static StoredVehicleView storedVehicleView(
            ServerSubLevelContainer container,
            SubLevelStorage storage
    ) throws IOException {
        StoredVehicleIndex.Snapshot index = StoredVehicleIndex.snapshot(storage);
        Map<UUID, HoldingSubLevel> inMemory = inMemorySubLevels(container);
        Map<UUID, StoredSubLevelRecord> records = new LinkedHashMap<>();
        for (Map.Entry<UUID, StoredVehicleIndex.Entry> entry : index.entries().entrySet()) {
            records.put(entry.getKey(), new StoredSubLevelRecord(
                    entry.getValue().data(),
                    entry.getValue().pointer()
            ));
        }
        for (Map.Entry<UUID, HoldingSubLevel> entry : inMemory.entrySet()) {
            records.put(entry.getKey(), new StoredSubLevelRecord(
                    entry.getValue().data(),
                    entry.getValue().pointer()
            ));
        }

        Map<UUID, StoredVehicleHealthGraph.Node> nodes = new LinkedHashMap<>();
        for (Map.Entry<UUID, StoredSubLevelRecord> entry : records.entrySet()) {
            UUID id = entry.getKey();
            StoredSubLevelRecord record = entry.getValue();
            SubLevelData data = record.data();
            List<UUID> dependencies = data == null ? null : data.dependencies();
            boolean pointerResolved = record.pointer() == null
                    ? inMemory.containsKey(id)
                    : index.resolves(id, record.pointer());
            nodes.put(id, new StoredVehicleHealthGraph.Node(
                    isUsableData(data) && pointerResolved,
                    dependencies == null ? List.of() : dependencies
            ));
        }
        return new StoredVehicleView(
                index,
                Map.copyOf(inMemory),
                Map.copyOf(records),
                StoredVehicleHealthGraph.brokenIds(nodes)
        );
    }

    private static Map<UUID, HoldingSubLevel> inMemorySubLevels(ServerSubLevelContainer container) {
        Map<UUID, HoldingSubLevel> inMemory = new LinkedHashMap<>();
        for (HoldingSubLevel holdingSubLevel : SableHoldingStorageAccess.holdingSubLevels(container)) {
            if (holdingSubLevel != null) {
                inMemory.put(holdingSubLevel.data().uuid(), holdingSubLevel);
            }
        }
        return inMemory;
    }

    private static boolean isUsableData(SubLevelData data) {
        if (data == null) {
            return false;
        }
        try {
            Vector3d position = data.pose().position();
            var orientation = data.pose().orientation();
            return position != null
                    && Double.isFinite(position.x)
                    && Double.isFinite(position.y)
                    && Double.isFinite(position.z)
                    && orientation != null
                    && Double.isFinite(orientation.x)
                    && Double.isFinite(orientation.y)
                    && Double.isFinite(orientation.z)
                    && Double.isFinite(orientation.w)
                    && Double.isFinite(data.bounds().minX())
                    && Double.isFinite(data.bounds().minY())
                    && Double.isFinite(data.bounds().minZ())
                    && Double.isFinite(data.bounds().maxX())
                    && Double.isFinite(data.bounds().maxY())
                    && Double.isFinite(data.bounds().maxZ())
                    && data.bounds().minX() <= data.bounds().maxX()
                    && data.bounds().minY() <= data.bounds().maxY()
                    && data.bounds().minZ() <= data.bounds().maxZ();
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private static Vector3d safePosition(SubLevelData data, GlobalSavedSubLevelPointer pointer) {
        if (isUsableData(data)) {
            return new Vector3d(data.pose().position());
        }
        if (pointer != null) {
            return new Vector3d(
                    pointer.chunkPos().getMiddleBlockX(),
                    0.0D,
                    pointer.chunkPos().getMiddleBlockZ()
            );
        }
        return new Vector3d();
    }

    private static StoredSubLevelRecord findRecord(ServerSubLevelContainer container, UUID subLevelId) throws IOException {
        if (subLevelId == null) {
            return null;
        }
        HoldingSubLevel holdingSubLevel = resolveHoldingSubLevel(container, subLevelId);
        if (holdingSubLevel != null && holdingSubLevel.pointer() != null) {
            return new StoredSubLevelRecord(holdingSubLevel.data(), holdingSubLevel.pointer());
        }

        return null;
    }

    private static SubLevel tryLoadSubLevel(ServerSubLevelContainer container, UUID subLevelId) throws IOException {
        SubLevelHoldingChunkMap holdingChunkMap = container.getHoldingChunkMap();
        HoldingSubLevel holdingSubLevel = resolveHoldingSubLevel(container, subLevelId);
        if (holdingSubLevel == null) throw new IllegalStateException("No sub-level for " + subLevelId.toString());
        SubLevelHoldingChunk holdingChunk = findHoldingChunk(holdingChunkMap, subLevelId);
        if (holdingChunk == null) throw new IllegalStateException("Sub-level " + subLevelId + " in the holding chunk map, but it didn't in any holding chunk!");

        GlobalSavedSubLevelPointer oldPointer = holdingSubLevel.pointer();
        GlobalSavedSubLevelPointer actualPointer = new GlobalSavedSubLevelPointer(
                holdingChunk.getChunkPos(),
                oldPointer != null ? oldPointer.storageIndex() : 0,
                oldPointer != null ? oldPointer.subLevelIndex() : 0);
        holdingChunkMap.snatchAndLoad(actualPointer, subLevelId);
        return container.getSubLevel(subLevelId);
    }

    private static @Nullable HoldingSubLevel resolveHoldingSubLevel(
            ServerSubLevelContainer container,
            UUID subLevelId
    ) throws IOException {
        if (subLevelId == null) {
            return null;
        }
        SubLevelHoldingChunkMap holdingChunkMap = container.getHoldingChunkMap();
        HoldingSubLevel holdingSubLevel = holdingChunkMap.getHoldingSubLevel(subLevelId);
        if (holdingSubLevel != null) {
            return holdingSubLevel;
        }
        StoredSubLevelData.StoredSubLevelInfo info = StoredSubLevelData.getOrCreate(container.getLevel())
                .getStoredSubLevel(subLevelId);
        if (info == null) {
            return null;
        }
        try {
            SableHoldingStorageAccess.getOrLoadHoldingChunk(container, info.chunkPos(), false);
        } catch (ReflectiveOperationException exception) {
            throw new IOException("failed to load the holding chunk for stored sub-level " + subLevelId, exception);
        }
        holdingSubLevel = holdingChunkMap.getHoldingSubLevel(subLevelId);
        if (holdingSubLevel != null) {
            return holdingSubLevel;
        }
        StoredVehicleIndex.Entry entry = StoredVehicleIndex.entries(holdingChunkMap.getStorage()).get(subLevelId);
        if (entry == null) {
            return null;
        }
        try {
            SableHoldingStorageAccess.getOrLoadHoldingChunk(container, entry.pointer().chunkPos(), false);
        } catch (ReflectiveOperationException exception) {
            throw new IOException("failed to load the holding chunk for indexed sub-level " + subLevelId, exception);
        }
        return holdingChunkMap.getHoldingSubLevel(subLevelId);
    }

    private static @Nullable SubLevelHoldingChunk findHoldingChunk(final SubLevelHoldingChunkMap map, final UUID subLevelId) {
        if (!(map instanceof AccessibleChunkMap accessible)) return null;
        for (final SubLevelHoldingChunk holdingChunk : accessible.aeroToolGun$getLoadedHoldingChunks().values()) {
            for (final HoldingSubLevel held : holdingChunk.getLoadedHoldingSubLevels()) {
                if (held.data().uuid().equals(subLevelId)) return holdingChunk;
            }
        }
        return null;
    }

    private record StoredSubLevelRecord(SubLevelData data, GlobalSavedSubLevelPointer pointer) {
    }

    private record StoredVehicleView(
            StoredVehicleIndex.Snapshot index,
            Map<UUID, HoldingSubLevel> inMemory,
            Map<UUID, StoredSubLevelRecord> records,
            Set<UUID> brokenIds
    ) {
    }

    private record RecoveryWrite(
            SubLevelData data,
            GlobalSavedSubLevelPointer oldPointer,
            GlobalSavedSubLevelPointer newPointer,
            ChunkPos oldOriginLoadedChunk,
            boolean replaceOldPointer
    ) {
    }

    private record HoldingChunkSnapshot(
            SubLevelHoldingChunk chunk,
            List<SavedSubLevelPointer> originalPointers
    ) {
    }

    private record RecoveryTransaction(
            ChunkPos targetChunk,
            List<RecoveryWrite> writes,
            Map<ChunkPos, HoldingChunkSnapshot> chunks,
            Map<UUID, HoldingSubLevel> originalHolding
    ) {
    }

    public record RecoveryResult(int subLevelCount, Path backupDirectory) {
    }

    public record GhostCreationResult(Path backupDirectory) {
    }
}
