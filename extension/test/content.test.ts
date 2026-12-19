// @vitest-environment node
import { afterEach, describe, expect, it } from "vitest";
import { Page, type Ai, type Options } from "./page";

let page: Page;
const open = async (options?: Options) => (page = await Page.open(options));
const says = (...pairs: string[]): Ai => () => pairs.map((pair) => ({ original: pair.split(">")[0]!, suggestion: pair.split(">")[1]! }));
const grammar = (...pairs: string[]): Ai => () => pairs.map((pair) => ({ original: pair.split(">")[0]!, suggestion: pair.split(">")[1]!, kind: "grammar" as const }));
const typed = "foi muito lonje ";

afterEach(() => page.close());

describe("1. a word is changed on its own once at most", () => {
  it("keeps the first fix when the AI wants another word", async () => {
    await open({ ai: says("longe>distante") });
    await page.type(typed);
    await page.rest(4000);
    await page.type("da casa dele ");
    await page.rest(4000);
    expect(page.text).toBe("foi muito longe da casa dele ");
    expect(page.fixed).toEqual(["lonje>longe"]);
  });

  it("keeps a fix of the AI when it changes its mind", async () => {
    await open({ ai: (text) => [text.includes("mecher") ? { original: "mecher", suggestion: "mexer" } : { original: "mexer", suggestion: "mudar" }] });
    await page.type("vou mecher nisso ");
    await page.rest(3000);
    await page.type("de tarde em casa ");
    await page.rest(4000);
    expect(page.text).toBe("vou mexer nisso de tarde em casa ");
  });
});

it("2. an AI that disagrees with a fix only underlines it", async () => {
  await open({ ai: says("longe>distante") });
  await page.type(typed);
  await page.rest(4000);
  expect(page.underlined).toEqual(["longe>distante"]);
  await page.apply("longe");
  expect(page.text).toBe("foi muito distante ");
});

describe("3. a word taken back is left alone in that text", () => {
  for (const [name, ai] of [["no AI", undefined], ["an AI that wants the same", says("lonje>longe")], ["an AI that wants another", says("lonje>distante")]] as [string, Ai | undefined][]) {
    it(`by the button, with ${name}`, async () => {
      await open(ai ? { ai } : {});
      await page.type(typed);
      await page.undo("longe");
      await page.type("da casa. ele mora lonje mesmo ");
      await page.rest(5000);
      expect(page.text).toBe("foi muito lonje da casa. ele mora lonje mesmo ");
      expect(page.underlined).toEqual([]);
    });

    it(`by the browser's undo, with ${name}`, async () => {
      await open(ai ? { ai } : {});
      await page.type(typed);
      await page.put(typed, "historyUndo");
      await page.type("da casa ");
      await page.rest(5000);
      expect(page.text).toBe("foi muito lonje da casa ");
    });

    it(`by the undo of an editor of its own, with ${name}`, async () => {
      await open(ai ? { ai } : {});
      await page.type(typed);
      await page.put(typed);
      expect(page.text).toBe(typed);
      await page.type("da casa ");
      await page.rest(5000);
      expect(page.text).toBe("foi muito lonje da casa ");
    });

    it(`by erasing it and typing it again, with ${name}`, async () => {
      await open(ai ? { ai } : {});
      await page.type(typed);
      await page.back(6);
      await page.type("lonje da casa ");
      await page.rest(5000);
      expect(page.text).toBe("foi muito lonje da casa ");
      expect(page.underlined).toEqual([]);
    });
  }

  it("even when it is the only word and the field was erased", async () => {
    await open();
    await page.type("lonje ");
    expect(page.text).toBe("longe ");
    await page.back(6);
    await page.type("lonje ");
    await page.rest(2000);
    expect(page.text).toBe("lonje ");
  });

  it("but the same mistake elsewhere is still fixed after one is only typed over", async () => {
    await open();
    await page.type(typed);
    await page.back(6);
    await page.type("perto, mas ela mora lonje ");
    await page.rest(2000);
    expect(page.text).toBe("foi muito perto, mas ela mora longe ");
  });
});

describe("4. that text lasts until the field is emptied", () => {
  it("leaving the field and coming back forgets nothing", async () => {
    await open({ ai: says("lonje>distante") });
    await page.type(typed);
    await page.undo("longe");
    await page.leave();
    await page.type("da casa ");
    await page.rest(5000);
    expect(page.text).toBe("foi muito lonje da casa ");
  });

  it("a message sent starts a new one", async () => {
    await open();
    await page.type(typed);
    await page.undo("longe");
    await page.put("", "");
    await page.type(typed);
    await page.rest(1000);
    expect(page.text).toBe("foi muito longe ");
  });
});

it("4. a message sent by a site that empties the field without an event starts a new one", async () => {
  await open();
  await page.type(typed);
  await page.undo("longe");
  page.field.value = "";
  await page.rest(1500);
  expect(page.fixed.length + page.underlined.length).toBe(0);
  await page.type(typed);
  await page.rest(1000);
  expect(page.text).toBe("foi muito longe ");
});

it("5. always ignoring a fixed word takes it back for good", async () => {
  await open({ ai: says("lonje>distante") });
  await page.type(typed);
  await page.never("longe");
  expect(page.stored.dictionary).toEqual(["lonje"]);
  await page.put("", "");
  await page.type(typed);
  await page.rest(5000);
  expect(page.text).toBe(typed);
  expect(page.underlined).toEqual([]);
});

it("5. always ignoring a word the AI gave with its comma keeps the word alone", async () => {
  await open({ ai: says("xabu,>chabu,") });
  await page.type("deu xabu, e muito ");
  await page.rest(3000);
  await page.never("chabu,");
  expect(page.stored.dictionary).toEqual(["xabu"]);
});

describe("6. what the person settles stays", () => {
  it("a fix they kept", async () => {
    await open({ ai: says("longe>distante") });
    await page.type(typed);
    await page.keep("longe");
    await page.rest(5000);
    expect(page.text).toBe("foi muito longe ");
    expect(page.fixed).toEqual([]);
    expect(page.underlined).toEqual([]);
  });

  it("a word they chose", async () => {
    await open({ ai: (text) => [text.includes("xabu") ? { original: "xabu", suggestion: "chabu", kind: "grammar" } : { original: "chabu", suggestion: "problema" }] });
    await page.type("isso deu xabu ontem ");
    await page.rest(3000);
    await page.apply("xabu");
    await page.type("de noite ");
    await page.rest(5000);
    expect(page.text).toBe("isso deu chabu ontem de noite ");
  });
});

it("6. a decided word stays decided when another is typed right before it", async () => {
  await open({ ai: (text) => [text.includes("xabu") ? { original: "xabu", suggestion: "chabu", kind: "grammar" } : { original: "chabu", suggestion: "problema" }] });
  await page.type("deu xabu ontem ");
  await page.rest(3000);
  await page.apply("xabu");
  await page.move(4);
  await page.type("cada ");
  await page.rest(5000);
  expect(page.text).toBe("deu cada chabu ontem ");
});

it("7. an ignored mistake stays ignored as the sentence goes on", async () => {
  await open({ ai: grammar("fomos>foi") });
  await page.type("a gente fomos la ");
  await page.rest(3000);
  await page.ignore("fomos");
  await page.type("ontem de tarde ");
  await page.rest(5000);
  expect(page.underlined).toEqual([]);
});

it("7. an ignored mistake stays ignored when the AI rewords it", async () => {
  await open({ ai: (text) => [{ original: "fomos", suggestion: text.includes("ontem") ? "foram" : "foi", kind: "grammar" }] });
  await page.type("a gente fomos la ");
  await page.rest(3000);
  await page.ignore("fomos");
  await page.type("ontem de tarde ");
  await page.rest(5000);
  expect(page.underlined).toEqual([]);
});

describe("8. what the person did not type is only underlined", () => {
  for (const ai of [undefined, says("mecher>mexer")]) {
    it(`pasted, ${ai ? "with" : "without"} an AI`, async () => {
      await open(ai ? { ai } : {});
      await page.paste("vou mecher nisso e nao volto");
      await page.type(" tao cedo ");
      await page.rest(5000);
      expect(page.text).toBe("vou mecher nisso e nao volto tão cedo ");
      expect(page.underlined.length).toBeGreaterThan(0);
    });

    it(`there before, ${ai ? "with" : "without"} an AI`, async () => {
      await open({ ...(ai ? { ai } : {}), text: "vou mecher nisso e nao volto" });
      await page.type(" tao cedo ");
      await page.rest(5000);
      expect(page.text).toBe("vou mecher nisso e nao volto tão cedo ");
    });
  }
});

describe("8. what came in some other way is only underlined too", () => {
  const brought = "vou mecher nisso e nao volto";
  const kept = `${brought} tão cedo `;

  it("a paste the site puts in itself", async () => {
    await open();
    page.window.document.dispatchEvent(new page.window.Event("paste", { bubbles: true }));
    page.set(brought, brought.length, "insertText", brought);
    await page.type(" tao cedo ");
    await page.rest(2000);
    expect(page.text).toBe(kept);
  });

  it("a text an undo or a redo brings back", async () => {
    await open({ text: brought });
    await page.put("", "deleteContentBackward");
    await page.put(brought, "historyUndo");
    await page.type(" tao cedo ");
    await page.rest(2000);
    expect(page.text).toBe(kept);
  });

  it("a text the site puts in right before the person types", async () => {
    await open();
    page.field.value = brought;
    page.field.setSelectionRange(brought.length, brought.length);
    await page.type(" tao cedo ");
    await page.rest(2000);
    expect(page.text).toBe(kept);
  });
});

it("9. the same mistake is fixed wherever it is made", async () => {
  await open();
  await page.type("nao sei e nao quero, nao ");
  await page.rest(1000);
  expect(page.text).toBe("não sei e não quero, não ");
});

describe("10. every fix can be taken back until it is settled", () => {
  it("after the text around it changes", async () => {
    await open();
    await page.type(`${typed}de casa. depois eu conto `);
    await page.move(0);
    await page.type("ontem, ");
    await page.rest(1000);
    expect(page.fixed).toEqual(["lonje>longe"]);
    await page.undo("longe");
    expect(page.text).toBe("ontem, foi muito lonje de casa. depois eu conto ");
    expect(page.caret).toBe(7);
  });

  it("but not once the person changes the word", async () => {
    await open();
    await page.type(typed);
    await page.back(1);
    await page.type("s ");
    expect(page.fixed).toEqual([]);
  });
});

describe("11. nothing typed is lost and the caret stays", () => {
  for (const each of [1, 8, 40]) {
    it(`a key every ${each} ms`, async () => {
      await open({ ai: says("cedo>tarde") });
      await page.type("voce nao viu o porblema que eu tive aogra com a maquina de cafe ", each);
      await page.rest(4000);
      expect(page.text).toBe("você não viu o problema que eu tive agora com a máquina de café ");
      expect(page.caret).toBe(page.text.length);
    });
  }

  it("when a correction is applied from the card", async () => {
    await open({ ai: grammar("fomos>foi") });
    await page.type("a gente fomos la ontem ");
    await page.rest(3000);
    await page.apply("fomos");
    expect(page.caret).toBe(page.text.length);
    await page.type("cedo ");
    expect(page.text).toBe("a gente foi la ontem cedo ");
  });
});

describe("what would break the text is not done", () => {
  it("a fix that does not fit in the field", async () => {
    await open();
    page.field.maxLength = 10;
    await page.type("sabe oque ");
    await page.rest(2000);
    expect(page.text).toBe("sabe oque ");
  });

  it("a fix the site turns down, over and over", async () => {
    await open();
    const limit = () => {
      if (page.text.length > 18) page.field.value = "ela sabe bem oque ";
    };
    page.field.addEventListener("input", limit);
    await page.type("ela sabe bem oque ");
    await page.rest(2000);
    let events = 0;
    page.field.addEventListener("input", () => events++);
    await page.rest(6000);
    expect(page.text).toBe("ela sabe bem oque ");
    expect(events).toBe(0);
  });

  it("a letter typed after an undo does not replace the word it left selected", async () => {
    await open();
    await page.type(typed);
    page.field.value = typed;
    page.field.setSelectionRange(10, 15);
    page.field.dispatchEvent(new page.window.InputEvent("input", { bubbles: true, inputType: "historyUndo" }));
    await page.type("da casa ");
    await page.rest(2000);
    expect(page.text).toBe("foi muito lonje da casa ");
  });

  it("fixes go on after a composition whose field went away", async () => {
    await open();
    page.window.document.dispatchEvent(new page.window.Event("compositionstart", { bubbles: true }));
    await page.type(typed);
    await page.rest(1000);
    expect(page.text).toBe("foi muito longe ");
  });
});

it("12. the word at the caret never changes", async () => {
  await open({ ai: says("mecher>mexer") });
  await page.type("vou mecher");
  await page.rest(5000);
  expect(page.text).toBe("vou mecher");
  await page.type(" nisso ");
  await page.rest(5000);
  expect(page.text).toBe("vou mexer nisso ");
});

it("changes nothing with the fixes off", async () => {
  await open({ ai: says("lonje>longe"), stored: { autoFix: false } });
  await page.type("foi muito lonje e nao voltou ");
  await page.rest(5000);
  expect(page.text).toBe("foi muito lonje e nao voltou ");
  expect(page.changes).toEqual([]);
});

describe("without an AI, a word in doubt shows up once the others of its sentence are fixed", () => {
  it("by the person, one by one", async () => {
    await open();
    await page.paste("voce nao viu o porblema do sitema novo ");
    await page.rest(2000);
    expect(page.underlined).toEqual(["voce>você", "nao>não", "porblema>problema"]);
    for (const word of ["voce", "nao", "porblema"]) await page.apply(word);
    await page.rest(2000);
    expect(page.text).toBe("você não viu o problema do sitema novo ");
    expect(page.underlined).toEqual(["sitema>sistema"]);
  });

  it("and a word the person took back stays back", async () => {
    await open();
    await page.type("voce nao viu o porblema do sitema novo ");
    await page.undo("problema");
    await page.rest(6000);
    expect(page.text).toBe("você não viu o porblema do sitema novo ");
    expect(page.underlined).toEqual(["sitema>sistema"]);
  });
});
