package org.postfly.delivery;

import java.util.UUID;
import org.postfly.common.ApiError;
import org.postfly.common.ApiException;
import org.postfly.events.EventDeliveries.DeliveryView;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Why deliveries fail. It only reads, and asks no model. */
@RestController
@RequestMapping("/api/deliveries")
class DiagnosisController {

    static final String NO_ATTEMPT_MESSAGE =
            "This delivery has no attempt yet, so there is nothing to diagnose.";

    static final String NOT_FAILED_MESSAGE =
            "The latest attempt of this delivery did not fail, so there is nothing to diagnose.";

    private final DiagnosisService diagnoses;

    DiagnosisController(DiagnosisService diagnoses) {
        this.diagnoses = diagnoses;
    }

    /** The failed deliveries that nothing repeats, by destination, grouped by why they failed. */
    @GetMapping("/failed")
    FailedDeliveries listFailedDeliveries() {
        return diagnoses.failed();
    }

    /** The diagnosis of a delivery whose latest attempt failed. */
    @GetMapping("/{id}/diagnosis")
    Diagnosis getDeliveryDiagnosis(@PathVariable UUID id) {
        DeliveryView delivery =
                diagnoses
                        .find(id)
                        .orElseThrow(() ->
                                new ApiException(
                                        HttpStatus.NOT_FOUND,
                                        ApiError.NOT_FOUND,
                                        RedeliveryController.NO_SUCH_DELIVERY_MESSAGE));
        return diagnoses
                .of(delivery)
                .orElseThrow(() ->
                        new ApiException(
                                HttpStatus.CONFLICT,
                                RedeliveryService.NOT_FAILED,
                                delivery.attempts().isEmpty()
                                        ? NO_ATTEMPT_MESSAGE
                                        : NOT_FAILED_MESSAGE));
    }
}
