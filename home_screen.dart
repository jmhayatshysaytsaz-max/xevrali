import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import '../models/chat_models.dart';
import '../state/chat_store.dart';
import '../widgets/avatar_image.dart';
import 'calls_screen.dart';
import 'chat_screen.dart';
import 'settings_screens.dart';
import 'status_screen.dart';

class HomeScreen extends StatefulWidget {
  final ChatStore store;
  const HomeScreen({super.key, required this.store});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  int _tabIndex = 0;
  bool _searching = false;
  final _searchCtrl = TextEditingController();

  @override
  void dispose() {
    _searchCtrl.dispose();
    super.dispose();
  }

  void _openChat(ChatContact contact) {
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => ChatScreen(store: widget.store, contactId: contact.id),
      ),
    );
  }

  Future<void> _showNewChatDialog() async {
    final idCtrl = TextEditingController();
    final nameCtrl = TextEditingController();
    String? error;

    try {
      await showDialog(
        context: context,
        builder: (ctx) => StatefulBuilder(
          builder: (ctx, setDialogState) => AlertDialog(
            title: const Text('گفتگوی جدید'),
            content: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Text(
                    'شناسه ۸ رقمی مخاطب را وارد کنید:',
                    style: TextStyle(fontSize: 13, color: Colors.black54),
                  ),
                  const SizedBox(height: 12),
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
                      labelText: 'شناسه ۸ رقمی',
                      border: OutlineInputBorder(),
                      counterText: '',
                    ),
                  ),
                  const SizedBox(height: 10),
                  TextField(
                    controller: nameCtrl,
                    decoration: const InputDecoration(
                      labelText: 'نام نمایشی (اختیاری)',
                      border: OutlineInputBorder(),
                    ),
                  ),
                ],
              ),
            ),
            actions: [
              TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('انصراف')),
              FilledButton(
                onPressed: () async {
                  final id = idCtrl.text.trim();
                  if (!RegExp(r'^\d{8}$').hasMatch(id)) {
                    setDialogState(() => error = 'لطفاً یک شناسه ۸ رقمی معتبر وارد کنید.');
                    return;
                  }
                  final contact = await widget.store.addOrOpenContact(
                    id,
                    name: nameCtrl.text.trim().isEmpty ? null : nameCtrl.text.trim(),
                  );
                  if (contact == null) {
                    setDialogState(
                      () => error = widget.store.actionError ?? 'خطا در افزودن مخاطب',
                    );
                    return;
                  }
                  if (ctx.mounted) Navigator.pop(ctx);
                  if (mounted) {
                    _openChat(contact);
                  }
                },
                child: const Text('شروع گفتگو'),
              ),
            ],
          ),
        ),
      );
    } finally {
      idCtrl.dispose();
      nameCtrl.dispose();
    }
  }

  Future<void> _showNewGroupOrChannelDialog({required String kind}) async {
    final nameCtrl = TextEditingController();
    final descCtrl = TextEditingController();
    final selected = <String>{};
    String? error;
    final directContacts = widget.store.contacts
        .where((c) => !c.isGroup && !c.isChannel && c.id != 'ai-1' && c.id1 != null)
        .toList();

    try {
      await showDialog(
        context: context,
        builder: (ctx) => StatefulBuilder(
          builder: (ctx, setDialogState) => AlertDialog(
            title: Text(kind == 'channel' ? 'کانال جدید' : 'گروه جدید'),
            content: SizedBox(
              width: double.maxFinite,
              child: SingleChildScrollView(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    if (error != null)
                      Padding(
                        padding: const EdgeInsets.only(bottom: 8),
                        child: Text(error!, style: const TextStyle(color: Colors.red, fontSize: 12)),
                      ),
                    TextField(
                      controller: nameCtrl,
                      decoration: InputDecoration(
                        labelText: kind == 'channel' ? 'نام کانال' : 'نام گروه',
                        border: const OutlineInputBorder(),
                      ),
                    ),
                    const SizedBox(height: 10),
                    TextField(
                      controller: descCtrl,
                      maxLines: 2,
                      decoration: const InputDecoration(
                        labelText: 'توضیحات (اختیاری)',
                        border: OutlineInputBorder(),
                      ),
                    ),
                    const SizedBox(height: 12),
                    if (directContacts.isNotEmpty)
                      ConstrainedBox(
                        constraints: const BoxConstraints(maxHeight: 200),
                        child: ListView.builder(
                          shrinkWrap: true,
                          itemCount: directContacts.length,
                          itemBuilder: (_, idx) {
                            final c = directContacts[idx];
                            final memberId = c.id1!;
                            final checked = selected.contains(memberId);
                            return CheckboxListTile(
                              value: checked,
                              title: Text(c.name),
                              subtitle: Text(memberId),
                              onChanged: (v) {
                                setDialogState(() {
                                  if (v == true) {
                                    selected.add(memberId);
                                  } else {
                                    selected.remove(memberId);
                                  }
                                });
                              },
                            );
                          },
                        ),
                      ),
                  ],
                ),
              ),
            ),
            actions: [
              TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('انصراف')),
              FilledButton(
                onPressed: () async {
                  final name = nameCtrl.text.trim();
                  if (name.isEmpty) {
                    setDialogState(() => error = 'نام نمی‌تواند خالی باشد.');
                    return;
                  }
                  final created = await widget.store.createGroupOrChannel(
                    name: name,
                    description: descCtrl.text.trim(),
                    kind: kind,
                    memberIds: selected.toList(),
                  );
                  if (created == null) {
                    setDialogState(
                      () => error = widget.store.actionError ?? 'خطا در ایجاد گروه یا کانال',
                    );
                    return;
                  }
                  if (ctx.mounted) Navigator.pop(ctx);
                  if (mounted) {
                    _openChat(created);
                  }
                },
                child: const Text('ایجاد'),
              ),
            ],
          ),
        ),
      );
    } finally {
      nameCtrl.dispose();
      descCtrl.dispose();
    }
  }

  Future<void> _showJoinInviteDialog() async {
    final codeCtrl = TextEditingController();
    String? error;
    try {
      await showDialog(
        context: context,
        builder: (ctx) => StatefulBuilder(
          builder: (ctx, setDialogState) => AlertDialog(
            title: const Text('عضویت با لینک یا کد دعوت'),
            content: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                if (error != null)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Text(error!, style: const TextStyle(color: Colors.red, fontSize: 12)),
                  ),
                TextField(
                  controller: codeCtrl,
                  autofocus: true,
                  decoration: const InputDecoration(
                    labelText: 'کد یا لینک دعوت',
                    hintText: 'مثلاً https://xevrali.app/join/...',
                    border: OutlineInputBorder(),
                  ),
                ),
              ],
            ),
            actions: [
              TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('انصراف')),
              FilledButton(
                onPressed: () async {
                  final raw = codeCtrl.text.trim();
                  if (raw.isEmpty) {
                    setDialogState(() => error = 'کد دعوت را وارد کنید.');
                    return;
                  }
                  final joined = await widget.store.joinGroupByInvite(raw);
                  if (joined == null) {
                    setDialogState(
                      () => error = widget.store.actionError ?? 'لینک دعوت معتبر نیست.',
                    );
                    return;
                  }
                  if (ctx.mounted) Navigator.pop(ctx);
                  if (mounted) _openChat(joined);
                },
                child: const Text('عضویت'),
              ),
            ],
          ),
        ),
      );
    } finally {
      codeCtrl.dispose();
    }
  }

  void _handleMenuAction(String value) {
    switch (value) {
      case 'new_chat':
        _showNewChatDialog();
        break;
      case 'new_group':
        _showNewGroupOrChannelDialog(kind: 'group');
        break;
      case 'new_channel':
        _showNewGroupOrChannelDialog(kind: 'channel');
        break;
      case 'join_invite':
        _showJoinInviteDialog();
        break;
      case 'starred':
        Navigator.of(context).push(
          MaterialPageRoute(builder: (_) => StarredMessagesScreen(store: widget.store)),
        );
        break;
      case 'status':
        setState(() => _tabIndex = 1);
        break;
      case 'calls':
        setState(() => _tabIndex = 2);
        break;
      case 'account':
        Navigator.of(context).push(
          MaterialPageRoute(builder: (_) => AccountScreen(store: widget.store)),
        );
        break;
      case 'settings':
        setState(() => _tabIndex = 3);
        break;
      case 'logout':
        widget.store.logout();
        break;
    }
  }

  void _showAdaptiveMoreMenu() {
    final isIos = Theme.of(context).platform == TargetPlatform.iOS;
    if (!isIos) return;

    showCupertinoModalPopup(
      context: context,
      builder: (ctx) => CupertinoActionSheet(
        title: const Text('منوی زِورالی'),
        actions: [
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              _handleMenuAction('new_chat');
            },
            child: const Text('گفتگوی جدید (شناسه ۸ رقمی)'),
          ),
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              _handleMenuAction('new_group');
            },
            child: const Text('گروه جدید'),
          ),
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              _handleMenuAction('new_channel');
            },
            child: const Text('کانال جدید'),
          ),
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              _handleMenuAction('join_invite');
            },
            child: const Text('عضویت با لینک دعوت'),
          ),
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              _handleMenuAction('starred');
            },
            child: const Text('پیام‌های ستاره‌دار'),
          ),
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              _handleMenuAction('account');
            },
            child: const Text('حساب کاربری من'),
          ),
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              _handleMenuAction('settings');
            },
            child: const Text('تنظیمات'),
          ),
          CupertinoActionSheetAction(
            isDestructiveAction: true,
            onPressed: () {
              Navigator.pop(ctx);
              _handleMenuAction('logout');
            },
            child: const Text('خروج از حساب'),
          ),
        ],
        cancelButton: CupertinoActionSheetAction(
          onPressed: () => Navigator.pop(ctx),
          child: const Text('بستن'),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final isIos = Theme.of(context).platform == TargetPlatform.iOS;

    return AnimatedBuilder(
      animation: widget.store,
      builder: (context, _) {
        final query = _searchCtrl.text.trim().toLowerCase();
        final contacts = widget.store.contacts.where((c) {
          if (query.isEmpty) return true;
          return c.name.toLowerCase().contains(query) ||
              (c.id1?.contains(query) ?? false) ||
              (c.id2?.contains(query) ?? false);
        }).toList();

        return Scaffold(
          appBar: AppBar(
            title: _searching
                ? TextField(
                    controller: _searchCtrl,
                    autofocus: true,
                    style: const TextStyle(color: Colors.white),
                    decoration: const InputDecoration(
                      hintText: 'جستجو با نام یا آیدی ۸ رقمی...',
                      hintStyle: TextStyle(color: Colors.white70),
                      border: InputBorder.none,
                    ),
                    onChanged: (_) => setState(() {}),
                  )
                : const Text('زِورالی', style: TextStyle(fontWeight: FontWeight.bold)),
            actions: [
              if (_searching)
                IconButton(
                  icon: const Icon(Icons.close),
                  onPressed: () {
                    setState(() {
                      _searching = false;
                      _searchCtrl.clear();
                    });
                  },
                )
              else
                IconButton(
                  icon: const Icon(Icons.search),
                  onPressed: () => setState(() => _searching = true),
                ),
              if (isIos)
                IconButton(
                  icon: const Icon(Icons.more_vert),
                  onPressed: _showAdaptiveMoreMenu,
                )
              else
                PopupMenuButton<String>(
                  onSelected: _handleMenuAction,
                  itemBuilder: (_) => const [
                    PopupMenuItem(value: 'new_chat', child: Text('گفتگوی جدید (شناسه ۸ رقمی)')),
                    PopupMenuItem(value: 'new_group', child: Text('گروه جدید')),
                    PopupMenuItem(value: 'new_channel', child: Text('کانال جدید')),
                    PopupMenuItem(value: 'join_invite', child: Text('عضویت با لینک دعوت')),
                    PopupMenuItem(value: 'starred', child: Text('پیام‌های ستاره‌دار')),
                    PopupMenuItem(value: 'status', child: Text('وضعیت‌ها')),
                    PopupMenuItem(value: 'calls', child: Text('تماس‌ها')),
                    PopupMenuItem(value: 'account', child: Text('حساب کاربری من')),
                    PopupMenuItem(value: 'settings', child: Text('تنظیمات')),
                    PopupMenuDivider(),
                    PopupMenuItem(
                      value: 'logout',
                      child: Text('خروج از حساب', style: TextStyle(color: Colors.red)),
                    ),
                  ],
                ),
            ],
          ),
          body: IndexedStack(
            index: _tabIndex,
            children: [
              _buildChatsTab(contacts),
              StatusTab(store: widget.store, onOpenChat: _openChat),
              CallsTab(store: widget.store),
              SettingsTab(store: widget.store),
            ],
          ),
          floatingActionButton: _tabIndex == 0
              ? FloatingActionButton(
                  backgroundColor: const Color(0xFF075E54),
                  foregroundColor: Colors.white,
                  onPressed: _showNewChatDialog,
                  child: const Icon(Icons.person_add),
                )
              : null,
          bottomNavigationBar: NavigationBar(
            selectedIndex: _tabIndex,
            onDestinationSelected: (idx) => setState(() => _tabIndex = idx),
            destinations: const [
              NavigationDestination(icon: Icon(Icons.chat_bubble_outline), label: 'گفتگو'),
              NavigationDestination(icon: Icon(Icons.donut_large), label: 'وضعیت'),
              NavigationDestination(icon: Icon(Icons.call_outlined), label: 'تماس‌ها'),
              NavigationDestination(icon: Icon(Icons.settings_outlined), label: 'تنظیمات'),
            ],
          ),
        );
      },
    );
  }

  Widget _buildChatsTab(List<ChatContact> contacts) {
    final canAddFromSearch = RegExp(r'^\d{8}$').hasMatch(_searchCtrl.text.trim());

    if (contacts.isEmpty) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Text('مخاطبی یافت نشد.', style: TextStyle(color: Colors.grey)),
              if (canAddFromSearch) ...[
                const SizedBox(height: 12),
                FilledButton.icon(
                  onPressed: () async {
                    final created = await widget.store.addOrOpenContact(_searchCtrl.text.trim());
                    if (!mounted) return;
                    if (created != null) {
                      _openChat(created);
                    } else if (widget.store.actionError != null) {
                      ScaffoldMessenger.of(context).showSnackBar(
                        SnackBar(content: Text(widget.store.actionError!)),
                      );
                    }
                  },
                  icon: const Icon(Icons.person_add),
                  label: Text('شروع گفتگو با ${_searchCtrl.text.trim()}'),
                ),
              ],
            ],
          ),
        ),
      );
    }

    return RefreshIndicator(
      onRefresh: () => widget.store.syncFromServer(),
      child: ListView.separated(
        itemCount: contacts.length,
        separatorBuilder: (_, __) => const Divider(height: 1, indent: 76),
        itemBuilder: (context, index) {
          final contact = contacts[index];
          final msgs = widget.store.messagesByContact[contact.id] ?? [];
          final lastMsg = msgs.isNotEmpty ? msgs.last : null;
          final typingText = widget.store.typingTextFor(contact.id);
          final subtitle = typingText ??
              (lastMsg != null
                  ? (lastMsg.text.isNotEmpty
                      ? lastMsg.text
                      : (lastMsg.attachment?.type == 'image'
                          ? '📷 تصویر'
                          : lastMsg.attachment?.type == 'video'
                              ? '🎬 ویدیو'
                              : lastMsg.attachment?.type == 'audio'
                                  ? '🎤 پیام صوتی'
                                  : '📎 ${lastMsg.attachment?.name ?? 'فایل'}'))
                  : (contact.lastMessage ?? (contact.id1 != null ? 'آیدی: ${contact.id1}' : 'شروع گفتگو')));

          return ListTile(
            contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 6),
            leading: Stack(
              children: [
                AppAvatar(
                  url: contact.avatar,
                  radius: 26,
                  backgroundColor: Colors.grey.shade200,
                ),
                if (widget.store.privacy.showLastSeen && contact.status == 'online' && !contact.blocked)
                  Positioned(
                    bottom: 0,
                    left: 0,
                    child: Container(
                      width: 12,
                      height: 12,
                      decoration: BoxDecoration(
                        color: const Color(0xFF10B981),
                        shape: BoxShape.circle,
                        border: Border.all(color: Colors.white, width: 2),
                      ),
                    ),
                  ),
              ],
            ),
            title: Row(
              children: [
                Expanded(
                  child: Text(
                    contact.name,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontWeight: FontWeight.bold),
                  ),
                ),
                if (contact.muted)
                  const Padding(
                    padding: EdgeInsets.only(right: 6),
                    child: Icon(Icons.volume_off, size: 15, color: Colors.grey),
                  ),
                if (contact.isChannel)
                  const Padding(
                    padding: EdgeInsets.only(right: 6),
                    child: Icon(Icons.campaign, size: 16, color: Color(0xFF075E54)),
                  )
                else if (contact.isGroup)
                  const Padding(
                    padding: EdgeInsets.only(right: 6),
                    child: Icon(Icons.group, size: 16, color: Color(0xFF075E54)),
                  ),
              ],
            ),
            subtitle: Text(
              subtitle,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: typingText != null
                  ? const TextStyle(color: Color(0xFF075E54), fontWeight: FontWeight.w600)
                  : null,
            ),
            trailing: lastMsg != null
                ? Text(
                    TimeOfDay.fromDateTime(
                      DateTime.fromMillisecondsSinceEpoch(lastMsg.timestamp),
                    ).format(context),
                    style: const TextStyle(fontSize: 11, color: Colors.grey),
                  )
                : null,
            onTap: () => _openChat(contact),
          );
        },
      ),
    );
  }
}
