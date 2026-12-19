const cardAfter = 600;

function make<K extends keyof HTMLElementTagNameMap>(tag: K, className: string, text: string): HTMLElementTagNameMap[K] {
  const el = document.createElement(tag);
  el.className = className;
  el.textContent = text;
  return el;
}

// Has a word of a phrase act as a button, by mouse, touch and keyboard.
function press(word: HTMLElement, run: () => void): void {
  word.setAttribute("role", "button");
  word.tabIndex = 0;
  word.addEventListener("click", run);
  word.addEventListener("keydown", (event) => {
    if (event.key !== "Enter" && event.key !== " ") return;
    event.preventDefault();
    run();
  });
}

// What a card says once the person decided, with the way to see it again.
function noted(text: string, again: () => void): HTMLElement {
  const note = make("div", "q-note-in", "");
  const back = make("button", "q-btn q-alt q-btn-sm", "Ver de novo");
  back.type = "button";
  back.addEventListener("click", again);
  note.append(make("p", "", text), back);
  return note;
}

// The card of a word fixed on its own, where keeping and undoing work as in the extension.
export function controlCard(stage: HTMLElement): void {
  const card = stage.querySelector<HTMLElement>(".q-card")!;
  const own = [...card.childNodes];
  const [old, now] = [card.querySelector(".q-old")!, card.querySelector(".q-new")!];
  const words = [...stage.querySelectorAll<HTMLElement>("[data-wrong]")];
  const right = new Map(words.map((word) => [word, word.textContent ?? ""]));
  let picked = words.find((word) => word.matches(".picked")) ?? words[0]!;

  const show = (word: HTMLElement) => {
    picked = word;
    for (const one of words) one.classList.toggle("picked", one === word);
    if (word.matches(".settled")) return;
    old.textContent = word.dataset.wrong ?? "";
    now.textContent = right.get(word)!;
    card.replaceChildren(...own);
  };
  const settle = (text: string, note: string) => {
    const word = picked;
    word.firstElementChild!.textContent = text;
    word.classList.add("settled");
    word.classList.remove("picked");
    card.replaceChildren(noted(note, () => {
      word.firstElementChild!.textContent = right.get(word)!;
      word.classList.remove("settled");
      show(word);
    }));
  };
  for (const word of words) {
    press(word, () => show(word));
    word.addEventListener("mouseenter", () => show(word));
  }
  card.querySelector("[data-action=undo]")!.addEventListener("click", () => settle(picked.dataset.wrong ?? "", "Voltou como você escreveu. Neste texto, o Quindim não mexe mais nessa palavra."));
  card.querySelector("[data-action=keep]")!.addEventListener("click", () => settle(right.get(picked)!, "Mantida. O tracejado some, e o texto segue com a palavra certa."));
  stage.addEventListener("said", () => setTimeout(() => stage.classList.add("shown"), cardAfter));
}

// The card of the words in doubt, where the person picks what each was meant to be.
export function doubtCard(sample: HTMLElement, card: HTMLElement): void {
  const options = card.querySelector<HTMLElement>(".q-opts")!;
  const asked = card.querySelector(".q-old")!;
  const own = [...card.childNodes];
  const count = sample.querySelector<HTMLElement>(".q-count")!;
  const words = [...sample.querySelectorAll<HTMLElement>("[data-doubt]")];
  const typed = new Map(words.map((word) => [word, word.textContent ?? ""]));

  const open = () => words.filter((word) => word.matches(".q-doubt"));
  const show = (word: HTMLElement) => {
    if (!word.matches(".q-doubt")) return;
    for (const one of words) one.classList.toggle("picked", one === word);
    const picks = (word.dataset.doubt ?? "").split(", ").map((text) => {
      const pick = make("button", "q-opt", text);
      pick.type = "button";
      pick.addEventListener("click", () => choose(word, text));
      return pick;
    });
    asked.textContent = typed.get(word)!;
    options.replaceChildren(...picks);
    card.replaceChildren(...own);
  };
  const choose = (word: HTMLElement, text: string) => {
    word.textContent = text;
    word.classList.remove("q-doubt", "picked");
    const left = open();
    count.textContent = String(left.length);
    count.hidden = left.length === 0;
    if (left[0]) return show(left[0]);
    card.replaceChildren(noted("Pronto. Você escolheu, e o Quindim não mexe mais nessas palavras.", () => {
      for (const one of words) {
        one.textContent = typed.get(one)!;
        one.classList.add("q-doubt");
      }
      count.hidden = false;
      count.textContent = String(words.length);
      show(words[0]!);
    }));
  };
  for (const word of words) press(word, () => show(word));
  sample.addEventListener("said", () => show(words[0]!), { once: true });
  show(words[0]!);
}
