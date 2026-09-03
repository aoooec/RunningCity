package com.runningcity.run.ownership;

/**
 * Reflection-agnostic access to an authenticated user's finalized run.
 *
 * <p>The snapshot result is not authority for a later child lookup by session ID.
 * Child reads must repeat the owner/finalized predicate in the same statement.
 */
public interface OwnedFinalizedRunAccess {
    boolean isOwnedFinalized(long authenticatedUserId, long sessionId);

    /**
     * Locks the owned finalized parent for a child mutation in the caller's transaction.
     */
    boolean lockOwnedFinalizedForMutation(long authenticatedUserId, long sessionId);
}
