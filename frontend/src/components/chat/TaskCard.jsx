import { useEffect, useMemo, useRef } from "react";
import { CheckSquareOffset, CalendarBlank, Users } from "@phosphor-icons/react";
import { useChat } from "../../store/chat.js";
import { serializeTask, taskOf } from "../../lib/missions.js";
import { useUi } from "../../store/ui.js";
import { useAuth } from "../../store/auth.js";
import { formatBubbleTime } from "../../lib/time.js";
import { sendMessage } from "../../lib/ws.js";

const PRIORITY_LABEL = { high: "Ưu tiên cao", medium: "Trung bình", low: "Thấp" };
const PRIORITY_COLOR = { high: "var(--destructive)", medium: "#d97706", low: "var(--text-secondary)" };
const BURST_COLORS = ["#16a34a", "#d97706", "#dc2626", "#57534e", "#3b82f6"];

function fmtForHuman(msLeft) {
  const ms = Math.max(0, msLeft);
  const mins = Math.round(ms / 60000);
  if (mins < 60) return `${mins} phút`;
  const hours = mins / 60;
  if (hours < 48) return `${Math.round(hours)} giờ`;
  return `${Math.round(hours / 24)} ngày`;
}

export default function TaskCard({ msg, conv }) {
  const task = useMemo(() => taskOf(msg.content), [msg.content]);
  const cardRef = useRef(null);
  const canvasRef = useRef(null);
  const prevDoneRef = useRef(null);
  const members = useChat((s) => s.members[String(conv.id)]);

  const steps = task?.steps ?? [];
  const doneCount = steps.filter((s) => s.done).length;
  const percent = steps.length ? Math.round((doneCount / steps.length) * 100) : 0;
  const complete = steps.length > 0 && doneCount === steps.length;

  useEffect(() => {
    if (prevDoneRef.current !== null && prevDoneRef.current < steps.length && doneCount >= steps.length) {
      runConfetti();
    }
    prevDoneRef.current = doneCount;
  });

  function runConfetti() {
    const canvas = canvasRef.current;
    const card = cardRef.current;
    if (!canvas || !card) return;
    canvas.width = card.clientWidth;
    canvas.height = card.clientHeight;
    const ctx = canvas.getContext("2d");
    const particles = Array.from({ length: 90 }, () => ({
      x: canvas.width / 2 + (Math.random() - 0.5) * canvas.width * 0.6,
      y: canvas.height * 0.45 + (Math.random() - 0.5) * 30,
      vx: (Math.random() - 0.5) * 5.2,
      vy: -(2.4 + Math.random() * 4.4),
      w: 4 + Math.random() * 5,
      h: 6 + Math.random() * 6,
      rot: Math.random() * Math.PI,
      vr: (Math.random() - 0.5) * 0.24,
      color: BURST_COLORS[Math.floor(Math.random() * BURST_COLORS.length)],
    }));
    const startedAt = performance.now();
    function frame(now) {
      if (now - startedAt > 1800 || !canvas.isConnected) {
        ctx.clearRect(0, 0, canvas.width, canvas.height);
        return;
      }
      ctx.clearRect(0, 0, canvas.width, canvas.height);
      particles.forEach((pt) => {
        pt.x += pt.vx;
        pt.vy += 0.14;
        pt.y += pt.vy;
        pt.rot += pt.vr;
        ctx.save();
        ctx.translate(pt.x, pt.y);
        ctx.rotate(pt.rot);
        ctx.fillStyle = pt.color;
        ctx.fillRect(-pt.w / 2, -pt.h / 2, pt.w * Math.max(0.35, Math.cos(pt.rot * 1.6)), pt.h);
        ctx.restore();
      });
      requestAnimationFrame(frame);
    }
    requestAnimationFrame(frame);
  }

  function burstAt(box) {
    const card = cardRef.current;
    if (!card || !box) return;
    const crect = card.getBoundingClientRect();
    const rect = box.getBoundingClientRect();
    const cx = rect.left - crect.left + rect.width / 2;
    const cy = rect.top - crect.top + rect.height / 2;
    for (let i = 0; i < 8; i++) {
      const p = document.createElement("i");
      p.className = "u096-p";
      p.style.left = `${cx - 2.5}px`;
      p.style.top = `${cy - 2.5}px`;
      p.style.background = BURST_COLORS[i % BURST_COLORS.length];
      card.appendChild(p);
      const angle = (i / 8) * Math.PI * 2;
      const dist = 26 + Math.random() * 10;
      p.animate([
        { transform: "translate(0,0) scale(1)", opacity: 1 },
        { transform: `translate(${Math.cos(angle) * dist}px, ${Math.sin(angle) * dist}px) scale(0)`, opacity: 0 },
      ], { duration: 450, easing: "cubic-bezier(.2,.8,.2,1)" }).onfinish = () => p.remove();
    }
  }

  async function toggleStep(index, event) {
    burstAt(event.currentTarget);
    const next = {
      ...task,
      steps: steps.map((s, i) => (i === index ? { ...s, done: !s.done } : s)),
      rev: (task.rev ?? 0) + 1,
      updatedAt: new Date().toISOString(),
      updatedByName: useAuth.getState().user?.username ?? "",
    };
    try {
      sendMessage(conv.id, serializeTask(next));
    } catch (e) {
      useUi.getState().flashError(e.message || "Không đồng bộ được cập nhật.");
    }
  }

  if (!task?.taskId) return null;

  const nameOf = (id, fallback) =>
    members?.find((m) => String(m.id) === String(id))?.username ?? fallback ?? "—";

  return (
    <div ref={cardRef} className="u093">
      <canvas ref={canvasRef} className="u093-cf" />
      <div className="u093-head">
        <CheckSquareOffset size={12} />
        <span>Công việc</span>
        <span
          style={{
            marginLeft: "auto",
            padding: "1px 8px",
            border: "1px solid var(--border)",
            borderRadius: "999px",
            color: PRIORITY_COLOR[task.priority] ?? "var(--text-secondary)",
            fontWeight: 600,
            fontSize: 10,
          }}
        >
          {PRIORITY_LABEL[task.priority] ?? "Công việc"}
        </span>
      </div>
      <div className="u093-title">{task.title}</div>
      <div className="u093-meta">
        <Users size={11} style={{ verticalAlign: -2 }} /> {nameOf(task.assigneeId, task.assigneeName)}
        {task.subgroup ? ` · Nhóm con ${task.subgroup}` : ""}
      </div>
      <div className="u093-bar" role="progressbar" aria-valuenow={percent} aria-valuemin={0} aria-valuemax={100}>
        <i style={{ width: `${percent}%` }} />
      </div>
      <div className="u093-meta" style={{ paddingTop: 0, marginBottom: 2 }}>{`${doneCount}/${steps.length} hoàn thành · ${percent}%`}</div>
      <ul className="u093-list">
        {steps.map((step, i) => (
          <li key={`${step.label}-${i}`}>
            <button
              type="button"
              className={`u093-bx ${step.done ? "done" : ""}`}
              aria-label={step.done ? `Bỏ đánh dấu xong: ${step.label}` : `Đánh dấu xong: ${step.label}`}
              aria-pressed={step.done}
              onClick={(e) => toggleStep(i, e)}
            >
              <svg viewBox="0 0 16 16" aria-hidden="true"><path d="M3.5 8.4l3 3 6-6.4" /></svg>
            </button>
            <span className={`u093-tx ${step.done ? "done" : ""}`}>{step.label}</span>
            {step.assigneeId != null && (
              <span className="u093-ta">{nameOf(step.assigneeId, step.assigneeName)}</span>
            )}
          </li>
        ))}
      </ul>
      <div className="u093-meta" style={{ marginTop: 2, paddingTop: 6 }}>
        {task.deadline ? `Hạn ${new Date(task.deadline).toLocaleString("vi-VN", { hour: "2-digit", minute: "2-digit", day: "2-digit", month: "2-digit" })}` : ""}
        {task.updatedAt ? `${task.deadline ? " · " : ""}Cập nhật ${new Date(task.updatedAt).toLocaleTimeString("vi-VN", { hour: "2-digit", minute: "2-digit" })}${task.updatedByName ? ` bởi ${task.updatedByName}` : ""}` : ""}
      </div>
      <div className={`u093-win ${complete ? "on" : ""}`} aria-hidden={!complete}>
        <div>
          <div className="u093-win-in">
            <span className="u093-badge">
              {complete && task.deadline && new Date() > new Date(task.deadline) ? "Đã hoàn thành trễ hạn" : "Hoàn thành đúng hạn"}
            </span>
            <span style={{ fontSize: 11, color: "var(--text-secondary)" }}>
              {doneCount}/{steps.length} đầu việc xong · chủ trì {nameOf(task.assigneeId, task.assigneeName)}
              {task.deadline && !complete ? ` · Còn ${fmtForHuman(new Date(task.deadline).getTime() - Date.now())}` : ""}
            </span>
          </div>
        </div>
      </div>
    </div>
  );
}
