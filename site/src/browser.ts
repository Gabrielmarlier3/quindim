import messages from "../../extension/static/_locales/pt_BR/messages.json";
import type { Message } from "../../extension/src/shared/types";

type Changes = Record<string, { newValue: unknown }>;

const texts = messages as Record<string, { message: string }>;
const kept = new Map<string, unknown>([["enabled", true], ["autoFix", true], ["connection", "none"]]);
const listeners: ((changes: Changes, area: string) => void)[] = [];

// Keeps settings in the memory of this tab, and tells the extension's code of the change as the browser would.
export async function keep(values: Record<string, unknown>): Promise<void> {
  for (const [key, value] of Object.entries(values)) kept.set(key, value);
  const changes = Object.fromEntries(Object.entries(values).map(([key, newValue]) => [key, { newValue }]));
  for (const listener of listeners) listener(changes, "local");
}

// Gives the extension's code, in a page, the part of the browser it asks for.
export function standIn(files: string, answer: (message: Message) => Promise<unknown>): void {
  const browser = {
    i18n: {
      getUILanguage: () => "pt-BR",
      getMessage: (key: string, values: string[] = []) => (texts[key]?.message ?? "").replace(/\$(\d)/g, (_, n: string) => values[Number(n) - 1] ?? ""),
    },
    storage: {
      onChanged: { addListener: (listener: (typeof listeners)[number]) => listeners.push(listener) },
      local: {
        get: async (keys: string | string[]) => Object.fromEntries([keys].flat().filter((key) => kept.has(key)).map((key) => [key, kept.get(key)])),
        set: keep,
      },
    },
    runtime: {
      id: "page",
      getURL: (path: string) => files + path,
      onMessage: { addListener: () => undefined },
      sendMessage: answer,
    },
  };
  Object.assign(globalThis, { chrome: browser });
}
