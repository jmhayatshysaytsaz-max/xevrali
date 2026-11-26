import crypto from 'crypto';
import fs from 'fs';
import path from 'path';
import { fileURLToPath } from 'url';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
export const DATA_DIR = path.resolve(__dirname, '..', 'data');
export const UPLOADS_DIR = path.resolve(DATA_DIR, 'uploads');

const MAX_AVATAR_BYTES = 5 * 1024 * 1024;
const MAX_MEDIA_BYTES = 10 * 1024 * 1024;

export function ensureUploadsDir() {
  if (!fs.existsSync(UPLOADS_DIR)) {
    fs.mkdirSync(UPLOADS_DIR, { recursive: true });
  }
}

export function detectImageMimeFromMagicBytes(buf: Buffer): { mime: string; ext: string } | null {
  if (buf.length < 12) return null;
  // JPEG: FF D8 FF
  if (buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) {
    return { mime: 'image/jpeg', ext: 'jpg' };
  }
  // PNG: 89 50 4E 47 0D 0A 1A 0A
  if (
    buf[0] === 0x89 &&
    buf[1] === 0x50 &&
    buf[2] === 0x4e &&
    buf[3] === 0x47 &&
    buf[4] === 0x0d &&
    buf[5] === 0x0a &&
    buf[6] === 0x1a &&
    buf[7] === 0x0a
  ) {
    return { mime: 'image/png', ext: 'png' };
  }
  // GIF: GIF87a / GIF89a
  if (buf[0] === 0x47 && buf[1] === 0x49 && buf[2] === 0x46 && buf[3] === 0x38) {
    return { mime: 'image/gif', ext: 'gif' };
  }
  // WebP: RIFF....WEBP
  if (
    buf[0] === 0x52 &&
    buf[1] === 0x49 &&
    buf[2] === 0x46 &&
    buf[3] === 0x46 &&
    buf[8] === 0x57 &&
    buf[9] === 0x45 &&
    buf[10] === 0x42 &&
    buf[11] === 0x50
  ) {
    return { mime: 'image/webp', ext: 'webp' };
  }
  return null;
}

const ALLOWED_NON_IMAGE_EXT: Record<string, string> = {
  'video/mp4': 'mp4',
  'video/webm': 'webm',
  'video/quicktime': 'mov',
  'audio/mp4': 'm4a',
  'audio/x-m4a': 'm4a',
  'audio/aac': 'aac',
  'audio/mpeg': 'mp3',
  'audio/ogg': 'ogg',
  'audio/webm': 'weba',
  'application/pdf': 'pdf',
  'text/plain': 'txt',
  'application/zip': 'zip',
  'application/octet-stream': 'bin',
};

export function saveUploadedMedia(options: {
  buffer: Buffer;
  declaredMime?: string;
  originalName?: string;
  requireImage?: boolean;
  isAvatar?: boolean;
}): { ok: true; url: string; mimeType: string; size: number; filename: string } | { ok: false; error: string } {
  const { buffer, declaredMime = '', requireImage = false, isAvatar = false } = options;
  if (!Buffer.isBuffer(buffer) || buffer.length === 0) {
    return { ok: false, error: 'فایل ارسال شده خالی است.' };
  }

  const maxSize = isAvatar ? MAX_AVATAR_BYTES : MAX_MEDIA_BYTES;
  if (buffer.length > maxSize) {
    return {
      ok: false,
      error: isAvatar
        ? 'حجم تصویر آواتار نباید بیشتر از ۵ مگابایت باشد.'
        : 'حجم فایل نباید بیشتر از ۱۰ مگابایت باشد.',
    };
  }

  const detectedImg = detectImageMimeFromMagicBytes(buffer);
  if (requireImage || isAvatar) {
    if (!detectedImg) {
      return { ok: false, error: 'فرمت تصویر معتبر نیست (فقط JPEG، PNG، WebP یا GIF مجاز است).' };
    }
  }

  let mimeType = detectedImg?.mime ?? declaredMime.split(';')[0].trim().toLowerCase();
  let ext = detectedImg?.ext ?? ALLOWED_NON_IMAGE_EXT[mimeType];
  if (!ext) {
    // Allow generic non-executable document fallback only when not image-only
    if (requireImage || isAvatar) {
      return { ok: false, error: 'فرمت تصویر پشتیبانی نمی‌شود.' };
    }
    mimeType = 'application/octet-stream';
    ext = 'bin';
  }

  ensureUploadsDir();
  const filename = `${Date.now()}-${crypto.randomBytes(8).toString('hex')}.${ext}`;
  const targetPath = path.resolve(UPLOADS_DIR, filename);
  if (!targetPath.startsWith(UPLOADS_DIR + path.sep)) {
    return { ok: false, error: 'مسیر ذخیره‌سازی نامعتبر است.' };
  }

  fs.writeFileSync(targetPath, buffer);
  return {
    ok: true,
    url: `/api/media/${filename}`,
    mimeType,
    size: buffer.length,
    filename,
  };
}

export function saveDataUrlAsMedia(
  dataUrl: string,
  options: { requireImage?: boolean; isAvatar?: boolean; originalName?: string } = {}
): { ok: true; url: string; mimeType: string; size: number } | { ok: false; error: string } {
  if (typeof dataUrl !== 'string' || !dataUrl.startsWith('data:')) {
    return { ok: false, error: 'داده تصویر نامعتبر است.' };
  }
  const commaIdx = dataUrl.indexOf(',');
  if (commaIdx < 6 || commaIdx === dataUrl.length - 1) {
    return { ok: false, error: 'ساختار Base64 نامعتبر است.' };
  }
  const header = dataUrl.slice(5, commaIdx);
  if (!header.includes(';base64')) {
    return { ok: false, error: 'فقط داده‌های Base64 پشتیبانی می‌شوند.' };
  }
  const declaredMime = header.split(';')[0].trim().toLowerCase();
  const b64 = dataUrl.slice(commaIdx + 1).replace(/\s+/g, '');
  let buffer: Buffer;
  try {
    buffer = Buffer.from(b64, 'base64');
  } catch {
    return { ok: false, error: 'خطا در رمزگشایی تصویر.' };
  }
  if (buffer.length === 0) {
    return { ok: false, error: 'تصویر خالی است.' };
  }
  return saveUploadedMedia({
    buffer,
    declaredMime,
    originalName: options.originalName,
    requireImage: options.requireImage,
    isAvatar: options.isAvatar,
  });
}

export function resolveSafeUploadedFile(rawFilename: string): { filePath: string; mimeType: string } | null {
  const base = path.basename(rawFilename);
  if (!/^[a-zA-Z0-9._-]+$/.test(base)) {
    return null;
  }
  ensureUploadsDir();
  const resolved = path.resolve(UPLOADS_DIR, base);
  if (!resolved.startsWith(UPLOADS_DIR + path.sep) || !fs.existsSync(resolved)) {
    return null;
  }
  const ext = path.extname(base).slice(1).toLowerCase();
  const mimeMap: Record<string, string> = {
    jpg: 'image/jpeg',
    jpeg: 'image/jpeg',
    png: 'image/png',
    webp: 'image/webp',
    gif: 'image/gif',
    mp4: 'video/mp4',
    webm: 'video/webm',
    mov: 'video/quicktime',
    m4a: 'audio/mp4',
    aac: 'audio/aac',
    mp3: 'audio/mpeg',
    ogg: 'audio/ogg',
    weba: 'audio/webm',
    pdf: 'application/pdf',
    txt: 'text/plain; charset=utf-8',
    zip: 'application/zip',
    bin: 'application/octet-stream',
  };
  return {
    filePath: resolved,
    mimeType: mimeMap[ext] ?? 'application/octet-stream',
  };
}
