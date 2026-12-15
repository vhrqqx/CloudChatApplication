import { useEffect } from "react";
import { create } from "zustand";
import { api, getToken } from "../lib/api.js";

const useImages = create(() => ({}));
const queued = new Set();
const pending = new Map();

function imageUrl(bytes) {
  return bytes ? "data:image/jpeg;base64," + bytes : null;
}

// Many messages can share the same sender. Request each visible account just once per batch.
function request(id) {
  if (!queued.size) queueMicrotask(flush);
  queued.add(id);
}

async function flush() {
  const ids = [...queued];
  queued.clear();
  if (!getToken()) return;
  for (let i = 0; i < ids.length; i += 32) {
    const batch = ids.slice(i, i + 32);
    const ticket = Symbol();
    for (const id of batch) pending.set(id, ticket);
    api("/avatars?ids=" + batch.join(",")).then((data) => {
      const images = {};
      for (const id of batch) {
        if (pending.get(id) === ticket) images[id] = imageUrl(data?.[id]);
      }
      useImages.setState(images);
    }).catch(() => {
      // Keep initials available when the network is offline.
    }).finally(() => {
      for (const id of batch) if (pending.get(id) === ticket) pending.delete(id);
    });
  }
}

export function useAvatar(userId) {
  const id = userId == null ? "" : String(userId);
  const src = useImages((state) => state[id]);
  useEffect(() => {
    if (/^[1-9]\d*$/.test(id) && src === undefined && !pending.has(id)) request(id);
  }, [id, src]);
  return src;
}

export function refreshAvatar(userId) {
  const id = String(userId);
  if (pending.has(id) || Object.hasOwn(useImages.getState(), id)) request(id);
}

export function resetAvatars() {
  pending.clear();
  queued.clear();
  useImages.setState({}, true);
}

export async function saveAvatar(userId, blob) {
  const token = getToken();
  const data = await api("/avatars/me", { method: "PUT", body: blob });
  if (!data?.[userId] || token !== getToken()) throw new Error("Không thể lưu hình đại diện.");
  pending.delete(String(userId));
  useImages.setState({ [userId]: imageUrl(data[userId]) });
}
