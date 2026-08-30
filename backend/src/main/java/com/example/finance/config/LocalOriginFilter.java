package com.example.finance.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Keep browser access local while allowing the Angular development server to
 * call the API directly when its proxy forwards the browser Origin header.
 * Origins are matched exactly; configured values are accepted only when they
 * resolve to a loopback host, so a mistaken deployment setting cannot turn
 * this local API into a permissive cross-origin endpoint.
 */
@Component
public class LocalOriginFilter extends OncePerRequestFilter {

    private static final String DEFAULT_ALLOWED_ORIGINS =
            "http://127.0.0.1:4200,http://localhost:4200";

    private final Set<String> allowedOrigins;

    public LocalOriginFilter(
            @Value("${finance.security.allowed-origins:" + DEFAULT_ALLOWED_ORIGINS + "}")
            String configuredOrigins) {
        this.allowedOrigins = parseAllowedOrigins(configuredOrigins);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String origin = request.getHeader("Origin");
        if (origin != null && !allowedOrigins.contains(origin)) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Cross-origin requests are not allowed");
            return;
        }

        if (origin != null) {
            // The allow-list is exact and loopback-only.  Expose the header
            // only for an origin that already passed the check.
            response.setHeader("Vary", "Origin");
            response.setHeader("Access-Control-Allow-Origin", origin);
            response.setHeader("Access-Control-Expose-Headers",
                    "X-Finance-Backup-Snapshot,X-Finance-Backup-Snapshot-Saved");
            if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
                response.setHeader("Access-Control-Allow-Methods",
                        "GET,POST,PUT,PATCH,DELETE,OPTIONS");
                String requestedHeaders = request.getHeader("Access-Control-Request-Headers");
                response.setHeader("Access-Control-Allow-Headers",
                        requestedHeaders == null || requestedHeaders.isBlank()
                                ? "Content-Type,Accept"
                                : requestedHeaders);
                response.setHeader("Access-Control-Max-Age", "600");
            }
        }
        filterChain.doFilter(request, response);
    }

    private static Set<String> parseAllowedOrigins(String configuredOrigins) {
        if (configuredOrigins == null || configuredOrigins.isBlank()) {
            configuredOrigins = DEFAULT_ALLOWED_ORIGINS;
        }

        Set<String> origins = new LinkedHashSet<>();
        Arrays.stream(configuredOrigins.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(LocalOriginFilter::validateOrigin)
                .forEach(origins::add);
        if (origins.isEmpty()) {
            throw new IllegalArgumentException("finance.security.allowed-origins must contain a loopback origin");
        }
        return Collections.unmodifiableSet(origins);
    }

    private static String validateOrigin(String value) {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            // An Origin is scheme + authority only.  Reject user info, paths,
            // queries and fragments rather than silently normalizing them.
            if (!"http".equals(scheme)
                    || uri.getUserInfo() != null
                    || uri.getPath() != null && !uri.getPath().isEmpty()
                    || uri.getQuery() != null
                    || uri.getFragment() != null
                    || !isLoopbackHost(host)
                    || uri.getPort() <= 0 || uri.getPort() > 65535) {
                throw new IllegalArgumentException("Only HTTP loopback origins are allowed: " + value);
            }
            return scheme + "://" + host + ":" + uri.getPort();
        } catch (URISyntaxException ex) {
            throw new IllegalArgumentException("Invalid configured origin: " + value, ex);
        }
    }

    private static boolean isLoopbackHost(String host) {
        return "localhost".equals(host)
                || "127.0.0.1".equals(host)
                || "[::1]".equals(host)
                || "::1".equals(host);
    }
}
