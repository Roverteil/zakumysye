package com.example.backrooms.mixin;

import com.example.backrooms.world.ModDimensions;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class ServerLevelSleepMixin {
    // Don't count resting players. The sleep cycle must never reach the vanilla branch
    // that advances the clock and wakes everyone, even when the daylight cycle is off.
    @Inject(method = "updateSleepingPlayerList", at = @At("HEAD"), cancellable = true)
    private void backrooms$skipSleepVote(CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (ModDimensions.styleFor(level.dimension()) != null) {
            ci.cancel();
        }
    }
}
