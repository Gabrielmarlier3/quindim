# The `agy` contract

What `server/internal/antigravity` relies on, checked against the Antigravity CLI 1.1.27 and 1.6.1, December 2026. The captured run is `testdata/antigravity-check.jsonl`.

```
agy -p "" --input-format stream-json --output-format stream-json --json-schema <schema> --disable-slash-commands --effort low [--model <m>]
```

| Behavior | How it was checked |
|---|---|
| With `--input-format stream-json`, agy waits for `{"event":"user","message":{"content":…}}` lines on stdin and runs a turn for each; closing stdin ends the run. The schema applies to the final result. | A live run, captured. |
| The output is `init`, `step_update` and `result` events. An answer takes only the steps `user_input`, `agent_response` and `finish`. `result` carries `status` (`SUCCESS` on success) and `structured_output`. | The captured run. |
| agy reads its settings and keeps its conversations under `HOME`, while the sign-in stays in the system keyring: a run with `HOME` set to an empty folder holding only Quindim's settings is still signed in. | Live runs with another `HOME`. |
| `init` lists every tool of the agent, 57 of them, whatever the deny rules of the settings or the `tools: []` of a custom agent say; a custom agent picked with `--agent` also lost the structured output and took four turns. So a run is refused when it takes any step other than answering. | Live runs. |
| The settings take the rules `command`, `read_file`, `write_file`, `read_url`, `execute_url` and `mcp`, and ignore the ones they do not know. `agentMode` is `auto` unless told otherwise; `""` is the mode that asks first, which `-p` answers with a refusal. `enableTelemetry` is not read: the choice is kept with the account. | The [settings schema](https://antigravity.google/schemas/v1/settings.json) and the documents on [permissions](https://antigravity.google/docs/permissions/?tab=cli). |
| A run that fails puts the reason in the `error` of `result` and leaves `response` empty. Signed out, it waits for a sign-in past the 30 seconds of a check, so `agy login --status`, from 1.5.28 on, is asked first: it exits 1 when signed out. | Signed-out runs with an empty home, and the [documents](https://antigravity.google/docs/cli/headless/). |
| There is no flag for a system prompt, so Quindim's instructions go before the text in the user turn. | `agy --help`. |
| `--mode plan` has no effect together with `--disable-slash-commands`. | Its warning on a live run. |
| Nothing in the output says how a run was paid; `init` names the model only when `--model` is given. | The captured run. |
| On the account tested, whose plan lists only Claude models, the default model caught 40 of the 40 known errors in four runs on 1.6.1 and one on 1.1.27, about 8 s a check and about 23,000 input tokens each. The Gemini defaults of other accounts were not measured. | `go test -tags live ./internal/runner/` with `LIVE_AI_BACKEND=antigravity`. |
