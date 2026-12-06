package com.theieltsspells.learninglibrary.infrastructure.storage;

import com.theieltsspells.learninglibrary.domain.LearningResourceFile;
import com.theieltsspells.shared.application.BusinessRuleException;
import com.theieltsspells.shared.storage.FileStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Map;

@Service
public class FileStorageService implements FileStorage {
    private final FileStorageProperties properties;
    private final RestClient httpClient;

    public FileStorageService(FileStorageProperties properties, RestClient.Builder restClientBuilder) {
        this.properties = properties;
        HttpClient jdkClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(60))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(jdkClient);
        factory.setReadTimeout(Duration.ofMinutes(10));
        this.httpClient = restClientBuilder
                .requestFactory(factory)
                .build();
    }

    @Value("${app.supabase.url:}")
    private String supabaseUrl;

    @Value("${app.supabase.service-role-key:}")
    private String supabaseServiceRoleKey;

    @Override
    public StoredFile store(String objectPath, MultipartFile file) {
        return storeInBucket(properties.getSupabaseBucket(), objectPath, file);
    }

    @Override
    public StoredFile storeInBucket(String bucketName, String objectPath, MultipartFile file) {
        validate(file);
        var provider = properties.getProvider().trim().toUpperCase(Locale.ROOT);
        return switch (provider) {
            case "LOCAL" -> storeLocal(objectPath, file);
            case "SUPABASE" -> storeSupabase(bucketName, objectPath, file);
            default -> throw new BusinessRuleException("FILE_STORAGE_PROVIDER chỉ hỗ trợ LOCAL hoặc SUPABASE");
        };
    }

    @Override
    public StoredFile storeBytesInBucket(String bucketName, String objectPath, byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0) throw new BusinessRuleException("Không thể lưu tệp rỗng");
        if (bytes.length > properties.getMaxUploadBytes()) {
            throw new BusinessRuleException("Tệp vượt quá dung lượng tối đa "
                    + (properties.getMaxUploadBytes() / 1_048_576) + " MB");
        }
        var provider = properties.getProvider().trim().toUpperCase(Locale.ROOT);
        return switch (provider) {
            case "LOCAL" -> storeLocalBytes(objectPath, bytes);
            case "SUPABASE" -> storeSupabaseBytes(bucketName, objectPath, bytes, contentType);
            default -> throw new BusinessRuleException("FILE_STORAGE_PROVIDER chỉ hỗ trợ LOCAL hoặc SUPABASE");
        };
    }

    public InputStream open(LearningResourceFile file) {
        return open(file.getStorageProvider(), file.getBucketName(), file.getObjectPath());
    }

    public SignedFileUrl createSignedUrl(LearningResourceFile file, Duration lifetime) {
        if (!"SUPABASE".equalsIgnoreCase(file.getStorageProvider())) {
            throw new BusinessRuleException("Signed URL chỉ áp dụng cho tệp trên Supabase Storage");
        }
        var key = requireSupabaseKey();
        var response = httpClient.post()
                .uri(signUri(file.getBucketName(), file.getObjectPath()))
                .header("Authorization", "Bearer " + key)
                .header("apikey", key)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("expiresIn", lifetime.toSeconds()))
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {});
        var rawUrl = response == null ? null : response.get("signedURL");
        if (rawUrl == null && response != null) rawUrl = response.get("signedUrl");
        if (rawUrl == null || rawUrl.toString().isBlank()) {
            throw new BusinessRuleException("Supabase Storage không trả về signed URL");
        }
        return new SignedFileUrl(absoluteSupabaseUrl(rawUrl.toString()), OffsetDateTime.now().plus(lifetime));
    }

    @Override
    public InputStream openDefault(String objectPath) {
        return openFromBucket(properties.getSupabaseBucket(), objectPath);
    }

    @Override
    public InputStream openFromBucket(String bucketName, String objectPath) {
        return open(properties.getProvider(), bucketName, objectPath);
    }

    public InputStream open(String storageProvider, String bucketName, String objectPath) {
        return switch (storageProvider.trim().toUpperCase(Locale.ROOT)) {
            case "LOCAL" -> openLocal(objectPath);
            case "SUPABASE" -> openSupabase(bucketName, objectPath);
            default -> throw new BusinessRuleException("Không nhận diện được nơi lưu tệp");
        };
    }

    public void delete(LearningResourceFile file) {
        try {
            if ("LOCAL".equals(file.getStorageProvider())) {
                Files.deleteIfExists(localPath(file.getObjectPath()));
                return;
            }
            if ("SUPABASE".equals(file.getStorageProvider())) {
                var key = requireSupabaseKey();
                var status = httpClient.delete()
                        .uri(objectUri(file.getBucketName(), file.getObjectPath()))
                        .header("Authorization", "Bearer " + key)
                        .header("apikey", key)
                        .exchange((request, response) -> response.getStatusCode().value());
                if (status >= 300 && status != 404) {
                    throw new BusinessRuleException("Không thể xóa tệp trên Supabase Storage");
                }
            }
        } catch (IOException | RestClientException exception) {
            throw new BusinessRuleException("Không thể xóa tệp lưu trữ: " + exception.getMessage());
        }
    }

    private StoredFile storeLocal(String objectPath, MultipartFile file) {
        try (InputStream input = file.getInputStream()) {
            var target = localPath(objectPath);
            Files.createDirectories(target.getParent());
            Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            return new StoredFile("LOCAL", null, objectPath);
        } catch (IOException exception) {
            throw new BusinessRuleException("Không thể lưu tệp trên máy phát triển");
        }
    }

    private StoredFile storeSupabase(String bucketName, String objectPath, MultipartFile file) {
        try {
            var body = file.getBytes();
            var key = requireSupabaseKey();
            var status = httpClient.post()
                    .uri(uploadObjectUri(bucketName, objectPath))
                    .header("Authorization", "Bearer " + key)
                    .header("apikey", key)
                    .header("x-upsert", "true")
                    .contentType(MediaType.parseMediaType(contentType(file)))
                    .body(body)
                    .exchange((request, response) -> response.getStatusCode().value());
            if (status < 200 || status >= 300) {
                throw new BusinessRuleException("Supabase Storage từ chối tải tệp lên: HTTP " + status);
            }
            return new StoredFile("SUPABASE", bucketName, objectPath);
        } catch (IOException | RestClientException exception) {
            throw new BusinessRuleException("Không thể tải tệp lên Supabase Storage: " + exception.getMessage());
        }
    }

    private StoredFile storeLocalBytes(String objectPath, byte[] bytes) {
        try {
            var target = localPath(objectPath);
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
            return new StoredFile("LOCAL", null, objectPath);
        } catch (IOException exception) {
            throw new BusinessRuleException("Không thể lưu tệp trên máy phát triển");
        }
    }

    private StoredFile storeSupabaseBytes(String bucketName, String objectPath, byte[] bytes, String contentType) {
        try {
            var key = requireSupabaseKey();
            var status = httpClient.post()
                    .uri(uploadObjectUri(bucketName, objectPath))
                    .header("Authorization", "Bearer " + key)
                    .header("apikey", key)
                    .header("x-upsert", "true")
                    .contentType(MediaType.parseMediaType(contentType == null || contentType.isBlank()
                            ? "application/octet-stream" : contentType))
                    .body(bytes)
                    .exchange((request, response) -> response.getStatusCode().value());
            if (status < 200 || status >= 300) {
                throw new BusinessRuleException("Supabase Storage từ chối tải tệp lên: HTTP " + status);
            }
            return new StoredFile("SUPABASE", bucketName, objectPath);
        } catch (RestClientException exception) {
            throw new BusinessRuleException("Không thể tải tệp lên Supabase Storage: " + exception.getMessage());
        }
    }

    private InputStream openLocal(String objectPath) {
        try {
            return Files.newInputStream(localPath(objectPath));
        } catch (IOException exception) {
            throw new BusinessRuleException("Tệp không còn tồn tại trong kho local");
        }
    }

    private InputStream openSupabase(String bucketName, String objectPath) {
        try {
            var key = requireSupabaseKey();
            var body = httpClient.get()
                    .uri(objectUri(bucketName, objectPath))
                    .header("Authorization", "Bearer " + key)
                    .header("apikey", key)
                    .retrieve()
                    .body(byte[].class);
            if (body == null) throw new BusinessRuleException("Supabase Storage trả về tệp rỗng");
            return new ByteArrayInputStream(body);
        } catch (RestClientException exception) {
            throw new BusinessRuleException("Không thể tải tệp từ Supabase Storage: " + exception.getMessage());
        }
    }

    private void validate(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new BusinessRuleException("Vui lòng chọn một tệp để tải lên");
        if (file.getSize() > properties.getMaxUploadBytes()) {
            throw new BusinessRuleException("Tệp vượt quá dung lượng tối đa " + (properties.getMaxUploadBytes() / 1_048_576) + " MB");
        }
    }

    private Path localPath(String objectPath) {
        var root = Path.of(properties.getLocalDirectory()).toAbsolutePath().normalize();
        var target = root.resolve(objectPath).normalize();
        if (!target.startsWith(root)) throw new BusinessRuleException("Đường dẫn tệp không hợp lệ");
        return target;
    }

    private URI objectUri(String bucket, String objectPath) {
        if (supabaseUrl == null || supabaseUrl.isBlank()) throw new BusinessRuleException("Chưa cấu hình SUPABASE_URL cho Storage");
        return URI.create(supabaseUrl.replaceAll("/$", "") + "/storage/v1/object/" + bucket + "/" + objectPath);
    }

    private URI uploadObjectUri(String bucket, String objectPath) {
        var original = objectUri(bucket, objectPath);
        // Hosted Storage has a dedicated upload ingress. Keep custom/self-hosted URLs
        // and every read/sign/delete request on their existing endpoints.
        String host = original.getHost();
        if ("https".equalsIgnoreCase(original.getScheme()) && host != null
                && host.matches("[a-z0-9-]+\\.supabase\\.co")) {
            return URI.create(original.toString().replaceFirst("\\.supabase\\.co(?=[:/])", ".storage.supabase.co"));
        }
        return original;
    }

    private URI signUri(String bucket, String objectPath) {
        if (supabaseUrl == null || supabaseUrl.isBlank()) throw new BusinessRuleException("Chưa cấu hình SUPABASE_URL cho Storage");
        return URI.create(supabaseUrl.replaceAll("/$", "") + "/storage/v1/object/sign/" + bucket + "/" + objectPath);
    }

    private String absoluteSupabaseUrl(String value) {
        if (value.startsWith("http://") || value.startsWith("https://")) return value;
        var base = supabaseUrl.replaceAll("/$", "");
        if (value.startsWith("/storage/v1/")) return base + value;
        return base + "/storage/v1" + (value.startsWith("/") ? value : "/" + value);
    }

    private String requireSupabaseKey() {
        if (supabaseServiceRoleKey == null || supabaseServiceRoleKey.isBlank()) {
            throw new BusinessRuleException("Chưa cấu hình SUPABASE_SERVICE_ROLE_KEY cho Storage");
        }
        return supabaseServiceRoleKey;
    }

    private String contentType(MultipartFile file) {
        return file.getContentType() == null || file.getContentType().isBlank()
                ? "application/octet-stream" : file.getContentType();
    }

    public record SignedFileUrl(String url, OffsetDateTime expiresAt) {}

}
