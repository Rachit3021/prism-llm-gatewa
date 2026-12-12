
package com.prism.orchestration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;

@Configuration
public class ModelPricingConfigurationLoader {

    // Register Jackson's ObjectMapper as a Spring bean
    @Bean
    public ObjectMapper objectMapper() {
        return new ObjectMapper();
    }

    // Load model pricing configuration from JSON
    @Bean
    public ModelPricingConfiguration modelPricingConfiguration(
            ObjectMapper objectMapper) throws IOException {

        // Locate the JSON file inside resources
        ClassPathResource resource =
                new ClassPathResource("model_pricing.json");

        // Open the JSON file safely
        try (InputStream inputStream = resource.getInputStream()) {

            // Convert JSON data into our Java configuration record
            return objectMapper.readValue(
                    inputStream,
                    ModelPricingConfiguration.class
            );
        }
    }
}
