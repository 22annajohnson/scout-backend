package com.scout.backend.infrastructure.swipe;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class SupabaseSwipePhotoObjectsTests {
    private final byte[] jpeg = {(byte)255,(byte)216,1,2,(byte)255,(byte)217};
    @Test void boundedPrivateDownloadRejectsRedirectsErrorsCorruptionAndWrongTypes() throws Exception {
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jpeg));
        var status = new AtomicInteger(200);
        var hits = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/", exchange -> {
            hits.incrementAndGet();
            assertThat(exchange.getRequestURI().getPath()).isEqualTo("/storage/v1/object/authenticated/scout-development-photos/development/"+hash+".jpg");
            assertThat(exchange.getRequestHeaders().getFirst("apikey")).isEqualTo("sb_secret_test");
            assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isNull();
            exchange.getResponseHeaders().set("Content-Type",status.get()==201 ? "text/html" : "image/jpeg");
            exchange.getResponseHeaders().set("Location","/must-not-follow");
            byte[] body = status.get()==202 ? new byte[100] : jpeg.clone();
            if (status.get()==203) body[2]=99;
            exchange.sendResponseHeaders(status.get()>=300 ? status.get() : 200,body.length);
            exchange.getResponseBody().write(body);exchange.close();
        });
        server.start();
        try {
            var storage = new SupabaseSwipePhotoObjects("http://127.0.0.1:"+server.getAddress().getPort(),"scout-development-photos","sb_secret_test",true);
            String key="development/"+hash+".jpg";
            assertThat(storage.read(key,hash,jpeg.length)).isEqualTo(jpeg);
            for(int code:new int[]{302,401,404,500,201,202,203}) {
                status.set(code);int before=hits.get();
                assertThatThrownBy(()->storage.read(key,hash,jpeg.length)).hasMessage("storage_unavailable");
                assertThat(hits.get()).isEqualTo(before+1);
            }
            int before=hits.get();
            assertThatThrownBy(()->storage.read("../secret",hash,jpeg.length)).hasMessage("storage_unavailable");
            assertThatThrownBy(()->storage.read(key,hash,2097153)).hasMessage("storage_unavailable");
            assertThat(hits.get()).isEqualTo(before);
            status.set(200);
            assertThatThrownBy(()->storage.read(key,hash,jpeg.length+1)).hasMessage("storage_unavailable");
        } finally {server.stop(0);}
    }
    @Test void deadlineAlsoBoundsAStalledResponseBody() throws Exception {
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jpeg));
        var release=new java.util.concurrent.CountDownLatch(1);
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/",exchange->{
            exchange.getResponseHeaders().set("Content-Type","image/jpeg");
            exchange.sendResponseHeaders(200,jpeg.length);exchange.getResponseBody().write(jpeg,0,1);exchange.getResponseBody().flush();
            try {release.await();} catch(InterruptedException ignored) {Thread.currentThread().interrupt();}
            finally {exchange.close();}
        });
        server.start();
        try {
            var storage=new SupabaseSwipePhotoObjects("http://127.0.0.1:"+server.getAddress().getPort(),"bucket","sb_secret_test",true);
            long started=System.nanoTime();
            assertThatThrownBy(()->storage.read("development/"+hash+".jpg",hash,jpeg.length)).hasMessage("storage_unavailable");
            assertThat(java.time.Duration.ofNanos(System.nanoTime()-started)).isLessThan(java.time.Duration.ofSeconds(20));
        } finally {release.countDown();server.stop(0);}
    }
    @Test void configRejectsArbitraryOriginsAndPublicKeys() {
        for(String url:new String[]{"http://project.supabase.co","https://evil.example","https://project.supabase.co@evil.example","https://project.supabase.co/other","https://project.supabase.co?secret=x"})
            assertThatThrownBy(()->new SupabaseSwipePhotoObjects(url,"scout-development-photos","sb_secret_test")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new SupabaseSwipePhotoObjects("https://project.supabase.co","../bucket","sb_secret_test")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new SupabaseSwipePhotoObjects("https://project.supabase.co","bucket","sb_publishable_test")).isInstanceOf(IllegalArgumentException.class);
    }
}
