import 'dart:convert';
import 'dart:io';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:image_picker/image_picker.dart';
import '../models/chat_models.dart';
import '../services/notification_service.dart';
import '../state/chat_store.dart';
import '../widgets/avatar_image.dart';
import 'chat_screen.dart';

class SettingsTab extends StatelessWidget {
  final ChatStore store;
  const SettingsTab({super.key, required this.store});

  @override
  Widget build(BuildContext context) {
    final user = store.currentUser;
    if (user == null) return const SizedBox.shrink();

    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        InkWell(
          borderRadius: BorderRadius.circular(14),
          onTap: () {
            Navigator.of(context).push(
              MaterialPageRoute(builder: (_) => AccountScreen(store: store)),
            );
          },
          child: Padding(
            padding: const EdgeInsets.symmetric(vertical: 8),
            child: Row(
              children: [
                AppAvatar(url: user.avatar, radius: 34),
                const SizedBox(width: 14),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(user.fullName, style: const TextStyle(fontSize: 18, fontWeight: FontWeight.bold)),
                      const SizedBox(height: 2),
                      Text('شناسه اصلی: ${user.id1}', style: const TextStyle(fontSize: 13, color: Colors.grey)),
                      Text('شناسه دوم: ${user.id2}', style: const TextStyle(fontSize: 13, color: Colors.grey)),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
        const Divider(height: 28),
        ListTile(
          leading: const Icon(Icons.person_outline, color: Color(0xFF075E54)),
          title: const Text('حساب کاربری'),
          subtitle: const Text('ویرایش نام، تصویر پروفایل و مشاهده رمز عبور'),
          onTap: () {
            Navigator.of(context).push(
              MaterialPageRoute(builder: (_) => AccountScreen(store: store)),
            );
          },
        ),
        ListTile(
          leading: const Icon(Icons.star_outline, color: Colors.amber),
          title: const Text('پیام‌های ستاره‌دار'),
          subtitle: const Text('مشاهده پیام‌های ذخیره شده در گفتگوها'),
          onTap: () {
            Navigator.of(context).push(
              MaterialPageRoute(builder: (_) => StarredMessagesScreen(store: store)),
            );
          },
        ),
        ListTile(
          leading: const Icon(Icons.security, color: Color(0xFF075E54)),
          title: const Text('حریم خصوصی و امنیت'),
          subtitle: const Text('تیک آبی، وضعیت آنلاین و مدیریت گفتگوها'),
          onTap: () {
            Navigator.of(context).push(
              MaterialPageRoute(builder: (_) => PrivacyScreen(store: store)),
            );
          },
        ),
        ListTile(
          leading: const Icon(Icons.share, color: Colors.grey),
          title: const Text('اشتراک‌گذاری آیدی'),
          subtitle: const Text('کپی آیدی ۸ رقمی برای دوستان'),
          onTap: () {
            Clipboard.setData(ClipboardData(text: user.id1));
            ScaffoldMessenger.of(context).showSnackBar(
              const SnackBar(content: Text('شناسه ۸ رقمی شما کپی شد!')),
            );
          },
        ),
        const Divider(height: 28),
        OutlinedButton.icon(
          style: OutlinedButton.styleFrom(
            foregroundColor: Colors.red,
            side: BorderSide(color: Colors.red.shade200),
            padding: const EdgeInsets.symmetric(vertical: 14),
          ),
          onPressed: store.logout,
          icon: const Icon(Icons.logout),
          label: const Text('خروج از حساب', style: TextStyle(fontWeight: FontWeight.bold)),
        ),
      ],
    );
  }
}

class AccountScreen extends StatefulWidget {
  final ChatStore store;
  const AccountScreen({super.key, required this.store});

  @override
  State<AccountScreen> createState() => _AccountScreenState();
}

class _AccountScreenState extends State<AccountScreen> {
  late final TextEditingController _firstCtrl;
  late final TextEditingController _lastCtrl;
  late String _avatar;
  bool _showPwd = false;
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    final u = widget.store.currentUser!;
    _firstCtrl = TextEditingController(text: u.firstName);
    _lastCtrl = TextEditingController(text: u.lastName);
    _avatar = u.avatar;
  }

  @override
  void dispose() {
    _firstCtrl.dispose();
    _lastCtrl.dispose();
    super.dispose();
  }

  Future<void> _pickAvatar() async {
    final file = await ImagePicker().pickImage(source: ImageSource.gallery, maxWidth: 512, imageQuality: 80);
    if (file == null || !mounted) return;
    final bytes = await File(file.path).readAsBytes();
    if (!mounted) return;
    setState(() {
      _avatar = 'data:image/jpeg;base64,${base64Encode(bytes)}';
    });
  }

  @override
  Widget build(BuildContext context) {
    final u = widget.store.currentUser;
    if (u == null) {
      return const Scaffold(body: Center(child: Text('کاربر یافت نشد')));
    }
    return Scaffold(
      appBar: AppBar(title: const Text('حساب کاربری')),
      body: ListView(
        padding: const EdgeInsets.all(20),
        children: [
          Center(
            child: Stack(
              children: [
                AppAvatar(url: _avatar, radius: 46),
                Positioned(
                  bottom: 0,
                  left: 0,
                  child: CircleAvatar(
                    radius: 16,
                    backgroundColor: const Color(0xFF075E54),
                    child: IconButton(
                      padding: EdgeInsets.zero,
                      icon: const Icon(Icons.camera_alt, size: 16, color: Colors.white),
                      onPressed: _pickAvatar,
                    ),
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 20),
          TextField(
            controller: _firstCtrl,
            decoration: const InputDecoration(labelText: 'نام', border: OutlineInputBorder()),
          ),
          const SizedBox(height: 12),
          TextField(
            controller: _lastCtrl,
            decoration: const InputDecoration(labelText: 'نام خانوادگی', border: OutlineInputBorder()),
          ),
          const SizedBox(height: 20),
          Card(
            child: Column(
              children: [
                ListTile(
                  title: const Text('شناسه اول'),
                  subtitle: Text(u.id1),
                  trailing: IconButton(
                    icon: const Icon(Icons.copy),
                    onPressed: () {
                      Clipboard.setData(ClipboardData(text: u.id1));
                      ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('شناسه اول کپی شد')));
                    },
                  ),
                ),
                const Divider(height: 1),
                ListTile(
                  title: const Text('شناسه دوم'),
                  subtitle: Text(u.id2),
                  trailing: IconButton(
                    icon: const Icon(Icons.copy),
                    onPressed: () {
                      Clipboard.setData(ClipboardData(text: u.id2));
                      ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('شناسه دوم کپی شد')));
                    },
                  ),
                ),
                const Divider(height: 1),
                ListTile(
                  title: const Text('رمز عبور ۱۲ رقمی'),
                  subtitle: Text(_showPwd ? (u.password.isNotEmpty ? u.password : 'ذخیره نشده') : '••••••••••••'),
                  trailing: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      IconButton(
                        icon: Icon(_showPwd ? Icons.visibility_off : Icons.visibility),
                        onPressed: () => setState(() => _showPwd = !_showPwd),
                      ),
                      if (u.password.isNotEmpty)
                        IconButton(
                          icon: const Icon(Icons.copy),
                          onPressed: () {
                            Clipboard.setData(ClipboardData(text: u.password));
                            ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('رمز عبور کپی شد')));
                          },
                        ),
                    ],
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 20),
          FilledButton(
            style: FilledButton.styleFrom(padding: const EdgeInsets.symmetric(vertical: 14)),
            onPressed: _saving
                ? null
                : () async {
                    setState(() => _saving = true);
                    final err = await widget.store.updateAccount(
                      firstName: _firstCtrl.text.trim(),
                      lastName: _lastCtrl.text.trim(),
                      avatar: _avatar,
                    );
                    if (!context.mounted) return;
                    setState(() => _saving = false);
                    if (err != null) {
                      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
                      return;
                    }
                    Navigator.pop(context);
                  },
            child: _saving
                ? const SizedBox(
                    width: 20,
                    height: 20,
                    child: CircularProgressIndicator(strokeWidth: 2, color: Colors.white),
                  )
                : const Text('ذخیره تغییرات', style: TextStyle(fontWeight: FontWeight.bold)),
          ),
        ],
      ),
    );
  }
}

class StarredMessagesScreen extends StatelessWidget {
  final ChatStore store;
  const StarredMessagesScreen({super.key, required this.store});

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: store,
      builder: (context, _) {
        final items = <({ChatContact contact, ChatMessage message})>[];
        for (final c in store.contacts) {
          for (final m in store.messagesByContact[c.id] ?? <ChatMessage>[]) {
            if (m.starred) items.add((contact: c, message: m));
          }
        }
        items.sort((a, b) => b.message.timestamp.compareTo(a.message.timestamp));

        return Scaffold(
          appBar: AppBar(title: const Text('پیام‌های ستاره‌دار')),
          body: items.isEmpty
              ? const Center(child: Text('هنوز پیامی ستاره‌دار نشده است.', style: TextStyle(color: Colors.grey)))
              : ListView.separated(
                  itemCount: items.length,
                  separatorBuilder: (_, __) => const Divider(height: 1),
                  itemBuilder: (context, idx) {
                    final entry = items[idx];
                    return ListTile(
                      leading: AppAvatar(url: entry.contact.avatar, radius: 20),
                      title: Text(entry.contact.name, style: const TextStyle(fontWeight: FontWeight.bold, fontSize: 13)),
                      subtitle: Text(entry.message.text.isNotEmpty ? entry.message.text : (entry.message.attachment?.name ?? '')),
                      trailing: IconButton(
                        icon: const Icon(Icons.star, color: Colors.amber),
                        onPressed: () => store.toggleStar(entry.contact.id, entry.message.id),
                      ),
                      onTap: () {
                        Navigator.of(context).push(
                          MaterialPageRoute(
                            builder: (_) => ChatScreen(store: store, contactId: entry.contact.id),
                          ),
                        );
                      },
                    );
                  },
                ),
        );
      },
    );
  }
}

class PrivacyScreen extends StatelessWidget {
  final ChatStore store;
  const PrivacyScreen({super.key, required this.store});

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: store,
      builder: (context, _) => Scaffold(
        appBar: AppBar(title: const Text('حریم خصوصی و امنیت')),
        body: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            SwitchListTile(
              value: store.privacy.readReceipts,
              title: const Text('رسید خواندن پیام (تیک آبی)'),
              subtitle: const Text('نمایش تیک آبی برای پیام‌های خوانده شده'),
              onChanged: (v) => store.updatePrivacy(store.privacy.copyWith(readReceipts: v)),
            ),
            SwitchListTile(
              value: store.privacy.showLastSeen,
              title: const Text('نمایش وضعیت آنلاین'),
              subtitle: const Text('نمایش آنلاین بودن یا آخرین بازدید'),
              onChanged: (v) => store.updatePrivacy(store.privacy.copyWith(showLastSeen: v)),
            ),
            SwitchListTile(
              value: store.privacy.notificationsEnabled,
              title: const Text('اعلان پیام‌های جدید'),
              subtitle: const Text('نمایش اعلان محلی هنگام دریافت پیام'),
              onChanged: (v) async {
                if (v) {
                  await NotificationService.instance.requestNotificationPermission();
                }
                await store.updatePrivacy(store.privacy.copyWith(notificationsEnabled: v));
              },
            ),
            const SizedBox(height: 8),
            OutlinedButton.icon(
              onPressed: () async {
                await NotificationService.instance.requestNotificationPermission();
                await NotificationService.instance.showMessageNotification(
                  title: 'زِورالی',
                  body: 'اعلان‌ها با موفقیت فعال هستند!',
                );
              },
              icon: const Icon(Icons.notifications_active_outlined),
              label: const Text('آزمایش اعلان'),
            ),
            const Divider(height: 24),
            OutlinedButton.icon(
              style: OutlinedButton.styleFrom(foregroundColor: Colors.red),
              onPressed: () async {
                await store.clearAllLocalChats();
                if (context.mounted) Navigator.pop(context);
              },
              icon: const Icon(Icons.delete_forever),
              label: const Text('پاک کردن حافظه گفتگوهای محلی'),
            ),
          ],
        ),
      ),
    );
  }
}
