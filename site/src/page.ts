import { controlCard, doubtCard } from "./cards";
import { count, type Place } from "./count";
import { examples } from "./examples";
import { startTheme } from "./theme";
import { TryBox, type State } from "./try";
import { startPhrases } from "./type";

const address = "https://quindim.marliere.dev/";
const message = "Quindim: corrige acentos e erros de digitação enquanto você escreve. Para instalar, abra no computador:";
const touch = matchMedia("(hover: none) and (pointer: coarse)").matches;

const says: Record<State, string> = {
  idle: "Português e inglês. Texto colado é só sublinhado.",
  preparing: "Preparando o corretor…",
  ready: "Português e inglês. Texto colado é só sublinhado.",
  installed: "Você já tem o Quindim instalado. É ele que está corrigindo aqui.",
  unsupported: "",
  failed: "O teste não carregou. Recarregue a página para tentar de novo.",
};

const withText = `${touch ? "Toque" : "Passe o mouse"} na palavra para ver e desfazer.`;

const all = <T extends HTMLElement>(selector: string) => [...document.querySelectorAll<T>(selector)];

// Hands the address to another app of the phone, or to the e-mail when the browser has no way to share.
async function sendLink(): Promise<void> {
  if (!navigator.share) {
    location.href = `mailto:?subject=${encodeURIComponent("Quindim")}&body=${encodeURIComponent(`${message} ${address}`)}`;
    return;
  }
  await navigator.share({ title: "Quindim", text: message, url: address }).catch(() => undefined);
}

// Shows the steps to install to who just started the download.
function showSteps(event: Event): void {
  if (!(event.currentTarget as HTMLElement).closest("#instalar")) document.getElementById("instalar")?.scrollIntoView();
}

// Names the part of the page a button is in.
function placeOf(button: HTMLElement): Place {
  const section = button.closest("section")?.id;
  return section === "topo" ? "top" : section === "instalar" ? "install" : "end";
}

function isApplePhone(): boolean {
  return /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.userAgent.includes("Macintosh") && navigator.maxTouchPoints > 1);
}

// Tells who is on an iPhone that the app is not for it.
function withdrawAndroid(link: HTMLAnchorElement): void {
  link.removeAttribute("href");
  link.setAttribute("aria-disabled", "true");
  link.textContent = "Ainda não tem para iPhone";
}

function tell(box: HTMLElement, line: HTMLElement, state: State): void {
  box.dataset.try = state;
  line.classList.toggle("is-info", state === "preparing" || state === "installed" || state === "failed");
  line.textContent = says[state];
  if (state === "preparing") line.prepend(Object.assign(document.createElement("span"), { className: "q-spin" }));
  if (state === "installed") line.prepend(Object.assign(new Image(22, 22), { src: "/favicon.svg", alt: "" }));
}

for (const button of all("[data-action=theme]")) startTheme(button);
for (const button of all("[data-action=send-link]")) {
  button.addEventListener("click", () => {
    void count(`send-link:${placeOf(button)}`);
    void sendLink();
  });
}
for (const link of all("[data-action=install]")) {
  link.addEventListener("click", (event) => {
    void count(`download-extension:${placeOf(link)}`);
    showSteps(event);
  });
}
for (const link of all<HTMLAnchorElement>("[data-action=install-android]")) {
  if (isApplePhone()) withdrawAndroid(link);
  else link.addEventListener("click", () => void count("download-android"));
}
for (const link of all('a[href^="https://github.com/Gabrielmarlier3/quindim"]:not([data-action])')) link.addEventListener("click", () => void count("open-github"));
void count();

const field = document.getElementById("try");
if (field instanceof HTMLTextAreaElement) {
  const around = field.closest<HTMLElement>("[data-try]")!;
  const line = around.querySelector<HTMLElement>("[data-try-state]")!;
  const box = new TryBox(field, examples, (state) => tell(around, line, state));
  field.addEventListener("input", () => around.dataset.try === "ready" && (line.textContent = field.value ? withText : says.ready));
  const typed = (event: Event) => {
    if ((event as KeyboardEvent).key === "Tab") return;
    for (const type of ["keydown", "paste"]) field.removeEventListener(type, typed);
    void count("try-typing");
  };
  for (const type of ["keydown", "paste"]) field.addEventListener(type, typed);
  let turn = 0;
  for (const button of all("[data-action=example]")) {
    button.addEventListener("click", () => {
      void count("try-example");
      void box.example(turn++);
    });
  }
}

const stage = document.querySelector<HTMLElement>("[data-control]");
if (stage) controlCard(stage);
const options = document.querySelector<HTMLElement>("[data-options]");
const sample = document.querySelector("[data-doubt]")?.closest<HTMLElement>(".q-sample");
if (options && sample) doubtCard(sample, options);

document.documentElement.classList.add("live");
startPhrases();
