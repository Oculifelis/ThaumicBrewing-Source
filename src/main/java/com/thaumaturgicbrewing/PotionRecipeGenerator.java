package com.thaumaturgicbrewing;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.item.alchemy.PotionContents;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.brewing.RegisterBrewingRecipesEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Builds crucible recipes for every potion the brewing stand can make, vanilla or modded. It reads the game's own
 * brewing registry (vanilla mixes plus everything mods add in RegisterBrewingRecipesEvent) and writes recipe JSON,
 * so the recipes go through the normal loader. It runs only while recipes load (world load and /reload).
 * Potions that already have a crucible recipe (ours or a datapack's) are left alone. Mixes that take a filled bottle as
 * their ingredient, start from a splash or lingering bottle, or give a bottle with extra effects get a recipe of their own
 * that makes exactly that bottle. Base brews without effects (awkward, mundane, thick) are left out.
 */
public final class PotionRecipeGenerator {
    private static final Logger LOG = LoggerFactory.getLogger("Thaumaturgic Brewing");
    private static final String NS = ThaumaturgicBrewing.MODID;
    private static final String CRUCIBLE = "thaumaturge:crucible";
    private static final String POTION_CONTENTS = "minecraft:potion_contents";
    private static final String POTION = "minecraft:potion";
    private static final String SPLASH = "minecraft:splash_potion";
    private static final String LINGERING = "minecraft:lingering_potion";
    private static final String WATER = "minecraft:water";
    private static final List<Item> BOTTLES = List.of(Items.POTION, Items.SPLASH_POTION, Items.LINGERING_POTION);

    /** A mix outside the plain drinkable-to-drinkable route: its source bottle and the exact bottle it gives. */
    private record Special(String sourceItem, Holder<Potion> source, String item, PotionContents result, String key) {}
    /** Stands for a catalyst that takes every drinkable potion. */
    private static final String ANY_POTION = "*";
    private final BrewingRules rules;

    private PotionRecipeGenerator(BrewingRules rules) {
        this.rules = rules;
    }

    /**
     * @param existing     the crucible recipe JSON that loads
     * @param ingredientTypeKey the JSON key for a custom ingredient type ("type" on 1.21.1, "neoforge:ingredient_type" on 26.1)
     * @param registries   the world's registries, or null when unknown
     * @param features     the world's enabled features, or null when unknown
     * @return new recipe id ("ns:path") to JSON
     */
    public static Map<String, JsonObject> generate(Iterable<JsonElement> existing, String ingredientTypeKey,
                                                   RegistryAccess registries, FeatureFlagSet features, BrewingRules rules) {
        return new PotionRecipeGenerator(rules).collect(existing, ingredientTypeKey, registries, features);
    }

    private Map<String, JsonObject> collect(Iterable<JsonElement> existing, String ingredientTypeKey,
                                            RegistryAccess registries, FeatureFlagSet features) {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        if (!BrewingConfig.enabled()) {
            LOG.info("Thaumaturgic Brewing: recipe generation from brewing is off in the config");
            return out;
        }
        if (rules == null) return out;
        Set<String> blacklist = BrewingConfig.blacklist();

        if (registries == null) registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        PotionBrewing.Builder builder = new PotionBrewing.Builder(features == null ? FeatureFlags.DEFAULT_FLAGS : features);
        PotionBrewing.addVanillaMixes(builder);
        try {
            NeoForge.EVENT_BUS.post(new RegisterBrewingRecipesEvent(builder, registries));
        } catch (Throwable t) {
            // Everything registered before the failure is still in the builder.
            LOG.warn("Thaumaturgic Brewing: a mod failed to register its brewing recipes, some brews may be missing", t);
        }
        PotionBrewing brewing = builder.build();

        // What crucible recipes already make, and which catalyst + aspect sets are taken.
        Set<String> made = new HashSet<>();
        Set<String> taken = new HashSet<>();
        for (JsonElement el : existing) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            if (!CRUCIBLE.equals(str(o, "type"))) continue;
            JsonObject result = obj(o, "result");
            if (result != null) {
                String p = potionOf(obj(result, "components"));
                if (p != null) made.add(str(result, "id") + "|" + p);
            }
            boolean anyPotion = takesAnyPotion(o.get("catalyst"));
            JsonObject cat = obj(o, "catalyst");
            String catPotion = cat == null ? null : potionOf(obj(cat, "components"));
            Set<String> asp = new TreeSet<>();
            if (o.get("aspects") instanceof JsonArray arr) {
                for (JsonElement a : arr) if (a.isJsonObject()) asp.add(String.valueOf(str(a.getAsJsonObject(), "aspect")));
            }
            taken.add((anyPotion ? ANY_POTION : catPotion) + "|" + asp);
        }

        // Every item the brewing stand takes as an ingredient, sorted by id so the result is stable.
        List<ItemStack> ingredients = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            ItemStack s = new ItemStack(item);
            if (s.isEmpty()) continue;
            try {
                if (brewing.isIngredient(s)) ingredients.add(s);
            } catch (Throwable ignored) {}
        }
        ingredients.sort(Comparator.comparing(s -> String.valueOf(BuiltInRegistries.ITEM.getKey(s.getItem()))));

        List<Holder.Reference<Potion>> potions = new ArrayList<>(BuiltInRegistries.POTION.listElements().toList());
        potions.sort(Comparator.comparing(Holder::getRegisteredName));
        // Base brews (water, awkward, mundane...) first, so a potion is made from water when it can be.
        List<Holder.Reference<Potion>> sources = new ArrayList<>(potions);
        sources.sort(Comparator.comparing((Holder.Reference<Potion> h) -> !h.value().getEffects().isEmpty()));

        // Filled bottles that some mixes take as their ingredient.
        for (Holder.Reference<Potion> p : potions) {
            for (Item bottle : BOTTLES) {
                ItemStack s = PotionContents.createItemStack(bottle, p);
                try {
                    if (brewing.isIngredient(s)) ingredients.add(s);
                } catch (Throwable ignored) {}
            }
        }

        // result potion -> the potion it is brewed from
        Map<String, Holder<Potion>> from = new LinkedHashMap<>();
        Map<String, Holder<Potion>> byId = new HashMap<>();
        Map<String, Map<String, Holder<Potion>>> choices = new HashMap<>();
        Map<String, Special> special = new LinkedHashMap<>();
        for (Holder.Reference<Potion> src : sources) {
            for (Item bottle : BOTTLES) {
                ItemStack srcStack = PotionContents.createItemStack(bottle, src);
                PotionContents srcContents = srcStack.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS);
                for (ItemStack ing : ingredients) {
                    ItemStack res;
                    try {
                        res = brewing.mix(ing, srcStack);
                    } catch (Throwable t) {
                        continue;
                    }
                    if (res == null || res.isEmpty() || res == srcStack || !BOTTLES.contains(res.getItem())) continue;
                    PotionContents pc = res.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS);
                    // Base brews stay out; a mix that only changes the bottle is covered by the splash and lingering forms.
                    if (pc == null || !pc.hasEffects() || pc.equals(srcContents)) continue;
                    if (bottle == Items.POTION && res.is(Items.POTION) && plain(pc)) {
                        Holder<Potion> r = pc.potion().get();
                        String rid = r.getRegisteredName();
                        if (rid.equals(src.getRegisteredName()) || r.value().getEffects().isEmpty()) continue;
                        byId.put(rid, r);
                        from.putIfAbsent(rid, src);
                        choices.computeIfAbsent(rid, k -> new LinkedHashMap<>()).putIfAbsent(src.getRegisteredName(), src);
                    } else {
                        String item = String.valueOf(BuiltInRegistries.ITEM.getKey(res.getItem()));
                        String key = contentsKey(pc);
                        special.putIfAbsent(item + "|" + key,
                                new Special(String.valueOf(BuiltInRegistries.ITEM.getKey(bottle)), src, item, pc, key));
                    }
                }
            }
        }
        breakLoops(from, choices);

        int base = 0, forms = 0, modded = 0;
        Set<String> moddedPotions = new TreeSet<>();
        for (Map.Entry<String, Holder<Potion>> en : from.entrySet()) {
            String rid = en.getKey();
            if (blocked(rid, blacklist)) continue;
            Holder<Potion> r = byId.get(rid);
            Holder<Potion> f = en.getValue();
            boolean isModded = !rid.startsWith("minecraft:");
            boolean harmful = harmful(r.value().getEffects());

            if (!made.contains(POTION + "|" + rid)) {
                String catalyst = f.value().getEffects().isEmpty() ? WATER : f.getRegisteredName();
                String research;
                List<String> aspects;
                Change change = change(f.value().getEffects(), r.value().getEffects());
                if (change == Change.STRONGER) {
                    aspects = List.of(rules.policy().variants().stronger());
                    research = harmful ? "strong_harmful_potions" : "strong_advanced_potions";
                } else if (change == Change.LONGER) {
                    aspects = List.of(rules.policy().variants().longer());
                    research = harmful ? "long_harmful_potions" : "long_advanced_potions";
                } else {
                    aspects = aspectsFor(r.value().getEffects());
                    research = harmful ? "harmful_potions" : "advanced_potions";
                }
                List<String> unique = unique(catalyst, aspects, taken);
                if (!unique.isEmpty()) {
                    out.put(id(rid, "drink"), recipe(catalyst, unique, aspects.size(), research, POTION, rid, ingredientTypeKey));
                    made.add(POTION + "|" + rid);
                    base++;
                    if (isModded) moddedPotions.add(rid);
                }
            }
            forms += form(out, made, taken, rid, SPLASH, rules.policy().variants().splash(), "splash_potions", "splash", ingredientTypeKey);
            forms += form(out, made, taken, rid, LINGERING, rules.policy().variants().lingering(), "lingering_potions", "lingering", ingredientTypeKey);
            if (isModded) modded++;
        }

        // Special bottles: filled-bottle ingredients, splash or lingering sources, extra effects.
        int specials = 0;
        for (Special sp : special.values()) {
            String rid = sp.result().potion().map(Holder::getRegisteredName).orElse(null);
            if (rid != null && blocked(rid, blacklist)) continue;
            if (made.contains(sp.item() + "|" + sp.key())) continue;
            List<MobEffectInstance> effects = new ArrayList<>();
            sp.result().getAllEffects().forEach(effects::add);
            boolean harmful = harmful(effects);
            List<String> aspects;
            String research;
            Change change = change(sp.source().value().getEffects(), effects);
            if (change == Change.STRONGER) {
                aspects = List.of(rules.policy().variants().stronger());
                research = harmful ? "strong_harmful_potions" : "strong_advanced_potions";
            } else if (change == Change.LONGER) {
                aspects = List.of(rules.policy().variants().longer());
                research = harmful ? "long_harmful_potions" : "long_advanced_potions";
            } else {
                aspects = aspectsFor(effects);
                research = harmful ? "harmful_potions" : "advanced_potions";
            }
            if (sp.item().equals(SPLASH)) research = "splash_potions";
            else if (sp.item().equals(LINGERING)) research = "lingering_potions";
            String catalyst = sp.source().value().getEffects().isEmpty() ? WATER : sp.source().getRegisteredName();
            List<String> unique = unique(catalyst, aspects, taken);
            if (unique.isEmpty()) continue;
            JsonObject components = new JsonObject();
            components.add(POTION_CONTENTS, PotionContents.CODEC.encodeStart(JsonOps.INSTANCE, sp.result()).getOrThrow());
            out.put(NS + ":generated/" + formOf(sp.item()) + "/" + sp.key().replace(':', '/'),
                    recipe(sp.sourceItem(), catalyst, unique, aspects.size(), research, sp.item(), components, ingredientTypeKey));
            made.add(sp.item() + "|" + sp.key());
            specials++;
        }
        LOG.info("Thaumaturgic Brewing: generated {} crucible recipes from brewing ({} potions, {} splash/lingering, {} special bottles; {} modded potions{})",
                out.size(), base, forms, specials, modded, moddedPotions.isEmpty() ? "" : ": " + String.join(", ", moddedPotions));
        return out;
    }

    /** Gives potions that are only brewed from each other a source that can be reached from outside the loop. */
    private static void breakLoops(Map<String, Holder<Potion>> from, Map<String, Map<String, Holder<Potion>>> choices) {
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String potion : from.keySet()) {
                if (!inLoop(from, potion)) continue;
                for (Map.Entry<String, Holder<Potion>> choice : choices.get(potion).entrySet()) {
                    if (inLoop(from, choice.getKey())) continue;
                    from.put(potion, choice.getValue());
                    changed = true;
                    break;
                }
            }
        }
    }

    private static boolean inLoop(Map<String, Holder<Potion>> from, String potion) {
        Set<String> seen = new HashSet<>();
        while (from.containsKey(potion)) {
            if (!seen.add(potion)) return true;
            potion = from.get(potion).getRegisteredName();
        }
        return false;
    }

    private int form(Map<String, JsonObject> out, Set<String> made, Set<String> taken, String rid, String item,
                            String aspect, String research, String form, String key) {
        if (made.contains(item + "|" + rid)) return 0;
        List<String> unique = unique(rid, List.of(aspect), taken);
        if (unique.isEmpty()) return 0;
        out.put(id(rid, form), recipe(rid, unique, 1, research, item, rid, key));
        made.add(item + "|" + rid);
        return 1;
    }

    private enum Change { STRONGER, LONGER, OTHER }

    /** Same effects with a higher level is a strengthening; same effects lasting longer is an extension. */
    private static Change change(List<MobEffectInstance> a, List<MobEffectInstance> b) {
        if (a.isEmpty() || a.size() != b.size()) return Change.OTHER;
        boolean stronger = false, longer = false;
        for (int i = 0; i < a.size(); i++) {
            MobEffectInstance x = a.get(i), y = b.get(i);
            if (!x.getEffect().equals(y.getEffect())) return Change.OTHER;
            if (y.getAmplifier() > x.getAmplifier()) stronger = true;
            if (y.getDuration() > x.getDuration()) longer = true;
        }
        return stronger ? Change.STRONGER : longer ? Change.LONGER : Change.OTHER;
    }

    private static boolean harmful(List<MobEffectInstance> fx) {
        if (fx.isEmpty()) return false;
        long bad = fx.stream().filter(i -> i.getEffect().value().getCategory() == MobEffectCategory.HARMFUL).count();
        return bad * 2 > fx.size() || (bad > 0 && fx.size() == 1);
    }

    /** Up to two aspects from the potion's effects; unknown effects go by category. */
    private List<String> aspectsFor(List<MobEffectInstance> effects) {
        Set<String> s = new LinkedHashSet<>();
        for (MobEffectInstance i : effects) {
            Holder<MobEffect> eff = i.getEffect();
            List<String> known = rules.effects().get(eff.getRegisteredName());
            if (known != null) s.addAll(known);
            else s.add(rules.policy().categories().forCategory(eff.value().getCategory()));
        }
        List<String> l = new ArrayList<>(s);
        return l.size() > 2 ? l.subList(0, 2) : l;
    }

    /** Adds a tiebreak aspect until no other recipe uses the same catalyst and aspect set. */
    private List<String> unique(String catalyst, List<String> aspects, Set<String> taken) {
        if (reserve(catalyst, aspects, taken)) return aspects;
        for (String extra : rules.policy().tiebreak()) {
            if (aspects.contains(extra) || extra.equals(rules.policy().costs().baseAspect())) continue;
            List<String> l = new ArrayList<>(aspects);
            l.add(extra);
            if (reserve(catalyst, l, taken)) return l;
        }
        List<String> tiebreak = rules.policy().tiebreak().stream()
                .filter(a -> !a.equals(rules.policy().costs().baseAspect())).toList();
        for (int i = 0; i < tiebreak.size(); i++) {
            String first = tiebreak.get(i);
            if (aspects.contains(first)) continue;
            for (String second : tiebreak.subList(i + 1, tiebreak.size())) {
                if (aspects.contains(second)) continue;
                List<String> candidate = new ArrayList<>(aspects);
                candidate.add(first);
                candidate.add(second);
                if (reserve(catalyst, candidate, taken)) return candidate;
            }
        }
        LOG.warn("No distinct crucible combination remains for catalyst {} and aspects {}", catalyst, aspects);
        return List.of();
    }

    private boolean reserve(String catalyst, List<String> aspects, Set<String> taken) {
        Set<String> key = keySet(aspects);
        return !taken.contains(ANY_POTION + "|" + key) && taken.add(catalyst + "|" + key);
    }

    private Set<String> keySet(List<String> aspects) {
        Set<String> s = new TreeSet<>(aspects);
        s.add(rules.policy().costs().baseAspect());
        return s;
    }

    private JsonObject recipe(String catalystPotion, List<String> aspects, int mainCount, String research, String item,
                                     String resultPotion, String key) {
        return recipe(POTION, catalystPotion, aspects, mainCount, research, item, contents(resultPotion), key);
    }

    private JsonObject recipe(String catalystItem, String catalystPotion, List<String> aspects, int mainCount, String research,
                              String item, JsonObject resultComponents, String key) {
        JsonObject o = new JsonObject();
        o.addProperty("type", CRUCIBLE);
        JsonArray asp = new JsonArray();
        for (int i = 0; i < aspects.size(); i++) {
            JsonObject a = new JsonObject();
            a.addProperty("amount", i < mainCount ? rules.policy().costs().primary() : rules.policy().costs().tiebreak());
            a.addProperty("aspect", aspects.get(i));
            asp.add(a);
        }
        JsonObject alk = new JsonObject();
        alk.addProperty("amount", rules.policy().costs().base());
        alk.addProperty("aspect", rules.policy().costs().baseAspect());
        asp.add(alk);
        o.add("aspects", asp);
        JsonObject cat = new JsonObject();
        cat.addProperty(key, "neoforge:components");
        cat.addProperty("items", catalystItem);
        cat.add("components", contents(catalystPotion));
        o.add("catalyst", cat);
        JsonObject r = new JsonObject();
        r.addProperty("entry", NS + ":" + research);
        o.add("research", r);
        JsonObject res = new JsonObject();
        res.addProperty("id", item);
        res.add("components", resultComponents);
        o.add("result", res);
        return o;
    }

    private static JsonObject contents(String potion) {
        JsonObject pc = new JsonObject();
        pc.addProperty("potion", potion);
        JsonObject c = new JsonObject();
        c.add(POTION_CONTENTS, pc);
        return c;
    }

    /** Only a registered potion: no extra effects, color or name. */
    private static boolean plain(PotionContents pc) {
        return pc.potion().isPresent() && pc.equals(new PotionContents(pc.potion().get()));
    }

    /** The potion id for a plain bottle; else the potion id (or "custom") plus a short hash of the full contents. */
    private static String contentsKey(PotionContents pc) {
        if (plain(pc)) return pc.potion().get().getRegisteredName();
        String json = PotionContents.CODEC.encodeStart(JsonOps.INSTANCE, pc).getOrThrow().toString();
        String hash = String.format("%08x", json.hashCode());
        return pc.potion().map(p -> p.getRegisteredName() + "_" + hash).orElse(NS + ":custom_" + hash);
    }

    private static String formOf(String item) {
        return item.equals(SPLASH) ? "splash" : item.equals(LINGERING) ? "lingering" : "drink";
    }

    private static String id(String potionId, String form) {
        String[] p = potionId.split(":", 2);
        return NS + ":generated/" + form + "/" + p[0] + "/" + p[1];
    }

    private static boolean blocked(String potionId, Set<String> blacklist) {
        if (blacklist.contains(potionId)) return true;
        int c = potionId.indexOf(':');
        return c > 0 && blacklist.contains(potionId.substring(0, c) + ":*");
    }

    public static boolean isCrucible(JsonElement recipe) {
        return recipe != null && recipe.isJsonObject() && CRUCIBLE.equals(str(recipe.getAsJsonObject(), "type"));
    }

    /** True for an ingredient that lists the drinkable potion item without naming one potion. */
    private static boolean takesAnyPotion(JsonElement ingredient) {
        if (ingredient == null) return false;
        if (ingredient.isJsonPrimitive()) return POTION.equals(norm(ingredient.getAsString()));
        if (ingredient.isJsonArray()) {
            for (JsonElement e : ingredient.getAsJsonArray()) if (takesAnyPotion(e)) return true;
            return false;
        }
        if (!ingredient.isJsonObject()) return false;
        JsonObject o = ingredient.getAsJsonObject();
        return potionOf(obj(o, "components")) == null && (takesAnyPotion(o.get("item")) || takesAnyPotion(o.get("items")));
    }

    private static String potionOf(JsonObject components) {
        if (components == null) return null;
        JsonElement pc = components.get(POTION_CONTENTS);
        if (pc == null) return null;
        if (pc.isJsonPrimitive()) return norm(pc.getAsString());
        if (pc.isJsonObject() && pc.getAsJsonObject().get("potion") != null && pc.getAsJsonObject().get("potion").isJsonPrimitive())
            return norm(pc.getAsJsonObject().get("potion").getAsString());
        return null;
    }

    private static String norm(String id) {
        return id.indexOf(':') < 0 ? "minecraft:" + id : id;
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? norm(e.getAsString()) : null;
    }

    private static JsonObject obj(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }
}
