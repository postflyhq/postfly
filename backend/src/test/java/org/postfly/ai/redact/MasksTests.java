package org.postfly.ai.redact;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import java.util.HexFormat;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class MasksTests {

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                // Email addresses
                "write to ada.lovelace+billing@example.test today | write to [email] today",
                "<ADA@Mail.Example.Test> | <[email]>",
                // Phone numbers
                "call +1 415 555 2671 | call [phone]",
                "call (415) 555-2671 | call [phone]",
                "call 415-555-2671 now | call [phone] now",
                "+4915112345678 | [phone]",
                // Card numbers, which pass the check of Luhn
                "card 4111 1111 1111 1111 | card [card]",
                "card 4111-1111-1111-1111 | card [card]",
                "5555555555554444 | [card]",
                "378282246310005 | [card]",
                // IBANs, whose check digits are right
                "IBAN DE89 3704 0044 0532 0130 00 | IBAN [iban]",
                "GB82WEST12345698765432 | [iban]",
                // JWTs
                "Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0In0"
                        + ".dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0 | Bearer [jwt]",
                // Long hex and Base64, and keys with letters and digits
                "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08 | [secret]",
                "dGhpcyBpcyBhIHNlY3JldCBrZXkgb2YgMzIgYnl0ZXM= | [secret]",
                "id 550e8400-e29b-41d4-a716-446655440000 | id [secret]",
                "whsec_4eC39HqLyjWDarjtT1zdp7dc | [secret]",
                "ePlmc0-cBePd-omEzO_lcUG_ZlqqjgPgKcgtWaHsUfg | [secret]",
                "ghp_16C7e42F292c6912E7710c838347Ae178B4a | [secret]",
                "token=sk-proj-Ab3dEf6hIj9kLm2nOp5qRs8tUv | token=[secret]",
            })
    void whatLooksLikePersonalDataOrASecretIsMasked(String text, String masked) {
        assertThat(Masks.mask(text)).isEqualTo(masked);
    }

    /** Words, names, paths, times and numbers of a webhook stay as they are. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "repos/octocat/hello-world/issues/42",
                "https://api.github.test/repos/Octocat/Hello-World/issues/1347",
                "order_2024_invoice_number_abc",
                "api/v2/customers/cus_12345/subscriptions",
                "refs/heads/feature/add-login-page-2",
                "paymentIntentSucceededAt",
                "getUserByIdAndNameOrEmailAddress",
                "XMLHttpRequestEventTarget",
                "ORDER_STATUS_CHANGED_NOTIFICATION",
                "checkout.session.completed",
                "2026-12-30T14:02:11Z",
                "on 2026-12-30 and on 30-12-2026",
                "order 12345678",
                "1735689600000",
                "from 192.168.100.100",
                "version 10.24.3",
                "4111 1111 1111 1112",
                "internationalization-and-localization",
                "Thanks! Your invoice of 1200 EUR is paid.",
            })
    void whatLooksLikeNeitherStaysAsItIs(String text) {
        assertThat(Masks.mask(text)).isEqualTo(text);
    }

    @Test
    void ibanWhoseCheckDigitsAreWrongIsNoIban() {
        assertThat(Masks.mask("DE00 3704 0044 0532 0130 00")).doesNotContain(Masks.IBAN);
    }

    /**
     * Tokens as Postfly makes them for an acknowledgement: 32 random bytes in Base64url. One of
     * them in about 1,500 has no digit, and is a key by the case of its letters.
     */
    @Test
    void everyRandomTokenIsMasked() {
        Random random = new Random(20270101);
        for (int i = 0; i < 20_000; i++) {
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            String hex = HexFormat.of().formatHex(bytes, 0, 16);

            assertThat(Masks.mask("t " + token + " h " + hex)).isEqualTo("t [secret] h [secret]");
        }
    }

    /** A key without a digit is found by its letters, whose case is at random. */
    @Test
    void keyWithoutADigitIsMasked() {
        assertThat(Masks.mask("xQzPLMnvRTyuWSkjHGfdSAbcEERrtTYYuUIiOOPpaAS"))
                .isEqualTo(Masks.SECRET);
    }

    @Test
    void cardNumberHasTheFirstDigitOfANetwork() {
        assertThat(Masks.isCardNumber("4111111111111111")).isTrue();
        assertThat(Masks.isCardNumber("4111111111111112")).isFalse();
        // The check of Luhn is right, but the first digit is no network's.
        assertThat(Masks.isCardNumber("1111111111111117")).isFalse();
        assertThat(Masks.isCardNumber("411111111111")).isFalse();
    }
}
