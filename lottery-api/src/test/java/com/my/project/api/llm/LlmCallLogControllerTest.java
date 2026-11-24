package com.my.project.api.llm;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.my.project.application.llm.LlmCallLogQueryService;
import com.my.project.infrastructure.persistence.entity.LlmCallLog;
import com.my.project.infrastructure.persistence.entity.LlmCallType;
import com.my.project.infrastructure.persistence.repository.LlmCallLogRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LlmCallLogControllerTest {
    private final LlmCallLogRepository repository = mock(LlmCallLogRepository.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(
        new LlmCallLogController(new LlmCallLogQueryService(repository))).build();

    @Test
    void sendsTheTypeFilterWithPaginationAndReturnsTheTypeInTheListAndDetail() throws Exception {
        var row = new LlmCallLog();
        row.setId(42L);
        row.setCallType(LlmCallType.NUMBER_RECOMMENDATION);
        row.setDurationMs(30L);
        when(repository.findPage(2, 1, LlmCallType.NUMBER_RECOMMENDATION))
            .thenReturn(Page.<LlmCallLog>of(2, 1, 2).setRecords(List.of(row)));
        when(repository.findPage(1, 20, null)).thenReturn(Page.of(1, 20, 4));
        when(repository.findById(42)).thenReturn(Optional.of(row));

        mvc.perform(get("/api/llm/call-logs").param("type", "NUMBER_RECOMMENDATION").param("page", "2").param("size", "1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.records[0].callType").value("NUMBER_RECOMMENDATION"))
            .andExpect(jsonPath("$.data.current").value(2))
            .andExpect(jsonPath("$.data.total").value(2));
        mvc.perform(get("/api/llm/call-logs")).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(4));
        mvc.perform(get("/api/llm/call-logs/42")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.summary.callType").value("NUMBER_RECOMMENDATION"));
    }

    @Test
    void rejectsInvalidTypes() throws Exception {
        mvc.perform(get("/api/llm/call-logs").param("type", "INVALID")).andExpect(status().isBadRequest());
        verifyNoInteractions(repository);
    }
}
