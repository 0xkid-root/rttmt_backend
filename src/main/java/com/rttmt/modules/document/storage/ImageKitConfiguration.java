package com.rttmt.modules.document.storage;

import io.imagekit.client.ImageKitClient;
import io.imagekit.client.okhttp.ImageKitOkHttpClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * ImageKit shared singleton client. Credentials server-side only. Not created
 * per request. No token printed. No public URLs for private docs.
 */
@Configuration
@EnableConfigurationProperties(ImageKitProperties.class)
public class ImageKitConfiguration {

    @Bean
    public ImageKitClient imageKitClient(ImageKitProperties properties) {
        // Official ImageKit Java SDK. Singleton; no per-request construction. No secrets logged.
        return ImageKitOkHttpClient.builder()
                .privateKey(safe(properties.getPrivateKey()))
                .build();
    }

    private static String safe(String v) { return v == null ? "" : v; }
}
