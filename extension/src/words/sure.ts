import { bare, type Fixer } from "./fix";
import { portuguese } from "./language";
import { writesNever, type Lists } from "./lists";
import { freedomOf, tokensOf, type Token } from "./tokens";

// A word to put in place of another; typo tells a slip undone from an entry of the dictionary.
export interface Fix {
  start: number;
  end: number;
  original: string;
  suggestion: string;
  typo: boolean;
}

// A word of a text, with its fix as if the text were in Portuguese and the languages it reads as.
export interface Read extends Token {
  fix: string;
  listed: boolean;
  portuguese: boolean;
  english: boolean;
}

// Whether a lowercase word, or every one of those a fix puts in its place, is one of the frequent Portuguese words.
function commonIn(lists: Lists, word: string): boolean {
  const { frequent } = lists.portuguese;
  if (frequent.has(word)) return true;
  const pieces = word.split(/[ -]/).filter(Boolean);
  return pieces.length > 1 && pieces.every((piece) => frequent.has(piece) || (piece.length === 1 && portuguese.alone.includes(piece)));
}

// Finds the words of a text, with the fix of each but those the person turned down, as if the text were in Portuguese.
export function readWords(lists: Lists, text: string, declined: ReadonlySet<string>): Read[] {
  return tokensOf(text).map((token) => {
    const entry = lists.dictionary.get(token.word);
    const listed = entry !== undefined || declined.has(token.word);
    let fix = "";
    if (!listed) fix = lists.english.frequent.has(token.word) ? "" : lists.portuguese.fix(token.word);
    else if (!declined.has(token.word) && !writesNever(lists.never, token.word, entry!)) fix = entry!;
    const lower = fix.toLowerCase();
    const inEnglish = lists.english.frequent;
    return { ...token, fix, listed, portuguese: commonIn(lists, token.word) || commonIn(lists, lower), english: inEnglish.has(token.word) || (listed && inEnglish.has(lower)) };
  });
}

// Common words of Spanish that neither Portuguese nor English has.
const spanish = new Set("el los las una unas y del con pero muy también usted ustedes ellos nosotros fue hasta según cuando aunque hoy".split(" "));

// For each word of a text, the search of the language most of the others are in, or null when it is neither or in Spanish.
export function tonguesOf(lists: Lists, text: string, all: Read[], locale: string): (Fixer | null)[] {
  const foreign = all.filter((one) => spanish.has(one.word) && text[one.start - 1] !== "-").length;
  if (foreign > 0 && 20 * foreign >= all.length) return all.map(() => null);
  const inPortuguese = all.filter((one) => one.portuguese).length;
  const english = all.filter((one) => one.english).length;
  const others = all.length - 1;
  return all.map((one) => {
    const ofPortuguese = inPortuguese - (one.portuguese ? 1 : 0);
    const ofEnglish = english - (one.english ? 1 : 0);
    const surely = !lists.english.frequent.has(one.word) || (5 * ofPortuguese >= 3 * others && ofPortuguese >= 2 * ofEnglish);
    if (others === 0 ? locale === "pt-BR" : 5 * ofPortuguese >= 2 * others && (ofPortuguese > ofEnglish || (ofPortuguese === ofEnglish && locale === "pt-BR")) && surely) return lists.portuguese;
    return 5 * ofEnglish >= 3 * others ? lists.english : null;
  });
}

// The fix of a word for a text in a language.
export function fixIn(lists: Lists, tongue: Fixer | null, one: Read): { fix: string; typo: boolean } {
  const lower = one.fix.toLowerCase();
  const common = commonIn(lists, lower);
  if (tongue === lists.portuguese && common) return { fix: one.fix, typo: !one.listed };
  if (tongue === lists.english && lists.english.frequent.has(one.word)) return { fix: "", typo: false };
  if (tongue === lists.english && !one.listed) return { fix: lists.english.fix(one.word), typo: true };
  if (tongue === lists.english && (!common || lists.english.frequent.has(lower))) return { fix: one.fix, typo: false };
  return { fix: "", typo: false };
}

// Whether a fix only adds accents or an apostrophe to a token without any.
function sameLetters(token: string, fix: string): boolean {
  return token.toLowerCase() === bare(fix.replace(/['’]/g, "").toLowerCase());
}

// The words of a text that were all but surely meant to be another, but those the person turned down. A word is only fixed in the language of the text.
export function sure(lists: Lists, text: string, locale: string, declined: ReadonlySet<string>): Fix[] {
  const all = readWords(lists, text, declined);
  const tongues = tonguesOf(lists, text, all, locale);
  const fixes: Fix[] = [];
  all.forEach((one, i) => {
    const freedom = freedomOf(text, one);
    if (freedom === "nothing") return;
    const { fix, typo } = fixIn(lists, tongues[i]!, one);
    if (fix === "") return;
    if (freedom === "accents" && ((tongues[i] === lists.portuguese && lists.portuguese.others.has(one.word)) || !sameLetters(one.text, fix))) return;
    const suggestion = freedom === "accents" ? fix[0]!.toUpperCase() + fix.slice(1) : fix;
    fixes.push({ start: one.start, end: one.end, original: one.text, suggestion, typo });
  });
  return fixes;
}
