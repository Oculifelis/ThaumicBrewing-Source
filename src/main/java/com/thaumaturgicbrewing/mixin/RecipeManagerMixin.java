package com.thaumaturgicbrewing.mixin;

import com.google.gson.JsonElement;
import com.thaumaturgicbrewing.BrewingContext;
import com.thaumaturgicbrewing.BrewingRules;
import com.thaumaturgicbrewing.PotionRecipeGenerator;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.resource.ContextAwareReloadListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Adds the generated potion recipes to the recipe JSON before the recipe manager parses it (world load and /reload). */
@Mixin(RecipeManager.class)
abstract class RecipeManagerMixin extends ContextAwareReloadListener implements BrewingContext {
    @Unique private RegistryAccess thaumaturgicbrewing$registries;
    @Unique private FeatureFlagSet thaumaturgicbrewing$features;

    @Override
    public void thaumaturgicbrewing$setContext(RegistryAccess registries, FeatureFlagSet features) {
        this.thaumaturgicbrewing$registries = registries;
        this.thaumaturgicbrewing$features = features;
    }

    @Inject(method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V", at = @At("HEAD"))
    private void thaumaturgicbrewing$addPotionRecipes(Map<ResourceLocation, JsonElement> jsons, ResourceManager manager, ProfilerFiller profiler, CallbackInfo ci) {
        List<JsonElement> active = new ArrayList<>();
        var ops = makeConditionalOps();
        for (JsonElement json : jsons.values()) {
            if (PotionRecipeGenerator.isCrucible(json) && thaumaturgicbrewing$loads(ops, json)) active.add(json);
        }
        PotionRecipeGenerator.generate(active, "type", thaumaturgicbrewing$registries, thaumaturgicbrewing$features, BrewingRules.loadIfEnabled(manager))
                .forEach((id, json) -> jsons.putIfAbsent(ResourceLocation.parse(id), json));
    }

    /** False when the recipe's own load conditions turn it off. */
    @Unique
    private static boolean thaumaturgicbrewing$loads(com.mojang.serialization.DynamicOps<JsonElement> ops, JsonElement json) {
        try {
            return ICondition.conditionsMatched(ops, json);
        } catch (RuntimeException unreadable) {
            return false;
        }
    }
}
