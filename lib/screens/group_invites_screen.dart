import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../state/chat_store.dart';

class GroupInvitesScreen extends StatefulWidget {
  final ChatStore store;
  final String groupId;

  const GroupInvitesScreen({
    super.key,
    required this.store,
    required this.groupId,
  });

  @override
  State<GroupInvitesScreen> createState() => _GroupInvitesScreenState();
}

class _GroupInvitesScreenState extends State<GroupInvitesScreen> {
  bool _busy = false;
  int? _inviteHours = 24;

  String _formatExpiry(int? expiresAt) {
    if (expiresAt == null) return 'بدون تاریخ انقضا';
    final dt = DateTime.fromMillisecondsSinceEpoch(expiresAt);
    final diff = dt.difference(DateTime.now());
    if (diff.isNegative) return 'منقضی شده';
    if (diff.inDays >= 1) return 'انقضا تا ${diff.inDays} روز دیگر';
    if (diff.inHours >= 1) return 'انقضا تا ${diff.inHours} ساعت دیگر';
    return 'انقضا تا ${diff.inMinutes + 1} دقیقه دیگر';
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
            appBar: AppBar(title: const Text('لینک دعوت')),
            body: const Center(child: Text('این گروه در دسترس نیست.')),
          );
        }

        final canManage = contact.canManageInvites(myId);

        return Scaffold(
          appBar: AppBar(
            title: Text(contact.isChannel ? 'لینک دعوت کانال' : 'لینک دعوت گروه'),
          ),
          body: ListView(
            padding: const EdgeInsets.all(16),
            children: [
              Container(
                padding: const EdgeInsets.all(14),
                decoration: BoxDecoration(
                  color: const Color(0xFF075E54).withAlpha(18),
                  borderRadius: BorderRadius.circular(12),
                ),
                child: const Text(
                  'با اشتراک‌گذاری لینک یا کد دعوت، کاربران می‌توانند مستقیماً به این گفتگو بپیوندند. کاربران مسدودشده امکان عضویت با لینک را نخواهند داشت.',
                  style: TextStyle(fontSize: 12.5, height: 1.5),
                ),
              ),
              const SizedBox(height: 18),
              if (!canManage)
                const Center(
                  child: Padding(
                    padding: EdgeInsets.all(24),
                    child: Text('شما مجوز مدیریت لینک دعوت را ندارید.'),
                  ),
                )
              else if (contact.inviteCode != null) ...[
                Card(
                  child: Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text(
                          'لینک دعوت فعال',
                          style: TextStyle(fontWeight: FontWeight.bold, fontSize: 14),
                        ),
                        const SizedBox(height: 10),
                        SelectableText(
                          'https://xevrali.app/join/${contact.inviteCode}',
                          style: const TextStyle(
                            fontSize: 14,
                            fontWeight: FontWeight.w600,
                            color: Color(0xFF075E54),
                          ),
                        ),
                        const SizedBox(height: 6),
                        Text(
                          'کد دعوت: ${contact.inviteCode} • ${_formatExpiry(contact.inviteExpiresAt)}',
                          style: const TextStyle(fontSize: 12, color: Colors.black54),
                        ),
                        const SizedBox(height: 14),
                        Row(
                          children: [
                            Expanded(
                              child: FilledButton.icon(
                                onPressed: () {
                                  Clipboard.setData(
                                    ClipboardData(
                                      text: 'https://xevrali.app/join/${contact.inviteCode}',
                                    ),
                                  );
                                  ScaffoldMessenger.of(context).showSnackBar(
                                    const SnackBar(content: Text('لینک دعوت کپی شد.')),
                                  );
                                },
                                icon: const Icon(Icons.copy, size: 18),
                                label: const Text('کپی لینک'),
                              ),
                            ),
                            const SizedBox(width: 8),
                            Expanded(
                              child: OutlinedButton.icon(
                                onPressed: () {
                                  Clipboard.setData(ClipboardData(text: contact.inviteCode!));
                                  ScaffoldMessenger.of(context).showSnackBar(
                                    const SnackBar(content: Text('کد دعوت کپی شد.')),
                                  );
                                },
                                icon: const Icon(Icons.qr_code_2, size: 18),
                                label: const Text('کپی کد'),
                              ),
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                ),
                const SizedBox(height: 16),
                DropdownButtonFormField<int?>(
                  value: _inviteHours,
                  decoration: const InputDecoration(
                    labelText: 'مدت اعتبار لینک جدید',
                    border: OutlineInputBorder(),
                    isDense: true,
                  ),
                  items: const [
                    DropdownMenuItem(value: 1, child: Text('۱ ساعت')),
                    DropdownMenuItem(value: 24, child: Text('۲۴ ساعت')),
                    DropdownMenuItem(value: 168, child: Text('۷ روز')),
                    DropdownMenuItem(value: null, child: Text('بدون انقضا')),
                  ],
                  onChanged: _busy ? null : (v) => setState(() => _inviteHours = v),
                ),
                const SizedBox(height: 12),
                Row(
                  children: [
                    Expanded(
                      child: OutlinedButton.icon(
                        onPressed: _busy
                            ? null
                            : () async {
                                setState(() => _busy = true);
                                final err = await widget.store.createInviteLink(
                                  groupId: contact.id,
                                  expiresInHours: _inviteHours,
                                );
                                if (!context.mounted) return;
                                setState(() => _busy = false);
                                ScaffoldMessenger.of(context).showSnackBar(
                                  SnackBar(content: Text(err ?? 'لینک جدید جایگزین شد.')),
                                );
                              },
                        icon: const Icon(Icons.refresh),
                        label: const Text('تولید لینک جدید'),
                      ),
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: OutlinedButton.icon(
                        style: OutlinedButton.styleFrom(foregroundColor: Colors.red),
                        onPressed: _busy
                            ? null
                            : () async {
                                setState(() => _busy = true);
                                final err = await widget.store.revokeInviteLink(contact.id);
                                if (!context.mounted) return;
                                setState(() => _busy = false);
                                ScaffoldMessenger.of(context).showSnackBar(
                                  SnackBar(content: Text(err ?? 'لینک دعوت لغو شد.')),
                                );
                              },
                        icon: const Icon(Icons.link_off),
                        label: const Text('لغو لینک'),
                      ),
                    ),
                  ],
                ),
              ] else ...[
                DropdownButtonFormField<int?>(
                  value: _inviteHours,
                  decoration: const InputDecoration(
                    labelText: 'مدت اعتبار لینک دعوت',
                    border: OutlineInputBorder(),
                    isDense: true,
                  ),
                  items: const [
                    DropdownMenuItem(value: 1, child: Text('۱ ساعت')),
                    DropdownMenuItem(value: 24, child: Text('۲۴ ساعت')),
                    DropdownMenuItem(value: 168, child: Text('۷ روز')),
                    DropdownMenuItem(value: null, child: Text('بدون انقضا')),
                  ],
                  onChanged: _busy ? null : (v) => setState(() => _inviteHours = v),
                ),
                const SizedBox(height: 14),
                FilledButton.icon(
                  onPressed: _busy
                      ? null
                      : () async {
                          setState(() => _busy = true);
                          final err = await widget.store.createInviteLink(
                            groupId: contact.id,
                            expiresInHours: _inviteHours,
                          );
                          if (!context.mounted) return;
                          setState(() => _busy = false);
                          ScaffoldMessenger.of(context).showSnackBar(
                            SnackBar(content: Text(err ?? 'لینک دعوت ساخته شد.')),
                          );
                        },
                  icon: const Icon(Icons.add_link),
                  label: Text(_busy ? 'در حال ساخت...' : 'ایجاد لینک دعوت'),
                ),
              ],
            ],
          ),
        );
      },
    );
  }
}
