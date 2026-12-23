package com.thaumaturgicbrewing;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.effect.MobEffectCategory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public record BrewingRules(Map<String, List<String>> effects, Policy policy) {
    private static final FileToIdConverter EFFECT_FILES = FileToIdConverter.json("thaumaturgicbrewing/effect_aspects");
    private static final Codec<String> ASPECT = ThaumaturgicBrewing.ASPECT_ID;
    private static final Logger LOG = LoggerFactory.getLogger("Thaumaturgic Brewing");

    public record Categories(String beneficial, String harmful, String neutral) {
        private static final Codec<Categories> CODEC = RecordCodecBuilder.create(i -> i.group(
                ASPECT.fieldOf("beneficial").forGetter(Categories::beneficial),
                ASPECT.fieldOf("harmful").forGetter(Categories::harmful),
                ASPECT.fieldOf("neutral").forGetter(Categories::neutral)).apply(i, Categories::new));

        public String forCategory(MobEffectCategory category) {
            return switch (category) {
                case BENEFICIAL -> beneficial;
                case HARMFUL -> harmful;
                default -> neutral;
            };
        }
    }

    public record Variants(String stronger, String longer, String splash, String lingering) {
        private static final Codec<Variants> CODEC = RecordCodecBuilder.create(i -> i.group(
                ASPECT.fieldOf("stronger").forGetter(Variants::stronger),
                ASPECT.fieldOf("longer").forGetter(Variants::longer),
                ASPECT.fieldOf("splash").forGetter(Variants::splash),
                ASPECT.fieldOf("lingering").forGetter(Variants::lingering)).apply(i, Variants::new));
    }

    public record Costs(int primary, int tiebreak, String baseAspect, int base) {
        private static final Codec<Integer> AMOUNT = Codec.intRange(1, Integer.MAX_VALUE);
        private static final Codec<Costs> CODEC = RecordCodecBuilder.create(i -> i.group(
                AMOUNT.fieldOf("primary").forGetter(Costs::primary),
                AMOUNT.fieldOf("tiebreak").forGetter(Costs::tiebreak),
                ASPECT.fieldOf("base_aspect").forGetter(Costs::baseAspect),
                AMOUNT.fieldOf("base").forGetter(Costs::base)).apply(i, Costs::new));
    }

    public record Policy(Categories categories, Variants variants, List<String> tiebreak, Costs costs) {
        private static final Codec<Policy> CODEC = RecordCodecBuilder.create(i -> i.group(
                Categories.CODEC.fieldOf("by_category").forGetter(Policy::categories),
                Variants.CODEC.fieldOf("variants").forGetter(Policy::variants),
                ASPECT.listOf().fieldOf("tiebreak").forGetter(Policy::tiebreak),
                Costs.CODEC.fieldOf("costs").forGetter(Policy::costs)).apply(i, Policy::new));
    }

    /** Reads the rules only when recipe generation is on in the config; null otherwise. */
    public static BrewingRules loadIfEnabled(ResourceManager manager) {
        return BrewingConfig.enabled() ? load(manager) : null;
    }

    /**
     * Reads the effect aspect files and the rules file. A broken effect or rules file falls back to the same file in the
     * next pack below it, down to the one in this mod. Returns null when no rules file can be read, so no recipes are
     * made from brewing and the reload itself goes on.
     */
    public static BrewingRules load(ResourceManager manager) {
        var effects = new HashMap<String, List<String>>();
        var aspects = ASPECT.listOf();
        for (var entry : EFFECT_FILES.listMatchingResourceStacks(manager).entrySet()) {
            var key = EFFECT_FILES.fileToId(entry.getKey());
            var files = new ArrayList<>(entry.getValue());
            Collections.reverse(files);
            for (var resource : files) {
                try {
                    effects.put(key.toString(), read(aspects, resource, entry.getKey().toString()));
                    break;
                } catch (IllegalStateException bad) {
                    LOG.error("Thaumaturgic Brewing: skipped effect aspect file {} from {}", entry.getKey(), resource.sourcePackId(), bad);
                }
            }
        }
        var file = ThaumaturgicBrewing.RULES_FILE;
        var stack = new ArrayList<>(manager.getResourceStack(file));
        Collections.reverse(stack);
        for (var resource : stack) {
            try {
                return new BrewingRules(Map.copyOf(effects), read(Policy.CODEC, resource, file.toString()));
            } catch (IllegalStateException bad) {
                LOG.error("Thaumaturgic Brewing: skipped brewing rules from {}", resource.sourcePackId(), bad);
            }
        }
        LOG.error("Thaumaturgic Brewing: no readable {}, no potion recipes are made from brewing", file);
        return null;
    }

    private static <T> T read(Codec<T> codec, Resource resource, String path) {
        try (var reader = resource.openAsReader()) {
            return codec.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader)).getOrThrow();
        } catch (IOException | RuntimeException ex) {
            throw new IllegalStateException("Invalid brewing rule " + path + " in " + resource.sourcePackId(), ex);
        }
    }
}
