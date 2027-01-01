package digital.bahram.ziruli

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.webrtc.IceCandidate as RtcIceCandidate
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

    data class GroupCall(
        val id: String,
        val conversationId: String,
        val startedBy: String,
        val status: String
    )

    data class GroupCallParticipant(
        val userId: String,
        val state: String,
        val micMuted: Boolean,
        val joinedAt: String,
        val lastSeenAt: String
    )

    data class GroupCallLink(
        val id: String,
        val callId: String,
        val callerId: String,
        val calleeId: String,
        val offer: JSONObject,
        val answer: JSONObject?,
        val status: String,
        val negotiationRound: Int = 1
    )

    data class GroupCallIceCandidate(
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
        val url = "$root/rest/v1/conversation_members?select=user_id&conversation_id=eq.$conversationId&user_id=neq.$myUserId&limit=2"
        val rows = JSONArray(execute(request(url).get().build()))
        check(rows.length() == 1) { "تماس فقط در گفت‌وگوی خصوصی دونفره فعال است." }
        return rows.getJSONObject(0).getString("user_id")
    }

    fun startCall(conversationId: String, callerId: String, calleeId: String, type: String, offer: JSONObject): String {
        require(type == "audio" || type == "video")
        val pairFilter = "or=(and(caller_id.eq.$callerId,callee_id.eq.$calleeId),and(caller_id.eq.$calleeId,callee_id.eq.$callerId))"
        val staleUrl = "$root/rest/v1/ziruli_calls?select=id&status=eq.ringing&created_at=lt.${nowIsoUtc(-60_000L)}&$pairFilter"
        val staleRows = JSONArray(execute(request(staleUrl).get().build()))
        for (index in 0 until staleRows.length()) {
            setCallStatus(staleRows.getJSONObject(index).getString("id"), "ended")
        }
        val staleAcceptedUrl = "$root/rest/v1/ziruli_calls?select=id&status=eq.accepted&created_at=lt.${nowIsoUtc(-6 * 60 * 60 * 1000L)}&$pairFilter"
        val staleAcceptedRows = JSONArray(execute(request(staleAcceptedUrl).get().build()))
        for (index in 0 until staleAcceptedRows.length()) {
            setCallStatus(staleAcceptedRows.getJSONObject(index).getString("id"), "ended")
        }
        val activeUrl = "$root/rest/v1/ziruli_calls?select=id,status&status=in.(ringing,accepted)&$pairFilter&limit=5"
        val activeRows = JSONArray(execute(request(activeUrl).get().build()))
        if (activeRows.length() > 0) {
            throw IllegalStateException("بین این دو حساب یک تماس فعال یا در انتظار پاسخ وجود دارد.")
        }
        val payload = JSONObject()
            .put("conversation_id", conversationId)
            .put("caller_id", callerId)
            .put("callee_id", calleeId)
            .put("call_type", type)
            .put("offer", offer)
            .put("status", "ringing")
        val req = request("$root/rest/v1/ziruli_calls")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=representation")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val callId = JSONArray(execute(req)).getJSONObject(0).getString("id")
        notifyIncomingCall(callId)
        return callId
    }

    fun incomingCalls(userId: String): List<Call> {
        val cutoff = nowIsoUtc(-60_000L)
        val url = "$root/rest/v1/ziruli_calls?select=id,conversation_id,caller_id,callee_id,call_type,status,offer,answer&callee_id=eq.$userId&status=eq.ringing&created_at=gte.$cutoff&order=created_at.desc&limit=10"
        val rows = JSONArray(execute(request(url).get().build()))
        return (0 until rows.length()).map { parse(rows.getJSONObject(it)) }
    }

    fun getCall(callId: String): Call {
        val url = "$root/rest/v1/ziruli_calls?select=id,conversation_id,caller_id,callee_id,call_type,status,offer,answer&id=eq.$callId&limit=1"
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
        val req = request("$root/rest/v1/ziruli_calls?id=eq.$callId")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        execute(req)
    }

    fun addIceCandidate(callId: String, senderId: String, candidate: JSONObject) {
        val payload = JSONObject().put("call_id", callId).put("sender_id", senderId).put("candidate", candidate)
        val req = request("$root/rest/v1/ziruli_call_ice_candidates")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        execute(req)
    }

    fun loadIceCandidates(callId: String, afterId: String? = null): List<IceCandidate> {
        val after = afterId?.let { "&id=gt.$it" }.orEmpty()
        val url = "$root/rest/v1/ziruli_call_ice_candidates?select=id,sender_id,candidate&call_id=eq.$callId&order=created_at.asc&limit=100$after"
        val rows = JSONArray(execute(request(url).get().build()))
        return (0 until rows.length()).map {
            val row = rows.getJSONObject(it)
            IceCandidate(row.getString("id"), row.getString("sender_id"), row.getJSONObject("candidate"))
        }
    }

    private fun groupRpc(functionName: String, payload: JSONObject): String {
        val req = request("$root/rest/v1/rpc/$functionName")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val raw = execute(req)
        val value = JSONTokener(raw).nextValue()
        return if (value is String) value else value.toString()
    }

    private fun groupRpcVoid(functionName: String, payload: JSONObject = JSONObject()) {
        val req = request("$root/rest/v1/rpc/$functionName")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        execute(req)
    }

    fun startGroupCall(conversationId: String): String =
        groupRpc("ziruli_start_group_call", JSONObject().put("p_conversation_id", conversationId))

    fun joinGroupCall(callId: String) {
        groupRpcVoid("ziruli_join_group_call", JSONObject().put("p_call_id", callId))
    }

    fun heartbeatGroupCall(callId: String, microphoneMuted: Boolean) {
        groupRpcVoid(
            "ziruli_group_call_heartbeat",
            JSONObject().put("p_call_id", callId).put("p_mic_muted", microphoneMuted)
        )
    }

    fun leaveGroupCall(callId: String) {
        groupRpcVoid("ziruli_leave_group_call", JSONObject().put("p_call_id", callId))
    }

    fun endGroupCall(callId: String) {
        groupRpcVoid("ziruli_end_group_call", JSONObject().put("p_call_id", callId))
    }

    fun loadGroupCall(callId: String): GroupCall {
        val url = "$root/rest/v1/ziruli_group_calls?select=id,conversation_id,started_by,status&id=eq.$callId&limit=1"
        val rows = JSONArray(execute(request(url).get().build()))
        val row = rows.optJSONObject(0) ?: throw IllegalStateException("تماس گروهی دیگر فعال نیست.")
        return GroupCall(
            id = row.getString("id"),
            conversationId = row.getString("conversation_id"),
            startedBy = row.getString("started_by"),
            status = row.getString("status")
        )
    }

    fun loadGroupCallParticipants(callId: String): List<GroupCallParticipant> {
        val freshAfter = java.net.URLEncoder.encode(nowIsoUtc(-30_000L), "UTF-8")
        val url = "$root/rest/v1/ziruli_group_call_participants?select=user_id,state,mic_muted,joined_at,last_seen_at&call_id=eq.$callId&state=eq.joined&last_seen_at=gt.$freshAfter&order=joined_at.asc"
        val rows = JSONArray(execute(request(url).get().build()))
        return (0 until rows.length()).mapNotNull { index ->
            rows.optJSONObject(index)?.let { row ->
                GroupCallParticipant(
                    userId = row.optString("user_id"),
                    state = row.optString("state"),
                    micMuted = row.optBoolean("mic_muted", false),
                    joinedAt = row.optString("joined_at"),
                    lastSeenAt = row.optString("last_seen_at")
                )
            }
        }
    }

    fun loadGroupCallLinks(callId: String): List<GroupCallLink> {
        val url = "$root/rest/v1/ziruli_group_call_links?select=id,call_id,caller_id,callee_id,offer,answer,status,negotiation_round&call_id=eq.$callId&order=created_at.asc&limit=100"
        val rows = JSONArray(execute(request(url).get().build()))
        return (0 until rows.length()).mapNotNull { index ->
            rows.optJSONObject(index)?.let { row ->
                GroupCallLink(
                    id = row.optString("id"),
                    callId = row.optString("call_id"),
                    callerId = row.optString("caller_id"),
                    calleeId = row.optString("callee_id"),
                    offer = row.optJSONObject("offer") ?: JSONObject(),
                    answer = row.optJSONObject("answer"),
                    status = row.optString("status"),
                    negotiationRound = row.optInt("negotiation_round", 1)
                )
            }
        }
    }

    fun createGroupCallLink(callId: String, callerId: String, calleeId: String, negotiationRound: Int, offer: JSONObject): GroupCallLink {
        val payload = JSONObject()
            .put("call_id", callId)
            .put("caller_id", callerId)
            .put("callee_id", calleeId)
            .put("negotiation_round", negotiationRound)
            .put("offer", offer)
            .put("status", "pending")
        val req = request("$root/rest/v1/ziruli_group_call_links")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=representation")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val row = JSONArray(execute(req)).optJSONObject(0)
            ?: throw IllegalStateException("ثبت ارتباط تماس با عضو گروه ناموفق بود.")
        return GroupCallLink(
            id = row.getString("id"),
            callId = row.getString("call_id"),
            callerId = row.getString("caller_id"),
            calleeId = row.getString("callee_id"),
            offer = row.getJSONObject("offer"),
            answer = row.optJSONObject("answer"),
            status = row.getString("status"),
            negotiationRound = row.optInt("negotiation_round", negotiationRound)
        )
    }

    fun acceptGroupCallLink(linkId: String, answer: JSONObject) {
        val payload = JSONObject().put("answer", answer).put("status", "accepted").put("updated_at", nowIsoUtc())
        val req = request("$root/rest/v1/ziruli_group_call_links?id=eq.$linkId")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        execute(req)
    }

    fun closeGroupCallLink(linkId: String) {
        val payload = JSONObject().put("status", "closed").put("updated_at", nowIsoUtc())
        val req = request("$root/rest/v1/ziruli_group_call_links?id=eq.$linkId")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        execute(req)
    }

    fun addGroupCallIceCandidate(linkId: String, senderId: String, candidate: RtcIceCandidate) {
        val candidateJson = JSONObject()
            .put("sdp_mid", candidate.sdpMid ?: JSONObject.NULL)
            .put("sdp_mline_index", candidate.sdpMLineIndex)
            .put("candidate", candidate.sdp)
        val payload = JSONObject()
            .put("link_id", linkId)
            .put("sender_id", senderId)
            .put("candidate", candidateJson)
        val req = request("$root/rest/v1/ziruli_group_call_ice_candidates")
            .header("Content-Type", "application/json")
            .header("Prefer", "return=minimal")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        execute(req)
    }

    fun loadGroupCallIceCandidates(linkId: String): List<GroupCallIceCandidate> {
        val url = "$root/rest/v1/ziruli_group_call_ice_candidates?select=id,sender_id,candidate&link_id=eq.$linkId&order=created_at.asc&limit=200"
        val rows = JSONArray(execute(request(url).get().build()))
        return (0 until rows.length()).mapNotNull { index ->
            rows.optJSONObject(index)?.let { row ->
                GroupCallIceCandidate(
                    id = row.optString("id"),
                    senderId = row.optString("sender_id"),
                    candidate = row.optJSONObject("candidate") ?: JSONObject()
                )
            }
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
