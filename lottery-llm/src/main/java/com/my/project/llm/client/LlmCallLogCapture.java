package com.my.project.llm.client;

import com.my.project.infrastructure.persistence.entity.LlmCallType;

import java.util.function.Supplier;

public final class LlmCallLogCapture {
    private static final ThreadLocal<LlmCallLogCapture> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<LlmCallType> CALL_TYPE = new ThreadLocal<>();

    private Long id;

    private LlmCallLogCapture() { }

    public static <T> Captured<T> capture(Supplier<T> action) {
        var previous = CURRENT.get();
        var current = new LlmCallLogCapture();
        CURRENT.set(current);
        try {
            T result = action.get();
            return new Captured<>(result, current.id);
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    static void saved(Long id) {
        var current = CURRENT.get();
        if (current != null) {
            current.id = id;
        }
    }

    public static <T> T withType(LlmCallType type, Supplier<T> action) {
        var previous = CALL_TYPE.get();
        CALL_TYPE.set(type);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CALL_TYPE.remove();
            } else {
                CALL_TYPE.set(previous);
            }
        }
    }

    static LlmCallType currentType() {
        var type = CALL_TYPE.get();
        return type == null ? LlmCallType.UNKNOWN : type;
    }

    public record Captured<T>(T result, Long callLogId) { }
}
