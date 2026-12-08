import { useState } from 'react';
import { CreditCard, ShieldCheck, User, KeyRound } from 'lucide-react';
import { apiFetch, setToken, startSsoLogin } from '../api/client';
import { Employee } from '../types';

interface Props {
  onLoggedIn: (emp: Employee) => void;
}

export function LoginView({ onLoggedIn }: Props) {
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  async function handleDemoLogin(username: string) {
    setError('');
    setLoading(true);
    try {
      const res = await apiFetch<{ token: string; employee: Employee }>('/api/auth/demo-login', {
        method: 'POST',
        body: JSON.stringify({ username }),
      });
      setToken(res.token);
      onLoggedIn(res.employee);
    } catch (e: unknown) {
      setError(e instanceof Error ? e.message : 'Đăng nhập thất bại');
    } finally {
      setLoading(false);
    }
  }

  return (
    <div className="login-page">
      <div className="login-box">
        <div style={{ display: 'flex', alignItems: 'center', gap: 12, marginBottom: 8 }}>
          <div style={{ background: '#2563eb', color: '#fff', padding: 10, borderRadius: 12 }}>
            <CreditCard size={28} />
          </div>
          <div>
            <h2 style={{ margin: 0 }}>IdenCard Enterprise</h2>
            <div style={{ fontSize: 13, color: '#64748b' }}>Hệ thống quản trị thẻ thông minh & ví nội bộ</div>
          </div>
        </div>

        <hr style={{ border: 'none', borderTop: '1px solid #e2e8f0', margin: '20px 0' }} />

        {error && <div className="alert alert-error">{error}</div>}

        <button
          className="btn btn-primary"
          style={{ width: '100%', padding: '12px 16px', marginBottom: 14 }}
          onClick={() => startSsoLogin()}
          disabled={loading}
        >
          <KeyRound size={18} />
          Đăng nhập qua SSO (OIDC PKCE)
        </button>

        <div style={{ textAlign: 'center', fontSize: 12, color: '#64748b', margin: '14px 0' }}>
          — Hoặc đăng nhập nhanh chế độ Demo —
        </div>

        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10 }}>
          <button
            className="btn btn-outline"
            disabled={loading}
            onClick={() => handleDemoLogin('admin')}
          >
            <ShieldCheck size={16} color="#2563eb" />
            Admin (NV001)
          </button>
          <button
            className="btn btn-outline"
            disabled={loading}
            onClick={() => handleDemoLogin('user')}
          >
            <User size={16} color="#16a34a" />
            User (NV002)
          </button>
        </div>
      </div>
    </div>
  );
}
