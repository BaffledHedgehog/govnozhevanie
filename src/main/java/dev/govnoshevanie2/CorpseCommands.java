package dev.govnoshevanie2;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.Permissions;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Administrative recovery works with offline owners and unloaded corpse chunks. */
public final class CorpseCommands {
    private CorpseCommands() {}
    public static void initialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(
                literal("corpse").requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(literal("list").executes(c -> list(c.getSource(), null))
                                .then(argument("player", StringArgumentType.word()).executes(c ->
                                        list(c.getSource(), StringArgumentType.getString(c, "player")))))
                        .then(literal("locate").then(argument("id", UuidArgument.uuid()).executes(c ->
                                locate(c.getSource(), UuidArgument.getUuid(c, "id")))))
                        .then(literal("bring").then(argument("id", UuidArgument.uuid()).executes(c ->
                                bring(c.getSource(), UuidArgument.getUuid(c, "id")))))));
    }
    private static int list(CommandSourceStack source, String name) {
        try {
            List<CorpseStore.Metadata> entries = PlayerCorpses.database().list();
            int shown = 0;
            for (var entry : entries) if (name == null || name.equalsIgnoreCase(entry.ownerName())) {
                show(source, entry);
                if (++shown == 100) break;
            }
            final int count = shown;
            source.sendSuccess(() -> Component.translatable("commands.govnoshevanie2.corpse.count", count), false);
            return count;
        } catch (IOException failure) { return error(source); }
    }
    private static int locate(CommandSourceStack source, UUID id) {
        try {
            var found = PlayerCorpses.database().get(id);
            if (found.isEmpty()) return missing(source);
            var e = found.get();
            show(source, new CorpseStore.Metadata(e.id(), e.owner(), e.ownerName(), e.dimension(), e.position(), e.created(), e.experience(), e.safety()));
            return 1;
        } catch (IOException failure) { return error(source); }
    }
    private static int bring(CommandSourceStack source, UUID id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        try {
            if (!PlayerCorpses.relocate(id, player.level(), player.position())) return missing(source);
            source.sendSuccess(() -> Component.translatable("commands.govnoshevanie2.corpse.brought", id.toString()), false);
            return 1;
        } catch (IOException failure) { return error(source); }
    }
    private static void show(CommandSourceStack source, CorpseStore.Metadata e) {
        source.sendSuccess(() -> Component.translatable("commands.govnoshevanie2.corpse.location", e.id().toString(),
                e.ownerName(), e.dimension().toString(), (int) Math.floor(e.position().x),
                (int) Math.floor(e.position().y), (int) Math.floor(e.position().z)), false);
    }
    private static int missing(CommandSourceStack source) {
        source.sendFailure(Component.translatable("commands.govnoshevanie2.corpse.missing")); return 0;
    }
    private static int error(CommandSourceStack source) {
        source.sendFailure(Component.translatable("commands.govnoshevanie2.corpse.storage_error")); return 0;
    }
}
