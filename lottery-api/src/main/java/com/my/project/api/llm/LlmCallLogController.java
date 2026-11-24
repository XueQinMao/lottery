package com.my.project.api.llm;

import com.my.project.api.response.ApiResponse;
import com.my.project.application.llm.LlmCallLogQueryService;
import com.my.project.application.llm.LlmCallLogQueryService.LogDetail;
import com.my.project.application.llm.LlmCallLogQueryService.LogPage;
import com.my.project.infrastructure.persistence.entity.LlmCallType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/llm/call-logs")
@RequiredArgsConstructor
public class LlmCallLogController {
    private final LlmCallLogQueryService logs;

    @GetMapping
    public ResponseEntity<ApiResponse<LogPage>> list(@RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "20") int size,
                                                    @RequestParam(name = "type", required = false) LlmCallType type) {
        if (page < 1 || size < 1 || size > 100) {
            return ResponseEntity.badRequest().body(new ApiResponse<>(400, "页码须大于 0，每页条数须为 1 至 100", null));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(ApiResponse.success(logs.findPage(page, size, type)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<LogDetail>> detail(@PathVariable long id) {
        return logs.findById(id)
            .map(detail -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(detail)))
            .orElseGet(() -> ResponseEntity.status(404).body(new ApiResponse<>(404, "找不到这条 LLM 调用记录", null)));
    }
}
