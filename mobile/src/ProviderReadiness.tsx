import { ChatGptPlanPanel } from './ChatGptPlanPanel';
import React from 'react';
import { Text, View } from 'react-native';

export function ProviderReadiness({ active, color = '#9da7b7' }: { active:boolean; color?: string }) {
  return (
    <View accessibilityLabel="Account and model access">
      <Text style={{ color }}>
        Arrow works as a guest. Drawing and saved local content do not require an account.
      </Text>
      <Text style={{ color }}>
        Cloud replies require a configured model connection. Local Gemini Nano requires a supported device.
      </Text>
      <Text style={{ color }}>
        Arrow account sign-in is separate from model access. A relay does not connect your ChatGPT subscription.
      </Text>
      <ChatGptPlanPanel active={active} />
    </View>
  );
}
