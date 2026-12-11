package com.scout.backend.infrastructure.swipe;

import com.scout.backend.domain.swipe.SwipeFailure;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;

/** Per-process immutable-byte cache, downstream of per-request JDBC authorization. */
public final class CachedSwipePhotoObjects implements SwipePhotoObjects {
    private record Key(String path, String hash, int size) {}
    private record Entry(byte[] bytes, long expires) {}
    private final SwipePhotoObjects source;
    private final int budget;
    private final long ttl;
    private final LongSupplier clock;
    private final LinkedHashMap<Key, Entry> entries = new LinkedHashMap<>(16, .75f, true);
    private final Map<Key, CompletableFuture<byte[]>> loading = new HashMap<>();
    private int bytes;

    public CachedSwipePhotoObjects(SwipePhotoObjects source) {
        this(source, 16 * 1024 * 1024, Duration.ofMinutes(5), System::nanoTime);
    }
    CachedSwipePhotoObjects(SwipePhotoObjects source, int budget, Duration ttl, LongSupplier clock) {
        if (budget < 1 || ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("Invalid photo cache limits");
        this.source = source; this.budget = budget; this.ttl = ttl.toNanos(); this.clock = clock;
    }
    @Override public byte[] read(String path, String hash, int size) {
        if (hash == null || !hash.matches("[0-9a-f]{64}") || !("development/" + hash + ".jpg").equals(path)
                || size < 1 || size > 2097152) throw new SwipeFailure("storage_unavailable");
        var key = new Key(path, hash, size);
        CompletableFuture<byte[]> pending;
        boolean owner;
        synchronized (this) {
            long now = clock.getAsLong();
            var iterator = entries.values().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                if (now - entry.expires() >= 0) { bytes -= entry.bytes().length; iterator.remove(); }
            }
            var entry = entries.get(key);
            if (entry != null) return entry.bytes().clone();
            pending = loading.get(key);
            owner = pending == null;
            if (owner) {
                // Bound concurrent upstream downloads as well as retained memory.
                if (loading.size() >= 8) throw new SwipeFailure("storage_unavailable");
                pending = new CompletableFuture<>(); loading.put(key, pending);
            }
        }
        if (owner) {
            try {
                byte[] result = source.read(path, hash, size).clone();
                if (result.length != size) throw new SwipeFailure("storage_unavailable");
                synchronized (this) {
                    if (result.length <= budget) {
                        var iterator = entries.values().iterator();
                        while (bytes + result.length > budget || entries.size() >= 64) {
                            bytes -= iterator.next().bytes().length; iterator.remove();
                        }
                        entries.put(key, new Entry(result, clock.getAsLong() + ttl)); bytes += result.length;
                    }
                    pending.complete(result); loading.remove(key);
                }
            } catch (RuntimeException failure) {
                synchronized (this) { pending.completeExceptionally(failure); loading.remove(key); }
            }
        }
        try { return pending.get(16, TimeUnit.SECONDS).clone(); }
        catch (InterruptedException failure) { Thread.currentThread().interrupt(); throw new SwipeFailure("storage_unavailable"); }
        catch (ExecutionException | TimeoutException failure) { throw new SwipeFailure("storage_unavailable"); }
    }
}
