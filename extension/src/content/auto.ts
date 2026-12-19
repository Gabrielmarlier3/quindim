import type { Issue } from "../shared/types";
import type { Edit } from "./edits";
import { afterApply, splitSentences } from "./paragraphs";

// Keeps what edits of a text leave in each sentence already checked, so the new sentence is known without asking again, and returns the new sentences.
export function learn(results: Map<string, Issue[]>, text: string, edits: Edit[]): string[] {
  const learned: string[] = [];
  for (const unit of splitSentences(text)) {
    const known = results.get(unit.text);
    const local = edits.filter((edit) => edit.at >= unit.start && edit.until <= unit.start + unit.text.length);
    if (!known || local.length === 0) continue;
    let now = { line: unit.text, issues: known };
    for (const edit of [...local].sort((a, b) => b.at - a.at)) {
      const applied: Issue = { start: edit.at - unit.start, end: edit.until - unit.start, original: edit.was, suggestion: edit.text, kind: "spelling", reason: "" };
      now = afterApply(now.line, now.issues, applied);
    }
    results.set(now.line, now.issues);
    learned.push(now.line);
  }
  return learned;
}
