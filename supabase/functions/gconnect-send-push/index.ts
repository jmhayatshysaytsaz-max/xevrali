import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-client-info",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function b64url(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

function encodeText(value: string): string {
  return b64url(new TextEncoder().encode(value));
}

async function googleAccessToken(serviceAccount: Record<string, string>): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const header = encodeText(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = encodeText(JSON.stringify({
    iss: serviceAccount.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  }));
  const unsigned = header + "." + claims;
  const pem = serviceAccount.private_key.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, "");
  const der = Uint8Array.from(atob(pem), c => c.charCodeAt(0));
  const key = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const signature = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(unsigned)));
  const assertion = unsigned + "." + b64url(signature);
  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  const json = await response.json();
  if (!response.ok || !json.access_token) throw new Error("Google OAuth token request failed");
  return json.access_token as string;
}

type Member = { user_id: string; muted_until: string | null; banned_at: string | null };
type Profile = { id: string; display_name: string | null };
type Setting = {
  user_id: string;
  notifications_enabled: boolean | null;
  show_message_preview: boolean | null;
  lock_screen_notifications: boolean | null;
};

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return Response.json({ error: "Method not allowed" }, { status: 405, headers: cors });

  const jwt = (req.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "");
  if (!jwt) return Response.json({ error: "Authentication required" }, { status: 401, headers: cors });

  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  const serviceRaw = Deno.env.get("FCM_SERVICE_ACCOUNT_JSON") ?? "";
  if (!supabaseUrl || !serviceKey) return Response.json({ error: "Supabase server configuration missing" }, { status: 500, headers: cors });
  if (!serviceRaw) return Response.json({ error: "FCM is not configured: add FCM_SERVICE_ACCOUNT_JSON secret" }, { status: 503, headers: cors });

  const api = async (path: string, method = "GET", body?: unknown) => {
    const response = await fetch(supabaseUrl + "/rest/v1/" + path, {
      method,
      headers: {
        apikey: serviceKey,
        authorization: "Bearer " + serviceKey,
        "content-type": "application/json",
        prefer: "return=minimal",
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
    if (!response.ok) throw new Error("GConnect data request failed (" + response.status + ")");
    return response.status === 204 ? [] : await response.json();
  };

  try {
    const userResponse = await fetch(supabaseUrl + "/auth/v1/user", {
      headers: { apikey: serviceKey, authorization: "Bearer " + jwt },
    });
    if (!userResponse.ok) return Response.json({ error: "Invalid session" }, { status: 401, headers: cors });
    const caller = await userResponse.json();
    const input = await req.json();
    const isCall = typeof input.call_id === "string" && input.call_id.length > 0;
    const isMessage = typeof input.message_id === "string" && input.message_id.length > 0;
    if (isCall === isMessage) return Response.json({ error: "Provide exactly one message_id or call_id" }, { status: 400, headers: cors });

    let conversationId = "";
    let recipientIds: string[] = [];
    let message: any = null;
    let callType = "";

    if (isCall) {
      const calls = await api("gconnect_calls?select=id,conversation_id,caller_id,callee_id,call_type,status&id=eq." + encodeURIComponent(input.call_id));
      const call = calls[0];
      if (!call || call.caller_id !== caller.id || call.status !== "ringing" || !call.callee_id) {
        return Response.json({ error: "Call not found or caller mismatch" }, { status: 404, headers: cors });
      }
      conversationId = call.conversation_id;
      callType = call.call_type;

      // Re-check both participants at delivery time. A call may have been
      // created before a member was banned or either user blocked the other.
      const callPair = "(" + [call.caller_id, call.callee_id].join(",") + ")";
      const activeCallMembers: Member[] = await api(
        "gconnect_conversation_members?select=user_id,banned_at&conversation_id=eq." +
        encodeURIComponent(conversationId) + "&user_id=in." + encodeURIComponent(callPair) + "&banned_at=is.null"
      );
      if (!activeCallMembers.some(m => m.user_id === caller.id) ||
          !activeCallMembers.some(m => m.user_id === call.callee_id)) {
        return Response.json({ error: "Call participants are no longer active members" }, { status: 403, headers: cors });
      }
      const callBlocks = await api(
        "gconnect_blocked_users?select=owner_id,blocked_id&or=" +
        encodeURIComponent(
          "(and(owner_id.eq." + caller.id + ",blocked_id.eq." + call.callee_id + ")," +
          "and(owner_id.eq." + call.callee_id + ",blocked_id.eq." + caller.id + "))"
        )
      );
      if (callBlocks.length > 0) {
        return Response.json({ error: "Call notification suppressed by block settings" }, { status: 403, headers: cors });
      }
      recipientIds = [call.callee_id];
    } else {
      const messages = await api("gconnect_messages?select=id,conversation_id,sender_id,body,message_type,deleted_at&id=eq." + encodeURIComponent(input.message_id));
      message = messages[0];
      if (!message || message.sender_id !== caller.id || message.deleted_at) {
        return Response.json({ error: "Message not found or sender mismatch" }, { status: 404, headers: cors });
      }
      conversationId = message.conversation_id;
      const members: Member[] = await api("gconnect_conversation_members?select=user_id,muted_until,banned_at&conversation_id=eq." + conversationId + "&banned_at=is.null");
      if (!members.some(m => m.user_id === caller.id)) return Response.json({ error: "Sender is not an active conversation member" }, { status: 403, headers: cors });
      recipientIds = members.filter(m => m.user_id !== caller.id).map(m => m.user_id);
    }

    const uniqueIds = [...new Set(recipientIds)].filter(id => id !== caller.id);
    if (!uniqueIds.length) return Response.json({ sent: 0, attempted: 0 }, { headers: cors });
    const inFilter = "(" + uniqueIds.join(",") + ")";
    const [members, profiles, settings, devices, preferences, blocks] = await Promise.all([
      api("gconnect_conversation_members?select=user_id,muted_until,banned_at&conversation_id=eq." + conversationId + "&user_id=in." + encodeURIComponent(inFilter)),
      api("gconnect_profiles?select=id,display_name&id=in." + encodeURIComponent(inFilter)),
      api("gconnect_user_settings?select=user_id,notifications_enabled,show_message_preview,lock_screen_notifications&user_id=in." + encodeURIComponent(inFilter)),
      api("gconnect_devices?select=user_id,push_token&revoked_at=is.null&push_token=not.is.null&user_id=in." + encodeURIComponent(inFilter)),
      api("gconnect_conversation_preferences?select=user_id,is_muted&conversation_id=eq." + conversationId + "&user_id=in." + encodeURIComponent(inFilter)),
      api("gconnect_blocked_users?select=owner_id,blocked_id&or=" + encodeURIComponent("(and(owner_id.eq." + caller.id + ",blocked_id.in." + inFilter + "),and(owner_id.in." + inFilter + ",blocked_id.eq." + caller.id + "))")),
    ]);

    const memberById = new Map((members as Member[]).map(m => [m.user_id, m]));
    const profileById = new Map((profiles as Profile[]).map(p => [p.id, p]));
    const settingsById = new Map((settings as Setting[]).map(s => [s.user_id, s]));
    const muted = new Set((preferences as { user_id: string; is_muted: boolean }[]).filter(p => p.is_muted).map(p => p.user_id));
    const blocked = new Set<string>();
    for (const row of blocks as { owner_id: string; blocked_id: string }[]) {
      if (row.owner_id === caller.id) blocked.add(row.blocked_id);
      if (row.blocked_id === caller.id) blocked.add(row.owner_id);
    }

    const eligible = (devices as { user_id: string; push_token: string }[]).filter(device => {
      const member = memberById.get(device.user_id);
      const setting = settingsById.get(device.user_id);
      if (!member || member.banned_at || blocked.has(device.user_id) || muted.has(device.user_id)) return false;
      if (member.muted_until && new Date(member.muted_until).getTime() > Date.now()) return false;
      return setting?.notifications_enabled !== false && Boolean(device.push_token);
    });
    if (!eligible.length) return Response.json({ sent: 0, attempted: 0 }, { headers: cors });

    const serviceAccount = JSON.parse(serviceRaw);
    const accessToken = await googleAccessToken(serviceAccount);
    const projectId = serviceAccount.project_id;
    const callerProfile = await api("gconnect_profiles?select=display_name&id=eq." + caller.id);
    const senderName = callerProfile[0]?.display_name || "کاربر GConnect";
    const previewText = message
      ? (message.message_type === "text" ? String(message.body ?? "").slice(0, 180) : "یک فایل برای شما فرستاده شد")
      : "";

    const results = await Promise.all(eligible.map(async (device: { user_id: string; push_token: string }) => {
      const setting = settingsById.get(device.user_id);
      const profile = profileById.get(device.user_id);
      const showPreview = setting?.show_message_preview === true;
      const data = isCall ? {
        kind: "call",
        title: senderName,
        body: callType === "video" ? "تماس تصویری ورودی" : "تماس صوتی ورودی",
        conversation_id: conversationId,
        call_id: input.call_id,
        call_type: callType,
        lock_screen_notifications: String(setting?.lock_screen_notifications !== false),
      } : {
        kind: "message",
        title: senderName,
        body: showPreview ? previewText : "پیام جدید دریافت کردید",
        conversation_id: conversationId,
        message_id: message.id,
        lock_screen_notifications: String(setting?.lock_screen_notifications !== false),
      };
      const response = await fetch("https://fcm.googleapis.com/v1/projects/" + projectId + "/messages:send", {
        method: "POST",
        headers: { authorization: "Bearer " + accessToken, "content-type": "application/json" },
        body: JSON.stringify({ message: { token: device.push_token, data, android: { priority: "HIGH" } } }),
      });
      if (!response.ok) {
        const error = await response.json().catch(() => ({}));
        if (response.status === 404 || error?.error?.details?.some?.((d: any) => d?.errorCode === "UNREGISTERED")) {
          await api("gconnect_devices?push_token=eq." + encodeURIComponent(device.push_token), "PATCH", { revoked_at: new Date().toISOString() });
        }
      }
      return response.ok;
    }));

    return Response.json({ sent: results.filter(Boolean).length, attempted: results.length }, { headers: cors });
  } catch (error) {
    return Response.json({ error: error instanceof Error ? error.message : "Push delivery failed" }, { status: 500, headers: cors });
  }
});
