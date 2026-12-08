const TOKEN_KEY = 'idencard_token';
const ID_TOKEN_KEY = 'idencard_id_token';
const SSO_URL = 'http://localhost:8080';
const OIDC_CLIENT_ID = 'public-client';
const OIDC_REDIRECT_URI = `${window.location.origin}/callback`;

export function getToken(): string | null {
  return localStorage.getItem(TOKEN_KEY);
}

export function setToken(token: string) {
  localStorage.setItem(TOKEN_KEY, token);
}

export function getIdToken(): string | null {
  return localStorage.getItem(ID_TOKEN_KEY);
}

export function clearToken() {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(ID_TOKEN_KEY);
}

export function logoutSsoIfNeeded(): boolean {
  const idToken = getIdToken();
  clearToken();
  if (idToken) {
    const params = new URLSearchParams({
      id_token_hint: idToken,
      post_logout_redirect_uri: window.location.origin,
    });
    window.location.href = `${SSO_URL}/connect/logout?${params.toString()}`;
    return true;
  }
  return false;
}

export async function apiFetch<T>(path: string, options: RequestInit = {}): Promise<T> {
  const token = getToken();
  const headers: Record<string, string> = {
    ...(options.headers as Record<string, string> | undefined),
  };
  if (!(options.body instanceof FormData) && !headers['Content-Type']) {
    headers['Content-Type'] = 'application/json';
  }
  if (token) {
    headers['Authorization'] = `Bearer ${token}`;
  }

  const res = await fetch(path, { ...options, headers });
  if (!res.ok) {
    const errBody = await res.json().catch(() => ({ error: `HTTP ${res.status}` }));
    throw new Error(errBody.error || `Lỗi ${res.status}`);
  }
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  return text ? JSON.parse(text) : (undefined as T);
}

function base64UrlEncode(buffer: ArrayBuffer): string {
  const bytes = new Uint8Array(buffer);
  let str = '';
  for (const b of bytes) str += String.fromCharCode(b);
  return btoa(str).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export async function startSsoLogin() {
  const verifierBytes = new Uint8Array(32);
  crypto.getRandomValues(verifierBytes);
  const verifier = base64UrlEncode(verifierBytes.buffer);
  const challengeBuf = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier));
  const challenge = base64UrlEncode(challengeBuf);
  sessionStorage.setItem('pkce_verifier', verifier);

  const params = new URLSearchParams({
    response_type: 'code',
    client_id: OIDC_CLIENT_ID,
    redirect_uri: OIDC_REDIRECT_URI,
    scope: 'openid profile email',
    code_challenge: challenge,
    code_challenge_method: 'S256',
  });
  window.location.href = `${SSO_URL}/oauth2/authorize?${params.toString()}`;
}

let pendingSsoCallback: { code: string; promise: Promise<string> } | null = null;

async function exchangeSsoCode(code: string): Promise<string> {
  const verifier = sessionStorage.getItem('pkce_verifier') || '';
  const body = new URLSearchParams({
    grant_type: 'authorization_code',
    client_id: OIDC_CLIENT_ID,
    code,
    redirect_uri: OIDC_REDIRECT_URI,
    code_verifier: verifier,
  });
  const res = await fetch(`${SSO_URL}/oauth2/token`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: body.toString(),
  });
  if (!res.ok) {
    throw new Error('Không thể đổi mã xác thực OIDC từ SSO');
  }
  const data = await res.json();
  const token = data.access_token || data.id_token;
  setToken(token);
  if (data.id_token) {
    localStorage.setItem(ID_TOKEN_KEY, data.id_token);
  }
  sessionStorage.removeItem('pkce_verifier');
  return token;
}

export function completeSsoCallback(code: string): Promise<string> {
  if (pendingSsoCallback && pendingSsoCallback.code === code) {
    return pendingSsoCallback.promise;
  }
  const promise = exchangeSsoCode(code).finally(() => {
    if (pendingSsoCallback?.code === code) {
      pendingSsoCallback = null;
    }
  });
  pendingSsoCallback = { code, promise };
  return promise;
}

export function formatVnd(amount: number): string {
  return new Intl.NumberFormat('vi-VN').format(amount) + ' đ';
}
