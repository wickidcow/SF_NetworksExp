package com.ytdd9527.networksexpansion.utils.databases;

import java.util.Arrays;
import java.util.Base64;

/** Exact historical MIME line folds are retained as text, never normalized in storage. */
final class DrawerTextureReceiptPayload {
    private DrawerTextureReceiptPayload() { }

    static boolean canonical(String value) {
        try {
            return !value.isEmpty() && Base64.getEncoder().encodeToString(
                Base64.getDecoder().decode(value)).equals(value);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static boolean historical(String value) {
        if (canonical(value)) return true;
        StringBuilder compact = new StringBuilder(value.length());
        boolean folded = false;
        boolean previousFold = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\r') {
                if (++i >= value.length() || value.charAt(i) != '\n') return false;
                c = '\n';
            }
            if (c == '\n') {
                if (compact.isEmpty() || previousFold || i == value.length() - 1) return false;
                folded = true;
                previousFold = true;
            } else {
                compact.append(c);
                previousFold = false;
            }
        }
        if (!folded || !canonical(compact.toString())) return false;
        try {
            return Arrays.equals(Base64.getDecoder().decode(compact.toString()),
                Base64.getMimeDecoder().decode(value));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
