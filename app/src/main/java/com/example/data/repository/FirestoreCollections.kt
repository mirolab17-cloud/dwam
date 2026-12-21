package com.example.data.repository

/**
 * Single source of truth for all Firestore collection names shared between
 * Dawam and PalHub on the same Firebase project.
 */
object FirestoreCollections {
    const val ADMINS = "att_admins"
    const val SETTINGS = "att_settings"
    const val ADMIN_SECRETS = "att_adminSecrets"
    const val PEOPLE = "att_people"
    const val PAIRING = "att_pairing"
    const val DEVICES = "att_devices"
    const val PRESENCE = "att_presence"
    const val SESSIONS = "att_sessions"
    const val EVENTS = "att_events"
    const val HEALTH = "att_health"
    const val ADJUSTMENTS = "att_adjustments"
    const val AUDIT = "att_audit"
    const val MESSAGES = "att_messages"
}
