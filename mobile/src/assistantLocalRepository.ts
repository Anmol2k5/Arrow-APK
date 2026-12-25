import * as SecureStore from 'expo-secure-store';
import {ASSISTANT_LOCAL_DATA_KEY,createAssistantLocalData} from './assistantLocalDataCore';
const secureOptions = { keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY };
export const repository = createAssistantLocalData({
  read: () => SecureStore.getItemAsync(ASSISTANT_LOCAL_DATA_KEY, secureOptions),
  write: (value) => SecureStore.setItemAsync(ASSISTANT_LOCAL_DATA_KEY, value, secureOptions),
  erase: () => SecureStore.deleteItemAsync(ASSISTANT_LOCAL_DATA_KEY, secureOptions),
});

