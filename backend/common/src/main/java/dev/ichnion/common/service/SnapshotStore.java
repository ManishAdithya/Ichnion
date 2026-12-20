package dev.ichnion.common.service;

import java.util.List;
import java.util.Optional;

/** Historical page content. Object keys stay inside the backend. */
public interface SnapshotStore {

    /** Overwrites whatever the key held. */
    void put(String key, byte[] content);

    /** Empty when the object is gone. */
    Optional<byte[]> find(String key);

    /** Deletes up to 1000 objects. Returns the keys that no longer exist. */
    List<String> delete(List<String> keys);
}
