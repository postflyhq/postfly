package org.postfly.auth;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * What an API key may do. A key has one of them or both. A user who is signed in can do everything,
 * and needs none.
 */
public enum ApiKeyScope {

    /** Ask for what there is, with {@code GET}, and with the few requests that change nothing. */
    READ("read"),

    /** Change something: every request that is not a read. */
    WRITE("write");

    /** The scopes in the order in which the API and the database name them. */
    public static final List<ApiKeyScope> ALL = List.of(values());

    private final String value;

    ApiKeyScope(String value) {
        this.value = value;
    }

    /** The name of the scope, as the API and the database write it. */
    public String value() {
        return value;
    }

    /** The authority that Spring Security gives a request with a key that has this scope. */
    String authority() {
        return "SCOPE_" + value;
    }

    /** The scope with this name, if there is one. The name is written in small letters. */
    public static Optional<ApiKeyScope> named(String value) {
        return Arrays.stream(values()).filter(scope -> scope.value.equals(value)).findFirst();
    }

    /** The names of all scopes, for a message. */
    static String names() {
        return String.join(", ", ALL.stream().map(ApiKeyScope::value).toList());
    }
}
