package dev.ichnion.common.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;

/** Keeps snapshots in a directory that the API and the worker share. For installations on a single server. */
public class DiskSnapshotStore implements SnapshotStore {

    private final Path root;

    public DiskSnapshotStore(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public void put(String key, byte[] content) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            // Written beside the target and moved, so a crash never leaves half a file under the real name.
            Path partial = Files.createTempFile(target.getParent(), "partial", null);
            Files.write(partial, Gzip.compress(content));
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public Optional<byte[]> find(String key) {
        try {
            return Optional.of(Gzip.expand(Files.readAllBytes(resolve(key))));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public List<String> delete(List<String> keys) {
        return keys.stream().filter(this::remove).toList();
    }

    private boolean remove(String key) {
        Path target = resolve(key);
        try {
            Files.deleteIfExists(target);
        } catch (IOException e) {
            return false;
        }
        // Tidy empty parents. Another file arriving meanwhile makes this fail, which is fine.
        for (Path dir = target.getParent(); !dir.equals(root); dir = dir.getParent()) {
            try {
                Files.deleteIfExists(dir);
            } catch (IOException e) {
                break;
            }
        }
        return true;
    }

    private Path resolve(String key) {
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root) || path.equals(root)) {
            throw new IllegalArgumentException("Key leaves the storage directory");
        }
        return path;
    }
}
