import { bare } from "./fix";
import type { Lists } from "./lists";
import { fixIn, readWords, tonguesOf, type Read } from "./sure";
import { freedomOf } from "./tokens";

// A word that no list knows, with what it may have been meant to be, the likeliest first.
export interface Doubt {
  start: number;
  end: number;
  original: string;
  options: string[];
}

const shortestDoubt = 4;
const fewUnknown = 2;
const unknownShare = 4;

// Whether some list has a word, whatever the language.
function knows(lists: Lists, one: Read): boolean {
  return (one.listed && one.fix === "") || lists.allPortuguese.has(one.word) || lists.allEnglish.has(one.word);
}

// Whether a word is not one to look up: an abbreviation without vowels, a laugh or a cry.
function noise(word: string): boolean {
  const letters = Array.from(bare(word));
  if (letters.some((letter, i) => i > 1 && letter === letters[i - 1] && letter === letters[i - 2])) return true;
  return !letters.some((letter) => "aeiouy".includes(letter)) || (letters.length > 4 && new Set(letters).size < 3);
}

// The words of a text that are in no list and look like listed ones; none when too many are unknown, for it is in another language.
export function doubts(lists: Lists, text: string, locale: string, declined: ReadonlySet<string>): Doubt[] {
  const all = readWords(lists, text, declined);
  const tongues = tonguesOf(lists, text, all, locale);
  const unknown = all.filter((one, i) => !knows(lists, one) && !(tongues[i] === lists.english && bare(one.word) !== one.word));
  if (unknown.length > fewUnknown && unknown.length * unknownShare > all.length) return [];
  const found: Doubt[] = [];
  for (const one of unknown) {
    const tongue = tongues[all.indexOf(one)]!;
    if (!tongue || freedomOf(text, one) !== "anything" || Array.from(one.word).length < shortestDoubt || noise(one.word)) continue;
    if (fixIn(lists, tongue, one).fix !== "") continue;
    const every = tongue === lists.english ? lists.allEnglish : lists.allPortuguese;
    if ((one.end === text.length && every.begins(one.word)) || tongue.grown(bare(one.word)) || tongue.made(one.word)) continue;
    const options = tongue.options(one.word);
    if (options.length > 0) found.push({ start: one.start, end: one.end, original: one.text, options });
  }
  return found;
}
