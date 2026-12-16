package com.portfolio.marketplace.config;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Default-deny API key filter using normalized path resolution (resistant to %61pi and matrix params).
 */
@Component
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    public static final String API_KEY_HEADER = "X-API-Key";
    private static final UrlPathHelper PATH_HELPER = new UrlPathHelper();

    private final AppConfig.SecurityProperties properties;
    private byte[] expectedBytes;

    public ApiKeyAuthFilter(AppConfig.SecurityProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void validateKey() {
        String key = properties.apiKey();
        if (key == null || key.isBlank() || key.length() < 16 || (key.contains("<") && key.contains(">"))) {
            throw new IllegalStateException("APP_API_KEY must be at least 16 characters with no <...> placeholders");
        }
        this.expectedBytes = key.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String rawUri = request.getRequestURI();
        if (rawUri != null && (rawUri.contains(";") || rawUri.contains("%") || rawUri.contains(".."))) {
            return false;
        }
        String path = PATH_HELPER.getPathWithinApplication(request);
        if (path == null) {
            return false;
        }
        path = path.replaceAll("/+", "/");
        return path.equals("/actuator/health")
                || path.equals("/swagger-ui.html")
                || path.startsWith("/swagger-ui/")
                || path.equals("/v3/api-docs")
                || path.startsWith("/v3/api-docs/")
                || path.equals("/error");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String provided = request.getHeader(API_KEY_HEADER);
        if (provided == null || !MessageDigest.isEqual(provided.getBytes(StandardCharsets.UTF_8), expectedBytes)) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write("""
                    {"type":"about:blank","title":"Unauthorized","status":401,"detail":"Missing or invalid X-API-Key header"}
                    """);
            return;
        }
        filterChain.doFilter(request, response);
    }
}
