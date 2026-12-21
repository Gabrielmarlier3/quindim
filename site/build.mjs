import { createHash } from "node:crypto";
import { cpSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { dirname } from "node:path";
import { fileURLToPath } from "node:url";

process.chdir(dirname(fileURLToPath(import.meta.url)));
const require = createRequire(new URL("../extension/package.json", import.meta.url));
const { build, buildSync } = require("esbuild");
const { marked } = await import(require.resolve("marked"));

const origin = "https://quindim.marliere.dev";
const repository = "https://github.com/Gabrielmarlier3/quindim";
const read = (path) => readFileSync(path, "utf8");
const digest = (...parts) => parts.reduce((hash, part) => hash.update(part), createHash("sha256")).digest("hex").slice(0, 10);

// Changes a file of the extension on its way into the page, and fails when what it looks for is gone.
function rewrite(path, ...changes) {
  return {
    name: `rewrite ${path}`,
    setup: (b) => b.onLoad({ filter: new RegExp(`extension/src/${path.replace(".", "\\.")}$`) }, (file) => {
      const contents = changes.reduce((source, [from, to]) => {
        if (!source.includes(from)) throw new Error(`${path} no longer has ${from}`);
        return source.replace(from, to);
      }, read(file.path));
      return { contents, loader: "ts" };
    }),
  };
}

rmSync("dist", { recursive: true, force: true });
mkdirSync("dist", { recursive: true });
cpSync("static", "dist", { recursive: true });

const folders = ["data", "full"];
const files = `words/${digest(...folders.flatMap((folder) => readdirSync(`../lists/${folder}`).sort().map((file) => readFileSync(`../lists/${folder}/${file}`))))}/`;
for (const folder of folders) cpSync(`../lists/${folder}`, `dist/${files}lists/${folder}`, { recursive: true });

const target = ["chrome109", "firefox125", "safari16.4"];
const common = { bundle: true, minify: true, metafile: true, logLevel: "warning", outdir: "dist/js", entryNames: "[name]-[hash]", target };
const nameOf = ({ metafile: { outputs } }, entry) => Object.keys(outputs).find((path) => outputs[path].entryPoint === entry).replace("dist", "");
const early = nameOf(await build({ ...common, entryPoints: { early: "src/early.ts" }, format: "iife" }), "src/early.ts");
const page = nameOf(await build({
  ...common,
  entryPoints: { page: "src/page.ts" }, splitting: true, format: "esm", chunkNames: "[name]-[hash]",
  define: { LISTS: JSON.stringify(files) },
  plugins: [
    rewrite("content/overlay.ts", ['"proofreader-overlay"', '"quindim-demo"']),
    rewrite("content/styles.ts", ["export const overlayCss = `", "export const overlayCss = `\n.foot { display: none !important; }"]),
  ],
}), "src/page.ts");

const { outputFiles: [style] } = buildSync({ entryPoints: ["static/css/quindim.css"], bundle: true, minify: true, write: false, external: ["/fonts/*"], target });
const css = `/css/quindim-${digest(style.contents)}.css`;
rmSync("dist/css/quindim.css");
writeFileSync(`dist${css}`, style.contents);

const cover = `/img/previa-${digest(readFileSync("static/img/previa.png"))}.png`;
cpSync("static/img/previa.png", `dist${cover}`);

const escape = (text) => text.replaceAll("&", "&amp;").replaceAll('"', "&quot;").replaceAll("<", "&lt;");
const shell = read("parts/shell.html");

// Writes a page of the site: what is its own inside what all of them share.
function write(file, { title, description, path, body, extra = "" }) {
  const values = {
    title: escape(title), description: escape(description), address: origin + path, body, extra,
    top: read("parts/top.html"), foot: read("parts/foot.html"), css, cover: origin + cover, early, page,
  };
  const html = shell.replace(/\{\{(\w+)\}\}/g, (_, name) => values[name]);
  mkdirSync(dirname(`dist/${file}`), { recursive: true });
  writeFileSync(`dist/${file}`, html);
}

// Turns a document of the repository into the body of a page, with its images served from here and its links leading back to the repository.
function article(markdown) {
  const html = marked.parse(markdown)
    .replace(/src="docs\/images\/pt-BR\/([^"]+)"/g, (_, name) => {
      mkdirSync("dist/img/guia", { recursive: true });
      cpSync(`../docs/images/pt-BR/${name}`, `dist/img/guia/${name}`);
      return `loading="lazy" src="/img/guia/${name}"`;
    })
    .replace(/href="(?!https?:|#|mailto:|\/)([^"]+)"/g, (_, path) => `href="${repository}/blob/main/${path}"`)
    .replace(/<table>[\s\S]*?<\/table>/g, (table) => `<div class="q-scroll">${table}</div>`);
  return `<main class="q-wrap q-doc">\n${html}</main>\n`;
}

// Takes a section of a document, from its heading to the next of the same level, with the headings one level up.
function section(markdown, heading) {
  const from = markdown.indexOf(`\n## ${heading}\n`);
  if (from < 0) throw new Error(`no section "${heading}"`);
  const to = markdown.indexOf("\n## ", from + 4);
  return markdown.slice(from + 1, to).replace(/^#(#+ )/gm, "$1");
}

const about = {
  "@context": "https://schema.org", "@type": "SoftwareApplication", name: "Quindim", url: `${origin}/`, inLanguage: "pt-BR",
  applicationCategory: "BrowserApplication", operatingSystem: "Windows, Linux, macOS, Android", softwareVersion: read("../VERSION").trim(),
  description: "Extensão gratuita que corrige acentos e erros de digitação enquanto você escreve, em português e inglês.",
  downloadUrl: `${repository}/releases/latest`, license: `${repository}/blob/main/LICENSE`, isAccessibleForFree: true,
  offers: { "@type": "Offer", price: "0", priceCurrency: "BRL" }, author: { "@type": "Person", name: "Gabriel Marliere de Souza", url: "https://marliere.dev" },
};
write("index.html", {
  title: "Quindim: corrige acentos e digitação enquanto você escreve", path: "/", body: read("pages/index.html"),
  description: "Extensão gratuita para Chrome, Edge, Brave e Vivaldi. Acerta acentos e erros de digitação na hora, em português e inglês, sem enviar nada do que você digita. Teste sem instalar.",
  extra: `<script type="application/ld+json">${JSON.stringify(about)}</script>\n`,
});
write("privacidade/index.html", {
  title: "Política de privacidade · Quindim", path: "/privacidade/", description: "O que o Quindim lê, o que fica no seu computador e o que nunca é enviado.",
  body: article(read("../PRIVACY.pt-BR.md").replace(/^\[English\].*\n/m, "")),
});
write("gramatica-com-ia/index.html", {
  title: "Gramática também, com a sua IA · Quindim", path: "/gramatica-com-ia/", description: "Como conectar ao Quindim a IA que você já assina, para conferir também gramática e pontuação.",
  body: article(section(read("../README.pt-BR.md"), "Gramática também, com a sua IA")),
});

const { outputFiles: [credited] } = buildSync({ entryPoints: ["../extension/src/shared/credits.ts"], format: "esm", write: false });
const { credits } = await import(`data:text/javascript;base64,${Buffer.from(credited.contents).toString("base64")}`);
cpSync("../lists/data/LICENSES.txt", "dist/licencas/listas-de-palavras.txt");
write("licencas/index.html", {
  title: "Licenças · Quindim", path: "/licencas/", description: "A licença do Quindim e as das obras que ele usa.",
  body: article([
    "# Licenças", `O código do Quindim é aberto, com a licença MIT. Você pode usar, copiar e mudar. [Ver o código no GitHub](${repository}).`,
    "## Listas de palavras", "As correções sem IA vêm de listas feitas a partir destas obras, cada uma com a própria licença:",
    credits.map(({ name, page, by, license }) => `- [${name}](${page}), de ${by}: ${license}`).join("\n"),
    "[Textos completos das licenças das listas](/licencas/listas-de-palavras.txt) (em inglês).",
    "## Fonte", "Esta página usa a [Inter](https://rsms.me/inter/), de Rasmus Andersson, com a [SIL Open Font License](/fonts/OFL.txt).",
    "## Licença MIT", "```\n" + read("../LICENSE").trim() + "\n```",
  ].join("\n\n")),
});
write("404.html", {
  title: "Página não encontrada · Quindim", path: "/", description: "Esta página não existe.",
  body: article('# Esta página não existe\n\nO endereço pode estar errado ou ter mudado.\n\n<p class="q-ctas"><a class="q-btn q-pri" href="/">Ir para o início</a></p>'),
});
console.log("built site/dist");
