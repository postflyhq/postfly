package org.postfly.destinations;

/** The setting of the longest timeout of a destination has a value that Postfly cannot go by. */
public class InvalidTimeoutLimitException extends RuntimeException {

    InvalidTimeoutLimitException(String message) {
        super(message);
    }
}
