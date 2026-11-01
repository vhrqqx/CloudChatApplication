import { useEffect, useMemo, useRef, useState } from "react";
import { Play, Pause, CaretDown, CaretUp, ClosedCaptioning } from "@phosphor-icons/react";
import { apiBinary } from "../../lib/api.js";
import { fmtClock, voiceOf } from "../../lib/missions.js";
import WaveDots from "./WaveDots.jsx";

const blobCache = new Map();
const pendingCache = new Map();
const RATES = [1, 1.5, 2];

function audioBlob(attachmentId) {
  const key = String(attachmentId);
  if (blobCache.has(key)) return Promise.resolve(blobCache.get(key));
  if (!pendingCache.has(key)) {
    pendingCache.set(key, apiBinary(`/attachment/${key}/download`).then((blob) => {
      const url = URL.createObjectURL(blob);
      blobCache.set(key, url);
      pendingCache.delete(key);
      return url;
    }).catch((error) => { pendingCache.delete(key); throw error; }));
  }
  return pendingCache.get(key);
}

export default function VoiceBubble({ msg, conv, isMine }) {
  const voice = useMemo(() => voiceOf(msg.content), [msg.content]);
  const [url, setUrl] = useState(blobCache.get(String(voice?.attachmentId)) ?? null);
  const [loadError, setLoadError] = useState(false);
  const [playing, setPlaying] = useState(false);
  const [position, setPosition] = useState(0);
  const [rateIndex, setRateIndex] = useState(0);
  const [open, setOpen] = useState(true);
  const audioRef = useRef(null);
  const objectUrlRef = useRef(null);

  useEffect(() => {
    if (url) return;
    let alive = true;
    audioBlob(voice.attachmentId)
      .then((value) => { if (alive) setUrl(value); })
      .catch(() => { if (alive) setLoadError(true); });
    return () => { alive = false; };
  }, [url, voice?.attachmentId]);

  useEffect(() => () => {
    audioRef.current?.pause?.();
    if (objectUrlRef.current) URL.revokeObjectURL(objectUrlRef.current);
  }, []);

  const total = Math.max(Number(voice?.duration) || 0, Math.round(audioRef.current?.duration || 0));
  const progress = total ? Math.min(1, position / total) : 0;

  async function toggle() {
    if (!url || loadError) {
      if (!loadError) setLoadError((v) => v);
      return;
    }
    let audio = audioRef.current;
    if (!audio) {
      audio = new Audio(url);
      audioRef.current = audio;
      audio.addEventListener("timeupdate", () => setPosition(audio.currentTime || 0));
      audio.addEventListener("ended", () => { setPlaying(false); setPosition(0); });
      audio.playbackRate = RATES[rateIndex];
    }
    if (playing) {
      audio.pause();
      setPlaying(false);
    } else {
      try {
        await audio.play();
        setPlaying(true);
      } catch {
        setLoadError(true);
      }
    }
  }

  function cycleRate() {
    const next = (rateIndex + 1) % RATES.length;
    setRateIndex(next);
    if (audioRef.current) audioRef.current.playbackRate = RATES[next];
  }

  if (!voice) return null;
  const transcript = String(voice.transcript ?? "").trim();

  return (
    <div className="voice-card">
      <div className="voice-player">
        <button
          type="button"
          className="voice-play"
          aria-label={playing ? "Tạm dừng tin nhắn thoại" : "Phát tin nhắn thoại"}
          disabled={!url && !loadError}
          onClick={toggle}
        >
          {url ? (playing ? <Pause size={16} weight="fill" /> : <Play size={16} weight="fill" />) : null}
        </button>
        <WaveDots progress={progress} playing={playing} muted={loadError} />
        <span className="voice-time">{fmtClock(total)}</span>
        <button type="button" className="voice-rate" onClick={cycleRate} aria-label="Đổi tốc độ phát">
          {RATES[rateIndex]}x
        </button>
      </div>
      {loadError && (
        <span style={{ fontSize: 11, color: "var(--text-secondary)" }}>
          Không tải được bản ghi âm (tệp có thể đã bị thu hồi hoặc bạn không còn quyền truy cập).
        </span>
      )}
      {!loadError && !url && (
        <span style={{ fontSize: 11, color: "var(--text-secondary)" }} role="status">Đang tải bản ghi âm…</span>
      )}
      <div className="voice-transcript">
        <button
          type="button"
          onClick={() => setOpen((v) => !v)}
          className="voice-transcript-label"
          aria-expanded={open}
          style={{ border: "none", background: "none", width: "100%", cursor: "pointer" }}
        >
          <ClosedCaptioning size={12} />
          Bản dịch văn bản (Voice-to-Text)
          <span style={{ marginLeft: "auto", display: "inline-flex" }}>
            {open ? <CaretUp size={12} /> : <CaretDown size={12} />}
          </span>
        </button>
        {open && (
          <div className={`voice-transcript-body ${transcript ? "" : "empty"}`}>
            {transcript || "(Không nhận diện được giọng nói — bấm Play để nghe âm thanh)"}
          </div>
        )}
      </div>
      <span className="tnum" style={{ fontSize: 10, color: "var(--text-secondary)" }}>
        Tin nhắn thoại
      </span>
    </div>
  );
}
