package com.enxv.aeronauticsstructuretool.compat.sable;

import com.enxv.aeronauticsstructuretool.vehicle.storage.AccessibleChunkMap;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@SuppressWarnings("UnstableApiUsage")
public final class SableHoldingStorageAccess {
    // Sable 1.1.3 has no public API for force-loading a stored vehicle.
    private static final Method SNATCH_AND_LOAD = findForceLoad();

    private static Method findForceLoad() {
        try {
            return SubLevelHoldingChunkMap.class.getMethod(
                    "snatchAndLoad", GlobalSavedSubLevelPointer.class, UUID.class);
        } catch (NoSuchMethodException unavailable) {
            return null;
        }
    }

    public static boolean supportsForceLoad() {
        return SNATCH_AND_LOAD != null;
    }

    public static void snatchAndLoad(
            SubLevelHoldingChunkMap map, GlobalSavedSubLevelPointer pointer, UUID id
    ) throws IOException {
        if (SNATCH_AND_LOAD == null) {
            throw new IOException("This Sable version requires loading the vehicle first");
        }
        try {
            SNATCH_AND_LOAD.invoke(map, pointer, id);
        } catch (ReflectiveOperationException failure) {
            throw new IOException("Could not load stored sub-level " + id, failure);
        }
    }

    private SableHoldingStorageAccess() {
    }

    public static SubLevelHoldingChunk getOrLoadHoldingChunk(
            ServerSubLevelContainer container,
            ChunkPos chunkPos,
            boolean create
    ) throws ReflectiveOperationException {
        Object holdingChunkMap = container.getHoldingChunkMap();
        Method method = findDeclaredMethod(
                holdingChunkMap.getClass(),
                "getOrLoadHoldingChunk",
                ChunkPos.class,
                boolean.class
        );
        return (SubLevelHoldingChunk) method.invoke(holdingChunkMap, chunkPos, create);
    }

    public static Collection<HoldingSubLevel> holdingSubLevels(ServerSubLevelContainer container) {
        return List.copyOf(allHoldingSubLevels(container).values());
    }

    public static void registerHoldingSubLevel(ServerSubLevelContainer container, HoldingSubLevel holdingSubLevel) {
        allHoldingSubLevels(container).put(holdingSubLevel.data().uuid(), holdingSubLevel);
    }

    public static void unregisterHoldingSubLevel(ServerSubLevelContainer container, UUID subLevelId) {
        allHoldingSubLevels(container).remove(subLevelId);
    }

    public static void removeLoadedHoldingSubLevel(
            SubLevelHoldingChunk holdingChunk,
            UUID subLevelId
    ) throws ReflectiveOperationException {
        Field field = findDeclaredField(holdingChunk.getClass(), "loadedHoldingSubLevels");
        Object value = field.get(holdingChunk);
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalStateException("Sable loadedHoldingSubLevels has an unexpected type");
        }
        map.remove(subLevelId);
    }

    public static void markHoldingChunkDirty(
            ServerSubLevelContainer container,
            ChunkPos chunkPos
    ) throws ReflectiveOperationException {
        Object holdingChunkMap = container.getHoldingChunkMap();
        Method method = findDeclaredMethod(holdingChunkMap.getClass(), "setDirty", ChunkPos.class);
        method.invoke(holdingChunkMap, chunkPos);
    }

    private static Map<UUID, HoldingSubLevel> allHoldingSubLevels(ServerSubLevelContainer container) {
        SubLevelHoldingChunkMap holdingChunkMap = container.getHoldingChunkMap();
        if (holdingChunkMap instanceof AccessibleChunkMap accessible) {
            return accessible.aeroToolGun$getAllHoldingSubLevels();
        }
        return Map.of();
    }

    private static Method findDeclaredMethod(@NotNull Class<?> type, String name, Class<?>... parameterTypes)
            throws NoSuchMethodException {
        Class<?> current = type;
        while (current != null) {
            try {
                Method method = current.getDeclaredMethod(name, parameterTypes);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException notDeclaredOnCurrentType) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchMethodException(type.getName() + "#" + name);
    }

    private static Field findDeclaredField(@NotNull Class<?> type, String name) throws NoSuchFieldException {
        Class<?> current = type;
        while (current != null) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException notDeclaredOnCurrentType) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchFieldException(type.getName() + "#" + name);
    }
}
