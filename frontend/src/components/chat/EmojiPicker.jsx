import { useEffect, useLayoutEffect, useRef, useState } from "react";

const CATEGORIES = [
  { key: "smile", label: "Mặt cười", list: ["😀", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂", "🙃", "😉", "😊", "😇", "🥰", "😍", "🤩", "😘", "😗", "😚", "😋", "😜", "🤪", "🤨", "🧐", "🤓", "😎", "🥳", "😏", "😴", "🤤", "🥺", "😢", "😭"] },
  { key: "gestures", label: "Cử chỉ", list: ["👍", "👎", "👌", "✌️", "🤞", "🤙", "👋", "🤟", "👏", "🙌", "🤝", "💪", "🙏", "✊", "🤛", "🤜"] },
  { key: "hearts", label: "Tim & cảm xúc", list: ["❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "💔", "❣️", "💕", "💞", "💓", "💗", "💖", "💘", "💝", "✨"] },
  { key: "animals", label: "Động vật", list: ["🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼", "🐨", "🐯", "🦁", "🐮", "🐷", "🐸", "🐵", "🐔", "🐧", "🦆"] },
  { key: "food", label: "Thức ăn", list: ["🍏", "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇", "🍓", "🍒", "🍑", "🥭", "🍍", "🥥", "🥝", "🍅", "🍜", "☕"] },
  { key: "activity", label: "Hoạt động", list: ["⚽", "🏀", "🏈", "⚾", "🎾", "🏐", "🏓", "🏸", "🎯", "🎮", "🎲", "🎸", "🎧", "🎤", "🎬", "🎨", "🏆", "🚀"] },
  { key: "objects", label: "Đồ vật", list: ["📱", "💻", "⌨️", "🖥️", "🖨️", "📷", "🔌", "🔋", "💾", "📂", "📁", "📄", "✏️", "📌", "📝", "🔍", "🔒", "💡"] },
  { key: "symbols", label: "Biểu tượng", list: ["✅", "❌", "⭐", "🔥", "🎉", "🎊", "⚙️", "⚠️", "❗", "❓", "➕", "➖", "❇️", "♻️", "🆚", "🔝", "💯", "💤"] },
];

export default function EmojiPicker({ anchorRef, onPick, onClose }) {
  const popRef = useRef(null);
  const [catIndex, setCatIndex] = useState(0);
  const [pos, setPos] = useState({ left: 24, top: 0 });

  useLayoutEffect(() => {
    const anchor = anchorRef?.current;
    const pop = popRef.current;
    if (!anchor || !pop) return;
    const rect = anchor.getBoundingClientRect();
    const height = pop.offsetHeight || 300;
    const width = pop.offsetWidth || 320;
    const left = Math.max(8, Math.min(window.innerWidth - width - 8, rect.left - 40));
    const top = Math.max(8, rect.top - height - 8);
    setPos({ left, top });
  }, [anchorRef, catIndex]);

  useEffect(() => {
    function outside(e) {
      if (!popRef.current || popRef.current.contains(e.target) || anchorRef?.current?.contains(e.target)) return;
      onClose();
    }
    function onKey(e) {
      if (e.key === "Escape") { e.preventDefault(); onClose(); }
    }
    document.addEventListener("pointerdown", outside, true);
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("pointerdown", outside, true);
      document.removeEventListener("keydown", onKey);
    };
  }, [onClose, anchorRef]);

  const category = CATEGORIES[catIndex];

  return (
    <div ref={popRef} className="u077-pop" role="dialog" aria-label="Chọn emoji để thả vào tin nhắn" style={{ left: pos.left, top: pos.top }}>
      <div className="u077-cats" aria-label="Nhóm emoji">
        {CATEGORIES.map((category, i) => (
          <button
            key={category.key}
            type="button"
            aria-selected={i === catIndex}
            aria-label={category.label}
            title={category.label}
            className="u077-cat"
            onClick={() => setCatIndex(i)}
          >
            {category.list[0]}
          </button>
        ))}
      </div>
      <div className="u077-grid" aria-label={`Emoji nhóm ${category.label}`}>
        {category.list.map((emoji) => (
          <button
            key={emoji}
            type="button"
            tabIndex={-1}
            className="u077-e"
            onClick={() => onPick(emoji)}
          >
            {emoji}
          </button>
        ))}
      </div>
      <div className="u077-foot">Bấm vào emoji để thả vào ô nhập tin nhắn · Esc để đóng</div>
    </div>
  );
}
