import type { Issue } from "./shared/types";
import { t } from "./shared/i18n";
import { doubts } from "./words/doubts";
import { readLists, readNever, writesNever, type Lists } from "./words/lists";
import { sure } from "./words/sure";

const nobody: ReadonlySet<string> = new Set();

// Loads something once, and again after a failure.
function once<T>(load: () => Promise<T>): () => Promise<T> {
  let loading: Promise<T> | null = null;
  return () => {
    loading ??= load().catch((error: unknown) => {
      loading = null;
      throw error;
    });
    return loading;
  };
}

const read = (path: string) => fetch(chrome.runtime.getURL(`lists/${path}`));
const never = once(async () => readNever(await (await read("data/never.txt")).text()));

// The word lists that come with the extension, in memory until the browser puts the service worker to sleep.
export const lists: () => Promise<Lists> = once(async () => readLists(async (path) => (await read(path)).arrayBuffer(), await never()));

function fixesOf(known: Lists, text: string, locale: string): Issue[] {
  return sure(known, text, locale, nobody).map(({ typo, ...fix }) => ({ ...fix, kind: "spelling", reason: t(typo ? "reason_typo" : "reason_word") }));
}

// Fixes, on this computer, the words of a text that were all but surely meant to be another.
export async function fixWords(text: string, locale: string): Promise<Issue[]> {
  return fixesOf(await lists(), text, locale);
}

// Checks paragraphs on this computer, for who has no AI: the sure fixes, and the words in no list, for the person to choose what they were meant to be.
export async function checkWords(paragraphs: string[], locale: string): Promise<Issue[][]> {
  const known = await lists();
  return paragraphs.map((text) => {
    const unsure = doubts(known, text, locale, nobody).map(({ options, ...doubt }): Issue => ({ ...doubt, suggestion: options[0]!, options, ask: true, kind: "spelling", reason: t("reason_doubt") }));
    return [...fixesOf(known, text, locale), ...unsure].sort((a, b) => a.start - b.start);
  });
}

// Marks the suggestions that would write a word only the person may write, so that nothing applies them without asking.
export async function guard(paragraphs: Issue[][]): Promise<Issue[][]> {
  const forbidden = await never();
  return paragraphs.map((issues) => issues.map((issue) => (writesNever(forbidden, issue.original, issue.suggestion) ? { ...issue, ask: true } : issue)));
}
