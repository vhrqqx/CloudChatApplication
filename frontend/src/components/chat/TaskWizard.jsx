import { useMemo, useState } from "react";
import { X } from "@phosphor-icons/react";
import Dialog from "../Dialog.jsx";
import { useChat } from "../../store/chat.js";
import { useAuth } from "../../store/auth.js";
import { useUi } from "../../store/ui.js";
import { sendMessage } from "../../lib/ws.js";
import { hierarchy, memberName } from "../../store/nebula.js";
import Timeline from "./Timeline.jsx";
import {
  DEFAULT_POLL_OPTIONS,
  DEFAULT_RSVP_OPTIONS,
  fmtClock,
  serializePoll,
  serializeTask,
  timestampId,
} from "../../lib/missions.js";

const STEPS = ["Thông tin", "Đầu việc", "Khung giờ"];
const PRIORITY_CHIPS = [
  { id: "high", label: "Cao" },
  { id: "medium", label: "Trung bình" },
  { id: "low", label: "Thấp" },
];

function prettyDate(value) {
  if (!value) return "";
  return new Date(value).toLocaleString("vi-VN", { hour: "2-digit", minute: "2-digit", day: "2-digit", month: "2-digit" });
}

export function PollComposer({ conv, onClose }) {
  const user = useAuth((s) => s.user);
  const [kind, setKind] = useState("poll");
  const [title, setTitle] = useState("");
  const [deadlinelocal, setDeadlinelocal] = useState("");
  const [place, setPlace] = useState("");
  const [capacity, setCapacity] = useState("");
  const [options, setOptions] = useState([...DEFAULT_POLL_OPTIONS]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);

  function switchKind(next) {
    setKind(next);
    setOptions([...(next === "rsvp" ? DEFAULT_RSVP_OPTIONS : DEFAULT_POLL_OPTIONS)]);
  }

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const payload = {
        pollId: timestampId("p"),
        kind,
        title,
        options,
        deadline: deadlinelocal ? new Date(deadlinelocal).toISOString() : null,
        place: place || null,
        capacity: capacity ? Number(capacity) : null,
        votes: {},
        createdBy: user?.id ?? null,
        creatorName: user?.username ?? "",
        createdAt: new Date().toISOString(),
      };
      sendMessage(conv.id, serializePoll(payload));
      useUi.getState().flashSuccess(kind === "rsvp" ? "Đã tạo thẻ điểm danh." : "Đã tạo thẻ bình chọn.");
      onClose();
    } catch (err) {
      setError(err.message || "Không gửi được — thử lại.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog onClose={onClose} labelledById="poll-title" width="min(380px,calc(100vw - 24px))" elevated={false}>
      <form className="u042-view" style={{ display: "flex", flexDirection: "column", gap: 10 }} onSubmit={submit}>
        <header className="u042-head" style={{ padding: 0, margin: "2px 0" }}>
          <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
            <strong id="poll-title" style={{ fontSize: 15, fontWeight: 600 }}>{kind === "rsvp" ? "Tạo điểm danh sự kiện" : "Tạo bình chọn tập thể"}</strong>
            <button type="button" className="m9-icon" style={{ marginLeft: "auto" }} onClick={onClose} aria-label="Đóng"><X size={16} /></button>
          </div>
        </header>
        <div className="u042-chips">
          <button type="button" aria-pressed={kind === "poll"} onClick={() => switchKind("poll")}>Bình chọn</button>
          <button type="button" aria-pressed={kind === "rsvp"} onClick={() => switchKind("rsvp")}>Điểm danh sự kiện</button>
        </div>
        <label className="u042-fld">
          {kind === "rsvp" ? "Sự kiện / mốc cần điểm danh" : "Câu hỏi bình chọn"}
          <input autoFocus required maxLength={160} value={title} onChange={(e) => setTitle(e.target.value)} placeholder={kind === "rsvp" ? "VD: Giới thiệu sản phẩm lúc 14h thứ Sáu" : "VD: Chọn ngày họp phòng"} />
        </label>
        {kind === "rsvp" && (
          <>
            <label className="u042-fld">
              Địa điểm (không bắt buộc)
              <input maxLength={120} value={place} onChange={(e) => setPlace(e.target.value)} />
            </label>
            <label className="u042-fld">
              Sức chứa (số chỗ, không bắt buộc)
              <input type="number" min={1} max={50} value={capacity} onChange={(e) => setCapacity(e.target.value)} />
            </label>
          </>
        )}
        <label className="u042-fld">
          Hạn phản hồi (không bắt buộc)
          <input type="datetime-local" value={deadlinelocal} onChange={(e) => setDeadlinelocal(e.target.value)} />
        </label>
        <div className="u042-fld">
          Phương án
          <div style={{ display: "grid", gap: 6 }}>
            {options.map((option, i) => (
              <input key={i} required maxLength={40} aria-label={`Phương án ${i + 1}`} value={option} onChange={(e) => setOptions((v) => v.map((x, j) => (j === i ? e.target.value : x)))} />
            ))}
          </div>
        </div>
        {error && <p role="alert" style={{ margin: 0, fontSize: 12, color: "var(--destructive)" }}>{error}</p>}
        <button className="u042-next" style={{ height: 38, border: "1px solid var(--accent)", background: "var(--accent)", color: "var(--on-accent)", borderRadius: 6, fontWeight: 600 }} disabled={busy || !title.trim()}>
          {busy ? "Đang gửi…" : "Đăng lên khung chat"}
        </button>
      </form>
    </Dialog>
  );
}

export default function TaskWizard({ conv, onClose }) {
  const user = useAuth((s) => s.user);
  const members = useChat((s) => s.members[String(conv.id)]) ?? [];
  const existingTasks = useChat((s) => (s.messages[String(conv.id)]?.list ?? []).filter((m) => m.content?.startsWith("[TASK_V1]:")).length);
  const children = hierarchy(conv.id).children;
  const convItems = useChat((s) => s.items);

  const [step, setStep] = useState(0);
  const [title, setTitle] = useState("");
  const [priority, setPriority] = useState("medium");
  const [subgroup, setSubgroup] = useState("");
  const [assigneeId, setAssigineeId] = useState(String(user?.id ?? ""));
  const [steps, setSteps] = useState([{ label: "", assigneeId: "" }]);
  const [startLocal, setStartLocal] = useState("");
  const [endLocal, setEndLocal] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [draftSlot, setDraftSlot] = useState(null);

  const nameOf = (id, fallback) => memberName(conv.id, id, members.find((m) => String(m.id) === String(id))?.username ?? fallback) ?? "";

  const draftTasks = useMemo(() => {
    if (!startLocal || !endLocal) return [];
    const base = [{
      taskId: "draft",
      title: title || "Công việc mới (nháp)",
      assigneeId: assigneeId,
      assigneeName: nameOf(assigneeId),
      startAt: new Date(startLocal).toISOString(),
      endAt: new Date(endLocal).toISOString(),
      draft: true,
    }];
    const live = [];
    const list = useChat.getState().messages[String(conv.id)]?.list ?? [];
    for (const msg of list) {
      if (typeof msg.content === "string" && msg.content.startsWith("[TASK_V1]:")) {
        try {
          const task = JSON.parse(msg.content.slice("[TASK_V1]:".length));
          if (task?.startAt && task?.endAt) live.push({ ...task, taskId: task.taskId });
        } catch {}
      }
    }
    return [...live, ...base];
  }, [startLocal, endLocal, title, assigneeId, members, existingTasks, conv.id]);

  function resolveDraft(taskId, slot) {
    if (taskId !== "draft") return;
    setDraftSlot(slot);
    const start = new Date(slot.startAt);
    const end = new Date(slot.endAt);
    setStartLocal(new Date(start.getTime() - start.getTimezoneOffset() * 60000).toISOString().slice(0, 16));
    setEndLocal(new Date(end.getTime() - end.getTimezoneOffset() * 60000).toISOString().slice(0, 16));
    useUi.getState().flashSuccess(`Đã dời khối công việc xuống ${prettyDate(slot.startAt)} – ${prettyDate(slot.endAt)} (slot trống liền kề).`);
  }

  function updateStep(index, patch) {
    setSteps((current) => current.map((s, i) => (i === index ? { ...s, ...patch } : s)));
  }

  function canContinue(s) {
    if (s === 0) return title.trim() && assigneeId;
    if (s === 1) return steps.every((x) => x.label.trim());
    if (s === 2) return startLocal && endLocal && new Date(endLocal) > new Date(startLocal);
    return false;
  }

  async function submit() {
    setBusy(true);
    setError(null);
    try {
      const payload = {
        taskId: timestampId("t"),
        title: title.trim(),
        priority,
        subgroup: subgroup || null,
        assigneeId: Number(assigneeId) || null,
        assigneeName: nameOf(assigneeId),
        startAt: new Date(startLocal).toISOString(),
        endAt: new Date(endLocal).toISOString(),
        deadline: new Date(endLocal).toISOString(),
        createdBy: user?.id ?? null,
        createdAt: new Date().toISOString(),
        steps: steps.filter((s) => s.label.trim()).map((s) => ({
          label: s.label.trim().slice(0, 200),
          done: false,
          assigneeId: s.assigneeId ? Number(s.assigneeId) : null,
          assigneeName: s.assigneeId ? nameOf(s.assigneeId) : null,
        })),
        rev: 0,
      };
      sendMessage(conv.id, serializeTask(payload));
      useUi.getState().flashSuccess("Đã giao việc — thẻ công việc nằm trong khung chat.");
      onClose();
    } catch (err) {
      setError(err.message || "Không gửi được — thử lại.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog onClose={onClose} labelledById="wizard-title" width="min(460px,calc(100vw - 24px))" elevated={false}>
      <div style={{ display: "flex", flexDirection: "column", minHeight: 0 }}>
        <header className="u042-head" style={{ display: "flex", alignItems: "center", gap: 8 }}>
          <strong id="wizard-title" style={{ fontSize: 15, fontWeight: 600 }}>Giao việc 2 tầng</strong>
          <span style={{ marginLeft: "auto", fontSize: 11, color: "var(--text-secondary)" }}>{STEPS[step]} · bước {step + 1}/3</span>
          <button type="button" className="m9-icon" onClick={onClose} aria-label="Đóng"><X size={16} /></button>
        </header>
        <div className="u042-steps" style={{ padding: "10px 16px 0" }} aria-label="Các bước giao việc">
          {STEPS.map((label, i) => (
            <button
              key={label}
              type="button"
              className={`u042-dot ${i === step ? "cur" : ""} ${i < step ? "done" : ""}`}
              aria-current={i === step ? "step" : undefined}
              tabIndex={-1}
              onClick={() => { if (i < step) setStep(i); }}
            >
              <span style={{ width: 14, textAlign: "center" }}>{i + 1}</span>
              <small>{label}</small>
            </button>
          ))}
        </div>
        <div className="u042-line" aria-hidden="true"><i style={{ "--p": step / (STEPS.length - 1) }} /></div>

        <div className="u042-view">
          {step === 0 && (
            <div className="u042-pane">
              <label className="u042-fld">
                Tên công việc lớn (Tầng 1)
                <input autoFocus required maxLength={160} value={title} onChange={(e) => setTitle(e.target.value)} placeholder="VD: Chuẩn bị báo giá cho khách" />
              </label>
              <div className="u042-fld">
                Mức độ ưu tiên
                <div className="u042-chips">
                  {PRIORITY_CHIPS.map((chip) => (
                    <button key={chip.id} type="button" aria-pressed={priority === chip.id} onClick={() => setPriority(chip.id)}>{chip.label}</button>
                  ))}
                </div>
              </div>
              {children.length > 0 && (
                <label className="u042-fld">
                  Nhóm con / bộ phận phụ trách (không bắt buộc)
                  <select value={subgroup} onChange={(e) => setSubgroup(e.target.value)}>
                    <option value="">Không chọn nhóm</option>
                    {children.map((c) => (
                      <option key={c.roomId} value={c.title ?? `Nhóm #${c.roomId}`}>{roomTitle(convItems, c)}</option>
                    ))}
                  </select>
                </label>
              )}
              <label className="u042-fld">
                Người chủ trì (chọn trong nhóm)
                <select required value={assigneeId} onChange={(e) => setAssigineeId(e.target.value)}>
                  <option value="">Chọn người chủ trì</option>
                  {members.map((m) => (
                    <option key={m.id} value={m.id}>{memberName(conv.id, m.id, m.username)}{String(m.id) === String(user?.id) ? " (Bạn)" : ""}</option>
                  ))}
                </select>
              </label>
            </div>
          )}

          {step === 1 && (
            <div className="u042-pane">
              <p style={{ margin: 0, fontSize: 12, color: "var(--text-secondary)" }}>Sắp xếp các đầu việc theo thứ tự thực hiện và chọn người phụ trách từng đầu việc.</p>
              <div style={{ display: "grid", gap: 8 }}>
                {steps.map((item, index) => (
                  <div key={index} className="u042-fld" style={{ gap: 4 }}>
                    <div style={{ display: "flex", gap: 6 }}>
                      <input
                        aria-label={`Đầu việc ${index + 1}`}
                        maxLength={200}
                        placeholder={`Đầu việc ${index + 1}`}
                        value={item.label}
                        onChange={(e) => updateStep(index, { label: e.target.value })}
                        style={{ flex: 1, minWidth: 0, height: 34, border: "1px solid var(--border)", borderRadius: 6, padding: "6px 10px", background: "var(--bg-chat)", color: "var(--text-primary)", fontSize: 13 }}
                      />
                      <select
                        aria-label={`Phụ trách đầu việc ${index + 1}`}
                        value={item.assigneeId}
                        onChange={(e) => updateStep(index, { assigneeId: e.target.value })}
                        style={{ width: 148, height: 34, border: "1px solid var(--border)", borderRadius: 6, padding: "0 8px", background: "var(--bg-chat)", color: "var(--text-primary)", fontSize: 12 }}
                      >
                        <option value="">Phụ trách</option>
                        {members.map((m) => (
                          <option key={m.id} value={m.id}>{memberName(conv.id, m.id, m.username)}</option>
                        ))}
                      </select>
                      <button
                        type="button"
                        aria-label={`Xóa đầu việc ${index + 1}`}
                        disabled={steps.length <= 1}
                        onClick={() => setSteps((v) => v.filter((_, i) => i !== index))}
                        style={{ width: 34, border: "1px solid var(--border)", borderRadius: 6, background: "transparent", color: "var(--text-secondary)", opacity: steps.length <= 1 ? 0.4 : 1 }}
                      >
                        <X size={14} />
                      </button>
                    </div>
                  </div>
                ))}
              </div>
              <button
                type="button"
                className="neb-button"
                disabled={steps.length >= 12}
                style={{ alignSelf: "flex-start" }}
                onClick={() => setSteps((v) => [...v, { label: "", assigneeId: "" }])}
              >
                + Thêm đầu việc
              </button>
            </div>
          )}

          {step === 2 && (
            <div className="u042-pane">
              <div style={{ display: "flex", gap: 8 }}>
                <label className="u042-fld" style={{ flex: 1 }}>
                  Bắt đầu
                  <input required type="datetime-local" value={startLocal} onChange={(e) => setStartLocal(e.target.value)} />
                </label>
                <label className="u042-fld" style={{ flex: 1 }}>
                  Hạn hoàn thành
                  <input required type="datetime-local" value={endLocal} onChange={(e) => setEndLocal(e.target.value)} min={startLocal || undefined} />
                </label>
              </div>
              <div style={{ fontSize: 12, color: "var(--text-secondary)" }}>
                {startLocal && endLocal && endLocal > startLocal
                  ? `Thời lượng: ${fmtClock((new Date(endLocal).getTime() - new Date(startLocal).getTime()) / 1000)}`
                  : startLocal && endLocal ? "Hạn hoàn thành phải sau thời gian bắt đầu." : "Chọn thời gian bắt đầu và hạn hoàn thành."}
              </div>
              <Timeline tasks={draftTasks} day={startLocal ? dayOf(startLocal) : undefined} onResolve={resolveDraft} />
              {draftSlot && (
                <div className="u042-fld" style={{ fontSize: 12 }}>
                  Khung giờ mới sau khi dời: <b>{prettyDate(draftSlot.startAt)} – {prettyDate(draftSlot.endAt)}</b>
                </div>
              )}
            </div>
          )}

          {error && <p role="alert" style={{ margin: "8px 0 0", fontSize: 12, color: "var(--destructive)" }}>{error}</p>}
        </div>

        <div className="u042-foot">
          <button type="button" className="u042-prev" disabled={step === 0} onClick={() => setStep((s) => Math.max(0, s - 1))}>Quay lại</button>
          {step < 2 ? (
            <button
              type="button"
              className="u042-next"
              disabled={!canContinue(step)}
              onClick={() => setStep((s) => Math.min(2, s + 1))}
            >
              Tiếp tục
            </button>
          ) : (
            <button type="button" className="u042-next" disabled={busy || !canContinue(2)} onClick={submit}>
              {busy ? "Đang giao việc…" : "Hoàn tất giao việc"}
            </button>
          )}
        </div>
      </div>
    </Dialog>
  );
}

function dayOf(local) {
  const d = new Date(local);
  return `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
}

function roomTitle(items, child) {
  const conv = items.find((i) => String(i.id) === String(child.roomId));
  return conv?.title || conv?.displayName || child.title || `Nhóm #${child.roomId}`;
}
