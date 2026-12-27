package com.enxv.aeronauticsstructuretool.compat.cbc;

import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.OrientedContraptionEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Keep all links to optional CBC classes out of method signatures. */
public final class CbcReflectionBridge {
    private static final String CONTROL = "rbasamoyai.createbigcannons.cannon_control.";
    private static final Class<?> PITCH_ENTITY = optionalClass(CONTROL + "contraption.PitchOrientedContraptionEntity");
    private static final Class<?> MOUNTED_CANNON = optionalClass(CONTROL + "contraption.AbstractMountedCannonContraption");
    private static final Class<?> CONTROLLER = optionalClass(CONTROL + "ControlPitchContraption$Block");

    private CbcReflectionBridge() {
    }

    private static @Nullable Class<?> optionalClass(String name) {
        try {
            return Class.forName(name, false, CbcReflectionBridge.class.getClassLoader());
        } catch (ClassNotFoundException missing) {
            return null;
        }
    }

    static boolean isPitchEntity(Entity entity) {
        return PITCH_ENTITY != null && PITCH_ENTITY.isInstance(entity);
    }

    static boolean isMountedCannon(Contraption contraption) {
        return MOUNTED_CANNON != null && MOUNTED_CANNON.isInstance(contraption);
    }

    // Match subclasses without loading optional block classes on the preview worker.
    static boolean isInstanceOf(Object instance, String name) {
        for (Class<?> type = instance.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getName().equals(name)) {
                return true;
            }
        }
        return false;
    }

    static OrientedContraptionEntity createPitchEntity(
            ServerLevel level, Contraption contraption, Direction initial, BlockEntity mount
    ) throws ReflectiveOperationException {
        if (PITCH_ENTITY == null || CONTROLLER == null || !CONTROLLER.isInstance(mount)) {
            throw new ReflectiveOperationException("CBC pitch controller is unavailable for " + mount.getClass().getName());
        }
        Method create = PITCH_ENTITY.getMethod("create", Level.class, Contraption.class, Direction.class, CONTROLLER);
        Object result = create.invoke(null, level, contraption, initial, mount);
        if (result instanceof OrientedContraptionEntity entity && isPitchEntity(entity)) {
            return entity;
        }
        throw new ReflectiveOperationException("CBC pitch factory returned an incompatible entity");
    }

    static void attach(BlockEntity mount, OrientedContraptionEntity entity) throws ReflectiveOperationException {
        mount.getClass().getMethod("attach", PITCH_ENTITY).invoke(mount, entity);
    }

    public static @Nullable Direction firepowerCannonSide(BlockState state) throws ReflectiveOperationException {
        Method getSide;
        try {
            getSide = state.getBlock().getClass().getMethod("getCannonSide", BlockState.class);
        } catch (NoSuchMethodException missing) {
            return null;
        }
        if (getSide.invoke(state.getBlock(), state) instanceof Direction direction) {
            return direction;
        }
        throw new ReflectiveOperationException("Firepower mount returned an invalid cannon side");
    }

    public static void setFixedMountAngles(BlockEntity mount, float yaw, float pitch) throws ReflectiveOperationException {
        // The saved entity angles already include the adjustments restored from the block entity NBT.
        float baseYaw = yaw - adjustment(mount, "yawSlot");
        float basePitch = pitch - adjustment(mount, "pitchSlot");
        field(mount, "cannonYaw").setFloat(mount, baseYaw);
        field(mount, "cannonPitch").setFloat(mount, basePitch);
    }

    private static int adjustment(BlockEntity mount, String name) throws ReflectiveOperationException {
        Object slot = field(mount, name).get(mount);
        if (slot == null) {
            return 0;
        }
        if (slot instanceof ScrollValueBehaviour scroll) {
            return scroll.getValue();
        }
        throw new ReflectiveOperationException("Incompatible CBC fixed mount adjustment " + name);
    }

    static void setRotatingMountAngles(BlockEntity mount, float yaw, float pitch) throws ReflectiveOperationException {
        field(mount, "cannonYaw").setFloat(mount, yaw);
        field(mount, "prevYaw").setFloat(mount, yaw);
        setMountPitch(mount, pitch);
    }

    public static void setMountPitch(BlockEntity mount, float pitch) throws ReflectiveOperationException {
        field(mount, "cannonPitch").setFloat(mount, pitch);
        field(mount, "prevPitch").setFloat(mount, pitch);
    }

    private static Field field(BlockEntity mount, String name) throws NoSuchFieldException {
        Class<?> type = mount.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException inherited) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(mount.getClass().getName() + "#" + name);
    }
}
