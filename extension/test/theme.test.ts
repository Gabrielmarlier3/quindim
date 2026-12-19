// @vitest-environment node
/// <reference types="node" />
import { readFileSync } from "node:fs";
import { expect, it } from "vitest";
import { overlayCss } from "../src/content/styles";
import { darkMedia } from "../src/shared/theme";

it("wears the dark colors with the browser, always or never", () => {
  expect(darkMedia("auto")).toBe("(prefers-color-scheme: dark)");
  expect(darkMedia("dark")).toBe("all");
  expect(darkMedia("light")).toBe("not all");
});

it("keeps every dark color where the choice reaches it", () => {
  expect(overlayCss).not.toContain("prefers-color-scheme");
  expect(readFileSync("static/ui.css", "utf8")).not.toContain("prefers-color-scheme");
});
