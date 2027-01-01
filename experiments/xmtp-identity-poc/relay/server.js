import http from "node:http";
import {
  createHash,
  randomBytes,
  randomUUID,
  timingSafeEqual,
} from "node:crypto";

const MAX_BODY_BYTES = 16 * 1024;
const PAIRING_TTL_MS = 120_000;
const MAX_PENDING_SESSIONS = 128;
const CREATE_LIMIT_PER_MINUTE = 12;

function sha256(value) {
  return createHash("sha256").update(value).digest();
}

function safeEqualToken(presented, storedHash) {
  if (typeof presented !== "string" || presented.length < 32 || presented.length > 128) {
    return false;
  }
  const candidate = sha256(presented);
  return candidate.length === storedHash.length && timingSafeEqual(candidate, storedHash);
}

function bearer(req) {
  const match = /^Bearer ([A-Za-z0-9_-]{32,128})$/.exec(req.headers.authorization ?? "");
  return match?.[1] ?? null;
}

function send(res, status, value) {
  const body = JSON.stringify(value);
  res.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "content-length": Buffer.byteLength(body),
    "cache-control": "no-store, max-age=0",
    "pragma": "no-cache",
    "x-content-type-options": "nosniff",
    "referrer-policy": "no-referrer",
  });
  res.end(body);
}

async function readJson(req) {
  let total = 0;
  const chunks = [];
  for await (const chunk of req) {
    total += chunk.length;
    if (total > MAX_BODY_BYTES) {
      const error = new Error("Request body too large");
      error.status = 413;
      throw error;
    }
    chunks.push(chunk);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8"));
  } catch {
    const error = new Error("Invalid JSON");
    error.status = 400;
    throw error;
  }
}

function isText(value, min, max) {
  return typeof value === "string" && value.length >= min && value.length <= max &&
    !/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/.test(value);
}

function digestChallenge(challenge) {
  // Fixed property order makes the digest deterministic across devices.
  return sha256(JSON.stringify([
    challenge.backendId,
    challenge.inboxId,
    challenge.newIdentity.toLowerCase(),
    challenge.signatureText,
    challenge.existingMemberSignatureHex.toLowerCase(),
  ])).toString("hex");
}

export function createRelayServer({ now = () => Date.now() } = {}) {
  const sessions = new Map();
  const createAttempts = new Map();

  function cleanup() {
    const current = now();
    for (const [id, session] of sessions) {
      if (session.expiresAt <= current || session.consumed || session.cancelled) {
        sessions.delete(id);
      }
    }
    for (const [ip, timestamps] of createAttempts) {
      const recent = timestamps.filter((time) => current - time < 60_000);
      if (recent.length) createAttempts.set(ip, recent);
      else createAttempts.delete(ip);
    }
  }

  function allowedToCreate(ip) {
    const current = now();
    const recent = (createAttempts.get(ip) ?? []).filter((time) => current - time < 60_000);
    if (recent.length >= CREATE_LIMIT_PER_MINUTE) return false;
    recent.push(current);
    createAttempts.set(ip, recent);
    return true;
  }

  const server = http.createServer(async (req, res) => {
    try {
      const url = new URL(req.url ?? "/", "http://relay.local");
      cleanup();

      if (req.method === "GET" && url.pathname === "/healthz") {
        return send(res, 200, { ok: true, service: "xmtp-pairing-relay-poc" });
      }

      if (req.method === "POST" && url.pathname === "/v1/pairings") {
        if (!allowedToCreate(req.socket.remoteAddress ?? "unknown")) {
          return send(res, 429, { error: "rate_limited" });
        }
        if (sessions.size >= MAX_PENDING_SESSIONS) {
          return send(res, 503, { error: "relay_busy" });
        }
        const body = await readJson(req);
        const challenge = {
          backendId: body.backendId,
          inboxId: body.inboxId,
          newIdentity: body.newIdentity,
          signatureText: body.signatureText,
          existingMemberSignatureHex: body.existingMemberSignatureHex,
        };

        if (
          !isText(challenge.backendId, 3, 128) ||
          !isText(challenge.inboxId, 8, 256) ||
          !isText(challenge.newIdentity, 42, 42) ||
          !/^0x[0-9a-fA-F]{40}$/.test(challenge.newIdentity) ||
          typeof challenge.signatureText !== "string" ||
          challenge.signatureText.length < 1 ||
          challenge.signatureText.length > 12_000 ||
          challenge.signatureText.includes("\\0") ||
          typeof challenge.existingMemberSignatureHex !== "string" ||
          !/^[0-9a-fA-F]{130}$/.test(challenge.existingMemberSignatureHex)
        ) {
          return send(res, 400, { error: "invalid_challenge" });
        }

        const id = randomUUID();
        const ownerToken = randomBytes(32).toString("base64url");
        const joinToken = randomBytes(32).toString("base64url");
        const requestDigest = digestChallenge(challenge);
        const expiresAt = now() + PAIRING_TTL_MS;

        sessions.set(id, {
          challenge,
          requestDigest,
          ownerTokenHash: sha256(ownerToken),
          joinTokenHash: sha256(joinToken),
          expiresAt,
          newMemberSignatureHex: null,
          signerIdentity: null,
          consumed: false,
          cancelled: false,
        });

        return send(res, 201, {
          pairingId: id,
          ownerToken,
          qr: {
            version: 1,
            relay: process.env.PUBLIC_RELAY_URL ?? "",
            pairingId: id,
            joinToken,
            requestDigest,
            expiresAt,
            backendId: challenge.backendId,
            inboxId: challenge.inboxId,
            newIdentity: challenge.newIdentity,
          },
          requestDigest,
          expiresAt,
        });
      }

      const match = /^\/v1\/pairings\/([0-9a-f-]{36})(?:\/(signature|result|consume))?$/.exec(url.pathname);
      if (!match) return send(res, 404, { error: "not_found" });

      const [, id, action] = match;
      const session = sessions.get(id);
      if (!session || session.expiresAt <= now() || session.consumed || session.cancelled) {
        sessions.delete(id);
        return send(res, 410, { error: "pairing_expired_or_consumed" });
      }

      const token = bearer(req);
      const isOwner = safeEqualToken(token, session.ownerTokenHash);
      const isJoiner = safeEqualToken(token, session.joinTokenHash);

      if (req.method === "GET" && !action) {
        if (!isJoiner) return send(res, 403, { error: "invalid_join_token" });
        return send(res, 200, {
          pairingId: id,
          challenge: session.challenge,
          requestDigest: session.requestDigest,
          expiresAt: session.expiresAt,
        });
      }

      if (req.method === "POST" && action === "signature") {
        if (!isJoiner) return send(res, 403, { error: "invalid_join_token" });
        if (session.newMemberSignatureHex) return send(res, 409, { error: "signature_already_submitted" });
        const body = await readJson(req);
        if (
          body.requestDigest !== session.requestDigest ||
          typeof body.signerIdentity !== "string" ||
          body.signerIdentity.toLowerCase() !== session.challenge.newIdentity.toLowerCase() ||
          typeof body.signatureHex !== "string" ||
          !/^[0-9a-fA-F]{130}$/.test(body.signatureHex)
        ) {
          return send(res, 400, { error: "signature_payload_mismatch" });
        }
        session.newMemberSignatureHex = body.signatureHex.toLowerCase();
        session.signerIdentity = body.signerIdentity.toLowerCase();
        return send(res, 202, { accepted: true, requestDigest: session.requestDigest });
      }

      if (req.method === "GET" && action === "result") {
        if (!isOwner) return send(res, 403, { error: "invalid_owner_token" });
        if (!session.newMemberSignatureHex) return send(res, 202, { state: "waiting_for_second_device" });
        return send(res, 200, {
          state: "signature_ready",
          pairingId: id,
          requestDigest: session.requestDigest,
          signerIdentity: session.signerIdentity,
          newMemberSignatureHex: session.newMemberSignatureHex,
          expiresAt: session.expiresAt,
        });
      }

      if (req.method === "POST" && action === "consume") {
        if (!isOwner) return send(res, 403, { error: "invalid_owner_token" });
        const body = await readJson(req);
        if (!session.newMemberSignatureHex || body.requestDigest !== session.requestDigest) {
          return send(res, 409, { error: "pairing_not_ready_or_digest_mismatch" });
        }
        const result = {
          requestDigest: session.requestDigest,
          signerIdentity: session.signerIdentity,
          newMemberSignatureHex: session.newMemberSignatureHex,
        };
        sessions.delete(id);
        return send(res, 200, { consumed: true, ...result });
      }

      if (req.method === "DELETE" && !action) {
        if (!isOwner) return send(res, 403, { error: "invalid_owner_token" });
        sessions.delete(id);
        return send(res, 200, { cancelled: true });
      }

      return send(res, 405, { error: "method_not_allowed" });
    } catch (error) {
      return send(res, Number.isInteger(error.status) ? error.status : 500, {
        error: Number.isInteger(error.status) ? "bad_request" : "internal_error",
      });
    }
  });

  const sweeper = setInterval(cleanup, 15_000);
  sweeper.unref();
  server.on("close", () => clearInterval(sweeper));
  return server;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const port = Number(process.env.PORT ?? 3000);
  const server = createRelayServer();
  server.listen(port, "0.0.0.0", () => {
    // Deliberately do not log request bodies, tokens, signatures, or pairing metadata.
    process.stdout.write(`XMTP pairing relay PoC listening on port ${port}\n`);
  });
}
