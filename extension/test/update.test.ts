// @vitest-environment node
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { newer } from "../src/shared/update";

const hour = 60 * 60 * 1000;
let stored: Record<string, unknown>;
let session: Record<string, unknown>;
let installType: string;
let answer: () => Response | Promise<Response>;
const fetched = vi.fn();
const reload = vi.fn();

const release = (tag: unknown) => () => Response.json({ tag_name: tag });
// A service worker that just woke up, with nothing in memory.
const wake = async () => {
  vi.resetModules();
  return import("../src/shared/update");
};

beforeEach(() => {
  vi.useFakeTimers({ now: 1_800_000_000_000, toFake: ["Date"] });
  stored = {};
  session = {};
  installType = "development";
  answer = release("v0.8.0");
  fetched.mockClear();
  reload.mockClear();
  Object.assign(chrome, {
    management: { getSelf: async () => ({ installType }) },
    runtime: { getManifest: () => ({ version: "0.7.0" }), reload },
    storage: {
      session: { get: async () => session, set: async (items: object) => void Object.assign(session, items) },
      local: {
        get: async (keys: string[]) => Object.fromEntries(keys.filter((key) => key in stored).map((key) => [key, stored[key]])),
        set: async (items: object) => void Object.assign(stored, items),
        remove: async (key: string) => void delete stored[key],
      },
    },
  });
  vi.stubGlobal("fetch", async (url: string, options: RequestInit) => {
    fetched(url, options);
    return answer();
  });
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

it("tells which version came later", () => {
  expect(newer("0.8.0", "0.7.0")).toBe(true);
  expect(newer("0.10.0", "0.9.9")).toBe(true);
  expect(newer("1.0.0", "0.99.0")).toBe(true);
  expect(newer("0.7.0", "0.7.0")).toBe(false);
  expect(newer("0.7.0", "0.7.1")).toBe(false);
  expect(newer("0.9.9", "0.10.0")).toBe(false);
});

describe("looks for a new version", () => {
  it("and tells of it once", async () => {
    const update = await wake();
    expect(await update.available()).toBeNull();
    await update.lookForUpdate();
    expect(await update.available()).toBe("0.8.0");
    expect(await update.unseen()).toBe(true);
    await update.noteSeen("0.8.0");
    expect(await update.unseen()).toBe(false);
    expect(await update.available()).toBe("0.8.0");
    stored.updateLatest = "0.9.0";
    expect(await update.unseen()).toBe(true);
  });

  it("sending nothing of the person", async () => {
    await (await wake()).lookForUpdate();
    const [url, options] = fetched.mock.calls[0]!;
    expect(url).toBe("https://api.github.com/repos/Gabrielmarlier3/quindim/releases/latest");
    expect(options).toMatchObject({ credentials: "omit", cache: "no-store" });
    expect(options).not.toHaveProperty("headers");
    expect(options).not.toHaveProperty("body");
  });

  it("once in twelve hours, however many times it wakes up", async () => {
    for (let i = 0; i < 30; i++) {
      const update = await wake();
      await Promise.all([update.lookForUpdate(), update.lookForUpdate()]);
      vi.setSystemTime(Date.now() + 0.39 * hour);
    }
    expect(fetched).toHaveBeenCalledTimes(1);
    vi.setSystemTime(Date.now() + hour);
    await (await wake()).lookForUpdate();
    expect(fetched).toHaveBeenCalledTimes(2);
  });

  it("also when it never goes to sleep", async () => {
    const update = await wake();
    for (let i = 0; i < 49; i++) {
      await update.lookForUpdate();
      vi.setSystemTime(Date.now() + hour / 2);
    }
    expect(fetched).toHaveBeenCalledTimes(3);
  });

  it("again in an hour when there was no answer", async () => {
    answer = () => Promise.reject(new TypeError("offline"));
    await expect((await wake()).lookForUpdate()).rejects.toThrow();
    vi.setSystemTime(Date.now() + 0.5 * hour);
    await (await wake()).lookForUpdate();
    expect(fetched).toHaveBeenCalledTimes(1);
    answer = release("v0.8.0");
    vi.setSystemTime(Date.now() + 0.6 * hour);
    const update = await wake();
    await update.lookForUpdate();
    expect(await update.available()).toBe("0.8.0");
  });

  it("when the clock was set back", async () => {
    stored.updateNext = Date.now() + 400 * 24 * hour;
    await (await wake()).lookForUpdate();
    expect(fetched).toHaveBeenCalledTimes(1);
  });

  it.each([["0.8.0"], ["v0.8"], ["v0.8.0-beta"], ["<b>v9.9.9</b>"], ["v0.8.0\nv9.9.9"], [null], [12]])("and takes %j for no answer", async (tag) => {
    answer = release(tag);
    const update = await wake();
    await update.lookForUpdate();
    expect(stored.updateLatest).toBeUndefined();
    expect(await update.available()).toBeNull();
  });

  it("and takes an error of GitHub for no answer", async () => {
    answer = () => Response.json({ tag_name: "v0.8.0" }, { status: 403 });
    await (await wake()).lookForUpdate();
    expect(stored.updateLatest).toBeUndefined();
  });
});

describe("never asks", () => {
  it("in an install the browser updates", async () => {
    installType = "normal";
    stored.updateLatest = "0.8.0";
    const update = await wake();
    await update.lookForUpdate();
    expect(fetched).not.toHaveBeenCalled();
    expect(await update.available()).toBeNull();
  });

  it("when the person turned the notice off", async () => {
    stored.updates = false;
    stored.updateLatest = "0.8.0";
    const update = await wake();
    await update.lookForUpdate();
    expect(fetched).not.toHaveBeenCalled();
    expect(await update.available()).toBeNull();
  });
});

it.each(["0.7.0", "0.6.1"])("says nothing when the latest is %s", async (latest) => {
  stored.updateLatest = latest;
  const update = await wake();
  expect(await update.available()).toBeNull();
  expect(await update.unseen()).toBe(false);
});

it("tells how a reload went, only once", async () => {
  const update = await wake();
  expect(await update.reloaded()).toBeNull();
  await update.reloadFromFolder();
  expect(reload).toHaveBeenCalledTimes(1);
  expect(await update.reloaded()).toBeNull();
  session = {};
  expect(await update.reloaded()).toBe("same");
  expect(await update.reloaded()).toBeNull();
  stored.updateFrom = "0.6.1";
  expect(await update.reloaded()).toBe("updated");
});
