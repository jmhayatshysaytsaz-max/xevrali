import 'package:flutter/material.dart';
import '../config/app_config.dart';
import '../models/chat_models.dart';
import '../state/chat_store.dart';
import '../widgets/avatar_image.dart';

class GroupMediaScreen extends StatefulWidget {
  final ChatStore store;
  final String groupId;

  const GroupMediaScreen({
    super.key,
    required this.store,
    required this.groupId,
  });

  @override
  State<GroupMediaScreen> createState() => _GroupMediaScreenState();
}

class _GroupMediaScreenState extends State<GroupMediaScreen> with SingleTickerProviderStateMixin {
  late final TabController _tabCtrl;

  @override
  void initState() {
    super.initState();
    _tabCtrl = TabController(length: 3, vsync: this);
  }

  @override
  void dispose() {
    _tabCtrl.dispose();
    super.dispose();
  }

  String _formatSize(int? bytes) {
    if (bytes == null || bytes <= 0) return '';
    if (bytes < 1024) return '$bytes B';
    if (bytes < 1024 * 1024) return '${(bytes / 1024).toStringAsFixed(1)} KB';
    return '${(bytes / (1024 * 1024)).toStringAsFixed(1)} MB';
  }

  String _formatTime(int ts) {
    final dt = DateTime.fromMillisecondsSinceEpoch(ts);
    return '${dt.year}/${dt.month.toString().padLeft(2, '0')}/${dt.day.toString().padLeft(2, '0')}';
  }

  void _openImagePreview(BuildContext context, ChatAttachment att) {
    final bytes = att.url.startsWith('data:image/') ? tryDecodeDataUrl(att.url) : null;
    final resolvedUrl = AppConfig.resolveMediaUrl(att.url);
    final isNet = resolvedUrl.startsWith('http://') || resolvedUrl.startsWith('https://');
    if (bytes == null && !isNet) return;
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (_) => Scaffold(
          backgroundColor: Colors.black,
          appBar: AppBar(
            backgroundColor: Colors.black,
            foregroundColor: Colors.white,
            title: Text(att.name, style: const TextStyle(fontSize: 14)),
          ),
          body: Center(
            child: InteractiveViewer(
              minScale: 0.5,
              maxScale: 4.0,
              child: bytes != null ? Image.memory(bytes) : Image.network(resolvedUrl),
            ),
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: widget.store,
      builder: (context, _) {
        final msgs = (widget.store.messagesByContact[widget.groupId] ?? const [])
            .where((m) => m.attachment != null)
            .toList()
            .reversed
            .toList();

        final visualMedia = msgs
            .where((m) => m.attachment!.type == 'image' || m.attachment!.type == 'video')
            .toList();
        final audios = msgs.where((m) => m.attachment!.type == 'audio').toList();
        final files = msgs.where((m) => m.attachment!.type == 'file').toList();

        return Scaffold(
          appBar: AppBar(
            title: const Text('رسانه‌ها و فایل‌های اشتراکی'),
            bottom: TabBar(
              controller: _tabCtrl,
              indicatorColor: Colors.white,
              labelColor: Colors.white,
              unselectedLabelColor: Colors.white70,
              tabs: [
                Tab(text: 'تصویر و ویدیو (${visualMedia.length})'),
                Tab(text: 'صوت (${audios.length})'),
                Tab(text: 'فایل (${files.length})'),
              ],
            ),
          ),
          body: TabBarView(
            controller: _tabCtrl,
            children: [
              visualMedia.isEmpty
                  ? const Center(child: Text('هنوز تصویر یا ویدیویی ارسال نشده است.'))
                  : GridView.builder(
                      padding: const EdgeInsets.all(8),
                      gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                        crossAxisCount: 3,
                        crossAxisSpacing: 6,
                        mainAxisSpacing: 6,
                      ),
                      itemCount: visualMedia.length,
                      itemBuilder: (_, idx) {
                        final msg = visualMedia[idx];
                        final att = msg.attachment!;
                        if (att.type == 'video') {
                          return Container(
                            decoration: BoxDecoration(
                              color: Colors.black87,
                              borderRadius: BorderRadius.circular(8),
                            ),
                            child: Column(
                              mainAxisAlignment: MainAxisAlignment.center,
                              children: [
                                const Icon(Icons.play_circle_fill, color: Colors.white, size: 32),
                                const SizedBox(height: 4),
                                Padding(
                                  padding: const EdgeInsets.symmetric(horizontal: 6),
                                  child: Text(
                                    att.name,
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: const TextStyle(color: Colors.white, fontSize: 10),
                                  ),
                                ),
                              ],
                            ),
                          );
                        }
                        final bytes = att.url.startsWith('data:image/')
                            ? tryDecodeDataUrl(att.url)
                            : null;
                        final resolved = AppConfig.resolveMediaUrl(att.url);
                        return InkWell(
                          onTap: () => _openImagePreview(context, att),
                          child: ClipRRect(
                            borderRadius: BorderRadius.circular(8),
                            child: bytes != null
                                ? Image.memory(bytes, fit: BoxFit.cover)
                                : Image.network(
                                    resolved,
                                    fit: BoxFit.cover,
                                    errorBuilder: (_, __, ___) => Container(
                                      color: Colors.grey.shade200,
                                      child: const Icon(Icons.broken_image, color: Colors.grey),
                                    ),
                                  ),
                          ),
                        );
                      },
                    ),
              audios.isEmpty
                  ? const Center(child: Text('هنوز پیام صوتی ارسال نشده است.'))
                  : ListView.builder(
                      itemCount: audios.length,
                      itemBuilder: (_, idx) {
                        final msg = audios[idx];
                        final att = msg.attachment!;
                        final secs = att.durationMs != null ? (att.durationMs! ~/ 1000) : 0;
                        return ListTile(
                          leading: const CircleAvatar(
                            backgroundColor: Color(0xFF075E54),
                            child: Icon(Icons.audiotrack, color: Colors.white),
                          ),
                          title: Text(att.name),
                          subtitle: Text(
                            '${secs}s • ${_formatSize(att.size)} • ${_formatTime(msg.timestamp)}',
                            style: const TextStyle(fontSize: 12),
                          ),
                        );
                      },
                    ),
              files.isEmpty
                  ? const Center(child: Text('هنوز سندی ارسال نشده است.'))
                  : ListView.builder(
                      itemCount: files.length,
                      itemBuilder: (_, idx) {
                        final msg = files[idx];
                        final att = msg.attachment!;
                        return ListTile(
                          leading: const CircleAvatar(
                            backgroundColor: Colors.blueGrey,
                            child: Icon(Icons.insert_drive_file, color: Colors.white),
                          ),
                          title: Text(att.name, maxLines: 1, overflow: TextOverflow.ellipsis),
                          subtitle: Text(
                            '${_formatSize(att.size)} • ${_formatTime(msg.timestamp)}',
                            style: const TextStyle(fontSize: 12),
                          ),
                        );
                      },
                    ),
            ],
          ),
        );
      },
    );
  }
}

class GroupAuditLogsScreen extends StatefulWidget {
  final ChatStore store;
  final String groupId;

  const GroupAuditLogsScreen({
    super.key,
    required this.store,
    required this.groupId,
  });

  @override
  State<GroupAuditLogsScreen> createState() => _GroupAuditLogsScreenState();
}

class _GroupAuditLogsScreenState extends State<GroupAuditLogsScreen> {
  bool _loading = true;
  String? _error;
  List<GroupAuditEntry> _logs = [];

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final fetched = await widget.store.fetchGroupAuditLogs(widget.groupId);
      if (!mounted) return;
      setState(() {
        _logs = fetched;
        _loading = false;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _error = e.toString();
        _loading = false;
      });
    }
  }

  String _formatTs(int ts) {
    final dt = DateTime.fromMillisecondsSinceEpoch(ts);
    final d = '${dt.year}/${dt.month.toString().padLeft(2, '0')}/${dt.day.toString().padLeft(2, '0')}';
    final t = '${dt.hour.toString().padLeft(2, '0')}:${dt.minute.toString().padLeft(2, '0')}';
    return '$d • $t';
  }

  IconData _iconForAction(String action) {
    switch (action) {
      case 'ownership_transferred':
        return Icons.workspace_premium;
      case 'admin_promoted':
      case 'admin_demoted':
      case 'admin_permissions_updated':
        return Icons.admin_panel_settings_outlined;
      case 'member_banned':
      case 'member_unbanned':
        return Icons.gavel;
      case 'member_restricted':
      case 'member_unrestricted':
      case 'group_restrictions_updated':
        return Icons.lock_outline;
      case 'group_deleted':
        return Icons.delete_forever;
      default:
        return Icons.history;
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('گزارش رویدادهای گروه'),
        actions: [
          IconButton(icon: const Icon(Icons.refresh), onPressed: _loading ? null : _load),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : _error != null
              ? Center(
                  child: Padding(
                    padding: const EdgeInsets.all(24),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(_error!, textAlign: TextAlign.center),
                        const SizedBox(height: 12),
                        FilledButton(onPressed: _load, child: const Text('تلاش مجدد')),
                      ],
                    ),
                  ),
                )
              : _logs.isEmpty
                  ? const Center(child: Text('رویدادی ثبت نشده است.'))
                  : ListView.separated(
                      padding: const EdgeInsets.all(12),
                      itemCount: _logs.length,
                      separatorBuilder: (_, __) => const Divider(height: 1),
                      itemBuilder: (_, idx) {
                        final entry = _logs[idx];
                        return ListTile(
                          leading: CircleAvatar(
                            backgroundColor: const Color(0xFF075E54).withAlpha(24),
                            child: Icon(_iconForAction(entry.action), color: const Color(0xFF075E54)),
                          ),
                          title: Text('${entry.actorName} ${entry.details}', style: const TextStyle(fontSize: 13.5)),
                          subtitle: Text(_formatTs(entry.timestamp), style: const TextStyle(fontSize: 11)),
                        );
                      },
                    ),
    );
  }
}
