import { useEffect, useRef, useState } from "react";

const MIME_CANDIDATES = [
  "audio/webm;codecs=opus",
  "audio/webm",
  "audio/ogg;codecs=opus",
  "audio/mp4",
];

export default function useVoiceRecorder(conversationId) {
  const [active, setActive] = useState(false);
  const [seconds, setSeconds] = useState(0);
  const [level, setLevel] = useState(0);
  const [hasRecognition, setHasRecognition] = useState(true);

  const chunksRef = useRef([]);
  const recorderRef = useRef(null);
  const streamRef = useRef(null);
  const ctxRef = useRef(null);
  const analyserRef = useRef(null);
  const rafRef = useRef(0);
  const timerRef = useRef(0);
  const startedAtRef = useRef(0);
  const lastPushRef = useRef(0);
  const liveRef = useRef(false);
  const stoppedRef = useRef(false);
  const stopWaitersRef = useRef([]);
  const recogRef = useRef(null);
  const finalsRef = useRef("");
  const interimRef = useRef("");
  const conversationRef = useRef(conversationId);
  const [transcript, setTranscript] = useState("");

  conversationRef.current = conversationId;

  function cleanup() {
    cancelAnimationFrame(rafRef.current);
    clearInterval(timerRef.current);
    try { recogRef.current?.stop?.(); } catch {}
    recogRef.current = null;
    try { recorderRef.current?.state === "recording" && recorderRef.current.stop(); } catch {}
    recorderRef.current = null;
    streamRef.current?.getTracks().forEach((track) => track.stop());
    streamRef.current = null;
    try { ctxRef.current?.close?.(); } catch {}
    ctxRef.current = null;
    analyserRef.current = null;
    liveRef.current = false;
    stoppedRef.current = false;
    chunksRef.current = [];
    finalsRef.current = "";
    interimRef.current = "";
  }

  function reset() {
    cleanup();
    setActive(false);
    setSeconds(0);
    setLevel(0);
    setTranscript("");
    setHasRecognition(true);
  }

  async function start() {
    if (liveRef.current) return;
    let stream;
    try {
      stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    } catch {
      throw new Error("Không truy cập được micro — hãy cấp quyền ghi âm trong trình duyệt.");
    }
    reset();
    streamRef.current = stream;
    liveRef.current = true;
    startedAtRef.current = Date.now();

    const mimeType = MIME_CANDIDATES.find((type) => MediaRecorder.isTypeSupported?.(type)) ?? "";
    const recorder = new MediaRecorder(stream, mimeType ? { mimeType } : undefined);
    recorderRef.current = recorder;
    recorder.ondataavailable = (e) => { if (e.data?.size) chunksRef.current.push(e.data); };
    recorder.onstop = () => {
      const waiters = stopWaitersRef.current;
      stopWaitersRef.current = [];
      const blob = new Blob(chunksRef.current, { type: mimeType || recorder.mimeType || "audio/webm" });
      const duration = Math.max(1, Math.round((Date.now() - startedAtRef.current) / 1000));
      waiters.forEach((resolve) => resolve({ blob, duration }));
    };

    try {
      const Ctx = window.AudioContext || window.webkitAudioContext;
      if (Ctx) {
        const ctx = new Ctx();
        const source = ctx.createMediaStreamSource(stream);
        const analyser = ctx.createAnalyser();
        analyser.fftSize = 256;
        source.connect(analyser);
        ctxRef.current = ctx;
        analyserRef.current = analyser;
        const buffer = new Uint8Array(analyser.frequencyBinCount);
        const tick = () => {
          if (!liveRef.current || !analyserRef.current) return;
          analyserRef.current.getByteTimeDomainData(buffer);
          let sum = 0;
          for (const value of buffer) sum += (value - 128) ** 2;
          const rms = Math.min(1, Math.sqrt(sum / buffer.length) / 45);
          const now = performance.now();
          if (now - lastPushRef.current > 70) {
            lastPushRef.current = now;
            setLevel(rms);
          }
          rafRef.current = requestAnimationFrame(tick);
        };
        rafRef.current = requestAnimationFrame(tick);
      }
    } catch {}

    const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (SR) {
      setHasRecognition(true);
      const recognize = new SR();
      recognize.lang = "vi-VN";
      recognize.continuous = true;
      recognize.interimResults = true;
      recognize.onresult = (event) => {
        let interim = "";
        for (let i = event.resultIndex; i < event.results.length; i++) {
          const result = event.results[i];
          if (result.isFinal) finalsRef.current += result[0].transcript + " ";
          else interim += result[0].transcript;
        }
        interimRef.current = interim;
        setTranscript(`${finalsRef.current}${interim}`.trim().replace(/\s+/g, " "));
      };
      recognize.onerror = () => {};
      recognize.onend = () => {
        if (liveRef.current) {
          try { recognize.start(); } catch {}
        }
      };
      recognize.start();
      recogRef.current = recognize;
    } else {
      setHasRecognition(false);
    }

    stopWaitersRef.current = [];
    timerRef.current = setInterval(() => {
      setSeconds(Math.round((Date.now() - startedAtRef.current) / 1000));
    }, 250);
    recorder.start();
    setActive(true);
  }

  function finish() {
    const recorder = recorderRef.current;
    if (!recorder || recorder.state === "inactive") {
      return Promise.resolve(null);
    }
    return new Promise((resolve) => {
      stopWaitersRef.current.push((result) => {
        const transcript = `${finalsRef.current}${interimRef.current}`.trim().replace(/\s+/g, " ");
        const fixed = { ...result, transcript };
        cleanup();
        resolve(fixed);
      });
      try { recorder.stop(); } catch { resolve(null); }
    });
  }

  useEffect(() => () => { cleanup(); }, []);

  return { active, seconds, level, hasRecognition, transcript, reset, start, finish };
}
