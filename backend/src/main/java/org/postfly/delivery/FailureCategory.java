package org.postfly.delivery;

import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.postfly.destinations.guard.DestinationGuard;

/**
 * Why an attempt of a delivery failed, as a diagnosis sorts it: by the status of the answer, by
 * what came of the acknowledgement, or by the words of what went wrong, which are Postfly's own.
 * Each has suggestions of what to look at, a fixed list that people wrote and checked, and no model
 * ever writes.
 *
 * <p>The values are what the API names the categories, and the guide to deliveries lists them with
 * their suggestions.
 */
public enum FailureCategory {
    DNS_FAILURE(
            "dns_failure",
            "Check the host name in the URL of the destination for a typo.",
            "Check that the machine of Postfly can look the host name up. A name of a private"
                    + " network needs the DNS server of that network."),
    CONNECTION_REFUSED(
            "connection_refused",
            "Check that the service of the destination runs and listens on the port of its URL.",
            "Check the host and the port in the URL of the destination.",
            "If the destination runs in a container, check that the container of Postfly reaches"
                    + " it by that host name."),
    TLS_ERROR(
            "tls_error",
            "Check that the destination speaks HTTPS on the port of its URL. A service that"
                    + " speaks plain HTTP takes a URL with http://.",
            "Check that the certificate of the destination has not expired, and that it is for the"
                    + " host name of the URL.",
            "A certificate of an authority of your own has to be one that the Java of Postfly"
                    + " trusts."),
    TIMEOUT(
            "timeout",
            "Raise the timeout of the destination if its work takes longer.",
            "Let the destination answer at once and do its work afterwards, or have it acknowledge"
                    + " the delivery later.",
            "Check whether the destination is overloaded, or waits for something that does not"
                    + " answer."),
    SSRF_BLOCKED(
            "ssrf_blocked",
            "Read what went wrong in the last attempt: it says which rule the address breaks.",
            "To send to an address of a private network, set POSTFLY_DESTINATIONS_ALLOW_PRIVATE"
                    + " to true.",
            "If POSTFLY_DESTINATIONS_ALLOWLIST is set, add the host of the destination to it."),
    AUTH_REJECTED(
            "auth_rejected",
            "Check the headers of the destination, such as Authorization: a token can be wrong or"
                    + " expired.",
            "If the destination checks the signature of Postfly, check that it has the signing"
                    + " secret of the destination.",
            "Check whether the way the destination lets callers in changed, such as in a recent"
                    + " deploy."),
    NOT_FOUND(
            "not_found",
            "Check the path in the URL of the destination.",
            "Check that the service of the destination still has this path, also after a recent"
                    + " deploy."),
    PAYLOAD_REJECTED(
            "payload_rejected",
            "Read the answer of the destination: it often says what it did not take.",
            "Check whether the destination expects this kind of event. Filter rules keep out of"
                    + " the connection what it does not take.",
            "A 413 means that the body is larger than the destination takes: raise its limit."),
    RATE_LIMITED(
            "rate_limited",
            "Set a limit on the deliveries in a minute for the destination, below what it takes.",
            "Lower the limit on the requests at once of the destination."),
    SERVER_ERROR(
            "server_error",
            "Read the answer of the destination and its own log: the error is on its side.",
            "Check whether the destination is down, or was deployed just now.",
            "When it works again, retry the failed deliveries."),
    ACK_FAILED(
            "ack_failed",
            "Read the message of the acknowledgement: the destination says there why its work"
                    + " failed.",
            "Fix the work of the destination, and retry the delivery."),
    ACK_TIMEOUT(
            "ack_timeout",
            "Check that the destination sends its acknowledgement to the Postfly-Ack-Url that it"
                    + " gets, with the Postfly-Ack-Token.",
            "Check that the destination can reach the public URL of Postfly (POSTFLY_PUBLIC_URL).",
            "Raise the time that the destination has for an acknowledgement if its work takes"
                    + " longer."),
    UNKNOWN(
            "unknown",
            "Read what went wrong in the last attempt, or the answer of the destination.",
            "Send a test request from the page of the destination, and compare.");

    private final String value;
    private final List<String> suggestions;

    FailureCategory(String value, String... suggestions) {
        this.value = value;
        this.suggestions = List.of(suggestions);
    }

    /** The name of the category in the API. */
    public String value() {
        return value;
    }

    /** What to look at, in their order. */
    public List<String> suggestions() {
        return suggestions;
    }

    /**
     * Whether a failure of this kind is about what one delivery carried rather than about its
     * destination: the destination took the request, and refused or failed at what was in it. A
     * diagnosis goes by this when nothing else tells it.
     */
    boolean isOfTheEvent() {
        return this == PAYLOAD_REJECTED || this == ACK_FAILED;
    }

    /**
     * The category of what an attempt came to.
     *
     * @param status the HTTP status of the answer, or {@code null} if there was none
     * @param error what went wrong, as Postfly stored it, or {@code null}
     * @param ackStatus what came of the acknowledgement, as {@link AckStatus#value()} names it, or
     *     {@code null} if there is none
     * @return the category, or empty if the attempt did not fail: the destination took it, and did
     *     not acknowledge it as a failure
     */
    public static Optional<FailureCategory> of(
            @Nullable Integer status, @Nullable String error, @Nullable String ackStatus) {
        if (AckStatus.FAILED.value().equals(ackStatus)) {
            return Optional.of(ACK_FAILED);
        }
        if (AckStatus.EXPIRED.value().equals(ackStatus)) {
            return Optional.of(ACK_TIMEOUT);
        }
        // What a delivery keeps of its latest attempt has no status of the acknowledgement, only
        // its words.
        if (AckService.FAILED_ERROR.equals(error)) {
            return Optional.of(ACK_FAILED);
        }
        if (AckService.LATE_ERROR.equals(error)) {
            return Optional.of(ACK_TIMEOUT);
        }
        if (status != null) {
            return ofStatus(status);
        }
        return Optional.of(error == null ? UNKNOWN : ofWords(error));
    }

    private static Optional<FailureCategory> ofStatus(int status) {
        if (RetryRules.is2xx(status)) {
            return Optional.empty();
        }
        FailureCategory category =
                switch (status) {
                    case 401, 403 -> AUTH_REJECTED;
                    case 404 -> NOT_FOUND;
                    case 400, 413, 422 -> PAYLOAD_REJECTED;
                    case 408 -> TIMEOUT;
                    case 429 -> RATE_LIMITED;
                    default -> status >= 500 && status <= 599 ? SERVER_ERROR : UNKNOWN;
                };
        return Optional.of(category);
    }

    private static FailureCategory ofWords(String error) {
        if (error.startsWith(DeliverySender.TIMED_OUT)) {
            return TIMEOUT;
        }
        if (error.startsWith(DeliverySender.TLS_FAILED)) {
            return TLS_ERROR;
        }
        // The rest of these words are those of the operating system, as Java passes them on.
        if (error.startsWith(DeliverySender.REQUEST_FAILED)
                && error.contains("Connection refused")) {
            return CONNECTION_REFUSED;
        }
        if (DestinationGuard.isUnresolved(error)) {
            return DNS_FAILURE;
        }
        if (DestinationGuard.isBlocked(error)) {
            return SSRF_BLOCKED;
        }
        return UNKNOWN;
    }
}
