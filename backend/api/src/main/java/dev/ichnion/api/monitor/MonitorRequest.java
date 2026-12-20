package dev.ichnion.api.monitor;

import dev.ichnion.common.engine.ChangeCategory;
import dev.ichnion.common.engine.Sensitivity;
import dev.ichnion.common.model.Enums.MonitorKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;

record MonitorRequest(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 2048) String url, @NotNull MonitorKind kind,
                      int intervalMinutes, @Size(max = 500) String cssSelector, boolean renderJs, @NotNull Sensitivity sensitivity,
                      @NotNull @Size(max = 20) List<@NotBlank @Size(max = 100) String> keywords,
                      @NotNull Set<@NotNull ChangeCategory> categories, boolean notifyInApp, boolean notifyEmail) {
}
