
package com.prism.api.controller;

import com.prism.api.DTO.ChatCompletionRequest;
import com.prism.api.DTO.ChatCompletionResponse;
import com.prism.api.validation.ChatCompletionRequestValidator;
import com.prism.metering.BudgetEnforcementService;
import com.prism.metering.RateLimitEnforcementService;
import com.prism.metering.UsageRecordService;
import com.prism.orchestration.ModelSelectionService;
import com.prism.persistence.entity.VirtualKey;
import com.prism.provider.ProviderExecutionService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1")
public class ChatCompletionController {

    private static final Logger logger =
            LoggerFactory.getLogger(ChatCompletionController.class);

    private final ChatCompletionRequestValidator requestValidator;
    private final BudgetEnforcementService budgetEnforcementService;
    private final RateLimitEnforcementService rateLimitEnforcementService;
    private final ProviderExecutionService providerExecutionService;
    private final UsageRecordService usageRecordService;
    private final ModelSelectionService modelSelectionService;

    public ChatCompletionController(
            ChatCompletionRequestValidator requestValidator,
            BudgetEnforcementService budgetEnforcementService,
            RateLimitEnforcementService rateLimitEnforcementService,
            ProviderExecutionService providerExecutionService,
            UsageRecordService usageRecordService,
            ModelSelectionService modelSelectionService
    ) {
        this.requestValidator = requestValidator;
        this.budgetEnforcementService = budgetEnforcementService;
        this.rateLimitEnforcementService = rateLimitEnforcementService;
        this.providerExecutionService = providerExecutionService;
        this.usageRecordService = usageRecordService;
        this.modelSelectionService = modelSelectionService;
    }

    @PostMapping("/chat/completions")
    public ChatCompletionResponse createChatCompletion(
            @RequestBody ChatCompletionRequest request,
            Authentication authentication
    ) {

        // Validate the incoming request.
        requestValidator.validate(request);

        // Retrieve the authenticated virtual key.
        VirtualKey virtualKey =
                (VirtualKey) authentication.getPrincipal();

        // Check the tenant's available monthly budget.
        budgetEnforcementService.checkBudget(virtualKey);

        // Count the client's request against its RPM limit once.
        rateLimitEnforcementService.checkRateLimit(virtualKey);

        ChatCompletionResponse response;

        if ("auto".equalsIgnoreCase(request.model())) {

            // Analyze the conversation and select the appropriate model.
            ModelSelectionService.SelectionResult selection =
                    modelSelectionService.selectModel(request, virtualKey);

            logger.info(
                    "Automatic routing selected tier '{}' and model '{}'. Reason: {}",
                    selection.tier(),
                    selection.modelId(),
                    selection.reason()
            );

            // Recheck the budget because the classifier has incurred a cost.
            budgetEnforcementService.checkBudget(virtualKey);

            // Preserve the client's settings while replacing the model.
            ChatCompletionRequest finalRequest =
                    new ChatCompletionRequest(
                            selection.modelId(),
                            request.messages(),
                            request.stream(),
                            request.temperature(),
                            request.max_tokens()
                    );

            // Execute the original conversation using the selected model.
            response = providerExecutionService.executeWithModel(
                    finalRequest,
                    selection.modelId()
            );

            // Record final-answer usage when token information is available.
            recordFinalAnswerUsage(
                    virtualKey,
                    selection.modelId(),
                    response
            );

        } else {

            // Preserve existing behavior for explicit model requests.
            response = providerExecutionService.execute(request);

            // Record final-answer usage when token information is available.
            recordFinalAnswerUsage(
                    virtualKey,
                    response.model(),
                    response
            );
        }

        return response;
    }

    private void recordFinalAnswerUsage(
            VirtualKey virtualKey,
            String modelId,
            ChatCompletionResponse response
    ) {
        if (response != null && response.usage() != null) {
            usageRecordService.recordUsage(
                    virtualKey,
                    modelId,
                    response.usage().prompt_tokens(),
                    response.usage().completion_tokens()
            );
        } else {
            logger.warn(
                    "Provider response did not contain token usage. "
                            + "Final-answer cost could not be recorded."
            );
        }
    }
}
