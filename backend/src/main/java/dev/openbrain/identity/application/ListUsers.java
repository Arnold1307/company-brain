package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.application.port.AccountRepository;

/** Lists accounts page by page for administrators. */
public class ListUsers {

    public static final int MAX_PAGE_SIZE = 100;

    private final AccountRepository accounts;

    public ListUsers(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public UserPage list(CurrentUser by, int page, int size) {
        Admins.require(by);
        int safePage = Math.clamp(page, 0, 100_000);
        int safeSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        var items = accounts.page(safePage * safeSize, safeSize).stream().map(UserView::of).toList();
        return new UserPage(items, safePage, safeSize, accounts.count());
    }
}
