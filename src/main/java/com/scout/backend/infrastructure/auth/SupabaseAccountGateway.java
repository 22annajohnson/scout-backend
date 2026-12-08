package com.scout.backend.infrastructure.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scout.backend.domain.account.AccountAccessException;
import com.scout.backend.domain.account.AccountGateway;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import static com.scout.backend.domain.account.AccountAccessException.Reason.*;

/** Uses only the caller's bearer and publishable key. Never accepts a password or refresh token. */
public final class SupabaseAccountGateway implements AccountGateway {
    private final String projectUrl;
    private final String publishableKey;
    private final ObjectMapper mapper = new ObjectMapper();
    public SupabaseAccountGateway(String projectUrl, String publishableKey) {
        this.projectUrl = projectUrl;
        this.publishableKey = publishableKey;
    }
    @Override public Identity getCurrentUser(String accessToken) {
        if (projectUrl.isBlank() || publishableKey.isBlank()) throw new AccountAccessException(PROVIDER_UNAVAILABLE);
        HttpURLConnection connection = null;
        try {
            URI project = URI.create(projectUrl);
            boolean localTest = "http".equals(project.getScheme()) && "127.0.0.1".equals(project.getHost());
            if (!("https".equals(project.getScheme()) || localTest) || project.getHost() == null
                    || project.getUserInfo() != null || project.getQuery() != null || project.getFragment() != null
                    || !(project.getPath().isEmpty() || "/".equals(project.getPath())))
                throw new AccountAccessException(PROVIDER_UNAVAILABLE);
            connection = (HttpURLConnection) project.resolve("/auth/v1/user").toURL().openConnection();
            connection.setRequestMethod("GET");
            connection.setInstanceFollowRedirects(false); // Never forward bearer credentials to a redirect.
            connection.setConnectTimeout(2000);
            connection.setReadTimeout(2000);
            connection.setRequestProperty("Authorization", "Bearer " + accessToken);
            connection.setRequestProperty("apikey", publishableKey);
            connection.setRequestProperty("Accept", "application/json");
            int status = connection.getResponseCode();
            if (status == 401) throw new AccountAccessException(UNAUTHENTICATED);
            if (status == 403) throw new AccountAccessException(FORBIDDEN);
            if (status != 200) throw new AccountAccessException(PROVIDER_UNAVAILABLE);
            byte[] body;
            try (var input = connection.getInputStream()) { body = input.readNBytes(65537); }
            if (body.length > 65536) throw new AccountAccessException(PROVIDER_UNAVAILABLE);
            var user = mapper.readTree(body);
            if (user == null || !user.isObject() || !user.path("id").isTextual()
                    || !user.path("is_anonymous").isBoolean()) throw new AccountAccessException(PROVIDER_UNAVAILABLE);
            var id = UUID.fromString(user.path("id").asText());
            boolean confirmed = user.path("email_confirmed_at").isTextual();
            if (confirmed) Instant.parse(user.path("email_confirmed_at").asText());
            return new Identity(id, confirmed, user.path("is_anonymous").asBoolean());
        } catch (IOException | IllegalArgumentException | java.time.format.DateTimeParseException exception) {
            throw new AccountAccessException(PROVIDER_UNAVAILABLE);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
