// @vitest-environment node
/// <reference types="node" />
import { expect, it } from "vitest";
import { Page, type Found } from "./page";

const marks = "éôãíú";
const bare = (text: string) => text.replace(/[éôãíú]/g, "");
const wordAt = /[a-zéôãíú]+/g;

// Numbers that look random and are the same for the same seed.
function dice(seed: number): (most: number) => number {
  let state = seed >>> 0;
  return (most) => {
    state = (state + 0x6d2b79f5) >>> 0;
    let mixed = Math.imul(state ^ (state >>> 15), 1 | state);
    mixed = (mixed + Math.imul(mixed ^ (mixed >>> 7), 61 | mixed)) ^ mixed;
    return ((mixed ^ (mixed >>> 14)) >>> 0) % most;
  };
}

// Plays at random with an AI that contradicts itself, checking the rules after every change; every word is new and a correction only adds an accent, so what was typed can always be told.
async function play(seed: number, whole: boolean): Promise<string | null> {
  const roll = dice(seed);
  const trail: string[] = [];
  let made = 0;
  const fresh = () => `k${[...(++made).toString(5)].map((digit) => "bcdfg"[Number(digit)]).join("")}x`;
  const suggest = (word: string): Found => {
    const base = bare(word);
    const other = roll(5) === 0 ? base : base.slice(0, -1) + marks[roll(marks.length)]! + base.slice(-1);
    return { original: word, suggestion: other === word ? `${base}é` : other, kind: roll(6) === 0 ? "grammar" : "spelling" };
  };
  const ai = roll(6) === 0 ? undefined : (text: string) => (roll(12) === 0 ? ("offline" as const) : (text.match(wordAt) ?? []).filter(() => roll(3) === 0).map(suggest));
  const page = await Page.open({ ...(ai ? { ai } : {}), delay: () => [5, 60, 400, 1500, 6000][roll(5)]!, text: roll(4) === 0 ? `${fresh()} ${fresh()} ` : "" });
  const settled = new Map<string, string>();
  const twice = new Set<string>();
  const settle = (words: Iterable<string>, why: string) => {
    for (const word of words) settled.set(bare(word), why);
  };
  settle(page.text.match(wordAt) ?? [], "there before");
  let was = page.text;
  let caret = page.caret;
  let wrong: string | null = null;
  const recount = (text: string) => {
    const all = (text.match(wordAt) ?? []).map(bare);
    for (const [i, word] of all.entries()) if (all.indexOf(word) !== i) twice.add(word);
  };
  const look = () => {
    recount(page.text);
    if (page.text === was && page.caret === caret) return;
    const before = was;
    const at = caret;
    [was, caret] = [page.text, page.caret];
    const fail = (why: string) => (wrong ??= `seed ${seed}: ${why}: "${before}" (${at}) became "${was}" (${caret}) after ${trail.slice(whole ? 0 : -6).join(", ")}`);
    if (bare(before) !== bare(was)) return fail("something typed was lost");
    if (bare(before.slice(0, at)) !== bare(was.slice(0, caret))) return fail("the caret moved");
    const [old, now] = [[...before.matchAll(wordAt)], [...was.matchAll(wordAt)]];
    for (const [i, { 0: word, index }] of old.entries()) {
      if (word === now[i]![0] || twice.has(bare(word))) continue;
      const why = settled.get(bare(word));
      if (why) return fail(`${word}, ${why}, changed`);
      if (at >= index && at <= index + word.length) return fail(`${word} changed at the caret`);
      settled.set(bare(word), "fixed once");
    }
  };
  let gone = false;
  // Has a word the person types into, or leaves joined to another, count as a new one.
  const split = () => {
    const word = [...page.text.matchAll(wordAt)].find(({ 0: found, index }) => page.caret > index && page.caret < index + found.length);
    if (!word) return;
    const inside = page.caret - word.index;
    for (const piece of [word[0], word[0].slice(0, inside), word[0].slice(inside)]) settled.delete(bare(piece));
  };
  const step = async (name: string, act: () => Promise<void>) => {
    trail.push(name);
    gone = false;
    look();
    await act().catch((error: Error) => {
      if (!error.message.includes("has no mark")) throw error;
      gone = true;
    });
    [was, caret] = [page.text, page.caret];
  };
  const rest = async (ms: number) => {
    trail.push(`rest ${ms}`);
    await page.clock.advance(ms, look);
    look();
  };
  // Does in one go what the person does, so that all else is the extension's hand.
  const by = (text: string, at: number, inputType: string, data: string | null = null) => {
    look();
    page.set(text, at, inputType, data);
    [was, caret] = [page.text, page.caret];
  };
  const pick = (from: string[]) => from[roll(from.length)]!.split(">");
  for (let turn = 0; turn < 40 && !wrong; turn++) {
    await page.clock.advance(20, look);
    look();
    const choice = roll(100);
    if (choice < 46) {
      const between = page.caret > 0 && /[a-zéôãíú]/.test(page.text[page.caret - 1]!) ? " " : "";
      const word = `${between}${fresh()}${[" ", " ", " ", ", ", ". ", "? ", "\n"][roll(7)]}`;
      const pause = [1, 15, 90, 220][roll(4)]!;
      trail.push(`type "${word}" at ${page.caret}`);
      split();
      for (const key of word) {
        by(page.text.slice(0, page.caret) + key + page.text.slice(page.caret), page.caret + 1, "insertText", key);
        await page.clock.advance(pause, look);
        look();
      }
    } else if (choice < 56) {
      const times = 1 + roll(9);
      trail.push(`erase ${times}`);
      for (let i = 0; i < times && page.caret > 0; i++) {
        const cut = page.text.slice(0, page.caret - 1) + page.text.slice(page.caret);
        by(cut, page.caret - 1, "deleteContentBackward");
        const touched = [...cut.matchAll(wordAt)].find(({ 0: word, index }) => page.caret >= index && page.caret <= index + word.length);
        if (touched) settled.delete(bare(touched[0]));
        await page.clock.advance(40, look);
        look();
      }
    } else if (choice < 64) {
      const to = roll(page.text.length + 1);
      await step(`move to ${to}`, () => page.move(to));
      const there = new Set((page.text.match(wordAt) ?? []).map(bare));
      for (const word of settled.keys()) if (!there.has(word)) settled.delete(word);
    } else if (choice < 69) {
      const words = `${fresh()} ${fresh()}`;
      const gap = page.caret > 0 && /\S/.test(page.text[page.caret - 1]!) ? " " : "";
      trail.push(`paste "${words}"`);
      split();
      settle([words.split(" ")[0]!, words.split(" ")[1]!], "pasted");
      by(`${page.text.slice(0, page.caret)}${gap}${words} ${page.text.slice(page.caret)}`, page.caret + gap.length + words.length + 1, "insertFromPaste");
      await rest(30);
    } else if (choice < 73 && page.fixed.length > 0) {
      const [old, now] = pick(page.fixed) as [string, string];
      const at = page.text.search(new RegExp(`(?<![a-zéôãíú])${now}(?![a-zéôãíú])`));
      if (at < 0) continue;
      await step(`type ${old} again over ${now}`, () => page.move(at + now.length));
      for (let i = 0; i < now.length; i++) {
        by(page.text.slice(0, page.caret - 1) + page.text.slice(page.caret), page.caret - 1, "deleteContentBackward");
        await rest(20);
      }
      for (const key of old) {
        by(page.text.slice(0, page.caret) + key + page.text.slice(page.caret), page.caret + 1, "insertText", key);
        await rest(20);
      }
      settle([old], "typed again");
    } else if (choice < 84 && page.fixed.length > 0) {
      const [old, now] = pick(page.fixed) as [string, string];
      const how = roll(5);
      if (how === 0) await step(`keep ${now}`, () => page.keep(now));
      else if (how === 1) {
        trail.push(`an editor undoes ${now}`);
        const at = page.text.search(new RegExp(`(?<![a-zéôãíú])${now}(?![a-zéôãíú])`));
        const inside = page.caret > at ? page.caret + old.length - now.length : page.caret;
        by(page.text.slice(0, at) + old + page.text.slice(at + now.length), Math.max(0, inside), "insertText");
      } else await step(`undo ${now}`, () => page.undo(now));
      if (gone || page.text === "") continue;
      settle([old], how === 0 ? "kept" : "taken back");
      if (how !== 0 && !page.text.includes(old)) wrong ??= `seed ${seed}: "${old}" did not come back: "${page.text}"`;
    } else if (choice < 90 && page.underlined.length > 0) {
      const [old, other] = pick(page.underlined) as [string, string];
      if (roll(2) === 0) {
        await step(`ignore ${old}`, () => page.ignore(old, other));
        if (!gone && page.underlined.includes(`${old}>${other}`)) wrong ??= `seed ${seed}: "${old}" is still underlined after it was ignored`;
      } else {
        await step(`apply ${old}>${other}`, () => page.apply(old, other));
        if (!gone) settle([other], "chosen");
      }
    } else if (choice < 93) {
      trail.push("leave and come back");
      look();
      page.window.document.querySelector("input")!.focus();
      await page.clock.advance(1500, look);
      page.field.focus();
      [was, caret] = [page.text, page.caret];
    } else if (choice === 93) {
      trail.push("send");
      settled.clear();
      look();
      if (roll(2) === 0) by("", 0, "");
      else [page.field.value, was, caret] = ["", "", 0];
    } else await rest([20, 400, 1200, 5000][roll(4)]!);
  }
  if (!wrong) await rest(9000);
  page.close();
  return wrong;
}

it("keeps to the rules whatever happens", async () => {
  const [first, many] = (process.env.QUINDIM_FUZZ ?? "1,60").split(",").map(Number) as [number, number];
  const broken: string[] = [];
  for (let seed = first; seed < first + many && broken.length < 5; seed++) {
    const wrong = await play(seed, many === 1);
    if (wrong) broken.push(wrong);
  }
  expect(broken).toEqual([]);
}, 3_600_000);
