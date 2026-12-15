import { isExtraImageLabel, isImageMessage } from './images.js';
import { nebulaMessage } from './nebula.js';
import { memberName } from '../store/nebula.js';
import { isAccountRestricted } from '../store/accountPolicies.js';
import { useNotifications } from '../store/notifications.js';
import { useChat, messagePreview } from '../store/chat.js';
import { useAuth } from '../store/auth.js';
import { parseReply } from './reply.js';
import { isConversationMuted } from './conversationPreferences.js';
import { mentionParts } from './mentions.js';
export function notifyMessage(msg) {
  if (nebulaMessage(msg?.content)?.hidden) return;
  const user = useAuth.getState().user;
  if (!user || !msg?.id || String(msg.senderId) === String(user.id)) return;
  const state = useChat.getState();
  const list = state.messages[String(msg.conversationId)]?.list;
  if (list?.some((m) => String(m.id) === String(msg.id)) || isExtraImageLabel(msg, list?.at(-1))) return;
  const conv = state.items.find((c) => String(c.id) === String(msg.conversationId));
  if (!conv) return;
  if (conv.type === "DIRECT" && conv.others?.some((o) => isAccountRestricted(o.id))) return;
  const mentioned = !isImageMessage(msg) && conv.type === 'GROUP' && mentionParts(parseReply(msg.content)?.text ?? msg.content, [user.username, user.username?.replaceAll(' ', '_'), memberName(conv.id,user.id,user.username), memberName(conv.id,user.id,user.username)?.replaceAll(' ', '_'), 'Tất cả']).some((p) => p.name);
  const visible = String(state.selectedId) === String(conv.id) || (state.splitOpen && String(state.secondaryId) === String(conv.id));
  if (!mentioned && visible) return;
  const name = state.members[String(conv.id)]?.find((m) => String(m.id) === String(msg.senderId))?.username ?? 'Thành viên';
  const notification = { id: `message-${conv.id}-${msg.id}`, kind: mentioned ? 'mention' : 'message', conversationId: conv.id, text: mentioned ? `${name} đã nhắc đến bạn trong nhóm [${conv.displayName}]` : conv.type === "DIRECT" ? `${name} gửi tin nhắn` : `${name} gửi tin nhắn · ${conv.displayName}`, detail: messagePreview(msg) };
  if (mentioned) useNotifications.getState().push(notification);
  else if (!isConversationMuted(user.id, conv.id)) useNotifications.getState().toast(notification);
}
