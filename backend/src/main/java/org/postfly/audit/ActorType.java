package org.postfly.audit;

/** What kind of caller an entry of the audit log is about. */
public enum ActorType {
    /** A user who is signed in, or who tried to sign in. */
    USER("user"),

    /** A program, by the API key that it sent. */
    API_KEY("api_key"),

    /** An AI agent, through the MCP server, by the API key that it sent. */
    MCP("mcp"),

    /** Postfly itself, with no request that it answers. */
    SYSTEM("system");

    private final String value;

    ActorType(String value) {
        this.value = value;
    }

    /** The name in the database and in the API. */
    public String value() {
        return value;
    }
}
