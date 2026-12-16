import { describe, expect, it } from "vitest";
import { settle, type AutoMemory } from "../src/content/auto";
import { applyEdits, planApply } from "../src/content/edits";
import { locate, splitSentences } from "../src/content/paragraphs";
import { carry, declineUndone, finishedChunk, noteQuick, pickQuick } from "../src/content/quick";
import type { Issue } from "../src/shared/types";

const issue = (start: number, original: string, suggestion: string): Issue => ({
  start, end: start + original.length, original, suggestion, kind: "spelling", reason: "r",
});

const memory = (): AutoMemory => ({ results: new Map(), fixed: new Map(), ignored: new Set(), initial: new Set(), done: new Set(), declined: new Set() });

const pick = (m: AutoMemory, text: string, issues: Issue[], from = 0) => pickQuick(text, from, issues, text.length, splitSentences(text), m, new Set());

describe("finishedChunk", () => {
  it("answers only right after a word ends", () => {
    expect(finishedChunk("nao", 3)).toBeNull();
    expect(finishedChunk("nao.", 4)).toBeNull();
    expect(finishedChunk("nao ", 4)).toEqual({ from: 0, text: "nao " });
    expect(finishedChunk("um\nnao,", 7)).toEqual({ from: 3, text: "nao," });
    expect(finishedChunk("nao\n", 4)).toEqual({ from: 0, text: "nao\n" });
  });

  it("starts a long line at a word", () => {
    const text = `${"palavra ".repeat(40)}nao `;
    const chunk = finishedChunk(text, text.length)!;
    expect(chunk.text.startsWith("palavra ")).toBe(true);
    expect(chunk.text.length).toBeLessThanOrEqual(120);
  });
});

describe("pickQuick", () => {
  it("fixes a word although more was typed since it was asked", () => {
    const found = pick(memory(), "eu nao sei o que", [issue(3, "nao", "não")]);
    expect(found.map((i) => [i.at, i.until, i.line])).toEqual([[3, 6, "eu nao sei o que"]]);
  });

  it("drops an answer the text no longer holds or whose word grew", () => {
    expect(pick(memory(), "eu naovo ", [issue(3, "nao", "não")])).toEqual([]);
    expect(pick(memory(), "eu sim ", [issue(3, "nao", "não")])).toEqual([]);
  });

  it("leaves alone the sentences the field already had", () => {
    const old = memory();
    old.initial.add("eu nao");
    expect(pick(old, "eu nao ", [issue(3, "nao", "não")])).toEqual([]);
  });

  it("fixes the same word typed again, but not one an undo brought back", () => {
    const m = memory();
    noteQuick(m, pick(m, "eu nao ", [issue(3, "nao", "não")]));
    expect(pick(m, "eu nao ", [issue(3, "nao", "não")])).toHaveLength(1);
    declineUndone(m, "eu não sei ");
    expect(m.declined.size).toBe(0);
    declineUndone(m, "eu nao sei ");
    expect(pick(m, "eu nao sei ", [issue(3, "nao", "não")])).toEqual([]);
  });
});

describe("carry", () => {
  it("keeps the mark of a fix while its sentence grows", () => {
    const m = memory();
    const text = "eu nao ";
    const picked = pick(m, text, [issue(3, "nao", "não")]);
    m.results.set(picked[0]!.line, picked);
    const { edits, applied } = planApply(picked);
    settle(m, applied, true);
    const grown = `${applyEdits(text, edits)}sei disso`;
    carry(m.fixed, splitSentences(grown));
    expect(locate(splitSentences(grown), m.fixed, new Set()).map((i) => i.original)).toEqual(["não"]);
  });
});
