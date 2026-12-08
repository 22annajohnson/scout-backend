package com.scout.backend.domain.account;

import java.util.UUID;
import static com.scout.backend.domain.account.AccountAccessException.Reason.*;

/** Domain entry point; presentation and persistence never decide account eligibility. */
public final class VerifiedAccountService {
    private final AccountGateway gateway;
    public VerifiedAccountService(AccountGateway gateway) { this.gateway = gateway; }
    public UUID requireVerifiedAccount(UUID tokenSubject, String accessToken) {
        var identity = gateway.getCurrentUser(accessToken);
        if (!tokenSubject.equals(identity.id())) throw new AccountAccessException(UNAUTHENTICATED);
        if (identity.anonymous() || !identity.emailConfirmed()) throw new AccountAccessException(FORBIDDEN);
        return identity.id();
    }
}
