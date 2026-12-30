import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gap_chat/screens/auth_screens.dart';
import 'package:gap_chat/state/chat_store.dart';

void main() {
  testWidgets('AuthFlowScreen switches between Registration and Login', (tester) async {
    final store = ChatStore();
    await tester.pumpWidget(
      MaterialApp(
        home: Directionality(
          textDirection: TextDirection.rtl,
          child: AuthFlowScreen(store: store),
        ),
      ),
    );

    expect(find.text('خوش آمدید به زِورالی'), findsOneWidget);
    await tester.tap(find.text('قبلاً ثبت‌نام کرده‌اید؟ ورود'));
    await tester.pumpAndSettle();
    expect(find.text('ورود به زِورالی'), findsOneWidget);
  });
}
