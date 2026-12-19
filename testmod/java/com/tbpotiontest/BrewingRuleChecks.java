package com.tbpotiontest;

import com.leclowndu93150.thaumaturge.content.recipe.crucible.CrucibleRecipe;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.Potions;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.brewing.RegisterBrewingRecipesEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

final class BrewingRuleChecks {
    private BrewingRuleChecks() {}

    static void register(IEventBus bus, DeferredRegister<Potion> potions) {
        var effects = DeferredRegister.create(Registries.MOB_EFFECT, "tbpotiontest");
        var blank = effects.register("test_neutral", () -> new MobEffect(MobEffectCategory.NEUTRAL, 0) {});
        effects.register(bus);
        var fallback = potions.register("fallback", () -> new Potion("fallback", new MobEffectInstance(blank, 3600)));
        var twin = potions.register("fortune_twin", () -> new Potion("fortune_twin", new MobEffectInstance(MobEffects.LUCK, 3600)));
        NeoForge.EVENT_BUS.addListener((RegisterBrewingRecipesEvent event) -> {
            event.getBuilder().addMix(Potions.AWKWARD, Items.FLINT, fallback);
            event.getBuilder().addMix(Potions.AWKWARD, Items.BRICK, twin);
        });
    }

    static void check(MinecraftServer server, boolean override) {
        Map<String, Map<String, Integer>> recipes = new HashMap<>();
        for (var holder : server.getRecipeManager().getRecipes()) {
            if (!(holder.value() instanceof CrucibleRecipe recipe)) continue;
            // Generated ids are generated/<drink|splash|lingering>/<namespace>/<potion>.
            String id = holder.id().toString().replace("]", "");
            int at = id.indexOf("generated/");
            if (at < 0) continue;
            String[] parts = id.substring(at + "generated/".length()).split("/", 3);
            if (parts.length != 3 || !parts[1].equals("tbpotiontest")) continue;
            var amounts = new HashMap<String, Integer>();
            for (var aspect : recipe.aspects().entries()) amounts.put(aspect.aspect().getRegisteredName(), aspect.amount());
            recipes.put(parts[0].equals("drink") ? parts[2] : parts[2] + "_" + parts[0], amounts);
        }
        int primary = override ? 7 : 5;
        expect(recipes, "fortune", override ? "alienis" : "desiderium", primary);
        expect(recipes, "fortune_twin", override ? "alienis" : "desiderium", primary);
        expect(recipes, "fallback", override ? "terra" : "ordo", primary);
        expect(recipes, "long_fortune", override ? "motus" : "lux", primary);
        expect(recipes, "strong_fortune", override ? "vitreus" : "potentia", primary);
        expect(recipes, "fortune_splash", override ? "gelum" : "aqua", primary);
        expect(recipes, "fortune_lingering", override ? "lux" : "spiritus", primary);
        expect(recipes, "fortune", override ? "auram" : "alkimia", override ? 4 : 1);
        String tie = "thaumaturge:" + (override ? "fabrico" : "praecantatio");
        int extra = override ? 3 : 2;
        if (recipes.get("fortune").getOrDefault(tie, 0) != extra && recipes.get("fortune_twin").getOrDefault(tie, 0) != extra) {
            throw new AssertionError("Missing tiebreak for fortune potions: " + recipes);
        }
    }

    private static void expect(Map<String, Map<String, Integer>> recipes, String potion, String aspect, int amount) {
        if (recipes.getOrDefault(potion, Map.of()).getOrDefault("thaumaturge:" + aspect, 0) != amount) {
            throw new AssertionError(potion + " expected " + amount + " " + aspect + ", got " + recipes.get(potion));
        }
    }
}
