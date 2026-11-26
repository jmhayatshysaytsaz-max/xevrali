import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gap_chat/config/app_config.dart';
import 'package:gap_chat/models/chat_models.dart';
import 'package:gap_chat/widgets/avatar_image.dart';

void main() {
  group('Chat Models Serialization', () {
    test('UserProfile round-trip preserves 8-digit IDs, name, and privacy', () {
      const user = UserProfile(
        firstName: 'علی',
        lastName: 'حسینی',
        id1: '12345678',
        id2: '87654321',
        password: '123456789012',
        avatar: '/api/media/user.png',
        privacy: PrivacySettings(readReceipts: false, showLastSeen: true, notificationsEnabled: false),
      );

      final parsed = UserProfile.fromJson(user.toJson());
      expect(parsed.firstName, 'علی');
      expect(parsed.lastName, 'حسینی');
      expect(parsed.id1, '12345678');
      expect(parsed.id2, '87654321');
      expect(parsed.password, '123456789012');
      expect(parsed.privacy?.readReceipts, false);
      expect(parsed.privacy?.notificationsEnabled, false);
    });

    test('ChatMessage round-trip preserves reply, forward, reactions, poll, and status metadata', () {
      const msg = ChatMessage(
        id: 'm-1',
        contactId: 'group-1',
        senderId: '12345678',
        text: 'سلام',
        timestamp: 1700000000000,
        starred: true,
        status: 'read',
        deliveredTo: ['87654321'],
        readBy: ['87654321'],
        editedAt: 1700000001000,
        replyTo: ReplyPreview(
          messageId: 'm-0',
          senderId: '87654321',
          senderName: 'بهرام',
          text: 'پیام قبلی',
        ),
        forwardedFromName: 'سارا',
        reactions: {
          '👍': ['12345678', '87654321'],
        },
        poll: PollData(
          question: 'بهترین زمان جلسه؟',
          options: [
            PollOption(id: 'opt-1', text: 'شنبه', votes: ['12345678']),
            PollOption(id: 'opt-2', text: 'یکشنبه', votes: []),
          ],
        ),
        attachment: ChatAttachment(
          type: 'audio',
          name: 'voice.m4a',
          url: '/api/media/voice.m4a',
          size: 4096,
          durationMs: 3200,
        ),
      );

      final parsed = ChatMessage.fromJson(msg.toJson());
      expect(parsed.starred, true);
      expect(parsed.status, 'read');
      expect(parsed.deliveredTo, ['87654321']);
      expect(parsed.readBy, ['87654321']);
      expect(parsed.editedAt, 1700000001000);
      expect(parsed.replyTo?.senderName, 'بهرام');
      expect(parsed.forwardedFromName, 'سارا');
      expect(parsed.reactions['👍'], ['12345678', '87654321']);
      expect(parsed.poll?.totalVotes, 1);
      expect(parsed.attachment?.type, 'audio');
      expect(parsed.attachment?.durationMs, 3200);
    });

    test('ChatContact parses group roles, description, invite code, and muted state', () {
      final contact = ChatContact.fromJson({
        'id': 'group-10',
        'name': 'تیم زِورالی',
        'description': 'گروه رسمی',
        'avatar': '/api/media/group.png',
        'isGroup': true,
        'ownerId': '12345678',
        'adminIds': ['22222222'],
        'members': ['12345678', '22222222', '33333333'],
        'pinnedMessageId': 'm-5',
        'inviteCode': 'abc123',
        'muted': true,
      });

      expect(contact.isAdmin('12345678'), true);
      expect(contact.isAdmin('22222222'), true);
      expect(contact.isAdmin('33333333'), false);
      expect(contact.description, 'گروه رسمی');
      expect(contact.inviteCode, 'abc123');
      expect(contact.muted, true);
      expect(contact.pinnedMessageId, 'm-5');
    });

    test('AppConfig.wsUri and resolveMediaUrl resolve endpoints cleanly', () {
      final uri = AppConfig.wsUri;
      expect(uri.path, '/ws');
      expect(uri.scheme == 'ws' || uri.scheme == 'wss', isTrue);
      expect(AppConfig.resolveMediaUrl('/api/media/test.png'), '${AppConfig.apiBaseUrl}/api/media/test.png');
    });

    test('PrivacySettings defaults to enabled notifications and receipts', () {
      const settings = PrivacySettings();
      expect(settings.readReceipts, true);
      expect(settings.showLastSeen, true);
      expect(settings.notificationsEnabled, true);
    });

    test('avatarImageProvider handles data:image, relative /api/media/, and malformed inputs', () {
      expect(tryDecodeDataUrl('not-a-data-url'), isNull);
      expect(tryDecodeDataUrl('data:image/jpeg;base64,%%%'), isNull);
      expect(avatarImageProvider('data:image/jpeg;base64,AAAA'), isA<MemoryImage>());
      expect(avatarImageProvider('/api/media/avatar.png'), isA<NetworkImage>());
      expect(avatarImageProvider('https://picsum.photos/seed/1/200'), isA<NetworkImage>());
      expect(avatarImageProvider('invalid-url'), isNull);
    });

    test('AdminPermissions, GroupRestrictions, and ChatContact RBAC helpers enforce hierarchy', () {
      final contact = ChatContact.fromJson({
        'id': 'group-99',
        'name': 'توسعه زِورالی',
        'avatar': '/api/media/g.png',
        'isGroup': true,
        'ownerId': '10000001',
        'adminIds': ['10000002'],
        'adminPermissions': {
          '10000002': {
            'addMembers': true,
            'removeMembers': false,
            'inviteUsers': true,
            'manageInviteLinks': true,
            'changeName': true,
            'changeAvatar': false,
            'editDescription': true,
            'pinMessages': true,
            'deleteMessages': false,
            'managePolls': true,
            'restrictMembers': false,
            'manageAdmins': false,
          },
        },
        'members': ['10000001', '10000002', '10000003'],
        'restrictions': {
          'sendMessages': true,
          'sendMedia': false,
          'sendVoice': true,
          'sendFiles': false,
          'sendLinks': false,
          'addMembers': false,
          'editInfo': false,
          'pinMessages': false,
        },
        'myRestriction': {
          'sendMessages': true,
          'sendMedia': false,
          'sendVoice': false,
          'sendFiles': false,
          'sendLinks': false,
          'restrictedBy': '10000001',
          'updatedAt': 1700000000000,
        },
        'bannedProfiles': [
          {
            'id1': '10000009',
            'name': 'کاربر مسدود',
            'avatar': '/api/media/b.png',
            'bannedBy': '10000001',
            'bannedAt': 1700000000000,
            'reason': 'اسپم',
          }
        ],
        'auditLogs': [
          {
            'id': 'audit-1',
            'action': 'group_created',
            'actorId': '10000001',
            'actorName': 'مدیر',
            'details': 'گروه را ایجاد کرد',
            'timestamp': 1700000000000,
          }
        ],
      });

      expect(contact.isOwner('10000001'), true);
      expect(contact.canManageAdmins('10000001'), true);
      expect(contact.canManageAdmins('10000002'), false);
      expect(contact.canEditName('10000002'), true);
      expect(contact.canEditAvatar('10000002'), false);
      expect(contact.canDeleteOtherMessage('10000002', '10000003'), false);
      expect(contact.canDeleteOtherMessage('10000001', '10000002'), true);
      expect(contact.canSendMedia('10000003'), false);
      expect(contact.canSendVoice('10000003'), false);
      expect(contact.canSendText('10000003'), true);
      expect(contact.bannedProfiles.first.reason, 'اسپم');
      expect(contact.auditLogs.first.action, 'group_created');
    });
  });
}

