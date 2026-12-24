package dev.govnoshevanie2;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.util.valueproviders.IntProviders;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.CopyPropertiesProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.DualNoiseProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.NoiseProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.NoiseThresholdProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.RandomBlockProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.RandomizedIntStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.RotatedBlockProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.RuleBasedStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider;
import net.minecraft.world.level.levelgen.feature.stateproviders.WeightedStateProvider;
import net.minecraft.util.random.Weighted;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Guards native state providers after a source material remap, without sampling generation RNG. */
public final class NexusImportProviderChecks {
    private static final int MAX_DEPTH = 128;
    private static final int MAX_POSSIBLE_STATES = 4096;
    private static final int MAX_INT_RANGE = 4096;
    private static final Set<String> NESTED_PROVIDER_FIELDS = Set.of(
            "source", "state", "fallback", "then", "provider", "state_provider",
            "trunk_provider", "foliage_provider", "below_trunk_provider", "underwater_block_provider");

    private NexusImportProviderChecks() {}

    /** Validates every recognized native state provider in an already-normalized feature JSON. */
    public static void validate(JsonElement normalizedFeature, HolderLookup.Provider access) {
        if (normalizedFeature == null) throw new IllegalArgumentException("Provider check received null feature JSON");
        if (access == null) throw new IllegalArgumentException("Provider check received null registry access");
        DynamicOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, access);
        scan(normalizedFeature, ops, 0, false);
    }

    private static void scan(JsonElement element, DynamicOps<JsonElement> ops, int depth, boolean providerContext) {
        checkDepth(depth);
        if (element == null || element.isJsonNull() || element.isJsonPrimitive()) return;
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) scan(child, ops, depth + 1, providerContext);
            return;
        }
        JsonObject object = element.getAsJsonObject();
        String type = string(object.get("type"));
        if (type != null && isNativeProviderType(type)) {
            BlockStateProvider provider = decodeProvider(element, ops, type);
            if (provider instanceof RandomizedIntStateProvider) validateRandomizedInt(object, provider, ops, depth);
            else if (provider instanceof RotatedBlockProvider rotated) validateRotated(object, rotated, ops, depth);
            else if (provider instanceof CopyPropertiesProvider) {
                throw unsupported("copy_properties cannot be proven safe for a remapped feature's runtime destination state");
            }
        } else if (type != null && providerContext) {
            throw unsupported("unknown provider type '" + type + "' in a native state-provider field");
        }
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            boolean nestedProvider = providerContext && NESTED_PROVIDER_FIELDS.contains(entry.getKey())
                    || entry.getKey().endsWith("_provider")
                    || entry.getKey().equals("then") || entry.getKey().equals("provider");
            // IntProvider definitions are not BlockStateProviders and are parsed separately.
            if (entry.getKey().equals("values")) nestedProvider = false;
            scan(entry.getValue(), ops, depth + 1, nestedProvider);
        }
    }

    private static void validateRandomizedInt(JsonObject json, BlockStateProvider decoded,
                                               DynamicOps<JsonElement> ops, int depth) {
        if (!(decoded instanceof RandomizedIntStateProvider)) throw unsupported("randomized_int provider decoded to an unexpected type");
        JsonElement sourceJson = json.get("source");
        String propertyName = string(json.get("property"));
        JsonElement valuesJson = json.get("values");
        if (sourceJson == null || propertyName == null || valuesJson == null) {
            throw unsupported("randomized_int provider is missing source, property, or values");
        }
        List<BlockState> sourceStates = possibleStates(sourceJson, ops, depth + 1);
        IntProvider values = decodeIntProvider(valuesJson, ops);
        int minimum = values.minInclusive();
        int maximum = values.maxInclusive();
        if (minimum > maximum) throw unsupported("randomized_int provider has an inverted value range");
        if ((long) maximum - minimum + 1L > MAX_INT_RANGE) {
            throw unsupported("randomized_int range exceeds the finite validation limit");
        }

        for (BlockState state : sourceStates) {
            Property<?> found = property(state, propertyName);
            if (!(found instanceof IntegerProperty integerProperty)) {
                throw unsupported("randomized_int source state " + state + " has no integer property '" + propertyName + "'");
            }
            List<Integer> allowed = integerProperty.getPossibleValues();
            if (allowed.isEmpty() || !allowed.contains(minimum) || !allowed.contains(maximum)) {
                throw unsupported("randomized_int range " + minimum + ".." + maximum
                        + " does not fit property '" + propertyName + "' on " + state);
            }
            for (long sampled = minimum; sampled <= (long) maximum; sampled++) {
                int value = (int) sampled;
                if (!allowed.contains(value)) {
                    throw unsupported("randomized_int value " + value + " is not allowed by property '"
                            + propertyName + "' on " + state);
                }
            }
        }
    }

    private static void validateRotated(JsonObject json, RotatedBlockProvider decoded,
                                        DynamicOps<JsonElement> ops, int depth) {
        JsonElement sourceJson = json.get("state");
        if (sourceJson == null) throw unsupported("rotated provider is missing its state provider");
        List<BlockState> sourceStates = possibleStates(sourceJson, ops, depth + 1);
        List<Direction> directions = decoded.direction().map(List::of).orElseGet(() -> List.of(Direction.values()));
        for (BlockState source : sourceStates) {
            boolean canRotate = source.hasProperty(BlockStateProperties.AXIS)
                    || source.hasProperty(BlockStateProperties.FACING)
                    || source.hasProperty(BlockStateProperties.HORIZONTAL_FACING);
            if (!canRotate) {
                throw unsupported("rotated provider source state " + source
                        + " has no native axis, facing, or horizontal_facing property");
            }
            for (Direction direction : directions) {
                BlockState result = source.trySetValue(BlockStateProperties.AXIS, direction.getAxis());
                result = result.trySetValue(BlockStateProperties.FACING, direction);
                if (direction.getAxis().isHorizontal()) {
                    result = result.trySetValue(BlockStateProperties.HORIZONTAL_FACING, direction);
                }
                if (result == null) throw unsupported("rotated provider produced a null state");
            }
        }
    }

    private static List<BlockState> possibleStates(JsonElement providerJson, DynamicOps<JsonElement> ops, int depth) {
        checkDepth(depth);
        if (providerJson == null || providerJson.isJsonNull()) throw unsupported("provider has no source state definition");
        if (providerJson.isJsonArray()) throw unsupported("provider source is an ambiguous array outside a native provider codec");

        if (!providerJson.isJsonObject() || string(providerJson.getAsJsonObject().get("type")) == null) {
            BlockState state = decodeState(providerJson, ops);
            return List.of(state);
        }

        String type = string(providerJson.getAsJsonObject().get("type"));
        BlockStateProvider provider = decodeProvider(providerJson, ops, type);
        if (provider instanceof SimpleStateProvider simple) return List.of(simple.state());
        if (provider instanceof WeightedStateProvider weighted) {
            ArrayList<BlockState> states = new ArrayList<>();
            for (Weighted<BlockState> entry : weighted.weightedList().unwrap()) states.add(entry.value());
            return uniqueStates(states, type);
        }
        if (provider instanceof RandomBlockProvider randomBlock) {
            return uniqueStates(randomBlock.blocks().stream().map(holder -> holder.value().defaultBlockState()).toList(), type);
        }
        if (provider instanceof RotatedBlockProvider rotated) {
            JsonElement source = providerJson.getAsJsonObject().get("state");
            if (source == null) throw unsupported("rotated source is absent");
            List<BlockState> states = possibleStates(source, ops, depth + 1);
            List<Direction> directions = rotated.direction().map(List::of).orElseGet(() -> List.of(Direction.values()));
            ArrayList<BlockState> result = new ArrayList<>();
            for (BlockState state : states) for (Direction direction : directions) {
                BlockState transformed = state.trySetValue(BlockStateProperties.AXIS, direction.getAxis());
                transformed = transformed.trySetValue(BlockStateProperties.FACING, direction);
                if (direction.getAxis().isHorizontal()) {
                    transformed = transformed.trySetValue(BlockStateProperties.HORIZONTAL_FACING, direction);
                }
                result.add(transformed);
                checkStateLimit(result.size(), type);
            }
            return uniqueStates(result, type);
        }
        if (provider instanceof RandomizedIntStateProvider) {
            JsonObject json = providerJson.getAsJsonObject();
            String propertyName = string(json.get("property"));
            JsonElement source = json.get("source");
            JsonElement valuesJson = json.get("values");
            if (propertyName == null || source == null || valuesJson == null) throw unsupported("randomized_int source is incomplete");
            List<BlockState> sourceStates = possibleStates(source, ops, depth + 1);
            IntProvider values = decodeIntProvider(valuesJson, ops);
            int minimum = values.minInclusive();
            int maximum = values.maxInclusive();
            if (minimum > maximum || (long) maximum - minimum + 1L > MAX_INT_RANGE) {
                throw unsupported("randomized_int range cannot be finitely enumerated");
            }
            ArrayList<BlockState> result = new ArrayList<>();
            for (BlockState state : sourceStates) {
                Property<?> raw = property(state, propertyName);
                if (!(raw instanceof IntegerProperty integerProperty)) {
                    throw unsupported("randomized_int source state " + state + " has no integer property '" + propertyName + "'");
                }
                List<Integer> allowed = integerProperty.getPossibleValues();
                if (!allowed.contains(minimum) || !allowed.contains(maximum)) {
                    throw unsupported("randomized_int range does not fit property '" + propertyName + "' on " + state);
                }
                for (long sampled = minimum; sampled <= (long) maximum; sampled++) {
                    int value = (int) sampled;
                    if (!allowed.contains(value)) {
                        throw unsupported("randomized_int value " + value + " is not allowed by property '"
                                + propertyName + "' on " + state);
                    }
                    result.add(setIntegerValue(state, integerProperty, value));
                    checkStateLimit(result.size(), type);
                }
            }
            return uniqueStates(result, type);
        }
        if (provider instanceof NoiseProvider || provider instanceof DualNoiseProvider) {
            return decodeStateList(providerJson.getAsJsonObject().get("states"), ops, "states", type);
        }
        if (provider instanceof NoiseThresholdProvider) {
            JsonObject json = providerJson.getAsJsonObject();
            ArrayList<BlockState> states = new ArrayList<>();
            states.add(decodeState(required(json, "default_state", type), ops));
            states.addAll(decodeStateList(required(json, "low_states", type), ops, "low_states", type));
            states.addAll(decodeStateList(required(json, "high_states", type), ops, "high_states", type));
            return uniqueStates(states, type);
        }
        if (provider instanceof RuleBasedStateProvider rules) {
            ArrayList<BlockState> states = new ArrayList<>();
            if (rules.fallback() != null) states.addAll(possibleStatesFromDecoded(rules.fallback().value(), ops, depth + 1));
            for (RuleBasedStateProvider.Rule rule : rules.rules()) {
                states.addAll(possibleStatesFromDecoded(rule.then().value(), ops, depth + 1));
                checkStateLimit(states.size(), type);
            }
            return uniqueStates(states, type);
        }
        if (provider instanceof CopyPropertiesProvider) {
            throw unsupported("copy_properties cannot be proven safe for remapped destination block properties");
        }
        throw unsupported("cannot enumerate native provider '" + type + "' without executing generation randomness");
    }

    private static List<BlockState> possibleStatesFromDecoded(BlockStateProvider provider,
                                                                DynamicOps<JsonElement> ops, int depth) {
        // RuleBasedStateProvider's public API exposes decoded holders, but its source JSON is
        // required to preserve nested provider data. Match by deterministic codec serialization.
        JsonElement encoded = BlockStateProvider.CODEC.encodeStart(ops, net.minecraft.core.Holder.direct(provider)).getOrThrow();
        return possibleStates(encoded, ops, depth);
    }

    private static List<BlockState> decodeStateList(JsonElement value, DynamicOps<JsonElement> ops,
                                                    String field, String providerType) {
        if (value == null || !value.isJsonArray() || value.getAsJsonArray().isEmpty()) {
            throw unsupported("provider '" + providerType + "' has no finite " + field + " states");
        }
        ArrayList<BlockState> states = new ArrayList<>();
        for (JsonElement item : value.getAsJsonArray()) {
            states.add(decodeState(item, ops));
            checkStateLimit(states.size(), providerType);
        }
        return uniqueStates(states, providerType);
    }

    private static BlockState decodeState(JsonElement stateJson, DynamicOps<JsonElement> ops) {
        try {
            return BlockState.CODEC.parse(ops, stateJson).getOrThrow();
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Cannot decode finite provider block state: " + exception.getMessage(), exception);
        }
    }

    private static BlockStateProvider decodeProvider(JsonElement providerJson, DynamicOps<JsonElement> ops, String type) {
        try {
            return BlockStateProvider.CODEC.parse(ops, providerJson).getOrThrow().value();
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Cannot decode native block state provider '" + type + "': " + exception.getMessage(), exception);
        }
    }

    private static IntProvider decodeIntProvider(JsonElement intJson, DynamicOps<JsonElement> ops) {
        try {
            return IntProviders.CODEC.parse(ops, intJson).getOrThrow();
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Cannot decode randomized_int values provider: " + exception.getMessage(), exception);
        }
    }

    private static boolean isNativeProviderType(String rawType) {
        try {
            return BuiltInRegistries.BLOCK_STATE_PROVIDER_TYPE.containsKey(Identifier.parse(rawType));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static Property<?> property(BlockState state, String name) {
        for (Property<?> property : state.getProperties()) if (property.getName().equals(name)) return property;
        return null;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState setIntegerValue(BlockState state, IntegerProperty property, int value) {
        return (BlockState) state.setValue(property, value);
    }

    private static List<BlockState> uniqueStates(List<BlockState> states, String type) {
        if (states.isEmpty()) throw unsupported("provider '" + type + "' has no possible block states");
        checkStateLimit(states.size(), type);
        return List.copyOf(new LinkedHashSet<>(states));
    }

    private static JsonElement required(JsonObject object, String field, String type) {
        JsonElement value = object.get(field);
        if (value == null) throw unsupported("provider '" + type + "' is missing " + field);
        return value;
    }

    private static String string(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : null;
    }

    private static void checkDepth(int depth) {
        if (depth > MAX_DEPTH) throw unsupported("provider JSON exceeds depth " + MAX_DEPTH);
    }

    private static void checkStateLimit(int count, String type) {
        if (count > MAX_POSSIBLE_STATES) throw unsupported("provider '" + type + "' exceeds " + MAX_POSSIBLE_STATES + " possible states");
    }

    private static IllegalArgumentException unsupported(String reason) {
        return new IllegalArgumentException("Unsupported remapped block state provider: " + reason);
    }
}
