package dev.govnoshevanie2;

import dev.govnoshevanie2.mixin.MinecraftServerRegistriesAccessor;
import dev.govnoshevanie2.mixin.NexusNamedOwnerAccess;
import dev.govnoshevanie2.mixin.NexusReferenceOwnerAccess;
import com.mojang.serialization.Lifecycle;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.HolderSet;
import net.minecraft.core.LayeredRegistryAccess;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.RegistryLayer;
import net.minecraft.server.ReloadableServerRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;

import java.util.Collections;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/** Copy-on-write registry batches for runtime-generated Nexus data. */
public final class NexusRegistries {
    private static final Map<MinecraftServer, Publication> PUBLICATIONS = new WeakHashMap<>();
    private static final Map<MinecraftServer, ReloadableServerRegistries.Holder> NATIVE_RELOADABLES = new WeakHashMap<>();
    private static final AtomicLong VERSIONS = new AtomicLong();

    private NexusRegistries() {}

    public static Batch begin(MinecraftServer server) {
        return new Batch(server);
    }

    /** Starts a batch against the current successful datapack reload, before publishing it. */
    public static Batch beginReloadRebase(MinecraftServer server) {
        return new Batch(server, true);
    }

    /** Use from a reloadableRegistries RETURN injection to expose newly-published loot. */
    public static ReloadableServerRegistries.Holder reloadableRegistries(
            MinecraftServer server, ReloadableServerRegistries.Holder original) {
        synchronized (PUBLICATIONS) {
            NATIVE_RELOADABLES.put(server, original);
            Publication publication = PUBLICATIONS.get(server);
            if (publication == null || publication.nativeHolder != original) return original;
            return new ReloadableServerRegistries.Holder(publication.access);
        }
    }

    public static long version(MinecraftServer server) {
        synchronized (PUBLICATIONS) {
            Publication publication = PUBLICATIONS.get(server);
            return publication == null ? 0L : publication.version;
        }
    }

    /** Call during server shutdown to release its published composite promptly. */
    public static void clear(MinecraftServer server) {
        synchronized (PUBLICATIONS) {
            PUBLICATIONS.remove(server);
            NATIVE_RELOADABLES.remove(server);
        }
    }

    private record Publication(RegistryAccess.Frozen access, long version,
                               ReloadableServerRegistries.Holder nativeHolder) {}

    public static final class Batch {
        private final MinecraftServer server;
        private final LayeredRegistryAccess<RegistryLayer> startingLayers;
        private final RegistryAccess.Frozen base;
        private final Map<ResourceKey<? extends Registry<?>>, Registry<?>> reloadable = new LinkedHashMap<>();
        private final Map<ResourceKey<? extends Registry<?>>, MappedRegistry<?>> edits = new LinkedHashMap<>();
        private final Map<ResourceKey<? extends Registry<?>>, Map<TagKey<?>, List<Holder<?>>>> copiedTags = new LinkedHashMap<>();
        private final Map<ResourceKey<? extends Registry<?>>, Map<TagKey<?>, List<Holder<?>>>> addedTags = new LinkedHashMap<>();
        private final java.util.Set<ResourceKey<? extends Registry<?>>> sealed = new java.util.HashSet<>();
        private boolean finished;

        public Batch(MinecraftServer server) {
            this(server, false);
        }

        private Batch(MinecraftServer server, boolean reloadRebase) {
            this.server = server;
            LayeredRegistryAccess<RegistryLayer> layers = server.registries();
            HolderLookup.Provider reloadableLookups = server.reloadableRegistries().lookup();
            if (reloadRebase) {
                var previousReloadableLayer=layers.getLayer(RegistryLayer.RELOADABLE);
                Map<ResourceKey<? extends Registry<?>>, Registry<?>> current = new LinkedHashMap<>();
                reloadableLookups.listRegistries().forEach(lookup -> {
                    // This holder combines the registries before RELOADABLE with fresh datapack
                    // registries. Only values belonging to the actual RELOADABLE layer replace it.
                    if (!contains(previousReloadableLayer, lookup.key())) return;
                    if (!(lookup instanceof Registry<?> registry)) {
                        throw new IllegalStateException("Reloadable registry lookup has no registry backing: " + lookup.key());
                    }
                    current.put(lookup.key(), registry);
                });
                RegistryAccess.Frozen freshReloadable = new ProvisionalAccess(current);
                layers = layers.replaceFrom(RegistryLayer.WORLD,
                        layers.getLayer(RegistryLayer.WORLD),
                        layers.getLayer(RegistryLayer.DIMENSIONS),
                        freshReloadable);
            }
            this.startingLayers = layers;
            this.base = layers.compositeAccess();
            Publication previousPublication;
            synchronized (PUBLICATIONS) {
                previousPublication = PUBLICATIONS.get(server);
            }
            reloadableLookups.listRegistries().forEach(lookup -> {
                if (base.lookup(lookup.key()).isPresent()
                        && !contains(startingLayers.getLayer(RegistryLayer.RELOADABLE), lookup.key())) return;
                if (!(lookup instanceof Registry<?> registry)) {
                    throw new IllegalStateException("Reloadable registry lookup has no registry backing: " + lookup.key());
                }
                reloadable.put(lookup.key(), registry);
            });
            if (reloadRebase && previousPublication != null) {
                for (Map.Entry<ResourceKey<? extends Registry<?>>, Registry<?>> entry : reloadable.entrySet()) {
                    Registry<?> previous = previousPublication.access.lookup(entry.getKey()).orElse(null);
                    if (previous != null && previous != entry.getValue() && hasNexusContent(previous)) {
                        preserveNexusEntries(entry.getKey(), entry.getValue(), previous);
                    }
                }
            }
        }

        private boolean hasNexusContent(Registry<?> registry) {
            if (registry.listElements().anyMatch(holder -> isNexusKey(holder.unwrapKey().orElseThrow()))) return true;
            return registry.getTags().anyMatch(tag -> tag.stream()
                    .anyMatch(holder -> holder.unwrapKey().map(Batch::isNexusKey).orElse(false)));
        }

        private static boolean isNexusKey(ResourceKey<?> key) {
            return key.identifier().getNamespace().equals("govnoshevanie2")
                    && key.identifier().getPath().startsWith("nexus/");
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private void preserveNexusEntries(ResourceKey<? extends Registry<?>> key, Registry<?> fresh, Registry<?> previous) {
            preserveNexusEntriesUnchecked((ResourceKey) key, (Registry) fresh, (Registry) previous);
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private <T> void preserveNexusEntriesUnchecked(ResourceKey<? extends Registry<T>> key,
                                                       Registry<T> fresh, Registry<T> previous) {
            if (key.equals(Registries.LOOT_TABLE)) return; // Re-decode these from persisted JSON after the rebase.
            MappedRegistry<T> merged = snapshot(key, fresh,
                    previous instanceof LineageRegistry<?> lineage ? lineage : null);
            edits.put(key, merged);
            previous.listElements().forEach(rawHolder -> {
                Holder.Reference<T> holder = (Holder.Reference<T>) rawHolder;
                ResourceKey<T> elementKey = holder.unwrapKey().orElseThrow();
                if (!isNexusKey(elementKey)) return;
                if (merged.get(elementKey).isPresent()) return; // A refreshed native value wins a collision.
                RegistrationInfo info = previous.registrationInfo(elementKey).orElse(RegistrationInfo.BUILT_IN);
                merged.register(elementKey, holder.value(), info);
            });
            previous.getTags().forEach(tag -> {
                List<Holder<T>> additions = new ArrayList<>();
                tag.stream().forEach(holder -> {
                    ResourceKey<T> elementKey = holder.unwrapKey().orElse(null);
                    if (elementKey == null || !isNexusKey(elementKey)) return;
                    merged.get(elementKey).ifPresent(additions::add);
                });
                if (!additions.isEmpty()) addTag(key, tag.key(), additions.stream().distinct().toList());
            });
        }

        public <T> Registry<T> original(ResourceKey<? extends Registry<T>> key) {
            Optional<Registry<T>> existing = base.lookup(key);
            if (existing.isPresent()) return existing.get();
            @SuppressWarnings("unchecked") Registry<T> reloadableRegistry = (Registry<T>) reloadable.get(key);
            if (reloadableRegistry != null) return reloadableRegistry;
            throw new IllegalStateException("Missing registry: " + key.identifier());
        }

        @SuppressWarnings("unchecked")
        public <T> MappedRegistry<T> edit(ResourceKey<? extends Registry<T>> key) {
            ensureOpen();
            return (MappedRegistry<T>) edits.computeIfAbsent(key, ignored -> snapshot(key, original(key)));
        }

        /** Add or replace one tag's membership in the provisional registry. */
        public <T> void addTag(ResourceKey<? extends Registry<T>> registryKey,
                               TagKey<T> tag, List<? extends Holder<T>> members) {
            ensureOpen();
            if (sealed.contains(registryKey)) {
                throw new IllegalStateException("Registry tags are already sealed: " + registryKey.identifier());
            }
            edit(registryKey);
            Map<TagKey<?>, List<Holder<?>>> registryTags = addedTags.computeIfAbsent(registryKey, ignored -> new LinkedHashMap<>());
            @SuppressWarnings("unchecked") List<Holder<T>> previous = (List<Holder<T>>) (List<?>) registryTags.getOrDefault(tag, List.of());
            List<Holder<T>> combined = new ArrayList<>(previous);
            for (Holder<T> member : members) if (!combined.contains(member)) combined.add(member);
            registryTags.put(tag, List.copyOf(combined));
        }

        /** Freezes one provisional registry and binds its copied and added tags before dependent decoding. */
        public void seal(ResourceKey<? extends Registry<?>> registryKey) {
            ensureOpen();
            if (!sealed.add(registryKey)) return;
            MappedRegistry<?> registry = edits.get(registryKey);
            if (registry == null) {
                sealed.remove(registryKey);
                return; // An untouched native registry is already frozen and its tags are bound.
            }
            registry.freeze();
            bindTags(registryKey, registry);
        }

        public RegistryOps<com.google.gson.JsonElement> ops() {
            ensureOpen();
            return RegistryOps.create(JsonOps.INSTANCE, provisionalAccess());
        }

        public RegistryAccess.Frozen provisionalAccess() {
            ensureOpen();
            Map<ResourceKey<? extends Registry<?>>, Registry<?>> registries = new LinkedHashMap<>();
            base.registries().forEach(entry -> {
                Registry<?> edited = edits.get(entry.key());
                registries.put(entry.key(), edited == null ? entry.value() : edited);
            });
            reloadable.forEach((key, registry) -> {
                Registry<?> edited = edits.get(key);
                registries.putIfAbsent(key, edited == null ? registry : edited);
            });
            return new ProvisionalAccess(registries);
        }

        public RegistryAccess.Frozen finish() {
            ensureOpen();
            // Frozen registries accept tag reloads through their pending-tags path.
            edits.values().forEach(Registry::freeze);
            bindAllTags();
            retargetSnapshotOwners();

            EnumMap<RegistryLayer, RegistryAccess.Frozen> replacements = new EnumMap<>(RegistryLayer.class);
            for (RegistryLayer layer : RegistryLayer.values()) {
                Map<ResourceKey<? extends Registry<?>>, Registry<?>> values = new LinkedHashMap<>();
                startingLayers.getLayer(layer).registries().forEach(entry -> values.put(entry.key(), entry.value()));
                if (layer == RegistryLayer.RELOADABLE) reloadable.forEach(values::putIfAbsent);
                for (Map.Entry<ResourceKey<? extends Registry<?>>, MappedRegistry<?>> entry : edits.entrySet()) {
                    if (contains(startingLayers.getLayer(layer), entry.getKey())
                            || layer == RegistryLayer.RELOADABLE && reloadable.containsKey(entry.getKey())) {
                        values.put(entry.getKey(), entry.getValue());
                    }
                }
                replacements.put(layer, new ProvisionalAccess(values));
            }

            LayeredRegistryAccess<RegistryLayer> updated = startingLayers.replaceFrom(
                    RegistryLayer.WORLD,
                    replacements.get(RegistryLayer.WORLD),
                    replacements.get(RegistryLayer.DIMENSIONS),
                    replacements.get(RegistryLayer.RELOADABLE));
            ((MinecraftServerRegistriesAccessor) server).nexus$setRegistries(updated);
            RegistryAccess.Frozen composite = updated.compositeAccess();
            synchronized (PUBLICATIONS) {
                PUBLICATIONS.put(server, new Publication(composite, VERSIONS.incrementAndGet(), NATIVE_RELOADABLES.get(server)));
            }
            finished = true;
            return composite;
        }

        private void bindAllTags() {
            for (Map.Entry<ResourceKey<? extends Registry<?>>, MappedRegistry<?>> entry : edits.entrySet()) {
                if (!sealed.contains(entry.getKey())) bindTags(entry.getKey(), entry.getValue());
            }
        }

        private void bindTags(ResourceKey<? extends Registry<?>> key, MappedRegistry<?> registry) {
            Map<TagKey<?>, List<Holder<?>>> tags = new LinkedHashMap<>(copiedTags.getOrDefault(key, Map.of()));
            addedTags.getOrDefault(key, Map.of()).forEach((tag, members) -> {
                @SuppressWarnings("unchecked") List<Holder<?>> previous = (List<Holder<?>>) tags.getOrDefault(tag, List.of());
                List<Holder<?>> combined = new ArrayList<>(previous);
                for (Holder<?> member : members) if (!combined.contains(member)) combined.add(member);
                tags.put(tag, List.copyOf(combined));
            });
            bindTagsUnchecked(registry, tags);
        }

        private void retargetSnapshotOwners() {
            for (MappedRegistry<?> registry : edits.values()) retargetSnapshot((LineageRegistry<?>)registry);
        }
        private static <T> void retargetSnapshot(LineageRegistry<T> registry) {
            registry.listElements().forEach(holder -> retargetReference(holder, registry.lineageOwner));
            registry.getTags().forEach(tag -> retargetNamed(tag, registry.lineageOwner));
        }

        private static <T> void retargetReference(Holder.Reference<T> holder, HolderOwner<T> owner) {
            ((NexusReferenceOwnerAccess<T>) (Object) holder).nexus$setOwner(owner);
        }

        private static <T> void retargetNamed(HolderSet.Named<T> named, HolderOwner<T> owner) {
            ((NexusNamedOwnerAccess<T>) (Object) named).nexus$setOwner(owner);
        }

        private static <T> void bindTagsUnchecked(MappedRegistry<T> registry, Map<TagKey<?>, List<Holder<?>>> additions) {
            Map<TagKey<T>, List<Holder<T>>> tags = new LinkedHashMap<>();
            additions.forEach((key, rawMembers) -> {
                @SuppressWarnings("unchecked") TagKey<T> tag = (TagKey<T>) key;
                @SuppressWarnings("unchecked") List<Holder<T>> members = (List<Holder<T>>) (List<?>) rawMembers;
                Map<Integer, Holder<T>> unique = new LinkedHashMap<>();
                for (Holder<T> member : members) {
                    ResourceKey<T> elementKey = member.unwrapKey().orElseThrow();
                    Holder<T> local = registry.get(elementKey).orElseThrow();
                    unique.putIfAbsent(registry.getId(local.value()), local);
                }
                tags.put(tag, List.copyOf(unique.values()));
            });
            registry.prepareTagReload(new TagLoader.LoadResult<>(registry.key(), tags)).apply();
        }

        private boolean contains(RegistryAccess access, ResourceKey<? extends Registry<?>> key) {
            return access.registries().anyMatch(entry -> entry.key().equals(key));
        }

        private void ensureOpen() {
            if (finished) throw new IllegalStateException("Registry batch has already been published");
        }

        private <T> MappedRegistry<T> snapshot(ResourceKey<? extends Registry<T>> registryKey, Registry<T> source) {
            return snapshot(registryKey, source, source instanceof LineageRegistry<?> lineage ? lineage : null);
        }

        @SuppressWarnings("unchecked")
        private <T> MappedRegistry<T> snapshot(ResourceKey<? extends Registry<T>> registryKey, Registry<T> source,
                                               LineageRegistry<?> lineageContext) {
            Object lineageToken;
            HolderOwner<T> rootOwner;
            LineageOwner<T> lineageOwner;
            if (lineageContext != null) {
                LineageRegistry<?> lineage = lineageContext;
                lineageToken = lineage.lineageToken;
                HolderOwner<T> inheritedRoot = (HolderOwner<T>) lineage.rootOwner;
                rootOwner = inheritedRoot;
                LineageOwner<T> inheritedOwner = (LineageOwner<T>) lineage.lineageOwner;
                lineageOwner = inheritedOwner;
            } else {
                lineageToken = new Object();
                @SuppressWarnings("unchecked") HolderOwner<T> originalOwner = (HolderOwner<T>) source;
                rootOwner = originalOwner;
                lineageOwner = new LineageOwner<>(lineageToken);
            }
            MappedRegistry<T> copy = new LineageRegistry<>(source.key(), source.registryLifecycle(), lineageToken, rootOwner, lineageOwner);
            for (int id = 0; id < source.size(); id++) {
                Optional<Holder.Reference<T>> found = source.get(id);
                if (found.isEmpty()) continue;
                Holder.Reference<T> holder = found.get();
                ResourceKey<T> elementKey = holder.unwrapKey().orElseThrow();
                RegistrationInfo info = source.registrationInfo(elementKey).orElse(RegistrationInfo.BUILT_IN);
                copy.register(elementKey, holder.value(), info);
            }
            Map<TagKey<T>, List<Holder<T>>> tags = new LinkedHashMap<>();
            source.getTags().forEach(tag -> {
                Map<Integer, Holder<T>> translated = new LinkedHashMap<>();
                tag.stream().forEach(member -> {
                    ResourceKey<T> elementKey = member.unwrapKey().orElseThrow();
                    Holder<T> local = copy.get(elementKey).orElseThrow();
                    translated.putIfAbsent(copy.getId(local.value()), local);
                });
                tags.put(tag.key(), List.copyOf(translated.values()));
            });
            var erasedTags = new LinkedHashMap<TagKey<?>, List<Holder<?>>>();
            tags.forEach((key, members) -> erasedTags.put(key, new ArrayList<Holder<?>>(members)));
            copiedTags.put(registryKey, erasedTags);
            return copy;
        }
    }

    private static final class LineageRegistry<T> extends MappedRegistry<T> {
        private final Object lineageToken;
        private final HolderOwner<T> rootOwner;
        private final LineageOwner<T> lineageOwner;

        private LineageRegistry(ResourceKey<? extends Registry<T>> key, Lifecycle lifecycle,
                                Object lineageToken, HolderOwner<T> rootOwner, LineageOwner<T> lineageOwner) {
            super(key, lifecycle);
            this.lineageToken = lineageToken;
            this.rootOwner = rootOwner;
            this.lineageOwner = lineageOwner;
        }

        @Override
        public boolean canSerialize(HolderOwner<T> other) {
            return other == this || other == rootOwner
                    || other instanceof LineageOwner<?> owner && owner.lineageToken == lineageToken
                    || other instanceof LineageRegistry<?> lineage && lineage.lineageToken == lineageToken
                    || other instanceof Registry<?> registry && !(registry instanceof LineageRegistry<?>)
                    && registry.key().equals(key());
        }
    }

    /** Owner retained by references instead of the prior registry snapshot. */
    private static final class LineageOwner<T> implements HolderOwner<T> {
        private final Object lineageToken;

        private LineageOwner(Object lineageToken) {
            this.lineageToken = lineageToken;
        }

        @Override
        public boolean canSerialize(HolderOwner<T> other) {
            return other == this
                    || other instanceof LineageOwner<?> owner && owner.lineageToken == lineageToken
                    || other instanceof LineageRegistry<?> lineage && lineage.lineageToken == lineageToken;
        }
    }

    private static final class ProvisionalAccess implements RegistryAccess.Frozen {
        private final Map<ResourceKey<? extends Registry<?>>, Registry<?>> registries;

        private ProvisionalAccess(Map<ResourceKey<? extends Registry<?>>, Registry<?>> registries) {
            this.registries = Collections.unmodifiableMap(new LinkedHashMap<>(registries));
        }

        @Override
        @SuppressWarnings("unchecked")
        public <E> Optional<Registry<E>> lookup(ResourceKey<? extends Registry<? extends E>> key) {
            return Optional.ofNullable((Registry<E>) registries.get(key));
        }

        @Override
        public Stream<RegistryAccess.RegistryEntry<?>> registries() {
            return registries.entrySet().stream().map(entry -> entryUnchecked(entry.getKey(), entry.getValue()));
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        private static RegistryAccess.RegistryEntry<?> entryUnchecked(ResourceKey key, Registry value) {
            return new RegistryAccess.RegistryEntry(key, value);
        }
    }
}
