import { useEffect, useMemo, useRef } from "react";
import { CalendarHeart, MapPin } from "@phosphor-icons/react";
import Avatar from "../Avatar.jsx";
import { useChat } from "../../store/chat.js";
import { useAuth } from "../../store/auth.js";
import { useUi } from "../../store/ui.js";
import { sendMessage } from "../../lib/ws.js";
import {
  pollCounts,
  pollOf,
  pollOptionsOf,
  serializePoll,
} from "../../lib/missions.js";
import { memberName } from "../../store/nebula.js";

const SEGMENT_COLORS = ["#16a34a", "#d97706", "var(--destructive)"];
const BURST_COLORS = ["#16a34a", "#d97706", "#dc2626", "#3b82f6", "#ec4899"];

function Odometer({ value }) {
  const digits = String(Math.max(0, Math.floor(Number(value) || 0)));
  return (
    <span className="u059-od" role="text" aria-label={digits}>
      {digits.split("").map((digit, i) => (
        <span key={i} style={{ "--d": digit }}>
          {Array.from({ length: 10 }, (_, n) => <i key={n}>{n}</i>)}
        </span>
      ))}
    </span>
  );
}

export default function PollCard({ msg, conv }) {
  const poll = useMemo(() => pollOf(msg.content), [msg.content]);
  const segRef = useRef(null);
  const cardRef = useRef(null);
  const myId = useAuth((s) => s.user?.id);
  const myName = useAuth((s) => s.user?.username);
  const members = useChat((s) => s.members[String(conv.id)]);

  if (!poll?.pollId) return null;

  const options = pollOptionsOf(poll);
  const votes = poll.votes ?? {};
  const myVote = votes[String(myId)] ?? null;
  const counts = pollCounts(poll, options);
  const totalVotes = Object.keys(votes).length;
  const leadCount = counts[0] ?? 0;
  const names = (id, fallback) =>
    memberName(conv.id, id, members?.find((m) => String(m.id) === String(id))?.username ?? fallback) ?? "ẩn danh";

  function burstFrom(button) {
    const card = cardRef.current;
    if (!card || !button) return;
    const crect = card.getBoundingClientRect();
    const rect = button.getBoundingClientRect();
    const cx = rect.left - crect.left + rect.width / 2;
    const cy = rect.top - crect.top + 10;
    for (let i = 0; i < 16; i++) {
      const p = document.createElement("i");
      p.className = "u059-cf";
      p.style.background = BURST_COLORS[i % BURST_COLORS.length];
      card.appendChild(p);
      const angle = -Math.PI / 2 + (Math.random() - 0.5) * 2.2;
      const speed = 50 + Math.random() * 60;
      const dx = Math.cos(angle) * speed;
      const dy = Math.sin(angle) * speed;
      p.animate([
        { transform: `translate(${cx}px, ${cy}px) rotate(0deg)`, opacity: 1 },
        { transform: `translate(${cx + dx}px, ${cy + dy}px) rotate(${Math.random() * 360}deg)`, opacity: 1, offset: 0.6 },
        { transform: `translate(${cx + dx * 1.2}px, ${cy + dy + 60}px) rotate(${Math.random() * 720}deg)`, opacity: 0 },
      ], { duration: 850 + Math.random() * 300, easing: "cubic-bezier(.2,.7,.4,1)" }).onfinish = () => p.remove();
    }
  }

  function pill(pos) {
    const seg = segRef.current;
    if (!seg) return;
    const k = seg.querySelector(".u059-k");
    if (!k) return;
    const width = seg.clientWidth / options.length;
    k.style.setProperty("--x", `${width * pos}px`);
    k.style.setProperty("--w", `${width}px`);
    k.style.setProperty("--kc", SEGMENT_COLORS[pos] ?? "var(--accent)");
    k.style.setProperty("--ko", "1");
  }

  useEffect(() => {
    if (myVote != null && options[myVote]) pill(myVote);
    else {
      const k = segRef.current?.querySelector(".u059-k");
      k?.style.setProperty("--ko", "0");
    }
  });

  async function vote(index, event) {
    if (index < 0 || index >= options.length) return;
    const next = {
      ...poll,
      votes: { ...votes, [String(myId)]: index },
      rev: (poll.rev ?? 0) + 1,
      updatedAt: new Date().toISOString(),
      updatedByName: myName ?? "",
    };
    if (votes[String(myId)] !== index && options[0] === "Tham gia") burstFrom(event.currentTarget);
    try {
      sendMessage(conv.id, serializePoll(next));
    } catch (e) {
      useUi.getState().flashError(e.message || "Không gửi được phiếu bình chọn.");
    }
  }

  const voters = Object.entries(votes)
    .sort((a, b) => String(b[1]).localeCompare(String(a[1])))
    .map(([id, choice]) => ({ id, choice }))
    .slice(0, 8);
  const overflow = totalVotes - voters.length;
  const capacityLeft = poll.capacity != null ? Math.max(0, Number(poll.capacity) - leadCount) : null;
  const capRow = options.map((label, i) => ({ label, count: counts[i] ?? 0 }));
  const capTotal = Math.max(1, capRow.reduce((sum, r) => sum + r.count, 0));

  return (
    <div className="u059" ref={cardRef}>
      <div className="u059-head">
        <div className="u059-date" aria-hidden="true">
          <small>{(poll.deadline ? new Date(poll.deadline) : new Date(msg.createdAt)).toLocaleString("vi-VN", { month: "short" }).toUpperCase()}</small>
          <b>{(poll.deadline ? new Date(poll.deadline) : new Date(msg.createdAt)).getDate()}</b>
        </div>
        <div className="u059-head-body">
          <span className="u059-tag">{poll.kind === "rsvp" ? "Điểm danh sự kiện" : "Bình chọn tập thể"}</span>
          <h3 className="u059-t">{poll.title}</h3>
          <div className="u059-m">
            {poll.deadline && <span><CalendarHeart size={14} /> Hạn {new Date(poll.deadline).toLocaleString("vi-VN", { hour: "2-digit", minute: "2-digit", day: "2-digit", month: "2-digit" })}</span>}
            {poll.place && <span><MapPin size={14} /> {poll.place}</span>}
            {poll.creatorName ? <span>Tạo bởi {poll.creatorName}</span> : null}
          </div>
        </div>
      </div>

      <div className="u059-ppl">
        <div className="u059-stack" aria-hidden="true">
          {voters.map(({ id, choice }) => (
            <span key={id} className="u059-av" title={`${names(id)} · ${options[choice] ?? "—"}`}>
              <Avatar name={names(id, "Ẩn")} size={24} />
            </span>
          ))}
          {overflow > 0 && <span className="u059-more">+{overflow}</span>}
        </div>
        <span className="u059-cnt" aria-live="polite">
          <Odometer value={leadCount} /> phiếu cho "{options[0] ?? "phương án 1"}"
        </span>
        {capacityLeft != null && (
          <span style={{ marginLeft: "auto", fontSize: 11, fontWeight: 600, color: "#16a34a", whiteSpace: "nowrap" }}>
            {capacityLeft} chỗ còn trống
          </span>
        )}
      </div>

      <div className="u059-cap">
        <div className="u059-cap-row">
          {capRow.map((row) => (
            <span key={row.label}>
              {row.label} · <b>{row.count || ""}</b>
            </span>
          ))}
        </div>
        <div className="u059-cap-bar">
          {capRow.map((row, i) => (
            <i key={row.label} className={`c${i}`} style={{ width: `${(row.count / capTotal) * 100}%` }} />
          ))}
        </div>
        {poll.capacity != null && (
          <div className="u059-cap-row" style={{ marginTop: 3 }}>
            <span>Tổng phiếu bầu: <b>{totalVotes}</b></span>
            <span>Sức chứa: <b>{poll.capacity}</b></span>
          </div>
        )}
      </div>

      <div className="u059-seg" ref={segRef} role="radiogroup" aria-label={poll.title}>
        <span className="u059-k" aria-hidden="true" />
        {options.map((label, i) => (
          <button
            key={label + i}
            type="button"
            role="radio"
            aria-checked={myVote === i}
            aria-label={label}
            onClick={(e) => vote(i, e)}
          >
            {label}
          </button>
        ))}
      </div>
      <span className="u059-cnt" style={{ padding: "0 10px 10px" }}>
        {totalVotes > 0 ? `${totalVotes} phiếu đã phản hồi` : `Chưa có ai phản hồi — hẹn đồng bộ qua WebSocket`}
      </span>
    </div>
  );
}

