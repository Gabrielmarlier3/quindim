import { button, element, icon, icons } from "../shared/dom";
import { credits } from "../shared/credits";
import { extensionPackage, policyPage, releasePage, sourcePage } from "../shared/helper";
import { counted, localizePage, t } from "../shared/i18n";
import { connectionOf, loadSettings, pauseLimits, pauseOf, saveSettings, type Theme } from "../shared/settings";
import { followTheme } from "../shared/theme";
import { available, fromFolder, noteSeen, reloadFromFolder, running } from "../shared/update";

const keys = document.getElementById("keys") as HTMLElement;
const changeShortcut = document.getElementById("change-shortcut") as HTMLButtonElement;
const words = document.getElementById("words") as HTMLUListElement;
const wordCount = document.getElementById("word-count") as HTMLElement;
const noWords = document.getElementById("no-words") as HTMLElement;
const sites = document.getElementById("sites") as HTMLUListElement;
const siteCount = document.getElementById("site-count") as HTMLElement;
const noSites = document.getElementById("no-sites") as HTMLElement;
const pause = document.getElementById("pause") as HTMLInputElement;
const pauseValue = document.getElementById("pause-value") as HTMLElement;
const update = document.getElementById("update") as HTMLElement;
const updates = document.getElementById("updates") as HTMLButtonElement;
const themes = Array.from(document.querySelectorAll<HTMLButtonElement>("[data-theme]"));
const seconds = new Intl.NumberFormat(chrome.i18n.getUILanguage(), { minimumFractionDigits: 1, maximumFractionDigits: 1 });

function secondsOf(ms: number): string {
  return t("advanced_pause_value", seconds.format(ms / 1000));
}

// Shows the typing pause on the slider, for who has an AI to send sentences to.
async function showPause(): Promise<void> {
  const settings = await loadSettings();
  const { typingPause } = settings;
  (document.getElementById("pause-panel") as HTMLElement).hidden = connectionOf(settings) === "none";
  pause.value = String(pauseOf(typingPause) / 1000);
  pauseValue.textContent = secondsOf(pauseOf(typingPause));
}

async function showTheme(): Promise<void> {
  const { theme } = await loadSettings();
  for (const choice of themes) choice.setAttribute("aria-checked", String(choice.dataset.theme === theme));
}

async function showShortcut(): Promise<void> {
  const commands = await chrome.commands.getAll();
  const shortcut = commands.find((c) => c.name === "open-list")?.shortcut ?? "";
  if (!shortcut) {
    keys.textContent = t("advanced_no_shortcut");
    return;
  }
  const parts: (HTMLElement | string)[] = [];
  shortcut.split("+").forEach((key, i) => {
    if (i > 0) parts.push(element("span", "", "+"));
    parts.push(element("kbd", "", key));
  });
  keys.replaceChildren(...parts);
}

function initial(host: string): string {
  return host.replace(/^(www|web|app|docs|mail)\./, "").charAt(0);
}

// Lists the dictionary and the sites turned off, each with a button that undoes it.
async function showLists(): Promise<void> {
  const settings = await loadSettings();
  wordCount.textContent = counted(settings.dictionary.length, "word_count_one", "word_count_many");
  noWords.hidden = settings.dictionary.length > 0;
  words.hidden = settings.dictionary.length === 0;
  words.replaceChildren(
    ...settings.dictionary.map((word) => {
      const item = element("li");
      const remove = button("", undefined, t("advanced_remove_word", word));
      remove.setAttribute("aria-label", remove.title);
      remove.append(icon(icons.close, 13, 2.4));
      remove.addEventListener("click", async () => {
        const current = (await loadSettings()).dictionary;
        await saveSettings({ dictionary: current.filter((w) => w !== word) });
      });
      item.append(element("span", "", word), remove);
      return item;
    }),
  );
  siteCount.textContent = counted(settings.disabledSites.length, "site_count_one", "site_count_many");
  noSites.hidden = settings.disabledSites.length > 0;
  sites.hidden = settings.disabledSites.length === 0;
  sites.replaceChildren(
    ...settings.disabledSites.map((host) => {
      const item = element("li");
      const badge = element("span", "initial", initial(host));
      badge.setAttribute("aria-hidden", "true");
      const turnOn = button("btn quiet", t("advanced_turn_on"));
      turnOn.addEventListener("click", async () => {
        const current = (await loadSettings()).disabledSites;
        await saveSettings({ disabledSites: current.filter((h) => h !== host) });
      });
      item.append(badge, element("span", "host", host), turnOn);
      return item;
    }),
  );
}

// Shows how to update when there is a newer version, and the switch of the notice for who it serves.
async function showUpdate(): Promise<void> {
  const version = await available();
  update.hidden = version === null;
  updates.setAttribute("aria-checked", String((await loadSettings()).updates));
  (document.getElementById("updates-row") as HTMLElement).hidden = !(await fromFolder());
  if (version === null) return;
  (document.getElementById("update-title") as HTMLElement).textContent = t("update_title", version);
  (document.getElementById("update-now") as HTMLElement).textContent = t("update_now", running());
  (document.getElementById("update-download") as HTMLElement).textContent = t("update_download", version);
  await noteSeen(version);
}

// Tells how the reload asked for in this page went.
function showOutcome(): void {
  const how = location.hash.slice(1);
  if (how !== "updated" && how !== "same") return;
  const done = how === "updated";
  const circle = document.getElementById("outcome-icon") as HTMLElement;
  circle.classList.add(done ? "good" : "bad");
  circle.append(icon(done ? icons.check : icons.notice, 17, 2.3));
  (document.getElementById("outcome-title") as HTMLElement).textContent = t(done ? "update_done" : "update_same", running());
  (document.getElementById("outcome-text") as HTMLElement).textContent = t(done ? "update_done_text" : "update_same_text");
  (document.getElementById("outcome") as HTMLElement).hidden = false;
  history.replaceState(null, "", location.pathname);
}

pause.min = String(pauseLimits.min / 1000);
pause.max = String(pauseLimits.max / 1000);
pause.step = String(pauseLimits.step / 1000);
(document.getElementById("pause-min") as HTMLElement).textContent = secondsOf(pauseLimits.min);
(document.getElementById("pause-max") as HTMLElement).textContent = secondsOf(pauseLimits.max);
pause.addEventListener("input", () => {
  pauseValue.textContent = secondsOf(pauseOf(Number(pause.value) * 1000));
});
pause.addEventListener("change", () => void saveSettings({ typingPause: pauseOf(Number(pause.value) * 1000) }));

for (const choice of themes) choice.addEventListener("click", () => void saveSettings({ theme: choice.dataset.theme as Theme }));
updates.addEventListener("click", () => void saveSettings({ updates: updates.getAttribute("aria-checked") !== "true" }));
(document.getElementById("update-folder") as HTMLButtonElement).addEventListener("click", () => void chrome.tabs.create({ url: `chrome://extensions/?id=${chrome.runtime.id}` }));
(document.getElementById("update-reload") as HTMLButtonElement).addEventListener("click", () => void reloadFromFolder());

changeShortcut.addEventListener("click", () => void chrome.tabs.create({ url: "chrome://extensions/shortcuts" }));

chrome.storage.onChanged.addListener((changes, area) => {
  if (area === "local" && (changes.dictionary || changes.disabledSites)) void showLists();
  if (area === "local" && (changes.connection || changes.serverUrl)) void showPause();
  if (area === "local" && changes.theme) void showTheme();
  if (area === "local" && (changes.updates || changes.updateLatest)) void showUpdate();
});

followTheme();
localizePage();
const version = running();
(document.getElementById("version") as HTMLElement).textContent = version;
(document.getElementById("about") as HTMLElement).textContent = t("advanced_version", version);
(document.getElementById("source") as HTMLAnchorElement).href = sourcePage;
(document.getElementById("privacy") as HTMLAnchorElement).href = policyPage();
(document.getElementById("credits") as HTMLElement).append(
  ...credits.map(({ name, page, by, license }) => {
    const item = element("li");
    const link = element("a", "", name);
    link.href = page;
    link.target = "_blank";
    item.append(link, element("span", "", `${by} · ${license}`));
    return item;
  }),
);
(document.getElementById("installers") as HTMLAnchorElement).href = releasePage;
(document.getElementById("update-notes") as HTMLAnchorElement).href = releasePage;
(document.getElementById("update-download") as HTMLAnchorElement).href = extensionPackage;
showOutcome();
void showUpdate();
void showTheme();
void showShortcut();
void showPause();
void showLists();
