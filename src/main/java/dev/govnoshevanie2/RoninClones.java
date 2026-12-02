package dev.govnoshevanie2;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** A missing group retires even an unloaded clone, without loading its chunk to remove it. */
final class RoninClones extends SavedData {
    static final int MAX_ALIVE = 32;
    static final class Group {
        static final Codec<Group> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("owner").forGetter(g -> g.owner),
                UUIDUtil.CODEC.listOf().fieldOf("clones").forGetter(g -> List.copyOf(g.clones)),
                Codec.INT.optionalFieldOf("defeated", 0).forGetter(g -> g.defeated)
        ).apply(i, Group::new));
        final UUID owner;
        final HashSet<UUID> clones;
        int defeated;
        Group(UUID owner, List<UUID> clones, int defeated) {
            this.owner = owner; this.clones = new HashSet<>(clones); this.defeated = defeated;
        }
    }
    private static final Codec<RoninClones> CODEC = Group.CODEC.listOf().xmap(RoninClones::new,
            data -> new ArrayList<>(data.groups.values()));
    private static final SavedDataType<RoninClones> TYPE = new SavedDataType<>(
            Govnoshevanie2.id("ronin_clones"), () -> new RoninClones(List.of()), CODEC, DataFixTypes.LEVEL);
    private final HashMap<UUID, Group> groups = new HashMap<>();
    private RoninClones(List<Group> saved) { for (var group : saved) groups.put(group.owner, group); }
    static RoninClones get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(TYPE);
    }
    Group group(UUID owner) { return groups.get(owner); }
    Group start(UUID owner) {
        var group = new Group(owner, List.of(), 0);
        groups.put(owner, group); setDirty(); return group;
    }
    void add(UUID owner, UUID clone) {
        var group = groups.get(owner);
        if (group != null && group.clones.add(clone)) setDirty();
    }
    void removed(UUID owner, UUID clone, boolean playerKill) {
        var group = groups.get(owner);
        if (group != null && group.clones.remove(clone)) {
            if (playerKill) group.defeated++;
            setDirty();
        }
    }
    void retire(ServerLevel level, UUID owner) {
        var group = groups.remove(owner);
        if (group == null) return;
        setDirty();
        // Copy before discarding: unload callbacks may update membership synchronously.
        for (var id : List.copyOf(group.clones)) {
            for (var dimension : level.getServer().getAllLevels()) {
                var entity = dimension.getEntity(id);
                if (entity instanceof net.minecraft.world.entity.monster.Enderman clone && Ronin.isClone(clone)) {
                    Ronin.dissolve(clone); break;
                }
            }
        }
    }
}
