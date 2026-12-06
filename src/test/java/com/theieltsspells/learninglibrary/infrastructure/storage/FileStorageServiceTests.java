package com.theieltsspells.learninglibrary.infrastructure.storage;

import com.sun.net.httpserver.HttpServer;
import com.theieltsspells.shared.application.BusinessRuleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class FileStorageServiceTests {
    @Test
    void hostedUploadsUseDedicatedIngressWhileExistingObjectUrlsStayUnchanged() {
        var service = service("https://example-project.supabase.co");
        assertEquals(URI.create("https://example-project.storage.supabase.co/storage/v1/object/library/audio.mp3"),
                ReflectionTestUtils.invokeMethod(service, "uploadObjectUri", "library", "audio.mp3"));
        assertEquals(URI.create("https://example-project.supabase.co/storage/v1/object/library/audio.mp3"),
                ReflectionTestUtils.invokeMethod(service, "objectUri", "library", "audio.mp3"));
    }

    @Test
    void customSelfHostedAndAlreadyDirectEndpointsArePreserved() {
        for (String base : new String[]{"http://127.0.0.1:54321", "https://storage.example.test", "https://example-project.storage.supabase.co"}) {
            assertEquals(URI.create(base + "/storage/v1/object/library/audio.mp3"),
                    ReflectionTestUtils.invokeMethod(service(base), "uploadObjectUri", "library", "audio.mp3"));
        }
    }

    @Test
    void multipartAndByteUploadsPreserveBytesAndExistingReadContract() throws Exception {
        byte[] bytes = new byte[7 * 1024 * 1024];
        bytes[0] = 42;
        bytes[bytes.length - 1] = 17;
        var received = new AtomicReference<byte[]>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/storage/v1/object/library/audio.mp3", exchange -> {
            if (exchange.getRequestMethod().equals("POST")) {
                received.set(exchange.getRequestBody().readAllBytes());
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            } else {
                exchange.sendResponseHeaders(200, bytes.length);
                try (var output = exchange.getResponseBody()) { output.write(bytes); }
            }
        });
        server.start();
        try {
            var service = service("http://127.0.0.1:" + server.getAddress().getPort());
            var stored = service.storeInBucket("library", "audio.mp3",
                    new MockMultipartFile("file", "audio.mp3", "audio/mpeg", bytes));
            assertEquals("SUPABASE", stored.provider());
            assertEquals("library", stored.bucketName());
            assertEquals("audio.mp3", stored.objectPath());
            assertArrayEquals(bytes, received.get());
            received.set(null);
            service.storeBytesInBucket("library", "audio.mp3", bytes, "audio/mpeg");
            assertArrayEquals(bytes, received.get());
            try (var input = service.open(stored.provider(), stored.bucketName(), stored.objectPath())) {
                assertArrayEquals(bytes, input.readAllBytes());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void providerFailureDoesNotReturnFakeUploadSuccess() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/storage/v1/object/library/audio.mp3", exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.start();
        try {
            var service = service("http://127.0.0.1:" + server.getAddress().getPort());
            var failure = assertThrows(BusinessRuleException.class,
                    () -> service.storeBytesInBucket("library", "audio.mp3", new byte[]{1}, "audio/mpeg"));
            assertTrue(failure.getMessage().contains("503"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void existingLocalFilesRemainReadableWhenNewUploadsUseSupabase(@TempDir Path directory) throws Exception {
        var properties = new FileStorageProperties();
        properties.setProvider("SUPABASE");
        properties.setLocalDirectory(directory.toString());
        Files.write(directory.resolve("old.mp3"), new byte[]{4, 2});
        var service = new FileStorageService(properties, RestClient.builder());
        try (var input = service.open("LOCAL", null, "old.mp3")) {
            assertArrayEquals(new byte[]{4, 2}, input.readAllBytes());
        }
    }

    private FileStorageService service(String base) {
        var properties = new FileStorageProperties();
        properties.setProvider("SUPABASE");
        var service = new FileStorageService(properties, RestClient.builder());
        ReflectionTestUtils.setField(service, "supabaseUrl", base);
        ReflectionTestUtils.setField(service, "supabaseServiceRoleKey", "test-only-key");
        return service;
    }
}
