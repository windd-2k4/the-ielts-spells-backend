package com.theieltsspells.testing.application;

import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.application.ConflictException;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.storage.FileStorage;
import com.theieltsspells.testing.application.dto.TestCollectionCoverResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TestCollectionCoverService {
    private static final long MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private final JdbcTemplate jdbc;
    private final FileStorage storage;
    @Value("${app.storage.supabase-bucket:learning-library}")
    private String supabaseBucket;

    public List<TestCollectionCoverResponse> list() {
        return jdbc.query("""
                select c.code, c.name, co.updated_at
                from public.test_catalog_collections c
                left join public.test_collection_covers co on co.collection = c.code
                order by c.sort_order, c.created_at, c.code
                """, (rs, row) -> response(rs.getString("code"), rs.getString("name"),
                rs.getObject("updated_at", OffsetDateTime.class)));
    }

    @Transactional
    public TestCollectionCoverResponse create(String rawName) {
        String name = rawName == null ? "" : rawName.trim().replaceAll("\\s+", " ");
        if (name.isBlank() || name.length() > 120) throw new BusinessRuleException("Tên bộ đề phải có từ 1 đến 120 ký tự");
        String code = "C" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        try {
            jdbc.update("""
                    insert into public.test_catalog_collections (code, name, sort_order)
                    values (?, ?, (select coalesce(max(sort_order), 0) + 10 from public.test_catalog_collections))
                    """, code, name);
        } catch (DuplicateKeyException exception) {
            throw new ConflictException("Tên bộ đề đã tồn tại");
        }
        return response(code, name, null);
    }

    public TestCollectionCoverResponse upload(String rawCollection, MultipartFile file) {
        String collection = collection(rawCollection);
        String contentType = validate(file);
        try {
            storage.storeBytesInBucket(supabaseBucket, path(collection), file.getBytes(), contentType);
        } catch (IOException exception) {
            throw new BusinessRuleException("Không thể đọc ảnh đại diện");
        }
        OffsetDateTime updatedAt = jdbc.queryForObject("""
                insert into public.test_collection_covers (collection, content_type, updated_at)
                values (?, ?, now())
                on conflict (collection) do update set content_type=excluded.content_type, updated_at=now()
                returning updated_at
                """, OffsetDateTime.class, collection, contentType);
        return response(collection, nameOf(collection), updatedAt);
    }

    public CoverContent open(String rawCollection) {
        String collection = collection(rawCollection);
        var types = jdbc.query("select content_type from public.test_collection_covers where collection=?",
                (rs, row) -> rs.getString(1), collection);
        if (types.isEmpty()) throw new ResourceNotFoundException("Bộ đề chưa có ảnh đại diện");
        return new CoverContent(storage.openDefault(path(collection)), MediaType.parseMediaType(types.getFirst()));
    }

    private TestCollectionCoverResponse response(String collection, String label, OffsetDateTime updatedAt) {
        return new TestCollectionCoverResponse(collection, label,
                updatedAt == null ? null : "/practice-collections/" + collection + "/cover?updated=" + updatedAt.toInstant().toEpochMilli(),
                updatedAt);
    }

    public String collection(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9_]{2,16}"))
            throw new BusinessRuleException("Bộ đề không hợp lệ");
        Integer count = jdbc.queryForObject(
                "select count(*) from public.test_catalog_collections where code=?", Integer.class, normalized);
        if (count == null || count == 0) throw new BusinessRuleException("Bộ đề không hợp lệ");
        return normalized;
    }

    private String nameOf(String collection) {
        return jdbc.queryForObject("select name from public.test_catalog_collections where code=?", String.class, collection);
    }

    private String validate(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new BusinessRuleException("Vui lòng chọn ảnh đại diện");
        if (file.getSize() > MAX_IMAGE_BYTES) throw new BusinessRuleException("Ảnh đại diện không được vượt quá 5 MB");
        String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!Set.of("image/png", "image/jpeg", "image/webp").contains(type))
            throw new BusinessRuleException("Ảnh đại diện chỉ hỗ trợ PNG, JPG hoặc WebP");
        try (InputStream input = file.getInputStream()) {
            byte[] header = input.readNBytes(12);
            boolean png = type.equals("image/png") && header.length >= 8
                    && (header[0] & 255) == 137 && header[1] == 80 && header[2] == 78 && header[3] == 71
                    && header[4] == 13 && header[5] == 10 && (header[6] & 255) == 26 && header[7] == 10;
            boolean jpeg = type.equals("image/jpeg") && header.length >= 3
                    && (header[0] & 255) == 255 && (header[1] & 255) == 216 && (header[2] & 255) == 255;
            boolean webp = type.equals("image/webp") && header.length >= 12
                    && new String(header, 0, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF")
                    && new String(header, 8, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("WEBP");
            if (!png && !jpeg && !webp) throw new BusinessRuleException("Nội dung ảnh không đúng định dạng");
        } catch (IOException exception) {
            throw new BusinessRuleException("Không thể đọc ảnh đại diện");
        }
        return type;
    }

    private String path(String collection) {
        return "testing/collection-covers/" + collection + "/cover";
    }

    public record CoverContent(InputStream inputStream, MediaType mediaType) {}
}
