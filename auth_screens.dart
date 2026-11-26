import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../models/chat_models.dart';
import '../state/chat_store.dart';

class AuthFlowScreen extends StatefulWidget {
  final ChatStore store;
  const AuthFlowScreen({super.key, required this.store});

  @override
  State<AuthFlowScreen> createState() => _AuthFlowScreenState();
}

class _AuthFlowScreenState extends State<AuthFlowScreen> {
  bool _isLogin = false;
  UserProfile? _newlyCreatedUser;

  final _firstNameCtrl = TextEditingController();
  final _lastNameCtrl = TextEditingController();
  final _loginIdCtrl = TextEditingController();
  final _loginPwdCtrl = TextEditingController();
  bool _showPassword = false;

  @override
  void dispose() {
    _firstNameCtrl.dispose();
    _lastNameCtrl.dispose();
    _loginIdCtrl.dispose();
    _loginPwdCtrl.dispose();
    super.dispose();
  }

  Future<void> _submitRegister() async {
    final first = _firstNameCtrl.text.trim();
    final last = _lastNameCtrl.text.trim();
    if (first.isEmpty || last.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('لطفاً نام و نام خانوادگی را وارد کنید.')),
      );
      return;
    }
    final created = await widget.store.register(firstName: first, lastName: last);
    if (created != null && mounted) {
      setState(() => _newlyCreatedUser = created);
    }
  }

  Future<void> _submitLogin() async {
    final id = _loginIdCtrl.text.trim();
    final pwd = _loginPwdCtrl.text.trim();
    if (!RegExp(r'^\d{8}$').hasMatch(id) || pwd.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('لطفاً شناسه ۸ رقمی و رمز عبور را وارد کنید.')),
      );
      return;
    }
    await widget.store.login(id: id, password: pwd);
  }

  @override
  Widget build(BuildContext context) {
    if (_newlyCreatedUser != null) {
      final user = _newlyCreatedUser!;
      return Scaffold(
        backgroundColor: const Color(0xFFECFDF5),
        body: SafeArea(
          child: Center(
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(20),
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 420),
                child: Card(
                  elevation: 4,
                  shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(20)),
                  child: Padding(
                    padding: const EdgeInsets.all(24),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        const CircleAvatar(
                          radius: 32,
                          backgroundColor: Color(0xFFD1FAE5),
                          child: Icon(Icons.check_circle, color: Color(0xFF059669), size: 38),
                        ),
                        const SizedBox(height: 16),
                        const Text(
                          'حساب شما ساخته شد!',
                          style: TextStyle(fontSize: 22, fontWeight: FontWeight.bold),
                        ),
                        const SizedBox(height: 8),
                        const Text(
                          'مهم: این اطلاعات را یادداشت کنید. بدون این‌ها نمی‌توانید وارد شوید.',
                          textAlign: TextAlign.center,
                          style: TextStyle(color: Colors.red, fontWeight: FontWeight.bold, fontSize: 13),
                        ),
                        const SizedBox(height: 20),
                        Container(
                          padding: const EdgeInsets.all(16),
                          decoration: BoxDecoration(
                            color: Colors.grey.shade100,
                            borderRadius: BorderRadius.circular(14),
                            border: Border.all(color: Colors.grey.shade300),
                          ),
                          child: Column(
                            children: [
                              _CredentialRow(label: 'شناسه اول (۸ رقمی)', value: user.id1),
                              const Divider(height: 20),
                              _CredentialRow(label: 'شناسه دوم (۸ رقمی)', value: user.id2),
                              const Divider(height: 20),
                              _CredentialRow(
                                label: 'رمز عبور (۱۲ رقمی)',
                                value: user.password,
                                highlight: true,
                              ),
                            ],
                          ),
                        ),
                        const SizedBox(height: 14),
                        OutlinedButton.icon(
                          onPressed: () {
                            Clipboard.setData(
                              ClipboardData(
                                text:
                                    'نام: ${user.fullName}\nشناسه اول: ${user.id1}\nشناسه دوم: ${user.id2}\nرمز عبور: ${user.password}',
                              ),
                            );
                            ScaffoldMessenger.of(context).showSnackBar(
                              const SnackBar(content: Text('اطلاعات ورود کپی شد!')),
                            );
                          },
                          icon: const Icon(Icons.copy, size: 18),
                          label: const Text('کپی کردن اطلاعات ورود'),
                        ),
                        const SizedBox(height: 12),
                        SizedBox(
                          width: double.infinity,
                          child: FilledButton(
                            style: FilledButton.styleFrom(
                              backgroundColor: const Color(0xFF059669),
                              padding: const EdgeInsets.symmetric(vertical: 14),
                            ),
                            onPressed: () {
                              setState(() => _newlyCreatedUser = null);
                            },
                            child: const Text('ورود به برنامه', style: TextStyle(fontWeight: FontWeight.bold)),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      );
    }

    return Scaffold(
      backgroundColor: _isLogin ? const Color(0xFFF8FAFC) : const Color(0xFFECFDF5),
      body: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(20),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 420),
              child: Card(
                elevation: 4,
                shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(20)),
                child: Padding(
                  padding: const EdgeInsets.all(24),
                  child: _isLogin ? _buildLoginForm() : _buildRegisterForm(),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildRegisterForm() {
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        const CircleAvatar(
          radius: 38,
          backgroundColor: Color(0xFF059669),
          child: Icon(Icons.person, color: Colors.white, size: 40),
        ),
        const SizedBox(height: 16),
        const Text('خوش آمدید به زِورالی', style: TextStyle(fontSize: 22, fontWeight: FontWeight.bold)),
        const SizedBox(height: 4),
        const Text('برای شروع نام خود را وارد کنید', style: TextStyle(color: Colors.grey)),
        const SizedBox(height: 20),
        if (widget.store.authError != null) _ErrorBanner(message: widget.store.authError!),
        TextField(
          controller: _firstNameCtrl,
          decoration: const InputDecoration(
            labelText: 'نام',
            hintText: 'مثلا: علی',
            border: OutlineInputBorder(),
          ),
        ),
        const SizedBox(height: 14),
        TextField(
          controller: _lastNameCtrl,
          onSubmitted: (_) => _submitRegister(),
          decoration: const InputDecoration(
            labelText: 'نام خانوادگی',
            hintText: 'مثلا: حسینی',
            border: OutlineInputBorder(),
          ),
        ),
        const SizedBox(height: 20),
        SizedBox(
          width: double.infinity,
          child: FilledButton(
            style: FilledButton.styleFrom(
              backgroundColor: const Color(0xFF059669),
              padding: const EdgeInsets.symmetric(vertical: 14),
            ),
            onPressed: widget.store.loading ? null : _submitRegister,
            child: widget.store.loading
                ? const SizedBox(
                    width: 20,
                    height: 20,
                    child: CircularProgressIndicator(strokeWidth: 2, color: Colors.white),
                  )
                : const Text('بعدی', style: TextStyle(fontWeight: FontWeight.bold)),
          ),
        ),
        const SizedBox(height: 10),
        TextButton(
          onPressed: () {
            widget.store.authError = null;
            setState(() => _isLogin = true);
          },
          child: const Text('قبلاً ثبت‌نام کرده‌اید؟ ورود'),
        ),
      ],
    );
  }

  Widget _buildLoginForm() {
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        const CircleAvatar(
          radius: 38,
          backgroundColor: Color(0xFF059669),
          child: Icon(Icons.login, color: Colors.white, size: 36),
        ),
        const SizedBox(height: 16),
        const Text('ورود به زِورالی', style: TextStyle(fontSize: 22, fontWeight: FontWeight.bold)),
        const SizedBox(height: 20),
        if (widget.store.authError != null) _ErrorBanner(message: widget.store.authError!),
        TextField(
          controller: _loginIdCtrl,
          keyboardType: TextInputType.number,
          maxLength: 8,
          decoration: const InputDecoration(
            labelText: 'شناسه (۸ رقمی)',
            hintText: 'مثلا: 12345678',
            border: OutlineInputBorder(),
            counterText: '',
          ),
        ),
        const SizedBox(height: 14),
        TextField(
          controller: _loginPwdCtrl,
          obscureText: !_showPassword,
          keyboardType: TextInputType.number,
          maxLength: 12,
          onSubmitted: (_) => _submitLogin(),
          decoration: InputDecoration(
            labelText: 'رمز عبور (۱۲ رقمی)',
            border: const OutlineInputBorder(),
            counterText: '',
            suffixIcon: IconButton(
              onPressed: () => setState(() => _showPassword = !_showPassword),
              icon: Icon(_showPassword ? Icons.visibility_off : Icons.visibility),
            ),
          ),
        ),
        const SizedBox(height: 20),
        SizedBox(
          width: double.infinity,
          child: FilledButton(
            style: FilledButton.styleFrom(
              backgroundColor: const Color(0xFF059669),
              padding: const EdgeInsets.symmetric(vertical: 14),
            ),
            onPressed: widget.store.loading ? null : _submitLogin,
            child: widget.store.loading
                ? const SizedBox(
                    width: 20,
                    height: 20,
                    child: CircularProgressIndicator(strokeWidth: 2, color: Colors.white),
                  )
                : const Text('ورود', style: TextStyle(fontWeight: FontWeight.bold)),
          ),
        ),
        const SizedBox(height: 10),
        TextButton(
          onPressed: () {
            widget.store.authError = null;
            setState(() => _isLogin = false);
          },
          child: const Text('بازگشت به ثبت‌نام'),
        ),
      ],
    );
  }
}

class _CredentialRow extends StatelessWidget {
  final String label;
  final String value;
  final bool highlight;

  const _CredentialRow({
    required this.label,
    required this.value,
    this.highlight = false,
  });

  @override
  Widget build(BuildContext context) {
    return Row(
      mainAxisAlignment: MainAxisAlignment.spaceBetween,
      children: [
        Flexible(
          child: Text(label, style: const TextStyle(fontSize: 13, color: Colors.black54)),
        ),
        const SizedBox(width: 8),
        SelectableText(
          value,
          style: TextStyle(
            fontSize: 16,
            fontWeight: FontWeight.bold,
            letterSpacing: 1.4,
            color: highlight ? const Color(0xFF047857) : Colors.black87,
          ),
        ),
      ],
    );
  }
}

class _ErrorBanner extends StatelessWidget {
  final String message;
  const _ErrorBanner({required this.message});

  @override
  Widget build(BuildContext context) {
    return Container(
      width: double.infinity,
      margin: const EdgeInsets.only(bottom: 14),
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: Colors.red.shade50,
        borderRadius: BorderRadius.circular(10),
        border: Border.all(color: Colors.red.shade200),
      ),
      child: Text(
        message,
        style: TextStyle(color: Colors.red.shade700, fontSize: 13),
      ),
    );
  }
}
