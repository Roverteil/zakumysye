package com.example.backrooms.mixin;

import com.example.backrooms.world.ModDimensions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ServerPlayer.class)
abstract class ServerPlayerSleepMixin {
    // Let vanilla handle bed range, obstruction, pose, spawn and wake-up. Only bypass
    // its natural-dimension check here; changing the dimension type would affect unrelated mechanics.
    @Redirect(method = "startSleepInBed", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/dimension/DimensionType;natural()Z"))
    private boolean backrooms$canRest(DimensionType type) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        return type.natural() || ModDimensions.styleFor(player.level().dimension()) != null;
    }
}
