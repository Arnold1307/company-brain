package dev.openbrain.review.adapter.in;

import dev.openbrain.review.application.MergeRequestReviewInput;
import dev.openbrain.review.application.ReviewMergeRequest;
import dev.openbrain.review.application.ReviewRequestException;
import dev.openbrain.review.domain.ReviewReason;
import dev.openbrain.review.domain.ReviewResult;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pipeline gate: {@code POST /api/reviews/merge-request} with {@code X-Company-Brain-Token}.
 * {@code ok} is the approval. Refusals before a check (token, missing diff) use 401 or 400 and the same body shape.
 */
@RestController
@RequestMapping("/api/reviews")
class MergeRequestReviewController {

    static final String SERVICE_TOKEN_HEADER = "X-Company-Brain-Token";

    private final ReviewMergeRequest review;

    MergeRequestReviewController(ReviewMergeRequest review) {
        this.review = review;
    }

    @PostMapping("/merge-request")
    ReviewResult review(
            @RequestHeader(name = SERVICE_TOKEN_HEADER, required = false) @Nullable String serviceToken,
            @RequestBody(required = false) @Nullable MergeRequestReviewInput body) {
        return review.review(serviceToken, body);
    }

    @ExceptionHandler(ReviewRequestException.class)
    ResponseEntity<Map<String, Object>> handle(ReviewRequestException error) {
        @Nullable String rawMessage = error.getMessage();
        String message = rawMessage == null ? "" : rawMessage;
        ReviewResult result = new ReviewResult(
                false, List.of(new ReviewReason(error.code(), message, "", "")), List.of());
        return ResponseEntity.status(error.status()).body(Map.of(
                "ok", result.ok(),
                "reasons", result.reasons(),
                "checkedSpecs", result.checkedSpecs()));
    }
}
