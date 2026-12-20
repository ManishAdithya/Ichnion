package dev.ichnion.common.engine;

import java.util.List;

/**
 * Layer 4 extension point. Add an implementation to the list given to {@link ChangeDetector} to contribute more
 * observations. Implementations must set {@link Observation#rule()} so derived statements stay traceable.
 */
public interface ChangeClassifier {
    List<Observation> classify(List<DiffSegment> changes);
}
