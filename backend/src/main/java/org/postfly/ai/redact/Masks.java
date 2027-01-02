package org.postfly.ai.redact;

import java.math.BigInteger;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts a word in the place of what looks like personal data or a secret in a text, before the text
 * goes to a model: email addresses, phone numbers, card numbers, IBANs, JWTs, and long strings of
 * hex or Base64. A masked text can have more masked than it needed to, and that is meant: a number
 * that passes the check of a card number is masked, whatever it was.
 */
public final class Masks {

    static final String EMAIL = "[email]";
    static final String PHONE = "[phone]";
    static final String CARD = "[card]";
    static final String IBAN = "[iban]";
    static final String JWT = "[jwt]";
    static final String SECRET = "[secret]";

    private static final Pattern JWT_PATTERN =
            Pattern.compile("eyJ[A-Za-z0-9_-]{2,}\\.[A-Za-z0-9_-]{2,}\\.[A-Za-z0-9_-]*");

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}");

    /** Two letters of a country, two check digits, and the rest, maybe in groups of four. */
    private static final Pattern IBAN_PATTERN =
            Pattern.compile("(?<![A-Za-z0-9])[A-Z]{2}\\d{2}(?: ?[A-Z0-9]){11,30}(?![A-Za-z0-9])");

    /**
     * Digits, maybe with a plus in front and with spaces, dashes or brackets between them: what a
     * card number or a phone number can be written as. Not with dots, which an address of IPv4 and
     * a version have between their digits.
     */
    private static final Pattern DIGITS_PATTERN =
            Pattern.compile("(?<![\\w+])\\+?\\(?\\d(?:[ ()-]{0,2}\\d){7,18}(?!\\w)");

    /** A day, which has the look of a phone number that is written with dashes. */
    private static final Pattern DATE =
            Pattern.compile("\\d{4}-\\d{1,2}-\\d{1,2}(?!\\d)|\\d{1,2}-\\d{1,2}-\\d{4}(?!\\d)");

    /**
     * Long enough to be a key or a token: 24 characters of hex or Base64 and more, and the padding
     * of Base64 at the end.
     */
    private static final Pattern TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9+/_-]{24,}={0,2}");

    private static final Pattern TOKEN_PARTS = Pattern.compile("[+/_=-]+");

    private Masks() {}

    /** The text with a word in the place of each part that looks like personal data or a secret. */
    public static String mask(String text) {
        String masked = replace(JWT_PATTERN, text, found -> JWT);
        masked = replace(EMAIL_PATTERN, masked, found -> EMAIL);
        masked = replace(IBAN_PATTERN, masked, found -> isIban(found) ? IBAN : found);
        masked = replace(DIGITS_PATTERN, masked, Masks::digits);
        return replace(TOKEN_PATTERN, masked, found -> isToken(found) ? SECRET : found);
    }

    /**
     * Whether the digits can be the number of a card: 13 to 19 of them, the first one of a network
     * (2 to 6), and the check digit of Luhn's formula right. A time in milliseconds starts with 1.
     */
    static boolean isCardNumber(String digits) {
        return digits.length() >= 13
                && digits.length() <= 19
                && digits.charAt(0) >= '2'
                && digits.charAt(0) <= '6'
                && luhn(digits);
    }

    private static String digits(String found) {
        String digits = found.replaceAll("\\D", "");
        boolean separated = !digits.equals(found);
        if (isCardNumber(digits) && found.matches("\\d[\\d -]*")) {
            return CARD;
        }
        // A number without a plus or anything between its digits is more often an id or a time
        // than a phone number. A date has the look of a phone number written with dashes.
        boolean looksLikeAPhone =
                (found.startsWith("+") || separated)
                        && digits.length() >= 8
                        && digits.length() <= 15
                        && !DATE.matcher(found).lookingAt();
        return looksLikeAPhone ? PHONE : found;
    }

    /**
     * Whether a long run of the characters of hex and Base64 is a key or a token rather than words
     * and numbers, such as the parts of a path ({@code repos/Octocat/hello-world/issues/42}), a
     * name ({@code paymentIntentSucceededAt}) or a constant ({@code ORDER_STATUS_CHANGED}).
     *
     * <p>A run with a digit is a key when one of its parts of eight characters or more mixes
     * letters and digits, or has capitals after its first letter: the parts of a path are words and
     * numbers, and a shorter part is such as {@code v2}. A key without a digit has the case of its
     * letters at random: many capitals after capitals, or some and short runs of small letters.
     */
    private static boolean isToken(String found) {
        if (found.chars().anyMatch(Character::isDigit)) {
            for (String part : TOKEN_PARTS.split(found)) {
                if (part.length() >= 8 && isMixed(part)) {
                    return true;
                }
            }
            return false;
        }
        int capitalsAfterCapitals = 0;
        int smallLetters = 0;
        int smallRuns = 0;
        for (int i = 0; i < found.length(); i++) {
            char c = found.charAt(i);
            boolean afterCapital = i > 0 && Character.isUpperCase(found.charAt(i - 1));
            if (Character.isUpperCase(c) && afterCapital) {
                capitalsAfterCapitals++;
            }
            if (Character.isLowerCase(c)) {
                smallLetters++;
                if (i == 0 || !Character.isLowerCase(found.charAt(i - 1))) {
                    smallRuns++;
                }
            }
        }
        return capitalsAfterCapitals >= 3
                && smallRuns > 0
                && (capitalsAfterCapitals >= 6 || smallLetters < 3 * smallRuns);
    }

    private static boolean isMixed(String part) {
        boolean letter = part.chars().anyMatch(Character::isLetter);
        boolean digit = part.chars().anyMatch(Character::isDigit);
        boolean small = part.chars().anyMatch(Character::isLowerCase);
        boolean laterCapital = part.substring(1).chars().anyMatch(Character::isUpperCase);
        return letter && digit || small && laterCapital;
    }

    private static boolean isIban(String found) {
        String iban = found.replace(" ", "").toUpperCase(Locale.ROOT);
        String moved = iban.substring(4) + iban.substring(0, 4);
        StringBuilder digits = new StringBuilder();
        for (char c : moved.toCharArray()) {
            digits.append(Character.isDigit(c) ? String.valueOf(c) : String.valueOf(c - 'A' + 10));
        }
        return new BigInteger(digits.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
    }

    private static boolean luhn(String digits) {
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (twice) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            twice = !twice;
        }
        return sum % 10 == 0;
    }

    private static String replace(Pattern pattern, String text, Function<String, String> with) {
        Matcher matcher = pattern.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(
                    result, Matcher.quoteReplacement(with.apply(matcher.group())));
        }
        matcher.appendTail(result);
        return result.toString();
    }
}
