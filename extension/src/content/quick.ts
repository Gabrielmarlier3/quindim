import type { Issue } from "../shared/types";
import { dictionaryKey, keyOf, type Located, type Unit } from "./paragraphs";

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

// Places the answers about a chunk in the whole text, leaving out those of sentences already checked and the words the person ignores.
export function placeQuick(from: number, issues: Issue[], units: Unit[], results: Map<string, Issue[]>, dictionary: Set<string>): Located[] {
  const placed: Located[] = [];
  for (const issue of issues) {
    const at = from + issue.start;
    const until = from + issue.end;
    const unit = units.find((u) => at >= u.start && until <= u.start + u.text.length);
    if (!unit || results.has(unit.text) || dictionary.has(dictionaryKey(issue.original))) continue;
    const here = { ...issue, start: at - unit.start, end: until - unit.start, line: unit.text, at, until };
    placed.push({ ...here, key: keyOf(unit.text, here) });
  }
  return placed;
}
