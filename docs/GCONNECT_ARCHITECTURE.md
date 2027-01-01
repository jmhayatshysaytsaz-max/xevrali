# GConnect Messenger — architecture baseline

## Product rules

- Android-first native Kotlin + Jetpack Compose client for the initial installable deliverable.
- Product name: GConnect Messenger. Brand owner: BAHRAM DIGITAL.
- Light theme only. Never follow Android system dark mode.
- Palette: background/surface #FFFFFF; primary #25D366; secondary #128C7E; outgoing #D9FDD3; incoming #FFFFFF; text #111B21; secondary text #667781; divider #E9EDEF.
- No phone-number registration. Google OAuth is the identity provider. A public 8-digit ID is a discovery identifier, never an authentication credential.
- No fake buttons: each exposed action must be connected to a real state transition or be hidden until implemented.
- Existing ZIRULI main branch and hosted integrations are not changed by this work. GConnect work is isolated on branch `gconnect-foundation`.

## Architecture direction

Initial client: native Android (Kotlin, Jetpack Compose), preserving the currently available Android build path and Galaxy A15 ARM64 target.

Backend baseline: hosted Supabase services already referenced by the inherited Android foundation. Before using any existing project for GConnect production, verify ownership, data isolation, redirect URLs, OAuth provider settings, RLS policies, storage buckets, and realtime configuration. Do not silently reuse ZIRULI user data or tables.

Recommended logical layers:
1. UI: Compose screens, navigation, light-only Material theme, accessibility and RTL.
2. Domain: account/profile, public ID allocation, conversations, messages, receipts, media, calls and privacy rules.
3. Data: typed repositories and service clients; no UI screen should issue ad-hoc database mutations.
4. Platform: Android media picker, microphone/camera, notifications, encrypted local cache and WebRTC.
5. Backend: OAuth validation, database constraints/RLS, storage policies, realtime events and server-side rate limits.

## Initial database schema proposal

All tables use UUID primary keys unless stated otherwise. Timestamps are UTC. Every user-owned row must be protected by RLS. Public profile lookup must never return email addresses or OAuth provider tokens.

### profiles
- id UUID primary key, references auth.users(id) on delete cascade
- public_id CHAR(8) unique not null; digits only; generated server-side
- display_name TEXT not null
- username TEXT unique nullable
- avatar_path TEXT nullable
- about TEXT nullable
- created_at, updated_at TIMESTAMPTZ not null

Enforce public_id with a database CHECK constraint and a unique index. Allocate IDs transactionally on the server; never generate them only on the client. Collision retries must be bounded and atomic.

### user_settings
- user_id UUID primary key references profiles(id)
- profile_photo_visibility TEXT
- last_seen_visibility TEXT
- online_visibility TEXT
- read_receipts_enabled BOOLEAN
- allow_group_invites TEXT
- allow_calls TEXT
- updated_at TIMESTAMPTZ

### devices
- id UUID primary key
- user_id UUID references profiles(id)
- device_name TEXT
- platform TEXT
- push_token TEXT nullable
- last_active_at TIMESTAMPTZ
- revoked_at TIMESTAMPTZ nullable

### contacts and blocks
- contacts(owner_id UUID, contact_id UUID, created_at), composite primary key
- blocked_users(owner_id UUID, blocked_id UUID, created_at), composite primary key
- prevent self-links; enforce access with RLS.

### conversations
- id UUID primary key
- kind TEXT CHECK in ('direct','group','community')
- title TEXT nullable
- avatar_path TEXT nullable
- created_by UUID references profiles(id)
- created_at, updated_at TIMESTAMPTZ

### conversation_members
- conversation_id UUID references conversations(id)
- user_id UUID references profiles(id)
- role TEXT CHECK in ('member','admin','owner')
- joined_at TIMESTAMPTZ
- muted_until TIMESTAMPTZ nullable
- archived_at TIMESTAMPTZ nullable
- composite primary key (conversation_id, user_id)

### messages
- id UUID primary key
- conversation_id UUID references conversations(id)
- sender_id UUID references profiles(id)
- client_nonce UUID not null
- body TEXT nullable
- message_type TEXT not null
- reply_to UUID nullable references messages(id)
- edited_at TIMESTAMPTZ nullable
- deleted_at TIMESTAMPTZ nullable
- created_at TIMESTAMPTZ not null
- unique(sender_id, client_nonce) for safe retry/idempotency

### message_receipts and reactions
- message_receipts(message_id UUID, user_id UUID, delivered_at TIMESTAMPTZ, read_at TIMESTAMPTZ, composite primary key)
- message_reactions(message_id UUID, user_id UUID, emoji TEXT, created_at TIMESTAMPTZ, composite primary key)

### attachments
- id UUID primary key
- message_id UUID references messages(id)
- owner_id UUID references profiles(id)
- storage_path TEXT unique
- mime_type TEXT
- byte_size BIGINT
- checksum TEXT nullable
- created_at TIMESTAMPTZ
- storage access must be private and authorized; validate MIME and size server-side.

### calls
- id UUID primary key
- conversation_id UUID references conversations(id)
- started_by UUID references profiles(id)
- call_type TEXT CHECK in ('voice','video')
- status TEXT
- started_at, ended_at TIMESTAMPTZ nullable
- call_participants(call_id UUID, user_id UUID, joined_at TIMESTAMPTZ, left_at TIMESTAMPTZ)

## Security requirements

- Google OAuth access/refresh tokens and service-role credentials must never be stored in client-readable tables or committed to source control.
- 8-digit public IDs are not secrets and must never authorize login or password recovery.
- Enforce uniqueness, membership, blocking, message ownership and storage authorization in database policies/server functions, not only in Compose.
- Add rate limits to public-ID search, contact requests, invitations, login and report submission to reduce enumeration and abuse.
- Do not claim end-to-end encryption until key generation, device key storage, authenticated key exchange, message/media encryption, rotation and recovery are implemented and independently tested.
- Do not expose private message content to administrative dashboards.

## Delivery gates

1. Verify current inherited Android project compiles before deeper refactoring.
2. Replace all visible ZIRULI branding and establish the light-only design system.
3. Audit current authentication implementation and implement Google OAuth without making the 8-digit ID an authentication factor.
4. Add a migration with profiles/public ID allocation and RLS; test concurrent ID allocation and unauthorized access.
5. Implement and test real direct messaging, delivery/read receipts, attachments and offline behavior.
6. Add groups, voice messages, calls, statuses, communities, channels and polls in separate verified stages.
7. Run automated tests and install on a physical Galaxy A15. Only after acceptance should a single final release APK be produced.

This document is a design baseline, not a claim that these database objects or features have already been deployed.
