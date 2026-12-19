# Chrome Web Store

What the store asks for, ready to paste. `make store` writes the package, `dist/store/quindim-store.zip`: the release build without the manifest's `key`, which the store refuses in a first upload.

- **Listing:** [English](listing.en.md) and [Portuguese](listing.pt-BR.md). Category: *Tools*. Language: English, with Portuguese (Brazil) as a translation.
- **Images:** `docs/store/images`, 1280x800 screenshots in both languages and a 440x280 tile. The icon is `extension/static/icons/128.png`.
- **Privacy policy:** `https://github.com/Gabrielmarlier3/quindim/blob/main/PRIVACY.md`.

## Privacy tab

- **Single purpose:** Fix the spelling and grammar of what the person types in text fields.
- **Host access (all sites, through the content script):** People write on every site. The extension reads only the text field being typed in, to underline and fix its words there. Without an AI it sends nothing.
- **storage:** Keeps the settings, the ignored words and the sites turned off.
- **activeTab:** Shows the current site in the popup, with the switch that turns the extension off there.
- **nativeMessaging (optional):** Asked for only when the person connects an AI of their own computer, through a helper they install.
- **Optional host permissions:** Asked for only when the person types the address of a server of their own, and only for that address.
- **Remote code:** None. Everything runs from the package; the word lists are data.
- **Data used:** *Website content* (the text of the field). It is not sold, not used for anything but the single purpose, and leaves the computer only when the person connects an AI, after a notice in the popup.

## The ID

The helper answers only the ID that the release build has. Put `key.pem`, the private key of that ID, in the root of the first package so the store keeps it. If the store gives another one, add it to `ExtensionIDs` in `server/internal/install/layout.go` and release the helper again.
