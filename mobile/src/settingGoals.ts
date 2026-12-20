// Setting goals use public Android readings. Neither the planner nor a handoff
// can supply evidence, launch an arbitrary intent or write a system setting.
export const TIMEOUT_SECONDS = [15, 30, 60, 120, 300, 600, 1800] as const;
type Seconds = typeof TIMEOUT_SECONDS[number];
export type SettingGoal =
  | Readonly<{kind:'battery_saver'; enabled:boolean}>
  | Readonly<{kind:'screen_timeout'; seconds:Seconds}>;

export function settingGoal(s:Record<string,unknown>): SettingGoal|null {
  if(Reflect.ownKeys(s).length!==2 || !Object.hasOwn(s,'kind'))return null;
  if(s.kind==='battery_saver' && Object.hasOwn(s,'enabled') && typeof s.enabled==='boolean')
    return Object.freeze({kind:s.kind,enabled:s.enabled});
  if(s.kind==='screen_timeout' && Object.hasOwn(s,'seconds') && TIMEOUT_SECONDS.includes(s.seconds as Seconds))
    return Object.freeze({kind:s.kind,seconds:s.seconds as Seconds});
  return null;
}

export function isSettingGoal(step:{kind:string}|undefined):step is SettingGoal {
  return step?.kind==='battery_saver'||step?.kind==='screen_timeout';
}
export function settingPage(goal:SettingGoal) {
  return goal.kind==='battery_saver'?'battery-settings':'display-settings';
}
function duration(seconds:number){
  return seconds%60===0 ? (seconds/60)+(seconds===60?' minute':' minutes') : seconds+' seconds';
}
export function settingTitle(goal:SettingGoal){
  return goal.kind==='battery_saver'?'Battery Saver '+(goal.enabled?'on':'off'):'Screen timeout of '+duration(goal.seconds);
}

export function evaluateSetting(goal:SettingGoal,raw:unknown){
  if(goal.kind==='battery_saver'){
    if(typeof raw!=='boolean')return null;
    return {
      matched:goal.enabled===raw,
      current:'Battery Saver is '+(raw?'on':'off')+'.',
      guide:'Open Battery Saver and switch it '+(goal.enabled?'on. If the option is unavailable while charging, unplug the charger first.':'off. Check the schedule if it turns on again.'),
    };
  }
  if(typeof raw!=='number'||!Number.isSafeInteger(raw)||raw<=0||raw>2147483647)return null;
  return {
    matched:raw===goal.seconds*1000,
    current:'Android reports a screen timeout of '+duration(raw/1000)+'.',
    guide:'In Display, choose Screen timeout or Sleep, then '+duration(goal.seconds)+'. If that duration is missing, your device or work policy may limit the choices.',
  };
}

// Whole phrases only. The transcript creates a proposal, never a grant.
export function parseSettingGoal(input:string):SettingGoal|null {
  if(!input||input.length>100||/[\p{Cc}\p{Cf}\p{Zl}\p{Zp}]/u.test(input))return null;
  const text=input.normalize('NFC').toLowerCase().trim().replace(/[.!।]$/u,'')
    .replace(/[०-९]/gu,d=>String(d.charCodeAt(0)-0x966)).replace(/ +/g,' ');
  const power=/^(?:turn |switch )?(on|off) battery saver$/.exec(text)
    ?? /^(?:turn |switch |set )?(?:battery saver|बैटरी सेवर) (?:to )?(on|off|चालू|बंद|ऑन|ऑफ)(?: karo| kar do| करो| कर दो)?$/u.exec(text);
  if(power)return settingGoal({kind:'battery_saver',enabled:['on','चालू','ऑन'].includes(power[1])});
  const wait=/^(?:set )?(?:screen time ?out|स्क्रीन टाइमआउट|स्क्रीन टाइम आउट) (?:to )?(\d{1,4}) (seconds?|secs?|minutes?|mins?|सेकंड|मिनट)(?: karo| kar do| करो| कर दो)?$/u.exec(text);
  if(!wait)return null;
  return settingGoal({kind:'screen_timeout',seconds:Number(wait[1])*(/^(min|मिनट)/u.test(wait[2])?60:1)});
}
