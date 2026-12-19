# Word lists

`go run ./cmd/gendict` builds the `.pack` files here and in `lists/full`, gzip files under a name that Android does not unpack. `never.txt`, `lists/accents.txt` and `lists/mistakes.txt` are kept by hand. They are data under their own licenses, not under the MIT license of the code; `LICENSES.txt` has the texts. This folder goes inside the extension and the Android app, and `lists/full` inside the extension alone.

| File | What it holds |
|---|---|
| `dictionary.pack` | Misspellings with a single fix in Portuguese and English, and words that only look like one, with no fix |
| `words.pack`, `english.pack` | The frequent words of each language with how often they are used, and the rarer words and names that could be taken for a typo of one of them |
| `never.txt` | Words that nothing automatic may write |
| `full/portuguese.pack`, `full/english.pack` | Every word of each language, as a graph, to tell the unknown ones |

| Part | Source | License |
|---|---|---|
| How often words are used | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `pt_br_full` and `en_full`, by Hermit Dave, from OpenSubtitles; filtered | CC BY-SA 4.0 |
| Portuguese words | [VERO](https://pt-br.libreoffice.org/projetos/vero) Hunspell dictionary, by Raimundo Santos Moura | LGPL 3 or MPL |
| Spellings of Portugal, only to leave them alone | [Natura](https://natura.di.uminho.pt) Hunspell dictionary, by José João de Almeida, Rui Vilela and Alberto Simões, Universidade do Minho | GPL 2, LGPL 2.1 or MPL 1.1 |
| Names, and most of `never.txt` | [LanguageTool](https://github.com/languagetool-org/languagetool) and its [Portuguese dictionary](https://github.com/languagetool-org/portuguese-pos-dict) | LGPL 2.1 or later |
| English words and contractions | [SCOWL](http://wordlist.aspell.net), by Kevin Atkinson | SCOWL (permissive) |
| English typos | [codespell](https://github.com/codespell-project/codespell) `dictionary.txt`, filtered | CC BY-SA 3.0 |

## By hand

- `lists/accents.txt`: Portuguese words that read as another one without their accent, such as `até` and `ate`, but hardly ever are. Each was read in real texts before it went in.
- `lists/mistakes.txt`: a misspelling, a tab and its fix; with nothing after the tab, a word to leave alone.

## Rebuilding

Run from `server/`. It needs `hunspell` with its `pt_BR` dictionary and the SCOWL lists (`hunspell`, `hunspell-pt-br`, `wamerican`, `wamerican-large`, `wbritish-large`, `wamerican-insane` and `wbritish-insane` on Debian). It takes a few minutes; `-only` builds one part and `-jobs` sets how many words are worked on at once, half of the cores unless told otherwise.

```sh
curl -fLO https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/pt_br/pt_br_full.txt
curl -fLO https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/en/en_full.txt
curl -fL -o codespell.txt https://raw.githubusercontent.com/codespell-project/codespell/main/codespell_lib/data/dictionary.txt
curl -fLO https://raw.githubusercontent.com/LibreOffice/dictionaries/master/pt_PT/pt_PT.{aff,dic}
for list in misc/names.txt ignore/non_accented_names.txt ignore/accented_names.txt; do
  curl -fL https://raw.githubusercontent.com/languagetool-org/portuguese-pos-dict/main/data/$list
done > names.txt
curl -fL https://raw.githubusercontent.com/languagetool-org/languagetool/master/languagetool-language-modules/pt/src/main/resources/org/languagetool/resource/pt/{ignore,spelling}.txt | grep -v '^#' >> names.txt
go run ./cmd/gendict -freq pt_br_full.txt -english-freq en_full.txt -codespell codespell.txt -names names.txt -european ./pt_PT
go run ./cmd/gencases
```
