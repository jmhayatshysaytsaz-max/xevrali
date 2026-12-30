import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'config/app_config.dart';
import 'screens/auth_screens.dart';
import 'screens/home_screen.dart';
import 'state/chat_store.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const XevraliApp());
}

class XevraliApp extends StatefulWidget {
  const XevraliApp({super.key});

  @override
  State<XevraliApp> createState() => _XevraliAppState();
}

class _XevraliAppState extends State<XevraliApp> with WidgetsBindingObserver {
  late final ChatStore _store;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _store = ChatStore()..bootstrap();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _store.setAppLifecycleForeground(state == AppLifecycleState.resumed);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _store.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final baseTheme = ThemeData(
      useMaterial3: true,
      colorScheme: ColorScheme.fromSeed(
        seedColor: const Color(0xFF075E54),
        primary: const Color(0xFF075E54),
        secondary: const Color(0xFF128C7E),
      ),
      appBarTheme: const AppBarTheme(
        backgroundColor: Color(0xFF075E54),
        foregroundColor: Colors.white,
        elevation: 1,
      ),
    );

    return MaterialApp(
      title: AppConfig.appName,
      debugShowCheckedModeBanner: false,
      theme: baseTheme,
      locale: const Locale('fa'),
      supportedLocales: const [Locale('fa'), Locale('en')],
      localizationsDelegates: const [
        GlobalMaterialLocalizations.delegate,
        GlobalWidgetsLocalizations.delegate,
        GlobalCupertinoLocalizations.delegate,
      ],
      builder: (context, child) {
        return Directionality(
          textDirection: TextDirection.rtl,
          child: child ?? const SizedBox.shrink(),
        );
      },
      home: AnimatedBuilder(
        animation: _store,
        builder: (context, _) {
          if (_store.initializing) {
            return const Scaffold(
              backgroundColor: Color(0xFFECFDF5),
              body: Center(child: CircularProgressIndicator.adaptive()),
            );
          }
          if (_store.currentUser == null) {
            return AuthFlowScreen(store: _store);
          }
          return HomeScreen(store: _store);
        },
      ),
    );
  }
}
