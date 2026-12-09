# On This Day

Android app that posts notifications at configurable times (default: 09:00,
14:00, 19:00), titled **"Today in {year}"** with a short description of a
historical event that happened on today's date. Add or remove times in the app
to configure how many notifications are sent each day.

- **Data:** Wikimedia feed `https://api.wikimedia.org/feed/v1/wikipedia/en/onthisday/events/{MM}/{DD}` (fetched live, no API cache).
- **Tap target:** the event's Wikipedia article, or the date page (e.g. `December_9`) if the event has no linked article.
- **Main screen:** the live total of API events for the current local date, followed by previously sent notifications (stored with DataStore, newest 200). The count refreshes on open and when the date changes, and shows unavailable if it cannot be fetched. Use **All events** to browse the current day's events, newest year first. Tapping an event or history item opens its page.
- **Tomorrow's preview:** reveal one event from tomorrow's feed after the last configured notification time. The preview stays locked if no notification times are set. The same preview is kept for the local day; it does not reserve or affect any notification.
- **Appearance:** follows the device's light or dark theme setting.
- **Stack:** Kotlin, Jetpack Compose, WorkManager, DataStore. Min SDK 26.

## Build

No Gradle wrapper is committed; use Gradle 8.9 with JDK 17 and the Android SDK (API 34):

    gradle testDebugUnitTest assembleDebug

