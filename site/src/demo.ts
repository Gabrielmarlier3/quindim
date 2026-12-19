import { checkWords, fixWords, lists } from "../../extension/src/local";
import type { CheckResponse, Message } from "../../extension/src/shared/types";
import { keep, standIn } from "./browser";

declare const LISTS: string;

const locale = "pt-BR";

// Answers the extension's code as its service worker does for who has no AI.
async function answer(message: Message): Promise<CheckResponse | undefined> {
  if (message.type === "words") return { ok: true, paragraphs: [await fixWords(message.paragraph, locale)] };
  if (message.type === "check") return { ok: true, paragraphs: await checkWords(message.paragraphs, locale) };
  return undefined;
}

// Has the extension wear the theme of this page, as the person would pick in its settings.
function followTheme(): void {
  const root = document.documentElement;
  const wear = () => void keep({ theme: root.dataset.theme });
  new MutationObserver(wear).observe(root, { attributes: true, attributeFilter: ["data-theme"] });
  wear();
}

// Runs the extension itself on this page.
export async function start(): Promise<void> {
  standIn(new URL(LISTS, document.baseURI).href, answer);
  await lists();
  followTheme();
  await import("../../extension/src/content/index");
}

// Leaves the page to the extension the person has installed.
export async function stop(): Promise<void> {
  await keep({ enabled: false });
}
