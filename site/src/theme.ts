const themeKey = "quindim-theme";

const bars = { light: "#f5f6f8", dark: "#111214" };

// The theme the person picked in this browser, light until then.
export function pickedTheme(): string {
  try {
    return localStorage.getItem(themeKey) === "dark" ? "dark" : "light";
  } catch {
    return "light";
  }
}

// Has a button change the page between light and dark, and keeps the choice in this browser.
export function startTheme(button: HTMLElement): void {
  const root = document.documentElement;
  const bar = document.querySelector<HTMLMetaElement>("meta[name=theme-color]");
  const show = () => {
    const dark = root.dataset.theme === "dark";
    const label = `Mudar para o modo ${dark ? "claro" : "escuro"}`;
    button.setAttribute("aria-label", label);
    button.title = label;
    if (bar) bar.content = bars[dark ? "dark" : "light"];
  };
  button.addEventListener("click", () => {
    const next = root.dataset.theme === "dark" ? "light" : "dark";
    root.dataset.theme = next;
    show();
    localStorage.setItem(themeKey, next);
  });
  const wear = () => {
    root.dataset.theme = pickedTheme();
    show();
  };
  addEventListener("pageshow", (event) => event.persisted && wear());
  addEventListener("storage", (event) => event.key === themeKey && wear());
  show();
}
