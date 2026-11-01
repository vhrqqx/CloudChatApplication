import { useEffect, useRef, useState, useId } from "react";
import { Microphone, PaperPlaneRight, Paperclip, X, Smiley, SmileySticker, CheckSquareOffset, ChartBarHorizontal, UserCheck, Trash } from "@phosphor-icons/react";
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
import WaveDots from "./WaveDots.jsx";
import useVoiceRecorder from "./useVoiceRecorder.js";
import { fmtClock, serializeVoice } from "../../lib/missions.js";
import { replyPrefix, serializeReply, replyExcerpt } from "../../lib/reply.js";
import { mentionQuery } from "../../lib/mentions.js";

const TYPING_INTERVAL_MS = 2000;
const MAX_LINES = 4;

export default function Composer({ conversationId, reply, onCancelReply }) {
  const [nebulaForm, setNebulaForm] = useState(null);
  useNebula((s) => s.records);
  const [stickerOpen, setStickerOpen] = useState(false);
  const [emojiOpen, setEmojiOpen] = useState(false);
  const [taskWizard, setTaskWizard] = useState(false);
  const [pollComposer, setPollComposer] = useState(false);
  const [text, setText] = useState("");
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
  const [pendingFiles, setPendingFiles] = useState([]);
  const [progress, setProgress] = useState(null);
  const [error, setError] = useState(null);
  const [editTranscript, setEditTranscript] = useState(false);
  const [transcriptDraft, setTranscriptDraft] = useState("");
  const [voiceBusy, setVoiceBusy] = useState(false);
  const textareaRef = useRef(null);
  const fileInputRef = useRef(null);
  const emojiAnchorRef = useRef(null);
  const lastTypingRef = useRef(0);
  const wsState = useUi((s) => s.wsState);
  const flashError = useUi((s) => s.flashError);

  const rec = useVoiceRecorder(conversationId);
  const recording = rec.active;

  const file = pendingFiles[0]?.file ?? null;
  const uploading = progress !== null;
  void file;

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
    setText(e.target.value.slice(0, textLimit));
    setCaret(e.target.selectionStart); setMentionIndex(0); setDismissed(false);
    const now = Date.now();
    if (now - lastTypingRef.current > TYPING_INTERVAL_MS) {
      lastTypingRef.current = now;
      sendTyping(conversationId);
    }
  }

  function onKeyDown(e) {
    if (recording) return;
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

  function onPickFile(e) {
    const picked = [...(e.target.files ?? [])];
    e.target.value = "";
    if (!picked.length) return;
    const tooLarge = picked.find((item) => item.size > MAX_FILE_BYTES);
    if (tooLarge) { setError(`"${tooLarge.name}" vượt quá 50MB — không gửi được.`); return; }
    setError(null);
    setPendingFiles((current) => [...current, ...picked.map((item) => ({
      file: item,
      previewUrl: item.type?.startsWith("image/") ? URL.createObjectURL(item) : null,
      uploaded: false,
    }))]);
  }

  function clearPending() {
    pendingFiles.forEach((item) => { if (item.previewUrl) URL.revokeObjectURL(item.previewUrl); });
    setPendingFiles([]);
    setProgress(null);
  }

  async function submit() {
    if (uploading || recording) return;
    const hasText = text.trim().length > 0;
    if (!pendingFiles.length && !hasText) return;
    try {
      if (pendingFiles.length) {
        const queue = pendingFiles.filter((item) => !item.uploaded);
        setProgress(0.02);
        for (let i = 0; i < queue.length; i++) {
          const current = queue[i];
          await useChat.getState().sendAttachment(conversationId, current.file, {
            onProgress: (p) => setProgress(Math.max((i + p) / Math.max(queue.length, 1), 0.02)),
          });
          setPendingFiles((items) => items.map((item) => item === current ? { ...item, uploaded: true } : item));
        }
        clearPending();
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

  async function startRecording() {
    setError(null);
    try {
      await rec.start();
      setTranscriptDraft("");
      setEditTranscript(false);
    } catch (e) {
      flashError(e.message || "Không bắt đầu được ghi âm.");
    }
  }

  async function sendVoice() {
    if (voiceBusy || !recording) return;
    setVoiceBusy(true);
    setError(null);
    try {
      const result = await rec.finish();
      if (!result?.blob) throw new Error("Không ghi được âm thanh — thử lại.");
      const transcript = (editTranscript ? transcriptDraft : result.transcript ?? "").trim();
      const file = new File([result.blob], `voice-${Date.now()}.webm`, { type: result.blob.type || "audio/webm" });
      const att = await useChat.getState().sendAttachment(conversationId, file);
      sendMessage(conversationId, serializeVoice({
        attachmentId: att?.id ?? null,
        duration: result.duration,
        transcript: transcript.slice(0, 1000),
      }));
      useUi.getState().flashSuccess("Đã gửi tin nhắn thoại kèm bản chuyển âm.");
    } catch (e) {
      setError(pickFriendly(e) || "Gửi tin nhắn thoại thất bại — thử lại.");
      rec.reset();
    } finally {
      setVoiceBusy(false);
    }
  }

  async function discardVoice() {
    rec.reset();
    setError(null);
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

  const liveTranscript = (editTranscript ? transcriptDraft : rec.transcript) ?? "";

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
      {emojiOpen && !recording && <EmojiPicker anchorRef={emojiAnchorRef} onPick={insertEmoji} onClose={() => setEmojiOpen(false)} />}
      {choices.length > 0 && <div id={listId} role="listbox" aria-label="Gợi ý nhắc tên" className="m9-mentions">{choices.map((name, i) => <button key={name} id={`${listId}-${i}`} role="option" aria-selected={i === activeIndex} tabIndex={-1} onMouseDown={(e) => e.preventDefault()} onClick={() => chooseMention(name)}>@{name}</button>)}</div>}
      {wsState !== "connected" && !recording && (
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

      {pendingFiles.length > 0 && !recording && <div className="mb-2 grid gap-1" aria-label="Tệp sắp gửi">
        {pendingFiles.map((pending, index) => {
          const info = getFileIconAndColor(pending.file.name, pending.file.type);
          const Icon = info.Icon;
          return <div key={`${pending.file.name}-${index}`} className="relative flex items-center gap-2 border px-2 py-1.5" style={{ background: "var(--bubble-them-bg)", borderColor: "var(--border)", borderRadius: "var(--radius-sm)" }}>
            {pending.previewUrl ? <img src={pending.previewUrl} alt="" style={{ width: 36, height: 36, objectFit: "cover", borderRadius: 4 }} /> : <span className="ux-file-icon" style={{ "--file-color": info.color }} aria-hidden="true"><Icon size={18} /><small>{info.label}</small></span>}
            <span className="min-w-0 flex-1"><span className="block truncate" style={{ fontSize: 13, fontWeight: 500, color: "var(--text-primary)" }} title={pending.file.name}>{pending.file.name}</span><span className="block tnum" style={{ fontSize: 11, color: "var(--text-secondary)" }}>{pending.uploaded ? "Đã tải lên" : uploading ? `Đang tải lên… ${Math.round(progress * 100)}%` : formatBytes(pending.file.size)}</span></span>
            <button type="button" aria-label={`Bỏ chọn ${pending.file.name}`} disabled={uploading} className="flex h-8 w-8 shrink-0 items-center justify-center" style={{ border: "none", background: "none", color: "var(--text-secondary)", opacity: uploading ? 0.4 : 1 }} onClick={() => { if (pending.previewUrl) URL.revokeObjectURL(pending.previewUrl); setPendingFiles((items) => items.filter((item) => item !== pending)); }}><X size={16} weight="regular" /></button>
          </div>;
        })}
      </div>}

      {recording ? (
        <div>
          <div className="u084-live">
            {editTranscript ? (
              <input
                autoFocus
                aria-label="Sửa bản bóc băng trực tiếp"
                placeholder="Sửa hoặc soạn nội dung bản bóc băng…"
                value={transcriptDraft}
                onChange={(e) => setTranscriptDraft(e.target.value)}
              />
            ) : (
              <button
                type="button"
                aria-label="Chỉnh nhanh bản bóc băng trước khi gửi"
                onClick={() => { setTranscriptDraft(liveTranscript); setEditTranscript(true); }}
              >
                {liveTranscript ? (
                  <>
                    <span className="u084-live-text">{liveTranscript}</span>
                    <small>Bản bóc băng trực tiếp · bấm để chỉnh nhanh</small>
                  </>
                ) : rec.hasRecognition ? (
                  <>
                    <span className="u084-live-text" style={{ color: "var(--text-secondary)", fontStyle: "italic" }}>Đang nghe… hãy nói nội dung muốn chuyển thành chữ (vi-VN)</span>
                    <small>Bản bóc băng trực tiếp · bấm để chỉnh ngay</small>
                  </>
                ) : (
                  <>
                    <span style={{ color: "var(--text-secondary)", fontStyle: "italic" }}>Trình duyệt không bật được nhận diện giọng nói — âm thanh vẫn ghi bình thường, bấm để soạn chữ kèm theo.</span>
                    <small>Voice-to-Text không khả dụng trên trình duyệt này</small>
                  </>
                )}
              </button>
            )}
          </div>
          <div className="u084-bar" aria-label="Đang thu âm tin nhắn thoại">
            <button
              type="button"
              aria-label="Hủy bỏ đoạn ghi âm"
              title="Hủy đoạn ghi âm"
              className="flex h-8 w-8 shrink-0 items-center justify-center"
              style={{ border: "none", background: "transparent", color: "var(--destructive)" }}
              onClick={discardVoice}
            >
              <Trash size={18} />
            </button>
            <span className="flex items-center gap-1.5">
              <span className="u084-rec-dot" aria-hidden="true" />
              <span className="tnum" style={{ fontSize: 13, fontWeight: 600, color: "var(--text-primary)" }}>{fmtClock(rec.seconds)}</span>
            </span>
            <span className="flex-1 flex justify-center">
              <WaveDots level={rec.level} />
            </span>
            <button
              type="button"
              className="u078-send go flex h-8 w-8 shrink-0 items-center justify-center"
              aria-label="Gửi tin nhắn thoại"
              title="Gửi tin nhắn thoại"
              disabled={voiceBusy}
              style={{ border: "none", borderRadius: 6, opacity: voiceBusy ? 0.5 : 1 }}
              onClick={sendVoice}
            >
              {voiceBusy ? <span className="animate-pulse" style={{ width: 8, height: 8, borderRadius: 999, background: "currentColor" }} /> : <PaperPlaneRight size={20} weight="fill" />}
            </button>
          </div>
          <span role="status" className="sr-only">{voiceBusy ? "Đang tải bản ghi âm lên…" : ""}</span>
        </div>
      ) : (
        <>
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
              accept="*/*"
              multiple
              className="hidden"
              aria-hidden="true"
              tabIndex={-1}
              onChange={onPickFile}
            />
            <button
              type="button"
              aria-label="Gửi tệp đính kèm"
              title="Gửi tệp đính kèm"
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

            <button ref={emojiAnchorRef} type="button" className="m9-icon" title="Thả emoji" aria-label="Thả emoji" aria-expanded={emojiOpen} onClick={() => setEmojiOpen((v) => !v)}><Smiley size={20} weight={emojiOpen ? "fill" : "regular"} /></button>
            <button type="button" data-sticker-toggle className="m9-icon" title="Nhãn dán" aria-label="Nhãn dán" aria-expanded={stickerOpen} onClick={() => setStickerOpen((v) => !v)}><SmileySticker size={20} weight={stickerOpen ? "fill" : "regular"} /></button>
            <textarea
              ref={textareaRef}
              rows={1}
              value={text}
              onChange={onChange}
              onKeyDown={onKeyDown}
              onSelect={(e) => setCaret(e.target.selectionStart)}
              onBlur={() => setTimeout(() => setDismissed(true), 150)}
              aria-autocomplete="list"
              aria-controls={choices.length ? listId : undefined}
              aria-activedescendant={choices.length ? `${listId}-${activeIndex}` : undefined}
              placeholder="Nhập tin nhắn…"
              aria-label="Nhập tin nhắn"
              maxLength={textLimit}
              className="flex-1 resize-none border-0 bg-transparent outline-none placeholder:opacity-70"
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
              aria-label={hasContent ? (file ? "Gửi tệp" : "Gửi tin nhắn") : "Ghi âm tin nhắn thoại"}
              title={hasContent ? "Gửi tin nhắn" : "Ghi âm tin nhắn thoại"}
              disabled={uploading}
              style={{
                border: "none",
                borderRadius: "var(--radius-sm)",
                opacity: uploading ? 0.55 : 1,
              }}
              onClick={() => { if (hasContent) submit(); else startRecording(); }}
            >
              {hasContent ? <PaperPlaneRight size={20} weight="fill" /> : <Microphone size={20} weight="regular" />}
            </button>
          </div>
        </>
      )}
    </div>
  );
}
