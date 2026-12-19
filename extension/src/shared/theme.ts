import { loadSettings, type Theme } from "./settings";

const memo = "theme";

// When the dark colors are on: with the device, always or never.
export function darkMedia(theme: Theme): string {
  if (theme === "auto") return "(prefers-color-scheme: dark)";
  return theme === "dark" ? "all" : "not all";
}

function paint(theme: Theme): void {
  (document.getElementById("dark") as HTMLLinkElement).media = darkMedia(theme);
  localStorage.setItem(memo, theme);
}

// Has a page of the extension wear the theme the person picked, from its first moment by what it wore the last time.
export function followTheme(): void {
  paint((localStorage.getItem(memo) as Theme | null) ?? "auto");
  void loadSettings().then(({ theme }) => paint(theme));
  chrome.storage.onChanged.addListener((changes, area) => {
    if (area === "local" && changes.theme) paint((changes.theme.newValue as Theme | undefined) ?? "auto");
  });
}
