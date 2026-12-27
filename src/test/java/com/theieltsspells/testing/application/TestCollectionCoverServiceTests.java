package com.theieltsspells.testing.application;

import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.storage.FileStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestCollectionCoverServiceTests {
    @Mock JdbcTemplate jdbc;
    @Mock FileStorage storage;
    private TestCollectionCoverService service;

    @BeforeEach
    void setUp() {
        service = new TestCollectionCoverService(jdbc, storage);
        ReflectionTestUtils.setField(service, "supabaseBucket", "learning-library");
    }

    @Test
    void uploadStoresCoverAndReturnsVersionedUrl() throws IOException {
        var file = new MockMultipartFile("file", "cover.png", "image/png",
                new byte[]{(byte) 137, 80, 78, 71, 13, 10, 26, 10, 1});
        var updated = OffsetDateTime.parse("2026-12-18T12:00:00Z");
        doReturn(1).when(jdbc).queryForObject(any(String.class), eq(Integer.class), eq("FREE"));
        when(jdbc.queryForObject(any(String.class), eq(String.class), eq("FREE"))).thenReturn("Final Test");
        when(jdbc.queryForObject(any(String.class), eq(OffsetDateTime.class), eq("FREE"), eq("image/png")))
                .thenReturn(updated);

        var response = service.upload("free", file);

        assertEquals("FREE", response.collection());
        assertTrue(response.imageUrl().startsWith("/practice-collections/FREE/cover?updated="));
        verify(storage).storeBytesInBucket(eq("learning-library"), eq("testing/collection-covers/FREE/cover"),
                eq(file.getBytes()), eq("image/png"));
    }

    @Test
    void uploadRejectsFakeImageBeforeStorage() {
        var file = new MockMultipartFile("file", "cover.png", "image/png", "not a png".getBytes());
        doReturn(1).when(jdbc).queryForObject(any(String.class), eq(Integer.class), eq("VOL"));
        assertThrows(BusinessRuleException.class, () -> service.upload("VOL", file));
        verify(storage, never()).storeBytesInBucket(any(), anyString(), any(), anyString());
    }

    @Test
    void uploadRejectsUnknownCollection() {
        var file = new MockMultipartFile("file", "cover.png", "image/png", new byte[]{1});
        assertThrows(BusinessRuleException.class, () -> service.upload("OTHER", file));
        verify(storage, never()).storeBytesInBucket(any(), anyString(), any(), anyString());
    }
}
