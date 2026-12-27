import 'dart:convert';

class UserProfile {
  final String firstName;
  final String lastName;
  final String id1;
  final String id2;
  final String password;
  final String avatar;
  final PrivacySettings? privacy;

  const UserProfile({
    required this.firstName,
    required this.lastName,
    required this.id1,
    required this.id2,
    required this.password,
    required this.avatar,
    this.privacy,
  });

  String get fullName => '$firstName $lastName'.trim();

  UserProfile copyWith({
    String? firstName,
    String? lastName,
    String? avatar,
    String? password,
    PrivacySettings? privacy,
  }) {
    return UserProfile(
      firstName: firstName ?? this.firstName,
      lastName: lastName ?? this.lastName,
      id1: id1,
      id2: id2,
      password: password ?? this.password,
      avatar: avatar ?? this.avatar,
      privacy: privacy ?? this.privacy,
    );
  }

  factory UserProfile.fromJson(Map<String, dynamic> json, {String? fallbackPassword}) {
    return UserProfile(
      firstName: (json['firstName'] ?? '') as String,
      lastName: (json['lastName'] ?? '') as String,
      id1: (json['id1'] ?? '') as String,
      id2: (json['id2'] ?? '') as String,
      password: (json['password'] as String?) ?? fallbackPassword ?? '',
      avatar: (json['avatar'] ?? 'https://picsum.photos/seed/user/200') as String,
      privacy: json['privacy'] is Map<String, dynamic>
          ? PrivacySettings.fromJson(json['privacy'] as Map<String, dynamic>)
          : null,
    );
  }

  Map<String, dynamic> toJson() => {
        'firstName': firstName,
        'lastName': lastName,
        'id1': id1,
        'id2': id2,
        'password': password,
        'avatar': avatar,
        if (privacy != null) 'privacy': privacy!.toJson(),
      };
}

class ChatAttachment {
  final String type; // 'image' | 'video' | 'audio' | 'file'
  final String name;
  final String url;
  final int? size;
  final int? durationMs;

  const ChatAttachment({
    required this.type,
    required this.name,
    required this.url,
    this.size,
    this.durationMs,
  });

  factory ChatAttachment.fromJson(Map<String, dynamic> json) {
    return ChatAttachment(
      type: (json['type'] ?? 'file') as String,
      name: (json['name'] ?? 'file') as String,
      url: (json['url'] ?? '') as String,
      size: json['size'] is num ? (json['size'] as num).toInt() : null,
      durationMs: json['durationMs'] is num ? (json['durationMs'] as num).toInt() : null,
    );
  }

  Map<String, dynamic> toJson() => {
        'type': type,
        'name': name,
        'url': url,
        if (size != null) 'size': size,
        if (durationMs != null) 'durationMs': durationMs,
      };
}

class ReplyPreview {
  final String messageId;
  final String senderId;
  final String senderName;
  final String text;
  final String? attachmentType;

  const ReplyPreview({
    required this.messageId,
    required this.senderId,
    required this.senderName,
    required this.text,
    this.attachmentType,
  });

  factory ReplyPreview.fromJson(Map<String, dynamic> json) {
    return ReplyPreview(
      messageId: (json['messageId'] ?? '') as String,
      senderId: (json['senderId'] ?? '') as String,
      senderName: (json['senderName'] ?? '') as String,
      text: (json['text'] ?? '') as String,
      attachmentType: json['attachmentType'] as String?,
    );
  }

  Map<String, dynamic> toJson() => {
        'messageId': messageId,
        'senderId': senderId,
        'senderName': senderName,
        'text': text,
        if (attachmentType != null) 'attachmentType': attachmentType,
      };
}

class PollOption {
  final String id;
  final String text;
  final List<String> votes;

  const PollOption({
    required this.id,
    required this.text,
    this.votes = const [],
  });

  factory PollOption.fromJson(Map<String, dynamic> json) {
    final rawVotes = json['votes'];
    return PollOption(
      id: (json['id'] ?? '') as String,
      text: (json['text'] ?? '') as String,
      votes: rawVotes is List ? rawVotes.map((e) => e.toString()).toList() : const [],
    );
  }

  Map<String, dynamic> toJson() => {
        'id': id,
        'text': text,
        'votes': votes,
      };
}

class PollData {
  final String question;
  final List<PollOption> options;
  final bool multipleChoice;
  final bool closed;

  const PollData({
    required this.question,
    required this.options,
    this.multipleChoice = false,
    this.closed = false,
  });

  int get totalVotes {
    final voters = <String>{};
    for (final o in options) {
      voters.addAll(o.votes);
    }
    return voters.length;
  }

  factory PollData.fromJson(Map<String, dynamic> json) {
    final rawOpts = json['options'];
    return PollData(
      question: (json['question'] ?? '') as String,
      options: rawOpts is List
          ? rawOpts
              .whereType<Map<String, dynamic>>()
              .map(PollOption.fromJson)
              .toList()
          : const [],
      multipleChoice: json['multipleChoice'] == true,
      closed: json['closed'] == true,
    );
  }

  Map<String, dynamic> toJson() => {
        'question': question,
        'options': options.map((o) => o.toJson()).toList(),
        'multipleChoice': multipleChoice,
        'closed': closed,
      };
}

class ChatMessage {
  final String id;
  final String contactId;
  final String senderId;
  final String text;
  final int timestamp;
  final bool starred;
  final ChatAttachment? attachment;
  final String status; // 'sent' | 'delivered' | 'read'
  final List<String> deliveredTo;
  final List<String> readBy;
  final int? editedAt;
  final ReplyPreview? replyTo;
  final String? forwardedFromName;
  final Map<String, List<String>> reactions;
  final PollData? poll;
  final String? systemType;
  final String? localStatus; // 'sending' | 'failed' | null

  const ChatMessage({
    required this.id,
    required this.contactId,
    required this.senderId,
    required this.text,
    required this.timestamp,
    this.starred = false,
    this.attachment,
    this.status = 'sent',
    this.deliveredTo = const [],
    this.readBy = const [],
    this.editedAt,
    this.replyTo,
    this.forwardedFromName,
    this.reactions = const {},
    this.poll,
    this.systemType,
    this.localStatus,
  });

  bool get isSystem => systemType == 'system' || senderId == 'system';
  bool get isFailed => localStatus == 'failed';

  ChatMessage copyWith({
    String? id,
    String? text,
    bool? starred,
    String? status,
    List<String>? deliveredTo,
    List<String>? readBy,
    int? editedAt,
    ReplyPreview? replyTo,
    Map<String, List<String>>? reactions,
    PollData? poll,
    String? localStatus,
    bool clearLocalStatus = false,
  }) {
    return ChatMessage(
      id: id ?? this.id,
      contactId: contactId,
      senderId: senderId,
      text: text ?? this.text,
      timestamp: timestamp,
      starred: starred ?? this.starred,
      attachment: attachment,
      status: status ?? this.status,
      deliveredTo: deliveredTo ?? this.deliveredTo,
      readBy: readBy ?? this.readBy,
      editedAt: editedAt ?? this.editedAt,
      replyTo: replyTo ?? this.replyTo,
      forwardedFromName: forwardedFromName,
      reactions: reactions ?? this.reactions,
      poll: poll ?? this.poll,
      systemType: systemType,
      localStatus: clearLocalStatus ? null : (localStatus ?? this.localStatus),
    );
  }

  factory ChatMessage.fromJson(Map<String, dynamic> json) {
    final rawDelivered = json['deliveredTo'];
    final rawRead = json['readBy'];
    final rawReactions = json['reactions'];
    final parsedReactions = <String, List<String>>{};
    if (rawReactions is Map) {
      rawReactions.forEach((k, v) {
        if (v is List) {
          parsedReactions[k.toString()] = v.map((e) => e.toString()).toList();
        }
      });
    }
    final forwarded = json['forwardedFrom'];
    String? forwardedName;
    if (forwarded is Map) {
      forwardedName = forwarded['senderName']?.toString();
    } else if (json['forwardedFromName'] is String) {
      forwardedName = json['forwardedFromName'] as String;
    }

    return ChatMessage(
      id: (json['id'] ?? '') as String,
      contactId: (json['contactId'] ?? '') as String,
      senderId: (json['senderId'] ?? '') as String,
      text: (json['text'] ?? '') as String,
      timestamp: (json['timestamp'] as num?)?.toInt() ?? DateTime.now().millisecondsSinceEpoch,
      starred: json['starred'] == true,
      attachment: json['attachment'] is Map<String, dynamic>
          ? ChatAttachment.fromJson(json['attachment'] as Map<String, dynamic>)
          : null,
      status: (json['status'] as String?) ?? 'sent',
      deliveredTo: rawDelivered is List ? rawDelivered.map((e) => e.toString()).toList() : const [],
      readBy: rawRead is List ? rawRead.map((e) => e.toString()).toList() : const [],
      editedAt: (json['editedAt'] as num?)?.toInt(),
      replyTo: json['replyTo'] is Map<String, dynamic>
          ? ReplyPreview.fromJson(json['replyTo'] as Map<String, dynamic>)
          : null,
      forwardedFromName: forwardedName,
      reactions: parsedReactions,
      poll: json['poll'] is Map<String, dynamic>
          ? PollData.fromJson(json['poll'] as Map<String, dynamic>)
          : null,
      systemType: json['systemType'] as String?,
      localStatus: json['localStatus'] as String?,
    );
  }

  Map<String, dynamic> toJson() => {
        'id': id,
        'contactId': contactId,
        'senderId': senderId,
        'text': text,
        'timestamp': timestamp,
        'starred': starred,
        if (attachment != null) 'attachment': attachment!.toJson(),
        'status': status,
        'deliveredTo': deliveredTo,
        'readBy': readBy,
        if (editedAt != null) 'editedAt': editedAt,
        if (replyTo != null) 'replyTo': replyTo!.toJson(),
        if (forwardedFromName != null) 'forwardedFrom': {'senderName': forwardedFromName},
        if (reactions.isNotEmpty) 'reactions': reactions,
        if (poll != null) 'poll': poll!.toJson(),
        if (systemType != null) 'systemType': systemType,
        if (localStatus != null) 'localStatus': localStatus,
      };
}

class AdminPermissions {
  final bool addMembers;
  final bool removeMembers;
  final bool inviteUsers;
  final bool manageInviteLinks;
  final bool changeName;
  final bool changeAvatar;
  final bool editDescription;
  final bool pinMessages;
  final bool deleteMessages;
  final bool managePolls;
  final bool restrictMembers;
  final bool manageAdmins;

  const AdminPermissions({
    this.addMembers = false,
    this.removeMembers = false,
    this.inviteUsers = false,
    this.manageInviteLinks = false,
    this.changeName = false,
    this.changeAvatar = false,
    this.editDescription = false,
    this.pinMessages = false,
    this.deleteMessages = false,
    this.managePolls = false,
    this.restrictMembers = false,
    this.manageAdmins = false,
  });

  const AdminPermissions.none() : this();

  const AdminPermissions.standard()
      : this(
          addMembers: true,
          removeMembers: true,
          inviteUsers: true,
          manageInviteLinks: true,
          changeName: true,
          changeAvatar: true,
          editDescription: true,
          pinMessages: true,
          deleteMessages: true,
          managePolls: true,
          restrictMembers: true,
          manageAdmins: false,
        );

  const AdminPermissions.full()
      : this(
          addMembers: true,
          removeMembers: true,
          inviteUsers: true,
          manageInviteLinks: true,
          changeName: true,
          changeAvatar: true,
          editDescription: true,
          pinMessages: true,
          deleteMessages: true,
          managePolls: true,
          restrictMembers: true,
          manageAdmins: true,
        );

  bool hasAny() =>
      addMembers ||
      removeMembers ||
      inviteUsers ||
      manageInviteLinks ||
      changeName ||
      changeAvatar ||
      editDescription ||
      pinMessages ||
      deleteMessages ||
      managePolls ||
      restrictMembers ||
      manageAdmins;

  int get enabledCount {
    int count = 0;
    if (addMembers) count++;
    if (removeMembers) count++;
    if (inviteUsers) count++;
    if (manageInviteLinks) count++;
    if (changeName) count++;
    if (changeAvatar) count++;
    if (editDescription) count++;
    if (pinMessages) count++;
    if (deleteMessages) count++;
    if (managePolls) count++;
    if (restrictMembers) count++;
    if (manageAdmins) count++;
    return count;
  }

  AdminPermissions copyWith({
    bool? addMembers,
    bool? removeMembers,
    bool? inviteUsers,
    bool? manageInviteLinks,
    bool? changeName,
    bool? changeAvatar,
    bool? editDescription,
    bool? pinMessages,
    bool? deleteMessages,
    bool? managePolls,
    bool? restrictMembers,
    bool? manageAdmins,
  }) {
    return AdminPermissions(
      addMembers: addMembers ?? this.addMembers,
      removeMembers: removeMembers ?? this.removeMembers,
      inviteUsers: inviteUsers ?? this.inviteUsers,
      manageInviteLinks: manageInviteLinks ?? this.manageInviteLinks,
      changeName: changeName ?? this.changeName,
      changeAvatar: changeAvatar ?? this.changeAvatar,
      editDescription: editDescription ?? this.editDescription,
      pinMessages: pinMessages ?? this.pinMessages,
      deleteMessages: deleteMessages ?? this.deleteMessages,
      managePolls: managePolls ?? this.managePolls,
      restrictMembers: restrictMembers ?? this.restrictMembers,
      manageAdmins: manageAdmins ?? this.manageAdmins,
    );
  }

  factory AdminPermissions.fromJson(Map<String, dynamic> json) {
    return AdminPermissions(
      addMembers: json['addMembers'] == true,
      removeMembers: json['removeMembers'] == true,
      inviteUsers: json['inviteUsers'] == true,
      manageInviteLinks: json['manageInviteLinks'] == true,
      changeName: json['changeName'] == true,
      changeAvatar: json['changeAvatar'] == true,
      editDescription: json['editDescription'] == true,
      pinMessages: json['pinMessages'] == true,
      deleteMessages: json['deleteMessages'] == true,
      managePolls: json['managePolls'] == true,
      restrictMembers: json['restrictMembers'] == true,
      manageAdmins: json['manageAdmins'] == true,
    );
  }

  Map<String, dynamic> toJson() => {
        'addMembers': addMembers,
        'removeMembers': removeMembers,
        'inviteUsers': inviteUsers,
        'manageInviteLinks': manageInviteLinks,
        'changeName': changeName,
        'changeAvatar': changeAvatar,
        'editDescription': editDescription,
        'pinMessages': pinMessages,
        'deleteMessages': deleteMessages,
        'managePolls': managePolls,
        'restrictMembers': restrictMembers,
        'manageAdmins': manageAdmins,
      };
}

class GroupRestrictions {
  final bool sendMessages;
  final bool sendMedia;
  final bool sendVoice;
  final bool sendFiles;
  final bool sendLinks;
  final bool addMembers;
  final bool editInfo;
  final bool pinMessages;

  const GroupRestrictions({
    this.sendMessages = true,
    this.sendMedia = true,
    this.sendVoice = true,
    this.sendFiles = true,
    this.sendLinks = true,
    this.addMembers = false,
    this.editInfo = false,
    this.pinMessages = false,
  });

  const GroupRestrictions.channelDefaults()
      : this(
          sendMessages: false,
          sendMedia: false,
          sendVoice: false,
          sendFiles: false,
          sendLinks: false,
          addMembers: false,
          editInfo: false,
          pinMessages: false,
        );

  GroupRestrictions copyWith({
    bool? sendMessages,
    bool? sendMedia,
    bool? sendVoice,
    bool? sendFiles,
    bool? sendLinks,
    bool? addMembers,
    bool? editInfo,
    bool? pinMessages,
  }) {
    return GroupRestrictions(
      sendMessages: sendMessages ?? this.sendMessages,
      sendMedia: sendMedia ?? this.sendMedia,
      sendVoice: sendVoice ?? this.sendVoice,
      sendFiles: sendFiles ?? this.sendFiles,
      sendLinks: sendLinks ?? this.sendLinks,
      addMembers: addMembers ?? this.addMembers,
      editInfo: editInfo ?? this.editInfo,
      pinMessages: pinMessages ?? this.pinMessages,
    );
  }

  factory GroupRestrictions.fromJson(Map<String, dynamic> json) {
    return GroupRestrictions(
      sendMessages: json['sendMessages'] != false,
      sendMedia: json['sendMedia'] != false,
      sendVoice: json['sendVoice'] != false,
      sendFiles: json['sendFiles'] != false,
      sendLinks: json['sendLinks'] != false,
      addMembers: json['addMembers'] == true,
      editInfo: json['editInfo'] == true,
      pinMessages: json['pinMessages'] == true,
    );
  }

  Map<String, dynamic> toJson() => {
        'sendMessages': sendMessages,
        'sendMedia': sendMedia,
        'sendVoice': sendVoice,
        'sendFiles': sendFiles,
        'sendLinks': sendLinks,
        'addMembers': addMembers,
        'editInfo': editInfo,
        'pinMessages': pinMessages,
      };
}

class MemberRestriction {
  final bool sendMessages;
  final bool sendMedia;
  final bool sendVoice;
  final bool sendFiles;
  final bool sendLinks;
  final int? expiresAt;
  final String restrictedBy;
  final int updatedAt;
  final String? reason;

  const MemberRestriction({
    this.sendMessages = false,
    this.sendMedia = false,
    this.sendVoice = false,
    this.sendFiles = false,
    this.sendLinks = false,
    this.expiresAt,
    this.restrictedBy = '',
    this.updatedAt = 0,
    this.reason,
  });

  bool get isActive => expiresAt == null || expiresAt! > DateTime.now().millisecondsSinceEpoch;

  factory MemberRestriction.fromJson(Map<String, dynamic> json) {
    return MemberRestriction(
      sendMessages: json['sendMessages'] != false,
      sendMedia: json['sendMedia'] != false,
      sendVoice: json['sendVoice'] != false,
      sendFiles: json['sendFiles'] != false,
      sendLinks: json['sendLinks'] != false,
      expiresAt: (json['expiresAt'] as num?)?.toInt(),
      restrictedBy: (json['restrictedBy'] ?? '') as String,
      updatedAt: (json['updatedAt'] as num?)?.toInt() ?? 0,
      reason: json['reason'] as String?,
    );
  }

  Map<String, dynamic> toJson() => {
        'sendMessages': sendMessages,
        'sendMedia': sendMedia,
        'sendVoice': sendVoice,
        'sendFiles': sendFiles,
        'sendLinks': sendLinks,
        if (expiresAt != null) 'expiresAt': expiresAt,
        'restrictedBy': restrictedBy,
        'updatedAt': updatedAt,
        if (reason != null) 'reason': reason,
      };
}

class BannedMemberInfo {
  final String id1;
  final String name;
  final String avatar;
  final String bannedBy;
  final int bannedAt;
  final String? reason;

  const BannedMemberInfo({
    required this.id1,
    required this.name,
    required this.avatar,
    required this.bannedBy,
    required this.bannedAt,
    this.reason,
  });

  factory BannedMemberInfo.fromJson(Map<String, dynamic> json) {
    return BannedMemberInfo(
      id1: (json['id1'] ?? '') as String,
      name: (json['name'] ?? '') as String,
      avatar: (json['avatar'] ?? 'https://picsum.photos/seed/banned/200') as String,
      bannedBy: (json['bannedBy'] ?? '') as String,
      bannedAt: (json['bannedAt'] as num?)?.toInt() ?? 0,
      reason: json['reason'] as String?,
    );
  }

  Map<String, dynamic> toJson() => {
        'id1': id1,
        'name': name,
        'avatar': avatar,
        'bannedBy': bannedBy,
        'bannedAt': bannedAt,
        if (reason != null) 'reason': reason,
      };
}

class GroupAuditEntry {
  final String id;
  final String action;
  final String actorId;
  final String actorName;
  final String? targetId;
  final String? targetName;
  final String details;
  final int timestamp;

  const GroupAuditEntry({
    required this.id,
    required this.action,
    required this.actorId,
    required this.actorName,
    this.targetId,
    this.targetName,
    required this.details,
    required this.timestamp,
  });

  factory GroupAuditEntry.fromJson(Map<String, dynamic> json) {
    return GroupAuditEntry(
      id: (json['id'] ?? '') as String,
      action: (json['action'] ?? '') as String,
      actorId: (json['actorId'] ?? '') as String,
      actorName: (json['actorName'] ?? '') as String,
      targetId: json['targetId'] as String?,
      targetName: json['targetName'] as String?,
      details: (json['details'] ?? '') as String,
      timestamp: (json['timestamp'] as num?)?.toInt() ?? 0,
    );
  }

  Map<String, dynamic> toJson() => {
        'id': id,
        'action': action,
        'actorId': actorId,
        'actorName': actorName,
        if (targetId != null) 'targetId': targetId,
        if (targetName != null) 'targetName': targetName,
        'details': details,
        'timestamp': timestamp,
      };
}

class GroupMemberInfo {
  final String id1;
  final String? id2;
  final String name;
  final String avatar;
  final String status;
  final String role; // 'owner' | 'admin' | 'member'
  final int? joinedAt;
  final bool restricted;
  final int? restrictionExpiresAt;

  const GroupMemberInfo({
    required this.id1,
    this.id2,
    required this.name,
    required this.avatar,
    this.status = 'offline',
    this.role = 'member',
    this.joinedAt,
    this.restricted = false,
    this.restrictionExpiresAt,
  });

  factory GroupMemberInfo.fromJson(Map<String, dynamic> json) {
    return GroupMemberInfo(
      id1: (json['id1'] ?? '') as String,
      id2: json['id2'] as String?,
      name: (json['name'] ?? '') as String,
      avatar: (json['avatar'] ?? 'https://picsum.photos/seed/member/200') as String,
      status: (json['status'] ?? 'offline') as String,
      role: (json['role'] ?? 'member') as String,
      joinedAt: (json['joinedAt'] as num?)?.toInt(),
      restricted: json['restricted'] == true,
      restrictionExpiresAt: (json['restrictionExpiresAt'] as num?)?.toInt(),
    );
  }

  Map<String, dynamic> toJson() => {
        'id1': id1,
        if (id2 != null) 'id2': id2,
        'name': name,
        'avatar': avatar,
        'status': status,
        'role': role,
        if (joinedAt != null) 'joinedAt': joinedAt,
        'restricted': restricted,
        if (restrictionExpiresAt != null) 'restrictionExpiresAt': restrictionExpiresAt,
      };
}

class ChatContact {
  final String id;
  final String? id1;
  final String? id2;
  final String name;
  final String description;
  final String avatar;
  final String? lastMessage;
  final String? lastSeen;
  final String status;
  final bool isGroup;
  final bool isChannel;
  final String? ownerId;
  final List<String> adminIds;
  final Map<String, AdminPermissions> adminPermissions;
  final AdminPermissions? myPermissions;
  final List<String> members;
  final List<GroupMemberInfo> memberProfiles;
  final GroupRestrictions? restrictions;
  final MemberRestriction? myRestriction;
  final Map<String, MemberRestriction> memberRestrictions;
  final List<String> bannedIds;
  final List<BannedMemberInfo> bannedProfiles;
  final List<GroupAuditEntry> auditLogs;
  final String? pinnedMessageId;
  final String? inviteCode;
  final int? inviteExpiresAt;
  final int? createdAt;
  final bool muted;
  final bool blocked;

  const ChatContact({
    required this.id,
    this.id1,
    this.id2,
    required this.name,
    this.description = '',
    required this.avatar,
    this.lastMessage,
    this.lastSeen,
    this.status = 'offline',
    this.isGroup = false,
    this.isChannel = false,
    this.ownerId,
    this.adminIds = const [],
    this.adminPermissions = const {},
    this.myPermissions,
    this.members = const [],
    this.memberProfiles = const [],
    this.restrictions,
    this.myRestriction,
    this.memberRestrictions = const {},
    this.bannedIds = const [],
    this.bannedProfiles = const [],
    this.auditLogs = const [],
    this.pinnedMessageId,
    this.inviteCode,
    this.inviteExpiresAt,
    this.createdAt,
    this.muted = false,
    this.blocked = false,
  });

  bool isOwner(String? userId1) => userId1 != null && ownerId == userId1;

  bool isAdmin(String? userId1) =>
      userId1 != null && (ownerId == userId1 || adminIds.contains(userId1));

  AdminPermissions permissionsFor(String? userId1) {
    if (userId1 == null || userId1.isEmpty) return const AdminPermissions.none();
    if (ownerId == userId1) return const AdminPermissions.full();
    if (adminPermissions.containsKey(userId1)) {
      return adminPermissions[userId1]!;
    }
    if (adminIds.contains(userId1)) {
      return myPermissions ?? const AdminPermissions.standard();
    }
    return const AdminPermissions.none();
  }

  MemberRestriction? get activeMyRestriction =>
      myRestriction != null && myRestriction!.isActive ? myRestriction : null;

  bool canSendText(String? myId) {
    if (!isGroup && !isChannel) return !blocked;
    if (isOwner(myId)) return true;
    final admin = isAdmin(myId);
    if (isChannel && !admin) return false;
    final globalAllowed = admin ? true : (restrictions?.sendMessages ?? true);
    final res = activeMyRestriction;
    final memberAllowed = res == null ? true : res.sendMessages;
    return globalAllowed && memberAllowed;
  }

  bool canSendMedia(String? myId) {
    if (!canSendText(myId)) return false;
    if (!isGroup && !isChannel) return true;
    if (isOwner(myId)) return true;
    final admin = isAdmin(myId);
    final globalAllowed = admin ? true : (restrictions?.sendMedia ?? true);
    final res = activeMyRestriction;
    final memberAllowed = res == null ? true : res.sendMedia;
    return globalAllowed && memberAllowed;
  }

  bool canSendVoice(String? myId) {
    if (!canSendText(myId)) return false;
    if (!isGroup && !isChannel) return true;
    if (isOwner(myId)) return true;
    final admin = isAdmin(myId);
    final globalAllowed = admin ? true : (restrictions?.sendVoice ?? true);
    final res = activeMyRestriction;
    final memberAllowed = res == null ? true : res.sendVoice;
    return globalAllowed && memberAllowed;
  }

  bool canSendFiles(String? myId) {
    if (!canSendText(myId)) return false;
    if (!isGroup && !isChannel) return true;
    if (isOwner(myId)) return true;
    final admin = isAdmin(myId);
    final globalAllowed = admin ? true : (restrictions?.sendFiles ?? true);
    final res = activeMyRestriction;
    final memberAllowed = res == null ? true : res.sendFiles;
    return globalAllowed && memberAllowed;
  }

  bool canSendLinks(String? myId) {
    if (!canSendText(myId)) return false;
    if (!isGroup && !isChannel) return true;
    if (isOwner(myId)) return true;
    final admin = isAdmin(myId);
    final globalAllowed = admin ? true : (restrictions?.sendLinks ?? true);
    final res = activeMyRestriction;
    final memberAllowed = res == null ? true : res.sendLinks;
    return globalAllowed && memberAllowed;
  }

  bool canAddMembers(String? myId) {
    if (!isGroup && !isChannel) return false;
    if (isOwner(myId)) return true;
    if (isAdmin(myId)) {
      final p = permissionsFor(myId);
      return p.addMembers || p.inviteUsers;
    }
    return (restrictions?.addMembers ?? false) && canSendText(myId);
  }

  bool canEditName(String? myId) {
    if (!isGroup && !isChannel) return false;
    if (isOwner(myId)) return true;
    if (isAdmin(myId)) return permissionsFor(myId).changeName;
    return (restrictions?.editInfo ?? false) && canSendText(myId);
  }

  bool canEditDescription(String? myId) {
    if (!isGroup && !isChannel) return false;
    if (isOwner(myId)) return true;
    if (isAdmin(myId)) return permissionsFor(myId).editDescription;
    return (restrictions?.editInfo ?? false) && canSendText(myId);
  }

  bool canEditAvatar(String? myId) {
    if (!isGroup && !isChannel) return false;
    if (isOwner(myId)) return true;
    if (isAdmin(myId)) return permissionsFor(myId).changeAvatar;
    return (restrictions?.editInfo ?? false) && canSendText(myId);
  }

  bool canEditAnyInfo(String? myId) =>
      canEditName(myId) || canEditDescription(myId);

  bool canPinMessages(String? myId) {
    if (!isGroup && !isChannel) return true;
    if (isOwner(myId)) return true;
    if (isAdmin(myId)) return permissionsFor(myId).pinMessages;
    return (restrictions?.pinMessages ?? false) && canSendText(myId);
  }

  bool canDeleteOtherMessage(String? myId, String senderId) {
    if (!isGroup && !isChannel) return false;
    if (isOwner(myId)) return true;
    return isAdmin(myId) && permissionsFor(myId).deleteMessages && senderId != ownerId;
  }

  bool canManagePolls(String? myId) {
    if (!isGroup && !isChannel) return false;
    if (isOwner(myId)) return true;
    if (isAdmin(myId)) return permissionsFor(myId).managePolls;
    return !isChannel && canSendText(myId);
  }

  bool canManageInvites(String? myId) =>
      isOwner(myId) || (isAdmin(myId) && permissionsFor(myId).manageInviteLinks);

  bool canManageAdmins(String? myId) =>
      isOwner(myId) || (isAdmin(myId) && permissionsFor(myId).manageAdmins);

  bool canRestrictMembers(String? myId) =>
      isOwner(myId) || (isAdmin(myId) && permissionsFor(myId).restrictMembers);

  bool canRemoveMembers(String? myId) =>
      isOwner(myId) || (isAdmin(myId) && permissionsFor(myId).removeMembers);

  ChatContact copyWith({
    String? name,
    String? description,
    String? avatar,
    String? lastMessage,
    String? lastSeen,
    String? status,
    bool? blocked,
    bool? muted,
    String? ownerId,
    List<String>? adminIds,
    Map<String, AdminPermissions>? adminPermissions,
    AdminPermissions? myPermissions,
    List<String>? members,
    List<GroupMemberInfo>? memberProfiles,
    GroupRestrictions? restrictions,
    MemberRestriction? myRestriction,
    bool clearMyRestriction = false,
    Map<String, MemberRestriction>? memberRestrictions,
    List<String>? bannedIds,
    List<BannedMemberInfo>? bannedProfiles,
    List<GroupAuditEntry>? auditLogs,
    String? pinnedMessageId,
    bool clearPinnedMessageId = false,
    String? inviteCode,
    int? inviteExpiresAt,
    bool clearInvite = false,
  }) {
    return ChatContact(
      id: id,
      id1: id1,
      id2: id2,
      name: name ?? this.name,
      description: description ?? this.description,
      avatar: avatar ?? this.avatar,
      lastMessage: lastMessage ?? this.lastMessage,
      lastSeen: lastSeen ?? this.lastSeen,
      status: status ?? this.status,
      isGroup: isGroup,
      isChannel: isChannel,
      ownerId: ownerId ?? this.ownerId,
      adminIds: adminIds ?? this.adminIds,
      adminPermissions: adminPermissions ?? this.adminPermissions,
      myPermissions: myPermissions ?? this.myPermissions,
      members: members ?? this.members,
      memberProfiles: memberProfiles ?? this.memberProfiles,
      restrictions: restrictions ?? this.restrictions,
      myRestriction: clearMyRestriction ? null : (myRestriction ?? this.myRestriction),
      memberRestrictions: memberRestrictions ?? this.memberRestrictions,
      bannedIds: bannedIds ?? this.bannedIds,
      bannedProfiles: bannedProfiles ?? this.bannedProfiles,
      auditLogs: auditLogs ?? this.auditLogs,
      pinnedMessageId: clearPinnedMessageId ? null : (pinnedMessageId ?? this.pinnedMessageId),
      inviteCode: clearInvite ? null : (inviteCode ?? this.inviteCode),
      inviteExpiresAt: clearInvite ? null : (inviteExpiresAt ?? this.inviteExpiresAt),
      createdAt: createdAt,
      muted: muted ?? this.muted,
      blocked: blocked ?? this.blocked,
    );
  }

  factory ChatContact.fromJson(Map<String, dynamic> json) {
    final rawMembers = json['members'];
    final rawAdmins = json['adminIds'];
    final rawProfiles = json['memberProfiles'];
    final rawAdminPerms = json['adminPermissions'];
    final parsedAdminPerms = <String, AdminPermissions>{};
    if (rawAdminPerms is Map) {
      rawAdminPerms.forEach((k, v) {
        if (v is Map<String, dynamic>) {
          parsedAdminPerms[k.toString()] = AdminPermissions.fromJson(v);
        }
      });
    }
    final rawMemberRes = json['memberRestrictions'];
    final parsedMemberRes = <String, MemberRestriction>{};
    if (rawMemberRes is Map) {
      rawMemberRes.forEach((k, v) {
        if (v is Map<String, dynamic>) {
          parsedMemberRes[k.toString()] = MemberRestriction.fromJson(v);
        }
      });
    }
    final rawBannedIds = json['bannedIds'];
    final rawBannedProfiles = json['bannedProfiles'];
    final rawAudit = json['auditLogs'];

    return ChatContact(
      id: (json['id'] ?? '') as String,
      id1: json['id1'] as String?,
      id2: json['id2'] as String?,
      name: (json['name'] ?? '') as String,
      description: (json['description'] ?? '') as String,
      avatar: (json['avatar'] ?? 'https://picsum.photos/seed/contact/200') as String,
      lastMessage: json['lastMessage'] as String?,
      lastSeen: json['lastSeen'] as String?,
      status: (json['status'] ?? 'offline') as String,
      isGroup: json['isGroup'] == true,
      isChannel: json['isChannel'] == true,
      ownerId: json['ownerId'] as String?,
      adminIds: rawAdmins is List ? rawAdmins.map((e) => e.toString()).toList() : const [],
      adminPermissions: parsedAdminPerms,
      myPermissions: json['myPermissions'] is Map<String, dynamic>
          ? AdminPermissions.fromJson(json['myPermissions'] as Map<String, dynamic>)
          : null,
      members: rawMembers is List ? rawMembers.map((e) => e.toString()).toList() : const [],
      memberProfiles: rawProfiles is List
          ? rawProfiles.whereType<Map<String, dynamic>>().map(GroupMemberInfo.fromJson).toList()
          : const [],
      restrictions: json['restrictions'] is Map<String, dynamic>
          ? GroupRestrictions.fromJson(json['restrictions'] as Map<String, dynamic>)
          : null,
      myRestriction: json['myRestriction'] is Map<String, dynamic>
          ? MemberRestriction.fromJson(json['myRestriction'] as Map<String, dynamic>)
          : null,
      memberRestrictions: parsedMemberRes,
      bannedIds: rawBannedIds is List ? rawBannedIds.map((e) => e.toString()).toList() : const [],
      bannedProfiles: rawBannedProfiles is List
          ? rawBannedProfiles.whereType<Map<String, dynamic>>().map(BannedMemberInfo.fromJson).toList()
          : const [],
      auditLogs: rawAudit is List
          ? rawAudit.whereType<Map<String, dynamic>>().map(GroupAuditEntry.fromJson).toList()
          : const [],
      pinnedMessageId: json['pinnedMessageId'] as String?,
      inviteCode: json['inviteCode'] as String?,
      inviteExpiresAt: (json['inviteExpiresAt'] as num?)?.toInt(),
      createdAt: (json['createdAt'] as num?)?.toInt(),
      muted: json['muted'] == true,
      blocked: json['blocked'] == true,
    );
  }

  Map<String, dynamic> toJson() => {
        'id': id,
        if (id1 != null) 'id1': id1,
        if (id2 != null) 'id2': id2,
        'name': name,
        if (description.isNotEmpty) 'description': description,
        'avatar': avatar,
        if (lastMessage != null) 'lastMessage': lastMessage,
        if (lastSeen != null) 'lastSeen': lastSeen,
        'status': status,
        'isGroup': isGroup,
        'isChannel': isChannel,
        if (ownerId != null) 'ownerId': ownerId,
        'adminIds': adminIds,
        if (adminPermissions.isNotEmpty)
          'adminPermissions': adminPermissions.map((k, v) => MapEntry(k, v.toJson())),
        if (myPermissions != null) 'myPermissions': myPermissions!.toJson(),
        'members': members,
        if (memberProfiles.isNotEmpty)
          'memberProfiles': memberProfiles.map((p) => p.toJson()).toList(),
        if (restrictions != null) 'restrictions': restrictions!.toJson(),
        if (myRestriction != null) 'myRestriction': myRestriction!.toJson(),
        if (memberRestrictions.isNotEmpty)
          'memberRestrictions': memberRestrictions.map((k, v) => MapEntry(k, v.toJson())),
        if (bannedIds.isNotEmpty) 'bannedIds': bannedIds,
        if (bannedProfiles.isNotEmpty)
          'bannedProfiles': bannedProfiles.map((b) => b.toJson()).toList(),
        if (auditLogs.isNotEmpty) 'auditLogs': auditLogs.map((a) => a.toJson()).toList(),
        if (pinnedMessageId != null) 'pinnedMessageId': pinnedMessageId,
        if (inviteCode != null) 'inviteCode': inviteCode,
        if (inviteExpiresAt != null) 'inviteExpiresAt': inviteExpiresAt,
        if (createdAt != null) 'createdAt': createdAt,
        'muted': muted,
        'blocked': blocked,
      };
}

class StatusItem {
  final String id;
  final String userId;
  final String userName;
  final String userAvatar;
  final String? text;
  final String? imageUrl;
  final String bgColor;
  final int timestamp;

  const StatusItem({
    required this.id,
    required this.userId,
    required this.userName,
    required this.userAvatar,
    this.text,
    this.imageUrl,
    this.bgColor = '#075E54',
    required this.timestamp,
  });

  factory StatusItem.fromJson(Map<String, dynamic> json) {
    return StatusItem(
      id: (json['id'] ?? '') as String,
      userId: (json['userId'] ?? '') as String,
      userName: (json['userName'] ?? '') as String,
      userAvatar: (json['userAvatar'] ?? 'https://picsum.photos/seed/st/200') as String,
      text: json['text'] as String?,
      imageUrl: json['imageUrl'] as String?,
      bgColor: (json['bgColor'] ?? '#075E54') as String,
      timestamp: (json['timestamp'] as num?)?.toInt() ?? DateTime.now().millisecondsSinceEpoch,
    );
  }

  Map<String, dynamic> toJson() => {
        'id': id,
        'userId': userId,
        'userName': userName,
        'userAvatar': userAvatar,
        if (text != null) 'text': text,
        if (imageUrl != null) 'imageUrl': imageUrl,
        'bgColor': bgColor,
        'timestamp': timestamp,
      };
}

class CallRecord {
  final String id;
  final String contactId;
  final String contactName;
  final String contactAvatar;
  final String type; // 'voice' | 'video'
  final String direction;
  final int timestamp;
  final int durationSeconds;

  const CallRecord({
    required this.id,
    required this.contactId,
    required this.contactName,
    required this.contactAvatar,
    required this.type,
    required this.direction,
    required this.timestamp,
    required this.durationSeconds,
  });

  factory CallRecord.fromJson(Map<String, dynamic> json) {
    return CallRecord(
      id: (json['id'] ?? '') as String,
      contactId: (json['contactId'] ?? '') as String,
      contactName: (json['contactName'] ?? '') as String,
      contactAvatar: (json['contactAvatar'] ?? 'https://picsum.photos/seed/call/200') as String,
      type: (json['type'] ?? 'voice') as String,
      direction: (json['direction'] ?? 'outgoing') as String,
      timestamp: (json['timestamp'] as num?)?.toInt() ?? DateTime.now().millisecondsSinceEpoch,
      durationSeconds: (json['durationSeconds'] as num?)?.toInt() ?? 0,
    );
  }

  Map<String, dynamic> toJson() => {
        'id': id,
        'contactId': contactId,
        'contactName': contactName,
        'contactAvatar': contactAvatar,
        'type': type,
        'direction': direction,
        'timestamp': timestamp,
        'durationSeconds': durationSeconds,
      };
}

class PrivacySettings {
  final bool readReceipts;
  final bool showLastSeen;
  final bool notificationsEnabled;

  const PrivacySettings({
    this.readReceipts = true,
    this.showLastSeen = true,
    this.notificationsEnabled = true,
  });

  PrivacySettings copyWith({
    bool? readReceipts,
    bool? showLastSeen,
    bool? notificationsEnabled,
  }) {
    return PrivacySettings(
      readReceipts: readReceipts ?? this.readReceipts,
      showLastSeen: showLastSeen ?? this.showLastSeen,
      notificationsEnabled: notificationsEnabled ?? this.notificationsEnabled,
    );
  }

  factory PrivacySettings.fromJson(Map<String, dynamic> json) {
    return PrivacySettings(
      readReceipts: json['readReceipts'] != false,
      showLastSeen: json['showLastSeen'] != false,
      notificationsEnabled: json['notificationsEnabled'] != false,
    );
  }

  Map<String, dynamic> toJson() => {
        'readReceipts': readReceipts,
        'showLastSeen': showLastSeen,
        'notificationsEnabled': notificationsEnabled,
      };
}

String encodeJson(Object value) => jsonEncode(value);
