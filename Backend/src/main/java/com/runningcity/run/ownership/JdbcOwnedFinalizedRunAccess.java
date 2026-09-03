package com.runningcity.run.ownership;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Repository
public class JdbcOwnedFinalizedRunAccess implements OwnedFinalizedRunAccess {
    private final JdbcClient jdbcClient;

    public JdbcOwnedFinalizedRunAccess(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public boolean isOwnedFinalized(long authenticatedUserId, long sessionId) {
        if (invalid(authenticatedUserId, sessionId)) {
            return false;
        }
        return jdbcClient.sql("""
                SELECT EXISTS (
                    SELECT 1
                    FROM run_session
                    WHERE session_id = :sessionId
                      AND user_id = :authenticatedUserId
                      AND end_time IS NOT NULL
                )
                """)
                .param("sessionId", sessionId)
                .param("authenticatedUserId", authenticatedUserId)
                .query(Boolean.class)
                .single();
    }

    @Override
    public boolean lockOwnedFinalizedForMutation(long authenticatedUserId, long sessionId) {
        if (invalid(authenticatedUserId, sessionId)) {
            return false;
        }
        requireWritableCallerTransaction();
        return jdbcClient.sql("""
                SELECT session_id
                FROM run_session
                WHERE session_id = :sessionId
                  AND user_id = :authenticatedUserId
                  AND end_time IS NOT NULL
                FOR UPDATE
                """)
                .param("sessionId", sessionId)
                .param("authenticatedUserId", authenticatedUserId)
                .query(Long.class)
                .optional()
                .isPresent();
    }

    private static boolean invalid(long authenticatedUserId, long sessionId) {
        return authenticatedUserId <= 0 || sessionId <= 0;
    }

    private static void requireWritableCallerTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException(
                    "owned finalized run mutation lock requires an active writable transaction"
            );
        }
    }
}
