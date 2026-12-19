export interface Token {
  start: number;
  end: number;
  text: string;
  word: string;
}

const letters = /[\p{L}\p{Mn}]+/gu;

// Lowercase letter by letter, as the other copies of the algorithm do.
const lower = (text: string) => text.replaceAll("İ", "i").toLowerCase();

// Each run of letters of a text, where it is, and lowercase as the lists have it.
export function tokensOf(text: string): Token[] {
  return Array.from(text.matchAll(letters), (match) => ({ start: match.index, end: match.index + match[0].length, text: match[0], word: lower(match[0]) }));
}

const space = /[\t-\r \u0085\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]/;
const addressed = /[\p{Nd}@/:_]|\.\p{L}/u;

function before(text: string, at: number): string {
  const letter = text.slice(Math.max(0, at - 2), at);
  return /[\ud800-\udbff][\udc00-\udfff]$/.test(letter) ? letter : letter.slice(-1);
}

function after(text: string, at: number): string {
  const letter = text.codePointAt(at);
  return letter === undefined ? "" : String.fromCodePoint(letter);
}

// Whether a word is part of a link, e-mail, user name or code: a chunk without spaces holding digits, @, /, :, _ or a dot inside it.
function inAddress(text: string, token: Token): boolean {
  let { start, end } = token;
  while (start > 0 && !space.test(text[start - 1]!)) start--;
  while (end < text.length && !space.test(text[end]!)) end++;
  return addressed.test(text.slice(start, end));
}

function startsSentence(text: string, at: number): boolean {
  let end = at;
  while (end > 0 && space.test(text[end - 1]!)) end--;
  return end === 0 || text.slice(end, at).includes("\n") || ".!?…".includes(text[end - 1]!);
}

// How much of a token may be fixed: nothing of what reads as a name, an acronym, a tag or a piece of code, and only the missing accents of the first word of
// a sentence, which may be a name too.
export function freedomOf(text: string, token: Token): "nothing" | "accents" | "anything" {
  const first = after(token.text, 0);
  const rest = token.text.slice(first.length);
  if (rest === "" || rest !== lower(rest) || inAddress(text, token)) return "nothing";
  const left = before(text, token.start);
  const right = after(text, token.end);
  if ((left !== "" && "'’@#-_$\\\u00ad".includes(left)) || (right !== "" && "'’-_(\u00ad".includes(right)) || /\p{Nd}/u.test(left + right)) return "nothing";
  if (!/\p{Lu}/u.test(first)) return "anything";
  return startsSentence(text, token.start) ? "accents" : "nothing";
}
