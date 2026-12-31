package dev.openbrain.identity.application;

import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.application.port.AccountRepository.LinkPurpose;
import dev.openbrain.identity.domain.LinkToken;
import java.time.Duration;
import java.time.Instant;

/** Issues one-time links valid for {@link #VALIDITY}. Stores only the hash; earlier open links of the account die. */
final class OneTimeLinks {

    static final Duration VALIDITY = Duration.ofHours(72);
    static final String PATH = "/konto-einrichten?token=";

    private final AccountRepository accounts;
    private final String publicUrl;

    OneTimeLinks(AccountRepository accounts, String publicUrl) {
        this.accounts = accounts;
        this.publicUrl = publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
    }

    String issue(UserId user, LinkPurpose purpose, Instant now) {
        accounts.voidLinks(user, now);
        LinkToken token = LinkToken.generate();
        accounts.insertLink(user, token.hash(), purpose, now.plus(VALIDITY), now);
        return publicUrl + PATH + token.value();
    }
}
