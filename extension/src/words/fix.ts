// The same algorithm as server/internal/words/fix.go; lists/cases.json.gz holds every copy of it to the same answers.

const commonEnough = 200;
const sureCost = 13;
const rivalCost = 32;
const partOf = 50;
const gluedWords = 500;
const one = 1_000_000_000;
const perCost = one / 5;

// How unlikely each slip is, in tenths.
const accentOnly = 2;
const swapCost = 5;
const mixUpCost = 6;
const doubleCost = 7;
const missHalf = 8;
const nearCost = 10;
const brushCost = 12;
const missCost = 13;
const missEndCost = 20;
const strayCost = 20;
const otherCost = 30;

// What kinds of slip lead from a typed word to a listed one.
const swapped = 1;
const doubled = 2;
const halved = 4;
const mixedUp = 8;
const missed = 16;
const unsure = 32;
const kinds = 63;

// A path is a whole number: the kinds of slip in its lowest bits, how many above them and their cost above those, so that the cheaper one is the smaller.
const oneSlip = kinds + 1;
const oneTenth = oneSlip << 8;

function step(cost: number, kind: number): number {
  return (cost * oneTenth + oneSlip) | kind;
}

function plus(a: number, b: number): number {
  return ((a & ~kinds) + (b & ~kinds)) | (a & kinds) | (b & kinds);
}

const costOf = (path: number) => Math.floor(path / oneTenth);
const slipsOf = (path: number) => Math.floor((path % oneTenth) / oneSlip);

const plain: Record<string, string> = { á: "a", à: "a", â: "a", ã: "a", é: "e", ê: "e", í: "i", ó: "o", ô: "o", õ: "o", ú: "u", ü: "u", ç: "c" };

// The word without its Portuguese accents.
export function bare(word: string): string {
  return word.replace(/[áàâãéêíóôõúüç]/g, (letter) => plain[letter]!);
}

const codes = (text: string): number[] => Array.from(text, (letter) => letter.codePointAt(0)!);

interface MixUp {
  typed: number[];
  meant: number[];
}

const ending = new Map<number, MixUp[]>();
const starting = new Map<number, MixUp[]>();
for (const pair of (
  "ch>x x>ch ss>c c>ss sc>c c>sc xc>c c>xc ss>sc sc>ss s>ss ss>s s>c c>s lh>li li>lh nh>ni ni>nh ph>f am>ao ao>am on>ao " +
  "o>ou ou>o e>ei ei>e k>qu k>c qu>k w>u u>l l>u g>gu gu>g j>g g>j z>s s>z x>z z>x m>n n>m hu>u u>hu i>e e>i o>u u>o x>s s>x y>i"
).split(" ")) {
  const [typed, meant] = pair.split(">").map(codes) as [number[], number[]];
  const last = meant[meant.length - 1]!;
  ending.set(last, [...(ending.get(last) ?? []), { typed, meant }]);
  if (meant.length > 1) starting.set(meant[0]!, [...(starting.get(meant[0]!) ?? []), { typed, meant }]);
}
const none: MixUp[] = [];

function holds(word: number[], at: number, piece: number[]): boolean {
  if (at < 0 || at + piece.length > word.length) return false;
  for (let i = 0; i < piece.length; i++) if (word[at + i] !== piece[i]) return false;
  return true;
}

const rows = ["qwertyuiop", "asdfghjkl", "zxcvbnm"];
const shifts = [0, 0.25, 0.75];
const neighbors = new Uint8Array(128 * 128);
rows.forEach((keysA, rowA) => {
  rows.forEach((keysB, rowB) => {
    if (Math.abs(rowA - rowB) > 1) return;
    for (let a = 0; a < keysA.length; a++) {
      for (let b = 0; b < keysB.length; b++) {
        if (Math.abs(a + shifts[rowA]! - b - shifts[rowB]!) <= 1.3) neighbors[keysA.charCodeAt(a) * 128 + keysB.charCodeAt(b)] = 1;
      }
    }
  });
});

const nearKeys = (a: number, b: number) => a < 128 && b < 128 && neighbors[a * 128 + b] === 1;

// How often a word is used, from the quarters of a power of two the word list keeps.
export const uses = (quarters: number): number => Math.round(2 ** (quarters / 4));

// The logarithm of how often a word is used, in billionths, so that every copy of the algorithm compares the same whole numbers.
export const scoreOf = (count: number): number => Math.round(Math.log10(count) * one);

const counts = Array.from({ length: 128 }, (_, quarters) => uses(quarters));
const scores = counts.map(scoreOf);

const growths = ["zinho", "zinha", "zinhos", "zinhas", "inho", "inha", "inhos", "inhas", "ao", "oes", "ona", "onas", "issimo", "issima", "issimos", "issimas", "mente"];
const closings = ["", "a", "o", "e", "as", "os"];

// Undoes a slip in a word, only when it is all but sure of what was meant.
export class Fixer {
  private readonly letter: Int32Array;
  private readonly child: Int32Array;
  private readonly next: Int32Array;
  private readonly first: Int32Array;
  private readonly other: Int32Array;
  private readonly longer: Int16Array;
  private readonly words: string[];
  private size = 1;
  private longest = 0;

  private typed: number[] = [];
  private extra: number[] = [];
  private table = new Int32Array(0);
  private width = 0;
  private limit = 0;
  private floor = 0;
  private found: (word: string, path: number, score: number) => boolean = () => true;

  // Takes how often each frequent word is used, in quarters of a power of two, the other words to leave alone and those never to write.
  constructor(readonly frequent: ReadonlyMap<string, number>, readonly others: ReadonlySet<string>, private readonly never: ReadonlySet<string>) {
    const bares = new Map<string, string>();
    let letters = 1;
    for (const word of frequent.keys()) {
      const without = bare(word);
      bares.set(word, without);
      letters += without.length;
    }
    this.letter = new Int32Array(letters);
    this.child = new Int32Array(letters);
    this.next = new Int32Array(letters);
    this.first = new Int32Array(letters);
    this.longer = new Int16Array(letters).fill(-1);
    this.other = new Int32Array(frequent.size + 1);
    this.words = [""];
    for (const [word, quarters] of frequent) {
      const path = codes(bares.get(word)!);
      let at = 0;
      for (const letter of path) {
        if (quarters > this.longer[at]!) this.longer[at] = quarters;
        let next = this.step(at, letter);
        if (next === 0) {
          next = this.size++;
          this.letter[next] = letter;
          this.next[next] = this.child[at]!;
          this.child[at] = next;
        }
        at = next;
      }
      this.other[this.words.length] = this.first[at]!;
      this.first[at] = this.words.length;
      this.words.push(word);
      this.longest = Math.max(this.longest, path.length);
    }
  }

  // The word a lowercase unknown one was all but surely meant to be, or "".
  fix(word: string): string {
    if (this.frequent.has(word) || this.others.has(word) || this.glued(word)) return "";
    const without = bare(word);
    const typed = codes(without);
    let best = "";
    let how = 0;
    let top = -Infinity;
    this.within(typed, sureCost, top, (candidate, path, score) => {
      if (candidate !== word && (score > top || (score === top && candidate < best))) [best, how, top] = [candidate, path, score];
      return true;
    });
    if (best === "") return "";
    const ahead = lead(how, codes(word).length);
    if (ahead === 0 || this.usesOf(best) < commonEnough || this.never.has(best) || this.begins(typed) || this.grown(without)) return "";
    if ((how & missed) !== 0 && !bare(best).endsWith(String.fromCodePoint(typed[typed.length - 1]!))) return "";
    let alone = true;
    this.within(typed, rivalCost, top - ahead, (candidate) => {
      alone = candidate === best || candidate === word;
      return alone;
    });
    return alone ? best : "";
  }

  private usesOf(word: string): number {
    const quarters = this.frequent.get(word);
    return quarters === undefined ? 0 : counts[quarters]!;
  }

  private step(at: number, letter: number): number {
    let next = this.child[at]!;
    while (next !== 0 && this.letter[next] !== letter) next = this.next[next]!;
    return next;
  }

  private find(path: number[]): number {
    let at = 0;
    for (const letter of path) {
      at = this.step(at, letter);
      if (at === 0) return 0;
    }
    return at;
  }

  // Whether a word is the beginning of a listed one, and so may just not be finished.
  private begins(typed: number[]): boolean {
    if (typed.length <= 3) return false;
    const at = this.find(typed);
    return at !== 0 && this.longer[at]! >= 0 && counts[this.longer[at]!]! >= partOf;
  }

  // Whether a word is two listed ones without the space between them.
  private glued(word: string): boolean {
    const letters = Array.from(word);
    const part = (piece: string[]) => (piece.length === 1 ? "aeoé".includes(piece[0]!) : this.usesOf(piece.join("")) >= gluedWords);
    for (let i = 1; i < letters.length; i++) if (part(letters.slice(0, i)) && part(letters.slice(i))) return true;
    return false;
  }

  // Whether a word without accents is a listed one with an ending that any word can take, such as a diminutive.
  private grown(without: string): boolean {
    for (const growth of growths) {
      if (!without.endsWith(growth)) continue;
      const stem = without.slice(0, -growth.length);
      if (codes(stem).length < 3) continue;
      for (const closing of closings) {
        const at = this.find(codes(stem + closing));
        if (at === 0) continue;
        for (let k = this.first[at]!; k !== 0; k = this.other[k]!) if (this.usesOf(this.words[k]!) >= commonEnough) return true;
      }
    }
    return false;
  }

  // Calls found with each listed word no further than limit from a typed one without accents and scored floor or more, until it answers false.
  private within(typed: number[], limit: number, floor: number, found: (word: string, path: number, score: number) => boolean): void {
    const n = typed.length;
    if (n === 0 || n > this.longest + Math.floor(rivalCost / mixUpCost)) return;
    this.typed = typed;
    this.width = n + 1;
    this.limit = (limit + 1) * oneTenth;
    this.floor = floor;
    this.found = found;
    const size = (this.longest + 2) * this.width;
    if (this.table.length < size) this.table = new Int32Array(size);
    this.table[0] = 0;
    this.extra = typed.map((letter, i) => {
      const before = typed[i - 1];
      const after = typed[i + 1];
      if (before === letter || after === letter) return step(doubleCost, doubled);
      if ((before !== undefined && nearKeys(letter, before)) || (after !== undefined && nearKeys(letter, after))) return step(brushCost, unsure);
      return step(strayCost, unsure);
    });
    for (let i = 0; i < n; i++) this.table[i + 1] = plus(this.table[i]!, this.extra[i]!);
    this.visit(0, 1, 0);
  }

  // Fills the row of each letter after the one at a node and goes on where a word may still be close and common enough; false once found asked to stop.
  private visit(at: number, depth: number, previous: number): boolean {
    const { typed, extra, table, width, limit, floor } = this;
    const n = typed.length;
    const above = (depth - 1) * width;
    const row = depth * width;
    const skipLast = step(missEndCost, unsure);
    for (let k = this.child[at]!; k !== 0; k = this.next[k]!) {
      const here = this.letter[k]!;
      const skip = here === 104 || here === previous ? step(missHalf, halved) : step(missCost, missed);
      const ends = ending.get(here) ?? none;
      const starts = starting.get(here) ?? none;
      let least = plus(table[above]!, skip);
      let whole = plus(table[above]!, skipLast);
      table[row] = least;
      for (let i = 0; i < n; i++) {
        const letter = typed[i]!;
        const over = table[above + i]!;
        let best = over;
        if (letter !== here) best = plus(over, nearKeys(letter, here) ? step(nearCost, unsure) : step(otherCost, unsure));
        if (i > 0 && letter === previous && letter !== here && typed[i - 1] === here) {
          best = Math.min(best, plus(table[(depth - 2) * width + i - 1]!, step(swapCost, swapped)));
        }
        for (const m of ends) {
          const from = i + 1 - m.typed.length;
          if (depth >= m.meant.length && (m.meant.length === 1 || m.meant[0] === previous) && holds(typed, from, m.typed)) {
            best = Math.min(best, plus(table[(depth - m.meant.length) * width + from]!, step(mixUpCost, mixedUp)));
          }
        }
        const left = table[above + i + 1]!;
        whole = Math.min(best, plus(whole, extra[i]!), plus(left, skipLast));
        const cell = Math.min(best, plus(table[row + i]!, extra[i]!), plus(left, skip));
        table[row + i + 1] = cell;
        least = Math.min(least, cell);
        if (i + 1 < n && typed[i + 1] === here) least = Math.min(least, plus(over, step(swapCost, swapped)));
        for (const m of starts) if (holds(typed, i, m.typed)) least = Math.min(least, plus(over, step(mixUpCost, mixedUp)));
      }
      if (whole < limit) {
        for (let w = this.first[k]!; w !== 0; w = this.other[w]!) {
          const word = this.words[w]!;
          const score = scores[this.frequent.get(word)!]! - perCost * Math.max(costOf(whole), accentOnly);
          if (score >= floor && !this.found(word, whole, score)) return false;
        }
      }
      const longer = this.longer[k]!;
      if (least < limit && longer >= 0 && scores[longer]! - perCost * costOf(least) >= floor && !this.visit(k, depth + 1, here)) return false;
    }
    return true;
  }
}

// How far ahead of the others a word must be for a slip of some kind in a word of some length, or 0 when that slip may not be undone there at all.
function lead(path: number, length: number): number {
  if ((path & unsure) !== 0) return 0;
  const slips = slipsOf(path);
  if (slips === 0) return length >= 3 ? one : 0;
  const shortest = slips > 1 ? 7 : (path & (swapped | doubled)) !== 0 ? 4 : (path & (halved | mixedUp)) !== 0 ? 5 : 6;
  if (length < shortest) return 0;
  return length < 6 ? 2 * one : (one * 3) / 2;
}
