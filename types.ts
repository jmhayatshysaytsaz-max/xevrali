export interface UserProfile {
  firstName: string;
  lastName: string;
  id1: string;
  id2: string;
  password: string;
  avatar: string;
}

export interface Attachment {
  type: 'image' | 'file';
  name: string;
  url: string;
  size?: number;
}

export interface Message {
  id: string;
  senderId: string;
  text: string;
  timestamp: number;
  starred?: boolean;
  attachment?: Attachment;
  isError?: boolean;
}

export interface Contact {
  id: string;
  id1?: string; // The 8-digit ID
  id2?: string; // The second 8-digit ID
  name: string;
  avatar: string;
  lastMessage?: string;
  lastSeen?: string;
  status?: 'online' | 'offline';
  isGroup?: boolean;
  members?: string[];
  blocked?: boolean;
}

export interface StatusItem {
  id: string;
  userId: string;
  userName: string;
  userAvatar: string;
  text?: string;
  imageUrl?: string;
  bgColor?: string;
  timestamp: number;
}

export interface CallRecord {
  id: string;
  contactId: string;
  contactName: string;
  contactAvatar: string;
  type: 'voice' | 'video';
  direction: 'outgoing' | 'incoming' | 'missed';
  timestamp: number;
  durationSeconds?: number;
}

export interface PrivacySettings {
  readReceipts: boolean;
  showLastSeen: boolean;
}

export type AppState = 'ONBOARDING' | 'CREDENTIALS' | 'LOGIN' | 'MAIN';
