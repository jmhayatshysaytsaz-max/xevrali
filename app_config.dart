class AppConfig {
  static const String appName = 'زِورالی';
  static const String appSubtitle = 'Xevrali';

  // Pass --dart-define=API_BASE_URL=http://10.0.2.2:3000 for local Android emulator testing.
  static const String apiBaseUrl = String.fromEnvironment(
    'API_BASE_URL',
    defaultValue: 'https://ais-pre-eca6i2shushpscqrzpnpuv-1020882385750.europe-west2.run.app',
  );

  static Uri get wsUri {
    final httpUri = Uri.parse(apiBaseUrl);
    final scheme = httpUri.scheme == 'https' ? 'wss' : 'ws';
    final normalizedPath = httpUri.path.endsWith('/')
        ? '${httpUri.path}ws'
        : '${httpUri.path}/ws';
    return httpUri.replace(scheme: scheme, path: normalizedPath);
  }

  static String resolveMediaUrl(String url) {
    final trimmed = url.trim();
    if (trimmed.startsWith('/')) {
      return '$apiBaseUrl$trimmed';
    }
    return trimmed;
  }

  static const Duration foregroundSyncInterval = Duration(seconds: 6);
}
