package com.prism.security;

import com.prism.gateway.RequestStatus;
import com.prism.gateway.RequestTrace;
import com.prism.metering.RequestLogService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Authenticates data-plane requests (/v1/**) with "Authorization: Bearer &lt;virtual-key&gt;".
 * Rejections return an OpenAI-style 401 authentication_error and are written to the request log.
 * The raw key is never logged; only a masked hint is.
 */
@Component
public class VirtualKeyAuthenticationFilter extends OncePerRequestFilter {

    private final VirtualKeyAuthenticationService authenticationService;
    private final RequestLogService requestLog;

    public VirtualKeyAuthenticationFilter(VirtualKeyAuthenticationService authenticationService,
                                          RequestLogService requestLog) {
        this.authenticationService = authenticationService;
        this.requestLog = requestLog;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.startsWith("/v1/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        String rawKey = header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)
                ? header.substring(7).trim()
                : null;

        var principal = rawKey == null || rawKey.isEmpty()
                ? java.util.Optional.<ApiKeyPrincipal>empty()
                : authenticationService.authenticate(rawKey);

        if (principal.isEmpty()) {
            String message = rawKey == null || rawKey.isEmpty()
                    ? "Missing bearer token. Send 'Authorization: Bearer <virtual-key>'."
                    : "Invalid, disabled or expired virtual key.";
            RequestTrace trace = new RequestTrace();
            trace.keyHint = ApiKeyPrincipal.hint(rawKey);
            trace.status = RequestStatus.REJECTED_AUTH;
            trace.httpStatus = 401;
            trace.errorMessage = message;
            requestLog.record(trace);
            JsonErrorWriter.write(response, 401, message, "authentication_error", "invalid_api_key");
            return;
        }

        var authentication = new UsernamePasswordAuthenticationToken(principal.get(), null,
                List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        chain.doFilter(request, response);
    }
}
