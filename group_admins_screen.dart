import 'package:flutter/material.dart';
import '../models/chat_models.dart';
import '../state/chat_store.dart';
import '../widgets/avatar_image.dart';
import 'admin_permissions_screen.dart';

class GroupAdminsScreen extends StatelessWidget {
  final ChatStore store;
  final String groupId;

  const GroupAdminsScreen({
    super.key,
    required this.store,
    required this.groupId,
  });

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

  Future<void> _showPromotePicker(
    BuildContext context,
    ChatContact contact,
    List<GroupMemberInfo> nonAdminMembers,
  ) async {
    if (nonAdminMembers.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('همه اعضای فعلی مدیر یا مالک هستند.')),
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
              title: Text('انتخاب عضو برای ارتقا به ادمین', style: TextStyle(fontWeight: FontWeight.bold)),
            ),
            const Divider(height: 1),
            Flexible(
              child: ListView.builder(
                shrinkWrap: true,
                itemCount: nonAdminMembers.length,
                itemBuilder: (_, idx) {
                  final m = nonAdminMembers[idx];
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
    if (selected == null || !context.mounted) return;
    await Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => AdminPermissionsScreen(
          store: store,
          groupId: contact.id,
          member: selected,
          isNewPromotion: true,
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: store,
      builder: (context, _) {
        final contact = store.contacts.where((c) => c.id == groupId).firstOrNull;
        final myId = store.currentUser?.id1 ?? '';
        if (contact == null) {
          return Scaffold(
            appBar: AppBar(title: const Text('مدیریت ادمین‌ها')),
            body: const Center(child: Text('این گروه در دسترس نیست.')),
          );
        }

        final isOwner = contact.ownerId == myId;
        final canManageAdmins = contact.canManageAdmins(myId);
        final allMembers = _resolveMembers(contact);
        final ownerProfile = allMembers.where((m) => m.id1 == contact.ownerId).firstOrNull;
        final admins = allMembers
            .where((m) => m.id1 != contact.ownerId && contact.adminIds.contains(m.id1))
            .toList();
        final nonAdminMembers = allMembers
            .where((m) => m.id1 != contact.ownerId && !contact.adminIds.contains(m.id1))
            .toList();

        return Scaffold(
          appBar: AppBar(
            title: const Text('مالک و ادمین‌ها'),
          ),
          floatingActionButton: canManageAdmins
              ? FloatingActionButton.extended(
                  onPressed: () => _showPromotePicker(context, contact, nonAdminMembers),
                  icon: const Icon(Icons.person_add_alt_1),
                  label: const Text('افزودن ادمین'),
                )
              : null,
          body: ListView(
            padding: const EdgeInsets.all(16),
            children: [
              const Text(
                'مالک گروه',
                style: TextStyle(fontSize: 13, fontWeight: FontWeight.bold, color: Color(0xFF075E54)),
              ),
              const SizedBox(height: 8),
              Card(
                elevation: 0,
                color: Colors.amber.withAlpha(25),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(12),
                  side: BorderSide(color: Colors.amber.shade200),
                ),
                child: ListTile(
                  leading: AppAvatar(
                    url: ownerProfile?.avatar ?? 'https://picsum.photos/seed/${contact.ownerId}/200',
                    radius: 22,
                  ),
                  title: Text(
                    ownerProfile != null
                        ? (ownerProfile.id1 == myId ? '${ownerProfile.name} (شما)' : ownerProfile.name)
                        : 'کاربر (${contact.ownerId ?? ''})',
                    style: const TextStyle(fontWeight: FontWeight.bold),
                  ),
                  subtitle: Text('شناسه: ${contact.ownerId ?? '-'} • دسترسی کامل'),
                  trailing: Container(
                    padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
                    decoration: BoxDecoration(
                      color: Colors.amber.shade800.withAlpha(30),
                      borderRadius: BorderRadius.circular(8),
                    ),
                    child: Text(
                      'مالک',
                      style: TextStyle(
                        fontSize: 11,
                        fontWeight: FontWeight.bold,
                        color: Colors.amber.shade900,
                      ),
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 20),
              Text(
                'ادمین‌ها (${admins.length})',
                style: const TextStyle(fontSize: 13, fontWeight: FontWeight.bold, color: Color(0xFF075E54)),
              ),
              const SizedBox(height: 8),
              if (admins.isEmpty)
                Container(
                  padding: const EdgeInsets.all(20),
                  decoration: BoxDecoration(
                    color: Colors.grey.shade100,
                    borderRadius: BorderRadius.circular(12),
                  ),
                  child: const Center(
                    child: Text(
                      'هنوز هیچ ادمین دیگری تعیین نشده است.',
                      style: TextStyle(color: Colors.black54, fontSize: 13),
                    ),
                  ),
                )
              else
                ...admins.map((admin) {
                  final perms = contact.permissionsFor(admin.id1);
                  final canEditTarget = canManageAdmins &&
                      admin.id1 != myId &&
                      (isOwner || !perms.manageAdmins);
                  return Card(
                    margin: const EdgeInsets.only(bottom: 8),
                    child: ListTile(
                      leading: AppAvatar(url: admin.avatar, radius: 22),
                      title: Text(admin.id1 == myId ? '${admin.name} (شما)' : admin.name),
                      subtitle: Text(
                        'شناسه: ${admin.id1} • ${perms.enabledCount} از ۱۲ مجوز فعال',
                        style: const TextStyle(fontSize: 12),
                      ),
                      trailing: canEditTarget
                          ? const Icon(Icons.tune, color: Color(0xFF075E54))
                          : (perms.manageAdmins
                              ? const Icon(Icons.shield_outlined, size: 18, color: Colors.grey)
                              : null),
                      onTap: !canEditTarget
                          ? null
                          : () {
                              Navigator.of(context).push(
                                MaterialPageRoute(
                                  builder: (_) => AdminPermissionsScreen(
                                    store: store,
                                    groupId: contact.id,
                                    member: admin,
                                  ),
                                ),
                              );
                            },
                    ),
                  );
                }),
            ],
          ),
        );
      },
    );
  }
}
