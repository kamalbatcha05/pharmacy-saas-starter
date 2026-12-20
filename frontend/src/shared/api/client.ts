const configuredApiUrl = import.meta.env.VITE_API_BASE_URL || import.meta.env.VITE_API_URL;
const apiUrl = configuredApiUrl || (import.meta.env.DEV ? 'http://localhost:8080' : '');

if (!apiUrl) {
  throw new Error('VITE_API_BASE_URL must be set for production builds.');
}

const API_URL = apiUrl.replace(/\/+$/, '');

type ApiOptions = { method?: string; token?: string; body?: unknown };

async function responseData<T>(response: Response): Promise<T> {
  const text = await response.text();
  const data = text ? JSON.parse(text) : null;
  if (!response.ok) throw new Error(data?.message || data?.error || `Request failed (${response.status})`);
  return data as T;
}

export async function api<T>(path: string, options: ApiOptions = {}): Promise<T> {
  const response = await fetch(`${API_URL}${path}`, {
    method: options.method || 'GET',
    headers: {
      ...(options.token ? { Authorization: `Bearer ${options.token}` } : {}),
      ...(options.body ? { 'Content-Type': 'application/json' } : {}),
    },
    ...(options.body ? { body: JSON.stringify(options.body) } : {}),
  });
  return responseData<T>(response);
}

export async function uploadFile<T>(path: string, token: string, file: File,
                                    fields: Record<string, string>): Promise<T> {
  const form = new FormData();
  form.append('file', file);
  Object.entries(fields).forEach(([name, value]) => form.append(name, value));
  const response = await fetch(`${API_URL}${path}`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}` },
    body: form,
  });
  return responseData<T>(response);
}

export async function downloadFile(path: string, token: string, filename: string): Promise<void> {
  const response = await fetch(`${API_URL}${path}`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  if (!response.ok) {
    await responseData<never>(response);
    return;
  }
  const url = URL.createObjectURL(await response.blob());
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  link.click();
  URL.revokeObjectURL(url);
}
