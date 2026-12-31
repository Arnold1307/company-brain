package dev.openbrain.identity;

/** The signed-in person of the current request. Controllers receive it as a method parameter. */
public record CurrentUser(UserId id, String email, String name, Role role) {}
