package com.enxv.aeronauticsstructuretool.compat.cbc;

import com.enxv.aeronauticsstructuretool.RuntimeContraptionBlueprint;
import com.enxv.aeronauticsstructuretool.blueprint.material.BlueprintInventoryMaterialCapture;
import com.enxv.aeronauticsstructuretool.blueprint.runtime.RuntimeContraptionCodec;
import com.enxv.aeronauticsstructuretool.blueprint.runtime.RuntimeContraptionRestoreResult;
import com.enxv.aeronauticsstructuretool.compat.cbc.mount.CannonMountAdapter;
import com.enxv.aeronauticsstructuretool.compat.cbc.mount.CubesterCompactMountAdapter;
import com.enxv.aeronauticsstructuretool.compat.cbc.mount.FirepowerCompactMountAdapter;
import com.enxv.aeronauticsstructuretool.compat.cbc.mount.FixedMountAdapter;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.OrientedContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;

import java.io.IOException;
import java.util.List;
import java.util.Map;

public final class CbcRuntimeContraptionCompat {
    private static final CbcMountAdapter FIXED = new FixedMountAdapter();
    private static final CbcMountAdapter CANNON = new CannonMountAdapter();
    private static final List<CbcMountAdapter> MOUNTS = List.of(
            new FirepowerCompactMountAdapter(), new CubesterCompactMountAdapter(), FIXED, CANNON
    );

    private CbcRuntimeContraptionCompat() {
    }

    public static boolean isPitchEntity(Entity entity) {
        return CbcReflectionBridge.isPitchEntity(entity);
    }

    public static RuntimeContraptionBlueprint capture(
            ServerLevel level, Entity entity, BlockPos controllerLocalPos
    ) {
        if (!(entity instanceof OrientedContraptionEntity cannon) || !isPitchEntity(entity)) {
            throw new IllegalArgumentException("entity is not a CBC pitch contraption: " + entity.getType());
        }
        Contraption contraption = cannon.getContraption();
        Direction initial = cannon.getInitialOrientation();
        if (contraption == null || initial == null) {
            throw new IllegalStateException("incomplete CBC runtime contraption " + entity.getType());
        }
        CompoundTag contraptionTag = contraption.writeNBT(level.registryAccess(), false);
        Map<String, Long> materialItems = BlueprintInventoryMaterialCapture.captureHandler(
                contraption.getStorage().getAllItems(), level.registryAccess()
        );
        return new RuntimeContraptionBlueprint(
                RuntimeContraptionCodec.CBC_PITCH_KIND, controllerLocalPos, contraptionTag,
                entity.getClass().getName(), 0.0F, cannon.yaw, cannon.pitch,
                initial.getSerializedName(), materialItems
        );
    }

    public record PreviewPose(BlockPos anchor, Quaterniond rotation) {
    }

    public static PreviewPose previewPose(
            RuntimeContraptionBlueprint blueprint, @Nullable BlockState controller
    ) throws IOException {
        BlockPos pos = blueprint.controllerLocalPos();
        try {
            CbcContraptionTransform pose;
            CbcMountAdapter adapter = controller == null ? null : adapterFor(controller);
            if (adapter != null) {
                pose = CbcContraptionTransform.resolve(adapter, blueprint, pos, controller);
            } else if (blueprint.entityClassName().contains("PitchOrientedContraptionEntity")) {
                // Old or incomplete previews may lack the controller block.
                Direction initial = CbcContraptionTransform.initialOrientation(blueprint);
                pose = new CbcContraptionTransform(pos.relative(initial), initial, blueprint.yaw(), blueprint.pitch());
            } else {
                throw new IOException("unsupported CBC preview controller at " + pos.toShortString());
            }
            return new PreviewPose(pose.anchor(), pose.rotation());
        } catch (ReflectiveOperationException | IllegalArgumentException exception) {
            throw new IOException("failed to resolve CBC mount at " + pos.toShortString(), exception);
        }
    }

    public static RuntimeContraptionRestoreResult restore(
            RuntimeContraptionBlueprint blueprint, ServerLevel level, BlockPos controllerPos, BlockEntity blockEntity
    ) throws ReflectiveOperationException {
        BlockState state = level.getBlockState(controllerPos);
        CbcMountAdapter adapter = adapterFor(state);
        if (adapter == null || !CbcReflectionBridge.isInstanceOf(blockEntity, adapter.blockEntityClassName())) {
            return RuntimeContraptionRestoreResult.permanentFailure(
                    "unsupported CBC controller block entity at " + controllerPos + ": " + blockEntity.getClass().getName()
            );
        }
        CbcContraptionTransform pose;
        try {
            pose = CbcContraptionTransform.resolve(adapter, blueprint, controllerPos, state);
        } catch (IllegalArgumentException exception) {
            return RuntimeContraptionRestoreResult.permanentFailure(exception.getMessage(), exception);
        }
        Contraption contraption = Contraption.fromNBT(level, blueprint.contraptionTag().copy(), false);
        if (!CbcReflectionBridge.isMountedCannon(contraption)) {
            return RuntimeContraptionRestoreResult.permanentFailure(
                    "CBC runtime contraption data is not a mounted cannon at " + controllerPos
            );
        }
        OrientedContraptionEntity entity = CbcReflectionBridge.createPitchEntity(
                level, contraption, pose.initial(), blockEntity
        );
        entity.setPos(pose.entityPosition());
        syncAngles(entity, pose);
        // attach() sends the controller state to clients. Both sides must already agree at that point.
        adapter.configureMount(blockEntity, pose);
        CbcReflectionBridge.attach(blockEntity, entity);
        if (!level.addFreshEntity(entity)) {
            return RuntimeContraptionRestoreResult.permanentFailure("server rejected CBC entity at " + controllerPos);
        }
        return RuntimeContraptionRestoreResult.success();
    }

    private static @Nullable CbcMountAdapter adapterFor(BlockState state) {
        for (CbcMountAdapter adapter : MOUNTS) {
            if (CbcReflectionBridge.isInstanceOf(state.getBlock(), adapter.blockClassName())) {
                return adapter;
            }
        }
        // Preserve property-based preview support for unknown mount blocks.
        if (state.hasProperty(BlockStateProperties.VERTICAL_DIRECTION)) {
            return CANNON;
        }
        if (state.hasProperty(BlockStateProperties.FACING) || state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            return FIXED;
        }
        return null;
    }

    private static void syncAngles(OrientedContraptionEntity entity, CbcContraptionTransform pose) {
        entity.yaw = entity.prevYaw = pose.yaw();
        entity.pitch = entity.prevPitch = pose.pitch();
        entity.setYRot(pose.yaw());
        entity.setXRot(pose.pitch());
        entity.yRotO = pose.yaw();
        entity.xRotO = pose.pitch();
    }
}
