package com.thaumaturgicbrewing.mixin;

import com.thaumaturgicbrewing.BrewingContext;
import net.minecraft.commands.Commands;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.LayeredRegistryAccess;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.server.RegistryLayer;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.crafting.RecipeManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ReloadableServerResources.class)
abstract class ReloadableServerResourcesMixin {
    @Shadow @Final private RecipeManager recipes;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void thaumaturgicbrewing$shareContext(LayeredRegistryAccess<RegistryLayer> layers, HolderLookup.Provider lookup, FeatureFlagSet features,
                                                  Commands.CommandSelection commands, List<Registry.PendingTags<?>> tags, PermissionSet permissions,
                                                  List<DataComponentInitializers.PendingComponents<?>> components, CallbackInfo ci) {
        ((BrewingContext) recipes).thaumaturgicbrewing$setContext(layers.compositeAccess(), features);
    }
}
