import { bare } from "./fix";
import { writesNever, type Lists } from "./lists";
import { freedomOf, tokensOf } from "./tokens";

// A word to put in place of another; typo tells a slip undone from an entry of the dictionary.
export interface Fix {
  start: number;
  end: number;
  original: string;
  suggestion: string;
  typo: boolean;
}

// What a lowercase word was all but surely meant to be, or "", and whether it takes undoing a slip.
function fixOf(lists: Lists, word: string): { fix: string; typo: boolean } {
  const listed = lists.dictionary.get(word);
  if (listed === undefined) return { fix: lists.fixer.fix(word), typo: true };
  return { fix: writesNever(lists.never, word, listed) ? "" : listed, typo: false };
}

// Whether a fix only adds accents or an apostrophe to a token without any.
function sameLetters(token: string, fix: string): boolean {
  return token.toLowerCase() === bare(fix.replace(/['’]/g, "").toLowerCase());
}

// The words of a text that were all but surely meant to be another, but those the person turned down. A word is only fixed in the language of the text:
// Portuguese when two in five of the other words are.
export function sure(lists: Lists, text: string, locale: string, declined: ReadonlySet<string>): Fix[] {
  const common = (word: string) => lists.fixer.frequent.has(word);
  const all = tokensOf(text).map((token) => {
    const { fix, typo } = declined.has(token.word) ? { fix: "", typo: false } : fixOf(lists, token.word);
    return { token, fix, typo, portuguese: common(token.word) || common(fix.toLowerCase()) };
  });
  const portuguese = all.filter((one) => one.portuguese).length;
  const fixes: Fix[] = [];
  for (const { token, fix, typo, portuguese: own } of all) {
    if (fix === "") continue;
    const freedom = freedomOf(text, token);
    if (freedom === "nothing") continue;
    if (freedom === "accents" && (lists.fixer.others.has(token.word) || !sameLetters(token.text, fix))) continue;
    const others = all.length - 1;
    const inPortuguese = others > 0 ? 5 * (portuguese - (own ? 1 : 0)) >= 2 * others : locale === "pt-BR";
    if (common(fix.toLowerCase()) !== inPortuguese) continue;
    const suggestion = freedom === "accents" ? fix[0]!.toUpperCase() + fix.slice(1) : fix;
    fixes.push({ start: token.start, end: token.end, original: token.text, suggestion, typo });
  }
  return fixes;
}
