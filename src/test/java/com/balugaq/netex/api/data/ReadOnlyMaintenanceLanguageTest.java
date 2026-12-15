package com.balugaq.netex.api.data;

import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ReadOnlyMaintenanceLanguageTest {
    @TempDir Path directory;

    @Test
    void existingCustomLanguageIsReadWithoutPublication() throws Exception {
        Path file = directory.resolve("en-US.yml");
        byte[] original = "# preserve exact file bytes\ncustom: old\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Files.write(file, original);
        YamlConfiguration defaults = new YamlConfiguration();
        defaults.set("custom", "default");
        defaults.set("missing", "fallback");
        Language language = new Language("en-US", file.toFile(), defaults, false);
        assertEquals("old", language.getLang().getString("custom"));
        assertEquals("fallback", language.getLang().getString("missing"));
        assertThrows(IllegalStateException.class, language::save);
        assertArrayEquals(original, Files.readAllBytes(file));
    }

    @Test
    void absentLanguageUsesDefaultsWithoutCreatingFile() {
        Path file = directory.resolve("missing-folder/en-US.yml");
        YamlConfiguration defaults = new YamlConfiguration();
        defaults.set("missing", "fallback");
        Language language = new Language("en-US", file.toFile(), defaults, false);
        assertEquals("fallback", language.getLang().getString("missing"));
        assertFalse(Files.exists(file.getParent()));
    }

    @Test
    void malformedExistingLanguageFailsClosed() throws Exception {
        Path file = directory.resolve("en-US.yml");
        Files.writeString(file, "broken: [\n");
        byte[] original = Files.readAllBytes(file);
        assertThrows(IllegalStateException.class, () ->
            new Language("en-US", file.toFile(), new YamlConfiguration(), false));
        assertArrayEquals(original, Files.readAllBytes(file));
    }
}
