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
  const body = new URLSearchParams({
    grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
    assertion,
  });
  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body,
  });
  const json = await response.json();
  if (!response.ok || !json.access_token) throw new Error("Google OAuth token request failed");
  return json.access_token as string;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return new Response("Method not allowed", { status: 405, headers: cors });

  const auth = req.headers.get("authorization") ?? "";
  const jwt = auth.replace(/^Bearer\s+/i, "");
  if (!jwt) return Response.json({ error: "Authentication required" }, { status: 401, headers: cors });

  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  const serviceRaw = Deno.env.get("FCM_SERVICE_ACCOUNT_JSON") ?? "";
  if (!supabaseUrl || !serviceKey) return Response.json({ error: "Supabase server configuration missing" }, { status: 500, headers: cors });
  if (!serviceRaw) return Response.json({ error: "FCM is not configured: add FCM_SERVICE_ACCOUNT_JSON secret" }, { status: 503, headers: cors });

  const api = (path: string, method = "GET", body?: unknown, bearer = serviceKey) =>
    fetch(supabaseUrl + "/rest/v1/" + path, {
      method,
      headers: {
        apikey: serviceKey,
        authorization: "Bearer " + bearer,
        "content-type": "application/json",
        prefer: "return=minimal",
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });

  try {
    const userResponse = await fetch(supabaseUrl + "/auth/v1/user", {
      headers: { apikey: serviceKey, authorization: "Bearer " + jwt },
    });
    if (!userResponse.ok) return Response.json({ error: "Invalid session" }, { status: 401, headers: cors });
    const caller = await userResponse.json();
    const input = await req.json();
    const isCall = typeof input.call_id === "string";
    const isMessage = typeof input.message_id === "string";
    if (!isCall && !isMessage) return Response.json({ error: "message_id or call_id is required" }, { status: 400, headers: cors });

    let conversationId = "";
    let recipientIds: string[] = [];
    let message: any = null;
    let callType = "";
    if (isCall) {
      const callResponse = await api("ziruli_calls?select=id,conversation_id,caller_id,callee_id,call_type,status&id=eq." + encodeURIComponent(input.call_id));
      if (!callResponse.ok) throw new Error("Could not load call");
      const call = (await callResponse.json())[0];
      if (!call || call.caller_id !== caller.id || call.status !== "ringing") return Response.json({ error: "Call not found or caller mismatch" }, { status: 404, headers: cors });
      conversationId = call.conversation_id;
      recipientIds = [call.callee_id];
      callType = call.call_type;
    } else {
      const messageResponse = await api("messages?select=id,conversation_id,sender_id,body,message_type,deleted_at&id=eq." + encodeURIComponent(input.message_id));
      if (!messageResponse.ok) throw new Error("Could not load message");
      message = (await messageResponse.json())[0];
      if (!message || message.sender_id !== caller.id || message.deleted_at) return Response.json({ error: "Message not found or sender mismatch" }, { status: 404, headers: cors });
      conversationId = message.conversation_id;
      const memberResponse = await api("conversation_members?select=user_id,muted_until&conversation_id=eq." + conversationId + "&user_id=neq." + caller.id);
      if (!memberResponse.ok) throw new Error("Could not load conversation recipients");
      recipientIds = (await memberResponse.json()).map((m: { user_id: string }) => m.user_id);
    }
    const ids = recipientIds;
    if (!ids.length) return Response.json({ sent: 0 }, { headers: cors });

    const inFilter = "(" + ids.join(",") + ")";
    const membersResponse = await api("conversation_members?select=user_id,muted_until&conversation_id=eq." + conversationId + "&user_id=in." + encodeURIComponent(inFilter));
    if (!membersResponse.ok) throw new Error("Could not load member notification state");
    const members = await membersResponse.json();
    const [profileResponse, preferenceResponse, tokenResponse, blockResponse] = await Promise.all([
      api("profiles?select=id,full_name,privacy&id=in." + encodeURIComponent(inFilter)),
      api("conversation_preferences?select=user_id,is_muted&conversation_id=eq." + conversationId + "&user_id=in." + encodeURIComponent(inFilter)),
      api("ziruli_push_tokens?select=user_id,token&enabled=eq.true&user_id=in." + encodeURIComponent(inFilter)),
      api("user_blocks?select=blocker_id,blocked_id&or=" + encodeURIComponent("(and(blocker_id.eq." + caller.id + ",blocked_id.in." + inFilter + "),and(blocker_id.in." + inFilter + ",blocked_id.eq." + caller.id + "))")),
    ]);
    if (!profileResponse.ok || !preferenceResponse.ok || !tokenResponse.ok || !blockResponse.ok) {
      throw new Error("Could not load notification preferences");
    }
    const profiles = await profileResponse.json();
    const preferences = await preferenceResponse.json();
    const tokens = await tokenResponse.json();
    const blocks = await blockResponse.json();
    const blocked = new Set<string>();
    for (const row of blocks) {
      if (row.blocker_id === caller.id) blocked.add(row.blocked_id);
      if (row.blocked_id === caller.id) blocked.add(row.blocker_id);
    }
    const muted = new Set(preferences.filter((p: { is_muted: boolean }) => p.is_muted).map((p: { user_id: string }) => p.user_id));
    const memberById = new Map(members.map((m: { user_id: string; muted_until: string | null }) => [m.user_id, m]));
    const profileById = new Map(profiles.map((p: { id: string }) => [p.id, p]));
    const eligible = tokens.filter((t: { user_id: string }) => {
      const member = memberById.get(t.user_id) as { muted_until: string | null } | undefined;
      const profile = profileById.get(t.user_id) as { privacy?: Record<string, unknown> } | undefined;
      if (!profile || blocked.has(t.user_id) || muted.has(t.user_id)) return false;
      if (member?.muted_until && new Date(member.muted_until).getTime() > Date.now()) return false;
      return profile.privacy?.notifications !== false;
    });
    if (!eligible.length) return Response.json({ sent: 0 }, { headers: cors });

    const serviceAccount = JSON.parse(serviceRaw);
    const accessToken = await googleAccessToken(serviceAccount);
    const projectId = serviceAccount.project_id;
    const senderNameResponse = await api("profiles?select=full_name&id=eq." + caller.id);
    const senderRows = senderNameResponse.ok ? await senderNameResponse.json() : [];
    const senderName = senderRows[0]?.full_name || "کاربر زیورالی";
    const previewText = message ? (message.message_type === "text" ? String(message.body ?? "").slice(0, 180) : "یک فایل برای شما فرستاده شد") : "";
    const results = await Promise.all(eligible.map(async (target: { user_id: string; token: string }) => {
      const profile = profileById.get(target.user_id) as { privacy?: Record<string, unknown> } | undefined;
      const showPreview = profile?.privacy?.show_message_preview === true;
      const payload = {
        message: {
          token: target.token,
          data: isCall ? {
            kind: "call",
            title: senderName,
            body: callType === "video" ? "تماس تصویری ورودی" : "تماس صوتی ورودی",
            conversation_id: conversationId,
            call_id: input.call_id,
            call_type: callType,
            lock_screen_notifications: String(profile?.privacy?.lock_screen_notifications !== false),
          } : {
            kind: "message",
            title: senderName,
            body: showPreview ? previewText : "پیام جدید دریافت کردید",
            conversation_id: conversationId,
            message_id: message.id,
            lock_screen_notifications: String(profile?.privacy?.lock_screen_notifications !== false),
          },
          android: { priority: "HIGH" },
        },
      };
      const response = await fetch("https://fcm.googleapis.com/v1/projects/" + projectId + "/messages:send", {
        method: "POST",
        headers: { authorization: "Bearer " + accessToken, "content-type": "application/json" },
        body: JSON.stringify(payload),
      });
      if (response.status === 404 || response.status === 400) {
        await api("ziruli_push_tokens?token=eq." + encodeURIComponent(target.token), "PATCH", { enabled: false });
      }
      return response.ok;
    }));
    return Response.json({ sent: results.filter(Boolean).length, attempted: results.length }, { headers: cors });
  } catch (error) {
    return Response.json({ error: error instanceof Error ? error.message : "Push delivery failed" }, { status: 500, headers: cors });
  }
});
