# Android

The app in `android/` fixes accents and typos by itself, on the phone, with nothing to set up but the bubble. A phone cannot run Claude Code, so grammar, punctuation and the text menu go through a server of your own ([`quindim serve`](server.md)), reached over your network or a VPN such as Tailscale. It runs from Android 10.

- **Whose turn it is:** when you pause, the phone first fixes the words it is sure of. What is left depends on having a server:
  - *with one,* nothing is suggested by the phone. The sentence goes out with those words already right, the AI picks the others by the context, and its spelling fixes go in as soon as the answer comes, if you are still paused;
  - *without one,* a word in doubt gets a red line, and the bubble offers up to three options for it, as the extension does;
  - *with one that does not answer,* the phone goes on as if there were none, and the panel says so.
- **Underlines as you type:** with a server, the app is a system spell checker.
  - In apps that ask Android for one, such as Chrome and most text fields, errors are underlined and the fix is one tap away;
  - a sentence is underlined once you start the next one, because Android sends nothing after the last word;
  - apps with an editor of their own, such as Samsung Notes, do not ask.
- **The bubble:** next to the field you type in, in any app, a bubble shows how many errors there are, and the errors are underlined, as the extension does in the browser.
  - The underlines come from the bubble's own check of each whole sentence, and a sentence is checked again whenever it changes. The system spell checker cannot do that alone: Android does not ask it again when a word in the middle of a sentence is replaced. Where the bubble draws, the system spell checker steps aside, so underlines are not doubled.
  - Tapping it opens a panel with one error at a time, selected in the field: *Apply* fixes it and moves to the next, *Ignore* skips it, and *Fix all* takes care of the rest, but for the words in doubt, where you tap the one you meant.
  - It is an accessibility service, turned on in Android's accessibility settings. It reads only the field being typed in, never a password, and writes no text to the phone. What you decided about the last fields you typed in stays in memory, with their text, until you turn the checking off or Android ends the service. It shares the spell checker's memory, so it asks the server nothing for sentences already checked.
  - A fix replaces the field's text, so the field's own undo forgets what came before it.
  - *Fix spelling on its own*, on from the start in an install with no server and off until you turn it on in one that has a server: a word with only one possible fix, or an obvious typo, in Portuguese or English, is swapped by the phone alone, with no server and no network, and so are the other spelling fixes. The word lists take about 9 MB of memory, 2 MB more once you write in English. Telling the words in doubt takes every word of both languages, some 5 MB more, read only when no AI answers. A swapped word gets a dashed green line, and the panel lists it under *Fixed on its own* with an *Undo* and an *Always ignore* until the field is emptied or the word is edited. [What you decide](how-it-works.md#what-you-decide) holds as in the extension. A suggestion that would write a swear word is never put in on its own nor by *Fix all*.
  - *When a swap goes in:* at your first pause of 0.8 seconds, counted from your last key whatever else is going on. Writing in another app's field makes the keyboard start over, so nothing is written between one letter and the next.
  - *A key pressed at that very moment* may be written over or land out of place. The service knows from the field's own reports what you typed and puts it right at once (`bubble/Race.kt`). What no one reports is a tap the keyboard itself drops while starting over, a stretch of some 10 milliseconds on an old phone.
  - *Fields with formatting* (bold, links, a mention such as "@name") are only underlined, since writing in them would lose it: use the keyboard there.
  - *Apps built with Jetpack Compose* tell which field has the focus only after one of its events was looked into, which the service does. The lines may be drawn a little off when the app puts a frame around the text.
  - Nothing waits for the server: the bubble opens its panel at any time, while the check is on too, and the panel stays open as you type. Errors already found stay, moved along with the text, until a newer answer replaces them; punctuation asked for at the end of an unfinished sentence is dropped once the sentence goes on. Applying, ignoring and undoing never move your cursor. With more than one error the panel keeps one height, so its buttons stay put from one to the next.
  - The panel can *Always ignore* a word, in the bubble, the spell checker and the text menu, and *Turn off in this app*, for the bubble only. Both lists are in the app, under *Ignored words and apps*.
- **The app's own screens:** the first one says whether it is working, has a field to try it, which the bubble watches like any other, and the two main switches. The rest is one tap away: grammar with your AI, ignored words and apps, the appearance (*Automatic*, *Light* or *Dark*, for the app and for what it draws over the others) and how to use it.
- **A whole passage:** select it and choose *Quindim* in the text menu. A sheet lists every correction with its reason, and *Apply all* gives the app the fixed text. It is copied too, since some apps, Chrome among them, drop the selection it would replace: then paste it over.
- **What it sends:** each finished sentence once, waiting on the server only for those; the sentence being typed goes after a pause. Taking a suggestion asks nothing more, and checked sentences stay in memory only.

There is no store release yet. Download [`quindim-android.apk`](https://github.com/Gabrielmarlier3/quindim/releases/latest/download/quindim-android.apk) from the latest release, or build and install it from a computer with the Android SDK:

```
cd android
./gradlew assembleRelease
adb install app/build/outputs/apk/release/app-release.apk
adb shell pm grant dev.marliere.proofreader android.permission.WRITE_SECURE_SETTINGS
```

- **Signing:** the APK in the releases is signed with Quindim's own key. A build from source is signed with the computer's Android debug key, unless `~/.config/proofreader/android-release.properties` (or the file named by `PROOFREADER_ANDROID_SIGNING`) gives a keystore with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Android refuses an update signed with another key, so moving between the two takes an uninstall.
- **Setup:** open the app and turn the bubble on. For grammar, open *Grammar with your AI*, give the server's address and access key and tap *Save and test*, then *Use Quindim*. Samsung hides the choice of spell checker, so the app makes it with the permission granted above.
  - *Allow*, under *In the background*, lets it check while other apps are on screen, since Android may otherwise put it to sleep or keep it off the network.
  - The same screen says whether the server is answering, or why it failed. It keeps no text.
  - *Open Accessibility* leads to the bubble's switch, under *Installed apps* (or *Installed services* on older Samsung phones). Android 13 and later may gray it out for an app installed by adb: open the app's info, tap ⋮, *Allow restricted settings*, and try again. `adb shell appops set dev.marliere.proofreader ACCESS_RESTRICTED_SETTINGS allow` does the same from the computer.
- **After reinstalling or updating the app, restart the phone.** Android keeps a dead connection to a spell checker that was replaced, seen on Android 10 and 17, and nothing gets underlined until the restart.
- **Force-stopping the app turns the bubble off.** Android drops a stopped app from its accessibility services; turn it on again in the settings. An update with `adb install -r` keeps it on.
