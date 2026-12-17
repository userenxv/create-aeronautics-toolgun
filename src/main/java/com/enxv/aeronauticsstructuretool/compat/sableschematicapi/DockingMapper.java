package com.enxv.aeronauticsstructuretool.compat.sableschematicapi;

import com.enxv.aeronauticsstructuretool.compat.simulated.SimulatedDockingBlueprintCompat;
import dev.rew1nd.sableschematicapi.api.blueprint.BlueprintBlockPlaceContext;
import dev.rew1nd.sableschematicapi.api.blueprint.BlueprintBlockRef;
import dev.rew1nd.sableschematicapi.api.blueprint.BlueprintBlockSaveContext;
import dev.rew1nd.sableschematicapi.api.blueprint.SableBlueprintBlockMapper;
import dev.rew1nd.sableschematicapi.api.blueprint.SableBlueprintMapperRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

public final class DockingMapper implements SableBlueprintBlockMapper {
    private static final String TARGET = "OtherConnector";
    private static final String TARGET_ID = "OtherConnectorSubLevelId";
    private static final String FRAME = "AST_DockingFrame";

    public static void register() {
        var id = ResourceLocation.parse(SimulatedDockingBlueprintCompat.BLOCK_ENTITY_ID);
        var type = BuiltInRegistries.BLOCK_ENTITY_TYPE.get(id);
        if (type != null && SableBlueprintMapperRegistry.get(type) == null) {
            SableBlueprintMapperRegistry.register(type, new DockingMapper());
        }
    }

    @Override
    public CompoundTag save(BlueprintBlockSaveContext context, CompoundTag original) {
        if (!original.contains(TARGET)) {
            return original;
        }
        var copy = original.copy();
        var ref = NbtUtils.readBlockPos(copy, TARGET).flatMap(context::blockRef);
        copy.remove(TARGET_ID);
        copy.remove(TARGET);
        ref.ifPresent(target -> {
            copy.putInt(FRAME, target.subLevelId());
            copy.put(TARGET, NbtUtils.writeBlockPos(target.localPos()));
        });
        return copy;
    }

    @Override
    public void beforeLoadBlockEntity(BlueprintBlockPlaceContext context, CompoundTag tag) {
        if (!tag.contains(FRAME, Tag.TAG_INT)) {
            return;
        }
        int frame = tag.getInt(FRAME);
        tag.remove(FRAME);
        var pos = NbtUtils.readBlockPos(tag, TARGET);
        var child = context.session().placedSubLevel(frame);
        if (child == null || pos.isEmpty()) {
            tag.remove(TARGET);
            tag.remove(TARGET_ID);
            return;
        }
        tag.put(TARGET, NbtUtils.writeBlockPos(context.mapBlock(new BlueprintBlockRef(frame, pos.get()))));
        tag.putUUID(TARGET_ID, child.getUniqueId());
    }
}
