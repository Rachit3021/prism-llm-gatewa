
package com.prism.security;

// Marks this class as a Spring configuration class.
import org.springframework.context.annotation.Configuration;

// Allows Spring to register managed objects.
import org.springframework.context.annotation.Bean;

// Provides Spring Security's filter chain.
import org.springframework.security.web.SecurityFilterChain;

// Provides HTTP security configuration.
import org.springframework.security.config.annotation.web.builders.HttpSecurity;

// Provides the standard filter ordering.
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

// Prevents Spring Boot from registering our filter directly with Tomcat.
import org.springframework.boot.web.servlet.FilterRegistrationBean;

// Prevents Spring Boot from creating its default in-memory user.
import org.springframework.security.core.userdetails.UserDetailsService;

// Represents an unknown username in Spring Security.
import org.springframework.security.core.userdetails.UsernameNotFoundException;

@Configuration
public class SecurityConfig {

    // Our custom filter authenticates Prism virtual API keys.
    private final VirtualKeyAuthenticationFilter virtualKeyAuthenticationFilter;

    // Constructor injection supplies the custom filter.
    public SecurityConfig(
            VirtualKeyAuthenticationFilter virtualKeyAuthenticationFilter) {
        this.virtualKeyAuthenticationFilter = virtualKeyAuthenticationFilter;
    }

    // Defines the security rules for incoming HTTP requests.
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http)
            throws Exception {

        http
                // Disable CSRF for our stateless Bearer-token API.
                .csrf(csrf -> csrf.disable())

                // Define which endpoints require authentication.
                .authorizeHttpRequests(auth -> auth
                        // Health checks are publicly accessible.
                        .requestMatchers("/actuator/health").permitAll()

                        // All Prism API endpoints require a valid virtual key.
                        .requestMatchers("/v1/**").authenticated()

                        // Other endpoints remain public temporarily.
                        .anyRequest().permitAll()
                )

                // Run our virtual-key filter before username/password authentication.
                .addFilterBefore(
                        virtualKeyAuthenticationFilter,
                        UsernamePasswordAuthenticationFilter.class
                );

        // Build the configured Spring Security filter chain.
        return http.build();
    }

    // Disables automatic servlet registration of our custom filter.
    @Bean
    public FilterRegistrationBean<VirtualKeyAuthenticationFilter>
    virtualKeyFilterRegistration() {

        // Create a registration object for our existing filter.
        FilterRegistrationBean<VirtualKeyAuthenticationFilter> registration =
                new FilterRegistrationBean<>(virtualKeyAuthenticationFilter);

        // Keep the filter inside Spring Security's chain only.
        registration.setEnabled(false);

        return registration;
    }

    // Supplies a fallback user service so Spring Boot does not create
    // its default in-memory username and generated development password.
    @Bean
    public UserDetailsService userDetailsService() {

        // No username/password accounts are supported by this API.
        return username -> {
            throw new UsernameNotFoundException(
                    "Username/password authentication is not supported"
            );
        };
    }
}
