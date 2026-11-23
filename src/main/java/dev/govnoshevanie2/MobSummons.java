package dev.govnoshevanie2;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.CompoundTagArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.commands.SummonCommand;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import java.util.LinkedHashMap;
import java.util.function.Consumer;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Short summon IDs for native mobs/variants. Vanilla handles placement, NBT, passengers and errors. */
public final class MobSummons {
    private record Definition(EntityType<?> type, Consumer<CompoundTag> prepare) {}
    private static final LinkedHashMap<Identifier, Definition> DEFINITIONS = new LinkedHashMap<>();
    private MobSummons() {}

    static void register(String name, EntityType<?> type, Consumer<CompoundTag> prepare) {
        var id = Identifier.fromNamespaceAndPath("gv2", name);
        if (DEFINITIONS.putIfAbsent(id, new Definition(type, prepare)) != null) {
            throw new IllegalArgumentException("Duplicate summon ID: " + id);
        }
    }

    static void initialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            var root = literal("summon")
                    .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER));
            DEFINITIONS.forEach((id, definition) -> root.then(literal(id.toString())
                    .executes(context -> spawn(context.getSource(), definition,
                            context.getSource().getPosition(), new CompoundTag(), true))
                    .then(argument("pos", Vec3Argument.vec3())
                            .executes(context -> spawn(context.getSource(), definition,
                                    Vec3Argument.getVec3(context, "pos"), new CompoundTag(), true))
                            .then(argument("nbt", CompoundTagArgument.compoundTag())
                                    .executes(context -> spawn(context.getSource(), definition,
                                            Vec3Argument.getVec3(context, "pos"),
                                            CompoundTagArgument.getCompoundTag(context, "nbt"), false))))));
            dispatcher.register(root);
        });
    }

    private static int spawn(CommandSourceStack source, Definition definition, Vec3 position, CompoundTag supplied,
                             boolean initializeSpawn) throws CommandSyntaxException {
        CompoundTag data = supplied.copy();
        definition.prepare.accept(data);
        var entity = SummonCommand.createEntity(source, definition.type.builtInRegistryHolder(),
                position, data, initializeSpawn);
        source.sendSuccess(() -> Component.translatable("commands.summon.success", entity.getDisplayName()), true);
        return 1;
    }
}
