package com.prism.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Two credential types: virtual keys for the data plane (/v1/**) and an admin token for the
 * admin plane (/admin/**). The console page and health endpoint are public; the console asks
 * for the admin token and sends it with every API call.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, VirtualKeyAuthenticationFilter keyFilter,
                                                   AdminTokenFilter adminFilter,
                                                   @Value("${prism.frame-ancestors:'self'}") String frameAncestors)
            throws Exception {
        http
                // Who may embed the console in a frame. Default: only Prism itself. Hosts that show the
                // app inside their own page (e.g. Hugging Face Spaces) add their origin via
                // PRISM_FRAME_ANCESTORS. CSP frame-ancestors replaces the all-or-nothing X-Frame-Options.
                .headers(h -> h
                        .frameOptions(f -> f.disable())
                        .contentSecurityPolicy(csp -> csp.policyDirectives("frame-ancestors " + frameAncestors)))
                .csrf(csrf -> csrf.disable())
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Streaming responses complete on an ASYNC dispatch; the request was already
                        // authorized on its initial dispatch.
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC,
                                jakarta.servlet.DispatcherType.ERROR).permitAll()
                        .requestMatchers("/v1/**").hasRole("CLIENT")
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .anyRequest().permitAll())
                .addFilterBefore(keyFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(adminFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    // Keep the custom filters inside the Spring Security chain only (no double registration).
    @Bean
    public FilterRegistrationBean<VirtualKeyAuthenticationFilter> keyFilterRegistration(
            VirtualKeyAuthenticationFilter filter) {
        FilterRegistrationBean<VirtualKeyAuthenticationFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public FilterRegistrationBean<AdminTokenFilter> adminFilterRegistration(AdminTokenFilter filter) {
        FilterRegistrationBean<AdminTokenFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    // Prevents Spring Boot from creating a default in-memory user with a generated password.
    @Bean
    public UserDetailsService userDetailsService() {
        return username -> {
            throw new UsernameNotFoundException("Username/password authentication is not supported");
        };
    }
}
