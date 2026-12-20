# Quindim

**English** · [Português](README.pt-BR.md)

Quindim fixes what you type in the browser. Accents and typos are put right as soon as you finish a word, in English and Brazilian Portuguese, on your own computer: nothing you type is sent anywhere. If you already pay for an AI, connect it and Quindim checks grammar and punctuation too.

<p align="center"><img src="docs/images/en/basic.png" width="784" alt="An e-mail being written, with words fixed on their own underlined in dashed green and a card offering Keep and Undo"></p>

The name comes from Quindim, the rhinoceros who guides the children through grammar in *Emília no País da Gramática* (Emília in the Land of Grammar), by Monteiro Lobato, published in 1934 and now in the public domain.

## Install it

It works in Chrome, Edge, Brave and Vivaldi, on Windows, Linux and Mac. It isn't in the Chrome Web Store yet, so you load it in developer mode. It takes a minute.

1. Download [`quindim-extension.zip`](https://github.com/Gabrielmarlier3/quindim/releases/latest/download/quindim-extension.zip) and unzip it somewhere it can stay. The browser loads the extension from that folder, so don't delete it afterwards.

   <img src="docs/images/release-extension.png" alt="The release page, with quindim-extension.zip highlighted in the list of files">

2. Open `chrome://extensions` in the address bar (`edge://extensions` on Edge, `brave://extensions` on Brave).
3. Turn on **Developer mode** (1), click **Load unpacked** (2) and choose the folder you unzipped, the one with `manifest.json` inside.

   <img src="docs/images/en/developer-mode.png" alt="The extensions page, with the Developer mode switch and the Load unpacked button numbered 1 and 2">

   Quindim shows up in the list:

   <img src="docs/images/en/loaded.png" width="448" alt="The Quindim card on the extensions page, turned on">

4. Click the puzzle piece next to the address bar and pin Quindim, so its button stays in sight.

   <img src="docs/images/en/pin.png" width="370" alt="The extensions menu, with the pin next to Quindim highlighted">

That's it. A page opens for you to try it. Reload the tabs you already had open, and leave **Developer mode** on: without it the browser turns Quindim off.

## Updating

When a new version comes out, the Quindim button gets a blue arrow and says so. **How to update** opens three steps: download, replace the files in the folder, reload. Your settings stay.

<p align="center"><img src="docs/images/en/update.png" width="640" alt="The three steps to update: download the new version, copy it into the Quindim folder and reload Quindim"></p>

## Using it

- Write in any text field. A misspelled word is fixed when you finish it, and gets a dashed green line. Hover it to see what changed, and **Undo** if you meant it that way.
- A word it doesn't know, or that could be more than one, gets a red line. Click it and pick one of up to three options.

  <img src="docs/images/en/options.png" width="784" alt="An unknown word underlined in red, with a card offering “screen”, “scream” and “cream”">

- It changes a word only when it is all but sure. Names, acronyms and code are left alone, and text you paste is only underlined.
- The badge in the corner of the field opens every correction at once, and so does `Alt+Shift+K`.
- Prefer to decide every time? Turn off **Fix spelling on its own** in the Quindim button, and the words are only underlined. The same button turns Quindim off for one site, or everywhere.

  <img src="docs/images/en/popup-auto-fix.png" width="460" alt="The Fix spelling on its own switch in the Quindim button">

It works with spelling: mistakes that depend on the meaning, such as *its* for *it's*, need an AI.

## Grammar too, with your AI

Optional. Quindim can use the AI you already pay for, through that company's own command-line tool, so there is no API key to buy. Grammar and punctuation mistakes then get their own lines, each with a short reason.

<p align="center"><img src="docs/images/en/hero.png" width="784" alt="An e-mail being written, with mistakes underlined and a card suggesting “it's” in place of “its”"></p>

The badge lists them by kind, to apply one by one or all together.

<p align="center"><img src="docs/images/en/list.png" width="640" alt="The list of corrections next to the e-mail, with filters by kind and an Apply all button"></p>

With an AI connected, the sentences you type go to its company. Without one, nothing you type leaves your computer.

### 1. Your AI's tool

Install one of these, open a terminal and sign in with your account. You can have more than one.

| AI | Plan | Tool | Sign in |
|---|---|---|---|
| Claude | Pro, Max or Ultra | [Claude Code](https://code.claude.com/docs/en/setup) | `claude`, then `/login` |
| ChatGPT | Any; on Free and Go, as OpenAI rolls it out | [Codex CLI](https://github.com/openai/codex): `npm i -g @openai/codex` | `codex login` |
| Google (experimental) | Any Google account, Free included | [Antigravity CLI](https://antigravity.google/docs/getting-started/?tab=cli) | `agy` |

### 2. The helper

Windows and Linux only, for now. A browser extension can't use your AI plan by itself, so a small program on your computer does it for it. It finds every tool from the table that you have. Get it from the [latest release](https://github.com/Gabrielmarlier3/quindim/releases/latest):

- **Windows:** download [`quindim-windows-amd64.exe`](https://github.com/Gabrielmarlier3/quindim/releases/latest/download/quindim-windows-amd64.exe) and open it. The file isn't signed yet, so Windows may say it protected your PC: click *More info*, then *Run anyway*.
- **Linux:** paste this in a terminal:

  ```
  curl -fsSL https://github.com/Gabrielmarlier3/quindim/releases/latest/download/install.sh | sh
  ```

Browsers installed as Flatpak or Snap can't start the helper; the installer tells you if it finds one. [More about the helper](docs/helper.md).

### 3. Connect it

Click the Quindim button, then **Connect an AI** and **This computer**, and let the browser allow it. When it says **Ready to check**, you're done. With more than one AI on the computer, pick the one that answers right there.

<img src="docs/images/en/popup-connect.png" width="460" align="top" alt="The Quindim button with the notice about what an AI receives, and the choices This computer and Server"> <img src="docs/images/en/popup-ready.png" width="460" align="top" alt="The Quindim button showing Ready to check">

**Use without AI**, in the same place, goes back.

## On your phone (Android)

The Android app fixes accents and typos inside your other apps, with the keyboard you already use. When you pause, the misspelled words are swapped and get a dashed green line, and a bubble next to the field shows what changed, with an **Undo** for each word. A word it is not sure of gets a red line, and the bubble offers up to three options. It all happens on the phone: nothing you type is sent.

1. On the phone, download [`quindim-android.apk`](https://github.com/Gabrielmarlier3/quindim/releases/latest/download/quindim-android.apk) and open it. Android asks you to allow installs from the browser. If Play Protect warns about an unknown app, install it anyway.
2. Turn the bubble on: open Quindim, tap **Open Accessibility**, then Quindim under *Installed apps* (or *Installed services*), and switch it on. On Android 13 and later, if the switch is grayed out, open the app's info, tap ⋮, choose **Allow restricted settings** and try again.

   <img src="docs/images/en/phone-accessibility.png" width="360" alt="Android's accessibility page for Quindim, switched on">

That's it. The fixes are already on, and the app has a field to try them right there.

<p align="center">
  <img src="docs/images/en/phone-home.png" width="360" align="top" alt="The app's first screen: On in every app, a field to try it with two words fixed and the two main switches">
  <img src="docs/images/en/phone-doubt.png" width="360" align="top" alt="The bubble's panel with a word in doubt and the options wallet, wales and let">
</p>

### Grammar on your phone

To point out grammar and punctuation too, and have the AI pick the words in doubt by the context, the app needs **a server of your own** running `quindim serve`, with the AI you already pay for: a computer at home or a small cloud server, reached over your network or a VPN such as Tailscale. [Setting up the server](docs/server.md).

<p align="center">
  <img src="docs/images/en/phone-bubble.png" width="360" align="top" alt="A message on the phone with words fixed, two grammar mistakes underlined and a bubble showing 2">
  <img src="docs/images/en/phone-panel.png" width="360" align="top" alt="The bubble's panel showing one mistake, with Apply, Ignore and Fix all 2">
</p>

1. In the app, open **Grammar with your AI**, enter your server's address and access key and tap **Save and test**.

   <img src="docs/images/en/phone-settings.png" width="360" alt="The Grammar with your AI screen, with the fields for the address and the key">

2. On the same screen, under **In the background**, tap **Allow**, so it keeps checking while you use other apps.
3. Restart the phone once.

With a server, the app can also be the phone's spell checker and fix a selected passage from the text menu. [More about the Android app](docs/android.md).

## Questions

**Does it cost anything?** No. With an AI, it runs on your plan, like the AI's own tool does, and counts toward the same usage limits. Quindim refuses to run a check that would bill an API key or credits you bought.

**What does it send?** Without an AI, nothing you type. Twice a day at most it asks GitHub whether there is a new version, which you can turn off in the advanced settings. With an AI, it sends the sentences you write in text fields, to the company of the AI you picked, through its tool on your computer. It never reads password, card, e-mail or number fields, and you can turn it off per site. [Privacy policy](PRIVACY.md).

**Does it keep my text?** No. With an AI, to answer repeated sentences faster it keeps a fingerprint of each one and the fixes found, never the sentence itself.

**Which AI is best?** In our test of 40 known mistakes, run several times, Google's Antigravity caught all 40, Claude Sonnet and ChatGPT (Codex) 38 or 39 and Claude Haiku 35 to 38. Codex takes about 4 s per check, Antigravity about 8 s. GitHub Copilot is next; Perplexity has no way to use its subscription outside its own apps.

**Is it made by Anthropic, OpenAI or Google?** No, it's an independent project.

**Google Docs?** Not supported: Docs draws its text in a way extensions can't read.

## More

- [Privacy policy](PRIVACY.md)
- [How it works](docs/how-it-works.md)
- [The helper](docs/helper.md)
- [Running your own server](docs/server.md)
- [The Android app in detail](docs/android.md)
- [Building from source](docs/development.md)

MIT license, see [LICENSE](LICENSE). The word lists have [licenses of their own](lists/data/NOTICE.md).
