package com.thaumaturgicbrewing;

import net.minecraft.core.RegistryAccess;
import net.minecraft.world.flag.FeatureFlagSet;

/** Gives a recipe manager the registries and enabled features of the world it loads for. */
public interface BrewingContext {
    void thaumaturgicbrewing$setContext(RegistryAccess registries, FeatureFlagSet features);
}
