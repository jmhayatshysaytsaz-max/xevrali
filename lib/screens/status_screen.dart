import 'dart:io';
import 'dart:typed_data';
import 'package:flutter/material.dart';
import 'package:image_picker/image_picker.dart';
import '../config/app_config.dart';
import '../models/chat_models.dart';
import '../state/chat_store.dart';
import '../widgets/avatar_image.dart';

class StatusTab extends StatelessWidget {
  final ChatStore store;
  final void Function(ChatContact contact) onOpenChat;

  const StatusTab({
    super.key,
    required this.store,
    required this.onOpenChat,
  });

  @override
  Widget build(BuildContext context) {
    final me = store.currentUser;
    if (me == null) return const SizedBox.shrink();

    final own = store.statuses.where((s) => s.userId == me.id1).toList();
    final others = store.statuses.where((s) => s.userId != me.id1).toList();

    return RefreshIndicator(
      onRefresh: () => store.syncFromServer(),
      child: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          ListTile(
            contentPadding: EdgeInsets.zero,
            leading: Stack(
              children: [
                AppAvatar(url: me.avatar, radius: 28),
                const Positioned(
                  bottom: 0,
                  left: 0,
                  child: CircleAvatar(
                    radius: 10,
                    backgroundColor: const Color(0xFF075E54),
                    child: const Icon(Icons.add, size: 14, color: Colors.white),
                  ),
                ),
              ],
            ),
            title: const Text('وضعیت من', style: TextStyle(fontWeight: FontWeight.bold)),
            subtitle: Text(
              own.isNotEmpty
                  ? '${own.length} وضعیت فعال • برای مشاهده ضربه بزنید'
                  : 'برای افزودن وضعیت جدید ضربه بزنید',
            ),
            trailing: TextButton(
              onPressed: () {
                Navigator.of(context).push(
                  MaterialPageRoute(builder: (_) => StatusComposerScreen(store: store)),
                );
              },
              child: const Text('وضعیت جدید'),
            ),
            onTap: () {
              if (own.isNotEmpty) {
                Navigator.of(context).push(
                  MaterialPageRoute(
                    builder: (_) => StatusViewerScreen(
                      store: store,
                      status: own.first,
                      isOwn: true,
                      onOpenChat: onOpenChat,
                    ),
                  ),
                );
              } else {
                Navigator.of(context).push(
                  MaterialPageRoute(builder: (_) => StatusComposerScreen(store: store)),
                );
              }
            },
          ),
          const SizedBox(height: 16),
          const Text(
            'به‌روزرسانی‌های اخیر',
            style: TextStyle(fontSize: 12, fontWeight: FontWeight.bold, color: Color(0xFF075E54)),
          ),
          const SizedBox(height: 8),
          if (others.isEmpty)
            const Padding(
              padding: EdgeInsets.symmetric(vertical: 32),
              child: Center(child: Text('وضعیتی ثبت نشده است.', style: TextStyle(color: Colors.grey))),
            )
          else
            ...others.map(
              (st) => ListTile(
                contentPadding: const EdgeInsets.symmetric(vertical: 4),
                leading: CircleAvatar(
                  radius: 26,
                  backgroundColor: const Color(0xFF10B981),
                  child: AppAvatar(url: st.userAvatar, radius: 24),
                ),
                title: Text(st.userName, style: const TextStyle(fontWeight: FontWeight.bold)),
                subtitle: Text(st.text ?? 'وضعیت تصویری', maxLines: 1, overflow: TextOverflow.ellipsis),
                onTap: () {
                  Navigator.of(context).push(
                    MaterialPageRoute(
                      builder: (_) => StatusViewerScreen(
                        store: store,
                        status: st,
                        isOwn: false,
                        onOpenChat: onOpenChat,
                      ),
                    ),
                  );
                },
              ),
            ),
        ],
      ),
    );
  }
}

class StatusComposerScreen extends StatefulWidget {
  final ChatStore store;
  const StatusComposerScreen({super.key, required this.store});

  @override
  State<StatusComposerScreen> createState() => _StatusComposerScreenState();
}

class _StatusComposerScreenState extends State<StatusComposerScreen> {
  final _textCtrl = TextEditingController();
  final _picker = ImagePicker();
  String _bgHex = '#075E54';
  Uint8List? _imageBytes;
  String _imageFileName = 'status.jpg';
  bool _publishing = false;

  static const _colors = ['#075E54', '#128C7E', '#1E3A8A', '#7C3AED', '#BE123C', '#374151'];

  @override
  void dispose() {
    _textCtrl.dispose();
    super.dispose();
  }

  Color _parseColor(String hex) {
    final cleaned = hex.replaceFirst('#', '');
    return Color(int.parse('FF$cleaned', radix: 16));
  }

  Future<void> _pickImage() async {
    final file = await _picker.pickImage(source: ImageSource.gallery, maxWidth: 1280, imageQuality: 80);
    if (file == null || !mounted) return;
    final bytes = await File(file.path).readAsBytes();
    if (!mounted) return;
    setState(() {
      _imageBytes = bytes;
      _imageFileName = file.name.isNotEmpty ? file.name : 'status.jpg';
    });
  }

  Future<void> _publish() async {
    if (_publishing) return;
    final text = _textCtrl.text.trim();
    if (text.isEmpty && _imageBytes == null) return;
    setState(() => _publishing = true);
    final err = await widget.store.publishStatus(
      text: text.isEmpty ? null : text,
      imageBytes: _imageBytes,
      imageFileName: _imageFileName,
      bgColor: _bgHex,
    );
    if (!mounted) return;
    setState(() => _publishing = false);
    if (err != null) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
      return;
    }
    Navigator.pop(context);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: _imageBytes != null ? Colors.black : _parseColor(_bgHex),
      appBar: AppBar(
        backgroundColor: Colors.transparent,
        elevation: 0,
        actions: [
          IconButton(icon: const Icon(Icons.photo), onPressed: _publishing ? null : _pickImage),
          ..._colors.map(
            (hex) => GestureDetector(
              onTap: () => setState(() => _bgHex = hex),
              child: Container(
                margin: const EdgeInsets.symmetric(horizontal: 3, vertical: 16),
                width: 20,
                height: 20,
                decoration: BoxDecoration(
                  color: _parseColor(hex),
                  shape: BoxShape.circle,
                  border: Border.all(
                    color: _bgHex == hex ? Colors.white : Colors.white38,
                    width: 2,
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
      body: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(
          children: [
            Expanded(
              child: Center(
                child: SingleChildScrollView(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      if (_imageBytes != null)
                        Padding(
                          padding: const EdgeInsets.only(bottom: 16),
                          child: Image.memory(
                            _imageBytes!,
                            height: 220,
                            fit: BoxFit.contain,
                          ),
                        ),
                      TextField(
                        controller: _textCtrl,
                        maxLines: 4,
                        textAlign: TextAlign.center,
                        style: const TextStyle(color: Colors.white, fontSize: 22, fontWeight: FontWeight.bold),
                        decoration: const InputDecoration(
                          hintText: 'وضعیت خود را بنویسید...',
                          hintStyle: TextStyle(color: Colors.white54),
                          border: InputBorder.none,
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),
            Align(
              alignment: Alignment.centerLeft,
              child: FilledButton.icon(
                style: FilledButton.styleFrom(backgroundColor: const Color(0xFF10B981)),
                onPressed: _publishing ? null : _publish,
                icon: _publishing
                    ? const SizedBox(
                        width: 16,
                        height: 16,
                        child: CircularProgressIndicator(strokeWidth: 2, color: Colors.white),
                      )
                    : const Icon(Icons.send),
                label: Text(_publishing ? 'در حال انتشار...' : 'انتشار وضعیت'),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class StatusViewerScreen extends StatefulWidget {
  final ChatStore store;
  final StatusItem status;
  final bool isOwn;
  final void Function(ChatContact contact) onOpenChat;

  const StatusViewerScreen({
    super.key,
    required this.store,
    required this.status,
    required this.isOwn,
    required this.onOpenChat,
  });

  @override
  State<StatusViewerScreen> createState() => _StatusViewerScreenState();
}

class _StatusViewerScreenState extends State<StatusViewerScreen> {
  final _replyCtrl = TextEditingController();

  @override
  void dispose() {
    _replyCtrl.dispose();
    super.dispose();
  }

  Color _parseColor(String hex) {
    try {
      return Color(int.parse('FF${hex.replaceFirst('#', '')}', radix: 16));
    } catch (_) {
      return const Color(0xFF075E54);
    }
  }

  @override
  Widget build(BuildContext context) {
    final statusBytes = tryDecodeDataUrl(widget.status.imageUrl);
    final resolvedStatusUrl = widget.status.imageUrl != null
        ? AppConfig.resolveMediaUrl(widget.status.imageUrl!)
        : '';
    final isNetworkImage =
        statusBytes == null &&
        (resolvedStatusUrl.startsWith('http://') || resolvedStatusUrl.startsWith('https://'));

    return Scaffold(
      backgroundColor: widget.status.imageUrl != null ? Colors.black : _parseColor(widget.status.bgColor),
      appBar: AppBar(
        backgroundColor: Colors.black26,
        title: Row(
          children: [
            AppAvatar(url: widget.status.userAvatar, radius: 16),
            const SizedBox(width: 10),
            Expanded(
              child: Text(
                widget.status.userName,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(fontSize: 15),
              ),
            ),
          ],
        ),
        actions: [
          if (widget.isOwn)
            IconButton(
              icon: const Icon(Icons.delete_outline),
              onPressed: () async {
                await widget.store.deleteStatus(widget.status.id);
                if (context.mounted) Navigator.pop(context);
              },
            ),
        ],
      ),
      body: Column(
        children: [
          Expanded(
            child: Center(
              child: SingleChildScrollView(
                padding: const EdgeInsets.all(24),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    if (statusBytes != null)
                      Padding(
                        padding: const EdgeInsets.only(bottom: 16),
                        child: Image.memory(
                          statusBytes,
                          height: 280,
                          fit: BoxFit.contain,
                        ),
                      )
                    else if (isNetworkImage)
                      Padding(
                        padding: const EdgeInsets.only(bottom: 16),
                        child: Image.network(
                          resolvedStatusUrl,
                          height: 280,
                          fit: BoxFit.contain,
                          errorBuilder: (_, __, ___) => const SizedBox(
                            height: 180,
                            child: Center(child: Icon(Icons.broken_image, color: Colors.white54, size: 42)),
                          ),
                        ),
                      ),
                    if (widget.status.text != null)
                      Text(
                        widget.status.text!,
                        textAlign: TextAlign.center,
                        style: const TextStyle(color: Colors.white, fontSize: 22, fontWeight: FontWeight.bold),
                      ),
                  ],
                ),
              ),
            ),
          ),
          if (!widget.isOwn)
            SafeArea(
              top: false,
              child: Padding(
                padding: const EdgeInsets.all(12),
                child: Row(
                  children: [
                    Expanded(
                      child: TextField(
                        controller: _replyCtrl,
                        style: const TextStyle(color: Colors.white),
                        decoration: InputDecoration(
                          hintText: 'پاسخ به وضعیت...',
                          hintStyle: const TextStyle(color: Colors.white70),
                          filled: true,
                          fillColor: Colors.white24,
                          border: OutlineInputBorder(
                            borderRadius: BorderRadius.circular(24),
                            borderSide: BorderSide.none,
                          ),
                        ),
                      ),
                    ),
                    const SizedBox(width: 8),
                    CircleAvatar(
                      backgroundColor: const Color(0xFF075E54),
                      child: IconButton(
                        icon: const Icon(Icons.send, color: Colors.white),
                        onPressed: () async {
                          final text = _replyCtrl.text.trim();
                          if (text.isEmpty) return;
                          final contact = widget.store.contacts
                                  .where((c) => c.id == widget.status.userId || c.id1 == widget.status.userId)
                                  .firstOrNull ??
                              await widget.store.addOrOpenContact(
                                widget.status.userId,
                                name: widget.status.userName,
                              );
                          if (!context.mounted) return;
                          if (contact != null) {
                            final err = await widget.store.sendMessage(
                              contact: contact,
                              text: 'پاسخ به وضعیت: $text',
                            );
                            if (!context.mounted) return;
                            if (err != null) {
                              ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
                              return;
                            }
                            Navigator.pop(context);
                            widget.onOpenChat(contact);
                          }
                        },
                      ),
                    ),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }
}
