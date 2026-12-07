package com.balugaq.netex.api.enums;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses only numeric Minecraft releases and explicit pre-release/RC suffixes. */
final class MinecraftReleaseVersion {

    private static final Pattern RELEASE = Pattern.compile(
        "([0-9]+)\\.([0-9]+)(?:\\.([0-9]+))?"
            + "(?:-(?:pre|rc)-?[1-9][0-9]*| (?:Pre-Release|Release Candidate) [1-9][0-9]*)?",
        Pattern.CASE_INSENSITIVE
    );

    private MinecraftReleaseVersion() {
    }

    private static Matcher match(String version) {
        if (version == null) {
            throw new IllegalArgumentException("Minecraft version must not be null");
        }
        Matcher matcher = RELEASE.matcher(version.strip());
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Invalid Minecraft release version: " + version);
        }
        return matcher;
    }

    static int[] components(String version) {
        Matcher matcher = match(version);
        String patch = matcher.group(3);
        return new int[] {
            Integer.parseInt(matcher.group(1)),
            Integer.parseInt(matcher.group(2)),
            patch == null ? 0 : Integer.parseInt(patch)
        };
    }
}
