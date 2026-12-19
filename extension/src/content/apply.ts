import { isTextControl, type Field } from "./fields";
import { EditableModel } from "./text-model";

// The selection of the document or shadow tree a field is in.
export function selectionOf(el: Element): Selection | null {
  const root = el.getRootNode() as Node & { getSelection?: () => Selection | null };
  return root.getSelection?.() ?? el.ownerDocument.getSelection();
}

// Replaces [at, until) of a textarea or input the way typing would, so undo and page frameworks see it, unless it would not fit in the field.
export function replaceInControl(el: HTMLTextAreaElement | HTMLInputElement, at: number, until: number, text: string): boolean {
  if (el.maxLength >= 0 && el.value.length - (until - at) + text.length > el.maxLength) return false;
  el.focus();
  el.setSelectionRange(at, until);
  const typed = document.execCommand("insertText", false, text);
  if (typed && el.value.slice(at, at + text.length) === text) return true;
  el.setRangeText(text, at, until, "end");
  el.dispatchEvent(new InputEvent("input", { bubbles: true, inputType: "insertReplacementText", data: text }));
  return el.value.slice(at, at + text.length) === text;
}

// Replaces [at, until) of a contenteditable host by selecting it and typing over it; an editor that keeps its own selection is told of it, and Slate, its own text, is asked for the change.
export function replaceInEditable(model: EditableModel, at: number, until: number, text: string): boolean {
  const range = model.range(at, until);
  const selection = selectionOf(model.root);
  if (!range || !selection) return false;
  if (model.root.hasAttribute("data-slate-editor")) {
    const asked = new InputEvent("beforeinput", { bubbles: true, cancelable: true, inputType: "insertText", data: text, targetRanges: [new StaticRange(range)] });
    return !model.root.dispatchEvent(asked);
  }
  model.root.focus();
  selection.removeAllRanges();
  selection.addRange(range);
  model.root.ownerDocument.dispatchEvent(new Event("selectionchange"));
  if (text === "") return document.execCommand("delete", false);
  return document.execCommand("insertText", false, text);
}

// Puts a collapsed caret at an offset of the text of a field.
export function placeCaret(el: Field, at: number): void {
  if (isTextControl(el)) {
    el.setSelectionRange(at, at);
    return;
  }
  const range = new EditableModel(el).caret(at);
  const selection = selectionOf(el);
  if (!range || !selection) return;
  selection.removeAllRanges();
  selection.addRange(range);
}
