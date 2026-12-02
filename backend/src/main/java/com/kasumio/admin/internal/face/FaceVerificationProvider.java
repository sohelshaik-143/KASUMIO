package com.kasumio.admin.internal.face;

import java.util.List;

/**
 * Adapter interface for external face verification services.
 * No face recognition or liveness model runs inside the main Spring Boot process.
 */
public interface FaceVerificationProvider {

    FaceVerificationResult verify(FaceVerificationRequest request);

    record FaceVerificationRequest(
            String nonce,
            String challengePrompt,
            List<String> framesBase64,
            String enrolledEmbeddingJson
    ) {}

    record FaceVerificationResult(boolean passed, String auditReason) {}
}
