package dev.ichnion.common.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DiskSnapshotStoreTest {

    @TempDir
    private Path root;

    @Test
    void storesReplacesAndDeletes() throws IOException {
        SnapshotStore store = new DiskSnapshotStore(root);
        store.put("snapshots/m/j/content.gz", "one".getBytes());
        store.put("snapshots/m/j/content.gz", "two".getBytes());
        assertThat(store.find("snapshots/m/j/content.gz")).hasValueSatisfying(b -> assertThat(b).asString().isEqualTo("two"));
        // A key that is already gone counts as deleted, so the queue of deletions can drain.
        assertThat(store.delete(List.of("snapshots/m/j/content.gz", "snapshots/missing"))).hasSize(2);
        assertThat(store.find("snapshots/m/j/content.gz")).isEmpty();
        try (var left = Files.list(root)) {
            assertThat(left).isEmpty();
        }
    }

    @Test
    void refusesKeysOutsideTheDirectory() {
        SnapshotStore store = new DiskSnapshotStore(root.resolve("data"));
        for (String key : List.of("../outside", "a/../../outside", "")) {
            assertThatThrownBy(() -> store.put(key, new byte[0])).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
