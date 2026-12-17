package com.enxv.aeronauticsstructuretool.blueprint.compat;

import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.lang.reflect.Method;
import java.util.UUID;

enum SwivelProtocol {
    BEARING, PLATE, NONE;

    private record Binding(SwivelProtocol role, Method child, Method plate, Method attach) {}

    private static final Binding UNRELATED = new Binding(NONE, null, null, null);
    private static final Binding DISK = new Binding(PLATE, null, null, null);

    private static final ClassValue<Binding> BINDINGS = new ClassValue<>() {
        @Override
        protected Binding computeValue(Class<?> type) {
            if (!BlockEntitySubLevelActor.class.isAssignableFrom(type)) {
                return UNRELATED;
            }
            if (method(type, "fixParentLinkingWhenMoved", void.class) != null) {
                return DISK;
            }
            Method child = method(type, "getSubLevelID", UUID.class);
            Method plate = method(type, "getPlatePos", BlockPos.class);
            Method attach = method(type, "reattachConstraint", void.class, ServerSubLevel.class, boolean.class);
            return child != null && plate != null && attach != null
                    ? new Binding(BEARING, child, plate, attach) : UNRELATED;
        }
    };

    private static Method method(Class<?> type, String name, Class<?> result, Class<?>... args) {
        try {
            Method method = type.getMethod(name, args);
            return method.getReturnType() == result ? method : null;
        } catch (NoSuchMethodException absent) {
            return null;
        }
    }

    static SwivelProtocol of(Class<?> type) {
        return BINDINGS.get(type).role();
    }

    static void attach(BlockEntity bearing, ServerSubLevel child, BlockPos plate) {
        Binding binding = BINDINGS.get(bearing.getClass());
        try {
            if (binding.role() == BEARING && child.getUniqueId().equals(binding.child().invoke(bearing))
                    && plate.equals(binding.plate().invoke(bearing))) {
                binding.attach().invoke(bearing, child, false);
            }
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Failed to restore bearing at " + bearing.getBlockPos(), error);
        }
    }
}
