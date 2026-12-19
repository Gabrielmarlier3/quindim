import { loadSettings } from "./settings";

const latestRelease = "https://api.github.com/repos/Gabrielmarlier3/quindim/releases/latest";
const every = 12 * 60 * 60 * 1000;
const afterFailure = 60 * 60 * 1000;
const patience = 15_000;
const wakingUp = 400;
const tagName = /^v(\d{1,5}\.\d{1,5}\.\d{1,5})$/;

// What the search for a new version keeps: the latest one known, when to look again, the one the person was already told of, and the one in use when the person asked for a reload.
export const kept = ["updateLatest", "updateNext", "updateSeen", "updateFrom"] as const;

interface Kept {
  updateLatest?: string;
  updateNext?: number;
  updateSeen?: string;
  updateFrom?: string;
}

const read = (): Promise<Kept> => chrome.storage.local.get([...kept]);

export const running = (): string => chrome.runtime.getManifest().version;

// Whether version a came after version b.
export function newer(a: string, b: string): boolean {
  const [left, right] = [a, b].map((version) => version.split(".").map(Number)) as [number[], number[]];
  const at = left.findIndex((part, i) => part !== (right[i] ?? 0));
  return at >= 0 && left[at]! > (right[at] ?? 0);
}

// Whether the browser runs this from a folder of the person, which it never updates by itself.
export async function fromFolder(): Promise<boolean> {
  return (await chrome.management.getSelf()).installType === "development";
}

// The version there is to update to, or null.
export async function available(): Promise<string | null> {
  const { updateLatest } = await read();
  if (!updateLatest || !newer(updateLatest, running()) || !(await loadSettings()).updates) return null;
  return (await fromFolder()) ? updateLatest : null;
}

// Whether there is a version the person was not told of yet.
export async function unseen(): Promise<boolean> {
  const version = await available();
  return version !== null && version !== (await read()).updateSeen;
}

export async function noteSeen(version: string): Promise<void> {
  await chrome.storage.local.set({ updateSeen: version });
}

let quietUntil = 0;

// Asks GitHub for the latest version, twice a day at most, and only for who installed from a folder and wants to know.
export async function lookForUpdate(): Promise<void> {
  const now = Date.now();
  if (now < quietUntil && quietUntil - now <= every) return;
  quietUntil = now + afterFailure;
  const { updateNext = 0 } = await read();
  if (now < updateNext && updateNext - now <= every) {
    quietUntil = updateNext;
    return;
  }
  if (!(await loadSettings()).updates || !(await fromFolder())) return;
  await chrome.storage.local.set({ updateNext: quietUntil });
  const reply = await fetch(latestRelease, { cache: "no-store", credentials: "omit", signal: AbortSignal.timeout(patience) });
  const { tag_name: tag } = (reply.ok ? await reply.json() : {}) as { tag_name?: unknown };
  const version = typeof tag === "string" ? tagName.exec(tag)?.[1] : undefined;
  if (!version) return;
  quietUntil = now + every;
  await chrome.storage.local.set({ updateLatest: version, updateNext: quietUntil });
}

// Loads the extension again from its folder, remembering the version it had. Writing that down wakes the old service worker: the mark of the session, which the reload erases, has it leave the note alone, and the pause lets it finish starting, or the reload may leave it dead.
export async function reloadFromFolder(): Promise<void> {
  await chrome.storage.session.set({ reloading: true });
  await chrome.storage.local.set({ updateFrom: running() });
  await new Promise((resolve) => setTimeout(resolve, wakingUp));
  chrome.runtime.reload();
}

// Tells how the reload the person asked for went, once, or null when none was asked for.
export async function reloaded(): Promise<"updated" | "same" | null> {
  const { updateFrom } = await read();
  if (!updateFrom || (await chrome.storage.session.get("reloading")).reloading) return null;
  await chrome.storage.local.remove("updateFrom");
  return updateFrom === running() ? "same" : "updated";
}
