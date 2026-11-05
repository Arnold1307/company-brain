package dev.openbrain.identity.application;

import java.util.List;

public record UserPage(List<UserView> items, int page, int size, long total) {

    public UserPage {
        items = List.copyOf(items);
    }
}
