package com.scout.backend;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ScoutBackendApplicationTests {
    private static final String USER = "0cb40591-a91d-451f-a27f-076b4792b3dd";
    private static final String ISSUER = "https://test-project.supabase.co/auth/v1";
    private static final ECKey KEY;
    private static volatile int providerStatus = 200;
    private static volatile String providerBody = "{\"id\":\"" + USER + "\",\"is_anonymous\":false,\"email_confirmed_at\":\"2026-01-01T00:00:00Z\"}";
    private static final java.util.concurrent.atomic.AtomicInteger redirected = new java.util.concurrent.atomic.AtomicInteger();
    private static final HttpServer JWKS;
    static {
        try {
            KEY = new ECKeyGenerator(Curve.P_256).keyID("test-key").generate();
            JWKS = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            JWKS.createContext("/jwks", exchange -> {
                byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (var output = exchange.getResponseBody()) { output.write(body); }
            });
            JWKS.createContext("/auth/v1/user", exchange -> {
                if (!"test-publishable".equals(exchange.getRequestHeaders().getFirst("apikey"))) {
                    exchange.sendResponseHeaders(401, -1); exchange.close(); return;
                }
                byte[] body = providerBody.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Location", "/redirect-target");
                exchange.sendResponseHeaders(providerStatus, body.length);
                try (var output = exchange.getResponseBody()) { output.write(body); }
            });
            JWKS.createContext("/redirect-target", exchange -> {
                redirected.incrementAndGet(); exchange.sendResponseHeaders(200, -1); exchange.close();
            });
            JWKS.start();
        } catch (Exception exception) { throw new ExceptionInInitializerError(exception); }
    }
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("scout.supabase.url", () -> "http://127.0.0.1:" + JWKS.getAddress().getPort());
        registry.add("scout.supabase.publishable-key", () -> "test-publishable");
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
            () -> "http://127.0.0.1:" + JWKS.getAddress().getPort() + "/jwks");
    }
    @AfterAll static void stopJwks() { JWKS.stop(0); }
    @Value("${local.server.port}") int port;
    private final HttpClient client = HttpClient.newHttpClient();

    @Test void componentRegistryNegotiatesSeparatelyAndFailsClosed() throws Exception {
        for(String components:java.util.List.of("presentation-tree-v1","unknown")) {
            var response=client.send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/v1/screens/auth/login"))
                .header("X-Scout-Capabilities","auth-recovery-v1").header("X-Scout-Components",components).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(components.equals("presentation-tree-v1")?200:426);
            if(response.statusCode()==200)assertThat(response.headers().firstValue("X-Scout-Components")).contains(components);
        }
        var legacy=client.send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/v1/screens/auth/login"))
            .header("X-Scout-Capabilities","auth-v1").header("X-Scout-Components","presentation-tree-v1").GET().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(legacy.statusCode()).isEqualTo(426);
    }
    private HttpResponse<String> get(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }
    @Test void profileRequiresVerifiedAccountBothCapabilitiesAndBoundedCommands() throws Exception {
        assertThat(get("/v1/profile",null).statusCode()).isEqualTo(401);
        assertThat(get("/v1/profile",validToken()).statusCode()).isEqualTo(426);
        var base=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/v1/profile"))
            .header("Authorization","Bearer "+validToken()).header("X-Scout-Capabilities","profile-builder-v1").header("X-Scout-Components","presentation-tree-v1");
        var response=client.send(base.GET().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(503);assertThat(response.body()).contains("storage_unavailable","fieldErrors");
        String original=providerBody;
        try {providerBody=original.replace(USER,"235317d9-9a65-40e5-8f4d-d0032d38a7b1");assertThat(client.send(base.GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);}
        finally{providerBody=original;}
        var invalid=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/v1/profile/actions"))
            .header("Authorization","Bearer "+validToken()).header("X-Scout-Capabilities","profile-builder-v1").header("X-Scout-Components","presentation-tree-v1").header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{}"));
        assertThat(client.send(invalid.build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(422);
    }
    @Test void gameRoutesRequireVerifiedSessionAndCapability()throws Exception{
        String path="/v1/matches/20000000-0000-4000-8000-000000000001/games";
        assertThat(get(path,null).statusCode()).isEqualTo(401);
        assertThat(get(path,validToken()).statusCode()).isEqualTo(426);
        for(String suffix:java.util.List.of("","/id/accept","/id/decline")){
            var post=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path+suffix))
                .header("Content-Type","application/json").header("X-Scout-Capabilities","games-v1")
                .POST(HttpRequest.BodyPublishers.ofString("{}"));
            assertThat(client.send(post.build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
            post.header("Authorization","Bearer "+validToken());
            assertThat(client.send(post.build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(503);
        }
    }
    @Test void messageRoutesRequireSessionAndCapabilityBeforeStorage() throws Exception {
        String path = "/v1/matches/20000000-0000-4000-8000-000000000001/messages";
        assertThat(get(path,null).statusCode()).isEqualTo(401);
        assertThat(get(path,validToken()).statusCode()).isEqualTo(426);
        var request = HttpRequest.newBuilder(URI.create("http://localhost:"+port+path))
            .header("Authorization","Bearer "+validToken()).header("X-Scout-Capabilities","messages-v1");
        assertThat(client.send(request.GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(426);
        request.header("X-Scout-Components","presentation-tree-v1");
        var response = client.send(request.GET().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).contains("storage_unavailable");
        for(String suffix : java.util.List.of("","/read")) {
            var post = HttpRequest.newBuilder(URI.create("http://localhost:"+port+path+suffix))
                .header("Content-Type","application/json").header("X-Scout-Capabilities","messages-v1")
                .POST(HttpRequest.BodyPublishers.ofString("{}"));
            assertThat(client.send(post.build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
            post.header("Authorization","Bearer "+validToken());
            assertThat(client.send(post.build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(422);
        }
    }
    @Test void messagingInboxReachesStorageInsteadOfRequiringUpgrade() throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/v1/matches"))
            .header("Authorization","Bearer "+validToken())
            .header("X-Scout-Components","presentation-tree-v1")
            .header("X-Scout-Capabilities","messages-v1").GET().build();
        // This test server has no database. Reaching storage proves negotiation succeeded.
        var result=client.send(request,HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).isEqualTo(503);
        assertThat(result.body()).contains("storage_unavailable");
    }
    @Test void inboxRequiresVerifiedIdentityAndExactCapability() throws Exception {
        for(String path:java.util.List.of("/v1/matches","/v1/matches/20000000-0000-4000-8000-000000000001","/v1/matches/20000000-0000-4000-8000-000000000001/photos/30000000-0000-4000-8000-000000000001")){
            assertThat(get(path,null).statusCode()).isEqualTo(401);
            assertThat(get(path,validToken()).statusCode()).isEqualTo(426);
            var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+path))
                .header("Authorization","Bearer "+validToken()).header("X-Scout-Capabilities","match-inbox-v1").GET().build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(503);assertThat(response.body()).contains("storage_unavailable");
            String original=providerBody;
            try{providerBody=original.replace(USER,"235317d9-9a65-40e5-8f4d-d0032d38a7b1");
                assertThat(client.send(request,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
            }finally{providerBody=original;}
        }
        var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/v1/matches/20000000-0000-4000-8000-000000000001/ack"))
            .header("Content-Type","application/json").header("X-Scout-Capabilities","match-inbox-v1")
            .POST(HttpRequest.BodyPublishers.ofString("{\"kind\":\"banner\",\"userId\":\"other\"}"));
        assertThat(client.send(request.build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        request.header("Authorization","Bearer "+validToken());
        assertThat(client.send(request.build(),HttpResponse.BodyHandlers.ofString()).body()).contains("invalid_input");
    }
    @Test void swipeRequiresVerifiedAccountCapabilityAndStorage() throws Exception {
        for (String path : java.util.List.of("/v1/swipe/candidates", "/v1/swipe/candidates/20000000-0000-4000-8000-000000000001/photos/30000000-0000-4000-8000-000000000001")) {
            assertThat(get(path, null).statusCode()).isEqualTo(401);
            var builder = HttpRequest.newBuilder(URI.create("http://localhost:"+port+path))
                .header("Authorization","Bearer "+validToken()).header("X-Scout-Capabilities","swipe-v1");
            assertThat(client.send(builder.GET().build(),HttpResponse.BodyHandlers.ofString()).body()).contains("storage_unavailable");
        }
        var request = HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/v1/swipe/actions"))
            .header("Content-Type","application/json").header("X-Scout-Capabilities","swipe-v1")
            .POST(HttpRequest.BodyPublishers.ofString("{}"));
        assertThat(client.send(request.build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        request.header("Authorization","Bearer "+validToken());
        assertThat(client.send(request.build(),HttpResponse.BodyHandlers.ofString()).body()).contains("invalid_input");
        String original = providerBody;
        try {
            providerBody = original.replace(USER,"235317d9-9a65-40e5-8f4d-d0032d38a7b1");
            assertThat(client.send(request.build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        } finally { providerBody = original; }
        assertThat(get("/v1/swipe/candidates",validToken()).statusCode()).isEqualTo(426);
    }
    @Test void onboardingRequiresCurrentVerifiedAccountAndConfiguredStorage() throws Exception {
        assertThat(get("/v1/onboarding",null).statusCode()).isEqualTo(401);
        for(String capability:java.util.List.of("onboarding-v1","onboarding-v2")) {
            var request=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/v1/onboarding"))
                .header("Authorization","Bearer "+validToken()).header("X-Scout-Capabilities",capability);
            var response=client.send(request.GET().build(),HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(503);assertThat(response.body()).contains("storage_unavailable");
            String original=providerBody;
            try {
                providerBody=original.replace(USER,"235317d9-9a65-40e5-8f4d-d0032d38a7b1");
                assertThat(client.send(request.GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
                providerBody=original.replace("false","true");
                assertThat(client.send(request.GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
            } finally { providerBody=original; }
        }
    }

    private String token(String issuer, String audience, String subject, String role,
                         Instant expiration, ECKey key) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(issuer).audience(audience)
            .subject(subject).claim("role", role).issueTime(new Date());
        if (expiration != null) claims.expirationTime(Date.from(expiration));
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256)
            .type(JOSEObjectType.JWT).keyID("test-key").build(), claims.build());
        jwt.sign(new ECDSASigner(key));
        return jwt.serialize();
    }
    private String validToken() throws Exception {
        return token(ISSUER, "authenticated", USER, "authenticated", Instant.now().plusSeconds(300), KEY);
    }
    @Test void verifiedAccountFailsClosedAndNeverFollowsProviderRedirects() throws Exception {
        String original = providerBody;
        try {
            assertThat(get("/v1/me", null).statusCode()).isEqualTo(401);
            var verified = get("/v1/me", validToken());
            assertThat(verified.statusCode()).isEqualTo(200);
            assertThat(verified.body()).contains(USER, "\"emailVerified\":true").doesNotContain("email_confirmed_at", "is_anonymous");
            assertThat(verified.headers().firstValue("Cache-Control").orElse("")).isEqualTo("no-store");
            providerBody = original.replace(USER, "235317d9-9a65-40e5-8f4d-d0032d38a7b1");
            assertThat(get("/v1/me", validToken()).statusCode()).isEqualTo(401);
            providerBody = original.replace("false", "true");
            assertThat(get("/v1/me", validToken()).statusCode()).isEqualTo(403);
            providerBody = original.replace("\"2026-01-01T00:00:00Z\"", "null");
            assertThat(get("/v1/me", validToken()).statusCode()).isEqualTo(403);
            providerBody = "invalid-provider-body";
            assertThat(get("/v1/me", validToken()).statusCode()).isEqualTo(503);
            providerBody = original;
            for (int status : new int[] {401, 403, 429, 500, 302}) {
                providerStatus = status;
                var response = get("/v1/me", validToken());
                assertThat(response.statusCode()).isEqualTo(status == 401 || status == 403 ? status : 503);
                assertThat(response.body()).doesNotContain("Bearer", "test-publishable", USER);
            }
            assertThat(redirected.get()).isZero();
        } finally { providerBody = original; providerStatus = 200; }
    }
    @Test void publicScreenMatchesGoldenAndIsNeverCached() throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/screens/auth/login"))
            .header("X-Scout-Capabilities", "auth-v1").GET().build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control").orElse("")).isEqualTo("no-store");
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var actual = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(response.body());
        assertThat(actual.path("requestId").asText()).matches("[a-f0-9-]{36}");
        actual.put("requestId", "fixture-auth-login-v1");
        var golden = mapper.readTree(getClass().getResourceAsStream("/contracts/v1/fixtures/auth-login.json"));
        assertThat(actual).isEqualTo(golden);
    }
    @Test void composablePublicScreenDoesNotTrustClaimedPrivateContext() throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                + "/v1/screens/auth/login?userId=" + USER + "&onboarding=COMPLETE&entitlements=RESUME_ONBOARDING"))
            .header("X-Scout-Capabilities", "auth-composition-v1")
            .header("Authorization", "Bearer " + validToken())
            .header("X-Scout-Onboarding-State", "COMPLETE").GET().build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control").orElse("")).isEqualTo("no-store");
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var actual = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(response.body());
        actual.put("requestId", "fixture-composition-v1");
        new com.scout.backend.presentation.ScreenContract().validateComposition(actual);
        assertThat(actual.at("/components/0/parameters/requiredNativeState").asText()).isEqualTo("public");
        assertThat(actual.findValuesAsText("item")).contains("AuthForm", "AuthStack");
        assertThat(actual.findValuesAsText("operation")).containsExactly("auth.signIn");
        assertThat(response.body()).doesNotContain(USER, "sessionVerified", "auth.onboarding.complete");
    }
    @Test void styledCapabilityServesTypedPresentationGolden() throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/screens/auth/login"))
            .header("X-Scout-Capabilities", "auth-composition-v2").GET().build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control").orElse("")).isEqualTo("no-store");
        var actual = (com.fasterxml.jackson.databind.node.ObjectNode)new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.body());
        actual.put("requestId", "fixture-presentation-v2");
        assertThat(actual).isEqualTo(Fixtures.read("/contracts/composition-v2/fixtures/default.json"));
    }
    @Test void screenRequiresSupportedCapabilityAndDeniesCredentialPosts() throws Exception {
        assertThat(get("/v1/screens/auth/login", null).statusCode()).isEqualTo(426);
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/screens/auth/login"))
            .header("X-Scout-Capabilities", "unknown-v9").GET().build();
        assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(426);
        var post = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/screens/auth/login"))
            .header("Authorization", "Bearer " + validToken()).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"password\":\"never-send\"}")).build();
        assertThat(client.send(post, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
    }
    @Test void rejectsMissingAudienceWithoutValidatorException() throws Exception {
        var response = get("/v1/session", token(ISSUER, null, USER, "authenticated", Instant.now().plusSeconds(300), KEY));
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("WWW-Authenticate").orElse("")).contains("invalid_token");
    }
    @Test void healthIsPublicAndDoesNotExposeDetails() throws Exception {
        var response = get("/actuator/health", null);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("UP").doesNotContain("components", "details");
    }
    @Test void sessionRequiresBearerToken() throws Exception {
        assertThat(get("/v1/session", null).statusCode()).isEqualTo(401);
        assertThat(get("/v1/session", "malformed").statusCode()).isEqualTo(401);
    }
    @Test void signedSupabaseTokenReturnsOnlyUserIdWithoutSessionCookie() throws Exception {
        var response = get("/v1/session", validToken());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("{\"userId\":\"" + USER + "\"}");
        assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
    }
    @Test void rejectsWrongIssuerAudienceExpiredAndMissingExpiry() throws Exception {
        var future = Instant.now().plusSeconds(300);
        for (String token : new String[] {
            token("https://other.supabase.co/auth/v1", "authenticated", USER, "authenticated", future, KEY),
            token(ISSUER, "other", USER, "authenticated", future, KEY),
            token(ISSUER, "authenticated", USER, "authenticated", Instant.now().minusSeconds(300), KEY),
            token(ISSUER, "authenticated", USER, "authenticated", null, KEY)
        }) assertThat(get("/v1/session", token).statusCode()).isEqualTo(401);
    }
    @Test void rejectsServiceKeysAndMissingOrInvalidUser() throws Exception {
        for (String subject : new String[] {null, "not-a-user", USER}) {
            var token = token(ISSUER, "authenticated", subject,
                USER.equals(subject) ? "service_role" : "authenticated", Instant.now().plusSeconds(300), KEY);
            assertThat(get("/v1/session", token).statusCode()).isEqualTo(401);
        }
    }
    @Test void rejectsIncorrectSignature() throws Exception {
        var otherKey = new ECKeyGenerator(Curve.P_256).generate();
        assertThat(get("/v1/session", token(ISSUER, "authenticated", USER, "authenticated",
            Instant.now().plusSeconds(300), otherKey)).statusCode()).isEqualTo(401);
    }
    @Test void signupAndConfirmationRequireNegotiationAndIgnoreClaimedNativeState() throws Exception {
        for (String capability : new String[]{"auth-flow-v1", "auth-flow-v2"})
        for (String screen : new String[]{"login", "createAccount", "verifyEmail"}) {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/screens/auth/" + screen
                    + "?email=untrusted&emailVerified=true&requiredNativeState=sessionVerified"))
                .header("X-Scout-Capabilities", capability).header("X-Scout-User-Id", USER).GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
            var tree = new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.body());
            var contract = new com.scout.backend.presentation.ScreenContract();
            if (capability.equals("auth-flow-v2")) contract.validateAuthMessages(tree);
            else contract.validateAuthFlow(tree);
            assertThat(tree.at("/components/0/parameters").has("messages")).isEqualTo(capability.equals("auth-flow-v2"));
            assertThat(response.body()).doesNotContain(USER, "untrusted", "emailVerified");
            assertThat(tree.at("/components/0/parameters/requiredNativeState").asText())
                .isEqualTo(screen.equals("verifyEmail") ? "confirmationPending" : "public");
        }
        for (String capability : new String[]{"auth-v1", "auth-composition-v1", "auth-composition-v2", "auth-v2"}) {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/screens/auth/createAccount"))
                .header("X-Scout-Capabilities", capability).GET().build();
            assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(426);
        }
        assertThat(get("/v1/screens/auth/unknownRecovery", validToken()).statusCode()).isEqualTo(403);
        var write = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/screens/auth/createAccount"))
            .header("Authorization", "Bearer " + validToken()).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"password\":\"forbidden\"}")).build();
        assertThat(client.send(write, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
    }
    @Test void recoveryScreensIgnoreClientProofAndRejectOldCapabilitiesAndWrites() throws Exception {
        for (String screen : new String[]{"forgotPassword", "resetRequested", "newPassword", "passwordUpdated", "recoveryExpired"}) {
            var uri=URI.create("http://localhost:"+port+"/v1/screens/auth/"+screen+"?recoveryAuthorized=true&email=untrusted");
            var request=HttpRequest.newBuilder(uri).header("X-Scout-Capabilities","auth-recovery-v1").GET().build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
            assertThat(response.body()).doesNotContain("untrusted","recoveryAuthorized");
            var tree=new com.fasterxml.jackson.databind.ObjectMapper().readTree(response.body());
            new com.scout.backend.presentation.ScreenContract().validateRecovery(tree);
            for(String cap:new String[]{"auth-flow-v2","auth-flow-v1","auth-composition-v2","auth-composition-v1","auth-v1"}) {
                var old=HttpRequest.newBuilder(uri).header("X-Scout-Capabilities",cap).GET().build();
                assertThat(client.send(old,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(426);
            }
            var write=HttpRequest.newBuilder(uri).header("Authorization","Bearer "+validToken()).POST(HttpRequest.BodyPublishers.ofString("{}" )).build();
            assertThat(client.send(write,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
        }
    }
    @Test void unrelatedRoutesAreDeniedEvenWithValidToken() throws Exception {
        assertThat(get("/actuator/env", validToken()).statusCode()).isEqualTo(403);
        assertThat(get("/v1/tabs/swipe", validToken()).statusCode()).isEqualTo(403);
    }
}
