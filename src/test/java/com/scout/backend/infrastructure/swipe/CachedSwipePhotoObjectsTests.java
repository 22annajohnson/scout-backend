package com.scout.backend.infrastructure.swipe;

import com.scout.backend.domain.swipe.SwipeFailure;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class CachedSwipePhotoObjectsTests {
    private String hash(int id) { return "%064x".formatted(id); }
    private byte[] read(SwipePhotoObjects cache, int id) {return cache.read("development/"+hash(id)+".jpg",hash(id),4);}
    @Test void nineDemoPhotoReferencesFetchOnlyThreeUniqueImages() throws Exception {
        var images=new java.util.LinkedHashMap<String,byte[]>();
        for(int i=1;i<=3;i++) {
            byte[] image=java.nio.file.Files.readAllBytes(java.nio.file.Path.of("db/development/swipe-photos/photo-"+i+".jpg"));
            images.put(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(image)),image);
        }
        var calls=new AtomicInteger();var transferred=new AtomicLong();
        var cache=new CachedSwipePhotoObjects((path,hash,size)->{calls.incrementAndGet();transferred.addAndGet(size);return images.get(hash);});
        for(int candidate=0;candidate<3;candidate++) for(var image:images.entrySet())
            assertThat(cache.read("development/"+image.getKey()+".jpg",image.getKey(),image.getValue().length)).isEqualTo(image.getValue());
        assertThat(calls.get()).isEqualTo(3);
        assertThat(transferred.get()).isEqualTo(images.values().stream().mapToLong(image->image.length).sum());
    }
    @Test void repeatedObjectsShareBytesButCallersCannotMutateCache() {
        var calls=new AtomicInteger();
        var cache=new CachedSwipePhotoObjects((key,hash,size)->{calls.incrementAndGet();return new byte[]{1,2,3,4};});
        read(cache,1)[0]=99;
        assertThat(read(cache,1)).containsExactly((byte)1,(byte)2,(byte)3,(byte)4);
        assertThat(calls.get()).isEqualTo(1);
        assertThatThrownBy(()->cache.read("development/"+hash(1)+".jpg",hash(1),5)).hasMessage("storage_unavailable");
        assertThat(calls.get()).isEqualTo(2); // Size is part of the identity; a changed reference cannot reuse the entry.
    }
    @Test void byteBudgetUsesLeastRecentlyUsedEvictionAndExpiresEntries() {
        var calls=new AtomicInteger();var time=new AtomicLong();
        var cache=new CachedSwipePhotoObjects((key,hash,size)->{calls.incrementAndGet();return new byte[4];},8,Duration.ofSeconds(5),time::get);
        read(cache,1);read(cache,2);read(cache,1);read(cache,3);
        assertThat(calls.get()).isEqualTo(3);
        read(cache,1);assertThat(calls.get()).isEqualTo(3);
        read(cache,2);assertThat(calls.get()).isEqualTo(4);
        time.set(Duration.ofSeconds(5).toNanos());read(cache,2);assertThat(calls.get()).isEqualTo(5);
    }
    @Test void failuresAreNotCachedAndRetryCanSucceed() {
        var calls=new AtomicInteger();
        var cache=new CachedSwipePhotoObjects((key,hash,size)->{
            if(calls.incrementAndGet()==1)throw new SwipeFailure("storage_unavailable");return new byte[4];
        });
        assertThatThrownBy(()->read(cache,1)).hasMessage("storage_unavailable");
        read(cache,1);read(cache,1);assertThat(calls.get()).isEqualTo(2);
    }
    @Test void concurrentReadersDownloadOneObjectOnce() throws Exception {
        var calls=new AtomicInteger();var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        var cache=new CachedSwipePhotoObjects((key,hash,size)->{
            calls.incrementAndGet();entered.countDown();
            try {if(!release.await(5,TimeUnit.SECONDS))throw new AssertionError("Test gate timed out");}
            catch(InterruptedException failure){Thread.currentThread().interrupt();throw new SwipeFailure("storage_unavailable");}
            return new byte[4];
        });
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var first=executor.submit(()->read(cache,1));assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
            var second=executor.submit(()->read(cache,1));release.countDown();
            assertThat(first.get(5,TimeUnit.SECONDS)).hasSize(4);assertThat(second.get(5,TimeUnit.SECONDS)).hasSize(4);
            assertThat(calls.get()).isEqualTo(1);
        } finally {release.countDown();}
    }
    @Test void tinyObjectsAndConcurrentMissesHaveCountLimits() throws Exception {
        var calls=new AtomicInteger();
        var cache=new CachedSwipePhotoObjects((key,hash,size)->{calls.incrementAndGet();return new byte[4];});
        for(int i=1;i<=65;i++)read(cache,i);
        read(cache,1);assertThat(calls.get()).isEqualTo(66);
        var entered=new CountDownLatch(8);var release=new CountDownLatch(1);
        var busy=new CachedSwipePhotoObjects((key,hash,size)->{
            entered.countDown();try {if(!release.await(5,TimeUnit.SECONDS))throw new AssertionError("Test gate timed out");}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new SwipeFailure("storage_unavailable");}return new byte[4];
        });
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var pending=new java.util.ArrayList<Future<byte[]>>();
            for(int i=1;i<=8;i++){int id=i;pending.add(executor.submit(()->read(busy,id)));}
            assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(()->read(busy,9)).hasMessage("storage_unavailable");
            release.countDown();for(var result:pending)assertThat(result.get(5,TimeUnit.SECONDS)).hasSize(4);
            assertThat(read(busy,9)).hasSize(4);
        } finally {release.countDown();}
    }
}
