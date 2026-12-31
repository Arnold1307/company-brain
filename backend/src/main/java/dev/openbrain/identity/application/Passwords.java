package dev.openbrain.identity.application;

import dev.openbrain.identity.application.IdentityException.Code;
import dev.openbrain.identity.domain.PasswordPolicy;

/** Applies the password policy and maps its verdict to an error code. */
final class Passwords {

    private Passwords() {}

    /** Returns the normalized password or throws when the policy rejects it. */
    static String accepted(PasswordPolicy policy, String password) {
        PasswordPolicy.Result result = policy.check(password);
        if (result.problem() != null) {
            throw new IdentityException(switch (result.problem()) {
                case TOO_SHORT -> Code.PASSWORD_TOO_SHORT;
                case TOO_LONG -> Code.PASSWORD_TOO_LONG;
                case TOO_COMMON -> Code.PASSWORD_TOO_COMMON;
            });
        }
        return PasswordPolicy.normalize(password);
    }
}
