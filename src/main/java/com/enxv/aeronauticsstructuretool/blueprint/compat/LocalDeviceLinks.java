package com.enxv.aeronauticsstructuretool.blueprint.compat;

import com.enxv.aeronauticsstructuretool.blueprint.geometry.LegacyPlotBlockCoordinates;
import com.enxv.aeronauticsstructuretool.blueprint.model.LoadedSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class LocalDeviceLinks {
    private static final String PROXY = "create_flight_control:flight_control_redstone_proxy";
    private static final String COUPLER = "simurail:coupler";
    private static final String COPYCAT_COUPLER = "simurail:copycat_coupler";
    private static final String BOGEY = "simurail:physics_bogey";
    private final LoadedSubLevel level;
    private final Map<BlockPos, String> devices = new HashMap<>();
    private final Map<BlockPos, Set<BlockPos>> proxies = new HashMap<>();

    private LocalDeviceLinks(LoadedSubLevel level) {
        this.level = level;
    }

    static void restore(CompoundTag plot, LoadedSubLevel level) {
        LocalDeviceLinks links = new LocalDeviceLinks(level);
        BlockEntityCompatibilityPipeline.forEachBlockEntity(plot, tag -> {
            String id = tag.getString("id");
            if (PROXY.equals(id)) {
                links.indexProxy(tag);
            }
            switch (id) {
                case BOGEY, COUPLER, COPYCAT_COUPLER, "create_radar:monitor", "create_radar:radar_bearing", PROXY,
                        "create:fluid_tank", "create_connected:fluid_vessel" ->
                        links.devices.put(position(tag), id);
            }
        });
        if (!links.devices.isEmpty()) {
            BlockEntityCompatibilityPipeline.forEachBlockEntity(plot, links::restoreDevice);
        }
    }

    private void indexProxy(CompoundTag tag) {
        BlockPos proxy = position(tag);
        for (Tag entry : tag.getList("linkedBlocks", Tag.TAG_COMPOUND)) {
            CompoundTag link = (CompoundTag) entry;
            indexOffset(proxy, link);
            for (Tag member : link.getList("groupMembers", Tag.TAG_COMPOUND)) {
                indexOffset(proxy, (CompoundTag) member);
            }
        }
    }

    private void indexOffset(BlockPos proxy, CompoundTag link) {
        BlockPos device = proxy.offset(link.getInt("ox"), link.getInt("oy"), link.getInt("oz"));
        proxies.computeIfAbsent(device, ignored -> new HashSet<>()).add(proxy);
    }

    private void restoreDevice(CompoundTag tag) {
        String id = tag.getString("id");
        switch (id) {
            case COUPLER, COPYCAT_COUPLER -> restoreBogey(tag);
            case "create_radar:monitor" -> {
                restoreArray(tag, "Controller", id);
                restoreArray(tag, "radarPos", "create_radar:radar_bearing");
            }
            case "create:fluid_tank", "create_connected:fluid_vessel" -> restoreArray(tag, "Controller", id);
            default -> {
                if (id.startsWith("create_flight_control:")) {
                    restoreFlightControls(tag);
                }
            }
        }
    }

    static void saveBogeyOffset(String id, CompoundTag tag) {
        if ((!COUPLER.equals(id) && !COPYCAT_COUPLER.equals(id)) || tag.contains("connected_offset")) {
            return;
        }
        // Early Simurail builds wrote an absolute plot position instead of the current offset.
        NbtUtils.readBlockPos(tag, "connected").ifPresent(stored -> {
            tag.put("connected_offset", NbtUtils.writeBlockPos(stored.subtract(position(tag))));
            tag.remove("connected");
        });
    }

    private void restoreBogey(CompoundTag tag) {
        BlockPos coupler = position(tag);
        BlockPos target = NbtUtils.readBlockPos(tag, "connected_offset").map(coupler::offset)
                .orElseGet(() -> NbtUtils.readBlockPos(tag, "connected")
                        .map(stored -> LegacyPlotBlockCoordinates.toSavedLocal(stored, level.saved().plotTag())
                                .above(level.verticalLayout().blockYShift()))
                        .orElse(null));
        if (!BOGEY.equals(devices.get(target))) {
            tag.remove("connected");
            tag.remove("connected_offset");
            tag.remove("connected_front");
            return;
        }
        tag.put("connected_offset", NbtUtils.writeBlockPos(target.subtract(coupler)));
        tag.put("connected", NbtUtils.writeBlockPos(level.transform().toGlobalBlockPos(target)));
    }

    private static BlockPos position(CompoundTag tag) {
        return new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z"));
    }

    private void restoreFlightControls(CompoundTag tag) {
        BlockPos device = position(tag);
        Set<BlockPos> peers = proxies.getOrDefault(device, Set.of());
        boolean dual = tag.getBoolean("hasLP1") && tag.getBoolean("hasLP2");
        var links = tag.getList("proxyLinks", Tag.TAG_COMPOUND);
        BlockPos fallback = peers.size() == 1 && !dual && links.size() <= 1
                ? level.transform().toGlobalBlockPos(peers.iterator().next()) : null;
        for (int slot = 1; slot <= 2; slot++) {
            String prefix = "lp" + slot;
            String enabled = "hasLP" + slot;
            if (tag.getBoolean(enabled) && !restoreOrKeepProxy(tag, prefix, fallback, peers)) {
                tag.putBoolean(enabled, false);
                tag.remove(prefix + "x");
                tag.remove(prefix + "y");
                tag.remove(prefix + "z");
            }
        }
        links.removeIf(link -> !restoreOrKeepProxy((CompoundTag) link, "", fallback, peers));
    }

    private void restoreArray(CompoundTag tag, String key, String expected) {
        int[] xyz = tag.getIntArray(key);
        if (xyz.length != 3) {
            return;
        }
        BlockPos target = resolve(new BlockPos(xyz[0], xyz[1], xyz[2]), expected);
        if (target != null) {
            tag.put(key, NbtUtils.writeBlockPos(target));
        }
    }

    private boolean restoreOrKeepProxy(CompoundTag tag, String prefix, BlockPos fallback, Set<BlockPos> peers) {
        String x = prefix + "x";
        String y = prefix + "y";
        String z = prefix + "z";
        if (!tag.contains(x, Tag.TAG_INT) || !tag.contains(y, Tag.TAG_INT) || !tag.contains(z, Tag.TAG_INT)) {
            return true;
        }
        BlockPos target = resolve(new BlockPos(tag.getInt(x), tag.getInt(y), tag.getInt(z)), PROXY);
        if (target == null) {
            target = fallback;
        }
        if (target == null) {
            return peers.isEmpty();
        }
        tag.putInt(x, target.getX());
        tag.putInt(y, target.getY());
        tag.putInt(z, target.getZ());
        return true;
    }

    private BlockPos resolve(BlockPos stored, String expected) {
        // Embedded links still use the original plot height.
        BlockPos local = LegacyPlotBlockCoordinates.toSavedLocal(stored, level.saved().plotTag())
                .offset(0, level.verticalLayout().blockYShift(), 0);
        return expected.equals(devices.get(local)) ? level.transform().toGlobalBlockPos(local) : null;
    }
}
