import 'dart:async';
import 'dart:io';
import 'dart:typed_data';
import 'package:audioplayers/audioplayers.dart';
import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:image_picker/image_picker.dart';
import 'package:path_provider/path_provider.dart';
import 'package:record/record.dart';
import 'package:video_player/video_player.dart';
import '../config/app_config.dart';
import '../models/chat_models.dart';
import '../services/notification_service.dart';
import '../state/chat_store.dart';
import '../widgets/avatar_image.dart';
import 'calls_screen.dart';
import 'group_info_screen.dart';
import 'settings_screens.dart';

class ChatScreen extends StatefulWidget {
  final ChatStore store;
  final String contactId;

  const ChatScreen({
    super.key,
    required this.store,
    required this.contactId,
  });

  @override
  State<ChatScreen> createState() => _ChatScreenState();
}

class _ChatScreenState extends State<ChatScreen> {
  final _inputCtrl = TextEditingController();
  final _scrollCtrl = ScrollController();
  final _searchCtrl = TextEditingController();
  final _imagePicker = ImagePicker();
  final _audioRecorder = AudioRecorder();
  final Map<String, GlobalKey> _messageKeys = {};

  bool _showEmoji = false;
  bool _searching = false;
  bool _searchingRemote = false;
  List<ChatMessage> _remoteSearchResults = [];
  Timer? _searchDebounce;
  bool _hasInputText = false;
  ChatMessage? _replyingTo;

  // Voice recording state
  bool _isRecording = false;
  int _recordSeconds = 0;
  Timer? _recordTimer;
  String? _recordingPath;

  // Typing state
  Timer? _typingIdleTimer;
  DateTime? _lastTypingSentAt;
  bool _isTypingSent = false;

  static const _emojis = [
    '😀', '😂', '🥰', '😍', '🤔', '👍', '🙏', '❤️', '🔥', '🎉',
    '👏', '✨', '🌹', '😊', '😎', '🤩', '🥳', '💯', '✅', '👋',
  ];

  static const _quickReactions = ['👍', '❤️', '😂', '😮', '😢', '🙏'];

  @override
  void initState() {
    super.initState();
    widget.store.setActiveChatContact(widget.contactId);
    _inputCtrl.addListener(_onInputChanged);
    _scrollCtrl.addListener(_onScroll);
  }

  void _onScroll() {
    if (_searching || widget.store.loadingOlderMessages) return;
    if (_scrollCtrl.hasClients && _scrollCtrl.position.pixels <= 32) {
      if (widget.store.hasMoreByContact[widget.contactId] == true) {
        widget.store.loadOlderMessages(widget.contactId);
      }
    }
  }

  void _onSearchChanged(String raw) {
    setState(() {});
    _searchDebounce?.cancel();
    final q = raw.trim();
    if (q.isEmpty) {
      setState(() {
        _searchingRemote = false;
        _remoteSearchResults = [];
      });
      return;
    }
    _searchDebounce = Timer(const Duration(milliseconds: 350), () async {
      if (!mounted) return;
      setState(() => _searchingRemote = true);
      final hits = await widget.store.searchConversationMessages(widget.contactId, q);
      if (!mounted) return;
      if (_searchCtrl.text.trim() == q) {
        setState(() {
          _remoteSearchResults = hits;
          _searchingRemote = false;
        });
      }
    });
  }

  void _onInputChanged() {
    final trimmed = _inputCtrl.text.trim();
    final has = trimmed.isNotEmpty;
    if (has != _hasInputText && mounted) {
      setState(() => _hasInputText = has);
    }

    if (widget.contactId == 'ai-1') return;

    if (!has) {
      _stopTypingIndicator();
      return;
    }

    final now = DateTime.now();
    if (!_isTypingSent ||
        _lastTypingSentAt == null ||
        now.difference(_lastTypingSentAt!) >= const Duration(seconds: 2)) {
      _isTypingSent = true;
      _lastTypingSentAt = now;
      widget.store.sendTyping(widget.contactId, true);
    }
    _typingIdleTimer?.cancel();
    _typingIdleTimer = Timer(const Duration(seconds: 3), _stopTypingIndicator);
  }

  void _stopTypingIndicator() {
    _typingIdleTimer?.cancel();
    _typingIdleTimer = null;
    if (_isTypingSent) {
      _isTypingSent = false;
      _lastTypingSentAt = null;
      widget.store.sendTyping(widget.contactId, false);
    }
  }

  @override
  void dispose() {
    _stopTypingIndicator();
    widget.store.setActiveChatContact(null);
    _recordTimer?.cancel();
    _searchDebounce?.cancel();
    _audioRecorder.dispose();
    _inputCtrl.removeListener(_onInputChanged);
    _scrollCtrl.removeListener(_onScroll);
    _inputCtrl.dispose();
    _scrollCtrl.dispose();
    _searchCtrl.dispose();
    super.dispose();
  }

  void _scrollToBottom() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (_scrollCtrl.hasClients) {
        _scrollCtrl.animateTo(
          _scrollCtrl.position.maxScrollExtent,
          duration: const Duration(milliseconds: 220),
          curve: Curves.easeOut,
        );
      }
    });
  }

  void _scrollToMessage(String messageId) {
    final key = _messageKeys[messageId];
    final ctx = key?.currentContext;
    if (ctx != null) {
      Scrollable.ensureVisible(
        ctx,
        duration: const Duration(milliseconds: 280),
        curve: Curves.easeInOut,
        alignment: 0.35,
      );
    } else {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('این پیام در صفحه فعلی بارگذاری نشده است.')),
      );
    }
  }

  static final _linkRegex = RegExp(r'(https?:\/\/|www\.|t\.me\/)', caseSensitive: false);

  Future<void> _sendText(ChatContact contact) async {
    final text = _inputCtrl.text.trim();
    if (text.isEmpty) return;
    final myId = widget.store.currentUser?.id1;
    if ((contact.isGroup || contact.isChannel) &&
        !contact.canSendLinks(myId) &&
        _linkRegex.hasMatch(text)) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('ارسال لینک در این گروه برای شما محدود شده است.')),
      );
      return;
    }
    final reply = _replyingTo;
    _stopTypingIndicator();
    _inputCtrl.clear();
    setState(() {
      _showEmoji = false;
      _replyingTo = null;
    });
    final err = await widget.store.sendMessage(
      contact: contact,
      text: text,
      replyToMessage: reply,
    );
    if (err != null && contact.id != 'ai-1' && mounted) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
    }
    _scrollToBottom();
  }

  Future<void> _startVoiceRecording() async {
    _stopTypingIndicator();
    final allowed = await NotificationService.instance.requestMicrophonePermission();
    if (!allowed || !await _audioRecorder.hasPermission()) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('اجازه دسترسی به میکروفون داده نشد.')),
        );
      }
      return;
    }

    final tempDir = await getTemporaryDirectory();
    if (!mounted) return;
    final path = '${tempDir.path}/voice_${DateTime.now().millisecondsSinceEpoch}.m4a';
    await _audioRecorder.start(
      const RecordConfig(encoder: AudioEncoder.aacLc, bitRate: 64000, sampleRate: 22050),
      path: path,
    );
    if (!mounted) return;

    _recordTimer?.cancel();
    setState(() {
      _isRecording = true;
      _recordSeconds = 0;
      _recordingPath = path;
    });
    _recordTimer = Timer.periodic(const Duration(seconds: 1), (_) {
      if (mounted) setState(() => _recordSeconds++);
    });
  }

  Future<void> _cancelVoiceRecording() async {
    _recordTimer?.cancel();
    await _audioRecorder.stop();
    if (_recordingPath != null) {
      final f = File(_recordingPath!);
      if (await f.exists()) await f.delete();
    }
    if (mounted) {
      setState(() {
        _isRecording = false;
        _recordSeconds = 0;
        _recordingPath = null;
      });
    }
  }

  Future<void> _sendVoiceRecording(ChatContact contact) async {
    _recordTimer?.cancel();
    final durationMs = _recordSeconds * 1000;
    final path = await _audioRecorder.stop();
    if (!mounted) return;
    final reply = _replyingTo;
    setState(() {
      _isRecording = false;
      _recordSeconds = 0;
      _recordingPath = null;
      _replyingTo = null;
    });

    if (path == null) return;
    final file = File(path);
    if (!await file.exists()) return;
    final bytes = await file.readAsBytes();
    if (await file.exists()) {
      await file.delete();
    }
    if (!mounted) return;
    if (bytes.length > 9 * 1024 * 1024) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('حجم پیام صوتی بیش از حد مجاز است.')),
      );
      return;
    }

    final fileName = 'voice_${DateTime.now().millisecondsSinceEpoch}.m4a';
    final err = await widget.store.sendMessage(
      contact: contact,
      text: '',
      attachment: ChatAttachment(
        type: 'audio',
        name: fileName,
        url: '',
        size: bytes.length,
        durationMs: durationMs,
      ),
      mediaBytes: bytes,
      mediaMime: 'audio/mp4',
      replyToMessage: reply,
    );
    if (err != null && contact.id != 'ai-1' && mounted) {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
    }
    _scrollToBottom();
  }

  Future<void> _pickImage(ChatContact contact, ImageSource source) async {
    if (source == ImageSource.camera) {
      final allowed = await NotificationService.instance.requestCameraPermission();
      if (!allowed && mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('اجازه دسترسی به دوربین داده نشد.')),
        );
        return;
      }
    }
    final picked = await _imagePicker.pickImage(
      source: source,
      maxWidth: 1280,
      imageQuality: 80,
    );
    if (picked == null || !mounted) return;
    final bytes = await File(picked.path).readAsBytes();
    if (!mounted) return;

    final reply = _replyingTo;
    final caption = _inputCtrl.text.trim();
    _inputCtrl.clear();
    setState(() => _replyingTo = null);

    final err = await widget.store.sendMessage(
      contact: contact,
      text: caption,
      attachment: ChatAttachment(
        type: 'image',
        name: picked.name,
        url: '',
        size: bytes.length,
      ),
      mediaBytes: bytes,
      mediaMime: 'image/jpeg',
      replyToMessage: reply,
    );
    if (!mounted) return;
    if (err != null && contact.id != 'ai-1') {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
      return;
    }
    _scrollToBottom();
  }

  Future<void> _pickVideo(ChatContact contact, ImageSource source) async {
    if (source == ImageSource.camera) {
      final allowed = await NotificationService.instance.requestCameraPermission();
      if (!allowed && mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('اجازه دسترسی به دوربین داده نشد.')),
        );
        return;
      }
    }
    final picked = await _imagePicker.pickVideo(
      source: source,
      maxDuration: const Duration(seconds: 45),
    );
    if (picked == null || !mounted) return;
    final bytes = await File(picked.path).readAsBytes();
    if (!mounted) return;
    if (bytes.length > 9 * 1024 * 1024) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('حداکثر حجم ویدیو مجاز ۹ مگابایت است.')),
      );
      return;
    }

    final reply = _replyingTo;
    final caption = _inputCtrl.text.trim();
    _inputCtrl.clear();
    setState(() => _replyingTo = null);

    final err = await widget.store.sendMessage(
      contact: contact,
      text: caption,
      attachment: ChatAttachment(
        type: 'video',
        name: picked.name,
        url: '',
        size: bytes.length,
      ),
      mediaBytes: bytes,
      mediaMime: 'video/mp4',
      replyToMessage: reply,
    );
    if (!mounted) return;
    if (err != null && contact.id != 'ai-1') {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
      return;
    }
    _scrollToBottom();
  }

  Future<void> _pickFile(ChatContact contact) async {
    final res = await FilePicker.platform.pickFiles(withData: true);
    if (res == null || res.files.isEmpty || !mounted) return;
    final file = res.files.first;
    final bytes = file.bytes ?? (file.path != null ? await File(file.path!).readAsBytes() : null);
    if (bytes == null || !mounted) return;
    if (bytes.length > 9 * 1024 * 1024) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('حداکثر حجم فایل مجاز ۹ مگابایت است.')),
      );
      return;
    }

    final reply = _replyingTo;
    final caption = _inputCtrl.text.trim();
    _inputCtrl.clear();
    setState(() => _replyingTo = null);

    final err = await widget.store.sendMessage(
      contact: contact,
      text: caption,
      attachment: ChatAttachment(
        type: 'file',
        name: file.name,
        url: '',
        size: bytes.length,
      ),
      mediaBytes: bytes,
      mediaMime: 'application/octet-stream',
      replyToMessage: reply,
    );
    if (!mounted) return;
    if (err != null && contact.id != 'ai-1') {
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
      return;
    }
    _scrollToBottom();
  }

  Future<void> _showCreatePollDialog(ChatContact contact) async {
    final questionCtrl = TextEditingController();
    final optCtrls = [TextEditingController(), TextEditingController()];
    bool multipleChoice = false;
    String? error;

    try {
      await showDialog(
        context: context,
        builder: (ctx) => StatefulBuilder(
          builder: (ctx, setDialogState) => AlertDialog(
            title: const Text('ایجاد نظرسنجی'),
            content: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (error != null)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Text(error!, style: const TextStyle(color: Colors.red, fontSize: 12)),
                    ),
                  TextField(
                    controller: questionCtrl,
                    decoration: const InputDecoration(
                      labelText: 'پرسش نظرسنجی',
                      border: OutlineInputBorder(),
                    ),
                  ),
                  const SizedBox(height: 10),
                  ...List.generate(optCtrls.length, (i) {
                    return Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Row(
                        children: [
                          Expanded(
                            child: TextField(
                              controller: optCtrls[i],
                              decoration: InputDecoration(
                                labelText: 'گزینه ${i + 1}',
                                border: const OutlineInputBorder(),
                                isDense: true,
                              ),
                            ),
                          ),
                          if (optCtrls.length > 2)
                            IconButton(
                              icon: const Icon(Icons.close, size: 18),
                              onPressed: () {
                                setDialogState(() {
                                  final removed = optCtrls.removeAt(i);
                                  removed.dispose();
                                });
                              },
                            ),
                        ],
                      ),
                    );
                  }),
                  if (optCtrls.length < 6)
                    Align(
                      alignment: Alignment.centerRight,
                      child: TextButton.icon(
                        onPressed: () {
                          setDialogState(() => optCtrls.add(TextEditingController()));
                        },
                        icon: const Icon(Icons.add),
                        label: const Text('افزودن گزینه'),
                      ),
                    ),
                  CheckboxListTile(
                    contentPadding: EdgeInsets.zero,
                    value: multipleChoice,
                    title: const Text('امکان انتخاب چند گزینه', style: TextStyle(fontSize: 13)),
                    onChanged: (v) => setDialogState(() => multipleChoice = v == true),
                  ),
                ],
              ),
            ),
            actions: [
              TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('انصراف')),
              FilledButton(
                onPressed: () async {
                  final q = questionCtrl.text.trim();
                  final opts = optCtrls.map((c) => c.text.trim()).where((s) => s.isNotEmpty).toList();
                  if (q.isEmpty || opts.length < 2) {
                    setDialogState(() => error = 'پرسش و حداقل دو گزینه وارد کنید.');
                    return;
                  }
                  final err = await widget.store.createPoll(
                    groupId: contact.id,
                    question: q,
                    options: opts,
                    multipleChoice: multipleChoice,
                  );
                  if (err != null) {
                    setDialogState(() => error = err);
                    return;
                  }
                  if (ctx.mounted) Navigator.pop(ctx);
                  _scrollToBottom();
                },
                child: const Text('انتشار'),
              ),
            ],
          ),
        ),
      );
    } finally {
      questionCtrl.dispose();
      for (final c in optCtrls) {
        c.dispose();
      }
    }
  }

  void _showAttachmentSheet(ChatContact contact) {
    final myId = widget.store.currentUser?.id1;
    final allowMedia = contact.canSendMedia(myId);
    final allowFiles = contact.canSendFiles(myId);
    final allowPolls = (contact.isGroup || contact.isChannel) && contact.canManagePolls(myId);

    showModalBottomSheet(
      context: context,
      builder: (ctx) => SafeArea(
        child: Wrap(
          children: [
            if (allowMedia) ...[
              ListTile(
                leading: const Icon(Icons.photo_library, color: Colors.purple),
                title: const Text('تصویر از گالری'),
                onTap: () {
                  Navigator.pop(ctx);
                  _pickImage(contact, ImageSource.gallery);
                },
              ),
              ListTile(
                leading: const Icon(Icons.camera_alt, color: Color(0xFF075E54)),
                title: const Text('گرفتن عکس با دوربین'),
                onTap: () {
                  Navigator.pop(ctx);
                  _pickImage(contact, ImageSource.camera);
                },
              ),
              ListTile(
                leading: const Icon(Icons.video_library, color: Colors.deepOrange),
                title: const Text('ویدیو از گالری'),
                onTap: () {
                  Navigator.pop(ctx);
                  _pickVideo(contact, ImageSource.gallery);
                },
              ),
              ListTile(
                leading: const Icon(Icons.videocam, color: Colors.redAccent),
                title: const Text('ضبط ویدیو با دوربین'),
                onTap: () {
                  Navigator.pop(ctx);
                  _pickVideo(contact, ImageSource.camera);
                },
              ),
            ] else
              const ListTile(
                leading: Icon(Icons.perm_media_outlined, color: Colors.grey),
                title: Text('ارسال تصویر و ویدیو محدود شده است', style: TextStyle(color: Colors.grey)),
              ),
            if (allowFiles)
              ListTile(
                leading: const Icon(Icons.insert_drive_file, color: Colors.blue),
                title: const Text('ارسال سند و فایل'),
                onTap: () {
                  Navigator.pop(ctx);
                  _pickFile(contact);
                },
              )
            else
              const ListTile(
                leading: Icon(Icons.insert_drive_file_outlined, color: Colors.grey),
                title: Text('ارسال فایل محدود شده است', style: TextStyle(color: Colors.grey)),
              ),
            if (allowPolls)
              ListTile(
                leading: const Icon(Icons.poll, color: Color(0xFF075E54)),
                title: const Text('ایجاد نظرسنجی'),
                onTap: () {
                  Navigator.pop(ctx);
                  _showCreatePollDialog(contact);
                },
              ),
          ],
        ),
      ),
    );
  }

  Future<void> _showEditMessageDialog(ChatContact contact, ChatMessage msg) async {
    final editCtrl = TextEditingController(text: msg.text);
    String? error;
    try {
      await showDialog(
        context: context,
        builder: (ctx) => StatefulBuilder(
          builder: (ctx, setDialogState) => AlertDialog(
            title: const Text('ویرایش پیام'),
            content: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                if (error != null)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Text(error!, style: const TextStyle(color: Colors.red, fontSize: 12)),
                  ),
                TextField(
                  controller: editCtrl,
                  maxLines: 4,
                  minLines: 1,
                  autofocus: true,
                  decoration: const InputDecoration(
                    border: OutlineInputBorder(),
                    hintText: 'متن جدید پیام...',
                  ),
                ),
              ],
            ),
            actions: [
              TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('انصراف')),
              FilledButton(
                onPressed: () async {
                  final nextText = editCtrl.text.trim();
                  if (nextText.isEmpty) {
                    setDialogState(() => error = 'متن پیام نمی‌تواند خالی باشد.');
                    return;
                  }
                  final err = await widget.store.editMessage(contact.id, msg.id, nextText);
                  if (err != null) {
                    setDialogState(() => error = err);
                    return;
                  }
                  if (ctx.mounted) Navigator.pop(ctx);
                },
                child: const Text('ذخیره'),
              ),
            ],
          ),
        ),
      );
    } finally {
      editCtrl.dispose();
    }
  }

  void _showForwardSheet(ChatMessage msg) {
    final myId = widget.store.currentUser?.id1;
    final targets = widget.store.contacts.where((c) {
      if (c.blocked) return false;
      if ((c.isGroup || c.isChannel) && !c.canSendText(myId)) return false;
      return true;
    }).toList();

    showModalBottomSheet(
      context: context,
      builder: (ctx) => SafeArea(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const ListTile(
              title: Text('هدایت پیام به...', style: TextStyle(fontWeight: FontWeight.bold)),
            ),
            const Divider(height: 1),
            Flexible(
              child: ListView.builder(
                shrinkWrap: true,
                itemCount: targets.length,
                itemBuilder: (_, idx) {
                  final target = targets[idx];
                  return ListTile(
                    leading: AppAvatar(url: target.avatar, radius: 20),
                    title: Text(target.name),
                    onTap: () async {
                      Navigator.pop(ctx);
                      final err = await widget.store.forwardMessage(
                        targetContact: target,
                        sourceMessage: msg,
                      );
                      if (!mounted) return;
                      ScaffoldMessenger.of(context).showSnackBar(
                        SnackBar(
                          content: Text(err ?? 'پیام به ${target.name} هدایت شد.'),
                        ),
                      );
                    },
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
  }

  void _showMessageActions(ChatContact contact, ChatMessage msg) {
    if (msg.isSystem) return;
    final myId = widget.store.currentUser?.id1;
    final isMine = msg.senderId == myId;
    final canPin = contact.canPinMessages(myId);
    final isPinned = contact.pinnedMessageId == msg.id;
    final canDeleteEveryone = isMine || contact.canDeleteOtherMessage(myId, msg.senderId);
    final canClosePoll =
        msg.poll != null && !msg.poll!.closed && (isMine || contact.canManagePolls(myId));

    if (msg.isFailed) {
      showModalBottomSheet(
        context: context,
        builder: (ctx) => SafeArea(
          child: Wrap(
            children: [
              ListTile(
                leading: const Icon(Icons.refresh, color: Color(0xFF075E54)),
                title: const Text('تلاش مجدد برای ارسال'),
                onTap: () {
                  Navigator.pop(ctx);
                  widget.store.retryFailedMessage(contact, msg);
                },
              ),
              ListTile(
                leading: const Icon(Icons.delete_outline, color: Colors.red),
                title: const Text('حذف پیش‌نویس ناموفق', style: TextStyle(color: Colors.red)),
                onTap: () {
                  Navigator.pop(ctx);
                  widget.store.discardFailedMessage(contact.id, msg.id);
                },
              ),
            ],
          ),
        ),
      );
      return;
    }

    showModalBottomSheet(
      context: context,
      builder: (ctx) => SafeArea(
        child: Wrap(
          children: [
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceAround,
                children: _quickReactions.map((emoji) {
                  final reacted = (msg.reactions[emoji] ?? const []).contains(myId);
                  return InkWell(
                    borderRadius: BorderRadius.circular(20),
                    onTap: () {
                      Navigator.pop(ctx);
                      widget.store.toggleReaction(contact.id, msg.id, emoji);
                    },
                    child: Container(
                      padding: const EdgeInsets.all(8),
                      decoration: BoxDecoration(
                        color: reacted
                            ? const Color(0xFF075E54).withAlpha(36)
                            : Colors.grey.shade100,
                        shape: BoxShape.circle,
                      ),
                      child: Text(emoji, style: const TextStyle(fontSize: 22)),
                    ),
                  );
                }).toList(),
              ),
            ),
            const Divider(height: 1),
            ListTile(
              leading: const Icon(Icons.reply, color: Color(0xFF075E54)),
              title: const Text('پاسخ به پیام'),
              onTap: () {
                Navigator.pop(ctx);
                setState(() => _replyingTo = msg);
              },
            ),
            if (msg.poll == null)
              ListTile(
                leading: const Icon(Icons.forward, color: Color(0xFF075E54)),
                title: const Text('هدایت پیام (فوروارد)'),
                onTap: () {
                  Navigator.pop(ctx);
                  _showForwardSheet(msg);
                },
              ),
            if (canClosePoll)
              ListTile(
                leading: const Icon(Icons.lock_clock_outlined, color: Color(0xFF075E54)),
                title: const Text('بستن نظرسنجی'),
                onTap: () async {
                  Navigator.pop(ctx);
                  final err = await widget.store.closePoll(
                    contactId: contact.id,
                    messageId: msg.id,
                  );
                  if (!mounted) return;
                  if (err != null) {
                    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
                  }
                },
              ),
            if (canPin)
              ListTile(
                leading: Icon(
                  isPinned ? Icons.push_pin_outlined : Icons.push_pin,
                  color: const Color(0xFF075E54),
                ),
                title: Text(isPinned ? 'برداشتن سنجاق پیام' : 'سنجاق کردن در گفتگو'),
                onTap: () async {
                  Navigator.pop(ctx);
                  final err = await widget.store.pinMessage(
                    contact.id,
                    isPinned ? null : msg.id,
                  );
                  if (!mounted) return;
                  if (err != null) {
                    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
                  }
                },
              ),
            ListTile(
              leading: Icon(msg.starred ? Icons.star : Icons.star_border, color: Colors.amber),
              title: Text(msg.starred ? 'حذف ستاره' : 'ستاره‌دار کردن'),
              onTap: () {
                Navigator.pop(ctx);
                widget.store.toggleStar(contact.id, msg.id);
              },
            ),
            if (msg.text.isNotEmpty)
              ListTile(
                leading: const Icon(Icons.copy),
                title: const Text('کپی متن پیام'),
                onTap: () {
                  Navigator.pop(ctx);
                  Clipboard.setData(ClipboardData(text: msg.text));
                  ScaffoldMessenger.of(context).showSnackBar(
                    const SnackBar(content: Text('متن پیام کپی شد!')),
                  );
                },
              ),
            if (isMine && msg.text.isNotEmpty && msg.poll == null)
              ListTile(
                leading: const Icon(Icons.edit_outlined, color: Color(0xFF075E54)),
                title: const Text('ویرایش پیام'),
                onTap: () {
                  Navigator.pop(ctx);
                  _showEditMessageDialog(contact, msg);
                },
              ),
            ListTile(
              leading: const Icon(Icons.delete_outline, color: Colors.orange),
              title: const Text('حذف فقط برای من'),
              onTap: () {
                Navigator.pop(ctx);
                widget.store.deleteMessage(contact.id, msg.id, scope: 'me');
              },
            ),
            if (canDeleteEveryone)
              ListTile(
                leading: const Icon(Icons.delete_forever, color: Colors.red),
                title: const Text('حذف برای همه', style: TextStyle(color: Colors.red)),
                onTap: () async {
                  Navigator.pop(ctx);
                  final err = await widget.store.deleteMessage(
                    contact.id,
                    msg.id,
                    scope: 'everyone',
                  );
                  if (err != null && mounted) {
                    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(err)));
                  }
                },
              ),
          ],
        ),
      ),
    );
  }

  void _openInfo(ChatContact contact) {
    if (contact.isGroup || contact.isChannel) {
      Navigator.of(context).push(
        MaterialPageRoute(
          builder: (_) => GroupInfoScreen(store: widget.store, groupId: contact.id),
        ),
      );
      return;
    }
    _showDirectProfileDialog(contact);
  }

  void _showDirectProfileDialog(ChatContact contact) {
    showModalBottomSheet(
      context: context,
      builder: (ctx) => SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(20),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              AppAvatar(url: contact.avatar, radius: 40),
              const SizedBox(height: 12),
              Text(contact.name, style: const TextStyle(fontSize: 19, fontWeight: FontWeight.bold)),
              if (contact.id1 != null) ...[
                const SizedBox(height: 6),
                Text('شناسه اصلی: ${contact.id1}', style: const TextStyle(color: Colors.grey)),
              ],
              const SizedBox(height: 12),
              SwitchListTile(
                value: contact.muted,
                title: const Text('بی‌صدا کردن اعلان‌های این گفتگو'),
                onChanged: (_) {
                  Navigator.pop(ctx);
                  widget.store.toggleMuteChat(contact.id);
                },
              ),
              const SizedBox(height: 12),
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                children: [
                  FilledButton.icon(
                    onPressed: () {
                      Navigator.pop(ctx);
                      Navigator.of(context).push(
                        MaterialPageRoute(
                          builder: (_) => ActiveCallScreen(
                            store: widget.store,
                            contact: contact,
                            initialType: 'voice',
                          ),
                        ),
                      );
                    },
                    icon: const Icon(Icons.call),
                    label: const Text('تماس صوتی'),
                  ),
                  if (contact.id != 'ai-1')
                    OutlinedButton.icon(
                      onPressed: () {
                        Navigator.pop(ctx);
                        widget.store.toggleBlock(contact.id);
                      },
                      icon: const Icon(Icons.block),
                      label: Text(contact.blocked ? 'رفع مسدودی' : 'مسدود کردن'),
                    ),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }

  String _formatRecTime(int sec) {
    final m = (sec ~/ 60).toString().padLeft(2, '0');
    final s = (sec % 60).toString().padLeft(2, '0');
    return '$m:$s';
  }

  String _dateLabel(int ts) {
    final dt = DateTime.fromMillisecondsSinceEpoch(ts);
    final now = DateTime.now();
    final today = DateTime(now.year, now.month, now.day);
    final target = DateTime(dt.year, dt.month, dt.day);
    final diff = today.difference(target).inDays;
    if (diff == 0) return 'امروز';
    if (diff == 1) return 'دیروز';
    return '${dt.year}/${dt.month.toString().padLeft(2, '0')}/${dt.day.toString().padLeft(2, '0')}';
  }

  bool _isSameCalendarDay(int tsA, int tsB) {
    final a = DateTime.fromMillisecondsSinceEpoch(tsA);
    final b = DateTime.fromMillisecondsSinceEpoch(tsB);
    return a.year == b.year && a.month == b.month && a.day == b.day;
  }

  String _senderName(ChatContact contact, String senderId) {
    if (senderId == 'ai-1') return 'هوش مصنوعی زِورالی';
    if (senderId == widget.store.currentUser?.id1) return 'شما';
    if (contact.isGroup || contact.isChannel) {
      final profile = contact.memberProfiles.where((p) => p.id1 == senderId).firstOrNull;
      if (profile != null && profile.name.isNotEmpty) return profile.name;
      return 'کاربر ($senderId)';
    }
    return contact.name;
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: widget.store,
      builder: (context, _) {
        final contact = widget.store.contacts.where((c) => c.id == widget.contactId).firstOrNull;
        if (contact == null) {
          return Scaffold(
            appBar: AppBar(title: const Text('گفتگو')),
            body: Center(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Text('این گفتگو حذف شده یا دیگر در دسترس نیست.'),
                  const SizedBox(height: 12),
                  FilledButton(
                    onPressed: () => Navigator.of(context).popUntil((r) => r.isFirst),
                    child: const Text('بازگشت'),
                  ),
                ],
              ),
            ),
          );
        }

        final myId = widget.store.currentUser?.id1 ?? '';
        final allMessages = widget.store.messagesByContact[contact.id] ?? [];
        final q = _searchCtrl.text.trim().toLowerCase();
        List<ChatMessage> messages = allMessages;
        if (_searching && q.isNotEmpty) {
          final byId = <String, ChatMessage>{};
          for (final m in allMessages) {
            if (m.text.toLowerCase().contains(q)) {
              byId[m.id] = m;
            }
          }
          for (final m in _remoteSearchResults) {
            byId[m.id] = m;
          }
          messages = byId.values.toList()..sort((a, b) => a.timestamp.compareTo(b.timestamp));
        }

        final pinnedMsg = contact.pinnedMessageId != null
            ? allMessages.where((m) => m.id == contact.pinnedMessageId).firstOrNull
            : null;
        final canUnpin = contact.canPinMessages(myId);

        final canSendText = contact.canSendText(myId);
        final canSendMedia = contact.canSendMedia(myId);
        final canSendVoice = contact.canSendVoice(myId);
        final showLoadOlder = !_searching &&
            (widget.store.hasMoreByContact[contact.id] == true || allMessages.length >= 20);

        return Scaffold(
          backgroundColor: const Color(0xFFECE5DD),
          appBar: AppBar(
            titleSpacing: 0,
            title: _searching
                ? TextField(
                    controller: _searchCtrl,
                    autofocus: true,
                    style: const TextStyle(color: Colors.white),
                    decoration: const InputDecoration(
                      hintText: 'جستجو در پیام‌ها...',
                      hintStyle: TextStyle(color: Colors.white70),
                      border: InputBorder.none,
                    ),
                    onChanged: _onSearchChanged,
                  )
                : InkWell(
                    onTap: () => _openInfo(contact),
                    child: Row(
                      children: [
                        AppAvatar(url: contact.avatar, radius: 19),
                        const SizedBox(width: 10),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Row(
                                children: [
                                  Flexible(
                                    child: Text(
                                      contact.name,
                                      maxLines: 1,
                                      overflow: TextOverflow.ellipsis,
                                      style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold),
                                    ),
                                  ),
                                  if (contact.muted)
                                    const Padding(
                                      padding: EdgeInsets.only(right: 4),
                                      child: Icon(Icons.volume_off, size: 14, color: Colors.white70),
                                    ),
                                ],
                              ),
                              Text(
                                widget.store.typingTextFor(contact.id) ??
                                    (widget.store.isAiTyping && contact.id == 'ai-1'
                                        ? 'در حال نوشتن...'
                                        : contact.blocked
                                            ? 'مسدود شده'
                                            : contact.isChannel
                                                ? 'کانال • ${contact.members.length} عضو'
                                                : contact.isGroup
                                                    ? 'گروه • ${contact.members.length} عضو'
                                                    : (contact.status == 'online'
                                                        ? 'آنلاین'
                                                        : 'آیدی: ${contact.id1 ?? ''}')),
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(fontSize: 11, color: Colors.white70),
                              ),
                            ],
                          ),
                        ),
                      ],
                    ),
                  ),
            actions: [
              if (_searching)
                IconButton(
                  icon: const Icon(Icons.close),
                  onPressed: () {
                    _searchDebounce?.cancel();
                    setState(() {
                      _searching = false;
                      _searchingRemote = false;
                      _remoteSearchResults = [];
                      _searchCtrl.clear();
                    });
                  },
                )
              else ...[
                IconButton(
                  icon: const Icon(Icons.call),
                  onPressed: () {
                    Navigator.of(context).push(
                      MaterialPageRoute(
                        builder: (_) => ActiveCallScreen(
                          store: widget.store,
                          contact: contact,
                          initialType: 'voice',
                        ),
                      ),
                    );
                  },
                ),
                PopupMenuButton<String>(
                  onSelected: (val) {
                    if (val == 'profile') _openInfo(contact);
                    if (val == 'search') setState(() => _searching = true);
                    if (val == 'mute') widget.store.toggleMuteChat(contact.id);
                    if (val == 'load_older') widget.store.loadOlderMessages(contact.id);
                    if (val == 'starred') {
                      Navigator.of(context).push(
                        MaterialPageRoute(builder: (_) => StarredMessagesScreen(store: widget.store)),
                      );
                    }
                    if (val == 'block') widget.store.toggleBlock(contact.id);
                    if (val == 'clear') widget.store.clearLocalChat(contact.id);
                  },
                  itemBuilder: (_) => [
                    PopupMenuItem(
                      value: 'profile',
                      child: Text(
                        contact.isGroup || contact.isChannel ? 'اطلاعات و اعضا' : 'مشاهده پروفایل',
                      ),
                    ),
                    const PopupMenuItem(value: 'search', child: Text('جستجو در گفتگو')),
                    PopupMenuItem(
                      value: 'mute',
                      child: Text(contact.muted ? 'فعال‌سازی اعلان' : 'بی‌صدا کردن'),
                    ),
                    const PopupMenuItem(value: 'load_older', child: Text('بارگذاری پیام‌های قدیمی‌تر')),
                    const PopupMenuItem(value: 'starred', child: Text('پیام‌های ستاره‌دار')),
                    if (contact.id != 'ai-1' && !contact.isGroup && !contact.isChannel)
                      PopupMenuItem(
                        value: 'block',
                        child: Text(contact.blocked ? 'رفع مسدودی' : 'مسدود کردن'),
                      ),
                    const PopupMenuItem(value: 'clear', child: Text('پاک کردن گفتگو')),
                  ],
                ),
              ],
            ],
          ),
          body: Column(
            children: [
              if (pinnedMsg != null)
                Material(
                  color: Colors.white,
                  elevation: 1,
                  child: InkWell(
                    onTap: () => _scrollToMessage(pinnedMsg.id),
                    child: Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                      child: Row(
                        children: [
                          const Icon(Icons.push_pin, size: 18, color: Color(0xFF075E54)),
                          const SizedBox(width: 8),
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                const Text(
                                  'پیام سنجاق شده',
                                  style: TextStyle(
                                    fontSize: 11,
                                    fontWeight: FontWeight.bold,
                                    color: Color(0xFF075E54),
                                  ),
                                ),
                                Text(
                                  pinnedMsg.text.isNotEmpty
                                      ? pinnedMsg.text
                                      : (pinnedMsg.attachment?.name ?? 'فایل پیوست'),
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: const TextStyle(fontSize: 12, color: Colors.black87),
                                ),
                              ],
                            ),
                          ),
                          if (canUnpin)
                            IconButton(
                              constraints: const BoxConstraints(),
                              padding: EdgeInsets.zero,
                              icon: const Icon(Icons.close, size: 18, color: Colors.grey),
                              onPressed: () => widget.store.pinMessage(contact.id, null),
                            ),
                        ],
                      ),
                    ),
                  ),
                ),
              if (_searching && _searchingRemote)
                const LinearProgressIndicator(minHeight: 2),
              Expanded(
                child: ListView.builder(
                  controller: _scrollCtrl,
                  keyboardDismissBehavior: ScrollViewKeyboardDismissBehavior.onDrag,
                  padding: const EdgeInsets.all(12),
                  itemCount: messages.length + (showLoadOlder ? 1 : 0),
                  itemBuilder: (context, rawIdx) {
                    if (showLoadOlder && rawIdx == 0) {
                      return Center(
                        child: Padding(
                          padding: const EdgeInsets.only(bottom: 8),
                          child: widget.store.loadingOlderMessages
                              ? const SizedBox(
                                  width: 22,
                                  height: 22,
                                  child: CircularProgressIndicator(strokeWidth: 2),
                                )
                              : TextButton.icon(
                                  onPressed: () => widget.store.loadOlderMessages(contact.id),
                                  icon: const Icon(Icons.history, size: 16),
                                  label: const Text('بارگذاری پیام‌های قدیمی‌تر', style: TextStyle(fontSize: 12)),
                                ),
                        ),
                      );
                    }

                    final idx = showLoadOlder ? rawIdx - 1 : rawIdx;
                    final msg = messages[idx];
                    final prevMsg = idx > 0 ? messages[idx - 1] : null;
                    final showDateDivider =
                        prevMsg == null || !_isSameCalendarDay(prevMsg.timestamp, msg.timestamp);
                    final msgKey = _messageKeys.putIfAbsent(msg.id, () => GlobalKey());

                    Widget messageWidget;
                    if (msg.isSystem) {
                      messageWidget = Center(
                        child: Container(
                          margin: const EdgeInsets.symmetric(vertical: 6),
                          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 5),
                          decoration: BoxDecoration(
                            color: Colors.black.withAlpha(36),
                            borderRadius: BorderRadius.circular(14),
                          ),
                          child: Text(
                            msg.text,
                            textAlign: TextAlign.center,
                            style: const TextStyle(fontSize: 11, color: Colors.white, fontWeight: FontWeight.w500),
                          ),
                        ),
                      );
                    } else {
                      final isMe = msg.senderId == myId;
                      messageWidget = Align(
                        alignment: isMe ? Alignment.centerRight : Alignment.centerLeft,
                        child: Column(
                          crossAxisAlignment:
                              isMe ? CrossAxisAlignment.end : CrossAxisAlignment.start,
                          children: [
                            GestureDetector(
                              onTap: () => _showMessageActions(contact, msg),
                              child: Container(
                                constraints: BoxConstraints(
                                  maxWidth: MediaQuery.of(context).size.width * 0.78,
                                ),
                                margin: const EdgeInsets.symmetric(vertical: 4),
                                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                                decoration: BoxDecoration(
                                  color: msg.isFailed
                                      ? Colors.red.shade50
                                      : isMe
                                          ? const Color(0xFFDCF8C6)
                                          : Colors.white,
                                  borderRadius: BorderRadius.circular(12),
                                  border: msg.isFailed
                                      ? Border.all(color: Colors.red.shade300)
                                      : null,
                                  boxShadow: const [
                                    BoxShadow(color: Colors.black12, blurRadius: 2, offset: Offset(0, 1)),
                                  ],
                                ),
                                child: Column(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: [
                                    if (!isMe && (contact.isGroup || contact.isChannel))
                                      Padding(
                                        padding: const EdgeInsets.only(bottom: 4),
                                        child: Text(
                                          _senderName(contact, msg.senderId),
                                          style: const TextStyle(
                                            fontSize: 11,
                                            fontWeight: FontWeight.bold,
                                            color: Color(0xFF075E54),
                                          ),
                                        ),
                                      ),
                                    if (msg.forwardedFromName != null)
                                      Padding(
                                        padding: const EdgeInsets.only(bottom: 4),
                                        child: Row(
                                          mainAxisSize: MainAxisSize.min,
                                          children: [
                                            const Icon(Icons.forward, size: 12, color: Colors.grey),
                                            const SizedBox(width: 4),
                                            Flexible(
                                              child: Text(
                                                'هدایت شده از ${msg.forwardedFromName}',
                                                style: const TextStyle(
                                                  fontSize: 11,
                                                  fontStyle: FontStyle.italic,
                                                  color: Colors.black54,
                                                ),
                                              ),
                                            ),
                                          ],
                                        ),
                                      ),
                                    if (msg.replyTo != null)
                                      InkWell(
                                        onTap: () => _scrollToMessage(msg.replyTo!.messageId),
                                        child: Container(
                                          width: double.infinity,
                                          margin: const EdgeInsets.only(bottom: 6),
                                          padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 5),
                                          decoration: BoxDecoration(
                                            color: Colors.black.withAlpha(15),
                                            borderRadius: BorderRadius.circular(6),
                                            border: const Border(
                                              right: BorderSide(color: Color(0xFF075E54), width: 3),
                                            ),
                                          ),
                                          child: Column(
                                            crossAxisAlignment: CrossAxisAlignment.start,
                                            children: [
                                              Text(
                                                msg.replyTo!.senderName,
                                                style: const TextStyle(
                                                  fontSize: 11,
                                                  fontWeight: FontWeight.bold,
                                                  color: Color(0xFF075E54),
                                                ),
                                              ),
                                              Text(
                                                msg.replyTo!.text.isNotEmpty
                                                    ? msg.replyTo!.text
                                                    : '[فایل پیوست]',
                                                maxLines: 1,
                                                overflow: TextOverflow.ellipsis,
                                                style: const TextStyle(fontSize: 11, color: Colors.black54),
                                              ),
                                            ],
                                          ),
                                        ),
                                      ),
                                    if (msg.attachment != null)
                                      _AttachmentPreview(attachment: msg.attachment!),
                                    if (msg.poll != null)
                                      _PollBubbleWidget(
                                        poll: msg.poll!,
                                        myId: myId,
                                        onVote: (optIds) => widget.store.votePoll(
                                          contactId: contact.id,
                                          messageId: msg.id,
                                          optionIds: optIds,
                                        ),
                                      )
                                    else if (msg.text.isNotEmpty)
                                      Padding(
                                        padding: const EdgeInsets.only(bottom: 4),
                                        child: Text(msg.text, style: const TextStyle(fontSize: 15)),
                                      ),
                                    if (msg.isFailed)
                                      Row(
                                        mainAxisSize: MainAxisSize.min,
                                        children: [
                                          const Icon(Icons.error_outline, size: 14, color: Colors.red),
                                          const SizedBox(width: 4),
                                          const Text(
                                            'ارسال ناموفق • لمس برای تلاش مجدد',
                                            style: TextStyle(fontSize: 10, color: Colors.red),
                                          ),
                                        ],
                                      )
                                    else
                                      Align(
                                        alignment: Alignment.centerLeft,
                                        child: Row(
                                          mainAxisSize: MainAxisSize.min,
                                          children: [
                                            if (msg.starred)
                                              const Padding(
                                                padding: EdgeInsets.only(left: 4),
                                                child: Icon(Icons.star, size: 12, color: Colors.amber),
                                              ),
                                            if (msg.editedAt != null)
                                              const Padding(
                                                padding: EdgeInsets.only(left: 4),
                                                child: Text(
                                                  'ویرایش شده',
                                                  style: TextStyle(fontSize: 9, color: Colors.grey),
                                                ),
                                              ),
                                            Text(
                                              TimeOfDay.fromDateTime(
                                                DateTime.fromMillisecondsSinceEpoch(msg.timestamp),
                                              ).format(context),
                                              style: const TextStyle(fontSize: 10, color: Colors.grey),
                                            ),
                                            if (isMe) ...[
                                              const SizedBox(width: 4),
                                              Icon(
                                                msg.status == 'read' || msg.status == 'delivered'
                                                    ? Icons.done_all
                                                    : Icons.done,
                                                size: 14,
                                                color: msg.status == 'read' &&
                                                        widget.store.privacy.readReceipts
                                                    ? Colors.blue
                                                    : Colors.grey,
                                              ),
                                            ],
                                          ],
                                        ),
                                      ),
                                  ],
                                ),
                              ),
                            ),
                            if (msg.reactions.isNotEmpty)
                              Padding(
                                padding: const EdgeInsets.only(bottom: 4),
                                child: Wrap(
                                  spacing: 4,
                                  children: msg.reactions.entries
                                      .where((e) => e.value.isNotEmpty)
                                      .map((e) {
                                    final reacted = e.value.contains(myId);
                                    return InkWell(
                                      borderRadius: BorderRadius.circular(12),
                                      onTap: () => widget.store.toggleReaction(
                                        contact.id,
                                        msg.id,
                                        e.key,
                                      ),
                                      child: Container(
                                        padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 2),
                                        decoration: BoxDecoration(
                                          color: reacted
                                              ? const Color(0xFF075E54).withAlpha(41)
                                              : Colors.white,
                                          borderRadius: BorderRadius.circular(12),
                                          border: Border.all(
                                            color: reacted
                                                ? const Color(0xFF075E54)
                                                : Colors.grey.shade300,
                                          ),
                                        ),
                                        child: Text(
                                          '${e.key} ${e.value.length}',
                                          style: const TextStyle(fontSize: 11),
                                        ),
                                      ),
                                    );
                                  }).toList(),
                                ),
                              ),
                          ],
                        ),
                      );
                    }

                    return KeyedSubtree(
                      key: msgKey,
                      child: Column(
                        children: [
                          if (showDateDivider)
                            Center(
                              child: Container(
                                margin: const EdgeInsets.symmetric(vertical: 8),
                                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
                                decoration: BoxDecoration(
                                  color: Colors.white.withAlpha(217),
                                  borderRadius: BorderRadius.circular(12),
                                ),
                                child: Text(
                                  _dateLabel(msg.timestamp),
                                  style: const TextStyle(fontSize: 11, color: Colors.black54),
                                ),
                              ),
                            ),
                          messageWidget,
                        ],
                      ),
                    );
                  },
                ),
              ),
              if (widget.store.isAiTyping && contact.id == 'ai-1')
                const Padding(
                  padding: EdgeInsets.symmetric(horizontal: 16, vertical: 6),
                  child: Row(
                    mainAxisAlignment: MainAxisAlignment.end,
                    children: [
                      Text('در حال نوشتن پاسخ...', style: TextStyle(fontSize: 12, color: Colors.black54)),
                    ],
                  ),
                ),
              if (widget.store.aiError != null && contact.id == 'ai-1')
                Container(
                  margin: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
                  padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                  decoration: BoxDecoration(
                    color: Colors.red.shade50,
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text(
                          widget.store.aiError!,
                          style: TextStyle(color: Colors.red.shade700, fontSize: 12),
                        ),
                      ),
                      TextButton(
                        onPressed: widget.store.retryAiReply,
                        child: const Text('تلاش مجدد'),
                      ),
                    ],
                  ),
                ),
              if (_replyingTo != null)
                Container(
                  color: Colors.white,
                  padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                  child: Row(
                    children: [
                      Container(width: 3, height: 34, color: const Color(0xFF075E54)),
                      const SizedBox(width: 8),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              'پاسخ به ${_senderName(contact, _replyingTo!.senderId)}',
                              style: const TextStyle(
                                fontSize: 11,
                                fontWeight: FontWeight.bold,
                                color: Color(0xFF075E54),
                              ),
                            ),
                            Text(
                              _replyingTo!.text.isNotEmpty
                                  ? _replyingTo!.text
                                  : (_replyingTo!.attachment?.name ?? 'فایل پیوست'),
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: const TextStyle(fontSize: 12, color: Colors.black54),
                            ),
                          ],
                        ),
                      ),
                      IconButton(
                        icon: const Icon(Icons.close, size: 18),
                        onPressed: () => setState(() => _replyingTo = null),
                      ),
                    ],
                  ),
                ),
              if (_showEmoji)
                Container(
                  height: 120,
                  color: Colors.white,
                  padding: const EdgeInsets.all(8),
                  child: GridView.builder(
                    gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(crossAxisCount: 10),
                    itemCount: _emojis.length,
                    itemBuilder: (_, i) => InkWell(
                      onTap: () {
                        final next = _inputCtrl.text + _emojis[i];
                        _inputCtrl.value = TextEditingValue(
                          text: next,
                          selection: TextSelection.collapsed(offset: next.length),
                        );
                      },
                      child: Center(child: Text(_emojis[i], style: const TextStyle(fontSize: 22))),
                    ),
                  ),
                ),
              if (contact.blocked)
                Container(
                  color: Colors.grey.shade200,
                  padding: const EdgeInsets.all(12),
                  child: Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      const Text('این مخاطب مسدود شده است.', style: TextStyle(fontSize: 12)),
                      FilledButton(
                        onPressed: () => widget.store.toggleBlock(contact.id),
                        child: const Text('رفع مسدودی'),
                      ),
                    ],
                  ),
                )
              else if (!canSendText)
                Container(
                  width: double.infinity,
                  color: Colors.grey.shade200,
                  padding: const EdgeInsets.all(12),
                  child: Text(
                    contact.isChannel
                        ? 'فقط مدیران کانال می‌توانند در این کانال پیام ارسال کنند.'
                        : contact.activeMyRestriction != null
                            ? (contact.activeMyRestriction!.reason?.isNotEmpty == true
                                ? 'ارسال پیام برای شما در این گروه محدود شده است (${contact.activeMyRestriction!.reason}).'
                                : 'ارسال پیام برای شما در این گروه محدود شده است.')
                            : 'ارسال پیام در این گروه توسط مدیران محدود شده است.',
                    textAlign: TextAlign.center,
                    style: const TextStyle(fontSize: 12, color: Colors.black54),
                  ),
                )
              else if (_isRecording)
                SafeArea(
                  top: false,
                  child: Container(
                    color: Colors.white,
                    padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                    child: Row(
                      children: [
                        IconButton(
                          icon: const Icon(Icons.delete_outline, color: Colors.red),
                          onPressed: _cancelVoiceRecording,
                        ),
                        const Icon(Icons.mic, color: Colors.red, size: 20),
                        const SizedBox(width: 8),
                        Expanded(
                          child: Text(
                            'در حال ضبط پیام صوتی... ${_formatRecTime(_recordSeconds)}',
                            style: const TextStyle(fontWeight: FontWeight.bold, color: Colors.red),
                          ),
                        ),
                        CircleAvatar(
                          backgroundColor: const Color(0xFF075E54),
                          child: IconButton(
                            icon: const Icon(Icons.send, color: Colors.white),
                            onPressed: () => _sendVoiceRecording(contact),
                          ),
                        ),
                      ],
                    ),
                  ),
                )
              else
                SafeArea(
                  top: false,
                  child: Padding(
                    padding: const EdgeInsets.all(8),
                    child: Row(
                      children: [
                        Expanded(
                          child: Container(
                            decoration: BoxDecoration(
                              color: Colors.white,
                              borderRadius: BorderRadius.circular(28),
                            ),
                            child: Row(
                              children: [
                                IconButton(
                                  icon: Icon(
                                    Icons.emoji_emotions_outlined,
                                    color: _showEmoji ? const Color(0xFF075E54) : Colors.grey,
                                  ),
                                  onPressed: () => setState(() => _showEmoji = !_showEmoji),
                                ),
                                Expanded(
                                  child: TextField(
                                    controller: _inputCtrl,
                                    textInputAction: TextInputAction.send,
                                    onSubmitted: (_) => _sendText(contact),
                                    decoration: const InputDecoration(
                                      hintText: 'پیام خود را بنویسید...',
                                      border: InputBorder.none,
                                    ),
                                  ),
                                ),
                                IconButton(
                                  icon: const Icon(Icons.attach_file, color: Colors.grey),
                                  onPressed: () => _showAttachmentSheet(contact),
                                ),
                                if (canSendMedia)
                                  IconButton(
                                    icon: const Icon(Icons.camera_alt, color: Colors.grey),
                                    onPressed: () => _pickImage(contact, ImageSource.camera),
                                  ),
                              ],
                            ),
                          ),
                        ),
                        const SizedBox(width: 8),
                        CircleAvatar(
                          radius: 24,
                          backgroundColor: (!_hasInputText && !canSendVoice)
                              ? Colors.grey
                              : const Color(0xFF075E54),
                          child: IconButton(
                            icon: Icon(_hasInputText ? Icons.send : Icons.mic, color: Colors.white),
                            onPressed: _hasInputText
                                ? () => _sendText(contact)
                                : () {
                                    if (!canSendVoice) {
                                      ScaffoldMessenger.of(context).showSnackBar(
                                        const SnackBar(
                                          content: Text('ارسال پیام صوتی برای شما محدود شده است.'),
                                        ),
                                      );
                                      return;
                                    }
                                    _startVoiceRecording();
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
      },
    );
  }
}

class _PollBubbleWidget extends StatelessWidget {
  final PollData poll;
  final String myId;
  final void Function(List<String> optionIds) onVote;

  const _PollBubbleWidget({
    required this.poll,
    required this.myId,
    required this.onVote,
  });

  @override
  Widget build(BuildContext context) {
    final total = poll.totalVotes;
    final mySelected = poll.options
        .where((o) => o.votes.contains(myId))
        .map((o) => o.id)
        .toSet();

    return Container(
      width: 240,
      margin: const EdgeInsets.only(bottom: 6),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Icon(Icons.poll_outlined, size: 18, color: Color(0xFF075E54)),
              const SizedBox(width: 6),
              Expanded(
                child: Text(
                  poll.question,
                  style: const TextStyle(fontWeight: FontWeight.bold, fontSize: 14),
                ),
              ),
            ],
          ),
          const SizedBox(height: 2),
          Text(
            '${poll.multipleChoice ? 'چندانتخابی' : 'تک‌انتخابی'} • $total رأی',
            style: const TextStyle(fontSize: 10, color: Colors.grey),
          ),
          const SizedBox(height: 8),
          ...poll.options.map((opt) {
            final selected = mySelected.contains(opt.id);
            final ratio = total > 0 ? opt.votes.length / total : 0.0;
            final pct = (ratio * 100).round();
            return Padding(
              padding: const EdgeInsets.only(bottom: 6),
              child: InkWell(
                borderRadius: BorderRadius.circular(8),
                onTap: poll.closed
                    ? null
                    : () {
                        final next = Set<String>.from(mySelected);
                        if (poll.multipleChoice) {
                          if (selected) {
                            next.remove(opt.id);
                          } else {
                            next.add(opt.id);
                          }
                        } else {
                          if (selected) {
                            next.clear();
                          } else {
                            next
                              ..clear()
                              ..add(opt.id);
                          }
                        }
                        onVote(next.toList());
                      },
                child: Container(
                  padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
                  decoration: BoxDecoration(
                    color: selected
                        ? const Color(0xFF075E54).withAlpha(31)
                        : Colors.black.withAlpha(10),
                    borderRadius: BorderRadius.circular(8),
                    border: Border.all(
                      color: selected ? const Color(0xFF075E54) : Colors.black12,
                    ),
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        children: [
                          Icon(
                            selected ? Icons.check_circle : Icons.radio_button_unchecked,
                            size: 16,
                            color: selected ? const Color(0xFF075E54) : Colors.grey,
                          ),
                          const SizedBox(width: 6),
                          Expanded(child: Text(opt.text, style: const TextStyle(fontSize: 13))),
                          Text(
                            '$pct%',
                            style: const TextStyle(fontSize: 11, fontWeight: FontWeight.bold),
                          ),
                        ],
                      ),
                      const SizedBox(height: 4),
                      ClipRRect(
                        borderRadius: BorderRadius.circular(4),
                        child: LinearProgressIndicator(
                          value: ratio,
                          minHeight: 4,
                          backgroundColor: Colors.black12,
                          color: const Color(0xFF075E54),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            );
          }),
        ],
      ),
    );
  }
}

class _AttachmentPreview extends StatelessWidget {
  final ChatAttachment attachment;
  const _AttachmentPreview({required this.attachment});

  String _formatSize(int? bytes) {
    if (bytes == null || bytes <= 0) return '';
    if (bytes < 1024) return '$bytes B';
    if (bytes < 1024 * 1024) return '${(bytes / 1024).toStringAsFixed(1)} KB';
    return '${(bytes / (1024 * 1024)).toStringAsFixed(1)} MB';
  }

  @override
  Widget build(BuildContext context) {
    if (attachment.type == 'image') {
      Uint8List? bytes;
      if (attachment.url.startsWith('data:image/')) {
        bytes = tryDecodeDataUrl(attachment.url);
      }
      final resolvedUrl = AppConfig.resolveMediaUrl(attachment.url);
      final isNetwork = resolvedUrl.startsWith('http://') || resolvedUrl.startsWith('https://');
      if (bytes != null || isNetwork) {
        return Padding(
          padding: const EdgeInsets.only(bottom: 6),
          child: InkWell(
            onTap: () {
              Navigator.of(context).push(
                MaterialPageRoute(
                  builder: (_) => _ImageViewerScreen(
                    title: attachment.name,
                    bytes: bytes,
                    imageUrl: isNetwork ? resolvedUrl : null,
                  ),
                ),
              );
            },
            child: ClipRRect(
              borderRadius: BorderRadius.circular(8),
              child: bytes != null
                  ? Image.memory(bytes, height: 180, width: 220, fit: BoxFit.cover)
                  : Image.network(
                      resolvedUrl,
                      height: 180,
                      width: 220,
                      fit: BoxFit.cover,
                      errorBuilder: (_, __, ___) => const SizedBox(
                        height: 120,
                        child: Center(child: Icon(Icons.broken_image, color: Colors.grey)),
                      ),
                    ),
            ),
          ),
        );
      }
    }

    if (attachment.type == 'audio') {
      return _VoiceMessagePlayer(attachment: attachment);
    }

    if (attachment.type == 'video') {
      return InkWell(
        onTap: () {
          Navigator.of(context).push(
            MaterialPageRoute(builder: (_) => _VideoPlayerScreen(attachment: attachment)),
          );
        },
        child: Container(
          margin: const EdgeInsets.only(bottom: 6),
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 14),
          decoration: BoxDecoration(
            color: Colors.black87,
            borderRadius: BorderRadius.circular(10),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Icon(Icons.play_circle_fill, color: Colors.white, size: 32),
              const SizedBox(width: 8),
              Flexible(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      attachment.name,
                      style: const TextStyle(color: Colors.white, fontSize: 13),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                    if (_formatSize(attachment.size).isNotEmpty)
                      Text(
                        _formatSize(attachment.size),
                        style: const TextStyle(color: Colors.white70, fontSize: 10),
                      ),
                  ],
                ),
              ),
            ],
          ),
        ),
      );
    }

    final sizeLabel = _formatSize(attachment.size);
    return Container(
      margin: const EdgeInsets.only(bottom: 6),
      padding: const EdgeInsets.all(8),
      decoration: BoxDecoration(
        color: Colors.black12,
        borderRadius: BorderRadius.circular(8),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          const Icon(Icons.insert_drive_file, size: 22, color: Color(0xFF075E54)),
          const SizedBox(width: 8),
          Flexible(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(attachment.name, maxLines: 1, overflow: TextOverflow.ellipsis),
                if (sizeLabel.isNotEmpty)
                  Text(sizeLabel, style: const TextStyle(fontSize: 10, color: Colors.black54)),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _ImageViewerScreen extends StatelessWidget {
  final String title;
  final Uint8List? bytes;
  final String? imageUrl;

  const _ImageViewerScreen({
    required this.title,
    this.bytes,
    this.imageUrl,
  });

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.black,
      appBar: AppBar(
        backgroundColor: Colors.black,
        foregroundColor: Colors.white,
        title: Text(title, style: const TextStyle(fontSize: 14)),
      ),
      body: Center(
        child: InteractiveViewer(
          minScale: 0.5,
          maxScale: 4.0,
          child: bytes != null
              ? Image.memory(bytes!)
              : Image.network(imageUrl!),
        ),
      ),
    );
  }
}

class _VoiceMessagePlayer extends StatefulWidget {
  final ChatAttachment attachment;
  const _VoiceMessagePlayer({required this.attachment});

  @override
  State<_VoiceMessagePlayer> createState() => _VoiceMessagePlayerState();
}

class _VoiceMessagePlayerState extends State<_VoiceMessagePlayer> {
  final AudioPlayer _player = AudioPlayer();
  bool _playing = false;
  Duration _position = Duration.zero;
  Duration _duration = Duration.zero;

  @override
  void initState() {
    super.initState();
    if (widget.attachment.durationMs != null && widget.attachment.durationMs! > 0) {
      _duration = Duration(milliseconds: widget.attachment.durationMs!);
    }
    _player.onDurationChanged.listen((d) {
      if (mounted && d > Duration.zero) setState(() => _duration = d);
    });
    _player.onPositionChanged.listen((p) {
      if (mounted) setState(() => _position = p);
    });
    _player.onPlayerComplete.listen((_) {
      if (mounted) {
        setState(() {
          _playing = false;
          _position = Duration.zero;
        });
      }
    });
  }

  @override
  void dispose() {
    _player.dispose();
    super.dispose();
  }

  Future<void> _togglePlay() async {
    if (_playing) {
      await _player.pause();
      if (mounted) setState(() => _playing = false);
      return;
    }

    final bytes = tryDecodeDataUrl(widget.attachment.url);
    if (bytes != null) {
      await _player.play(BytesSource(bytes));
      if (mounted) setState(() => _playing = true);
      return;
    }

    final resolved = AppConfig.resolveMediaUrl(widget.attachment.url);
    if (resolved.startsWith('http://') || resolved.startsWith('https://')) {
      await _player.play(UrlSource(resolved));
      if (mounted) setState(() => _playing = true);
    }
  }

  String _formatDuration(Duration d) {
    final totalSec = d.inSeconds;
    final m = (totalSec ~/ 60).toString().padLeft(2, '0');
    final s = (totalSec % 60).toString().padLeft(2, '0');
    return '$m:$s';
  }

  @override
  Widget build(BuildContext context) {
    final totalMs = _duration.inMilliseconds > 0
        ? _duration.inMilliseconds.toDouble()
        : 1.0;
    final currentMs = _position.inMilliseconds.clamp(0, totalMs.toInt()).toDouble();

    return Container(
      width: 220,
      margin: const EdgeInsets.only(bottom: 4),
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
      decoration: BoxDecoration(
        color: Colors.black.withAlpha(15),
        borderRadius: BorderRadius.circular(10),
      ),
      child: Row(
        children: [
          IconButton(
            constraints: const BoxConstraints(),
            padding: EdgeInsets.zero,
            icon: Icon(
              _playing ? Icons.pause_circle_filled : Icons.play_circle_filled,
              color: const Color(0xFF075E54),
              size: 32,
            ),
            onPressed: _togglePlay,
          ),
          Expanded(
            child: SliderTheme(
              data: SliderTheme.of(context).copyWith(
                trackHeight: 2.5,
                thumbShape: const RoundSliderThumbShape(enabledThumbRadius: 5),
                overlayShape: const RoundSliderOverlayShape(overlayRadius: 10),
              ),
              child: Slider(
                value: currentMs,
                max: totalMs,
                activeColor: const Color(0xFF075E54),
                onChanged: (v) async {
                  await _player.seek(Duration(milliseconds: v.round()));
                },
              ),
            ),
          ),
          Text(
            _formatDuration(_playing || _position > Duration.zero ? _position : _duration),
            style: const TextStyle(fontSize: 11, fontWeight: FontWeight.bold),
          ),
        ],
      ),
    );
  }
}

class _VideoPlayerScreen extends StatefulWidget {
  final ChatAttachment attachment;
  const _VideoPlayerScreen({required this.attachment});

  @override
  State<_VideoPlayerScreen> createState() => _VideoPlayerScreenState();
}

class _VideoPlayerScreenState extends State<_VideoPlayerScreen> {
  VideoPlayerController? _controller;
  File? _tempFile;
  bool _failed = false;

  @override
  void initState() {
    super.initState();
    _initVideo();
  }

  Future<void> _initVideo() async {
    try {
      VideoPlayerController ctrl;
      final bytes = tryDecodeDataUrl(widget.attachment.url);
      if (bytes != null) {
        final tempDir = await getTemporaryDirectory();
        final file = File('${tempDir.path}/vid_${DateTime.now().millisecondsSinceEpoch}.mp4');
        await file.writeAsBytes(bytes);
        _tempFile = file;
        ctrl = VideoPlayerController.file(file);
      } else {
        final resolved = AppConfig.resolveMediaUrl(widget.attachment.url);
        if (!resolved.startsWith('http://') && !resolved.startsWith('https://')) {
          if (mounted) setState(() => _failed = true);
          return;
        }
        ctrl = VideoPlayerController.networkUrl(Uri.parse(resolved));
      }

      await ctrl.initialize();
      await ctrl.play();
      if (mounted) {
        setState(() => _controller = ctrl);
      } else {
        await ctrl.dispose();
      }
    } catch (_) {
      if (mounted) setState(() => _failed = true);
    }
  }

  @override
  void dispose() {
    _controller?.dispose();
    if (_tempFile != null && _tempFile!.existsSync()) {
      _tempFile!.deleteSync();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final ctrl = _controller;
    return Scaffold(
      backgroundColor: Colors.black,
      appBar: AppBar(
        backgroundColor: Colors.black,
        title: Text(widget.attachment.name, style: const TextStyle(fontSize: 14)),
      ),
      body: Center(
        child: _failed
            ? const Text('خطا در پخش ویدیو', style: TextStyle(color: Colors.white))
            : ctrl != null && ctrl.value.isInitialized
                ? AspectRatio(
                    aspectRatio: ctrl.value.aspectRatio,
                    child: VideoPlayer(ctrl),
                  )
                : const CircularProgressIndicator(color: Colors.white),
      ),
      floatingActionButton: ctrl != null && ctrl.value.isInitialized
          ? FloatingActionButton(
              onPressed: () {
                setState(() {
                  ctrl.value.isPlaying ? ctrl.pause() : ctrl.play();
                });
              },
              child: Icon(ctrl.value.isPlaying ? Icons.pause : Icons.play_arrow),
            )
          : null,
    );
  }
}
