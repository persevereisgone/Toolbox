# Toolbox

Toolbox is an Android utility app that brings together timers, alarms, to-dos, recipes, and item tracking, with matching home-screen widgets.

![Android](https://img.shields.io/badge/Android-API%2030%2B-blue) ![Java](https://img.shields.io/badge/Language-Java%208-orange) ![Version](https://img.shields.io/badge/Current%20source%20version-1.4.1-brightgreen)

## Navigation

The bottom navigation switches between **Home** and **My**. Home provides function search, pinned shortcuts, an all-functions list, and a changelog entry. My displays the user profile and app version and links to Settings.

## Stable Features

| Feature | Current capabilities |
|---|---|
| Timer | Start a countdown with a preset or custom duration. When it ends, the app can return to the home screen and optionally lock the device. The remaining time can be viewed or cancelled from an overlay. |
| Alarm | Set an alarm for a chosen time or start a countdown alarm. Alarms ring and vibrate when due, and can be snoozed for five minutes. |
| To-do | Add, complete, and filter tasks; swipe to delete, clear completed tasks, and undo accidental deletions. |
| Recipes | Create and edit recipes, manage categories, search and favorite recipes, choose or take and crop cover images, plan today's menu, build a shopping list, and import or export CSV/ZIP data. |
| Item tracking | Organize items into multiple sets, track quantities, search, sort, adjust quantities, perform bulk actions, and import or export CSV data. |
| Changelog | Read the current and previous release notes. Home indicates when there is an unseen update. |

## Beta Area

Audio recording, the lottery wheel, and scheduled screen recording are experimental and are hidden from the default Home list. Quickly tap the `TOOLBOX` mark at the top of Home five times to show or hide the beta area.

## Home-screen Widgets

Widgets are available for scheduled return, alarms, alarm countdowns, to-dos, and today's recipe. Alarm and countdown widgets include standard and compact layouts.

## Profile and Settings

Users can edit their name, bio, and avatar. The app follows the system light or dark appearance. The **Data backup**, **Data restore**, and **Clear cache** entries in Settings are currently UI placeholders and do not perform those actions.

## Permissions

Permissions are used by the related features: alarms may require exact-alarm and notification access; the countdown overlay requires overlay access; automatic device locking requires device-administrator authorization; photo capture and audio recording use camera and microphone access; screen recording is authorized by Android. Files are selected through the system file picker.

## Technical Details

| Item | Configuration |
|---|---|
| Current source version | 1.4.1 (`versionCode` 125) |
| Minimum Android version | Android 11 (API 30) |
| Target Android version | Android 16 (API 36); Android 17 is not yet verified |
| `compileSdk` / `targetSdk` | 36 / 36 |
| Language | Java 8 |
| Build tools | Gradle Wrapper 8.13, Android Gradle Plugin 8.11.1 |
| Main libraries | AndroidX Fragments, Navigation, Material Components, RecyclerView, Gson, Android Image Cropper |

The UI uses Android Views and XML layouts. Feature screens are hosted by fragments, with feature logic organized by module. Timers, alarms, and widgets use Android system services and components.

## Project Structure

```text
app/src/main/java/Yu/code/toolbox/
├── MainActivity.java
├── ui/home/                 # Home, pinned functions, and beta area
├── ui/slideshow/            # My screen
├── ui/settings/             # Profile and settings
├── ui/function/             # Function navigation, recipes, and to-dos
└── function/
    ├── alarm/               # Alarms and alarm widgets
    ├── time/                # Timer, countdown overlay, and widgets
    ├── statistics/          # Item tracking
    ├── lottery/             # Beta lottery wheel
    ├── recorder_photo/      # Beta screen recording
    └── changelog/           # Changelog display
```

## Build and Test

Open the project in Android Studio and sync Gradle. Build a debug APK with the Gradle Wrapper:

```powershell
.\gradlew.bat :app:assembleDebug
```

On macOS or Linux:

```bash
./gradlew :app:assembleDebug
```

Run JVM unit tests:

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

With an Android device or emulator connected, run instrumented tests:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest
```

See the in-app **Changelog** page for detailed release notes.
