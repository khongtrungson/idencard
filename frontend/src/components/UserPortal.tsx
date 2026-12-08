import { useEffect, useState } from 'react';
import { CreditCard, Key, Wallet, Clock, Shield, RefreshCw } from 'lucide-react';
import { apiFetch, formatVnd } from '../api/client';
import {
  AccessLog,
  AccessZone,
  AttendanceRecord,
  Employee,
  SmartCard,
  TopupRequest,
  WalletBalanceView,
  WalletTransaction,
} from '../types';

interface Props {
  tab: 'my-card' | 'my-wallet' | 'my-attendance';
  employee: Employee;
}

export function UserPortal({ tab, employee }: Props) {
  const [card, setCard] = useState<SmartCard | null>(null);
  const [chipInfo, setChipInfo] = useState<{ triesRemaining: number; mode: string } | null>(null);
  const [zones, setZones] = useState<AccessZone[]>([]);
  const [pinInput, setPinInput] = useState('1234');
  const [onCardRaw, setOnCardRaw] = useState('');
  const [oldPin, setOldPin] = useState('1234');
  const [newPin, setNewPin] = useState('');

  const [balanceView, setBalanceView] = useState<WalletBalanceView | null>(null);
  const [transactions, setTransactions] = useState<WalletTransaction[]>([]);
  const [topupRequests, setTopupRequests] = useState<TopupRequest[]>([]);
  const [reqAmount, setReqAmount] = useState('100000');
  const [reqNote, setReqNote] = useState('Nạp tiền ăn trưa');

  const [attendance, setAttendance] = useState<AttendanceRecord[]>([]);
  const [accessLogs, setAccessLogs] = useState<AccessLog[]>([]);
  const [msg, setMsg] = useState<{ type: 'success' | 'error'; text: string } | null>(null);

  async function loadData() {
    setMsg(null);
    try {
      if (tab === 'my-card') {
        const [cardData, z] = await Promise.all([
          apiFetch<{ card: SmartCard; chipInfo: { triesRemaining: number; mode: string } }>('/api/cards/me'),
          apiFetch<AccessZone[]>('/api/access/zones'),
        ]);
        setCard(cardData.card);
        setChipInfo(cardData.chipInfo);
        setZones(z);
      } else if (tab === 'my-wallet') {
        const [bal, txs, reqs] = await Promise.all([
          apiFetch<WalletBalanceView>('/api/wallet/me/balance'),
          apiFetch<WalletTransaction[]>('/api/wallet/me/transactions'),
          apiFetch<TopupRequest[]>('/api/wallet/me/topup-requests'),
        ]);
        setBalanceView(bal);
        setTransactions(txs);
        setTopupRequests(reqs);
      } else if (tab === 'my-attendance') {
        const [att, logs] = await Promise.all([
          apiFetch<AttendanceRecord[]>('/api/attendance/me'),
          apiFetch<AccessLog[]>('/api/access/me/logs'),
        ]);
        setAttendance(att);
        setAccessLogs(logs);
      }
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi tải dữ liệu' });
    }
  }

  useEffect(() => {
    loadData();
  }, [tab]);

  async function handleReadChip() {
    setMsg(null);
    try {
      const res = await apiFetch<{ rawPayload: string }>('/api/cards/me/read-identity', {
        method: 'POST',
        body: JSON.stringify({ pin: pinInput }),
      });
      setOnCardRaw(res.rawPayload || '(Chưa ghi dữ liệu cá thể hóa xuống chip)');
      setMsg({ type: 'success', text: 'Đọc dữ liệu APDU từ chip thành công!' });
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi đọc chip' });
    }
  }

  async function handleChangePin(e: React.FormEvent) {
    e.preventDefault();
    setMsg(null);
    try {
      await apiFetch('/api/cards/me/update-pin', {
        method: 'POST',
        body: JSON.stringify({ oldPin, newPin }),
      });
      setNewPin('');
      setMsg({ type: 'success', text: 'Đổi mã PIN thẻ thành công!' });
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi đổi PIN' });
    }
  }

  async function handleRequestTopup(e: React.FormEvent) {
    e.preventDefault();
    setMsg(null);
    try {
      await apiFetch('/api/wallet/me/topup-requests', {
        method: 'POST',
        body: JSON.stringify({ amount: Number(reqAmount), note: reqNote }),
      });
      setMsg({ type: 'success', text: 'Đã gửi yêu cầu nạp tiền. Vui lòng chờ Admin duyệt!' });
      loadData();
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi gửi yêu cầu' });
    }
  }

  return (
    <div>
      {msg && (
        <div className={`alert ${msg.type === 'error' ? 'alert-error' : 'alert-success'}`}>
          {msg.text}
        </div>
      )}

      {tab === 'my-card' && (
        <div className="grid-2">
          <div className="smartcard-visual">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start' }}>
              <div>
                <div className="smartcard-chip" />
                <div style={{ fontSize: 12, opacity: 0.8 }}>THẺ NHÂN VIÊN THÔNG MINH</div>
                <div style={{ fontSize: 20, fontWeight: 700, marginTop: 4 }}>{employee.fullName}</div>
              </div>
              {employee.photoFilename ? (
                <img
                  src={`/api/photos/${employee.photoFilename}`}
                  alt={employee.fullName}
                  style={{ width: 72, height: 88, objectFit: 'cover', borderRadius: 10, border: '2px solid rgba(255,255,255,0.6)' }}
                />
              ) : (
                <div style={{ width: 72, height: 88, borderRadius: 10, background: 'rgba(255,255,255,0.18)', display: 'flex', alignItems: 'center', justifyContent: 'center', fontSize: 12 }}>
                  No Photo
                </div>
              )}
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10, marginTop: 18, fontSize: 13 }}>
              <div><span style={{ opacity: 0.75 }}>Mã NV:</span> <b>{employee.empCode}</b></div>
              <div><span style={{ opacity: 0.75 }}>Ngày sinh:</span> <b>{employee.dateOfBirth}</b></div>
              <div><span style={{ opacity: 0.75 }}>Phòng ban:</span> <b>{employee.department}</b></div>
              <div><span style={{ opacity: 0.75 }}>Serial thẻ:</span> <b>{card?.cardSerial || '---'}</b></div>
            </div>

            <div style={{ marginTop: 16, display: 'flex', flexWrap: 'wrap', gap: 6 }}>
              {zones.map((z) => {
                const allowed = (employee.accessMask & (1 << z.bitPosition)) !== 0;
                return (
                  <span
                    key={z.id}
                    style={{
                      fontSize: 11,
                      padding: '3px 8px',
                      borderRadius: 999,
                      background: allowed ? 'rgba(34,197,94,0.28)' : 'rgba(255,255,255,0.1)',
                      border: '1px solid rgba(255,255,255,0.25)',
                    }}
                  >
                    {allowed ? '✓' : '✕'} {z.name}
                  </span>
                );
              })}
            </div>
          </div>

          <div className="card">
            <h3><CreditCard size={18} style={{ verticalAlign: 'text-bottom' }} /> Thao tác Chip JavaCard</h3>
            <div style={{ fontSize: 13, color: '#64748b', marginBottom: 14 }}>
              Trạng thái: <span className={`badge ${card?.status === 'ACTIVE' ? 'badge-green' : 'badge-red'}`}>{card?.status}</span>
              {' · '}Chế độ: <b>{chipInfo?.mode || '---'}</b>
              {' · '}PIN thử còn lại: <b>{chipInfo?.triesRemaining ?? '-'}</b>
            </div>

            <div className="form-row">
              <label>Xác thực PIN để đọc dữ liệu định danh trên chip (APDU 0x30)</label>
              <div style={{ display: 'flex', gap: 8 }}>
                <input className="input" type="password" value={pinInput} onChange={(e) => setPinInput(e.target.value)} placeholder="Mã PIN (mặc định 1234)" />
                <button className="btn btn-primary" onClick={handleReadChip}>Đọc Chip</button>
              </div>
            </div>
            {onCardRaw && (
              <div style={{ background: '#f8fafc', padding: 10, borderRadius: 8, fontFamily: 'monospace', fontSize: 12, marginBottom: 16, wordBreak: 'break-all' }}>
                {onCardRaw}
              </div>
            )}

            <hr style={{ border: 'none', borderTop: '1px solid #e2e8f0', margin: '16px 0' }} />

            <form onSubmit={handleChangePin}>
              <h4 style={{ margin: '0 0 10px' }}><Key size={15} /> Đổi mã PIN thẻ (APDU 0x40)</h4>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8, marginBottom: 10 }}>
                <input className="input" type="password" value={oldPin} onChange={(e) => setOldPin(e.target.value)} placeholder="PIN cũ" required />
                <input className="input" type="password" value={newPin} onChange={(e) => setNewPin(e.target.value)} placeholder="PIN mới (4-8 ký tự)" required minLength={4} maxLength={8} />
              </div>
              <button className="btn btn-outline" type="submit">Cập nhật mã PIN</button>
            </form>
          </div>
        </div>
      )}

      {tab === 'my-wallet' && (
        <div>
          <div className="grid-3" style={{ marginBottom: 20 }}>
            <div className="card">
              <div style={{ fontSize: 13, color: '#64748b' }}>Số dư trên Hệ thống (Backend)</div>
              <div style={{ fontSize: 26, fontWeight: 700, color: '#2563eb', marginTop: 6 }}>
                {balanceView ? formatVnd(balanceView.backendBalance) : '---'}
              </div>
            </div>
            <div className="card">
              <div style={{ fontSize: 13, color: '#64748b' }}>Số dư thực tế trên Chip thẻ</div>
              <div style={{ fontSize: 26, fontWeight: 700, color: '#16a34a', marginTop: 6 }}>
                {balanceView ? formatVnd(balanceView.onCardBalance) : '---'}
              </div>
              <div style={{ fontSize: 12, color: '#64748b', marginTop: 4 }}>
                Counter: #{balanceView?.onCardTxCounter ?? 0} ({balanceView?.cardMode})
              </div>
            </div>
            <div className="card">
              <form onSubmit={handleRequestTopup}>
                <div style={{ fontSize: 13, fontWeight: 600, marginBottom: 8 }}><Wallet size={15} /> Tạo yêu cầu nạp tiền</div>
                <input className="input" type="number" min={10000} step={10000} value={reqAmount} onChange={(e) => setReqAmount(e.target.value)} style={{ marginBottom: 8 }} />
                <input className="input" value={reqNote} onChange={(e) => setReqNote(e.target.value)} placeholder="Ghi chú" style={{ marginBottom: 8 }} />
                <button className="btn btn-primary" style={{ width: '100%' }} type="submit">Gửi yêu cầu nạp</button>
              </form>
            </div>
          </div>

          <div className="grid-2">
            <div className="card">
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
                <h3 style={{ margin: 0 }}>Lịch sử giao dịch ví</h3>
                <button className="btn btn-outline" onClick={loadData}><RefreshCw size={14} /></button>
              </div>
              <table>
                <thead><tr><th>Loại</th><th>Số tiền</th><th>Sau GD</th><th>Mô tả</th></tr></thead>
                <tbody>
                  {transactions.map((t) => (
                    <tr key={t.id}>
                      <td><span className={`badge ${t.type === 'TOPUP' ? 'badge-green' : 'badge-amber'}`}>{t.type}</span></td>
                      <td style={{ fontWeight: 600 }}>{t.type === 'TOPUP' ? '+' : '-'}{formatVnd(t.amount)}</td>
                      <td>{formatVnd(t.balanceAfter)}</td>
                      <td>{t.description}</td>
                    </tr>
                  ))}
                  {transactions.length === 0 && <tr><td colSpan={4} style={{ color: '#64748b' }}>Chưa có giao dịch</td></tr>}
                </tbody>
              </table>
            </div>

            <div className="card">
              <h3>Yêu cầu nạp tiền của tôi</h3>
              <table>
                <thead><tr><th>Số tiền</th><th>Trạng thái</th><th>Ghi chú</th></tr></thead>
                <tbody>
                  {topupRequests.map((r) => (
                    <tr key={r.id}>
                      <td>{formatVnd(r.amount)}</td>
                      <td>
                        <span className={`badge ${r.status === 'APPROVED' ? 'badge-green' : r.status === 'REJECTED' ? 'badge-red' : 'badge-amber'}`}>
                          {r.status}
                        </span>
                      </td>
                      <td>{r.note}</td>
                    </tr>
                  ))}
                  {topupRequests.length === 0 && <tr><td colSpan={3} style={{ color: '#64748b' }}>Chưa có yêu cầu nào</td></tr>}
                </tbody>
              </table>
            </div>
          </div>
        </div>
      )}

      {tab === 'my-attendance' && (
        <div className="grid-2">
          <div className="card">
            <h3><Clock size={17} /> Bảng chấm công cá nhân</h3>
            <table>
              <thead><tr><th>Ngày</th><th>Check-in</th><th>Check-out</th><th>Trạng thái</th><th>Công (phút)</th></tr></thead>
              <tbody>
                {attendance.map((a) => (
                  <tr key={a.id}>
                    <td>{a.workDate}</td>
                    <td>{a.checkInTime ? new Date(a.checkInTime).toLocaleTimeString('vi-VN') : '-'}</td>
                    <td>{a.checkOutTime ? new Date(a.checkOutTime).toLocaleTimeString('vi-VN') : '-'}</td>
                    <td><span className={`badge ${a.status === 'ON_TIME' ? 'badge-green' : 'badge-amber'}`}>{a.status}</span></td>
                    <td>{a.totalMinutes}p</td>
                  </tr>
                ))}
                {attendance.length === 0 && <tr><td colSpan={5} style={{ color: '#64748b' }}>Chưa có dữ liệu chấm công</td></tr>}
              </tbody>
            </table>
          </div>

          <div className="card">
            <h3><Shield size={17} /> Lịch sử quẹt cửa ra vào</h3>
            <table>
              <thead><tr><th>Khu vực</th><th>Kết quả</th><th>Thời gian</th></tr></thead>
              <tbody>
                {accessLogs.map((l) => (
                  <tr key={l.id}>
                    <td>{l.zoneName}</td>
                    <td><span className={`badge ${l.granted ? 'badge-green' : 'badge-red'}`}>{l.granted ? 'CHO PHÉP' : 'TỪ CHỐI'}</span></td>
                    <td>{new Date(l.tappedAt).toLocaleString('vi-VN')}</td>
                  </tr>
                ))}
                {accessLogs.length === 0 && <tr><td colSpan={3} style={{ color: '#64748b' }}>Chưa có lịch sử ra vào</td></tr>}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}
