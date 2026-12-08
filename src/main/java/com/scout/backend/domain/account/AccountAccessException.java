package com.scout.backend.domain.account;

/** Deliberately carries no provider response, bearer token or user input. */
public final class AccountAccessException extends RuntimeException {
    public enum Reason { UNAUTHENTICATED, FORBIDDEN, PROVIDER_UNAVAILABLE }
    private final Reason reason;
    public AccountAccessException(Reason reason) { super(reason.name()); this.reason = reason; }
    public Reason reason() { return reason; }
}
