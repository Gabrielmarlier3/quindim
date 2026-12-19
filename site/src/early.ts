import { pickedTheme } from "./theme";

const root = document.documentElement;
const patience = 6000;

root.dataset.theme = pickedTheme();
if (!matchMedia("(prefers-reduced-motion: reduce)").matches && "IntersectionObserver" in window) {
  root.classList.add("js");
  setTimeout(() => root.classList.contains("live") || root.classList.remove("js"), patience);
}
