import {validEnvelope,validRevision} from './memoryBackupCore.ts';
type Session = { access: string; refresh: string; email: string; expiresAt:number };
export type AccountConfig = { origin: string; publishableKey: string };

export function arrowAccountConfig(origin: string | undefined, key: string | undefined): AccountConfig | null {
  if (!origin || !key || !/^sb_publishable_[A-Za-z0-9_-]{16,128}$/.test(key)
    || !/^https:\/\/[a-z0-9]+\.supabase\.co\/?$/.test(origin)) return null;
  return { origin: new URL(origin).origin, publishableKey: key };
}

function token(value: unknown): value is string {
  return typeof value === 'string' && value.length >= 8 && value.length <= 8192
    && /^[A-Za-z0-9._-]+$/.test(value);
}
function parseSession(value: unknown): Session {
  const x = value as { expires_in?:unknown; access_token?: unknown; refresh_token?: unknown; user?: { email?: unknown } } | null;
  if (!token(x?.access_token) || !token(x?.refresh_token) || typeof x?.user?.email !== 'string'
    || !validEmail(x.user.email)) throw Error('Arrow could not verify the account reply.');
  return { access: x.access_token, refresh: x.refresh_token, email: x.user.email, expiresAt:typeof x.expires_in==='number' && Number.isFinite(x.expires_in) ? Date.now()+1000*Math.max(0,Math.min(86400,x.expires_in)) : 0 };
}
function validEmail(email: string): boolean {
  return email.length <= 254 && /^[^\s@\x00-\x1f\x7f]+@[^\s@\x00-\x1f\x7f]+\.[^\s@\x00-\x1f\x7f]+$/.test(email);
}
export type AccountProfile={display_name:string|null;locale:'en'|'hi'|'hinglish'|null};
function profileValue(value:unknown):AccountProfile{
  if(!value || typeof value!=='object' || !('display_name' in value) || !('locale' in value))
    throw Error('Invalid Arrow profile.');
  const {display_name,locale}=value;
  if (!(display_name===null || (typeof display_name==='string' && display_name===display_name.trim() &&
    display_name.length>0 && Array.from(display_name).length<=80 && !/[\x00-\x1f\x7f\u202a-\u202e\u2066-\u2069]/u.test(display_name)))
    || !(locale===null || locale==='en' || locale==='hi' || locale==='hinglish')) throw Error('Invalid Arrow profile.');
  return {display_name,locale};
}
type Store = {
  getItemAsync(key: string): Promise<string | null>;
  setItemAsync(key: string, value: string): Promise<void>;
  deleteItemAsync(key: string): Promise<void>;
};
class AuthStatus extends Error {
  readonly status: number;
  constructor(status: number) { super(status === 429 ? 'Too many attempts. Try again later.' : 'Arrow account request did not succeed.'); this.status = status; }
}
export function createArrowAccount(config: AccountConfig, store: Store, send: (input: string, init: RequestInit) => Promise<Pick<Response, 'ok' | 'status' | 'redirected' | 'json'>> = fetch) {
  if (!arrowAccountConfig(config.origin, config.publishableKey)) throw Error('Invalid Arrow account configuration.');
  const {origin, publishableKey} = config;
  const storageKey = 'arrow.account.refresh.' + new URL(origin).hostname;
  let session: Session | null = null;
  let pendingEmail = '';
  let busy = false;
  async function exclusive<T>(run: () => Promise<T>): Promise<T> {
    if (busy) throw Error('An account request is already in progress.');
    busy = true;
    try { return await run(); } finally { busy = false; }
  }
  async function request(path: string, body: object, access?: string, expectsSession = false, signal?: AbortSignal): Promise<Session | null> {
    const controller = new AbortController();
    if (signal?.aborted) throw Error('Account sign-in was cancelled.');
    const cancel = () => controller.abort();
    signal?.addEventListener('abort', cancel, {once: true});
    const timer = setTimeout(() => controller.abort(), 15_000);
    try {
      const response = await send(origin + '/auth/v1/' + path, {
        method: 'POST', credentials: 'omit', redirect: 'error', signal: controller.signal,
        headers: { apikey: publishableKey, 'Content-Type': 'application/json',
          ...(access ? { Authorization: 'Bearer ' + access } : {}) },
        body: JSON.stringify(body),
      });
      if (!response.ok || response.redirected) throw new AuthStatus(response.status);
      if (!expectsSession) return null;
      return parseSession(await response.json().catch(() => null));
    } catch (error) {
      if (error instanceof AuthStatus) throw error;
      throw Error('Arrow account service is temporarily unavailable.');
    } finally { clearTimeout(timer); signal?.removeEventListener('abort', cancel); }
  }
  async function accept(next: Session | null): Promise<string> {
    if (!next) throw Error('Arrow could not verify the account reply.');
    await store.setItemAsync(storageKey, next.refresh);
    session = next;
    return next.email;
  }
  async function profileRpc(name:'arrow_get_profile'|'arrow_edit_profile'|'arrow_erase_account'|'arrow_backup_get'|'arrow_backup_create'|'arrow_backup_delete',body:object){
    if (!session) throw Error('Sign in to your Arrow account first.');
    if(session.expiresAt>0 && session.expiresAt<=Date.now()+30000){
      const prior=session;
      const fresh=await request('token?grant_type=refresh_token',{refresh_token:prior.refresh},undefined,true);
      if(!fresh||fresh.email!==prior.email)throw Error('Account identity changed. Sign out and try again.');
      await accept(fresh);
    }
    const controller=new AbortController(), timer=setTimeout(()=>controller.abort(),15000);
    try{
      const reply=await send(origin+'/rest/v1/rpc/'+name,{method:'POST',credentials:'omit',redirect:'error',
        signal:controller.signal, headers:{apikey:publishableKey,Authorization:'Bearer '+session.access,
        'Content-Type':'application/json'},body:JSON.stringify(body)});
      if(reply.redirected||!reply.ok) throw Error('Failed');
      return await reply.json();
    }catch{
      if(name==='arrow_erase_account')throw Error('Deletion not confirmed. Check the account state. A new sign-in within five minutes is required.');
      throw Error('Profile request could not be verified. Check connectivity and sign in again if needed.');
    }finally{clearTimeout(timer);}
  }
  return {
    readBackup(){return exclusive(async()=>{
      const value:unknown=await profileRpc('arrow_backup_get',{});
      if(value===null)return null;
      if(typeof value!=='object'||!('revision' in value)||!validRevision(value.revision)||!('envelope' in value)||!validEnvelope(value.envelope))
        throw Error('Unsupported cloud backup.');
      return {revision:value.revision,envelope:value.envelope};
    });},
    createBackup(envelope:string){return exclusive(async()=>{
      if(!validEnvelope(envelope))throw Error('Invalid sealed snapshot.');
      const result:unknown=await profileRpc('arrow_backup_create',{sealed:envelope});
      if(!validRevision(result))throw Error('Upload was not confirmed. Check your backup before retrying.');
      return result;
    });},
    deleteBackup(revision:string){return exclusive(async()=>{
      if(!validRevision(revision)||await profileRpc('arrow_backup_delete',{expected:revision})!==true)
        throw Error('Could not verify deletion. Check the cloud snapshot again.');
    });},
    loadProfile(){return exclusive(async()=>profileValue(await profileRpc('arrow_get_profile',{})));},
    saveProfile(profile:AccountProfile){
      return exclusive(async()=>{
        const p=profileValue(profile);
        const saved=profileValue(await profileRpc('arrow_edit_profile',{display_label:p.display_name,preferred_locale:p.locale}));
        if(saved.display_name!==p.display_name||saved.locale!==p.locale)throw Error('Could not confirm this profile change.');
        return saved;
      });
    },
    exportProfile(){return exclusive(async()=>{
      const profile=profileValue(await profileRpc('arrow_get_profile',{}));
      return JSON.stringify({format:'arrow-account-profile-v1',email:session!.email,profile},null,2);
    });},
    deleteAccount(typedEmail:string){return exclusive(async()=>{
      if(!session || typedEmail.trim().toLowerCase()!==session.email.toLowerCase())throw Error('Type the signed-in account email to confirm.');
      if(await profileRpc('arrow_erase_account',{confirm_email:typedEmail.trim()})!==true)throw Error('Account deletion was not confirmed.');
      session=null;pendingEmail='';
      // Server already confirmed deletion; a local storage failure cannot undo it.
      return {deleted:true,localCleared:await store.deleteItemAsync(storageKey).then(()=>true,()=>false)};
    });},
    sendCode(input: string) {
      return exclusive(async () => {
        const email = input.trim();
        if (!validEmail(email)) throw Error('Enter a valid email address.');
        pendingEmail = '';
        await request('otp', {email, create_user: true});
        pendingEmail = email;
      });
    },
    verifyCode(code: string) {
      return exclusive(async () => {
        if (!pendingEmail || !/^\d{6,10}$/.test(code)) throw Error('Request an email code first, then enter the code.');
        const email = await accept(await request('verify', {email: pendingEmail, token: code, type: 'email'}, undefined, true));
        pendingEmail = '';
        return email;
      });
    },
    exchangeOAuthCode(authCode: string, verifier: string, signal?: AbortSignal) {
      return exclusive(async () => {
        if (!/^[A-Za-z0-9._~-]{8,4096}$/.test(authCode) || !/^[A-Za-z0-9._~-]{43,128}$/.test(verifier))
          throw Error('Invalid account sign-in response.');
        const next = await request('token?grant_type=pkce', {auth_code: authCode, code_verifier: verifier}, undefined, true, signal);
        if (signal?.aborted) throw Error('Account sign-in was cancelled.');
        pendingEmail = '';
        return await accept(next);
      });
    },
    restore() {
      return exclusive(async () => {
        if (session) return session.email;
        const refresh = await store.getItemAsync(storageKey);
        if (!token(refresh)) return null;
        try {
          return await accept(await request('token?grant_type=refresh_token', {refresh_token: refresh}, undefined, true));
        } catch (error) {
          if (error instanceof AuthStatus && [400, 401, 403].includes(error.status)) {
            await store.deleteItemAsync(storageKey);
            return null;
          }
          throw error;
        }
      });
    },
    signOut() {
      return exclusive(async () => {
        pendingEmail = '';
        const active = session;
        await store.deleteItemAsync(storageKey);
        session = null;
        if (!active) return false;
        try {
          await request('logout?scope=local', {}, active.access);
          return true;
        } catch { return false; }
      });
    },
  };
}
