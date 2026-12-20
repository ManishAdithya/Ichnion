package dev.ichnion.common.engine;

import java.util.List;
import java.util.Set;

public record DetectionSettings(List<String> keywords, Set<ChangeCategory> preferredCategories,
                                Sensitivity sensitivity, boolean jobFields) {
}
