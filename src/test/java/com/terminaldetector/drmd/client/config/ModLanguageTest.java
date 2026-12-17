package com.terminaldetector.drmd.client.config;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class ModLanguageTest {
    @Test
    void oldAndUnknownPreferencesFollowMinecraftAndExplicitChoicesSurviveReload(@TempDir Path dir) throws Exception {
        Path profile = dir.resolve("drmd.properties");
        Path previous = dir.resolve("previous.properties");
        DescentConfig.save(previous);
        try {
            Files.writeString(profile, "flight=custom\n");
            DescentConfig.reload(profile);
            assertEquals(ModLanguage.AUTO, DescentConfig.language);
            for (var choice : new ModLanguage[]{ModLanguage.ENGLISH, ModLanguage.RUSSIAN, ModLanguage.AUTO}) {
                DescentConfig.language = DescentConfig.language.next();
                DescentConfig.save(profile);
                DescentConfig.reload(dir.resolve("absent"));
                assertEquals(ModLanguage.AUTO, DescentConfig.language);
                DescentConfig.reload(profile);
                assertEquals(choice, DescentConfig.language);
                assertTrue(Files.readString(profile).contains("flight=custom"));
            }
            Files.writeString(profile, "language=unknown\n");
            DescentConfig.reload(profile);
            assertEquals(ModLanguage.AUTO, DescentConfig.language);
        } finally {
            DescentConfig.reload(previous);
        }
    }

    @Test
    void dictionariesHaveMatchingArgumentsAndCoverTheLanguageAndModePickers() throws Exception {
        var en = dictionary("en_us");
        var ru = dictionary("ru_ru");
        assertEquals(en.keySet(), ru.keySet());
        var fields = Pattern.compile("%(?:[0-9]+\\$)?s");
        for (var entry : en.entrySet()) {
            String key = entry.getKey();
            assertEquals(fields.matcher(entry.getValue()).results().count(),
                    fields.matcher(ru.get(key)).results().count(), key);
        }
        for (var language : ModLanguage.values()) assertTrue(en.containsKey("options.drmd.language." + language.code));
        for (var mode : new String[]{"survival", "creative", "adventure", "spectator"}) {
            assertTrue(en.containsKey("screen.drmd.quick_mode." + mode));
        }
    }

    private static Map<String, String> dictionary(String language) throws Exception {
        var content = new TreeMap<String, String>();
        try (var stream = ModLanguageTest.class.getResourceAsStream("/assets/drmd/lang/" + language + ".json")) {
            assertNotNull(stream);
            var reader = new InputStreamReader(stream, StandardCharsets.UTF_8);
            JsonParser.parseReader(reader).getAsJsonObject().entrySet().forEach(entry -> {
                String value = entry.getValue().getAsString();
                assertFalse(value.isBlank(), entry.getKey());
                content.put(entry.getKey(), value);
            });
        }
        return content;
    }
}
