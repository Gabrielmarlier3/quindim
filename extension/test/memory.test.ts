// @vitest-environment node
/// <reference types="node" />
import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { inPlace, Memory, type Placed } from "../src/content/memory";
import type { Kind } from "../src/shared/types";

interface Scene {
  rule: number;
  name: string;
  text?: string;
  steps: Record<string, unknown>[];
}

const letter = /[\p{L}\p{M}]/u;

// Plays one scene of testdata/behavior.json, which the Android app plays too.
function play({ text: before = "", steps }: Scene): void {
  const memory = new Memory(before);
  let caret = before.length;
  const change = (after: string, at: number, how = {}) => {
    caret = at;
    memory.follow(after, { caret, ...how });
  };
  const find = (pair: string, kind: unknown): Placed => {
    const [original, suggestion] = pair.split(">") as [string, string];
    let at = memory.text.lastIndexOf(original);
    const end = () => at + original.length;
    while (at > 0 && (letter.test(memory.text[at - 1]!) || letter.test(memory.text[end()] ?? " ")) && memory.text.lastIndexOf(original, at - 1) >= 0) at = memory.text.lastIndexOf(original, at - 1);
    return { original, suggestion, kind: (kind as Kind | undefined) ?? "spelling", at, until: end() };
  };
  const moved = (issue: Placed) => {
    if (caret >= issue.until) caret += issue.suggestion.length - issue.original.length;
  };
  for (const [i, step] of steps.entries()) {
    const why = `step ${i + 1}, ${JSON.stringify(step)}, in "${memory.text}"`;
    const said = (key: string) => step[key] as string;
    if ("type" in step) for (const key of said("type")) change(memory.text.slice(0, caret) + key + memory.text.slice(caret), caret + 1);
    if ("back" in step) for (let n = 0; n < (step.back as number); n++) change(memory.text.slice(0, caret - 1) + memory.text.slice(caret), caret - 1, { erased: true });
    if ("caret" in step) caret = step.caret as number;
    if ("paste" in step) change(memory.text.slice(0, caret) + said("paste") + memory.text.slice(caret), caret + said("paste").length, { brought: true });
    if ("becomes" in step) change(said("becomes"), said("becomes").length);
    if ("offer" in step) {
      const issue = find(said("offer"), step.kind);
      expect(memory.mayFix(issue, caret), why).toBe(step.fixed);
      if (step.fixed) {
        moved(issue);
        memory.fixed(issue);
      }
    }
    if ("show" in step) expect(memory.shows(find(said("show"), step.kind)), why).toBe(step.shown);
    if ("ignore" in step) memory.ignore(find(said("ignore"), step.kind));
    if ("choose" in step) {
      const issue = find(said("choose"), step.kind);
      moved(issue);
      memory.chose(issue.at, issue.until, issue.suggestion);
    }
    if ("undo" in step) {
      const fix = memory.fixes.findLast(({ suggestion }) => suggestion === step.undo)!;
      moved({ original: fix.suggestion, suggestion: fix.original, kind: "spelling", at: fix.at, until: fix.at + fix.suggestion.length });
      memory.undo(fix);
    }
    if ("text" in step) expect(memory.text, why).toBe(step.text);
    if ("marks" in step) expect(memory.fixes.map((fix) => `${fix.original}>${fix.suggestion}`), why).toEqual(step.marks);
  }
}

it("an issue is in place only while its word is whole", () => {
  expect(inPlace("ele fala muito", { at: 4, until: 8, original: "fala" })).toBe(true);
  expect(inPlace("ele falar muito", { at: 4, until: 8, original: "fala" })).toBe(false);
  expect(inPlace("ele fala, muito", { at: 8, until: 9, original: "," })).toBe(true);
  expect(inPlace("ele vou", { at: 7, until: 7, original: "" })).toBe(true);
});

describe("what the two devices do alike", () => {
  const scenes = JSON.parse(readFileSync("../testdata/behavior.json", "utf8")) as Scene[];
  for (const scene of scenes) it(`${scene.rule}. ${scene.name}`, () => play(scene));
});
