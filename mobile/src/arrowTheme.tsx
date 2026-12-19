import * as SecureStore from 'expo-secure-store';
import { createContext, type ReactNode, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { Appearance, useColorScheme } from 'react-native';

const THEME_KEY = 'arrow-appearance-v1';
export const themeChoices = ['system', 'light', 'dark'] as const;
type ThemeChoice = typeof themeChoices[number];
const light = {
  page: '#F4F4FA', paper: '#FFFFFF', surface: '#F8F7FF', text: '#19192B', muted: '#505267', navy: '#282045',
  accent: '#5141C9', onAccent: '#FFFFFF', border: '#DAD9E7', soft: '#EBE8FC', success: '#236759',
  error: '#9E382D', hero: '#211A3D', heroText: '#FCFAFF', onHeroMuted: '#D8D0EF', glow: '#B9AAFF',
};
const dark: typeof light = {
  page: '#090B10', paper: '#11151D', surface: '#191E29', text: '#F5F7FA', muted: '#ADB4C4', navy: '#E5DEFF',
  accent: '#B3A6FF', onAccent: '#17122B', border: '#353D50', soft: '#282343', success: '#55D6BE',
  error: '#FF9A90', hero: '#221B3E', heroText: '#FCFAFF', onHeroMuted: '#D8D0EF', glow: '#BBABFF',
};

type ThemeContext = {
  colors: typeof light;
  dark: boolean;
  choice: ThemeChoice;
  setChoice: (value: ThemeChoice) => void;
  saveFailed: boolean;
};
const Theme = createContext<ThemeContext>({
  colors: light, dark: false, choice: 'system', setChoice() {}, saveFailed: false,
});
export const useArrowTheme = () => useContext(Theme);

export function ArrowThemeProvider({ children }: { children: ReactNode }) {
  const system = useColorScheme();
  const [choice, setChoice] = useState<ThemeChoice>('system');
  const [saveFailed, setSaveFailed] = useState(false);
  const current = useRef(0);
  const writes = useRef(Promise.resolve());

  useEffect(() => {
    let mounted = true;
    const read = current.current;
    void SecureStore.getItemAsync(THEME_KEY).then((value) => {
      if (mounted && read === current.current && themeChoices.some((allowed) => allowed === value)) {
        setChoice(value as ThemeChoice);
      }
    }).catch(() => {});
    return () => { mounted = false; };
  }, []);

  const value = useMemo<ThemeContext>(() => {
    const isDark = choice === 'dark' || (choice === 'system' && (system ?? Appearance.getColorScheme()) === 'dark');
    return {
      colors: isDark ? dark : light,
      dark: isDark,
      choice,
      saveFailed,
      setChoice(next) {
        const revision = ++current.current;
        setChoice(next);
        setSaveFailed(false);
        writes.current = writes.current.then(() => SecureStore.setItemAsync(THEME_KEY, next)).catch(() => {
          if (current.current === revision) setSaveFailed(true);
        });
      },
    };
  }, [choice, saveFailed, system]);
  return <Theme.Provider value={value}>{children}</Theme.Provider>;
}
