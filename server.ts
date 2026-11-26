import crypto from 'crypto';
import express from 'express';
import type { NextFunction, Request, Response } from 'express';
import http from 'http';
import path from 'path';
import { fileURLToPath } from 'url';
import { GoogleGenAI } from '@google/genai';
import {
  createDefaultAdminPermissions,
  createDefaultGroupRestrictions,
  generateTwelveDigitPassword,
  generateUniqueEightDigitId,
  hashPassword,
  issueSession,
  loadStore,
  makeDirectChatId,
  normalizeGroupDefaults,
  resolveCanonicalPeerId,
  resolveSessionUserId,
  revokeSession,
  saveStore,
  verifyPassword,
} from './server/store.ts';
import type {
  AdminPermissionKey,
  StoredAdminPermissions,
  StoredAttachment,
  StoredGroup,
  StoredGroupRestrictions,
  StoredMemberRestriction,
  StoredMessage,
  StoredUser,
} from './server/store.ts';
import { resolveSafeUploadedFile, saveDataUrlAsMedia, saveUploadedMedia } from './server/media.ts';
import {
  checkGroupMessageAllowed,
  getActiveMemberRestriction,
  getAdminPermissions,
  hasGroupPermission,
  isGroupAdmin,
  RealtimeHub,
  recordGroupAudit,
  sanitizeUserPublic,
} from './server/realtime.ts';

const ADMIN_PERMISSION_KEYS: AdminPermissionKey[] = [
  'addMembers',
  'removeMembers',
  'inviteUsers',
  'manageInviteLinks',
  'changeName',
  'changeAvatar',
  'editDescription',
  'pinMessages',
  'deleteMessages',
  'managePolls',
  'restrictMembers',
  'manageAdmins',
];

function sanitizeAdminPermissionsInput(
  raw: unknown,
  base: StoredAdminPermissions,
  actorPerms: StoredAdminPermissions,
  actorIsOwner: boolean
): StoredAdminPermissions {
  const input = raw && typeof raw === 'object' ? (raw as Record<string, unknown>) : {};
  const next: StoredAdminPermissions = { ...base };
  for (const key of ADMIN_PERMISSION_KEYS) {
    if (key === 'manageAdmins') {
      if (actorIsOwner && typeof input[key] === 'boolean') {
        next[key] = input[key] as boolean;
      } else if (!actorIsOwner) {
        next[key] = false;
      }
      continue;
    }
    if (typeof input[key] === 'boolean') {
      const requested = input[key] as boolean;
      next[key] = actorIsOwner ? requested : requested && Boolean(actorPerms[key]);
    } else if (!actorIsOwner) {
      next[key] = Boolean(next[key]) && Boolean(actorPerms[key]);
    }
  }
  return next;
}

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const SYSTEM_INSTRUCTION =
  "You are a helpful chat friend named 'Xevrali Assistant'. Keep your responses short, friendly, and in the language of the user (Persian or English).";

interface ChatPart {
  text: string;
}

interface ChatMessage {
  role: 'user' | 'model';
  parts: ChatPart[];
}

interface AuthenticatedRequest extends Request {
  authUser?: StoredUser;
  authToken?: string;
}

let cachedAiClient: GoogleGenAI | null = null;
let cachedApiKey: string | undefined;

function getGeminiClient(): GoogleGenAI {
  const apiKey = process.env.GEMINI_API_KEY;
  if (!apiKey || apiKey === 'PLACEHOLDER_API_KEY') {
    throw new Error('GEMINI_API_KEY is not configured on the server.');
  }
  if (!cachedAiClient || cachedApiKey !== apiKey) {
    cachedAiClient = new GoogleGenAI({
      apiKey,
      httpOptions: {
        headers: {
          'User-Agent': 'aistudio-build',
        },
      },
    });
    cachedApiKey = apiKey;
  }
  return cachedAiClient;
}

function validateHistory(rawHistory: unknown): ChatMessage[] | null {
  if (!Array.isArray(rawHistory) || rawHistory.length === 0 || rawHistory.length > 100) {
    return null;
  }

  const sanitized: ChatMessage[] = [];
  for (const item of rawHistory) {
    if (!item || typeof item !== 'object') {
      return null;
    }
    const role = (item as { role?: unknown }).role;
    const parts = (item as { parts?: unknown }).parts;

    if (role !== 'user' && role !== 'model') {
      return null;
    }
    if (!Array.isArray(parts) || parts.length === 0 || parts.length > 20) {
      return null;
    }

    const sanitizedParts: ChatPart[] = [];
    for (const part of parts) {
      if (!part || typeof part !== 'object') {
        return null;
      }
      const text = (part as { text?: unknown }).text;
      if (typeof text !== 'string' || text.length > 32000) {
        return null;
      }
      sanitizedParts.push({ text });
    }

    sanitized.push({ role, parts: sanitizedParts });
  }

  return sanitized;
}

function requireAuth(req: AuthenticatedRequest, res: Response, next: NextFunction) {
  const authHeader = req.headers.authorization;
  if (!authHeader || !authHeader.startsWith('Bearer ')) {
    res.status(401).json({ error: 'Authentication required.' });
    return;
  }
  const token = authHeader.slice(7).trim();
  const store = loadStore();
  const userId1 = resolveSessionUserId(store, token);
  if (!userId1) {
    res.status(401).json({ error: 'Invalid or expired session.' });
    return;
  }
  const user = store.users.find((u) => u.id1 === userId1);
  if (!user) {
    res.status(401).json({ error: 'User account not found.' });
    return;
  }
  req.authUser = user;
  req.authToken = token;
  next();
}

function isSafeMediaOrHttpsUrl(rawUrl: string): boolean {
  if (/^\/api\/media\/[a-zA-Z0-9._-]+$/.test(rawUrl)) {
    return true;
  }
  if (rawUrl.startsWith('https://') && rawUrl.length <= 2000) {
    try {
      return new URL(rawUrl).protocol === 'https:';
    } catch {
      return false;
    }
  }
  return false;
}

const SAFE_ATTACHMENT_DATA_PREFIXES = [
  'data:image/jpeg;',
  'data:image/png;',
  'data:image/webp;',
  'data:image/gif;',
  'data:audio/',
  'data:video/mp4;',
  'data:video/webm;',
  'data:video/quicktime;',
  'data:application/pdf;',
  'data:text/plain;',
  'data:application/zip;',
  'data:application/octet-stream;',
];

function isSafeAttachmentDataUrl(rawUrl: string): boolean {
  const lower = rawUrl.slice(0, 80).toLowerCase();
  if (!lower.includes(';base64,')) return false;
  return SAFE_ATTACHMENT_DATA_PREFIXES.some((prefix) => lower.startsWith(prefix));
}

function createRateLimiter(options: { windowMs: number; maxRequests: number; message: string }) {
  const buckets = new Map<string, number[]>();
  return (req: Request, res: Response, next: NextFunction) => {
    const ip =
      (typeof req.headers['x-forwarded-for'] === 'string'
        ? req.headers['x-forwarded-for'].split(',')[0].trim()
        : req.socket.remoteAddress) || 'unknown';
    const now = Date.now();
    const recent = (buckets.get(ip) ?? []).filter((ts) => now - ts < options.windowMs);
    if (recent.length >= options.maxRequests) {
      res.status(429).json({ error: options.message });
      return;
    }
    recent.push(now);
    buckets.set(ip, recent);
    if (buckets.size > 5000) {
      for (const [k, times] of buckets.entries()) {
        if (times.every((ts) => now - ts >= options.windowMs)) {
          buckets.delete(k);
        }
      }
    }
    next();
  };
}

function sanitizeAttachment(raw: unknown): StoredAttachment | undefined {
  if (!raw || typeof raw !== 'object') return undefined;
  const obj = raw as {
    type?: unknown;
    name?: unknown;
    url?: unknown;
    size?: unknown;
    durationMs?: unknown;
  };
  if (
    (obj.type !== 'image' &&
      obj.type !== 'video' &&
      obj.type !== 'audio' &&
      obj.type !== 'file') ||
    typeof obj.name !== 'string' ||
    typeof obj.url !== 'string'
  ) {
    return undefined;
  }
  const trimmedUrl = obj.url.trim();
  if (!isSafeMediaOrHttpsUrl(trimmedUrl) && !isSafeAttachmentDataUrl(trimmedUrl)) {
    return undefined;
  }
  if (trimmedUrl.length > 10_000_000) {
    return undefined;
  }
  return {
    type: obj.type,
    name: obj.name.slice(0, 200),
    url: trimmedUrl,
    size: typeof obj.size === 'number' && obj.size >= 0 ? obj.size : undefined,
    durationMs: typeof obj.durationMs === 'number' && obj.durationMs >= 0 ? obj.durationMs : undefined,
  };
}

async function callGeminiWithRetry(history: ChatMessage[]): Promise<string> {
  const maxAttempts = 3;
  let lastError: unknown;

  for (let attempt = 1; attempt <= maxAttempts; attempt++) {
    try {
      const ai = getGeminiClient();
      const response = await ai.models.generateContent({
        model: 'gemini-4-hydrogen',
        contents: history,
        config: {
          systemInstruction: SYSTEM_INSTRUCTION,
        },
      });
      return response.text ?? '';
    } catch (error) {
      lastError = error;
      const status = (error as { status?: number })?.status;
      if ((status === 429 || status === 503) && attempt < maxAttempts) {
        await new Promise((resolve) => setTimeout(resolve, 400 * attempt));
        continue;
      }
      break;
    }
  }
  throw lastError;
}

async function startServer() {
  const app = express();
  const httpServer = http.createServer(app);
  const port = Number(process.env.PORT) || 3000;

  const realtime = new RealtimeHub(httpServer, {
    callGeminiWithRetry,
    sanitizeAttachment,
  });

  const authLoginLimiter = createRateLimiter({
    windowMs: 60_000,
    maxRequests: 30,
    message: 'تعداد تلاش‌های ورود بیش از حد مجاز است. کمی بعد دوباره تلاش کنید.',
  });
  const authRegisterLimiter = createRateLimiter({
    windowMs: 60_000,
    maxRequests: 20,
    message: 'تعداد درخواست‌های ثبت‌نام بیش از حد مجاز است.',
  });
  const uploadLimiter = createRateLimiter({
    windowMs: 60_000,
    maxRequests: 60,
    message: 'تعداد بارگذاری فایل بیش از حد مجاز است.',
  });
  const aiChatLimiter = createRateLimiter({
    windowMs: 60_000,
    maxRequests: 30,
    message: 'تعداد درخواست‌های هوش مصنوعی بیش از حد مجاز است.',
  });

  app.use('/api', (_req: Request, res: Response, next: NextFunction) => {
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('X-Frame-Options', 'DENY');
    res.setHeader('Referrer-Policy', 'no-referrer');
    next();
  });

  app.use('/api/media/upload', express.raw({ type: ['image/*', 'video/*', 'audio/*', 'application/octet-stream'], limit: '11mb' }));
  app.use('/api/groups/:id/avatar', express.raw({ type: ['image/*', 'application/octet-stream'], limit: '6mb' }));
  app.use(express.json({ limit: '12mb' }));

  app.get('/api/health', (_req: Request, res: Response) => {
    res.json({ ok: true, service: 'xevrali-api' });
  });

  // Persistent media serving & upload
  app.get('/api/media/:filename', (req: Request, res: Response) => {
    const resolved = resolveSafeUploadedFile(String(req.params.filename || ''));
    if (!resolved) {
      res.status(404).json({ error: 'فایل یافت نشد.' });
      return;
    }
    res.setHeader('X-Content-Type-Options', 'nosniff');
    res.setHeader('Content-Security-Policy', "default-src 'none'; sandbox");
    res.setHeader('Content-Type', resolved.mimeType);
    res.setHeader('Cache-Control', 'public, max-age=31536000, immutable');
    res.sendFile(resolved.filePath);
  });

  app.post('/api/media/upload', uploadLimiter, requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const requireImage = req.query.kind === 'image' || req.body?.requireImage === true;
    const isAvatar = req.query.kind === 'avatar' || req.body?.isAvatar === true;

    if (Buffer.isBuffer(req.body)) {
      const saved = saveUploadedMedia({
        buffer: req.body,
        declaredMime: String(req.headers['content-type'] || ''),
        originalName: String(req.headers['x-file-name'] || 'upload'),
        requireImage,
        isAvatar,
      });
      if ('error' in saved) {
        res.status(400).json({ error: saved.error });
        return;
      }
      res.status(201).json({ url: saved.url, mimeType: saved.mimeType, size: saved.size });
      return;
    }

    const rawDataUrl = typeof req.body?.dataUrl === 'string' ? req.body.dataUrl : '';
    const rawBase64 = typeof req.body?.dataBase64 === 'string' ? req.body.dataBase64 : '';
    const mimeType = typeof req.body?.mimeType === 'string' ? req.body.mimeType : 'application/octet-stream';
    const fileName = typeof req.body?.fileName === 'string' ? req.body.fileName : 'upload';

    const result = rawDataUrl
      ? saveDataUrlAsMedia(rawDataUrl, { requireImage, isAvatar, originalName: fileName })
      : rawBase64
      ? saveUploadedMedia({
          buffer: Buffer.from(rawBase64.replace(/\s+/g, ''), 'base64'),
          declaredMime: mimeType,
          originalName: fileName,
          requireImage,
          isAvatar,
        })
      : ({ ok: false, error: 'فایلی برای بارگذاری ارسال نشده است.' } as const);

    if ('error' in result) {
      res.status(400).json({ error: result.error });
      return;
    }
    res.status(201).json({ url: result.url, mimeType: result.mimeType, size: result.size });
  });

  // Existing Gemini AI chat endpoint (used by both Web and Flutter)
  app.post('/api/chat', aiChatLimiter, async (req: Request, res: Response) => {
    const history = validateHistory(req.body?.history);
    if (!history) {
      res.status(400).json({ error: 'Invalid chat history payload.' });
      return;
    }

    try {
      const text = await callGeminiWithRetry(history);
      res.json({ text });
    } catch (error) {
      const errObj = error as { status?: number; message?: string };
      const status =
        typeof errObj?.status === 'number' && errObj.status >= 400 && errObj.status < 600
          ? errObj.status
          : 500;
      let message = errObj?.message || 'Failed to generate AI response.';
      try {
        const parsed = JSON.parse(message);
        if (typeof parsed?.error?.message === 'string') {
          message = parsed.error.message;
        }
      } catch {
        // keep plain text message
      }
      console.error('Gemini API error:', message);
      res.status(status).json({ error: message });
    }
  });

  // Auth: Register with auto-generated 8-digit IDs and 12-digit password
  app.post('/api/auth/register', authRegisterLimiter, (req: Request, res: Response) => {
    const firstName = typeof req.body?.firstName === 'string' ? req.body.firstName.trim() : '';
    const lastName = typeof req.body?.lastName === 'string' ? req.body.lastName.trim() : '';

    if (!firstName || !lastName || firstName.length > 60 || lastName.length > 60) {
      res.status(400).json({ error: 'نام و نام خانوادگی معتبر وارد کنید.' });
      return;
    }

    const store = loadStore();
    const existingIds = new Set<string>();
    for (const u of store.users) {
      existingIds.add(u.id1);
      existingIds.add(u.id2);
    }

    const id1 = generateUniqueEightDigitId(existingIds);
    const id2 = generateUniqueEightDigitId(existingIds);
    const password = generateTwelveDigitPassword();
    const { salt, hash } = hashPassword(password);

    const newUser: StoredUser = {
      id1,
      id2,
      firstName,
      lastName,
      avatar: `https://picsum.photos/seed/${id1}/200`,
      passwordSalt: salt,
      passwordHash: hash,
      createdAt: Date.now(),
    };

    store.users.push(newUser);
    store.contactsByUser[id1] = [];
    const token = issueSession(store, id1);
    saveStore(store);

    res.status(201).json({
      token,
      user: {
        ...sanitizeUserPublic(newUser),
        password,
      },
    });
  });

  // Auth: Login with either 8-digit ID + 12-digit password
  app.post('/api/auth/login', authLoginLimiter, (req: Request, res: Response) => {
    const id = typeof req.body?.id === 'string' ? req.body.id.trim() : '';
    const password = typeof req.body?.password === 'string' ? req.body.password.trim() : '';

    if (!/^\d{8}$/.test(id) || !password) {
      res.status(400).json({ error: 'لطفاً شناسه ۸ رقمی و رمز عبور ۱۲ رقمی را وارد کنید.' });
      return;
    }

    const store = loadStore();
    const user = store.users.find((u) => u.id1 === id || u.id2 === id);
    if (!user || !verifyPassword(password, user.passwordSalt, user.passwordHash)) {
      res.status(401).json({ error: 'شناسه یا رمز عبور اشتباه است.' });
      return;
    }

    const token = issueSession(store, user.id1);
    saveStore(store);

    res.json({
      token,
      user: sanitizeUserPublic(user),
    });
  });

  // Auth: Logout
  app.post('/api/auth/logout', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const store = loadStore();
    if (req.authToken) {
      revokeSession(store, req.authToken);
      saveStore(store);
      realtime.disconnectToken(req.authToken);
    }
    res.json({ ok: true });
  });

  // Account & privacy update
  app.patch('/api/account', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const user = req.authUser!;
    const firstName = typeof req.body?.firstName === 'string' ? req.body.firstName.trim() : user.firstName;
    const lastName = typeof req.body?.lastName === 'string' ? req.body.lastName.trim() : user.lastName;
    let nextAvatar = user.avatar;
    if (typeof req.body?.avatar === 'string' && req.body.avatar.trim()) {
      const rawAvatar = req.body.avatar.trim();
      if (rawAvatar.startsWith('data:image/')) {
        const saved = saveDataUrlAsMedia(rawAvatar, { isAvatar: true });
        if ('error' in saved) {
          res.status(400).json({ error: saved.error });
          return;
        }
        nextAvatar = saved.url;
      } else if (isSafeMediaOrHttpsUrl(rawAvatar)) {
        nextAvatar = rawAvatar;
      } else {
        res.status(400).json({ error: 'آدرس تصویر پروفایل معتبر نیست.' });
        return;
      }
    }

    if (!firstName || !lastName || firstName.length > 60 || lastName.length > 60) {
      res.status(400).json({ error: 'نام و نام خانوادگی معتبر نیست.' });
      return;
    }

    const store = loadStore();
    const target = store.users.find((u) => u.id1 === user.id1);
    if (target) {
      const prevShowLastSeen = target.privacy?.showLastSeen !== false;
      target.firstName = firstName;
      target.lastName = lastName;
      target.avatar = nextAvatar;
      let privacyChanged = false;
      if (req.body?.privacy && typeof req.body.privacy === 'object') {
        const p = req.body.privacy as Record<string, unknown>;
        target.privacy = {
          readReceipts:
            typeof p.readReceipts === 'boolean'
              ? p.readReceipts
              : target.privacy?.readReceipts !== false,
          showLastSeen:
            typeof p.showLastSeen === 'boolean'
              ? p.showLastSeen
              : target.privacy?.showLastSeen !== false,
          notificationsEnabled:
            typeof p.notificationsEnabled === 'boolean'
              ? p.notificationsEnabled
              : target.privacy?.notificationsEnabled !== false,
        };
        privacyChanged = true;
      }
      saveStore(store);
      realtime.emitAccountUpdated(target);
      if (privacyChanged) {
        realtime.emitPrivacyUpdated(target, prevShowLastSeen);
      }
      res.json({ user: sanitizeUserPublic(target) });
      return;
    }
    res.status(404).json({ error: 'کاربر یافت نشد.' });
  });

  // Full sync for mobile client
  app.get('/api/sync', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const store = loadStore();

    const myGroupIds = new Set(
      store.groups.filter((g) => !g.deletedAt && g.memberIds.includes(me.id1)).map((g) => g.id)
    );

    const userContactsMap = new Map<string, { id1: string; customName?: string; blocked?: boolean }>();
    for (const c of store.contactsByUser[me.id1] || []) {
      userContactsMap.set(c.id1, c);
    }

    // Automatically discover peers who sent direct messages to me
    for (const msg of store.messages) {
      if ((msg.deletedFor ?? []).includes(me.id1)) continue;
      if (msg.chatId.startsWith('dm:')) {
        if (msg.senderId === me.id1 && msg.recipientId && msg.recipientId !== '11111111') {
          if (!userContactsMap.has(msg.recipientId)) {
            userContactsMap.set(msg.recipientId, { id1: msg.recipientId });
          }
        } else if (msg.recipientId === me.id1 && msg.senderId !== '11111111') {
          if (!userContactsMap.has(msg.senderId)) {
            userContactsMap.set(msg.senderId, { id1: msg.senderId });
          }
        }
      }
    }

    const mutedSet = new Set(store.mutedChatsByUser[me.id1] ?? []);

    const contacts = [
      {
        id: 'ai-1',
        id1: '11111111',
        id2: '00000000',
        name: 'هوش مصنوعی زِورالی',
        avatar: 'https://picsum.photos/seed/ai/200',
        lastMessage: 'چطور می‌توانم کمکتان کنم؟',
        status: 'online',
        pinnedMessageId: store.pinnedByChat[`ai:${me.id1}`] ?? null,
        muted: mutedSet.has('ai-1'),
        kind: 'ai',
      },
      ...Array.from(userContactsMap.values()).map((entry) => {
        const peer = store.users.find((u) => u.id1 === entry.id1 || u.id2 === entry.id1);
        const peerId = peer ? peer.id1 : entry.id1;
        const isOnline = peer ? realtime.isUserVisiblyOnline(peer.id1) : false;
        const showLastSeen = peer ? peer.privacy?.showLastSeen !== false : false;
        const dmChatId = makeDirectChatId(me.id1, peerId);
        return {
          id: peerId,
          id1: peerId,
          id2: peer ? peer.id2 : undefined,
          name: entry.customName || (peer ? `${peer.firstName} ${peer.lastName}` : `کاربر (${entry.id1})`),
          avatar: peer ? peer.avatar : `https://picsum.photos/seed/${entry.id1}/200`,
          status: isOnline ? 'online' : 'offline',
          lastSeen: showLastSeen && peer?.lastSeen ? String(peer.lastSeen) : undefined,
          blocked: Boolean(entry.blocked),
          pinnedMessageId: store.pinnedByChat[dmChatId] ?? null,
          muted: mutedSet.has(peerId),
          kind: 'direct',
        };
      }),
      ...store.groups
        .filter((g) => myGroupIds.has(g.id))
        .map((g) => ({
          ...realtime.formatGroupContact(g, store, me.id1),
          muted: mutedSet.has(g.id),
        })),
    ];

    const relevantMessages = store.messages
      .filter((m) => {
        if ((m.deletedFor ?? []).includes(me.id1)) return false;
        if (m.chatId === `ai:${me.id1}`) return true;
        if (m.chatId.startsWith('dm:') && (m.senderId === me.id1 || m.recipientId === me.id1)) return true;
        if (myGroupIds.has(m.chatId)) return true;
        return false;
      })
      .map((m) => realtime.formatMessageForRecipient(m, me.id1, store));

    const myCalls = store.calls.filter((c) => c.callerId === me.id1);

    res.json({
      user: sanitizeUserPublic(me),
      contacts,
      messages: relevantMessages,
      statuses: store.statuses,
      calls: myCalls,
      mutedChatIds: Array.from(mutedSet),
    });
  });

  // Add contact by 8-digit ID
  app.post('/api/contacts', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const id = typeof req.body?.id1 === 'string' ? req.body.id1.trim() : '';
    const customName = typeof req.body?.name === 'string' ? req.body.name.trim().slice(0, 80) : undefined;

    if (!/^\d{8}$/.test(id)) {
      res.status(400).json({ error: 'شناسه ۸ رقمی معتبر نیست.' });
      return;
    }
    if (id === '11111111' || id === '00000000' || id === me.id1 || id === me.id2) {
      res.status(400).json({ error: 'افزودن این شناسه امکان‌پذیر نیست.' });
      return;
    }

    const store = loadStore();
    const peer = store.users.find((u) => u.id1 === id || u.id2 === id);
    const canonicalId = peer ? peer.id1 : id;

    if (!store.contactsByUser[me.id1]) {
      store.contactsByUser[me.id1] = [];
    }
    const existing = store.contactsByUser[me.id1].find((c) => c.id1 === canonicalId);
    if (!existing) {
      store.contactsByUser[me.id1].push({ id1: canonicalId, customName });
      saveStore(store);
    }

    res.status(201).json({
      contact: {
        id: canonicalId,
        id1: canonicalId,
        id2: peer?.id2,
        name: customName || (peer ? `${peer.firstName} ${peer.lastName}` : `کاربر (${canonicalId})`),
        avatar: peer?.avatar || `https://picsum.photos/seed/${canonicalId}/200`,
        status: 'offline',
        kind: 'direct',
      },
    });
  });

  // Toggle block contact
  app.post('/api/contacts/:id1/block', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const rawTargetId = String(req.params.id1 || '').trim();
    if (
      !/^\d{8}$/.test(rawTargetId) ||
      rawTargetId === '11111111' ||
      rawTargetId === '00000000' ||
      rawTargetId === me.id1 ||
      rawTargetId === me.id2
    ) {
      res.status(400).json({ error: 'شناسه مخاطب معتبر نیست.' });
      return;
    }
    const store = loadStore();
    const targetId = resolveCanonicalPeerId(store, rawTargetId);
    if (!store.contactsByUser[me.id1]) {
      store.contactsByUser[me.id1] = [];
    }
    let entry = store.contactsByUser[me.id1].find((c) => c.id1 === targetId);
    if (!entry) {
      entry = { id1: targetId, blocked: true };
      store.contactsByUser[me.id1].push(entry);
    } else {
      entry.blocked = !entry.blocked;
    }
    saveStore(store);
    res.json({ blocked: Boolean(entry.blocked) });
  });

  // Create group or channel
  app.post('/api/groups', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const name = typeof req.body?.name === 'string' ? req.body.name.trim() : '';
    const description = typeof req.body?.description === 'string' ? req.body.description.trim().slice(0, 500) : '';
    const kind = req.body?.kind === 'channel' ? 'channel' : 'group';
    const rawMembers = Array.isArray(req.body?.memberIds) ? req.body.memberIds : [];

    if (!name || name.length > 80) {
      res.status(400).json({ error: 'نام گروه یا کانال معتبر نیست.' });
      return;
    }

    const memberSet = new Set<string>([me.id1]);
    for (const m of rawMembers) {
      if (typeof m === 'string' && /^\d{8}$/.test(m)) {
        memberSet.add(m);
      }
    }

    const store = loadStore();
    const createdAt = Date.now();
    const memberIds = Array.from(memberSet);
    const memberJoinedAt: Record<string, number> = {};
    for (const m of memberIds) {
      memberJoinedAt[m] = createdAt;
    }
    const group: StoredGroup = normalizeGroupDefaults({
      id: `${kind}-${createdAt}`,
      name,
      description,
      avatar: `https://picsum.photos/seed/${kind}-${createdAt}/200`,
      kind,
      ownerId: me.id1,
      adminIds: [],
      adminPermissions: {},
      memberIds,
      memberJoinedAt,
      bannedIds: [],
      bannedRecords: {},
      restrictions: createDefaultGroupRestrictions(kind),
      memberRestrictions: {},
      auditLogs: [],
      inviteLinks: [],
      createdAt,
    });
    recordGroupAudit(group, me, 'group_created', `${kind === 'channel' ? 'کانال' : 'گروه'} «${name}» را ایجاد کرد`);
    store.groups.unshift(group);
    saveStore(store);
    realtime.emitGroupCreated(group);
    const actor = `${me.firstName} ${me.lastName}`.trim();
    realtime.createAndEmitSystemMessage(
      store,
      group,
      `${actor} ${kind === 'channel' ? 'کانال' : 'گروه'} «${name}» را ایجاد کرد.`
    );

    res.status(201).json({
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Join group/channel by invitation link code
  app.post('/api/groups/join', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const rawCode = typeof req.body?.code === 'string' ? req.body.code.trim() : '';
    const code = rawCode.includes('/') ? rawCode.split('/').filter(Boolean).pop() || '' : rawCode;
    if (!code || code.length > 100) {
      res.status(400).json({ error: 'کد دعوت معتبر نیست.' });
      return;
    }

    const store = loadStore();
    const now = Date.now();
    const group = store.groups.find(
      (g) =>
        !g.deletedAt &&
        (g.inviteLinks ?? []).some(
          (link) => link.code === code && !link.revoked && (!link.expiresAt || link.expiresAt > now)
        )
    );
    if (!group) {
      res.status(404).json({ error: 'لینک دعوت نامعتبر، لغو شده یا منقضی شده است.' });
      return;
    }

    normalizeGroupDefaults(group);
    if ((group.bannedIds ?? []).includes(me.id1)) {
      res.status(403).json({ error: 'شما از این گروه مسدود شده‌اید و امکان عضویت مجدد ندارید.' });
      return;
    }

    const alreadyMember = group.memberIds.includes(me.id1);
    if (!alreadyMember) {
      group.memberIds.push(me.id1);
      group.memberJoinedAt![me.id1] = now;
      recordGroupAudit(group, me, 'member_joined_invite', 'با لینک دعوت عضو گروه شد', me.id1);
      saveStore(store);
      realtime.emitGroupMemberAdded(group, me.id1);
      const actor = `${me.firstName} ${me.lastName}`.trim();
      realtime.createAndEmitSystemMessage(store, group, `${actor} با لینک دعوت عضو شد.`);
    }

    res.json({
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Update group name, description, or avatar (granular permission check)
  app.patch('/api/groups/:id', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    if (!group.memberIds.includes(me.id1)) {
      res.status(403).json({ error: 'شما عضو این گروه نیستید.' });
      return;
    }

    normalizeGroupDefaults(group);
    const admin = isGroupAdmin(group, me.id1);
    const restrictions = group.restrictions ?? createDefaultGroupRestrictions(group.kind);
    const memberRes = getActiveMemberRestriction(group, me.id1);
    const ordinaryCanEdit = !admin && restrictions.editInfo && !(memberRes && !memberRes.sendMessages);

    const wantsName = typeof req.body?.name === 'string' && req.body.name.trim() && req.body.name.trim() !== group.name;
    const wantsDesc =
      typeof req.body?.description === 'string' &&
      req.body.description.trim().slice(0, 500) !== (group.description ?? '');
    const wantsAvatar = typeof req.body?.avatar === 'string' && req.body.avatar.trim().length > 0;

    if (wantsName && !(ordinaryCanEdit || hasGroupPermission(group, me.id1, 'changeName'))) {
      res.status(403).json({ error: 'شما مجوز تغییر نام گروه را ندارید.' });
      return;
    }
    if (wantsDesc && !(ordinaryCanEdit || hasGroupPermission(group, me.id1, 'editDescription'))) {
      res.status(403).json({ error: 'شما مجوز ویرایش توضیحات گروه را ندارید.' });
      return;
    }
    if (wantsAvatar && !(ordinaryCanEdit || hasGroupPermission(group, me.id1, 'changeAvatar'))) {
      res.status(403).json({ error: 'شما مجوز تغییر تصویر گروه را ندارید.' });
      return;
    }

    const changes: string[] = [];
    let avatarChanged = false;
    if (typeof req.body?.name === 'string' && req.body.name.trim() && req.body.name.trim().length <= 80) {
      const nextName = req.body.name.trim();
      if (nextName !== group.name) {
        group.name = nextName;
        changes.push(`نام را به «${nextName}» تغییر داد`);
      }
    }
    if (typeof req.body?.description === 'string') {
      const nextDesc = req.body.description.trim().slice(0, 500);
      if (nextDesc !== (group.description ?? '')) {
        group.description = nextDesc;
        changes.push('توضیحات را به‌روزرسانی کرد');
      }
    }
    if (typeof req.body?.avatar === 'string' && req.body.avatar.trim()) {
      const rawAvatar = req.body.avatar.trim();
      if (rawAvatar.startsWith('data:image/')) {
        const saved = saveDataUrlAsMedia(rawAvatar, { isAvatar: true });
        if ('error' in saved) {
          res.status(400).json({ error: saved.error });
          return;
        }
        group.avatar = saved.url;
        avatarChanged = true;
        changes.push('تصویر گروه را تغییر داد');
      } else if (isSafeMediaOrHttpsUrl(rawAvatar)) {
        group.avatar = rawAvatar;
        avatarChanged = true;
        changes.push('تصویر گروه را تغییر داد');
      } else {
        res.status(400).json({ error: 'آدرس تصویر گروه نامعتبر است.' });
        return;
      }
    }

    if (changes.length > 0) {
      recordGroupAudit(group, me, 'group_updated', changes.join('، '));
    }
    saveStore(store);
    realtime.emitGroupUpdated(group, avatarChanged);
    if (changes.length > 0) {
      const actor = `${me.firstName} ${me.lastName}`.trim();
      realtime.createAndEmitSystemMessage(store, group, `${actor} ${changes.join(' و ')}.`);
    }
    res.json({
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Upload & persist group avatar image (changeAvatar permission or global editInfo)
  app.post('/api/groups/:id/avatar', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    if (!group.memberIds.includes(me.id1)) {
      res.status(403).json({ error: 'شما عضو این گروه نیستید.' });
      return;
    }
    normalizeGroupDefaults(group);
    const admin = isGroupAdmin(group, me.id1);
    const restrictions = group.restrictions ?? createDefaultGroupRestrictions(group.kind);
    const memberRes = getActiveMemberRestriction(group, me.id1);
    const ordinaryCanEdit = !admin && restrictions.editInfo && !(memberRes && !memberRes.sendMessages);

    if (!ordinaryCanEdit && !hasGroupPermission(group, me.id1, 'changeAvatar')) {
      res.status(403).json({ error: 'شما مجوز تغییر تصویر گروه را ندارید.' });
      return;
    }

    let result:
      | { ok: true; url: string; mimeType: string; size: number }
      | { ok: false; error: string };

    if (Buffer.isBuffer(req.body)) {
      result = saveUploadedMedia({
        buffer: req.body,
        declaredMime: String(req.headers['content-type'] || ''),
        originalName: String(req.headers['x-file-name'] || 'group-avatar'),
        requireImage: true,
        isAvatar: true,
      });
    } else if (typeof req.body?.dataUrl === 'string' && req.body.dataUrl.startsWith('data:')) {
      result = saveDataUrlAsMedia(req.body.dataUrl, { requireImage: true, isAvatar: true });
    } else if (typeof req.body?.dataBase64 === 'string' && req.body.dataBase64.trim()) {
      result = saveUploadedMedia({
        buffer: Buffer.from(req.body.dataBase64.replace(/\s+/g, ''), 'base64'),
        declaredMime: typeof req.body.mimeType === 'string' ? req.body.mimeType : 'image/png',
        requireImage: true,
        isAvatar: true,
      });
    } else {
      result = { ok: false, error: 'تصویر معتبری ارسال نشده است.' };
    }

    if ('error' in result) {
      res.status(400).json({ error: result.error });
      return;
    }

    group.avatar = result.url;
    recordGroupAudit(group, me, 'group_avatar_changed', 'تصویر پروفایل گروه را تغییر داد');
    saveStore(store);
    realtime.emitGroupUpdated(group, true);
    const actor = `${me.firstName} ${me.lastName}`.trim();
    realtime.createAndEmitSystemMessage(store, group, `${actor} تصویر پروفایل را تغییر داد.`);

    res.status(200).json({
      avatar: group.avatar,
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Add or re-invite member to group or channel
  app.post('/api/groups/:id/members', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const memberId = typeof req.body?.id1 === 'string' ? req.body.id1.trim() : '';

    if (!/^\d{8}$/.test(memberId) || memberId === '11111111' || memberId === '00000000') {
      res.status(400).json({ error: 'شناسه ۸ رقمی معتبر نیست.' });
      return;
    }

    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    if (!group.memberIds.includes(me.id1)) {
      res.status(403).json({ error: 'شما عضو این گروه نیستید.' });
      return;
    }

    normalizeGroupDefaults(group);
    const admin = isGroupAdmin(group, me.id1);
    const restrictions = group.restrictions ?? createDefaultGroupRestrictions(group.kind);
    const memberRes = getActiveMemberRestriction(group, me.id1);
    const ordinaryCanAdd = !admin && restrictions.addMembers && !(memberRes && !memberRes.sendMessages);
    const adminCanAdd =
      hasGroupPermission(group, me.id1, 'addMembers') || hasGroupPermission(group, me.id1, 'inviteUsers');

    if (!ordinaryCanAdd && !adminCanAdd) {
      res.status(403).json({ error: 'شما مجوز افزودن عضو جدید را ندارید.' });
      return;
    }

    if ((group.bannedIds ?? []).includes(memberId)) {
      res.status(403).json({ error: 'این کاربر مسدود شده است؛ ابتدا مسدودیت او را بردارید.' });
      return;
    }

    if (!group.memberIds.includes(memberId)) {
      group.memberIds.push(memberId);
      group.memberJoinedAt![memberId] = Date.now();
      const targetUser = store.users.find((u) => u.id1 === memberId);
      const targetName = targetUser ? `${targetUser.firstName} ${targetUser.lastName}`.trim() : memberId;
      recordGroupAudit(group, me, 'member_added', `${targetName} را به گروه اضافه کرد`, memberId, targetName);
      saveStore(store);
      realtime.emitGroupMemberAdded(group, memberId);
      const actor = `${me.firstName} ${me.lastName}`.trim();
      realtime.createAndEmitSystemMessage(store, group, `${actor}، ${targetName} را اضافه کرد.`);
    }

    res.json({
      members: group.memberIds,
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Remove member from group or self-leave (owner must transfer ownership first)
  app.delete('/api/groups/:id/members/:memberId', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const memberId = String(req.params.memberId || '').trim();
    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    normalizeGroupDefaults(group);
    if (!group.memberIds.includes(memberId)) {
      res.status(404).json({ error: 'این کاربر عضو گروه نیست.' });
      return;
    }

    const isSelfLeave = memberId === me.id1;
    if (memberId === group.ownerId) {
      if (isSelfLeave) {
        res.status(400).json({
          error: 'مالک گروه پیش از خروج باید مالکیت را به عضو دیگری منتقل کند یا گروه را حذف کند.',
        });
      } else {
        res.status(403).json({ error: 'مالک گروه نمی‌تواند از گروه حذف شود.' });
      }
      return;
    }

    if (!isSelfLeave) {
      if (!hasGroupPermission(group, me.id1, 'removeMembers')) {
        res.status(403).json({ error: 'شما مجوز حذف اعضا را ندارید.' });
        return;
      }
      const targetIsAdmin = (group.adminIds ?? []).includes(memberId);
      if (targetIsAdmin && group.ownerId !== me.id1) {
        const canManageAdmins = hasGroupPermission(group, me.id1, 'manageAdmins');
        const targetPerms = getAdminPermissions(group, memberId);
        if (!canManageAdmins || targetPerms.manageAdmins) {
          res.status(403).json({ error: 'شما مجوز حذف این مدیر را ندارید.' });
          return;
        }
      }
    }

    group.memberIds = group.memberIds.filter((id) => id !== memberId);
    if (group.adminIds) {
      group.adminIds = group.adminIds.filter((id) => id !== memberId);
    }
    if (group.adminPermissions) {
      delete group.adminPermissions[memberId];
    }
    if (group.memberRestrictions) {
      delete group.memberRestrictions[memberId];
    }

    const targetUser = store.users.find((u) => u.id1 === memberId);
    const targetName = targetUser ? `${targetUser.firstName} ${targetUser.lastName}`.trim() : memberId;
    recordGroupAudit(
      group,
      me,
      isSelfLeave ? 'member_left' : 'member_removed',
      isSelfLeave ? 'گروه را ترک کرد' : `${targetName} را از گروه حذف کرد`,
      memberId,
      targetName
    );
    saveStore(store);
    realtime.emitGroupMemberRemoved(group, memberId);

    const actor = `${me.firstName} ${me.lastName}`.trim();
    realtime.createAndEmitSystemMessage(
      store,
      group,
      isSelfLeave ? `${actor} گروه را ترک کرد.` : `${actor}، ${targetName} را حذف کرد.`
    );

    res.json({
      members: group.memberIds,
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Transfer group ownership (owner only)
  app.post('/api/groups/:id/transfer-ownership', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const newOwnerId = typeof req.body?.newOwnerId === 'string' ? req.body.newOwnerId.trim() : '';
    const keepPreviousOwnerAsAdmin = req.body?.keepPreviousOwnerAsAdmin !== false;

    if (!/^\d{8}$/.test(newOwnerId)) {
      res.status(400).json({ error: 'شناسه ۸ رقمی مالک جدید معتبر نیست.' });
      return;
    }

    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    if (group.ownerId !== me.id1) {
      res.status(403).json({ error: 'فقط مالک فعلی گروه می‌تواند مالکیت را منتقل کند.' });
      return;
    }
    if (newOwnerId === me.id1) {
      res.status(400).json({ error: 'شما هم‌اکنون مالک این گروه هستید.' });
      return;
    }
    normalizeGroupDefaults(group);
    if (!group.memberIds.includes(newOwnerId) || (group.bannedIds ?? []).includes(newOwnerId)) {
      res.status(400).json({ error: 'مالک جدید باید عضو فعلی گروه باشد.' });
      return;
    }

    const prevOwnerId = group.ownerId;
    group.ownerId = newOwnerId;
    group.adminIds = (group.adminIds ?? []).filter((id) => id !== newOwnerId && id !== prevOwnerId);
    delete group.adminPermissions![newOwnerId];
    delete group.memberRestrictions![newOwnerId];

    if (keepPreviousOwnerAsAdmin) {
      group.adminIds.push(prevOwnerId);
      group.adminPermissions![prevOwnerId] = createDefaultAdminPermissions(false);
    } else {
      delete group.adminPermissions![prevOwnerId];
    }

    const targetUser = store.users.find((u) => u.id1 === newOwnerId);
    const targetName = targetUser ? `${targetUser.firstName} ${targetUser.lastName}`.trim() : newOwnerId;
    recordGroupAudit(
      group,
      me,
      'ownership_transferred',
      `مالکیت گروه را به ${targetName} منتقل کرد`,
      newOwnerId,
      targetName
    );
    saveStore(store);
    realtime.emitGroupOwnershipTransferred(group, prevOwnerId, newOwnerId);

    const actor = `${me.firstName} ${me.lastName}`.trim();
    realtime.createAndEmitSystemMessage(
      store,
      group,
      `${actor} مالکیت گروه را به ${targetName} منتقل کرد.`
    );

    res.json({
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Promote or demote group administrator (owner or manageAdmins admin with anti-escalation)
  app.post('/api/groups/:id/admins', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const memberId = typeof req.body?.id1 === 'string' ? req.body.id1.trim() : '';
    const action = req.body?.action === 'demote' ? 'demote' : 'promote';

    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    normalizeGroupDefaults(group);
    const actorIsOwner = group.ownerId === me.id1;
    if (!actorIsOwner && !hasGroupPermission(group, me.id1, 'manageAdmins')) {
      res.status(403).json({ error: 'شما مجوز مدیریت ادمین‌ها را ندارید.' });
      return;
    }
    if (!group.memberIds.includes(memberId) || memberId === group.ownerId) {
      res.status(400).json({ error: 'عضو انتخاب‌شده معتبر نیست.' });
      return;
    }
    if (!actorIsOwner && memberId === me.id1) {
      res.status(403).json({ error: 'ادمین نمی‌تواند سطح دسترسی خود را تغییر دهد.' });
      return;
    }

    const targetAlreadyAdmin = (group.adminIds ?? []).includes(memberId);
    if (!actorIsOwner && targetAlreadyAdmin && getAdminPermissions(group, memberId).manageAdmins) {
      res.status(403).json({ error: 'فقط مالک گروه می‌تواند ادمین‌های هم‌سطح را تغییر دهد.' });
      return;
    }

    const actorPerms = getAdminPermissions(group, me.id1);
    const targetUser = store.users.find((u) => u.id1 === memberId);
    const targetName = targetUser ? `${targetUser.firstName} ${targetUser.lastName}`.trim() : memberId;

    if (action === 'promote') {
      if (!group.adminIds!.includes(memberId)) {
        group.adminIds!.push(memberId);
      }
      group.adminPermissions![memberId] = sanitizeAdminPermissionsInput(
        req.body?.permissions,
        group.adminPermissions![memberId] ?? createDefaultAdminPermissions(false),
        actorPerms,
        actorIsOwner
      );
      delete group.memberRestrictions![memberId];
      recordGroupAudit(group, me, 'admin_promoted', `${targetName} را به ادمین ارتقا داد`, memberId, targetName);
    } else {
      group.adminIds = group.adminIds!.filter((id) => id !== memberId);
      delete group.adminPermissions![memberId];
      recordGroupAudit(group, me, 'admin_demoted', `دسترسی ادمین ${targetName} را برداشت`, memberId, targetName);
    }

    saveStore(store);
    realtime.emitGroupPermissionsUpdated(group, memberId);

    realtime.createAndEmitSystemMessage(
      store,
      group,
      action === 'promote'
        ? `${targetName} به عنوان ادمین انتخاب شد.`
        : `دسترسی ادمین ${targetName} برداشته شد.`
    );

    res.json({
      adminIds: group.adminIds,
      adminPermissions: group.adminPermissions,
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Update individual permissions for a specific administrator
  app.patch('/api/groups/:id/admins/:memberId/permissions', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const memberId = String(req.params.memberId || '').trim();

    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    normalizeGroupDefaults(group);
    const actorIsOwner = group.ownerId === me.id1;
    if (!actorIsOwner && !hasGroupPermission(group, me.id1, 'manageAdmins')) {
      res.status(403).json({ error: 'شما مجوز تنظیم دسترسی ادمین‌ها را ندارید.' });
      return;
    }
    if (!group.memberIds.includes(memberId) || memberId === group.ownerId) {
      res.status(400).json({ error: 'عضو انتخاب‌شده معتبر نیست.' });
      return;
    }
    if (!actorIsOwner && memberId === me.id1) {
      res.status(403).json({ error: 'ادمین نمی‌تواند مجوزهای خود را افزایش یا تغییر دهد.' });
      return;
    }
    const targetIsAdmin = (group.adminIds ?? []).includes(memberId);
    if (!actorIsOwner && targetIsAdmin && getAdminPermissions(group, memberId).manageAdmins) {
      res.status(403).json({ error: 'فقط مالک گروه می‌تواند مجوزهای این مدیر را تغییر دهد.' });
      return;
    }

    const rawPerms = req.body?.permissions ?? req.body;
    if (!rawPerms || typeof rawPerms !== 'object') {
      res.status(400).json({ error: 'مقادیر مجوزها معتبر نیست.' });
      return;
    }

    if (!targetIsAdmin) {
      group.adminIds!.push(memberId);
      delete group.memberRestrictions![memberId];
    }

    const actorPerms = getAdminPermissions(group, me.id1);
    const currentBase = group.adminPermissions![memberId] ?? createDefaultAdminPermissions(false);
    group.adminPermissions![memberId] = sanitizeAdminPermissionsInput(
      rawPerms,
      currentBase,
      actorPerms,
      actorIsOwner
    );

    const targetUser = store.users.find((u) => u.id1 === memberId);
    const targetName = targetUser ? `${targetUser.firstName} ${targetUser.lastName}`.trim() : memberId;
    recordGroupAudit(
      group,
      me,
      'admin_permissions_updated',
      `دسترسی‌های مدیر ${targetName} را به‌روزرسانی کرد`,
      memberId,
      targetName
    );
    saveStore(store);
    realtime.emitGroupPermissionsUpdated(group, memberId);

    res.json({
      permissions: group.adminPermissions![memberId],
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Update group-wide restrictions (owner or restrictMembers)
  app.patch('/api/groups/:id/restrictions', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    normalizeGroupDefaults(group);
    if (group.ownerId !== me.id1 && !hasGroupPermission(group, me.id1, 'restrictMembers')) {
      res.status(403).json({ error: 'شما مجوز تغییر محدودیت‌های گروه را ندارید.' });
      return;
    }

    const current: StoredGroupRestrictions =
      group.restrictions ?? createDefaultGroupRestrictions(group.kind);
    const body = req.body && typeof req.body === 'object' ? (req.body as Record<string, unknown>) : {};
    const next: StoredGroupRestrictions = {
      sendMessages: typeof body.sendMessages === 'boolean' ? body.sendMessages : current.sendMessages,
      sendMedia: typeof body.sendMedia === 'boolean' ? body.sendMedia : current.sendMedia,
      sendVoice: typeof body.sendVoice === 'boolean' ? body.sendVoice : current.sendVoice,
      sendFiles: typeof body.sendFiles === 'boolean' ? body.sendFiles : current.sendFiles,
      sendLinks: typeof body.sendLinks === 'boolean' ? body.sendLinks : current.sendLinks,
      addMembers: typeof body.addMembers === 'boolean' ? body.addMembers : current.addMembers,
      editInfo: typeof body.editInfo === 'boolean' ? body.editInfo : current.editInfo,
      pinMessages: typeof body.pinMessages === 'boolean' ? body.pinMessages : current.pinMessages,
    };

    group.restrictions = next;
    recordGroupAudit(group, me, 'group_restrictions_updated', 'تنظیمات محدودیت گروه را به‌روزرسانی کرد');
    saveStore(store);
    realtime.emitGroupRestrictionsUpdated(group);

    res.json({
      restrictions: group.restrictions,
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Restrict or unrestrict a specific group member (temporary or permanent)
  app.post('/api/groups/:id/members/:memberId/restrict', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const memberId = String(req.params.memberId || '').trim();

    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    normalizeGroupDefaults(group);
    if (!hasGroupPermission(group, me.id1, 'restrictMembers')) {
      res.status(403).json({ error: 'شما مجوز محدود کردن اعضا را ندارید.' });
      return;
    }
    if (!group.memberIds.includes(memberId)) {
      res.status(404).json({ error: 'این کاربر عضو گروه نیست.' });
      return;
    }
    if (memberId === group.ownerId) {
      res.status(400).json({ error: 'امکان محدود کردن مالک گروه وجود ندارد.' });
      return;
    }
    if ((group.adminIds ?? []).includes(memberId) && group.ownerId !== me.id1) {
      res.status(403).json({ error: 'برای محدود کردن ادمین، ابتدا دسترسی ادمین او را بردارید.' });
      return;
    }

    const body = req.body && typeof req.body === 'object' ? (req.body as Record<string, unknown>) : {};
    const targetUser = store.users.find((u) => u.id1 === memberId);
    const targetName = targetUser ? `${targetUser.firstName} ${targetUser.lastName}`.trim() : memberId;

    if (body.clear === true) {
      delete group.memberRestrictions![memberId];
      recordGroupAudit(
        group,
        me,
        'member_unrestricted',
        `محدودیت ${targetName} را برداشت`,
        memberId,
        targetName
      );
      saveStore(store);
      realtime.emitGroupMemberRestricted(group, memberId, null);
      res.json({
        restriction: null,
        contact: realtime.formatGroupContact(group, store, me.id1),
      });
      return;
    }

    const sendMessages = typeof body.sendMessages === 'boolean' ? body.sendMessages : false;
    const sendMedia = typeof body.sendMedia === 'boolean' ? body.sendMedia : sendMessages;
    const sendVoice = typeof body.sendVoice === 'boolean' ? body.sendVoice : sendMessages;
    const sendFiles = typeof body.sendFiles === 'boolean' ? body.sendFiles : sendMessages;
    const sendLinks = typeof body.sendLinks === 'boolean' ? body.sendLinks : sendMessages;

    if (sendMessages && sendMedia && sendVoice && sendFiles && sendLinks) {
      delete group.memberRestrictions![memberId];
      recordGroupAudit(
        group,
        me,
        'member_unrestricted',
        `محدودیت ${targetName} را برداشت`,
        memberId,
        targetName
      );
      saveStore(store);
      realtime.emitGroupMemberRestricted(group, memberId, null);
      res.json({
        restriction: null,
        contact: realtime.formatGroupContact(group, store, me.id1),
      });
      return;
    }

    const now = Date.now();
    const durationMinutes =
      typeof body.durationMinutes === 'number' && Number.isFinite(body.durationMinutes) && body.durationMinutes > 0
        ? Math.min(body.durationMinutes, 60 * 24 * 365)
        : null;
    const expiresAt = durationMinutes ? now + Math.round(durationMinutes * 60_000) : null;
    const reason = typeof body.reason === 'string' ? body.reason.trim().slice(0, 200) : undefined;

    const restriction: StoredMemberRestriction = {
      sendMessages,
      sendMedia,
      sendVoice,
      sendFiles,
      sendLinks,
      expiresAt,
      restrictedBy: me.id1,
      updatedAt: now,
      ...(reason ? { reason } : {}),
    };
    group.memberRestrictions![memberId] = restriction;

    recordGroupAudit(
      group,
      me,
      'member_restricted',
      durationMinutes ? `${targetName} را به مدت ${durationMinutes} دقیقه محدود کرد` : `${targetName} را محدود کرد`,
      memberId,
      targetName
    );
    saveStore(store);
    realtime.emitGroupMemberRestricted(group, memberId, restriction);

    res.json({
      restriction,
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Ban member from group (removes membership and blocks rejoin via invite link)
  app.post('/api/groups/:id/members/:memberId/ban', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const memberId = String(req.params.memberId || '').trim();
    const reason = typeof req.body?.reason === 'string' ? req.body.reason.trim().slice(0, 200) : undefined;

    if (!/^\d{8}$/.test(memberId)) {
      res.status(400).json({ error: 'شناسه ۸ رقمی معتبر نیست.' });
      return;
    }

    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    normalizeGroupDefaults(group);
    if (!hasGroupPermission(group, me.id1, 'restrictMembers')) {
      res.status(403).json({ error: 'شما مجوز مسدودسازی اعضا را ندارید.' });
      return;
    }
    if (memberId === group.ownerId || memberId === me.id1) {
      res.status(400).json({ error: 'امکان مسدود کردن این کاربر وجود ندارد.' });
      return;
    }
    const targetIsAdmin = (group.adminIds ?? []).includes(memberId);
    if (targetIsAdmin && group.ownerId !== me.id1) {
      const canManageAdmins = hasGroupPermission(group, me.id1, 'manageAdmins');
      if (!canManageAdmins || getAdminPermissions(group, memberId).manageAdmins) {
        res.status(403).json({ error: 'شما مجوز مسدود کردن این مدیر را ندارید.' });
        return;
      }
    }

    group.memberIds = group.memberIds.filter((id) => id !== memberId);
    group.adminIds = (group.adminIds ?? []).filter((id) => id !== memberId);
    delete group.adminPermissions![memberId];
    delete group.memberRestrictions![memberId];

    if (!group.bannedIds!.includes(memberId)) {
      group.bannedIds!.push(memberId);
    }
    group.bannedRecords![memberId] = {
      bannedBy: me.id1,
      bannedAt: Date.now(),
      ...(reason ? { reason } : {}),
    };

    const targetUser = store.users.find((u) => u.id1 === memberId);
    const targetName = targetUser ? `${targetUser.firstName} ${targetUser.lastName}`.trim() : memberId;
    recordGroupAudit(group, me, 'member_banned', `${targetName} را از گروه مسدود کرد`, memberId, targetName);
    saveStore(store);
    realtime.emitGroupMemberBanned(group, memberId, true);

    const actor = `${me.firstName} ${me.lastName}`.trim();
    realtime.createAndEmitSystemMessage(store, group, `${actor}، ${targetName} را مسدود و از گروه حذف کرد.`);

    res.json({
      bannedIds: group.bannedIds,
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Unban member (and optionally re-invite)
  app.delete('/api/groups/:id/members/:memberId/ban', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const memberId = String(req.params.memberId || '').trim();
    const reinvite = req.query.reinvite === 'true' || req.body?.reinvite === true;

    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    normalizeGroupDefaults(group);
    if (!hasGroupPermission(group, me.id1, 'restrictMembers')) {
      res.status(403).json({ error: 'شما مجوز رفع مسدودیت اعضا را ندارید.' });
      return;
    }

    group.bannedIds = (group.bannedIds ?? []).filter((id) => id !== memberId);
    delete group.bannedRecords![memberId];

    const targetUser = store.users.find((u) => u.id1 === memberId);
    const targetName = targetUser ? `${targetUser.firstName} ${targetUser.lastName}`.trim() : memberId;
    recordGroupAudit(group, me, 'member_unbanned', `مسدودیت ${targetName} را برداشت`, memberId, targetName);

    let reinvited = false;
    if (
      reinvite &&
      !group.memberIds.includes(memberId) &&
      (hasGroupPermission(group, me.id1, 'addMembers') || hasGroupPermission(group, me.id1, 'inviteUsers'))
    ) {
      group.memberIds.push(memberId);
      group.memberJoinedAt![memberId] = Date.now();
      reinvited = true;
      recordGroupAudit(group, me, 'member_reinvited', `${targetName} را دوباره دعوت کرد`, memberId, targetName);
    }

    saveStore(store);
    realtime.emitGroupMemberBanned(group, memberId, false);
    if (reinvited) {
      realtime.emitGroupMemberAdded(group, memberId);
    }

    res.json({
      bannedIds: group.bannedIds,
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Group audit log (owner or admin)
  app.get('/api/groups/:id/audit-logs', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    if (!isGroupAdmin(group, me.id1)) {
      res.status(403).json({ error: 'فقط مدیران می‌توانند گزارش تغییرات را مشاهده کنند.' });
      return;
    }
    normalizeGroupDefaults(group);
    res.json({ auditLogs: group.auditLogs ?? [] });
  });

  // Delete group permanently (owner only, preserves historical messages for retention)
  app.delete('/api/groups/:id', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    if (group.ownerId !== me.id1) {
      res.status(403).json({ error: 'فقط مالک گروه می‌تواند گروه را برای همیشه حذف کند.' });
      return;
    }

    normalizeGroupDefaults(group);
    group.deletedAt = Date.now();
    group.deletedBy = me.id1;
    for (const link of group.inviteLinks ?? []) {
      link.revoked = true;
    }
    delete store.pinnedByChat[group.id];
    group.pinnedMessageId = undefined;
    recordGroupAudit(group, me, 'group_deleted', `گروه «${group.name}» را برای همیشه حذف کرد`);
    saveStore(store);

    realtime.emitGroupDeleted(group);
    res.json({ ok: true, groupId: group.id, deletedAt: group.deletedAt });
  });

  // Create group invite link (manageInviteLinks permission)
  app.post('/api/groups/:id/invite', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const expiresInHours =
      typeof req.body?.expiresInHours === 'number' && req.body.expiresInHours > 0
        ? Math.min(req.body.expiresInHours, 24 * 365)
        : null;

    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    normalizeGroupDefaults(group);
    if (!hasGroupPermission(group, me.id1, 'manageInviteLinks')) {
      res.status(403).json({ error: 'شما مجوز ساخت لینک دعوت را ندارید.' });
      return;
    }

    if (!group.inviteLinks) group.inviteLinks = [];
    for (const existing of group.inviteLinks) {
      existing.revoked = true;
    }

    const now = Date.now();
    const expiresAt = expiresInHours ? now + expiresInHours * 3600 * 1000 : undefined;
    const code = crypto.randomBytes(12).toString('hex');
    group.inviteLinks.push({
      code,
      createdBy: me.id1,
      createdAt: now,
      ...(expiresAt ? { expiresAt } : {}),
      revoked: false,
    });
    recordGroupAudit(group, me, 'invite_created', 'لینک دعوت جدیدی ایجاد کرد');
    saveStore(store);
    realtime.emitGroupUpdated(group, false);

    res.status(201).json({
      code,
      expiresAt: expiresAt ?? null,
      contact: realtime.formatGroupContact(group, store, me.id1),
    });
  });

  // Revoke active invite links (manageInviteLinks permission)
  app.delete('/api/groups/:id/invite', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const store = loadStore();
    const group = store.groups.find((g) => g.id === groupId && !g.deletedAt);
    if (!group) {
      res.status(404).json({ error: 'گروه یا کانال یافت نشد.' });
      return;
    }
    normalizeGroupDefaults(group);
    if (!hasGroupPermission(group, me.id1, 'manageInviteLinks')) {
      res.status(403).json({ error: 'شما مجوز لغو لینک دعوت را ندارید.' });
      return;
    }
    for (const link of group.inviteLinks ?? []) {
      link.revoked = true;
    }
    recordGroupAudit(group, me, 'invite_revoked', 'لینک دعوت را لغو کرد');
    saveStore(store);
    realtime.emitGroupUpdated(group, false);
    res.json({ ok: true, contact: realtime.formatGroupContact(group, store, me.id1) });
  });

  // Create poll in group
  app.post('/api/groups/:id/polls', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const groupId = String(req.params.id || '');
    const question = typeof req.body?.question === 'string' ? req.body.question : '';
    const options = Array.isArray(req.body?.options) ? req.body.options : [];
    const multipleChoice = req.body?.multipleChoice === true;

    const store = loadStore();
    const result = realtime.createGroupPoll(store, me, groupId, question, options, multipleChoice);
    if ('error' in result) {
      const status = result.code === 'FORBIDDEN' ? 403 : result.code === 'NOT_FOUND' ? 404 : 400;
      res.status(status).json({ error: result.error });
      return;
    }
    res.status(201).json({
      message: realtime.formatMessageForRecipient(result.message, me.id1, store),
    });
  });

  // Close a poll (owner, managePolls admin, or creator)
  app.post('/api/messages/:id/poll/close', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const messageId = String(req.params.id || '');
    const store = loadStore();
    const result = realtime.closeGroupPoll(store, me, messageId);
    if ('error' in result) {
      const status = result.code === 'FORBIDDEN' ? 403 : result.code === 'NOT_FOUND' ? 404 : 400;
      res.status(status).json({ error: result.error });
      return;
    }
    res.json({ poll: result.poll });
  });

  // Vote on a poll
  app.post('/api/messages/:id/vote', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const messageId = String(req.params.id || '');
    const optionIds = Array.isArray(req.body?.optionIds)
      ? req.body.optionIds.filter((v: unknown): v is string => typeof v === 'string')
      : typeof req.body?.optionId === 'string'
      ? [req.body.optionId]
      : [];
    const store = loadStore();
    const result = realtime.voteOnPoll(store, me, messageId, optionIds);
    if ('error' in result) {
      const status = result.code === 'FORBIDDEN' ? 403 : result.code === 'NOT_FOUND' ? 404 : 400;
      res.status(status).json({ error: result.error });
      return;
    }
    res.json({ poll: result.poll });
  });

  // Paginated message history for a specific conversation
  app.get('/api/messages', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const contactId = typeof req.query.contactId === 'string' ? req.query.contactId.trim() : '';
    const before = Number(req.query.before) || Number.MAX_SAFE_INTEGER;
    const limit = Math.min(Math.max(Number(req.query.limit) || 40, 1), 100);
    if (!contactId) {
      res.status(400).json({ error: 'شناسه گفتگو الزامی است.' });
      return;
    }

    const store = loadStore();
    let chatId = '';
    if (contactId === 'ai-1') {
      chatId = `ai:${me.id1}`;
    } else {
      const group = store.groups.find((g) => g.id === contactId);
      if (group) {
        if (!group.memberIds.includes(me.id1)) {
          res.status(403).json({ error: 'شما عضو این گروه نیستید.' });
          return;
        }
        chatId = group.id;
      } else if (/^\d{8}$/.test(contactId)) {
        chatId = makeDirectChatId(me.id1, resolveCanonicalPeerId(store, contactId));
      } else {
        res.status(400).json({ error: 'شناسه گفتگو معتبر نیست.' });
        return;
      }
    }

    const matching = store.messages
      .filter(
        (m) =>
          m.chatId === chatId &&
          m.timestamp < before &&
          !(m.deletedFor ?? []).includes(me.id1)
      )
      .sort((a, b) => a.timestamp - b.timestamp);

    const hasMore = matching.length > limit;
    const page = hasMore ? matching.slice(matching.length - limit) : matching;
    res.json({
      messages: page.map((m) => realtime.formatMessageForRecipient(m, me.id1, store)),
      hasMore,
    });
  });

  // Server-backed search inside a conversation
  app.get('/api/messages/search', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const contactId = typeof req.query.contactId === 'string' ? req.query.contactId.trim() : '';
    const q = typeof req.query.q === 'string' ? req.query.q.trim().toLowerCase() : '';
    if (!contactId || !q) {
      res.json({ messages: [] });
      return;
    }

    const store = loadStore();
    let chatId = '';
    if (contactId === 'ai-1') {
      chatId = `ai:${me.id1}`;
    } else {
      const group = store.groups.find((g) => g.id === contactId);
      if (group) {
        if (!group.memberIds.includes(me.id1)) {
          res.status(403).json({ error: 'شما عضو این گروه نیستید.' });
          return;
        }
        chatId = group.id;
      } else if (/^\d{8}$/.test(contactId)) {
        chatId = makeDirectChatId(me.id1, resolveCanonicalPeerId(store, contactId));
      }
    }
    if (!chatId) {
      res.json({ messages: [] });
      return;
    }

    const matches = store.messages
      .filter(
        (m) =>
          m.chatId === chatId &&
          !(m.deletedFor ?? []).includes(me.id1) &&
          m.text.toLowerCase().includes(q)
      )
      .sort((a, b) => a.timestamp - b.timestamp)
      .slice(-50)
      .map((m) => realtime.formatMessageForRecipient(m, me.id1, store));

    res.json({ messages: matches });
  });

  // REST fallback for read receipts
  app.post('/api/messages/read', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    realtime.handleMessageRead(me, (req.body && typeof req.body === 'object' ? req.body : {}) as Record<string, unknown>);
    res.json({ ok: true });
  });

  // Send message (to AI, direct 8-digit user, group, or channel)
  app.post('/api/messages', requireAuth, async (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const contactId = typeof req.body?.contactId === 'string' ? req.body.contactId.trim() : '';
    let text = typeof req.body?.text === 'string' ? req.body.text.trim() : '';
    let attachment = sanitizeAttachment(req.body?.attachment);
    const store = loadStore();

    const forwarded = realtime.resolveForwardedMessage(store, me, req.body?.forwardedFromMessageId);
    if (forwarded) {
      if (!text) text = forwarded.text;
      if (!attachment) attachment = forwarded.attachment;
    }

    if (!contactId || (!text && !attachment) || text.length > 8000) {
      res.status(400).json({ error: 'پیام نامعتبر است.' });
      return;
    }

    const now = Date.now();

    if (contactId === 'ai-1') {
      const chatId = `ai:${me.id1}`;
      const replyTo = realtime.resolveReplyPreview(store, me, chatId, req.body?.replyToId);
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
      realtime.emitNewMessage(userMsg, me);

      const history: ChatMessage[] = store.messages
        .filter((m) => m.chatId === chatId && !(m.deletedFor ?? []).includes(me.id1))
        .slice(-30)
        .map((m) => ({
          role: m.senderId === me.id1 ? ('user' as const) : ('model' as const),
          parts: [{ text: m.text || `[فایل پیوست: ${m.attachment?.name || 'فایل'}]` }],
        }));

      try {
        const replyText = await callGeminiWithRetry(history);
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
        store.messages.push(aiMsg);
        saveStore(store);
        realtime.emitNewMessage(aiMsg, me);
        res.status(201).json({
          message: realtime.formatMessageForRecipient(userMsg, me.id1, store),
          aiReply: realtime.formatMessageForRecipient(aiMsg, me.id1, store),
        });
        return;
      } catch (error) {
        const errObj = error as { status?: number; message?: string };
        res.status(201).json({
          message: realtime.formatMessageForRecipient(userMsg, me.id1, store),
          aiError: errObj?.message || 'خطا در دریافت پاسخ هوش مصنوعی',
        });
        return;
      }
    }

    const group = store.groups.find((g) => g.id === contactId);
    if (group) {
      const check = checkGroupMessageAllowed(group, me.id1, text, attachment);
      if ('error' in check) {
        res.status(group.deletedAt ? 404 : 403).json({ error: check.error });
        return;
      }
      const replyTo = realtime.resolveReplyPreview(store, me, group.id, req.body?.replyToId);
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
      realtime.emitNewMessage(msg, me);
      res.status(201).json({ message: realtime.formatMessageForRecipient(msg, me.id1, store) });
      return;
    }

    // Direct 8-digit peer message
    if (!/^\d{8}$/.test(contactId)) {
      res.status(400).json({ error: 'شناسه مخاطب معتبر نیست.' });
      return;
    }
    const peer = store.users.find((u) => u.id1 === contactId || u.id2 === contactId);
    const canonicalRecipient = peer ? peer.id1 : contactId;
    const peerBlocked = (store.contactsByUser[canonicalRecipient] || []).some(
      (c) => c.id1 === me.id1 && c.blocked
    );
    if (peerBlocked) {
      res.status(403).json({ error: 'ارسال پیام به این مخاطب امکان‌پذیر نیست.' });
      return;
    }

    const dmChatId = makeDirectChatId(me.id1, canonicalRecipient);
    const replyTo = realtime.resolveReplyPreview(store, me, dmChatId, req.body?.replyToId);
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
    realtime.emitNewMessage(msg, me);
    res.status(201).json({ message: realtime.formatMessageForRecipient(msg, me.id1, store) });
  });

  // Update message text (sender only)
  app.patch('/api/messages/:id', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const msgId = String(req.params.id || '');
    const text = typeof req.body?.text === 'string' ? req.body.text.trim() : '';
    if (!text || text.length > 8000) {
      res.status(400).json({ error: 'متن پیام نامعتبر است.' });
      return;
    }
    const store = loadStore();
    const msg = store.messages.find((m) => m.id === msgId);
    if (!msg) {
      res.status(404).json({ error: 'پیام یافت نشد.' });
      return;
    }
    if (msg.senderId !== me.id1) {
      res.status(403).json({ error: 'فقط فرستنده می‌تواند پیام را ویرایش کند.' });
      return;
    }
    const editGroup = store.groups.find((g) => g.id === msg.chatId);
    if (editGroup?.deletedAt) {
      res.status(403).json({ error: 'این گروه حذف شده است.' });
      return;
    }
    msg.text = text;
    msg.editedAt = Date.now();
    saveStore(store);
    realtime.emitMessageUpdated(msg);
    res.json({ message: realtime.formatMessageForRecipient(msg, me.id1, store) });
  });

  // React to message with emoji
  app.post('/api/messages/:id/react', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const msgId = String(req.params.id || '');
    const emoji = typeof req.body?.emoji === 'string' ? req.body.emoji.trim() : '';
    if (!emoji || emoji.length > 16) {
      res.status(400).json({ error: 'واکنش معتبر نیست.' });
      return;
    }
    const store = loadStore();
    const msg = store.messages.find((m) => m.id === msgId);
    if (!msg) {
      res.status(404).json({ error: 'پیام یافت نشد.' });
      return;
    }
    const isAiOwner = msg.chatId === `ai:${me.id1}`;
    const isDmParticipant =
      msg.chatId.startsWith('dm:') && (msg.senderId === me.id1 || msg.recipientId === me.id1);
    const reactGroup = store.groups.find((g) => g.id === msg.chatId);
    const isGroupMember = Boolean(reactGroup && reactGroup.memberIds.includes(me.id1));
    if (!isAiOwner && !isDmParticipant && !isGroupMember) {
      res.status(403).json({ error: 'شما مجاز به دسترسی به این پیام نیستید.' });
      return;
    }
    if (reactGroup?.deletedAt) {
      res.status(403).json({ error: 'این گروه حذف شده است.' });
      return;
    }
    realtime.toggleMessageReaction(store, msg, me.id1, emoji);
    res.json({ reactions: msg.reactions ?? {} });
  });

  // Pin or unpin message in DM or group
  app.post('/api/chats/:contactId/pin', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const contactId = String(req.params.contactId || '').trim();
    const messageId =
      typeof req.body?.messageId === 'string' && req.body.messageId.trim()
        ? req.body.messageId.trim()
        : null;
    const store = loadStore();
    const result = realtime.setPinnedMessage(store, me, contactId, messageId);
    if ('error' in result) {
      const status = result.code === 'FORBIDDEN' ? 403 : result.code === 'NOT_FOUND' ? 404 : 400;
      res.status(status).json({ error: result.error });
      return;
    }
    res.json({ pinnedMessageId: result.pinnedMessageId });
  });

  // Mute or unmute chat/group notifications
  app.post('/api/chats/:contactId/mute', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const rawContactId = String(req.params.contactId || '').trim();
    const muted = req.body?.muted === true;
    const store = loadStore();

    let canonicalTarget = rawContactId;
    if (rawContactId === 'ai-1') {
      canonicalTarget = 'ai-1';
    } else if (/^\d{8}$/.test(rawContactId)) {
      if (
        rawContactId === '11111111' ||
        rawContactId === '00000000' ||
        rawContactId === me.id1 ||
        rawContactId === me.id2
      ) {
        res.status(400).json({ error: 'شناسه گفتگو معتبر نیست.' });
        return;
      }
      canonicalTarget = resolveCanonicalPeerId(store, rawContactId);
    } else {
      const group = store.groups.find((g) => g.id === rawContactId && !g.deletedAt);
      if (!group) {
        res.status(404).json({ error: 'گفتگو یافت نشد.' });
        return;
      }
      if (!group.memberIds.includes(me.id1)) {
        res.status(403).json({ error: 'شما عضو این گروه نیستید.' });
        return;
      }
    }

    const current = new Set(store.mutedChatsByUser[me.id1] ?? []);
    if (muted) {
      current.add(canonicalTarget);
    } else {
      current.delete(canonicalTarget);
    }
    store.mutedChatsByUser[me.id1] = Array.from(current);
    saveStore(store);
    realtime.emitChatMuted(me.id1, canonicalTarget, muted);
    res.json({ muted, mutedChatIds: store.mutedChatsByUser[me.id1] });
  });

  // Star / unstar message (participant check enforced)
  app.patch('/api/messages/:id/star', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const msgId = String(req.params.id || '');
    const store = loadStore();
    const msg = store.messages.find((m) => m.id === msgId);
    if (!msg) {
      res.status(404).json({ error: 'پیام یافت نشد.' });
      return;
    }
    const isAiOwner = msg.chatId === `ai:${me.id1}`;
    const isDmParticipant =
      msg.chatId.startsWith('dm:') && (msg.senderId === me.id1 || msg.recipientId === me.id1);
    const isGroupMember = store.groups.some(
      (g) => g.id === msg.chatId && g.memberIds.includes(me.id1)
    );
    if (!isAiOwner && !isDmParticipant && !isGroupMember) {
      res.status(403).json({ error: 'شما مجاز به دسترسی به این پیام نیستید.' });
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
    realtime.emitMessageStarred(me.id1, msg, starred);
    res.json({ starred });
  });

  // Delete message (for me or for everyone with permission check)
  app.delete('/api/messages/:id', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const msgId = String(req.params.id || '');
    const scope = req.query.scope === 'me' || req.body?.scope === 'me' ? 'me' : 'everyone';
    const store = loadStore();
    const idx = store.messages.findIndex((m) => m.id === msgId);
    if (idx < 0) {
      res.status(404).json({ error: 'پیام یافت نشد.' });
      return;
    }
    const msg = store.messages[idx];
    const isAiOwner = msg.chatId === `ai:${me.id1}`;
    const isDmParticipant =
      msg.chatId.startsWith('dm:') && (msg.senderId === me.id1 || msg.recipientId === me.id1);
    const group = store.groups.find((g) => g.id === msg.chatId);
    const isGroupMember = Boolean(group && group.memberIds.includes(me.id1));
    if (!isAiOwner && !isDmParticipant && !isGroupMember) {
      res.status(403).json({ error: 'شما مجاز به دسترسی به این پیام نیستید.' });
      return;
    }

    if (scope === 'me') {
      if (!msg.deletedFor) msg.deletedFor = [];
      if (!msg.deletedFor.includes(me.id1)) {
        msg.deletedFor.push(me.id1);
        saveStore(store);
      }
      realtime.emitMessageDeletedForUser(me.id1, msg);
      res.json({ ok: true, scope: 'me' });
      return;
    }

    if (group?.deletedAt) {
      res.status(403).json({ error: 'این گروه حذف شده است.' });
      return;
    }
    const isSender = msg.senderId === me.id1;
    const canAdminDelete =
      group &&
      hasGroupPermission(group, me.id1, 'deleteMessages') &&
      (group.ownerId === me.id1 || msg.senderId !== group.ownerId);
    const canDeleteEveryone = isSender || Boolean(canAdminDelete);
    if (!canDeleteEveryone) {
      res.status(403).json({ error: 'شما مجوز حذف پیام دیگران را در این گروه ندارید.' });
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
    realtime.emitMessageDeleted(removed);
    if (wasPinned) {
      realtime.emitChatPinned(removed.chatId, null, store);
    }
    res.json({ ok: true, scope: 'everyone' });
  });

  // Statuses
  app.post('/api/statuses', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const text = typeof req.body?.text === 'string' ? req.body.text.trim().slice(0, 500) : undefined;
    const rawBg = typeof req.body?.bgColor === 'string' ? req.body.bgColor.trim() : '';
    const bgColor = /^#[0-9a-fA-F]{6}$/.test(rawBg) ? rawBg : '#075E54';

    let imageUrl: string | undefined;
    if (typeof req.body?.imageUrl === 'string' && req.body.imageUrl.trim()) {
      const rawImg = req.body.imageUrl.trim();
      if (rawImg.startsWith('data:')) {
        const saved = saveDataUrlAsMedia(rawImg, { requireImage: true });
        if ('error' in saved) {
          res.status(400).json({ error: saved.error });
          return;
        }
        imageUrl = saved.url;
      } else if (isSafeMediaOrHttpsUrl(rawImg)) {
        imageUrl = rawImg;
      } else {
        res.status(400).json({ error: 'آدرس تصویر وضعیت معتبر نیست.' });
        return;
      }
    }

    if (!text && !imageUrl) {
      res.status(400).json({ error: 'متن یا تصویر وضعیت الزامی است.' });
      return;
    }

    const store = loadStore();
    const statusItem = {
      id: `status-${Date.now()}`,
      userId: me.id1,
      userName: `${me.firstName} ${me.lastName}`,
      userAvatar: me.avatar,
      text: text || undefined,
      imageUrl,
      bgColor,
      timestamp: Date.now(),
    };
    store.statuses.unshift(statusItem);
    saveStore(store);
    res.status(201).json({ status: statusItem });
  });

  app.delete('/api/statuses/:id', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const statusId = String(req.params.id || '');
    const store = loadStore();
    const idx = store.statuses.findIndex((s) => s.id === statusId);
    if (idx < 0) {
      res.status(404).json({ error: 'وضعیت یافت نشد.' });
      return;
    }
    if (store.statuses[idx].userId !== me.id1) {
      res.status(403).json({ error: 'امکان حذف این وضعیت وجود ندارد.' });
      return;
    }
    store.statuses.splice(idx, 1);
    saveStore(store);
    res.json({ ok: true });
  });

  // Calls log
  app.post('/api/calls', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const contactId = typeof req.body?.contactId === 'string' ? req.body.contactId.trim().slice(0, 80) : '';
    const contactName = typeof req.body?.contactName === 'string' ? req.body.contactName.trim().slice(0, 120) : '';
    const rawAvatar = typeof req.body?.contactAvatar === 'string' ? req.body.contactAvatar.trim() : '';
    const contactAvatar = isSafeMediaOrHttpsUrl(rawAvatar) ? rawAvatar : '';
    const type = req.body?.type === 'video' ? 'video' : 'voice';
    const rawDuration =
      typeof req.body?.durationSeconds === 'number' && Number.isFinite(req.body.durationSeconds)
        ? Math.floor(req.body.durationSeconds)
        : 0;
    const durationSeconds = Math.min(Math.max(rawDuration, 0), 86400);

    if (!contactId || !contactName) {
      res.status(400).json({ error: 'اطلاعات تماس ناقص است.' });
      return;
    }

    const store = loadStore();
    const callRecord = {
      id: `call-${Date.now()}`,
      callerId: me.id1,
      contactId,
      contactName,
      contactAvatar,
      type: type as 'voice' | 'video',
      direction: 'outgoing' as const,
      timestamp: Date.now(),
      durationSeconds,
    };
    store.calls.unshift(callRecord);
    saveStore(store);
    res.status(201).json({ call: callRecord });
  });

  app.delete('/api/calls', requireAuth, (req: AuthenticatedRequest, res: Response) => {
    const me = req.authUser!;
    const store = loadStore();
    store.calls = store.calls.filter((c) => c.callerId !== me.id1);
    saveStore(store);
    res.json({ ok: true });
  });

  const isProduction = process.env.NODE_ENV === 'production';
  if (!isProduction) {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(__dirname, 'dist');
    app.use(express.static(distDir));
    app.use((req: Request, res: Response, next: NextFunction) => {
      if (req.method === 'GET' && !req.path.startsWith('/api/')) {
        res.sendFile(path.join(distDir, 'index.html'));
        return;
      }
      next();
    });
  }

  httpServer.listen(port, '0.0.0.0', () => {
    console.log(`Server running on http://0.0.0.0:${port}`);
  });
}

startServer().catch((err) => {
  console.error('Failed to start server:', err);
  process.exit(1);
});
