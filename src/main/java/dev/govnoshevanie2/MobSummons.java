package dev.govnoshevanie2;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.CompoundTagArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.commands.SummonCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Short summon IDs for native mobs/variants. Vanilla handles placement, NBT, passengers and errors. */
public final class MobSummons {
    public record Definition(Identifier id, Function<ServerLevel, EntityType<?>> typeResolver,
                             BiConsumer<ServerLevel, CompoundTag> prepare) {
        public EntityType<?> type(ServerLevel level) { return typeResolver.apply(level); }
        public void prepare(ServerLevel level, CompoundTag data) { prepare.accept(level, data); }
    }
    private static final LinkedHashMap<Identifier, Definition> DEFINITIONS = new LinkedHashMap<>();
    private static volatile List<Definition> catalog = List.of();
    private MobSummons() {}

    static void register(String name, EntityType<?> type, Consumer<CompoundTag> prepare) {
        register(name, ignored -> type, (ignored, data) -> prepare.accept(data));
    }

    static void register(String name, Function<ServerLevel, EntityType<?>> type,
                         BiConsumer<ServerLevel, CompoundTag> prepare) {
        var id = Identifier.fromNamespaceAndPath("gv2", name);
        if (DEFINITIONS.putIfAbsent(id, new Definition(id, type, prepare)) != null) {
            throw new IllegalArgumentException("Duplicate summon ID: " + id);
        }
        catalog = List.copyOf(DEFINITIONS.values());
    }

    public static List<Definition> catalog() { return catalog; }
    public static Definition definition(Identifier id) { return DEFINITIONS.get(id); }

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
        ServerLevel level = source.getLevel();
        CompoundTag data = supplied.copy();
        definition.prepare(level, data);
        var entity = SummonCommand.createEntity(source, definition.type(level).builtInRegistryHolder(),
                position, data, initializeSpawn);
        NexusSpecialMobs.afterSummon(level, definition.id(), entity);
        source.sendSuccess(() -> Component.translatable("commands.summon.success", entity.getDisplayName()), true);
        return 1;
    }

    /** Same native entity creation/placement path used by the registered /summon command. */
    public static net.minecraft.world.entity.Entity summon(ServerLevel level, Identifier id, Vec3 position,
                                                            CompoundTag supplied) throws CommandSyntaxException {
        Definition definition = DEFINITIONS.get(id);
        if (definition == null) throw new IllegalArgumentException("Unknown summon ID: " + id);
        var source = level.getServer().createCommandSourceStack().withLevel(level).withPosition(position);
        CompoundTag data = supplied == null ? new CompoundTag() : supplied.copy();
        definition.prepare(level, data);
        var entity = SummonCommand.createEntity(source, definition.type(level).builtInRegistryHolder(),
                position, data, true);
        NexusSpecialMobs.afterSummon(level, id, entity);
        return entity;
    }
}
