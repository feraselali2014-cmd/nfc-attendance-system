package com.nfcattendance.core

/**
 * Deterministic conflict resolution for queued offline operations.
 *
 * Strategy (documented in docs/ARCHITECTURE.md):
 *  1. Every operation carries a client-generated UUID. The server stores the
 *     result per UUID, so a retried operation is applied exactly once.
 *  2. The server re-evaluates every operation with the same rules and its
 *     result is authoritative.
 *  3. If the server result differs from the local result, the local effect is
 *     replaced by the server effect and the operation is marked as a conflict.
 *     The operation itself is never deleted, so nothing is silently discarded.
 */
object SyncReconciler {

    data class Plan(
        /** Local session created optimistically that does not exist on the server and must be removed. */
        val removeLocalSessionId: String?,
        /** True when the server decided differently from the device. */
        val conflict: Boolean,
        val conflictMessage: String?,
    )

    fun reconcile(
        localOutcome: String,
        localSessionId: String?,
        serverOutcome: String,
        serverSessionId: String?,
    ): Plan {
        val sameOutcome = localOutcome == serverOutcome
        val remove = when {
            localOutcome == "CHECK_IN" && localSessionId != null && localSessionId != serverSessionId -> localSessionId
            else -> null
        }
        if (sameOutcome) {
            return Plan(remove, conflict = false, conflictMessage = null)
        }
        return Plan(
            removeLocalSessionId = remove,
            conflict = true,
            conflictMessage = "The device registered ${describe(localOutcome)}, but the server registered ${describe(serverOutcome)}. The server result was applied.",
        )
    }

    fun describe(outcome: String): String = when (outcome) {
        "CHECK_IN" -> "a check-in"
        "CHECK_OUT" -> "a check-out"
        "IGNORED_TOO_SOON" -> "an ignored scan (minimum interval not reached)"
        "UNKNOWN_TAG" -> "an unknown tag"
        "EMPLOYEE_ARCHIVED" -> "a scan by an archived employee"
        "REJECTED_OUT_OF_ORDER" -> "a scan older than the latest recorded event"
        "REJECTED_INVALID" -> "an invalid operation"
        else -> outcome.lowercase().replace('_', ' ')
    }
}
