import { codes, type Language, type MixUp } from "./language";

// The same algorithm as server/internal/words/fix.go; lists/cases.json.gz holds every copy of it to the same answers.

const commonEnough = 200;
const sureCost = 13;
const rivalCost = 32;
const partOf = 50;
const gluedWords = 500;
const longMixUp = 8;
const shortPiece = 3;
const one = 1_000_000_000;
const perCost = one / 5;
const mostOptions = 3;
const commonOption = 50;
const optionsWithin = (5 * one) / 2;
const plainLetters = 128;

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

const skipLast = step(missEndCost, unsure);
const missedHalf = step(missHalf, halved);
const missedOne = step(missCost, missed);
const nearby = step(nearCost, unsure);
const unlike = step(otherCost, unsure);
const swap = step(swapCost, swapped);
const mix = step(mixUpCost, mixedUp);

const costOf = (path: number) => Math.floor(path / oneTenth);
const slipsOf = (path: number) => Math.floor((path % oneTenth) / oneSlip);

const plain: Record<string, string> = { á: "a", à: "a", â: "a", ã: "a", é: "e", ê: "e", í: "i", ó: "o", ô: "o", õ: "o", ú: "u", ü: "u", ç: "c" };

// The word without its Portuguese accents.
export function bare(word: string): string {
  return word.replace(/[áàâãéêíóôõúüç]/g, (letter) => plain[letter]!);
}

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

// Undoes a slip in a word, only when it is all but sure of what was meant.
export class Fixer {
  private readonly tree: () => Tree;
  private readonly mixUps: MixUp[];

  // Takes the language of the words, how often each frequent word is used, in quarters of a power of two, the other words to leave alone and those never to write.
  constructor(private readonly language: Language, readonly frequent: ReadonlyMap<string, number>, readonly others: ReadonlySet<string>, private readonly never: ReadonlySet<string>) {
    let grown: Tree | null = null;
    this.tree = () => (grown ??= new Tree(frequent));
    this.mixUps = language.mixUps;
  }

  // The word a lowercase unknown one was all but surely meant to be, or "".
  fix(word: string): string {
    if (this.frequent.has(word) || this.others.has(word) || this.glued(word)) return "";
    const without = bare(word);
    const typed = codes(without);
    let best = "";
    let how = 0;
    let top = -Infinity;
    const search = new Search(this.tree(), typed, this.mixUps);
    search.run(sureCost, top, (candidate, path, score) => {
      if (candidate !== word && (score > top || (score === top && candidate < best))) [best, how, top] = [candidate, path, score];
      return true;
    });
    if (best === "") return "";
    const { strict } = this.language;
    const length = codes(word).length;
    if (strict && (/[^\x00-\x7f]/.test(word) || ((how & mixedUp) !== 0 && (slipsOf(how) > 1 || length < longMixUp)))) return "";
    const ahead = lead(how, length);
    if (ahead === 0 || this.usesOf(best) < commonEnough || this.never.has(best) || this.begins(typed) || this.grown(without)) return "";
    if ((how & (strict ? missed | mixedUp : missed)) !== 0 && !bare(best).endsWith(String.fromCodePoint(typed[typed.length - 1]!))) return "";
    let alone = true;
    search.run(rivalCost, top - ahead, (candidate) => {
      alone = candidate === best || candidate === word;
      return alone;
    });
    return alone ? best : "";
  }

  private usesOf(word: string): number {
    const quarters = this.frequent.get(word);
    return quarters === undefined ? 0 : counts[quarters]!;
  }

  // Whether a word is the beginning of a listed one, and so may just not be finished.
  private begins(typed: number[]): boolean {
    if (typed.length <= 3) return false;
    const { longer } = this.tree();
    const at = this.tree().find(typed);
    return at !== 0 && longer[at]! >= 0 && counts[longer[at]!]! >= partOf;
  }

  private usesOfPart(piece: string[]): number {
    const word = piece.join("");
    if (this.never.has(word) || (piece.length === 1 && !this.language.alone.includes(word)) || (piece.length === 2 && this.language.strict)) return 0;
    return this.usesOf(word);
  }

  // Whether a word is two listed ones without the space between them.
  private glued(word: string): boolean {
    const letters = Array.from(word);
    const part = (piece: string[]) => (piece.length === 1 ? this.language.alone.includes(piece[0]!) : this.usesOf(piece.join("")) >= gluedWords);
    for (let i = 1; i < letters.length; i++) if (part(letters.slice(0, i)) && part(letters.slice(i))) return true;
    return false;
  }

  // Whether a word without accents is a listed one with an ending that any word can take, such as a diminutive.
  grown(without: string): boolean {
    const tree = this.tree();
    for (const growth of this.language.growths) {
      if (!without.endsWith(growth)) continue;
      const stem = without.slice(0, -growth.length);
      if (codes(stem).length < 3) continue;
      for (const closing of this.language.closings) {
        const at = tree.find(codes(stem + closing));
        if (at === 0) continue;
        for (let k = tree.first[at]!; k !== 0; k = tree.other[k]!) if (this.usesOf(tree.words[k]!) >= commonEnough) return true;
      }
    }
    return false;
  }

  // The frequent words an unknown one is closest to, and the two it may be without the space between them, the likeliest first.
  options(word: string): string[] {
    const out: string[] = [];
    const apart = this.apart(word);
    const search = new Search(this.tree(), codes(bare(word)), this.mixUps);
    let close: { word: string; score: number }[] = [];
    const look = (cost: number, floor: number) => {
      close = [];
      search.run(cost, floor, (candidate, _, score) => {
        if (this.usesOf(candidate) >= commonOption && !this.never.has(candidate)) close.push({ word: candidate, score });
        return true;
      });
      if (apart) close.push(apart);
      close.sort((a, b) => b.score - a.score || (a.word < b.word ? -1 : 1));
    };
    look(sureCost, 0);
    look(rivalCost, close.length > 0 ? close[0]!.score - optionsWithin : 0);
    for (const option of close) {
      if (out.length === mostOptions || option.score < close[0]!.score - optionsWithin) break;
      out.push(option.word);
    }
    return out;
  }

  // Whether a word is put together from listed ones, in a language that makes words so: two of them, or one with a beginning or an ending of those it adds to any.
  made(word: string): boolean {
    const { compound, beginnings, endings } = this.language;
    if (!compound) return false;
    const listed = (piece: string) => piece.length >= shortPiece && this.usesOf(piece) >= commonOption;
    for (let i = shortPiece; i <= word.length - shortPiece; i++) if (listed(word.slice(0, i)) && listed(word.slice(i))) return true;
    if (beginnings.some((beginning) => word.startsWith(beginning) && listed(word.slice(beginning.length)))) return true;
    return endings.some((ending) => word.endsWith(ending) && (listed(word.slice(0, -ending.length)) || listed(`${word.slice(0, -ending.length)}e`)));
  }

  // A word as two listed ones with the space it lacks, the split whose rarer word is the most used, or null.
  private apart(word: string): { word: string; score: number } | null {
    const letters = Array.from(word);
    let best = "";
    let most = 0;
    for (let i = 1; i < letters.length; i++) {
      const least = Math.min(this.usesOfPart(letters.slice(0, i)), this.usesOfPart(letters.slice(i)));
      if (least >= gluedWords && least > most) [best, most] = [`${letters.slice(0, i).join("")} ${letters.slice(i).join("")}`, least];
    }
    return most === 0 ? null : { word: best, score: scoreOf(most) - perCost * missCost };
  }
}

// The frequent words without their accents as a tree, each letter with its first child and its next sibling, 0 for none.
class Tree {
  readonly letter: Int32Array;
  readonly child: Int32Array;
  readonly next: Int32Array;
  readonly first: Int32Array;
  readonly other: Int32Array;
  readonly longer: Int8Array;
  readonly words = [""];
  readonly scores = [0];
  longest = 0;

  constructor(frequent: ReadonlyMap<string, number>) {
    let room = 1;
    for (const word of frequent.keys()) room += word.length;
    const letter = new Int32Array(room);
    const child = new Int32Array(room);
    const next = new Int32Array(room);
    const first = new Int32Array(room);
    const longer = new Int8Array(room).fill(-1);
    this.other = new Int32Array(frequent.size + 1);
    let size = 1;
    for (const [word, quarters] of frequent) {
      const path = codes(bare(word));
      let at = 0;
      for (const code of path) {
        if (quarters > longer[at]!) longer[at] = quarters;
        let below = child[at]!;
        while (below !== 0 && letter[below] !== code) below = next[below]!;
        if (below === 0) {
          below = size++;
          letter[below] = code;
          next[below] = child[at]!;
          child[at] = below;
        }
        at = below;
      }
      this.other[this.words.length] = first[at]!;
      first[at] = this.words.length;
      this.words.push(word);
      this.scores.push(scores[quarters]!);
      this.longest = Math.max(this.longest, path.length);
    }
    this.letter = letter.slice(0, size);
    this.child = child.slice(0, size);
    this.next = next.slice(0, size);
    this.first = first.slice(0, size);
    this.longer = longer.slice(0, size);
  }

  // The node some letters lead to, or 0.
  find(path: number[]): number {
    let at = 0;
    for (const code of path) {
      at = this.child[at]!;
      while (at !== 0 && this.letter[at] !== code) at = this.next[at]!;
      if (at === 0) return 0;
    }
    return at;
  }
}

type Found = (word: string, path: number, score: number) => boolean;

// Walks down the tree, with a row of the distance table for each letter on the way, to find the listed words close to a typed one without accents.
class Search {
  private readonly extra: number[];
  private readonly table: Int32Array;
  private readonly width: number;
  // For each letter typed and each that could be meant, the mix-ups that end there and whether one starts there.
  private readonly ends = new Map<number, MixUp[]>();
  private readonly starts = new Set<number>();
  private limit = 0;
  private floor = 0;
  private found: Found = () => true;

  constructor(private readonly tree: Tree, private readonly typed: number[], mixUps: MixUp[]) {
    this.width = typed.length + 1;
    this.table = new Int32Array((tree.longest + 2) * this.width);
    this.extra = typed.map((letter, i) => {
      const before = typed[i - 1];
      const after = typed[i + 1];
      if (before === letter || after === letter) return step(doubleCost, doubled);
      if ((before !== undefined && nearKeys(letter, before)) || (after !== undefined && nearKeys(letter, after))) return step(brushCost, unsure);
      return step(strayCost, unsure);
    });
    for (let i = 0; i < typed.length; i++) this.table[i + 1] = plus(this.table[i]!, this.extra[i]!);
    for (const m of mixUps) {
      for (let i = 0; i < typed.length; i++) {
        if (!holds(typed, i, m.typed)) continue;
        const end = (i + m.typed.length - 1) * plainLetters + m.meant[m.meant.length - 1]!;
        const there = this.ends.get(end);
        if (there) there.push(m);
        else this.ends.set(end, [m]);
        if (m.meant.length > 1) this.starts.add(i * plainLetters + m.meant[0]!);
      }
    }
  }

  // Calls found with each listed word no further than a limit and scored floor or more, until it answers false.
  run(cost: number, floor: number, found: Found): void {
    const n = this.typed.length;
    if (n === 0 || n > this.tree.longest + Math.floor(rivalCost / mixUpCost)) return;
    this.limit = (cost + 1) * oneTenth;
    this.floor = floor;
    this.found = found;
    this.visit(0, 1, 0);
  }

  // Fills the row of each letter after the one at a node and goes on where a word may still be close and common enough; false once found asked to stop.
  private visit(at: number, depth: number, previous: number): boolean {
    const { typed, extra, table, width, limit, floor, ends, starts } = this;
    const { letter: letters, child, next, first, other, longer, words, scores: own } = this.tree;
    const n = typed.length;
    const above = (depth - 1) * width;
    const row = depth * width;
    for (let k = child[at]!; k !== 0; k = next[k]!) {
      const here = letters[k]!;
      const plainHere = here < plainLetters;
      const skip = here === 104 || here === previous ? missedHalf : missedOne;
      let over = table[above]!;
      let cell = plus(over, skip);
      let least = cell;
      let whole = plus(over, skipLast);
      table[row] = cell;
      for (let i = 0; i < n; i++) {
        const letter = typed[i]!;
        const left = table[above + i + 1]!;
        let best = over;
        if (letter !== here) {
          best = plus(over, nearKeys(letter, here) ? nearby : unlike);
          if (i > 0 && letter === previous && typed[i - 1] === here) best = Math.min(best, plus(table[above - width + i - 1]!, swap));
        }
        const mixed = plainHere ? ends.get(i * plainLetters + here) : undefined;
        if (mixed !== undefined) {
          for (const m of mixed) {
            const length = m.meant.length;
            if (depth >= length && (length === 1 || m.meant[0] === previous)) best = Math.min(best, plus(table[(depth - length) * width + i + 1 - m.typed.length]!, mix));
          }
        }
        whole = Math.min(best, plus(whole, extra[i]!), plus(left, skipLast));
        cell = Math.min(best, plus(cell, extra[i]!), plus(left, skip));
        table[row + i + 1] = cell;
        if (cell < least) least = cell;
        if (i + 1 < n && typed[i + 1] === here) least = Math.min(least, plus(over, swap));
        if (plainHere && starts.has(i * plainLetters + here)) least = Math.min(least, plus(over, mix));
        over = left;
      }
      if (whole < limit) {
        for (let w = first[k]!; w !== 0; w = other[w]!) {
          const score = own[w]! - perCost * Math.max(costOf(whole), accentOnly);
          if (score >= floor && !this.found(words[w]!, whole, score)) return false;
        }
      }
      const reach = longer[k]!;
      if (least < limit && reach >= 0 && scores[reach]! - perCost * costOf(least) >= floor && !this.visit(k, depth + 1, here)) return false;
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
