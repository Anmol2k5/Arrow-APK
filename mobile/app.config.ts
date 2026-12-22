import type { ConfigContext } from 'expo/config';

export default ({ config }: ConfigContext) => {
  const projectId = process.env.ARROW_EAS_PROJECT_ID?.trim();
  if (!projectId) return { ...config, updates: { enabled: false } };
  if (!/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(projectId)) {
    throw new Error('ARROW_EAS_PROJECT_ID must be the public Expo project UUID.');
  }
  return {
    ...config,
    owner: process.env.ARROW_EAS_OWNER?.trim() || config.owner,
    extra: { ...config.extra, eas: { projectId } },
    runtimeVersion: { policy: 'fingerprint' },
    updates: {
      enabled: true,
      url: 'https://u.expo.dev/' + projectId,
      requestHeaders: { 'expo-channel-name': 'vansh-dev' },
      checkAutomatically: 'NEVER',
    },
  };
};
