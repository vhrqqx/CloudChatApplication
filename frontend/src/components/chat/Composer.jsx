import { useEffect, useRef, useState, useId } from "react";
import { PaperPlaneRight, Paperclip, X, Smiley, SmileySticker, CheckSquareOffset, ChartBarHorizontal, UserCheck } from "@phosphor-icons/react";
import { sendMessage, sendTyping } from "../../lib/ws.js";
import { useUi } from "../../store/ui.js";
import { useChat } from "../../store/chat.js";
import { formatBytes, MAX_FILE_BYTES, getFileIconAndColor } from "./MessageList.jsx";

import NebulaForm from "../nebula/NebulaForm.jsx";
import { useNebula, memberName } from "../../store/nebula.js";
import ReplyContent from "./ReplyContent.jsx";
import StickerPicker from "./StickerPicker.jsx";
import EmojiPicker from "./EmojiPicker.jsx";
import TaskWizard, { PollComposer } from "./TaskWizard.jsx";
import { isImageFile, isImageLabel, prepareImage } from "../../lib/images.js";
import { replyPrefix, serializeReply } from "../../lib/reply.js";
import { mentionQuery } from "../../lib/mentions.js";

import { useDraft } from "../../store/drafts.js";
const ACCEPT = "image/*,.heic,.heif,.doc,.docx,.xls,.xlsx,.csv,.zip,.pdf,.txt,.webm,.mp4,.ogg,.oga,.m4a";
const TYPING_INTERVAL_MS = 2000;

export default function Composer({ conversationId, reply, onCancelReply }) {
  const [nebulaForm, setNebulaForm] = useState(null);
  useNebula((s) => s.records);
  const [stickerOpen, setStickerOpen] = useState(false);
  const [emojiOpen, setEmojiOpen] = useState(false);
  const [taskWizard, setTaskWizard] = useState(false);
  const [pollComposer, setPollComposer] = useState(false);
  const [text, setText] = useDraft(conversationId, "text");
  const [caret, setCaret] = useState(0);
  const [mentionIndex, setMentionIndex] = useState(0);
  const [dismissed, setDismissed] = useState(false);
  const listId = useId();
  const members = useChat((s) => s.members[String(conversationId)]);
  const conv = useChat((s) => s.items.find((i) => i.id === conversationId));
  const query = conv?.type === "GROUP" && !dismissed ? mentionQuery(text, caret) : null;
  const names = [...new Set([...(conv?.type === "GROUP" ? ["Tất cả"] : []), ...(members ?? []).map((m) => memberName(conversationId, m.id, m.username))])];
  const choices = query ? names.filter((n) => n.toLocaleLowerCase('vi').includes(query.query.toLocaleLowerCase('vi'))).slice(0, 5) : [];
  const activeIndex = Math.min(mentionIndex, Math.max(0, choices.length - 1));
  function chooseMention(name) {
    if (!query) return;
    const insert = `@${name} `;
    const next = text.slice(0, query.start) + insert + text.slice(query.end);
    if (next.length > 2000) return;
    setText(next); setDismissed(true);
    const position = query.start + insert.length;
    requestAnimationFrame(() => { textareaRef.current?.focus(); textareaRef.current?.setSelectionRange(position, position); setCaret(position); });
  }
  const [pendingFiles, setPendingFiles] = useDraft(conversationId, "files");
  const [progress, setProgress] = useDraft(conversationId, "progress");
  const [error, setError] = useState(null);
  const textareaRef = useRef(null);
  const fileInputRef = useRef(null);
  const emojiAnchorRef = useRef(null);
  const lastTypingRef = useRef(0);
  const wsState = useUi((s) => s.wsState);
  const file = pendingFiles[0]?.file ?? null;
  const uploading = progress !== null;

  const textLimit = 2000 - replyPrefix(reply).length;
  useEffect(() => { if (reply) textareaRef.current?.focus(); }, [reply]);

  const hasContent = text.trim().length > 0 || pendingFiles.length > 0;

  function resize() {
    const el = textareaRef.current;
    if (!el) return;
    el.style.height = "auto";
    el.style.height = `${Math.min(el.scrollHeight, 4 * 21 + 16)}px`;
  }

  useEffect(() => {
    resize();
  }, [text]);

  function onChange(e) {
    setError(null);
    setText(e.target.value.slice(0, textLimit));
    setCaret(e.target.selectionStart); setMentionIndex(0); setDismissed(false);
    const now = Date.now();
    if (now - lastTypingRef.current > TYPING_INTERVAL_MS) {
      lastTypingRef.current = now;
      sendTyping(conversationId);
    }
  }

  function onKeyDown(e) {
    if (e.nativeEvent.isComposing) return;
    if (choices.length) {
      if (e.key === "Escape") { e.preventDefault(); setDismissed(true); return; }
      if (e.key === "ArrowDown" || e.key === "ArrowUp") { e.preventDefault(); setMentionIndex((activeIndex + (e.key === "ArrowDown" ? 1 : -1) + choices.length) % choices.length); return; }
      if ((e.key === "Enter" && !e.shiftKey) || e.key === "Tab") { e.preventDefault(); chooseMention(choices[activeIndex]); return; }
    }
    if (e.key === "Enter" && !e.shiftKey) {
      e.preventDefault();
      submit();
    }
  }

  function addFiles(picked) {
    if (uploading || !picked.length) return;
    const invalid = picked.find(f => !isImageFile(f.name, f.type) && !ACCEPT.split(",").includes("." + f.name.split(".").pop().toLowerCase()));
    if (invalid) { setError(`Không hỗ trợ “${invalid.name}”. Chọn ảnh, PDF, Word, Excel, CSV, TXT hoặc ZIP.`); return; }
    if (picked.some(f => !f.size)) { setError("Tệp đính kèm không được để trống."); return; }
    const tooLarge = picked.find((item) => item.size > MAX_FILE_BYTES);
    if (tooLarge) { setError(`"${tooLarge.name}" vượt quá 50MB — không gửi được.`); return; }
    setError(null);
    const items = picked.map((file) => ({
      file,
      previewUrl: isImageFile(file.name, file.type) ? URL.createObjectURL(file) : null,
      uploaded: false,
    }));
    setPendingFiles((current) => [...current, ...items]);
  }

  function onPaste(event) {
    const files = Array.from(event.clipboardData.files).filter((item) => isImageFile(item.name, item.type));
    if (!files.length) return;
    event.preventDefault();
    addFiles(files);
  }

  useEffect(() => {
    if (taskWizard || pollComposer || nebulaForm || stickerOpen || emojiOpen) setError(null);
  }, [taskWizard, pollComposer, nebulaForm, stickerOpen, emojiOpen]);

  useEffect(() => {
    if (!error) return;
    const timer = setTimeout(() => setError(null), 6000);
    return () => clearTimeout(timer);
  }, [error]);

  async function submit() {
    if (uploading) return;
    setEmojiOpen(false);
    const photoLabel = pendingFiles.some((item) => item.previewUrl) && isImageLabel(text);
    const hasText = !photoLabel && text.trim().length > 0;
    if (!pendingFiles.length && !hasText) return;
    try {
      if (pendingFiles.length) {
        const queue = pendingFiles;
        setProgress(0.02);
        for (let i = 0; i < queue.length; i++) {
          const current = queue[i];
          const upload = await prepareImage(current.file);
          if (upload.size > MAX_FILE_BYTES) throw new Error("Ảnh sau khi chuyển đổi vượt quá 50 MB.");
          await useChat.getState().sendAttachment(conversationId, upload, {
            replyTo: reply?.originalMessageId,
            onProgress: (p) => setProgress(Math.max((i + p) / Math.max(queue.length, 1), 0.02)),
          });
          if (current.previewUrl) URL.revokeObjectURL(current.previewUrl);
          setPendingFiles(items => items.filter(item => item !== current));
        }
        setProgress(null);
        if (photoLabel) setText("");
        if (!hasText) onCancelReply?.();
        textareaRef.current?.focus();
      }
      if (hasText) {
        sendMessage(conversationId, serializeReply(reply, text.trim()));
        onCancelReply?.();
        setText("");
        lastTypingRef.current = 0;
      }
      setError(null);
    } catch (e) {
      setError(
        pickFriendly(e) ||
          "Gửi thất bại — thử lại.",
      );
      setProgress(null);
    }
  }

  function pickFriendly(e) {
    if (!e) return null;
    return e.message ? e.message : null;
  }

  function insertEmoji(emoji) {
    const at = Math.min(Math.max(caret, 0), text.length);
    const next = `${text.slice(0, at)}${emoji} ${text.slice(at)}`;
    if (next.length > textLimit) return;
    setText(next);
    const position = at + emoji.length + 1;
    setDismissed(false);
    requestAnimationFrame(() => {
      textareaRef.current?.focus();
      textareaRef.current?.setSelectionRange(position, position);
      setCaret(position);
    });
  }

  return (
    <div
      className="relative shrink-0 border-t px-3 pt-2 pb-3"
      style={{ borderColor: "var(--border)", background: "var(--bg-chat)" }}
    >
      {nebulaForm && <NebulaForm type={nebulaForm} conv={conv} onClose={() => setNebulaForm(null)} />}
      {taskWizard && <TaskWizard conv={conv} onClose={() => setTaskWizard(false)} />}
      {pollComposer && <PollComposer conv={conv} onClose={() => setPollComposer(false)} />}
      {reply && <div className="reply-preview"><div className="min-w-0 flex-1"><strong className="block truncate">Trả lời {reply.senderName}</strong><ReplyContent reply={reply} conversationId={conversationId} /></div><button type="button" className="m9-icon" aria-label="Hủy trả lời" onClick={onCancelReply}><X size={14} /></button></div>}
      {stickerOpen && <StickerPicker onClose={() => { setStickerOpen(false); textareaRef.current?.focus(); }} onPick={(content) => { try { sendMessage(conversationId, content); setStickerOpen(false); textareaRef.current?.focus(); } catch (e) { setError(e.message); } }} />}
      {emojiOpen && <EmojiPicker anchorRef={emojiAnchorRef} onPick={insertEmoji} onClose={() => setEmojiOpen(false)} />}
      {choices.length > 0 && <div id={listId} role="listbox" aria-label="Gợi ý nhắc tên" className="m9-mentions">{choices.map((name, i) => <button key={name} id={`${listId}-${i}`} role="option" aria-selected={i === activeIndex} tabIndex={-1} onMouseDown={(e) => e.preventDefault()} onClick={() => chooseMention(name)}>@{name}</button>)}</div>}
      {wsState !== "connected" && (
        <p
          role="status"
          className="m-0 mb-2 px-1"
          style={{ fontSize: "12px", color: "var(--text-secondary)" }}
        >
          {wsState === "connecting" || wsState === "idle"
            ? "Đang kết nối…"
            : "Mất kết nối — đang thử lại…"}
        </p>
      )}
      {error && (
        <p role="alert" className="m-0 mb-2 px-1" style={{ fontSize: "12px", color: "var(--destructive)" }}>
          {error}
        </p>
      )}

      {pendingFiles.length > 0 && <div className="mb-2 grid max-h-40 gap-1 overflow-y-auto" aria-label="Tệp sắp gửi">
        {pendingFiles.map((pending, index) => {
          const info = getFileIconAndColor(pending.file.name, pending.file.type);
          const Icon = info.Icon;
          return <div key={`${pending.file.name}-${index}`} className="relative flex items-center gap-2 border px-2 py-1.5" style={{ background: "var(--bubble-them-bg)", borderColor: "var(--border)", borderRadius: "var(--radius-sm)" }}>
            {pending.previewUrl ? <img src={pending.previewUrl} alt="" onError={(e) => { e.currentTarget.hidden = true; }} style={{ width: 36, height: 36, objectFit: "cover", borderRadius: 4 }} /> : <span className="ux-file-icon" style={{ "--file-color": info.color }} aria-hidden="true"><Icon size={18} /><small>{info.label}</small></span>}
            <span className="min-w-0 flex-1"><span className="block truncate" style={{ fontSize: 13, fontWeight: 500, color: "var(--text-primary)" }} title={pending.file.name}>{pending.file.name}</span><span className="block tnum" style={{ fontSize: 11, color: "var(--text-secondary)" }}>{uploading ? `Đang tải lên… ${Math.round(progress * 100)}%` : formatBytes(pending.file.size)}</span></span>
            <button type="button" aria-label={`Bỏ chọn ${pending.file.name}`} disabled={uploading} className="flex h-8 w-8 shrink-0 items-center justify-center" style={{ border: "none", background: "none", color: "var(--text-secondary)", opacity: uploading ? 0.4 : 1 }} onClick={() => { setError(null); if (pending.previewUrl) URL.revokeObjectURL(pending.previewUrl); setPendingFiles((items) => items.filter((item) => item !== pending)); }}><X size={16} weight="regular" /></button>
          </div>;
        })}
      </div>}

      <div className="neb-composer-tools" aria-label="Công cụ cộng tác">
        <button type="button" className="m9-icon" title="Giao việc 2 tầng" aria-label="Giao việc 2 tầng" onClick={() => setTaskWizard(true)}><CheckSquareOffset size={20} /></button>
        {conv?.type === 'GROUP' && <button type="button" className="m9-icon" title="Bình chọn / Điểm danh" aria-label="Bình chọn / Điểm danh" onClick={() => setPollComposer(true)}><ChartBarHorizontal size={20} /></button>}
        {conv?.type === 'GROUP' && <button type="button" className="neb-checkin-shortcut" title="Công cụ cộng đồng" aria-label="Công cụ cộng đồng" onClick={() => setNebulaForm('checkin')}><UserCheck size={20} /></button>}
      </div>
      <div
        className="flex items-end gap-2 border px-2 py-1.5"
        style={{
          background: "var(--bubble-them-bg)",
          borderColor: "var(--border)",
          borderRadius: "var(--radius-md)",
        }}
      >
        <input
          ref={fileInputRef}
          type="file"
          accept={ACCEPT}
          multiple
          className="hidden"
          aria-hidden="true"
          tabIndex={-1}
          onChange={(e) => { addFiles(Array.from(e.target.files)); e.target.value = ""; }}
        />
        <button
          type="button"
          aria-label="Gửi tệp đính kèm"
          title="Ảnh, PDF, Word, Excel, CSV, TXT, ZIP và tệp đa phương tiện · Tối đa 50 MB mỗi tệp"
          disabled={uploading}
          className="flex h-8 w-8 shrink-0 items-center justify-center"
          style={{
            border: "none",
            borderRadius: "var(--radius-sm)",
            background: "transparent",
            color: "var(--text-secondary)",
            opacity: uploading ? 0.4 : 1,
          }}
          onClick={() => fileInputRef.current?.click()}
        >
          <Paperclip size={20} weight="regular" />
        </button>
        <button ref={emojiAnchorRef} disabled={uploading} type="button" className="m9-icon" title="Thả emoji" aria-label="Thả emoji" aria-expanded={emojiOpen} onClick={() => setEmojiOpen((v) => !v)}><Smiley size={20} weight={emojiOpen ? "fill" : "regular"} /></button>
        <button type="button" data-sticker-toggle className="m9-icon" title="Nhãn dán" aria-label="Nhãn dán" aria-expanded={stickerOpen} onClick={() => setStickerOpen((v) => !v)}><SmileySticker size={20} weight={stickerOpen ? "fill" : "regular"} /></button>
        <textarea
          ref={textareaRef}
          rows={1}
          value={text}
          onChange={onChange}
          onKeyDown={onKeyDown}
          onPaste={onPaste}
          readOnly={uploading}
          onSelect={(e) => setCaret(e.target.selectionStart)}
          onBlur={() => setTimeout(() => setDismissed(true), 150)}
          aria-autocomplete="list"
          aria-controls={choices.length ? listId : undefined}
          aria-activedescendant={choices.length ? `${listId}-${activeIndex}` : undefined}
          placeholder="Nhập tin nhắn…"
          aria-label="Nhập tin nhắn"
          maxLength={textLimit}
          className="min-w-0 flex-1 resize-none border-0 bg-transparent outline-none placeholder:opacity-70"
          style={{
            color: "var(--text-primary)",
            fontSize: "14px",
            lineHeight: "21px",
            maxHeight: `${4 * 21 + 16}px`,
          }}
        />
        <button
          type="button"
          className={`u078-send flex h-8 w-8 shrink-0 items-center justify-center ${hasContent ? "go" : ""}`}
          aria-label={file ? "Gửi tệp" : "Gửi tin nhắn"}
          title={file ? "Gửi tệp" : "Gửi tin nhắn"}
          disabled={uploading || !hasContent}
          onClick={submit}
        >
          <PaperPlaneRight size={20} weight="fill" />
        </button>
      </div>
    </div>
  );
}
