package com.balugaq.netex.api.data;

import com.balugaq.netex.utils.Debug;
import com.google.common.base.Preconditions;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;

import javax.annotation.ParametersAreNonnullByDefault;
import java.io.File;
import java.io.IOException;

public final class Language {
    private final @NotNull String lang;
    private final @NotNull File currentFile;
    private final @NotNull FileConfiguration currentConfig;
    private final boolean writable;

    @ParametersAreNonnullByDefault
    public Language(String lang, File currentFile, FileConfiguration defaultConfig) {
        this(lang, currentFile, defaultConfig, true);
    }

    @ParametersAreNonnullByDefault
    public Language(String lang, File currentFile, FileConfiguration defaultConfig, boolean writable) {
        Preconditions.checkArgument(lang != null, "Language key cannot be null");
        Preconditions.checkArgument(currentFile != null, "Current file cannot be null");
        Preconditions.checkArgument(defaultConfig != null, "default config cannot be null");
        this.lang = lang;
        this.currentFile = currentFile;
        this.writable = writable;
        this.currentConfig = writable
            ? YamlConfiguration.loadConfiguration(currentFile)
            : loadReadOnly(currentFile);
        this.currentConfig.setDefaults(defaultConfig);

        for (String key : defaultConfig.getKeys(true)) {
            if (!this.currentConfig.contains(key)) {
                this.currentConfig.set(key, defaultConfig.get(key));
            }
        }

        if (writable) {
            this.save();
        }
    }

    private static FileConfiguration loadReadOnly(File file) {
        YamlConfiguration config = new YamlConfiguration();
        java.nio.file.Path path = file.toPath();
        if (!java.nio.file.Files.notExists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            if (!java.nio.file.Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalStateException("Maintenance language path is not a regular file");
            }
            try {
                config.load(file);
            } catch (IOException | org.bukkit.configuration.InvalidConfigurationException failure) {
                throw new IllegalStateException("Maintenance language could not be read", failure);
            }
        }
        return config;
    }

    @NotNull
    public String getName() {
        return this.lang;
    }

    @NotNull
    public FileConfiguration getLang() {
        return this.currentConfig;
    }

    public void save() {
        if (!writable) {
            throw new IllegalStateException("Networks maintenance language is read-only");
        }
        try {
            this.currentConfig.save(this.currentFile);
        } catch (IOException e) {
            Debug.trace(e);
        }
    }
}
