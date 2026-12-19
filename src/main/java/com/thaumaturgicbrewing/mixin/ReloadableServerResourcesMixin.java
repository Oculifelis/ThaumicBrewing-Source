package com.thaumaturgicbrewing.mixin;

import com.thaumaturgicbrewing.BrewingContext;
import net.minecraft.commands.Commands;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.crafting.RecipeManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ReloadableServerResources.class)
abstract class ReloadableServerResourcesMixin {
    @Shadow @Final private RecipeManager recipes;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void thaumaturgicbrewing$shareContext(RegistryAccess.Frozen registries, FeatureFlagSet features, Commands.CommandSelection commands,
                                                  int functionLevel, CallbackInfo ci) {
        ((BrewingContext) recipes).thaumaturgicbrewing$setContext(registries, features);
    }
}
