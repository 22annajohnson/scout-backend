package com.scout.backend.domain.account;

import java.util.UUID;

public interface AccountGateway {
    Identity getCurrentUser(String accessToken);
    record Identity(UUID id, boolean emailConfirmed, boolean anonymous) {}
}
