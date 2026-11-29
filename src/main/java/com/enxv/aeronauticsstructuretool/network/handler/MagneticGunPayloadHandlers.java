package com.enxv.aeronauticsstructuretool.network.handler;

import com.enxv.aeronauticsstructuretool.MagneticGunAdjustDistancePayload;
import com.enxv.aeronauticsstructuretool.MagneticGunFreezePayload;
import com.enxv.aeronauticsstructuretool.MagneticGunLaunchPayload;
import com.enxv.aeronauticsstructuretool.MagneticGunPrecisionPayload;
import com.enxv.aeronauticsstructuretool.MagneticGunRotatePayload;
import com.enxv.aeronauticsstructuretool.MagneticGunStartResultPayload;
import com.enxv.aeronauticsstructuretool.toolgun.magnetic.MagneticGunServerService;
import com.enxv.aeronauticsstructuretool.MagneticGunStartPayload;
import com.enxv.aeronauticsstructuretool.MagneticGunStopPayload;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class MagneticGunPayloadHandlers {
    private static final long PLAYER_ON_SUBLEVEL_NOTICE_COOLDOWN_TICKS = 100L;
    private static final ConcurrentMap<UUID, Long> LAST_PLAYER_ON_SUBLEVEL_NOTICE = new ConcurrentHashMap<>();

    private MagneticGunPayloadHandlers() {
    }

    public static void handleStart(MagneticGunStartPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                MagneticGunServerService.ActionResult result = MagneticGunServerService.start(player, payload);
                reportFailure(player, result);
                PacketDistributor.sendToPlayer(
                        player,
                        new MagneticGunStartResultPayload(payload.subLevelId(), result.successful())
                );
            }
        });
    }

    public static void handleStop(MagneticGunStopPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                reportFailure(player, MagneticGunServerService.stop(player));
            }
        });
    }

    public static void handleAdjustDistance(MagneticGunAdjustDistancePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                reportFailure(player, MagneticGunServerService.adjustDistance(player, payload.delta()));
            }
        });
    }

    public static void handleFreeze(MagneticGunFreezePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                reportFailure(player, MagneticGunServerService.setFrozen(player, payload.frozen()));
            }
        });
    }

    public static void handleRotate(MagneticGunRotatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                reportFailure(player, MagneticGunServerService.rotate(player, payload));
            }
        });
    }

    public static void handleLaunch(MagneticGunLaunchPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                reportFailure(player, MagneticGunServerService.launch(player, payload));
            }
        });
    }

    public static void handlePrecision(MagneticGunPrecisionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                reportFailure(player, MagneticGunServerService.setPrecisionMode(player, payload.enabled()));
            }
        });
    }

    private static void reportFailure(
            ServerPlayer player,
            MagneticGunServerService.ActionResult result
    ) {
        if (result.successful()) {
            return;
        }
        if (result == MagneticGunServerService.ActionResult.PLAYER_ON_SUBLEVEL
                && !shouldReportPlayerOnSublevel(player)) {
            return;
        }
        player.sendSystemMessage(Component.translatable(
                "message.create_aeronautics_toolgun.magnetic_gun_failed",
                Component.translatable(result.failureTranslationKey())
        ));
    }

    private static boolean shouldReportPlayerOnSublevel(ServerPlayer player) {
        long currentTick = player.level().getServer().overworld().getGameTime();
        AtomicBoolean shouldReport = new AtomicBoolean();
        LAST_PLAYER_ON_SUBLEVEL_NOTICE.compute(player.getUUID(), (ignored, previousTick) -> {
            if (previousTick == null || currentTick - previousTick >= PLAYER_ON_SUBLEVEL_NOTICE_COOLDOWN_TICKS) {
                shouldReport.set(true);
                return currentTick;
            }
            return previousTick;
        });
        return shouldReport.get();
    }
}
