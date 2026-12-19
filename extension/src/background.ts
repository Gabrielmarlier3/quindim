import { Checks } from "./cache";
import { checkWords, fixWords, guard, lists } from "./local";
import { nativeRequest, type NativeReply } from "./native";
import { postCheck, postForget } from "./shared/api";
import { chosen } from "./shared/helper";
import { connectionOf, loadSettings, saveSettings } from "./shared/settings";
import type { CheckError, CheckResponse, Message, Status } from "./shared/types";
import { kept, lookForUpdate, reloaded, unseen } from "./shared/update";

const checks = new Checks(chrome.storage.session);
const controllers = new Map<string, AbortController>();
const counts = new Map<number, Map<number, number>>();
const countColor = "#e5484d";
const noticeColor = "#0b63c4";

async function report(response: CheckResponse): Promise<CheckResponse> {
  if (!response.ok && response.error === "aborted") return response;
  const status: Status = response.ok
    ? { error: null, at: Date.now() }
    : { error: response.error, at: Date.now(), ...(response.resetsAt ? { resetsAt: response.resetsAt } : {}) };
  await chrome.storage.session.set({ status });
  return response;
}

// The language the reasons are written in: Portuguese for a Portuguese browser, English otherwise.
function reasonLocale(): string {
  return chrome.i18n.getUILanguage().toLowerCase().startsWith("pt") ? "pt-BR" : "en";
}

function fromNative(reply: NativeReply): CheckResponse {
  if (reply.ok && reply.paragraphs) return { ok: true, paragraphs: reply.paragraphs.map((p) => p.issues ?? []) };
  const error = reply.error === "not_configured" ? "helper_unconfigured" : reply.error ?? "check_failed";
  return reply.resets_at ? { ok: false, error, resetsAt: reply.resets_at } : { ok: false, error };
}

// Turns a failed local check into a precise reason when the helper says the backend picked is not signed in to a subscription.
async function explainLocalFailure(response: CheckResponse, wanted: string): Promise<CheckResponse> {
  if (response.ok || response.error !== "check_failed") return response;
  const reply = await nativeRequest({ type: "status" });
  const state = chosen(reply.status?.backends ?? [], wanted);
  const login = reply.status?.login;
  let error: CheckError = "check_failed";
  if (state?.problem === "signed_out") error = "not_logged_in";
  else if (state?.problem === "api_key") error = "no_subscription";
  else if (!state && login && !login.loggedIn) error = "not_logged_in";
  else if (!state && login && login.authMethod !== "claude.ai") error = "no_subscription";
  return { ok: false, error };
}

// The part of a cache key that keeps the answers of each local backend apart; a server has a single one.
async function cacheScope(): Promise<string> {
  const settings = await loadSettings();
  return connectionOf(settings) === "local" && settings.backend ? `${settings.backend}\u0000` : "";
}

async function sendCheck(paragraphs: string[], locale: string, signal: AbortSignal): Promise<CheckResponse> {
  const settings = await loadSettings();
  if (connectionOf(settings) === "server") {
    if (!settings.serverUrl || !settings.accessKey) return { ok: false, error: "not_configured" };
    return postCheck(settings.serverUrl, settings.accessKey, paragraphs, locale, signal);
  }
  const backend = settings.backend || undefined;
  return explainLocalFailure(fromNative(await nativeRequest({ type: "check", paragraphs, locale, backend }, signal)), settings.backend);
}

async function check(requestId: string, paragraphs: string[]): Promise<CheckResponse> {
  const locale = reasonLocale();
  if (connectionOf(await loadSettings()) === "none") return { ok: true, paragraphs: await checkWords(paragraphs, locale) };
  const scope = await cacheScope();
  const key = (paragraph: string) => `${scope}${locale}\u0000${paragraph}`;
  await checks.ready();
  const missing = [...new Set(paragraphs.filter((p) => !checks.has(key(p))))];
  if (missing.length > 0) {
    const controller = new AbortController();
    controllers.set(requestId, controller);
    try {
      const response = await sendCheck(missing, locale, controller.signal);
      if (!response.ok) return report(response);
      missing.forEach((paragraph, i) => checks.set(key(paragraph), response.paragraphs[i] ?? []));
    } finally {
      controllers.delete(requestId);
    }
  }
  return report({ ok: true, paragraphs: await guard(paragraphs.map((p) => checks.get(key(p)) ?? [])) });
}

// Forgets a paragraph whose fix the person turned down, here and where it was checked, so the next check asks claude again.
async function forget(paragraph: string, original: string): Promise<void> {
  if (connectionOf(await loadSettings()) === "none") return;
  const locale = reasonLocale();
  await checks.ready();
  checks.delete(`${await cacheScope()}${locale}\u0000${paragraph}`);
  const settings = await loadSettings();
  if (connectionOf(settings) === "server") {
    if (settings.serverUrl && settings.accessKey) await postForget(settings.serverUrl, settings.accessKey, paragraph, locale, original);
    return;
  }
  await nativeRequest({ type: "forget", paragraphs: [paragraph], locale, original, backend: settings.backend || undefined });
}

async function showCount(tabId: number, frameId: number, count: number): Promise<void> {
  const frames = counts.get(tabId) ?? new Map<number, number>();
  frames.set(frameId, count);
  counts.set(tabId, frames);
  const total = [...frames.values()].reduce((sum, n) => sum + n, 0);
  await chrome.action.setBadgeBackgroundColor({ tabId, color: total > 0 ? countColor : noticeColor });
  await chrome.action.setBadgeText(total > 0 ? { tabId, text: String(total) } : { tabId });
}

// Puts an arrow on the button, on the tabs with no count, while there is a new version the person has not seen.
async function showNotice(): Promise<void> {
  await chrome.action.setBadgeBackgroundColor({ color: noticeColor });
  await chrome.action.setBadgeText({ text: (await unseen()) ? "↑" : "" });
}

// Looks for a new version when it is time to; without an answer, it tries again later and says nothing.
function look(): void {
  void lookForUpdate().catch(() => undefined);
}

// The keys that open the list, as the browser shows them, or "" when the person removed the shortcut.
async function shortcut(): Promise<string> {
  const commands = await chrome.commands.getAll();
  return commands.find((c) => c.name === "open-list")?.shortcut ?? "";
}

// Whether this comes from a version that used the helper without asking: only there was its permission given from the start.
const cameWithHelper = () => chrome.permissions.contains({ permissions: ["nativeMessaging"] });

// Greets who just installed the extension, with the fixes on.
chrome.runtime.onInstalled.addListener(({ reason }) => {
  if (reason !== "install") return;
  void Promise.all([chrome.storage.local.get(), cameWithHelper()]).then(async ([stored, helper]) => {
    if (Object.keys(stored).some((key) => !(kept as readonly string[]).includes(key)) || helper) return;
    await saveSettings({ autoFix: true, connection: "none" });
    await chrome.tabs.create({ url: "welcome.html" });
  });
});

// Drops the list an older version kept of the fixes turned down.
void chrome.storage.local.remove("declined");

// Goes on with the helper for who already used it.
void loadSettings().then(async ({ connection, serverUrl }) => {
  if (!connection && !serverUrl && (await cameWithHelper())) await saveSettings({ connection: "local" });
});

// Says how the update went to who asked for the reload.
void reloaded().then((how) => {
  if (how) void chrome.tabs.create({ url: `options.html#${how}` });
});

chrome.storage.onChanged.addListener((changes, area) => {
  if (area === "local" && (changes.updateLatest || changes.updateSeen || changes.updates)) void showNotice();
});
void showNotice();
look();

chrome.commands.onCommand.addListener((command, tab) => {
  if (command === "open-list" && tab?.id !== undefined) void chrome.tabs.sendMessage(tab.id, { type: "open-list" }).catch(() => undefined);
});

chrome.tabs.onRemoved.addListener((tabId) => counts.delete(tabId));
chrome.tabs.onUpdated.addListener((tabId, change) => {
  if (change.status === "loading") counts.delete(tabId);
});

chrome.runtime.onMessage.addListener((message: Message, sender, sendResponse) => {
  if (message.type === "check") {
    void check(message.requestId, message.paragraphs).then(sendResponse, () => sendResponse({ ok: false, error: "check_failed" }));
    return true;
  }
  if (message.type === "words") {
    void fixWords(message.paragraph, reasonLocale()).then((issues) => sendResponse({ ok: true, paragraphs: [issues] }), () => sendResponse({ ok: false, error: "check_failed" }));
    return true;
  }
  if (message.type === "warm") {
    void lists().catch(() => undefined);
  }
  if (message.type === "abort") {
    controllers.get(message.requestId)?.abort();
  }
  if (message.type === "forget") {
    void forget(message.paragraph, message.original).catch(() => undefined);
  }
  if (message.type === "helper-status") {
    void nativeRequest({ type: "status" }).then(sendResponse);
    return true;
  }
  if (message.type === "shortcut") {
    look();
    void shortcut().then(sendResponse, () => sendResponse(""));
    return true;
  }
  if (message.type === "open-settings") {
    void chrome.action.openPopup().catch(() => chrome.runtime.openOptionsPage());
  }
  if (message.type === "count" && sender.tab?.id !== undefined) {
    void showCount(sender.tab.id, sender.frameId ?? 0, message.count).catch(() => undefined);
  }
  return false;
});
