import { describe, expect, it } from "vitest";
import { learn } from "../src/content/auto";
import { applyEdits, planApply } from "../src/content/edits";
import { locate, splitSentences } from "../src/content/paragraphs";
import type { Issue, Kind } from "../src/shared/types";

const issue = (start: number, end: number, original: string, suggestion: string, kind: Kind = "spelling"): Issue => ({
  start, end, original, suggestion, kind, reason: "r",
});

const text = "A gente fomos ver oque voce quer.";
const fomos = issue(8, 13, "fomos", "foi", "grammar");
const oque = issue(18, 22, "oque", "o que");
const voce = issue(23, 27, "voce", "você");

const issuesOf = (results: Map<string, Issue[]>, now: string) => locate(splitSentences(now), results);

describe("learn", () => {
  it("keeps the issues an edit left without a new check", () => {
    const results = new Map([[text, [fomos, oque, voce]]]);
    const { edits } = planApply(issuesOf(results, text).filter((i) => i.kind === "spelling"));
    learn(results, text, edits);
    const fixed = applyEdits(text, edits);
    expect(fixed).toBe("A gente fomos ver o que você quer.");
    expect(issuesOf(results, fixed).map((i) => [i.original, i.at])).toEqual([["fomos", 8]]);
  });

  it("takes any of the options of an unknown word", () => {
    const line = "o sitema caiu";
    const results = new Map([[line, [{ ...issue(2, 8, "sitema", "sistema"), ask: true, options: ["sistema", "sétima"] }]]]);
    learn(results, line, [{ at: 2, until: 8, was: "sitema", text: "sétima" }]);
    expect(results.get("o sétima caiu")).toEqual([]);
  });

  it("says nothing of a sentence not checked yet", () => {
    const results = new Map<string, Issue[]>();
    learn(results, text, [{ at: 23, until: 27, was: "voce", text: "você" }]);
    expect(results.size).toBe(0);
  });
});
