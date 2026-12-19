import { themeKey } from "./theme";

const root = document.documentElement;
const patience = 6000;

// The theme the person picked here before, light until then.
function picked(): string {
  try {
    return localStorage.getItem(themeKey) === "dark" ? "dark" : "light";
  } catch {
    return "light";
  }
}

root.dataset.theme = picked();
if (!matchMedia("(prefers-reduced-motion: reduce)").matches && "IntersectionObserver" in window) {
  root.classList.add("js");
  setTimeout(() => root.classList.contains("live") || root.classList.remove("js"), patience);
}
