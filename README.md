# On This Day

Android app that posts notifications at configurable times (default: 09:00,
14:00, 19:00), titled **"Today in {year}"** with a short description of a
historical event that happened on today's date. Add or remove times in the app
to configure how many notifications are sent each day.
Open the notification schedule with the settings gear in the header; the map
icon is beside it. On narrower screens both are under **More actions**.

- **Data:** Wikimedia feed `https://api.wikimedia.org/feed/v1/wikipedia/en/onthisday/events/{MM}/{DD}` (fetched live, no API cache).
- **Tap target:** the event's Wikipedia article, or the date page (e.g. `December_9`) if the event has no linked article.
- **Main screen:** the live total of API events for the current local date, followed by previously sent notifications (stored with DataStore, newest 200). The count refreshes on open and when the date changes, and shows unavailable if it cannot be fetched. Use **All events** to browse the current day's events, newest year first. Tapping an event or history item opens its page.
- **Getting started:** a short, skippable walkthrough explains notifications and browsing on the first launch after this update; reopen it from the help icon. The app asks for notification permission after the initial walkthrough when needed. If notifications are disabled, the main screen links to system notification settings. Existing notification times are preserved.
- **Tomorrow's preview:** reveal one event from tomorrow's feed after the last configured notification time. The preview stays locked if no notification times are set. The same preview is kept for the local day; it does not reserve or affect any notification.
- **Random articles:** open a fresh selection of five random Wikipedia articles, with short summaries, optional verified images, and a refresh button. Articles are not added to notification history.
- **History map:** explore notification history by default, or switch to today's events, on an interactive OpenStreetMap map. Pins use coordinates from a related Wikipedia article and are approximate, not verified event locations. Not every event has a location; older notifications may have fewer linked articles. Tiles and coordinates require a network connection. Map tiles are provided on a best-effort basis by OpenStreetMap, with no offline download.
- **Images:** related Wikipedia articles may supply a small Wikimedia Commons image in notifications, history, the event and random article browsers, and a revealed tomorrow preview. If an article's lead image cannot be reused, the app can use another eligible image from that article or another linked article. Supported terms include verified CC BY and CC BY-SA (including supported jurisdiction-specific versions), CC0, Free Art License, and worldwide public-domain releases verified against Commons file metadata. Country-specific or ambiguous public-domain claims, and terms the app cannot satisfy, are skipped. Credits and license links accompany images. Tap a thumbnail for a zoomable, pannable fullscreen preview; a larger image is downloaded only when opened. Older history images and their linked articles are looked up when shown, and tomorrow's image is not requested before the preview is unlocked and revealed. Lookups and image downloads use Wi-Fi or mobile data; unavailable or unverifiable images fall back to text.
- **Appearance:** follows the device's light or dark theme setting.
- **Stack:** Kotlin, Jetpack Compose, WorkManager, DataStore. Min SDK 26.

## Build

No Gradle wrapper is committed; use Gradle 8.11.1 with JDK 17 and the Android SDK (API 36):

    gradle testDebugUnitTest assembleDebug

