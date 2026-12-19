// @vitest-environment node
/// <reference types="node" />
import { readFileSync } from "node:fs";
import { gunzipSync } from "node:zlib";
import { beforeAll, describe, expect, it } from "vitest";
import { scoreOf, uses } from "../src/words/fix";
import { readLists, readNever, writesNever, type Lists } from "../src/words/lists";
import { sure } from "../src/words/sure";

const file = (path: string) => {
  const read = readFileSync(path);
  return read.buffer.slice(read.byteOffset, read.byteOffset + read.byteLength) as ArrayBuffer;
};

type Case = [locale: string, text: string, fixes: [start: number, end: number, suggestion: string, typo: boolean][]];

let lists: Lists;
const nobody = new Set<string>();

beforeAll(async () => {
  lists = await readLists(file("../lists/data/dictionary.pack"), file("../lists/data/words.pack"), readNever(readFileSync("../lists/data/never.txt", "utf8")));
});

describe("sure", () => {
  it("answers every case as the Go copy does", () => {
    const { scores, cases } = JSON.parse(gunzipSync(readFileSync(process.env.QUINDIM_CASES ?? "../lists/cases.json.gz")).toString()) as { scores: number[]; cases: Case[] };
    expect(scores.map((_, quarters) => scoreOf(uses(quarters)))).toEqual(scores);
    const wrong = cases.filter(([locale, text, fixes]) => {
      const got = sure(lists, text, locale, nobody).map((fix) => [fix.start, fix.end, fix.suggestion, fix.typo]);
      return JSON.stringify(got) !== JSON.stringify(fixes);
    });
    expect(wrong.slice(0, 20).map(([locale, text, fixes]) => ({ locale, text, fixes, got: sure(lists, text, locale, nobody) }))).toEqual([]);
    expect(cases.length).toBeGreaterThan(1000);
  }, 600_000);

  it("leaves alone a word the person turned down", () => {
    expect(sure(lists, "eu vou aogra e nao volto ", "pt-BR", new Set(["aogra"])).map((fix) => fix.suggestion)).toEqual(["não"]);
  });
});

describe("writesNever", () => {
  it("tells a word of the list from one the text already had", () => {
    expect(writesNever(lists.never, "ipca", "pica")).toBe(true);
    expect(writesNever(lists.never, "a pica", "à pica")).toBe(false);
    expect(writesNever(lists.never, "porblema", "problema")).toBe(false);
  });
});
