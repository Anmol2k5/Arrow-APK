export type InferenceRoute = 'relay' | 'direct' | 'nano' | 'chatgpt-plan';
export type InferenceCapability = 'text' | 'image' | 'streaming' | 'realtime' | 'local';

const ROUTES: Record<InferenceRoute, readonly InferenceCapability[]> = {
  relay: ['text', 'streaming'],
  direct: ['text'],
  nano: ['text', 'local'],
  'chatgpt-plan': ['text'],
};

export function integratedCapabilities(route: InferenceRoute): readonly InferenceCapability[] {
  return [...(Object.hasOwn(ROUTES, route) ? ROUTES[route] : [])];
}

export function providerReadiness(route: InferenceRoute, proof?: {
  route: InferenceRoute;
  kind: 'completed-reply' | 'catalog-listed' | 'configuration-saved';
}): 'not-integrated' | 'not-verified' | 'reply-verified' {
  if (!integratedCapabilities(route).length) return 'not-integrated';
  return proof?.route === route && proof.kind === 'completed-reply' ? 'reply-verified' : 'not-verified';
}
