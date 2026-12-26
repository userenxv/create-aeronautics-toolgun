package com.enxv.aeronauticsstructuretool.toolgun.constraint.persistence;

import com.enxv.aeronauticsstructuretool.AeronauticsStructureToolMod;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.enxv.aeronauticsstructuretool.toolgun.constraint.persistence.ConstraintNbtKeys.CONSTRAINTS_TAG;

public final class ConstraintSavedData extends SavedData {
    private static final String SAVE_ID = "create_aeronautics_toolgun_constraints";
    private final Map<UUID, PersistentConstraint> constraints = new LinkedHashMap<>();
    private Map<Endpoint, Set<UUID>> connections;

    private record Endpoint(String dimensionId, UUID subLevelId) {
    }

    public static ConstraintSavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(factory(), SAVE_ID);
    }

    private static Factory<ConstraintSavedData> factory() {
        return new Factory<>(ConstraintSavedData::new, ConstraintSavedData::load);
    }

    private static ConstraintSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        ConstraintSavedData data = new ConstraintSavedData();
        if (!tag.contains(CONSTRAINTS_TAG)) {
            return data;
        }
        if (!(tag.get(CONSTRAINTS_TAG) instanceof ListTag list)) {
            AeronauticsStructureToolMod.LOGGER.error(
                    "Persistent toolgun constraint root '{}' is not a list; no constraints were loaded",
                    CONSTRAINTS_TAG
            );
            return data;
        }
        if (!list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND) {
            AeronauticsStructureToolMod.LOGGER.error(
                    "Persistent toolgun constraint root '{}' does not contain compound entries; no constraints were loaded",
                    CONSTRAINTS_TAG
            );
            return data;
        }
        for (int i = 0; i < list.size(); i++) {
            try {
                PersistentConstraint constraint = ConstraintPersistentCodec.read(list.getCompound(i));
                PersistentConstraint previous = data.constraints.putIfAbsent(
                        constraint.constraintId(),
                        constraint
                );
                if (previous != null) {
                    AeronauticsStructureToolMod.LOGGER.error(
                            "Ignoring duplicate persistent toolgun constraint ID {} at entry {}",
                            constraint.constraintId(),
                            i
                    );
                }
            } catch (RuntimeException exception) {
                AeronauticsStructureToolMod.LOGGER.error(
                        "Skipping invalid persistent toolgun constraint entry {}",
                        i,
                        exception
                );
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (PersistentConstraint constraint : constraints.values()) {
            list.add(ConstraintPersistentCodec.write(constraint));
        }
        tag.put(CONSTRAINTS_TAG, list);
        return tag;
    }

    public PersistentConstraint put(PersistentConstraint constraint) {
        PersistentConstraint previous = constraints.put(constraint.constraintId(), constraint);
        connections = null;
        try {
            setDirty();
            return previous;
        } catch (RuntimeException exception) {
            if (previous == null) {
                constraints.remove(constraint.constraintId());
            } else {
                constraints.put(previous.constraintId(), previous);
            }
            throw exception;
        }
    }

    public Set<UUID> removeForSubLevel(ServerLevel level, UUID subLevelId) {
        return removeForSubLevel(level.dimension().location().toString(), subLevelId);
    }

    Set<UUID> removeForSubLevel(String dimensionId, UUID subLevelId) {
        Set<UUID> removed = new HashSet<>();
        Iterator<Map.Entry<UUID, PersistentConstraint>> iterator = constraints.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, PersistentConstraint> entry = iterator.next();
            PersistentConstraint constraint = entry.getValue();
            if (dimensionId.equals(constraint.dimensionId())
                    && (subLevelId.equals(constraint.firstSubLevelId())
                    || subLevelId.equals(constraint.secondSubLevelId()))) {
                removed.add(entry.getKey());
                iterator.remove();
            }
        }
        if (!removed.isEmpty()) {
            connections = null;
            setDirty();
        }
        return removed;
    }

    public boolean hasConstraintForSubLevel(ServerLevel level, UUID subLevelId) {
        return !connectedSubLevels(level.dimension().location().toString(), subLevelId).isEmpty();
    }

    public Set<UUID> connectedSubLevels(String dimensionId, UUID subLevelId) {
        // A save can visit every sublevel. Build both directions once per change.
        if (connections == null) {
            Map<Endpoint, Set<UUID>> index = new HashMap<>();
            for (PersistentConstraint constraint : constraints.values()) {
                Endpoint first = new Endpoint(constraint.dimensionId(), constraint.firstSubLevelId());
                Endpoint second = new Endpoint(constraint.dimensionId(), constraint.secondSubLevelId());
                index.computeIfAbsent(first, ignored -> new HashSet<>()).add(second.subLevelId());
                index.computeIfAbsent(second, ignored -> new HashSet<>()).add(first.subLevelId());
            }
            index.replaceAll((endpoint, ids) -> Set.copyOf(ids));
            connections = index;
        }
        return connections.getOrDefault(new Endpoint(dimensionId, subLevelId), Set.of());
    }

    public List<PersistentConstraint> constraintsFor(ServerLevel level) {
        String dimensionId = level.dimension().location().toString();
        List<PersistentConstraint> results = new ArrayList<>();
        for (PersistentConstraint constraint : constraints.values()) {
            if (dimensionId.equals(constraint.dimensionId())) {
                results.add(constraint);
            }
        }
        return List.copyOf(results);
    }
}
