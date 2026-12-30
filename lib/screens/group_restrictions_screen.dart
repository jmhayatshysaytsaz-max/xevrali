import 'package:flutter/material.dart';
import '../models/chat_models.dart';
import '../state/chat_store.dart';

class GroupRestrictionsScreen extends StatefulWidget {
  final ChatStore store;
  final String groupId;

  const GroupRestrictionsScreen({
    super.key,
    required this.store,
    required this.groupId,
  });

  @override
  State<GroupRestrictionsScreen> createState() => _GroupRestrictionsScreenState();
}

class _GroupRestrictionsScreenState extends State<GroupRestrictionsScreen> {
  late GroupRestrictions _restrictions;
  bool _initialized = false;
  bool _saving = false;

  void _init(ChatContact contact) {
    if (_initialized) return;
    _initialized = true;
    _restrictions = contact.restrictions ??
        (contact.isChannel
            ? const GroupRestrictions.channelDefaults()
            : const GroupRestrictions());
  }

  Future<void> _save(ChatContact contact) async {
    setState(() => _saving = true);
    final err = await widget.store.updateGroupRestrictions(
      groupId: contact.id,
      restrictions: _restrictions,
    );
    if (!mounted) return;
    setState(() => _saving = false);
    if (err != null) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
      return;
    }
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('محدودیت‌های گروه ذخیره شد.')),
    );
    Navigator.of(context).pop(true);
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: widget.store,
      builder: (context, _) {
        final contact = widget.store.contacts.where((c) => c.id == widget.groupId).firstOrNull;
        if (contact == null) {
          return Scaffold(
            appBar: AppBar(title: const Text('محدودیت‌های گروه')),
            body: const Center(child: Text('این گروه در دسترس نیست.')),
          );
        }
        _init(contact);

        return Scaffold(
          appBar: AppBar(
            title: const Text('مجوزهای اعضای عادی'),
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
                margin: const EdgeInsets.all(16),
                padding: const EdgeInsets.all(12),
                decoration: BoxDecoration(
                  color: const Color(0xFF075E54).withAlpha(20),
                  borderRadius: BorderRadius.circular(10),
                ),
                child: const Text(
                  'تعیین کنید اعضای عادی این گروه چه کارهایی را مجاز هستند انجام دهند. مالک و ادمین‌ها طبق دسترسی‌های خود عمل می‌کنند.',
                  style: TextStyle(fontSize: 12.5, height: 1.5),
                ),
              ),
              const Padding(
                padding: EdgeInsets.fromLTRB(16, 4, 16, 4),
                child: Text(
                  'ارسال پیام و محتوا',
                  style: TextStyle(fontSize: 13, fontWeight: FontWeight.bold, color: Color(0xFF075E54)),
                ),
              ),
              SwitchListTile(
                secondary: const Icon(Icons.chat_bubble_outline, color: Color(0xFF075E54)),
                title: const Text('ارسال پیام متنی'),
                subtitle: const Text('با غیرفعال کردن، فقط مدیران می‌توانند پیام بفرستند'),
                value: _restrictions.sendMessages,
                onChanged: _saving
                    ? null
                    : (v) => setState(() => _restrictions = _restrictions.copyWith(sendMessages: v)),
              ),
              SwitchListTile(
                secondary: const Icon(Icons.perm_media_outlined, color: Color(0xFF075E54)),
                title: const Text('ارسال عکس و ویدیو'),
                subtitle: const Text('امکان اشتراک‌گذاری تصاویر و ویدیوها'),
                value: _restrictions.sendMedia,
                onChanged: _saving || !_restrictions.sendMessages
                    ? null
                    : (v) => setState(() => _restrictions = _restrictions.copyWith(sendMedia: v)),
              ),
              SwitchListTile(
                secondary: const Icon(Icons.mic_none, color: Color(0xFF075E54)),
                title: const Text('ارسال پیام صوتی'),
                subtitle: const Text('امکان ضبط و ارسال ویس در گروه'),
                value: _restrictions.sendVoice,
                onChanged: _saving || !_restrictions.sendMessages
                    ? null
                    : (v) => setState(() => _restrictions = _restrictions.copyWith(sendVoice: v)),
              ),
              SwitchListTile(
                secondary: const Icon(Icons.attach_file, color: Color(0xFF075E54)),
                title: const Text('ارسال سند و فایل'),
                subtitle: const Text('امکان ارسال فایل‌های پیوست و اسناد'),
                value: _restrictions.sendFiles,
                onChanged: _saving || !_restrictions.sendMessages
                    ? null
                    : (v) => setState(() => _restrictions = _restrictions.copyWith(sendFiles: v)),
              ),
              SwitchListTile(
                secondary: const Icon(Icons.link, color: Color(0xFF075E54)),
                title: const Text('ارسال لینک'),
                subtitle: const Text('امکان ارسال نشانی‌های اینترنتی در متن پیام'),
                value: _restrictions.sendLinks,
                onChanged: _saving || !_restrictions.sendMessages
                    ? null
                    : (v) => setState(() => _restrictions = _restrictions.copyWith(sendLinks: v)),
              ),
              const Divider(height: 24),
              const Padding(
                padding: EdgeInsets.fromLTRB(16, 4, 16, 4),
                child: Text(
                  'سایر مجوزهای اعضای عادی',
                  style: TextStyle(fontSize: 13, fontWeight: FontWeight.bold, color: Color(0xFF075E54)),
                ),
              ),
              SwitchListTile(
                secondary: const Icon(Icons.person_add_outlined, color: Color(0xFF075E54)),
                title: const Text('افزودن عضو جدید'),
                subtitle: const Text('اجازه اضافه کردن کاربران به گروه توسط اعضای عادی'),
                value: _restrictions.addMembers,
                onChanged: _saving
                    ? null
                    : (v) => setState(() => _restrictions = _restrictions.copyWith(addMembers: v)),
              ),
              SwitchListTile(
                secondary: const Icon(Icons.edit_note, color: Color(0xFF075E54)),
                title: const Text('ویرایش مشخصات گروه'),
                subtitle: const Text('اجازه تغییر نام، عکس و توضیحات گروه'),
                value: _restrictions.editInfo,
                onChanged: _saving
                    ? null
                    : (v) => setState(() => _restrictions = _restrictions.copyWith(editInfo: v)),
              ),
              SwitchListTile(
                secondary: const Icon(Icons.push_pin_outlined, color: Color(0xFF075E54)),
                title: const Text('سنجاق کردن پیام‌ها'),
                subtitle: const Text('اجازه سنجاق یا برداشتن سنجاق پیام توسط اعضا'),
                value: _restrictions.pinMessages,
                onChanged: _saving
                    ? null
                    : (v) => setState(() => _restrictions = _restrictions.copyWith(pinMessages: v)),
              ),
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 20, 16, 8),
                child: FilledButton.icon(
                  onPressed: _saving ? null : () => _save(contact),
                  icon: const Icon(Icons.check),
                  label: Text(_saving ? 'در حال ذخیره...' : 'ذخیره محدودیت‌های گروه'),
                ),
              ),
            ],
          ),
        );
      },
    );
  }
}
