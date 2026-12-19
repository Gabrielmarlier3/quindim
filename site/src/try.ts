export type State = "idle" | "preparing" | "ready" | "installed" | "unsupported" | "failed";

const installedOverlay = "proofreader-overlay";
const ownOverlay = "quindim-demo";
const installedAnswers = 120;
const near = "600px";
const restBefore = 500;
const letterEvery = 65;
const pauseAfterWord = 140;
const roomForCard = 280;
const aboveBox = 72;

const wait = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));
const able = () => typeof DecompressionStream === "function" && typeof Intl.Segmenter === "function";

// The box where the person tries the extension without installing it, which loads only when it is about to be seen.
export class TryBox {
  private demo: Promise<typeof import("./demo")> | null = null;
  private playing = 0;
  private now: State = "idle";
  private lastTyped = 0;
  private composing = false;
  private pasted = false;

  constructor(private readonly field: HTMLTextAreaElement, private readonly examples: readonly string[], private readonly tell: (state: State) => void) {
    const seen = new IntersectionObserver((entries) => {
      if (!entries.some((entry) => entry.isIntersecting)) return;
      seen.disconnect();
      void this.prepare();
    }, { rootMargin: near });
    seen.observe(field);
    field.addEventListener("focus", () => void this.prepare());
    field.addEventListener("paste", () => (this.pasted = true));
    field.addEventListener("input", (event) => {
      this.lastTyped = Date.now();
      this.composing = (event as InputEvent).isComposing;
    });
    for (const type of ["keydown", "pointerdown", "blur"] as const) field.addEventListener(type, (event) => event.isTrusted && this.stopExample());
    visualViewport?.addEventListener("resize", () => this.reveal());
    new MutationObserver(() => {
      if (!this.is("installed") && document.querySelector(installedOverlay)) void this.standDown();
    }).observe(document.documentElement, { childList: true });
  }

  private is(...states: State[]): boolean {
    return states.includes(this.now);
  }

  // Loads the extension's code and its word lists, unless the person already has the extension or an old browser.
  async prepare(): Promise<void> {
    if (!this.is("idle")) return;
    this.become("preparing");
    this.field.dispatchEvent(new FocusEvent("focusin", { bubbles: true, composed: true }));
    await wait(installedAnswers);
    if (!this.is("preparing")) return;
    if (!able()) return this.become("unsupported");
    try {
      this.demo = import("./demo");
      const demo = await this.demo;
      await demo.start();
      if (this.is("preparing")) await this.typeAgain();
      if (this.is("preparing")) this.become("ready");
      else await demo.stop();
    } catch (error) {
      if (this.is("preparing")) this.become(error instanceof SyntaxError ? "unsupported" : "failed");
    }
  }

  // Brings the box, with room for a card under its first line, above the keyboard a phone opens.
  private reveal(): void {
    const view = visualViewport;
    const { top } = this.field.getBoundingClientRect();
    if (view && document.activeElement === this.field && top + roomForCard > view.offsetTop + view.height) scrollBy({ top: top - view.offsetTop - aboveBox });
  }

  // Puts back what the person typed while the lists were on their way, so that it counts as typed and not as text that was already there.
  private async typeAgain(): Promise<void> {
    const { field } = this;
    if (field.value === "" || this.pasted) return;
    while (Date.now() - this.lastTyped < restBefore || !document.querySelector(ownOverlay)) {
      if (document.activeElement !== field) return;
      await wait(50);
    }
    if (this.composing || document.activeElement !== field) return;
    const { value, selectionStart, selectionEnd } = field;
    field.select();
    document.execCommand("delete");
    document.execCommand("insertText", false, value);
    field.setSelectionRange(selectionStart, selectionEnd);
  }

  // Types an example into the box letter by letter, as a person would.
  async example(turn: number): Promise<void> {
    const text = this.examples[turn % this.examples.length];
    if (text === undefined) return;
    this.field.setAttribute("virtualkeyboardpolicy", "manual");
    this.field.focus({ preventScroll: true });
    while (this.is("idle", "preparing")) await Promise.all([this.prepare(), wait(50)]);
    const mine = Date.now();
    this.playing = mine;
    this.field.select();
    document.execCommand("delete");
    for (const letter of text) {
      await wait(letter === " " ? pauseAfterWord : letterEvery);
      if (this.playing !== mine || document.activeElement !== this.field) break;
      document.execCommand("insertText", false, letter);
    }
    await wait(pauseAfterWord);
    if (this.playing === mine) this.stopExample();
  }

  private stopExample(): void {
    this.playing = 0;
    this.field.removeAttribute("virtualkeyboardpolicy");
  }

  private async standDown(): Promise<void> {
    const running = this.is("ready");
    this.become("installed");
    if (running) await (await this.demo)?.stop();
  }

  private become(state: State): void {
    this.now = state;
    this.tell(state);
  }
}
