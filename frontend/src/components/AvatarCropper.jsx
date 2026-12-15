import { useEffect, useRef } from "react";
import { Minus, Plus, ArrowCounterClockwise } from "@phosphor-icons/react";
import { cropRect, initialCrop, moveCrop } from "../lib/avatarCrop.js";

function gesture(points) {
  const [a, b = a] = [...points.values()];
  return { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2, distance: Math.hypot(a.x - b.x, a.y - b.y) };
}

export default function AvatarCropper({ image, crop, setCrop }) {
  const frame = useRef(null);
  const pointers = useRef(new Map());
  const { left, top, size } = cropRect(image, crop);

  function move(event) {
    const active = pointers.current;
    if (!active.has(event.pointerId)) return;
    const before = gesture(active);
    active.set(event.pointerId, { x: event.clientX, y: event.clientY });
    const after = gesture(active);
    const ratio = before.distance > 0 ? after.distance / before.distance : 1;
    const side = frame.current.getBoundingClientRect().width;
    setCrop((prev) => moveCrop(image, prev, (after.x - before.x) / side, (after.y - before.y) / side, prev.zoom * ratio));
  }

  function zoom(value) {
    setCrop((prev) => moveCrop(image, prev, 0, 0, value));
  }

  useEffect(() => {
    const target = frame.current;
    function wheel(e) {
      e.preventDefault();
      setCrop((prev) => moveCrop(image, prev, 0, 0, prev.zoom - Math.sign(e.deltaY) * 0.1));
    }
    target.addEventListener("wheel", wheel, { passive: false });
    return () => target.removeEventListener("wheel", wheel);
  }, [image, setCrop]);

  function keyboard(e) {
    const direction = { ArrowUp: [0, -1], ArrowDown: [0, 1], ArrowLeft: [-1, 0], ArrowRight: [1, 0] }[e.key];
    if (!direction) return;
    e.preventDefault();
    const step = e.shiftKey ? 0.1 : 0.02;
    setCrop((prev) => moveCrop(image, prev, direction[0] * step, direction[1] * step));
  }

  return (
    <div className="avatar-editor">
      <div className="avatar-stage">
        <div ref={frame} tabIndex={0} role="group" aria-label="Kéo ảnh hoặc dùng phím mũi tên để căn chỉnh"
          className="avatar-frame" onKeyDown={keyboard}
          onPointerDown={(e) => {
            if (e.button !== 0 || pointers.current.size >= 2) return;
            e.currentTarget.setPointerCapture(e.pointerId);
            pointers.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
          }}
          onPointerMove={move}
          onPointerUp={(e) => pointers.current.delete(e.pointerId)}
          onPointerCancel={(e) => pointers.current.delete(e.pointerId)}
          onLostPointerCapture={(e) => pointers.current.delete(e.pointerId)}>
          <img src={image.src} alt="Xem trước hình đại diện" draggable={false} style={{
            width: (100 * image.width / size) + "%", height: (100 * image.height / size) + "%",
            left: (-100 * left / size) + "%", top: (-100 * top / size) + "%",
          }} />
        </div>
      </div>
      <p className="avatar-caption">Kéo ảnh để căn vào khung tròn</p>
      <div className="avatar-scale">
        <button type="button" className="m9-icon" aria-label="Thu nhỏ" onClick={() => zoom(crop.zoom - 0.1)} disabled={crop.zoom <= 1}><Minus size={18} /></button>
        <input type="range" min="1" max="4" step="0.01" value={crop.zoom} aria-label="Thu phóng"
          aria-valuetext={Math.round(crop.zoom * 100) + "%"} onChange={(e) => zoom(Number(e.target.value))} />
        <button type="button" className="m9-icon" aria-label="Phóng to" onClick={() => zoom(crop.zoom + 0.1)} disabled={crop.zoom >= 4}><Plus size={18} /></button>
        <output>{Math.round(crop.zoom * 100)}%</output>
        <button type="button" className="m9-icon" aria-label="Căn lại ảnh" title="Căn lại ảnh" onClick={() => setCrop(initialCrop)}>
          <ArrowCounterClockwise size={18} />
        </button>
      </div>
    </div>
  );
}
