package org.postfly.audit;

/** What kind of thing an entry of the audit log is about. */
public enum TargetType {
    USER("user"),
    API_KEY("api_key"),
    SOURCE("source"),
    DESTINATION("destination"),
    CONNECTION("connection"),
    EVENT("event"),
    DELIVERY("delivery");

    private final String value;

    TargetType(String value) {
        this.value = value;
    }

    /** The name in the database and in the API. */
    public String value() {
        return value;
    }
}
