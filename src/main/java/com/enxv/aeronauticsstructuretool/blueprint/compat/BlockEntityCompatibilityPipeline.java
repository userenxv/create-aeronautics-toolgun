package com.enxv.aeronauticsstructuretool.blueprint.compat;

import com.enxv.aeronauticsstructuretool.blueprint.model.CapturePlan;
import com.enxv.aeronauticsstructuretool.blueprint.model.CapturedSubLevel;
import com.enxv.aeronauticsstructuretool.blueprint.model.LoadedSubLevel;
import com.enxv.aeronauticsstructuretool.compat.aeronautics.AeronauticsLinkBlueprintCompat;
import com.enxv.aeronauticsstructuretool.compat.coasters.CoastersBlockEntityNbt;
import com.enxv.aeronauticsstructuretool.compat.copycats.CopycatBlueprintCompat;
import com.enxv.aeronauticsstructuretool.compat.create.CreateBlueprintCompat;
import com.enxv.aeronauticsstructuretool.compat.hardblock.HardBlockBlueprintCompat;
import com.enxv.aeronauticsstructuretool.compat.mianbao.MianbaoModernWarfareBlueprintCompat;
import com.enxv.aeronauticsstructuretool.compat.offroad.OffroadBlueprintCompat;
import com.enxv.aeronauticsstructuretool.compat.simulated.SimulatedDockingBlueprintCompat;
import com.enxv.aeronauticsstructuretool.compat.simulated.SimulatedStructureCompat;
import com.simibubi.create.foundation.block.IBE;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

public final class BlockEntityCompatibilityPipeline {
    private static final String ID_TAG = "id";
    private static final String PLOT_CHUNKS_TAG = "chunks";
    private static final String PLOT_BLOCK_ENTITIES_TAG = "block_entities";
    private static final String SWIVEL_PLATE_ID = "simulated:swivel_bearing_link_block";
    private static final String SWIVEL_BEARING_ID = "simulated:swivel_bearing";

    private BlockEntityCompatibilityPipeline() {
    }

    private static boolean implementsSwivel(String id, SwivelProtocol role) {
        if (SimulatedDockingBlueprintCompat.BLOCK_ENTITY_ID.equals(id)
                || AeronauticsLinkBlueprintCompat.supports(id) || CreateBlueprintCompat.BELT_BLOCK_ENTITY_ID.equals(id)) {
            return false;
        }
        ResourceLocation key = ResourceLocation.tryParse(id);
        BlockEntityType<?> type = key == null ? null : BuiltInRegistries.BLOCK_ENTITY_TYPE.get(key);
        if (type == null || type.getValidBlocks().isEmpty()) {
            return false;
        }
        for (var block : type.getValidBlocks()) {
            if (!(block instanceof IBE<?> provider) || SwivelProtocol.of(provider.getBlockEntityClass()) != role) {
                return false;
            }
        }
        return true;
    }

    private static boolean isBearing(CompoundTag tag, String id) {
        return SWIVEL_BEARING_ID.equals(id)
                || ((tag.contains("SwivelPlate") || tag.contains("SubLevelID"))
                && implementsSwivel(id, SwivelProtocol.BEARING));
    }

    private static boolean hasPlateData(CompoundTag tag, String id) {
        return SWIVEL_PLATE_ID.equals(id)
                || ((tag.contains("ParentPos") || tag.contains("ParentSubLevelId")) && implementsSwivel(id, SwivelProtocol.PLATE));
    }

    public static void remapForSave(
            CompoundTag plotTag,
            CapturePlan plan,
            CapturedSubLevel currentSubLevel
    ) {
        forEachBlockEntity(plotTag, tag -> {
            String id = tag.getString(ID_TAG);
            LocalDeviceLinks.saveBogeyOffset(id, tag);
            CoastersBlockEntityNbt.save(id, tag, plan, currentSubLevel);
            if (hasPlateData(tag, id)) {
                SimulatedStructureCompat.remapSwivelPlateForSave(tag, plan);
            } else if (isBearing(tag, id)) {
                SimulatedStructureCompat.validateSwivelBearingForSave(tag, plan);
            } else if (SimulatedDockingBlueprintCompat.BLOCK_ENTITY_ID.equals(id)) {
                SimulatedDockingBlueprintCompat.remapForSave(tag, plan, currentSubLevel);
            } else if (AeronauticsLinkBlueprintCompat.supports(id)) {
                AeronauticsLinkBlueprintCompat.remapForSave(id, tag, plan, currentSubLevel);
            } else if (CreateBlueprintCompat.BELT_BLOCK_ENTITY_ID.equals(id)) {
                CreateBlueprintCompat.remapBeltForSave(tag, currentSubLevel);
            }
            HardBlockBlueprintCompat.remapForSave(id, tag, plan);
            SimulatedStructureCompat.remapRopeForSave(tag, plan, currentSubLevel);
        });
    }

    public static void remapForLoad(
            CompoundTag plotTag,
            Map<UUID, LoadedSubLevel> loadedSublevels,
            LoadedSubLevel currentSubLevel,
            Map<UUID, UUID> ropeIdRemap
    ) {
        LocalDeviceLinks.restore(plotTag, currentSubLevel);
        forEachBlockEntity(plotTag, tag -> {
            String id = tag.getString(ID_TAG);
            CoastersBlockEntityNbt.load(id, tag, loadedSublevels, currentSubLevel);
            if (hasPlateData(tag, id)) {
                if (!SWIVEL_PLATE_ID.equals(id)) {
                    recoverLegacyPlateParent(tag, currentSubLevel, loadedSublevels);
                }
                SimulatedStructureCompat.remapSwivelPlateForLoad(tag, loadedSublevels);
            } else if (isBearing(tag, id)) {
                SimulatedStructureCompat.restoreSwivelBearingPositionForLoad(tag, loadedSublevels);
            } else if (SimulatedDockingBlueprintCompat.BLOCK_ENTITY_ID.equals(id)) {
                SimulatedDockingBlueprintCompat.remapForLoad(tag, loadedSublevels, currentSubLevel);
            } else if (AeronauticsLinkBlueprintCompat.supports(id)) {
                AeronauticsLinkBlueprintCompat.remapForLoad(id, tag, loadedSublevels, currentSubLevel);
            } else if (CreateBlueprintCompat.BELT_BLOCK_ENTITY_ID.equals(id)) {
                CreateBlueprintCompat.remapBeltForLoad(tag, currentSubLevel);
            }
            HardBlockBlueprintCompat.remapForLoad(id, tag, loadedSublevels, currentSubLevel);
            SimulatedStructureCompat.remapRopeForLoad(
                    tag,
                    loadedSublevels,
                    currentSubLevel,
                    ropeIdRemap
            );
        });
    }

    // Older plates can still reference the original live plot.
    private static void recoverLegacyPlateParent(
            CompoundTag plate, LoadedSubLevel child, Map<UUID, LoadedSubLevel> loaded
    ) {
        if (!plate.hasUUID("ParentSubLevelId")) {
            return;
        }
        UUID originalId = plate.getUUID("ParentSubLevelId");
        if (loaded.containsKey(originalId)) {
            return;
        }
        List<CompoundTag> bearings = new ArrayList<>();
        for (LoadedSubLevel parent : loaded.values()) {
            if (!parent.saved().originalId().equals(originalId)) {
                continue;
            }
            forEachBlockEntity(parent.saved().plotTag(), tag -> {
                if (tag.hasUUID("SubLevelID") && tag.getUUID("SubLevelID").equals(child.saved().blueprintId())
                        && isBearing(tag, tag.getString(ID_TAG))) {
                    bearings.add(tag);
                }
            });
            if (bearings.size() != 1) {
                throw new IllegalArgumentException("Cannot identify a unique swivel bearing in " + originalId);
            }
            CompoundTag bearing = bearings.getFirst();
            if (!bearing.contains("x", Tag.TAG_INT) || !bearing.contains("y", Tag.TAG_INT)
                    || !bearing.contains("z", Tag.TAG_INT)) {
                throw new IllegalArgumentException("Missing swivel bearing position in " + originalId);
            }
            BlockPos local = new BlockPos(bearing.getInt("x"), bearing.getInt("y"), bearing.getInt("z"));
            plate.putUUID("ParentSubLevelId", parent.saved().blueprintId());
            plate.put("ParentPos", NbtUtils.writeBlockPos(local));
            return;
        }
    }

    public static void forEachBlockEntity(CompoundTag plotTag, Consumer<CompoundTag> consumer) {
        CompoundTag chunks = plotTag.getCompound(PLOT_CHUNKS_TAG);
        for (String key : chunks.getAllKeys()) {
            ListTag blockEntities = chunks.getCompound(key)
                    .getList(PLOT_BLOCK_ENTITIES_TAG, Tag.TAG_COMPOUND);
            for (int i = 0; i < blockEntities.size(); i++) {
                consumer.accept(blockEntities.getCompound(i));
            }
        }
    }

    public static void refreshAfterLoad(
            ServerLevel level,
            ServerSubLevel subLevel,
            com.enxv.aeronauticsstructuretool.blueprint.geometry.PlotBlockTransform transform
    ) {
        for (BlockEntity blockEntity : transform.findBlockEntities(level)) {
            String id = String.valueOf(BlockEntityType.getKey(blockEntity.getType()));
            if (SWIVEL_PLATE_ID.equals(id) || SwivelProtocol.of(blockEntity.getClass()) == SwivelProtocol.PLATE) {
                SimulatedStructureCompat.repairSwivelPlate(blockEntity);
                restoreRotaryConstraint(level, subLevel, blockEntity);
            }
            if (OffroadBlueprintCompat.WHEEL_MOUNT_BLOCK_ENTITY_ID.equals(id)) {
                OffroadBlueprintCompat.refreshWheelMount(blockEntity);
            } else if (CopycatBlueprintCompat.supports(id)) {
                CopycatBlueprintCompat.refresh(blockEntity);
            }
        }
        MianbaoModernWarfareBlueprintCompat.restoreRecurringTicks(level, subLevel);
    }

    // Simulated can have matching UUIDs before the physics constraint exists.
    private static void restoreRotaryConstraint(ServerLevel level, ServerSubLevel child,
                                                BlockEntity plate) {
        CompoundTag data = plate.saveWithFullMetadata(level.registryAccess());
        int[] pos = data.getIntArray("ParentPos");
        if (pos.length != 3 || !data.hasUUID("ParentSubLevelId")) {
            return;
        }
        BlockEntity bearing = level.getBlockEntity(new BlockPos(pos[0], pos[1], pos[2]));
        if (bearing != null && Sable.HELPER.getContaining(bearing) instanceof ServerSubLevel parent
                && parent != child && parent.getUniqueId().equals(data.getUUID("ParentSubLevelId"))) {
            SwivelProtocol.attach(bearing, child, plate.getBlockPos());
        }
    }
}
