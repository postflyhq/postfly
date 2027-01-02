package org.postfly.ai.redact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.postfly.ai.redact.RedactPath.Every;
import org.postfly.ai.redact.RedactPath.Name;
import org.postfly.ai.redact.RedactPath.Position;

class RedactPathTests {

    @Test
    void nothingIsNoPath() {
        assertThat(RedactPath.parseAll("")).isEmpty();
        assertThat(RedactPath.parseAll("  ")).isEmpty();
    }

    @Test
    void pathsHaveNamesAndPositions() {
        List<RedactPath> paths =
                RedactPath.parseAll(
                        " $.customer.email, $.items[*].address,$['x-y'][0] , $[\"a"
                                + " b\"]['it\\'s'],$");

        assertThat(paths)
                .extracting(RedactPath::text)
                .containsExactly(
                        "$.customer.email",
                        "$.items[*].address",
                        "$['x-y'][0]",
                        "$[\"a b\"]['it\\'s']",
                        "$");
        assertThat(paths)
                .extracting(RedactPath::steps)
                .containsExactly(
                        List.of(new Name("customer"), new Name("email")),
                        List.of(new Name("items"), new Every(), new Name("address")),
                        List.of(new Name("x-y"), new Position(0)),
                        List.of(new Name("a b"), new Name("it's")),
                        List.of());
    }

    /** A path that cannot be read is named by its place in the list, and not repeated. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "customer.email",
                "$.",
                "$.1st",
                "$[",
                "$[x]",
                "$['a",
                "$['a']x",
                "$.a[*",
                "$.a[-1]",
                "$.a $.b",
                "$.a;$.b",
                "$.a[99999999999]",
            })
    void pathThatCannotBeReadIsRefused(String second) {
        assertThatThrownBy(() -> RedactPath.parseAll("$.ok, " + second))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Path 2 of the list cannot be read.");
    }

    @Test
    void pathThatCannotBeReadIsNotRepeated() {
        assertThatThrownBy(() -> RedactPath.parseAll("$.a, $.account-4Kp8 x"))
                .message()
                .doesNotContain("account-4Kp8");
    }

    @Test
    void listThatEndsWithACommaIsRefused() {
        assertThatThrownBy(() -> RedactPath.parseAll("$.a, "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The list ends with a comma, and a path is missing after it.");
    }

    @Test
    void pathIsNoLongerThanAFilterRuleTakes() {
        String longest = "$." + "a".repeat(RedactPath.MAX_LENGTH - 2);

        assertThat(RedactPath.parseAll(longest)).hasSize(1);
        assertThatThrownBy(() -> RedactPath.parseAll(longest + "a"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Path 1 of the list is longer than 500 characters.");
    }

    @Test
    void pathMatchesItsPlaceAndEveryEntryOfAList() {
        RedactPath everyAddress = RedactPath.parseAll("$.items[*].address").getFirst();
        RedactPath firstItem = RedactPath.parseAll("$.items[0]").getFirst();

        assertThat(everyAddress.matches(List.of(items(), new Position(3), address()))).isTrue();
        assertThat(everyAddress.matches(List.of(items(), new Name("3"), address()))).isFalse();
        assertThat(everyAddress.matches(List.of(items(), address()))).isFalse();
        assertThat(everyAddress.matches(List.of(items(), new Position(0)))).isFalse();
        assertThat(firstItem.matches(List.of(items(), new Position(0)))).isTrue();
        assertThat(firstItem.matches(List.of(items(), new Position(1)))).isFalse();
    }

    private static Name items() {
        return new Name("items");
    }

    private static Name address() {
        return new Name("address");
    }
}
