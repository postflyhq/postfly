package org.postfly.ai.explain;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Set;
import java.util.UUID;
import org.postfly.ai.AiErrors;
import org.postfly.audit.AuditAction;
import org.postfly.audit.Audited;
import org.postfly.common.InvalidInputException;
import org.postfly.common.JsonFields;
import org.postfly.delivery.DiagnosisService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Explains why a delivery fails, in the words of a model. It changes nothing of Postfly, so a key
 * that may only read may ask for it, and it names {@code ai.request}, as every request that asks
 * the model does.
 */
@RestController
@RequestMapping("/api/deliveries")
class FailureExplanationController {

    static final String REGENERATE = "regenerate";

    static final Set<String> FIELDS = Set.of(REGENERATE);

    private final DiagnosisService diagnoses;
    private final ObjectProvider<FailureExplanations> explanations;

    FailureExplanationController(
            DiagnosisService diagnoses, ObjectProvider<FailureExplanations> explanations) {
        this.diagnoses = diagnoses;
        this.explanations = explanations;
    }

    /**
     * What the request names is checked first, also while the AI features are off: the body, and
     * that the latest attempt of the delivery failed. A request without a body asks for the
     * explanation that was kept, if there is one for the attempts of the delivery.
     */
    @PostMapping("/{id}/explain")
    @Audited(AuditAction.AI_REQUEST)
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content =
                    @Content(schema = @Schema(ref = FailureExplanationSchemas.EXPLANATION_REQUEST)))
    FailureExplanationView explainDeliveryFailure(
            @PathVariable UUID id, @RequestBody(required = false) JsonNode body) {
        JsonFields fields = JsonFields.ofOptional(body, FIELDS);
        boolean regenerate = false;
        if (fields.has(REGENERATE)) {
            Boolean truth = fields.truth(REGENERATE);
            if (truth == null) {
                throw new InvalidInputException(
                        REGENERATE, "The value of %s must be true or false.".formatted(REGENERATE));
            }
            regenerate = truth;
        }
        DiagnosisService.Diagnosed diagnosed = diagnoses.diagnose(id);
        FailureExplanations explaining = explanations.getIfAvailable();
        if (explaining == null) {
            throw AiErrors.disabled();
        }
        return explaining.explain(diagnosed.delivery(), diagnosed.diagnosis(), regenerate);
    }
}
