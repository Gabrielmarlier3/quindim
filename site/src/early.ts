const root = document.documentElement;
const patience = 6000;

if (!matchMedia("(prefers-reduced-motion: reduce)").matches && "IntersectionObserver" in window) {
  root.classList.add("js");
  setTimeout(() => root.classList.contains("live") || root.classList.remove("js"), patience);
}
