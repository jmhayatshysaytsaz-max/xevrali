import 'dart:convert';
import 'dart:typed_data';
import 'package:flutter/material.dart';
import '../config/app_config.dart';

Uint8List? tryDecodeDataUrl(String? url) {
  if (url == null || !url.startsWith('data:')) return null;
  final commaIndex = url.indexOf(',');
  if (commaIndex < 0 || commaIndex == url.length - 1) return null;
  try {
    return base64Decode(url.substring(commaIndex + 1));
  } catch (_) {
    return null;
  }
}

ImageProvider<Object>? avatarImageProvider(String? url) {
  if (url == null || url.trim().isEmpty) return null;
  final trimmed = AppConfig.resolveMediaUrl(url);
  if (trimmed.startsWith('data:image/')) {
    final bytes = tryDecodeDataUrl(trimmed);
    if (bytes != null && bytes.isNotEmpty) {
      return MemoryImage(bytes);
    }
    return null;
  }
  if (trimmed.startsWith('https://') || trimmed.startsWith('http://')) {
    return NetworkImage(trimmed);
  }
  return null;
}

class AppAvatar extends StatelessWidget {
  final String? url;
  final double radius;
  final Color? backgroundColor;

  const AppAvatar({
    super.key,
    required this.url,
    this.radius = 20,
    this.backgroundColor,
  });

  @override
  Widget build(BuildContext context) {
    final provider = avatarImageProvider(url);
    return CircleAvatar(
      radius: radius,
      backgroundColor: backgroundColor ?? Colors.grey.shade200,
      backgroundImage: provider,
      onBackgroundImageError: provider != null ? (_, __) {} : null,
      child: provider == null
          ? Icon(Icons.person, size: radius, color: Colors.grey.shade600)
          : null,
    );
  }
}
