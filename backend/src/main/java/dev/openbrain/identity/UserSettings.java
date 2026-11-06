package dev.openbrain.identity;

/** User-controlled onboarding and notification preferences. */
public record UserSettings(
        UserId userId,
        int step,
        boolean completed,
        WorkStyle workStyle,
        boolean usesObsidian,
        boolean notifyByEmail) {}
