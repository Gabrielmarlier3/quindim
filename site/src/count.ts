const address = "/count";
const website = "c1b7f0de-3a94-4e52-9d6b-7a0f5e2c8b31";
const uncountedKey = "quindim-uncounted";
const uncountedAddress = "nao-contar";

export type Place = "top" | "install" | "end";
export type Action = `download-extension:${Place}` | `send-link:${Place}` | "download-android" | "try-typing" | "try-example" | "open-github";

let visit = "";

// Tells whether this browser is left out, which its owner asks for by opening the page once with ?nao-contar.
function uncounted(): boolean {
  try {
    if (new URLSearchParams(location.search).has(uncountedAddress)) localStorage.setItem(uncountedKey, "yes");
    return localStorage.getItem(uncountedKey) !== null;
  } catch {
    return false;
  }
}

// Counts the opening of the page or, with an action, a click on it. Nothing the person types comes through here.
export async function count(action?: Action): Promise<void> {
  if (uncounted()) return;
  const source = new URLSearchParams(location.search).get("utm_source");
  const payload = {
    website,
    hostname: location.hostname,
    url: location.pathname + (source ? `?utm_source=${encodeURIComponent(source)}` : ""),
    referrer: document.referrer,
    language: navigator.language,
    ...(action && { name: action }),
  };
  try {
    const answer = await fetch(address, {
      method: "POST",
      keepalive: true,
      credentials: "omit",
      headers: { "content-type": "application/json", ...(visit && { "x-umami-cache": visit }) },
      body: JSON.stringify({ type: "event", payload }),
    });
    if (answer.ok) visit = ((await answer.json()) as { cache?: string }).cache ?? visit;
  } catch {
    return;
  }
}
