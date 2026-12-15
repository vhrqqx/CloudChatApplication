import { test } from "node:test";
import assert from "node:assert/strict";
import { isExtraImageLabel, prepareImage } from "./images.js";
import { useChat, messagePreview } from "../store/chat.js";

const photo = { id: 10, conversationId: 7, senderId: 8, content: "[File:voice-summer.PNG]",
  createdAt: "2026-01-01T00:00:00Z", attachmentId: 22, version: 0 };

test("image previews use a single label for history, live messages and nested attachments", () => {
  for (const message of [photo, { contentType: "image/jpeg" }, { attachment: { filename: "abc.HEIC" } },
    { content: "[File:ảnh.avif]" }, { content: "[File:ảnh.webp]" }]) {
    assert.equal(messagePreview(message), "[ảnh]");
  }
  assert.equal(messagePreview({ content: "ảnh" }), "ảnh");
  assert.equal(messagePreview({ ...photo, deleted: true }), "Tin nhắn đã thu hồi");
  assert.equal(messagePreview({ content: "[File:notes.txt]" }), "[Tệp: notes.txt]");
});

test("forwarded files keep Vietnamese labels while photos retain the image-only preview", () => {
  assert.equal(messagePreview({ forwarded: true, filename: "Báo giá.xlsx" }), "Đã chuyển tiếp · [Tệp: Báo giá.xlsx]");
  assert.equal(messagePreview({ forwarded: true, filename: "ảnh.jpg" }), "[ảnh]");
});

test("only consecutive labels from the same sender are treated as duplicate photo labels", () => {
  const label = { senderId: 8, content: "Ảnh", createdAt: "2026-01-01T00:00:01Z" };
  assert.ok(isExtraImageLabel(label, photo));
  assert.ok(!isExtraImageLabel({ ...label, content: "Ảnh hôm nay" }, photo));
  assert.ok(!isExtraImageLabel({ ...label, senderId: 9 }, photo));
  assert.ok(!isExtraImageLabel({ ...label, createdAt: "2026-01-01T00:01:00Z" }, photo));
  assert.ok(!isExtraImageLabel(label, { ...photo, deleted: true }));
});

test("uploads retain supported images and normalize JPEG filenames", async () => {
  const png = new File(["fixture"], "a.png", { type: "image/png" });
  assert.equal(await prepareImage(png), png);
  const jpeg = new File(["fixture"], "a.jfif", { type: "image/jpeg" });
  assert.equal((await prepareImage(jpeg)).name, "a.jpg");
});

test("repeated delivery and out-of-order reactions do not change unread counts or previews", () => {
  useChat.setState({ items: [{ id: 7 }], messages: {} });
  const chat = useChat.getState();
  chat.applyIncoming(photo);
  chat.applyIncoming(photo);
  chat.applyReaction({ conversationId: 7, messageId: 10, version: 2, reactions: { 8: "👍" } });
  chat.applyReaction({ conversationId: 7, messageId: 10, version: 1, reactions: {} });
  const { items, messages } = useChat.getState();
  assert.equal(items[0].preview, "[ảnh]");
  assert.equal(items[0].unreadCount, 1);
  assert.equal(messages[7].list.length, 1);
  assert.equal(messages[7].list[0].reactions[8], "👍");
});
