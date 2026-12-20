package dev.ichnion.api.web;

import dev.ichnion.common.IchnionProperties;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Server limits the interface needs to show the right options. */
@RestController
class ConfigController {

    record Config(int monitorsPerUser, int manualChecksPerHour, boolean renderEnabled, List<Integer> intervals) {
    }

    private final Config config;

    ConfigController(IchnionProperties properties) {
        this.config = new Config(properties.limits().monitorsPerUser(), properties.limits().manualChecksPerHour(),
                properties.fetch().renderEnabled(), List.of(60, 360, 720, 1440));
    }

    @GetMapping("/api/config")
    Config config() {
        return config;
    }
}
