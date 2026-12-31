package org.postfly.auth;

import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.postfly.common.InvalidInputException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Checks an email address and a password at a sign-in.
 *
 * <p>The answer says the same and takes as long whether the address is unknown or the password is
 * wrong, so that nobody can find out by asking which addresses have an account.
 */
@Service
class Credentials {

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final AdminAccounts accounts;

    /**
     * The hash of a password that nobody has. A password for an unknown address is checked against
     * it, which takes as long as checking the password of a user.
     */
    private final String hashOfNoPassword;

    Credentials(UserRepository users, PasswordEncoder passwords, AdminAccounts accounts) {
        this.users = users;
        this.passwords = passwords;
        this.accounts = accounts;
        this.hashOfNoPassword = passwords.encode(SessionToken.create());
    }

    /**
     * What a sign-in found.
     *
     * @param account the user whose address it named, or {@code null} if no account has it, or if
     *     the password was not checked because it is too long
     * @param matches whether the password is the one of the account
     */
    record Checked(@Nullable User account, boolean matches) {

        /** The user who signs in, if the address and the password are those of an account. */
        Optional<User> user() {
            return matches ? Optional.ofNullable(account) : Optional.empty();
        }
    }

    /**
     * Checks the address and the password, and finds the account of the address on the way.
     *
     * @throws InvalidInputException if the address or the password is missing, or if the address is
     *     none. That says nothing about who has an account.
     */
    Checked check(String email, String password) {
        String address = EmailAddress.normalize(email);
        PasswordRules.checkThatThereIsOne(password);
        if (PasswordRules.isTooLong(password)) {
            return new Checked(null, false);
        }
        User user = users.findByEmail(address).orElse(null);
        String hash = user == null ? hashOfNoPassword : user.getPasswordHash();
        boolean matches = passwords.matches(password, hash);
        if (user == null || !matches) {
            return new Checked(user, false);
        }
        if (passwords.upgradeEncoding(hash)) {
            accounts.renewHash(user.getId(), hash, password);
        }
        return new Checked(user, true);
    }
}
