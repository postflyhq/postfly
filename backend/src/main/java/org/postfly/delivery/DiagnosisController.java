package org.postfly.delivery;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Why deliveries fail. It only reads, and asks no model. */
@RestController
@RequestMapping("/api/deliveries")
class DiagnosisController {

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
        return diagnoses.diagnose(id).diagnosis();
    }
}
