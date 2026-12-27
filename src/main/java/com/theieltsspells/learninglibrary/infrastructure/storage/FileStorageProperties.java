package com.theieltsspells.learninglibrary.infrastructure.storage;

import lombok.Getter;
import lombok.Setter;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.model.GetParameterRequest;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.storage")
public class FileStorageProperties {
    private String provider = "LOCAL";
    private long maxUploadBytes = 52_428_800;
    private String localDirectory = "./data/uploads";
    private String supabaseBucket = "learning-library";
    private String r2Endpoint = "";
    private String r2Region = "auto";
    private String r2AccessKeyId = "";
    private String r2SecretAccessKey = "";
    private String r2Bucket = "theieltssells";
    private String r2SsmRegion = "ap-southeast-1";
    private String r2AccessKeyIdParameter = "/the-ielts-spells/prod/R2_ACCESS_KEY_ID";
    private String r2SecretAccessKeyParameter = "/the-ielts-spells/prod/R2_SECRET_ACCESS_KEY";

    @PostConstruct
    void loadR2CredentialsFromParameterStoreWhenNeeded() {
        if (!"R2".equalsIgnoreCase(provider)
                || (hasValue(r2AccessKeyId) && hasValue(r2SecretAccessKey))) {
            return;
        }

        try (SsmClient ssm = SsmClient.builder().region(Region.of(r2SsmRegion)).build()) {
            r2AccessKeyId = readSecureParameter(ssm, r2AccessKeyIdParameter);
            r2SecretAccessKey = readSecureParameter(ssm, r2SecretAccessKeyParameter);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("R2 is selected, but its credentials could not be loaded from AWS "
                    + "Systems Manager Parameter Store. Check the EC2 role permissions and R2 parameter paths.",
                    exception);
        }
    }

    private static String readSecureParameter(SsmClient ssm, String name) {
        var response = ssm.getParameter(GetParameterRequest.builder()
                .name(name)
                .withDecryption(true)
                .build());
        var parameter = response.parameter();
        if (parameter == null || !hasValue(parameter.value())) {
            throw new IllegalStateException("AWS Systems Manager returned an empty R2 credential parameter.");
        }
        return parameter.value();
    }

    private static boolean hasValue(String value) {
        return value != null && !value.isBlank();
    }
}
