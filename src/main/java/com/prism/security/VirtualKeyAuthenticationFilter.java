
package com.prism.security;

import com.prism.persistence.entity.VirtualKey;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

// Registers this filter as a Spring-managed component.
@Component
public class VirtualKeyAuthenticationFilter extends OncePerRequestFilter {

    // Logger for safe authentication diagnostics.
    private static final Logger log =
            LoggerFactory.getLogger(VirtualKeyAuthenticationFilter.class);

    // Service responsible for validating API keys.
    private final VirtualKeyAuthenticationService authenticationService;

    // Constructor injection: Spring provides the authentication service.
    public VirtualKeyAuthenticationFilter(
            VirtualKeyAuthenticationService authenticationService) {
        this.authenticationService = authenticationService;
    }

    // Determines whether this filter should run for the current request.
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {

        String requestPath = request.getRequestURI();
        String contextPath = request.getContextPath();

        if (contextPath != null && !contextPath.isEmpty()) {
            requestPath = requestPath.substring(contextPath.length());
        }

        return !requestPath.startsWith("/v1/");
    }

    // Executes virtual-key authentication for API requests.
    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {

        log.info("Virtual-key filter reached for path: {}", request.getRequestURI());

        // Read the Authorization header without logging its contents.
        String authorizationHeader = request.getHeader("Authorization");

        log.info("Authorization header present: {}",
                authorizationHeader != null);

        // Check whether the request uses the Bearer authentication scheme.
        boolean hasBearerPrefix = authorizationHeader != null
                && authorizationHeader.startsWith("Bearer ");

        log.info("Bearer prefix present: {}", hasBearerPrefix);

        if (!hasBearerPrefix) {
            log.warn("Authentication rejected: missing or invalid Bearer header");

            response.sendError(
                    HttpServletResponse.SC_UNAUTHORIZED,
                    "Missing or invalid Authorization header"
            );
            return;
        }

        // Extract the raw API key. Never log this value.
        String rawKey = authorizationHeader.substring(7).trim();

        log.info("Bearer credential is non-empty: {}", !rawKey.isEmpty());

        // Ask the authentication service to validate the API key.
        var authenticationResult =
                authenticationService.authenticate(rawKey);

        log.info("Virtual-key authentication successful: {}",
                authenticationResult.isPresent());

        if (authenticationResult.isEmpty()) {
            log.warn("Authentication rejected: virtual key was not accepted");

            response.sendError(
                    HttpServletResponse.SC_UNAUTHORIZED,
                    "Invalid API key"
            );
            return;
        }

        // Retrieve the authenticated virtual key.
        VirtualKey virtualKey = authenticationResult.get();

        // Create a Spring Security authentication object.
        var authentication = new UsernamePasswordAuthenticationToken(
                virtualKey,
                null,
                List.of()
        );

        // Store the authentication in Spring Security's context.
        SecurityContextHolder.getContext().setAuthentication(authentication);

        log.info("Virtual-key authentication completed successfully.");

        // Continue processing the request through the remaining filters.
        filterChain.doFilter(request, response);
    }
}
