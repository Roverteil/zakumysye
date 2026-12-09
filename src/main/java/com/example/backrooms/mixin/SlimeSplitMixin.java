package com.example.backrooms.mixin;

import com.example.backrooms.entity.YellowSlime;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Slime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Slime.class)
abstract class SlimeSplitMixin {
    @ModifyArg(method = "remove", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private Entity backrooms$keepSplitOffspringEmpty(Entity child) {
        if (child instanceof YellowSlime slime) {
            slime.markSplitOffspring();
        }
        return child;
    }
}
