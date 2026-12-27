import 'dart:convert';
import 'package:shared_preferences/shared_preferences.dart';
import '../models/chat_models.dart';

class LocalStorageService {
  static const _tokenKey = 'gap_chat_token';
  static const _userKey = 'gap_chat_user';
  static const _contactsKey = 'gap_chat_contacts';
  static const _messagesKey = 'gap_chat_messages';
  static const _statusesKey = 'gap_chat_statuses';
  static const _callsKey = 'gap_chat_calls';
  static const _privacyKey = 'gap_chat_privacy';
  static const _clearedBeforeKey = 'gap_chat_cleared_before';

  Future<String?> getToken() async {
    final prefs = await SharedPreferences.getInstance();
    return prefs.getString(_tokenKey);
  }

  Future<void> saveToken(String? token) async {
    final prefs = await SharedPreferences.getInstance();
    if (token == null || token.isEmpty) {
      await prefs.remove(_tokenKey);
    } else {
      await prefs.setString(_tokenKey, token);
    }
  }

  Future<UserProfile?> getUser() async {
    final prefs = await SharedPreferences.getInstance();
    final raw = prefs.getString(_userKey);
    if (raw == null) return null;
    try {
      return UserProfile.fromJson(jsonDecode(raw) as Map<String, dynamic>);
    } catch (_) {
      return null;
    }
  }

  Future<void> saveUser(UserProfile? user) async {
    final prefs = await SharedPreferences.getInstance();
    if (user == null) {
      await prefs.remove(_userKey);
    } else {
      // Never persist plaintext password to unencrypted SharedPreferences.
      final sanitized = user.copyWith(password: '');
      await prefs.setString(_userKey, jsonEncode(sanitized.toJson()));
    }
  }

  Future<List<ChatContact>> getContacts() async {
    final prefs = await SharedPreferences.getInstance();
    final raw = prefs.getString(_contactsKey);
    if (raw == null) return [];
    try {
      final list = jsonDecode(raw) as List<dynamic>;
      return list.map((e) => ChatContact.fromJson(e as Map<String, dynamic>)).toList();
    } catch (_) {
      return [];
    }
  }

  Future<void> saveContacts(List<ChatContact> contacts) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_contactsKey, jsonEncode(contacts.map((e) => e.toJson()).toList()));
  }

  Future<Map<String, List<ChatMessage>>> getMessages() async {
    final prefs = await SharedPreferences.getInstance();
    final raw = prefs.getString(_messagesKey);
    if (raw == null) return {};
    try {
      final map = jsonDecode(raw) as Map<String, dynamic>;
      return map.map(
        (key, value) => MapEntry(
          key,
          (value as List<dynamic>)
              .map((m) => ChatMessage.fromJson(m as Map<String, dynamic>))
              .toList(),
        ),
      );
    } catch (_) {
      return {};
    }
  }

  Future<void> saveMessages(Map<String, List<ChatMessage>> messages) async {
    final prefs = await SharedPreferences.getInstance();
    final serialized = messages.map(
      (key, list) => MapEntry(key, list.map((m) => m.toJson()).toList()),
    );
    await prefs.setString(_messagesKey, jsonEncode(serialized));
  }

  Future<Map<String, int>> getClearedBefore() async {
    final prefs = await SharedPreferences.getInstance();
    final raw = prefs.getString(_clearedBeforeKey);
    if (raw == null) return {};
    try {
      final map = jsonDecode(raw) as Map<String, dynamic>;
      return map.map((key, value) => MapEntry(key, (value as num).toInt()));
    } catch (_) {
      return {};
    }
  }

  Future<void> saveClearedBefore(Map<String, int> clearedBefore) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_clearedBeforeKey, jsonEncode(clearedBefore));
  }

  Future<List<StatusItem>> getStatuses() async {
    final prefs = await SharedPreferences.getInstance();
    final raw = prefs.getString(_statusesKey);
    if (raw == null) return [];
    try {
      final list = jsonDecode(raw) as List<dynamic>;
      return list.map((e) => StatusItem.fromJson(e as Map<String, dynamic>)).toList();
    } catch (_) {
      return [];
    }
  }

  Future<void> saveStatuses(List<StatusItem> statuses) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_statusesKey, jsonEncode(statuses.map((e) => e.toJson()).toList()));
  }

  Future<List<CallRecord>> getCalls() async {
    final prefs = await SharedPreferences.getInstance();
    final raw = prefs.getString(_callsKey);
    if (raw == null) return [];
    try {
      final list = jsonDecode(raw) as List<dynamic>;
      return list.map((e) => CallRecord.fromJson(e as Map<String, dynamic>)).toList();
    } catch (_) {
      return [];
    }
  }

  Future<void> saveCalls(List<CallRecord> calls) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_callsKey, jsonEncode(calls.map((e) => e.toJson()).toList()));
  }

  Future<PrivacySettings> getPrivacy() async {
    final prefs = await SharedPreferences.getInstance();
    final raw = prefs.getString(_privacyKey);
    if (raw == null) return const PrivacySettings();
    try {
      return PrivacySettings.fromJson(jsonDecode(raw) as Map<String, dynamic>);
    } catch (_) {
      return const PrivacySettings();
    }
  }

  Future<void> savePrivacy(PrivacySettings settings) async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_privacyKey, jsonEncode(settings.toJson()));
  }

  Future<void> clearUserSessionData() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.remove(_tokenKey);
    await prefs.remove(_userKey);
    await prefs.remove(_contactsKey);
    await prefs.remove(_messagesKey);
    await prefs.remove(_statusesKey);
    await prefs.remove(_callsKey);
    await prefs.remove(_clearedBeforeKey);
  }
}
