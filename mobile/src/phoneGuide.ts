import { requireOptionalNativeModule } from 'expo';
import { Platform } from 'react-native';

type PhoneGuide = { open(): Promise<void>; openDeviceFixture?(): Promise<void> };
const guide = Platform.OS === 'android' && Number(Platform.Version) >= 33
  ? requireOptionalNativeModule<PhoneGuide>('ArrowPhoneGuide')
  : null;

export const phoneGuideAvailable = guide !== null;
export async function openPhoneGuide() {
  if (!guide) throw new Error('Phone Guide needs an Android 13+ native Arrow build.');
  await guide.open();
}

export const deviceFixtureAvailable = typeof guide?.openDeviceFixture === 'function';
export async function openDeviceFixture() {
  if (!guide?.openDeviceFixture) throw new Error('Device Engine Lab is unavailable in this build.');
  await guide.openDeviceFixture();
}
