import type { Issue } from "../shared/types";

const letter = /[\p{L}\p{M}]/u;
const words = /[\p{L}\p{M}]+/gu;
const severalWords = /[\p{L}\p{M}][^\p{L}\p{M}]+[\p{L}\p{M}]/u;

// A word swapped on its own: where it is now, kept to mark it and to take it back.
export interface Fix {
  id: number;
  at: number;
  original: string;
  suggestion: string;
  reason: string;
}

// An issue at its place in the whole text of the field.
export type Placed = Pick<Issue, "original" | "suggestion" | "kind" | "ask"> & { at: number; until: number };

// How a change the person made came about, as far as the browser tells.
export interface How {
  brought?: boolean;
  erased?: boolean;
  silent?: boolean;
  caret?: number | null;
}

interface Stretch {
  at: number;
  until: number;
}

interface Settled extends Stretch {
  quiet: boolean;
  ignored?: string;
}

interface Change {
  from: number;
  removed: number;
  added: number;
  cut: string;
}

interface Erased {
  at: number;
  original: string;
}

const overlaps = (a: Stretch, b: Stretch) => a.at < b.until && b.at < a.until;
const pairOf = (issue: Pick<Issue, "original" | "suggestion">) => `${issue.original}\u0000${issue.suggestion}`;
const wordsOf = (text: string) => text.toLowerCase().match(words) ?? [];
const bareOf = (word: string) => word.toLowerCase().replace(/^[^\p{L}\p{M}]+|[^\p{L}\p{M}]+$/gu, "");
const until = (fix: Fix) => fix.at + fix.suggestion.length;

// Finds the one change between two texts; where equal letters leave its place in doubt, it ends at the caret.
function changeOf(before: string, after: string, caret: number): Change {
  const most = Math.min(before.length, after.length);
  let from = 0;
  while (from < most && before[from] === after[from]) from += 1;
  let same = 0;
  while (same < most - from && before[before.length - 1 - same] === after[after.length - 1 - same]) same += 1;
  let removed = before.length - same;
  let added = after.length - same;
  while (added > caret && from > 0 && removed > 0 && before[removed - 1] === after[added - 1]) [from, removed, added] = [from - 1, removed - 1, added - 1];
  return { from, removed, added, cut: before.slice(from, removed) };
}

// Whether a stretch of a text is whole words, with no letter going on before or after it.
function whole(text: string, { at, until }: Stretch): boolean {
  return !(at > 0 && letter.test(text[at - 1]!)) && !(until < text.length && letter.test(text[until]!));
}

// Whether an issue is still where it was found, and not just inside a word that grew since.
export function inPlace(text: string, { at, until, original }: { at: number; until: number; original: string }): boolean {
  if (text.slice(at, until) !== original) return false;
  const parted = (edge: string | undefined, next: string | undefined) => !letter.test(edge ?? " ") || !letter.test(next ?? " ");
  return parted(original[0], text[at - 1]) && parted(original.at(-1), text[until]);
}

// What one field was told about its text: the words fixed on their own, what the person decided about each and what they did not write.
export class Memory {
  private made: Fix[] = [];
  private settled: Settled[] = [];
  private foreign: Stretch[] = [];
  private erased: Erased[] = [];
  private undone = new Set<string>();
  private ignored = new Set<string>();
  private last = 0;

  constructor(public text: string) {
    if (text.trim() !== "") this.foreign.push({ at: 0, until: text.length });
  }

  // The words fixed on their own that can be taken back.
  get fixes(): Fix[] {
    return this.made.filter((fix) => whole(this.text, { at: fix.at, until: until(fix) }));
  }

  // Follows a change that is not one of its own; a field emptied at once starts a new text.
  follow(after: string, how: How = {}): void {
    const before = this.text;
    if (before === after) return;
    this.text = after;
    if (after.trim() === "" && before.trim().length > 1 && (!how.erased || severalWords.test(before))) {
      this.forget();
      return;
    }
    const change = changeOf(before, after, how.caret ?? after.length);
    const { from } = change;
    this.made = this.made.filter((fix) => fix.at > change.removed || until(fix) < from || !this.takenBack(fix, change));
    this.move(change);
    this.erased = this.erased.filter((gone) => this.stillErased(gone, how.caret ?? after.trimEnd().length));
    const several = how.silent && severalWords.test(after.slice(from, change.added));
    if ((how.brought || several) && change.added > from) this.foreign.push({ at: from, until: change.added });
  }

  private forget(): void {
    this.made = [];
    this.settled = [];
    this.foreign = [];
    this.erased = [];
    this.undone.clear();
    this.ignored.clear();
  }

  // Moves every stretch along with a change, dropping the words it went through.
  private move({ from, removed, added, cut }: Change, own = false): void {
    const shift = added - removed;
    const moved = <T extends Stretch>(one: T): T | null => {
      if (one.until <= from) return one;
      return one.at >= removed ? { ...one, at: one.at + shift, until: one.until + shift } : null;
    };
    const kept = <T extends Stretch>(one: T | null): one is T => one !== null && (own || whole(this.text, one) || this.beside(one, from, added));
    this.made = this.made.map((fix) => moved({ ...fix, until: until(fix) })).filter(kept).map(({ until: _, ...fix }) => fix);
    this.settled = this.settled.map(moved).filter(kept);
    this.foreign = this.foreign
      .flatMap((one) => [{ at: one.at, until: Math.min(one.until, from) }, { at: Math.max(one.at, removed) + shift, until: one.until + shift }])
      .filter((one) => one.until > one.at);
    this.erased = this.erased.flatMap((gone) => {
      if (gone.at < from) return [gone];
      if (gone.at > removed) return [{ ...gone, at: gone.at + shift }];
      if (letter.test(cut.slice(0, gone.at - from))) return [];
      return [{ ...gone, at: from + this.text.slice(from, added).match(/^[^\p{L}\p{M}]*/u)![0].length }];
    });
  }

  // Whether a change was right at a word that letters now go on from, which may be another word about to be parted from it.
  private beside(one: Stretch, from: number, added: number): boolean {
    let { at, until } = one;
    while (at > 0 && letter.test(this.text[at - 1]!)) at -= 1;
    while (until < this.text.length && letter.test(this.text[until]!)) until += 1;
    return from <= until && added >= at;
  }

  // Follows a change at a fixed word: the old word put back at once turns the fix down, and one typed over waits to be told.
  private takenBack(fix: Fix, { from, removed }: Change): boolean {
    const at = Math.min(fix.at, from);
    const back = { at, until: at + fix.original.length };
    if (!this.text.startsWith(fix.original, at) || !whole(this.text, back)) {
      if (fix.at < removed && until(fix) > from) this.erased.push({ at, original: fix.original });
      return false;
    }
    this.undone.add(bareOf(fix.original));
    this.settled.push({ ...back, quiet: true });
    return true;
  }

  // Settles an erased word typed again as it was, and gives up on it once another one was typed in its place.
  private stillErased(gone: Erased, caret: number): boolean {
    const back = { at: gone.at, until: gone.at + gone.original.length };
    if (this.text.startsWith(gone.original, gone.at) && whole(this.text, back)) {
      this.settled.push({ ...back, quiet: true });
      return false;
    }
    const typed = this.text.slice(gone.at).match(/^[\p{L}\p{M}]*/u)![0];
    const end = gone.at + typed.length;
    return typed === "" || (caret >= gone.at && caret <= end && whole(this.text, { at: gone.at, until: end }));
  }

  // Writes a word into the text as its own change.
  private write(at: number, end: number, word: string): void {
    const place = { at, until: end };
    this.text = this.text.slice(0, at) + word + this.text.slice(end);
    this.made = this.made.filter((fix) => !overlaps({ at: fix.at, until: until(fix) }, place));
    this.settled = this.settled.filter((one) => !overlaps(one, place));
    this.erased = this.erased.filter((gone) => gone.at < at || gone.at >= end);
    this.move({ from: at, removed: end, added: at + word.length, cut: "" }, true);
  }

  // Keeps a fix just made on its own.
  fixed(issue: Placed, reason = ""): void {
    this.write(issue.at, issue.until, issue.suggestion);
    this.made.push({ id: ++this.last, at: issue.at, original: issue.original, suggestion: issue.suggestion, reason });
    this.made.sort((a, b) => a.at - b.at);
  }

  // Keeps a word the person chose, never to be changed without asking.
  chose(at: number, end: number, word: string): void {
    this.write(at, end, word);
    if (word !== "") this.settled.push({ at, until: at + word.length, quiet: false });
  }

  // Takes a fix back: the old word is left alone everywhere in this text.
  undo(fix: Fix): void {
    this.write(fix.at, until(fix), fix.original);
    this.undone.add(bareOf(fix.original));
    this.settled.push({ at: fix.at, until: fix.at + fix.original.length, quiet: true });
  }

  keep(fix: Fix): void {
    this.made = this.made.filter((one) => one.id !== fix.id);
    this.settled.push({ at: fix.at, until: until(fix), quiet: true });
  }

  // Leaves an issue alone in this text: a misspelled word everywhere, anything else at its place and wherever the same is suggested.
  ignore(issue: Placed): void {
    this.ignored.add(pairOf(issue));
    if (issue.kind === "spelling") this.undone.add(bareOf(issue.original));
    else this.settled.push({ at: issue.at, until: issue.until, quiet: false, ignored: issue.original });
  }

  heed(issue: Placed): void {
    this.ignored.delete(pairOf(issue));
    this.undone.delete(bareOf(issue.original));
    this.settled = this.settled.filter((one) => one.ignored !== issue.original);
  }

  private turnedDown(issue: Placed): boolean {
    if (this.ignored.has(pairOf(issue)) || this.undone.has(bareOf(issue.original))) return true;
    return issue.kind === "spelling" && wordsOf(issue.original).some((word) => this.undone.has(word));
  }

  // Whether an issue still holds and may be fixed without asking: never what was fixed or decided before, what the person did not write or is writing.
  mayFix(issue: Placed, caret: number | null): boolean {
    if (issue.kind !== "spelling" || issue.ask || issue.suggestion === "" || issue.suggestion === issue.original || this.turnedDown(issue)) return false;
    if (this.text.slice(issue.at, issue.until) !== issue.original || !whole(this.text, issue)) return false;
    if (caret !== null && caret >= issue.at && caret <= issue.until) return false;
    return ![...this.settled, ...this.foreign, ...this.made.map((fix) => ({ at: fix.at, until: until(fix) }))].some((one) => overlaps(one, issue));
  }

  // Whether an issue is worth showing: not one the person turned down, nor a spelling one where they already decided.
  shows(issue: Placed): boolean {
    if (this.turnedDown(issue)) return false;
    return !this.settled.some((one) => {
      if (!overlaps(one, issue)) return false;
      return issue.kind === "spelling" ? one.quiet || one.ignored === issue.original : one.ignored !== undefined;
    });
  }
}
