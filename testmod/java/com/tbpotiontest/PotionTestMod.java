package com.tbpotiontest;

import com.leclowndu93150.thaumaturge.content.recipe.crucible.CrucibleRecipe;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.neoforged.neoforge.event.brewing.RegisterBrewingRecipesEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.TreeSet;

/** Dev-only test mod: three brewable modded potions, one of them through a custom IBrewingRecipe. Not shipped. */
@Mod("tbpotiontest")
public final class PotionTestMod {
    private static final Logger LOG = LoggerFactory.getLogger("tbpotiontest");
    private static final DeferredRegister<Potion> POTIONS = DeferredRegister.create(Registries.POTION, "tbpotiontest");
    static final DeferredHolder<Potion, Potion> FORTUNE = POTIONS.register("fortune", () -> new Potion("fortune", new MobEffectInstance(MobEffects.LUCK, 3600)));
    static final DeferredHolder<Potion, Potion> LONG_FORTUNE = POTIONS.register("long_fortune", () -> new Potion("fortune", new MobEffectInstance(MobEffects.LUCK, 9600)));
    static final DeferredHolder<Potion, Potion> STRONG_FORTUNE = POTIONS.register("strong_fortune", () -> new Potion("fortune", new MobEffectInstance(MobEffects.LUCK, 1800, 1)));
    static final DeferredHolder<Potion, Potion> GLOW = POTIONS.register("glow", () -> new Potion("glow", new MobEffectInstance(MobEffects.GLOWING, 3600)));
    // Made with a filled splash bottle as the ingredient.
    static final DeferredHolder<Potion, Potion> EMBER = POTIONS.register("ember", () -> new Potion("ember", new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 1200)));
    // Only brewed from a splash bottle, into a splash bottle.
    static final DeferredHolder<Potion, Potion> GALE = POTIONS.register("gale", () -> new Potion("gale", new MobEffectInstance(MobEffects.SLOW_FALLING, 1200)));

    // This namespace sorts before "minecraft", so the two potions below pick each other as their first source.
    private static final DeferredRegister<Potion> EARLY = DeferredRegister.create(Registries.POTION, "aaa");
    static final DeferredHolder<Potion, Potion> AMBER = EARLY.register("amber", () -> new Potion("amber", new MobEffectInstance(MobEffects.LUCK, 100)));
    static final DeferredHolder<Potion, Potion> BLUE = EARLY.register("blue", () -> new Potion("blue", new MobEffectInstance(MobEffects.GLOWING, 100)));
    static final DeferredHolder<Potion, Potion> WORLD = EARLY.register("world", () -> new Potion("world", new MobEffectInstance(MobEffects.LUCK, 200)));

    public PotionTestMod(IEventBus modBus) {
        if (System.getProperty("tbpotiontest.rules") != null) BrewingRuleChecks.register(modBus, POTIONS);
        POTIONS.register(modBus);
        EARLY.register(modBus);
        NeoForge.EVENT_BUS.addListener(PotionTestMod::worldBrewing);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, PotionTestMod::brokenBrewing);
        NeoForge.EVENT_BUS.addListener(PotionTestMod::brewing);
        if (Boolean.getBoolean("tbpotiontest.report")) NeoForge.EVENT_BUS.addListener(PotionTestMod::report);
    }

    private static void brewing(RegisterBrewingRecipesEvent e) {
        e.getBuilder().addMix(Potions.AWKWARD, Items.AMETHYST_SHARD, FORTUNE);
        e.getBuilder().addMix(FORTUNE, Items.REDSTONE, LONG_FORTUNE);
        e.getBuilder().addMix(FORTUNE, Items.GLOWSTONE_DUST, STRONG_FORTUNE);
        // Custom IBrewingRecipe route, like many mods use.
        e.getBuilder().addRecipe(Ingredient.of(PotionContents.createItemStack(Items.POTION, Potions.AWKWARD).getItem()),
                Ingredient.of(Items.GLOW_BERRIES), PotionContents.createItemStack(Items.POTION, GLOW));
        e.getBuilder().addRecipe(Ingredient.of(Items.POTION),
                DataComponentIngredient.of(false, PotionContents.createItemStack(Items.SPLASH_POTION, Potions.FIRE_RESISTANCE)),
                PotionContents.createItemStack(Items.POTION, EMBER));
        e.getBuilder().addRecipe(DataComponentIngredient.of(false, PotionContents.createItemStack(Items.SPLASH_POTION, FORTUNE)),
                Ingredient.of(Items.FEATHER), PotionContents.createItemStack(Items.SPLASH_POTION, GALE));
        // A registered potion with an extra effect on top.
        ItemStack lucky = PotionContents.createItemStack(Items.POTION, FORTUNE);
        lucky.set(net.minecraft.core.component.DataComponents.POTION_CONTENTS, lucky.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS)
                .withEffectAdded(new MobEffectInstance(MobEffects.GLOWING, 600)));
        e.getBuilder().addRecipe(Ingredient.of(Items.POTION), Ingredient.of(Items.HONEYCOMB), lucky);
    }

    /** Needs a registry that only exists with a world. */
    private static void worldBrewing(RegisterBrewingRecipesEvent e) {
        e.getRegistryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        e.getBuilder().addMix(Potions.AWKWARD, Items.ECHO_SHARD, WORLD);
        e.getBuilder().addMix(AMBER, Items.PRISMARINE_SHARD, BLUE);
        e.getBuilder().addMix(BLUE, Items.QUARTZ, AMBER);
        e.getBuilder().addMix(Potions.SWIFTNESS, Items.LAPIS_LAZULI, AMBER);
    }

    /** Fails on every registration after the server's own, like a mod that only expects one. */
    private static void brokenBrewing(RegisterBrewingRecipesEvent e) {
        if (StackWalker.getInstance().walk(f -> f.anyMatch(x -> x.getClassName().endsWith("PotionRecipeGenerator")))) {
            throw new IllegalStateException("Test failure from a brewing listener");
        }
    }

    private static void check(net.minecraft.server.MinecraftServer server) {
        var recipes = new java.util.HashMap<String, CrucibleRecipe>();
        var all = new TreeSet<String>();
        CrucibleRecipe anyPotion = null;
        for (RecipeHolder<?> h : server.getRecipeManager().getRecipes()) {
            String id = String.valueOf(h.id()).replace("]", "");
            if (id.endsWith("tbpotiontest:any_potion") && h.value() instanceof CrucibleRecipe r) anyPotion = r;
            int gen = id.indexOf("generated/");
            if (gen >= 0) all.add(id.substring(gen + "generated/".length()));
            int at = id.indexOf("generated/drink/");
            if (at >= 0 && h.value() instanceof CrucibleRecipe r) recipes.put(id.substring(at + "generated/drink/".length()), r);
        }
        for (String id : List.of("minecraft/slow_falling", "minecraft/weaving", "tbpotiontest/fortune", "aaa/world", "aaa/amber", "aaa/blue")) {
            if (!recipes.containsKey(id)) throw new AssertionError("No crucible recipe for " + id + " in " + recipes.keySet());
        }
        if (!recipes.get("aaa/amber").catalyst().test(PotionContents.createItemStack(Items.POTION, Potions.SWIFTNESS))) {
            throw new AssertionError("Amber must start from swiftness");
        }
        for (String id : List.of("drink/tbpotiontest/ember", "splash/tbpotiontest/gale")) {
            if (!all.contains(id)) throw new AssertionError("No crucible recipe for " + id);
        }
        if (all.stream().noneMatch(id -> id.startsWith("drink/tbpotiontest/fortune_"))) {
            throw new AssertionError("No crucible recipe for fortune with its extra glowing effect");
        }
        for (String base : List.of("awkward", "mundane", "thick")) {
            if (all.contains("drink/minecraft/" + base)) throw new AssertionError("Base brew " + base + " must stay out");
        }
        // Weaving's own aspects match the any-potion fixture only under the default rules; it must then take a tiebreak.
        if (anyPotion == null) throw new AssertionError("The any-potion test recipe did not load");
        if (aspectNames(recipes.get("minecraft/weaving")).equals(aspectNames(anyPotion))) {
            throw new AssertionError("Weaving must differ from the recipe that takes any potion: " + aspectNames(anyPotion));
        }
    }

    private static java.util.Set<String> aspectNames(CrucibleRecipe recipe) {
        var names = new TreeSet<String>();
        for (var aspect : recipe.aspects().entries()) names.add(aspect.aspect().getRegisteredName());
        return names;
    }

    private static void report(ServerStartedEvent e) {
        var server = e.getServer();
        String mode = System.getProperty("tbpotiontest.rules");
        count(server, "start");
        check(server);
        if (mode != null) BrewingRuleChecks.check(server, mode.equals("override"));
        server.reloadResources(server.getPackRepository().getSelectedIds()).whenCompleteAsync((v, t) -> {
            if (t != null) LOG.error("POTIONTEST reload failed", t);
            count(server, "after /reload");
            check(server);
            if (mode != null) BrewingRuleChecks.check(server, mode.equals("override"));
            if (t != null) return;
            try {
                java.nio.file.Files.writeString(java.nio.file.Path.of("brewing-checks.passed"), "passed");
                if (mode != null) java.nio.file.Files.writeString(java.nio.file.Path.of("brewing-rules.passed"), mode);
            } catch (java.io.IOException x) {
                throw new java.io.UncheckedIOException(x);
            }
        }, server).whenCompleteAsync((v, t) -> {
            if (t != null) LOG.error("POTIONTEST check failed", t);
            server.halt(false);
        }, server);
    }

    private static void count(net.minecraft.server.MinecraftServer server, String when) {
        TreeSet<String> ids = new TreeSet<>();
        int crucible = 0;
        for (RecipeHolder<?> h : server.getRecipeManager().getRecipes()) {
            String id = String.valueOf(h.id());
            if (id.contains("thaumaturgicbrewing:")) crucible++;
            if (id.contains("thaumaturgicbrewing:generated/")) ids.add(id.replaceAll(".*thaumaturgicbrewing:generated/", "").replace("]", "") + " <- " + h.value().getClass().getSimpleName());
        }
        LOG.info("POTIONTEST {}: thaumaturgicbrewing recipes loaded: {} ({} generated)", when, crucible, ids.size());
        if (when.equals("start")) for (String s : ids) LOG.info("POTIONTEST generated {}", s);
    }
}
