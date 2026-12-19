const edgeEnds = 1;
const edgeLast = 2;
const letterShift = 2;
const letterMask = 63;
const nextShift = 8;

// Every word of a language, as a graph: an edge has the place of those that follow it, its letter, if it is the last of its node and if a word ends there.
export class Known {
  private readonly codes = new Map<number, number>();
  private readonly edges: Uint32Array;
  private readonly root: number;

  // Reads what gendict wrote: the alphabet in a line, then each edge as a byte with its letter and marks and how far back the edges that go on from it are.
  constructor(bytes: Uint8Array) {
    let at = bytes.indexOf(10) + 1;
    for (const letter of new TextDecoder().decode(bytes.subarray(0, at - 1))) this.codes.set(letter.codePointAt(0)!, this.codes.size);
    const edges = new Uint32Array((bytes.length - at) / 2 + 1);
    let size = 1;
    let start = 1;
    let root = 0;
    while (at < bytes.length) {
      const head = bytes[at++]!;
      let back = 0;
      for (let shift = 0; ; shift += 7) {
        const byte = bytes[at++]!;
        back += (byte & 127) * 2 ** shift;
        if (byte < 128) break;
      }
      edges[size++] = ((back > 0 ? start - back : 0) << nextShift) | head;
      if (head & edgeLast) [root, start] = [start, size];
    }
    this.edges = edges.slice(0, size);
    this.root = root;
  }

  // Walks a word down the graph and returns its last edge, or 0.
  private follow(word: string): number {
    let at = this.root;
    let edge = 0;
    for (const letter of word) {
      const code = this.codes.get(letter.codePointAt(0)!);
      if (code === undefined || at === 0) return 0;
      while (((this.edges[at]! >> letterShift) & letterMask) !== code) {
        if (this.edges[at]! & edgeLast) return 0;
        at++;
      }
      edge = this.edges[at]!;
      at = edge >>> nextShift;
    }
    return edge;
  }

  has(word: string): boolean {
    return (this.follow(word) & edgeEnds) !== 0;
  }

  // Whether some word of the language begins so.
  begins(word: string): boolean {
    return this.follow(word) !== 0;
  }
}
