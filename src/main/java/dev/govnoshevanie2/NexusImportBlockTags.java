package dev.govnoshevanie2;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Expands source block tags into resolved block IDs without changing shared native tag data. */
public final class NexusImportBlockTags {
    private static final int MAX_DEPTH = 128;
    private static final int MAX_EXPANDED_TARGETS_OR_RULES = 4096;
    private static final Set<String> BLOCK_HOLDER_FIELDS = Set.of(
            "blocks", "replaceable", "allowed_blocks", "valid_blocks", "can_place_on");

    private NexusImportBlockTags() {}

    /**
     * Returns a copy of {@code value} with known source block tags expanded to native block IDs.
     * The supplied map must already contain fully resolved block IDs, including any desired
     * vanilla aliases. Unknown/native tags are left intact for the native codec to handle.
     */
    public static JsonElement expand(JsonElement value, Map<String, List<String>> resolvedBlockTags) {
        if (value == null) throw new IllegalArgumentException("Block tag expansion received null JSON");
        if (resolvedBlockTags == null) throw new IllegalArgumentException("Resolved block tag map is null");
        return expandNode(value, null, false, 0, new ExpansionBudget(), new TagLookup(resolvedBlockTags));
    }

    private static JsonElement expandNode(JsonElement value, String parentField, boolean processorRule,
                                          int depth, ExpansionBudget budget, TagLookup tags) {
        if (depth > MAX_DEPTH) throw new IllegalArgumentException("Block tag expansion exceeded depth " + MAX_DEPTH);
        if (value == null || value.isJsonNull()) return value == null ? com.google.gson.JsonNull.INSTANCE : value.deepCopy();
        if (value.isJsonPrimitive()) {
            if (value.getAsJsonPrimitive().isString() && isBlockHolderField(parentField)) {
                String primitive = value.getAsString();
                if (primitive.startsWith("#")) {
                    List<String> blocks = tags.resolve(primitive.substring(1));
                    if (blocks != null) {
                        if (blocks.isEmpty()) throw emptyTag(primitive.substring(1));
                        budget.add(blocks.size());
                        JsonArray expanded = new JsonArray();
                        blocks.forEach(expanded::add);
                        return expanded;
                    }
                }
            }
            return value.deepCopy();
        }
        if (value.isJsonArray()) {
            JsonArray result = new JsonArray();
            String childField = "targets".equals(parentField) || "rules".equals(parentField)
                    || isBlockHolderField(parentField) ? parentField : null;
            for (JsonElement child : value.getAsJsonArray()) {
                if ("targets".equals(childField) && isOreTargetWithTagMatch(child)) {
                    appendExpandedOreTargets(result, child, depth + 1, budget, tags);
                } else if ("rules".equals(childField) && isProcessorRuleWithTagMatch(child)) {
                    appendExpandedProcessorRules(result, child, depth + 1, budget, tags);
                } else {
                    JsonElement expanded=expandNode(child, childField == null ? null : childField,
                            "rules".equals(childField), depth + 1, budget, tags);
                    if(isBlockHolderField(childField)&&child.isJsonPrimitive()
                            &&child.getAsJsonPrimitive().isString()&&child.getAsString().startsWith("#")&&expanded.isJsonArray())
                        for(JsonElement block:expanded.getAsJsonArray())result.add(block);
                    else result.add(expanded);
                }
            }
            return result;
        }

        JsonObject source = value.getAsJsonObject();
        if (isTagMatchRuleTest(source)) {
            String tagId = tagId(source.get("tag"));
            if (tagId != null && tags.resolve(tagId) != null) {
                throw new IllegalArgumentException("Resolved block tag_match RuleTest appeared outside an ore target or processor rule: #" + tagId);
            }
        }
        if (isMatchingBlockTagFeature(source)) {
            String tagId = tagId(source.get("tag"));
            List<String> blocks = tagId == null ? null : tags.resolve(tagId);
            if (blocks != null) {
                if (blocks.isEmpty()) throw emptyTag(tagId);
                budget.add(blocks.size());
                JsonObject result = new JsonObject();
                for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
                    if (entry.getKey().equals("tag")) continue;
                    if (entry.getKey().equals("type")) result.addProperty("type", "minecraft:matching_blocks");
                    else result.add(entry.getKey(), expandNode(entry.getValue(), entry.getKey(), false,
                            depth + 1, budget, tags));
                }
                result.add("blocks", blockArray(blocks));
                return result;
            }
        }

        JsonObject result = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
            String key = entry.getKey();
            JsonElement child = entry.getValue();
            if (processorRule && key.equals("input_predicate") && child.isJsonObject() && isTagMatchRuleTest(child.getAsJsonObject())) {
                String tagId = tagId(child.getAsJsonObject().get("tag"));
                List<String> blocks = tagId == null ? null : tags.resolve(tagId);
                if (blocks != null) {
                    if (blocks.isEmpty()) throw emptyTag(tagId);
                    // This direct call is only used for a single rule in a non-list wrapper.
                    // Rule arrays are expanded by appendExpandedProcessorRules above.
                    throw new IllegalArgumentException("Resolved processor tag_match must be inside a rules array");
                }
            }
            result.add(key, expandNode(child, key, "rules".equals(key), depth + 1, budget, tags));
        }
        return result;
    }

    private static void appendExpandedOreTargets(JsonArray output, JsonElement element, int depth,
                                                  ExpansionBudget budget, TagLookup tags) {
        JsonObject target = element.getAsJsonObject();
        JsonObject predicate = target.getAsJsonObject("target");
        String tagId = tagId(predicate.get("tag"));
        List<String> blocks = tagId == null ? null : tags.resolve(tagId);
        if (blocks == null) {
            output.add(expandNode(element, null, false, depth, budget, tags));
            return;
        }
        if (blocks.isEmpty()) throw emptyTag(tagId);
        budget.add(blocks.size());
        for (String block : blocks) {
            JsonObject expandedTarget = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : target.entrySet()) {
                if (entry.getKey().equals("target")) expandedTarget.add("target", blockMatch(predicate, block));
                else expandedTarget.add(entry.getKey(), expandNode(entry.getValue(), entry.getKey(), false,
                        depth + 1, budget, tags));
            }
            output.add(expandedTarget);
        }
    }

    private static void appendExpandedProcessorRules(JsonArray output, JsonElement element, int depth,
                                                       ExpansionBudget budget, TagLookup tags) {
        JsonObject rule = element.getAsJsonObject();
        JsonObject predicate = rule.getAsJsonObject("input_predicate");
        String tagId = tagId(predicate.get("tag"));
        List<String> blocks = tagId == null ? null : tags.resolve(tagId);
        if (blocks == null) {
            output.add(expandNode(element, null, false, depth, budget, tags));
            return;
        }
        if (blocks.isEmpty()) throw emptyTag(tagId);
        budget.add(blocks.size());
        for (String block : blocks) {
            JsonObject expandedRule = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : rule.entrySet()) {
                if (entry.getKey().equals("input_predicate")) expandedRule.add("input_predicate", blockMatch(predicate, block));
                else expandedRule.add(entry.getKey(), expandNode(entry.getValue(), entry.getKey(), false,
                        depth + 1, budget, tags));
            }
            output.add(expandedRule);
        }
    }

    private static boolean isOreTargetWithTagMatch(JsonElement element) {
        if (element == null || !element.isJsonObject()) return false;
        JsonElement target = element.getAsJsonObject().get("target");
        return target != null && target.isJsonObject() && isTagMatchRuleTest(target.getAsJsonObject());
    }

    private static boolean isProcessorRuleWithTagMatch(JsonElement element) {
        if (element == null || !element.isJsonObject()) return false;
        JsonElement input = element.getAsJsonObject().get("input_predicate");
        return input != null && input.isJsonObject() && isTagMatchRuleTest(input.getAsJsonObject());
    }

    private static boolean isTagMatchRuleTest(JsonObject object) {
        JsonElement type = object.get("predicate_type");
        return type != null && type.isJsonPrimitive()
                && (type.getAsString().equals("minecraft:tag_match") || type.getAsString().equals("tag_match"));
    }

    private static boolean isMatchingBlockTagFeature(JsonObject object) {
        JsonElement type = object.get("type");
        return type != null && type.isJsonPrimitive()
                && (type.getAsString().equals("minecraft:matching_block_tag")
                || type.getAsString().equals("matching_block_tag"));
    }

    private static boolean isBlockHolderField(String field) {
        return field != null && BLOCK_HOLDER_FIELDS.contains(field);
    }

    private static String tagId(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return null;
        String tag = value.getAsString();
        return tag.startsWith("#") ? tag.substring(1) : tag;
    }

    private static JsonObject blockMatch(JsonObject source, String block) {
        JsonObject result = new JsonObject();
        result.addProperty("predicate_type", "minecraft:block_match");
        for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
            if (entry.getKey().equals("predicate_type") || entry.getKey().equals("tag")) continue;
            result.add(entry.getKey(), entry.getValue().deepCopy());
        }
        result.addProperty("block", block);
        return result;
    }

    private static JsonArray blockArray(List<String> blocks) {
        JsonArray result = new JsonArray();
        blocks.forEach(result::add);
        return result;
    }

    private static IllegalArgumentException emptyTag(String tagId) {
        return new IllegalArgumentException("Resolved block tag is empty: #" + tagId);
    }

    private static final class TagLookup {
        private final Map<String, List<String>> tags;

        private TagLookup(Map<String, List<String>> tags) {
            this.tags = tags;
        }

        private List<String> resolve(String rawId) {
            String id = rawId.startsWith("#") ? rawId.substring(1) : rawId;
            List<String> blocks = tags.get(id);
            if (blocks == null) blocks = tags.get('#' + id);
            if (blocks == null) return null;
            LinkedHashSet<String> unique = new LinkedHashSet<>();
            for (String block : blocks) {
                if (block == null || block.isBlank()) throw new IllegalArgumentException("Resolved block tag contains an empty block ID: #" + id);
                unique.add(block.startsWith("#") ? block.substring(1) : block);
            }
            return List.copyOf(unique);
        }
    }

    private static final class ExpansionBudget {
        private int expanded;

        private void add(int amount) {
            if (amount < 0 || (long) expanded + amount > MAX_EXPANDED_TARGETS_OR_RULES) {
                throw new IllegalArgumentException("Block tag expansion exceeds " + MAX_EXPANDED_TARGETS_OR_RULES + " targets/rules");
            }
            expanded += amount;
        }
    }
}
