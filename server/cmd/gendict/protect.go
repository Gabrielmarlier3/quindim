package main

import (
	"maps"
	"slices"
	"strings"
	"sync"
	"unicode/utf8"

	"proofreader/internal/words"
)

const fewestUses = 20

var slang = strings.Fields(`aham uhum eita vish kkkk rsrs sdds prints deploy commit docker webhook endpoint backend frontend backoffice buildar commitar mergear printar deployar login logout wifi
	aff affs aeee afff ahhh obg obgd vcs blz vlw flw tmj pfv pfvr sqn aki eh neh naum mano mina mds slk hehe haha hihi huehue oxe oxi uai bah tche perai peraí bora simbora partiu zap zapzap zapzao whats whatsapp insta
	instagram face facebook twitter tiktok youtube telegram gmail hotmail google uber ifood pix boleto app apps reels stories feed post posts postar postou like likes hater haters crush look trend meme memes
	selfie emoji emojis emoticon sticker stickers gif gifs link links online offline site sites blog blogs email emails spam chat chats bot bots bug bugs bugado bugou bugar print printou printei scroll
	dev devs front back stack bugzinho refactor refatorar refatorado refatorei mockar mockado mock mocks debugar debugando deployado deployei commitei commitado pushar pullar merge merges branch branches repo repos
	dashboard dashboards feedback feedbacks briefing call calls meeting meetings job jobs freela freelas home office coworking startup startups notebook notebooks tablet tablets smartphone smartphones
	playlist playlists podcast podcasts streaming streamer streamers gamer gamers game games gameplay skin skins lag lagado lagando hype cringe shippar stalkear stalkeando zoar zoando zoeira treta tretas
	rolê roles rolezinho balada sextou tb tbm vc q pq hj dps msm cmg ctg qdo`)

// surnames read as a word that lacks its accent, and the lists of names do not have them.
var surnames = strings.Fields("dai espirito faco irma malicia mare merce moco pacifico panico pascoa peca")

// frequent returns the Portuguese words used often enough to be told apart from a typo, with their counts rounded as the server reads them.
func frequent(counts map[string]int, pt checker) (map[string]int, error) {
	var often []string
	for word, count := range counts {
		if count >= fewestUses && letters(word) && utf8.RuneCountInString(word) > 1 {
			often = append(often, word)
		}
	}
	real, err := pt(func(yield func(string) bool) {
		for _, word := range often {
			if !yield(title(word)) {
				return
			}
		}
	})
	if err != nil {
		return nil, err
	}
	known := map[string]int{}
	for _, word := range often {
		if real[title(word)] {
			known[word] = words.Uses(words.Quarters(counts[word]))
		}
	}
	return known, nil
}

// protect returns the words that read as a slip in a frequent one though they are words of their own: those of the lists given and those used too often for a slip.
func protect(fixer *words.Fixer, known, counts map[string]int, jobs int, real map[string]bool) map[string]bool {
	protected := map[string]bool{}
	var mu sync.Mutex
	every(slices.Collect(maps.Keys(real)), jobs, func(word string) {
		if _, sure := fixer.Likely(word); sure && known[word] == 0 {
			mu.Lock()
			protected[word] = true
			mu.Unlock()
		}
	})
	every(slices.Collect(maps.Keys(counts)), jobs, func(word string) {
		if fix, sure := fixer.Likely(word); sure && known[word] == 0 && ownWord(word, fix, counts) {
			mu.Lock()
			protected[word] = true
			mu.Unlock()
		}
	})
	return protected
}

// slipsIn returns the ways of mistyping the words that may be put in place of another that are words of some language, with their accents.
func slipsIn(known map[string]int, jobs int, languages ...map[string]bool) map[string]bool {
	written := map[string][]string{}
	for _, language := range languages {
		for word := range language {
			bare := words.Bare(word)
			written[bare] = append(written[bare], word)
		}
	}
	var often []string
	for word, count := range known {
		if count >= words.CommonEnough {
			often = append(often, word)
		}
	}
	real := map[string]bool{}
	var mu sync.Mutex
	every(often, jobs, func(word string) {
		var found []string
		words.Portuguese.Slips(word, func(typed string) { found = append(found, written[typed]...) })
		mu.Lock()
		defer mu.Unlock()
		for _, word := range found {
			real[word] = true
		}
	})
	return real
}

// ownWord says whether a word is used too much, next to the one it looks like, to be a slip in it.
func ownWord(word, fix string, counts map[string]int) bool {
	return counts[word]*words.Rarer > counts[fix]
}

// every calls do with each word, in as many goroutines as jobs.
func every(all []string, jobs int, do func(string)) {
	var group sync.WaitGroup
	for job := range jobs {
		group.Go(func() {
			for i := job; i < len(all); i += jobs {
				do(all[i])
			}
		})
	}
	group.Wait()
}
