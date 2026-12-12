
package com.prism.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

// Provides shared configuration for the WebClient HTTP client.
@Configuration
public class WebClientConfig {

    // Creates a WebClient.Builder bean that Spring can inject
    // wherever an HTTP client builder is required.
    @Bean
    public WebClient.Builder webClientBuilder() {

        // Return a fresh WebClient builder.
        return WebClient.builder();
    }
}
