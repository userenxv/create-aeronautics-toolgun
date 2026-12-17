package com.enxv.aeronauticsstructuretool;

import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

public final class ModSetup {
    private ModSetup() {
    }

    public static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(ModTooltips::register);
        if (net.neoforged.fml.ModList.get().isLoaded("sable_schematic_api")) {
            event.enqueueWork(() -> com.enxv.aeronauticsstructuretool.compat.sableschematicapi.DockingMapper.register());
        }
    }
}
