package org.postfly.audit;

/** What came of what an entry of the audit log is about. */
public enum AuditResult {
    /** It was done. */
    OK("ok"),

    /** The caller may not do it, or a sign-in failed. Nothing was done. */
    DENIED("denied"),

    /** Postfly could not do it, because of a fault of its own. */
    ERROR("error");

    private final String value;

    AuditResult(String value) {
        this.value = value;
    }

    /** The name in the database and in the API. */
    public String value() {
        return value;
    }
}
