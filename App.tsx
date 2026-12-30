import React, { useState, useEffect, useRef } from 'react';
import {
  UserProfile,
  Message,
  Contact,
  AppState,
  StatusItem,
  CallRecord,
  PrivacySettings,
  Attachment,
} from './types.ts';
import { Registration, Login, saveAccountToStorage } from './components/Auth.tsx';
import {
  AccountModal,
  CallModal,
  NewChatModal,
  NewGroupModal,
  PrivacyModal,
  ProfileModal,
  StarredMessagesModal,
  StatusComposerModal,
  StatusViewerModal,
} from './components/Modals.tsx';
import { getAiResponseWithStatus } from './services/geminiService.ts';
import {
  MessageSquare,
  CircleDot,
  Phone,
  Settings,
  MoreVertical,
  Search,
  Camera,
  ArrowRight,
  Send,
  User as UserIcon,
  Smile,
  Paperclip,
  Check,
  CheckCheck,
  X,
  UserPlus,
  Info,
  Download,
  Share2,
  Star,
  Shield,
  Users,
  LogOut,
  Trash2,
  Copy,
  FileText,
  Image as ImageIcon,
  Video,
  PhoneOutgoing,
  Plus,
  RefreshCw,
  Ban,
  AlertCircle,
} from 'lucide-react';

const INITIAL_MOCK_CONTACTS: Contact[] = [
  {
    id: 'ai-1',
    id1: '11111111',
    id2: '00000000',
    name: 'هوش مصنوعی زِورالی',
    avatar: 'https://picsum.photos/seed/ai/200',
    lastMessage: 'چطور می‌توانم کمکتان کنم؟',
    status: 'online',
  },
  {
    id: 'user-2',
    id1: '87654321',
    id2: '12341234',
    name: 'سارا احمدی',
    avatar: 'https://picsum.photos/seed/sara/200',
    lastMessage: 'فردا می‌بینمت!',
    lastSeen: '۱۰:۳۰',
    status: 'offline',
  },
];

const INITIAL_MOCK_STATUSES: StatusItem[] = [
  {
    id: 'status-sara-1',
    userId: 'user-2',
    userName: 'سارا احمدی',
    userAvatar: 'https://picsum.photos/seed/sara/200',
    text: 'روز خوبی داشته باشید! 🌿',
    bgColor: '#075E54',
    timestamp: Date.now() - 1000 * 60 * 45,
  },
  {
    id: 'status-ai-1',
    userId: 'ai-1',
    userName: 'هوش مصنوعی زِورالی',
    userAvatar: 'https://picsum.photos/seed/ai/200',
    text: 'هر سؤالی دارید در گفتگو از من بپرسید 🤖',
    bgColor: '#1E3A8A',
    timestamp: Date.now() - 1000 * 60 * 120,
  },
];

const EMOJI_LIST = [
  '😀', '😂', '🥰', '😍', '🤔', '👍', '🙏', '❤️', '🔥', '🎉',
  '👏', '✨', '🌹', '😊', '😎', '🤩', '🥳', '💯', '✅', '👋',
];

function safeReadStorage<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}

export default function App() {
  const [state, setState] = useState<AppState>('ONBOARDING');
  const [currentUser, setCurrentUser] = useState<UserProfile | null>(null);
  const [activeTab, setActiveTab] = useState<'chats' | 'status' | 'calls' | 'settings'>('chats');
  const [selectedContactId, setSelectedContactId] = useState<string | null>(null);

  const [contacts, setContacts] = useState<Contact[]>(() =>
    safeReadStorage<Contact[]>('gap_chat_contacts', INITIAL_MOCK_CONTACTS)
  );
  const [messages, setMessages] = useState<Record<string, Message[]>>(() =>
    safeReadStorage<Record<string, Message[]>>('gap_chat_messages', {})
  );
  const [statuses, setStatuses] = useState<StatusItem[]>(() =>
    safeReadStorage<StatusItem[]>('gap_chat_statuses', INITIAL_MOCK_STATUSES)
  );
  const [calls, setCalls] = useState<CallRecord[]>(() =>
    safeReadStorage<CallRecord[]>('gap_chat_calls', [])
  );
  const [privacy, setPrivacy] = useState<PrivacySettings>(() =>
    safeReadStorage<PrivacySettings>('gap_chat_privacy', {
      readReceipts: true,
      showLastSeen: true,
    })
  );

  const [inputText, setInputText] = useState('');
  const [searchQuery, setSearchQuery] = useState('');
  const [isSearching, setIsSearching] = useState(false);

  // Menus & modals
  const [showHomeMenu, setShowHomeMenu] = useState(false);
  const [showChatMenu, setShowChatMenu] = useState(false);
  const [showEmojiPicker, setShowEmojiPicker] = useState(false);
  const [showAttachMenu, setShowAttachMenu] = useState(false);
  const [isChatSearching, setIsChatSearching] = useState(false);
  const [chatSearchQuery, setChatSearchQuery] = useState('');
  const [activeMessageId, setActiveMessageId] = useState<string | null>(null);

  const [showProfile, setShowProfile] = useState<Contact | null>(null);
  const [showNewChat, setShowNewChat] = useState(false);
  const [showNewGroup, setShowNewGroup] = useState(false);
  const [showStarred, setShowStarred] = useState(false);
  const [showAccountModal, setShowAccountModal] = useState(false);
  const [showPrivacyModal, setShowPrivacyModal] = useState(false);
  const [showStatusComposer, setShowStatusComposer] = useState(false);
  const [viewingStatus, setViewingStatus] = useState<StatusItem | null>(null);
  const [activeCall, setActiveCall] = useState<{ contact: Contact; type: 'voice' | 'video' } | null>(null);

  // AI loading & error state
  const [isAiTyping, setIsAiTyping] = useState(false);
  const [aiError, setAiError] = useState<string | null>(null);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  const chatEndRef = useRef<HTMLDivElement>(null);
  const imageInputRef = useRef<HTMLInputElement>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const cameraInputRef = useRef<HTMLInputElement>(null);

  const selectedContact = contacts.find((c) => c.id === selectedContactId) || null;

  useEffect(() => {
    const saved = localStorage.getItem('gap_chat_user');
    if (saved) {
      try {
        const user = JSON.parse(saved) as UserProfile;
        setCurrentUser(user);
        saveAccountToStorage(user);
        setState('MAIN');
      } catch {
        localStorage.removeItem('gap_chat_user');
      }
    }
  }, []);

  useEffect(() => {
    try {
      localStorage.setItem('gap_chat_contacts', JSON.stringify(contacts));
    } catch (e) {
      console.error('Failed to save contacts:', e);
    }
  }, [contacts]);

  useEffect(() => {
    try {
      localStorage.setItem('gap_chat_messages', JSON.stringify(messages));
    } catch (e) {
      console.error('Failed to save messages:', e);
    }
  }, [messages]);

  useEffect(() => {
    try {
      localStorage.setItem('gap_chat_statuses', JSON.stringify(statuses));
    } catch (e) {
      console.error('Failed to save statuses:', e);
    }
  }, [statuses]);

  useEffect(() => {
    try {
      localStorage.setItem('gap_chat_calls', JSON.stringify(calls));
    } catch (e) {
      console.error('Failed to save calls:', e);
    }
  }, [calls]);

  useEffect(() => {
    try {
      localStorage.setItem('gap_chat_privacy', JSON.stringify(privacy));
    } catch (e) {
      console.error('Failed to save privacy:', e);
    }
  }, [privacy]);

  useEffect(() => {
    if (chatEndRef.current) {
      chatEndRef.current.scrollIntoView({ behavior: 'smooth' });
    }
  }, [selectedContactId, messages, activeTab, isAiTyping]);

  const showToast = (msg: string) => {
    setToastMessage(msg);
    setTimeout(() => {
      setToastMessage((prev) => (prev === msg ? null : prev));
    }, 2600);
  };

  const copyToClipboard = async (text: string, label?: string) => {
    try {
      await navigator.clipboard.writeText(text);
    } catch {
      const ta = document.createElement('textarea');
      ta.value = text;
      document.body.appendChild(ta);
      ta.select();
      document.execCommand('copy');
      document.body.removeChild(ta);
    }
    showToast(label ? `${label} کپی شد!` : 'کپی شد!');
  };

  const handleRegisterComplete = (user: UserProfile) => {
    saveAccountToStorage(user);
    localStorage.setItem('gap_chat_user', JSON.stringify(user));
    setCurrentUser(user);
    setState('MAIN');
  };

  const handleLogout = () => {
    localStorage.removeItem('gap_chat_user');
    setCurrentUser(null);
    setSelectedContactId(null);
    setShowHomeMenu(false);
    setShowChatMenu(false);
    setActiveTab('chats');
    setState('LOGIN');
  };

  const formatTime = (ts: number) => {
    const d = new Date(ts);
    return d.getHours().toString().padStart(2, '0') + ':' + d.getMinutes().toString().padStart(2, '0');
  };

  const requestAiReply = async (contactId: string, fullMessagesForContact: Message[], userId1: string) => {
    setIsAiTyping(true);
    setAiError(null);

    const history = fullMessagesForContact
      .filter((m) => !m.isError && (m.text.trim().length > 0 || m.attachment))
      .map((m) => ({
        role: m.senderId === userId1 ? ('user' as const) : ('model' as const),
        parts: [{ text: m.text || `[فایل پیوست: ${m.attachment?.name}]` }],
      }));

    const result = await getAiResponseWithStatus(history);
    setIsAiTyping(false);

    if (!result.ok) {
      setAiError(result.error || result.text);
      return;
    }

    const aiMessage: Message = {
      id: (Date.now() + 1).toString(),
      senderId: contactId,
      text: result.text,
      timestamp: Date.now(),
    };

    setMessages((prev) => ({
      ...prev,
      [contactId]: [...(prev[contactId] || []), aiMessage],
    }));

    setContacts((prev) =>
      prev.map((c) =>
        c.id === contactId
          ? { ...c, lastMessage: result.text, lastSeen: formatTime(aiMessage.timestamp) }
          : c
      )
    );
  };

  const sendChatMessage = async (text: string, attachment?: Attachment, targetContact?: Contact) => {
    const recipient = targetContact || selectedContact;
    if (!recipient || !currentUser) return;
    if (!text.trim() && !attachment) return;
    if (recipient.blocked) {
      showToast('این مخاطب مسدود شده است.');
      return;
    }

    const newMessage: Message = {
      id: Date.now().toString(),
      senderId: currentUser.id1,
      text: text.trim(),
      timestamp: Date.now(),
      attachment,
    };

    const existingList = messages[recipient.id] || [];
    const updatedList = [...existingList, newMessage];

    setMessages((prev) => ({
      ...prev,
      [recipient.id]: updatedList,
    }));

    const previewText = text.trim() || (attachment?.type === 'image' ? '📷 تصویر' : `📎 ${attachment?.name || 'فایل'}`);
    setContacts((prev) =>
      prev.map((c) =>
        c.id === recipient.id
          ? { ...c, lastMessage: previewText, lastSeen: formatTime(newMessage.timestamp) }
          : c
      )
    );

    if (!targetContact) {
      setInputText('');
      setShowEmojiPicker(false);
      setShowAttachMenu(false);
    }

    if (recipient.id === 'ai-1') {
      await requestAiReply(recipient.id, updatedList, currentUser.id1);
    }
  };

  const handleSendMessage = async () => {
    await sendChatMessage(inputText);
  };

  const handleRetryAi = async () => {
    if (!selectedContact || !currentUser || selectedContact.id !== 'ai-1') return;
    const list = messages[selectedContact.id] || [];
    await requestAiReply(selectedContact.id, list, currentUser.id1);
  };

  const handleFilePicked = (e: React.ChangeEvent<HTMLInputElement>, forceType?: 'image' | 'file') => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;

    if (file.size > 4 * 1024 * 1024) {
      showToast('حداکثر حجم فایل مجاز ۴ مگابایت است.');
      return;
    }

    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result !== 'string') return;
      const isImg = forceType === 'image' || file.type.startsWith('image/');
      sendChatMessage(inputText, {
        type: isImg ? 'image' : 'file',
        name: file.name,
        url: reader.result,
        size: file.size,
      });
    };
    reader.readAsDataURL(file);
  };

  const handleDownloadProject = () => {
    const htmlContent = document.documentElement.outerHTML;
    const blob = new Blob([htmlContent], { type: 'text/html' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'xevrali-app.html';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
    showToast('فایل برنامه دانلود شد!');
  };

  const handleShareId = async () => {
    if (!currentUser) return;
    const shareText = `به زِورالی (Xevrali) بپیوندید! شناسه ۸ رقمی من: ${currentUser.id1}`;
    if (navigator.share) {
      try {
        await navigator.share({ title: 'Xevrali | زِورالی', text: shareText });
        return;
      } catch {
        // Fallback to clipboard if user cancels or share fails
      }
    }
    await copyToClipboard(currentUser.id1, 'شناسه ۸ رقمی شما');
  };

  const handleAddOrOpenContact = (id1: string, customName?: string) => {
    const existing = contacts.find((c) => c.id1 === id1 || c.id2 === id1);
    if (existing) {
      setSelectedContactId(existing.id);
      setIsSearching(false);
      setSearchQuery('');
      return;
    }
    const newUser: Contact = {
      id: 'contact-' + id1 + '-' + Date.now(),
      id1,
      id2: Math.floor(10000000 + Math.random() * 90000000).toString(),
      name: customName || `کاربر (${id1})`,
      avatar: `https://picsum.photos/seed/${id1}/200`,
      status: 'offline',
      lastSeen: 'تازه',
    };
    setContacts((prev) => [newUser, ...prev]);
    setSelectedContactId(newUser.id);
    setIsSearching(false);
    setSearchQuery('');
    showToast('مخاطب اضافه شد.');
  };

  const handleCreateGroup = (name: string, memberIds: string[]) => {
    const groupContact: Contact = {
      id: 'group-' + Date.now(),
      name,
      avatar: `https://picsum.photos/seed/group-${Date.now()}/200`,
      isGroup: true,
      members: memberIds,
      lastMessage: 'گروه ایجاد شد',
      lastSeen: formatTime(Date.now()),
      status: 'online',
    };
    setContacts((prev) => [groupContact, ...prev]);
    setSelectedContactId(groupContact.id);
    showToast(`گروه «${name}» ساخته شد.`);
  };

  const handleToggleBlock = (contactId: string) => {
    setContacts((prev) =>
      prev.map((c) => (c.id === contactId ? { ...c, blocked: !c.blocked } : c))
    );
    const target = contacts.find((c) => c.id === contactId);
    showToast(target?.blocked ? 'مخاطب رفع مسدودی شد.' : 'مخاطب مسدود شد.');
  };

  const handleClearChat = (contactId: string) => {
    setMessages((prev) => ({ ...prev, [contactId]: [] }));
    setContacts((prev) =>
      prev.map((c) => (c.id === contactId ? { ...c, lastMessage: 'گفتگو پاک شد' } : c))
    );
    showToast('پیام‌های این گفتگو پاک شد.');
  };

  const handleClearAllChats = () => {
    setMessages({});
    setContacts((prev) => prev.map((c) => ({ ...c, lastMessage: undefined })));
    showToast('تمام گفتگوها پاک شدند.');
  };

  const handleToggleStarMessage = (contactId: string, messageId: string) => {
    setMessages((prev) => ({
      ...prev,
      [contactId]: (prev[contactId] || []).map((m) =>
        m.id === messageId ? { ...m, starred: !m.starred } : m
      ),
    }));
    setActiveMessageId(null);
  };

  const handleDeleteMessage = (contactId: string, messageId: string) => {
    setMessages((prev) => ({
      ...prev,
      [contactId]: (prev[contactId] || []).filter((m) => m.id !== messageId),
    }));
    setActiveMessageId(null);
    showToast('پیام حذف شد.');
  };

  const handleGlobalSearch = () => {
    const trimmed = searchQuery.trim();
    if (/^\d{8}$/.test(trimmed)) {
      handleAddOrOpenContact(trimmed);
    }
  };

  const handlePublishStatus = (payload: { text?: string; imageUrl?: string; bgColor?: string }) => {
    if (!currentUser) return;
    const newStatus: StatusItem = {
      id: 'status-' + Date.now(),
      userId: currentUser.id1,
      userName: `${currentUser.firstName} ${currentUser.lastName}`,
      userAvatar: currentUser.avatar,
      text: payload.text,
      imageUrl: payload.imageUrl,
      bgColor: payload.bgColor,
      timestamp: Date.now(),
    };
    setStatuses((prev) => [newStatus, ...prev]);
    showToast('وضعیت شما منتشر شد!');
  };

  const handleDeleteStatus = (statusId: string) => {
    setStatuses((prev) => prev.filter((s) => s.id !== statusId));
    showToast('وضعیت حذف شد.');
  };

  const handleReplyToStatus = (status: StatusItem, replyText: string) => {
    const target = contacts.find((c) => c.id === status.userId || c.id1 === status.userId);
    if (!target) return;
    setSelectedContactId(target.id);
    setActiveTab('chats');
    sendChatMessage(`پاسخ به وضعیت: ${replyText}`, undefined, target);
  };

  const handleEndCall = (record: Omit<CallRecord, 'id'>) => {
    const newRecord: CallRecord = {
      id: 'call-' + Date.now(),
      ...record,
    };
    setCalls((prev) => [newRecord, ...prev]);
    setActiveCall(null);
    showToast('تماس پایان یافت.');
  };

  const handleUpdateAccount = (updated: UserProfile) => {
    setCurrentUser(updated);
    localStorage.setItem('gap_chat_user', JSON.stringify(updated));
    saveAccountToStorage(updated);
    showToast('اطلاعات حساب به‌روزرسانی شد.');
  };

  const openChat = (contact: Contact) => {
    setSelectedContactId(contact.id);
    setShowHomeMenu(false);
    setShowChatMenu(false);
    setShowEmojiPicker(false);
    setShowAttachMenu(false);
    setIsChatSearching(false);
    setChatSearchQuery('');
    setActiveMessageId(null);
    setAiError(null);
  };

  if (state === 'ONBOARDING') {
    return (
      <Registration
        onComplete={handleRegisterComplete}
        onNavigateLogin={() => setState('LOGIN')}
        currentState={state}
      />
    );
  }

  if (state === 'LOGIN') {
    return (
      <Login
        onLogin={(user) => {
          setCurrentUser(user);
          setState('MAIN');
        }}
        onBack={() => setState('ONBOARDING')}
      />
    );
  }

  const filteredContacts = contacts.filter(
    (c) =>
      c.name.toLowerCase().includes(searchQuery.toLowerCase()) ||
      (c.id1 && c.id1.includes(searchQuery)) ||
      (c.id2 && c.id2.includes(searchQuery))
  );

  const ownStatuses = currentUser ? statuses.filter((s) => s.userId === currentUser.id1) : [];
  const otherStatuses = currentUser ? statuses.filter((s) => s.userId !== currentUser.id1) : statuses;

  const formatCallDuration = (sec?: number) => {
    if (!sec) return 'لغو شده';
    const m = Math.floor(sec / 60);
    const s = sec % 60;
    return m > 0 ? `${m} دقیقه و ${s} ثانیه` : `${s} ثانیه`;
  };

  const renderSharedModals = () => (
    <>
      {toastMessage && (
        <div className="fixed bottom-20 left-1/2 -translate-x-1/2 z-[60] bg-gray-900/90 text-white px-4 py-2 rounded-full text-xs font-medium shadow-lg whitespace-nowrap pointer-events-none">
          {toastMessage}
        </div>
      )}

      {showProfile && (
        <ProfileModal
          contact={showProfile}
          onClose={() => setShowProfile(null)}
          onStartChat={(c) => openChat(c)}
          onStartCall={(c, type) => setActiveCall({ contact: c, type })}
          onToggleBlock={handleToggleBlock}
          onClearChat={handleClearChat}
          onCopy={copyToClipboard}
        />
      )}

      {showNewChat && (
        <NewChatModal onClose={() => setShowNewChat(false)} onAddContact={handleAddOrOpenContact} />
      )}

      {showNewGroup && (
        <NewGroupModal
          contacts={contacts}
          onClose={() => setShowNewGroup(false)}
          onCreateGroup={handleCreateGroup}
        />
      )}

      {showStarred && (
        <StarredMessagesModal
          contacts={contacts}
          messages={messages}
          onClose={() => setShowStarred(false)}
          onSelectChat={(c) => openChat(c)}
          onToggleStar={handleToggleStarMessage}
        />
      )}

      {showAccountModal && currentUser && (
        <AccountModal
          user={currentUser}
          onClose={() => setShowAccountModal(false)}
          onSave={handleUpdateAccount}
          onCopy={copyToClipboard}
        />
      )}

      {showPrivacyModal && (
        <PrivacyModal
          settings={privacy}
          onUpdate={setPrivacy}
          onClearAllChats={handleClearAllChats}
          onClose={() => setShowPrivacyModal(false)}
        />
      )}

      {showStatusComposer && (
        <StatusComposerModal
          onClose={() => setShowStatusComposer(false)}
          onPublish={handlePublishStatus}
        />
      )}

      {viewingStatus && (
        <StatusViewerModal
          status={viewingStatus}
          isOwn={currentUser?.id1 === viewingStatus.userId}
          onClose={() => setViewingStatus(null)}
          onDelete={handleDeleteStatus}
          onReply={handleReplyToStatus}
        />
      )}

      {activeCall && (
        <CallModal
          contact={activeCall.contact}
          initialType={activeCall.type}
          onEndCall={handleEndCall}
        />
      )}
    </>
  );

  // CHAT SCREEN
  if (selectedContact) {
    const contactMessages = messages[selectedContact.id] || [];
    const visibleMessages =
      isChatSearching && chatSearchQuery.trim()
        ? contactMessages.filter((m) =>
            m.text.toLowerCase().includes(chatSearchQuery.trim().toLowerCase())
          )
        : contactMessages;

    return (
      <div className="flex flex-col h-[100dvh] bg-whatsapp-bg overflow-hidden relative" dir="rtl">
        {renderSharedModals()}

        {/* Chat Header */}
        <div className="bg-[#075E54] text-white p-3 sm:p-4 flex items-center gap-2 sm:gap-3 shadow-md z-20 shrink-0">
          {!isChatSearching ? (
            <>
              <button
                type="button"
                onClick={() => {
                  setSelectedContactId(null);
                  setShowChatMenu(false);
                }}
                className="p-1.5 hover:bg-emerald-800 rounded-full transition shrink-0"
                aria-label="بازگشت"
              >
                <ArrowRight size={22} />
              </button>

              <div
                className="cursor-pointer flex items-center gap-2.5 flex-1 min-w-0"
                onClick={() => setShowProfile(selectedContact)}
              >
                <img
                  src={selectedContact.avatar}
                  className="w-10 h-10 rounded-full bg-white object-cover shrink-0"
                  alt=""
                />
                <div className="flex-1 min-w-0">
                  <h2 className="font-bold leading-tight truncate text-sm sm:text-base">{selectedContact.name}</h2>
                  <p className="text-xs text-emerald-100 truncate">
                    {isAiTyping && selectedContact.id === 'ai-1'
                      ? 'در حال نوشتن...'
                      : selectedContact.blocked
                      ? 'مسدود شده'
                      : selectedContact.isGroup
                      ? `${selectedContact.members?.length || 1} عضو`
                      : privacy.showLastSeen && selectedContact.status === 'online'
                      ? 'آنلاین'
                      : 'آیدی: ' + (selectedContact.id1 || 'نامشخص')}
                  </p>
                </div>
              </div>

              <div className="flex items-center gap-1 sm:gap-2 shrink-0 relative">
                <button
                  type="button"
                  onClick={() => setActiveCall({ contact: selectedContact, type: 'voice' })}
                  className="p-2 hover:bg-emerald-800 rounded-full transition"
                  aria-label="تماس صوتی"
                >
                  <Phone size={20} />
                </button>
                <button
                  type="button"
                  onClick={() => setShowProfile(selectedContact)}
                  className="p-2 hover:bg-emerald-800 rounded-full transition"
                  aria-label="اطلاعات مخاطب"
                >
                  <Info size={20} />
                </button>
                <button
                  type="button"
                  onClick={() => setShowChatMenu((prev) => !prev)}
                  className="p-2 hover:bg-emerald-800 rounded-full transition"
                  aria-label="گزینه‌های بیشتر گفتگو"
                >
                  <MoreVertical size={20} />
                </button>

                {showChatMenu && (
                  <>
                    <div className="fixed inset-0 z-20" onClick={() => setShowChatMenu(false)} />
                    <div className="absolute left-0 top-11 w-52 bg-white text-gray-800 rounded-xl shadow-xl border border-gray-100 py-1.5 z-30 text-sm">
                      <button
                        type="button"
                        onClick={() => {
                          setShowChatMenu(false);
                          setShowProfile(selectedContact);
                        }}
                        className="w-full px-4 py-2.5 text-right hover:bg-gray-50 flex items-center gap-3"
                      >
                        <UserIcon size={16} className="text-emerald-700" />
                        <span>مشاهده پروفایل</span>
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          setShowChatMenu(false);
                          setIsChatSearching(true);
                        }}
                        className="w-full px-4 py-2.5 text-right hover:bg-gray-50 flex items-center gap-3"
                      >
                        <Search size={16} className="text-emerald-700" />
                        <span>جستجو در گفتگو</span>
                      </button>
                      <button
                        type="button"
                        onClick={() => {
                          setShowChatMenu(false);
                          setShowStarred(true);
                        }}
                        className="w-full px-4 py-2.5 text-right hover:bg-gray-50 flex items-center gap-3"
                      >
                        <Star size={16} className="text-yellow-500" />
                        <span>پیام‌های ستاره‌دار</span>
                      </button>
                      {selectedContact.id !== 'ai-1' && (
                        <button
                          type="button"
                          onClick={() => {
                            setShowChatMenu(false);
                            handleToggleBlock(selectedContact.id);
                          }}
                          className="w-full px-4 py-2.5 text-right hover:bg-gray-50 flex items-center gap-3 text-amber-700"
                        >
                          <Ban size={16} />
                          <span>{selectedContact.blocked ? 'رفع مسدودی' : 'مسدود کردن'}</span>
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={() => {
                          setShowChatMenu(false);
                          handleClearChat(selectedContact.id);
                        }}
                        className="w-full px-4 py-2.5 text-right hover:bg-red-50 flex items-center gap-3 text-red-600"
                      >
                        <Trash2 size={16} />
                        <span>پاک کردن گفتگو</span>
                      </button>
                    </div>
                  </>
                )}
              </div>
            </>
          ) : (
            <div className="flex items-center gap-2 flex-1">
              <button
                type="button"
                onClick={() => {
                  setIsChatSearching(false);
                  setChatSearchQuery('');
                }}
                className="p-1.5 hover:bg-emerald-800 rounded-full"
                aria-label="بستن جستجو"
              >
                <ArrowRight size={22} />
              </button>
              <input
                type="text"
                autoFocus
                value={chatSearchQuery}
                onChange={(e) => setChatSearchQuery(e.target.value)}
                placeholder="جستجو در پیام‌های این گفتگو..."
                className="flex-1 bg-white/15 rounded-lg px-3 py-1.5 text-sm text-white placeholder:text-emerald-100 outline-none"
              />
              {chatSearchQuery && (
                <button
                  type="button"
                  onClick={() => setChatSearchQuery('')}
                  className="p-1 text-emerald-100"
                >
                  <X size={18} />
                </button>
              )}
            </div>
          )}
        </div>

        {/* Messages Area */}
        <div
          className="flex-1 overflow-y-auto p-3 sm:p-4 chat-bg space-y-3"
          onClick={() => setActiveMessageId(null)}
        >
          {visibleMessages.length === 0 && (
            <div className="flex justify-center pt-6">
              <span className="bg-white/85 text-gray-600 text-xs px-4 py-1.5 rounded-full shadow-sm">
                {isChatSearching ? 'پیامی با این عبارت پیدا نشد.' : 'پیامی وجود ندارد. اولین پیام را ارسال کنید!'}
              </span>
            </div>
          )}

          {visibleMessages.map((msg) => {
            const isMe = msg.senderId === currentUser?.id1;
            const isActive = activeMessageId === msg.id;
            return (
              <div key={msg.id} className={`flex flex-col ${isMe ? 'items-start' : 'items-end'}`}>
                <div
                  onClick={(e) => {
                    e.stopPropagation();
                    setActiveMessageId(isActive ? null : msg.id);
                  }}
                  className={`max-w-[82%] sm:max-w-[75%] p-2.5 rounded-lg shadow-sm relative cursor-pointer ${
                    isMe ? 'bg-[#dcf8c6] rounded-tr-none' : 'bg-white rounded-tl-none'
                  }`}
                >
                  {msg.attachment && (
                    <div className="mb-2">
                      {msg.attachment.type === 'image' ? (
                        <img
                          src={msg.attachment.url}
                          alt={msg.attachment.name}
                          className="max-h-60 rounded-lg object-cover"
                        />
                      ) : (
                        <a
                          href={msg.attachment.url}
                          download={msg.attachment.name}
                          onClick={(e) => e.stopPropagation()}
                          className="flex items-center gap-2 bg-black/5 p-2 rounded-lg text-xs font-medium text-emerald-800 hover:bg-black/10"
                        >
                          <FileText size={18} className="shrink-0" />
                          <span className="truncate max-w-[180px]">{msg.attachment.name}</span>
                        </a>
                      )}
                    </div>
                  )}

                  {msg.text && <p className="text-[15px] pb-4 px-1 whitespace-pre-wrap break-words">{msg.text}</p>}

                  <div className="flex items-center gap-1 text-[10px] text-gray-500 justify-end mt-0.5">
                    {msg.starred && <Star size={11} className="fill-yellow-400 text-yellow-500" />}
                    <span>{formatTime(msg.timestamp)}</span>
                    {isMe &&
                      (privacy.readReceipts ? (
                        <CheckCheck size={14} className="text-blue-500" />
                      ) : (
                        <Check size={14} className="text-gray-400" />
                      ))}
                  </div>
                </div>

                {isActive && (
                  <div
                    onClick={(e) => e.stopPropagation()}
                    className="mt-1 bg-white rounded-xl shadow-md border border-gray-200 flex items-center gap-1 px-2 py-1 text-xs z-10"
                  >
                    <button
                      type="button"
                      onClick={() => handleToggleStarMessage(selectedContact.id, msg.id)}
                      className="p-1.5 hover:bg-gray-100 rounded-lg flex items-center gap-1 text-gray-700"
                    >
                      <Star size={14} className={msg.starred ? 'fill-yellow-400 text-yellow-500' : ''} />
                      <span>{msg.starred ? 'حذف ستاره' : 'ستاره'}</span>
                    </button>
                    {msg.text && (
                      <button
                        type="button"
                        onClick={() => {
                          copyToClipboard(msg.text, 'متن پیام');
                          setActiveMessageId(null);
                        }}
                        className="p-1.5 hover:bg-gray-100 rounded-lg flex items-center gap-1 text-gray-700"
                      >
                        <Copy size={14} />
                        <span>کپی</span>
                      </button>
                    )}
                    <button
                      type="button"
                      onClick={() => handleDeleteMessage(selectedContact.id, msg.id)}
                      className="p-1.5 hover:bg-red-50 rounded-lg flex items-center gap-1 text-red-600"
                    >
                      <Trash2 size={14} />
                      <span>حذف</span>
                    </button>
                  </div>
                )}
              </div>
            );
          })}

          {isAiTyping && selectedContact.id === 'ai-1' && (
            <div className="flex justify-end">
              <div className="bg-white px-4 py-2.5 rounded-lg rounded-tl-none shadow-sm text-xs text-gray-500 flex items-center gap-2">
                <span className="inline-block w-2 h-2 bg-emerald-500 rounded-full animate-bounce" />
                <span>در حال نوشتن پاسخ...</span>
              </div>
            </div>
          )}

          {aiError && selectedContact.id === 'ai-1' && (
            <div className="flex justify-center">
              <div className="bg-red-50 border border-red-200 text-red-700 px-3 py-2 rounded-xl text-xs flex items-center gap-2 shadow-sm">
                <AlertCircle size={16} className="shrink-0" />
                <span>{aiError}</span>
                <button
                  type="button"
                  onClick={handleRetryAi}
                  className="bg-red-600 text-white px-2.5 py-1 rounded-lg font-bold flex items-center gap-1"
                >
                  <RefreshCw size={12} /> تلاش مجدد
                </button>
              </div>
            </div>
          )}

          <div ref={chatEndRef} />
        </div>

        {/* Emoji Picker */}
        {showEmojiPicker && (
          <div className="bg-white border-t border-gray-200 p-2.5 grid grid-cols-10 gap-1 z-20 shrink-0">
            {EMOJI_LIST.map((emoji) => (
              <button
                type="button"
                key={emoji}
                onClick={() => setInputText((prev) => prev + emoji)}
                className="text-xl p-1.5 hover:bg-gray-100 rounded-lg transition"
              >
                {emoji}
              </button>
            ))}
          </div>
        )}

        {/* Attachment Menu */}
        {showAttachMenu && (
          <div className="bg-white border-t border-gray-200 p-3 flex items-center justify-around z-20 shrink-0">
            <button
              type="button"
              onClick={() => imageInputRef.current?.click()}
              className="flex flex-col items-center gap-1.5 text-emerald-700 hover:bg-emerald-50 px-5 py-2 rounded-xl transition"
            >
              <div className="w-11 h-11 rounded-full bg-purple-100 text-purple-600 flex items-center justify-center">
                <ImageIcon size={20} />
              </div>
              <span className="text-xs font-medium">تصویر گالری</span>
            </button>
            <button
              type="button"
              onClick={() => fileInputRef.current?.click()}
              className="flex flex-col items-center gap-1.5 text-emerald-700 hover:bg-emerald-50 px-5 py-2 rounded-xl transition"
            >
              <div className="w-11 h-11 rounded-full bg-blue-100 text-blue-600 flex items-center justify-center">
                <FileText size={20} />
              </div>
              <span className="text-xs font-medium">سند و فایل</span>
            </button>
          </div>
        )}

        <input
          ref={imageInputRef}
          type="file"
          accept="image/*"
          className="hidden"
          onChange={(e) => handleFilePicked(e, 'image')}
        />
        <input
          ref={fileInputRef}
          type="file"
          className="hidden"
          onChange={(e) => handleFilePicked(e, 'file')}
        />
        <input
          ref={cameraInputRef}
          type="file"
          accept="image/*"
          capture="environment"
          className="hidden"
          onChange={(e) => handleFilePicked(e, 'image')}
        />

        {/* Chat Input Bar */}
        {selectedContact.blocked ? (
          <div className="p-3 bg-gray-100 border-t flex items-center justify-between gap-2 shrink-0">
            <span className="text-xs text-gray-600">این مخاطب مسدود شده است. برای ارسال پیام رفع مسدودی کنید.</span>
            <button
              type="button"
              onClick={() => handleToggleBlock(selectedContact.id)}
              className="bg-emerald-600 text-white px-3 py-1.5 rounded-lg text-xs font-bold shrink-0"
            >
              رفع مسدودی
            </button>
          </div>
        ) : (
          <div className="p-2 bg-gray-100 flex items-center gap-2 shrink-0">
            <div className="flex-1 bg-white rounded-full flex items-center px-3 sm:px-4 py-2 shadow-sm border border-gray-200 min-w-0">
              <button
                type="button"
                onClick={() => {
                  setShowEmojiPicker((p) => !p);
                  setShowAttachMenu(false);
                }}
                className={`p-1 rounded-full transition ${showEmojiPicker ? 'text-emerald-600' : 'text-gray-500'}`}
                aria-label="ایموجی"
              >
                <Smile size={22} />
              </button>
              <input
                type="text"
                value={inputText}
                onChange={(e) => setInputText(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && !e.shiftKey) {
                    e.preventDefault();
                    handleSendMessage();
                  }
                }}
                placeholder="پیام خود را بنویسید..."
                className="flex-1 px-2.5 outline-none text-right bg-transparent min-w-0 text-sm sm:text-base"
              />
              <button
                type="button"
                onClick={() => {
                  setShowAttachMenu((p) => !p);
                  setShowEmojiPicker(false);
                }}
                className={`p-1 rounded-full transition ${showAttachMenu ? 'text-emerald-600' : 'text-gray-500'}`}
                aria-label="پیوست فایل"
              >
                <Paperclip className="rotate-45" size={20} />
              </button>
              <button
                type="button"
                onClick={() => cameraInputRef.current?.click()}
                className="p-1 text-gray-500 hover:text-emerald-600 mr-1.5 transition"
                aria-label="دوربین"
              >
                <Camera size={20} />
              </button>
            </div>
            <button
              type="button"
              onClick={handleSendMessage}
              disabled={!inputText.trim()}
              className="w-11 h-11 sm:w-12 sm:h-12 bg-[#075E54] disabled:opacity-60 rounded-full flex items-center justify-center text-white shadow-lg transform active:scale-90 transition shrink-0"
              aria-label="ارسال"
            >
              <Send size={22} className="rotate-180" />
            </button>
          </div>
        )}
      </div>
    );
  }

  // HOME SCREEN
  return (
    <div className="flex flex-col h-[100dvh] bg-white overflow-hidden relative" dir="rtl">
      {renderSharedModals()}

      {/* Top App Bar */}
      <div className="bg-[#075E54] text-white pt-4 pb-2 px-4 shadow-md z-20 shrink-0">
        {!isSearching ? (
          <div className="flex justify-between items-center mb-3">
            <h1 className="text-xl font-bold">زِورالی</h1>
            <div className="flex items-center gap-2 relative">
              <button
                type="button"
                onClick={() => {
                  setIsSearching(true);
                  setShowHomeMenu(false);
                }}
                className="p-2 hover:bg-emerald-800 rounded-full transition"
                aria-label="جستجو"
              >
                <Search size={21} />
              </button>

              <button
                type="button"
                onClick={() => setShowHomeMenu((prev) => !prev)}
                className="p-2 hover:bg-emerald-800 rounded-full transition"
                aria-label="گزینه‌های بیشتر"
              >
                <MoreVertical size={21} />
              </button>

              {showHomeMenu && (
                <>
                  <div className="fixed inset-0 z-20" onClick={() => setShowHomeMenu(false)} />
                  <div className="absolute left-0 top-11 w-56 bg-white text-gray-800 rounded-xl shadow-xl border border-gray-100 py-1.5 z-30 text-sm">
                    <button
                      type="button"
                      onClick={() => {
                        setShowHomeMenu(false);
                        setShowNewChat(true);
                      }}
                      className="w-full px-4 py-2.5 text-right hover:bg-gray-50 flex items-center gap-3"
                    >
                      <UserPlus size={17} className="text-emerald-700" />
                      <span>گفتگوی جدید (شناسه ۸ رقمی)</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setShowHomeMenu(false);
                        setShowNewGroup(true);
                      }}
                      className="w-full px-4 py-2.5 text-right hover:bg-gray-50 flex items-center gap-3"
                    >
                      <Users size={17} className="text-emerald-700" />
                      <span>گروه جدید</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setShowHomeMenu(false);
                        setShowStarred(true);
                      }}
                      className="w-full px-4 py-2.5 text-right hover:bg-gray-50 flex items-center gap-3"
                    >
                      <Star size={17} className="text-yellow-500" />
                      <span>پیام‌های ستاره‌دار</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setShowHomeMenu(false);
                        setActiveTab('status');
                      }}
                      className="w-full px-4 py-2.5 text-right hover:bg-gray-50 flex items-center gap-3"
                    >
                      <CircleDot size={17} className="text-emerald-700" />
                      <span>وضعیت‌ها</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setShowHomeMenu(false);
                        setActiveTab('calls');
                      }}
                      className="w-full px-4 py-2.5 text-right hover:bg-gray-50 flex items-center gap-3"
                    >
                      <Phone size={17} className="text-emerald-700" />
                      <span>تماس‌ها</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setShowHomeMenu(false);
                        setShowAccountModal(true);
                      }}
                      className="w-full px-4 py-2.5 text-right hover:bg-gray-50 flex items-center gap-3"
                    >
                      <UserIcon size={17} className="text-emerald-700" />
                      <span>حساب کاربری من</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setShowHomeMenu(false);
                        setActiveTab('settings');
                      }}
                      className="w-full px-4 py-2.5 text-right hover:bg-gray-50 flex items-center gap-3"
                    >
                      <Settings size={17} className="text-gray-600" />
                      <span>تنظیمات</span>
                    </button>
                    <div className="border-t my-1" />
                    <button
                      type="button"
                      onClick={handleLogout}
                      className="w-full px-4 py-2.5 text-right hover:bg-red-50 flex items-center gap-3 text-red-600"
                    >
                      <LogOut size={17} />
                      <span>خروج از حساب</span>
                    </button>
                  </div>
                </>
              )}
            </div>
          </div>
        ) : (
          <div className="flex items-center gap-2 mb-3">
            <button
              type="button"
              onClick={() => {
                setIsSearching(false);
                setSearchQuery('');
              }}
              className="p-1.5 hover:bg-emerald-800 rounded-full"
              aria-label="بستن جستجو"
            >
              <ArrowRight size={22} />
            </button>
            <input
              type="text"
              autoFocus
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  handleGlobalSearch();
                }
              }}
              placeholder="جستجو با نام یا آیدی ۸ رقمی..."
              className="flex-1 bg-transparent border-none outline-none text-white placeholder:text-emerald-100 text-sm"
            />
            {/^\d{8}$/.test(searchQuery.trim()) && (
              <button
                type="button"
                onClick={handleGlobalSearch}
                className="bg-emerald-400/30 hover:bg-emerald-400/40 p-1.5 rounded-lg flex items-center gap-1 text-xs"
                aria-label="افزودن یا شروع گفتگو"
              >
                <UserPlus size={18} />
                <span>افزودن</span>
              </button>
            )}
          </div>
        )}

        {!isSearching && (
          <div className="flex font-medium tracking-wider text-sm">
            <button
              type="button"
              onClick={() => setActiveTab('chats')}
              className={`flex-1 pb-2.5 text-center transition-all ${
                activeTab === 'chats' ? 'border-b-4 border-white font-bold' : 'text-emerald-100 opacity-75'
              }`}
            >
              گفتگوها
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('status')}
              className={`flex-1 pb-2.5 text-center transition-all ${
                activeTab === 'status' ? 'border-b-4 border-white font-bold' : 'text-emerald-100 opacity-75'
              }`}
            >
              وضعیت
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('calls')}
              className={`flex-1 pb-2.5 text-center transition-all ${
                activeTab === 'calls' ? 'border-b-4 border-white font-bold' : 'text-emerald-100 opacity-75'
              }`}
            >
              تماس‌ها
            </button>
          </div>
        )}
      </div>

      {/* Main Scrollable Content */}
      <div className="flex-1 overflow-y-auto relative">
        {/* CHATS TAB */}
        {activeTab === 'chats' && (
          <div className="divide-y divide-gray-100 pb-20">
            {filteredContacts.length === 0 ? (
              <div className="text-center py-12 px-6 space-y-3 text-gray-500">
                <p className="text-sm">مخاطبی با این مشخصات یافت نشد.</p>
                {/^\d{8}$/.test(searchQuery.trim()) && (
                  <button
                    type="button"
                    onClick={handleGlobalSearch}
                    className="bg-emerald-600 text-white px-4 py-2 rounded-xl text-sm font-bold inline-flex items-center gap-2"
                  >
                    <UserPlus size={16} />
                    <span>شروع گفتگو با شناسه {searchQuery.trim()}</span>
                  </button>
                )}
              </div>
            ) : (
              filteredContacts.map((contact) => {
                const contactMsgs = messages[contact.id] || [];
                const lastMsgObj = contactMsgs[contactMsgs.length - 1];
                const preview = lastMsgObj
                  ? lastMsgObj.text || (lastMsgObj.attachment?.type === 'image' ? '📷 تصویر' : `📎 ${lastMsgObj.attachment?.name}`)
                  : contact.lastMessage || (contact.id1 ? 'آیدی: ' + contact.id1 : 'شروع گفتگو');
                const lastTime = lastMsgObj ? formatTime(lastMsgObj.timestamp) : contact.lastSeen || '۱۰:۴۵';

                return (
                  <div
                    key={contact.id}
                    onClick={() => openChat(contact)}
                    className="flex items-center gap-3.5 p-3.5 sm:p-4 hover:bg-gray-50 cursor-pointer active:bg-gray-100 transition"
                  >
                    <button
                      type="button"
                      className="relative shrink-0"
                      onClick={(e) => {
                        e.stopPropagation();
                        setShowProfile(contact);
                      }}
                      aria-label={`پروفایل ${contact.name}`}
                    >
                      <img
                        src={contact.avatar}
                        className="w-12 h-12 sm:w-14 sm:h-14 rounded-full bg-gray-200 object-cover shadow-sm"
                        alt={contact.name}
                      />
                      {privacy.showLastSeen && contact.status === 'online' && !contact.blocked && (
                        <div className="absolute bottom-0 left-0 w-3 h-3 bg-emerald-500 rounded-full border-2 border-white" />
                      )}
                    </button>
                    <div className="flex-1 min-w-0">
                      <div className="flex justify-between items-center gap-2">
                        <h3 className="font-bold text-gray-800 truncate flex items-center gap-1.5">
                          <span>{contact.name}</span>
                          {contact.blocked && (
                            <span className="text-[10px] bg-red-100 text-red-600 px-1.5 py-0.5 rounded">مسدود</span>
                          )}
                        </h3>
                        <span className="text-xs text-gray-500 shrink-0">{lastTime}</span>
                      </div>
                      <div className="flex justify-between items-center mt-0.5 gap-2">
                        <p className="text-sm text-gray-500 truncate">{preview}</p>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            setShowProfile(contact);
                          }}
                          className="p-1 text-gray-300 hover:text-emerald-600 shrink-0"
                          aria-label={`اطلاعات ${contact.name}`}
                        >
                          <Info size={16} />
                        </button>
                      </div>
                    </div>
                  </div>
                );
              })
            )}
          </div>
        )}

        {/* STATUS TAB */}
        {activeTab === 'status' && currentUser && (
          <div className="p-4 space-y-5 pb-20">
            <div
              onClick={() => {
                if (ownStatuses.length > 0) {
                  setViewingStatus(ownStatuses[0]);
                } else {
                  setShowStatusComposer(true);
                }
              }}
              className="flex items-center gap-3.5 p-2 rounded-xl hover:bg-gray-50 cursor-pointer transition"
            >
              <div className="relative shrink-0">
                <img
                  src={currentUser.avatar}
                  className={`w-14 h-14 rounded-full object-cover ${
                    ownStatuses.length > 0 ? 'ring-2 ring-emerald-500 ring-offset-2' : ''
                  }`}
                  alt=""
                />
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    setShowStatusComposer(true);
                  }}
                  className="absolute -bottom-0.5 -left-0.5 bg-emerald-600 text-white rounded-full p-1 border-2 border-white shadow"
                  aria-label="افزودن وضعیت جدید"
                >
                  <Plus size={14} />
                </button>
              </div>
              <div className="flex-1 min-w-0">
                <h3 className="font-bold text-gray-800">وضعیت من</h3>
                <p className="text-xs text-gray-500">
                  {ownStatuses.length > 0
                    ? `${ownStatuses.length} وضعیت فعال • برای مشاهده ضربه بزنید`
                    : 'برای افزودن وضعیت جدید ضربه بزنید'}
                </p>
              </div>
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  setShowStatusComposer(true);
                }}
                className="bg-emerald-50 text-emerald-700 px-3 py-1.5 rounded-lg text-xs font-bold shrink-0"
              >
                وضعیت جدید
              </button>
            </div>

            {ownStatuses.length > 1 && (
              <div className="space-y-2">
                <p className="text-xs font-bold text-gray-500 px-1">وضعیت‌های من</p>
                {ownStatuses.map((st) => (
                  <div
                    key={st.id}
                    onClick={() => setViewingStatus(st)}
                    className="flex items-center justify-between p-2.5 rounded-xl bg-gray-50 hover:bg-gray-100 cursor-pointer"
                  >
                    <span className="text-sm text-gray-700 truncate">{st.text || 'وضعیت تصویری'}</span>
                    <span className="text-xs text-gray-400">{formatTime(st.timestamp)}</span>
                  </div>
                ))}
              </div>
            )}

            <div className="space-y-2">
              <p className="text-xs font-bold text-emerald-700 px-1">به‌روزرسانی‌های اخیر</p>
              {otherStatuses.length === 0 ? (
                <p className="text-sm text-gray-400 text-center py-8">وضعیتی از مخاطبین ثبت نشده است.</p>
              ) : (
                otherStatuses.map((st) => (
                  <div
                    key={st.id}
                    onClick={() => setViewingStatus(st)}
                    className="flex items-center gap-3.5 p-2.5 rounded-xl hover:bg-gray-50 cursor-pointer transition"
                  >
                    <img
                      src={st.userAvatar}
                      className="w-12 h-12 rounded-full object-cover ring-2 ring-emerald-500 ring-offset-2 shrink-0"
                      alt={st.userName}
                    />
                    <div className="flex-1 min-w-0">
                      <h4 className="font-bold text-gray-800 text-sm truncate">{st.userName}</h4>
                      <p className="text-xs text-gray-500 truncate">{st.text || 'وضعیت تصویری'}</p>
                    </div>
                    <span className="text-xs text-gray-400 shrink-0">{formatTime(st.timestamp)}</span>
                  </div>
                ))
              )}
            </div>
          </div>
        )}

        {/* CALLS TAB */}
        {activeTab === 'calls' && (
          <div className="p-4 space-y-5 pb-20">
            <div className="space-y-2">
              <p className="text-xs font-bold text-emerald-700 px-1">تماس سریع با مخاطبین</p>
              <div className="divide-y divide-gray-100 bg-gray-50 rounded-2xl overflow-hidden">
                {contacts.map((c) => (
                  <div key={c.id} className="flex items-center gap-3 p-3">
                    <img src={c.avatar} className="w-11 h-11 rounded-full object-cover shrink-0" alt={c.name} />
                    <div className="flex-1 min-w-0">
                      <h4 className="font-bold text-sm text-gray-800 truncate">{c.name}</h4>
                      <p className="text-xs text-gray-500 font-mono">{c.id1 || 'گروه'}</p>
                    </div>
                    <button
                      type="button"
                      onClick={() => setActiveCall({ contact: c, type: 'voice' })}
                      className="p-2 text-emerald-700 hover:bg-emerald-100 rounded-full transition"
                      aria-label={`تماس صوتی با ${c.name}`}
                    >
                      <Phone size={18} />
                    </button>
                    <button
                      type="button"
                      onClick={() => setActiveCall({ contact: c, type: 'video' })}
                      className="p-2 text-emerald-700 hover:bg-emerald-100 rounded-full transition"
                      aria-label={`تماس تصویری با ${c.name}`}
                    >
                      <Video size={18} />
                    </button>
                  </div>
                ))}
              </div>
            </div>

            <div className="space-y-2">
              <p className="text-xs font-bold text-gray-500 px-1">تاریخچه تماس‌ها</p>
              {calls.length === 0 ? (
                <div className="text-center py-10 text-gray-400 space-y-2">
                  <Phone size={32} className="mx-auto opacity-40" />
                  <p className="text-sm">هنوز تماسی برقرار نشده است.</p>
                </div>
              ) : (
                <div className="divide-y divide-gray-100">
                  {calls.map((call) => {
                    const matchedContact = contacts.find((c) => c.id === call.contactId);
                    return (
                      <div key={call.id} className="flex items-center gap-3 py-3">
                        <img
                          src={call.contactAvatar}
                          className="w-11 h-11 rounded-full object-cover shrink-0"
                          alt={call.contactName}
                        />
                        <div className="flex-1 min-w-0">
                          <h4 className="font-bold text-sm text-gray-800 truncate">{call.contactName}</h4>
                          <div className="flex items-center gap-1.5 text-xs text-gray-500 mt-0.5">
                            <PhoneOutgoing size={12} className="text-emerald-600" />
                            <span>{formatTime(call.timestamp)}</span>
                            <span>•</span>
                            <span>{formatCallDuration(call.durationSeconds)}</span>
                          </div>
                        </div>
                        {matchedContact && (
                          <button
                            type="button"
                            onClick={() => setActiveCall({ contact: matchedContact, type: call.type })}
                            className="p-2 text-emerald-700 hover:bg-emerald-50 rounded-full transition"
                            aria-label="تماس مجدد"
                          >
                            {call.type === 'video' ? <Video size={18} /> : <Phone size={18} />}
                          </button>
                        )}
                      </div>
                    );
                  })}
                </div>
              )}
            </div>
          </div>
        )}

        {/* SETTINGS TAB */}
        {activeTab === 'settings' && currentUser && (
          <div className="p-4 space-y-5 pb-20">
            <div
              onClick={() => setShowAccountModal(true)}
              className="flex items-center gap-4 border-b pb-5 cursor-pointer hover:bg-gray-50 p-2 rounded-xl transition"
            >
              <img
                src={currentUser.avatar}
                className="w-16 h-16 sm:w-20 sm:h-20 rounded-full object-cover shadow-md shrink-0"
                alt=""
              />
              <div className="flex-1 min-w-0">
                <h2 className="text-lg sm:text-xl font-bold truncate">
                  {currentUser.firstName} {currentUser.lastName}
                </h2>
                <p className="text-xs sm:text-sm text-gray-500">
                  شناسه اصلی: <span className="font-mono font-bold text-emerald-700">{currentUser.id1}</span>
                </p>
                <p className="text-xs sm:text-sm text-gray-500">
                  شناسه دوم: <span className="font-mono font-bold text-emerald-700">{currentUser.id2}</span>
                </p>
              </div>
            </div>

            <div className="space-y-1.5">
              <p className="text-xs font-bold text-emerald-600 px-2 uppercase">حساب و امکانات</p>
              <button
                type="button"
                onClick={() => setShowAccountModal(true)}
                className="w-full flex items-center gap-4 p-3 hover:bg-gray-50 rounded-xl transition text-right"
              >
                <UserIcon className="text-emerald-600 shrink-0" size={22} />
                <div>
                  <p className="font-bold text-sm">حساب کاربری</p>
                  <p className="text-xs text-gray-500">ویرایش نام، تصویر پروفایل و مشاهده رمز عبور</p>
                </div>
              </button>

              <button
                type="button"
                onClick={() => setShowStarred(true)}
                className="w-full flex items-center gap-4 p-3 hover:bg-gray-50 rounded-xl transition text-right"
              >
                <Star className="text-yellow-500 shrink-0" size={22} />
                <div>
                  <p className="font-bold text-sm">پیام‌های ستاره‌دار</p>
                  <p className="text-xs text-gray-500">مشاهده پیام‌های ذخیره شده در گفتگوها</p>
                </div>
              </button>

              <button
                type="button"
                onClick={() => setShowPrivacyModal(true)}
                className="w-full flex items-center gap-4 p-3 hover:bg-gray-50 rounded-xl transition text-right"
              >
                <Shield className="text-emerald-600 shrink-0" size={22} />
                <div>
                  <p className="font-bold text-sm">حریم خصوصی و امنیت</p>
                  <p className="text-xs text-gray-500">تیک آبی، وضعیت آنلاین و مدیریت گفتگوها</p>
                </div>
              </button>
            </div>

            <div className="space-y-1.5 pt-2 border-t">
              <p className="text-xs font-bold text-emerald-600 px-2 uppercase">مدیریت پروژه</p>
              <button
                type="button"
                onClick={handleDownloadProject}
                className="w-full flex items-center gap-4 p-3 hover:bg-emerald-50 rounded-xl transition text-right"
              >
                <Download className="text-emerald-600 shrink-0" size={22} />
                <div>
                  <p className="font-bold text-sm">دریافت نسخه آفلاین (HTML)</p>
                  <p className="text-xs text-gray-500">کل برنامه را در یک فایل دانلود کنید</p>
                </div>
              </button>
              <button
                type="button"
                onClick={handleShareId}
                className="w-full flex items-center gap-4 p-3 hover:bg-gray-50 rounded-xl transition text-right"
              >
                <Share2 className="text-gray-500 shrink-0" size={22} />
                <div>
                  <p className="font-bold text-sm">اشتراک‌گذاری آیدی</p>
                  <p className="text-xs text-gray-500">کپی یا ارسال آیدی ۸ رقمی برای دوستان</p>
                </div>
              </button>
            </div>

            <div className="pt-3 border-t">
              <button
                type="button"
                onClick={handleLogout}
                className="w-full text-red-500 font-bold p-3 border border-red-200 rounded-xl hover:bg-red-50 transition flex items-center justify-center gap-2"
              >
                <LogOut size={18} /> خروج از حساب
              </button>
            </div>
          </div>
        )}
      </div>

      {/* Floating New Chat Button on Chats tab */}
      {activeTab === 'chats' && (
        <button
          type="button"
          onClick={() => setShowNewChat(true)}
          className="fixed bottom-16 left-4 z-20 w-14 h-14 bg-[#075E54] hover:bg-emerald-800 text-white rounded-full shadow-xl flex items-center justify-center transition transform active:scale-95"
          aria-label="گفتگوی جدید"
        >
          <UserPlus size={22} />
        </button>
      )}

      {/* Bottom Navigation */}
      <div className="bg-gray-100 border-t flex justify-around p-2 z-20 shrink-0">
        <button
          type="button"
          onClick={() => setActiveTab('chats')}
          className={`flex flex-col items-center gap-1 px-3 py-1 rounded-lg ${
            activeTab === 'chats' ? 'text-emerald-700 font-bold' : 'text-gray-500'
          }`}
        >
          <MessageSquare size={20} />
          <span className="text-[11px]">گفتگو</span>
        </button>
        <button
          type="button"
          onClick={() => setActiveTab('status')}
          className={`flex flex-col items-center gap-1 px-3 py-1 rounded-lg ${
            activeTab === 'status' ? 'text-emerald-700 font-bold' : 'text-gray-500'
          }`}
        >
          <CircleDot size={20} />
          <span className="text-[11px]">وضعیت</span>
        </button>
        <button
          type="button"
          onClick={() => setActiveTab('calls')}
          className={`flex flex-col items-center gap-1 px-3 py-1 rounded-lg ${
            activeTab === 'calls' ? 'text-emerald-700 font-bold' : 'text-gray-500'
          }`}
        >
          <Phone size={20} />
          <span className="text-[11px]">تماس‌ها</span>
        </button>
        <button
          type="button"
          onClick={() => setActiveTab('settings')}
          className={`flex flex-col items-center gap-1 px-3 py-1 rounded-lg ${
            activeTab === 'settings' ? 'text-emerald-700 font-bold' : 'text-gray-500'
          }`}
        >
          <Settings size={20} />
          <span className="text-[11px]">تنظیمات</span>
        </button>
      </div>
    </div>
  );
}
