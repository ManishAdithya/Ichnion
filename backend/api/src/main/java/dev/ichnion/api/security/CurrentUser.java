package dev.ichnion.api.security;

import dev.ichnion.common.model.Enums.Role;
import java.util.UUID;

public record CurrentUser(UUID id, String email, Role role, UUID sessionId) {
}
