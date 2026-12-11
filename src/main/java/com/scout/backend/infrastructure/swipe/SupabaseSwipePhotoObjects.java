package com.scout.backend.infrastructure.swipe;

import com.scout.backend.domain.swipe.SwipeFailure;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow;

/** Fixed-origin private Storage proxy. Never forwards the mobile bearer or follows redirects. */
public final class SupabaseSwipePhotoObjects implements SwipePhotoObjects {
    private final URI base;
    private final String secret;
    private final HttpClient client;
    public SupabaseSwipePhotoObjects(String projectUrl, String bucket, String secret) {
        this(projectUrl, bucket, secret, false);
    }
    // Package-private loopback option for offline HTTP tests only.
    SupabaseSwipePhotoObjects(String projectUrl, String bucket, String secret, boolean loopback) {
        URI project = URI.create(projectUrl);
        boolean local = loopback && "http".equals(project.getScheme()) && "127.0.0.1".equals(project.getHost());
        if ((!local && (!"https".equals(project.getScheme()) || project.getHost() == null
                || !project.getHost().matches("[a-z0-9]+\\.supabase\\.co") || project.getPort() != -1))
                || project.getRawUserInfo() != null || project.getRawQuery() != null || project.getRawFragment() != null
                || !List.of("", "/").contains(project.getPath()) || !bucket.matches("[a-z0-9][a-z0-9-]{0,62}")
                || !secret.startsWith("sb_secret_") || secret.contains("\n") || secret.contains("\r"))
            throw new IllegalArgumentException("Invalid private photo storage configuration");
        this.base = URI.create(projectUrl.replaceAll("/$", "") + "/storage/v1/object/authenticated/" + bucket + "/");
        this.secret = secret;
        this.client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5)).build();
    }
    @Override public byte[] read(String key, String hash, int size) {
        if (hash == null || !hash.matches("[0-9a-f]{64}") || !("development/" + hash + ".jpg").equals(key)
                || size < 1 || size > 2097152) throw new SwipeFailure("storage_unavailable");
        try {
            var request = HttpRequest.newBuilder(base.resolve(key)).timeout(Duration.ofSeconds(15))
                .header("apikey", secret).header("Accept", "image/jpeg").GET().build();
            var pending = client.sendAsync(request, ignored -> new LimitedBody(size));
            HttpResponse<byte[]> response;
            try { response = pending.get(15, TimeUnit.SECONDS); }
            finally { if (!pending.isDone()) pending.cancel(true); }
            byte[] bytes = response.body();
            if (response.statusCode() != 200 || !response.headers().firstValue("Content-Type").orElse("")
                    .split(";", 2)[0].equalsIgnoreCase("image/jpeg") || bytes.length != size || bytes.length < 4
                    || bytes[0] != (byte)0xff || bytes[1] != (byte)0xd8
                    || !HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(hash))
                throw new SwipeFailure("storage_unavailable");
            return bytes;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt(); throw new SwipeFailure("storage_unavailable");
        } catch (Exception failure) { throw new SwipeFailure("storage_unavailable"); }
    }
    /** Bound bytes before allocation; request timeout covers completion of this subscriber. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
        private final int limit;
        private int count;
        private Flow.Subscription subscription;
        private boolean failed;
        LimitedBody(int limit) { this.limit = limit; }
        public CompletionStage<byte[]> getBody() { return delegate.getBody(); }
        public void onSubscribe(Flow.Subscription subscription) { this.subscription = subscription; delegate.onSubscribe(subscription); }
        public void onNext(List<ByteBuffer> items) {
            if (failed) return;
            for (var item : items) {
                if (item.remaining() > limit - count) {
                    failed = true; subscription.cancel(); delegate.onError(new IllegalStateException("Photo exceeds limit")); return;
                }
                count += item.remaining();
            }
            delegate.onNext(items);
        }
        public void onError(Throwable failure) { if (!failed) delegate.onError(failure); }
        public void onComplete() { if (!failed) delegate.onComplete(); }
    }
}
