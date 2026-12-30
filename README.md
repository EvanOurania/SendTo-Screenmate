# SendTo ScreenMate 🚗📍

Share a place, a route or a link from your phone, and it opens by itself on another Android screen: your car's head unit, a tablet, a second phone.

## 📸 Screenshots
The Receiver on a ScreenMate, with example places:

| | |
|---|---|
| ![A window with three columns of places to choose from](docs/screenshots/place-chooser.png)<br>A Home screen shortcut to a choice of places | ![A small window at the bottom of the map, with the destination and the countdown](docs/screenshots/countdown.png)<br>The countdown before the navigation app opens |
| ![The favorites on the left and the history on the right](docs/screenshots/favorites-history.png)<br>Favorites and history | ![The settings of a shortcut](docs/screenshots/shortcut-editor.png)<br>The shortcut editor |

## 📥 Install
There are two apps:
- **SendTo ScreenMate** (the Sender): install it on your phone.
- **ScreenMate Receiver**: install it on the screen that should open the links.

Both need Android 7.0 or newer. To navigate, the Receiver device needs Waze and/or Google Maps.

> [!NOTE]
> **Upgrading from v1.1.116 or earlier:** the apps' package names changed, so the new versions install as separate apps. Uninstall the old Sender and Receiver, install the new ones and pair them again (see **Setup** below).

### Download
Download the APKs from the **[Releases page](https://github.com/EvanOurania/SendTo-Screenmate/releases/latest)**: `SendTo-ScreenMate-<version>.apk` is the Sender, `ScreenMate-Receiver-<version>.apk` the Receiver. The `.dm` files are for the in-app updates only.

### Updating from inside the apps
When opened, at most once a day, each app checks whether there's a new version and offers to install it. **Check for updates** in its settings checks right away. The first time, Android asks to allow the app to install apps. Versions up to v1.5.0 don't have this: update them by hand, from the Releases page. The two apps can have different version numbers: a new release changes only the number of the app that changed.

On some screens the apps open faster after an update made this way than after installing the APK by hand: only the in-app updater installs the baseline profile too (see **In-app updater** below).

> [!IMPORTANT]
> **AI-Generated Project:** This entire project, including the logic for background persistence, QR configuration, and UI, was designed and developed by AI.

---

## 🔄 How it works
```
Phone                                                        Screen
SendTo ScreenMate ──(encrypted)──▶ ntfy server ──▶ ScreenMate Receiver ──▶ Waze / Google Maps / browser
        ▲                                                   │
        └──────────────────── "received ✓" ─────────────────┘
```
The two apps talk through [ntfy](https://ntfy.sh), a free push notification service: no account and no server of your own needed. The Receiver keeps a connection open in the background and reacts as soon as something arrives.

---

## ✨ Features

**Sender (phone)**
- **Share from any app** with Android's *Share* menu: places and routes from Google Maps, web pages, text.
- **Type or paste** a link, some text or an address and send it from the app.
- **Delivery confirmation:** "✓ Received by the Receiver", or a warning if the Receiver is off or offline.
- **Sends again by itself** what couldn't leave (e.g. no network) or wasn't confirmed, for 7 days, also with the app closed. The links still waiting are listed in the app, where you can try again right away or remove them.
- **Several screens:** pair more than one Receiver and give each a name. The app then shows them above the text to send, with the last one used already chosen; when you share from another app, it asks which one to send to.
- **End-to-end encryption** of everything you send.

**Receiver (screen)**
- **Opens places and routes by itself** in Waze, Google Maps or another map app, after a short countdown you can cancel. Web links open in the browser.
- **Compact app choice:** during the countdown, a small window at the bottom shows only the destination and the app that is about to open. If that's Waze, a card with ⚠️ above it tells you when it may not find a generic pin, and which stop of a route it goes to. Tap the window to stop the countdown and see all the apps; tap outside it to cancel. It can be turned off: then the window with all the apps shows up right away, with the countdown.
- **Routes:** Waze navigates to the route's destination.
- **Places without coordinates:** Waze gets the name and address in the link and searches for them. A window warns you when the link has only a name (Waze may find another place), or when Google Maps doesn't give the address of a short link (navigation can't start). It stays until you tap *OK* (needs *Display over other apps*; without it, the message goes away by itself).
- **Nothing gets lost:** links sent while the screen was off arrive once it's back online, even days later. Only the latest one opens by itself, and only if you sent it less than 30 minutes before; the others go to the history. A link sent again by the Sender is recognized: it neither opens nor goes to the history twice.
- **History** of everything received, with the places' names and addresses, to reopen it with a tap. The magnifying glass searches names, addresses and links. Swipe an entry to the right to delete it (*Undo* puts it back), to the left to add it to the favorites.
- **Addresses of short links,** in the history and the favorites: the links don't contain them, so the Receiver asks Google Maps.
- **Favorites,** with their addresses too: pin the ones you use most and drag them into your order; sort the others alphabetically, by date added, by last opened or by times opened. The magnifying glass searches them as in the history. Swipe a favorite to the right to delete it (*Undo* puts it back), to the left to pin it (or unpin it). On wide screens the favorites and the history are side by side.
- **Add a favorite by hand** with the **+** button in the Favorites: an address, coordinates or a link, with a name and an icon if you like. For a link to a place, the name fills in by itself and the address shows below the link. To change them later, long press the favorite and choose *Edit address or link*.
- **An icon for each favorite:** long press it and choose *Change icon*, with the same choices as the shortcuts' icons (below). It also shows where a shortcut lets you choose among places, and on the shortcut made from that favorite with *Add to Home screen*.
- **Save to the favorites from any app:** share a place, a route or a web page and choose *Add to favorites*, the Receiver's entry in the *Share* menu. It's saved with the same title it would get if sent from the Sender.
- **Home screen shortcuts** (Android 8+), made in the **Shortcuts** screen, or with a long press on a favorite or a history entry and *Add to Home screen*:
  - **To a place:** from the favorites, the history or typed (address, coordinates or link). As for the favorites, a link fills in the name by itself and the address shows below it.
  - **To a choice of places,** on one or more pages: swipe from one to the next, or see them side by side on wide screens. Each page has sections, with an optional title. A section shows places you pick, the favorites, the pinned favorites, the recently opened, the history or the most used (received or opened most often): all of them or the first few. The history can be shown without duplicates, and so can the whole shortcut; the pages with no places can be hidden. *Compact view* leaves less space between the places. *No vertical scrolling* splits a page that's too tall for the screen into more pages, instead of scrolling it. Places show the icon of what their section shows, on a background color if you choose one, unless they are favorites with an icon of their own. In the editor, drag pages and sections into order, move a section to another page from its menu, and *Preview* the choice before saving.
  - **Its own icon:** one of 50 symbols, or up to 4 letters or emoji, on a color of your choice or of the phone's theme (Android 12+), or a photo from the gallery, moved and resized as you like. Icons in the theme's colors follow it when it changes, the next time the app opens.
  - **Opens as the settings say, or its own way:** its own navigation apps, delay, compact choice and Waze options. With a delay of 0 the place opens right away in the app set to open by itself (with *Ask Every Time*, the navigation app chooser shows up); otherwise the chooser counts down. The place picked from a choice is highlighted and becomes the chooser: the compact one or, if it's turned off, the card above the one with all the apps. Then it stays alone at the bottom of the screen until the navigation app shows up (needs *Display over other apps*).
  - **Tap again to close:** where the launcher's app bar stays visible, tapping the shortcut again closes the window it opened (needs *Display over other apps*).
  - The Shortcuts screen lists them all, shows which are on the Home screen and puts back the ones taken off it. Tap one to edit it, swipe it to the right to delete it (its icon on the Home screen is greyed out). Renaming a favorite, or editing its address, changes it in the shortcuts too.
- **Copy of the favorites and the shortcuts:** *Export* in the settings saves them in a file, with their icons and photos, and *Import* adds them back, for example on another device. What's already there stays as it is. The file doesn't contain the settings, the history or the pairing.
- **Notification** with *Restart* and *Reopen last link* buttons. Tapping it opens the history or the favorites, or runs one of your shortcuts, as if tapped on the Home screen.
- **Auto-copy** of what arrives to the clipboard.
- **Always listening:** reconnects by itself when the network comes back or changes (Wi-Fi ↔ mobile data), and starts when the device boots or the app is updated. The bar at the top of the settings tells whether it's connected and, if not, what to do.

---

## 🛠️ Setup
1. **Install** the Sender on your phone and the Receiver on the screen.
2. **On the Receiver:**
   - If the **"Enable Overlay"** and **"Disable Battery Optimization"** buttons appear, tap them and grant the permissions. They let the app open links from the background and keep it listening.
   - Tap **"Generate Topic and Key"**. The listener starts by itself (green "Connected") and the pairing QR code appears.
3. **On your phone:** open SendTo ScreenMate, go to **Sending Settings**, tap **"Scan Receiver QR"** and point the camera at the QR code. Server, topic and encryption key are filled in automatically. Without a camera, type them as the Receiver shows them.
4. **Share!** In Google Maps pick a place or a route, tap **Share** and choose **SendTo ScreenMate**.

To pair more phones later, tap **"Show QR code for the Sender"** on the Receiver and scan it from each phone.

To send to more screens from the same phone, set up the Receiver on each of them as above, then in **Sending Settings** tap **"Add another screen"** and scan its QR code, or enter its data by hand.

---

## ⚙️ Receiver settings
| Setting | Default | What it does |
|---|---|---|
| Navigation apps (Google Maps links / addresses and coordinates) | Google Maps, Waze and Copy shown, Waze opens | The installed map apps the chooser shows (e.g. GeoShare, Komoot) and whether it shows Copy, and the one that opens by itself (or copies the link), or ask every time. *Add App* adds apps that only get locations through *Share* (e.g. ScreenMate Dash): the link is shared with them as Google Maps shares a place |
| Waze: start navigating right away | On | Off: Waze shows the destination or the route, and starts navigating only when you confirm |
| Routes with several stops (Waze) | Final destination | Where Waze goes: the final destination or the first stop, since it can't take several. Google Maps and the other apps get the whole route |
| Delay | 5 seconds | Countdown before opening. With 0 the app opens immediately, without the chooser (this keeps split-screen layouts intact) |
| Compact app choice | On | During the countdown, the chooser is a small window at the bottom that expands when tapped. Off: it shows all the apps right away |
| Auto-copy to clipboard | On | Copies every received link or text |
| Accept only encrypted messages | Off | Ignores links sent with encryption turned off in the Sender |
| Notification buttons | Restart, Reopen | *Stop* can be added too |
| Tapping the notification opens | History | The history, the favorites or a shortcut. If that shortcut is deleted, the history |

---

## 🔒 Privacy & security
- **End-to-end encryption (AES-256-GCM):** the key is generated on the Receiver and reaches the phone through the QR code, or typed by hand: both apps show it in their settings. The ntfy server only ever sees encrypted data.
- **ntfy.sh is a public server:** whoever knows a topic name can read its (encrypted) messages and publish to it. That's why the Receiver generates a random topic, and why you can turn on *Accept only encrypted messages*.
- **Encryption can be turned off** in the Sender: links then travel in plain text, readable by anyone who knows the topic.
- **Delivery confirmations** contain only the ids of the received message and link, nothing about their content.
- **Links not confirmed yet** are kept on the phone, inside the Sender, until the Receiver confirms them or you remove them. Removing a screen from the Sender deletes those waiting for it. They're left out of Android's backup.
- **The file made by *Export*** isn't encrypted: whoever opens it can read the addresses and the links of your favorites and shortcuts.
- **Self-hosting:** you can run your own [ntfy server](https://docs.ntfy.sh/install/) and enter its address in both apps.
- **MacroDroid mode:** the Sender can also call a MacroDroid webhook instead of ntfy. In that mode there is no encryption and no delivery confirmation, and nothing is sent again.
- **Update checks:** the apps ask GitHub for this repository's latest release. The request contains nothing about you or what you share.
- No accounts, no registration.

---

## 🧰 Troubleshooting
- **"Sent, but not confirmed yet":** the Receiver is off, offline or its service is stopped. It will get the link when it's back online.
- **A link sent more than 12 hours before the screen was turned on doesn't arrive:** update both apps. Up to v1.6.0 a link was sent only once, and ntfy.sh deletes messages after 12 hours. Then send a link with the Receiver on: from its confirmation the Sender learns that it can send links again.
- **Links arrive but don't open by themselves:** on the Receiver, grant *Display over other apps* ("Enable Overlay").
- **To see whether the Receiver can get links:** look at the bar at the top of its settings. "Connection lost" is about its network, "Wrong key" about the pairing.
- **The Receiver stops listening after a while:** disable battery optimization for it. Some manufacturers add their own background limits: see [dontkillmyapp.com](https://dontkillmyapp.com).
- **A shortcut doesn't appear on the Home screen (Xiaomi):** in the Receiver's app settings, under *Other permissions*, allow *Home screen shortcuts*.
- **"Invalid topic" or "No encryption key" on the phone, or "Wrong key" on the Receiver:** scan the Receiver's QR code again.

---

## 👩‍💻 For developers
- **Modules:** `:sender` and `:receiver`, two separate Android apps, and `:updater`, the in-app updater they share.
- **Stack:** Kotlin, Jetpack Compose (Material 3), OkHttp, DataStore, ZXing. Min SDK 24, target SDK 37.
- **Protocol:**
  - The Sender publishes `{"url": ..., "title": ..., "id": ..., "age": ...}` to `https://<server>/<topic>`, encrypted with AES-256-GCM (Base64 of IV + ciphertext) when encryption is on. `id` stays the same when the link is sent again; `age` is how many seconds before the user sent it (a duration, as the devices' clocks may differ). Versions up to v1.6.0 have neither. `title` is empty when the link has none: the Receiver then shows its own words for it, in its language.
  - The Receiver streams `https://<server>/<topic>/json` and resumes after a disconnection with `since=<last message id>`.
  - Delivery confirmations: the Receiver publishes the id of each received message to `<topic>_ack`, with the link's `id` as the title. The Sender subscribes there *before* publishing, because ntfy.sh stores messages a moment after receiving them.
  - Sending again: the Sender keeps each link in its outbox (`Outbox.kt`) until it's confirmed. `OutboxWorker` publishes those that never left, looks for the receipts that came later, and publishes a link again when ntfy is about to delete it (`expires` in its answer). It does the latter only after a receipt with a title, because a Receiver up to v1.6.0 would open the link twice. Each Receiver has its own links in the outbox; after a new pairing, those still waiting for it are sent to the new topic, with the new key.
- **Home screen shortcuts:** the Android shortcut carries only the shortcut's id; `ChooserActivity` reads what to do from `ShortcutsRepository`, so editing a shortcut changes the one on the Home screen (`HomeShortcuts.update`). The notification opens `ChooserActivity` too, which runs the shortcut set for it (`NotificationTap`) or else opens `MainActivity`: only an activity closes the notification shade. Custom icons are adaptive bitmaps made by `ShortcutIcons`; the symbols are Material Icons, "Filled" style (Apache License 2.0), kept as SVG path data (24×24) in `ShortcutSymbols.kt`.
- **Until the navigation app shows up:** without the *Usage access* permission an app can't know which one is on the screen, so `AppOpeningListener` adds to the options of `startActivity` a callback that Android has but hides (`android:activity.animStartListener`): it's called when the opened app's window, or its splash screen, appears. `NavigatorLauncher.awaitOpened` stops waiting after 3 seconds.
- **In-app updater:** adapted from the one in [MicroG RE](https://github.com/MorpheApp/MicroG-RE) by Morphe (Apache License 2.0, in `updater/LICENSE`); each file taken from it says what changed. It reads the latest GitHub release, finds the APK whose name starts with the app's `update_asset_prefix` string and, if the version in that name is newer than the installed one, downloads it, checks that it's signed with the installed app's key and installs it together with its baseline profile (`UpdateInstaller.kt`), so that Android compiles the app right away: some screens never do it by themselves, and there the apps open more slowly. Without a profile in the release, or if Android refuses it, the APK alone goes to Android's installer.
- **Build:** `./gradlew assembleDebug`
- **Tests and lint:** `./gradlew testDebugUnitTest lintDebug`

### 🚢 Releasing
GitHub Actions (`.github/workflows/build.yml`) runs the unit tests and lint on every push to `main` and every pull request. Pushing a `v*` tag also builds both APKs, signs them and publishes them as a GitHub release, named `SendTo-ScreenMate-v<version>.apk` and `ScreenMate-Receiver-v<version>.apk`, each with its own app's `versionName`. Next to each APK there are its baseline profiles, `…-v<version>-api<level>.dm`, each for the Android versions from that API level up to the next profile's. The in-app updater tells the two apps apart by these names (`update_asset_prefix`) and reads the version from them; also the filters of those who update with Obtainium (`SendTo` and `Receiver`) rely on them: renaming the files breaks the updates, also for the versions already installed.

**Signing:** the workflow reads the keystore from these repository secrets:
- `SIGNING_KEYSTORE_BASE64`: the keystore file, Base64-encoded
- `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`

To sign local builds with the same key, so they install over the released APKs, put the same values in `~/.gradle/gradle.properties`, with `SIGNING_KEYSTORE_PATH` (the keystore's path) instead of `SIGNING_KEYSTORE_BASE64`.

**For each release:**
1. Choose the release's version, higher than both apps' (e.g. `1.10.0`). Set it as `versionName`, and bump `versionCode`, only in the apps that changed (`sender/build.gradle.kts`, `receiver/build.gradle.kts`), then commit. A change to `:updater` or to a dependency they share counts for both. The other app keeps its version and is published again with it: without its APK in the latest release, its update check fails.
2. Push a tag named `v` + the release's version: `git tag v1.10.0 && git push origin main v1.10.0`. Nothing in the build checks it against `versionName`: an app that changed but kept its old version isn't offered to anyone. The in-app updater up to v1.8.0 compares the installed version with the tag instead, and so may Obtainium, which can then keep offering the app that hasn't changed.

---
*Created by AI*
