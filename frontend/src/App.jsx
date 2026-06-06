import { useEffect, useState } from 'react';
import { fetchHealth, fetchMessage } from './api/client';
import './App.css';

export default function App() {
  const [health, setHealth] = useState(null);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    async function load() {
      try {
        const [healthData, messageData] = await Promise.all([
          fetchHealth(),
          fetchMessage(),
        ]);
        setHealth(healthData);
        setMessage(messageData.message);
      } catch (err) {
        setError(err.message);
      } finally {
        setLoading(false);
      }
    }

    load();
  }, []);

  return (
    <main className="card">
      <p className="badge">Java + React</p>
      <h1>yoshikiller</h1>
      <p className="subtitle">Spring Boot 백엔드와 React 프론트엔드 통합 예제</p>

      {loading && <p className="status">API 연결 중...</p>}
      {error && <p className="error">오류: {error}</p>}

      {!loading && !error && (
        <section className="panel">
          <div>
            <span className="label">상태</span>
            <strong>{health?.status}</strong>
          </div>
          <div>
            <span className="label">서버 시간</span>
            <strong>{health?.timestamp}</strong>
          </div>
          <div>
            <span className="label">메시지</span>
            <strong>{message}</strong>
          </div>
        </section>
      )}
    </main>
  );
}
