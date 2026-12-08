package com.scout.backend.infrastructure.auth;

import com.scout.backend.domain.account.AccountGateway;
import com.scout.backend.domain.account.VerifiedAccountService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AccountConfiguration {
    @Bean AccountGateway accountGateway(@Value("${scout.supabase.url:}") String url,
            @Value("${scout.supabase.publishable-key:}") String key) {
        return new SupabaseAccountGateway(url, key);
    }
    @Bean VerifiedAccountService verifiedAccountService(AccountGateway gateway) {
        return new VerifiedAccountService(gateway);
    }
}
