import 'dart:async';
import 'dart:typed_data';
import 'package:flutter/foundation.dart';
import '../config/app_config.dart';
import '../models/chat_models.dart';
import '../services/api_service.dart';
import '../services/local_storage_service.dart';
import '../services/notification_service.dart';
import '../services/ws_service.dart';

class ChatStore extends ChangeNotifier {
  final ApiService api = ApiService();
  final LocalStorageService storage = LocalStorageService();
  final WsService ws = WsService();

  bool initializing = true;
  bool loading = false;
  bool loadingOlderMessages = false;
  bool isAiTyping = false;
  String? aiError;
  String? authError;
  String? actionError;

  UserProfile? currentUser;
  String? sessionToken;
  List<ChatContact> contacts = [];
  Map<String, List<ChatMessage>> messagesByContact = {};
  Map<String, bool> hasMoreByContact = {};
  List<StatusItem> statuses = [];
  List<CallRecord> calls = [];
  PrivacySettings privacy = const PrivacySettings();
  Map<String, Map<String, String>> typingUsersByContact = {};

  Timer? _syncTimer;
  StreamSubscription<Map<String, dynamic>>? _wsEventSub;
  StreamSubscription<WsConnectionState>? _wsStateSub;
  final Map<String, Timer> _typingTimers = {};
  final Map<String, Completer<String?>> _pendingSendCompleters = {};
  String? _activeChatContactId;
  bool _isForeground = true;
  bool _hasCompletedInitialSync = false;
  final Set<String> _knownMessageIds = {};
  Map<String, int> _clearedBefore = {};

  ChatStore() {
    _wsEventSub = ws.events.listen(_handleWsEvent);
    _wsStateSub = ws.connectionState.listen(_handleWsState);
  }

  void clearActionError() {
    if (actionError != null) {
      actionError = null;
      notifyListeners();
    }
  }

  String? typingTextFor(String contactId) {
    final map = typingUsersByContact[contactId];
    if (map == null || map.isEmpty) return null;
    if (contactId == 'ai-1') return 'در حال نوشتن...';
    final names = map.values.where((n) => n.trim().isNotEmpty).toList();
    if (map.length == 1) {
      final name = names.isNotEmpty ? names.first : '';
      return name.isNotEmpty ? '$name در حال نوشتن...' : 'در حال نوشتن...';
    }
    if (map.length == 2 && names.length == 2) {
      return '${names[0]} و ${names[1]} در حال نوشتن...';
    }
    if (names.isNotEmpty) {
      return '${names[0]} و ${map.length - 1} نفر دیگر در حال نوشتن...';
    }
    return '${map.length} نفر در حال نوشتن...';
  }

  void setActiveChatContact(String? contactId) {
    _activeChatContactId = contactId;
    if (contactId != null && _isForeground && currentUser != null) {
      markChatAsRead(contactId);
    }
  }

  void markChatAsRead(String contactId) {
    if (!_isForeground || !privacy.readReceipts || currentUser == null) return;
    final list = messagesByContact[contactId] ?? const [];
    final unreadIds = list
        .where((m) =>
            !m.isFailed &&
            !m.isSystem &&
            m.senderId != currentUser!.id1 &&
            !m.readBy.contains(currentUser!.id1))
        .map((m) => m.id)
        .toList();
    if (unreadIds.isEmpty) return;

    final sentViaWs = ws.isConnected &&
        ws.sendEvent('message:read', {
          'contactId': contactId,
          'messageIds': unreadIds,
        });
    if (!sentViaWs) {
      unawaited(
        api
            .markMessagesReadHttp(contactId: contactId, messageIds: unreadIds)
            .catchError((_) {}),
      );
    }

    final unreadSet = unreadIds.toSet();
    messagesByContact = {
      ...messagesByContact,
      contactId: list.map((m) {
        if (!unreadSet.contains(m.id)) return m;
        final nextReadBy = m.readBy.contains(currentUser!.id1)
            ? m.readBy
            : [...m.readBy, currentUser!.id1];
        return m.copyWith(readBy: nextReadBy);
      }).toList(),
    };
  }

  void sendTyping(String contactId, bool isTyping) {
    if (contactId == 'ai-1') return;
    ws.sendEvent(isTyping ? 'typing:start' : 'typing:stop', {
      'contactId': contactId,
    });
  }

  Future<void> bootstrap() async {
    initializing = true;
    notifyListeners();

    await NotificationService.instance.init();

    sessionToken = await storage.getToken();
    currentUser = await storage.getUser();
    contacts = await storage.getContacts();
    messagesByContact = await storage.getMessages();
    statuses = await storage.getStatuses();
    calls = await storage.getCalls();
    privacy = currentUser?.privacy ?? await storage.getPrivacy();
    _clearedBefore = await storage.getClearedBefore();

    for (final list in messagesByContact.values) {
      for (final msg in list) {
        _knownMessageIds.add(msg.id);
      }
    }
    _hasCompletedInitialSync = _knownMessageIds.isNotEmpty;

    if (sessionToken != null && currentUser != null) {
      api.setToken(sessionToken);
      unawaited(ws.connect(sessionToken!));
      unawaited(syncFromServer(silent: true));
      _startFallbackPolling();
    }

    initializing = false;
    notifyListeners();
  }

  void setAppLifecycleForeground(bool foreground) {
    _isForeground = foreground;
    if (foreground && currentUser != null && sessionToken != null) {
      unawaited(ws.resumeFromBackground(sessionToken));
      unawaited(syncFromServer(silent: true));
      if (_activeChatContactId != null) {
        markChatAsRead(_activeChatContactId!);
      }
      if (!ws.isConnected) {
        _startFallbackPolling();
      }
    } else {
      _syncTimer?.cancel();
      _syncTimer = null;
      unawaited(ws.pauseForBackground());
    }
  }

  void _handleWsState(WsConnectionState state) {
    if (state == WsConnectionState.connected) {
      _syncTimer?.cancel();
      _syncTimer = null;
      if (currentUser != null && sessionToken != null) {
        unawaited(syncFromServer(silent: true));
      }
    } else if (state == WsConnectionState.disconnected) {
      if (_isForeground && currentUser != null && sessionToken != null) {
        _startFallbackPolling();
      }
    }
    notifyListeners();
  }

  void _startFallbackPolling() {
    _syncTimer?.cancel();
    if (!_isForeground || ws.isConnected) return;
    _syncTimer = Timer.periodic(AppConfig.foregroundSyncInterval, (_) {
      if (_isForeground && !ws.isConnected && currentUser != null && sessionToken != null) {
        unawaited(syncFromServer(silent: true));
      }
    });
  }

  void _handleWsEvent(Map<String, dynamic> event) {
    final type = event['type'] as String? ?? '';
    final payload = event['payload'] is Map<String, dynamic>
        ? event['payload'] as Map<String, dynamic>
        : const <String, dynamic>{};

    switch (type) {
      case 'connected':
        final onlineList = (payload['onlineUserIds'] as List<dynamic>? ?? [])
            .map((e) => e.toString())
            .toSet();
        contacts = contacts.map((c) {
          if (c.isGroup || c.isChannel || c.id == 'ai-1') return c;
          final isOnline = onlineList.contains(c.id1) || onlineList.contains(c.id);
          return c.copyWith(status: isOnline ? 'online' : 'offline');
        }).toList();
        notifyListeners();
        break;

      case 'session:expired':
        unawaited(_handleSessionExpired());
        break;

      case 'error':
        final clientTempId = payload['clientTempId'] as String?;
        final errMessage = (payload['message'] as String?) ?? 'خطا در ارتباط زنده';
        if (clientTempId != null && _pendingSendCompleters.containsKey(clientTempId)) {
          _pendingSendCompleters.remove(clientTempId)?.complete(errMessage);
        } else if (payload['code'] == 'AI_ERROR') {
          isAiTyping = false;
          aiError = errMessage;
          notifyListeners();
        } else if (payload['code'] != 'RATE_LIMITED') {
          actionError = errMessage;
          notifyListeners();
        }
        break;

      case 'message:new':
        _onWsNewMessage(payload);
        break;

      case 'message:updated':
        _onWsMessageUpdated(payload);
        break;

      case 'message:deleted':
        _onWsMessageDeleted(payload);
        break;

      case 'message:starred':
        _onWsMessageStarred(payload);
        break;

      case 'message:reaction':
        _onWsMessageReaction(payload);
        break;

      case 'poll:updated':
        _onWsPollUpdated(payload);
        break;

      case 'chat:pinned':
        _onWsChatPinned(payload);
        break;

      case 'chat:muted':
        final contactId = payload['contactId'] as String?;
        final muted = payload['muted'] == true;
        if (contactId != null) {
          contacts = contacts
              .map((c) => c.id == contactId ? c.copyWith(muted: muted) : c)
              .toList();
          unawaited(storage.saveContacts(contacts));
          notifyListeners();
        }
        break;

      case 'message:status':
        _onWsMessageStatus(payload);
        break;

      case 'message:read':
        _onWsMessageRead(payload);
        break;

      case 'typing:start':
      case 'typing:stop':
        _onWsTyping(type == 'typing:start', payload);
        break;

      case 'presence:update':
        final userId = payload['userId'] as String?;
        final status = (payload['status'] as String?) ?? 'offline';
        final lastSeen = payload['lastSeen']?.toString();
        if (userId != null) {
          contacts = contacts.map((c) {
            if (!c.isGroup && !c.isChannel && (c.id1 == userId || c.id == userId)) {
              return c.copyWith(status: status, lastSeen: lastSeen);
            }
            return c;
          }).toList();
          notifyListeners();
        }
        break;

      case 'group:created':
      case 'group:updated':
        if (payload['contact'] is Map<String, dynamic>) {
          final updated = ChatContact.fromJson(payload['contact'] as Map<String, dynamic>);
          final existing = contacts.where((c) => c.id == updated.id).firstOrNull;
          final merged = existing != null ? updated.copyWith(muted: existing.muted) : updated;
          if (existing != null) {
            contacts = contacts.map((c) => c.id == updated.id ? merged : c).toList();
          } else {
            contacts = [merged, ...contacts];
          }
          unawaited(storage.saveContacts(contacts));
          notifyListeners();
        }
        break;

      case 'group:avatar_updated':
        final groupId = payload['groupId'] as String?;
        final avatar = payload['avatar'] as String?;
        if (groupId != null && avatar != null) {
          contacts = contacts
              .map((c) => c.id == groupId ? c.copyWith(avatar: avatar) : c)
              .toList();
          unawaited(storage.saveContacts(contacts));
          notifyListeners();
        }
        break;

      case 'group:member_added':
        final groupId = payload['groupId'] as String?;
        if (groupId != null) {
          if (payload['contact'] is Map<String, dynamic>) {
            final updated = ChatContact.fromJson(payload['contact'] as Map<String, dynamic>);
            final existing = contacts.where((c) => c.id == groupId).firstOrNull;
            final merged = existing != null ? updated.copyWith(muted: existing.muted) : updated;
            contacts = existing != null
                ? contacts.map((c) => c.id == groupId ? merged : c).toList()
                : [merged, ...contacts];
          } else {
            final members = (payload['members'] as List<dynamic>? ?? [])
                .map((e) => e.toString())
                .toList();
            contacts = contacts
                .map((c) => c.id == groupId ? c.copyWith(members: members) : c)
                .toList();
          }
          unawaited(storage.saveContacts(contacts));
          notifyListeners();
        }
        break;

      case 'group:member_removed':
        final groupId = payload['groupId'] as String?;
        final removedSelf = payload['removedSelf'] == true;
        if (groupId != null) {
          if (removedSelf) {
            contacts = contacts.where((c) => c.id != groupId).toList();
            final nextMsgs = Map<String, List<ChatMessage>>.from(messagesByContact);
            nextMsgs.remove(groupId);
            messagesByContact = nextMsgs;
            if (_activeChatContactId == groupId) {
              _activeChatContactId = null;
            }
            unawaited(storage.saveContacts(contacts));
            unawaited(storage.saveMessages(messagesByContact));
          } else if (payload['contact'] is Map<String, dynamic>) {
            final updated = ChatContact.fromJson(payload['contact'] as Map<String, dynamic>);
            final existing = contacts.where((c) => c.id == groupId).firstOrNull;
            final merged = existing != null ? updated.copyWith(muted: existing.muted) : updated;
            contacts = contacts.map((c) => c.id == groupId ? merged : c).toList();
            unawaited(storage.saveContacts(contacts));
          } else {
            final members = (payload['members'] as List<dynamic>? ?? [])
                .map((e) => e.toString())
                .toList();
            contacts = contacts
                .map((c) => c.id == groupId ? c.copyWith(members: members) : c)
                .toList();
            unawaited(storage.saveContacts(contacts));
          }
          notifyListeners();
        }
        break;

      case 'group:permissions_updated':
      case 'group:restrictions_updated':
      case 'group:member_restricted':
      case 'group:ownership_transferred':
        if (payload['contact'] is Map<String, dynamic>) {
          final updated = ChatContact.fromJson(payload['contact'] as Map<String, dynamic>);
          final existing = contacts.where((c) => c.id == updated.id).firstOrNull;
          final merged = existing != null ? updated.copyWith(muted: existing.muted) : updated;
          if (existing != null) {
            contacts = contacts.map((c) => c.id == updated.id ? merged : c).toList();
          } else {
            contacts = [merged, ...contacts];
          }
          unawaited(storage.saveContacts(contacts));
          notifyListeners();
        }
        break;

      case 'group:member_banned':
        final groupId = payload['groupId'] as String?;
        final removedSelf = payload['removedSelf'] == true;
        if (groupId != null) {
          if (removedSelf) {
            contacts = contacts.where((c) => c.id != groupId).toList();
            final nextMsgs = Map<String, List<ChatMessage>>.from(messagesByContact);
            nextMsgs.remove(groupId);
            messagesByContact = nextMsgs;
            if (_activeChatContactId == groupId) {
              _activeChatContactId = null;
            }
            unawaited(storage.saveContacts(contacts));
            unawaited(storage.saveMessages(messagesByContact));
          } else if (payload['contact'] is Map<String, dynamic>) {
            final updated = ChatContact.fromJson(payload['contact'] as Map<String, dynamic>);
            final existing = contacts.where((c) => c.id == groupId).firstOrNull;
            final merged = existing != null ? updated.copyWith(muted: existing.muted) : updated;
            contacts = contacts.map((c) => c.id == groupId ? merged : c).toList();
            unawaited(storage.saveContacts(contacts));
          }
          notifyListeners();
        }
        break;

      case 'group:deleted':
        final groupId = payload['groupId'] as String?;
        if (groupId != null) {
          contacts = contacts.where((c) => c.id != groupId).toList();
          final nextMsgs = Map<String, List<ChatMessage>>.from(messagesByContact);
          nextMsgs.remove(groupId);
          messagesByContact = nextMsgs;
          if (_activeChatContactId == groupId) {
            _activeChatContactId = null;
          }
          unawaited(storage.saveContacts(contacts));
          unawaited(storage.saveMessages(messagesByContact));
          notifyListeners();
        }
        break;

      case 'account:updated':
        if (payload['user'] is Map<String, dynamic> && currentUser != null) {
          final u = payload['user'] as Map<String, dynamic>;
          final id1 = u['id1'] as String?;
          if (id1 == currentUser!.id1) {
            currentUser = UserProfile.fromJson(u, fallbackPassword: currentUser!.password);
            if (currentUser!.privacy != null) {
              privacy = currentUser!.privacy!;
              unawaited(storage.savePrivacy(privacy));
            }
            unawaited(storage.saveUser(currentUser));
          } else if (id1 != null) {
            final fullName = '${u['firstName'] ?? ''} ${u['lastName'] ?? ''}'.trim();
            final avatar = u['avatar'] as String?;
            contacts = contacts.map((c) {
              if (!c.isGroup && !c.isChannel && (c.id1 == id1 || c.id == id1)) {
                return c.copyWith(
                  name: fullName.isNotEmpty ? fullName : c.name,
                  avatar: avatar ?? c.avatar,
                );
              }
              return c;
            }).toList();
            unawaited(storage.saveContacts(contacts));
          }
          notifyListeners();
        }
        break;

      case 'privacy:updated':
        if (payload['privacy'] is Map<String, dynamic>) {
          privacy = PrivacySettings.fromJson(payload['privacy'] as Map<String, dynamic>);
          if (currentUser != null) {
            currentUser = currentUser!.copyWith(privacy: privacy);
            unawaited(storage.saveUser(currentUser));
          }
          unawaited(storage.savePrivacy(privacy));
          notifyListeners();
        }
        break;
    }
  }

  void _onWsNewMessage(Map<String, dynamic> payload) {
    if (currentUser == null || payload['message'] is! Map<String, dynamic>) return;
    final msg = ChatMessage.fromJson(payload['message'] as Map<String, dynamic>);
    final clientTempId = payload['clientTempId'] as String?;

    if (clientTempId != null && _pendingSendCompleters.containsKey(clientTempId)) {
      _pendingSendCompleters.remove(clientTempId)?.complete(null);
    }

    if (msg.senderId == 'ai-1') {
      isAiTyping = false;
      aiError = null;
    }

    if (payload['senderProfile'] is Map<String, dynamic>) {
      final sp = payload['senderProfile'] as Map<String, dynamic>;
      final senderId = sp['id1'] as String?;
      if (senderId != null &&
          senderId != currentUser!.id1 &&
          !contacts.any((c) => c.id == msg.contactId || c.id1 == senderId)) {
        contacts = [ChatContact.fromJson(sp), ...contacts];
        unawaited(storage.saveContacts(contacts));
      }
    }

    final existingList = messagesByContact[msg.contactId] ?? const [];
    final alreadyExists = _knownMessageIds.contains(msg.id) || existingList.any((m) => m.id == msg.id);
    _knownMessageIds.add(msg.id);

    if (!alreadyExists) {
      final nextList = List<ChatMessage>.from(existingList)..add(msg);
      nextList.sort((a, b) => a.timestamp.compareTo(b.timestamp));
      messagesByContact = {...messagesByContact, msg.contactId: nextList};
      unawaited(storage.saveMessages(messagesByContact));

      if (msg.senderId != currentUser!.id1 && !msg.isSystem) {
        ws.sendEvent('message:delivered', {
          'messageIds': [msg.id],
        });
        final senderContact = contacts.where((c) => c.id == msg.contactId).firstOrNull;
        final isViewingChat = _isForeground && _activeChatContactId == msg.contactId;

        if (isViewingChat && privacy.readReceipts) {
          ws.sendEvent('message:read', {
            'contactId': msg.contactId,
            'messageIds': [msg.id],
          });
        } else if (!isViewingChat &&
            privacy.notificationsEnabled &&
            !(senderContact?.muted ?? false) &&
            _hasCompletedInitialSync) {
          unawaited(
            NotificationService.instance.showMessageNotification(
              title: senderContact?.name ?? 'پیام جدید',
              body: msg.text.isNotEmpty
                  ? msg.text
                  : (msg.attachment?.type == 'audio'
                      ? '🎤 پیام صوتی'
                      : msg.attachment?.type == 'video'
                          ? '🎬 ویدیو'
                          : 'فایل پیوست جدید'),
            ),
          );
        }
      }
    }
    notifyListeners();
  }

  void _onWsMessageUpdated(Map<String, dynamic> payload) {
    final msgId = payload['messageId'] as String?;
    final contactId = payload['contactId'] as String?;
    final text = payload['text'] as String?;
    final editedAt = (payload['editedAt'] as num?)?.toInt();
    if (msgId == null || contactId == null || text == null) return;

    final list = messagesByContact[contactId];
    if (list == null) return;
    messagesByContact = {
      ...messagesByContact,
      contactId: list
          .map((m) => m.id == msgId ? m.copyWith(text: text, editedAt: editedAt) : m)
          .toList(),
    };
    unawaited(storage.saveMessages(messagesByContact));
    notifyListeners();
  }

  void _onWsMessageDeleted(Map<String, dynamic> payload) {
    final msgId = payload['messageId'] as String?;
    final contactId = payload['contactId'] as String?;
    if (msgId == null || contactId == null) return;
    final list = messagesByContact[contactId];
    if (list != null) {
      messagesByContact = {
        ...messagesByContact,
        contactId: list.where((m) => m.id != msgId).toList(),
      };
      unawaited(storage.saveMessages(messagesByContact));
    }
    contacts = contacts
        .map((c) => c.id == contactId && c.pinnedMessageId == msgId
            ? c.copyWith(clearPinnedMessageId: true)
            : c)
        .toList();
    notifyListeners();
  }

  void _onWsMessageStarred(Map<String, dynamic> payload) {
    final msgId = payload['messageId'] as String?;
    final contactId = payload['contactId'] as String?;
    final starred = payload['starred'] == true;
    if (msgId == null || contactId == null) return;
    final list = messagesByContact[contactId];
    if (list == null) return;
    messagesByContact = {
      ...messagesByContact,
      contactId: list.map((m) => m.id == msgId ? m.copyWith(starred: starred) : m).toList(),
    };
    unawaited(storage.saveMessages(messagesByContact));
    notifyListeners();
  }

  void _onWsMessageReaction(Map<String, dynamic> payload) {
    final msgId = payload['messageId'] as String?;
    final contactId = payload['contactId'] as String?;
    final raw = payload['reactions'];
    if (msgId == null || contactId == null || raw is! Map) return;
    final reactions = <String, List<String>>{};
    raw.forEach((k, v) {
      if (v is List) {
        reactions[k.toString()] = v.map((e) => e.toString()).toList();
      }
    });
    final list = messagesByContact[contactId];
    if (list == null) return;
    messagesByContact = {
      ...messagesByContact,
      contactId: list.map((m) => m.id == msgId ? m.copyWith(reactions: reactions) : m).toList(),
    };
    unawaited(storage.saveMessages(messagesByContact));
    notifyListeners();
  }

  void _onWsPollUpdated(Map<String, dynamic> payload) {
    final msgId = payload['messageId'] as String?;
    final contactId = payload['contactId'] as String?;
    final rawPoll = payload['poll'];
    if (msgId == null || contactId == null || rawPoll is! Map<String, dynamic>) return;
    final poll = PollData.fromJson(rawPoll);
    final list = messagesByContact[contactId];
    if (list == null) return;
    messagesByContact = {
      ...messagesByContact,
      contactId: list.map((m) => m.id == msgId ? m.copyWith(poll: poll) : m).toList(),
    };
    unawaited(storage.saveMessages(messagesByContact));
    notifyListeners();
  }

  void _onWsChatPinned(Map<String, dynamic> payload) {
    final contactId = payload['contactId'] as String?;
    final pinnedMessageId = payload['pinnedMessageId'] as String?;
    if (contactId == null) return;

    if (payload['pinnedMessage'] is Map<String, dynamic>) {
      final pinnedMsg = ChatMessage.fromJson(payload['pinnedMessage'] as Map<String, dynamic>);
      final list = List<ChatMessage>.from(messagesByContact[contactId] ?? const []);
      if (!list.any((m) => m.id == pinnedMsg.id)) {
        list.add(pinnedMsg);
        list.sort((a, b) => a.timestamp.compareTo(b.timestamp));
        messagesByContact = {...messagesByContact, contactId: list};
      }
    }

    contacts = contacts
        .map((c) => c.id == contactId
            ? c.copyWith(
                pinnedMessageId: pinnedMessageId,
                clearPinnedMessageId: pinnedMessageId == null,
              )
            : c)
        .toList();
    unawaited(storage.saveContacts(contacts));
    notifyListeners();
  }

  void _onWsMessageStatus(Map<String, dynamic> payload) {
    final msgId = payload['messageId'] as String?;
    final contactId = payload['contactId'] as String?;
    final status = payload['status'] as String?;
    final deliveredTo = (payload['deliveredTo'] as List<dynamic>? ?? [])
        .map((e) => e.toString())
        .toList();
    final readBy = (payload['readBy'] as List<dynamic>? ?? [])
        .map((e) => e.toString())
        .toList();
    if (msgId == null || contactId == null || status == null) return;

    final list = messagesByContact[contactId];
    if (list == null) return;
    messagesByContact = {
      ...messagesByContact,
      contactId: list
          .map((m) => m.id == msgId
              ? m.copyWith(status: status, deliveredTo: deliveredTo, readBy: readBy)
              : m)
          .toList(),
    };
    unawaited(storage.saveMessages(messagesByContact));
    notifyListeners();
  }

  void _onWsMessageRead(Map<String, dynamic> payload) {
    if (!privacy.readReceipts) return;
    final contactId = payload['contactId'] as String?;
    final readerId = payload['readerId'] as String?;
    final ids = (payload['messageIds'] as List<dynamic>? ?? [])
        .map((e) => e.toString())
        .toSet();
    if (contactId == null || readerId == null) return;
    final list = messagesByContact[contactId];
    if (list == null) return;

    messagesByContact = {
      ...messagesByContact,
      contactId: list.map((m) {
        if (ids.isEmpty || ids.contains(m.id)) {
          final nextReadBy = m.readBy.contains(readerId) ? m.readBy : [...m.readBy, readerId];
          return m.copyWith(status: 'read', readBy: nextReadBy);
        }
        return m;
      }).toList(),
    };
    unawaited(storage.saveMessages(messagesByContact));
    notifyListeners();
  }

  void _onWsTyping(bool isTyping, Map<String, dynamic> payload) {
    final contactId = payload['contactId'] as String?;
    final userId = payload['userId'] as String?;
    final userName = (payload['userName'] as String?) ?? '';
    if (contactId == null || userId == null) return;

    if (contactId == 'ai-1') {
      isAiTyping = isTyping;
    }

    final timerKey = '$contactId:$userId';
    _typingTimers[timerKey]?.cancel();

    final current = Map<String, String>.from(typingUsersByContact[contactId] ?? {});
    if (isTyping) {
      current[userId] = userName;
      typingUsersByContact = {...typingUsersByContact, contactId: current};
      _typingTimers[timerKey] = Timer(const Duration(seconds: 5), () {
        final next = Map<String, String>.from(typingUsersByContact[contactId] ?? {});
        next.remove(userId);
        if (next.isEmpty) {
          final updated = Map<String, Map<String, String>>.from(typingUsersByContact);
          updated.remove(contactId);
          typingUsersByContact = updated;
        } else {
          typingUsersByContact = {...typingUsersByContact, contactId: next};
        }
        if (contactId == 'ai-1') isAiTyping = false;
        notifyListeners();
      });
    } else {
      current.remove(userId);
      if (current.isEmpty) {
        final updated = Map<String, Map<String, String>>.from(typingUsersByContact);
        updated.remove(contactId);
        typingUsersByContact = updated;
      } else {
        typingUsersByContact = {...typingUsersByContact, contactId: current};
      }
    }
    notifyListeners();
  }

  Future<UserProfile?> register({
    required String firstName,
    required String lastName,
  }) async {
    authError = null;
    loading = true;
    notifyListeners();

    try {
      final result = await api.register(firstName: firstName, lastName: lastName);
      sessionToken = result.token;
      currentUser = result.user;
      if (result.user.privacy != null) {
        privacy = result.user.privacy!;
        await storage.savePrivacy(privacy);
      }
      _hasCompletedInitialSync = false;
      _knownMessageIds.clear();
      _clearedBefore = {};
      api.setToken(sessionToken);
      await storage.saveToken(sessionToken);
      await storage.saveUser(currentUser);
      await syncFromServer(silent: true);
      unawaited(ws.connect(sessionToken!));
      _startFallbackPolling();
      await NotificationService.instance.requestNotificationPermission();
      return result.user;
    } catch (e) {
      authError = e.toString();
      return null;
    } finally {
      loading = false;
      notifyListeners();
    }
  }

  Future<bool> login({required String id, required String password}) async {
    authError = null;
    loading = true;
    notifyListeners();

    try {
      final result = await api.login(id: id, password: password);
      sessionToken = result.token;
      currentUser = result.user;
      if (result.user.privacy != null) {
        privacy = result.user.privacy!;
        await storage.savePrivacy(privacy);
      }
      _hasCompletedInitialSync = false;
      _knownMessageIds.clear();
      _clearedBefore = {};
      api.setToken(sessionToken);
      await storage.saveToken(sessionToken);
      await storage.saveUser(currentUser);
      await syncFromServer(silent: true);
      unawaited(ws.connect(sessionToken!));
      _startFallbackPolling();
      await NotificationService.instance.requestNotificationPermission();
      return true;
    } catch (e) {
      authError = e.toString();
      return false;
    } finally {
      loading = false;
      notifyListeners();
    }
  }

  Future<void> _handleSessionExpired() async {
    _syncTimer?.cancel();
    _syncTimer = null;
    for (final t in _typingTimers.values) {
      t.cancel();
    }
    _typingTimers.clear();
    typingUsersByContact = {};
    await ws.disconnect();
    api.setToken(null);
    sessionToken = null;
    currentUser = null;
    contacts = [];
    messagesByContact = {};
    hasMoreByContact = {};
    statuses = [];
    calls = [];
    _knownMessageIds.clear();
    _clearedBefore = {};
    _hasCompletedInitialSync = false;
    authError = 'نشست شما منقضی شده است. لطفاً دوباره وارد شوید.';
    await storage.clearUserSessionData();
    notifyListeners();
  }

  Future<void> logout() async {
    _syncTimer?.cancel();
    _syncTimer = null;
    for (final t in _typingTimers.values) {
      t.cancel();
    }
    _typingTimers.clear();
    typingUsersByContact = {};
    await ws.disconnect();
    await api.logout();
    api.setToken(null);
    sessionToken = null;
    currentUser = null;
    contacts = [];
    messagesByContact = {};
    hasMoreByContact = {};
    statuses = [];
    calls = [];
    _knownMessageIds.clear();
    _clearedBefore = {};
    _hasCompletedInitialSync = false;
    aiError = null;
    actionError = null;
    authError = null;
    await storage.clearUserSessionData();
    notifyListeners();
  }

  Future<void> syncFromServer({bool silent = false}) async {
    if (sessionToken == null || currentUser == null) return;
    if (!silent) {
      loading = true;
      notifyListeners();
    }

    try {
      final synced = await api.syncAll(fallbackPassword: currentUser!.password);
      currentUser = synced.user;
      if (synced.user.privacy != null) {
        privacy = synced.user.privacy!;
        await storage.savePrivacy(privacy);
      }
      contacts = synced.contacts;

      final allClearTs = _clearedBefore['__all__'] ?? 0;
      final grouped = <String, List<ChatMessage>>{};
      final newlyDeliveredIds = <String>[];

      for (final msg in synced.messages) {
        final contactClearTs = _clearedBefore[msg.contactId] ?? 0;
        final minTs = allClearTs > contactClearTs ? allClearTs : contactClearTs;
        final isNew = !_knownMessageIds.contains(msg.id);
        _knownMessageIds.add(msg.id);

        if (msg.timestamp <= minTs) {
          continue;
        }

        grouped.putIfAbsent(msg.contactId, () => []).add(msg);
        if (msg.senderId != currentUser!.id1 &&
            !msg.isSystem &&
            !msg.deliveredTo.contains(currentUser!.id1)) {
          newlyDeliveredIds.add(msg.id);
        }

        final senderContact = contacts.where((c) => c.id == msg.contactId).firstOrNull;
        final isViewing = _isForeground && _activeChatContactId == msg.contactId;

        if (_hasCompletedInitialSync &&
            isNew &&
            msg.senderId != currentUser!.id1 &&
            !msg.isSystem &&
            !isViewing &&
            !(senderContact?.muted ?? false) &&
            privacy.notificationsEnabled) {
          unawaited(
            NotificationService.instance.showMessageNotification(
              title: senderContact?.name ?? 'پیام جدید',
              body: msg.text.isNotEmpty
                  ? msg.text
                  : (msg.attachment?.type == 'audio'
                      ? '🎤 پیام صوتی'
                      : msg.attachment?.type == 'video'
                          ? '🎬 ویدیو'
                          : 'فایل پیوست جدید'),
            ),
          );
        }
      }

      // Preserve any local failed messages so user can still tap retry
      for (final entry in messagesByContact.entries) {
        final failed = entry.value.where((m) => m.isFailed).toList();
        if (failed.isNotEmpty) {
          grouped.putIfAbsent(entry.key, () => []).addAll(failed);
        }
      }

      _hasCompletedInitialSync = true;
      for (final list in grouped.values) {
        list.sort((a, b) => a.timestamp.compareTo(b.timestamp));
      }

      messagesByContact = grouped;
      statuses = synced.statuses;
      calls = synced.calls;

      if (newlyDeliveredIds.isNotEmpty && ws.isConnected) {
        ws.sendEvent('message:delivered', {'messageIds': newlyDeliveredIds});
      }
      if (_isForeground && _activeChatContactId != null) {
        markChatAsRead(_activeChatContactId!);
      }

      await storage.saveUser(currentUser);
      await storage.saveContacts(contacts);
      await storage.saveMessages(messagesByContact);
      await storage.saveStatuses(statuses);
      await storage.saveCalls(calls);
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return;
      }
      if (!silent) {
        actionError = e.message;
      }
    } catch (e) {
      if (!silent) {
        actionError = 'خطا در همگام‌سازی با سرور';
        debugPrint('Sync failed: $e');
      }
    } finally {
      if (!silent) loading = false;
      notifyListeners();
    }
  }

  Future<bool> loadOlderMessages(String contactId) async {
    if (loadingOlderMessages || currentUser == null) return false;
    final currentList = messagesByContact[contactId] ?? const [];
    final nonFailed = currentList.where((m) => !m.isFailed).toList();
    final oldestTs = nonFailed.isNotEmpty ? nonFailed.first.timestamp : null;

    loadingOlderMessages = true;
    notifyListeners();
    try {
      final page = await api.fetchMessagesPage(
        contactId: contactId,
        before: oldestTs,
        limit: 40,
      );
      hasMoreByContact = {...hasMoreByContact, contactId: page.hasMore};
      if (page.messages.isNotEmpty) {
        final existingById = {for (final m in currentList) m.id: m};
        for (final m in page.messages) {
          _knownMessageIds.add(m.id);
          existingById[m.id] = m;
        }
        final merged = existingById.values.toList()
          ..sort((a, b) => a.timestamp.compareTo(b.timestamp));
        messagesByContact = {...messagesByContact, contactId: merged};
        await storage.saveMessages(messagesByContact);
      }
      return page.messages.isNotEmpty;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
      }
      return false;
    } catch (_) {
      return false;
    } finally {
      loadingOlderMessages = false;
      notifyListeners();
    }
  }

  Future<List<ChatMessage>> searchConversationMessages(String contactId, String query) async {
    final trimmed = query.trim();
    if (trimmed.isEmpty) return const [];
    try {
      return await api.searchConversationMessages(contactId: contactId, query: trimmed);
    } catch (_) {
      final q = trimmed.toLowerCase();
      return (messagesByContact[contactId] ?? const [])
          .where((m) => m.text.toLowerCase().contains(q))
          .toList();
    }
  }

  Future<ChatContact?> addOrOpenContact(String id1, {String? name}) async {
    final existing = contacts.where((c) => c.id1 == id1 || c.id2 == id1).firstOrNull;
    if (existing != null) return existing;

    actionError = null;
    try {
      final created = await api.addContact(id1: id1, name: name);
      contacts = [created, ...contacts];
      ws.sendEvent('room:join', {'roomType': 'dm', 'targetId': created.id1 ?? id1});
      await storage.saveContacts(contacts);
      notifyListeners();
      return created;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return null;
      }
      actionError = e.message;
      notifyListeners();
      return null;
    } catch (_) {
      actionError = 'خطا در افزودن مخاطب';
      notifyListeners();
      return null;
    }
  }

  Future<String?> addGroupMember(String groupId, String id1) async {
    try {
      final updatedContact = await api.addGroupMember(groupId: groupId, id1: id1);
      final existing = contacts.where((c) => c.id == groupId).firstOrNull;
      final merged = existing != null ? updatedContact.copyWith(muted: existing.muted) : updatedContact;
      contacts = contacts.map((c) => c.id == groupId ? merged : c).toList();
      await storage.saveContacts(contacts);
      notifyListeners();
      return null;
    } catch (e) {
      return e.toString();
    }
  }

  Future<String?> removeGroupMember(String groupId, String memberId) async {
    try {
      final updatedContact = await api.removeGroupMember(groupId: groupId, memberId: memberId);
      if (memberId == currentUser?.id1) {
        contacts = contacts.where((c) => c.id != groupId).toList();
        final nextMsgs = Map<String, List<ChatMessage>>.from(messagesByContact);
        nextMsgs.remove(groupId);
        messagesByContact = nextMsgs;
        await storage.saveMessages(messagesByContact);
      } else {
        final existing = contacts.where((c) => c.id == groupId).firstOrNull;
        final merged = existing != null ? updatedContact.copyWith(muted: existing.muted) : updatedContact;
        contacts = contacts.map((c) => c.id == groupId ? merged : c).toList();
      }
      await storage.saveContacts(contacts);
      notifyListeners();
      return null;
    } catch (e) {
      return e.toString();
    }
  }

  Future<void> _mergeUpdatedGroup(ChatContact updatedContact) async {
    final existing = contacts.where((c) => c.id == updatedContact.id).firstOrNull;
    final merged = existing != null ? updatedContact.copyWith(muted: existing.muted) : updatedContact;
    if (existing != null) {
      contacts = contacts.map((c) => c.id == updatedContact.id ? merged : c).toList();
    } else {
      contacts = [merged, ...contacts];
    }
    await storage.saveContacts(contacts);
    notifyListeners();
  }

  Future<String?> setGroupAdmin({
    required String groupId,
    required String memberId,
    required bool promote,
    AdminPermissions? permissions,
  }) async {
    try {
      final updatedContact = await api.setGroupAdmin(
        groupId: groupId,
        id1: memberId,
        action: promote ? 'promote' : 'demote',
        permissions: permissions,
      );
      await _mergeUpdatedGroup(updatedContact);
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (e) {
      return e.toString();
    }
  }

  Future<String?> transferOwnership({
    required String groupId,
    required String newOwnerId,
    bool keepPreviousOwnerAsAdmin = true,
  }) async {
    try {
      final updatedContact = await api.transferOwnership(
        groupId: groupId,
        newOwnerId: newOwnerId,
        keepPreviousOwnerAsAdmin: keepPreviousOwnerAsAdmin,
      );
      await _mergeUpdatedGroup(updatedContact);
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (e) {
      return e.toString();
    }
  }

  Future<String?> updateAdminPermissions({
    required String groupId,
    required String memberId,
    required AdminPermissions permissions,
  }) async {
    try {
      final updatedContact = await api.updateAdminPermissions(
        groupId: groupId,
        memberId: memberId,
        permissions: permissions,
      );
      await _mergeUpdatedGroup(updatedContact);
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (e) {
      return e.toString();
    }
  }

  Future<String?> updateGroupRestrictions({
    required String groupId,
    required GroupRestrictions restrictions,
  }) async {
    try {
      final updatedContact = await api.updateGroupRestrictions(
        groupId: groupId,
        restrictions: restrictions,
      );
      await _mergeUpdatedGroup(updatedContact);
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (e) {
      return e.toString();
    }
  }

  Future<String?> restrictGroupMember({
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
    try {
      final updatedContact = await api.restrictGroupMember(
        groupId: groupId,
        memberId: memberId,
        clear: clear,
        sendMessages: sendMessages,
        sendMedia: sendMedia,
        sendVoice: sendVoice,
        sendFiles: sendFiles,
        sendLinks: sendLinks,
        durationMinutes: durationMinutes,
        reason: reason,
      );
      await _mergeUpdatedGroup(updatedContact);
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (e) {
      return e.toString();
    }
  }

  Future<String?> banGroupMember({
    required String groupId,
    required String memberId,
    String? reason,
  }) async {
    try {
      final updatedContact = await api.banGroupMember(
        groupId: groupId,
        memberId: memberId,
        reason: reason,
      );
      await _mergeUpdatedGroup(updatedContact);
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (e) {
      return e.toString();
    }
  }

  Future<String?> unbanGroupMember({
    required String groupId,
    required String memberId,
    bool reinvite = false,
  }) async {
    try {
      final updatedContact = await api.unbanGroupMember(
        groupId: groupId,
        memberId: memberId,
        reinvite: reinvite,
      );
      await _mergeUpdatedGroup(updatedContact);
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (e) {
      return e.toString();
    }
  }

  Future<List<GroupAuditEntry>> fetchGroupAuditLogs(String groupId) async {
    try {
      final logs = await api.fetchGroupAuditLogs(groupId);
      contacts = contacts
          .map((c) => c.id == groupId ? c.copyWith(auditLogs: logs) : c)
          .toList();
      await storage.saveContacts(contacts);
      notifyListeners();
      return logs;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
      }
      rethrow;
    }
  }

  Future<String?> deleteGroup(String groupId) async {
    try {
      await api.deleteGroup(groupId);
      contacts = contacts.where((c) => c.id != groupId).toList();
      final nextMsgs = Map<String, List<ChatMessage>>.from(messagesByContact);
      nextMsgs.remove(groupId);
      messagesByContact = nextMsgs;
      if (_activeChatContactId == groupId) {
        _activeChatContactId = null;
      }
      await storage.saveContacts(contacts);
      await storage.saveMessages(messagesByContact);
      notifyListeners();
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (e) {
      return e.toString();
    }
  }

  Future<String?> createInviteLink({required String groupId, int? expiresInHours}) async {
    try {
      final updatedContact = await api.createGroupInvite(
        groupId: groupId,
        expiresInHours: expiresInHours,
      );
      final existing = contacts.where((c) => c.id == groupId).firstOrNull;
      final merged = existing != null ? updatedContact.copyWith(muted: existing.muted) : updatedContact;
      contacts = contacts.map((c) => c.id == groupId ? merged : c).toList();
      await storage.saveContacts(contacts);
      notifyListeners();
      return null;
    } catch (e) {
      return e.toString();
    }
  }

  Future<String?> revokeInviteLink(String groupId) async {
    try {
      final updatedContact = await api.revokeGroupInvite(groupId);
      final existing = contacts.where((c) => c.id == groupId).firstOrNull;
      final merged = existing != null ? updatedContact.copyWith(muted: existing.muted) : updatedContact;
      contacts = contacts.map((c) => c.id == groupId ? merged : c).toList();
      await storage.saveContacts(contacts);
      notifyListeners();
      return null;
    } catch (e) {
      return e.toString();
    }
  }

  Future<ChatContact?> joinGroupByInvite(String code) async {
    actionError = null;
    try {
      final joined = await api.joinGroupByInvite(code);
      if (contacts.any((c) => c.id == joined.id)) {
        contacts = contacts.map((c) => c.id == joined.id ? joined : c).toList();
      } else {
        contacts = [joined, ...contacts];
      }
      ws.sendEvent('room:join', {'roomType': 'group', 'targetId': joined.id});
      await storage.saveContacts(contacts);
      await syncFromServer(silent: true);
      notifyListeners();
      return joined;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return null;
      }
      actionError = e.message;
      notifyListeners();
      return null;
    } catch (_) {
      actionError = 'خطا در عضویت با لینک دعوت';
      notifyListeners();
      return null;
    }
  }

  Future<String?> uploadGroupAvatar({
    required String groupId,
    required Uint8List bytes,
    String mimeType = 'image/png',
  }) async {
    try {
      final result = await api.uploadGroupAvatar(
        groupId: groupId,
        bytes: bytes,
        mimeType: mimeType,
      );
      final existing = contacts.where((c) => c.id == groupId).firstOrNull;
      final merged = existing != null ? result.contact.copyWith(muted: existing.muted) : result.contact;
      contacts = contacts.map((c) => c.id == groupId ? merged : c).toList();
      await storage.saveContacts(contacts);
      notifyListeners();
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (_) {
      return 'خطا در بارگذاری تصویر گروه';
    }
  }

  Future<String?> updateGroup({
    required String groupId,
    String? name,
    String? description,
    String? avatar,
  }) async {
    try {
      final updated = await api.updateGroup(
        groupId: groupId,
        name: name,
        description: description,
        avatar: avatar,
      );
      final existing = contacts.where((c) => c.id == groupId).firstOrNull;
      final merged = existing != null ? updated.copyWith(muted: existing.muted) : updated;
      contacts = contacts.map((c) => c.id == groupId ? merged : c).toList();
      await storage.saveContacts(contacts);
      notifyListeners();
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (e) {
      return e.toString();
    }
  }

  Future<ChatContact?> createGroupOrChannel({
    required String name,
    String description = '',
    required String kind,
    required List<String> memberIds,
  }) async {
    actionError = null;
    try {
      final created = await api.createGroupOrChannel(
        name: name,
        description: description,
        kind: kind,
        memberIds: memberIds,
      );
      if (!contacts.any((c) => c.id == created.id)) {
        contacts = [created, ...contacts];
      }
      await storage.saveContacts(contacts);
      notifyListeners();
      return created;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return null;
      }
      actionError = e.message;
      notifyListeners();
      return null;
    } catch (_) {
      actionError = 'خطا در ایجاد گروه یا کانال';
      notifyListeners();
      return null;
    }
  }

  Future<void> toggleBlock(String contactId) async {
    actionError = null;
    try {
      final blocked = await api.toggleBlock(contactId);
      contacts = contacts
          .map((c) => c.id == contactId ? c.copyWith(blocked: blocked) : c)
          .toList();
      await storage.saveContacts(contacts);
      notifyListeners();
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return;
      }
      actionError = e.message;
      notifyListeners();
    } catch (_) {
      actionError = 'خطا در تغییر وضعیت مسدودی';
      notifyListeners();
    }
  }

  Future<void> toggleMuteChat(String contactId) async {
    final target = contacts.where((c) => c.id == contactId).firstOrNull;
    if (target == null) return;
    final nextMuted = !target.muted;
    try {
      final confirmed = await api.toggleMuteChat(contactId: contactId, muted: nextMuted);
      contacts = contacts
          .map((c) => c.id == contactId ? c.copyWith(muted: confirmed) : c)
          .toList();
      await storage.saveContacts(contacts);
      notifyListeners();
    } catch (e) {
      actionError = e.toString();
      notifyListeners();
    }
  }

  Future<String?> sendMessage({
    required ChatContact contact,
    required String text,
    ChatAttachment? attachment,
    Uint8List? mediaBytes,
    String? mediaMime,
    ChatMessage? replyToMessage,
    ReplyPreview? replyToPreview,
  }) async {
    if (currentUser == null) return 'لطفاً وارد شوید.';
    if (text.trim().isEmpty && attachment == null && mediaBytes == null) return null;

    aiError = null;
    actionError = null;
    if (contact.id == 'ai-1') {
      isAiTyping = true;
    }
    notifyListeners();

    ChatAttachment? resolvedAttachment = attachment;
    final tempId = 'tmp-${DateTime.now().microsecondsSinceEpoch}';
    final effectiveReplyId = replyToMessage?.id ?? replyToPreview?.messageId;

    try {
      if (mediaBytes != null && attachment != null) {
        final uploaded = await api.uploadMediaBytes(
          bytes: mediaBytes,
          mimeType: mediaMime ?? 'application/octet-stream',
          fileName: attachment.name,
          requireImage: attachment.type == 'image',
        );
        resolvedAttachment = ChatAttachment(
          type: attachment.type,
          name: attachment.name,
          url: uploaded.url,
          size: uploaded.size,
          durationMs: attachment.durationMs,
        );
      }

      final canUseWs = ws.isConnected &&
          (resolvedAttachment == null || resolvedAttachment.url.length <= 1500000);
      if (canUseWs) {
        final completer = Completer<String?>();
        _pendingSendCompleters[tempId] = completer;

        final sent = ws.sendEvent('message:send', {
          'clientTempId': tempId,
          'contactId': contact.id,
          'text': text.trim(),
          if (resolvedAttachment != null) 'attachment': resolvedAttachment.toJson(),
          if (effectiveReplyId != null) 'replyToId': effectiveReplyId,
        });

        if (sent) {
          try {
            final wsErr = await completer.future.timeout(const Duration(seconds: 6));
            if (contact.id != 'ai-1') {
              isAiTyping = false;
              notifyListeners();
            }
            if (wsErr != null && contact.id != 'ai-1') {
              _recordFailedMessage(
                contact: contact,
                tempId: tempId,
                text: text.trim(),
                attachment: resolvedAttachment,
                replyToMessage: replyToMessage,
                replyToPreview: replyToPreview,
              );
            }
            return wsErr;
          } on TimeoutException {
            _pendingSendCompleters.remove(tempId);
          }
        } else {
          _pendingSendCompleters.remove(tempId);
        }
      }

      final res = await api.sendMessage(
        contactId: contact.id,
        text: text.trim(),
        attachment: resolvedAttachment,
        replyToId: effectiveReplyId,
      );
      _knownMessageIds.add(res.message.id);
      final list = List<ChatMessage>.from(messagesByContact[contact.id] ?? []);
      if (!list.any((m) => m.id == res.message.id)) {
        list.add(res.message);
      }

      if (res.aiReply != null) {
        _knownMessageIds.add(res.aiReply!.id);
        if (!list.any((m) => m.id == res.aiReply!.id)) {
          list.add(res.aiReply!);
        }
      } else if (res.aiError != null) {
        aiError = res.aiError;
      }

      messagesByContact = {...messagesByContact, contact.id: list};
      await storage.saveMessages(messagesByContact);
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      if (contact.id == 'ai-1') {
        aiError = e.message;
      } else {
        actionError = e.message;
        _recordFailedMessage(
          contact: contact,
          tempId: tempId,
          text: text.trim(),
          attachment: resolvedAttachment ?? attachment,
          replyToMessage: replyToMessage,
          replyToPreview: replyToPreview,
        );
      }
      return e.message;
    } catch (e) {
      const err = 'خطا در ارسال پیام';
      if (contact.id == 'ai-1') {
        aiError = e.toString();
      } else {
        actionError = err;
        _recordFailedMessage(
          contact: contact,
          tempId: tempId,
          text: text.trim(),
          attachment: resolvedAttachment ?? attachment,
          replyToMessage: replyToMessage,
          replyToPreview: replyToPreview,
        );
      }
      return err;
    } finally {
      isAiTyping = false;
      notifyListeners();
    }
  }

  void _recordFailedMessage({
    required ChatContact contact,
    required String tempId,
    required String text,
    ChatAttachment? attachment,
    ChatMessage? replyToMessage,
    ReplyPreview? replyToPreview,
  }) {
    if (currentUser == null) return;
    final failed = ChatMessage(
      id: tempId,
      contactId: contact.id,
      senderId: currentUser!.id1,
      text: text,
      timestamp: DateTime.now().millisecondsSinceEpoch,
      attachment: attachment,
      replyTo: replyToPreview ??
          (replyToMessage != null
              ? ReplyPreview(
                  messageId: replyToMessage.id,
                  senderId: replyToMessage.senderId,
                  senderName: replyToMessage.senderId == currentUser!.id1 ? 'شما' : contact.name,
                  text: replyToMessage.text,
                  attachmentType: replyToMessage.attachment?.type,
                )
              : null),
      localStatus: 'failed',
    );
    final list = List<ChatMessage>.from(messagesByContact[contact.id] ?? const [])
      ..add(failed);
    messagesByContact = {...messagesByContact, contact.id: list};
  }

  Future<String?> retryFailedMessage(ChatContact contact, ChatMessage failedMsg) async {
    discardFailedMessage(contact.id, failedMsg.id);
    return sendMessage(
      contact: contact,
      text: failedMsg.text,
      attachment: failedMsg.attachment,
      replyToPreview: failedMsg.replyTo,
    );
  }

  void discardFailedMessage(String contactId, String tempId) {
    final list = (messagesByContact[contactId] ?? const [])
        .where((m) => m.id != tempId)
        .toList();
    messagesByContact = {...messagesByContact, contactId: list};
    notifyListeners();
  }

  Future<String?> forwardMessage({
    required ChatContact targetContact,
    required ChatMessage sourceMessage,
  }) async {
    if (currentUser == null) return 'لطفاً وارد شوید.';
    try {
      final res = await api.sendMessage(
        contactId: targetContact.id,
        text: '',
        forwardedFromMessageId: sourceMessage.id,
      );
      _knownMessageIds.add(res.message.id);
      final list = List<ChatMessage>.from(messagesByContact[targetContact.id] ?? []);
      if (!list.any((m) => m.id == res.message.id)) {
        list.add(res.message);
      }
      messagesByContact = {...messagesByContact, targetContact.id: list};
      await storage.saveMessages(messagesByContact);
      notifyListeners();
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (_) {
      return 'خطا در فوروارد پیام';
    }
  }

  Future<String?> editMessage(String contactId, String messageId, String newText) async {
    final trimmed = newText.trim();
    if (trimmed.isEmpty) return 'متن پیام نمی‌تواند خالی باشد.';
    if (ws.isConnected &&
        ws.sendEvent('message:update', {'messageId': messageId, 'text': trimmed})) {
      return null;
    }
    try {
      final updated = await api.updateMessageText(
        messageId: messageId,
        text: trimmed,
        contactId: contactId,
      );
      final list = (messagesByContact[contactId] ?? [])
          .map((m) => m.id == messageId ? updated : m)
          .toList();
      messagesByContact = {...messagesByContact, contactId: list};
      await storage.saveMessages(messagesByContact);
      notifyListeners();
      return null;
    } catch (e) {
      return e.toString();
    }
  }

  Future<void> toggleReaction(String contactId, String messageId, String emoji) async {
    if (ws.isConnected &&
        ws.sendEvent('message:react', {'messageId': messageId, 'emoji': emoji})) {
      return;
    }
    try {
      final reactions = await api.reactMessage(messageId: messageId, emoji: emoji);
      final list = (messagesByContact[contactId] ?? [])
          .map((m) => m.id == messageId ? m.copyWith(reactions: reactions) : m)
          .toList();
      messagesByContact = {...messagesByContact, contactId: list};
      await storage.saveMessages(messagesByContact);
      notifyListeners();
    } catch (e) {
      actionError = e.toString();
      notifyListeners();
    }
  }

  Future<String?> pinMessage(String contactId, String? messageId) async {
    try {
      final pinnedId = await api.pinMessage(contactId: contactId, messageId: messageId);
      contacts = contacts
          .map((c) => c.id == contactId
              ? c.copyWith(pinnedMessageId: pinnedId, clearPinnedMessageId: pinnedId == null)
              : c)
          .toList();
      await storage.saveContacts(contacts);
      notifyListeners();
      return null;
    } on ApiException catch (e) {
      return e.message;
    } catch (_) {
      return 'خطا در سنجاق کردن پیام';
    }
  }

  Future<String?> createPoll({
    required String groupId,
    required String question,
    required List<String> options,
    bool multipleChoice = false,
  }) async {
    try {
      final msg = await api.createPoll(
        groupId: groupId,
        question: question,
        options: options,
        multipleChoice: multipleChoice,
      );
      _knownMessageIds.add(msg.id);
      final list = List<ChatMessage>.from(messagesByContact[groupId] ?? []);
      if (!list.any((m) => m.id == msg.id)) {
        list.add(msg);
      }
      messagesByContact = {...messagesByContact, groupId: list};
      await storage.saveMessages(messagesByContact);
      notifyListeners();
      return null;
    } on ApiException catch (e) {
      return e.message;
    } catch (_) {
      return 'خطا در ایجاد نظرسنجی';
    }
  }

  Future<String?> votePoll({
    required String contactId,
    required String messageId,
    required List<String> optionIds,
  }) async {
    try {
      final updatedPoll = await api.votePoll(messageId: messageId, optionIds: optionIds);
      final list = (messagesByContact[contactId] ?? [])
          .map((m) => m.id == messageId ? m.copyWith(poll: updatedPoll) : m)
          .toList();
      messagesByContact = {...messagesByContact, contactId: list};
      await storage.saveMessages(messagesByContact);
      notifyListeners();
      return null;
    } on ApiException catch (e) {
      return e.message;
    } catch (_) {
      return 'خطا در ثبت رأی';
    }
  }

  Future<String?> closePoll({
    required String contactId,
    required String messageId,
  }) async {
    try {
      final updatedPoll = await api.closePoll(messageId);
      final list = (messagesByContact[contactId] ?? [])
          .map((m) => m.id == messageId ? m.copyWith(poll: updatedPoll) : m)
          .toList();
      messagesByContact = {...messagesByContact, contactId: list};
      await storage.saveMessages(messagesByContact);
      notifyListeners();
      return null;
    } on ApiException catch (e) {
      return e.message;
    } catch (_) {
      return 'خطا در بستن نظرسنجی';
    }
  }

  Future<void> retryAiReply() async {
    if (currentUser == null) return;
    final list = List<ChatMessage>.from(messagesByContact['ai-1'] ?? []);
    if (list.isEmpty) return;

    isAiTyping = true;
    aiError = null;
    notifyListeners();

    try {
      final history = list
          .map((m) => {
                'role': m.senderId == currentUser!.id1 ? 'user' : 'model',
                'parts': [
                  {'text': m.text.isNotEmpty ? m.text : '[پیوست]'}
                ],
              })
          .toList();
      final replyText = await api.retryAiChat(history);
      final aiMsg = ChatMessage(
        id: 'ai-${DateTime.now().millisecondsSinceEpoch}',
        contactId: 'ai-1',
        senderId: 'ai-1',
        text: replyText,
        timestamp: DateTime.now().millisecondsSinceEpoch,
      );
      _knownMessageIds.add(aiMsg.id);
      list.add(aiMsg);
      messagesByContact = {...messagesByContact, 'ai-1': list};
      await storage.saveMessages(messagesByContact);
    } catch (e) {
      aiError = e.toString();
    } finally {
      isAiTyping = false;
      notifyListeners();
    }
  }

  Future<void> toggleStar(String contactId, String messageId) async {
    if (ws.isConnected && ws.sendEvent('message:star', {'messageId': messageId})) {
      return;
    }
    try {
      final starred = await api.toggleStarMessage(messageId);
      final list = (messagesByContact[contactId] ?? [])
          .map((m) => m.id == messageId ? m.copyWith(starred: starred) : m)
          .toList();
      messagesByContact = {...messagesByContact, contactId: list};
      await storage.saveMessages(messagesByContact);
      notifyListeners();
    } catch (e) {
      actionError = e.toString();
      notifyListeners();
    }
  }

  Future<String?> deleteMessage(
    String contactId,
    String messageId, {
    String scope = 'everyone',
  }) async {
    if (ws.isConnected &&
        ws.sendEvent('message:delete', {'messageId': messageId, 'scope': scope})) {
      return null;
    }
    try {
      await api.deleteMessage(messageId, scope: scope);
      final list = (messagesByContact[contactId] ?? []).where((m) => m.id != messageId).toList();
      messagesByContact = {...messagesByContact, contactId: list};
      await storage.saveMessages(messagesByContact);
      notifyListeners();
      return null;
    } catch (e) {
      actionError = e.toString();
      notifyListeners();
      return e.toString();
    }
  }

  Future<void> clearLocalChat(String contactId) async {
    _clearedBefore[contactId] = DateTime.now().millisecondsSinceEpoch;
    messagesByContact = {...messagesByContact, contactId: []};
    await storage.saveClearedBefore(_clearedBefore);
    await storage.saveMessages(messagesByContact);
    notifyListeners();
  }

  Future<void> clearAllLocalChats() async {
    _clearedBefore['__all__'] = DateTime.now().millisecondsSinceEpoch;
    messagesByContact = {};
    await storage.saveClearedBefore(_clearedBefore);
    await storage.saveMessages(messagesByContact);
    notifyListeners();
  }

  Future<String?> publishStatus({
    String? text,
    String? imageUrl,
    Uint8List? imageBytes,
    String imageMime = 'image/jpeg',
    String imageFileName = 'status.jpg',
    String bgColor = '#075E54',
  }) async {
    try {
      String? resolvedImageUrl = imageUrl;
      if (imageBytes != null && imageBytes.isNotEmpty) {
        final uploaded = await api.uploadMediaBytes(
          bytes: imageBytes,
          mimeType: imageMime,
          fileName: imageFileName,
          requireImage: true,
        );
        resolvedImageUrl = uploaded.url;
      }
      final item = await api.publishStatus(
        text: text,
        imageUrl: resolvedImageUrl,
        bgColor: bgColor,
      );
      statuses = [item, ...statuses];
      await storage.saveStatuses(statuses);
      notifyListeners();
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (_) {
      return 'خطا در انتشار وضعیت';
    }
  }

  Future<void> deleteStatus(String statusId) async {
    try {
      await api.deleteStatus(statusId);
      statuses = statuses.where((s) => s.id != statusId).toList();
      await storage.saveStatuses(statuses);
      notifyListeners();
    } catch (e) {
      actionError = e.toString();
      notifyListeners();
    }
  }

  Future<void> logCall({
    required ChatContact contact,
    required String type,
    required int durationSeconds,
  }) async {
    try {
      final record = await api.logCall(
        contact: contact,
        type: type,
        durationSeconds: durationSeconds,
      );
      calls = [record, ...calls];
      await storage.saveCalls(calls);
      notifyListeners();
    } catch (_) {}
  }

  Future<void> clearCalls() async {
    try {
      await api.clearCallHistory();
      calls = [];
      await storage.saveCalls(calls);
      notifyListeners();
    } catch (e) {
      actionError = e.toString();
      notifyListeners();
    }
  }

  Future<String?> updateAccount({
    required String firstName,
    required String lastName,
    required String avatar,
  }) async {
    if (currentUser == null) return 'کاربر وارد نشده است.';
    try {
      final updated = await api.updateAccount(
        firstName: firstName,
        lastName: lastName,
        avatar: avatar,
        password: currentUser!.password,
      );
      currentUser = updated;
      await storage.saveUser(updated);
      notifyListeners();
      return null;
    } on ApiException catch (e) {
      if (e.statusCode == 401) {
        await _handleSessionExpired();
        return 'نشست شما منقضی شده است.';
      }
      return e.message;
    } catch (_) {
      return 'خطا در به‌روزرسانی حساب کاربری';
    }
  }

  Future<void> updatePrivacy(PrivacySettings next) async {
    privacy = next;
    if (currentUser != null) {
      currentUser = currentUser!.copyWith(privacy: next);
      await storage.saveUser(currentUser);
    }
    await storage.savePrivacy(next);
    notifyListeners();

    final sentViaWs = ws.sendEvent('account:privacy', next.toJson());
    if (!sentViaWs && currentUser != null) {
      try {
        await api.updateAccount(
          firstName: currentUser!.firstName,
          lastName: currentUser!.lastName,
          avatar: currentUser!.avatar,
          password: currentUser!.password,
          privacy: next,
        );
      } catch (_) {}
    }
  }

  @override
  void dispose() {
    _syncTimer?.cancel();
    for (final t in _typingTimers.values) {
      t.cancel();
    }
    _typingTimers.clear();
    unawaited(_wsEventSub?.cancel());
    unawaited(_wsStateSub?.cancel());
    unawaited(ws.dispose());
    api.dispose();
    super.dispose();
  }
}
