package dev.govnoshevanie2;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Console-only command/index probe; inserts synthetic metadata only and never touches corpse files. */
public final class CorpseCommandsProbe implements ModInitializer {
    private static final String ACTOR = "GV2CorpseCmd";

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> {
            UUID ownerId = UUID.nameUUIDFromBytes("corpse-command-owner".getBytes(StandardCharsets.UTF_8));
            UUID otherId = UUID.nameUUIDFromBytes("corpse-command-other".getBytes(StandardCharsets.UTF_8));
            UUID oldestId = UUID.nameUUIDFromBytes("corpse-command-oldest".getBytes(StandardCharsets.UTF_8));
            UUID latestId = UUID.nameUUIDFromBytes("corpse-command-latest".getBytes(StandardCharsets.UTF_8));
            UUID otherCorpseId = UUID.nameUUIDFromBytes("corpse-command-other-corpse".getBytes(StandardCharsets.UTF_8));
            String result = "FAIL";
            try {
                var level = server.overworld();
                var actorProfile = new GameProfile(ownerId, ACTOR);
                var actor = FakePlayer.get(level, actorProfile);
                var normal = actor.createCommandSourceStack().withPermission(PermissionSet.NO_PERMISSIONS);
                var operator = server.createCommandSourceStack().withMaximumPermission(PermissionSet.ALL_PERMISSIONS);
                var dispatcher = server.getCommands().getDispatcher();
                var corpse = dispatcher.getRoot().getChild("corpse");
                var locate = corpse.getChild("locate");
                var last = locate.getChild("last");
                var locateId = locate.getChild("id");
                var list = corpse.getChild("list");
                var bring = corpse.getChild("bring");
                require(last.canUse(normal), "normal player cannot access locate last");
                require(!locateId.canUse(normal) && !list.canUse(normal) && !bring.canUse(normal),
                        "normal player can access an administrative corpse command");
                require(locateId.canUse(operator) && list.canUse(operator) && bring.canUse(operator),
                        "operator cannot access administrative corpse commands");

                var far = new Vec3(30_000_000, 80, 30_000_000);
                var dimension = level.dimension().identifier();
                CorpseRecovery.add(entry(oldestId, ownerId, "Probe", dimension, far, 10));
                CorpseRecovery.add(entry(latestId, ownerId, "Probe", dimension, far, 20));
                CorpseRecovery.add(entry(otherCorpseId, otherId, "Other", dimension, far, 30));
                require(CorpseRecovery.indexReady(), "metadata index was not ready");
                require(CorpseRecovery.latestUnclaimed(ownerId).id().equals(latestId),
                        "owner latest-corpse lookup selected wrong entry");
                require(CorpseRecovery.latestUnclaimed(otherId).id().equals(otherCorpseId),
                        "latest-corpse lookup crossed owners");
                require(dispatcher.execute("corpse locate last", normal) == 1,
                        "normal player locate last command failed");
                require(CorpseRecovery.suggestCorpseIds(latestId.toString().substring(0, 8)).contains(latestId.toString()),
                        "UUID completion did not use indexed corpse metadata");

                var clickable = CorpseCommands.clickableUuid(latestId);
                require(clickable.getStyle().getClickEvent() instanceof ClickEvent.CopyToClipboard copy
                                && copy.value().equals(latestId.toString()), "UUID click does not copy the id");
                require(clickable.getStyle().getHoverEvent() instanceof HoverEvent.ShowText hover
                                && hover.value().getContents() instanceof TranslatableContents text
                                && text.getKey().equals("commands.govnoshevanie2.corpse.copy_uuid"),
                        "UUID hover is not localized");

                CorpseRecovery.remove(latestId); // A claimed/picked-up newest corpse must reveal the next one.
                require(CorpseRecovery.latestUnclaimed(ownerId).id().equals(oldestId),
                        "claiming the newest corpse did not reveal the previous one");
                require(!CorpseRecovery.suggestCorpseIds(latestId.toString().substring(0, 8)).contains(latestId.toString()),
                        "claimed corpse remains in UUID suggestions");
                result = "PASS";
            } catch (Throwable failure) {
                failure.printStackTrace();
            } finally {
                CorpseRecovery.remove(oldestId);
                CorpseRecovery.remove(latestId);
                CorpseRecovery.remove(otherCorpseId);
            }
            System.out.println("GV2_CORPSE_COMMANDS_PROBE " + result);
        }));
    }

    private static CorpseStore.Entry entry(UUID id, UUID owner, String name, Identifier dimension,
                                           Vec3 position, long created) {
        return new CorpseStore.Entry(id, owner, name, dimension, position, created, 0, List.of(), null,
                Optional.of(GlobalPos.of(net.minecraft.resources.ResourceKey.create(
                        net.minecraft.core.registries.Registries.DIMENSION, dimension),
                        net.minecraft.core.BlockPos.containing(position))));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
