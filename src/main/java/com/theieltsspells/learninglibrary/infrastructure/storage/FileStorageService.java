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
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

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
    private final S3Client r2Client;
    private final S3Presigner r2Presigner;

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
        if (hasR2Credentials(properties)) {
            var credentials = StaticCredentialsProvider.create(AwsBasicCredentials.create(
                    properties.getR2AccessKeyId(), properties.getR2SecretAccessKey()));
            var endpoint = URI.create(properties.getR2Endpoint());
            var region = Region.of(properties.getR2Region());
            // R2 rejects the AWS Java SDK's default chunked upload encoding.
            var s3Configuration = S3Configuration.builder()
                    .pathStyleAccessEnabled(true)
                    .chunkedEncodingEnabled(false)
                    .build();
            this.r2Client = S3Client.builder()
                    .endpointOverride(endpoint)
                    .region(region)
                    .credentialsProvider(credentials)
                    .serviceConfiguration(s3Configuration)
                    .build();
            this.r2Presigner = S3Presigner.builder()
                    .endpointOverride(endpoint)
                    .region(region)
                    .credentialsProvider(credentials)
                    .serviceConfiguration(s3Configuration)
                    .build();
        } else {
            this.r2Client = null;
            this.r2Presigner = null;
        }
    }

    @Value("${app.supabase.url:}")
    private String supabaseUrl;

    @Value("${app.supabase.service-role-key:}")
    private String supabaseServiceRoleKey;

    @Override
    public StoredFile store(String objectPath, MultipartFile file) {
        return storeInBucket(defaultBucket(), objectPath, file);
    }

    @Override
    public StoredFile storeInBucket(String bucketName, String objectPath, MultipartFile file) {
        validate(file);
        var provider = properties.getProvider().trim().toUpperCase(Locale.ROOT);
        return switch (provider) {
            case "LOCAL" -> storeLocal(objectPath, file);
            case "SUPABASE" -> storeSupabase(bucketName, objectPath, file);
            case "R2" -> storeR2(properties.getR2Bucket(), objectPath, file);
            default -> throw new BusinessRuleException("FILE_STORAGE_PROVIDER chỉ hỗ trợ LOCAL, SUPABASE hoặc R2");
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
            case "R2" -> storeR2Bytes(properties.getR2Bucket(), objectPath, bytes, contentType);
            default -> throw new BusinessRuleException("FILE_STORAGE_PROVIDER chỉ hỗ trợ LOCAL, SUPABASE hoặc R2");
        };
    }

    public InputStream open(LearningResourceFile file) {
        return open(file.getStorageProvider(), file.getBucketName(), file.getObjectPath());
    }

    public SignedFileUrl createSignedUrl(LearningResourceFile file, Duration lifetime) {
        if ("R2".equalsIgnoreCase(file.getStorageProvider())) {
            var presigner = requireR2Presigner();
            var request = GetObjectRequest.builder()
                    .bucket(effectiveBucket("R2", file.getBucketName()))
                    .key(file.getObjectPath())
                    .responseContentType(file.getMimeType())
                    .build();
            var presignRequest = GetObjectPresignRequest.builder()
                    .signatureDuration(lifetime)
                    .getObjectRequest(request)
                    .build();
            PresignedGetObjectRequest signed = presigner.presignGetObject(presignRequest);
            return new SignedFileUrl(signed.url().toString(), OffsetDateTime.now().plus(lifetime));
        }
        if (!"SUPABASE".equalsIgnoreCase(file.getStorageProvider())) {
            throw new BusinessRuleException("Signed URL chỉ áp dụng cho tệp trên Supabase Storage hoặc R2");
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
        return openFromBucket(defaultBucket(), objectPath);
    }

    @Override
    public InputStream openFromBucket(String bucketName, String objectPath) {
        return open(properties.getProvider(), bucketName, objectPath);
    }

    public InputStream open(String storageProvider, String bucketName, String objectPath) {
        return switch (storageProvider.trim().toUpperCase(Locale.ROOT)) {
            case "LOCAL" -> openLocal(objectPath);
            case "SUPABASE" -> openSupabase(bucketName, objectPath);
            case "R2" -> openR2(effectiveBucket("R2", bucketName), objectPath);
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
                return;
            }
            if ("R2".equalsIgnoreCase(file.getStorageProvider())) {
                requireR2Client().deleteObject(DeleteObjectRequest.builder()
                        .bucket(effectiveBucket("R2", file.getBucketName()))
                        .key(file.getObjectPath())
                        .build());
            }
        } catch (IOException | RuntimeException exception) {
            throw new BusinessRuleException("Không thể xóa tệp lưu trữ: " + exception.getMessage());
        }
    }

    private StoredFile storeR2(String bucketName, String objectPath, MultipartFile file) {
        try {
            byte[] bytes = file.getBytes();
            requireR2Client().putObject(PutObjectRequest.builder()
                            .bucket(bucketName)
                            .key(objectPath)
                            .contentType(contentType(file))
                            .build(),
                    RequestBody.fromBytes(bytes));
            return new StoredFile("R2", bucketName, objectPath);
        } catch (IOException | RuntimeException exception) {
            throw new BusinessRuleException("Không thể tải tệp lên Cloudflare R2: " + exception.getMessage());
        }
    }

    private StoredFile storeR2Bytes(String bucketName, String objectPath, byte[] bytes, String contentType) {
        try {
            requireR2Client().putObject(PutObjectRequest.builder()
                            .bucket(bucketName)
                            .key(objectPath)
                            .contentType(contentType == null || contentType.isBlank()
                                    ? "application/octet-stream" : contentType)
                            .build(),
                    RequestBody.fromBytes(bytes));
            return new StoredFile("R2", bucketName, objectPath);
        } catch (RuntimeException exception) {
            throw new BusinessRuleException("Không thể tải tệp lên Cloudflare R2: " + exception.getMessage());
        }
    }

    private InputStream openR2(String bucketName, String objectPath) {
        try {
            return requireR2Client().getObject(GetObjectRequest.builder()
                    .bucket(bucketName)
                    .key(objectPath)
                    .build());
        } catch (RuntimeException exception) {
            throw new BusinessRuleException("Không thể tải tệp từ Cloudflare R2: " + exception.getMessage());
        }
    }

    private String defaultBucket() {
        return "R2".equalsIgnoreCase(properties.getProvider())
                ? properties.getR2Bucket() : properties.getSupabaseBucket();
    }

    private String effectiveBucket(String provider, String bucketName) {
        return bucketName == null || bucketName.isBlank()
                ? ("R2".equalsIgnoreCase(provider) ? properties.getR2Bucket() : properties.getSupabaseBucket())
                : bucketName;
    }

    private static boolean hasR2Credentials(FileStorageProperties properties) {
        return properties.getR2Endpoint() != null && !properties.getR2Endpoint().isBlank()
                && properties.getR2AccessKeyId() != null && !properties.getR2AccessKeyId().isBlank()
                && properties.getR2SecretAccessKey() != null && !properties.getR2SecretAccessKey().isBlank();
    }

    private S3Client requireR2Client() {
        if (r2Client == null) {
            throw new BusinessRuleException("Chưa cấu hình R2_ENDPOINT, R2_ACCESS_KEY_ID và R2_SECRET_ACCESS_KEY");
        }
        return r2Client;
    }

    private S3Presigner requireR2Presigner() {
        if (r2Presigner == null) {
            throw new BusinessRuleException("Chưa cấu hình R2_ENDPOINT, R2_ACCESS_KEY_ID và R2_SECRET_ACCESS_KEY");
        }
        return r2Presigner;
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
