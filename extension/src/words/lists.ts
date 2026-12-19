import { Fixer } from "./fix";
import { Known } from "./known";
import { english, portuguese, type Language } from "./language";
import { tokensOf } from "./tokens";

// The dictionary of misspellings with a single fix, the frequent words of each language, every word of each, and the words that only the person may write.
export interface Lists {
  dictionary: Map<string, string>;
  portuguese: Fixer;
  english: Fixer;
  allPortuguese: Known;
  allEnglish: Known;
  never: Set<string>;
}

const newline = 10;
const tab = 9;
const firstShare = 65;

async function unpack(packed: ArrayBuffer): Promise<Uint8Array> {
  const bytes = new Blob([packed]).stream().pipeThrough(new DecompressionStream("gzip"));
  return new Uint8Array(await new Response(bytes).arrayBuffer());
}

// The words nothing automatic may write, one per line.
export function readNever(text: string): Set<string> {
  return new Set(text.split(/\s+/).filter(Boolean));
}

// Reads the lists gendict wrote, each asked for by its path.
export async function readLists(read: (path: string) => Promise<ArrayBuffer>, never: Set<string>): Promise<Lists> {
  const [entries, ofPortuguese, ofEnglish, allPortuguese, allEnglish] = await Promise.all(
    ["data/dictionary.pack", "data/words.pack", "data/english.pack", "full/portuguese.pack", "full/english.pack"].map(async (path) => unpack(await read(path))),
  ) as [Uint8Array, Uint8Array, Uint8Array, Uint8Array, Uint8Array];
  const dictionary = new Map<string, string>();
  for (const line of new TextDecoder().decode(entries).split("\n")) {
    const cut = line.indexOf("\t");
    if (cut > 0) dictionary.set(line.slice(0, cut), line.slice(cut + 1));
  }
  return {
    dictionary,
    portuguese: fixerOf(portuguese, ofPortuguese, never),
    english: fixerOf(english, ofEnglish, never),
    allPortuguese: new Known(allPortuguese),
    allEnglish: new Known(allEnglish),
    never,
  };
}

// Reads the frequent words of a language and those to leave alone, each written as what it adds to the one before.
function fixerOf(language: Language, bytes: Uint8Array, never: Set<string>): Fixer {
  const text = new TextDecoder();
  const frequent = new Map<string, number>();
  const others = new Set<string>();
  const word = new Uint8Array(256);
  for (let start = 0; start < bytes.length; ) {
    let length = bytes[start]! - firstShare;
    let quarters = -1;
    let at = start + 1;
    for (; bytes[at] !== newline; at++) {
      const byte = bytes[at]!;
      if (quarters >= 0) quarters = quarters * 10 + byte - 48;
      else if (byte === tab) quarters = 0;
      else word[length++] = byte;
    }
    const read = text.decode(word.subarray(0, length));
    if (quarters >= 0) frequent.set(read, quarters);
    else others.add(read);
    start = at + 1;
  }
  return new Fixer(language, frequent, others, never);
}

// Whether putting a suggestion in place of a text would write a word that only the person may write: one of the list that the text does not have.
export function writesNever(never: ReadonlySet<string>, original: string, suggestion: string): boolean {
  const had = new Set(tokensOf(original).map((token) => token.word));
  return tokensOf(suggestion).some((token) => never.has(token.word) && !had.has(token.word));
}
