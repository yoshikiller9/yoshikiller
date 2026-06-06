async function request(path) {
  const response = await fetch(path);

  if (!response.ok) {
    throw new Error(`API 요청 실패: ${response.status}`);
  }

  return response.json();
}

export function fetchHealth() {
  return request('/api/health');
}

export function fetchMessage() {
  return request('/api/message');
}
