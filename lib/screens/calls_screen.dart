import 'dart:async';
import 'package:flutter/material.dart';
import '../models/chat_models.dart';
import '../services/notification_service.dart';
import '../state/chat_store.dart';
import '../widgets/avatar_image.dart';

class CallsTab extends StatelessWidget {
  final ChatStore store;
  const CallsTab({super.key, required this.store});

  String _formatDuration(int sec) {
    if (sec <= 0) return 'لغو شده';
    final m = sec ~/ 60;
    final s = sec % 60;
    return m > 0 ? '$m دقیقه و $s ثانیه' : '$s ثانیه';
  }

  void _startCall(BuildContext context, ChatContact contact, String type) {
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => ActiveCallScreen(
          store: store,
          contact: contact,
          initialType: type,
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        const Text(
          'تماس سریع با مخاطبین',
          style: TextStyle(fontSize: 12, fontWeight: FontWeight.bold, color: Color(0xFF075E54)),
        ),
        const SizedBox(height: 8),
        Card(
          elevation: 0,
          color: Colors.grey.shade100,
          child: Column(
            children: store.contacts
                .map(
                  (c) => ListTile(
                    leading: AppAvatar(url: c.avatar, radius: 20),
                    title: Text(c.name, style: const TextStyle(fontWeight: FontWeight.bold, fontSize: 14)),
                    subtitle: Text(c.id1 ?? (c.isChannel ? 'کانال' : 'گروه')),
                    trailing: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        IconButton(
                          icon: const Icon(Icons.call, color: Color(0xFF075E54)),
                          onPressed: () => _startCall(context, c, 'voice'),
                        ),
                        IconButton(
                          icon: const Icon(Icons.videocam, color: Color(0xFF075E54)),
                          onPressed: () => _startCall(context, c, 'video'),
                        ),
                      ],
                    ),
                  ),
                )
                .toList(),
          ),
        ),
        const SizedBox(height: 20),
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            const Text(
              'تاریخچه تماس‌ها',
              style: TextStyle(fontSize: 12, fontWeight: FontWeight.bold, color: Colors.grey),
            ),
            if (store.calls.isNotEmpty)
              TextButton.icon(
                onPressed: store.clearCalls,
                icon: const Icon(Icons.delete_outline, size: 16, color: Colors.red),
                label: const Text('پاک کردن تاریخچه', style: TextStyle(fontSize: 12, color: Colors.red)),
              ),
          ],
        ),
        const SizedBox(height: 8),
        if (store.calls.isEmpty)
          const Padding(
            padding: EdgeInsets.symmetric(vertical: 32),
            child: Center(child: Text('هنوز تماسی برقرار نشده است.', style: TextStyle(color: Colors.grey))),
          )
        else
          ...store.calls.map((call) {
            final contact = store.contacts.where((c) => c.id == call.contactId).firstOrNull;
            return ListTile(
              contentPadding: EdgeInsets.zero,
              leading: AppAvatar(url: call.contactAvatar, radius: 20),
              title: Text(call.contactName, style: const TextStyle(fontWeight: FontWeight.bold)),
              subtitle: Text(_formatDuration(call.durationSeconds)),
              trailing: contact != null
                  ? IconButton(
                      icon: Icon(
                        call.type == 'video' ? Icons.videocam : Icons.call,
                        color: const Color(0xFF075E54),
                      ),
                      onPressed: () => _startCall(context, contact, call.type),
                    )
                  : null,
            );
          }),
      ],
    );
  }
}

class ActiveCallScreen extends StatefulWidget {
  final ChatStore store;
  final ChatContact contact;
  final String initialType;

  const ActiveCallScreen({
    super.key,
    required this.store,
    required this.contact,
    required this.initialType,
  });

  @override
  State<ActiveCallScreen> createState() => _ActiveCallScreenState();
}

class _ActiveCallScreenState extends State<ActiveCallScreen> {
  Timer? _timer;
  int _seconds = 0;
  bool _connected = false;
  bool _muted = false;
  bool _speaker = true;
  late bool _videoOn;
  bool _micGranted = true;

  @override
  void initState() {
    super.initState();
    _videoOn = widget.initialType == 'video';
    _initCall();
  }

  Future<void> _initCall() async {
    final granted = await NotificationService.instance.requestMicrophonePermission();
    if (_videoOn) {
      await NotificationService.instance.requestCameraPermission();
    }
    if (!mounted) return;
    setState(() => _micGranted = granted);

    Future.delayed(const Duration(milliseconds: 1400), () {
      if (!mounted) return;
      setState(() => _connected = true);
      _timer = Timer.periodic(const Duration(seconds: 1), (_) {
        if (mounted) setState(() => _seconds++);
      });
    });
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  String _formatTimer(int total) {
    final m = (total ~/ 60).toString().padLeft(2, '0');
    final s = (total % 60).toString().padLeft(2, '0');
    return '$m:$s';
  }

  Future<void> _hangUp() async {
    _timer?.cancel();
    await widget.store.logCall(
      contact: widget.contact,
      type: _videoOn ? 'video' : 'voice',
      durationSeconds: _connected ? _seconds : 0,
    );
    if (mounted) Navigator.pop(context);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: const Color(0xFF0B1F1C),
      body: SafeArea(
        child: LayoutBuilder(
          builder: (context, constraints) => SingleChildScrollView(
            padding: const EdgeInsets.all(24),
            child: ConstrainedBox(
              constraints: BoxConstraints(minHeight: constraints.maxHeight - 48),
              child: Column(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Column(
                    children: [
                      const SizedBox(height: 24),
                      Text(
                        _videoOn ? 'تماس تصویری زِورالی' : 'تماس صوتی زِورالی',
                        style: const TextStyle(color: Color(0xFF6EE7B7), fontSize: 13),
                      ),
                      const SizedBox(height: 18),
                      AppAvatar(url: widget.contact.avatar, radius: 56),
                      const SizedBox(height: 16),
                      Text(
                        widget.contact.name,
                        textAlign: TextAlign.center,
                        style: const TextStyle(
                          color: Colors.white,
                          fontSize: 24,
                          fontWeight: FontWeight.bold,
                        ),
                      ),
                      const SizedBox(height: 8),
                      Text(
                        _connected ? _formatTimer(_seconds) : 'در حال برقراری تماس...',
                        style: const TextStyle(color: Colors.white70, fontSize: 15),
                      ),
                      if (!_micGranted)
                        const Padding(
                          padding: EdgeInsets.only(top: 12),
                          child: Text(
                            'دسترسی میکروفون رد شد — از تنظیمات گوشی فعال کنید',
                            textAlign: TextAlign.center,
                            style: TextStyle(color: Colors.amber, fontSize: 12),
                          ),
                        ),
                    ],
                  ),
                  const SizedBox(height: 24),
                  Container(
                    padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
                    decoration: BoxDecoration(
                      color: Colors.white10,
                      borderRadius: BorderRadius.circular(32),
                    ),
                    child: Row(
                      mainAxisAlignment: MainAxisAlignment.spaceAround,
                      children: [
                        IconButton(
                          icon: Icon(_speaker ? Icons.volume_up : Icons.volume_off, color: Colors.white),
                          onPressed: () => setState(() => _speaker = !_speaker),
                        ),
                        IconButton(
                          icon: Icon(_videoOn ? Icons.videocam : Icons.videocam_off, color: Colors.white),
                          onPressed: () => setState(() => _videoOn = !_videoOn),
                        ),
                        IconButton(
                          icon: Icon(
                            _muted ? Icons.mic_off : Icons.mic,
                            color: _muted ? Colors.amber : Colors.white,
                          ),
                          onPressed: () => setState(() => _muted = !_muted),
                        ),
                        CircleAvatar(
                          radius: 26,
                          backgroundColor: Colors.red,
                          child: IconButton(
                            icon: const Icon(Icons.call_end, color: Colors.white),
                            onPressed: _hangUp,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
