import type http from 'http';
import { WebSocket, WebSocketServer } from 'ws';
import { saveDataUrlAsMedia } from './media.ts';
import {
  createDefaultAdminPermissions,
  createDefaultGroupRestrictions,
  createFullOwnerPermissions,
  loadStore,
  makeDirectChatId,
  normalizeGroupDefaults,
  resolveCanonicalPeerId,
  resolveSessionUserId,
  saveStore,
  type AdminPermissionKey,
  type StoreSchema,
  type StoredAdminPermissions,
  type StoredAttachment,
  type StoredGroup,
  type StoredGroupAuditEntry,
  type StoredGroupRestrictions,
  type StoredMemberRestriction,
  type StoredMessage,
  type StoredPoll,
  type StoredPrivacy,
  type StoredReplyPreview,
  type StoredUser,
} from './store.ts';

export interface AiHistoryMessage {
  role: 'user' | 'model';
  parts: { text: string }[];
}

export interface RealtimeDeps {
  callGeminiWithRetry: (history: AiHistoryMessage[]) => Promise<string>;
  sanitizeAttachment: (raw: unknown) => StoredAttachment | undefined;
}

interface AuthedSocket extends WebSocket {
  userId1: string;
  token: string;
  clientIp: string;
  isAlive: boolean;
  cleanedUp: boolean;
  rooms: Set<string>;
  typingRooms: Set<string>;
  eventTimestamps: number[];
}

export function isActiveGroup(group: StoredGroup | undefined): group is StoredGroup {
  return Boolean(group && !group.deletedAt);
}

export function isGroupAdmin(group: StoredGroup, userId1: string): boolean {
  if (group.deletedAt) return false;
  return group.ownerId === userId1 || (group.adminIds ?? []).includes(userId1);
}

export function getAdminPermissions(group: StoredGroup, userId1: string): StoredAdminPermissions {
  if (group.deletedAt) {
    return {
      addMembers: false,
      removeMembers: false,
      inviteUsers: false,
      manageInviteLinks: false,
      changeName: false,
      changeAvatar: false,
      editDescription: false,
      pinMessages: false,
      deleteMessages: false,
      managePolls: false,
      restrictMembers: false,
      manageAdmins: false,
    };
  }
  if (group.ownerId === userId1) {
    return createFullOwnerPermissions();
  }
  if (!(group.adminIds ?? []).includes(userId1)) {
    return {
      addMembers: false,
      removeMembers: false,
      inviteUsers: false,
      manageInviteLinks: false,
      changeName: false,
      changeAvatar: false,
      editDescription: false,
      pinMessages: false,
      deleteMessages: false,
      managePolls: false,
      restrictMembers: false,
      manageAdmins: false,
    };
  }
  return group.adminPermissions?.[userId1] ?? createDefaultAdminPermissions(false);
}

export function hasGroupPermission(
  group: StoredGroup,
  userId1: string,
  perm: AdminPermissionKey
): boolean {
  if (group.deletedAt) return false;
  if (!group.memberIds.includes(userId1)) return false;
  if (group.ownerId === userId1) return true;
  if (!(group.adminIds ?? []).includes(userId1)) return false;
  return Boolean(getAdminPermissions(group, userId1)[perm]);
}

export function getActiveMemberRestriction(
  group: StoredGroup,
  userId1: string,
  now = Date.now()
): StoredMemberRestriction | null {
  const map = group.memberRestrictions;
  if (!map || !Object.prototype.hasOwnProperty.call(map, userId1)) return null;
  const r = map[userId1];
  if (!r) return null;
  if (typeof r.expiresAt === 'number' && r.expiresAt <= now) {
    delete map[userId1];
    return null;
  }
  return r;
}

export function containsLinkText(text: string): boolean {
  return /https?:\/\/|www\.|t\.me\/|xevrali\.app\//i.test(text);
}

export function checkGroupMessageAllowed(
  group: StoredGroup,
  userId1: string,
  text: string,
  attachment?: StoredAttachment
): { allowed: true } | { allowed: false; error: string } {
  if (group.deletedAt) {
    return { allowed: false, error: 'این گروه حذف شده است.' };
  }
  if ((group.bannedIds ?? []).includes(userId1)) {
    return { allowed: false, error: 'شما از این گروه مسدود شده‌اید.' };
  }
  if (!group.memberIds.includes(userId1)) {
    return { allowed: false, error: 'شما عضو این گروه/کانال نیستید.' };
  }
  if (group.ownerId === userId1) {
    return { allowed: true };
  }

  const admin = isGroupAdmin(group, userId1);
  if (group.kind === 'channel' && !admin) {
    return { allowed: false, error: 'فقط مدیران کانال می‌توانند پیام ارسال کنند.' };
  }

  const restrictions: StoredGroupRestrictions =
    group.restrictions ?? createDefaultGroupRestrictions(group.kind);
  const memberRes = getActiveMemberRestriction(group, userId1);

  const canSendMessages = (admin ? true : restrictions.sendMessages) && (memberRes ? memberRes.sendMessages : true);
  const canSendMedia = (admin ? true : restrictions.sendMedia) && (memberRes ? memberRes.sendMedia : true);
  const canSendVoice = (admin ? true : restrictions.sendVoice) && (memberRes ? memberRes.sendVoice : true);
  const canSendFiles = (admin ? true : restrictions.sendFiles) && (memberRes ? memberRes.sendFiles : true);
  const canSendLinks = (admin ? true : restrictions.sendLinks) && (memberRes ? memberRes.sendLinks : true);

  if (!canSendMessages) {
    return { allowed: false, error: 'ارسال پیام در این گروه برای شما محدود شده است.' };
  }
  if ((attachment?.type === 'image' || attachment?.type === 'video') && !canSendMedia) {
    return { allowed: false, error: 'ارسال تصویر و ویدیو در این گروه محدود شده است.' };
  }
  if (attachment?.type === 'audio' && !canSendVoice) {
    return { allowed: false, error: 'ارسال پیام صوتی در این گروه محدود شده است.' };
  }
  if (attachment?.type === 'file' && !canSendFiles) {
    return { allowed: false, error: 'ارسال سند و فایل در این گروه محدود شده است.' };
  }
  if (text && containsLinkText(text) && !canSendLinks) {
    return { allowed: false, error: 'ارسال لینک در این گروه محدود شده است.' };
  }
  return { allowed: true };
}

export function recordGroupAudit(
  group: StoredGroup,
  actor: StoredUser,
  action: string,
  details: string,
  targetId?: string,
  targetName?: string
): StoredGroupAuditEntry {
  if (!group.auditLogs) group.auditLogs = [];
  const entry: StoredGroupAuditEntry = {
    id: `aud-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
    action,
    actorId: actor.id1,
    actorName: `${actor.firstName} ${actor.lastName}`.trim() || actor.id1,
    ...(targetId ? { targetId } : {}),
    ...(targetName ? { targetName } : {}),
    details,
    timestamp: Date.now(),
  };
  group.auditLogs.unshift(entry);
  if (group.auditLogs.length > 250) {
    group.auditLogs = group.auditLogs.slice(0, 250);
  }
  return entry;
}

const MAX_SOCKETS_PER_USER = 12;
const MAX_SOCKETS_PER_IP = 40;
const MAX_EVENTS_PER_WINDOW = 60;
const RATE_WINDOW_MS = 10_000;
const HEARTBEAT_INTERVAL_MS = 25_000;
const MAX_WS_PAYLOAD_BYTES = 10 * 1024 * 1024;

export function sanitizeUserPublic(user: StoredUser) {
  return {
    firstName: user.firstName,
    lastName: user.lastName,
    id1: user.id1,
    id2: user.id2,
    avatar: user.avatar,
    lastSeen: user.lastSeen,
    privacy: user.privacy ?? {
      readReceipts: true,
      showLastSeen: true,
      notificationsEnabled: true,
    },
  };
}

export class RealtimeHub {
  private wss: WebSocketServer;
  private userSockets = new Map<string, Set<AuthedSocket>>();
  private ipCounts = new Map<string, number>();
  private roomSockets = new Map<string, Set<AuthedSocket>>();
  private heartbeatTimer: NodeJS.Timeout;
  private deps: RealtimeDeps;

  constructor(httpServer: http.Server, deps: RealtimeDeps) {
    this.deps = deps;
    this.wss = new WebSocketServer({
      noServer: true,
      maxPayload: MAX_WS_PAYLOAD_BYTES,
    });

    httpServer.on('upgrade', (request, socket, head) => {
      try {
        const host = request.headers.host || 'localhost';
        const parsedUrl = new URL(request.url || '/', `http://${host}`);
        if (parsedUrl.pathname !== '/ws') {
          return;
        }

        const authHeader = request.headers.authorization;
        let token = '';
        if (typeof authHeader === 'string' && authHeader.startsWith('Bearer ')) {
          token = authHeader.slice(7).trim();
        } else {
          token = (parsedUrl.searchParams.get('token') || '').trim();
        }

        if (!token) {
          socket.write('HTTP/1.1 401 Unauthorized\r\n\r\n');
          socket.destroy();
          return;
        }

        const store = loadStore();
        const userId1 = resolveSessionUserId(store, token);
        const user = userId1 ? store.users.find((u) => u.id1 === userId1) : undefined;
        if (!userId1 || !user) {
          socket.write('HTTP/1.1 401 Unauthorized\r\n\r\n');
          socket.destroy();
          return;
        }

        const clientIp =
          (typeof request.headers['x-forwarded-for'] === 'string'
            ? request.headers['x-forwarded-for'].split(',')[0].trim()
            : request.socket.remoteAddress) || 'unknown';

        const currentUserCount = this.userSockets.get(user.id1)?.size ?? 0;
        const currentIpCount = this.ipCounts.get(clientIp) ?? 0;
        if (currentUserCount >= MAX_SOCKETS_PER_USER || currentIpCount >= MAX_SOCKETS_PER_IP) {
          socket.write('HTTP/1.1 429 Too Many Requests\r\n\r\n');
          socket.destroy();
          return;
        }

        this.wss.handleUpgrade(request, socket, head, (ws) => {
          const authed = ws as AuthedSocket;
          authed.userId1 = user.id1;
          authed.token = token;
          authed.clientIp = clientIp;
          authed.isAlive = true;
          authed.cleanedUp = false;
          authed.rooms = new Set();
          authed.typingRooms = new Set();
          authed.eventTimestamps = [];
          this.handleConnection(authed, user);
        });
      } catch {
        socket.write('HTTP/1.1 400 Bad Request\r\n\r\n');
        socket.destroy();
      }
    });

    this.heartbeatTimer = setInterval(() => this.runHeartbeat(), HEARTBEAT_INTERVAL_MS);
  }

  public close() {
    clearInterval(this.heartbeatTimer);
    this.wss.close();
  }

  public isUserVisiblyOnline(userId1: string): boolean {
    const sockets = this.userSockets.get(userId1);
    if (!sockets || sockets.size === 0) return false;
    const store = loadStore();
    const user = store.users.find((u) => u.id1 === userId1);
    return user?.privacy?.showLastSeen !== false;
  }

  public disconnectToken(token: string) {
    for (const sockets of this.userSockets.values()) {
      for (const ws of sockets) {
        if (ws.token === token) {
          this.sendToSocket(ws, 'session:expired', { reason: 'Logged out' });
          ws.close(4401, 'Session invalidated');
        }
      }
    }
  }

  private runHeartbeat() {
    const store = loadStore();
    for (const sockets of this.userSockets.values()) {
      for (const ws of sockets) {
        if (!resolveSessionUserId(store, ws.token)) {
          this.sendToSocket(ws, 'session:expired', { reason: 'Invalid or expired session' });
          ws.close(4401, 'Session expired');
          continue;
        }
        if (!ws.isAlive) {
          ws.terminate();
          continue;
        }
        ws.isAlive = false;
        if (ws.readyState === WebSocket.OPEN) {
          ws.ping();
        }
      }
    }
  }

  private handleConnection(ws: AuthedSocket, user: StoredUser) {
    let set = this.userSockets.get(user.id1);
    const wasOffline = !set || set.size === 0;
    if (!set) {
      set = new Set();
      this.userSockets.set(user.id1, set);
    }
    set.add(ws);
    this.ipCounts.set(ws.clientIp, (this.ipCounts.get(ws.clientIp) ?? 0) + 1);

    this.joinDefaultRooms(ws, user.id1);

    this.sendToSocket(ws, 'connected', {
      userId: user.id1,
      onlineUserIds: this.getVisibleOnlinePeers(user.id1),
      serverTime: Date.now(),
    });

    if (wasOffline && user.privacy?.showLastSeen !== false) {
      this.broadcastPresence(user.id1, 'online');
    }

    ws.on('pong', () => {
      ws.isAlive = true;
    });

    ws.on('message', (raw) => {
      ws.isAlive = true;
      void this.handleIncoming(ws, raw);
    });

    ws.on('close', () => {
      this.cleanupSocket(ws);
    });

    ws.on('error', () => {
      this.cleanupSocket(ws);
    });
  }

  private cleanupSocket(ws: AuthedSocket) {
    if (ws.cleanedUp) return;
    ws.cleanedUp = true;
    const typingRooms = Array.from(ws.typingRooms);
    ws.typingRooms.clear();

    for (const room of ws.rooms) {
      const r = this.roomSockets.get(room);
      if (r) {
        r.delete(ws);
        if (r.size === 0) this.roomSockets.delete(room);
      }
    }
    ws.rooms.clear();

    const ipCount = this.ipCounts.get(ws.clientIp) ?? 0;
    if (ipCount <= 1) {
      this.ipCounts.delete(ws.clientIp);
    } else {
      this.ipCounts.set(ws.clientIp, ipCount - 1);
    }

    const userSet = this.userSockets.get(ws.userId1);
    if (userSet) {
      userSet.delete(ws);
      const remainingSockets = Array.from(userSet);
      if (typingRooms.length > 0) {
        const store = loadStore();
        const user = store.users.find((u) => u.id1 === ws.userId1);
        if (user) {
          for (const contactId of typingRooms) {
            const stillTypingOnOtherSocket = remainingSockets.some((s) =>
              s.typingRooms.has(contactId)
            );
            if (!stillTypingOnOtherSocket) {
              this.broadcastTypingStop(user, contactId, store);
            }
          }
        }
      }

      if (userSet.size === 0) {
        this.userSockets.delete(ws.userId1);
        const store = loadStore();
        const user = store.users.find((u) => u.id1 === ws.userId1);
        if (user) {
          user.lastSeen = Date.now();
          saveStore(store);
          if (user.privacy?.showLastSeen !== false) {
            this.broadcastPresence(ws.userId1, 'offline', user.lastSeen);
          }
        }
      }
    }
  }

  private joinRoom(ws: AuthedSocket, room: string) {
    ws.rooms.add(room);
    let set = this.roomSockets.get(room);
    if (!set) {
      set = new Set();
      this.roomSockets.set(room, set);
    }
    set.add(ws);
  }

  private leaveRoom(ws: AuthedSocket, room: string) {
    ws.rooms.delete(room);
    const set = this.roomSockets.get(room);
    if (set) {
      set.delete(ws);
      if (set.size === 0) this.roomSockets.delete(room);
    }
  }

  private joinDefaultRooms(ws: AuthedSocket, userId1: string) {
    const store = loadStore();
    this.joinRoom(ws, `user:${userId1}`);
    this.joinRoom(ws, `ai:${userId1}`);

    for (const c of store.contactsByUser[userId1] || []) {
      if (c.id1 && /^\d{8}$/.test(c.id1)) {
        this.joinRoom(ws, makeDirectChatId(userId1, c.id1));
      }
    }
    for (const g of store.groups) {
      if (!g.deletedAt && g.memberIds.includes(userId1)) {
        this.joinRoom(ws, g.id);
      }
    }
  }

  private checkRateLimit(ws: AuthedSocket): boolean {
    const now = Date.now();
    ws.eventTimestamps = ws.eventTimestamps.filter((ts) => now - ts < RATE_WINDOW_MS);
    if (ws.eventTimestamps.length >= MAX_EVENTS_PER_WINDOW) {
      return false;
    }
    ws.eventTimestamps.push(now);
    return true;
  }

  private getRelatedPeerIds(userId1: string): Set<string> {
    const store = loadStore();
    const peers = new Set<string>();

    for (const c of store.contactsByUser[userId1] || []) {
      peers.add(c.id1);
    }
    for (const [ownerId, list] of Object.entries(store.contactsByUser)) {
      if (list.some((c) => c.id1 === userId1)) {
        peers.add(ownerId);
      }
    }
    for (const msg of store.messages) {
      if (msg.chatId.startsWith('dm:')) {
        if (msg.senderId === userId1 && msg.recipientId) peers.add(msg.recipientId);
        if (msg.recipientId === userId1) peers.add(msg.senderId);
      }
    }
    for (const g of store.groups) {
      if (!g.deletedAt && g.memberIds.includes(userId1)) {
        for (const m of g.memberIds) peers.add(m);
      }
    }
    peers.delete(userId1);
    peers.delete('11111111');
    return peers;
  }

  private getVisibleOnlinePeers(userId1: string): string[] {
    const peers = this.getRelatedPeerIds(userId1);
    const result: string[] = [];
    for (const peerId of peers) {
      if (this.isUserVisiblyOnline(peerId)) {
        result.push(peerId);
      }
    }
    return result;
  }

  private broadcastPresence(userId1: string, status: 'online' | 'offline', lastSeen?: number) {
    const peers = this.getRelatedPeerIds(userId1);
    for (const peerId of peers) {
      this.sendToUser(peerId, 'presence:update', {
        userId: userId1,
        status,
        ...(lastSeen !== undefined ? { lastSeen } : {}),
      });
    }
  }

  private sendToSocket(ws: WebSocket, type: string, payload: unknown) {
    if (ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type, payload }));
    }
  }

  public sendToUser(userId1: string, type: string, payload: unknown) {
    const sockets = this.userSockets.get(userId1);
    if (!sockets) return;
    for (const ws of sockets) {
      this.sendToSocket(ws, type, payload);
    }
  }

  private async handleIncoming(ws: AuthedSocket, raw: WebSocket.RawData) {
    const store = loadStore();
    if (!resolveSessionUserId(store, ws.token)) {
      this.sendToSocket(ws, 'session:expired', { reason: 'Invalid or expired session' });
      ws.close(4401, 'Session expired');
      return;
    }

    const me = store.users.find((u) => u.id1 === ws.userId1);
    if (!me) {
      ws.close(4401, 'User not found');
      return;
    }

    if (!this.checkRateLimit(ws)) {
      this.sendToSocket(ws, 'error', { code: 'RATE_LIMITED', message: 'تعداد درخواست‌ها بیش از حد مجاز است.' });
      return;
    }

    let parsed: unknown;
    try {
      const text = typeof raw === 'string' ? raw : raw.toString('utf8');
      parsed = JSON.parse(text);
    } catch {
      this.sendToSocket(ws, 'error', { code: 'BAD_JSON', message: 'قالب پیام نامعتبر است.' });
      return;
    }

    if (!parsed || typeof parsed !== 'object') {
      this.sendToSocket(ws, 'error', { code: 'INVALID_EVENT', message: 'ساختار رویداد نامعتبر است.' });
      return;
    }

    const evt = parsed as { type?: unknown; payload?: unknown };
    const eventType = typeof evt.type === 'string' ? evt.type : '';
    const payload = evt.payload && typeof evt.payload === 'object' ? (evt.payload as Record<string, unknown>) : {};

    switch (eventType) {
      case 'ping':
        this.sendToSocket(ws, 'pong', { ts: Date.now() });
        break;
      case 'room:join':
        this.handleRoomJoin(ws, me, payload);
        break;
      case 'room:leave':
        this.handleRoomLeave(ws, me, payload);
        break;
      case 'message:send':
        await this.handleMessageSend(ws, me, payload);
        break;
      case 'message:update':
        this.handleMessageUpdate(ws, me, payload);
        break;
      case 'message:delete':
        this.handleMessageDelete(ws, me, payload);
        break;
      case 'message:star':
        this.handleMessageStar(ws, me, payload);
        break;
      case 'message:react':
        this.handleMessageReact(ws, me, payload);
        break;
      case 'message:pin':
        this.handleMessagePin(ws, me, payload);
        break;
      case 'poll:create':
        this.handlePollCreate(ws, me, payload);
        break;
      case 'poll:vote':
        this.handlePollVote(ws, me, payload);
        break;
      case 'message:delivered':
        this.handleMessageDelivered(me, payload);
        break;
      case 'message:read':
        this.handleMessageRead(me, payload);
        break;
      case 'typing:start':
      case 'typing:stop':
        this.handleTyping(ws, me, eventType, payload);
        break;
      case 'group:update':
        this.handleGroupUpdate(ws, me, payload);
        break;
      case 'account:privacy':
        this.handlePrivacyUpdate(me, payload);
        break;
      default:
        this.sendToSocket(ws, 'error', { code: 'UNKNOWN_EVENT', message: 'رویداد پشتیبانی نمی‌شود.' });
    }
  }

  private resolveAuthorizedRoom(
    me: StoredUser,
    roomType: unknown,
    targetId: unknown
  ): string | null {
    if (typeof targetId !== 'string' || !targetId.trim()) return null;
    const id = targetId.trim();
    const store = loadStore();

    if (roomType === 'ai' || id === 'ai-1') {
      return `ai:${me.id1}`;
    }
    if (roomType === 'dm' || /^\d{8}$/.test(id)) {
      if (!/^\d{8}$/.test(id) || id === '11111111' || id === '00000000' || id === me.id1 || id === me.id2) {
        return null;
      }
      const canonical = resolveCanonicalPeerId(store, id);
      if (canonical === '11111111' || canonical === '00000000' || canonical === me.id1) {
        return null;
      }
      return makeDirectChatId(me.id1, canonical);
    }
    const group = store.groups.find((g) => g.id === id && !g.deletedAt);
    if (group && group.memberIds.includes(me.id1)) {
      return group.id;
    }
    return null;
  }

  private handleRoomJoin(ws: AuthedSocket, me: StoredUser, payload: Record<string, unknown>) {
    const room = this.resolveAuthorizedRoom(me, payload.roomType, payload.targetId);
    if (!room) {
      this.sendToSocket(ws, 'error', {
        code: 'FORBIDDEN',
        message: 'اجازه دسترسی به این اتاق گفتگو را ندارید.',
      });
      return;
    }
    this.joinRoom(ws, room);
    this.sendToSocket(ws, 'room:joined', {
      room,
      targetId: payload.targetId,
    });
  }

  private handleRoomLeave(ws: AuthedSocket, me: StoredUser, payload: Record<string, unknown>) {
    const room = this.resolveAuthorizedRoom(me, payload.roomType, payload.targetId);
    if (room) {
      this.leaveRoom(ws, room);
    }
  }

  public resolveReplyPreview(
    store: StoreSchema,
    me: StoredUser,
    chatId: string,
    replyToId: unknown
  ): StoredReplyPreview | undefined {
    if (typeof replyToId !== 'string' || !replyToId.trim()) return undefined;
    const target = store.messages.find((m) => m.id === replyToId.trim());
    if (!target || target.chatId !== chatId || (target.deletedFor ?? []).includes(me.id1)) {
      return undefined;
    }
    const sender =
      target.senderId === 'ai-1'
        ? 'هوش مصنوعی زِورالی'
        : target.senderId === 'system'
        ? 'سیستم'
        : (() => {
            const u = store.users.find((x) => x.id1 === target.senderId);
            return u ? `${u.firstName} ${u.lastName}`.trim() : target.senderId;
          })();
    return {
      messageId: target.id,
      senderId: target.senderId,
      senderName: sender,
      text: target.text.slice(0, 140),
      ...(target.attachment ? { attachmentType: target.attachment.type } : {}),
    };
  }

  public resolveForwardedMessage(
    store: StoreSchema,
    me: StoredUser,
    forwardFromMessageId: unknown
  ): { text: string; attachment?: StoredAttachment; forwardedFrom: { senderName: string } } | null {
    if (typeof forwardFromMessageId !== 'string' || !forwardFromMessageId.trim()) return null;
    const src = store.messages.find((m) => m.id === forwardFromMessageId.trim());
    if (!src || (src.deletedFor ?? []).includes(me.id1)) return null;
    if (!this.isParticipant(me.id1, src, store.groups)) return null;
    const origSender =
      src.senderId === 'ai-1'
        ? 'هوش مصنوعی زِورالی'
        : (() => {
            const u = store.users.find((x) => x.id1 === src.senderId);
            return u ? `${u.firstName} ${u.lastName}`.trim() : src.senderId;
          })();
    return {
      text: src.text,
      attachment: src.attachment,
      forwardedFrom: { senderName: src.forwardedFrom?.senderName ?? origSender },
    };
  }

  private async handleMessageSend(
    ws: AuthedSocket,
    me: StoredUser,
    payload: Record<string, unknown>
  ) {
    const contactId = typeof payload.contactId === 'string' ? payload.contactId.trim() : '';
    let text = typeof payload.text === 'string' ? payload.text.trim() : '';
    const clientTempId = typeof payload.clientTempId === 'string' ? payload.clientTempId.slice(0, 64) : undefined;
    let attachment = this.deps.sanitizeAttachment(payload.attachment);
    const store = loadStore();

    const forwarded = this.resolveForwardedMessage(store, me, payload.forwardedFromMessageId);
    if (forwarded) {
      if (!text) text = forwarded.text;
      if (!attachment) attachment = forwarded.attachment;
    }

    if (!contactId || (!text && !attachment) || text.length > 8000) {
      this.sendToSocket(ws, 'error', {
        code: 'INVALID_MESSAGE',
        message: 'پیام نامعتبر است.',
        ...(clientTempId ? { clientTempId } : {}),
      });
      return;
    }

    const now = Date.now();

    if (contactId === 'ai-1') {
      const chatId = `ai:${me.id1}`;
      const replyTo = this.resolveReplyPreview(store, me, chatId, payload.replyToId);
      const userMsg: StoredMessage = {
        id: `${now}-${Math.random().toString(36).slice(2, 7)}`,
        chatId,
        senderId: me.id1,
        recipientId: '11111111',
        text,
        timestamp: now,
        starredBy: [],
        attachment,
        status: 'read',
        deliveredTo: ['11111111'],
        readBy: ['11111111'],
        ...(replyTo ? { replyTo } : {}),
        ...(forwarded ? { forwardedFrom: forwarded.forwardedFrom } : {}),
      };
      store.messages.push(userMsg);
      saveStore(store);
      this.emitNewMessage(userMsg, me, clientTempId);

      this.sendToUser(me.id1, 'typing:start', {
        contactId: 'ai-1',
        userId: 'ai-1',
        userName: 'هوش مصنوعی زِورالی',
      });

      const latestStore = loadStore();
      const history: AiHistoryMessage[] = latestStore.messages
        .filter((m) => m.chatId === chatId && !(m.deletedFor ?? []).includes(me.id1))
        .slice(-30)
        .map((m) => ({
          role: m.senderId === me.id1 ? ('user' as const) : ('model' as const),
          parts: [{ text: m.text || `[فایل پیوست: ${m.attachment?.name || 'فایل'}]` }],
        }));

      try {
        const replyText = await this.deps.callGeminiWithRetry(history);
        const aiMsg: StoredMessage = {
          id: `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
          chatId,
          senderId: 'ai-1',
          recipientId: me.id1,
          text: replyText || '...',
          timestamp: Date.now(),
          starredBy: [],
          status: 'delivered',
          deliveredTo: [me.id1],
          readBy: [],
        };
        const afterStore = loadStore();
        afterStore.messages.push(aiMsg);
        saveStore(afterStore);
        this.emitNewMessage(aiMsg, me);
      } catch (error) {
        const errObj = error as { message?: string };
        this.sendToUser(me.id1, 'error', {
          code: 'AI_ERROR',
          contactId: 'ai-1',
          message: errObj?.message || 'خطا در دریافت پاسخ هوش مصنوعی',
        });
      } finally {
        this.sendToUser(me.id1, 'typing:stop', {
          contactId: 'ai-1',
          userId: 'ai-1',
        });
      }
      return;
    }

    const group = store.groups.find((g) => g.id === contactId);
    if (group) {
      const check = checkGroupMessageAllowed(group, me.id1, text, attachment);
      if ('error' in check) {
        this.sendToSocket(ws, 'error', {
          code: group.deletedAt ? 'NOT_FOUND' : 'FORBIDDEN',
          message: check.error,
          ...(clientTempId ? { clientTempId } : {}),
        });
        return;
      }
      const replyTo = this.resolveReplyPreview(store, me, group.id, payload.replyToId);
      const msg: StoredMessage = {
        id: `${now}-${Math.random().toString(36).slice(2, 7)}`,
        chatId: group.id,
        senderId: me.id1,
        text,
        timestamp: now,
        starredBy: [],
        attachment,
        status: 'sent',
        deliveredTo: [me.id1],
        readBy: [me.id1],
        ...(replyTo ? { replyTo } : {}),
        ...(forwarded ? { forwardedFrom: forwarded.forwardedFrom } : {}),
      };
      store.messages.push(msg);
      saveStore(store);
      this.emitNewMessage(msg, me, clientTempId);
      return;
    }

    if (!/^\d{8}$/.test(contactId) || contactId === '11111111' || contactId === '00000000') {
      this.sendToSocket(ws, 'error', {
        code: 'INVALID_RECIPIENT',
        message: 'شناسه مخاطب معتبر نیست.',
        ...(clientTempId ? { clientTempId } : {}),
      });
      return;
    }

    const peer = store.users.find((u) => u.id1 === contactId || u.id2 === contactId);
    const canonicalRecipient = peer ? peer.id1 : contactId;

    const peerBlocked = (store.contactsByUser[canonicalRecipient] || []).some(
      (c) => c.id1 === me.id1 && c.blocked
    );
    if (peerBlocked) {
      this.sendToSocket(ws, 'error', {
        code: 'BLOCKED',
        message: 'ارسال پیام به این مخاطب امکان‌پذیر نیست.',
        ...(clientTempId ? { clientTempId } : {}),
      });
      return;
    }

    const dmChatId = makeDirectChatId(me.id1, canonicalRecipient);
    const replyTo = this.resolveReplyPreview(store, me, dmChatId, payload.replyToId);
    const msg: StoredMessage = {
      id: `${now}-${Math.random().toString(36).slice(2, 7)}`,
      chatId: dmChatId,
      senderId: me.id1,
      recipientId: canonicalRecipient,
      text,
      timestamp: now,
      starredBy: [],
      attachment,
      status: 'sent',
      deliveredTo: [],
      readBy: [],
      ...(replyTo ? { replyTo } : {}),
      ...(forwarded ? { forwardedFrom: forwarded.forwardedFrom } : {}),
    };
    store.messages.push(msg);
    saveStore(store);
    this.emitNewMessage(msg, me, clientTempId);
  }

  private handleMessageUpdate(
    ws: AuthedSocket,
    me: StoredUser,
    payload: Record<string, unknown>
  ) {
    const messageId = typeof payload.messageId === 'string' ? payload.messageId.trim() : '';
    const text = typeof payload.text === 'string' ? payload.text.trim() : '';
    if (!messageId || !text || text.length > 8000) {
      this.sendToSocket(ws, 'error', { code: 'INVALID_UPDATE', message: 'متن پیام معتبر نیست.' });
      return;
    }

    const store = loadStore();
    const msg = store.messages.find((m) => m.id === messageId);
    if (!msg) {
      this.sendToSocket(ws, 'error', { code: 'NOT_FOUND', message: 'پیام یافت نشد.' });
      return;
    }
    if (msg.senderId !== me.id1) {
      this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'فقط فرستنده می‌تواند پیام را ویرایش کند.' });
      return;
    }
    const group = store.groups.find((g) => g.id === msg.chatId);
    if (group?.deletedAt) {
      this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'این گروه حذف شده است.' });
      return;
    }
    msg.text = text;
    msg.editedAt = Date.now();
    saveStore(store);
    this.emitMessageUpdated(msg);
  }

  private handleMessageDelete(
    ws: AuthedSocket,
    me: StoredUser,
    payload: Record<string, unknown>
  ) {
    const messageId = typeof payload.messageId === 'string' ? payload.messageId.trim() : '';
    const scope = payload.scope === 'me' ? 'me' : 'everyone';
    if (!messageId) return;
    const store = loadStore();
    const idx = store.messages.findIndex((m) => m.id === messageId);
    if (idx < 0) {
      this.sendToSocket(ws, 'error', { code: 'NOT_FOUND', message: 'پیام یافت نشد.' });
      return;
    }
    const msg = store.messages[idx];
    if (!this.isParticipant(me.id1, msg, store.groups)) {
      this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'شما مجاز به دسترسی به این پیام نیستید.' });
      return;
    }

    if (scope === 'me') {
      if (!msg.deletedFor) msg.deletedFor = [];
      if (!msg.deletedFor.includes(me.id1)) {
        msg.deletedFor.push(me.id1);
        saveStore(store);
      }
      this.emitMessageDeletedForUser(me.id1, msg);
      return;
    }

    const group = store.groups.find((g) => g.id === msg.chatId);
    if (group?.deletedAt) {
      this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'این گروه حذف شده است.' });
      return;
    }
    const isSender = msg.senderId === me.id1;
    const canAdminDelete =
      group &&
      hasGroupPermission(group, me.id1, 'deleteMessages') &&
      (group.ownerId === me.id1 || msg.senderId !== group.ownerId);
    const canDeleteEveryone = isSender || Boolean(canAdminDelete);
    if (!canDeleteEveryone) {
      this.sendToSocket(ws, 'error', {
        code: 'FORBIDDEN',
        message: 'شما مجوز حذف پیام دیگران را در این گروه ندارید.',
      });
      return;
    }
    const [removed] = store.messages.splice(idx, 1);
    const wasPinned = store.pinnedByChat[removed.chatId] === removed.id;
    if (wasPinned) {
      delete store.pinnedByChat[removed.chatId];
      if (group && group.pinnedMessageId === removed.id) {
        group.pinnedMessageId = undefined;
      }
    }
    saveStore(store);
    this.emitMessageDeleted(removed);
    if (wasPinned) {
      this.emitChatPinned(removed.chatId, null, store);
    }
  }

  private handleMessageStar(
    ws: AuthedSocket,
    me: StoredUser,
    payload: Record<string, unknown>
  ) {
    const messageId = typeof payload.messageId === 'string' ? payload.messageId.trim() : '';
    if (!messageId) return;
    const store = loadStore();
    const msg = store.messages.find((m) => m.id === messageId);
    if (!msg) {
      this.sendToSocket(ws, 'error', { code: 'NOT_FOUND', message: 'پیام یافت نشد.' });
      return;
    }
    if (!this.isParticipant(me.id1, msg, store.groups)) {
      this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'شما مجاز به دسترسی به این پیام نیستید.' });
      return;
    }
    const idx = msg.starredBy.indexOf(me.id1);
    const starred = idx < 0;
    if (idx >= 0) {
      msg.starredBy.splice(idx, 1);
    } else {
      msg.starredBy.push(me.id1);
    }
    saveStore(store);
    this.emitMessageStarred(me.id1, msg, starred);
  }

  private handleMessageReact(
    ws: AuthedSocket,
    me: StoredUser,
    payload: Record<string, unknown>
  ) {
    const messageId = typeof payload.messageId === 'string' ? payload.messageId.trim() : '';
    const emoji = typeof payload.emoji === 'string' ? payload.emoji.trim() : '';
    if (!messageId || !emoji || emoji.length > 16) {
      this.sendToSocket(ws, 'error', { code: 'INVALID_REACTION', message: 'واکنش نامعتبر است.' });
      return;
    }
    const store = loadStore();
    const msg = store.messages.find((m) => m.id === messageId);
    if (!msg) {
      this.sendToSocket(ws, 'error', { code: 'NOT_FOUND', message: 'پیام یافت نشد.' });
      return;
    }
    if (!this.isParticipant(me.id1, msg, store.groups)) {
      this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'شما مجاز به دسترسی به این پیام نیستید.' });
      return;
    }
    const reactGroup = store.groups.find((g) => g.id === msg.chatId);
    if (reactGroup?.deletedAt) {
      this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'این گروه حذف شده است.' });
      return;
    }
    this.toggleMessageReaction(store, msg, me.id1, emoji);
  }

  public toggleMessageReaction(store: StoreSchema, msg: StoredMessage, userId1: string, emoji: string) {
    if (!msg.reactions) msg.reactions = {};
    const list = msg.reactions[emoji] ?? [];
    const idx = list.indexOf(userId1);
    if (idx >= 0) {
      list.splice(idx, 1);
      if (list.length === 0) {
        delete msg.reactions[emoji];
      } else {
        msg.reactions[emoji] = list;
      }
    } else {
      msg.reactions[emoji] = [...list, userId1];
    }
    saveStore(store);
    this.emitMessageReaction(msg);
  }

  private handleMessagePin(
    ws: AuthedSocket,
    me: StoredUser,
    payload: Record<string, unknown>
  ) {
    const contactId = typeof payload.contactId === 'string' ? payload.contactId.trim() : '';
    const messageId =
      typeof payload.messageId === 'string' && payload.messageId.trim() ? payload.messageId.trim() : null;
    if (!contactId) return;

    const store = loadStore();
    const res = this.setPinnedMessage(store, me, contactId, messageId);
    if ('error' in res) {
      this.sendToSocket(ws, 'error', { code: res.code, message: res.error });
    }
  }

  public setPinnedMessage(
    store: StoreSchema,
    me: StoredUser,
    contactId: string,
    messageId: string | null
  ): { ok: true; pinnedMessageId: string | null } | { ok: false; code: string; error: string } {
    let chatId = '';
    const group = store.groups.find((g) => g.id === contactId);
    if (group) {
      if (group.deletedAt) {
        return { ok: false, code: 'NOT_FOUND', error: 'این گروه حذف شده است.' };
      }
      if (!group.memberIds.includes(me.id1)) {
        return { ok: false, code: 'FORBIDDEN', error: 'شما عضو این گروه نیستید.' };
      }
      const restrictions = group.restrictions ?? createDefaultGroupRestrictions(group.kind);
      const memberRes = getActiveMemberRestriction(group, me.id1);
      const allowedByGlobal = !isGroupAdmin(group, me.id1) && restrictions.pinMessages && !(memberRes && !memberRes.sendMessages);
      const allowedByPerm = hasGroupPermission(group, me.id1, 'pinMessages');
      if (!allowedByGlobal && !allowedByPerm) {
        return { ok: false, code: 'FORBIDDEN', error: 'شما مجوز سنجاق کردن پیام را در این گروه ندارید.' };
      }
      chatId = group.id;
    } else if (contactId === 'ai-1') {
      chatId = `ai:${me.id1}`;
    } else if (/^\d{8}$/.test(contactId)) {
      const canonicalPeer = resolveCanonicalPeerId(store, contactId);
      if (canonicalPeer === '11111111' || canonicalPeer === '00000000' || canonicalPeer === me.id1) {
        return { ok: false, code: 'INVALID_CHAT', error: 'شناسه گفتگو معتبر نیست.' };
      }
      chatId = makeDirectChatId(me.id1, canonicalPeer);
    } else {
      return { ok: false, code: 'INVALID_CHAT', error: 'شناسه گفتگو معتبر نیست.' };
    }

    if (messageId) {
      const target = store.messages.find((m) => m.id === messageId && m.chatId === chatId);
      if (!target) {
        return { ok: false, code: 'NOT_FOUND', error: 'پیام در این گفتگو یافت نشد.' };
      }
      store.pinnedByChat[chatId] = target.id;
      if (group) group.pinnedMessageId = target.id;
    } else {
      delete store.pinnedByChat[chatId];
      if (group) group.pinnedMessageId = undefined;
    }
    saveStore(store);
    this.emitChatPinned(chatId, messageId, store);

    if (group) {
      recordGroupAudit(
        group,
        me,
        messageId ? 'message_pinned' : 'message_unpinned',
        messageId ? 'یک پیام را سنجاق کرد' : 'سنجاق پیام را برداشت'
      );
      saveStore(store);
      const actorName = `${me.firstName} ${me.lastName}`.trim();
      this.createAndEmitSystemMessage(
        store,
        group,
        messageId ? `${actorName} یک پیام را سنجاق کرد.` : `${actorName} سنجاق پیام را برداشت.`
      );
    }
    return { ok: true, pinnedMessageId: messageId };
  }

  private handlePollCreate(ws: AuthedSocket, me: StoredUser, payload: Record<string, unknown>) {
    const contactId = typeof payload.contactId === 'string' ? payload.contactId.trim() : '';
    const question = typeof payload.question === 'string' ? payload.question.trim() : '';
    const rawOptions = Array.isArray(payload.options) ? payload.options : [];
    const multipleChoice = payload.multipleChoice === true;
    const clientTempId = typeof payload.clientTempId === 'string' ? payload.clientTempId.slice(0, 64) : undefined;

    const store = loadStore();
    const res = this.createGroupPoll(store, me, contactId, question, rawOptions, multipleChoice, clientTempId);
    if ('error' in res) {
      this.sendToSocket(ws, 'error', {
        code: res.code,
        message: res.error,
        ...(clientTempId ? { clientTempId } : {}),
      });
    }
  }

  public createGroupPoll(
    store: StoreSchema,
    me: StoredUser,
    groupId: string,
    question: string,
    rawOptions: unknown[],
    multipleChoice = false,
    clientTempId?: string
  ): { ok: true; message: StoredMessage } | { ok: false; code: string; error: string } {
    const group = store.groups.find((g) => g.id === groupId);
    if (!group || group.deletedAt) {
      return { ok: false, code: 'NOT_FOUND', error: 'گروه یافت نشد.' };
    }
    if (!group.memberIds.includes(me.id1)) {
      return { ok: false, code: 'FORBIDDEN', error: 'شما عضو این گروه نیستید.' };
    }
    if (isGroupAdmin(group, me.id1)) {
      if (!hasGroupPermission(group, me.id1, 'managePolls')) {
        return { ok: false, code: 'FORBIDDEN', error: 'شما مجوز مدیریت نظرسنجی در این گروه را ندارید.' };
      }
    } else {
      if (group.kind === 'channel') {
        return { ok: false, code: 'FORBIDDEN', error: 'فقط مدیران کانال می‌توانند نظرسنجی بسازند.' };
      }
      const sendCheck = checkGroupMessageAllowed(group, me.id1, question.trim());
      if ('error' in sendCheck) {
        return { ok: false, code: 'FORBIDDEN', error: sendCheck.error };
      }
    }
    const cleanQuestion = question.trim();
    const cleanOpts = rawOptions
      .filter((o): o is string => typeof o === 'string')
      .map((o) => o.trim())
      .filter((o) => o.length > 0 && o.length <= 120)
      .slice(0, 8);

    if (!cleanQuestion || cleanQuestion.length > 300 || cleanOpts.length < 2) {
      return { ok: false, code: 'INVALID_POLL', error: 'پرسش و حداقل دو گزینه معتبر وارد کنید.' };
    }

    const now = Date.now();
    const poll: StoredPoll = {
      question: cleanQuestion,
      multipleChoice,
      options: cleanOpts.map((text, idx) => ({
        id: `opt-${idx + 1}`,
        text,
        votes: [],
      })),
    };
    const msg: StoredMessage = {
      id: `${now}-${Math.random().toString(36).slice(2, 7)}`,
      chatId: group.id,
      senderId: me.id1,
      text: `📊 ${cleanQuestion}`,
      timestamp: now,
      starredBy: [],
      status: 'sent',
      deliveredTo: [me.id1],
      readBy: [me.id1],
      poll,
    };
    store.messages.push(msg);
    saveStore(store);
    this.emitNewMessage(msg, me, clientTempId);
    return { ok: true, message: msg };
  }

  private handlePollVote(ws: AuthedSocket, me: StoredUser, payload: Record<string, unknown>) {
    const messageId = typeof payload.messageId === 'string' ? payload.messageId.trim() : '';
    const optionIds = Array.isArray(payload.optionIds)
      ? payload.optionIds.filter((v): v is string => typeof v === 'string')
      : typeof payload.optionId === 'string'
      ? [payload.optionId]
      : [];
    const store = loadStore();
    const res = this.voteOnPoll(store, me, messageId, optionIds);
    if ('error' in res) {
      this.sendToSocket(ws, 'error', { code: res.code, message: res.error });
    }
  }

  public voteOnPoll(
    store: StoreSchema,
    me: StoredUser,
    messageId: string,
    optionIds: string[]
  ): { ok: true; poll: StoredPoll; message: StoredMessage } | { ok: false; code: string; error: string } {
    const msg = store.messages.find((m) => m.id === messageId);
    if (!msg || !msg.poll) {
      return { ok: false, code: 'NOT_FOUND', error: 'نظرسنجی یافت نشد.' };
    }
    const msgGroup = store.groups.find((g) => g.id === msg.chatId);
    if (msgGroup?.deletedAt) {
      return { ok: false, code: 'FORBIDDEN', error: 'این گروه حذف شده است.' };
    }
    if (!this.isParticipant(me.id1, msg, store.groups)) {
      return { ok: false, code: 'FORBIDDEN', error: 'شما عضو این گفتگو نیستید.' };
    }
    if (msg.poll.closed) {
      return { ok: false, code: 'FORBIDDEN', error: 'این نظرسنجی بسته شده است.' };
    }
    const validIds = new Set(msg.poll.options.map((o) => o.id));
    const chosen = optionIds.filter((id) => validIds.has(id));
    const finalSelection = msg.poll.multipleChoice ? new Set(chosen) : new Set(chosen.slice(0, 1));

    for (const opt of msg.poll.options) {
      const idx = opt.votes.indexOf(me.id1);
      if (finalSelection.has(opt.id)) {
        if (idx < 0) opt.votes.push(me.id1);
      } else if (idx >= 0) {
        opt.votes.splice(idx, 1);
      }
    }
    saveStore(store);
    this.emitPollUpdated(msg);
    return { ok: true, poll: msg.poll, message: msg };
  }

  public closeGroupPoll(
    store: StoreSchema,
    me: StoredUser,
    messageId: string
  ): { ok: true; poll: StoredPoll; message: StoredMessage } | { ok: false; code: string; error: string } {
    const msg = store.messages.find((m) => m.id === messageId);
    if (!msg || !msg.poll) {
      return { ok: false, code: 'NOT_FOUND', error: 'نظرسنجی یافت نشد.' };
    }
    const group = store.groups.find((g) => g.id === msg.chatId && !g.deletedAt);
    if (!group || !group.memberIds.includes(me.id1)) {
      return { ok: false, code: 'FORBIDDEN', error: 'دسترسی غیرمجاز.' };
    }
    const canClose =
      hasGroupPermission(group, me.id1, 'managePolls') || msg.senderId === me.id1;
    if (!canClose) {
      return { ok: false, code: 'FORBIDDEN', error: 'شما مجوز بستن این نظرسنجی را ندارید.' };
    }
    msg.poll.closed = true;
    recordGroupAudit(group, me, 'poll_closed', `نظرسنجی «${msg.poll.question}» را بست`);
    saveStore(store);
    this.emitPollUpdated(msg);
    return { ok: true, poll: msg.poll, message: msg };
  }

  private handleMessageDelivered(me: StoredUser, payload: Record<string, unknown>) {
    const rawIds = Array.isArray(payload.messageIds) ? payload.messageIds : [];
    const ids = rawIds
      .filter((v): v is string => typeof v === 'string' && v.length > 0)
      .slice(0, 100);
    if (ids.length === 0) return;

    const store = loadStore();
    let changed = false;
    const updatedMsgs: StoredMessage[] = [];

    for (const id of ids) {
      const msg = store.messages.find((m) => m.id === id);
      if (!msg || msg.senderId === me.id1) continue;
      if (!this.isParticipant(me.id1, msg, store.groups)) continue;

      if (!msg.deliveredTo) msg.deliveredTo = [];
      if (!msg.deliveredTo.includes(me.id1)) {
        msg.deliveredTo.push(me.id1);
        changed = true;
      }
      if (!msg.status || msg.status === 'sent') {
        msg.status = 'delivered';
        changed = true;
      }
      updatedMsgs.push(msg);
    }

    if (changed) {
      saveStore(store);
    }
    for (const msg of updatedMsgs) {
      this.emitMessageStatus(msg);
    }
  }

  public handleMessageRead(me: StoredUser, payload: Record<string, unknown>) {
    const contactId = typeof payload.contactId === 'string' ? payload.contactId.trim() : '';
    if (!contactId) return;
    if (me.privacy?.readReceipts === false) {
      return;
    }

    const rawIds = Array.isArray(payload.messageIds) ? payload.messageIds : null;
    const idFilter = rawIds
      ? new Set(rawIds.filter((v): v is string => typeof v === 'string'))
      : null;

    const store = loadStore();
    const canonicalContactId = /^\d{8}$/.test(contactId)
      ? resolveCanonicalPeerId(store, contactId)
      : contactId;
    let changed = false;
    const readIds: string[] = [];
    const affectedMsgs: StoredMessage[] = [];
    const now = Date.now();

    for (const msg of store.messages) {
      if (msg.senderId === me.id1 || msg.senderId === 'system') continue;
      if (!this.isParticipant(me.id1, msg, store.groups)) continue;
      if ((msg.deletedFor ?? []).includes(me.id1)) continue;

      const belongsToContact =
        msg.chatId === canonicalContactId ||
        (canonicalContactId === 'ai-1' && msg.chatId === `ai:${me.id1}`) ||
        (msg.chatId.startsWith('dm:') &&
          (msg.senderId === canonicalContactId || msg.recipientId === canonicalContactId));

      if (!belongsToContact) continue;
      if (idFilter && !idFilter.has(msg.id)) continue;

      if (!msg.deliveredTo) msg.deliveredTo = [];
      if (!msg.deliveredTo.includes(me.id1)) {
        msg.deliveredTo.push(me.id1);
        changed = true;
      }
      if (!msg.readBy) msg.readBy = [];
      if (!msg.readBy.includes(me.id1)) {
        msg.readBy.push(me.id1);
        msg.status = 'read';
        changed = true;
        readIds.push(msg.id);
        affectedMsgs.push(msg);
      }
    }

    if (changed) {
      saveStore(store);
      for (const msg of affectedMsgs) {
        this.emitMessageStatus(msg);
      }
      const participants = this.getChatParticipants(
        affectedMsgs[0]?.chatId || contactId,
        store.groups
      );
      for (const pid of participants) {
        if (pid === me.id1 || pid === 'ai-1' || pid === '11111111') continue;
        const recipientUser = store.users.find((u) => u.id1 === pid);
        if (recipientUser?.privacy?.readReceipts === false) continue;
        this.sendToUser(pid, 'message:read', {
          contactId: affectedMsgs[0]?.chatId.startsWith('dm:') ? me.id1 : contactId,
          readerId: me.id1,
          messageIds: readIds,
          readAt: now,
        });
      }
    }
  }

  private broadcastTypingStop(me: StoredUser, contactId: string, store: StoreSchema) {
    const group = store.groups.find((g) => g.id === contactId);
    if (group) {
      for (const memberId of group.memberIds) {
        if (memberId === me.id1) continue;
        this.sendToUser(memberId, 'typing:stop', {
          contactId: group.id,
          userId: me.id1,
          userName: `${me.firstName} ${me.lastName}`.trim(),
        });
      }
      return;
    }
    if (/^\d{8}$/.test(contactId)) {
      this.sendToUser(contactId, 'typing:stop', {
        contactId: me.id1,
        userId: me.id1,
        userName: `${me.firstName} ${me.lastName}`.trim(),
      });
    }
  }

  private handleTyping(
    ws: AuthedSocket,
    me: StoredUser,
    eventType: 'typing:start' | 'typing:stop',
    payload: Record<string, unknown>
  ) {
    const contactId = typeof payload.contactId === 'string' ? payload.contactId.trim() : '';
    if (!contactId || contactId === 'ai-1') return;

    const store = loadStore();
    const group = store.groups.find((g) => g.id === contactId && !g.deletedAt);
    if (group) {
      if (!group.memberIds.includes(me.id1)) {
        this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'دسترسی غیرمجاز به گروه.' });
        return;
      }
      if (eventType === 'typing:start') {
        const check = checkGroupMessageAllowed(group, me.id1, ' ');
        if (!check.allowed) return;
      }
      if (eventType === 'typing:start') {
        ws.typingRooms.add(group.id);
      } else {
        ws.typingRooms.delete(group.id);
      }
      for (const memberId of group.memberIds) {
        if (memberId === me.id1) continue;
        this.sendToUser(memberId, eventType, {
          contactId: group.id,
          userId: me.id1,
          userName: `${me.firstName} ${me.lastName}`.trim(),
        });
      }
      return;
    }

    if (!/^\d{8}$/.test(contactId) || contactId === me.id1 || contactId === me.id2) return;
    const peer = store.users.find((u) => u.id1 === contactId || u.id2 === contactId);
    const canonicalPeer = peer ? peer.id1 : contactId;

    const blocked = (store.contactsByUser[canonicalPeer] || []).some(
      (c) => c.id1 === me.id1 && c.blocked
    );
    if (blocked) return;

    if (eventType === 'typing:start') {
      ws.typingRooms.add(canonicalPeer);
    } else {
      ws.typingRooms.delete(canonicalPeer);
    }

    this.sendToUser(canonicalPeer, eventType, {
      contactId: me.id1,
      userId: me.id1,
      userName: `${me.firstName} ${me.lastName}`.trim(),
    });
  }

  private handleGroupUpdate(
    ws: AuthedSocket,
    me: StoredUser,
    payload: Record<string, unknown>
  ) {
    const groupId = typeof payload.groupId === 'string' ? payload.groupId.trim() : '';
    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      this.sendToSocket(ws, 'error', { code: 'NOT_FOUND', message: 'گروه یافت نشد.' });
      return;
    }
    if (!group.memberIds.includes(me.id1)) {
      this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'شما عضو این گروه نیستید.' });
      return;
    }

    normalizeGroupDefaults(group);
    const admin = isGroupAdmin(group, me.id1);
    const restrictions = group.restrictions ?? createDefaultGroupRestrictions(group.kind);
    const memberRes = getActiveMemberRestriction(group, me.id1);
    const ordinaryCanEdit = !admin && restrictions.editInfo && !(memberRes && !memberRes.sendMessages);

    const wantsName = typeof payload.name === 'string' && payload.name.trim() && payload.name.trim() !== group.name;
    const wantsDesc = typeof payload.description === 'string' && payload.description.trim().slice(0, 500) !== (group.description ?? '');
    const wantsAvatar = typeof payload.avatar === 'string' && payload.avatar.trim().length > 0;

    if (wantsName && !(ordinaryCanEdit || hasGroupPermission(group, me.id1, 'changeName'))) {
      this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'شما مجوز تغییر نام گروه را ندارید.' });
      return;
    }
    if (wantsDesc && !(ordinaryCanEdit || hasGroupPermission(group, me.id1, 'editDescription'))) {
      this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'شما مجوز ویرایش توضیحات گروه را ندارید.' });
      return;
    }
    if (wantsAvatar && !(ordinaryCanEdit || hasGroupPermission(group, me.id1, 'changeAvatar'))) {
      this.sendToSocket(ws, 'error', { code: 'FORBIDDEN', message: 'شما مجوز تغییر تصویر گروه را ندارید.' });
      return;
    }

    const changes: string[] = [];
    let avatarChanged = false;
    if (typeof payload.name === 'string' && payload.name.trim() && payload.name.trim().length <= 80) {
      const nextName = payload.name.trim();
      if (nextName !== group.name) {
        group.name = nextName;
        changes.push(`نام را به «${nextName}» تغییر داد`);
      }
    }
    if (typeof payload.description === 'string') {
      const nextDesc = payload.description.trim().slice(0, 500);
      if (nextDesc !== (group.description ?? '')) {
        group.description = nextDesc;
        changes.push('توضیحات گروه را به‌روزرسانی کرد');
      }
    }
    if (typeof payload.avatar === 'string' && payload.avatar.trim()) {
      const rawAvatar = payload.avatar.trim();
      if (rawAvatar.startsWith('data:image/')) {
        const saved = saveDataUrlAsMedia(rawAvatar, { isAvatar: true });
        if ('error' in saved) {
          this.sendToSocket(ws, 'error', { code: 'INVALID_IMAGE', message: saved.error });
          return;
        }
        group.avatar = saved.url;
        avatarChanged = true;
        changes.push('تصویر گروه را تغییر داد');
      } else if (
        (/^\/api\/media\/[a-zA-Z0-9._-]+$/.test(rawAvatar) ||
          (rawAvatar.startsWith('https://') &&
            (() => {
              try {
                return new URL(rawAvatar).protocol === 'https:';
              } catch {
                return false;
              }
            })())) &&
        rawAvatar.length <= 2000
      ) {
        group.avatar = rawAvatar;
        avatarChanged = true;
        changes.push('تصویر گروه را تغییر داد');
      } else {
        this.sendToSocket(ws, 'error', { code: 'INVALID_IMAGE', message: 'آدرس تصویر معتبر نیست.' });
        return;
      }
    }

    if (changes.length > 0) {
      recordGroupAudit(group, me, 'group_updated', changes.join('، '));
    }
    saveStore(store);
    this.emitGroupUpdated(group, avatarChanged);
    if (changes.length > 0) {
      const actor = `${me.firstName} ${me.lastName}`.trim();
      this.createAndEmitSystemMessage(store, group, `${actor} ${changes.join(' و ')}.`);
    }
  }

  private handlePrivacyUpdate(me: StoredUser, payload: Record<string, unknown>) {
    const store = loadStore();
    const target = store.users.find((u) => u.id1 === me.id1);
    if (!target) return;

    const prevShowLastSeen = target.privacy?.showLastSeen !== false;
    const nextPrivacy: StoredPrivacy = {
      readReceipts:
        typeof payload.readReceipts === 'boolean'
          ? payload.readReceipts
          : target.privacy?.readReceipts !== false,
      showLastSeen:
        typeof payload.showLastSeen === 'boolean'
          ? payload.showLastSeen
          : target.privacy?.showLastSeen !== false,
      notificationsEnabled:
        typeof payload.notificationsEnabled === 'boolean'
          ? payload.notificationsEnabled
          : target.privacy?.notificationsEnabled !== false,
    };
    target.privacy = nextPrivacy;
    saveStore(store);
    this.emitPrivacyUpdated(target, prevShowLastSeen);
  }

  private isParticipant(userId1: string, msg: StoredMessage, groups: StoredGroup[]): boolean {
    if (msg.chatId === `ai:${userId1}`) return true;
    if (msg.chatId.startsWith('dm:')) {
      return msg.senderId === userId1 || msg.recipientId === userId1;
    }
    return groups.some((g) => g.id === msg.chatId && g.memberIds.includes(userId1));
  }

  private getChatParticipants(chatId: string, groups: StoredGroup[]): string[] {
    if (chatId.startsWith('ai:')) {
      return [chatId.slice(3)];
    }
    if (chatId.startsWith('dm:')) {
      const parts = chatId.split(':');
      return parts.length === 3 ? [parts[1], parts[2]] : [];
    }
    const group = groups.find((g) => g.id === chatId);
    return group ? group.memberIds : [];
  }

  public formatMessageForRecipient(msg: StoredMessage, recipientId1: string, storeOverride?: StoreSchema) {
    const store = storeOverride ?? loadStore();
    let contactId = msg.chatId;
    if (msg.chatId.startsWith('ai:')) {
      contactId = 'ai-1';
    } else if (msg.chatId.startsWith('dm:')) {
      contactId = msg.senderId === recipientId1 ? msg.recipientId || msg.senderId : msg.senderId;
    }

    const viewer = store.users.find((u) => u.id1 === recipientId1);
    const hideReadReceipts = viewer?.privacy?.readReceipts === false && msg.senderId === recipientId1;
    const visibleStatus =
      hideReadReceipts && msg.status === 'read' ? 'delivered' : (msg.status ?? 'sent');
    const visibleReadBy = hideReadReceipts ? [] : (msg.readBy ?? []);

    return {
      id: msg.id,
      chatId: msg.chatId,
      contactId,
      senderId: msg.senderId,
      text: msg.text,
      timestamp: msg.timestamp,
      starred: msg.starredBy.includes(recipientId1),
      attachment: msg.attachment,
      status: visibleStatus,
      deliveredTo: msg.deliveredTo ?? [],
      readBy: visibleReadBy,
      ...(msg.editedAt ? { editedAt: msg.editedAt } : {}),
      ...(msg.replyTo ? { replyTo: msg.replyTo } : {}),
      ...(msg.forwardedFrom ? { forwardedFrom: msg.forwardedFrom } : {}),
      ...(msg.reactions ? { reactions: msg.reactions } : {}),
      ...(msg.poll ? { poll: msg.poll } : {}),
      ...(msg.systemType ? { systemType: msg.systemType } : {}),
    };
  }

  public createAndEmitSystemMessage(store: StoreSchema, group: StoredGroup, text: string) {
    const sysMsg: StoredMessage = {
      id: `sys-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
      chatId: group.id,
      senderId: 'system',
      text,
      timestamp: Date.now(),
      starredBy: [],
      status: 'read',
      deliveredTo: group.memberIds,
      readBy: group.memberIds,
      systemType: 'system',
    };
    store.messages.push(sysMsg);
    saveStore(store);
    this.emitNewMessage(sysMsg);
  }

  public emitNewMessage(msg: StoredMessage, senderUser?: StoredUser, clientTempId?: string) {
    const store = loadStore();
    const participants = this.getChatParticipants(msg.chatId, store.groups);
    const senderProfile =
      senderUser && msg.senderId !== 'ai-1' && msg.senderId !== 'system'
        ? {
            id: senderUser.id1,
            id1: senderUser.id1,
            id2: senderUser.id2,
            name: `${senderUser.firstName} ${senderUser.lastName}`.trim(),
            avatar: senderUser.avatar,
            status: this.isUserVisiblyOnline(senderUser.id1) ? 'online' : 'offline',
          }
        : undefined;

    for (const pid of participants) {
      this.sendToUser(pid, 'message:new', {
        message: this.formatMessageForRecipient(msg, pid, store),
        ...(pid === msg.senderId && clientTempId ? { clientTempId } : {}),
        ...(senderProfile && pid !== msg.senderId ? { senderProfile } : {}),
      });
    }
  }

  public emitMessageUpdated(msg: StoredMessage) {
    const store = loadStore();
    const participants = this.getChatParticipants(msg.chatId, store.groups);
    for (const pid of participants) {
      const formatted = this.formatMessageForRecipient(msg, pid, store);
      this.sendToUser(pid, 'message:updated', {
        messageId: msg.id,
        contactId: formatted.contactId,
        text: msg.text,
        editedAt: msg.editedAt ?? Date.now(),
      });
    }
  }

  public emitMessageDeleted(msg: StoredMessage) {
    const store = loadStore();
    const participants = this.getChatParticipants(msg.chatId, store.groups);
    for (const pid of participants) {
      const formatted = this.formatMessageForRecipient(msg, pid, store);
      this.sendToUser(pid, 'message:deleted', {
        messageId: msg.id,
        contactId: formatted.contactId,
      });
    }
  }

  public emitMessageDeletedForUser(userId1: string, msg: StoredMessage) {
    const formatted = this.formatMessageForRecipient(msg, userId1);
    this.sendToUser(userId1, 'message:deleted', {
      messageId: msg.id,
      contactId: formatted.contactId,
      scope: 'me',
    });
  }

  public emitMessageStarred(userId1: string, msg: StoredMessage, starred: boolean) {
    const formatted = this.formatMessageForRecipient(msg, userId1);
    this.sendToUser(userId1, 'message:starred', {
      messageId: msg.id,
      contactId: formatted.contactId,
      starred,
    });
  }

  public emitMessageReaction(msg: StoredMessage) {
    const store = loadStore();
    const participants = this.getChatParticipants(msg.chatId, store.groups);
    for (const pid of participants) {
      const formatted = this.formatMessageForRecipient(msg, pid, store);
      this.sendToUser(pid, 'message:reaction', {
        messageId: msg.id,
        contactId: formatted.contactId,
        reactions: msg.reactions ?? {},
      });
    }
  }

  public emitPollUpdated(msg: StoredMessage) {
    const store = loadStore();
    const participants = this.getChatParticipants(msg.chatId, store.groups);
    for (const pid of participants) {
      const formatted = this.formatMessageForRecipient(msg, pid, store);
      this.sendToUser(pid, 'poll:updated', {
        messageId: msg.id,
        contactId: formatted.contactId,
        poll: msg.poll,
      });
    }
  }

  public emitChatPinned(chatId: string, pinnedMessageId: string | null, storeOverride?: StoreSchema) {
    const store = storeOverride ?? loadStore();
    const participants = this.getChatParticipants(chatId, store.groups);
    const pinnedMsg = pinnedMessageId
      ? store.messages.find((m) => m.id === pinnedMessageId)
      : undefined;

    for (const pid of participants) {
      let contactId = chatId;
      if (chatId.startsWith('ai:')) {
        contactId = 'ai-1';
      } else if (chatId.startsWith('dm:')) {
        const parts = chatId.split(':');
        contactId = parts[1] === pid ? parts[2] : parts[1];
      }
      this.sendToUser(pid, 'chat:pinned', {
        contactId,
        chatId,
        pinnedMessageId,
        ...(pinnedMsg ? { pinnedMessage: this.formatMessageForRecipient(pinnedMsg, pid, store) } : {}),
      });
    }
  }

  public emitChatMuted(userId1: string, contactId: string, muted: boolean) {
    this.sendToUser(userId1, 'chat:muted', { contactId, muted });
  }

  public emitMessageStatus(msg: StoredMessage) {
    const store = loadStore();
    const participants = this.getChatParticipants(msg.chatId, store.groups);
    for (const pid of participants) {
      const formatted = this.formatMessageForRecipient(msg, pid, store);
      this.sendToUser(pid, 'message:status', {
        messageId: msg.id,
        contactId: formatted.contactId,
        status: formatted.status,
        deliveredTo: formatted.deliveredTo,
        readBy: formatted.readBy,
      });
    }
  }

  public formatGroupContact(group: StoredGroup, storeOverride?: StoreSchema, viewerId1?: string) {
    const store = storeOverride ?? loadStore();
    normalizeGroupDefaults(group);
    const now = Date.now();
    const adminSet = new Set<string>([group.ownerId, ...(group.adminIds ?? [])]);
    const restrictions = group.restrictions ?? createDefaultGroupRestrictions(group.kind);

    const memberProfiles = group.memberIds.map((id1) => {
      const u = store.users.find((x) => x.id1 === id1);
      const isOnline = u ? this.isUserVisiblyOnline(u.id1) : false;
      const activeRes = getActiveMemberRestriction(group, id1, now);
      return {
        id1,
        id2: u?.id2,
        name: u ? `${u.firstName} ${u.lastName}`.trim() : `کاربر (${id1})`,
        avatar: u?.avatar ?? `https://picsum.photos/seed/${id1}/200`,
        status: isOnline ? 'online' : 'offline',
        role: group.ownerId === id1 ? 'owner' : adminSet.has(id1) ? 'admin' : 'member',
        joinedAt: group.memberJoinedAt?.[id1] ?? group.createdAt,
        restricted: Boolean(activeRes),
        ...(activeRes?.expiresAt ? { restrictionExpiresAt: activeRes.expiresAt } : {}),
      };
    });

    const viewerIsAdmin = Boolean(viewerId1 && isGroupAdmin(group, viewerId1));
    const canManageLinks = Boolean(viewerId1 && hasGroupPermission(group, viewerId1, 'manageInviteLinks'));
    const activeInvite = canManageLinks
      ? (group.inviteLinks ?? [])
          .filter((l) => !l.revoked && (!l.expiresAt || l.expiresAt > now))
          .slice(-1)[0]
      : undefined;

    const myPermissions = viewerId1 ? getAdminPermissions(group, viewerId1) : undefined;
    const myRestriction = viewerId1 ? getActiveMemberRestriction(group, viewerId1, now) : null;

    const adminPermissionsPayload: Record<string, StoredAdminPermissions> = {};
    if (viewerIsAdmin) {
      for (const adminId of group.adminIds ?? []) {
        adminPermissionsPayload[adminId] = getAdminPermissions(group, adminId);
      }
    } else if (viewerId1 && (group.adminIds ?? []).includes(viewerId1)) {
      adminPermissionsPayload[viewerId1] = getAdminPermissions(group, viewerId1);
    }

    const activeMemberRestrictionsPayload: Record<string, StoredMemberRestriction> = {};
    if (viewerIsAdmin) {
      for (const mId of Object.keys(group.memberRestrictions ?? {})) {
        const res = getActiveMemberRestriction(group, mId, now);
        if (res) activeMemberRestrictionsPayload[mId] = res;
      }
    }

    const bannedProfiles = viewerIsAdmin
      ? (group.bannedIds ?? []).map((id1) => {
          const u = store.users.find((x) => x.id1 === id1);
          const rec = group.bannedRecords?.[id1];
          return {
            id1,
            name: u ? `${u.firstName} ${u.lastName}`.trim() : `کاربر (${id1})`,
            avatar: u?.avatar ?? `https://picsum.photos/seed/${id1}/200`,
            bannedBy: rec?.bannedBy ?? group.ownerId,
            bannedAt: rec?.bannedAt ?? group.createdAt,
            ...(rec?.reason ? { reason: rec.reason } : {}),
          };
        })
      : [];

    return {
      id: group.id,
      name: group.name,
      description: group.description ?? '',
      avatar: group.avatar,
      isGroup: group.kind === 'group',
      isChannel: group.kind === 'channel',
      ownerId: group.ownerId,
      adminIds: group.adminIds ?? [],
      adminPermissions: adminPermissionsPayload,
      ...(myPermissions ? { myPermissions } : {}),
      members: group.memberIds,
      memberProfiles,
      restrictions,
      ...(myRestriction ? { myRestriction } : {}),
      memberRestrictions: activeMemberRestrictionsPayload,
      bannedIds: viewerIsAdmin ? (group.bannedIds ?? []) : [],
      bannedProfiles,
      auditLogs: viewerIsAdmin ? (group.auditLogs ?? []).slice(0, 60) : [],
      pinnedMessageId: group.pinnedMessageId ?? store.pinnedByChat[group.id] ?? null,
      ...(activeInvite
        ? {
            inviteCode: activeInvite.code,
            inviteExpiresAt: activeInvite.expiresAt ?? null,
          }
        : {}),
      createdAt: group.createdAt,
      status: 'online',
      kind: group.kind,
    };
  }

  public emitGroupCreated(group: StoredGroup) {
    const store = loadStore();
    for (const memberId of group.memberIds) {
      const sockets = this.userSockets.get(memberId);
      if (sockets) {
        for (const ws of sockets) this.joinRoom(ws, group.id);
      }
      this.sendToUser(memberId, 'group:created', {
        contact: this.formatGroupContact(group, store, memberId),
      });
    }
  }

  public emitGroupUpdated(group: StoredGroup, avatarChanged = false) {
    const store = loadStore();
    for (const memberId of group.memberIds) {
      this.sendToUser(memberId, 'group:updated', {
        contact: this.formatGroupContact(group, store, memberId),
      });
      if (avatarChanged) {
        this.sendToUser(memberId, 'group:avatar_updated', {
          groupId: group.id,
          avatar: group.avatar,
        });
      }
    }
  }

  public emitGroupPermissionsUpdated(group: StoredGroup, targetMemberId: string) {
    const store = loadStore();
    for (const memberId of group.memberIds) {
      this.sendToUser(memberId, 'group:permissions_updated', {
        groupId: group.id,
        memberId: targetMemberId,
        contact: this.formatGroupContact(group, store, memberId),
      });
    }
  }

  public emitGroupRestrictionsUpdated(group: StoredGroup) {
    const store = loadStore();
    for (const memberId of group.memberIds) {
      this.sendToUser(memberId, 'group:restrictions_updated', {
        groupId: group.id,
        restrictions: group.restrictions,
        contact: this.formatGroupContact(group, store, memberId),
      });
    }
  }

  public emitGroupMemberRestricted(
    group: StoredGroup,
    targetMemberId: string,
    restriction: StoredMemberRestriction | null
  ) {
    const store = loadStore();
    for (const memberId of group.memberIds) {
      this.sendToUser(memberId, 'group:member_restricted', {
        groupId: group.id,
        memberId: targetMemberId,
        restriction,
        contact: this.formatGroupContact(group, store, memberId),
      });
    }
  }

  public emitGroupMemberBanned(group: StoredGroup, targetMemberId: string, banned: boolean) {
    const store = loadStore();
    if (banned) {
      const removedSockets = this.userSockets.get(targetMemberId);
      if (removedSockets) {
        for (const ws of removedSockets) this.leaveRoom(ws, group.id);
      }
      this.sendToUser(targetMemberId, 'group:member_banned', {
        groupId: group.id,
        memberId: targetMemberId,
        banned: true,
        removedSelf: true,
      });
    }
    for (const memberId of group.memberIds) {
      this.sendToUser(memberId, 'group:member_banned', {
        groupId: group.id,
        memberId: targetMemberId,
        banned,
        removedSelf: false,
        contact: this.formatGroupContact(group, store, memberId),
      });
    }
  }

  public emitGroupOwnershipTransferred(
    group: StoredGroup,
    previousOwnerId: string,
    newOwnerId: string
  ) {
    const store = loadStore();
    for (const memberId of group.memberIds) {
      this.sendToUser(memberId, 'group:ownership_transferred', {
        groupId: group.id,
        previousOwnerId,
        newOwnerId,
        contact: this.formatGroupContact(group, store, memberId),
      });
    }
  }

  public emitGroupDeleted(group: StoredGroup) {
    const roomSet = this.roomSockets.get(group.id);
    if (roomSet) {
      for (const ws of Array.from(roomSet)) {
        this.leaveRoom(ws, group.id);
      }
    }
    for (const memberId of group.memberIds) {
      this.sendToUser(memberId, 'group:deleted', {
        groupId: group.id,
        deletedAt: group.deletedAt ?? Date.now(),
      });
    }
  }

  public emitGroupMemberAdded(group: StoredGroup, newMemberId: string) {
    const store = loadStore();
    const newMemberSockets = this.userSockets.get(newMemberId);
    if (newMemberSockets) {
      for (const ws of newMemberSockets) this.joinRoom(ws, group.id);
    }
    for (const memberId of group.memberIds) {
      const contact = this.formatGroupContact(group, store, memberId);
      if (memberId === newMemberId) {
        this.sendToUser(memberId, 'group:created', { contact });
      }
      this.sendToUser(memberId, 'group:member_added', {
        groupId: group.id,
        memberId: newMemberId,
        members: group.memberIds,
        contact,
      });
    }
  }

  public emitGroupMemberRemoved(group: StoredGroup, removedMemberId: string) {
    const store = loadStore();
    const removedSockets = this.userSockets.get(removedMemberId);
    if (removedSockets) {
      for (const ws of removedSockets) this.leaveRoom(ws, group.id);
    }
    this.sendToUser(removedMemberId, 'group:member_removed', {
      groupId: group.id,
      memberId: removedMemberId,
      removedSelf: true,
      members: group.memberIds,
    });
    for (const memberId of group.memberIds) {
      this.sendToUser(memberId, 'group:member_removed', {
        groupId: group.id,
        memberId: removedMemberId,
        removedSelf: false,
        members: group.memberIds,
        contact: this.formatGroupContact(group, store, memberId),
      });
    }
  }

  public emitAccountUpdated(user: StoredUser) {
    const pub = sanitizeUserPublic(user);
    this.sendToUser(user.id1, 'account:updated', { user: pub });
    const peers = this.getRelatedPeerIds(user.id1);
    for (const peerId of peers) {
      this.sendToUser(peerId, 'account:updated', {
        user: {
          id1: user.id1,
          id2: user.id2,
          firstName: user.firstName,
          lastName: user.lastName,
          avatar: user.avatar,
        },
      });
    }
  }

  public emitPrivacyUpdated(user: StoredUser, prevShowLastSeen?: boolean) {
    const privacy = user.privacy ?? {
      readReceipts: true,
      showLastSeen: true,
      notificationsEnabled: true,
    };
    this.sendToUser(user.id1, 'privacy:updated', { privacy });
    const nextShow = privacy.showLastSeen;
    if (prevShowLastSeen !== undefined && prevShowLastSeen !== nextShow) {
      const hasSockets = (this.userSockets.get(user.id1)?.size ?? 0) > 0;
      if (hasSockets) {
        this.broadcastPresence(
          user.id1,
          nextShow ? 'online' : 'offline',
          nextShow ? undefined : user.lastSeen ?? Date.now()
        );
      }
    }
  }
}
