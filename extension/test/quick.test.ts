import { describe, expect, it } from "vitest";
import { splitSentences } from "../src/content/paragraphs";
import { finishedChunk, placeQuick } from "../src/content/quick";
import type { Issue } from "../src/shared/types";

const issue = (start: number, original: string, suggestion: string): Issue => ({
  start, end: start + original.length, original, suggestion, kind: "spelling", reason: "r",
});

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

describe("placeQuick", () => {
  const units = splitSentences("Foi ontem de tarde. Eu nao ");
  const place = (results = new Map<string, Issue[]>(), dictionary = new Set<string>()) => placeQuick(20, [issue(3, "nao", "não")], units, results, dictionary);

  it("places an answer about a chunk in the whole text", () => {
    expect(place().map((i) => [i.at, i.until, i.line, i.start])).toEqual([[23, 26, "Eu nao", 3]]);
  });

  it("leaves out the sentences already checked and the words always ignored", () => {
    expect(place(new Map([["Eu nao", []]]))).toEqual([]);
    expect(place(undefined, new Set(["nao"]))).toEqual([]);
  });
});
