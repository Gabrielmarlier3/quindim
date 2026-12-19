// @vitest-environment node
/// <reference types="node" />
import { readFileSync } from "node:fs";
import { JSDOM } from "jsdom";
import { beforeAll, describe, expect, it } from "vitest";
import { examples } from "../../site/src/examples";
import { doubts } from "../src/words/doubts";
import { readLists, readNever, type Lists } from "../src/words/lists";
import { sure } from "../src/words/sure";

const nobody = new Set<string>();
const block = "h1, h2, h3, p, li, dd, figcaption, blockquote, [data-sentence]";
const { document } = new JSDOM(readFileSync("../site/pages/index.html", "utf8")).window;
let lists: Lists;

beforeAll(async () => {
  const file = (path: string) => {
    const read = readFileSync(`../lists/${path}`);
    return read.buffer.slice(read.byteOffset, read.byteOffset + read.byteLength) as ArrayBuffer;
  };
  lists = await readLists(async (path) => file(path), readNever(readFileSync("../lists/data/never.txt", "utf8")));
});

const tidy = (text: string) => text.replace(/\s+/g, " ").trim();
const scopes: ParentNode[] = [document, ...[...document.querySelectorAll("template")].map((template) => template.content)];
const all = (selector: string) => scopes.flatMap((scope) => [...scope.querySelectorAll(selector)]);

// The text of a block without what only decorates it.
function said(el: Element): string {
  const copy = el.cloneNode(true) as Element;
  for (const aside of copy.querySelectorAll("[aria-hidden]")) aside.remove();
  return tidy(copy.textContent ?? "");
}

// The text as the extension alone would leave it.
function fixed(text: string): string {
  return sure(lists, text, "pt-BR", nobody).sort((a, b) => b.start - a.start).reduce((all, fix) => all.slice(0, fix.start) + fix.suggestion + all.slice(fix.end), text);
}

// The text of a block as the animation first shows it.
function wrong(el: Element): string {
  const copy = el.cloneNode(true) as Element;
  for (const word of copy.querySelectorAll("[data-wrong]")) word.textContent = word.getAttribute("data-wrong");
  return said(copy);
}

describe("the page shows only what the extension does", () => {
  const blocks = [...new Set(all("[data-wrong]").map((word) => word.closest(block)!))];

  it.each(blocks.map((el) => [wrong(el), said(el)]))("%s", (before, after) => {
    expect(tidy(fixed(`${before} `))).toBe(after);
  });

  it.each(all("[data-doubt]").map((el) => [said(el), el.getAttribute("data-doubt")!, said(el.closest(block)!)]))("%s is in doubt", (word, options, text) => {
    const found = doubts(lists, `${text} `, "pt-BR", nobody).find((doubt) => doubt.original === word);
    expect(found?.options.join(", ")).toBe(options);
  });

  it.each(all("[data-untouched]").map(said))("leaves alone: %s", (text) => {
    expect(fixed(`${text} `)).toBe(`${text} `);
    expect(doubts(lists, `${text} `, "pt-BR", nobody)).toEqual([]);
  });

  it.each(examples)("types %s", (example) => {
    expect(fixed(example) !== example || doubts(lists, example, "pt-BR", nobody).length > 0).toBe(true);
    expect(example.endsWith(" ")).toBe(true);
  });
});
