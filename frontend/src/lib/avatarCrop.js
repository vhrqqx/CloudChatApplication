export const initialCrop = { zoom: 1, x: 0.5, y: 0.5 };
const clamp = (n, min, max) => Math.max(min, Math.min(n, max));

export function cropRect({ width, height }, crop) {
  const size = Math.min(width, height) / clamp(crop.zoom, 1, 4);
  return {
    left: clamp(crop.x * width - size / 2, 0, width - size),
    top: clamp(crop.y * height - size / 2, 0, height - size),
    size,
  };
}

// Viewport distances are fractions of the circular frame, independent of screen size.
export function moveCrop(image, from, dx, dy, zoom = from.zoom) {
  const start = cropRect(image, from);
  const next = {
    zoom: clamp(zoom, 1, 4),
    x: from.x - (dx * start.size) / image.width,
    y: from.y - (dy * start.size) / image.height,
  };
  const { left, top, size } = cropRect(image, next);
  return { zoom: next.zoom, x: (left + size / 2) / image.width, y: (top + size / 2) / image.height };
}

export function renderAvatar(image, crop = initialCrop) {
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = 320;
  const ctx = canvas.getContext("2d");
  ctx.fillStyle = "#fff";
  ctx.fillRect(0, 0, 320, 320);
  ctx.imageSmoothingQuality = "high";
  const { left, top, size } = cropRect(image, crop);
  ctx.drawImage(image, left, top, size, size, 0, 0, 320, 320);
  return new Promise((resolve, reject) => canvas.toBlob(
    (blob) => blob ? resolve(blob) : reject(new Error("Không thể cắt ảnh.")), "image/jpeg", 0.94
  ));
}
