# How Quindim works

## How it reaches the AI

A browser extension cannot use an AI subscription by itself: the subscription sign-in only works inside each company's own command-line tool. So Quindim has two parts:

- **The extension** (`extension/`) reads the fields you type in and draws the underlines, the card of one issue and the list of all of them.
- **The Android app** (`android/`) fixes spelling by itself in any app, and checks grammar through a server of your own.
- **The helper** (`server/`, one Go binary) runs the tool of the AI you picked and answers the extension. It runs in one of two ways:
  - **On this computer** (the default): the browser starts the helper through native messaging, and the helper uses the sign-in the tool already has. Nothing listens on the network.
  - **On a server of your own**: `quindim serve` answers HTTPS requests that carry an access key, for all your devices.

```
field → content script → service worker → native messaging (or HTTPS) → helper → the AI's tool (no tools of its own, JSON Schema)
```

## Which AI answers

The helper of a computer runs every tool it found at install, and the extension button picks which one answers. Each one is held to the person's plan the same way: the variables that would bill an API key are dropped, a run that reports another way of paying is refused, every tool of the agent is off, and the answer must match the same JSON Schema.

| AI | Tool and how it runs | Held to the plan by | Model | Live test (40 errors) |
|---|---|---|---|---|
| Claude | `claude -p`, one process per check, kept waiting | the stream's `apiKeySource` and model, and no usage beyond the plan | Haiku on a computer, Haiku or Sonnet on a server | Sonnet 38 or 39, Haiku 35 to 38 |
| ChatGPT | `codex app-server`, one process for every check, each check an ephemeral thread | `account/read` must say `chatgpt`, the thread's provider and model, no instructions of the person loaded, a plan window used up, or a plan that no longer covers a check, stops before purchased credits | `gpt-6-luna`, medium effort | 38 or 39, about 4 s a check |
| Google (experimental) | `agy -p`, one process per check in a home of its own that is removed afterwards | Quindim's own settings, with the mode that asks first, every tool denied and nothing that bills a Cloud project or credits; agy says nothing about how a run was paid | the account's default | 40, about 8 s a check |

Antigravity has no flag for a system prompt, so the instructions go before the text, and its terms forbid using it as another program's inference backend: it is marked experimental for that reason. GitHub Copilot is planned. Perplexity has no way to use a Pro or Max plan outside its own apps, only a separately paid API, so it is not offered.

## Using the extension

- **Without an AI:** how the extension comes. It fixes spelling by itself, as [below](#without-an-ai); everything here about grammar, punctuation and waiting for an answer is for who connects one.
- **Underlines:** red for spelling, amber for grammar, teal for punctuation. With the caret on one, a card shows the suggestion and its reason.
- **The list:** the badge at the corner of the field, or `Alt+Shift+K`, opens every correction of the field beside it.
  - *Apply all* and *Ignore all*, or only one kind after picking its filter, each with an undo;
  - the arrows pick a row, `Enter` applies it, `Delete` ignores it and `Ctrl+Enter` applies all;
  - *Always ignore* puts a word in your dictionary, so it is not underlined on any site.
- **Fixing spelling on its own:** *Fix spelling on its own*, in the extension button, on for who installs it from 0.6.0 on. Spelling fixes (accents and misspelled words) then go into the text as soon as they come back, and grammar and punctuation stay underlined for you to decide.
  - A fixed word gets a dashed green underline. Hovering it, or putting the caret on it, opens a card with the old word: *Undo* puts it back, *Keep* removes the mark and *Always ignore* also puts the old word in your dictionary.
  - What you decide holds, as [below](#what-you-decide): a word is fixed on its own once at most, and one you took back is left alone.
  - A word with only one possible fix, such as "nao" or "dont", or an obvious typo, such as "porblema", does not wait for the AI: as soon as you finish it with a space, a line break or `, ; ? !`, the extension looks it up in the word lists it carries and swaps it at once. This needs no helper, no server and no network, and sends nothing. With an AI, the sentence is still checked by it afterwards. A last word sent with nothing after it is not looked up.
  - A fix from the AI waits for a short pause in your typing. No fix ever touches the word at the caret, text you pasted or text the field already had, and the caret stays where it was. The field's own `Ctrl+Z` undoes a fix too.
- **The extension button:** turns checking on or off, everywhere or on the current site, and connects an AI, through the helper of this computer or a server of your own. Each starts working only when it is ready: the helper once it answers, the server once its address and key are saved. *Use without AI* goes back.
- **Advanced settings:** the appearance (light, dark or as the browser), the shortcut, the pause before the sentence being typed is sent, the words of the dictionary, the sites turned off and whether to tell of a new version.
- **A new version:** an install from a folder is never updated by the browser, so the extension asks GitHub's API for the number of the latest release, twice a day at most, when its service worker happens to be awake. It needs no permission for that, and uses only a tag written as `v1.2.3`.
  - The button gets an arrow, on the tabs with no count, until the person opens it. The advanced settings show the steps, and their last button reloads the extension from its folder and tells which version came up.
  - An install from a store, which the browser updates, never asks (`chrome.management.getSelf`).

## What you decide

The extension and the Android app keep, for each field, what was fixed and what you said about it. Both follow the same rules, played by the tests of each from [`behavior.json`](../testdata/behavior.json):

- **A word is changed on its own once at most.** If the AI would rather have another word there, it is only underlined.
- **A word you took back is left alone in that text,** with no fix and no underline, wherever you write it there. *Undo*, `Ctrl+Z`, the editor's own undo and erasing the fix to type the word again all count.
- **A word you kept, or picked yourself, is settled:** nothing changes it afterwards.
- ***Ignore* lasts as long as the text,** however the sentence goes on or the AI rewords it.
- **What you did not type is only underlined:** what you paste, and what the field already had.
- **"That text" ends when the field is emptied at once,** as when a message is sent. Erasing it letter by letter, or leaving the field and coming back, changes nothing. None of this is written to disk.
- ***Always ignore* is for good,** on that device. The word joins your dictionary, in the advanced settings of the extension or the app's screen, where it can be taken out.
- The same mistake elsewhere in the text is still fixed, unless you took it back.

## What it reads and sends

- **Fields it reads:** textareas, text inputs and editable areas such as the editors of Gmail, Slack or WhatsApp Web.
  - It never reads password, e-mail, number, phone, URL, card or one-time-code fields, read-only fields or code editors (CodeMirror, Monaco, Ace).
  - Google Docs draws its text on a canvas and is not supported.
- **When it sends:** text is checked sentence by sentence.
  - A sentence that ends in a period, question mark or exclamation mark goes as soon as it ends, while you write the next one;
  - the sentence you are still typing waits for a pause, one second unless you change it in the advanced settings;
  - only sentences that changed are sent, two per request, nearest the cursor first, and up to three requests at a time; the ones already checked are remembered until the browser closes, in memory, never on disk. A long pasted text gets underlined bit by bit.
- **Where the text goes:** nowhere without an AI. With one, to the company of the AI you picked (Anthropic, OpenAI or Google), through its tool, like any prompt you type there. You can turn checking off everywhere or on one site from the extension button.
- **What the helper remembers:** a sentence it already checked is answered at once, without the AI. Each AI and model keeps its own sentences and words.
  - It keeps, in an SQLite database, the fixes found for each sentence under a SHA-256 fingerprint of the sentence, never the sentence itself. The fixes do hold the wrong words and their suggestions.
  - A first answer is provisional: the next time the sentence comes, the AI is asked again in the background, and only two agreeing answers confirm it.
  - A sentence unused for 90 days is forgotten, and every use renews it.
  - Words that exist in no language you write and have one correction, such as "amanha", join a list once the AI marks them so in three different sentences, and are blocked for good if it ever fixes them otherwise. A sentence is also looked up with those words fixed, so "Vou amanha cedo." is answered at once when "Vou amanhã cedo." was checked before.
  - *Ignore* or *Undo* on a fix makes the helper forget that sentence and keep the word out of the list.

## Without an AI

The extension and the Android app fix spelling with word lists they carry. With an AI connected, this goes on working, and the words in doubt are left to the AI.

- **The lists:** the extension reads them, in about 0.2 seconds, when you click in a field, and the browser drops them from memory some 30 seconds after the last use. They take about 25 MB of memory while you type.
- **What is fixed at once:**
  - about 63,000 known misspellings with a single fix, such as "nao", "concerteza" or "teh";
  - typos in the 79,000 most used Portuguese words and the 50,000 most used English ones: swapped letters, a doubled letter, half of a double one, a letter left out in the middle, and spellings taken for one another, such as `g` for `j` in Portuguese or `ie` for `ei` in English. In English these last ones are undone only in long words, for they were wrong too often in short ones.
- **What keeps it from changing a right word:**
  - the right word must be common and far likelier than any other up to a few slips away, more so in a short word, and a typo must be at least ten times rarer than it;
  - real words are left alone, however rare: those of both languages, with the spellings of Portugal and Britain, and names;
  - so are a word that may not be finished, two words without the space between them, and diminutives and the like;
  - a capitalized word in the middle of a sentence, a word in capitals, tags, addresses and code are never touched, and the first word of a sentence only gets its accents;
  - a word is only fixed in the language of the words around it, the one that has the most of them. Text in Spanish is told apart and left alone, and so is text in other languages.
- **Words in doubt:** a word in no list gets a red underline and up to three options, the likeliest first. Names, abbreviations, laughs and codes are left out, and nothing is underlined where too many words are unknown. They are never applied on their own nor by *Apply all*, and only show without an AI. The Android app shows them too while its server does not answer.
- **Words only you write:** nothing that goes in on its own, the AI's fixes included, ever writes a word of [`never.txt`](../lists/data/never.txt), a list of swear words and others that would embarrass you. Such a suggestion of an AI is only underlined, and *Apply all* leaves it out. The extension and the app check it themselves, whatever the server.
- **What it misses:** what depends on the meaning, such as "esta" for "está", "e" for "é" or "its" for "it's", and a slip onto a neighbor key, which it only underlines.

How the lists are made, their sources and licenses are in [`lists/data/NOTICE.md`](../lists/data/NOTICE.md).

## Your subscription, and its limits

- **Billing guards for Claude:**
  - claude gets the environment of your session minus every variable that would sign in or bill another way (`ANTHROPIC_*`, `CLAUDE_CODE_OAUTH_TOKEN`, `CLAUDE_CODE_USE_*`);
  - it runs in safe and restricted mode, so your plugins, hooks and CLAUDE.md files never take part;
  - every check verifies on claude's own stream that it ran on the subscription with the model it asked for and was not billed beyond the plan. Otherwise checking stops until the helper restarts.
- **Billing guards for the other AIs:** the table in [Which AI answers](#which-ai-answers) lists what each one checks. Codex drops `OPENAI_API_KEY`, `CODEX_API_KEY`, `CODEX_ACCESS_TOKEN` and `OPENAI_BASE_URL`, and allows only a ChatGPT sign-in; agy drops `GEMINI_API_KEY`, `GOOGLE_API_KEY`, `AGY_ADC_AUTH`, `GOOGLE_GEMINI_BASE_URL`, `GOOGLE_APPLICATION_CREDENTIALS` and `GOOGLE_CLOUD_*`.
- **Usage:** checks count against the same usage limits as your own Claude Code sessions. The helper on your computer uses Haiku, the lightest model, and caps checks at 300 per hour.
- **Terms:**
  - Anthropic's terms let a person sign in to the unmodified Claude Code with their own subscription, and say that `claude -p` usage [draws from the subscription limits](https://support.claude.com/en/articles/15036540-use-the-claude-agent-sdk-with-your-claude-plan);
  - they also forbid third parties from routing requests through Free, Pro or Max credentials on behalf of their users;
  - Quindim never touches your credentials: it only runs the Claude Code you installed, signed in with your account, for you. Whether that fits ordinary individual use is your call;
  - read https://code.claude.com/docs/en/legal-and-compliance before you rely on it.
  - OpenAI's terms forbid extracting output programmatically, while its app-server is documented for integration into other products; Google's Antigravity terms allow its headless mode but forbid using it as a raw model proxy or inference backend. Each person signs in with their own account and decides for themselves; none of these allows sharing one account among several people.
