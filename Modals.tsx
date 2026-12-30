import React, { useEffect, useRef, useState } from 'react';
import { CallRecord, Contact, Message, PrivacySettings, StatusItem, UserProfile } from '../types.ts';
import {
  Ban,
  Camera,
  Check,
  Copy,
  Eye,
  EyeOff,
  Image as ImageIcon,
  MessageSquare,
  Mic,
  MicOff,
  Phone,
  PhoneOff,
  Send,
  Shield,
  Star,
  Trash2,
  UserPlus,
  Users,
  Video,
  VideoOff,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';

export const ProfileModal: React.FC<{
  contact: Contact;
  onClose: () => void;
  onStartChat: (contact: Contact) => void;
  onStartCall: (contact: Contact, type: 'voice' | 'video') => void;
  onToggleBlock: (contactId: string) => void;
  onClearChat: (contactId: string) => void;
  onCopy: (text: string, label: string) => void;
}> = ({ contact, onClose, onStartChat, onStartCall, onToggleBlock, onClearChat, onCopy }) => {
  const [confirmClear, setConfirmClear] = useState(false);

  return (
    <div className="fixed inset-0 bg-black/50 z-50 flex items-center justify-center p-4" onClick={onClose}>
      <div
        className="bg-white rounded-2xl w-full max-w-sm max-h-[90dvh] overflow-y-auto animate-in zoom-in duration-200"
        onClick={(e) => e.stopPropagation()}
        dir="rtl"
      >
        <div className="relative h-56 bg-emerald-600 shrink-0">
          <img src={contact.avatar} className="w-full h-full object-cover" alt={contact.name} />
          <button
            type="button"
            onClick={onClose}
            className="absolute top-4 right-4 bg-black/30 hover:bg-black/50 p-2 rounded-full text-white transition"
            aria-label="بستن"
          >
            <X size={20} />
          </button>
          <div className="absolute bottom-0 right-0 left-0 bg-gradient-to-t from-black/70 to-transparent p-4">
            <h2 className="text-white text-xl font-bold">{contact.name}</h2>
            {contact.isGroup && (
              <p className="text-emerald-100 text-xs mt-0.5">
                گروه • {contact.members?.length || 1} عضو
              </p>
            )}
          </div>
        </div>

        <div className="p-5 space-y-4 text-right">
          {!contact.isGroup && (
            <>
              <div className="flex items-center justify-between bg-gray-50 p-3 rounded-xl">
                <div>
                  <p className="text-gray-500 text-xs">شناسه ۸ رقمی (اصلی)</p>
                  <p className="text-base font-mono font-bold text-emerald-700">{contact.id1 || 'نامشخص'}</p>
                </div>
                {contact.id1 && (
                  <button
                    type="button"
                    onClick={() => onCopy(contact.id1!, 'شناسه اصلی')}
                    className="p-2 text-emerald-700 hover:bg-emerald-100 rounded-lg transition"
                    aria-label="کپی شناسه اصلی"
                  >
                    <Copy size={18} />
                  </button>
                )}
              </div>

              <div className="flex items-center justify-between bg-gray-50 p-3 rounded-xl">
                <div>
                  <p className="text-gray-500 text-xs">شناسه ۸ رقمی (دوم)</p>
                  <p className="text-base font-mono font-bold text-emerald-700">{contact.id2 || 'نامشخص'}</p>
                </div>
                {contact.id2 && (
                  <button
                    type="button"
                    onClick={() => onCopy(contact.id2!, 'شناسه دوم')}
                    className="p-2 text-emerald-700 hover:bg-emerald-100 rounded-lg transition"
                    aria-label="کپی شناسه دوم"
                  >
                    <Copy size={18} />
                  </button>
                )}
              </div>
            </>
          )}

          <div className="grid grid-cols-2 gap-2">
            <button
              type="button"
              onClick={() => {
                onStartChat(contact);
                onClose();
              }}
              className="bg-emerald-600 hover:bg-emerald-700 text-white py-2.5 rounded-xl font-bold flex items-center justify-center gap-2 text-sm transition"
            >
              <MessageSquare size={18} /> گفتگو
            </button>
            <button
              type="button"
              onClick={() => {
                onClose();
                onStartCall(contact, 'voice');
              }}
              className="bg-emerald-50 hover:bg-emerald-100 text-emerald-700 py-2.5 rounded-xl font-bold flex items-center justify-center gap-2 text-sm transition"
            >
              <Phone size={18} /> تماس صوتی
            </button>
          </div>

          <div className="border-t pt-3 space-y-2">
            {contact.id !== 'ai-1' && (
              <button
                type="button"
                onClick={() => onToggleBlock(contact.id)}
                className="w-full flex items-center gap-3 p-2.5 rounded-xl text-amber-700 hover:bg-amber-50 text-sm font-medium transition"
              >
                <Ban size={18} />
                <span>{contact.blocked ? 'رفع مسدودی مخاطب' : 'مسدود کردن مخاطب'}</span>
              </button>
            )}

            {!confirmClear ? (
              <button
                type="button"
                onClick={() => setConfirmClear(true)}
                className="w-full flex items-center gap-3 p-2.5 rounded-xl text-red-600 hover:bg-red-50 text-sm font-medium transition"
              >
                <Trash2 size={18} />
                <span>پاک کردن تاریخچه گفتگو</span>
              </button>
            ) : (
              <div className="bg-red-50 p-3 rounded-xl flex items-center justify-between gap-2">
                <span className="text-xs text-red-700 font-medium">همه پیام‌ها حذف شوند؟</span>
                <div className="flex gap-2">
                  <button
                    type="button"
                    onClick={() => {
                      onClearChat(contact.id);
                      setConfirmClear(false);
                      onClose();
                    }}
                    className="bg-red-600 text-white px-3 py-1 rounded-lg text-xs font-bold"
                  >
                    بله
                  </button>
                  <button
                    type="button"
                    onClick={() => setConfirmClear(false)}
                    className="bg-white border px-3 py-1 rounded-lg text-xs"
                  >
                    خیر
                  </button>
                </div>
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};

export const NewChatModal: React.FC<{
  onClose: () => void;
  onAddContact: (id1: string, name?: string) => void;
}> = ({ onClose, onAddContact }) => {
  const [targetId, setTargetId] = useState('');
  const [targetName, setTargetName] = useState('');
  const [error, setError] = useState('');

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const cleaned = targetId.trim();
    if (!/^\d{8}$/.test(cleaned)) {
      setError('لطفاً یک شناسه ۸ رقمی معتبر وارد کنید.');
      return;
    }
    onAddContact(cleaned, targetName.trim() || undefined);
    onClose();
  };

  return (
    <div className="fixed inset-0 bg-black/50 z-50 flex items-center justify-center p-4" onClick={onClose}>
      <form
        onSubmit={handleSubmit}
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl w-full max-w-sm p-6 space-y-4 text-right"
        dir="rtl"
      >
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2 text-emerald-700">
            <UserPlus size={22} />
            <h2 className="text-lg font-bold">گفتگوی جدید</h2>
          </div>
          <button type="button" onClick={onClose} className="p-1.5 text-gray-400 hover:text-gray-700 rounded-full">
            <X size={20} />
          </button>
        </div>

        <p className="text-xs text-gray-500">شناسه ۸ رقمی مخاطب مورد نظر را وارد کنید تا گفتگو آغاز شود.</p>

        {error && <p className="text-xs text-red-600 bg-red-50 p-2.5 rounded-lg">{error}</p>}

        <div>
          <label className="block text-sm font-medium text-gray-700 mb-1">شناسه ۸ رقمی</label>
          <input
            type="text"
            inputMode="numeric"
            maxLength={8}
            autoFocus
            value={targetId}
            onChange={(e) => {
              setTargetId(e.target.value.replace(/\D/g, ''));
              setError('');
            }}
            placeholder="مثلا: 12345678"
            className="w-full px-4 py-2.5 rounded-xl border border-gray-300 focus:ring-2 focus:ring-emerald-500 outline-none font-mono"
          />
        </div>

        <div>
          <label className="block text-sm font-medium text-gray-700 mb-1">نام نمایشی (اختیاری)</label>
          <input
            type="text"
            value={targetName}
            onChange={(e) => setTargetName(e.target.value)}
            placeholder="مثلا: رضا کریمی"
            className="w-full px-4 py-2.5 rounded-xl border border-gray-300 focus:ring-2 focus:ring-emerald-500 outline-none"
          />
        </div>

        <button
          type="submit"
          className="w-full bg-emerald-600 hover:bg-emerald-700 text-white py-2.5 rounded-xl font-bold transition"
        >
          شروع گفتگو
        </button>
      </form>
    </div>
  );
};

export const NewGroupModal: React.FC<{
  contacts: Contact[];
  onClose: () => void;
  onCreateGroup: (name: string, memberIds: string[]) => void;
}> = ({ contacts, onClose, onCreateGroup }) => {
  const [groupName, setGroupName] = useState('');
  const [selectedIds, setSelectedIds] = useState<string[]>([]);
  const [error, setError] = useState('');

  const availableContacts = contacts.filter((c) => !c.isGroup);

  const toggleMember = (id: string) => {
    setSelectedIds((prev) => (prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id]));
    setError('');
  };

  const handleCreate = (e: React.FormEvent) => {
    e.preventDefault();
    if (!groupName.trim()) {
      setError('لطفاً نام گروه را وارد کنید.');
      return;
    }
    if (selectedIds.length === 0) {
      setError('حداقل یک عضو برای گروه انتخاب کنید.');
      return;
    }
    onCreateGroup(groupName.trim(), selectedIds);
    onClose();
  };

  return (
    <div className="fixed inset-0 bg-black/50 z-50 flex items-center justify-center p-4" onClick={onClose}>
      <form
        onSubmit={handleCreate}
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl w-full max-w-sm max-h-[85dvh] flex flex-col p-5 space-y-4 text-right"
        dir="rtl"
      >
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2 text-emerald-700">
            <Users size={22} />
            <h2 className="text-lg font-bold">گروه جدید</h2>
          </div>
          <button type="button" onClick={onClose} className="p-1.5 text-gray-400 hover:text-gray-700 rounded-full">
            <X size={20} />
          </button>
        </div>

        {error && <p className="text-xs text-red-600 bg-red-50 p-2.5 rounded-lg">{error}</p>}

        <input
          type="text"
          value={groupName}
          onChange={(e) => {
            setGroupName(e.target.value);
            setError('');
          }}
          placeholder="نام گروه را وارد کنید..."
          className="w-full px-4 py-2.5 rounded-xl border border-gray-300 focus:ring-2 focus:ring-emerald-500 outline-none"
        />

        <div className="flex-1 overflow-y-auto divide-y divide-gray-100 max-h-56">
          {availableContacts.map((c) => {
            const isSelected = selectedIds.includes(c.id);
            return (
              <button
                type="button"
                key={c.id}
                onClick={() => toggleMember(c.id)}
                className="w-full flex items-center gap-3 p-2.5 hover:bg-gray-50 rounded-xl transition text-right"
              >
                <img src={c.avatar} className="w-10 h-10 rounded-full object-cover" alt="" />
                <div className="flex-1 min-w-0">
                  <p className="font-bold text-sm text-gray-800 truncate">{c.name}</p>
                  <p className="text-xs text-gray-400 font-mono">{c.id1}</p>
                </div>
                <div
                  className={`w-6 h-6 rounded-full border-2 flex items-center justify-center transition ${
                    isSelected ? 'bg-emerald-600 border-emerald-600 text-white' : 'border-gray-300'
                  }`}
                >
                  {isSelected && <Check size={14} />}
                </div>
              </button>
            );
          })}
        </div>

        <button
          type="submit"
          className="w-full bg-emerald-600 hover:bg-emerald-700 text-white py-2.5 rounded-xl font-bold transition"
        >
          ساخت گروه ({selectedIds.length} عضو)
        </button>
      </form>
    </div>
  );
};

export const StarredMessagesModal: React.FC<{
  contacts: Contact[];
  messages: Record<string, Message[]>;
  onClose: () => void;
  onSelectChat: (contact: Contact) => void;
  onToggleStar: (contactId: string, messageId: string) => void;
}> = ({ contacts, messages, onClose, onSelectChat, onToggleStar }) => {
  const starredItems: { contact: Contact; message: Message }[] = [];
  for (const contact of contacts) {
    const list = messages[contact.id] || [];
    for (const msg of list) {
      if (msg.starred) {
        starredItems.push({ contact, message: msg });
      }
    }
  }
  starredItems.sort((a, b) => b.message.timestamp - a.message.timestamp);

  return (
    <div className="fixed inset-0 bg-black/50 z-50 flex items-center justify-center p-4" onClick={onClose}>
      <div
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl w-full max-w-md max-h-[85dvh] flex flex-col overflow-hidden text-right"
        dir="rtl"
      >
        <div className="bg-[#075E54] text-white p-4 flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Star size={20} className="fill-yellow-400 text-yellow-400" />
            <h2 className="font-bold">پیام‌های ستاره‌دار</h2>
          </div>
          <button type="button" onClick={onClose} className="p-1 hover:bg-emerald-800 rounded-full">
            <X size={20} />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto p-4 space-y-3 bg-gray-50">
          {starredItems.length === 0 ? (
            <div className="text-center py-12 text-gray-400 space-y-2">
              <Star size={36} className="mx-auto opacity-40" />
              <p className="text-sm">هنوز هیچ پیامی را ستاره‌دار نکرده‌اید.</p>
              <p className="text-xs">روی هر پیام در گفتگو بزنید و گزینه ستاره را انتخاب کنید.</p>
            </div>
          ) : (
            starredItems.map(({ contact, message }) => (
              <div
                key={message.id}
                onClick={() => {
                  onSelectChat(contact);
                  onClose();
                }}
                className="bg-white p-3 rounded-xl shadow-sm border border-gray-100 cursor-pointer hover:border-emerald-300 transition space-y-1.5"
              >
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2">
                    <img src={contact.avatar} className="w-6 h-6 rounded-full object-cover" alt="" />
                    <span className="text-xs font-bold text-emerald-700">{contact.name}</span>
                  </div>
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      onToggleStar(contact.id, message.id);
                    }}
                    className="p-1 text-yellow-500 hover:bg-gray-100 rounded-full"
                    aria-label="حذف ستاره"
                  >
                    <Star size={16} className="fill-yellow-400" />
                  </button>
                </div>
                <p className="text-sm text-gray-800">{message.text || message.attachment?.name}</p>
              </div>
            ))
          )}
        </div>
      </div>
    </div>
  );
};

export const AccountModal: React.FC<{
  user: UserProfile;
  onClose: () => void;
  onSave: (updated: UserProfile) => void;
  onCopy: (text: string, label: string) => void;
}> = ({ user, onClose, onSave, onCopy }) => {
  const [firstName, setFirstName] = useState(user.firstName);
  const [lastName, setLastName] = useState(user.lastName);
  const [avatar, setAvatar] = useState(user.avatar);
  const [showPwd, setShowPwd] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);

  const handleAvatarChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === 'string') {
        setAvatar(reader.result);
      }
    };
    reader.readAsDataURL(file);
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!firstName.trim() || !lastName.trim()) return;
    onSave({
      ...user,
      firstName: firstName.trim(),
      lastName: lastName.trim(),
      avatar,
    });
    onClose();
  };

  return (
    <div className="fixed inset-0 bg-black/50 z-50 flex items-center justify-center p-4" onClick={onClose}>
      <form
        onSubmit={handleSubmit}
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl w-full max-w-md max-h-[90dvh] overflow-y-auto p-6 space-y-5 text-right"
        dir="rtl"
      >
        <div className="flex items-center justify-between">
          <h2 className="text-lg font-bold text-gray-800">حساب کاربری</h2>
          <button type="button" onClick={onClose} className="p-1.5 text-gray-400 hover:text-gray-700 rounded-full">
            <X size={20} />
          </button>
        </div>

        <div className="flex flex-col items-center gap-2">
          <div className="relative">
            <img src={avatar} className="w-24 h-24 rounded-full object-cover border-2 border-emerald-500" alt="" />
            <button
              type="button"
              onClick={() => fileRef.current?.click()}
              className="absolute bottom-0 left-0 bg-emerald-600 text-white p-2 rounded-full shadow hover:bg-emerald-700 transition"
              aria-label="تغییر تصویر پروفایل"
            >
              <Camera size={16} />
            </button>
            <input ref={fileRef} type="file" accept="image/*" className="hidden" onChange={handleAvatarChange} />
          </div>
        </div>

        <div className="grid grid-cols-2 gap-3">
          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">نام</label>
            <input
              type="text"
              value={firstName}
              onChange={(e) => setFirstName(e.target.value)}
              className="w-full px-3 py-2 rounded-xl border border-gray-300 outline-none focus:ring-2 focus:ring-emerald-500 text-sm"
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">نام خانوادگی</label>
            <input
              type="text"
              value={lastName}
              onChange={(e) => setLastName(e.target.value)}
              className="w-full px-3 py-2 rounded-xl border border-gray-300 outline-none focus:ring-2 focus:ring-emerald-500 text-sm"
            />
          </div>
        </div>

        <div className="bg-gray-50 p-4 rounded-xl space-y-3 border border-gray-200">
          <div className="flex items-center justify-between">
            <div>
              <p className="text-xs text-gray-500">شناسه اول</p>
              <p className="font-mono font-bold text-emerald-700">{user.id1}</p>
            </div>
            <button type="button" onClick={() => onCopy(user.id1, 'شناسه اول')} className="p-2 text-gray-500 hover:text-emerald-700">
              <Copy size={16} />
            </button>
          </div>
          <div className="flex items-center justify-between border-t pt-2">
            <div>
              <p className="text-xs text-gray-500">شناسه دوم</p>
              <p className="font-mono font-bold text-emerald-700">{user.id2}</p>
            </div>
            <button type="button" onClick={() => onCopy(user.id2, 'شناسه دوم')} className="p-2 text-gray-500 hover:text-emerald-700">
              <Copy size={16} />
            </button>
          </div>
          <div className="flex items-center justify-between border-t pt-2">
            <div>
              <p className="text-xs text-gray-500">رمز عبور ۱۲ رقمی</p>
              <p className="font-mono font-bold text-emerald-700">
                {showPwd ? user.password : '••••••••••••'}
              </p>
            </div>
            <div className="flex items-center gap-1">
              <button type="button" onClick={() => setShowPwd((p) => !p)} className="p-2 text-gray-500 hover:text-emerald-700">
                {showPwd ? <EyeOff size={16} /> : <Eye size={16} />}
              </button>
              <button type="button" onClick={() => onCopy(user.password, 'رمز عبور')} className="p-2 text-gray-500 hover:text-emerald-700">
                <Copy size={16} />
              </button>
            </div>
          </div>
        </div>

        <button
          type="submit"
          disabled={!firstName.trim() || !lastName.trim()}
          className="w-full bg-emerald-600 hover:bg-emerald-700 text-white py-2.5 rounded-xl font-bold transition disabled:opacity-50"
        >
          ذخیره تغییرات
        </button>
      </form>
    </div>
  );
};

export const PrivacyModal: React.FC<{
  settings: PrivacySettings;
  onUpdate: (next: PrivacySettings) => void;
  onClearAllChats: () => void;
  onClose: () => void;
}> = ({ settings, onUpdate, onClearAllChats, onClose }) => {
  const [confirmClearAll, setConfirmClearAll] = useState(false);

  return (
    <div className="fixed inset-0 bg-black/50 z-50 flex items-center justify-center p-4" onClick={onClose}>
      <div
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl w-full max-w-sm p-6 space-y-5 text-right"
        dir="rtl"
      >
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2 text-emerald-700">
            <Shield size={22} />
            <h2 className="text-lg font-bold">حریم خصوصی و امنیت</h2>
          </div>
          <button type="button" onClick={onClose} className="p-1.5 text-gray-400 hover:text-gray-700 rounded-full">
            <X size={20} />
          </button>
        </div>

        <div className="space-y-4">
          <label className="flex items-center justify-between gap-3 cursor-pointer">
            <div>
              <p className="font-bold text-sm text-gray-800">رسید خواندن پیام (تیک آبی)</p>
              <p className="text-xs text-gray-500">نمایش تیک آبی برای پیام‌های خوانده شده</p>
            </div>
            <input
              type="checkbox"
              checked={settings.readReceipts}
              onChange={(e) => onUpdate({ ...settings, readReceipts: e.target.checked })}
              className="w-5 h-5 accent-emerald-600"
            />
          </label>

          <label className="flex items-center justify-between gap-3 cursor-pointer">
            <div>
              <p className="font-bold text-sm text-gray-800">نمایش وضعیت آنلاین</p>
              <p className="text-xs text-gray-500">نمایش آنلاین بودن یا آخرین بازدید</p>
            </div>
            <input
              type="checkbox"
              checked={settings.showLastSeen}
              onChange={(e) => onUpdate({ ...settings, showLastSeen: e.target.checked })}
              className="w-5 h-5 accent-emerald-600"
            />
          </label>
        </div>

        <div className="border-t pt-4">
          {!confirmClearAll ? (
            <button
              type="button"
              onClick={() => setConfirmClearAll(true)}
              className="w-full py-2.5 px-4 rounded-xl border border-red-200 text-red-600 font-bold text-sm hover:bg-red-50 transition flex items-center justify-center gap-2"
            >
              <Trash2 size={16} /> پاک کردن تمام گفتگوها
            </button>
          ) : (
            <div className="bg-red-50 p-3 rounded-xl space-y-2">
              <p className="text-xs text-red-700 font-bold">آیا مطمئن هستید؟ همه پیام‌ها حذف می‌شوند.</p>
              <div className="flex gap-2">
                <button
                  type="button"
                  onClick={() => {
                    onClearAllChats();
                    setConfirmClearAll(false);
                    onClose();
                  }}
                  className="flex-1 bg-red-600 text-white py-1.5 rounded-lg text-xs font-bold"
                >
                  حذف همه
                </button>
                <button
                  type="button"
                  onClick={() => setConfirmClearAll(false)}
                  className="flex-1 bg-white border py-1.5 rounded-lg text-xs"
                >
                  انصراف
                </button>
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};

const STATUS_COLORS = ['#075E54', '#128C7E', '#1E3A8A', '#7C3AED', '#BE123C', '#374151'];

export const StatusComposerModal: React.FC<{
  onClose: () => void;
  onPublish: (payload: { text?: string; imageUrl?: string; bgColor?: string }) => void;
}> = ({ onClose, onPublish }) => {
  const [text, setText] = useState('');
  const [bgColor, setBgColor] = useState(STATUS_COLORS[0]);
  const [imageUrl, setImageUrl] = useState<string | undefined>(undefined);
  const fileRef = useRef<HTMLInputElement>(null);

  const handleImageSelect = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === 'string') {
        setImageUrl(reader.result);
      }
    };
    reader.readAsDataURL(file);
  };

  const handleSubmit = () => {
    if (!text.trim() && !imageUrl) return;
    onPublish({
      text: text.trim() || undefined,
      imageUrl,
      bgColor,
    });
    onClose();
  };

  return (
    <div
      className="fixed inset-0 z-50 flex flex-col text-white"
      style={{ backgroundColor: imageUrl ? '#111827' : bgColor }}
      dir="rtl"
    >
      <div className="p-4 flex items-center justify-between">
        <button type="button" onClick={onClose} className="p-2 bg-black/20 rounded-full">
          <X size={22} />
        </button>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => fileRef.current?.click()}
            className="p-2 bg-black/20 rounded-full flex items-center gap-1 text-xs px-3"
          >
            <ImageIcon size={18} />
            <span>تصویر</span>
          </button>
          <input ref={fileRef} type="file" accept="image/*" className="hidden" onChange={handleImageSelect} />
          {!imageUrl && (
            <div className="flex gap-1.5">
              {STATUS_COLORS.map((c) => (
                <button
                  type="button"
                  key={c}
                  onClick={() => setBgColor(c)}
                  className={`w-6 h-6 rounded-full border-2 ${bgColor === c ? 'border-white scale-110' : 'border-white/40'}`}
                  style={{ backgroundColor: c }}
                  aria-label="انتخاب رنگ"
                />
              ))}
            </div>
          )}
        </div>
      </div>

      <div className="flex-1 flex flex-col items-center justify-center p-6 gap-4 overflow-y-auto">
        {imageUrl && (
          <div className="relative max-h-[55dvh]">
            <img src={imageUrl} className="max-h-[55dvh] rounded-xl object-contain" alt="" />
            <button
              type="button"
              onClick={() => setImageUrl(undefined)}
              className="absolute top-2 right-2 bg-black/60 p-1.5 rounded-full text-white"
            >
              <X size={16} />
            </button>
          </div>
        )}
        <textarea
          value={text}
          onChange={(e) => setText(e.target.value)}
          placeholder="وضعیت خود را بنویسید..."
          rows={3}
          className="w-full max-w-md bg-transparent text-center text-white placeholder:text-white/60 text-xl font-bold outline-none resize-none"
        />
      </div>

      <div className="p-4 flex justify-end">
        <button
          type="button"
          onClick={handleSubmit}
          disabled={!text.trim() && !imageUrl}
          className="bg-emerald-500 hover:bg-emerald-400 disabled:opacity-40 text-white px-6 py-3 rounded-full font-bold flex items-center gap-2 shadow-lg"
        >
          <Send size={18} className="rotate-180" /> انتشار وضعیت
        </button>
      </div>
    </div>
  );
};

export const StatusViewerModal: React.FC<{
  status: StatusItem;
  isOwn: boolean;
  onClose: () => void;
  onDelete?: (id: string) => void;
  onReply?: (status: StatusItem, replyText: string) => void;
}> = ({ status, isOwn, onClose, onDelete, onReply }) => {
  const [reply, setReply] = useState('');

  const handleSendReply = (e: React.FormEvent) => {
    e.preventDefault();
    if (!reply.trim() || !onReply) return;
    onReply(status, reply.trim());
    setReply('');
    onClose();
  };

  return (
    <div
      className="fixed inset-0 z-50 flex flex-col text-white"
      style={{ backgroundColor: status.imageUrl ? '#000' : status.bgColor || '#075E54' }}
      dir="rtl"
    >
      <div className="p-4 bg-gradient-to-b from-black/50 to-transparent space-y-3">
        <div className="h-1 bg-white/30 rounded-full overflow-hidden">
          <div className="h-full bg-white w-full" />
        </div>
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-3">
            <img src={status.userAvatar} className="w-10 h-10 rounded-full object-cover border border-white/50" alt="" />
            <div>
              <p className="font-bold text-sm">{status.userName}</p>
              <p className="text-[11px] text-white/75">
                {new Date(status.timestamp).toLocaleTimeString('fa-IR', { hour: '2-digit', minute: '2-digit' })}
              </p>
            </div>
          </div>
          <div className="flex items-center gap-2">
            {isOwn && onDelete && (
              <button
                type="button"
                onClick={() => {
                  onDelete(status.id);
                  onClose();
                }}
                className="p-2 bg-black/30 hover:bg-red-600 rounded-full transition"
                aria-label="حذف وضعیت"
              >
                <Trash2 size={18} />
              </button>
            )}
            <button type="button" onClick={onClose} className="p-2 bg-black/30 rounded-full">
              <X size={20} />
            </button>
          </div>
        </div>
      </div>

      <div className="flex-1 flex flex-col items-center justify-center p-6 gap-4 overflow-y-auto">
        {status.imageUrl && <img src={status.imageUrl} className="max-h-[65dvh] rounded-xl object-contain" alt="" />}
        {status.text && <p className="text-xl font-bold text-center max-w-md leading-relaxed">{status.text}</p>}
      </div>

      {!isOwn && onReply && (
        <form onSubmit={handleSendReply} className="p-4 bg-black/40 flex items-center gap-2">
          <input
            type="text"
            value={reply}
            onChange={(e) => setReply(e.target.value)}
            placeholder="پاسخ به وضعیت..."
            className="flex-1 bg-white/15 text-white placeholder:text-white/60 rounded-full px-4 py-2.5 outline-none text-sm"
          />
          <button type="submit" className="bg-emerald-600 p-2.5 rounded-full text-white">
            <Send size={18} className="rotate-180" />
          </button>
        </form>
      )}
    </div>
  );
};

export const CallModal: React.FC<{
  contact: Contact;
  initialType: 'voice' | 'video';
  onEndCall: (record: Omit<CallRecord, 'id'>) => void;
}> = ({ contact, initialType, onEndCall }) => {
  const [seconds, setSeconds] = useState(0);
  const [connected, setConnected] = useState(false);
  const [muted, setMuted] = useState(false);
  const [speaker, setSpeaker] = useState(true);
  const [videoOn, setVideoOn] = useState(initialType === 'video');
  const [micStatus, setMicStatus] = useState<'checking' | 'granted' | 'unavailable'>('checking');
  const streamRef = useRef<MediaStream | null>(null);

  useEffect(() => {
    let active = true;
    const connectTimer = setTimeout(() => {
      if (active) setConnected(true);
    }, 1400);

    if (navigator.mediaDevices?.getUserMedia) {
      navigator.mediaDevices
        .getUserMedia({ audio: true, video: initialType === 'video' })
        .then((stream) => {
          if (!active) {
            stream.getTracks().forEach((t) => t.stop());
            return;
          }
          streamRef.current = stream;
          setMicStatus('granted');
        })
        .catch(() => {
          if (active) setMicStatus('unavailable');
        });
    } else {
      setMicStatus('unavailable');
    }

    return () => {
      active = false;
      clearTimeout(connectTimer);
      if (streamRef.current) {
        streamRef.current.getTracks().forEach((t) => t.stop());
      }
    };
  }, [initialType]);

  useEffect(() => {
    if (!connected) return;
    const interval = setInterval(() => {
      setSeconds((s) => s + 1);
    }, 1000);
    return () => clearInterval(interval);
  }, [connected]);

  useEffect(() => {
    if (streamRef.current) {
      streamRef.current.getAudioTracks().forEach((t) => {
        t.enabled = !muted;
      });
    }
  }, [muted]);

  const formatDuration = (total: number) => {
    const m = Math.floor(total / 60).toString().padStart(2, '0');
    const s = (total % 60).toString().padStart(2, '0');
    return `${m}:${s}`;
  };

  const handleHangUp = () => {
    if (streamRef.current) {
      streamRef.current.getTracks().forEach((t) => t.stop());
    }
    onEndCall({
      contactId: contact.id,
      contactName: contact.name,
      contactAvatar: contact.avatar,
      type: videoOn ? 'video' : 'voice',
      direction: 'outgoing',
      timestamp: Date.now(),
      durationSeconds: connected ? seconds : 0,
    });
  };

  return (
    <div className="fixed inset-0 z-50 bg-[#0b1f1c] text-white flex flex-col justify-between p-6" dir="rtl">
      <div className="flex flex-col items-center mt-10 space-y-3 text-center">
        <p className="text-emerald-300 text-xs">
          {videoOn ? 'تماس تصویری زِورالی' : 'تماس صوتی زِورالی'}
        </p>
        <img
          src={contact.avatar}
          className="w-28 h-28 rounded-full object-cover border-4 border-emerald-500/40 shadow-xl"
          alt={contact.name}
        />
        <h2 className="text-2xl font-bold">{contact.name}</h2>
        <p className="text-sm text-emerald-100 font-mono">
          {connected ? formatDuration(seconds) : 'در حال برقراری تماس...'}
        </p>
        {micStatus === 'unavailable' && (
          <p className="text-[11px] text-amber-300/90 bg-white/5 px-3 py-1 rounded-full">
            دسترسی به میکروفون در مرورگر محدود است (حالت شبیه‌سازی تماس فعال)
          </p>
        )}
      </div>

      <div className="bg-white/10 backdrop-blur rounded-3xl p-4 flex items-center justify-around max-w-sm w-full mx-auto mb-6">
        <button
          type="button"
          onClick={() => setSpeaker((s) => !s)}
          className={`p-3.5 rounded-full transition ${speaker ? 'bg-white/20' : 'bg-transparent text-white/60'}`}
          aria-label="بلندگو"
        >
          {speaker ? <Volume2 size={22} /> : <VolumeX size={22} />}
        </button>

        <button
          type="button"
          onClick={() => setVideoOn((v) => !v)}
          className={`p-3.5 rounded-full transition ${videoOn ? 'bg-white/20' : 'bg-transparent text-white/60'}`}
          aria-label="دوربین"
        >
          {videoOn ? <Video size={22} /> : <VideoOff size={22} />}
        </button>

        <button
          type="button"
          onClick={() => setMuted((m) => !m)}
          className={`p-3.5 rounded-full transition ${muted ? 'bg-white text-gray-900' : 'bg-white/20'}`}
          aria-label="قطع میکروفون"
        >
          {muted ? <MicOff size={22} /> : <Mic size={22} />}
        </button>

        <button
          type="button"
          onClick={handleHangUp}
          className="p-3.5 rounded-full bg-red-600 hover:bg-red-700 text-white shadow-lg transition"
          aria-label="پایان تماس"
        >
          <PhoneOff size={22} />
        </button>
      </div>
    </div>
  );
};
