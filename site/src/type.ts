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
const fontWait = 1500;
const spill = 40;
const dashRoom = 0.12;
const longestWait = 5500;
const settles = 300;
const glimpse = 24;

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

interface Mark {
  at: number;
  x: number;
  line: number;
}

interface Plan {
  marks: Mark[];
  lines: number[];
  size: number;
  ends: number;
  doubts: number[];
}

const wrongOf = (word: Element) => word.getAttribute("data-wrong") ?? "";

// The phrase as it is first typed, with the words still wrong.
function typedText(source: Element): string {
  const copy = source.cloneNode(true) as Element;
  for (const aside of copy.querySelectorAll("[aria-hidden]")) aside.remove();
  for (const word of copy.querySelectorAll("[data-wrong]")) word.textContent = wrongOf(word);
  return copy.textContent ?? "";
}

const brush = document.createElement("canvas").getContext("2d")!;

// The text of a phrase, always whole and in its final place, of which only what was already typed is seen.
class Ink {
  readonly el = document.createElement("span");
  private readonly cursor = document.createElement("span");

  constructor(private readonly host: HTMLElement) {
    this.el.className = "q-ink";
    this.cursor.className = "q-cursor";
    this.cursor.setAttribute("aria-hidden", "true");
    this.el.append(...[...host.childNodes].filter((node) => !(node instanceof Element && node.matches("[aria-hidden]"))));
    host.prepend(this.el);
  }

  // Finds where each letter shows up and when, the wrong words over the place of the right ones, and sets when each word is fixed or underlined.
  plan(together: boolean): Plan {
    const style = getComputedStyle(this.host);
    const size = parseFloat(style.fontSize);
    const spacing = parseFloat(style.letterSpacing) || 0;
    const origin = this.el.getBoundingClientRect();
    const pace = new Pace(typedText(this.el));
    const [marks, lines, doubts]: [Mark[], number[], number[]] = [[], [], []];
    const fixes: HTMLElement[] = [];
    const range = document.createRange();

    const mark = (letter: string, right: number, { top, height }: DOMRect) => {
      const last = marks.at(-1);
      if (height === 0) marks.push({ at: pace.now, x: last?.x ?? 0, line: last?.line ?? 0 });
      else {
        const middle = top + height / 2 - origin.top;
        if (lines.length === 0 || middle > lines.at(-1)! + size / 2) lines.push(middle);
        marks.push({ at: pace.now, x: right - origin.left, line: lines.length - 1 });
      }
      pace.step(letter);
    };
    const go = (node: Node) => {
      if (node instanceof Text) {
        let at = 0;
        for (const letter of node.data) {
          range.setStart(node, at);
          range.setEnd(node, (at += letter.length));
          const box = range.getBoundingClientRect();
          mark(letter, box.right, box);
        }
        return;
      }
      const word = node as HTMLElement;
      if (word.matches("[data-wrong]")) {
        const box = word.getBoundingClientRect();
        brush.font = style.font;
        [...wrongOf(word)].forEach((letter, i, all) => mark(letter, box.left + brush.measureText(all.slice(0, i + 1).join("")).width + spacing * (i + 1), box));
        word.style.setProperty("--d", seconds(pace.now + afterWord - swapAt));
        fixes.push(word);
        return;
      }
      for (const child of word.childNodes) go(child);
      if (!word.matches(".q-doubt")) return;
      word.classList.add("late");
      word.style.setProperty("--t", seconds(pace.now + afterWord));
      doubts.push(pace.now + afterWord);
    };
    for (const node of this.el.childNodes) go(node);
    if (together) for (const word of fixes) word.style.setProperty("--d", seconds(pace.now + phonePause - swapAt));
    return { marks, lines, size, ends: pace.now, doubts };
  }

  // Uncovers the first letters of a plan and leaves the cursor after them.
  show({ marks, lines, size }: Plan, typed: number): void {
    const { x, line } = marks[typed - 1] ?? { x: 0, line: 0 };
    const { offsetWidth: width, offsetHeight: height, offsetLeft, offsetTop } = this.el;
    const under = (i: number) => (i < 0 ? -spill : i >= lines.length - 1 ? height + spill : (lines[i]! + lines[i + 1]!) / 2 + size * dashRoom);
    const [top, bottom] = [under(line - 1), under(line)];
    const corners = [[-spill, -spill], [width + spill, -spill], [width + spill, top], [x, top], [x, bottom], [-spill, bottom]];
    this.el.style.clipPath = typed === 0 ? "inset(100%)" : `polygon(${corners.map(([a, b]) => `${a!.toFixed(1)}px ${b!.toFixed(1)}px`).join(", ")})`;
    if (!this.cursor.isConnected) this.host.append(this.cursor);
    this.cursor.style.cssText = `height:${size}px;transform:translate(${offsetLeft + x}px, ${offsetTop + (lines[line] ?? 0) - size / 2}px)`;
  }

  // Types a plan, at each moment as much as its time asks for, while it may go on.
  type(plan: Plan, goesOn: () => boolean): void {
    const start = performance.now();
    let typed = 0;
    this.cursor.classList.remove("rest");
    this.show(plan, 0);
    const frame = () => {
      if (!goesOn()) return;
      const before = typed;
      while (typed < plan.marks.length && plan.marks[typed]!.at <= performance.now() - start) typed++;
      if (typed !== before) this.show(plan, typed);
      if (typed < plan.marks.length) requestAnimationFrame(frame);
      else this.cursor.classList.add("rest");
    };
    requestAnimationFrame(frame);
  }

  async erase(plan: Plan): Promise<void> {
    const start = performance.now();
    this.cursor.classList.remove("rest");
    for (let left = plan.marks.length; left > 0; ) {
      await new Promise(requestAnimationFrame);
      left = Math.max(0, Math.floor((1 - (performance.now() - start) / erases) * plan.marks.length));
      this.show(plan, left);
    }
  }

  // Leaves the whole text in sight.
  uncover(): void {
    this.cursor.remove();
    this.el.style.clipPath = "";
    for (const word of this.el.querySelectorAll(".late")) word.classList.remove("late");
  }
}

// A phrase of the page that shows up as if written there and then, once.
class Phrase {
  private readonly ink: Ink | null;
  private timers: ReturnType<typeof setTimeout>[] = [];
  private settle: (() => void) | null = null;
  done = false;
  playing = false;

  constructor(readonly el: HTMLElement) {
    this.ink = el.dataset.say === "swap" ? null : new Ink(el);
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
    this.ink?.uncover();
    const count = this.el.querySelector<HTMLElement>(".q-count");
    if (count) {
      count.textContent = String(this.el.querySelectorAll(".q-doubt").length);
      count.style.visibility = "";
    }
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
    const ink = this.ink!;
    const plan = ink.plan(together);
    const width = ink.el.offsetWidth;
    ink.type(plan, () => {
      if (ink.el.offsetWidth !== width) this.finish();
      return !this.done;
    });
    this.el.classList.add("on");
    const count = this.el.querySelector<HTMLElement>(".q-count");
    if (count) count.style.visibility = "hidden";
    plan.doubts.forEach((at, i) =>
      this.after(at, () => {
        if (!count) return;
        count.textContent = String(i + 1);
        count.style.visibility = "visible";
      }),
    );
    if (together) {
      const phone = this.el.closest(".q-phone");
      this.after(plan.ends + phonePause, () => phone?.classList.add("fixed"));
      this.after(plan.ends + phonePause + phoneShows, () => this.finish());
      return;
    }
    this.after(plan.ends + betweenWords, () => this.free());
    this.after(plan.ends + swapLasts + 500, () => this.finish());
  }
}

// The one phrase that goes on: typed, fixed, read, erased and followed by the next, while someone can see it.
class Loop {
  private readonly phrases: Element[];
  private readonly ink: Ink;
  private seen = false;
  private look: (() => void) | null = null;

  constructor(private readonly el: HTMLElement) {
    const more = document.getElementById(el.dataset.more ?? "") as HTMLTemplateElement | null;
    const first = document.createElement("p");
    first.append(...[...el.childNodes].map((node) => node.cloneNode(true)));
    this.phrases = [first, ...(more ? more.content.children : [])];
    this.ink = new Ink(el);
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
      this.ink.el.replaceChildren(...[...this.phrases[turn % this.phrases.length]!.childNodes].map((node) => node.cloneNode(true)));
      const plan = this.ink.plan(false);
      this.ink.type(plan, () => true);
      this.el.classList.add("on");
      await wait(plan.ends + reads);
      await this.visible();
      await this.ink.erase(plan);
    }
  }
}

// Waits until the person looks at this tab.
function looked(): Promise<void> {
  return new Promise((resolve) => {
    const see = () => {
      if (document.hidden) return;
      document.removeEventListener("visibilitychange", see);
      resolve();
    };
    document.addEventListener("visibilitychange", see);
    see();
  });
}

// How much of an element is in sight, in pixels.
function inSight(el: Element): number {
  const { top, bottom } = el.getBoundingClientRect();
  return Math.min(bottom, innerHeight) - Math.max(top, 0);
}

// Has the phrases of the page written as they come into sight, one at a time in each section; without the class the head script adds, they stay as they are.
export function startPhrases(): void {
  if (!document.documentElement.classList.contains("js")) {
    for (const el of document.querySelectorAll("[data-say=swap], [data-say=type]")) el.dispatchEvent(new CustomEvent("said", { bubbles: true }));
    return;
  }
  const ready = Promise.all([wait(opens), Promise.race([document.fonts.ready, wait(fontWait)])]).then(() => undefined);
  const phrases = new Map<Element, Phrase>();
  const turns = new Map<Element, Promise<void>>();
  const asked = new Set<Phrase>();

  // Gives a phrase its turn after the others of its section, which never keep it waiting for long.
  const say = (phrase: Phrase) => {
    if (asked.has(phrase)) return;
    asked.add(phrase);
    const section = phrase.el.closest("section") ?? document.body;
    const turn = Promise.race([turns.get(section) ?? ready, ready.then(() => wait(longestWait))]);
    turns.set(section, turn.then(looked).then(() => (inSight(phrase.el) > 0 ? phrase.play() : phrase.finish())));
  };
  // Leaves nothing in sight blank where the person stopped: what is cut at the top is shown whole, and the rest is written.
  const settle = () => {
    if (document.hidden) return;
    for (const phrase of phrases.values()) {
      if (phrase.done || asked.has(phrase) || inSight(phrase.el) < glimpse) continue;
      if (phrase.el.getBoundingClientRect().top < 0) phrase.finish();
      else say(phrase);
    }
  };
  const eye = new IntersectionObserver((entries) => {
    for (const { target, intersectionRatio, isIntersecting } of entries) {
      const phrase = phrases.get(target)!;
      if (intersectionRatio >= enough) say(phrase);
      else if (!isIntersecting && phrase.playing) phrase.finish();
    }
  }, { threshold: [0, enough] });
  for (const el of document.querySelectorAll<HTMLElement>("[data-say]:not([data-say=loop])")) {
    phrases.set(el, new Phrase(el));
    eye.observe(el);
  }

  let stopped: ReturnType<typeof setTimeout> | undefined;
  const stop = () => {
    clearTimeout(stopped);
    stopped = setTimeout(settle, settles);
  };
  for (const type of ["scroll", "resize", "pageshow"] as const) addEventListener(type, stop, { passive: true });
  document.addEventListener("visibilitychange", stop);
  void ready.then(stop);

  const loops = [...document.querySelectorAll<HTMLElement>("[data-say=loop]")];
  for (const el of loops) {
    const loop = new Loop(el);
    void wait(opens + 100).then(() => turns.get(el.closest("section")!) ?? ready).then(() => loop.run());
  }
  addEventListener("beforeprint", () => {
    for (const phrase of phrases.values()) phrase.finish();
    for (const el of loops) el.classList.add("done");
  });
}
