package com.my.project.api;

import com.my.project.api.agent.AgentController;
import com.my.project.llm.agent.dto.AgentRunRequest;
import com.my.project.llm.agent.runtime.AgentRun;
import com.my.project.llm.agent.runtime.AgentRunService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import reactor.core.publisher.Flux;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AgentControllerTest {
    @Test
    void streamsOnlyEventsAfterTheReconnectCursor() throws Exception {
        var runs = mock(AgentRunService.class);
        when(runs.events("run-1", 2)).thenReturn(Flux.just(new AgentRun.Event(3, "COMPLETED", "复盘完成")));
        var mvc = MockMvcBuilders.standaloneSetup(new AgentController(runs)).build();
        var request = mvc.perform(get("/api/agent/runs/run-1/events?after=1").header("Last-Event-ID", "2"))
            .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(request)).andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("id:3")));
        verify(runs).events("run-1", 2);
    }

    @Test
    void controllerIsAbsentUntilExplicitlyEnabled() {
        new WebApplicationContextRunner().withUserConfiguration(AgentController.class).run(context ->
            assertThat(context).hasNotFailed().doesNotHaveBean(AgentController.class));
    }

    @Test
    void acceptsRunsAndReportsNotFoundAndCapacityErrorsWithHttpStatus() throws Exception {
        var runs = mock(AgentRunService.class);
        var view = new AgentRun.View("run-1", "复盘", null, AgentRun.Status.QUEUED, null, null, Instant.now(), null, List.of());
        when(runs.submit(any(AgentRunRequest.class))).thenReturn(view);
        when(runs.find("missing")).thenThrow(new NoSuchElementException("分析任务不存在或已过期"));
        var mvc = MockMvcBuilders.standaloneSetup(new AgentController(runs)).build();
        mvc.perform(post("/api/agent/runs").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"复盘\"}"))
            .andExpect(status().isAccepted()).andExpect(header().string("Location", "/api/agent/runs/run-1"))
            .andExpect(jsonPath("$.data.status").value("QUEUED"));
        mvc.perform(get("/api/agent/runs/missing")).andExpect(status().isNotFound());
        when(runs.submit(any())).thenThrow(new RejectedExecutionException("繁忙"));
        mvc.perform(post("/api/agent/runs").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"复盘\"}"))
            .andExpect(status().isTooManyRequests());
        mvc.perform(post("/api/agent/runs").contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"\"}"))
            .andExpect(status().isBadRequest());
    }
}
