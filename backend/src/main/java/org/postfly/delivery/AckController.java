package org.postfly.delivery;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.postfly.common.ApiException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Where a destination that acknowledges later sends its acknowledgements: {@code POST
 * /ack/{deliveryId}}, the address of the header {@code Postfly-Ack-Url}. Anyone can send to it, and
 * the token of the attempt is what counts ({@link AckService}). An address that sends too many is
 * refused before anything is asked of the database ({@link AckLimit}).
 *
 * <p>This is no part of the API and not in its document: a destination calls it, not the admin or a
 * program of the admin. Its answers and errors have the form of the API's all the same.
 */
@RestController
class AckController {

    static final String RATE_LIMITED = "rate_limited";

    private final AckService acks;
    private final AckLimit limit;

    AckController(AckService acks, AckLimit limit) {
        this.acks = acks;
        this.limit = limit;
    }

    @PostMapping("/ack/{deliveryId}")
    AckService.Acked acknowledgeDelivery(
            @PathVariable String deliveryId,
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false)
                    @Nullable String authorization,
            @RequestBody(required = false) @Nullable JsonNode body,
            HttpServletRequest request) {
        String address = request.getRemoteAddr();
        if (!limit.take(address)) {
            long seconds = limit.secondsUntilNext(address);
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    RATE_LIMITED,
                    "Too many acknowledgements came from this address. Send this one again in %d s."
                            .formatted(seconds),
                    Map.of("retryAfterSeconds", seconds),
                    Map.of(HttpHeaders.RETRY_AFTER, String.valueOf(seconds)));
        }
        return acks.ack(deliveryId, authorization, body);
    }
}
