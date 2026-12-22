export function respond(request, { body, signature }) {
  const url = new URL(request.url);
  if (url.pathname !== '/manifest') return new Response(null, { status: 404 });
  if (request.method !== 'GET') return new Response(null, { status: 405 });
  const headers = {
    'cache-control': 'no-store',
    'expo-protocol-version': '1',
    'expo-sfv-version': '0',
  };
  const get = name => request.headers.get(name);
  const manifest = JSON.parse(body);
  if (get('expo-platform') !== 'android' || get('expo-channel-name') !== 'vansh-dev'
      || get('expo-runtime-version') !== manifest.runtimeVersion
      || get('expo-current-update-id') === manifest.id) {
    return new Response(null, { status: 204, headers });
  }
  return new Response(body, { headers: {
    ...headers,
    'content-type': 'application/expo+json',
    'expo-signature': 'sig="' + signature + '", keyid="main", alg="rsa-v1_5-sha256"',
  } });
}
