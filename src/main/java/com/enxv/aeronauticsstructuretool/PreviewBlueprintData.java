package com.enxv.aeronauticsstructuretool;

import com.enxv.aeronauticsstructuretool.PortableStructurePreviewData.PreviewBlock;
import com.enxv.aeronauticsstructuretool.blueprint.codec.BlueprintArchiveCodec;
import com.enxv.aeronauticsstructuretool.blueprint.codec.NativeBlueprintReader;
import com.enxv.aeronauticsstructuretool.blueprint.geometry.PlotBlockDataReader;
import com.enxv.aeronauticsstructuretool.blueprint.model.NativeBlueprintDocument;
import com.enxv.aeronauticsstructuretool.blueprint.model.SavedSubLevelBlueprint;
import com.enxv.aeronauticsstructuretool.blueprint.preview.RuntimeContraptionPreviewReader;
import com.enxv.aeronauticsstructuretool.blueprint.security.MissingRegistryContentSanitizer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Block centers and orientations in the root anchor's frame, before player rotation and scale. */
public final class PreviewBlueprintData {
    private final Quaterniond rootOrientation;
    private final int sublevelCount;
    private final List<PreviewBlock> blocks;
    private final Vector3d cachedUp = new Vector3d(Double.NaN);
    private double cachedMinimum;

    private PreviewBlueprintData(Quaterniond rootOrientation, int sublevelCount, List<PreviewBlock> blocks) {
        this.rootOrientation = new Quaterniond(rootOrientation);
        this.sublevelCount = sublevelCount;
        this.blocks = List.copyOf(blocks);
    }

    public Quaterniond placedOrientation(Quaterniond extraRotation) {
        return new Quaterniond(rootOrientation).mul(extraRotation).normalize();
    }

    public int sublevelCount() {
        return sublevelCount;
    }

    public List<PreviewBlock> blocks() {
        return blocks;
    }

    public double minimumRelativeBlockCenterY(Quaterniond extraRotation, double scaleFactor) {
        if (blocks.isEmpty() || !Double.isFinite(scaleFactor) || scaleFactor <= 0.0D) {
            return Double.NaN;
        }
        Vector3d up = placedOrientation(extraRotation).transformInverse(new Vector3d(0, 1, 0));
        if (!cachedUp.equals(up)) {
            double minimum = Double.POSITIVE_INFINITY;
            for (PreviewBlock block : blocks) {
                minimum = Math.min(minimum, up.dot(block.position()));
            }
            cachedUp.set(up);
            cachedMinimum = minimum;
        }
        return cachedMinimum * scaleFactor;
    }

    public static PreviewBlueprintData parse(byte[] bytes, Level level) throws IOException {
        CompoundTag root = BlueprintArchiveCodec.decode(bytes);
        MissingRegistryContentSanitizer.sanitizeNative(root);
        return parse(root, level);
    }

    public static PreviewBlueprintData parse(CompoundTag root, Level level) throws IOException {
        return fromDocument(NativeBlueprintReader.read(root), level, level == null);
    }

    public static PreviewBlueprintData fromDocument(NativeBlueprintDocument document, @Nullable Level level)
            throws IOException {
        return fromDocument(document, level, false);
    }

    private static PreviewBlueprintData fromDocument(
            NativeBlueprintDocument document, @Nullable Level level, boolean geometryOnly
    ) throws IOException {
        Vector3d rootPosition = document.sublevels().stream()
                .filter(saved -> saved.blueprintId().equals(document.rootBlueprintId()))
                .findFirst()
                .orElseThrow(() -> new IOException("Missing root sublevel " + document.rootBlueprintId()))
                .relativePosition();

        List<PreviewBlock> blocks = new ArrayList<>();
        int sublevelCount = 0;
        for (SavedSubLevelBlueprint saved : document.sublevels()) {
            var plot = geometryOnly
                    ? PlotBlockDataReader.readGeometry(saved.plotTag(), saved.sourceMinBuildHeight())
                    : PlotBlockDataReader.read(saved.plotTag(), saved.sourceMinBuildHeight());
            int start = blocks.size();
            Vector3d anchor = new Vector3d(saved.relativePosition()).sub(rootPosition);
            Quaterniond orientation = new Quaterniond(saved.relativeOrientation());
            for (var block : plot) {
                Vector3d center = new Vector3d(block.center()).sub(saved.localAnchor());
                orientation.transform(center).add(anchor);
                blocks.add(new PreviewBlock(center, block.state(), orientation, block.blockEntityTag()));
            }
            if (!saved.runtimeContraptions().isEmpty()) {
                var states = PlotBlockDataReader.indexStates(plot);
                for (var block : RuntimeContraptionPreviewReader.read(saved.runtimeContraptions(), level, states)) {
                    Vector3d center = block.center().sub(saved.localAnchor());
                    orientation.transform(center).add(anchor);
                    blocks.add(new PreviewBlock(center, block.state(),
                            new Quaterniond(orientation).mul(block.orientation()), block.blockEntityTag()));
                }
            }
            if (blocks.size() > start) {
                sublevelCount++;
            }
        }
        return new PreviewBlueprintData(document.rootOrientation(), sublevelCount, blocks);
    }
}
