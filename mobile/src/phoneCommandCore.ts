// Commands describe a requested destination, never an Android Intent, URL, or gesture.
export const PHONE_COMMAND_LIMIT = 160;
export const PHONE_REVIEW_MS = 12_000;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/u;
const PKG = /^[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*)*$/u;
const UNSAFE = /[\u0000-\u001f\u007f-\u009f\u061c\u200b-\u200f\u2028-\u202e\u2060-\u206f\ufeff]/u;

export type PickedApp = Readonly<{ id: string; label: string; packageName: string }>;
export type LaunchReview = Readonly<{ token: string; label: string; packageName: string }>;
export type PhoneCommand = Readonly<{ target: string; title: string; query?: string; effect: string; expectedLabel?: string; expectedPackage?: string }>;

const defs = [
  ['camera', 'Camera', 'Open the photo viewfinder. Arrow will not take a picture.', ['camera', 'कैमरा', 'कैमेरा']],
  ['video-camera', 'Video camera', 'Open the video viewfinder. Arrow will not record.', ['video camera', 'video mode', 'वीडियो कैमरा', 'वीडियो मोड']],
  ['settings', 'Settings', 'Open Android Settings. No settings will be changed.', ['settings', 'phone settings', 'सेटिंग्स', 'सेटिंग']],
  ['bluetooth-settings','Bluetooth settings','Open Bluetooth settings without inspecting or changing them.', ['bluetooth','bluetooth settings','ब्लूटूथ','ब्लूटूथ सेटिंग्स']],
  ['wifi-settings','Wi-Fi settings','Open Wi-Fi settings without changing networks.', ['wifi','wi-fi','wi fi','wifi settings','wi-fi settings','वाईफाई','वाई-फाई']],
  ['display-settings','Display settings','Open display settings without changing them.', ['display settings','डिस्प्ले सेटिंग्स']],
  ['battery-settings','Battery saver settings','Open battery saver settings without switching power modes.', ['battery saver','battery saver settings','बैटरी सेवर']],
  ['calculator', 'Calculator', 'Open the calculator; no numbers or keys will be entered.', ['calculator', 'कैलकुलेटर', 'कैलकुलेटर ऐप']],
  ['youtube', 'YouTube', 'Open YouTube. Arrow will not play or send anything.', ['youtube', 'you tube', 'यूट्यूब', 'यू ट्यूब']],
] as const;
const describe = (d: typeof defs[number]): PhoneCommand => ({ target: d[0], title: d[1], effect: d[2] });

function exactText(text: unknown): string {
  if (typeof text !== 'string' || text.length > PHONE_COMMAND_LIMIT || UNSAFE.test(text)) return '';
  return text.normalize('NFC').trim().toLowerCase().replace(/\s+/gu, ' ');
}

function value(raw: unknown, key: string): unknown {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null;
  const desc = Object.getOwnPropertyDescriptor(raw, key);
  return desc && 'value' in desc ? desc.value : null;
}
function validIdentity(raw: unknown): { label: string; packageName: string } | null {
  const label = value(raw, 'label'), packageName = value(raw, 'packageName');
  return typeof label === 'string' && !!label.trim() && label.length <= 100 && !UNSAFE.test(label)
    && typeof packageName === 'string' && packageName.length <= 255 && PKG.test(packageName)
    ? { label: label.trim(), packageName } : null;
}
export function pickedApp(raw: unknown): PickedApp | null {
  try {
    const identity = validIdentity(raw), id = value(raw, 'id');
    return identity && typeof id === 'string' && id.startsWith('picked:') && UUID.test(id.slice(7)) ? { ...identity, id } : null;
  } catch { return null; }
}

function requestedApp(input:unknown){
  let text = exactText(input);
  if (!text) return null;
  text = text.replace(/[.!।]$/u, '').trim();
  const en = /^(?:please )?(?:open|launch|start) (.+)$/u.exec(text);
  const hi = /^(.+?) (?:kholo|khol do|open karo|chalu karo|खोलो|खोल दो|खोलें|ओपन करो|चालू करो)$/u.exec(text);
  return en?.[1] ?? hi?.[1] ?? null;
}

// A proposed local picker filter, never a launch target or a package identifier.
export function appSearchDraft(input:unknown):string|null {
  const name=requestedApp(input);
  if(!name||name.length>48||!/^[\p{L}\p{N}][\p{L}\p{N}\p{M} +'-]*$/u.test(name))return null;
  if(/(?:^| )(and|then|send|type|tap|call|open|launch|delete|password|otp|aur|और|फिर)(?: |$)/u.test(name))return null;
  return phoneCommand(input)===null?name:null;
}

// Fail closed on narrative requests, chained actions, approximate app names and duplicate names.
export function phoneCommand(input: unknown, picked: PickedApp | null = null): PhoneCommand | null {
  const name=requestedApp(input);
  if(!name)return null;
  const built = defs.find(d => (d[3] as readonly string[]).includes(name));
  const saved = pickedApp(picked);
  if (saved && (name === 'my selected app' || name === 'chosen app' || name === 'selected app'
    || name === 'चुना हुआ ऐप' || name === 'मेरा चुना हुआ ऐप'
    || (name === exactText(saved.label) && !built))) {
    return { target: saved.id, title: saved.label, effect: 'Open the app you selected. Arrow sends no data or input.', expectedPackage: saved.packageName };
  }
  if (saved && (name === 'selected app settings' || name === 'selected app info' || name === 'चुने हुए ऐप की सेटिंग्स')) {
    return { target: 'app-info:' + saved.id.slice(7), title: 'App info for ' + saved.label,
      expectedPackage: saved.packageName, expectedLabel: 'App info: ' + saved.label, effect: 'Open Android’s App info page for ' + saved.packageName + '. No settings will be changed.' };
  }
  if (saved && built && name === exactText(saved.label)) {
    // Never guess between the user's chosen label and a built-in shortcut.
    return null;
  }
  return built ? describe(built) : null;
}

export const YOUTUBE_QUERY_LIMIT = 100;
// A search is a separate destination plus reviewed data, never a free-form URI.
function validQuery(query: unknown): query is string {
  if (typeof query !== 'string' || !query || query.length > YOUTUBE_QUERY_LIMIT || query.trim() !== query ||
    /[\p{Cc}\p{Cf}\p{Zl}\p{Zp}\ud800-\udfff]/u.test(query)) return false;
  return true;
}
export function chromeSearch(query: unknown): PhoneCommand | null {
  if (!validQuery(query)) return null;
  return { target: 'chrome-search', title: 'Chrome search', expectedPackage: 'com.android.chrome',
    query, effect: 'Open Google Search in Chrome. Google and Chrome may save these words to your account. Use only non-private search terms.' };
}
export function youtubeSearch(query: unknown): PhoneCommand | null {
  if (!validQuery(query)) return null;
  return { target: 'youtube-search', title: 'YouTube search', expectedPackage: 'com.google.android.youtube',
    query, effect: 'Open YouTube search results. YouTube may send these words to its servers or save them to your account. Arrow will not select or play a video.' };
}
// The user’s command composer / on-device final transcript can fill an editable draft.
// Even a successful match must not preview natively or launch without further taps.
export function spokenYouTubeDraft(input: unknown): string | null {
  if (typeof input !== 'string' || input.length > PHONE_COMMAND_LIMIT || UNSAFE.test(input)) return null;
  const text = input.trim();
  const english = /^(?:please )?search (?:youtube|you tube) for (.+)$/iu.exec(text);
  const hindi = /^(?:youtube|you tube|यूट्यूब|यू ट्यूब) (?:par|pe|पर|पे) (.+?) (?:search karo|सर्च करो|खोजो)$/iu.exec(text);
  const combined = /^(?:youtube|you tube|यूट्यूब|यू ट्यूब) (?:kholo aur|खोलो और) (.+?) (?:search karo|सर्च करो|खोजो)$/iu.exec(text);
  const open = /^open youtube and search (?:for )?(.+)$/iu.exec(text);
  const query = (english?.[1] ?? hindi?.[1] ?? combined?.[1] ?? open?.[1])?.trim();
  return youtubeSearch(query)?.query ?? null;
}
export function spokenChromeDraft(input: unknown): string | null {
  if (typeof input !== 'string' || input.length > PHONE_COMMAND_LIMIT || UNSAFE.test(input)) return null;
  const text = input.trim();
  const english = /^(?:please )?(?:search (?:in )?chrome for|open chrome and search(?: for)?) (.+)$/iu.exec(text);
  const hindi = /^(?:chrome|क्रोम) (?:mein|me|par|pe|में|पर|पे|kholo aur|खोलो और) (.+?) (?:search karo|सर्च करो|खोजो)$/iu.exec(text);
  return chromeSearch((english?.[1] ?? hindi?.[1])?.trim())?.query ?? null;
}

// Keep the name as a reminder for the user. It is never a contact ID or part of EXTRA_TEXT.
export type WhatsAppDraft = Readonly<{ contact: string; text: string }>;
export function whatsappDraft(input: unknown): WhatsAppDraft | null {
  if (typeof input !== 'string' || input.length > PHONE_COMMAND_LIMIT || UNSAFE.test(input)) return null;
  const line = input.trim().normalize('NFC');
  const match = /^(?:whatsapp|व्हाट्सएप|व्हाट्सऐप) (?:mein|me|par|में|पर) (.+?) (?:ko|को) (?:message draft karo|मैसेज ड्राफ्ट करो) (?:ki|कि) (.+)$/iu.exec(line)
    ?? /^draft (?:a )?whatsapp message to (.+?)(?:[:,] | saying )(.+)$/iu.exec(line);
  if (!match) return null;
  const contact = match[1].trim(), text = match[2].trim();
  if (!/^\p{L}[\p{L}\p{M} '-]{0,47}$/u.test(contact) || /(?:^| )(?:and|or|aur|और|या)(?: |$)/iu.test(contact)
      || !text || /[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]|\b(?:otp|password|passcode|cvv|pin|bearer)\b|पासवर्ड|ओटीपी|\p{N}{4,}/iu.test(text)) return null;
  return { contact, text };
}

// A spoken/typed instruction creates an inert draft, never a recipient resolution.
// The contact name is just a local reminder. Android's own picker chooses the actual number.
export type ContactHandoff = Readonly<{mode:'dial'|'sms'; text:string; contact:string}>;
export function contactHandoffDraft(input:unknown):ContactHandoff|null {
  if(typeof input!=='string'||input.length>PHONE_COMMAND_LIMIT||UNSAFE.test(input))return null;
  const line=input.trim().normalize('NFC');
  const dial=/^(?:open (?:the )?dialer for )(.+)$/iu.exec(line) ?? /^(.+?) (?:ka dialer kholo|का डायलर खोलो)$/iu.exec(line);
  const sms=/^draft (?:an? )?sms to (.+?) saying (.+)$/iu.exec(line) ??
    /^(.+?) (?:ko|को) (?:sms|एसएमएस) (?:draft karo|ड्राफ्ट करो) (?:ki|कि) (.+)$/iu.exec(line);
  if(!dial&&!sms)return null;
  const contact=(dial?.[1]??sms![1]).trim(), text=dial?'':sms![2].trim();
  if(!/^\p{L}[\p{L}\p{M} '-]{0,47}$/u.test(contact) ||
    /(?:^| )(?:and|or|then|aur|phir|send|call|और|या|फिर)(?: |$)/iu.test(contact))return null;
  if(sms && (!text || /[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]|\b(?:otp|password|passcode|cvv|pin|bearer)\b|पासवर्ड|ओटीपी|(?:\p{Nd}[ -]?){4,}|sk-|gh[pousr]_/iu.test(text)))return null;
  return Object.freeze({mode:dial?'dial':'sms',text,contact});
}


export type PlaceRouteDraft=Readonly<{mode:'route';origin:string;destination:string}>;
export function placeRouteDraft(input:unknown):PlaceRouteDraft|null {
  if(typeof input!=='string'||input.length>PHONE_COMMAND_LIMIT||UNSAFE.test(input))return null;
  const line=input.trim().normalize('NFC');
  const m=/^(?:show|preview) (?:directions|a route) from (.+?) to (.+)$/iu.exec(line) ??
    /^(.+?) (?:se|से) (.+?) (?:tak|तक) (?:rasta dikhao|raasta dikhao|रास्ता दिखाओ)$/iu.exec(line);
  if(!m)return null;
  const origin=m[1].trim(),destination=m[2].trim();
  const place=(s:string)=>s.length>=2&&s.length<=70&&/^[\p{L}\p{M}][\p{L}\p{M} ,'&()-]*$/u.test(s)&&
    !/(?:^| )(?:home|work|here|ghar|yahan|mera ghar|my location|my house|my office|current location|current position|where i am|meri location|to|मेरी लोकेशन|मेरी जगह|घर|यहाँ|यहां)(?: |$)/iu.test(s);
  return place(origin)&&place(destination)&&origin.toLowerCase()!==destination.toLowerCase()
    ?Object.freeze({mode:'route',origin,destination}):null;
}

export function previewToken(raw: unknown): string | null {
  try { const token = value(raw,'token'); return typeof token === 'string' && UUID.test(token) ? token : null; } catch { return null; }
}

export function launchReview(raw: unknown, expectedPackage?: string, expectedLabel?: string, expectedQuery?: string): LaunchReview | null {
  try {
    const token = value(raw, 'token'), identity = validIdentity(raw);
    const query = raw && typeof raw === 'object' ? Object.getOwnPropertyDescriptor(raw,'query') : undefined;
    if (expectedQuery !== undefined ? !query || !('value' in query) || query.value !== expectedQuery : !!query) return null;
    return typeof token === 'string' && UUID.test(token) && identity
      && (!expectedPackage || expectedPackage === identity.packageName) && (!expectedLabel || expectedLabel === identity.label) ? { token, ...identity } : null;
  } catch { return null; }
}

export type ReviewState = Readonly<{ revision: number } & (
  { phase: 'idle' | 'unavailable' | 'opening' | 'accepted' }
  | { phase: 'resolving'; command: PhoneCommand }
  | { phase: 'review'; command: PhoneCommand; preview: LaunchReview; opened: number }
)>;
type ReviewEvent = { type: 'invalidate' | 'focusLost' } | { type: 'prepare'; command: PhoneCommand }
  | { type: 'resolved'; revision: number; raw: unknown; now: number }
  | { type: 'confirm'; revision: number; now: number }
  | { type: 'finished'; revision: number; accepted: boolean };
export const EMPTY_REVIEW: ReviewState = { phase: 'idle', revision: 0 };
export function reviewStep(state: ReviewState, event: ReviewEvent): ReviewState {
  const revision = state.revision + 1;
  if (event.type === 'invalidate') return { phase: 'idle', revision };
  if (event.type === 'focusLost') {
    // Dispatching our confirmed Android intent naturally backgrounds Arrow. Only
    // keep the consumed, target-free acknowledgment, never reusable approval.
    return state.phase === 'opening' || state.phase === 'accepted' ? state : { phase: 'idle', revision };
  }
  if (event.type === 'prepare') return state.phase === 'opening' ? state : { phase: 'resolving', revision, command: event.command };
  if (!('revision' in event) || event.revision !== state.revision) return state;
  if (event.type === 'resolved' && state.phase === 'resolving') {
    const preview = launchReview(event.raw, state.command.expectedPackage, state.command.expectedLabel ?? state.command.title, state.command.query);
    return !preview || !Number.isFinite(event.now) || event.now < 0 ? { phase: 'unavailable', revision } :
      { phase: 'review', revision, command: state.command, preview, opened: event.now };
  }
  if (event.type === 'confirm' && state.phase === 'review') {
    if (!Number.isFinite(event.now) || event.now < state.opened || event.now >= state.opened + PHONE_REVIEW_MS)
      return { phase: 'unavailable', revision };
    return { phase: 'opening', revision }; // atomically consume the preview before crossing the bridge
  }
  if (event.type === 'finished' && state.phase === 'opening') return { phase: event.accepted ? 'accepted' : 'unavailable', revision };
  return state;
}
