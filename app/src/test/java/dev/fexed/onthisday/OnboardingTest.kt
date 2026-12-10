package dev.fexed.onthisday

import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingTest {
    @Test fun tutorialAppearsForNewAndExistingPreferencesThenStaysComplete() {
        assertTrue(shouldShowTutorial(readTutorialVersion(mutablePreferencesOf())))
        val timesKey = stringPreferencesKey("notification_times")
        val preferences = mutablePreferencesOf(timesKey to "08:30,19:15")
        assertTrue(shouldShowTutorial(readTutorialVersion(preferences)))
        assertFalse(tutorialPermissionPending(preferences))

        markTutorialComplete(preferences)
        val reloaded = preferences.toPreferences()
        assertFalse(shouldShowTutorial(readTutorialVersion(reloaded)))
        assertTrue(tutorialPermissionPending(reloaded))
        assertEquals("08:30,19:15", reloaded[timesKey])
        clearTutorialPermissionPending(preferences)
        assertFalse(tutorialPermissionPending(preferences.toPreferences()))
        assertFalse(shouldShowTutorial(readTutorialVersion(preferences)))
        assertFalse(shouldShowTutorial(TUTORIAL_VERSION + 1))
    }

    @Test fun replayDoesNotNeedToResetStoredVersion() {
        val preferences = mutablePreferencesOf(intPreferencesKey("tutorial_version") to TUTORIAL_VERSION)
        assertFalse(shouldShowTutorial(readTutorialVersion(preferences)))
        assertTrue(shouldShowTutorial(readTutorialVersion(preferences), replay = true))
        assertFalse(tutorialPermissionPending(preferences))
        assertEquals(TUTORIAL_VERSION, readTutorialVersion(preferences))
    }

    @Test fun systemPermissionIsRequestedOnlyWhenEligible() {
        assertTrue(shouldRequestNotificationPermission(33, granted = false, showRationale = false))
        assertFalse(shouldRequestNotificationPermission(32, granted = false, showRationale = false))
        assertFalse(shouldRequestNotificationPermission(33, granted = true, showRationale = false))
        assertFalse(shouldRequestNotificationPermission(33, granted = false, showRationale = true))
    }

    @Test fun emptyHistoryDistinguishesConfiguredAndMissingTimes() {
        assertEquals(EmptyHistoryMessage.SET_UP, emptyHistoryMessage(0))
        assertEquals(EmptyHistoryMessage.WAITING, emptyHistoryMessage(1))
        assertEquals(EmptyHistoryMessage.WAITING, emptyHistoryMessage(3))
    }
}
