package com.ytdd9527.networksexpansion.utils.databases;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class DrawerItemFileCompletionTest {
    @Test
    void onlyCompleteAfterIndependentReadbackAndFenceRetirement() throws Exception {
        var events = new ArrayList<String>();
        DrawerTextureMaintenanceRun.finishItemFiles(() -> true, () -> events.add("read"),
            () -> events.add("retire"), () -> events.add("complete"));
        assertEquals(List.of("read", "retire", "complete"), events);
    }

    @Test
    void lossAtEitherBoundaryLeavesOriginalCoreCheckpoint() {
        var current = new AtomicBoolean(true);
        assertThrows(IOException.class, () -> DrawerTextureMaintenanceRun.finishItemFiles(current::get,
            () -> current.set(false), () -> fail("retired"), () -> fail("completed")));
        current.set(true);
        assertThrows(IOException.class, () -> DrawerTextureMaintenanceRun.finishItemFiles(current::get,
            () -> {}, () -> current.set(false), () -> fail("completed")));
        assertThrows(IOException.class, () -> DrawerTextureMaintenanceRun.finishItemFiles(() -> true,
            () -> {}, () -> { throw new IOException("fence error"); }, () -> fail("completed")));
    }
}
