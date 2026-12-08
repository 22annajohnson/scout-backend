package com.scout.backend;

import com.scout.backend.domain.account.AccountAccessException;
import com.scout.backend.infrastructure.auth.SupabaseAccountGateway;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class AccountBoundaryTests {
    @Test void oversizedAndSlowProviderResponsesFailClosed() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var slow = new java.util.concurrent.atomic.AtomicBoolean(false);
        server.createContext("/auth/v1/user", exchange -> {
            if (slow.get()) {
                try { Thread.sleep(2500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            byte[] body = new byte[65537];
            java.util.Arrays.fill(body, (byte) 'x');
            try {
                exchange.sendResponseHeaders(200, body.length);
                try (var output = exchange.getResponseBody()) { output.write(body); }
            } catch (java.io.IOException expectedClientTimeout) { exchange.close(); }
        });
        server.start();
        try {
            var gateway = new SupabaseAccountGateway("http://127.0.0.1:" + server.getAddress().getPort(), "test-key");
            assertThatThrownBy(() -> gateway.getCurrentUser("opaque-test-token"))
                .isInstanceOf(AccountAccessException.class).hasMessage("PROVIDER_UNAVAILABLE");
            slow.set(true);
            assertThatThrownBy(() -> gateway.getCurrentUser("opaque-test-token"))
                .isInstanceOf(AccountAccessException.class).hasMessage("PROVIDER_UNAVAILABLE");
        } finally { server.stop(0); }
    }

    @Test void domainModuleHasNoPresentationPersistenceOrProviderImports() throws Exception {
        try (var sources = Files.walk(Path.of("src/main/java/com/scout/backend/domain"))) {
            for (var source : sources.filter(p -> p.toString().endsWith(".java")).toList()) {
                assertThat(Files.readString(source)).doesNotContain("com.scout.backend.presentation",
                    "com.scout.backend.infrastructure", "org.springframework", "java.sql", "java.net");
            }
        }
    }
    @Test void missingConfigurationAndUnsafeProviderUrlFailClosed() {
        for (String url : new String[] {"", "http://example.invalid", "https://example.invalid@other.invalid/path",
                "https://example.invalid?redirect=other", "file:///tmp/account"}) {
            assertThatThrownBy(() -> new SupabaseAccountGateway(url, "publishable-test").getCurrentUser("opaque-test-token"))
                .isInstanceOf(AccountAccessException.class).hasMessage("PROVIDER_UNAVAILABLE");
        }
        assertThatThrownBy(() -> new SupabaseAccountGateway("https://example.invalid", "").getCurrentUser("opaque"))
            .isInstanceOf(AccountAccessException.class).hasMessage("PROVIDER_UNAVAILABLE");
    }
}
