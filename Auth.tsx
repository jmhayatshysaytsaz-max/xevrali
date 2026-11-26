import React, { useState } from 'react';
import { UserProfile, AppState } from '../types.ts';
import { User, CheckCircle, ArrowRight, LogIn, Copy, Check, Eye, EyeOff, AlertCircle } from 'lucide-react';

const ACCOUNTS_STORAGE_KEY = 'gap_chat_accounts';
const ACTIVE_USER_STORAGE_KEY = 'gap_chat_user';

export function saveAccountToStorage(user: UserProfile) {
  try {
    const raw = localStorage.getItem(ACCOUNTS_STORAGE_KEY);
    const accounts: UserProfile[] = raw ? JSON.parse(raw) : [];
    const idx = accounts.findIndex((a) => a.id1 === user.id1);
    if (idx >= 0) {
      accounts[idx] = user;
    } else {
      accounts.push(user);
    }
    localStorage.setItem(ACCOUNTS_STORAGE_KEY, JSON.stringify(accounts));
  } catch (e) {
    console.error('Failed to persist account:', e);
  }
}

interface AuthProps {
  onComplete: (user: UserProfile) => void;
  onNavigateLogin: () => void;
  currentState: AppState;
}

export const Registration: React.FC<AuthProps> = ({ onComplete, onNavigateLogin }) => {
  const [step, setStep] = useState<1 | 2>(1);
  const [firstName, setFirstName] = useState('');
  const [lastName, setLastName] = useState('');
  const [credentials, setCredentials] = useState<UserProfile | null>(null);
  const [copied, setCopied] = useState(false);

  const generateId = () => Math.floor(10000000 + Math.random() * 90000000).toString();
  const generatePassword = () => {
    const chars = '0123456789';
    let pwd = '';
    for (let i = 0; i < 12; i++) pwd += chars.charAt(Math.floor(Math.random() * chars.length));
    return pwd;
  };

  const handleNextStep = (e?: React.FormEvent) => {
    if (e) e.preventDefault();
    const trimmedFirst = firstName.trim();
    const trimmedLast = lastName.trim();
    if (trimmedFirst && trimmedLast) {
      const id1 = generateId();
      let id2 = generateId();
      while (id2 === id1) id2 = generateId();
      const newUser: UserProfile = {
        firstName: trimmedFirst,
        lastName: trimmedLast,
        id1,
        id2,
        password: generatePassword(),
        avatar: `https://picsum.photos/seed/${id1}/200`,
      };
      saveAccountToStorage(newUser);
      setCredentials(newUser);
      setStep(2);
    }
  };

  const handleCopyCredentials = async () => {
    if (!credentials) return;
    const text = `نام: ${credentials.firstName} ${credentials.lastName}\nشناسه اول: ${credentials.id1}\nشناسه دوم: ${credentials.id2}\nرمز عبور: ${credentials.password}`;
    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      const ta = document.createElement('textarea');
      ta.value = text;
      document.body.appendChild(ta);
      ta.select();
      document.execCommand('copy');
      document.body.removeChild(ta);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    }
  };

  if (step === 1) {
    return (
      <div className="min-h-[100dvh] bg-emerald-50 flex flex-col items-center justify-center p-4 sm:p-6 text-right" dir="rtl">
        <form onSubmit={handleNextStep} className="bg-white p-6 sm:p-8 rounded-2xl shadow-xl w-full max-w-md space-y-6">
          <div className="flex flex-col items-center">
            <div className="w-20 h-20 bg-emerald-600 rounded-full flex items-center justify-center mb-4 text-white">
              <User size={40} />
            </div>
            <h1 className="text-2xl font-bold text-gray-800">خوش آمدید به زِورالی</h1>
            <p className="text-gray-500">برای شروع نام خود را وارد کنید</p>
          </div>

          <div className="space-y-4">
            <div>
              <label className="block text-sm font-medium text-gray-700 mb-1">نام</label>
              <input
                type="text"
                value={firstName}
                onChange={(e) => setFirstName(e.target.value)}
                className="w-full px-4 py-3 rounded-lg border border-gray-300 focus:ring-2 focus:ring-emerald-500 outline-none transition"
                placeholder="مثلا: علی"
              />
            </div>
            <div>
              <label className="block text-sm font-medium text-gray-700 mb-1">نام خانوادگی</label>
              <input
                type="text"
                value={lastName}
                onChange={(e) => setLastName(e.target.value)}
                className="w-full px-4 py-3 rounded-lg border border-gray-300 focus:ring-2 focus:ring-emerald-500 outline-none transition"
                placeholder="مثلا: حسینی"
              />
            </div>
          </div>

          <button
            type="submit"
            disabled={!firstName.trim() || !lastName.trim()}
            className="w-full bg-emerald-600 hover:bg-emerald-700 text-white font-bold py-3 rounded-lg transition-all flex items-center justify-center gap-2 disabled:opacity-50"
          >
            بعدی <ArrowRight size={20} className="rotate-180" />
          </button>

          <button type="button" onClick={onNavigateLogin} className="w-full text-emerald-600 font-medium py-2 hover:underline">
            قبلاً ثبت‌نام کرده‌اید؟ ورود
          </button>
        </form>
      </div>
    );
  }

  return (
    <div className="min-h-[100dvh] bg-emerald-50 flex flex-col items-center justify-center p-4 sm:p-6 text-right" dir="rtl">
      <div className="bg-white p-6 sm:p-8 rounded-2xl shadow-xl w-full max-w-md space-y-6 animate-in fade-in zoom-in duration-300">
        <div className="flex flex-col items-center text-center">
          <div className="w-16 h-16 bg-emerald-100 text-emerald-600 rounded-full flex items-center justify-center mb-4">
            <CheckCircle size={32} />
          </div>
          <h1 className="text-2xl font-bold text-gray-800">حساب شما ساخته شد!</h1>
          <p className="text-red-500 text-sm mt-2 font-bold">مهم: این اطلاعات را یادداشت کنید. بدون این‌ها نمی‌توانید وارد شوید.</p>
        </div>

        <div className="space-y-4 bg-gray-50 p-4 rounded-xl border border-gray-200">
          <div className="flex justify-between items-center">
            <span className="text-gray-500 text-sm">شناسه اول (۸ رقمی):</span>
            <span className="font-mono text-lg font-bold tracking-widest">{credentials?.id1}</span>
          </div>
          <div className="flex justify-between items-center">
            <span className="text-gray-500 text-sm">شناسه دوم (۸ رقمی):</span>
            <span className="font-mono text-lg font-bold tracking-widest">{credentials?.id2}</span>
          </div>
          <div className="border-t border-gray-200 pt-2 flex justify-between items-center">
            <span className="text-gray-500 text-sm">رمز عبور (۱۲ رقمی):</span>
            <span className="font-mono text-lg font-bold tracking-widest text-emerald-700">{credentials?.password}</span>
          </div>
        </div>

        <button
          type="button"
          onClick={handleCopyCredentials}
          className="w-full border border-emerald-600 text-emerald-700 hover:bg-emerald-50 font-bold py-2.5 rounded-lg transition flex items-center justify-center gap-2 text-sm"
        >
          {copied ? <Check size={18} /> : <Copy size={18} />}
          {copied ? 'اطلاعات ورود کپی شد!' : 'کپی کردن اطلاعات ورود'}
        </button>

        <button
          type="button"
          onClick={() => credentials && onComplete(credentials)}
          className="w-full bg-emerald-600 hover:bg-emerald-700 text-white font-bold py-3 rounded-lg shadow-lg transform active:scale-95 transition"
        >
          ورود به برنامه
        </button>
      </div>
    </div>
  );
};

export const Login: React.FC<{ onLogin: (user: UserProfile) => void; onBack: () => void }> = ({ onLogin, onBack }) => {
  const [id, setId] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleLogin = (e?: React.FormEvent) => {
    if (e) e.preventDefault();
    const trimmedId = id.trim();
    const trimmedPwd = password.trim();

    if (!trimmedId || !trimmedPwd) {
      setError('لطفاً شناسه ۸ رقمی و رمز عبور ۱۲ رقمی را وارد کنید.');
      return;
    }

    try {
      const candidates: UserProfile[] = [];
      const rawAccounts = localStorage.getItem(ACCOUNTS_STORAGE_KEY);
      if (rawAccounts) {
        const parsed = JSON.parse(rawAccounts);
        if (Array.isArray(parsed)) candidates.push(...parsed);
      }
      const storedActive = localStorage.getItem(ACTIVE_USER_STORAGE_KEY);
      if (storedActive) {
        candidates.push(JSON.parse(storedActive));
      }

      const matched = candidates.find(
        (user) => (user.id1 === trimmedId || user.id2 === trimmedId) && user.password === trimmedPwd
      );

      if (matched) {
        localStorage.setItem(ACTIVE_USER_STORAGE_KEY, JSON.stringify(matched));
        setError(null);
        onLogin(matched);
        return;
      }

      if (candidates.length === 0) {
        setError('هنوز حسابی در این دستگاه ثبت نشده است. ابتدا ثبت‌نام کنید.');
      } else {
        setError('شناسه یا رمز عبور اشتباه است.');
      }
    } catch {
      setError('خطا در خواندن اطلاعات حساب کاربری.');
    }
  };

  return (
    <div className="min-h-[100dvh] bg-slate-50 flex flex-col items-center justify-center p-4 sm:p-6 text-right" dir="rtl">
      <form onSubmit={handleLogin} className="bg-white p-6 sm:p-8 rounded-2xl shadow-xl w-full max-w-md space-y-6">
        <div className="flex flex-col items-center">
          <div className="w-20 h-20 bg-emerald-600 rounded-full flex items-center justify-center mb-4 text-white">
            <LogIn size={40} />
          </div>
          <h1 className="text-2xl font-bold text-gray-800">ورود به زِورالی</h1>
        </div>

        {error && (
          <div className="bg-red-50 border border-red-200 text-red-700 px-4 py-3 rounded-xl text-sm flex items-center gap-2">
            <AlertCircle size={18} className="shrink-0" />
            <span>{error}</span>
          </div>
        )}

        <div className="space-y-4">
          <div>
            <label className="block text-sm font-medium text-gray-700 mb-1">شناسه (۸ رقمی)</label>
            <input
              type="text"
              inputMode="numeric"
              value={id}
              maxLength={8}
              onChange={(e) => {
                setId(e.target.value.replace(/\D/g, ''));
                if (error) setError(null);
              }}
              className="w-full px-4 py-3 rounded-lg border border-gray-300 outline-none focus:ring-2 focus:ring-emerald-500 font-mono"
              placeholder="مثلا: 12345678"
            />
          </div>
          <div>
            <label className="block text-sm font-medium text-gray-700 mb-1">رمز عبور (۱۲ رقمی)</label>
            <div className="relative">
              <input
                type={showPassword ? 'text' : 'password'}
                inputMode="numeric"
                value={password}
                maxLength={12}
                onChange={(e) => {
                  setPassword(e.target.value);
                  if (error) setError(null);
                }}
                className="w-full px-4 py-3 rounded-lg border border-gray-300 outline-none focus:ring-2 focus:ring-emerald-500 font-mono pl-11"
                placeholder="••••••••••••"
              />
              <button
                type="button"
                onClick={() => setShowPassword((prev) => !prev)}
                className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400 hover:text-gray-600 p-1"
                aria-label={showPassword ? 'مخفی کردن رمز' : 'نمایش رمز'}
              >
                {showPassword ? <EyeOff size={18} /> : <Eye size={18} />}
              </button>
            </div>
          </div>
        </div>

        <button
          type="submit"
          className="w-full bg-emerald-600 hover:bg-emerald-700 text-white font-bold py-3 rounded-lg transition"
        >
          ورود
        </button>
        <button type="button" onClick={onBack} className="w-full text-gray-500 font-medium py-2 hover:text-gray-700">
          بازگشت به ثبت‌نام
        </button>
      </form>
    </div>
  );
};
