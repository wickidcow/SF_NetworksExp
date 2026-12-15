package com.balugaq.netex.api.enums;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class MinecraftReleaseVersionTest {

    @Test
    void acceptsStableAndKnownPreReleaseFormats() {
        assertEquals(MinecraftVersion.of(1, 21, 11), MinecraftVersion.deserialize("1.21.11"));
        assertEquals(MinecraftVersion.of(26, 2, 0), MinecraftVersion.deserialize("26.2"));
        assertEquals(MinecraftVersion.of(26, 3, 0), MinecraftVersion.deserialize("26.3"));
        assertEquals(MinecraftVersion.of(26, 4, 0), MinecraftVersion.deserialize("26.4"));
        assertEquals(MinecraftVersion.of(26, 4, 1), MinecraftVersion.deserialize("26.4.1"));
        assertEquals(MinecraftVersion.of(26, 4, 0), MinecraftVersion.deserialize("26.4 Release Candidate 1"));
        assertEquals(MinecraftVersion.of(26, 4, 0), MinecraftVersion.deserialize("26.4-rc-1"));
        assertEquals(MinecraftVersion.of(26, 4, 0), MinecraftVersion.deserialize("26.4-rc2"));
        assertEquals(MinecraftVersion.of(26, 4, 0), MinecraftVersion.deserialize("26.4 Pre-Release 2"));
        assertEquals(MinecraftVersion.of(26, 4, 0), MinecraftVersion.deserialize("26.4-pre-2"));
        assertEquals(MinecraftVersion.of(1, 21, 2), MinecraftVersion.deserialize("1.21.2-pre2"));
        assertEquals(MinecraftVersion.of(26, 4, 1), MinecraftVersion.deserialize(" 26.4.1 Release Candidate 12 "));
    }

    @Test
    void rejectsMalformedAndOverflowingVersions() {
        for (String version : new String[] {null, "", "26", "26.4.1.2", "26.4 Snapshot 1", "26.4 Release Candidate", "26.4 Release Candidate 0", "26.4-rc-0", "26.4-rc-1-extra", "26.-4", "26.4foo", "26.4.2147483648", "2147483648.4", "26.4294967295", "26w49a"}) {
            assertThrows(IllegalArgumentException.class, () -> MinecraftVersion.deserialize(version), String.valueOf(version));
        }
    }

    @Test
    void retainsExistingNumericVersionComparisons() {
        MinecraftVersion rc = MinecraftVersion.deserialize("26.4 Release Candidate 1");
        assertTrue(rc.isAtLeast("26.3"));
        assertFalse(rc.isAtLeast("26.5"));
        assertEquals(0, rc.compareTo(MinecraftVersion.of(26, 4)));
    }
}
