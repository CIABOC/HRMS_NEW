import { createContext, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import type { Named } from './api';

export type Lang = 'en' | 'si' | 'ta';

/**
 * English text is the key; anything without a translation falls back to English.
 * The Sinhala and Tamil wording must be reviewed by CIABOC before use.
 */
const words: Record<string, [si: string, ta: string]> = {
  'Overview': ['සමස්ත දසුන', 'மேலோட்டம்'],
  'Organization chart': ['සංවිධාන සටහන', 'நிறுவன அமைப்பு வரைபடம்'],
  'Establishment posts': ['අනුමත තනතුරු', 'அங்கீகரிக்கப்பட்ட பதவிகள்'],
  'Cadre': ['කාර්ය මණ්ඩල සංඛ්‍යාව', 'ஆளணி'],
  'Approvals': ['අනුමැතීන්', 'ஒப்புதல்கள்'],
  'Employees': ['සේවකයින්', 'ஊழியர்கள்'],
  'Reference data': ['යොමු දත්ත', 'குறிப்புத் தரவு'],
  'Users': ['පරිශීලකයින්', 'பயனர்கள்'],
  'Audit trail': ['විගණන සටහන', 'தணிக்கைப் பதிவு'],
  'Sign in': ['පුරන්න', 'உள்நுழைக'],
  'Sign out': ['වරන්න', 'வெளியேறுக'],
  'Username': ['පරිශීලක නාමය', 'பயனர் பெயர்'],
  'Password': ['මුරපදය', 'கடவுச்சொல்'],
  'Change password': ['මුරපදය වෙනස් කරන්න', 'கடவுச்சொல்லை மாற்றுக'],
  'Language': ['භාෂාව', 'மொழி'],
  'Organization structure': ['සංවිධාන ව්‍යුහය', 'நிறுவன அமைப்பு'],
  'Position categories': ['තනතුරු කාණ්ඩ', 'பதவி வகைகள்'],
  'Uncategorized': ['කාණ්ඩගත නොකළ', 'வகைப்படுத்தப்படாதவை'],
  'New unit': ['නව ඒකකය', 'புதிய அலகு'],
  'New category': ['නව කාණ්ඩය', 'புதிய வகை'],
  'Save draft': ['කෙටුම්පත සුරකින්න', 'வரைவைச் சேமிக்க'],
  'Submit for approval': ['අනුමැතියට ඉදිරිපත් කරන්න', 'ஒப்புதலுக்குச் சமர்ப்பிக்க'],
  'Discard': ['ඉවත දමන්න', 'நிராகரித்து நீக்குக'],
  'Approve': ['අනුමත කරන්න', 'ஒப்புதல் அளிக்க'],
  'Reject': ['ප්‍රතික්ෂේප කරන්න', 'நிராகரிக்க'],
  'Return for correction': ['නිවැරදි කිරීමට ආපසු යවන්න', 'திருத்தத்திற்குத் திருப்புக'],
  'Save': ['සුරකින්න', 'சேமிக்க'],
  'Cancel': ['අවලංගු කරන්න', 'ரத்து செய்க'],
  'Close': ['වසන්න', 'மூடுக'],
  'Edit': ['සංස්කරණය', 'திருத்துக'],
  'Add': ['එක් කරන්න', 'சேர்க்க'],
  'Undo': ['අහෝසි කරන්න', 'செயல்தவிர்க்க'],
  'Search': ['සොයන්න', 'தேடுக'],
  'Export CSV': ['CSV අපනයනය', 'CSV ஏற்றுமதி'],
  'As of': ['දිනට', 'திகதியன்று'],
  'Effective date': ['බලපැවැත්වෙන දිනය', 'அமுலுக்கு வரும் திகதி'],
  'Reason': ['හේතුව', 'காரணம்'],
  'Remarks': ['සටහන්', 'குறிப்புகள்'],
  'Status': ['තත්ත්වය', 'நிலை'],
  'Title': ['මාතෘකාව', 'தலைப்பு'],
  'Reference no.': ['යොමු අංකය', 'குறிப்பு இலக்கம்'],
  'Approving authority': ['අනුමත කරන බලධාරියා', 'ஒப்புதல் அதிகாரி'],
  'Supporting documents': ['ආධාරක ලේඛන', 'ஆதார ஆவணங்கள்'],
  'History': ['ඉතිහාසය', 'வரலாறு'],
  'Unit': ['ඒකකය', 'அலகு'],
  'Division': ['අංශය', 'பிரிவு'],
  'Designation': ['තනතුරු නාමය', 'பதவிப்பெயர்'],
  'Grade': ['ශ්‍රේණිය', 'தரம்'],
  'Post': ['තනතුර', 'பதவி'],
  'Holder': ['දරන්නා', 'பதவி வகிப்பவர்'],
  'Reports to': ['වාර්තා කරන්නේ', 'அறிக்கையிடும் பதவி'],
  'Approved': ['අනුමත', 'அங்கீகரிக்கப்பட்டது'],
  'Filled': ['පුරවා ඇති', 'நிரப்பப்பட்டது'],
  'Vacant': ['පුරප්පාඩු', 'வெற்றிடம்'],
  'Acting': ['වැඩ බලන', 'பதில்'],
  'Temporary': ['තාවකාලික', 'தற்காலிக'],
  'Frozen': ['අත්හිටවූ', 'முடக்கப்பட்டது'],
  'Abolished': ['අහෝසි කළ', 'ஒழிக்கப்பட்டது'],
  'Excess': ['අතිරික්ත', 'மேலதிகம்'],
  'Permanent': ['ස්ථිර', 'நிரந்தர'],
  'Cadre versus actual': ['අනුමත හා සත්‍ය සංඛ්‍යාව', 'ஆளணியும் உண்மை நிலையும்'],
  'Change requests': ['වෙනස් කිරීමේ ඉල්ලීම්', 'மாற்றக் கோரிக்கைகள்'],
  'New cadre change': ['නව සංඛ්‍යා වෙනසක්', 'புதிய ஆளணி மாற்றம்'],
  'Record posting': ['පත්කිරීම සටහන් කරන්න', 'பதவியமர்த்தலைப் பதிக'],
  'End posting': ['සේවය අවසන් කිරීම', 'பதவியமர்த்தலை முடிக்க'],
  'Employee': ['සේවකයා', 'ஊழியர்'],
  'Draft': ['කෙටුම්පත', 'வரைவு'],
  'Submitted': ['ඉදිරිපත් කළ', 'சமர்ப்பிக்கப்பட்டது'],
  'Returned': ['ආපසු එවූ', 'திருப்பப்பட்டது'],
  'Rejected': ['ප්‍රතික්ෂේප කළ', 'நிராகரிக்கப்பட்டது'],
  'Discarded': ['ඉවත දැමූ', 'கைவிடப்பட்டது'],
  'Waiting for approval': ['අනුමැතිය අපේක්ෂිත', 'ஒப்புதலுக்காகக் காத்திருப்பவை'],
  'Posts falling vacant': ['පුරප්පාඩු වීමට නියමිත තනතුරු', 'வெற்றிடமாகவுள்ள பதவிகள்'],
  'All': ['සියල්ල', 'அனைத்தும்'],
  'Name': ['නම', 'பெயர்'],
  'Code': ['කේතය', 'குறியீடு'],
  'Active': ['සක්‍රීය', 'செயலில்'],
  'Locations': ['ස්ථාන', 'இடங்கள்'],
  'Cost centres': ['පිරිවැය මධ්‍යස්ථාන', 'செலவு மையங்கள்'],
  'Grades': ['ශ්‍රේණි', 'தரங்கள்'],
  'Designations': ['තනතුරු නාම', 'பதவிப்பெயர்கள்'],
  'Unit types': ['ඒකක වර්ග', 'அலகு வகைகள்'],
  'Location': ['ස්ථානය', 'இடம்'],
  'Cost centre': ['පිරිවැය මධ්‍යස්ථානය', 'செலவு மையம்'],
};

const I18n = createContext<{ lang: Lang; setLang: (l: Lang) => void; t: (s: string) => string; nm: (n?: Named | null) => string }>(null!);
export const useI18n = () => useContext(I18n);

export function I18nProvider({ children }: { children: ReactNode }) {
  const [lang, setLang] = useState<Lang>(() => {
    const saved = localStorage.getItem('hrms.lang');
    return saved === 'si' || saved === 'ta' ? saved : 'en';
  });
  useEffect(() => {
    localStorage.setItem('hrms.lang', lang);
    document.documentElement.lang = lang;
  }, [lang]);
  const value = useMemo(() => ({
    lang,
    setLang,
    t: (s: string) => (lang === 'en' ? s : words[s]?.[lang === 'si' ? 0 : 1] ?? s),
    nm: (n?: Named | null) => (!n ? '' : (lang === 'si' ? n.nameSi : lang === 'ta' ? n.nameTa : null) ?? n.nameEn),
  }), [lang]);
  return <I18n.Provider value={value}>{children}</I18n.Provider>;
}
