import { useMemo, useState } from "react";
import { CaretLeft, CaretRight } from "@phosphor-icons/react";
import { fmtClock, findFreeSlot } from "../../lib/missions.js";

const START_HOUR = 8;
const END_HOUR = 21;
const PX_PER_HOUR = 96;

function dayKey(value) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return null;
  return `${date.getFullYear()}-${date.getMonth()}-${date.getDate()}`;
}

function toMinutes(value) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return null;
  return date.getHours() * 60 + date.getMinutes();
}

  function slotTasks(tasks, day) {
  return (tasks ?? [])
    .filter((task) => task.startAt && task.endAt && dayKey(task.startAt) === day)
    .map((task) => ({
      ...task,
      key: String(task.taskId ?? task.title),
      start: toMinutes(task.startAt),
      end: toMinutes(task.endAt),
      labelTime: fmtClock((toMinutes(task.startAt))) + " – " + fmtClock(toMinutes(task.endAt)),
    }))
    .filter((task) => task.start != null && task.end != null)
    .sort((a, b) => a.start - b.start);
}

export default function Timeline({ tasks, day, onDayChange, onResolve }) {
  const [offset, setOffset] = useState(0);
  const effectiveDay = useMemo(() => {
    if (day) return day;
    const base = new Date();
    base.setDate(base.getDate() + offset);
    return `${base.getFullYear()}-${base.getMonth()}-${base.getDate()}`;
  }, [day, offset]);

  const list = useMemo(() => slotTasks(tasks, effectiveDay), [tasks, effectiveDay]);
  const dayDate = useMemo(() => {
    const [y, m, d] = effectiveDay.split("-").map(Number);
    return new Date(y, m, d);
  }, [effectiveDay]);

  const conflicts = useMemo(() => {
    const found = [];
    for (let i = 0; i < list.length; i++) {
      for (let j = i + 1; j < list.length; j++) {
        const a = list[i];
        const b = list[j];
        const sameOwner = String(a.assigneeId ?? '') === String(b.assigneeId ?? '');
        if (!sameOwner) continue;
        if (a.start < b.end && b.start < a.end) {
          found.push({ a, b, from: Math.max(a.start, b.start), to: Math.min(a.end, b.end) });
        }
      }
    }
    return found;
  }, [list]);

  const overlapBands = useMemo(() => {
    if (!conflicts.length) return [];
    const grouped = new Map();
    let cursor = null;
    conflicts.forEach((c) => {
      if (cursor && c.from <= cursor.to + 0) {
        cursor.to = Math.max(cursor.to, c.to);
        cursor.items.push(c);
      } else {
        cursor = { from: c.from, to: c.to, items: [c] };
        grouped.set(cursor.from, cursor);
      }
    });
    return [...grouped.values()];
  }, [conflicts]);

  function resolve(band) {
    // band.items are conflict wrappers ({ a, b, from, to }), not slot tasks —
    // expand to the two endpoint tasks and reschedule the later writable one.
    const latest = (band?.items ?? [])
      .flatMap((c) => [c.a, c.b])
      .filter((c) => c && !c.readOnly)
      .sort((x, y) => y.start - x.start)[0];
    if (!latest) return;
    const slot = findFreeSlot(
      list.map((t) => ({ id: t.key, startAt: t.startAt, endAt: t.endAt })),
      { id: latest.key, startAt: latest.startAt, endAt: latest.endAt },
      list.map((t) => ({ id: t.key, startAt: t.startAt, endAt: t.endAt })),
    );
    if (!slot) return;
    onResolve?.(latest.taskId, slot, latest.title);
  }

  const height = (END_HOUR - START_HOUR) * PX_PER_HOUR;
  const topOf = (minutes) => ((minutes - START_HOUR * 60) / 60) * PX_PER_HOUR;

  return (
    <div className="u110">
      <div className="u110-head">
        <strong>Dòng thời gian công việc</strong>
        <span className="u110-day">
          <button type="button" aria-label="Ngày trước" onClick={() => setOffset((o) => o - 1)}><CaretLeft size={12} /></button>
          <span>{dayDate.toLocaleDateString("vi-VN", { weekday: "short", day: "2-digit", month: "2-digit" })}</span>
          <button type="button" aria-label="Ngày sau" onClick={() => setOffset((o) => o + 1)}><CaretRight size={12} /></button>
        </span>
      </div>
      {list.length === 0 ? (
        <div className="u110-empty">Trong ngày này chưa có công việc nào gắn khung giờ.</div>
      ) : (
        <div className="body" style={{ minHeight: 210 }}>
          <div className="hours" style={{ height }}>
            {Array.from({ length: END_HOUR - START_HOUR + 1 }, (_, i) => START_HOUR + i).map((hour) => (
              <div key={hour} className="hour" style={{ top: topOf(hour * 60) }}>
                <small>{String(hour).padStart(2, "0")}:00</small>
              </div>
            ))}
            {overlapBands.map((band) => (
              <div
                key={band.from}
                className="overlap"
                title={`Trùng khung giờ (Xung đột lịch): ${band.items.map((c) => c.a.title).join(", ")}`}
                style={{ top: topOf(band.from), height: Math.max(14, topOf(band.to) - topOf(band.from)) }}
              />
            ))}
            {list.map((task) => (
              <div
                key={task.key}
                className={`event ${task.moved ? "moved" : ""} ${task.draft ? "draft" : ""}`}
                style={{ top: topOf(task.start), height: Math.max(30, topOf(task.end) - topOf(task.start)) }}
                title={`${task.title} · ${task.labelTime}`}
              >
                <span>{task.title}</span>
                <small>{task.labelTime}</small>
              </div>
            ))}
          </div>
        </div>
      )}
      {conflicts.map((conflict) => (
        <button
          key={`${conflict.a.key}-${conflict.b.key}`}
          type="button"
          className="resolve"
          onClick={() => resolve(overlapBands.find((band) => band.items.includes(conflict)) ?? { items: [conflict] })}
        >
          Tự động sắp xếp lại giờ — "{conflict.a.title}" & "{conflict.b.title}"
        </button>
      ))}
    </div>
  );
}
