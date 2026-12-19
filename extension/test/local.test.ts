// @vitest-environment node
/// <reference types="node" />
import { readFileSync } from "node:fs";
import { beforeEach, expect, it, vi } from "vitest";
import { checkWords, decline, fixWords, guard } from "../src/local";

const kept: Record<string, unknown> = {};

beforeEach(() => {
  for (const key of Object.keys(kept)) delete kept[key];
  Object.assign(chrome, {
    runtime: { getURL: (path: string) => path },
    storage: { local: { get: async (key: string) => ({ [key]: kept[key] }), set: async (items: object) => void Object.assign(kept, items) } },
  });
  vi.stubGlobal("fetch", async (path: string) => new Response(readFileSync(path.replace("lists/", "../lists/"))));
});

it("fixes words with the lists of the extension alone, until the person turns one down", async () => {
  const [first, second] = await fixWords("eu nao tive um porblema ", "pt-BR");
  expect(first).toEqual({ start: 3, end: 6, original: "nao", suggestion: "não", kind: "spelling", reason: "Grafia correta da palavra." });
  expect(second).toMatchObject({ suggestion: "problema", reason: "Provável erro de digitação." });
  await decline("Porblema");
  await decline("duas palavras");
  expect(kept.declined).toEqual(["porblema"]);
  expect(await fixWords("eu nao tive um porblema ", "pt-BR")).toHaveLength(1);
});

it("marks what the AI suggests when it would write a word of the list", async () => {
  const issue = { start: 0, end: 4, original: "pcia", suggestion: "pica", kind: "spelling" as const, reason: "" };
  expect(await guard([[issue, { ...issue, suggestion: "pia" }]])).toEqual([[{ ...issue, ask: true }, { ...issue, suggestion: "pia" }]]);
});

it("checks without an AI: sure fixes, and unknown words with options that are never applied without asking", async () => {
  const [first, second] = await checkWords(["eu nao gostei do sitema que comprei ", "i dont know teh name of this "], "pt-BR");
  expect(first!.map((i) => [i.original, i.suggestion, i.ask ?? false])).toEqual([["nao", "não", false], ["sitema", "sistema", true]]);
  expect(first![1]!.options!.length).toBeLessThanOrEqual(3);
  expect(second!.map((i) => i.suggestion)).toEqual(["don't", "the"]);
  await decline("sitema");
  expect((await checkWords(["eu gostei do sitema que comprei "], "pt-BR"))[0]).toEqual([]);
});
