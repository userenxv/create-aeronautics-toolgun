package com.enxv.aeronauticsstructuretool.vehicle.storage;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3d;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class StoredSubLevelData extends SavedData {
    public static final String ID = "aerotoolgun_storedsublevels";

    private final Map<UUID, StoredSubLevelInfo> storedSubLevels;

    public StoredSubLevelData() {
        this.storedSubLevels = new HashMap<>();
    }

    public static StoredSubLevelData getOrCreate(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(StoredSubLevelData::new, StoredSubLevelData::load, DataFixTypes.LEVEL), ID);
    }

    private static StoredSubLevelData load(CompoundTag compoundTag, HolderLookup.Provider provider) {
        StoredSubLevelData data = new StoredSubLevelData();
        for (Tag entry : compoundTag.getList("sublevels", 10)) {
            CompoundTag compoundEntry = (CompoundTag) entry;
            UUID subLevelId = compoundEntry.getUUID("sublevel_id");
            Vector3d pos = new Vector3d(compoundEntry.getDouble("pos_x"),
                    compoundEntry.getDouble("pos_y"),
                    compoundEntry.getDouble("pos_z"));
            ChunkPos chunkPos = new ChunkPos(compoundEntry.getInt("chunk_x"), compoundEntry.getInt("chunk_z"));
            data.storedSubLevels.put(subLevelId, new StoredSubLevelInfo(
                    subLevelId,
                    compoundEntry.getString("name"),
                    pos,
                    chunkPos
            ));
        }
        return data;
    }

    @NotNull
    public CompoundTag save(CompoundTag compoundTag, @NotNull HolderLookup.Provider provider) {
        ListTag entries = new ListTag();
        storedSubLevels.forEach(((uuid, storedSubLevelInfo) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("sublevel_id", uuid);
            entry.putString("name", storedSubLevelInfo.name());
            entry.putDouble("pos_x", storedSubLevelInfo.pos().x);
            entry.putDouble("pos_y", storedSubLevelInfo.pos().y);
            entry.putDouble("pos_z", storedSubLevelInfo.pos().z);
            entry.putInt("chunk_x", storedSubLevelInfo.chunkPos().x);
            entry.putInt("chunk_z", storedSubLevelInfo.chunkPos().z);

            entries.add(entry);
        }));
        compoundTag.put("sublevels", entries);
        return compoundTag;
    }

    public StoredSubLevelInfo getStoredSubLevel(UUID subLevelId) {
        return storedSubLevels.get(subLevelId);
    }

    public Collection<StoredSubLevelInfo> getStoredSubLevels() {
        return List.copyOf(storedSubLevels.values());
    }

    public StoredSubLevelInfo removeStoredSubLevel(UUID subLevelId) {
        StoredSubLevelInfo removed = storedSubLevels.remove(subLevelId);
        if (removed != null) this.setDirty();
        return removed;
    }

    public void recordLastSeen(UUID subLevelId, String name, Vector3d pos, ChunkPos chunkPos) {
        storedSubLevels.put(subLevelId, new StoredSubLevelInfo(
                subLevelId,
                name,
                pos,
                chunkPos
        ));
        this.setDirty();
    }

    public record StoredSubLevelInfo(
            UUID subLevelId,
            String name,
            Vector3d pos,
            ChunkPos chunkPos) {
        public StoredSubLevelInfo {
            name = name == null ? "" : name;
            pos = new Vector3d(pos);
        }
    }
}
