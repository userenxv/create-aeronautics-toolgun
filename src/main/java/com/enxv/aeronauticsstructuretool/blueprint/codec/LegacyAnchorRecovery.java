package com.enxv.aeronauticsstructuretool.blueprint.codec;

import com.enxv.aeronauticsstructuretool.blueprint.compat.BlockEntityCompatibilityPipeline;
import com.enxv.aeronauticsstructuretool.blueprint.geometry.PlotBlockDataReader;
import com.enxv.aeronauticsstructuretool.blueprint.model.SavedSubLevelBlueprint;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import org.joml.Vector3d;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

final class LegacyAnchorRecovery {
    private record Bearing(UUID owner, BlockPos pos) {}

    private LegacyAnchorRecovery() {}

    // Recapturing an old print baked the occupied-chunk offset into its saved pose.
    static void recoverRecapture(List<SavedSubLevelBlueprint> bodies) throws IOException {
        if (bodies.size() < 2) {
            return;
        }
        var bearings = new HashMap<Bearing, CompoundTag>();
        var plates = new HashMap<UUID, List<CompoundTag>>();
        var linked = new HashSet<UUID>();
        var byId = new HashMap<UUID, SavedSubLevelBlueprint>();
        var offsets = new HashMap<UUID, Vector3d>();
        for (var body : bodies) {
            byId.put(body.blueprintId(), body);
            BlockEntityCompatibilityPipeline.forEachBlockEntity(body.plotTag(), tag -> {
                if ("simulated:swivel_bearing_link_block".equals(tag.getString("id"))) {
                    plates.computeIfAbsent(body.blueprintId(), ignored -> new ArrayList<>()).add(tag);
                }
                if (tag.hasUUID("SubLevelID") && tag.contains("SwivelPlate")) {
                    bearings.put(new Bearing(body.blueprintId(), position(tag)), tag);
                }
            });
            Vector3d offset = PlotBlockDataReader.plotChunkCenter(body.plotTag(), body.localAnchor().y)
                    .sub(body.localAnchor());
            offsets.put(body.blueprintId(), body.relativeOrientation().transform(offset));
        }

        boolean displaced = false;
        for (var child : bodies) {
            for (CompoundTag plate : plates.getOrDefault(child.blueprintId(), List.of())) {
                if (!plate.hasUUID("ParentSubLevelId")) {
                    return;
                }
                var parent = byId.get(plate.getUUID("ParentSubLevelId"));
                int[] xyz = plate.getIntArray("ParentPos");
                if (parent == null || xyz.length != 3) {
                    return;
                }
                var key = new Bearing(parent.blueprintId(), new BlockPos(xyz[0], xyz[1], xyz[2]));
                if (!pointsBack(bearings.get(key), child, position(plate))) {
                    return;
                }
                Vector3d gap = center(child, plate.getInt("x"), plate.getInt("y"), plate.getInt("z"))
                        .sub(center(parent, xyz[0], xyz[1], xyz[2]));
                // The occupied chunk center moves in half-chunk (8 block) steps.
                displaced |= gap.length() > 4;
                if (gap.add(offsets.get(child.blueprintId())).sub(offsets.get(parent.blueprintId())).length() > 0.02) {
                    return;
                }
                linked.add(parent.blueprintId());
                linked.add(child.blueprintId());
            }
        }
        if (displaced) {
            for (UUID id : linked) {
                byId.get(id).relativePosition().add(offsets.get(id));
            }
        }
    }

    private static BlockPos position(CompoundTag tag) {
        return new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z"));
    }

    private static boolean pointsBack(CompoundTag bearing, SavedSubLevelBlueprint child, BlockPos plate) {
        if (bearing == null || !child.blueprintId().equals(bearing.getUUID("SubLevelID"))) {
            return false;
        }
        int[] xyz = bearing.getIntArray("SwivelPlate");
        if (xyz.length != 3) {
            return false;
        }
        BlockPos stored = new BlockPos(xyz[0], xyz[1], xyz[2]);
        Vector3d anchor = child.localAnchor();
        return stored.equals(plate) || stored.offset(BlockPos.containing(anchor.x, anchor.y, anchor.z)).equals(plate);
    }

    private static Vector3d center(SavedSubLevelBlueprint body, int x, int y, int z) {
        Vector3d local = new Vector3d(x + 0.5, y + 0.5, z + 0.5).sub(body.localAnchor());
        return body.relativeOrientation().transform(local).add(body.relativePosition());
    }
}
