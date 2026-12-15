export const IMAGE_PREVIEW = "[ảnh]";

export function isImageFile(name, type) {
  return /^image\//i.test(type ?? "") ||
    /\.(?:jpe?g|jfif|png|apng|gif|webp|bmp|svg|heic|heif|avif|ico|tiff?)$/i.test(name ?? "");
}

export function isImageMessage(message) {
  if (!message || message.deleted || message.deletedInfo) return false;
  const file = message.attachment ?? message;
  return isImageFile(file.filename ?? message.filename ?? /^\[File:(.*)\]$/.exec(message.content)?.[1],
    file.contentType || message.contentType);
}

export function isImageLabel(text) {
  return typeof text === 'string' && text.length <= 16 && /^(?:ảnh|\[ảnh\])$/iu.test(text.trim().normalize('NFC'));
}

// Older clients could submit a label as a separate text immediately after the upload.
export function isExtraImageLabel(current, previous) {
  if (!isImageLabel(current?.content) || !isImageMessage(previous) || isImageMessage(current) ||
      current.deleted || current.deletedInfo || current.editedAt ||
      String(current.senderId) !== String(previous.senderId)) return false;
  const elapsed = Date.parse(current.createdAt) - Date.parse(previous.createdAt);
  return elapsed >= 0 && elapsed <= 2000;
}

export async function prepareImage(file) {
  if (!isImageFile(file.name, file.type)) return file;
  if (/\.(?:jpe?g|png|gif|webp|bmp)$/i.test(file.name)) return file;

  // Keep the server's byte and extension checks. Convert formats it cannot store locally.
  const base = file.name.replace(/\.[^.]*$/, "") || "image";
  try {
    if (/\.hei[cf]$/i.test(file.name) || /^image\/hei[cf]/i.test(file.type)) {
      const { heicTo } = await import("heic-to");
      const jpeg = await heicTo({ blob: file, type: "image/jpeg", quality: 0.94 });
      return new File([jpeg], base + ".jpg", { type: "image/jpeg" });
    }
    const ext = { "image/jpeg": "jpg", "image/png": "png", "image/webp": "webp",
      "image/gif": "gif", "image/bmp": "bmp" }[file.type];
    if (ext) return new File([file], base + "." + ext, { type: file.type });

    const bitmap = await createImageBitmap(file);
    try {
      const canvas = document.createElement("canvas");
      canvas.width = bitmap.width;
      canvas.height = bitmap.height;
      canvas.getContext("2d").drawImage(bitmap, 0, 0);
      const png = await new Promise((resolve) => canvas.toBlob(resolve, "image/png"));
      if (!png) throw new Error();
      return new File([png], base + ".png", { type: "image/png" });
    } finally {
      bitmap.close();
    }
  } catch {
    throw new Error(`Không đọc được “${file.name}”. Hãy thử xuất ảnh sang JPEG hoặc PNG.`);
  }
}
