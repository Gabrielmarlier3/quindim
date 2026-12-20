import { connectionOf, describe, pauseOf, siteEnabled, type Settings, type Theme } from "../shared/settings";
import type { CheckError, CheckResponse, Issue, Message } from "../shared/types";
import { placeCaret, replaceInControl, replaceInEditable, selectionOf } from "./apply";
import { learn } from "./auto";
import { applyEdits, caretAfter, planApply, planUndo, type Edit } from "./edits";
import { isTextControl, resolveField, topHost, unsupportedHosts, watchTouched, type Field } from "./fields";
import { inPlace, Memory, type Fix, type How } from "./memory";
import { finishedChunk, placeQuick } from "./quick";
import type { BadgeState, Mark, Undo } from "./model";
import { Overlay } from "./overlay";
import { dictionaryKey, done, locate, type Located, narrow, openUnit, pickLines, splitSentences, wordOf, worthChecking } from "./paragraphs";
import { clip, clippers, controlRects, editableRects, visibleBox, type Box } from "./rects";
import { EditableModel } from "./text-model";
import { nextBadge } from "./view";

const sentencePause = 250;
const focusPause = 300;
const busyRetry = 500;
const resultsKept = 300;
const listsKept = 20_000;
const maxInflight = 3;
const cleanFor = 1500;
const watchEvery = 250;
const fixPause = 500;
const quickRetry = 100;
const pasteKept = 500;
const landsWithin = 400;
const landStep = 5;

interface FieldState {
  el: Field;
  memory: Memory;
  results: Map<string, Issue[]>;
  again: Set<string>;
  inflight: Map<string, Set<string>>;
  timer: ReturnType<typeof setTimeout> | undefined;
  lastInput: number;
  error: CheckError | null;
  errorSetup: number;
  resetsAt: string | undefined;
  model: EditableModel | null;
  marks: Mark[];
  clipping: Element[];
  badge: BadgeState;
  cleanUntil: number;
  fixMarks: Mark[];
  fixTimer: ReturnType<typeof setTimeout> | undefined;
  asking: boolean;
  askAgain: boolean;
  refused: string;
  caret: number | null;
}

const host = topHost();
const states = new WeakMap<Field, FieldState>();
let settings: Pick<Settings, "enabled" | "disabledSites"> = { enabled: true, disabledSites: [] };
let dictionary = new Set<string>();
let active: FieldState | null = null;
let frame = 0;
let alive = true;
let lastCount = 0;
let requests = 0;
let writing = false;
let own = false;
let pasted = 0;
let composing = false;
let autoFixOn = false;
let basic = false;
let typingPause = pauseOf(undefined);
let setup = 0;
let watcher: ReturnType<typeof setInterval> | undefined;
let drawnAt: DOMRect | null = null;

const overlay = new Overlay({ apply, ignore, ignoreAlways, turnOffSite, openSettings, retry, undoFix, keepFix, ignoreFix }, () => requestRender());
const resizes = new ResizeObserver(() => requestRender());

function on(): boolean {
  return alive && !unsupportedHosts.has(host) && siteEnabled(settings, host);
}

async function send<T>(message: Message): Promise<T | null> {
  try {
    return (await chrome.runtime.sendMessage(message)) as T;
  } catch {
    if (!chrome.runtime?.id) {
      alive = false;
      overlay.clear();
    }
    return null;
  }
}

function stateOf(el: Field): FieldState {
  const known = states.get(el);
  if (known) return known;
  const state: FieldState = {
    el, memory: new Memory(""), results: new Map(), again: new Set(), inflight: new Map(), timer: undefined, lastInput: 0,
    error: null, errorSetup: 0, resetsAt: undefined, model: null, marks: [], clipping: [],
    badge: { kind: "count", count: 0 }, cleanUntil: 0, fixMarks: [], fixTimer: undefined, asking: false, askAgain: false, refused: "", caret: null,
  };
  if (!isTextControl(el)) {
    new MutationObserver(() => {
      state.model = null;
      if (!writing) look(state);
      if (active === state) requestRender();
    }).observe(el, { childList: true, characterData: true, subtree: true });
  }
  states.set(el, state);
  const { text } = textOf(state);
  const moved = active && !active.el.isConnected && text.trim() !== "" && active.memory.text === text;
  state.memory = moved ? active!.memory : new Memory(text);
  return state;
}

// Reads the text of a field and has its memory follow what changed since, unless a change of the extension itself is on its way in.
function look(state: FieldState, how: How = { silent: true }): string {
  const { text } = textOf(state);
  if (writing || text === state.memory.text) return text;
  const brought = how.brought ?? Date.now() - pasted < pasteKept;
  pasted = 0;
  const { fixes, text: before } = state.memory;
  const caret = caretOf(state);
  state.memory.follow(text, { caret, ...how, brought });
  if (caret === null && state.caret !== null) freeWord(state, fixes, state.caret + text.length - before.length);
  state.caret = caret ?? state.caret;
  return text;
}

function textOf(state: FieldState): { text: string; model: EditableModel | null } {
  if (isTextControl(state.el)) return { text: state.el.value, model: null };
  state.model ??= new EditableModel(state.el);
  return { text: state.model.text, model: state.model };
}

function focused(el: Field): boolean {
  return el.matches(":focus") || el.matches(":focus-within");
}

function caretOf(state: FieldState): number | null {
  if (!focused(state.el)) return null;
  if (isTextControl(state.el)) {
    const { selectionStart, selectionEnd } = state.el;
    return selectionStart !== null && selectionStart === selectionEnd ? selectionStart : null;
  }
  const selection = selectionOf(state.el);
  if (!selection || selection.rangeCount === 0 || !selection.isCollapsed || !selection.anchorNode) return null;
  return textOf(state).model?.offset(selection.anchorNode, selection.anchorOffset) ?? null;
}

function schedule(state: FieldState, delay: number): void {
  clearTimeout(state.timer);
  state.timer = setTimeout(() => void runCheck(state), delay);
}

function prune(state: FieldState, present: Set<string>): void {
  if (state.results.size <= resultsKept) return;
  for (const line of state.results.keys()) if (!present.has(line)) state.results.delete(line);
}

async function runCheck(state: FieldState): Promise<void> {
  if (!on() || !state.el.isConnected) return;
  const lines = splitSentences(textOf(state).text);
  const present = new Set(lines.map((l) => l.text));
  for (const [id, sent] of state.inflight) {
    if (![...sent].some((line) => present.has(line))) {
      state.inflight.delete(id);
      void send({ type: "abort", requestId: id });
    }
  }
  if (state.inflight.size >= maxInflight) {
    schedule(state, busyRetry);
    return;
  }
  for (const line of state.again) if (!present.has(line)) state.again.delete(line);
  const known = (line: string) => (state.results.has(line) && !state.again.has(line)) || [...state.inflight.values()].some((sent) => sent.has(line));
  const caret = caretOf(state);
  const waited = Date.now() - state.lastInput;
  const open = waited < typingPause ? openUnit(lines, caret) : null;
  const held = open && worthChecking(open.text) && !known(open.text) ? open : null;
  const picked = pickLines(lines, caret, known, held);
  if (picked.length === 0) {
    if (held) schedule(state, typingPause - waited);
    requestRender();
    return;
  }
  requests += 1;
  const id = `${Date.now().toString(36)}-${requests}-${Math.random().toString(36).slice(2)}`;
  state.inflight.set(id, new Set(picked));
  requestRender();
  if (state.inflight.size < maxInflight && pickLines(lines, null, known, held).length > 0) schedule(state, 0);
  else if (held) schedule(state, typingPause - waited);
  const asked = setup;
  const response = await send<CheckResponse>({ type: "check", requestId: id, paragraphs: picked });
  state.inflight.delete(id);
  if (response?.ok) {
    picked.forEach((line, i) => {
      state.results.set(line, (response.paragraphs[i] ?? []).filter((issue) => !done(issue, line)).map(narrow));
      state.again.delete(line);
    });
    state.error = null;
    prune(state, present);
    schedule(state, 100);
    scheduleFix(state, 0);
  } else if (response && response.error !== "aborted" && asked === setup) {
    state.error = response.error;
    state.errorSetup = asked;
    state.resetsAt = response.resetsAt;
  }
  requestRender();
}

function requestRender(): void {
  if (frame === 0) {
    frame = requestAnimationFrame(() => {
      frame = 0;
      render();
    });
  }
}

function report(count: number): void {
  if (count === lastCount) return;
  lastCount = count;
  void send({ type: "count", count });
}

function stopWatching(): void {
  clearInterval(watcher);
  watcher = undefined;
  drawnAt = null;
}

// Redraws when the field moves or gets another text without any event saying so, as when the site rearranges itself or sends the message.
function watch(el: Field): void {
  drawnAt = el.getBoundingClientRect();
  watcher ??= setInterval(() => {
    const state = active;
    if (!state || !drawnAt || document.hidden) return;
    const now = state.el.getBoundingClientRect();
    const was = drawnAt;
    const moved = Math.abs(now.left - was.left) > 0.5 || Math.abs(now.top - was.top) > 0.5 || Math.abs(now.width - was.width) > 0.5 || Math.abs(now.height - was.height) > 0.5;
    if (moved || (isTextControl(state.el) && state.el.value !== state.memory.text)) requestRender();
  }, watchEvery);
}

// The issues of a text still worth showing.
function shown(state: FieldState, text: string): Located[] {
  return locate(splitSentences(text), state.results, dictionary).filter((issue) => state.memory.shows(issue));
}

// The mark of a word fixed on its own: what it reads now is the original, and the old word the suggestion.
function markOf({ id, at, original, suggestion, reason }: Fix): Located {
  const until = at + suggestion.length;
  return { start: at, end: until, original: suggestion, suggestion: original, kind: "spelling", reason, line: "", at, until, key: String(id) };
}

function render(): void {
  const state = active;
  if (!on() || !state || !state.el.isConnected) {
    overlay.clear();
    stopWatching();
    report(0);
    return;
  }
  const text = look(state);
  const { model } = textOf(state);
  const lines = splitSentences(text);
  const located = writing ? [] : shown(state, text);
  const fixes = writing ? [] : state.memory.fixes.map(markOf);
  const field = visibleBox(state.el, state.clipping);
  const spans = [...located, ...fixes];
  const measured = isTextControl(state.el) ? controlRects(state.el, spans, overlay.scratch) : model ? editableRects(model, spans) : [];
  const marks = spans.map((issue, i) => ({
    issue,
    boxes: (measured[i] ?? []).map((b) => (field ? clip(b, field) : null)).filter((b): b is Box => b !== null),
  }));
  state.marks = marks.slice(0, located.length);
  state.fixMarks = marks.slice(located.length);
  const worth = new Set(lines.map((l) => l.text).filter(worthChecking));
  const checked = [...worth].filter((line) => state.results.has(line)).length;
  const error = state.error && state.errorSetup === setup ? { error: state.error, message: describe({ error: state.error, resetsAt: state.resetsAt }) } : null;
  let badge = nextBadge(state.badge, located.length, state.inflight.size, error, checked, worth.size, basic);
  if (badge.kind === "clean" && state.badge.kind !== "clean") {
    state.cleanUntil = Date.now() + cleanFor;
    setTimeout(requestRender, cleanFor + 50);
  } else if (badge.kind === "clean" && Date.now() >= state.cleanUntil) {
    badge = { kind: "count", count: 0 };
  }
  state.badge = badge;
  overlay.draw({
    marks: state.marks,
    fixes: state.fixMarks,
    field,
    badge,
    progress: { checked, total: worth.size, checking: state.inflight.size > 0 || (checked < worth.size && !error) },
    basic,
    error,
  });
  if (located.length > 0 || fixes.length > 0 || badge.kind !== "count" || overlay.listOpen) watch(state.el);
  else stopWatching();
  report(located.length);
}

function updateCard(): void {
  const state = active;
  if (!state || !on() || writing) return;
  const caret = caretOf(state);
  const inside = (m: Mark) => caret !== null && m.boxes.length > 0 && caret >= m.issue.at && caret <= m.issue.until;
  const fix = state.marks.some(inside) ? undefined : state.fixMarks.find(inside);
  if (fix) {
    overlay.showFixCard(fix);
    return;
  }
  const hit = state.marks.find(inside);
  if (!hit) {
    if (overlay.cardOpen !== null) {
      overlay.hideCard();
      requestRender();
    }
    return;
  }
  if (overlay.cardOpen !== hit.issue.key) overlay.showCard(hit);
}

// Waits for what a change set off to run, at a priority the browser does not put off while the person types, as it does with timers.
function settled(ms = 0): Promise<void> {
  return new Promise((resolve) => {
    if (typeof scheduler === "undefined") setTimeout(resolve, ms);
    else void scheduler.postTask(() => resolve(), { priority: "user-blocking", delay: ms });
  });
}

// Puts one edit into the field and says whether it stayed there; a rich editor may take a moment to show it, or turn it down.
async function put(state: FieldState, edit: Edit): Promise<boolean> {
  const before = textOf(state).text;
  if (before.slice(edit.at, edit.until) !== edit.was) return false;
  const landed = () => {
    state.model = null;
    const { text } = textOf(state);
    return text !== before && text.startsWith(edit.text, edit.at);
  };
  own = true;
  try {
    if (isTextControl(state.el)) return replaceInControl(state.el, edit.at, edit.until, edit.text) && landed();
    replaceInEditable(new EditableModel(state.el), edit.at, edit.until, edit.text);
  } finally {
    own = false;
  }
  for (const since = Date.now(); !landed(); await settled(landStep)) if (Date.now() - since > landsWithin) return false;
  return true;
}

// Writes edits into the field, from its end to its start, leaving the caret and the scroll where the person had them; tells each one that went in.
async function write(state: FieldState, edits: Edit[], note: (edit: Edit) => void): Promise<boolean> {
  const caret = caretOf(state);
  const selection = isTextControl(state.el) ? null : selectionOf(state.el);
  const emptyLine = selection?.anchorNode instanceof Element ? { node: selection.anchorNode, offset: selection.anchorOffset } : null;
  const { scrollTop, scrollLeft } = state.el;
  const page = { x: scrollX, y: scrollY };
  const asked = state.lastInput;
  const done: Edit[] = [];
  const comeBack = () => {
    if (caret === null || textOf(state).text !== state.memory.text) return;
    if (selection && emptyLine && state.el.contains(emptyLine.node) && emptyLine.offset <= emptyLine.node.childNodes.length) {
      if (selection.anchorNode !== emptyLine.node || selection.anchorOffset !== emptyLine.offset) selection.collapse(emptyLine.node, emptyLine.offset);
      return;
    }
    if (caretOf(state) !== caretAfter(caret, done)) placeCaret(state.el, caretAfter(caret, done));
  };
  writing = true;
  try {
    for (const edit of edits) {
      if (!(await put(state, edit))) {
        comeBack();
        break;
      }
      const learned = learn(state.results, state.memory.text, [edit]);
      if (basic) for (const line of learned) state.again.add(line);
      note(edit);
      done.push(edit);
      comeBack();
    }
    if (!isTextControl(state.el) && done.length > 0) {
      await settled();
      state.model = null;
      comeBack();
    }
  } finally {
    writing = false;
    state.model = null;
  }
  state.el.scrollTop = scrollTop;
  state.el.scrollLeft = scrollLeft;
  if (scrollX !== page.x || scrollY !== page.y) scrollTo(page.x, page.y);
  look(state, {});
  requestRender();
  if (state.again.size > 0) schedule(state, sentencePause);
  if (autoFixOn && state.lastInput > asked) void quickFix(state);
  return done.length === edits.length;
}

async function apply(issues: Located[]): Promise<Undo | null> {
  const state = active;
  if (!state || writing) return null;
  const text = look(state);
  const { edits } = planApply(issues.filter((issue) => inPlace(text, issue)));
  const chose = (edit: Edit) => state.memory.chose(edit.at, edit.until, edit.text);
  if (edits.length === 0 || !(await write(state, edits, chose))) return null;
  const expected = applyEdits(text, edits);
  return () => {
    if (active === state && !writing && look(state) === expected) void write(state, planUndo(edits), chose);
  };
}

function scheduleFix(state: FieldState, delay: number): void {
  if (!autoFixOn) return;
  clearTimeout(state.fixTimer);
  state.fixTimer = setTimeout(() => void autoFix(state), delay);
}

// Writes the fixes that may be made without asking, but not again those the field turned down.
async function fixAlone(state: FieldState, issues: Located[]): Promise<boolean> {
  const caret = caretOf(state);
  const { edits, applied } = planApply(issues.filter((issue) => state.memory.mayFix(issue, caret)));
  if (caret === null || edits.length === 0) return false;
  const asked = JSON.stringify([state.memory.text, edits]);
  if (asked === state.refused) return false;
  const written = await write(state, edits, (edit) => {
    const issue = applied[edits.indexOf(edit)]!;
    state.memory.fixed(issue, issue.reason);
  });
  state.refused = written ? "" : asked;
  return written;
}

// Makes the spelling fixes known for the field being typed in, once the person pauses.
async function autoFix(state: FieldState): Promise<void> {
  if (!autoFixOn || !on() || active !== state || !state.el.isConnected) return;
  const waited = Date.now() - state.lastInput;
  if (writing || composing || waited < fixPause) {
    scheduleFix(state, Math.max(quickRetry, fixPause - waited));
    return;
  }
  await fixAlone(state, shown(state, look(state)));
}

// Looks up the words just finished and fixes the sure ones at once, without waiting for the check of the sentence.
async function quickFix(state: FieldState): Promise<void> {
  state.askAgain = true;
  if (state.asking) return;
  state.asking = true;
  try {
    while (state.askAgain) {
      state.askAgain = false;
      const caret = caretOf(state);
      const chunk = caret === null ? null : finishedChunk(look(state), caret);
      if (!chunk) return;
      const response = await send<CheckResponse>({ type: "words", paragraph: chunk.text });
      if (response?.ok) await putIn(state, chunk, response.paragraphs[0] ?? []);
    }
  } finally {
    state.asking = false;
  }
}

async function putIn(state: FieldState, chunk: { from: number; text: string }, issues: Issue[]): Promise<void> {
  if (!autoFixOn || !on() || active !== state || !state.el.isConnected || issues.length === 0) return;
  if (writing || composing) {
    setTimeout(() => void quickFix(state), quickRetry);
    return;
  }
  const text = look(state);
  if (!text.startsWith(chunk.text, chunk.from)) return;
  if (await fixAlone(state, placeQuick(chunk.from, issues, splitSentences(text), state.results, dictionary))) schedule(state, sentencePause);
}

function fixOf(state: FieldState | null, mark: Located): Fix | undefined {
  if (state) look(state);
  return state?.memory.fixes.find((fix) => String(fix.id) === mark.key);
}

function sentenceAt(text: string, at: number): string {
  return splitSentences(text).find((unit) => at >= unit.start && at <= unit.start + unit.text.length)?.text ?? "";
}

// Puts back the word an automatic fix replaced, which is then left alone in this text, and has the AI forget the sentence.
async function undoFix(mark: Located): Promise<void> {
  const state = active;
  const fix = fixOf(state, mark);
  if (!state || !fix || writing) return;
  const edit: Edit = { at: fix.at, until: fix.at + fix.suggestion.length, text: fix.original, was: fix.suggestion };
  if (!(await write(state, [edit], () => state.memory.undo(fix)))) return;
  void send({ type: "forget", paragraph: sentenceAt(state.memory.text, fix.at), original: fix.original });
  schedule(state, sentencePause);
}

function keepFix(mark: Located): void {
  const fix = fixOf(active, mark);
  if (fix) active!.memory.keep(fix);
  requestRender();
}

// Takes a fix back for good: the word joins those the person always ignores.
async function ignoreFix(mark: Located): Promise<void> {
  await undoFix(mark);
  const word = wordOf({ kind: "spelling", original: mark.suggestion });
  if (word) await addWord(word);
}

function ignore(issues: Located[]): Undo {
  const state = active;
  for (const issue of issues) {
    state?.memory.ignore(issue);
    void send({ type: "forget", paragraph: issue.line, original: issue.original });
  }
  requestRender();
  return () => {
    for (const issue of issues) state?.memory.heed(issue);
    requestRender();
  };
}

async function addWord(word: string): Promise<boolean> {
  const known = ((await chrome.storage.local.get("dictionary")).dictionary as string[] | undefined) ?? [];
  if (known.some((w) => dictionaryKey(w) === dictionaryKey(word))) return false;
  await chrome.storage.local.set({ dictionary: [...known, word] });
  return true;
}

async function ignoreAlways(issue: Located): Promise<Undo | null> {
  const word = wordOf(issue);
  if (!word) return null;
  void send({ type: "forget", paragraph: issue.line, original: issue.original });
  if (!(await addWord(word))) return null;
  return () => {
    void chrome.storage.local.get("dictionary").then(async (stored) => {
      const words = (stored.dictionary as string[] | undefined) ?? [];
      await chrome.storage.local.set({ dictionary: words.filter((w) => w !== word) });
    });
  };
}

function turnOffSite(): void {
  void chrome.storage.local.get("disabledSites").then(async (stored) => {
    const sites = (stored.disabledSites as string[] | undefined) ?? [];
    if (!sites.includes(host)) await chrome.storage.local.set({ disabledSites: [...sites, host] });
  });
}

function openSettings(): void {
  void send({ type: "open-settings" });
}

function retry(): void {
  const state = active;
  if (!state) return;
  state.error = null;
  state.resetsAt = undefined;
  schedule(state, 0);
  requestRender();
}

function activate(field: Field): void {
  if (active?.el === field) return;
  overlay.hideCard();
  overlay.closeList();
  if (active) resizes.unobserve(active.el);
  active = stateOf(field);
  active.clipping = clippers(field);
  resizes.observe(field);
  schedule(active, focusPause);
  scheduleFix(active, fixPause);
  warm();
}

// Has a field first seen while being typed in count what was just typed as the person's.
function forgetTyped(state: FieldState, typed: string): void {
  const { text } = textOf(state);
  const caret = caretOf(state);
  if (caret === null || typed === "" || !text.slice(0, caret).endsWith(typed)) return;
  state.memory = new Memory(text.slice(0, caret - typed.length) + text.slice(caret));
}

// Has the word lists read before the first word is finished, for the browser drops them after a while unused.
function warm(): void {
  if (autoFixOn || basic) void send({ type: "warm" });
}

document.addEventListener(
  "focusin",
  (event) => {
    if (!on()) return;
    const field = resolveField(event.composedPath()[0] ?? null);
    if (field) activate(field);
    requestRender();
  },
  true,
);

document.addEventListener(
  "focusout",
  () => {
    if (overlay.cardOpen !== null) {
      overlay.hideCard();
      requestRender();
    }
  },
  true,
);

document.addEventListener(
  "input",
  (event) => {
    if (!on()) return;
    if (!active || !event.composedPath().includes(active.el)) {
      const field = resolveField(event.composedPath()[0] ?? null);
      if (!field) return;
      const met = states.has(field);
      activate(field);
      if (!met) forgetTyped(active!, (event as InputEvent).data ?? "");
    }
    const state = active;
    if (!state) return;
    state.model = null;
    if (Date.now() - state.lastInput > listsKept) warm();
    if (!own) state.lastInput = Date.now();
    const inputType = (event as InputEvent).inputType ?? "";
    const typed = inputType === "insertText" ? (event as InputEvent).data ?? "" : "";
    composing = (event as InputEvent).isComposing === true;
    if (typed !== "" && !writing) lookBefore(state, typed);
    const brought = inputType === "insertFromPaste" || inputType === "insertFromDrop" || (typed.length !== 1 && Date.now() - pasted < pasteKept);
    look(state, { brought, erased: inputType.startsWith("delete"), silent: inputType === "" || inputType.startsWith("history") });
    schedule(state, sentencePause);
    scheduleFix(state, fixPause);
    if (autoFixOn && !own && !writing && !composing) void quickFix(state);
    if (!own) {
      overlay.hideCard();
      overlay.typed();
    }
    requestRender();
  },
  true,
);

// Follows what the site changed in the field without saying so, before the letters just typed.
function lookBefore(state: FieldState, typed: string): void {
  const { text } = textOf(state);
  const caret = caretOf(state);
  if (text === state.memory.text || caret === null || !text.slice(0, caret).endsWith(typed)) return;
  const before = text.slice(0, caret - typed.length) + text.slice(caret);
  if (before !== state.memory.text) state.memory.follow(before, { silent: true, caret: caret - typed.length });
}

// Puts the caret back where it was after an undo took a fix back, since the undo of a browser or an editor leaves the word selected and the next letter would replace it.
function freeWord(state: FieldState, fixes: Fix[], caret: number): void {
  const kept = new Set(state.memory.fixes.map((fix) => fix.id));
  const words = fixes.filter((fix) => !kept.has(fix.id)).map((fix) => fix.original);
  const selected = () => (isTextControl(state.el) ? state.el.value.slice(state.el.selectionStart ?? 0, state.el.selectionEnd ?? 0) : selectionOf(state.el)?.toString() ?? "");
  const free = () => {
    state.model = null;
    if (active === state && !writing && words.includes(selected())) placeCaret(state.el, Math.min(Math.max(caret, 0), textOf(state).text.length));
  };
  if (words.length === 0) return;
  free();
  void settled().then(free);
}

function caretMoved(): void {
  if (active && !writing && textOf(active).text === active.memory.text) active.caret = caretOf(active) ?? active.caret;
  updateCard();
  if (active && !writing) scheduleFix(active, fixPause);
}

for (const type of ["click", "keyup"] as const) {
  document.addEventListener(type, (event) => {
    if (!event.composedPath().includes(overlay.element)) caretMoved();
  }, true);
}
document.addEventListener("selectionchange", caretMoved);
for (const type of ["pointerdown", "keydown"] as const) document.addEventListener(type, (event) => watchTouched(event.composedPath()), { capture: true, passive: true });
for (const type of ["paste", "drop"] as const) document.addEventListener(type, () => (pasted = Date.now()), true);
document.addEventListener("compositionstart", () => (composing = true), true);
document.addEventListener(
  "compositionend",
  () => {
    composing = false;
    if (active) scheduleFix(active, fixPause);
  },
  true,
);
document.addEventListener(
  "mousemove",
  (event) => {
    const state = active;
    if (!state || (state.fixMarks.length === 0 && !overlay.hoveringFix)) return;
    if (event.composedPath().includes(overlay.element)) {
      overlay.hoverFix(undefined);
      return;
    }
    const { clientX: x, clientY: y } = event;
    const hit = state.fixMarks.find((m) => m.boxes.some((b) => x >= b.left && x <= b.right && y >= b.top && y <= b.bottom + 2));
    overlay.hoverFix(hit ?? null);
  },
  { capture: true, passive: true },
);
addEventListener(
  "keydown",
  (event) => {
    if (overlay.key(event)) {
      event.preventDefault();
      event.stopImmediatePropagation();
      requestRender();
      return;
    }
    if (event.key === "Escape" && overlay.cardOpen !== null) {
      overlay.hideCard();
      requestRender();
    }
  },
  true,
);
document.addEventListener(
  "mousedown",
  (event) => {
    if (overlay.listOpen && !event.composedPath().includes(overlay.element)) overlay.closeList();
  },
  true,
);
addEventListener("scroll", () => requestRender(), { capture: true, passive: true });
addEventListener("resize", () => requestRender(), { passive: true });
visualViewport?.addEventListener("resize", () => requestRender(), { passive: true });
visualViewport?.addEventListener("scroll", () => requestRender(), { passive: true });

function followDensity(): void {
  matchMedia(`(resolution: ${devicePixelRatio}dppx)`).addEventListener("change", () => {
    requestRender();
    followDensity();
  }, { once: true });
}
followDensity();

// Opens the list of the field being typed in, for the keyboard shortcut; only the frame that has the focus answers.
function openListHere(): void {
  if (!on() || !document.hasFocus()) return;
  const field = active && focused(active.el) ? active.el : resolveField(document.activeElement);
  if (!field) return;
  activate(field);
  overlay.openList();
  requestRender();
}

chrome.runtime.onMessage.addListener((message: Message, _sender, reply) => {
  if (message.type === "ping") reply({ on: on() });
  if (message.type === "open-list") openListHere();
  return false;
});

void send<string>({ type: "shortcut" }).then((keys) => {
  if (keys) overlay.shortcut = keys;
});

function learnWords(words: string[] | undefined): void {
  dictionary = new Set((words ?? []).map(dictionaryKey));
}

async function learnConnection(): Promise<void> {
  const stored = (await chrome.storage.local.get(["connection", "serverUrl"])) as Partial<Settings>;
  basic = connectionOf({ connection: stored.connection ?? "", serverUrl: stored.serverUrl ?? "" }) === "none";
}

// Forgets the errors of the connection that was replaced, and what it answered when an AI came or went, and checks the field being typed in again through the new one.
async function setupChanged(): Promise<void> {
  const before = basic;
  await learnConnection();
  setup += 1;
  const state = active;
  if (state) {
    if (before !== basic) state.results.clear();
    for (const id of state.inflight.keys()) void send({ type: "abort", requestId: id });
    state.inflight.clear();
    state.error = null;
    if (on()) schedule(state, 0);
  }
  requestRender();
}

chrome.storage.onChanged.addListener((changes, area) => {
  if (area !== "local") return;
  if (changes.connection || changes.serverUrl || changes.accessKey) void setupChanged();
  if (changes.typingPause) typingPause = pauseOf(changes.typingPause.newValue);
  if (changes.theme) overlay.theme = (changes.theme.newValue as Theme | undefined) ?? "auto";
  if (changes.autoFix) {
    autoFixOn = changes.autoFix.newValue === true;
    if (active) scheduleFix(active, 0);
  }
  if (changes.dictionary) {
    learnWords(changes.dictionary.newValue as string[] | undefined);
    requestRender();
  }
  if (!changes.enabled && !changes.disabledSites) return;
  settings = {
    enabled: changes.enabled ? (changes.enabled.newValue as boolean | undefined) ?? true : settings.enabled,
    disabledSites: changes.disabledSites ? (changes.disabledSites.newValue as string[] | undefined) ?? [] : settings.disabledSites,
  };
  if (on() && active) schedule(active, focusPause);
  requestRender();
});

void learnConnection().then(() => chrome.storage.local.get(["enabled", "disabledSites", "dictionary", "typingPause", "autoFix", "theme"])).then((stored) => {
  typingPause = pauseOf(stored.typingPause);
  autoFixOn = stored.autoFix === true;
  overlay.theme = (stored.theme as Theme | undefined) ?? "auto";
  settings = { enabled: (stored.enabled as boolean | undefined) ?? true, disabledSites: (stored.disabledSites as string[] | undefined) ?? [] };
  learnWords(stored.dictionary as string[] | undefined);
  const field = on() ? resolveField(document.activeElement) : null;
  if (field) activate(field);
  requestRender();
});
