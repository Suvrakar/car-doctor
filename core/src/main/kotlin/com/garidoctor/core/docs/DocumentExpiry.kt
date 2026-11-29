package com.garidoctor.core.docs

import com.garidoctor.core.model.VehicleDocument

enum class ExpiryState { VALID, EXPIRING_30, EXPIRING_15, EXPIRING_7, EXPIRED }

data class DocumentStatus(val doc: VehicleDocument, val daysLeft: Long, val state: ExpiryState)

object DocumentExpiry {
    /** Days before expiry on which a reminder notification fires. */
    val REMINDER_DAYS = setOf(30L, 15L, 7L, 3L, 1L, 0L)

    fun status(doc: VehicleDocument, todayEpochDay: Long): DocumentStatus {
        val left = doc.expiryEpochDay - todayEpochDay
        val state = when {
            left < 0 -> ExpiryState.EXPIRED
            left <= 7 -> ExpiryState.EXPIRING_7
            left <= 15 -> ExpiryState.EXPIRING_15
            left <= 30 -> ExpiryState.EXPIRING_30
            else -> ExpiryState.VALID
        }
        return DocumentStatus(doc, left, state)
    }

    /**
     * True if today is a reminder day for this doc: 30/15/7/3/1 days before and on the day; once it has
     * expired, every day for the first week (fines start now), then every 3 days until it's renewed.
     */
    fun shouldRemind(doc: VehicleDocument, todayEpochDay: Long): Boolean {
        val left = doc.expiryEpochDay - todayEpochDay
        val over = -left
        return left in REMINDER_DAYS || (over in 1..7) || (over > 7 && (over - 7) % 3 == 0L)
    }

    /** Papers worth flagging in the app right now: expired, or expiring within a week. */
    fun needsAction(doc: VehicleDocument, todayEpochDay: Long): Boolean =
        status(doc, todayEpochDay).state.let { it == ExpiryState.EXPIRED || it == ExpiryState.EXPIRING_7 }
}
