import { requireOptionalNativeModule } from 'expo';
import { Platform } from 'react-native';

type PhoneGuide = { open(): Promise<void> };
const guide = Platform.OS === 'android' && Number(Platform.Version) >= 33
  ? requireOptionalNativeModule<PhoneGuide>('ArrowPhoneGuide')
  : null;

export const phoneGuideAvailable = guide !== null;
export async function openPhoneGuide() {
  if (!guide) throw new Error('Phone Guide needs an Android 13+ native Arrow build.');
  await guide.open();
}
