export interface MixUp {
  typed: number[];
  meant: number[];
}

// What the search for a fix must know of a language; a strict one undoes a mix-up only alone, in a long word and not at its end.
export interface Language {
  mixUps: MixUp[];
  alone: string;
  growths: string[];
  closings: string[];
  strict: boolean;
  compound: boolean;
  beginnings: string[];
  endings: string[];
}

export const codes = (text: string): number[] => Array.from(text, (letter) => letter.codePointAt(0)!);

function language(pairs: string, alone: string, growths: string, closings: string[], strict: boolean, compound: boolean, beginnings = "", endings = ""): Language {
  const mixUps = pairs.split(/\s+/).map((pair) => {
    const [typed, meant] = pair.split(">").map(codes) as [number[], number[]];
    return { typed, meant };
  });
  return { mixUps, alone, growths: growths.split(" "), closings, strict, compound, beginnings: beginnings.split(" "), endings: endings.split(" ") };
}

export const portuguese = language(
  `ch>x x>ch ss>c c>ss sc>c c>sc xc>c c>xc ss>sc sc>ss s>ss ss>s s>c c>s lh>li li>lh nh>ni ni>nh ph>f am>ao ao>am on>ao
  o>ou ou>o e>ei ei>e k>qu k>c qu>k w>u u>l l>u g>gu gu>g j>g g>j z>s s>z x>z z>x m>n n>m hu>u u>hu i>e e>i o>u u>o x>s s>x y>i`,
  "aeoé",
  "zinho zinha zinhos zinhas inho inha inhos inhas ao oes ona onas issimo issima issimos issimas mente",
  ["", "a", "o", "e", "as", "os"],
  false,
  false,
);

export const english = language(
  `ie>ei ei>ie a>e e>a e>i i>e a>i i>a o>a a>o o>e e>o o>u u>o ea>ee ee>ea ou>o o>ou c>s s>c k>c c>k ck>k k>ck c>ck s>z z>s f>ph ph>f sh>ch ch>sh
  t>s s>t y>i i>y ey>y y>ey w>wh wh>w j>g g>j ks>x cs>x x>cs er>or or>er er>re re>er sc>c c>sc gh>f f>gh qu>kw kw>qu`,
  "ai",
  "ish ness less like wise proof free",
  [""],
  true,
  true,
  "re de un non over out pre anti multi co sub super mis",
  "s es ed er ers ing y able ly",
);
