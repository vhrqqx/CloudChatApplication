package com.chatApp.cloudChat.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.time.Duration;

@Configuration
public class S3Config {

    @Bean
    @ConditionalOnProperty(name = "app.storage.type", havingValue = "s3")
    public S3Client s3Client(
            @Value("${app.storage.s3.region:}") String region,
            @Value("${app.storage.s3.access-key-id:}") String accessKeyId,
            @Value("${app.storage.s3.secret-access-key:}") String secretAccessKey,
            @Value("${app.storage.s3.session-token:}") String sessionToken) {

        if (region == null || region.isBlank()) {
            throw new IllegalStateException("app.storage.type=s3 but AWS_REGION is missing");
        }

        AwsCredentialsProvider credentialsProvider = resolveCredentialsProvider(
                accessKeyId, secretAccessKey, sessionToken);

        return S3Client.builder()
                .region(Region.of(region.trim()))
                .credentialsProvider(credentialsProvider)
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(5))
                        .socketTimeout(Duration.ofSeconds(60)))
                .overrideConfiguration(c -> c
                        .apiCallTimeout(Duration.ofSeconds(90))
                        .apiCallAttemptTimeout(Duration.ofSeconds(30)))
                .build();
    }

    private static AwsCredentialsProvider resolveCredentialsProvider(
            String accessKeyId, String secretAccessKey, String sessionToken) {
        boolean hasAccessKey = accessKeyId != null && !accessKeyId.isBlank();
        boolean hasSecretKey = secretAccessKey != null && !secretAccessKey.isBlank();

        if (hasAccessKey != hasSecretKey) {
            throw new IllegalStateException(
                    "app.storage.type=s3 requires both AWS_ACCESS_KEY_ID and AWS_SECRET_ACCESS_KEY when using static credentials");
        }

        if (hasAccessKey) {
            if (sessionToken != null && !sessionToken.isBlank()) {
                return StaticCredentialsProvider.create(AwsSessionCredentials.create(
                        accessKeyId.trim(), secretAccessKey.trim(), sessionToken.trim()));
            }
            return StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(accessKeyId.trim(), secretAccessKey.trim()));
        }

        // Default to the standard AWS provider chain (EC2 IAM Role, ECS Task Role, shared credentials).
        return DefaultCredentialsProvider.builder().build();
    }
}
