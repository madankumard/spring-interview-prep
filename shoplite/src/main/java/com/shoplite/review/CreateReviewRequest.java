package com.shoplite.review;

import com.shoplite.validation.NoHtml;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record CreateReviewRequest(
        @Min(1) @Max(5) int rating,
        @Size(max = 500) @NoHtml String comment) {
}
