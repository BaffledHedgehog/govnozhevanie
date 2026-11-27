package dev.govnoshevanie2;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Server-only messages for internal diagnostics, kept out of the client resource pack. */
final class Diagnostics {
    private static final JsonObject MESSAGES = loadMessages();

    private Diagnostics() {}

    static Component message(String key, Object... arguments) {
        if (!MESSAGES.has(key)) {
            throw new IllegalArgumentException("Missing diagnostic message: " + key);
        }
        Object[] values = new Object[arguments.length];
        for (int i = 0; i < arguments.length; i++) {
            values[i] = arguments[i] instanceof Component component ? component.getString() : arguments[i];
        }
        return Component.literal(String.format(Locale.ROOT, MESSAGES.get(key).getAsString(), values));
    }

    private static JsonObject loadMessages() {
        try (InputStream stream = Diagnostics.class.getResourceAsStream("/diagnostics/messages.json")) {
            if (stream == null) throw new IllegalStateException("Missing diagnostics/messages.json");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
