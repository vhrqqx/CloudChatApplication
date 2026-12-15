import { useLayoutEffect, useRef } from "react";
import { createPortal } from "react-dom";

const choices = ["❤️", "😂", "😮", "😢", "😡", "👍", "👎", "🎉", "🙏", "😍", "👏", "🔥"];

export default function ReactionPicker({ anchor, selected, onPick, onClose }) {
  const ref = useRef(null);
  useLayoutEffect(() => {
    const panel = ref.current;
    const log = anchor.closest('[role="log"]');
    if (!log) { onClose(); return; }
    function position() {
      const area = log.getBoundingClientRect();
      const button = anchor.getBoundingClientRect();
      const bubble = anchor.closest("[data-message-id]").getBoundingClientRect();
      const left = Math.max(area.left, 0) + 6;
      const right = Math.min(area.right, window.innerWidth) - 6;
      const top = Math.max(area.top, 0) + 6;
      const bottom = Math.min(area.bottom, window.innerHeight) - 6;
      panel.style.maxWidth = Math.max(0, right - left) + "px";
      panel.style.maxHeight = Math.max(0, bottom - top) + "px";
      const x = button.left + (button.width - panel.offsetWidth) / 2;
      const above = bubble.top - panel.offsetHeight - 6;
      const below = bubble.bottom + 6;
      const preferred = above >= top ? above : below + panel.offsetHeight <= bottom ? below : button.bottom + 6;
      panel.style.left = Math.max(left, Math.min(x, right - panel.offsetWidth)) + "px";
      panel.style.top = Math.max(top, Math.min(preferred, bottom - panel.offsetHeight)) + "px";
    }
    function outside(e) {
      if (!panel.contains(e.target) && !anchor.contains(e.target)) onClose();
    }
    function escape(e) {
      if (e.key === "Escape") { onClose(); anchor.focus({ preventScroll: true }); }
    }
    position();
    (panel.querySelector('[aria-pressed="true"]') ?? panel.querySelector("button"))?.focus({ preventScroll: true });
    const observer = new ResizeObserver(position);
    observer.observe(log);
    log.addEventListener("scroll", onClose);
    document.addEventListener("pointerdown", outside, true);
    document.addEventListener("focusin", outside);
    document.addEventListener("keydown", escape);
    return () => {
      observer.disconnect();
      log.removeEventListener("scroll", onClose);
      document.removeEventListener("pointerdown", outside, true);
      document.removeEventListener("focusin", outside);
      document.removeEventListener("keydown", escape);
    };
  }, [anchor, onClose]);

  return createPortal(
    <div ref={ref} className="reaction-picker" role="dialog" aria-label="Chọn cảm xúc">
      {choices.map((emoji) => (
        <button key={emoji} type="button" aria-label={`Thả ${emoji}`} aria-pressed={selected === emoji}
          onClick={() => { anchor.focus({ preventScroll: true }); onPick(emoji); }}>{emoji}</button>
      ))}
    </div>, document.body
  );
}
