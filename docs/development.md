# Development

```
make dist                   release assets in dist/release for the version in VERSION, with SHA256SUMS

cd server
make vet test               no network, no real claude
make build                  binary for this machine

cd extension
npm ci --maxsockets 4
npm test
npm run typecheck
npm run build               dist/, loaded unpacked

cd android
./gradlew test assembleDebug  unit tests and the debug APK
```

- **Version:** `VERSION` at the root is the only place it is written. The binaries, the extension manifest and the release file names all read it.
- **Half of the machine:** builds and tests never use more than that.
- **The word lists:** `lists/` holds what the fixes without an AI read: `data/` goes inside the extension and the app, `full/` inside the extension, and `cases.json.gz` holds about 17,000 made-up texts with their right answers.
  - The search is written three times: `server/internal/words` (Go), `extension/src/words` (TypeScript) and `words/` of the Android app (Kotlin, without the words in doubt). Go is the reference, and the tests of the other two must give every answer of the cases file. The binary does not carry it.
  - After changing the algorithm or a list, run `go run ./cmd/gencases` in `server/` and make the same change in the other two. How to rebuild the lists is in [`lists/data/NOTICE.md`](../lists/data/NOTICE.md).
  - To compare on real texts, `go run ./cmd/gencases -texts <file with one per line> -locale <pt-BR or en> -out <file>.json.gz`, then run the tests of the extension or the app with `QUINDIM_CASES` naming that file.
  - To measure, `go test -v -run Measure ./internal/words` in `server/` with: `QUINDIM_EVAL_TEXT`, files of real texts, with `QUINDIM_EVAL_LOCALE`, to have every swap and every word in doubt written beside each one and read them; `QUINDIM_EVAL_SLIPS`, `locale:path` files whose words are mistyped; `QUINDIM_EVAL_ACCENTS`, a file whose accents are taken out; `QUINDIM_EVAL_WORDS` and `QUINDIM_EVAL_NEVER` for lists of words. Read the swaps of texts that were not used to tune anything: no more than 9 in 300 may be wrong.
- **What the person decides:** `testdata/behavior.json` holds, scene by scene, how both the extension (`content/memory.ts`) and the app (`bubble/FixMemory.kt`) must act after a fix, an undo, a paste and the like. A new rule goes there first, and into the two.
  - Both also play random typing against a made-up AI that contradicts itself. The tests run a few sequences; `QUINDIM_FUZZ=<first seed>,<how many>` runs more or repeats one.
- **The store package:** `make store` writes `dist/store/quindim-store.zip`; the texts and images are in [`docs/store`](store/README.md).
- **Live tests:** they start real `claude` processes and spend a little of the subscription, with `LIVE_CLAUDE_BINARY`, `LIVE_CLAUDE_MODEL`, `LIVE_CLAUDE_HOME` and either `LIVE_CLAUDE_TOKEN_FILE` or `LIVE_CLAUDE_CONFIG_DIR`, in `server/`.
  - `go test -tags live ./internal/agent/` checks one process at a time and reports its times and memory.
  - `go test -tags live ./internal/runner/` checks 36 sentences with 40 known errors through the whole service, in pairs as the clients send them. It fails below 95%, the bar for a new AI, or on any edit to a correct sentence. Haiku, the light model a computer uses with Claude, is mostly under that bar, at 35 to 38; run it after changing the prompt, the schema, the input or the model. It needs `LIVE_CLAUDE_CONFIG_DIR`.
- **Android debug build:** it also reaches `http://127.0.0.1`, for a test server through `adb reverse`, and has a plain text field (`TestFieldActivity`) for trying the spell checker on a device.
- **Extension ID:** the manifest's `key` pins it to `eienmdepmcdainljclahkdmdlabghgim`, the ID the helper allows. `PROOFREADER_HOST_PERMISSIONS` grants a build access to a self-hosted server at install time.

`server/docs/cli-contract.md` records the `claude -p` behavior the helper depends on and how each point was checked.

## Releases

A tag `v<version>` matching `VERSION` makes the release workflow run the tests, build the assets with `make dist` and publish them with the notes in `docs/releases/<version>.md`.

## Next

- Signing the Windows binary, through the free open source program of SignPath Foundation.
- The Chrome Web Store and winget.
- macOS.
- Android: a store.
