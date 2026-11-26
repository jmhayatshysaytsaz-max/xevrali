import crypto from 'crypto';
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';
import { saveDataUrlAsMedia } from './media.ts';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const DATA_DIR = path.resolve(__dirname, '..', 'data');
const STORE_FILE = path.resolve(DATA_DIR, 'store.json');

export interface StoredPrivacy {
  readReceipts: boolean;
  showLastSeen: boolean;
  notificationsEnabled: boolean;
}

export interface StoredUser {
  id1: string;
  id2: string;
  firstName: string;
  lastName: string;
  avatar: string;
  passwordSalt: string;
  passwordHash: string;
  createdAt: number;
  lastSeen?: number;
  privacy?: StoredPrivacy;
}

export interface StoredAttachment {
  type: 'image' | 'video' | 'audio' | 'file';
  name: string;
  url: string;
  size?: number;
  durationMs?: number;
}

export interface StoredReplyPreview {
  messageId: string;
  senderId: string;
  senderName: string;
  text: string;
  attachmentType?: string;
}

export interface StoredPollOption {
  id: string;
  text: string;
  votes: string[];
}

export interface StoredPoll {
  question: string;
  options: StoredPollOption[];
  multipleChoice?: boolean;
  closed?: boolean;
}

export interface StoredMessage {
  id: string;
  chatId: string;
  senderId: string;
  recipientId?: string;
  text: string;
  timestamp: number;
  starredBy: string[];
  attachment?: StoredAttachment;
  status?: 'sent' | 'delivered' | 'read';
  deliveredTo?: string[];
  readBy?: string[];
  editedAt?: number;
  deletedFor?: string[];
  replyTo?: StoredReplyPreview;
  forwardedFrom?: { senderName: string };
  reactions?: Record<string, string[]>;
  poll?: StoredPoll;
  systemType?: string;
}

export interface StoredInviteLink {
  code: string;
  createdBy: string;
  createdAt: number;
  expiresAt?: number;
  revoked?: boolean;
}

export interface StoredAdminPermissions {
  addMembers: boolean;
  removeMembers: boolean;
  inviteUsers: boolean;
  manageInviteLinks: boolean;
  changeName: boolean;
  changeAvatar: boolean;
  editDescription: boolean;
  pinMessages: boolean;
  deleteMessages: boolean;
  managePolls: boolean;
  restrictMembers: boolean;
  manageAdmins: boolean;
}

export type AdminPermissionKey = keyof StoredAdminPermissions;

export interface StoredGroupRestrictions {
  sendMessages: boolean;
  sendMedia: boolean;
  sendVoice: boolean;
  sendFiles: boolean;
  sendLinks: boolean;
  addMembers: boolean;
  editInfo: boolean;
  pinMessages: boolean;
}

export interface StoredMemberRestriction {
  sendMessages: boolean;
  sendMedia: boolean;
  sendVoice: boolean;
  sendFiles: boolean;
  sendLinks: boolean;
  expiresAt?: number | null;
  restrictedBy: string;
  updatedAt: number;
  reason?: string;
}

export interface StoredBanRecord {
  bannedBy: string;
  bannedAt: number;
  reason?: string;
}

export interface StoredGroupAuditEntry {
  id: string;
  action: string;
  actorId: string;
  actorName: string;
  targetId?: string;
  targetName?: string;
  details: string;
  timestamp: number;
}

export interface StoredGroup {
  id: string;
  name: string;
  description?: string;
  avatar: string;
  kind: 'group' | 'channel';
  ownerId: string;
  adminIds?: string[];
  adminPermissions?: Record<string, StoredAdminPermissions>;
  memberIds: string[];
  memberJoinedAt?: Record<string, number>;
  bannedIds?: string[];
  bannedRecords?: Record<string, StoredBanRecord>;
  restrictions?: StoredGroupRestrictions;
  memberRestrictions?: Record<string, StoredMemberRestriction>;
  auditLogs?: StoredGroupAuditEntry[];
  pinnedMessageId?: string;
  inviteLinks?: StoredInviteLink[];
  createdAt: number;
  deletedAt?: number;
  deletedBy?: string;
}

export function createDefaultAdminPermissions(includeManageAdmins = false): StoredAdminPermissions {
  return {
    addMembers: true,
    removeMembers: true,
    inviteUsers: true,
    manageInviteLinks: true,
    changeName: true,
    changeAvatar: true,
    editDescription: true,
    pinMessages: true,
    deleteMessages: true,
    managePolls: true,
    restrictMembers: true,
    manageAdmins: includeManageAdmins,
  };
}

export function createFullOwnerPermissions(): StoredAdminPermissions {
  return createDefaultAdminPermissions(true);
}

export function createDefaultGroupRestrictions(kind: 'group' | 'channel'): StoredGroupRestrictions {
  if (kind === 'channel') {
    return {
      sendMessages: false,
      sendMedia: false,
      sendVoice: false,
      sendFiles: false,
      sendLinks: false,
      addMembers: false,
      editInfo: false,
      pinMessages: false,
    };
  }
  return {
    sendMessages: true,
    sendMedia: true,
    sendVoice: true,
    sendFiles: true,
    sendLinks: true,
    addMembers: false,
    editInfo: false,
    pinMessages: false,
  };
}

export function normalizeGroupDefaults(group: StoredGroup): StoredGroup {
  if (!group.adminIds) group.adminIds = [];
  if (!group.adminPermissions) group.adminPermissions = {};
  for (const adminId of group.adminIds) {
    if (!group.adminPermissions[adminId]) {
      group.adminPermissions[adminId] = createDefaultAdminPermissions(false);
    }
  }
  if (!group.memberJoinedAt) group.memberJoinedAt = {};
  for (const memberId of group.memberIds) {
    if (typeof group.memberJoinedAt[memberId] !== 'number') {
      group.memberJoinedAt[memberId] = group.createdAt;
    }
  }
  if (!group.bannedIds) group.bannedIds = [];
  if (!group.bannedRecords) group.bannedRecords = {};
  if (!group.restrictions) {
    group.restrictions = createDefaultGroupRestrictions(group.kind);
  }
  if (!group.memberRestrictions) group.memberRestrictions = {};
  if (!group.auditLogs) group.auditLogs = [];
  return group;
}

export interface StoredStatus {
  id: string;
  userId: string;
  userName: string;
  userAvatar: string;
  text?: string;
  imageUrl?: string;
  bgColor?: string;
  timestamp: number;
}

export interface StoredCall {
  id: string;
  callerId: string;
  contactId: string;
  contactName: string;
  contactAvatar: string;
  type: 'voice' | 'video';
  direction: 'outgoing' | 'incoming' | 'missed';
  timestamp: number;
  durationSeconds: number;
}

export interface StoreSchema {
  users: StoredUser[];
  sessions: Record<string, string>; // token -> user id1
  sessionTimestamps?: Record<string, number>; // token -> created/last-validated ms
  contactsByUser: Record<string, { id1: string; customName?: string; blocked?: boolean }[]>;
  groups: StoredGroup[];
  messages: StoredMessage[];
  statuses: StoredStatus[];
  calls: StoredCall[];
  pinnedByChat: Record<string, string>; // chatId -> messageId
  mutedChatsByUser: Record<string, string[]>; // userId1 -> muted contactId/groupId list
}

const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const MAX_SESSIONS_PER_USER = 20;

const DEFAULT_STORE: StoreSchema = {
  users: [],
  sessions: {},
  sessionTimestamps: {},
  contactsByUser: {},
  groups: [],
  messages: [],
  statuses: [
    {
      id: 'status-ai-1',
      userId: '11111111',
      userName: 'هوش مصنوعی زِورالی',
      userAvatar: 'https://picsum.photos/seed/ai/200',
      text: 'هر سؤالی دارید در گفتگو از من بپرسید 🤖',
      bgColor: '#1E3A8A',
      timestamp: Date.now() - 1000 * 60 * 60,
    },
  ],
  calls: [],
  pinnedByChat: {},
  mutedChatsByUser: {},
};

let cachedStore: StoreSchema | null = null;

function ensureDataDir() {
  if (!fs.existsSync(DATA_DIR)) {
    fs.mkdirSync(DATA_DIR, { recursive: true });
  }
}

function migrateLegacyBase64Images(store: StoreSchema): boolean {
  let changed = false;
  for (const user of store.users) {
    if (typeof user.avatar === 'string' && user.avatar.startsWith('data:image/')) {
      const saved = saveDataUrlAsMedia(user.avatar, { isAvatar: true });
      if (saved.ok) {
        user.avatar = saved.url;
        changed = true;
      }
    }
  }
  for (const group of store.groups) {
    if (typeof group.avatar === 'string' && group.avatar.startsWith('data:image/')) {
      const saved = saveDataUrlAsMedia(group.avatar, { isAvatar: true });
      if (saved.ok) {
        group.avatar = saved.url;
        changed = true;
      }
    }
  }
  return changed;
}

function parseStoreJson(filePath: string): StoreSchema | null {
  if (!fs.existsSync(filePath)) return null;
  const raw = fs.readFileSync(filePath, 'utf8');
  const parsed = JSON.parse(raw) as Partial<StoreSchema>;
  const store: StoreSchema = {
    users: Array.isArray(parsed.users) ? parsed.users : [],
    sessions:
      parsed.sessions && typeof parsed.sessions === 'object' && !Array.isArray(parsed.sessions)
        ? parsed.sessions
        : {},
    sessionTimestamps:
      parsed.sessionTimestamps &&
      typeof parsed.sessionTimestamps === 'object' &&
      !Array.isArray(parsed.sessionTimestamps)
        ? parsed.sessionTimestamps
        : {},
    contactsByUser:
      parsed.contactsByUser && typeof parsed.contactsByUser === 'object' ? parsed.contactsByUser : {},
    groups: Array.isArray(parsed.groups) ? parsed.groups.map(normalizeGroupDefaults) : [],
    messages: Array.isArray(parsed.messages) ? parsed.messages : [],
    statuses: Array.isArray(parsed.statuses) ? parsed.statuses : structuredClone(DEFAULT_STORE.statuses),
    calls: Array.isArray(parsed.calls) ? parsed.calls : [],
    pinnedByChat:
      parsed.pinnedByChat && typeof parsed.pinnedByChat === 'object' ? parsed.pinnedByChat : {},
    mutedChatsByUser:
      parsed.mutedChatsByUser && typeof parsed.mutedChatsByUser === 'object'
        ? parsed.mutedChatsByUser
        : {},
  };
  return store;
}

export function loadStore(): StoreSchema {
  if (cachedStore) return cachedStore;
  ensureDataDir();
  const bakFile = `${STORE_FILE}.bak`;
  try {
    const primary = parseStoreJson(STORE_FILE);
    if (primary) {
      cachedStore = primary;
      if (migrateLegacyBase64Images(cachedStore)) {
        saveStore(cachedStore);
      }
      return cachedStore;
    }
  } catch (err) {
    console.error('Primary store read failed, trying backup:', err);
    try {
      const recovered = parseStoreJson(bakFile);
      if (recovered) {
        cachedStore = recovered;
        saveStore(cachedStore);
        return cachedStore;
      }
    } catch (bakErr) {
      console.error('Backup store read failed:', bakErr);
    }
    cachedStore = structuredClone(DEFAULT_STORE);
    return cachedStore;
  }

  cachedStore = structuredClone(DEFAULT_STORE);
  saveStore(cachedStore);
  return cachedStore;
}

export function saveStore(store: StoreSchema) {
  cachedStore = store;
  ensureDataDir();
  const tmpFile = `${STORE_FILE}.tmp`;
  const bakFile = `${STORE_FILE}.bak`;
  fs.writeFileSync(tmpFile, JSON.stringify(store, null, 2), 'utf8');
  if (fs.existsSync(STORE_FILE)) {
    try {
      fs.copyFileSync(STORE_FILE, bakFile);
    } catch {
      // ignore non-fatal backup copy errors
    }
  }
  fs.renameSync(tmpFile, STORE_FILE);
}

export function hashPassword(password: string, salt?: string): { salt: string; hash: string } {
  const actualSalt = salt || crypto.randomBytes(16).toString('hex');
  const derived = crypto.scryptSync(password, actualSalt, 64).toString('hex');
  return { salt: actualSalt, hash: derived };
}

export function verifyPassword(password: string, salt: string, expectedHash: string): boolean {
  const { hash } = hashPassword(password, salt);
  const a = Buffer.from(hash, 'hex');
  const b = Buffer.from(expectedHash, 'hex');
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

export function generateSessionToken(): string {
  return crypto.randomBytes(32).toString('hex');
}

export function issueSession(store: StoreSchema, userId1: string): string {
  if (!store.sessionTimestamps) store.sessionTimestamps = {};
  const now = Date.now();

  // Prune expired sessions and cap active sessions per user
  const userTokens: { token: string; ts: number }[] = [];
  for (const [tok, owner] of Object.entries(store.sessions)) {
    const ts = store.sessionTimestamps[tok] ?? now;
    if (now - ts > SESSION_TTL_MS) {
      delete store.sessions[tok];
      delete store.sessionTimestamps[tok];
    } else if (owner === userId1) {
      userTokens.push({ token: tok, ts });
    }
  }
  if (userTokens.length >= MAX_SESSIONS_PER_USER) {
    userTokens.sort((a, b) => a.ts - b.ts);
    const toRemove = userTokens.length - MAX_SESSIONS_PER_USER + 1;
    for (let i = 0; i < toRemove; i++) {
      delete store.sessions[userTokens[i].token];
      delete store.sessionTimestamps[userTokens[i].token];
    }
  }

  const token = generateSessionToken();
  store.sessions[token] = userId1;
  store.sessionTimestamps[token] = now;
  return token;
}

export function resolveSessionUserId(store: StoreSchema, token: string): string | null {
  if (typeof token !== 'string' || token.length < 32) return null;
  if (!Object.prototype.hasOwnProperty.call(store.sessions, token)) {
    return null;
  }
  const userId1 = store.sessions[token];
  if (typeof userId1 !== 'string' || !userId1) return null;

  if (!store.sessionTimestamps) store.sessionTimestamps = {};
  const now = Date.now();
  const ts = Object.prototype.hasOwnProperty.call(store.sessionTimestamps, token)
    ? store.sessionTimestamps[token]
    : undefined;
  if (typeof ts === 'number' && now - ts > SESSION_TTL_MS) {
    delete store.sessions[token];
    delete store.sessionTimestamps[token];
    saveStore(store);
    return null;
  }
  if (ts === undefined) {
    store.sessionTimestamps[token] = now;
  }
  return userId1;
}

export function revokeSession(store: StoreSchema, token: string): void {
  if (Object.prototype.hasOwnProperty.call(store.sessions, token)) {
    delete store.sessions[token];
  }
  if (
    store.sessionTimestamps &&
    Object.prototype.hasOwnProperty.call(store.sessionTimestamps, token)
  ) {
    delete store.sessionTimestamps[token];
  }
}

export function resolveCanonicalPeerId(store: StoreSchema, id: string): string {
  const peer = store.users.find((u) => u.id1 === id || u.id2 === id);
  return peer ? peer.id1 : id;
}

export function generateUniqueEightDigitId(existingIds: Set<string>): string {
  for (let i = 0; i < 100; i++) {
    const candidate = crypto.randomInt(10000000, 100000000).toString();
    if (!existingIds.has(candidate) && candidate !== '11111111' && candidate !== '00000000') {
      existingIds.add(candidate);
      return candidate;
    }
  }
  return crypto.randomInt(10000000, 100000000).toString();
}

export function generateTwelveDigitPassword(): string {
  const bytes = crypto.randomBytes(12);
  let out = '';
  for (let i = 0; i < 12; i++) {
    out += (bytes[i] % 10).toString();
  }
  return out;
}

export function makeDirectChatId(idA: string, idB: string): string {
  return idA < idB ? `dm:${idA}:${idB}` : `dm:${idB}:${idA}`;
}
