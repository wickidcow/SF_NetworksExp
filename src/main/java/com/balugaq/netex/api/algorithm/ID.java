package com.balugaq.netex.api.algorithm;

import io.github.sefiraat.networks.Networks;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * @author balugaq
 */
@NullMarked
public class ID {
    private static final AtomicLong id = new AtomicLong(0);
    private static @Nullable Networks loadedFor;

    public static long nextId() {
        return id.incrementAndGet();
    }

    /** Invalidate the prior load, including an enable of the same plugin instance. */
    public static synchronized void beginStartup() {
        loadedFor = null;
    }

    public static synchronized void fetchId() {
        loadedFor = null;
        Networks owner = Objects.requireNonNull(Networks.getInstance(), "Networks startup owner");
        long saved = Networks.getConfigManager().getLong("id", 0);
        id.set(saved);
        loadedFor = owner;
    }

    public static synchronized void saveId() {
        // An early disable or failed read must not replace the saved value with
        // an initial zero or a counter belonging to a previous startup.
        if (loadedFor == null || loadedFor != Networks.getInstance()) {
            return;
        }
        Networks.getConfigManager().set("id", id.get());
    }
}
