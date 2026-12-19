import { element, icon, icons } from "../shared/dom";
import { policyPage } from "../shared/helper";
import { localizePage, t } from "../shared/i18n";
import { loadSettings, saveSettings } from "../shared/settings";
import { followTheme } from "../shared/theme";

const autoFix = document.getElementById("auto-fix") as HTMLButtonElement;

followTheme();
localizePage();
document.title = t("welcome_title");
(document.getElementById("privacy") as HTMLAnchorElement).href = policyPage();
(document.getElementById("points") as HTMLElement).append(
  ...["welcome_green", "welcome_red", "welcome_pin"].map((key) => {
    const item = element("li");
    item.append(icon(icons.check, 16, 2.4), element("span", "", t(key)));
    return item;
  }),
);

async function show(): Promise<void> {
  autoFix.setAttribute("aria-checked", String((await loadSettings()).autoFix));
}

autoFix.addEventListener("click", () => {
  void saveSettings({ autoFix: autoFix.getAttribute("aria-checked") !== "true" }).then(show);
});
chrome.storage.onChanged.addListener((changes) => {
  if (changes.autoFix) void show();
});
void show();
(document.getElementById("try") as HTMLTextAreaElement).focus();
