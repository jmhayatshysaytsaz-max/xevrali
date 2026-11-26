import 'dart:convert';
import 'dart:typed_data';
import 'package:http/http.dart' as http;
import '../config/app_config.dart';
import '../models/chat_models.dart';

class ApiException implements Exception {
  final String message;
  final int statusCode;

  ApiException(this.message, [this.statusCode = 500]);

  @override
  String toString() => message;
}

class ApiService {
  final http.Client _client = http.Client();
  String? _token;

  void setToken(String? token) {
    _token = token;
  }

  Map<String, String> _headers({
    bool authenticated = true,
    String contentType = 'application/json',
  }) {
    final map = <String, String>{
      'Content-Type': contentType,
      'Accept': 'application/json',
    };
    if (authenticated && _token != null && _token!.isNotEmpty) {
      map['Authorization'] = 'Bearer $_token';
    }
    return map;
  }

  Uri _uri(String path) => Uri.parse('${AppConfig.apiBaseUrl}$path');

  Future<Map<String, dynamic>> _handleResponse(http.Response response) async {
    Map<String, dynamic> data = {};
    if (response.body.isNotEmpty) {
      try {
        final decoded = jsonDecode(response.body);
        if (decoded is Map<String, dynamic>) {
          data = decoded;
        }
      } catch (_) {}
    }

    if (response.statusCode < 200 || response.statusCode >= 300) {
      final err = (data['error'] as String?) ?? 'خطای سرور (${response.statusCode})';
      throw ApiException(err, response.statusCode);
    }
    return data;
  }

  Future<({String token, UserProfile user})> register({
    required String firstName,
    required String lastName,
  }) async {
    final res = await _client
        .post(
          _uri('/api/auth/register'),
          headers: _headers(authenticated: false),
          body: jsonEncode({'firstName': firstName, 'lastName': lastName}),
        )
        .timeout(const Duration(seconds: 15));
    final data = await _handleResponse(res);
    return (
      token: (data['token'] ?? '') as String,
      user: UserProfile.fromJson(data['user'] as Map<String, dynamic>),
    );
  }

  Future<({String token, UserProfile user})> login({
    required String id,
    required String password,
  }) async {
    final res = await _client
        .post(
          _uri('/api/auth/login'),
          headers: _headers(authenticated: false),
          body: jsonEncode({'id': id, 'password': password}),
        )
        .timeout(const Duration(seconds: 15));
    final data = await _handleResponse(res);
    return (
      token: (data['token'] ?? '') as String,
      user: UserProfile.fromJson(data['user'] as Map<String, dynamic>, fallbackPassword: password),
    );
  }

  Future<void> logout() async {
    if (_token == null) return;
    try {
      await _client
          .post(_uri('/api/auth/logout'), headers: _headers())
          .timeout(const Duration(seconds: 8));
    } catch (_) {}
  }

  Future<UserProfile> updateAccount({
    required String firstName,
    required String lastName,
    required String avatar,
    required String password,
    PrivacySettings? privacy,
  }) async {
    final res = await _client
        .patch(
          _uri('/api/account'),
          headers: _headers(),
          body: jsonEncode({
            'firstName': firstName,
            'lastName': lastName,
            'avatar': avatar,
            if (privacy != null) 'privacy': privacy.toJson(),
          }),
        )
        .timeout(const Duration(seconds: 20));
    final data = await _handleResponse(res);
    return UserProfile.fromJson(data['user'] as Map<String, dynamic>, fallbackPassword: password);
  }

  Future<({
    UserProfile user,
    List<ChatContact> contacts,
    List<ChatMessage> messages,
    List<StatusItem> statuses,
    List<CallRecord> calls,
    Set<String> mutedChatIds,
  })> syncAll({required String fallbackPassword}) async {
    final res = await _client
        .get(_uri('/api/sync'), headers: _headers())
        .timeout(const Duration(seconds: 15));
    final data = await _handleResponse(res);

    final user = UserProfile.fromJson(
      data['user'] as Map<String, dynamic>,
      fallbackPassword: fallbackPassword,
    );
    final mutedIds = (data['mutedChatIds'] as List<dynamic>? ?? [])
        .map((e) => e.toString())
        .toSet();
    final contacts = (data['contacts'] as List<dynamic>? ?? [])
        .map((e) {
          final parsed = ChatContact.fromJson(e as Map<String, dynamic>);
          return mutedIds.contains(parsed.id) && !parsed.muted
              ? parsed.copyWith(muted: true)
              : parsed;
        })
        .toList();
    final messages = (data['messages'] as List<dynamic>? ?? [])
        .map((e) => ChatMessage.fromJson(e as Map<String, dynamic>))
        .toList();
    final statuses = (data['statuses'] as List<dynamic>? ?? [])
        .map((e) => StatusItem.fromJson(e as Map<String, dynamic>))
        .toList();
    final calls = (data['calls'] as List<dynamic>? ?? [])
        .map((e) => CallRecord.fromJson(e as Map<String, dynamic>))
        .toList();

    return (
      user: user,
      contacts: contacts,
      messages: messages,
      statuses: statuses,
      calls: calls,
      mutedChatIds: mutedIds,
    );
  }

  Future<({String url, String mimeType, int size})> uploadMediaBytes({
    required Uint8List bytes,
    required String mimeType,
    required String fileName,
    bool requireImage = false,
    bool isAvatar = false,
  }) async {
    final query = isAvatar
        ? '?kind=avatar'
        : requireImage
            ? '?kind=image'
            : '';
    final headers = _headers(contentType: mimeType);
    headers['X-File-Name'] = Uri.encodeComponent(fileName);
    final res = await _client
        .post(
          _uri('/api/media/upload$query'),
          headers: headers,
          body: bytes,
        )
        .timeout(const Duration(seconds: 30));
    final data = await _handleResponse(res);
    return (
      url: (data['url'] ?? '') as String,
      mimeType: (data['mimeType'] ?? mimeType) as String,
      size: (data['size'] as num?)?.toInt() ?? bytes.length,
    );
  }

  Future<({String avatar, ChatContact contact})> uploadGroupAvatar({
    required String groupId,
    required Uint8List bytes,
    String mimeType = 'image/png',
  }) async {
    final headers = _headers(contentType: mimeType);
    headers['X-File-Name'] = 'group-avatar.png';
    final res = await _client
        .post(
          _uri('/api/groups/$groupId/avatar'),
          headers: headers,
          body: bytes,
        )
        .timeout(const Duration(seconds: 25));
    final data = await _handleResponse(res);
    return (
      avatar: (data['avatar'] ?? '') as String,
      contact: ChatContact.fromJson(data['contact'] as Map<String, dynamic>),
    );
  }

  Future<ChatContact> addContact({required String id1, String? name}) async {
    final res = await _client
        .post(
          _uri('/api/contacts'),
          headers: _headers(),
          body: jsonEncode({'id1': id1, if (name != null) 'name': name}),
        )
        .timeout(const Duration(seconds: 15));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<bool> toggleBlock(String id1) async {
    final res = await _client
        .post(_uri('/api/contacts/$id1/block'), headers: _headers())
        .timeout(const Duration(seconds: 15));
    final data = await _handleResponse(res);
    return data['blocked'] == true;
  }

  Future<ChatContact> createGroupOrChannel({
    required String name,
    String description = '',
    required String kind, // 'group' | 'channel'
    required List<String> memberIds,
  }) async {
    final res = await _client
        .post(
          _uri('/api/groups'),
          headers: _headers(),
          body: jsonEncode({
            'name': name,
            if (description.isNotEmpty) 'description': description,
            'kind': kind,
            'memberIds': memberIds,
          }),
        )
        .timeout(const Duration(seconds: 15));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> joinGroupByInvite(String code) async {
    final res = await _client
        .post(
          _uri('/api/groups/join'),
          headers: _headers(),
          body: jsonEncode({'code': code}),
        )
        .timeout(const Duration(seconds: 15));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> addGroupMember({
    required String groupId,
    required String id1,
  }) async {
    final res = await _client
        .post(
          _uri('/api/groups/$groupId/members'),
          headers: _headers(),
          body: jsonEncode({'id1': id1}),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> removeGroupMember({
    required String groupId,
    required String memberId,
  }) async {
    final res = await _client
        .delete(
          _uri('/api/groups/$groupId/members/$memberId'),
          headers: _headers(),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> setGroupAdmin({
    required String groupId,
    required String id1,
    required String action, // 'promote' | 'demote'
    AdminPermissions? permissions,
  }) async {
    final res = await _client
        .post(
          _uri('/api/groups/$groupId/admins'),
          headers: _headers(),
          body: jsonEncode({
            'id1': id1,
            'action': action,
            if (permissions != null) 'permissions': permissions.toJson(),
          }),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> transferOwnership({
    required String groupId,
    required String newOwnerId,
    bool keepPreviousOwnerAsAdmin = true,
  }) async {
    final res = await _client
        .post(
          _uri('/api/groups/$groupId/transfer-ownership'),
          headers: _headers(),
          body: jsonEncode({
            'newOwnerId': newOwnerId,
            'keepPreviousOwnerAsAdmin': keepPreviousOwnerAsAdmin,
          }),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> updateAdminPermissions({
    required String groupId,
    required String memberId,
    required AdminPermissions permissions,
  }) async {
    final res = await _client
        .patch(
          _uri('/api/groups/$groupId/admins/$memberId/permissions'),
          headers: _headers(),
          body: jsonEncode({'permissions': permissions.toJson()}),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> updateGroupRestrictions({
    required String groupId,
    required GroupRestrictions restrictions,
  }) async {
    final res = await _client
        .patch(
          _uri('/api/groups/$groupId/restrictions'),
          headers: _headers(),
          body: jsonEncode(restrictions.toJson()),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> restrictGroupMember({
    required String groupId,
    required String memberId,
    bool clear = false,
    bool sendMessages = false,
    bool sendMedia = false,
    bool sendVoice = false,
    bool sendFiles = false,
    bool sendLinks = false,
    int? durationMinutes,
    String? reason,
  }) async {
    final res = await _client
        .post(
          _uri('/api/groups/$groupId/members/$memberId/restrict'),
          headers: _headers(),
          body: jsonEncode({
            'clear': clear,
            'sendMessages': sendMessages,
            'sendMedia': sendMedia,
            'sendVoice': sendVoice,
            'sendFiles': sendFiles,
            'sendLinks': sendLinks,
            if (durationMinutes != null) 'durationMinutes': durationMinutes,
            if (reason != null && reason.isNotEmpty) 'reason': reason,
          }),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> banGroupMember({
    required String groupId,
    required String memberId,
    String? reason,
  }) async {
    final res = await _client
        .post(
          _uri('/api/groups/$groupId/members/$memberId/ban'),
          headers: _headers(),
          body: jsonEncode({
            if (reason != null && reason.isNotEmpty) 'reason': reason,
          }),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> unbanGroupMember({
    required String groupId,
    required String memberId,
    bool reinvite = false,
  }) async {
    final res = await _client
        .delete(
          _uri('/api/groups/$groupId/members/$memberId/ban?reinvite=$reinvite'),
          headers: _headers(),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<List<GroupAuditEntry>> fetchGroupAuditLogs(String groupId) async {
    final res = await _client
        .get(_uri('/api/groups/$groupId/audit-logs'), headers: _headers())
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return (data['auditLogs'] as List<dynamic>? ?? [])
        .whereType<Map<String, dynamic>>()
        .map(GroupAuditEntry.fromJson)
        .toList();
  }

  Future<void> deleteGroup(String groupId) async {
    final res = await _client
        .delete(_uri('/api/groups/$groupId'), headers: _headers())
        .timeout(const Duration(seconds: 15));
    await _handleResponse(res);
  }

  Future<ChatContact> createGroupInvite({
    required String groupId,
    int? expiresInHours,
  }) async {
    final res = await _client
        .post(
          _uri('/api/groups/$groupId/invite'),
          headers: _headers(),
          body: jsonEncode({
            if (expiresInHours != null) 'expiresInHours': expiresInHours,
          }),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> revokeGroupInvite(String groupId) async {
    final res = await _client
        .delete(_uri('/api/groups/$groupId/invite'), headers: _headers())
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatContact> updateGroup({
    required String groupId,
    String? name,
    String? description,
    String? avatar,
  }) async {
    final res = await _client
        .patch(
          _uri('/api/groups/$groupId'),
          headers: _headers(),
          body: jsonEncode({
            if (name != null) 'name': name,
            if (description != null) 'description': description,
            if (avatar != null) 'avatar': avatar,
          }),
        )
        .timeout(const Duration(seconds: 20));
    final data = await _handleResponse(res);
    return ChatContact.fromJson(data['contact'] as Map<String, dynamic>);
  }

  Future<ChatMessage> createPoll({
    required String groupId,
    required String question,
    required List<String> options,
    bool multipleChoice = false,
  }) async {
    final res = await _client
        .post(
          _uri('/api/groups/$groupId/polls'),
          headers: _headers(),
          body: jsonEncode({
            'question': question,
            'options': options,
            'multipleChoice': multipleChoice,
          }),
        )
        .timeout(const Duration(seconds: 15));
    final data = await _handleResponse(res);
    return ChatMessage.fromJson({
      ...(data['message'] as Map<String, dynamic>),
      'contactId': groupId,
    });
  }

  Future<PollData> votePoll({
    required String messageId,
    required List<String> optionIds,
  }) async {
    final res = await _client
        .post(
          _uri('/api/messages/$messageId/vote'),
          headers: _headers(),
          body: jsonEncode({'optionIds': optionIds}),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return PollData.fromJson(data['poll'] as Map<String, dynamic>);
  }

  Future<PollData> closePoll(String messageId) async {
    final res = await _client
        .post(
          _uri('/api/messages/$messageId/poll/close'),
          headers: _headers(),
        )
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return PollData.fromJson(data['poll'] as Map<String, dynamic>);
  }

  Future<({List<ChatMessage> messages, bool hasMore})> fetchMessagesPage({
    required String contactId,
    int? before,
    int limit = 40,
  }) async {
    final params = <String, String>{
      'contactId': contactId,
      'limit': limit.toString(),
      if (before != null) 'before': before.toString(),
    };
    final query = Uri(queryParameters: params).query;
    final res = await _client
        .get(_uri('/api/messages?$query'), headers: _headers())
        .timeout(const Duration(seconds: 15));
    final data = await _handleResponse(res);
    final msgs = (data['messages'] as List<dynamic>? ?? [])
        .map((e) => ChatMessage.fromJson(e as Map<String, dynamic>))
        .toList();
    return (messages: msgs, hasMore: data['hasMore'] == true);
  }

  Future<List<ChatMessage>> searchConversationMessages({
    required String contactId,
    required String query,
  }) async {
    final qs = Uri(queryParameters: {'contactId': contactId, 'q': query}).query;
    final res = await _client
        .get(_uri('/api/messages/search?$qs'), headers: _headers())
        .timeout(const Duration(seconds: 12));
    final data = await _handleResponse(res);
    return (data['messages'] as List<dynamic>? ?? [])
        .map((e) => ChatMessage.fromJson(e as Map<String, dynamic>))
        .toList();
  }

  Future<void> markMessagesReadHttp({
    required String contactId,
    List<String>? messageIds,
  }) async {
    final res = await _client
        .post(
          _uri('/api/messages/read'),
          headers: _headers(),
          body: jsonEncode({
            'contactId': contactId,
            if (messageIds != null) 'messageIds': messageIds,
          }),
        )
        .timeout(const Duration(seconds: 10));
    await _handleResponse(res);
  }

  Future<({ChatMessage message, ChatMessage? aiReply, String? aiError})> sendMessage({
    required String contactId,
    required String text,
    ChatAttachment? attachment,
    String? replyToId,
    String? forwardedFromMessageId,
  }) async {
    final res = await _client
        .post(
          _uri('/api/messages'),
          headers: _headers(),
          body: jsonEncode({
            'contactId': contactId,
            'text': text,
            if (attachment != null) 'attachment': attachment.toJson(),
            if (replyToId != null) 'replyToId': replyToId,
            if (forwardedFromMessageId != null) 'forwardedFromMessageId': forwardedFromMessageId,
          }),
        )
        .timeout(const Duration(seconds: 30));
    final data = await _handleResponse(res);
    final rawMsg = data['message'] as Map<String, dynamic>;
    final msg = ChatMessage.fromJson({...rawMsg, 'contactId': contactId});

    ChatMessage? aiReply;
    if (data['aiReply'] is Map<String, dynamic>) {
      final rawAi = data['aiReply'] as Map<String, dynamic>;
      aiReply = ChatMessage.fromJson({...rawAi, 'contactId': contactId});
    }

    return (
      message: msg,
      aiReply: aiReply,
      aiError: data['aiError'] as String?,
    );
  }

  Future<String> retryAiChat(List<Map<String, dynamic>> history) async {
    final res = await _client
        .post(
          _uri('/api/chat'),
          headers: _headers(authenticated: false),
          body: jsonEncode({'history': history}),
        )
        .timeout(const Duration(seconds: 30));
    final data = await _handleResponse(res);
    return (data['text'] ?? '...') as String;
  }

  Future<ChatMessage> updateMessageText({
    required String messageId,
    required String text,
    required String contactId,
  }) async {
    final res = await _client
        .patch(
          _uri('/api/messages/$messageId'),
          headers: _headers(),
          body: jsonEncode({'text': text}),
        )
        .timeout(const Duration(seconds: 10));
    final data = await _handleResponse(res);
    final rawMsg = data['message'] as Map<String, dynamic>;
    return ChatMessage.fromJson({...rawMsg, 'contactId': contactId});
  }

  Future<bool> toggleStarMessage(String messageId) async {
    final res = await _client
        .patch(_uri('/api/messages/$messageId/star'), headers: _headers())
        .timeout(const Duration(seconds: 10));
    final data = await _handleResponse(res);
    return data['starred'] == true;
  }

  Future<Map<String, List<String>>> reactMessage({
    required String messageId,
    required String emoji,
  }) async {
    final res = await _client
        .post(
          _uri('/api/messages/$messageId/react'),
          headers: _headers(),
          body: jsonEncode({'emoji': emoji}),
        )
        .timeout(const Duration(seconds: 10));
    final data = await _handleResponse(res);
    final raw = data['reactions'];
    final out = <String, List<String>>{};
    if (raw is Map) {
      raw.forEach((k, v) {
        if (v is List) {
          out[k.toString()] = v.map((e) => e.toString()).toList();
        }
      });
    }
    return out;
  }

  Future<String?> pinMessage({
    required String contactId,
    String? messageId,
  }) async {
    final res = await _client
        .post(
          _uri('/api/chats/$contactId/pin'),
          headers: _headers(),
          body: jsonEncode({'messageId': messageId}),
        )
        .timeout(const Duration(seconds: 10));
    final data = await _handleResponse(res);
    return data['pinnedMessageId'] as String?;
  }

  Future<bool> toggleMuteChat({
    required String contactId,
    required bool muted,
  }) async {
    final res = await _client
        .post(
          _uri('/api/chats/$contactId/mute'),
          headers: _headers(),
          body: jsonEncode({'muted': muted}),
        )
        .timeout(const Duration(seconds: 10));
    final data = await _handleResponse(res);
    return data['muted'] == true;
  }

  Future<void> deleteMessage(String messageId, {String scope = 'everyone'}) async {
    final res = await _client
        .delete(
          _uri('/api/messages/$messageId?scope=$scope'),
          headers: _headers(),
        )
        .timeout(const Duration(seconds: 10));
    await _handleResponse(res);
  }

  Future<StatusItem> publishStatus({
    String? text,
    String? imageUrl,
    String bgColor = '#075E54',
  }) async {
    final res = await _client
        .post(
          _uri('/api/statuses'),
          headers: _headers(),
          body: jsonEncode({
            if (text != null) 'text': text,
            if (imageUrl != null) 'imageUrl': imageUrl,
            'bgColor': bgColor,
          }),
        )
        .timeout(const Duration(seconds: 20));
    final data = await _handleResponse(res);
    return StatusItem.fromJson(data['status'] as Map<String, dynamic>);
  }

  Future<void> deleteStatus(String statusId) async {
    final res = await _client
        .delete(_uri('/api/statuses/$statusId'), headers: _headers())
        .timeout(const Duration(seconds: 10));
    await _handleResponse(res);
  }

  Future<CallRecord> logCall({
    required ChatContact contact,
    required String type,
    required int durationSeconds,
  }) async {
    final res = await _client
        .post(
          _uri('/api/calls'),
          headers: _headers(),
          body: jsonEncode({
            'contactId': contact.id,
            'contactName': contact.name,
            'contactAvatar': contact.avatar,
            'type': type,
            'durationSeconds': durationSeconds,
          }),
        )
        .timeout(const Duration(seconds: 10));
    final data = await _handleResponse(res);
    return CallRecord.fromJson(data['call'] as Map<String, dynamic>);
  }

  Future<void> clearCallHistory() async {
    final res = await _client
        .delete(_uri('/api/calls'), headers: _headers())
        .timeout(const Duration(seconds: 10));
    await _handleResponse(res);
  }

  void dispose() {
    _client.close();
  }
}
