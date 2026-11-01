export const VOICE_PREFIX = "[VOICE_V1]:";
export const TASK_PREFIX = "[TASK_V1]:";
export const POLL_PREFIX = "[POLL_V1]:";
export const VOICE_FILE_PREFIX = "voice-";

function parsePrefixed(prefix, content) {
  if (typeof content !== "string" || !content.startsWith(prefix)) return null;
  try {
    const data = JSON.parse(content.slice(prefix.length));
    return data && typeof data === "object" ? data : null;
  } catch {
    return null;
  }
}

export function voiceOf(content) {
  return parsePrefixed(VOICE_PREFIX, content);
}

export function taskOf(content) {
  return parsePrefixed(TASK_PREFIX, content);
}

export function pollOf(content) {
  return parsePrefixed(POLL_PREFIX, content);
}

export function missionKey(content) {
  const task = taskOf(content);
  if (task?.taskId != null) return `task:${task.taskId}`;
  const poll = pollOf(content);
  if (poll?.pollId != null) return `poll:${poll.pollId}`;
  return null;
}

export function isVoiceCarrier(content) {
  if (typeof content !== "string") return false;
  if (!content.startsWith("[File:") || !content.endsWith("]")) return false;
  return content.slice(6, -1).startsWith(VOICE_FILE_PREFIX);
}

export function serializeVoice({ attachmentId, duration, transcript }) {
  return `${VOICE_PREFIX}${JSON.stringify({
    attachmentId: attachmentId ?? null,
    duration: Math.max(0, Math.round(duration ?? 0)),
    transcript: String(transcript ?? "").slice(0, 1000),
  })}`;
}

export function serializeTask(task) {
  return `${TASK_PREFIX}${JSON.stringify(task)}`;
}

export function serializePoll(poll) {
  return `${POLL_PREFIX}${JSON.stringify(poll)}`;
}

export const DEFAULT_POLL_OPTIONS = ["Đồng ý", "Phân vân", "Từ chối"];
export const DEFAULT_RSVP_OPTIONS = ["Tham gia", "Có thể", "Báo bận"];

export function pollOptionsOf(poll) {
  return Array.isArray(poll?.options) && poll.options.length
    ? poll.options.slice(0, 4)
    : poll?.kind === "rsvp"
      ? DEFAULT_RSVP_OPTIONS
      : DEFAULT_POLL_OPTIONS;
}

export function pollCounts(poll, options) {
  return options.map((_, i) =>
    Object.values(poll?.votes ?? {}).filter((v) => Number(v) === i).length,
  );
}

export function collapseMissions(list) {
  const latest = new Map();
  list.forEach((msg, index) => {
    const key = missionKey(msg?.content);
    if (key) latest.set(key, index);
  });
  return list.filter((msg, index) => {
    const key = missionKey(msg?.content);
    return !key || latest.get(key) === index;
  });
}

export function collectMissions(list) {
  const tasks = new Map();
  const polls = new Map();
  for (const msg of list ?? []) {
    if (msg?.deletedInfo) continue;
    const task = taskOf(msg?.content);
    if (task?.taskId != null) tasks.set(String(task.taskId), task);
    const poll = pollOf(msg?.content);
    if (poll?.pollId != null) polls.set(String(poll.pollId), { ...poll, messageId: msg.id });
  }
  return {
    tasks: [...tasks.values()],
    polls: [...polls.values()],
  };
}

export function missionPreview(content) {
  const voice = voiceOf(content);
  if (voice) {
    const text = String(voice.transcript ?? "").trim();
    return text ? `🎤 [Tin nhắn thoại] "${text.slice(0, 80)}"` : "🎤 [Tin nhắn thoại]";
  }
  const carrier = isVoiceCarrier(content);
  if (carrier) return "🎤 [Tin nhắn thoại]";
  const task = taskOf(content);
  if (task?.title) return `[Công việc] ${task.title}`;
  const poll = pollOf(content);
  if (poll?.title) return `[${poll.kind === "rsvp" ? "Điểm danh" : "Bình chọn"}] ${poll.title}`;
  return null;
}

export function fmtClock(totalSeconds) {
  const safe = Math.max(0, Math.round(Number(totalSeconds) || 0));
  const m = Math.floor(safe / 60);
  const s = safe % 60;
  return `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
}

export function timestampId(prefix) {
  return `${prefix}${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
}

export function overlaps(aStart, aEnd, bStart, bEnd) {
  return aStart < bEnd && bStart < aEnd;
}

export function findFreeSlot(candidates, moved, all) {
  const movedStart = new Date(moved?.startAt).getTime();
  const movedEnd = new Date(moved?.endAt).getTime();
  if (!Number.isFinite(movedStart) || !Number.isFinite(movedEnd)) return null;
  const sorted = (all ?? [])
    .filter((item) => item.id !== moved.id)
    .map((item) => ({ id: item.id, start: new Date(item.startAt).getTime(), end: new Date(item.endAt).getTime() }))
    .filter((item) => Number.isFinite(item.start) && Number.isFinite(item.end))
    .sort((a, b) => a.start - b.start);
  let start = movedStart;
  const duration = movedEnd - movedStart;
  for (const slot of sorted) {
    if (overlaps(start, start + duration, slot.start, slot.end)) {
      start = slot.end;
    }
  }
  return { startAt: new Date(start).toISOString(), endAt: new Date(start + duration).toISOString() };
}
