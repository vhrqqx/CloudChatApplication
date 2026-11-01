const BARS = Array.from({ length: 14 }, (_, i) => {
  const seq = [0.55, 0.8, 0.35, 0.95, 0.65, 0.45, 0.85, 0.4, 0.9, 0.6, 0.75, 0.5, 0.95, 0.3];
  return { i, h: seq[i] };
});

export default function WaveDots({ level = 0, progress, playing = false, muted = false }) {
  const hasProgress = typeof progress === "number" && Number.isFinite(progress);
  const p = Math.max(0, Math.min(1, hasProgress ? progress : (typeof level === "number" ? level : 0)));
  return (
    <span
      className={`u084 ${hasProgress ? "" : "on"} ${muted ? "muted" : ""}`}
      aria-hidden="true"
    >
      {BARS.map(({ i, h }) => {
        const scale = hasProgress ? 1 : Math.max(0.12, 0.15 + p * 0.85 * h);
        let style = { "--i": i, "--h": (h * scale).toFixed(3) };
        if (hasProgress) {
          const on = i / (BARS.length - 1) <= p + 1e-6;
          style = { ...style, height: `${Math.max(5, Math.round(h * 16))}px`, background: on ? "var(--accent)" : "var(--border)" };
          if (playing) style.animation = `u084-wave 1.1s ease-in-out ${i * -0.09}s infinite`;
        }
        return <i key={i} style={style} />;
      })}
    </span>
  );
}
