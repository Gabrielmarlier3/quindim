import { checkWords, fixWords, lists } from "../../extension/src/local";
import type { CheckResponse, Message } from "../../extension/src/shared/types";
import { keep, standIn } from "./browser";

declare const LISTS: string;

const locale = "pt-BR";
const overlay = "quindim-demo";

// Answers the extension's code as its service worker does for who has no AI.
async function answer(message: Message): Promise<CheckResponse | undefined> {
  if (message.type === "words") return { ok: true, paragraphs: [await fixWords(message.paragraph, locale)] };
  if (message.type === "check") return { ok: true, paragraphs: await checkWords(message.paragraphs, locale) };
  return undefined;
}

// Has the extension's card follow the theme of this page, as it follows the device anywhere else.
function followTheme(): void {
  const root = document.documentElement;
  const paint = () => document.querySelector(overlay)?.toggleAttribute("data-dark", root.dataset.theme === "dark");
  new MutationObserver(paint).observe(root, { childList: true, attributes: true, attributeFilter: ["data-theme"] });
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
