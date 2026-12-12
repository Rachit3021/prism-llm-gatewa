
package com.prism.orchestration;

import com.prism.api.DTO.ChatCompletionResponse;
import com.prism.metering.UsageRecordService;
import com.prism.persistence.entity.VirtualKey;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

// Coordinates difficulty classification, model selection and classifier billing.
@Service
public class ModelSelectionService {

    private static final Logger logger =
            LoggerFactory.getLogger(ModelSelectionService.class);

    // Model used to classify request difficulty.
    private static final String CLASSIFIER_MODEL =
            "openai/gpt-4.1-nano";

    private final ModelDifficultyClassifier difficultyClassifier;
    private final ModelRoutingService modelRoutingService;
    private final ModelRegistry modelRegistry;
    private final UsageRecordService usageRecordService;

    // Spring injects all components required for intelligent model selection.
    public ModelSelectionService(
            ModelDifficultyClassifier difficultyClassifier,
            ModelRoutingService modelRoutingService,
            ModelRegistry modelRegistry,
            UsageRecordService usageRecordService
    ) {
        this.difficultyClassifier = difficultyClassifier;
        this.modelRoutingService = modelRoutingService;
        this.modelRegistry = modelRegistry;
        this.usageRecordService = usageRecordService;
    }

    // Classifies the request, records classifier usage and selects the final model.
    public SelectionResult selectModel(
            com.prism.api.DTO.ChatCompletionRequest request,
            VirtualKey virtualKey
    ) {

        // Ask the classifier to determine the request difficulty.
        ModelDifficultyClassifier.Classification classification =
                difficultyClassifier.classify(request);

        // Ensure the classifier returned a valid classification.
        if (classification == null) {
            throw new IllegalStateException(
                    "Difficulty classifier returned no classification."
            );
        }

        // Retrieve the classifier's complete provider response.
        ChatCompletionResponse classifierResponse =
                classification.response();

        // Record classifier usage immediately so its cost is not lost
        // if the subsequent final-answer request fails.
        if (classifierResponse != null
                && classifierResponse.usage() != null) {

            usageRecordService.recordUsage(
                    virtualKey,
                    CLASSIFIER_MODEL,
                    classifierResponse.usage().prompt_tokens(),
                    classifierResponse.usage().completion_tokens()
            );

        } else {

            // Do not invent token counts if the provider omitted usage.
            logger.warn(
                    "Classifier response or token usage was missing. "
                            + "Classifier cost could not be recorded."
            );
        }

        // Convert the classifier's tier into a configured provider model.
        String selectedModel =
                modelRoutingService.resolveModel(classification.tier());

        // Verify that the selected model is registered and has a provider.
        if (!modelRegistry.isSupportedModel(selectedModel)
                || modelRegistry.getProviderForModel(selectedModel).isEmpty()) {

            throw new IllegalStateException(
                    "Classifier selected an unavailable model: " + selectedModel
            );
        }

        // Return the model selection and the reason behind it.
        return new SelectionResult(
                classification.tier(),
                selectedModel,
                classification.reason()
        );
    }

    // Contains the final routing decision.
    public record SelectionResult(
            String tier,
            String modelId,
            String reason
    ) {
    }
}
