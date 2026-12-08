package com.ytdd9527.networksexpansion.utils.databases;

import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DrawerTextureReceiptPayloadTest {
    @Test
    void foldsMatchTheActualHistoricalMimeDecoderWithoutRelaxingCanonicalReplacement() {
        Random random = new Random(84);
        for (int length = 1; length <= 32; length++) {
            byte[] original = new byte[length];
            random.nextBytes(original);
            String compact = Base64.getEncoder().encodeToString(original);
            assertTrue(DrawerTextureReceiptPayload.canonical(compact));
            assertTrue(DrawerTextureReceiptPayload.historical(compact));
            for (int split = 1; split < compact.length(); split++) {
                for (String fold : List.of("\n", "\r\n")) {
                    String raw = compact.substring(0, split) + fold + compact.substring(split);
                    boolean decoderAccepts;
                    try {
                        decoderAccepts = Arrays.equals(original, Base64.getMimeDecoder().decode(raw));
                    } catch (IllegalArgumentException invalid) {
                        decoderAccepts = false;
                    }
                    assertEquals(decoderAccepts, DrawerTextureReceiptPayload.historical(raw));
                    assertFalse(DrawerTextureReceiptPayload.canonical(raw));
                }
            }
        }
    }

    @Test
    void arbitraryMimeIgnoredBytesAndNoncanonicalPaddingRemainUnsupported() {
        for (String bad : List.of("", "YQ", "YQ=", "YQ===", "Y Q==", "Y\tQ==", "Y\0Q==",
            "Y\rQ==", "\nYQ==", "YQ==\n", "Y\n\nQ==", "Y\r\n\r\nQ==", "Y!Q==", "YR==", "Y\nR==")) {
            assertFalse(DrawerTextureReceiptPayload.historical(bad));
        }
        assertFalse(DrawerTextureReceiptPayload.historical("YQ=\n="));
    }
}
