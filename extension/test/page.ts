/// <reference types="node" />
import { readFileSync } from "node:fs";
import { build } from "esbuild";
import { JSDOM } from "jsdom";
import messages from "../static/_locales/pt_BR/messages.json";
import type { Issue, Message } from "../src/shared/types";
import { doubts } from "../src/words/doubts";
import { readLists, readNever, type Lists } from "../src/words/lists";
import { sure } from "../src/words/sure";

const file = (path: string) => {
  const read = readFileSync(`../lists/${path}`);
  return read.buffer.slice(read.byteOffset, read.byteOffset + read.byteLength) as ArrayBuffer;
};

let loaded: Promise<{ lists: Lists; script: string }> | null = null;

// The word lists and the content script, with what its overlay calls within reach of a test.
function load(): Promise<{ lists: Lists; script: string }> {
  loaded ??= (async () => {
    const reach = "\n(globalThis as any).quindim = { apply, ignore, ignoreAlways, undoFix, keepFix, ignoreFix, get state() { return active; } };";
    const plugin = { name: "reach", setup: (b: import("esbuild").PluginBuild) => b.onLoad({ filter: /content\/index\.ts$/ }, ({ path }) => ({ contents: readFileSync(path, "utf8") + reach, loader: "ts" })) };
    const out = await build({ entryPoints: ["src/content/index.ts"], bundle: true, write: false, format: "iife", target: "chrome120", plugins: [plugin] });
    const lists = await readLists(async (path) => file(path), readNever(readFileSync("../lists/data/never.txt", "utf8")));
    return { lists, script: out.outputFiles[0]!.text };
  })();
  return loaded;
}

const turn = () => new Promise<void>((resolve) => setImmediate(resolve));

// Time that only goes on when told to, so that a test is fast and always runs the same.
class Clock {
  now = 1_000_000;
  private last = 0;
  private readonly timers = new Map<number, { at: number; run: () => void; every?: number }>();

  set(run: () => void, after = 0, every?: number): number {
    this.timers.set(++this.last, { at: this.now + Math.max(0, after), run, ...(every === undefined ? {} : { every }) });
    return this.last;
  }

  clear(id: number): void {
    this.timers.delete(id);
  }

  wait(ms: number): Promise<void> {
    return new Promise((resolve) => this.set(resolve, ms));
  }

  async advance(ms: number, each: () => void = () => undefined): Promise<void> {
    const end = this.now + ms;
    await turn();
    for (;;) {
      const next = [...this.timers].filter(([, timer]) => timer.at <= end).sort(([a, x], [b, y]) => x.at - y.at || a - b)[0];
      if (!next) break;
      const [id, timer] = next;
      this.now = Math.max(this.now, timer.at);
      if (timer.every === undefined) this.timers.delete(id);
      else timer.at = this.now + timer.every;
      timer.run();
      await turn();
      each();
    }
    this.now = end;
  }
}

export type Found = Pick<Issue, "original" | "suggestion"> & Partial<Issue>;
export type Ai = (paragraph: string, asked: number) => Found[] | "offline";

export interface Options {
  ai?: Ai;
  delay?: () => number;
  stored?: Record<string, unknown>;
  text?: string;
}

interface Place {
  original: string;
  suggestion: string;
  at: number;
  until: number;
  key: string;
}

interface Reach {
  apply(issues: Place[]): Promise<(() => void) | null>;
  ignore(issues: Place[]): () => void;
  ignoreAlways(issue: Place): Promise<unknown>;
  undoFix(mark: Place): Promise<void>;
  keepFix(mark: Place): void;
  ignoreFix(mark: Place): Promise<void>;
  state: { marks: { issue: Place }[]; fixMarks: { issue: Place }[] } | null;
}

// A page with one text field and the real content script, the word lists and an AI made up by the test.
export class Page {
  readonly clock = new Clock();
  readonly stored: Record<string, unknown>;
  readonly checked: string[] = [];
  // Every text the field went through by the extension's hand.
  readonly changes: string[] = [];
  private asked = 0;
  private constructor(readonly window: import("jsdom").DOMWindow, readonly field: HTMLTextAreaElement, private readonly lists: Lists, private readonly options: Options) {
    this.stored = { autoFix: true, enabled: true, connection: options.ai ? "server" : "none", serverUrl: "", typingPause: 1000, ...options.stored };
  }

  static async open(options: Options = {}): Promise<Page> {
    const { lists, script } = await load();
    const { window } = new JSDOM("<!doctype html><body><textarea></textarea><input>", { url: "https://page.test/", runScripts: "outside-only" });
    const field = window.document.querySelector("textarea")!;
    field.value = options.text ?? "";
    const page = new Page(window, field, lists, options);
    const { clock } = page;
    class Now extends Date {
      static override now = () => clock.now;
    }
    Object.assign(window, {
      Intl, Date: Now, visualViewport: null,
      setTimeout: (run: () => void, ms?: number) => clock.set(run, ms),
      setInterval: (run: () => void, ms: number) => clock.set(run, ms, ms),
      clearTimeout: (id: number) => clock.clear(id),
      clearInterval: (id: number) => clock.clear(id),
      requestAnimationFrame: (run: () => void) => clock.set(run, 16),
      ResizeObserver: class { observe() {} unobserve() {} },
      matchMedia: () => ({ addEventListener() {} }),
      scrollTo: () => undefined,
      chrome: page.browser(),
    });
    window.document.execCommand = () => false;
    window.Range.prototype.getClientRects = () => [] as unknown as DOMRectList;
    window.eval(script);
    await clock.advance(50);
    field.focus();
    field.setSelectionRange(field.value.length, field.value.length);
    await clock.advance(50);
    return page;
  }

  private browser(): unknown {
    const table = messages as Record<string, { message: string }>;
    return {
      i18n: { getUILanguage: () => "pt-BR", getMessage: (key: string) => table[key]?.message ?? "" },
      storage: {
        onChanged: { addListener: (run: (changes: object, area: string) => void) => this.listeners.push(run) },
        local: {
          get: async (keys: string | string[]) => Object.fromEntries([keys].flat().filter((key) => key in this.stored).map((key) => [key, this.stored[key]])),
          set: async (items: Record<string, unknown>) => {
            Object.assign(this.stored, items);
            const changes = Object.fromEntries(Object.entries(items).map(([key, newValue]) => [key, { newValue }]));
            for (const run of this.listeners) run(changes, "local");
          },
        },
      },
      runtime: { id: "x", onMessage: { addListener: () => undefined }, sendMessage: (message: Message) => this.answer(message) },
    };
  }

  private readonly listeners: ((changes: object, area: string) => void)[] = [];

  private async answer(message: Message): Promise<unknown> {
    const nobody = new Set<string>();
    const fixes = (text: string): Issue[] => sure(this.lists, text, "pt-BR", nobody).map(({ typo: _, ...fix }) => ({ ...fix, kind: "spelling", reason: "list" }));
    if (message.type === "words") {
      await this.clock.wait(4);
      return { ok: true, paragraphs: [fixes(message.paragraph)] };
    }
    if (message.type !== "check") return "";
    this.checked.push(...message.paragraphs);
    const { ai, delay } = this.options;
    await this.clock.wait(ai ? delay?.() ?? 700 : 4);
    if (!ai) {
      return { ok: true, paragraphs: message.paragraphs.map((text) => [...fixes(text), ...doubts(this.lists, text, "pt-BR", nobody).map(({ options, ...doubt }) => ({ ...doubt, options, suggestion: options[0]!, ask: true, kind: "spelling", reason: "doubt" }))]) };
    }
    const answers = message.paragraphs.map((text) => ai(text, ++this.asked));
    if (answers.includes("offline")) return { ok: false, error: "offline" };
    return { ok: true, paragraphs: message.paragraphs.map((text, i) => (answers[i] as Found[]).flatMap((found) => this.placed(text, found))) };
  }

  private placed(text: string, found: Found): Issue[] {
    const start = text.search(new RegExp(`(?<![\\p{L}])${found.original}(?![\\p{L}])`, "u"));
    return start < 0 ? [] : [{ kind: "spelling", reason: "ai", ...found, start, end: start + found.original.length }];
  }

  get text(): string {
    return this.field.value;
  }

  get caret(): number {
    return this.field.selectionStart;
  }

  // Changes the field the way the browser would for the person, and lets the script see it.
  set(text: string, caret: number, inputType: string, data: string | null = null): void {
    this.field.value = text;
    this.field.setSelectionRange(caret, caret);
    this.field.dispatchEvent(new this.window.InputEvent("input", { bubbles: true, inputType, data }));
  }

  async rest(ms: number): Promise<void> {
    let before = this.text;
    await this.clock.advance(ms, () => {
      if (this.text !== before) this.changes.push((before = this.text));
    });
  }

  async type(text: string, each = 90): Promise<void> {
    for (const key of text) {
      this.set(this.text.slice(0, this.caret) + key + this.text.slice(this.field.selectionEnd), this.caret + 1, "insertText", key);
      await this.rest(each);
    }
  }

  async back(times: number, each = 60): Promise<void> {
    for (let i = 0; i < times && this.caret > 0; i++) {
      this.set(this.text.slice(0, this.caret - 1) + this.text.slice(this.caret), this.caret - 1, "deleteContentBackward");
      await this.rest(each);
    }
  }

  async paste(text: string): Promise<void> {
    this.set(this.text.slice(0, this.caret) + text + this.text.slice(this.caret), this.caret + text.length, "insertFromPaste", text);
    await this.rest(60);
  }

  // Puts a whole text in at once, as an editor does for its own undo or a chat after sending.
  async put(text: string, inputType = "insertText"): Promise<void> {
    this.set(text, text.length, inputType);
    await this.rest(60);
  }

  async move(caret: number): Promise<void> {
    this.field.setSelectionRange(caret, caret);
    this.window.document.dispatchEvent(new this.window.Event("selectionchange"));
    await this.rest(30);
  }

  async leave(): Promise<void> {
    this.window.document.querySelector("input")!.focus();
    await this.rest(2000);
    this.field.focus();
    await this.rest(60);
  }

  private get reach(): Reach {
    return (this.window as unknown as { quindim: Reach }).quindim;
  }

  // The words underlined, as "original>suggestion".
  get underlined(): string[] {
    return (this.reach.state?.marks ?? []).map(({ issue }) => `${issue.original}>${issue.suggestion}`);
  }

  // The words fixed on their own that can still be taken back, as "old>new".
  get fixed(): string[] {
    return (this.reach.state?.fixMarks ?? []).map(({ issue }) => `${issue.suggestion}>${issue.original}`);
  }

  // Does something with the mark of a word as the person sees it, so never before the page was drawn again.
  private async on(marks: "marks" | "fixMarks", word: string, act: (place: Place) => unknown, other?: string): Promise<void> {
    await this.rest(20);
    const mark = this.reach.state?.[marks].find(({ issue }) => issue.original === word && (other === undefined || issue.suggestion === other));
    if (!mark) throw new Error(`"${word}" has no mark in "${this.text}": ${marks === "marks" ? this.underlined : this.fixed}`);
    const done = Promise.resolve(act(mark.issue));
    await this.rest(60);
    await done;
  }

  undo = (word: string) => this.on("fixMarks", word, (place) => this.reach.undoFix(place));
  keep = (word: string) => this.on("fixMarks", word, (place) => this.reach.keepFix(place));
  never = (word: string) => this.on("fixMarks", word, (place) => this.reach.ignoreFix(place));
  ignore = (word: string, suggestion?: string) => this.on("marks", word, (place) => this.reach.ignore([place]), suggestion);
  apply = (word: string, suggestion?: string) =>
    this.on("marks", word, async (place) => {
      if (!(await this.reach.apply([suggestion === undefined ? place : { ...place, suggestion }]))) throw new Error(`"${word}" has no mark any more`);
    });

  close(): void {
    this.window.close();
  }
}
