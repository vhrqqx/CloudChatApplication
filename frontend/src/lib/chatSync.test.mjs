import { test } from "node:test";
import assert from "node:assert/strict";
import { useChat } from "../store/chat.js";
import { serializeReply, parseReply } from "./reply.js";

test("edits update previews without increasing unread counts, and cannot revive withdrawn messages", () => {
  const msg = { id: 7, conversationId: 12, content: "10h", version: 0, senderId: 3 };
  useChat.setState({items: [{id:12, previewId:7, preview:"10h", unreadCount:1}], messages: {12:{list:[msg]}}});
  const chat = useChat.getState();
  chat.applyChanged({...msg, content:"14h", version:1, editedAt:"2026-12-15T10:00Z"});
  chat.applyChanged(msg);
  assert.equal(useChat.getState().items[0].preview, "14h");
  assert.equal(useChat.getState().items[0].unreadCount, 1);
  chat.applyDeleted({conversationId:12, messageId:7, deleterId:3});
  chat.applyChanged({...msg, version:3});
  assert.equal(useChat.getState().messages[12].list[0].content, "");
  assert.equal(useChat.getState().items[0].preview, "Tin nhắn đã thu hồi");
});

test("an edit and recall refresh a quote outside the current history page", () => {
  const reply = {id: 88, content: serializeReply({originalMessageId:7, senderName:"Mai"}, "OK")};
  useChat.setState({items: [], messages: {12:{list:[reply]}}});
  const chat = useChat.getState();
  const edit = {conversationId:12, id:7, content:"14h", version:1};
  chat.applyChanged(edit);
  assert.equal(useChat.getState().messages[12].quoted[7].content, "14h");
  chat.applyDeleted({conversationId:12, messageId:7, deleterId:3});
  chat.applyChanged(edit);
  assert.deepEqual(useChat.getState().messages[12].quoted[7], {id:7, deleted:true});
  assert.equal(useChat.getState().messages[12].list.length, 1);
});

test("new replies reference the original without embedding a second copy", () => {
  const value = serializeReply({originalMessageId:7, senderName:"Mai", content:"Giá cũ"}, "Đã nhận");
  assert.ok(!value.includes("Giá cũ"));
  assert.equal(parseReply(value).originalMessageId, "7");
  assert.equal(parseReply(value).text, "Đã nhận");
});
