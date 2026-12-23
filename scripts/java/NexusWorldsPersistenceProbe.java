package dev.govnoshevanie2;

import com.google.gson.*;
import dev.govnoshevanie2.probe.NexusRuntimeProbeAccess;
import dev.govnoshevanie2.probe.NexusWorldsPersistenceAccess;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Uses the real manager writer/automatic startup reader in two different native JVMs. */
public final class NexusWorldsPersistenceProbe implements ModInitializer {
    private static final long FIRST = 88601;
    private final List<String> checks = new ArrayList<>();
    private boolean done;
    private int age;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (done || ++age < 30) return;
            done = true;
            String phase = System.getProperty("gv2.worldsPersistencePhase");
            String error = "";
            try {
                var work = Path.of(System.getProperty("gv2.worldsPersistenceWork"));
                if (phase.equals("prepare")) prepare(server, work.resolve("expected.json"));
                else if (phase.equals("verify")) verify(server, work.resolve("expected.json"));
                else throw new IllegalArgumentException("Unknown phase " + phase);
            } catch (Throwable failure) { failure.printStackTrace(); error = failure.toString(); }
            try {
                var report = Path.of(System.getProperty("gv2.worldsPersistenceReport"));
                var tmp = report.resolveSibling(report.getFileName() + ".tmp");
                Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(Map.of(
                        "status", error.isEmpty() ? "PASS" : "FAIL", "phase", phase,
                        "process_id", ProcessHandle.current().pid(), "checks", checks, "error", error)));
                Files.move(tmp, report, StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception failure) { throw new RuntimeException(failure); }
        });
    }

    @SuppressWarnings("unchecked")
    private void prepare(MinecraftServer server, Path expectedFile) throws Exception {
        var manager = manager(server);
        var access = (NexusRuntimeProbeAccess) (Object) manager;
        var persistence = (NexusWorldsPersistenceAccess) (Object) manager;
        require(access.nexus$worlds().isEmpty() && access.nexus$registryOnly().isEmpty(), "isolated manager initially empty");
        var expected = new JsonObject();
        var preparedDefinitions = new JsonObject();
        var records = new JsonArray();
        var routes = (Map<NexusWorlds.Endpoint, Long>) (Map<?, ?>) access.nexus$routes();
        for (int i = 0; i < 2; i++) {
            long seed = 0;
            while (seed < 4096 && NexusAtlasRules.overworldFork(seed) != (i == 1)) seed++;
            require(seed < 4096, "bounded fork seed " + i);
            var generated = NexusProfile.create(FIRST + i, seed, FIRST, i);
            var profile = new NexusProfile(generated.id(), seed, FIRST, i, -64, 384, 64,
                    generated.geometry(), generated.terrain(), 2, 48, 12, generated.strongholdSalt(), 1, 64, 5, 6000, 1, false, 2);
            var compiled = NexusCompiler.compile(server, profile, null);
            if (i == 0) {
                var clock = compiled.definitions().asList().stream().map(JsonElement::getAsJsonObject)
                        .filter(j -> j.get("registry").getAsString().equals(Registries.WORLD_CLOCK.identifier().toString())).findFirst().orElseThrow();
                // Native clock codecs ignore this unknown metadata. The definition
                // JSON itself is persisted verbatim, exercising UTF8/escape streaming.
                clock.getAsJsonObject("value").addProperty("persistence_fixture_payload", "Нексус§⚙\n\\\"".repeat(262144));
            }
            var home = new NexusWorlds.Endpoint(i == 0 ? Level.OVERWORLD : access.nexus$worlds().get(FIRST).profile.dimension(),
                    new BlockPos(1000000 + i * 31, 80 + i, -2000000 - i * 43));
            var world = new NexusWorlds.World(profile, compiled.definitions(), home);
            world.arrival = true;
            world.clockServerTick = 9000 + i;
            world.landing = new BlockPos(19 + i, 75 + i, -33 - i);
            access.nexus$worlds().put(profile.id(), world);
            routes.put(home, profile.id());
            var record = new JsonObject();
            record.add("profile", profile.json()); record.add("home", home.json());
            record.addProperty("definitions_sha256", digest(compiled.definitions()));
            preparedDefinitions.add(Long.toString(profile.id()), compiled.definitions().deepCopy());
            record.addProperty("definition_count", compiled.definitions().size());
            record.add("pool", NexusSpawnPools.saved(compiled.definitions()).json());
            record.addProperty("landing", world.landing.asLong()); record.addProperty("clock_server_tick", world.clockServerTick);
            record.add("native_ids", nativeIds(server, compiled.definitions())); records.add(record);
        }
        persistence.nexus$nextId(FIRST + 2);
        persistence.nexus$save();
        var file = chains(server);
        require(Files.size(file) > 4L * 1024 * 1024, "production streaming writer produced multi-MiB chains.json");
        require(!Files.exists(file.resolveSibling("chains.json.tmp")), "production temporary file moved after writer closes");
        try (var reader = Files.newBufferedReader(file)) {
            var saved = JsonParser.parseReader(reader).getAsJsonObject();
            require(saved.getAsJsonArray("worlds").size() == 2 && saved.getAsJsonArray("routes").size() == 2,
                    "actual manager save contains both worlds and route records");
            expected.add("routes", saved.get("routes").deepCopy());
        }
        expected.add("profiles", records); expected.addProperty("next_id", FIRST + 2);
        expected.addProperty("chains_bytes", Files.size(file));
        try (var writer = Files.newBufferedWriter(expectedFile)) { new GsonBuilder().setPrettyPrinting().create().toJson(expected, writer); }
        try (var writer = new java.io.BufferedWriter(new java.io.OutputStreamWriter(new java.util.zip.GZIPOutputStream(
                Files.newOutputStream(expectedFile.resolveSibling("prepared-definitions.json.gz"))), StandardCharsets.UTF_8))) {
            new Gson().toJson(preparedDefinitions, writer);
        }
        unopened(server, manager);
    }

    @SuppressWarnings("unchecked")
    private void verify(MinecraftServer server, Path expectedFile) throws Exception {
        // Intentionally no NexusCompiler call: SERVER_STARTED manager.read has
        // already loaded chains.json and compiled every saved profile once.
        JsonObject expected;
        try (var reader = Files.newBufferedReader(expectedFile)) { expected = JsonParser.parseReader(reader).getAsJsonObject(); }
        JsonObject preparedDefinitions;
        try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(new java.util.zip.GZIPInputStream(
                Files.newInputStream(expectedFile.resolveSibling("prepared-definitions.json.gz"))), StandardCharsets.UTF_8))) {
            preparedDefinitions = JsonParser.parseReader(reader).getAsJsonObject();
        }
        var manager = manager(server);
        var access = (NexusRuntimeProbeAccess) (Object) manager;
        require(access.nexus$worlds().size() == 2 && access.nexus$registryOnly().isEmpty(), "fresh JVM manager automatically restored exactly two active records");
        require(((NexusWorldsPersistenceAccess) (Object) manager).nexus$nextId() == expected.get("next_id").getAsLong(), "next profile ID restored");
        var routes = (Map<NexusWorlds.Endpoint, Long>) (Map<?, ?>) access.nexus$routes();
        require(routes.size() == 2, "both routes automatically restored");
        for (var item : expected.getAsJsonArray("profiles")) {
            var record = item.getAsJsonObject(); var profile = NexusProfile.read(record.getAsJsonObject("profile"));
            var actual = access.nexus$worlds().get(profile.id());
            require(actual != null && actual.profile.json().equals(record.get("profile")), "exact profile restored " + profile.id());
            require(actual.home.json().equals(record.get("home")) && actual.arrival
                            && actual.landing.asLong() == record.get("landing").getAsLong()
                            && actual.clockServerTick == record.get("clock_server_tick").getAsLong(),
                    "home arrival landing clock metadata restored " + profile.id());
            var prepared = preparedDefinitions.get(Long.toString(profile.id()));
            require(digest(actual.definitions).equals(record.get("definitions_sha256").getAsString())
                            && actual.definitions.size() == record.get("definition_count").getAsInt(),
                    "complete definitions including UTF8 escape payload restored exactly " + profile.id()
                            + "; structural_equal=" + prepared.equals(actual.definitions)
                            + "; first_difference=" + firstDifference(prepared, actual.definitions, "$"));
            require(record.get("pool").equals(NexusSpawnPools.saved(actual.definitions).json())
                            && record.get("pool").equals(NexusSpawnPools.get(server, actual.profile).json()),
                    "persisted and installed entry seeds biome ticket pools identical " + profile.id());
            require(record.get("native_ids").equals(nativeIds(server, actual.definitions)), "every native registry ID automatically installed " + profile.id());
            require(Objects.equals(routes.get(actual.home), profile.id()), "exact source endpoint route restored " + profile.id());
        }
        unopened(server, manager);
        // Exercise the writer again after the automatic reader, without opening
        // levels or recompiling profiles in the helper.
        ((NexusWorldsPersistenceAccess) (Object) manager).nexus$save();
        try (var reader = Files.newBufferedReader(chains(server))) {
            var saved = JsonParser.parseReader(reader).getAsJsonObject();
            require(saved.get("routes").equals(expected.get("routes")), "read-save preserves exact ordered route JSON");
        }
    }

    private JsonArray nativeIds(MinecraftServer server, JsonArray definitions) {
        var ids = new JsonArray();
        for (var e : definitions) {
            var j = e.getAsJsonObject();
            String key = j.get("registry").getAsString();
            if (!key.startsWith("minecraft:")) continue;
            var id = net.minecraft.resources.Identifier.parse(j.get("id").getAsString());
            var registry = server.registryAccess().registries().filter(r -> r.key().identifier().toString().equals(key)).findFirst().orElseThrow();
            require(registry.value().containsKey(id), "native registry entry bound " + id);
            ids.add(key + " " + id);
        }
        return ids;
    }
    private void unopened(MinecraftServer server, NexusWorlds manager) {
        var access = (NexusRuntimeProbeAccess) (Object) manager;
        require(((NexusWorldsPersistenceAccess) (Object) manager).nexus$loaded().isEmpty()
                        && access.nexus$worlds().values().stream().allMatch(w -> w.level == null)
                        && java.util.stream.StreamSupport.stream(server.getAllLevels().spliterator(), false).noneMatch(l -> NexusProfile.isNexus(l.dimension())),
                "persistence did not open Nexus levels or generate their chunks");
    }
    private static NexusWorlds manager(MinecraftServer server) { return Objects.requireNonNull(NexusRuntimeProbeAccess.nexus$servers().get(server)); }
    private static Path chains(MinecraftServer server) { return server.getWorldPath(LevelResource.ROOT).resolve("gv2_nexus/chains.json"); }
    private static String digest(JsonElement value) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(new Gson().toJson(value).getBytes(StandardCharsets.UTF_8))); }
    private static String firstDifference(JsonElement before, JsonElement after, String path) {
        if (before == null || after == null) return before == after ? "none" : path + ": missing field";
        if (before.isJsonObject() && after.isJsonObject()) {
            var left = before.getAsJsonObject(); var right = after.getAsJsonObject();
            var keys = new TreeSet<>(left.keySet()); keys.addAll(right.keySet());
            for (var key : keys) {
                String found = firstDifference(left.get(key), right.get(key), path + "." + key);
                if (!found.equals("none")) return found;
            }
            if (!new ArrayList<>(left.keySet()).equals(new ArrayList<>(right.keySet()))) return path + ": object key order";
            return "none";
        }
        if (before.isJsonArray() && after.isJsonArray()) {
            var left = before.getAsJsonArray(); var right = after.getAsJsonArray();
            if (left.size() != right.size()) return path + ": array size " + left.size() + " -> " + right.size();
            for (int i = 0; i < left.size(); i++) {
                String found = firstDifference(left.get(i), right.get(i), path + "[" + i + "]");
                if (!found.equals("none")) return found;
            }
            return "none";
        }
        if (!before.toString().equals(after.toString())) {
            String left = before.toString(), right = after.toString();
            return path + ": " + left.substring(0, Math.min(140, left.length())) + " -> " + right.substring(0, Math.min(140, right.length()));
        }
        return "none";
    }
    private void require(boolean good, String message) { if (!good) throw new AssertionError(message); checks.add(message); }
}
