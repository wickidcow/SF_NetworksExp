package com.ytdd9527.networksexpansion.implementation.machines.managers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Native Crafter Manager must resolve exact provided boolean translations. */
class CrafterManagerLocalizationContractTest {
    @Test
    void realManagerLabelsUseExistingLocaleBooleanKeys() throws IOException {
        var locale = YamlConfiguration.loadConfiguration(
            Path.of("src/main/resources/lang/en-US.yml").toFile());
        String base = "messages.normal-operation.manager.";
        assertNotNull(locale.getString(base + "advance"));
        assertEquals("&a✔", locale.getString(base + "true"));
        assertEquals("&c✘", locale.getString(base + "false"));

        String source = Files.readString(Path.of(
            "src/main/java/com/ytdd9527/networksexpansion/implementation/machines/managers/CrafterManager.java"));
        assertTrue(source.contains("Lang.getString(\"" + base + "true\")"));
        assertTrue(source.contains("Lang.getString(\"" + base + "false\")"));
        assertFalse(source.contains("Lang.getString(\"" + base + "yes\")"));
        assertFalse(source.contains("Lang.getString(\"" + base + "no\")"));
    }
}
