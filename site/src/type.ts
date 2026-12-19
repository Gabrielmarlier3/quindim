const fastest = 45;
const slowest = 70;
const afterStop = 250;
const longest = 2500;
const afterWord = 120;
const swapAt = 630;
const swapLasts = 1500;
const betweenWords = 250;
const firstSwap = 400;
const talks = 600;
const phonePause = 1100;
const phoneShows = 2200;
const reads = 3000;
const erases = 400;
const opens = 350;
const enough = 0.6;

const wait = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));
const seconds = (ms: number) => `${(ms / 1000).toFixed(2)}s`;

// The time of each letter: a little uneven, as from a hand, with a rest after a comma or a full stop, and never past the longest a phrase may take.
class Pace {
  now = 0;
  private count = 0;
  private readonly scale: number;

  constructor(phrase: string) {
    const whole = [...phrase].reduce((sum, letter, i) => sum + this.takes(letter, i), 0);
    this.scale = Math.min(1, longest / whole);
  }

  private takes(letter: string, i: number): number {
    return fastest + ((i * 17) % (slowest - fastest + 1)) + (letter === "," || letter === "." ? afterStop : 0);
  }

  step(letter: string): number {
    const lasts = this.takes(letter, this.count++) * this.scale;
    this.now += lasts;
    return lasts;
  }
}

interface Layer {
  nodes: Node[];
  ends: number;
  doubts: number[];
  fixes: HTMLElement[];
}

const wrongOf = (word: Element) => word.getAttribute("data-wrong") ?? "";

// The phrase as it is first typed, with the words still wrong.
function typedText(source: Element): string {
  const copy = source.cloneNode(true) as Element;
  for (const aside of copy.querySelectorAll("[aria-hidden]")) aside.remove();
  for (const word of copy.querySelectorAll("[data-wrong]")) word.textContent = wrongOf(word);
  return copy.textContent ?? "";
}

// Builds the phrase letter by letter over the space it will take, each letter with the moment it shows up.
function layerOf(source: Element, together: boolean): Layer {
  const pace = new Pace(typedText(source));
  const doubts: number[] = [];
  const fixes: HTMLElement[] = [];
  let last: HTMLElement | null = null;

  const letters = (text: string, into: Node) => {
    for (const letter of text) {
      last = document.createElement("span");
      last.className = "c";
      last.textContent = letter;
      last.style.setProperty("--t", seconds(pace.now));
      last.style.setProperty("--k", seconds(pace.step(letter)));
      into.appendChild(last);
    }
  };
  const copy = (node: Node): Node => {
    if (node instanceof Text) {
      const part = document.createDocumentFragment();
      letters(node.data, part);
      return part;
    }
    const made = node.cloneNode(false) as HTMLElement;
    if (made.matches(".q-count")) {
      made.style.visibility = "hidden";
      return made;
    }
    if (made.matches("[data-wrong]")) {
      const [right, wrong] = [document.createElement("span"), document.createElement("span")];
      right.className = "ok";
      right.textContent = node.textContent;
      wrong.className = "wr";
      wrong.setAttribute("aria-hidden", "true");
      letters(wrongOf(made), wrong);
      made.className = "fixt";
      made.removeAttribute("data-wrong");
      made.style.setProperty("--d", seconds(pace.now + afterWord - swapAt));
      made.append(right, wrong);
      fixes.push(made);
      return made;
    }
    for (const child of node.childNodes) made.appendChild(copy(child));
    if (made.matches(".q-doubt")) {
      made.classList.add("late");
      made.style.setProperty("--t", seconds(pace.now + afterWord));
      doubts.push(pace.now + afterWord);
    }
    return made;
  };

  const nodes = [...source.childNodes].map(copy);
  (last as HTMLElement | null)?.classList.add("end");
  if (together) for (const word of fixes) word.style.setProperty("--d", seconds(pace.now + phonePause - swapAt));
  return { nodes, ends: pace.now, doubts, fixes };
}

// A phrase of the page that shows up as if written there and then, once.
class Phrase {
  private readonly own: Node[];
  private timers: ReturnType<typeof setTimeout>[] = [];
  private settle: (() => void) | null = null;
  done = false;
  playing = false;

  constructor(readonly el: HTMLElement) {
    this.own = [...el.childNodes];
  }

  play(): Promise<void> {
    if (this.done) return Promise.resolve();
    this.playing = true;
    return new Promise((resolve) => {
      this.settle = resolve;
      const how = this.el.dataset.say;
      if (how === "swap") this.swap();
      else if (this.el.matches(".q-bubble")) this.talk();
      else this.type(how === "pause");
    });
  }

  // Leaves the phrase as it ends, at once, so that nobody comes back to half of it.
  finish(): void {
    if (this.done) return;
    this.done = true;
    this.playing = false;
    for (const timer of this.timers) clearTimeout(timer);
    this.el.replaceChildren(...this.own);
    this.el.classList.remove("on", "talking");
    this.el.classList.add("done");
    this.el.closest(".q-phone")?.classList.add("done");
    this.el.dispatchEvent(new CustomEvent("said", { bubbles: true }));
    this.free();
  }

  private free(): void {
    this.settle?.();
    this.settle = null;
  }

  private after(ms: number, run: () => void): void {
    this.timers.push(setTimeout(run, ms));
  }

  private talk(): void {
    this.el.classList.add("talking");
    this.after(talks, () => {
      this.el.classList.remove("talking");
      this.type(false);
    });
  }

  private swap(): void {
    const words = [...this.el.querySelectorAll<HTMLElement>("[data-wrong]")];
    words.forEach((word, i) => word.style.setProperty("--d", seconds(firstSwap + i * betweenWords - swapAt)));
    this.el.classList.add("on");
    const last = firstSwap + (words.length - 1) * betweenWords;
    this.after(last + 300, () => this.free());
    this.after(last + swapLasts, () => this.finish());
  }

  private type(together: boolean): void {
    const layer = layerOf(this.el, together);
    this.el.replaceChildren(...layer.nodes);
    this.el.classList.add("on");
    const count = this.el.querySelector<HTMLElement>(".q-count");
    layer.doubts.forEach((at, i) =>
      this.after(at, () => {
        if (!count) return;
        count.textContent = String(i + 1);
        count.style.visibility = "visible";
      }),
    );
    if (together) {
      const phone = this.el.closest(".q-phone");
      this.after(layer.ends + phonePause, () => phone?.classList.add("fixed"));
      this.after(layer.ends + phonePause + phoneShows, () => this.finish());
      return;
    }
    this.after(layer.ends + betweenWords, () => this.free());
    this.after(layer.ends + swapLasts + 500, () => this.finish());
  }
}

// The one phrase that goes on: typed, fixed, read, erased and followed by the next, while someone can see it.
class Loop {
  private readonly phrases: Element[];
  private seen = false;
  private look: (() => void) | null = null;

  constructor(private readonly el: HTMLElement) {
    const more = document.getElementById(el.dataset.more ?? "") as HTMLTemplateElement | null;
    const first = document.createElement("p");
    first.append(...[...el.childNodes].map((node) => node.cloneNode(true)));
    this.phrases = [first, ...(more ? more.content.children : [])];
    new IntersectionObserver(([entry]) => {
      this.seen = entry?.isIntersecting ?? false;
      if (this.seen) this.look?.();
    }).observe(el);
    document.addEventListener("visibilitychange", () => !document.hidden && this.look?.());
    this.reserve();
    addEventListener("resize", () => this.reserve(), { passive: true });
  }

  // Keeps the height of the tallest phrase, so that nothing below moves.
  private reserve(): void {
    const measure = this.el.cloneNode(false) as HTMLElement;
    measure.style.cssText = `position:absolute;visibility:hidden;width:${this.el.clientWidth}px`;
    this.el.after(measure);
    const heights = this.phrases.map((phrase) => {
      measure.replaceChildren(...[...phrase.childNodes].map((node) => node.cloneNode(true)));
      return measure.offsetHeight;
    });
    measure.remove();
    this.el.style.minHeight = `${Math.max(...heights)}px`;
  }

  private async visible(): Promise<void> {
    while (!this.seen || document.hidden) await new Promise<void>((resolve) => (this.look = resolve));
  }

  async run(): Promise<never> {
    for (let turn = 0; ; turn++) {
      await this.visible();
      const layer = layerOf(this.phrases[turn % this.phrases.length]!, false);
      this.el.replaceChildren(...layer.nodes);
      this.el.classList.add("on");
      await wait(layer.ends + reads);
      await this.visible();
      await this.erase();
    }
  }

  private async erase(): Promise<void> {
    const parts = [...this.el.querySelectorAll(".c, .fixt")].filter((part) => !part.closest(".wr")).reverse();
    const start = performance.now();
    for (let gone = 0; gone < parts.length; ) {
      await new Promise(requestAnimationFrame);
      const until = Math.ceil(((performance.now() - start) / erases) * parts.length);
      for (; gone < Math.min(until, parts.length); gone++) parts[gone]!.classList.add("gone");
    }
  }
}

// Has the phrases of the page written as they come into sight, one at a time; without the class the head script adds, they stay as they are.
export function startPhrases(): void {
  const live = document.documentElement.classList.contains("js");
  const phrases = new Map<Element, Phrase>();
  let queue: Promise<void> = wait(opens);
  const say = (phrase: Phrase) => {
    queue = queue.then(() => (inSight(phrase.el) ? phrase.play() : phrase.finish()));
  };
  if (!live) {
    for (const el of document.querySelectorAll("[data-say=swap], [data-say=type]")) el.dispatchEvent(new CustomEvent("said", { bubbles: true }));
    return;
  }
  const asked = new WeakSet<Element>();
  const eye = new IntersectionObserver((entries) => {
    for (const { target, intersectionRatio, isIntersecting } of entries) {
      const phrase = phrases.get(target)!;
      if (intersectionRatio >= enough && !asked.has(target)) {
        asked.add(target);
        say(phrase);
      } else if (!isIntersecting && phrase.playing) phrase.finish();
    }
  }, { threshold: [0, enough] });
  for (const el of document.querySelectorAll<HTMLElement>("[data-say]:not([data-say=loop])")) {
    phrases.set(el, new Phrase(el));
    eye.observe(el);
  }
  for (const el of document.querySelectorAll<HTMLElement>("[data-say=loop]")) {
    const loop = new Loop(el);
    void wait(opens + 100).then(() => queue).then(() => loop.run());
  }
}

function inSight(el: Element): boolean {
  const { top, bottom } = el.getBoundingClientRect();
  return bottom > 0 && top < innerHeight;
}
