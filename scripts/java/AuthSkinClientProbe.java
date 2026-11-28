package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;

/** Real vanilla-client check for EasyAuth gating/login and SkinRestorer application. */
public final class AuthSkinClientProbe implements ClientModInitializer {
    private static final int MAX_JOIN_WAIT_TICKS = 1500;
    private static final int MAX_JOIN_TICKS = 600;
    private static final String EXPECTED_USERNAME = "GV2DeployTest";
    private static final String PRE_AUTH_MARKER = "GV2_PRE_AUTH_CHAT_CHECK";
    private static final String POST_REGISTER_MARKER = "GV2_AUTH_POST_REGISTER";
    private static final String POST_LOGIN_MARKER = "GV2_AUTH_POST_LOGIN";

    private int ticks;
    private int joinTick = -1;
    private int skinCommandTick = -1;
    private boolean stopped;
    private boolean preAuthChatSent;
    private boolean postRegisterChatSent;
    private boolean postLoginChatSent;
    private boolean registerCommandSent;
    private boolean logoutCommandSent;
    private boolean loginCommandSent;
    private boolean skinCommandSent;
    private boolean resourcePackAccepted;
    private boolean preAuthChatEcho;
    private boolean postRegisterChatEcho;
    private boolean postLoginChatEcho;
    private boolean movementMeasured;
    private boolean skinTexturesBeforeCommand;
    private Vec3 movementStart;
    private Vec3 movementEnd;
    private double movementDistance = -1.0;
    private String secret;

    @Override
    public void onInitializeClient() {
        ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, boundChatType, timestamp) -> {
            String text = message.getString();
            if (text.contains(PRE_AUTH_MARKER)) preAuthChatEcho = true;
            if (text.contains(POST_REGISTER_MARKER)) postRegisterChatEcho = true;
            if (text.contains(POST_LOGIN_MARKER)) postLoginChatEcho = true;
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        System.out.println("[auth-skin-client] ready; waiting for a vanilla-client join");
    }

    private void tick(Minecraft minecraft) {
        if (stopped) return;
        ticks++;

        if (joinTick < 0) {
            if (minecraft.player != null && minecraft.level != null) {
                joinTick = ticks;
                System.out.println("[auth-skin-client] player world loaded");
            } else if (ticks >= MAX_JOIN_WAIT_TICKS) {
                finish(minecraft, false, "join_timeout");
                return;
            }
            return;
        }

        if (minecraft.player == null || minecraft.level == null) {
            finish(minecraft, false, "disconnected_before_completion");
            return;
        }

        int elapsed = ticks - joinTick;
        ServerData currentServer = minecraft.getCurrentServer();
        resourcePackAccepted |= currentServer != null
                && currentServer.getResourcePackStatus() == ServerData.ServerPackStatus.ENABLED;
        if (elapsed > MAX_JOIN_TICKS) {
            finish(minecraft, false, "join_tick_timeout");
            return;
        }

        if (elapsed == 40) {
            movementStart = minecraft.player.position();
            minecraft.options.keyUp.setDown(true);
        } else if (elapsed == 60) {
            minecraft.options.keyUp.setDown(false);
        } else if (elapsed == 61 && !preAuthChatSent) {
            minecraft.player.connection.sendChat(PRE_AUTH_MARKER);
            preAuthChatSent = true;
        } else if (elapsed == 80 && !movementMeasured) {
            movementEnd = minecraft.player.position();
            movementDistance = movementStart == null ? -1.0 : movementStart.distanceTo(movementEnd);
            movementMeasured = true;
        } else if (elapsed == 110 && !registerCommandSent) {
            secret = readSecret(minecraft.gameDirectory.toPath().resolve("auth-test-secret.json"));
            if (secret == null || secret.isEmpty()) {
                finish(minecraft, false, "secret_missing_or_invalid");
                return;
            }
            minecraft.player.connection.sendCommand("register " + secret + " " + secret);
            registerCommandSent = true;
        } else if (elapsed == 150 && !postRegisterChatSent) {
            minecraft.player.connection.sendChat(POST_REGISTER_MARKER);
            postRegisterChatSent = true;
        } else if (elapsed == 190 && !logoutCommandSent) {
            minecraft.player.connection.sendCommand("logout");
            logoutCommandSent = true;
        } else if (elapsed == 220 && !loginCommandSent) {
            minecraft.player.connection.sendCommand("login " + secret);
            loginCommandSent = true;
        } else if (elapsed == 250 && !postLoginChatSent) {
            minecraft.player.connection.sendChat(POST_LOGIN_MARKER);
            postLoginChatSent = true;
        } else if (elapsed == 270 && !skinCommandSent) {
            skinTexturesBeforeCommand = hasPlayerTextures(minecraft);
            // SkinRestorer 2.11.1 command tree: /skin set mojang <username>.
            minecraft.player.connection.sendCommand("skin set mojang Notch");
            skinCommandSent = true;
            skinCommandTick = ticks;
        }

        boolean texturesPresent = skinCommandSent && hasPlayerTextures(minecraft);
        if (texturesPresent) {
            finish(minecraft, allChecksPass(minecraft, texturesPresent), "completed");
        } else if (skinCommandSent && ticks - skinCommandTick >= 300) {
            finish(minecraft, allChecksPass(minecraft, false), "skin_texture_timeout");
        }
    }

    private boolean allChecksPass(Minecraft minecraft, boolean texturesPresent) {
        return movementMeasured && movementDistance >= 0.0 && movementDistance < 0.08
                && preAuthChatSent && !preAuthChatEcho
                && registerCommandSent && postRegisterChatSent && postRegisterChatEcho
                && logoutCommandSent && loginCommandSent && postLoginChatSent && postLoginChatEcho
                && skinCommandSent && !skinTexturesBeforeCommand && texturesPresent && resourcePackAccepted
                && minecraft.player != null
                && EXPECTED_USERNAME.equals(minecraft.player.getGameProfile().name());
    }

    private boolean hasPlayerTextures(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.player.connection == null) return false;
        var info = minecraft.player.connection.getPlayerInfo(minecraft.player.getUUID());
        return info != null && info.getProfile().properties().containsKey("textures");
    }

    private String readSecret(Path path) {
        try (var reader = Files.newBufferedReader(path)) {
            var json = JsonParser.parseReader(reader);
            if (!json.isJsonObject()) return null;
            JsonObject object = json.getAsJsonObject();
            if (object.has("secret") && object.get("secret").isJsonPrimitive()) {
                return object.get("secret").getAsString();
            }
            if (object.has("password") && object.get("password").isJsonPrimitive()) {
                return object.get("password").getAsString();
            }
        } catch (Exception ignored) {
            // Never print a secret-file parse exception or its contents.
        }
        return null;
    }

    private void finish(Minecraft minecraft, boolean passed, String reason) {
        if (stopped) return;
        stopped = true;
        minecraft.options.keyUp.setDown(false);

        JsonObject result = new JsonObject();
        result.addProperty("passed", passed);
        result.addProperty("reason", reason);
        result.addProperty("username", minecraft.player == null ? "" : minecraft.player.getGameProfile().name());
        result.addProperty("username_matches_expected", minecraft.player != null
                && EXPECTED_USERNAME.equals(minecraft.player.getGameProfile().name()));
        result.addProperty("client_ticks", ticks);
        result.addProperty("ticks_after_join", joinTick < 0 ? -1 : ticks - joinTick);
        result.addProperty("pre_auth_chat_blocked", preAuthChatSent && !preAuthChatEcho);
        result.addProperty("pre_auth_chat_echo", preAuthChatEcho);
        result.addProperty("pre_auth_movement_blocked", movementMeasured && movementDistance >= 0.0 && movementDistance < 0.08);
        result.addProperty("pre_auth_movement_distance", movementDistance);
        result.add("movement_start", vectorJson(movementStart));
        result.add("movement_end", vectorJson(movementEnd));
        result.addProperty("register_command_sent", registerCommandSent);
        result.addProperty("post_register_chat_echo", postRegisterChatEcho);
        result.addProperty("logout_command_sent", logoutCommandSent);
        result.addProperty("login_command_sent", loginCommandSent);
        result.addProperty("post_login_chat_echo", postLoginChatEcho);
        result.addProperty("skin_command", "/skin set mojang Notch");
        result.addProperty("skin_command_sent", skinCommandSent);
        result.addProperty("skin_textures_before_command", skinTexturesBeforeCommand);
        result.addProperty("skin_textures_present", hasPlayerTextures(minecraft));
        ServerData server = minecraft.getCurrentServer();
        result.addProperty("resource_pack_enabled", resourcePackAccepted || server != null
                && server.getResourcePackStatus() == ServerData.ServerPackStatus.ENABLED);

        try {
            Files.writeString(minecraft.gameDirectory.toPath().resolve("auth-skin-client-result.json"), result.toString());
            System.out.println("GV2_AUTH_SKIN_CLIENT " + result);
        } catch (Exception ignored) {
            System.out.println("GV2_AUTH_SKIN_CLIENT_RESULT_WRITE_FAILED");
        }
        secret = null;
        minecraft.stop();
    }

    private static JsonObject vectorJson(Vec3 value) {
        if (value == null) return null;
        JsonObject json = new JsonObject();
        json.addProperty("x", value.x);
        json.addProperty("y", value.y);
        json.addProperty("z", value.z);
        return json;
    }
}
