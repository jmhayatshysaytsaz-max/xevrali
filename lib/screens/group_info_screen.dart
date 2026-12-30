import 'dart:io';
import 'dart:typed_data';
import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:image_picker/image_picker.dart';
import '../models/chat_models.dart';
import '../services/notification_service.dart';
import '../state/chat_store.dart';
import '../widgets/avatar_image.dart';
import 'avatar_crop_screen.dart';
import 'chat_screen.dart';
import 'group_admins_screen.dart';
import 'group_invites_screen.dart';
import 'group_media_screen.dart';
import 'group_members_screen.dart';
import 'group_restrictions_screen.dart';

class GroupInfoScreen extends StatefulWidget {
  final ChatStore store;
  final String groupId;

  const GroupInfoScreen({
    super.key,
    required this.store,
    required this.groupId,
  });

  @override
  State<GroupInfoScreen> createState() => _GroupInfoScreenState();
}

class _GroupInfoScreenState extends State<GroupInfoScreen> {
  final _imagePicker = ImagePicker();
  final _nameCtrl = TextEditingController();
  final _descCtrl = TextEditingController();

  bool _editingDetails = false;
  bool _savingDetails = false;
  bool _uploadingAvatar = false;

  @override
  void initState() {
    super.initState();
    final contact = widget.store.contacts.where((c) => c.id == widget.groupId).firstOrNull;
    if (contact != null) {
      _nameCtrl.text = contact.name;
      _descCtrl.text = contact.description;
    }
  }

  @override
  void dispose() {
    _nameCtrl.dispose();
    _descCtrl.dispose();
    super.dispose();
  }

  List<GroupMemberInfo> _resolveMembers(ChatContact contact) {
    if (contact.memberProfiles.isNotEmpty) return contact.memberProfiles;
    return contact.members
        .map(
          (id) => GroupMemberInfo(
            id1: id,
            name: 'کاربر ($id)',
            avatar: 'https://picsum.photos/seed/$id/200',
            role: contact.ownerId == id
                ? 'owner'
                : contact.adminIds.contains(id)
                    ? 'admin'
                    : 'member',
          ),
        )
        .toList();
  }

  Future<void> _pickAndUploadAvatar(ChatContact contact) async {
    final sourceChoice = await showModalBottomSheet<String>(
      context: context,
      builder: (ctx) => SafeArea(
        child: Wrap(
          children: [
            ListTile(
              leading: const Icon(Icons.photo_library, color: Color(0xFF075E54)),
              title: const Text('انتخاب از گالری'),
              onTap: () => Navigator.pop(ctx, 'gallery'),
            ),
            ListTile(
              leading: const Icon(Icons.camera_alt, color: Color(0xFF075E54)),
              title: const Text('گرفتن عکس با دوربین'),
              onTap: () => Navigator.pop(ctx, 'camera'),
            ),
            ListTile(
              leading: const Icon(Icons.folder_open, color: Colors.blue),
              title: const Text('انتخاب فایل تصویر'),
              onTap: () => Navigator.pop(ctx, 'file'),
            ),
          ],
        ),
      ),
    );
    if (sourceChoice == null || !mounted) return;

    Uint8List? rawBytes;
    if (sourceChoice == 'camera' || sourceChoice == 'gallery') {
      if (sourceChoice == 'camera') {
        final allowed = await NotificationService.instance.requestCameraPermission();
        if (!allowed && mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(content: Text('اجازه دسترسی به دوربین داده نشد.')),
          );
          return;
        }
      }
      final picked = await _imagePicker.pickImage(
        source: sourceChoice == 'camera' ? ImageSource.camera : ImageSource.gallery,
        maxWidth: 1024,
        imageQuality: 85,
      );
      if (picked == null) return;
      rawBytes = await File(picked.path).readAsBytes();
    } else if (sourceChoice == 'file') {
      final res = await FilePicker.platform.pickFiles(
        type: FileType.image,
        withData: true,
      );
      if (res == null || res.files.isEmpty) return;
      final file = res.files.first;
      rawBytes = file.bytes ?? (file.path != null ? await File(file.path!).readAsBytes() : null);
    }

    if (rawBytes == null || !mounted) return;
    if (rawBytes.length > 5 * 1024 * 1024) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('حداکثر حجم تصویر پروفایل ۵ مگابایت است.')),
      );
      return;
    }

    final cropped = await Navigator.of(context).push<Uint8List>(
      MaterialPageRoute(
        builder: (_) => AvatarCropScreen(
          imageBytes: rawBytes!,
          title: contact.isChannel ? 'برش تصویر کانال' : 'برش تصویر گروه',
        ),
      ),
    );
    if (cropped == null || !mounted) return;

    setState(() => _uploadingAvatar = true);
    final err = await widget.store.uploadGroupAvatar(
      groupId: contact.id,
      bytes: cropped,
      mimeType: 'image/png',
    );
    if (!mounted) return;
    setState(() => _uploadingAvatar = false);
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(err ?? 'تصویر پروفایل با موفقیت به‌روزرسانی شد.')),
    );
  }

  Future<void> _saveDetails(ChatContact contact, String myId) async {
    final canName = contact.canEditName(myId);
    final canDesc = contact.canEditDescription(myId);
    final name = _nameCtrl.text.trim();
    if (canName && name.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('نام نمی‌تواند خالی باشد.')),
      );
      return;
    }
    setState(() => _savingDetails = true);
    final err = await widget.store.updateGroup(
      groupId: contact.id,
      name: canName ? name : null,
      description: canDesc ? _descCtrl.text.trim() : null,
    );
    if (!mounted) return;
    setState(() {
      _savingDetails = false;
      if (err == null) _editingDetails = false;
    });
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(err ?? 'مشخصات ذخیره شد.')),
    );
  }

  Future<void> _showTransferOwnershipFlow(ChatContact contact, String myId) async {
    final candidates = _resolveMembers(contact)
        .where((m) => m.id1 != myId && m.id1 != contact.ownerId)
        .toList();
    if (candidates.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('عضو دیگری برای انتقال مالکیت وجود ندارد.')),
      );
      return;
    }

    final selected = await showModalBottomSheet<GroupMemberInfo>(
      context: context,
      builder: (ctx) => SafeArea(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const ListTile(
              title: Text('انتخاب مالک جدید گروه', style: TextStyle(fontWeight: FontWeight.bold)),
              subtitle: Text('پس از انتقال، مالک جدید کنترل کامل گروه را بر عهده می‌گیرد.'),
            ),
            const Divider(height: 1),
            Flexible(
              child: ListView.builder(
                shrinkWrap: true,
                itemCount: candidates.length,
                itemBuilder: (_, idx) {
                  final m = candidates[idx];
                  return ListTile(
                    leading: AppAvatar(url: m.avatar, radius: 20),
                    title: Text(m.name),
                    subtitle: Text('شناسه: ${m.id1}'),
                    onTap: () => Navigator.pop(ctx, m),
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
    if (selected == null || !mounted) return;

    bool keepAsAdmin = true;
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setDialogState) => AlertDialog(
          title: const Text('تایید انتقال مالکیت'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                'آیا مطمئن هستید که می‌خواهید مالکیت «${contact.name}» را به ${selected.name} منتقل کنید؟',
                style: const TextStyle(fontSize: 13.5),
              ),
              const SizedBox(height: 12),
              CheckboxListTile(
                contentPadding: EdgeInsets.zero,
                value: keepAsAdmin,
                title: const Text('پس از انتقال به عنوان ادمین عادی باقی بمانم', style: TextStyle(fontSize: 13)),
                onChanged: (v) => setDialogState(() => keepAsAdmin = v ?? true),
              ),
            ],
          ),
          actions: [
            TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('انصراف')),
            FilledButton(
              style: FilledButton.styleFrom(backgroundColor: Colors.amber.shade800),
              onPressed: () => Navigator.pop(ctx, true),
              child: const Text('انتقال مالکیت'),
            ),
          ],
        ),
      ),
    );
    if (confirmed != true || !mounted) return;

    final err = await widget.store.transferOwnership(
      groupId: contact.id,
      newOwnerId: selected.id1,
      keepPreviousOwnerAsAdmin: keepAsAdmin,
    );
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(err ?? 'مالکیت گروه به ${selected.name} منتقل شد.')),
    );
  }

  Future<void> _confirmLeave(ChatContact contact, String myId) async {
    if (contact.ownerId == myId) {
      await showDialog<void>(
        context: context,
        builder: (ctx) => AlertDialog(
          title: const Text('انتقال مالکیت پیش از خروج'),
          content: const Text(
            'شما مالک این گروه هستید و بدون تعیین مالک جدید نمی‌توانید خارج شوید. می‌توانید مالکیت را منتقل کنید یا گروه را برای همیشه حذف کنید.',
          ),
          actions: [
            TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('بستن')),
            TextButton(
              onPressed: () {
                Navigator.pop(ctx);
                _showTransferOwnershipFlow(contact, myId);
              },
              child: const Text('انتقال مالکیت'),
            ),
            FilledButton(
              style: FilledButton.styleFrom(backgroundColor: Colors.red),
              onPressed: () {
                Navigator.pop(ctx);
                _confirmDeleteGroup(contact);
              },
              child: const Text('حذف گروه'),
            ),
          ],
        ),
      );
      return;
    }

    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(contact.isChannel ? 'خروج از کانال' : 'ترک گروه'),
        content: Text(
          contact.isChannel
              ? 'آیا مطمئن هستید که می‌خواهید این کانال را ترک کنید؟'
              : 'آیا مطمئن هستید که می‌خواهید از این گروه خارج شوید؟',
        ),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('انصراف')),
          FilledButton(
            style: FilledButton.styleFrom(backgroundColor: Colors.red),
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('خروج'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;

    final err = await widget.store.removeGroupMember(contact.id, myId);
    if (!mounted) return;
    if (err != null) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
      return;
    }
    Navigator.of(context).popUntil((route) => route.isFirst);
  }

  Future<void> _confirmDeleteGroup(ChatContact contact) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(contact.isChannel ? 'حذف دائمی کانال' : 'حذف دائمی گروه'),
        content: Text(
          'آیا مطمئن هستید که می‌خواهید «${contact.name}» را برای همیشه حذف کنید؟ این عملیات قابل بازگشت نیست و دسترسی همه اعضا قطع خواهد شد.',
        ),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('انصراف')),
          FilledButton(
            style: FilledButton.styleFrom(backgroundColor: Colors.red),
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('حذف برای همیشه'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;

    final err = await widget.store.deleteGroup(contact.id);
    if (!mounted) return;
    if (err != null) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
      return;
    }
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text('${contact.isChannel ? 'کانال' : 'گروه'} حذف شد.')),
    );
    Navigator.of(context).popUntil((route) => route.isFirst);
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: widget.store,
      builder: (context, _) {
        final contact = widget.store.contacts.where((c) => c.id == widget.groupId).firstOrNull;
        final myId = widget.store.currentUser?.id1 ?? '';
        if (contact == null) {
          return Scaffold(
            appBar: AppBar(title: const Text('اطلاعات گروه')),
            body: Center(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Text('این گروه حذف شده یا دیگر در دسترس نیست.'),
                  const SizedBox(height: 12),
                  FilledButton(
                    onPressed: () => Navigator.of(context).popUntil((r) => r.isFirst),
                    child: const Text('بازگشت به صفحه اصلی'),
                  ),
                ],
              ),
            ),
          );
        }

        final isOwner = contact.ownerId == myId;
        final isAdmin = contact.isAdmin(myId);
        final canEditAvatar = contact.canEditAvatar(myId);
        final canEditAnyInfo = contact.canEditAnyInfo(myId);
        final canEditName = contact.canEditName(myId);
        final canEditDesc = contact.canEditDescription(myId);
        final canPin = contact.canPinMessages(myId);
        final canManageInvites = contact.canManageInvites(myId);
        final canManageRestrictions = isOwner || contact.canRestrictMembers(myId);

        final members = _resolveMembers(contact);
        final ownerProfile = members.where((m) => m.id1 == contact.ownerId).firstOrNull;
        final mediaCount = (widget.store.messagesByContact[contact.id] ?? const [])
            .where((m) => m.attachment != null)
            .length;
        final pinnedMsg = contact.pinnedMessageId != null
            ? (widget.store.messagesByContact[contact.id] ?? [])
                .where((m) => m.id == contact.pinnedMessageId)
                .firstOrNull
            : null;

        return Scaffold(
          appBar: AppBar(
            title: Text(contact.isChannel ? 'اطلاعات کانال' : 'اطلاعات گروه'),
            actions: [
              if (canEditAnyInfo && !_editingDetails)
                IconButton(
                  tooltip: 'ویرایش مشخصات',
                  icon: const Icon(Icons.edit_outlined),
                  onPressed: () {
                    _nameCtrl.text = contact.name;
                    _descCtrl.text = contact.description;
                    setState(() => _editingDetails = true);
                  },
                ),
            ],
          ),
          body: ListView(
            padding: const EdgeInsets.all(16),
            children: [
              Center(
                child: Stack(
                  alignment: Alignment.center,
                  children: [
                    AppAvatar(url: contact.avatar, radius: 52),
                    if (_uploadingAvatar)
                      Container(
                        width: 104,
                        height: 104,
                        decoration: const BoxDecoration(
                          color: Colors.black45,
                          shape: BoxShape.circle,
                        ),
                        child: const Center(
                          child: CircularProgressIndicator(color: Colors.white),
                        ),
                      ),
                    if (canEditAvatar)
                      Positioned(
                        bottom: 0,
                        left: 0,
                        child: CircleAvatar(
                          radius: 18,
                          backgroundColor: const Color(0xFF075E54),
                          child: IconButton(
                            padding: EdgeInsets.zero,
                            icon: const Icon(Icons.camera_alt, size: 18, color: Colors.white),
                            onPressed: _uploadingAvatar ? null : () => _pickAndUploadAvatar(contact),
                          ),
                        ),
                      ),
                  ],
                ),
              ),
              const SizedBox(height: 14),
              if (_editingDetails) ...[
                TextField(
                  controller: _nameCtrl,
                  enabled: canEditName,
                  decoration: InputDecoration(
                    labelText: contact.isChannel ? 'نام کانال' : 'نام گروه',
                    border: const OutlineInputBorder(),
                  ),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: _descCtrl,
                  enabled: canEditDesc,
                  maxLines: 3,
                  decoration: const InputDecoration(
                    labelText: 'توضیحات',
                    border: OutlineInputBorder(),
                  ),
                ),
                const SizedBox(height: 10),
                Row(
                  children: [
                    Expanded(
                      child: OutlinedButton(
                        onPressed: _savingDetails
                            ? null
                            : () => setState(() => _editingDetails = false),
                        child: const Text('انصراف'),
                      ),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      child: FilledButton(
                        onPressed: _savingDetails ? null : () => _saveDetails(contact, myId),
                        child: Text(_savingDetails ? 'در حال ذخیره...' : 'ذخیره'),
                      ),
                    ),
                  ],
                ),
              ] else ...[
                Text(
                  contact.name,
                  textAlign: TextAlign.center,
                  style: const TextStyle(fontSize: 20, fontWeight: FontWeight.bold),
                ),
                const SizedBox(height: 4),
                Text(
                  '${contact.isChannel ? 'کانال' : 'گروه'} • ${contact.members.length} عضو',
                  textAlign: TextAlign.center,
                  style: const TextStyle(fontSize: 13, color: Colors.grey),
                ),
                if (contact.description.isNotEmpty) ...[
                  const SizedBox(height: 10),
                  Container(
                    padding: const EdgeInsets.all(12),
                    decoration: BoxDecoration(
                      color: Colors.grey.shade100,
                      borderRadius: BorderRadius.circular(10),
                    ),
                    child: Text(contact.description, style: const TextStyle(fontSize: 13)),
                  ),
                ],
              ],
              const Divider(height: 24),
              SwitchListTile(
                contentPadding: EdgeInsets.zero,
                secondary: Icon(
                  contact.muted ? Icons.notifications_off_outlined : Icons.notifications_active_outlined,
                  color: const Color(0xFF075E54),
                ),
                title: const Text('بی‌صدا کردن اعلان‌ها'),
                value: contact.muted,
                onChanged: (_) => widget.store.toggleMuteChat(contact.id),
              ),
              if (pinnedMsg != null) ...[
                const Divider(height: 16),
                ListTile(
                  contentPadding: EdgeInsets.zero,
                  leading: const Icon(Icons.push_pin, color: Color(0xFF075E54)),
                  title: const Text('پیام سنجاق شده', style: TextStyle(fontSize: 13, fontWeight: FontWeight.bold)),
                  subtitle: Text(
                    pinnedMsg.text.isNotEmpty
                        ? pinnedMsg.text
                        : (pinnedMsg.attachment?.name ?? 'فایل پیوست'),
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                  ),
                  trailing: canPin
                      ? IconButton(
                          tooltip: 'برداشتن سنجاق',
                          icon: const Icon(Icons.close),
                          onPressed: () => widget.store.pinMessage(contact.id, null),
                        )
                      : null,
                ),
              ],
              const Divider(height: 24),
              const Text(
                'مدیریت و تنظیمات',
                style: TextStyle(fontSize: 14, fontWeight: FontWeight.bold, color: Color(0xFF075E54)),
              ),
              const SizedBox(height: 8),
              Card(
                margin: const EdgeInsets.only(bottom: 8),
                child: Column(
                  children: [
                    ListTile(
                      leading: const Icon(Icons.workspace_premium_outlined, color: Colors.amber),
                      title: const Text('مالک گروه'),
                      subtitle: Text(
                        ownerProfile != null
                            ? '${ownerProfile.name} (${ownerProfile.id1})'
                            : (contact.ownerId ?? '-'),
                      ),
                    ),
                    const Divider(height: 1),
                    ListTile(
                      leading: const Icon(Icons.admin_panel_settings_outlined, color: Color(0xFF075E54)),
                      title: const Text('مالک و ادمین‌ها'),
                      subtitle: Text('${contact.adminIds.length + 1} مدیر فعال'),
                      trailing: const Icon(Icons.chevron_left),
                      onTap: () => Navigator.of(context).push(
                        MaterialPageRoute(
                          builder: (_) => GroupAdminsScreen(store: widget.store, groupId: contact.id),
                        ),
                      ),
                    ),
                    const Divider(height: 1),
                    ListTile(
                      leading: const Icon(Icons.group_outlined, color: Color(0xFF075E54)),
                      title: const Text('مدیریت اعضا'),
                      subtitle: Text(
                        isAdmin && contact.bannedIds.isNotEmpty
                            ? '${members.length} عضو • ${contact.bannedIds.length} مسدود'
                            : '${members.length} عضو',
                      ),
                      trailing: const Icon(Icons.chevron_left),
                      onTap: () => Navigator.of(context).push(
                        MaterialPageRoute(
                          builder: (_) => GroupMembersScreen(store: widget.store, groupId: contact.id),
                        ),
                      ),
                    ),
                    const Divider(height: 1),
                    ListTile(
                      leading: const Icon(Icons.perm_media_outlined, color: Color(0xFF075E54)),
                      title: const Text('رسانه‌ها و فایل‌های اشتراکی'),
                      subtitle: Text('$mediaCount فایل رسانه‌ای'),
                      trailing: const Icon(Icons.chevron_left),
                      onTap: () => Navigator.of(context).push(
                        MaterialPageRoute(
                          builder: (_) => GroupMediaScreen(store: widget.store, groupId: contact.id),
                        ),
                      ),
                    ),
                    if (canManageInvites) ...[
                      const Divider(height: 1),
                      ListTile(
                        leading: const Icon(Icons.link, color: Color(0xFF075E54)),
                        title: const Text('لینک دعوت'),
                        subtitle: Text(contact.inviteCode != null ? 'لینک دعوت فعال دارد' : 'بدون لینک فعال'),
                        trailing: const Icon(Icons.chevron_left),
                        onTap: () => Navigator.of(context).push(
                          MaterialPageRoute(
                            builder: (_) => GroupInvitesScreen(store: widget.store, groupId: contact.id),
                          ),
                        ),
                      ),
                    ],
                    if (canManageRestrictions) ...[
                      const Divider(height: 1),
                      ListTile(
                        leading: const Icon(Icons.tune, color: Color(0xFF075E54)),
                        title: const Text('محدودیت‌های گروه'),
                        subtitle: const Text('مجوزهای ارسال پیام، رسانه، لینک و عضوگیری'),
                        trailing: const Icon(Icons.chevron_left),
                        onTap: () => Navigator.of(context).push(
                          MaterialPageRoute(
                            builder: (_) => GroupRestrictionsScreen(store: widget.store, groupId: contact.id),
                          ),
                        ),
                      ),
                    ],
                    if (isAdmin) ...[
                      const Divider(height: 1),
                      ListTile(
                        leading: const Icon(Icons.history, color: Color(0xFF075E54)),
                        title: const Text('گزارش رویدادها'),
                        subtitle: const Text('تاریخچه تغییرات مالکیت، ادمین‌ها و اعضا'),
                        trailing: const Icon(Icons.chevron_left),
                        onTap: () => Navigator.of(context).push(
                          MaterialPageRoute(
                            builder: (_) => GroupAuditLogsScreen(store: widget.store, groupId: contact.id),
                          ),
                        ),
                      ),
                    ],
                  ],
                ),
              ),
              const SizedBox(height: 12),
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Text(
                    'پیش‌نمایش اعضا (${members.length})',
                    style: const TextStyle(fontSize: 14, fontWeight: FontWeight.bold),
                  ),
                  TextButton(
                    onPressed: () => Navigator.of(context).push(
                      MaterialPageRoute(
                        builder: (_) => GroupMembersScreen(store: widget.store, groupId: contact.id),
                      ),
                    ),
                    child: const Text('مشاهده همه'),
                  ),
                ],
              ),
              ...members.take(5).map((member) {
                final roleLabel = member.role == 'owner'
                    ? 'مالک'
                    : member.role == 'admin'
                        ? 'ادمین'
                        : null;
                final roleColor =
                    member.role == 'owner' ? Colors.amber.shade800 : const Color(0xFF075E54);
                return ListTile(
                  contentPadding: EdgeInsets.zero,
                  leading: AppAvatar(url: member.avatar, radius: 20),
                  title: Text(member.id1 == myId ? '${member.name} (شما)' : member.name),
                  subtitle: Text('شناسه: ${member.id1}', style: const TextStyle(fontSize: 12)),
                  trailing: roleLabel != null
                      ? Container(
                          padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                          decoration: BoxDecoration(
                            color: roleColor.withAlpha(30),
                            borderRadius: BorderRadius.circular(6),
                          ),
                          child: Text(
                            roleLabel,
                            style: TextStyle(fontSize: 11, fontWeight: FontWeight.bold, color: roleColor),
                          ),
                        )
                      : null,
                  onTap: () async {
                    if (member.id1 == myId) return;
                    final dm = await widget.store.addOrOpenContact(member.id1, name: member.name);
                    if (!context.mounted || dm == null) return;
                    Navigator.of(context).push(
                      MaterialPageRoute(
                        builder: (_) => ChatScreen(store: widget.store, contactId: dm.id),
                      ),
                    );
                  },
                );
              }),
              const Divider(height: 28),
              if (isOwner) ...[
                OutlinedButton.icon(
                  style: OutlinedButton.styleFrom(
                    foregroundColor: Colors.amber.shade900,
                    side: BorderSide(color: Colors.amber.shade300),
                    padding: const EdgeInsets.symmetric(vertical: 13),
                  ),
                  onPressed: () => _showTransferOwnershipFlow(contact, myId),
                  icon: const Icon(Icons.swap_horiz),
                  label: const Text('انتقال مالکیت گروه'),
                ),
                const SizedBox(height: 10),
                OutlinedButton.icon(
                  style: OutlinedButton.styleFrom(
                    foregroundColor: Colors.red,
                    side: BorderSide(color: Colors.red.shade200),
                    padding: const EdgeInsets.symmetric(vertical: 13),
                  ),
                  onPressed: () => _confirmLeave(contact, myId),
                  icon: const Icon(Icons.exit_to_app),
                  label: Text(contact.isChannel ? 'خروج از کانال' : 'ترک گروه'),
                ),
                const SizedBox(height: 10),
                FilledButton.icon(
                  style: FilledButton.styleFrom(
                    backgroundColor: Colors.red.shade700,
                    padding: const EdgeInsets.symmetric(vertical: 14),
                  ),
                  onPressed: () => _confirmDeleteGroup(contact),
                  icon: const Icon(Icons.delete_forever),
                  label: Text(contact.isChannel ? 'حذف دائمی کانال' : 'حذف دائمی گروه'),
                ),
              ] else ...[
                OutlinedButton.icon(
                  style: OutlinedButton.styleFrom(
                    foregroundColor: Colors.red,
                    side: BorderSide(color: Colors.red.shade200),
                    padding: const EdgeInsets.symmetric(vertical: 14),
                  ),
                  onPressed: () => _confirmLeave(contact, myId),
                  icon: const Icon(Icons.exit_to_app),
                  label: Text(contact.isChannel ? 'خروج از کانال' : 'ترک گروه'),
                ),
              ],
            ],
          ),
        );
      },
    );
  }
}
