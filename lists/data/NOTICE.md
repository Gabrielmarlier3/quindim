# Data in this folder

`go run ./cmd/gendict` builds `dictionary.pack` and `words.pack`, gzip files under a name that Android does not unpack; `never.txt` is kept by hand. They are data under their own licenses, not under the MIT license of the code, and go inside the extension and the Android app. `words.pack` holds the frequent Portuguese words with how often they are used, and the rarer words and names that could be taken for a typo of one of them.

| Part | Source | License |
|---|---|---|
| Portuguese words | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `pt_br_full`, by Hermit Dave, from OpenSubtitles; filtered, and its first 50,000 reduced to pairs in the dictionary | CC BY-SA 4.0 |
| Portuguese real words | [VERO](https://pt-br.libreoffice.org/projetos/vero) Hunspell dictionary, by Raimundo Santos Moura | LGPL 3 or MPL |
| Names, and most of `never.txt` | [LanguageTool](https://github.com/languagetool-org/languagetool) and its [Portuguese dictionary](https://github.com/languagetool-org/portuguese-pos-dict) | LGPL 2.1 or later |
| English contractions and real words | SCOWL word list and the en_US Hunspell dictionary made from it, by Kevin Atkinson | SCOWL (permissive) |
| English typos | [codespell](https://github.com/codespell-project/codespell) `dictionary.txt`, filtered | CC BY-SA 3.0 |

## Rebuilding

Run from `server/`. It needs `hunspell` with its `pt_BR` and `en_US` dictionaries (`hunspell-pt-br` and `hunspell-en-us` on Debian) and an English word list at `/usr/share/dict/american-english` (`wamerican`). `-jobs` sets how many hunspell processes run at once, half of the cores unless told otherwise.

```sh
curl -fLO https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/pt_br/pt_br_full.txt
curl -fL -o codespell.txt https://raw.githubusercontent.com/codespell-project/codespell/main/codespell_lib/data/dictionary.txt
for list in names.txt non_accented_names.txt accented_names.txt; do
  curl -fL https://raw.githubusercontent.com/languagetool-org/portuguese-pos-dict/main/data/$([ $list = names.txt ] && echo misc || echo ignore)/$list
done > names.txt
curl -fL https://raw.githubusercontent.com/languagetool-org/languagetool/master/languagetool-language-modules/pt/src/main/resources/org/languagetool/resource/pt/{ignore,spelling}.txt | grep -v '^#' >> names.txt
go run ./cmd/gendict -freq pt_br_full.txt -english /usr/share/dict/american-english -codespell codespell.txt -names names.txt
go run ./cmd/gencases
```
