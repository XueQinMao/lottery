package com.my.project.api.history;

import com.my.project.api.response.ApiResponse;
import com.my.project.application.review.RecommendationDiagnosticsService;
import com.my.project.application.review.RecommendationDiagnosticsService.PeriodDiagnostics;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/history/reviews/recommendation-diagnostics")
@RequiredArgsConstructor
public class RecommendationDiagnosticsController {
    private final RecommendationDiagnosticsService service;

    @GetMapping
    public ResponseEntity<ApiResponse<PeriodDiagnostics>> find(@RequestParam String period) {
        return service.find(period)
            .map(diagnostics -> ResponseEntity.ok(ApiResponse.success(diagnostics)))
            .orElseGet(() -> ResponseEntity.status(404).body(new ApiResponse<>(404, "该期开奖记录尚未入库", null)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> invalidPeriod(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(new ApiResponse<>(400, exception.getMessage(), null));
    }
}
