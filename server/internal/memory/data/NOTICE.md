# Data in dictionary.tsv.gz and words.tsv.gz

`go run ./cmd/gendict` builds both files. They are data under their own licenses, not under the MIT license of the code. `words.tsv.gz` holds the frequent Portuguese words with their counts, from FrequencyWords, and the real words a guess must leave alone, which VERO or SCOWL accept.

| Part | Source | License |
|---|---|---|
| Portuguese words | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `pt_br_50k`, by Hermit Dave, from OpenSubtitles; filtered and reduced to pairs | CC BY-SA 4.0 |
| Portuguese spelling check | [VERO](https://pt-br.libreoffice.org/projetos/vero) Hunspell dictionary, by Raimundo Santos Moura, used only to filter | LGPL 3 or MPL |
| English contractions | SCOWL word list, by Kevin Atkinson | SCOWL (permissive) |
| English typos | [codespell](https://github.com/codespell-project/codespell) `dictionary.txt`, filtered | CC BY-SA 3.0 |

## Rebuilding

Run from `server/`. It needs `hunspell` with its `pt_BR` dictionary (`hunspell-pt-br` on Debian) and an English word list at `/usr/share/dict/american-english` (`wamerican`).

```sh
curl -fLO https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/pt_br/pt_br_50k.txt
curl -fL -o codespell.txt https://raw.githubusercontent.com/codespell-project/codespell/main/codespell_lib/data/dictionary.txt
go run ./cmd/gendict -freq pt_br_50k.txt -english /usr/share/dict/american-english -codespell codespell.txt
```
