package dev.fexed.onthisday

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey

internal const val TUTORIAL_VERSION = 1
private val tutorialVersionKey = intPreferencesKey("tutorial_version")
private val tutorialPermissionPendingKey = booleanPreferencesKey("tutorial_permission_pending")

internal fun readTutorialVersion(preferences: Preferences): Int = preferences[tutorialVersionKey] ?: 0

internal fun tutorialPermissionPending(preferences: Preferences): Boolean =
    preferences[tutorialPermissionPendingKey] ?: false

internal fun markTutorialComplete(preferences: MutablePreferences) {
    preferences[tutorialVersionKey] = TUTORIAL_VERSION
    preferences[tutorialPermissionPendingKey] = true
}

internal fun clearTutorialPermissionPending(preferences: MutablePreferences) {
    preferences[tutorialPermissionPendingKey] = false
}

internal fun shouldShowTutorial(version: Int, replay: Boolean = false): Boolean =
    replay || version < TUTORIAL_VERSION

internal fun shouldRequestNotificationPermission(
    androidVersion: Int,
    granted: Boolean,
    showRationale: Boolean
): Boolean = androidVersion >= 33 && !granted && !showRationale

internal enum class EmptyHistoryMessage { SET_UP, WAITING }

internal fun emptyHistoryMessage(notificationTimesCount: Int): EmptyHistoryMessage =
    if (notificationTimesCount == 0) EmptyHistoryMessage.SET_UP else EmptyHistoryMessage.WAITING
