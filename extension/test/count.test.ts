import { afterEach, beforeEach, expect, it, vi } from "vitest";

const sent = vi.fn<(address: string, request: RequestInit) => Promise<Response>>();
const bodies = () => sent.mock.calls.map(([, request]) => JSON.parse(request.body as string) as { type: string; payload: Record<string, string> });
const load = async () => (await import("../../site/src/count")).count;

beforeEach(() => {
  vi.resetModules();
  localStorage.clear();
  history.replaceState(null, "", "/");
  sent.mockReset().mockImplementation(async () => Response.json({ cache: "visit-token" }));
  vi.stubGlobal("fetch", sent);
});

afterEach(() => vi.unstubAllGlobals());

it("sends only the fields the privacy policy names", async () => {
  await (await load())("download-android");
  expect(sent.mock.calls[0]![0]).toBe("/count");
  expect(bodies()).toEqual([{ type: "event", payload: {
    website: expect.any(String), hostname: "localhost", url: "/", referrer: "", language: navigator.language, name: "download-android",
  } }]);
});

it("leaves out of the address everything but the source", async () => {
  history.replaceState(null, "", "/?utm_source=linkedin&fbclid=someone&q=text");
  await (await load())();
  expect(bodies()[0]!.payload.url).toBe("/?utm_source=linkedin");
  expect(bodies()[0]!.payload).not.toHaveProperty("name");
});

it("keeps the clicks in the visit that began with the page", async () => {
  const count = await load();
  await count();
  await count("try-example");
  expect(sent.mock.calls.map(([, request]) => (request.headers as Record<string, string>)["x-umami-cache"])).toEqual([undefined, "visit-token"]);
});

it("stops counting a browser for good once it opens the page with ?nao-contar", async () => {
  history.replaceState(null, "", "/?nao-contar");
  await (await load())();
  history.replaceState(null, "", "/");
  await (await load())("download-extension:top");
  expect(sent).not.toHaveBeenCalled();
});

it("never disturbs the page when the count is out", async () => {
  sent.mockRejectedValue(new TypeError("offline"));
  await expect((await load())("open-github")).resolves.toBeUndefined();
});
