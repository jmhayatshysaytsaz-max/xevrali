import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'package:flutter/foundation.dart';
import '../config/app_config.dart';

enum WsConnectionState { disconnected, connecting, connected }

class WsService {
  final StreamController<Map<String, dynamic>> _eventCtrl =
      StreamController<Map<String, dynamic>>.broadcast();
  final StreamController<WsConnectionState> _stateCtrl =
      StreamController<WsConnectionState>.broadcast();

  Stream<Map<String, dynamic>> get events => _eventCtrl.stream;
  Stream<WsConnectionState> get connectionState => _stateCtrl.stream;

  WsConnectionState _state = WsConnectionState.disconnected;
  WsConnectionState get state => _state;
  bool get isConnected => _state == WsConnectionState.connected && _socket != null;

  WebSocket? _socket;
  StreamSubscription<dynamic>? _sub;
  Timer? _reconnectTimer;
  Timer? _pingTimer;
  String? _token;
  bool _shouldConnect = false;
  bool _isDisposed = false;
  int _reconnectAttempts = 0;
  int _connectGen = 0;

  void _setState(WsConnectionState next) {
    if (_state == next) return;
    _state = next;
    if (!_stateCtrl.isClosed) {
      _stateCtrl.add(next);
    }
  }

  Future<void> connect(String token) async {
    if (_isDisposed || token.isEmpty) return;
    final tokenChanged = _token != token;
    _token = token;
    _shouldConnect = true;
    _reconnectTimer?.cancel();

    if (_socket != null && !tokenChanged && _state == WsConnectionState.connected) {
      return;
    }

    if (tokenChanged) {
      _connectGen++;
      await _teardownSocket();
    }

    await _openSocket();
  }

  Future<void> _openSocket() async {
    if (_isDisposed || !_shouldConnect || _token == null) return;
    if (_state == WsConnectionState.connecting) return;

    final gen = ++_connectGen;
    _setState(WsConnectionState.connecting);

    try {
      final ws = await WebSocket.connect(
        AppConfig.wsUri.toString(),
        headers: {
          'Authorization': 'Bearer $_token',
        },
      ).timeout(const Duration(seconds: 12));

      if (_isDisposed || !_shouldConnect || gen != _connectGen) {
        await ws.close();
        return;
      }

      ws.pingInterval = const Duration(seconds: 20);
      _socket = ws;
      _reconnectAttempts = 0;
      _setState(WsConnectionState.connected);

      _pingTimer?.cancel();
      _pingTimer = Timer.periodic(const Duration(seconds: 22), (_) {
        if (isConnected) {
          sendEvent('ping', const {});
        }
      });

      _sub = ws.listen(
        (raw) {
          if (raw is! String) return;
          try {
            final decoded = jsonDecode(raw);
            if (decoded is Map<String, dynamic> && !_eventCtrl.isClosed) {
              _eventCtrl.add(decoded);
            }
          } catch (_) {}
        },
        onError: (_) {
          _handleSocketClosed();
        },
        onDone: () {
          _handleSocketClosed();
        },
        cancelOnError: true,
      );
    } catch (e) {
      if (gen != _connectGen) return;
      debugPrint('WebSocket connection failed: $e');
      await _teardownSocket();
      _setState(WsConnectionState.disconnected);
      _scheduleReconnect();
    }
  }

  void _handleSocketClosed() {
    unawaited(_teardownSocket());
    _setState(WsConnectionState.disconnected);
    _scheduleReconnect();
  }

  void _scheduleReconnect() {
    if (_isDisposed || !_shouldConnect || _token == null) return;
    if (_reconnectTimer?.isActive == true) return;

    _reconnectAttempts++;
    final delaySeconds = (_reconnectAttempts <= 1)
        ? 1
        : (_reconnectAttempts == 2)
            ? 2
            : (_reconnectAttempts == 3)
                ? 4
                : (_reconnectAttempts == 4)
                    ? 8
                    : 15;

    _reconnectTimer = Timer(Duration(seconds: delaySeconds), () {
      if (_shouldConnect && !_isDisposed) {
        unawaited(_openSocket());
      }
    });
  }

  bool sendEvent(String type, Map<String, dynamic> payload) {
    final ws = _socket;
    if (ws == null || _state != WsConnectionState.connected || ws.readyState != WebSocket.open) {
      return false;
    }
    try {
      ws.add(jsonEncode({'type': type, 'payload': payload}));
      return true;
    } catch (_) {
      return false;
    }
  }

  Future<void> _teardownSocket() async {
    _pingTimer?.cancel();
    _pingTimer = null;
    await _sub?.cancel();
    _sub = null;
    final ws = _socket;
    _socket = null;
    if (ws != null) {
      try {
        await ws.close();
      } catch (_) {}
    }
  }

  Future<void> disconnect() async {
    _connectGen++;
    _shouldConnect = false;
    _token = null;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    await _teardownSocket();
    _setState(WsConnectionState.disconnected);
  }

  Future<void> pauseForBackground() async {
    _connectGen++;
    _shouldConnect = false;
    _reconnectTimer?.cancel();
    _reconnectTimer = null;
    await _teardownSocket();
    _setState(WsConnectionState.disconnected);
  }

  Future<void> resumeFromBackground(String? token) async {
    if (token == null || token.isEmpty) return;
    await connect(token);
  }

  Future<void> dispose() async {
    _isDisposed = true;
    await disconnect();
    await _eventCtrl.close();
    await _stateCtrl.close();
  }
}
