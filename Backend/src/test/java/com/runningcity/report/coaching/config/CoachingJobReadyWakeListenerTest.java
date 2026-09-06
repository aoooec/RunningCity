package com.runningcity.report.coaching.config;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class CoachingJobReadyWakeListenerTest {

    @Test
    void wakesOnlyAfterSuccessfulCommit() {
        CoachingJobDispatcher dispatcher = mock(CoachingJobDispatcher.class);
        try (AnnotationConfigApplicationContext context =
                     new AnnotationConfigApplicationContext()) {
            context.register(TransactionEventsConfiguration.class);
            context.registerBean(CoachingJobDispatcher.class, () -> dispatcher);
            context.registerBean(CoachingJobReadyWakeListener.class);
            context.refresh();

            beginTransactionSynchronization();
            try {
                context.publishEvent(new CoachingJobReadyEvent());
                verify(dispatcher, never()).wake();
                completeSynchronization(TransactionSynchronization.STATUS_COMMITTED);
            } finally {
                clearTransactionSynchronization();
            }

            verify(dispatcher).wake();
        }
    }

    @Test
    void rollbackDoesNotWakeDispatcher() {
        CoachingJobDispatcher dispatcher = mock(CoachingJobDispatcher.class);
        try (AnnotationConfigApplicationContext context =
                     new AnnotationConfigApplicationContext()) {
            context.register(TransactionEventsConfiguration.class);
            context.registerBean(CoachingJobDispatcher.class, () -> dispatcher);
            context.registerBean(CoachingJobReadyWakeListener.class);
            context.refresh();

            beginTransactionSynchronization();
            try {
                context.publishEvent(new CoachingJobReadyEvent());
                completeSynchronization(TransactionSynchronization.STATUS_ROLLED_BACK);
            } finally {
                clearTransactionSynchronization();
            }

            verify(dispatcher, never()).wake();
        }
    }

    private void beginTransactionSynchronization() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    private void completeSynchronization(int completionStatus) {
        for (TransactionSynchronization synchronization
                : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.beforeCompletion();
        }
        for (TransactionSynchronization synchronization
                : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCompletion(completionStatus);
        }
    }

    private void clearTransactionSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Configuration
    @EnableTransactionManagement
    static class TransactionEventsConfiguration {
    }
}
