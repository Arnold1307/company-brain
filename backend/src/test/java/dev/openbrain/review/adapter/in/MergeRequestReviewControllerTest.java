package dev.openbrain.review.adapter.in;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.openbrain.review.application.ReviewMergeRequest;
import dev.openbrain.review.application.ReviewRequestException;
import dev.openbrain.review.domain.ReviewReason;
import dev.openbrain.review.domain.ReviewResult;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
class MergeRequestReviewControllerTest {

    @Mock
    private ReviewMergeRequest review;

    @Test
    void approvalIsReturnedAsJson() throws Exception {
        when(review.review(any(), any())).thenReturn(new ReviewResult(true, List.of(), List.of("wiki/menge.md")));
        mock().perform(post("/api/reviews/merge-request")
                        .header("X-Company-Brain-Token", "token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"diff\":\"+int qty = -1;\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.checkedSpecs[0]").value("wiki/menge.md"));
    }

    @Test
    void aConflictKeepsTheQuote() throws Exception {
        when(review.review(any(), any())).thenReturn(new ReviewResult(
                false,
                List.of(new ReviewReason("SPEC_CONFLICT", "Widerspruch zur Mengenregel.", "wiki/menge.md", "positiv sein")),
                List.of("wiki/menge.md")));
        mock().perform(post("/api/reviews/merge-request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"project\":\"speclab\",\"diff\":\"+qty\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.reasons[0].code").value("SPEC_CONFLICT"))
                .andExpect(jsonPath("$.reasons[0].specPath").value("wiki/menge.md"));
    }

    @Test
    void aMissingTokenIsUnauthorizedAndStillFalse() throws Exception {
        when(review.review(any(), any()))
                .thenThrow(new ReviewRequestException(401, "UNAUTHENTICATED", "Dienst-Token fehlt oder ist ungültig."));
        mock().perform(post("/api/reviews/merge-request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.reasons[0].code").value("UNAUTHENTICATED"));
    }

    private MockMvc mock() {
        return MockMvcBuilders.standaloneSetup(new MergeRequestReviewController(review)).build();
    }
}
