import 'package:flutter/material.dart';
import '../models/chat_models.dart';
import '../state/chat_store.dart';
import '../widgets/avatar_image.dart';
import 'admin_permissions_screen.dart';
import 'chat_screen.dart';

class GroupMembersScreen extends StatefulWidget {
  final ChatStore store;
  final String groupId;

  const GroupMembersScreen({
    super.key,
    required this.store,
    required this.groupId,
  });

  @override
  State<GroupMembersScreen> createState() => _GroupMembersScreenState();
}

class _GroupMembersScreenState extends State<GroupMembersScreen> with SingleTickerProviderStateMixin {
  final _searchCtrl = TextEditingController();
  late final TabController _tabCtrl;

  @override
  void initState() {
    super.initState();
    _tabCtrl = TabController(length: 3, vsync: this);
  }

  @override
  void dispose() {
    _searchCtrl.dispose();
    _tabCtrl.dispose();
    super.dispose();
  }

  String _formatDateTime(int? ts) {
    if (ts == null || ts <= 0) return 'نامشخص';
    final dt = DateTime.fromMillisecondsSinceEpoch(ts);
    return '${dt.year}/${dt.month.toString().padLeft(2, '0')}/${dt.day.toString().padLeft(2, '0')}';
  }

  String _formatRestrictionExpiry(int? expiresAt) {
    if (expiresAt == null) return 'محدودیت دائمی';
    final diff = DateTime.fromMillisecondsSinceEpoch(expiresAt).difference(DateTime.now());
    if (diff.isNegative) return 'منقضی شده';
    if (diff.inDays >= 1) return 'تا ${diff.inDays} روز دیگر';
    if (diff.inHours >= 1) return 'تا ${diff.inHours} ساعت دیگر';
    return 'تا ${diff.inMinutes + 1} دقیقه دیگر';
  }

  Future<void> _showAddMemberDialog(ChatContact contact) async {
    final idCtrl = TextEditingController();
    final directContacts = widget.store.contacts
        .where((c) => !c.isGroup && !c.isChannel && c.id != 'ai-1' && c.id1 != null && !contact.members.contains(c.id1))
        .toList();
    String? error;

    try {
      await showDialog(
        context: context,
        builder: (ctx) => StatefulBuilder(
          builder: (ctx, setDialogState) => AlertDialog(
            title: const Text('افزودن عضو به گروه'),
            content: SizedBox(
              width: 340,
              child: SingleChildScrollView(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    if (error != null)
                      Padding(
                        padding: const EdgeInsets.only(bottom: 8),
                        child: Text(error!, style: const TextStyle(color: Colors.red, fontSize: 12)),
                      ),
                    TextField(
                      controller: idCtrl,
                      keyboardType: TextInputType.number,
                      maxLength: 8,
                      decoration: const InputDecoration(
                        labelText: 'شناسه ۸ رقمی کاربر',
                        border: OutlineInputBorder(),
                        counterText: '',
                      ),
                    ),
                    if (directContacts.isNotEmpty) ...[
                      const SizedBox(height: 14),
                      const Text(
                        'انتخاب سریع از مخاطبین',
                        style: TextStyle(fontSize: 12, fontWeight: FontWeight.bold, color: Colors.black54),
                      ),
                      const SizedBox(height: 6),
                      ...directContacts.take(6).map(
                        (dc) => ListTile(
                          dense: true,
                          contentPadding: EdgeInsets.zero,
                          leading: AppAvatar(url: dc.avatar, radius: 16),
                          title: Text(dc.name, style: const TextStyle(fontSize: 13)),
                          subtitle: Text(dc.id1 ?? '', style: const TextStyle(fontSize: 11)),
                          trailing: TextButton(
                            onPressed: () async {
                              final err = await widget.store.addGroupMember(contact.id, dc.id1!);
                              if (!ctx.mounted) return;
                              if (err != null) {
                                setDialogState(() => error = err);
                              } else {
                                Navigator.pop(ctx);
                                if (mounted) {
                                  ScaffoldMessenger.of(context).showSnackBar(
                                    SnackBar(content: Text('${dc.name} به گروه اضافه شد.')),
                                  );
                                }
                              }
                            },
                            child: const Text('افزودن'),
                          ),
                        ),
                      ),
                    ],
                  ],
                ),
              ),
            ),
            actions: [
              TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('بستن')),
              FilledButton(
                onPressed: () async {
                  final id = idCtrl.text.trim();
                  if (!RegExp(r'^\d{8}$').hasMatch(id)) {
                    setDialogState(() => error = 'شناسه ۸ رقمی معتبر وارد کنید.');
                    return;
                  }
                  final err = await widget.store.addGroupMember(contact.id, id);
                  if (!ctx.mounted) return;
                  if (err != null) {
                    setDialogState(() => error = err);
                    return;
                  }
                  Navigator.pop(ctx);
                  if (mounted) {
                    ScaffoldMessenger.of(context).showSnackBar(
                      const SnackBar(content: Text('عضو جدید اضافه شد.')),
                    );
                  }
                },
                child: const Text('افزودن'),
              ),
            ],
          ),
        ),
      );
    } finally {
      idCtrl.dispose();
    }
  }

  Future<void> _showRestrictDialog(ChatContact contact, GroupMemberInfo member) async {
    final existing = contact.memberRestrictions[member.id1];
    bool sendMessages = existing?.isActive == true ? existing!.sendMessages : false;
    bool sendMedia = existing?.isActive == true ? existing!.sendMedia : false;
    bool sendVoice = existing?.isActive == true ? existing!.sendVoice : false;
    bool sendFiles = existing?.isActive == true ? existing!.sendFiles : false;
    bool sendLinks = existing?.isActive == true ? existing!.sendLinks : false;
    int? durationMinutes = 60; // 1h default
    final reasonCtrl = TextEditingController(text: existing?.reason ?? '');
    bool busy = false;

    try {
      await showDialog(
        context: context,
        builder: (ctx) => StatefulBuilder(
          builder: (ctx, setDialogState) => AlertDialog(
            title: Text('محدود کردن ${member.name}'),
            content: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  DropdownButtonFormField<int?>(
                    value: durationMinutes,
                    decoration: const InputDecoration(
                      labelText: 'مدت محدودیت',
                      border: OutlineInputBorder(),
                      isDense: true,
                    ),
                    items: const [
                      DropdownMenuItem(value: 15, child: Text('۱۵ دقیقه')),
                      DropdownMenuItem(value: 60, child: Text('۱ ساعت')),
                      DropdownMenuItem(value: 1440, child: Text('۲۴ ساعت')),
                      DropdownMenuItem(value: 10080, child: Text('۷ روز')),
                      DropdownMenuItem(value: null, child: Text('دائمی (تا رفع دستی)')),
                    ],
                    onChanged: busy ? null : (v) => setDialogState(() => durationMinutes = v),
                  ),
                  const SizedBox(height: 10),
                  SwitchListTile(
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: const Text('ارسال پیام متنی'),
                    value: sendMessages,
                    onChanged: busy
                        ? null
                        : (v) => setDialogState(() {
                              sendMessages = v;
                              if (!v) {
                                sendMedia = false;
                                sendVoice = false;
                                sendFiles = false;
                                sendLinks = false;
                              }
                            }),
                  ),
                  SwitchListTile(
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: const Text('ارسال عکس و ویدیو'),
                    value: sendMedia,
                    onChanged: busy || !sendMessages ? null : (v) => setDialogState(() => sendMedia = v),
                  ),
                  SwitchListTile(
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: const Text('ارسال پیام صوتی'),
                    value: sendVoice,
                    onChanged: busy || !sendMessages ? null : (v) => setDialogState(() => sendVoice = v),
                  ),
                  SwitchListTile(
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: const Text('ارسال فایل'),
                    value: sendFiles,
                    onChanged: busy || !sendMessages ? null : (v) => setDialogState(() => sendFiles = v),
                  ),
                  SwitchListTile(
                    dense: true,
                    contentPadding: EdgeInsets.zero,
                    title: const Text('ارسال لینک'),
                    value: sendLinks,
                    onChanged: busy || !sendMessages ? null : (v) => setDialogState(() => sendLinks = v),
                  ),
                  const SizedBox(height: 8),
                  TextField(
                    controller: reasonCtrl,
                    decoration: const InputDecoration(
                      labelText: 'علت (اختیاری)',
                      border: OutlineInputBorder(),
                      isDense: true,
                    ),
                  ),
                ],
              ),
            ),
            actions: [
              TextButton(
                onPressed: busy ? null : () => Navigator.pop(ctx),
                child: const Text('انصراف'),
              ),
              if (member.restricted)
                TextButton(
                  onPressed: busy
                      ? null
                      : () async {
                          setDialogState(() => busy = true);
                          final err = await widget.store.restrictGroupMember(
                            groupId: contact.id,
                            memberId: member.id1,
                            clear: true,
                          );
                          if (ctx.mounted) Navigator.pop(ctx);
                          if (mounted) {
                            ScaffoldMessenger.of(context).showSnackBar(
                              SnackBar(content: Text(err ?? 'محدودیت ${member.name} برداشته شد.')),
                            );
                          }
                        },
                  child: const Text('رفع محدودیت'),
                ),
              FilledButton(
                onPressed: busy
                    ? null
                    : () async {
                        setDialogState(() => busy = true);
                        final err = await widget.store.restrictGroupMember(
                          groupId: contact.id,
                          memberId: member.id1,
                          sendMessages: sendMessages,
                          sendMedia: sendMedia,
                          sendVoice: sendVoice,
                          sendFiles: sendFiles,
                          sendLinks: sendLinks,
                          durationMinutes: durationMinutes,
                          reason: reasonCtrl.text.trim(),
                        );
                        if (ctx.mounted) Navigator.pop(ctx);
                        if (mounted) {
                          ScaffoldMessenger.of(context).showSnackBar(
                            SnackBar(content: Text(err ?? 'محدودیت برای ${member.name} اعمال شد.')),
                          );
                        }
                      },
                child: const Text('اعمال محدودیت'),
              ),
            ],
          ),
        ),
      );
    } finally {
      reasonCtrl.dispose();
    }
  }

  Future<void> _confirmRemove(ChatContact contact, GroupMemberInfo member) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('حذف عضو'),
        content: Text('آیا مطمئن هستید که می‌خواهید ${member.name} را از گروه حذف کنید؟'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('انصراف')),
          FilledButton(
            style: FilledButton.styleFrom(backgroundColor: Colors.red),
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('حذف'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    final err = await widget.store.removeGroupMember(contact.id, member.id1);
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(err ?? '${member.name} از گروه حذف شد.')),
    );
  }

  Future<void> _confirmBan(ChatContact contact, GroupMemberInfo member) async {
    final reasonCtrl = TextEditingController();
    bool? confirmed;
    try {
      confirmed = await showDialog<bool>(
        context: context,
        builder: (ctx) => AlertDialog(
          title: const Text('مسدودسازی عضو'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                '${member.name} از گروه حذف شده و امکان عضویت مجدد حتی با لینک دعوت را نخواهد داشت.',
                style: const TextStyle(fontSize: 13),
              ),
              const SizedBox(height: 12),
              TextField(
                controller: reasonCtrl,
                decoration: const InputDecoration(
                  labelText: 'دلیل مسدودی (اختیاری)',
                  border: OutlineInputBorder(),
                  isDense: true,
                ),
              ),
            ],
          ),
          actions: [
            TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('انصراف')),
            FilledButton(
              style: FilledButton.styleFrom(backgroundColor: Colors.red),
              onPressed: () => Navigator.pop(ctx, true),
              child: const Text('مسدود کردن'),
            ),
          ],
        ),
      );
      if (confirmed != true || !mounted) return;
      final err = await widget.store.banGroupMember(
        groupId: contact.id,
        memberId: member.id1,
        reason: reasonCtrl.text.trim(),
      );
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(err ?? '${member.name} از گروه مسدود شد.')),
      );
    } finally {
      reasonCtrl.dispose();
    }
  }

  void _showMemberActions(ChatContact contact, GroupMemberInfo member, String myId) {
    final isOwner = contact.ownerId == myId;
    final memberIsOwner = member.id1 == contact.ownerId || member.role == 'owner';
    final memberIsAdmin = contact.adminIds.contains(member.id1) || member.role == 'admin';
    final targetPerms = contact.permissionsFor(member.id1);

    final canManageTargetAdmin =
        !memberIsOwner &&
        member.id1 != myId &&
        contact.canManageAdmins(myId) &&
        (isOwner || !targetPerms.manageAdmins);
    final canRestrictTarget =
        !memberIsOwner &&
        member.id1 != myId &&
        contact.canRestrictMembers(myId) &&
        (isOwner || !memberIsAdmin);
    final canRemoveTarget =
        !memberIsOwner &&
        member.id1 != myId &&
        contact.canRemoveMembers(myId) &&
        (!memberIsAdmin || isOwner || (contact.canManageAdmins(myId) && !targetPerms.manageAdmins));

    showModalBottomSheet(
      context: context,
      builder: (ctx) => SafeArea(
        child: Wrap(
          children: [
            Padding(
              padding: const EdgeInsets.all(16),
              child: Row(
                children: [
                  AppAvatar(url: member.avatar, radius: 26),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(member.name, style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold)),
                        const SizedBox(height: 2),
                        Text(
                          'شناسه: ${member.id1} • تاریخ عضویت: ${_formatDateTime(member.joinedAt)}',
                          style: const TextStyle(fontSize: 12, color: Colors.black54),
                        ),
                        if (member.restricted)
                          Padding(
                            padding: const EdgeInsets.only(top: 4),
                            child: Text(
                              'محدود شده (${_formatRestrictionExpiry(member.restrictionExpiresAt)})',
                              style: const TextStyle(fontSize: 11, color: Colors.orange, fontWeight: FontWeight.bold),
                            ),
                          ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
            const Divider(height: 1),
            if (member.id1 != myId)
              ListTile(
                leading: const Icon(Icons.chat_outlined, color: Color(0xFF075E54)),
                title: const Text('ارسال پیام خصوصی'),
                onTap: () async {
                  Navigator.pop(ctx);
                  final dm = await widget.store.addOrOpenContact(member.id1, name: member.name);
                  if (!mounted || dm == null) return;
                  Navigator.of(context).push(
                    MaterialPageRoute(
                      builder: (_) => ChatScreen(store: widget.store, contactId: dm.id),
                    ),
                  );
                },
              ),
            if (canManageTargetAdmin)
              ListTile(
                leading: const Icon(Icons.admin_panel_settings_outlined, color: Color(0xFF075E54)),
                title: Text(memberIsAdmin ? 'تنظیم دسترسی‌های ادمین' : 'ارتقا به ادمین'),
                onTap: () {
                  Navigator.pop(ctx);
                  Navigator.of(context).push(
                    MaterialPageRoute(
                      builder: (_) => AdminPermissionsScreen(
                        store: widget.store,
                        groupId: contact.id,
                        member: member,
                        isNewPromotion: !memberIsAdmin,
                      ),
                    ),
                  );
                },
              ),
            if (canRestrictTarget)
              ListTile(
                leading: Icon(
                  member.restricted ? Icons.lock_open : Icons.block_flipped,
                  color: Colors.orange.shade700,
                ),
                title: Text(member.restricted ? 'مدیریت یا رفع محدودیت' : 'محدود کردن کاربر'),
                onTap: () {
                  Navigator.pop(ctx);
                  _showRestrictDialog(contact, member);
                },
              ),
            if (canRemoveTarget)
              ListTile(
                leading: const Icon(Icons.person_remove_outlined, color: Colors.red),
                title: const Text('حذف از گروه', style: TextStyle(color: Colors.red)),
                onTap: () {
                  Navigator.pop(ctx);
                  _confirmRemove(contact, member);
                },
              ),
            if (canRestrictTarget)
              ListTile(
                leading: const Icon(Icons.gavel, color: Colors.red),
                title: const Text('مسدودسازی دائمی (بن)', style: TextStyle(color: Colors.red)),
                onTap: () {
                  Navigator.pop(ctx);
                  _confirmBan(contact, member);
                },
              ),
          ],
        ),
      ),
    );
  }

  Widget _buildMemberTile(ChatContact contact, GroupMemberInfo member, String myId) {
    final roleLabel = member.role == 'owner'
        ? 'مالک'
        : member.role == 'admin'
            ? 'ادمین'
            : null;
    final roleColor = member.role == 'owner' ? Colors.amber.shade800 : const Color(0xFF075E54);
    return ListTile(
      leading: Stack(
        children: [
          AppAvatar(url: member.avatar, radius: 22),
          if (member.status == 'online')
            Positioned(
              bottom: 0,
              left: 0,
              child: Container(
                width: 10,
                height: 10,
                decoration: BoxDecoration(
                  color: const Color(0xFF10B981),
                  shape: BoxShape.circle,
                  border: Border.all(color: Colors.white, width: 1.5),
                ),
              ),
            ),
        ],
      ),
      title: Text(member.id1 == myId ? '${member.name} (شما)' : member.name),
      subtitle: Text(
        member.restricted
            ? 'شناسه: ${member.id1} • ${_formatRestrictionExpiry(member.restrictionExpiresAt)}'
            : 'شناسه: ${member.id1} • عضویت: ${_formatDateTime(member.joinedAt)}',
        style: const TextStyle(fontSize: 11.5),
      ),
      trailing: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (member.restricted)
            Container(
              margin: const EdgeInsets.only(left: 6),
              padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
              decoration: BoxDecoration(
                color: Colors.orange.withAlpha(30),
                borderRadius: BorderRadius.circular(6),
              ),
              child: const Text(
                'محدود',
                style: TextStyle(fontSize: 10, fontWeight: FontWeight.bold, color: Colors.orange),
              ),
            ),
          if (roleLabel != null)
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
              decoration: BoxDecoration(
                color: roleColor.withAlpha(30),
                borderRadius: BorderRadius.circular(6),
              ),
              child: Text(
                roleLabel,
                style: TextStyle(fontSize: 11, fontWeight: FontWeight.bold, color: roleColor),
              ),
            ),
        ],
      ),
      onTap: () => _showMemberActions(contact, member, myId),
    );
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
            appBar: AppBar(title: const Text('اعضای گروه')),
            body: const Center(child: Text('این گروه در دسترس نیست.')),
          );
        }

        final members = contact.memberProfiles.isNotEmpty
            ? contact.memberProfiles
            : contact.members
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

        final query = _searchCtrl.text.trim().toLowerCase();
        final filteredMembers = query.isEmpty
            ? members
            : members
                .where((m) => m.name.toLowerCase().contains(query) || m.id1.contains(query))
                .toList();
        final restrictedMembers = filteredMembers.where((m) => m.restricted).toList();
        final banned = query.isEmpty
            ? contact.bannedProfiles
            : contact.bannedProfiles
                .where((b) => b.name.toLowerCase().contains(query) || b.id1.contains(query))
                .toList();
        final isAdmin = contact.isAdmin(myId);

        return Scaffold(
          appBar: AppBar(
            title: Text('اعضای ${contact.isChannel ? 'کانال' : 'گروه'} (${members.length})'),
            actions: [
              if (contact.canAddMembers(myId))
                IconButton(
                  tooltip: 'افزودن عضو',
                  icon: const Icon(Icons.person_add_alt_1),
                  onPressed: () => _showAddMemberDialog(contact),
                ),
            ],
            bottom: TabBar(
              controller: _tabCtrl,
              indicatorColor: Colors.white,
              labelColor: Colors.white,
              unselectedLabelColor: Colors.white70,
              tabs: [
                Tab(text: 'همه (${members.length})'),
                Tab(text: 'محدودشده (${restrictedMembers.length})'),
                Tab(text: isAdmin ? 'مسدودها (${contact.bannedProfiles.length})' : 'مسدودها'),
              ],
            ),
          ),
          body: Column(
            children: [
              Padding(
                padding: const EdgeInsets.all(12),
                child: TextField(
                  controller: _searchCtrl,
                  onChanged: (_) => setState(() {}),
                  decoration: InputDecoration(
                    hintText: 'جستجو با نام یا شناسه ۸ رقمی...',
                    prefixIcon: const Icon(Icons.search),
                    suffixIcon: _searchCtrl.text.isNotEmpty
                        ? IconButton(
                            icon: const Icon(Icons.clear),
                            onPressed: () => setState(() => _searchCtrl.clear()),
                          )
                        : null,
                    border: OutlineInputBorder(borderRadius: BorderRadius.circular(12)),
                    isDense: true,
                  ),
                ),
              ),
              Expanded(
                child: TabBarView(
                  controller: _tabCtrl,
                  children: [
                    filteredMembers.isEmpty
                        ? const Center(child: Text('عضوی یافت نشد.'))
                        : ListView.builder(
                            itemCount: filteredMembers.length,
                            itemBuilder: (_, idx) =>
                                _buildMemberTile(contact, filteredMembers[idx], myId),
                          ),
                    restrictedMembers.isEmpty
                        ? const Center(child: Text('هیچ عضو محدودشده‌ای وجود ندارد.'))
                        : ListView.builder(
                            itemCount: restrictedMembers.length,
                            itemBuilder: (_, idx) =>
                                _buildMemberTile(contact, restrictedMembers[idx], myId),
                          ),
                    !isAdmin
                        ? const Center(
                            child: Text('مشاهده فهرست مسدودها فقط برای مدیران امکان‌پذیر است.'),
                          )
                        : banned.isEmpty
                            ? const Center(child: Text('هیچ کاربر مسدودشده‌ای وجود ندارد.'))
                            : ListView.builder(
                                itemCount: banned.length,
                                itemBuilder: (_, idx) {
                                  final b = banned[idx];
                                  return ListTile(
                                    leading: AppAvatar(url: b.avatar, radius: 22),
                                    title: Text(b.name),
                                    subtitle: Text(
                                      b.reason?.isNotEmpty == true
                                          ? 'شناسه: ${b.id1} • علت: ${b.reason}'
                                          : 'شناسه: ${b.id1}',
                                      style: const TextStyle(fontSize: 12),
                                    ),
                                    trailing: contact.canRestrictMembers(myId)
                                        ? PopupMenuButton<String>(
                                            onSelected: (val) async {
                                              final err = await widget.store.unbanGroupMember(
                                                groupId: contact.id,
                                                memberId: b.id1,
                                                reinvite: val == 'unban_reinvite',
                                              );
                                              if (!context.mounted) return;
                                              ScaffoldMessenger.of(context).showSnackBar(
                                                SnackBar(
                                                  content: Text(
                                                    err ??
                                                        (val == 'unban_reinvite'
                                                            ? '${b.name} رفع مسدودی و دوباره دعوت شد.'
                                                            : 'مسدودیت ${b.name} برداشته شد.'),
                                                  ),
                                                ),
                                              );
                                            },
                                            itemBuilder: (_) => [
                                              const PopupMenuItem(
                                                value: 'unban',
                                                child: Text('رفع مسدودیت'),
                                              ),
                                              if (contact.canAddMembers(myId))
                                                const PopupMenuItem(
                                                  value: 'unban_reinvite',
                                                  child: Text('رفع مسدودیت و دعوت مجدد'),
                                                ),
                                            ],
                                          )
                                        : null,
                                  );
                                },
                              ),
                  ],
                ),
              ),
            ],
          ),
        );
      },
    );
  }
}
