# Later

| Idea | What it would bring | What holds it back |
|---|---|---|
| Rules for common mistakes, such as `as vezes`, `a gente fomos`, `fazem dois anos` | Some grammar at almost no size | A trimmed set of LanguageTool's would have caught 4 of the 192 grammar fixes an AI made |
| Grammar model on the computer, as a separate download | Agreement, `crase`, `esta` for `está` | Size: [gector-bert-pt-br](https://huggingface.co/proofbird/gector-bert-pt-br) is 437 MB. Its numbers are its author's and were not checked here |
| Tuning that model on informal Brazilian Portuguese | Fewer misses in chat messages | Needs the idea above first, and texts that may be used for training |
| The Android app with no server at all | Instant fixes for who has no server; they already work without one | Its screens and the bubble still ask for a server first |
| `e` for `é`, `esta` for `está`, `a` for `à` without an AI | The most common accents still missed | They depend on the words around; a small model of word pairs would have to be measured |
| Words in doubt in the Android app | The same options as in the browser | The full lists would double its size |
| Firefox | More people | Its extensions have no service worker, and some calls differ |
