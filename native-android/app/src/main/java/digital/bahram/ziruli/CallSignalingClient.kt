package digital.bahram.ziruli

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Authenticated Supabase signaling transport for 1:1 WebRTC calls.
 * Media never passes through Supabase; only SDP and ICE metadata do.
 */
class CallSignalingClient(
    private val baseUrl: String,
    private val publishableKey: String,
    private val accessToken: String
) {
    data class Call(
        val id: String,
        val conversationId: String,
        val callerId: String,
        val calleeId: String,
        val type: String,
        val status: String,
        val offer: JSONObject,
        val answer: JSONObject?
    )

    data class IceCandidate(
        val id: String,
        val senderId: String,
        val candidate: JSONObject
    )

    private val http = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()
    private val root get() = baseUrl.trimEnd('/')
    private fun nowIsoUtc(offsetMillis: Long = 0L): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(System.currentTimeMillis() + offsetMillis))
    private fun request(url: String) = Request.Builder()
        .url(url)
        .header("apikey", publishableKey)
        .header("Authorization", "Bearer $accessToken")
        .header("Accept", "application/json")

    private fun execute(request: Request): String = http.newCall(request).execute().use { response ->
        val raw = response.body?.string().orEmpty()
        check(response.isSuccessful) { "عملیات تماس ناموفق بود (${response.code}). $raw" }
        raw
    }

    private fun notifyIncomingCall(callId: String) {
        runCatching {
            val payload = JSONObject().put("call_id", callId).toString()
            val req = request("$root/functions/v1/ziruli-send-push")
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            http.newCall(req).enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, error: java.io.IOException) = Unit
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) { response.close() }
            })
        }
    }

    fun otherParticipant(conversationId: String, myUserId: String): String {
        val url = "$root/rest/v1/gconnect_conversation_members?select=user_id&conversation_id=eq.$conversationId&user_id=neq.$myUserId&limit=2"
        val rows = JSONArray(execute(request(url).get().build()))
        check(rows.length() == 1) { "تماس فقط در گفت‌وگوی خصوصی دونفره فعال است." }
        return rows.getJSONObject(0).getString("user_id")
    }

    fun startCall(conversationId: String, callerId: String, calleeId: String, type: String, offer: JSONObject): String {
        require(type == "audio" || type == "video")
        val pairFilter = "or=(and(caller_id.eq.$callerId,callee_id.eq.$calleeId),and(caller_id.eq.$calleeId,callee_id.eq.$callerId))"
        val staleUrl = "$root/rest/v1/gconnect_calls?select=id&status=eq.ringing&started_at=lt.${nowIsoUtc(-60_000L)}&$pairFilter"
        val staleRows = JSONArray(execute(request(staleUrl).get().build()))
        for (index in 0 until staleRows.length()) {
            setCallStatus(staleRows.getJSONObject(index).getString("id"), "ended")
        }
        val staleAcceptedUrl = "$root/rest/v1/gconnect_calls?select=id&status=eq.accepted&started_at=lt.${nowIsoUtc(-6 * 60 * 60 * 1000L)}&$pairFilter"
        val staleAcceptedRows = JSONArray(execute(request(staleAcceptedUrl).get().build()))
        for (index in 0 until staleAcceptedRows.length()) {
            setCallStatus(staleAcceptedRows.getJSONObject(index).getString("id"), "ended")
        }
        val activeUrl = "$root/rest/v1/gconnect_calls?select=id,status&status=in.(ringing,accepted)&$pairFilter&limit=5"
        val activeRows = JSONArray(execute(request(activeUrl).get().build()))
        if (activeRows.length() > 0) {
            throw IllegalStateException("بین این دو حساب یک تماس فعال یا در انتظار پاسخ وجود دارد.")
        }
        val payload = JSONObject()
            .put("conversation_id", conversationId)
            .put("caller_id", callerId)
            .put("started_by", callerId)
            .put("callee_id", calleeId)
            .put("call_type", type)
            .put("offer", offer)
            .put("status", "ringing")
        val req = request("$root/rest/v1/gconnect_calls")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=representation")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val callId = JSONArray(execute(req)).getJSONObject(0).getString("id")
        return callId
    }

    fun incomingCalls(userId: String): List<Call> {
        val cutoff = nowIsoUtc(-60_000L)
        val url = "$root/rest/v1/gconnect_calls?select=id,conversation_id,caller_id,callee_id,call_type,status,offer,answer&callee_id=eq.$userId&status=eq.ringing&started_at=gte.$cutoff&order=created_at.desc&limit=10"
        val rows = JSONArray(execute(request(url).get().build()))
        return (0 until rows.length()).map { parse(rows.getJSONObject(it)) }
    }

    fun getCall(callId: String): Call {
        val url = "$root/rest/v1/gconnect_calls?select=id,conversation_id,caller_id,callee_id,call_type,status,offer,answer&id=eq.$callId&limit=1"
        val rows = JSONArray(execute(request(url).get().build()))
        check(rows.length() == 1) { "تماس پیدا نشد یا دیگر در دسترس نیست." }
        return parse(rows.getJSONObject(0))
    }

    fun acceptCall(callId: String, answer: JSONObject) {
        patchCall(callId, JSONObject().put("answer", answer).put("status", "accepted").put("accepted_at", nowIsoUtc()))
    }

    fun setCallStatus(callId: String, status: String) {
        require(status in setOf("rejected", "ended", "missed"))
        patchCall(callId, JSONObject().put("status", status).put("ended_at", nowIsoUtc()))
    }

    private fun patchCall(callId: String, payload: JSONObject) {
        val req = request("$root/rest/v1/gconnect_calls?id=eq.$callId")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        execute(req)
    }

    fun addIceCandidate(callId: String, senderId: String, candidate: JSONObject) {
        val payload = JSONObject().put("call_id", callId).put("sender_id", senderId).put("candidate", candidate)
        val req = request("$root/rest/v1/gconnect_call_ice_candidates")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        execute(req)
    }

    fun loadIceCandidates(callId: String, afterId: String? = null): List<IceCandidate> {
        val after = afterId?.let { "&id=gt.$it" }.orEmpty()
        val url = "$root/rest/v1/gconnect_call_ice_candidates?select=id,sender_id,candidate&call_id=eq.$callId&order=created_at.asc&limit=100$after"
        val rows = JSONArray(execute(request(url).get().build()))
        return (0 until rows.length()).map {
            val row = rows.getJSONObject(it)
            IceCandidate(row.getString("id"), row.getString("sender_id"), row.getJSONObject("candidate"))
        }
    }

    private fun parse(row: JSONObject) = Call(
        id = row.getString("id"),
        conversationId = row.getString("conversation_id"),
        callerId = row.getString("caller_id"),
        calleeId = row.getString("callee_id"),
        type = row.getString("call_type"),
        status = row.getString("status"),
        offer = row.getJSONObject("offer"),
        answer = row.optJSONObject("answer")
    )
}
