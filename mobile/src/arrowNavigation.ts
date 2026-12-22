/** Navigation only; no permission, recording, networking or side effects. */
export const phoneTabs = ['home', 'api', 'skills', 'settings'] as const;
export type PhoneTab = typeof phoneTabs[number] | 'chat' | 'activity';
export type Scope = 'phone' | 'pc';
export type NavigationState = Readonly<{ scope: Scope; tab: PhoneTab; quick: boolean }>;
export type NavigationEvent =
  | { type: 'scope'; scope: Scope }
  | { type: 'tab'; tab: PhoneTab }
  | { type: 'toggle-quick' }
  | { type: 'close-quick' }
  | { type: 'pairing-link' }
  | { type: 'back' };

export const initialNavigation: NavigationState = { scope: 'phone', tab: 'home', quick: false };

export function nextNavigation(state: NavigationState, event: NavigationEvent): NavigationState {
  switch (event.type) {
    case 'scope': return { ...state, scope: event.scope, quick: false };
    case 'tab': return { scope: 'phone', tab: event.tab, quick: false };
    case 'toggle-quick': return state.scope === 'phone' ? { ...state, quick: !state.quick } : state;
    case 'close-quick': return state.quick ? { ...state, quick: false } : state;
    case 'pairing-link': return { ...state, scope: 'pc', quick: false };
    case 'back':
      if (state.quick) return { ...state, quick: false };
      if (state.scope === 'pc') return { ...state, scope: 'phone', quick: false };
      if (state.tab !== 'home') return initialNavigation;
      return state;
  }
}

export function phoneInteractionActive(state: NavigationState, tab: PhoneTab): boolean {
  return state.scope === 'phone' && state.tab === tab && !state.quick;
}
