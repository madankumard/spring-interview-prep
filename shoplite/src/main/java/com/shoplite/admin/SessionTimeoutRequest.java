package com.shoplite.admin;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record SessionTimeoutRequest(
        @Min(5) @Max(480) int minutes) {
}
