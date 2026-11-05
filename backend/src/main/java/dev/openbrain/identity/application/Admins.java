package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.application.IdentityException.Code;

/** Account management is for administrators only; checked in the use case, not only in the URL rules. */
final class Admins {

    private Admins() {}

    static void require(CurrentUser by) {
        if (by.role() != Role.ADMIN) {
            throw new IdentityException(Code.NOT_ALLOWED);
        }
    }
}
