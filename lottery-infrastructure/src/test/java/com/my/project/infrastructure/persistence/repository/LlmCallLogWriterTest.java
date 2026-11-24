package com.my.project.infrastructure.persistence.repository;

import com.my.project.infrastructure.persistence.entity.LlmCallLog;
import com.my.project.infrastructure.persistence.mapper.LlmCallLogMapper;
import com.my.project.infrastructure.persistence.repository.impl.LlmCallLogRepositoryImpl;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.SimpleTransactionStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LlmCallLogWriterTest {

    @Test
    void insertUsesNewTransactionThroughSpringProxy() {
        var mapper = mock(LlmCallLogMapper.class);
        var transactionManager = mock(PlatformTransactionManager.class);
        var transaction = new SimpleTransactionStatus(true);
        when(transactionManager.getTransaction(any())).thenReturn(transaction);

        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(LlmCallLogMapper.class, () -> mapper);
            context.registerBean(PlatformTransactionManager.class, () -> transactionManager);
            context.register(TransactionConfig.class, LlmCallLogRepositoryImpl.class);
            context.refresh();

            var row = new LlmCallLog();
            context.getBean(LlmCallLogWriter.class).insert(row);

            var definition = ArgumentCaptor.forClass(TransactionDefinition.class);
            verify(transactionManager).getTransaction(definition.capture());
            assertEquals(TransactionDefinition.PROPAGATION_REQUIRES_NEW,
                definition.getValue().getPropagationBehavior());
            verify(mapper).insert(row);
            verify(transactionManager).commit(transaction);
        }
    }

    @EnableTransactionManagement
    static class TransactionConfig {
    }
}
