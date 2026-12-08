import { useEffect, useState } from 'react';
import {
  CreditCard,
  Wallet,
  Clock,
  Users,
  Landmark,
  FileBarChart,
  ScanLine,
  DoorOpen,
  ShoppingCart,
  LogOut,
  Cpu,
} from 'lucide-react';
import { apiFetch, clearToken, completeSsoCallback, getToken, logoutSsoIfNeeded } from './api/client';
import { Employee } from './types';
import { LoginView } from './components/LoginView';
import { UserPortal } from './components/UserPortal';
import { AdminPortal } from './components/AdminPortal';
import { KioskPosView } from './components/KioskPosView';

type TabId =
  | 'my-card'
  | 'my-wallet'
  | 'my-attendance'
  | 'admin-employees'
  | 'admin-wallet'
  | 'admin-attendance'
  | 'kiosk-attendance'
  | 'kiosk-access'
  | 'kiosk-canteen';

export function App() {
  const [employee, setEmployee] = useState<Employee | null>(null);
  const [loading, setLoading] = useState(true);
  const [activeTab, setActiveTab] = useState<TabId>('my-card');
  const [simStatus, setSimStatus] = useState<{ connected: boolean; mode: string } | null>(null);

  useEffect(() => {
    async function init() {
      try {
        const url = new URL(window.location.href);
        if (url.pathname === '/callback' && url.searchParams.has('code')) {
          const code = url.searchParams.get('code')!;
          await completeSsoCallback(code);
          window.history.replaceState({}, '', '/');
        }
        if (getToken()) {
          const me = await apiFetch<Employee>('/api/auth/me');
          setEmployee(me);
          const st = await apiFetch<{ connected: boolean; mode: string }>('/api/cards/simulator/status');
          setSimStatus(st);
        }
      } catch {
        clearToken();
      } finally {
        setLoading(false);
      }
    }
    init();
  }, []);

  async function handleLoggedIn(emp: Employee) {
    setEmployee(emp);
    setActiveTab(emp.role === 'ADMIN' ? 'admin-employees' : 'my-card');
    try {
      const st = await apiFetch<{ connected: boolean; mode: string }>('/api/cards/simulator/status');
      setSimStatus(st);
    } catch {
      // ignore
    }
  }

  function handleLogout() {
    const redirected = logoutSsoIfNeeded();
    if (!redirected) {
      setEmployee(null);
    }
  }

  if (loading) {
    return <div style={{ padding: 40, textAlign: 'center' }}>Đang tải IdenCard...</div>;
  }

  if (!employee) {
    return <LoginView onLoggedIn={handleLoggedIn} />;
  }

  const isAdmin = employee.role === 'ADMIN';

  const navItems: { section: string; items: { id: TabId; label: string; icon: React.ReactNode; adminOnly?: boolean }[] }[] = [
    {
      section: 'Cổng Nhân Viên',
      items: [
        { id: 'my-card', label: 'Thẻ của tôi', icon: <CreditCard size={17} /> },
        { id: 'my-wallet', label: 'Ví & Nạp tiền', icon: <Wallet size={17} /> },
        { id: 'my-attendance', label: 'Chấm công & Ra vào', icon: <Clock size={17} /> },
      ],
    },
    {
      section: 'Quản Trị (Admin)',
      items: [
        { id: 'admin-employees', label: 'Nhân sự & Cấp thẻ', icon: <Users size={17} />, adminOnly: true },
        { id: 'admin-wallet', label: 'Ví & Căng-tin', icon: <Landmark size={17} />, adminOnly: true },
        { id: 'admin-attendance', label: 'Báo cáo Công & Cửa', icon: <FileBarChart size={17} />, adminOnly: true },
      ],
    },
    {
      section: 'Kiosk & POS',
      items: [
        { id: 'kiosk-attendance', label: 'Kiosk Chấm công', icon: <ScanLine size={17} /> },
        { id: 'kiosk-access', label: 'Kiểm soát Cửa', icon: <DoorOpen size={17} /> },
        { id: 'kiosk-canteen', label: 'POS Căng-tin', icon: <ShoppingCart size={17} /> },
      ],
    },
  ];

  return (
    <div className="layout">
      <aside className="sidebar">
        <div className="brand">
          <CreditCard size={26} color="#60a5fa" />
          <div>
            <h1>IdenCard</h1>
            <small>Enterprise SmartCard</small>
          </div>
        </div>

        {navItems.map((group) => {
          const visible = group.items.filter((i) => !i.adminOnly || isAdmin);
          if (visible.length === 0) return null;
          return (
            <div key={group.section}>
              <div className="nav-section">{group.section}</div>
              {visible.map((item) => (
                <button
                  key={item.id}
                  className={`nav-btn ${activeTab === item.id ? 'active' : ''}`}
                  onClick={() => setActiveTab(item.id)}
                >
                  {item.icon}
                  {item.label}
                </button>
              ))}
            </div>
          );
        })}

        <div className="sidebar-footer">
          <div style={{ color: '#fff', fontWeight: 600 }}>{employee.fullName}</div>
          <div style={{ fontSize: 12, color: '#94a3b8', marginBottom: 10 }}>
            {employee.empCode} · {employee.role}
          </div>
          <button className="nav-btn" onClick={handleLogout} style={{ color: '#f87171', padding: '8px 10px' }}>
            <LogOut size={16} /> Đăng xuất
          </button>
        </div>
      </aside>

      <main className="main">
        <header className="topbar">
          <div style={{ fontWeight: 600, fontSize: 16 }}>
            {navItems.flatMap((g) => g.items).find((i) => i.id === activeTab)?.label}
          </div>
          <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
            {simStatus && (
              <span className={`badge ${simStatus.connected ? 'badge-green' : 'badge-amber'}`}>
                <Cpu size={13} />
                {simStatus.connected ? 'Simulator Connected (:9025)' : 'Virtual Card Fallback'}
              </span>
            )}
            <span className={`badge ${isAdmin ? 'badge-blue' : 'badge-green'}`}>{employee.role}</span>
          </div>
        </header>

        <div className="content">
          {(activeTab === 'my-card' || activeTab === 'my-wallet' || activeTab === 'my-attendance') && (
            <UserPortal tab={activeTab} employee={employee} />
          )}
          {(activeTab === 'admin-employees' || activeTab === 'admin-wallet' || activeTab === 'admin-attendance') && isAdmin && (
            <AdminPortal tab={activeTab} />
          )}
          {(activeTab === 'kiosk-attendance' || activeTab === 'kiosk-access' || activeTab === 'kiosk-canteen') && (
            <KioskPosView tab={activeTab} />
          )}
        </div>
      </main>
    </div>
  );
}

export default App;
