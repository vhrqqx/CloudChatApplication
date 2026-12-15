import { useEffect, useRef, useState } from "react";
import { Check, ImageSquare, X } from "@phosphor-icons/react";
import { useAuth } from "../store/auth.js";
import { useUi } from "../store/ui.js";
import { saveAvatar } from "../store/avatars.js";
import { presets } from "../lib/avatarPresets.js";
import { initialCrop, renderAvatar } from "../lib/avatarCrop.js";
import { isImageFile, prepareImage } from "../lib/images.js";
import Avatar from "./Avatar.jsx";
import AvatarCropper from "./AvatarCropper.jsx";
import "../styles/avatars.css";

async function decode(src) {
  const image = new Image();
  image.src = src;
  await image.decode();
  return image;
}

export default function AvatarDialog({ onboarding = false, onClose }) {
  const user = useAuth((s) => s.user);
  const dialog = useRef(null);
  const input = useRef(null);
  const [selected, setSelected] = useState(null);
  const [image, setImage] = useState(null);
  const [crop, setCrop] = useState(initialCrop);
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");

  useEffect(() => {
    const panel = dialog.current;
    panel.showModal();
    return () => panel.close();
  }, []);

  useEffect(() => () => { if (image) URL.revokeObjectURL(image.src); }, [image]);

  async function selectFile(e) {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    if (!isImageFile(file.name, file.type)) { setError("Vui lòng chọn một tệp ảnh."); return; }
    if (file.size > 50 * 1024 * 1024) { setError("Vui lòng chọn ảnh không quá 50 MB."); return; }
    setBusy("Đang mở ảnh…");
    setError("");
    let url;
    try {
      url = URL.createObjectURL(await prepareImage(file));
      const loaded = await decode(url);
      if (!dialog.current) { URL.revokeObjectURL(url); return; }
      setImage(loaded);
      setCrop(initialCrop);
    } catch {
      if (url) URL.revokeObjectURL(url);
      setError("Không mở được ảnh. Hãy thử ảnh JPEG, PNG hoặc một ảnh khác.");
    } finally {
      setBusy("");
    }
  }

  function back() {
    if (busy) return;
    if (image) { setImage(null); setError(""); }
    else onClose();
  }

  async function save() {
    if (busy || (!image && !selected)) return;
    setBusy("Đang lưu…");
    setError("");
    try {
      const jpeg = await renderAvatar(image ?? await decode(selected.src), image ? crop : initialCrop);
      await saveAvatar(user.id, jpeg);
      onClose();
      useUi.getState().flashSuccess("Đã cập nhật hình đại diện.");
    } catch (err) {
      setError(err.status === 429 ? err.message :
        "Không lưu được hình đại diện. Vui lòng kiểm tra kết nối và thử lại.");
    } finally {
      setBusy("");
    }
  }

  return (
    <dialog ref={dialog} className="avatar-dialog" aria-labelledby="avatar-title"
      onCancel={(e) => { e.preventDefault(); back(); }}>
      <header>
        <h2 id="avatar-title">{image ? "Căn chỉnh ảnh" : onboarding ? "Chọn hình đại diện" : "Đổi hình đại diện"}</h2>
        <button type="button" className="m9-icon" aria-label="Đóng" disabled={!!busy} onClick={onClose}><X size={18} /></button>
      </header>
      <input ref={input} type="file" hidden accept="image/*,.heic,.heif" onChange={selectFile} />
      <section className="avatar-content" aria-busy={!!busy}>
        {image ? (
          <AvatarCropper image={image} crop={crop} setCrop={setCrop} />
        ) : (
          <>
            <div className="avatar-identity">
              {selected ? <img className="avatar-preview" src={selected.src} alt={selected.name} /> :
                <Avatar userId={user.id} name={user.username} size={80} />}
              <div>
                <strong className="block truncate">{user.username}</strong>
                <button className="avatar-upload" type="button" onClick={() => input.current.click()} disabled={!!busy}>
                  <ImageSquare size={19} /> Chọn ảnh từ máy
                </button>
              </div>
            </div>
            <h3>Hoặc chọn hình có sẵn</h3>
            <div className="avatar-grid" role="group" aria-label="Hình đại diện có sẵn">
                {presets.map((item) => (
                  <button key={item.name} type="button" title={item.name} aria-label={item.name}
                    disabled={!!busy} aria-pressed={selected === item}
                    onClick={() => { setSelected(item); setError(""); }}>
                    <img src={item.src} alt="" />
                    {selected === item && <span><Check size={12} weight="bold" /></span>}
                  </button>
                ))}
            </div>
          </>
        )}
        {error && <p className="avatar-error" role="alert">{error}</p>}
      </section>
      <footer>
        {image && <button type="button" className="avatar-replace" disabled={!!busy} onClick={() => input.current.click()}>Chọn ảnh khác</button>}
        <button type="button" disabled={!!busy} onClick={back}>{!image && onboarding ? "Để sau" : "Hủy"}</button>
        <button type="button" disabled={!!busy || (!selected && !image)} className="avatar-save" onClick={save}>
          {busy || "Lưu ảnh"}
        </button>
      </footer>
    </dialog>
  );
}
