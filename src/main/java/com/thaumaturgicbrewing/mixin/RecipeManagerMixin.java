package com.thaumaturgicbrewing.mixin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.thaumaturgicbrewing.BrewingContext;
import com.thaumaturgicbrewing.BrewingRules;
import com.thaumaturgicbrewing.PotionRecipeGenerator;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Adds the generated potion recipes once item components are bound, before the recipe manager indexes its recipes. */
@Mixin(RecipeManager.class)
abstract class RecipeManagerMixin implements BrewingContext {
    private static final Logger THAUMATURGICBREWING$LOG = LoggerFactory.getLogger("Thaumaturgic Brewing");

    @Shadow private RecipeMap recipes;
    @Shadow @Final private HolderLookup.Provider registries;

    /** Crucible recipe JSON from this manager's own load, until its recipes are finished. */
    @Unique private Map<Identifier, JsonElement> thaumaturgicbrewing$crucibles;
    @Unique private RegistryAccess thaumaturgicbrewing$registries;
    @Unique private FeatureFlagSet thaumaturgicbrewing$features;

    @Override
    public void thaumaturgicbrewing$setContext(RegistryAccess registries, FeatureFlagSet features) {
        this.thaumaturgicbrewing$registries = registries;
        this.thaumaturgicbrewing$features = features;
    }
    @Unique private BrewingRules thaumaturgicbrewing$rules;

    @ModifyArg(method = "prepare(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)Lnet/minecraft/world/item/crafting/RecipeMap;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/SimpleJsonResourceReloadListener;scanDirectoryWithModifier(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/resources/FileToIdConverter;Lcom/mojang/serialization/DynamicOps;Lcom/mojang/serialization/Codec;Ljava/util/Map;Ljava/util/function/Consumer;)V"), index = 5)
    private Consumer<Map<Identifier, JsonElement>> thaumaturgicbrewing$collectCrucibles(Consumer<Map<Identifier, JsonElement>> original) {
        return jsons -> {
            original.accept(jsons);
            Map<Identifier, JsonElement> found = new HashMap<>();
            jsons.forEach((id, json) -> {
                if (PotionRecipeGenerator.isCrucible(json)) found.put(id, json);
            });
            this.thaumaturgicbrewing$crucibles = found;
        };
    }

    @Inject(method = "apply(Lnet/minecraft/world/item/crafting/RecipeMap;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V", at = @At("HEAD"))
    private void thaumaturgicbrewing$readRules(RecipeMap recipes, ResourceManager manager, ProfilerFiller profiler, CallbackInfo ci) {
        this.thaumaturgicbrewing$rules = BrewingRules.loadIfEnabled(manager);
    }

    @Inject(method = "finalizeRecipeLoading", at = @At("HEAD"))
    private void thaumaturgicbrewing$addPotionRecipes(FeatureFlagSet enabledFlags, CallbackInfo ci) {
        Map<Identifier, JsonElement> crucibles = thaumaturgicbrewing$crucibles;
        if (crucibles == null) return;
        thaumaturgicbrewing$crucibles = null;
        List<RecipeHolder<?>> all = new ArrayList<>(recipes.values());
        Set<ResourceKey<Recipe<?>>> have = new HashSet<>();
        // Recipes turned off by their load conditions never reach this list.
        List<JsonElement> active = new ArrayList<>();
        for (RecipeHolder<?> h : all) {
            have.add(h.id());
            JsonElement json = crucibles.get(h.id().identifier());
            if (json != null) active.add(json);
        }
        Map<String, JsonObject> generated = PotionRecipeGenerator.generate(active, "neoforge:ingredient_type", thaumaturgicbrewing$registries, enabledFlags, thaumaturgicbrewing$rules);
        if (generated.isEmpty()) return;
        var ops = registries.createSerializationContext(JsonOps.INSTANCE);
        int added = 0;
        for (Map.Entry<String, JsonObject> e : generated.entrySet()) {
            ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE, Identifier.parse(e.getKey()));
            if (have.contains(key)) continue;
            var parsed = Recipe.CODEC.parse(ops, e.getValue());
            if (parsed.isError()) {
                THAUMATURGICBREWING$LOG.warn("Thaumaturgic Brewing: skipped {}: {}", e.getKey(), parsed.error().get().message());
                continue;
            }
            all.add(new RecipeHolder<>(key, parsed.getOrThrow()));
            added++;
        }
        recipes = RecipeMap.create(all);
        THAUMATURGICBREWING$LOG.info("Thaumaturgic Brewing: added {} potion recipes to the crucible", added);
    }
}
