import type { Issue } from "../shared/types";
import { pairOf, type AutoMemory } from "./auto";
import { dictionaryKey, ignoreKey, type Located, type Unit } from "./paragraphs";

const reach = 120;
const trigger = /[\s,;?!]/u;
const letter = /[\p{L}\p{M}]/u;

// The text to look words up in once one was just finished: the end of the line before the caret, or null.
export function finishedChunk(text: string, caret: number): { from: number; text: string } | null {
  if (caret < 2 || !trigger.test(text[caret - 1]!)) return null;
  const lineStart = text.lastIndexOf("\n", caret - 2) + 1;
  let from = Math.max(lineStart, caret - reach);
  while (from > lineStart && from < caret && !/\s/u.test(text[from - 1]!)) from += 1;
  const chunk = text.slice(from, caret);
  return letter.test(chunk) ? { from, text: chunk } : null;
}

const quick = "quick";

// Picks the answers about a chunk that still hold in the text as it is now, placed in their sentences.
export function pickQuick(text: string, from: number, issues: Issue[], caret: number, units: Unit[], memory: AutoMemory, dictionary: Set<string>): Located[] {
  const picked: Located[] = [];
  for (const issue of issues) {
    const at = from + issue.start;
    const until = from + issue.end;
    if (text.slice(at, until) !== issue.original || until >= text.length) continue;
    if (letter.test(text[until]!) || (at > 0 && letter.test(text[at - 1]!))) continue;
    if (caret >= at && caret <= until) continue;
    if (dictionary.has(dictionaryKey(issue.original)) || memory.declined.has(pairOf(issue))) continue;
    const unit = units.find((u) => at >= u.start && until <= u.start + u.text.length);
    if (!unit || memory.initial.has(unit.text) || memory.results.has(unit.text)) continue;
    const start = at - unit.start;
    const placed = { ...issue, start, end: start + issue.original.length, line: unit.text, at, until };
    picked.push({ ...placed, key: ignoreKey(unit.text, placed) });
  }
  return picked;
}

// Remembers where quick fixes went in, for an undo to be told apart from the same word typed again.
export function noteQuick(memory: AutoMemory, picked: Located[]): void {
  for (const issue of picked) memory.done.add([quick, issue.at, issue.original, issue.suggestion].join("\u0000"));
}

// Turns down the quick fixes the browser's undo just brought the old word back for.
export function declineUndone(memory: AutoMemory, text: string): void {
  for (const entry of memory.done) {
    const [kind, at, original, suggestion] = entry.split("\u0000");
    if (kind !== quick || !text.startsWith(original!, Number(at)) || text.startsWith(suggestion!, Number(at))) continue;
    memory.declined.add(pairOf({ original: original!, suggestion: suggestion! }));
    memory.done.delete(entry);
  }
}

// Moves the marks of a sentence that grew since it was fixed to the sentence as it reads now.
export function carry(fixed: Map<string, Issue[]>, units: Unit[]): void {
  const present = new Set(units.map((u) => u.text));
  for (const [line, marks] of fixed) {
    if (present.has(line)) continue;
    const grown = units.find((u) => u.text.startsWith(line) && !fixed.has(u.text) && marks.every((m) => u.text.slice(m.start, m.end) === m.original));
    if (!grown) continue;
    fixed.set(grown.text, marks);
    fixed.delete(line);
  }
}
