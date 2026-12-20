package dev.ichnion.api.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

/** Writes a problem response from code that runs before Spring MVC. Arguments must be constants. */
public final class Problems {

    private Problems() {
    }

    public static void write(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"status\":" + status + ",\"code\":\"" + code + "\",\"detail\":\"" + message + "\"}");
    }
}
