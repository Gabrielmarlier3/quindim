import { Fixer } from "./fix";
import { tokensOf } from "./tokens";

// The dictionary of misspellings with a single fix, the frequent words, and the words that only the person may write.
export interface Lists {
  dictionary: Map<string, string>;
  fixer: Fixer;
  never: Set<string>;
}

const newline = 10;
const tab = 9;
const firstShare = 65;

async function unpack(packed: ArrayBuffer): Promise<Uint8Array> {
  const lines = new Blob([packed]).stream().pipeThrough(new DecompressionStream("gzip"));
  return new Uint8Array(await new Response(lines).arrayBuffer());
}

// The words nothing automatic may write, one per line.
export function readNever(text: string): Set<string> {
  return new Set(text.split(/\s+/).filter(Boolean));
}

// Reads the lists gendict wrote. In words.pack each word is how many bytes it shares with the one before, as a letter from A on, the rest of it and, for a
// frequent one, how often it is used, in quarters of a power of two.
export async function readLists(dictionaryPack: ArrayBuffer, wordsPack: ArrayBuffer, never: Set<string>): Promise<Lists> {
  const text = new TextDecoder();
  const dictionary = new Map<string, string>();
  for (const line of text.decode(await unpack(dictionaryPack)).split("\n")) {
    const cut = line.indexOf("\t");
    if (cut > 0) dictionary.set(line.slice(0, cut), line.slice(cut + 1));
  }
  const frequent = new Map<string, number>();
  const others = new Set<string>();
  const bytes = await unpack(wordsPack);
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
  return { dictionary, fixer: new Fixer(frequent, others, never), never };
}

// Whether putting a suggestion in place of a text would write a word that only the person may write: one of the list that the text does not have.
export function writesNever(never: ReadonlySet<string>, original: string, suggestion: string): boolean {
  const had = new Set(tokensOf(original).map((token) => token.word));
  return tokensOf(suggestion).some((token) => never.has(token.word) && !had.has(token.word));
}
