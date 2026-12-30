import 'package:flutter/material.dart';
import '../models/chat_models.dart';
import '../state/chat_store.dart';
import '../widgets/avatar_image.dart';

class AdminPermissionsScreen extends StatefulWidget {
  final ChatStore store;
  final String groupId;
  final GroupMemberInfo member;
  final bool isNewPromotion;

  const AdminPermissionsScreen({
    super.key,
    required this.store,
    required this.groupId,
    required this.member,
    this.isNewPromotion = false,
  });

  @override
  State<AdminPermissionsScreen> createState() => _AdminPermissionsScreenState();
}

class _AdminPermissionsScreenState extends State<AdminPermissionsScreen> {
  late AdminPermissions _perms;
  bool _saving = false;
  bool _initialized = false;

  void _initFromContact(ChatContact contact) {
    if (_initialized) return;
    _initialized = true;
    final myId = widget.store.currentUser?.id1 ?? '';
    final callerIsOwner = contact.ownerId == myId;
    final callerPerms = contact.permissionsFor(myId);
    final existing = contact.adminPermissions[widget.member.id1];

    if (existing != null && !widget.isNewPromotion) {
      _perms = existing;
    } else if (callerIsOwner) {
      _perms = const AdminPermissions.standard();
    } else {
      // Clamp default standard permissions to caller's own ceiling
      _perms = AdminPermissions(
        addMembers: callerPerms.addMembers,
        removeMembers: callerPerms.removeMembers,
        inviteUsers: callerPerms.inviteUsers,
        manageInviteLinks: callerPerms.manageInviteLinks,
        changeName: callerPerms.changeName,
        changeAvatar: callerPerms.changeAvatar,
        editDescription: callerPerms.editDescription,
        pinMessages: callerPerms.pinMessages,
        deleteMessages: callerPerms.deleteMessages,
        managePolls: callerPerms.managePolls,
        restrictMembers: callerPerms.restrictMembers,
        manageAdmins: false,
      );
    }
  }

  Future<void> _save(ChatContact contact) async {
    setState(() => _saving = true);
    final String? err;
    if (widget.isNewPromotion) {
      err = await widget.store.setGroupAdmin(
        groupId: contact.id,
        memberId: widget.member.id1,
        promote: true,
        permissions: _perms,
      );
    } else {
      err = await widget.store.updateAdminPermissions(
        groupId: contact.id,
        memberId: widget.member.id1,
        permissions: _perms,
      );
    }
    if (!mounted) return;
    setState(() => _saving = false);
    if (err != null) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
      return;
    }
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(
          widget.isNewPromotion
              ? '${widget.member.name} با مجوزهای انتخاب‌شده ادمین شد.'
              : 'دسترسی‌های ${widget.member.name} ذخیره شد.',
        ),
      ),
    );
    Navigator.of(context).pop(true);
  }

  Future<void> _demoteAdmin(ChatContact contact) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('حذف دسترسی ادمین'),
        content: Text('آیا می‌خواهید دسترسی مدیریت ${widget.member.name} را بردارید؟'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('انصراف')),
          FilledButton(
            style: FilledButton.styleFrom(backgroundColor: Colors.red),
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('عزل ادمین'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    setState(() => _saving = true);
    final err = await widget.store.setGroupAdmin(
      groupId: contact.id,
      memberId: widget.member.id1,
      promote: false,
    );
    if (!mounted) return;
    setState(() => _saving = false);
    if (err != null) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
      return;
    }
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text('دسترسی ادمین ${widget.member.name} برداشته شد.')),
    );
    Navigator.of(context).pop(true);
  }

  Widget _buildToggle({
    required String title,
    required String subtitle,
    required IconData icon,
    required bool value,
    required bool allowedByCaller,
    required ValueChanged<bool> onChanged,
  }) {
    return SwitchListTile(
      secondary: Icon(
        icon,
        color: allowedByCaller ? const Color(0xFF075E54) : Colors.grey,
      ),
      title: Text(title),
      subtitle: Text(
        allowedByCaller ? subtitle : '$subtitle (نیازمند داشتن این دسترسی توسط شما)',
        style: TextStyle(fontSize: 12, color: allowedByCaller ? Colors.black54 : Colors.grey),
      ),
      value: value,
      onChanged: _saving || !allowedByCaller ? null : onChanged,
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
            appBar: AppBar(title: const Text('تنظیم دسترسی ادمین')),
            body: const Center(child: Text('این گروه در دسترس نیست.')),
          );
        }
        _initFromContact(contact);

        final callerIsOwner = contact.ownerId == myId;
        final callerPerms = contact.permissionsFor(myId);
        final isAlreadyAdmin = contact.adminIds.contains(widget.member.id1);

        return Scaffold(
          appBar: AppBar(
            title: Text(widget.isNewPromotion ? 'ارتقا به ادمین' : 'دسترسی‌های ادمین'),
            actions: [
              TextButton(
                onPressed: _saving ? null : () => _save(contact),
                child: Text(
                  _saving ? 'ذخیره...' : 'ذخیره',
                  style: const TextStyle(color: Colors.white, fontWeight: FontWeight.bold),
                ),
              ),
            ],
          ),
          body: ListView(
            padding: const EdgeInsets.only(bottom: 32),
            children: [
              Container(
                color: Colors.grey.shade100,
                padding: const EdgeInsets.all(16),
                child: Row(
                  children: [
                    AppAvatar(url: widget.member.avatar, radius: 26),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            widget.member.name,
                            style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold),
                          ),
                          const SizedBox(height: 2),
                          Text(
                            'شناسه: ${widget.member.id1} • ${_perms.enabledCount} از ۱۲ مجوز فعال',
                            style: const TextStyle(fontSize: 12, color: Colors.black54),
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              const Padding(
                padding: EdgeInsets.fromLTRB(16, 16, 16, 4),
                child: Text(
                  'مدیریت اعضا و لینک دعوت',
                  style: TextStyle(fontSize: 13, fontWeight: FontWeight.bold, color: Color(0xFF075E54)),
                ),
              ),
              _buildToggle(
                title: 'افزودن اعضا',
                subtitle: 'امکان اضافه کردن اعضای جدید به گروه',
                icon: Icons.person_add_alt_1_outlined,
                value: _perms.addMembers,
                allowedByCaller: callerIsOwner || callerPerms.addMembers,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(addMembers: v)),
              ),
              _buildToggle(
                title: 'حذف اعضا',
                subtitle: 'امکان اخراج اعضای عادی از گروه',
                icon: Icons.person_remove_outlined,
                value: _perms.removeMembers,
                allowedByCaller: callerIsOwner || callerPerms.removeMembers,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(removeMembers: v)),
              ),
              _buildToggle(
                title: 'دعوت کاربران',
                subtitle: 'امکان دعوت مستقیم کاربران به گفتگو',
                icon: Icons.mail_outline,
                value: _perms.inviteUsers,
                allowedByCaller: callerIsOwner || callerPerms.inviteUsers,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(inviteUsers: v)),
              ),
              _buildToggle(
                title: 'مدیریت لینک دعوت',
                subtitle: 'ساخت، مشاهده و لغو لینک‌های دعوت',
                icon: Icons.link,
                value: _perms.manageInviteLinks,
                allowedByCaller: callerIsOwner || callerPerms.manageInviteLinks,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(manageInviteLinks: v)),
              ),
              const Divider(height: 20),
              const Padding(
                padding: EdgeInsets.fromLTRB(16, 6, 16, 4),
                child: Text(
                  'مشخصات و محتوا',
                  style: TextStyle(fontSize: 13, fontWeight: FontWeight.bold, color: Color(0xFF075E54)),
                ),
              ),
              _buildToggle(
                title: 'تغییر نام گروه/کانال',
                subtitle: 'ویرایش عنوان نمایشی گروه یا کانال',
                icon: Icons.drive_file_rename_outline,
                value: _perms.changeName,
                allowedByCaller: callerIsOwner || callerPerms.changeName,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(changeName: v)),
              ),
              _buildToggle(
                title: 'تغییر تصویر پروفایل',
                subtitle: 'بارگذاری یا تغییر عکس گروه یا کانال',
                icon: Icons.photo_camera_outlined,
                value: _perms.changeAvatar,
                allowedByCaller: callerIsOwner || callerPerms.changeAvatar,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(changeAvatar: v)),
              ),
              _buildToggle(
                title: 'ویرایش توضیحات',
                subtitle: 'تغییر متن معرفی گروه یا کانال',
                icon: Icons.description_outlined,
                value: _perms.editDescription,
                allowedByCaller: callerIsOwner || callerPerms.editDescription,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(editDescription: v)),
              ),
              _buildToggle(
                title: 'سنجاق کردن پیام‌ها',
                subtitle: 'ثبت و حذف پیام سنجاق‌شده در بالای گفتگو',
                icon: Icons.push_pin_outlined,
                value: _perms.pinMessages,
                allowedByCaller: callerIsOwner || callerPerms.pinMessages,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(pinMessages: v)),
              ),
              _buildToggle(
                title: 'حذف پیام دیگران',
                subtitle: 'پاک کردن پیام اعضای دیگر برای همه',
                icon: Icons.delete_sweep_outlined,
                value: _perms.deleteMessages,
                allowedByCaller: callerIsOwner || callerPerms.deleteMessages,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(deleteMessages: v)),
              ),
              _buildToggle(
                title: 'مدیریت نظرسنجی‌ها',
                subtitle: 'ایجاد و بستن نظرسنجی‌های گروه',
                icon: Icons.poll_outlined,
                value: _perms.managePolls,
                allowedByCaller: callerIsOwner || callerPerms.managePolls,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(managePolls: v)),
              ),
              const Divider(height: 20),
              const Padding(
                padding: EdgeInsets.fromLTRB(16, 6, 16, 4),
                child: Text(
                  'محدودیت‌ها و ادمین‌ها',
                  style: TextStyle(fontSize: 13, fontWeight: FontWeight.bold, color: Color(0xFF075E54)),
                ),
              ),
              _buildToggle(
                title: 'محدود کردن و مسدودسازی اعضا',
                subtitle: 'محدودیت موقت/دائمی، مسدودسازی و تنظیم محدودیت گروه',
                icon: Icons.gavel_outlined,
                value: _perms.restrictMembers,
                allowedByCaller: callerIsOwner || callerPerms.restrictMembers,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(restrictMembers: v)),
              ),
              _buildToggle(
                title: 'مدیریت ادمین‌ها',
                subtitle: callerIsOwner
                    ? 'افزودن و تنظیم مجوز ادمین‌های دیگر (فقط مالک)'
                    : 'فقط مالک گروه می‌تواند این مجوز را اعطا کند',
                icon: Icons.admin_panel_settings_outlined,
                value: _perms.manageAdmins,
                allowedByCaller: callerIsOwner,
                onChanged: (v) => setState(() => _perms = _perms.copyWith(manageAdmins: v)),
              ),
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 20, 16, 8),
                child: FilledButton.icon(
                  onPressed: _saving ? null : () => _save(contact),
                  icon: const Icon(Icons.check),
                  label: Text(
                    _saving
                        ? 'در حال ذخیره...'
                        : (widget.isNewPromotion ? 'تایید و ارتقا به ادمین' : 'ذخیره تغییرات'),
                  ),
                ),
              ),
              if (!widget.isNewPromotion && isAlreadyAdmin)
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
                  child: OutlinedButton.icon(
                    style: OutlinedButton.styleFrom(
                      foregroundColor: Colors.red,
                      side: BorderSide(color: Colors.red.shade200),
                    ),
                    onPressed: _saving ? null : () => _demoteAdmin(contact),
                    icon: const Icon(Icons.remove_moderator),
                    label: const Text('حذف دسترسی ادمین'),
                  ),
                ),
            ],
          ),
        );
      },
    );
  }
}
