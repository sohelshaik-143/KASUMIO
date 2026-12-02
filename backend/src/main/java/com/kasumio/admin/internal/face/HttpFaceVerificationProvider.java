package com.kasumio.admin.internal.face;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Fail-closed HTTP adapter for an external face verification microservice.
 * Never returns true unless FACE_VERIFICATION_ENABLED=true and the remote
 * provider explicitly responds with HTTP 200 and {"passed": true}.
 */
@Component
public class HttpFaceVerificationProvider implements FaceVerificationProvider {

    private final boolean enabled;
    private final String providerUrl;
    private final int timeoutMs;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public HttpFaceVerificationProvider(
            @Value("${kasumio.admin.face.enabled:false}") boolean enabled,
            @Value("${kasumio.admin.face.provider-url:}") String providerUrl,
            @Value("${kasumio.admin.face.timeout-ms:5000}") int timeoutMs,
            ObjectMapper objectMapper) {
        this.enabled = enabled;
        this.providerUrl = providerUrl != null ? providerUrl.trim() : "";
        this.timeoutMs = Math.max(1000, timeoutMs);
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(this.timeoutMs))
                .build();
    }

    @Override
    public FaceVerificationResult verify(FaceVerificationRequest request) {
        if (!enabled) {
            return new FaceVerificationResult(false, "Face verification feature is disabled");
        }
        if (providerUrl.isEmpty()) {
            return new FaceVerificationResult(false, "Face verification provider URL is not configured");
        }
        try {
            String body = objectMapper.writeValueAsString(Map.of(
                    "nonce", request.nonce(),
                    "challenge", request.challengePrompt(),
                    "frames", request.framesBase64(),
                    "enrolledEmbedding", request.enrolledEmbeddingJson()
            ));
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(providerUrl))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return new FaceVerificationResult(false, "Provider returned HTTP " + response.statusCode());
            }
            JsonNode root = objectMapper.readTree(response.body());
            boolean passed = root.path("passed").asBoolean(false);
            String reason = root.path("reason").asText(passed ? "MATCH" : "PROVIDER_DENIED");
            return new FaceVerificationResult(passed, reason);
        } catch (Exception e) {
            return new FaceVerificationResult(false, "Provider request failed: " + e.getClass().getSimpleName());
        }
    }
}
