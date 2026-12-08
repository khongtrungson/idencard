import { useEffect, useState } from 'react';
import { Wifi, WifiOff, RefreshCw, ShoppingCart, Clock, DoorOpen } from 'lucide-react';
import { apiFetch, formatVnd } from '../api/client';
import { AccessLog, AccessZone, CanteenItem, OfflinePendingTx } from '../types';

interface Props {
  tab: 'kiosk-attendance' | 'kiosk-access' | 'kiosk-canteen';
}

interface KioskCard {
  cardSerial: string;
  status: string;
  walletBalance: number;
  empCode: string;
  fullName: string;
  department: string;
}

const OFFLINE_QUEUE_KEY = 'idencard_pos_offline_queue';

export function KioskPosView({ tab }: Props) {
  const [cards, setCards] = useState<KioskCard[]>([]);
  const [selectedSerial, setSelectedSerial] = useState('IC-2026-0002');
  const [zones, setZones] = useState<AccessZone[]>([]);
  const [selectedZone, setSelectedZone] = useState('MAIN_GATE');
  const [items, setItems] = useState<CanteenItem[]>([]);

  // Attendance & Access results
  const [attResult, setAttResult] = useState<Record<string, unknown> | null>(null);
  const [doorResult, setDoorResult] = useState<AccessLog | null>(null);

  // POS Canteen
  const [isOffline, setIsOffline] = useState(false);
  const [cart, setCart] = useState<{ item: CanteenItem; qty: number }[]>([]);
  const [pin, setPin] = useState('1234');
  const [offlineQueue, setOfflineQueue] = useState<OfflinePendingTx[]>(() => {
    try {
      return JSON.parse(localStorage.getItem(OFFLINE_QUEUE_KEY) || '[]');
    } catch {
      return [];
    }
  });
  const [msg, setMsg] = useState<{ type: 'success' | 'error'; text: string } | null>(null);

  async function loadKioskData() {
    try {
      const [c, z, it] = await Promise.all([
        apiFetch<KioskCard[]>('/api/kiosk/cards'),
        apiFetch<AccessZone[]>('/api/kiosk/zones'),
        apiFetch<CanteenItem[]>('/api/kiosk/canteen/items'),
      ]);
      setCards(c);
      if (c.length > 0 && !c.some((x) => x.cardSerial === selectedSerial)) {
        setSelectedSerial(c[0].cardSerial);
      }
      setZones(z);
      setItems(it);
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi tải dữ liệu Kiosk' });
    }
  }

  useEffect(() => {
    loadKioskData();
  }, [tab]);

  function saveQueue(next: OfflinePendingTx[]) {
    setOfflineQueue(next);
    localStorage.setItem(OFFLINE_QUEUE_KEY, JSON.stringify(next));
  }

  async function handleTapAttendance() {
    setMsg(null);
    try {
      const res = await apiFetch<Record<string, unknown>>('/api/kiosk/attendance/tap', {
        method: 'POST',
        body: JSON.stringify({ cardSerial: selectedSerial }),
      });
      setAttResult(res);
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi chấm công' });
    }
  }

  async function handleTapDoor() {
    setMsg(null);
    try {
      const res = await apiFetch<AccessLog>('/api/kiosk/access/tap', {
        method: 'POST',
        body: JSON.stringify({ cardSerial: selectedSerial, zoneCode: selectedZone }),
      });
      setDoorResult(res);
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi kiểm soát cửa' });
    }
  }

  function addToCart(item: CanteenItem) {
    setCart((prev) => {
      const existing = prev.find((x) => x.item.id === item.id);
      if (existing) {
        return prev.map((x) => (x.item.id === item.id ? { ...x, qty: x.qty + 1 } : x));
      }
      return [...prev, { item, qty: 1 }];
    });
  }

  const cartTotal = cart.reduce((s, x) => s + x.item.price * x.qty, 0);

  async function handleCheckout() {
    if (cartTotal <= 0) return;
    setMsg(null);
    const description = cart.map((x) => `${x.item.name} x${x.qty}`).join(', ');
    try {
      if (isOffline) {
        const debit = await apiFetch<{ newBalance: number; txCounter: number; macHex: string }>(
          '/api/kiosk/canteen/debit-card-only',
          {
            method: 'POST',
            body: JSON.stringify({ cardSerial: selectedSerial, pin, amount: cartTotal, description }),
          }
        );
        const pending: OfflinePendingTx = {
          clientTxId: `OFF-${Date.now()}`,
          cardSerial: selectedSerial,
          amount: cartTotal,
          balanceAfter: debit.newBalance,
          cardTxCounter: debit.txCounter,
          macHex: debit.macHex,
          description,
          createdAtIso: new Date().toISOString(),
        };
        saveQueue([pending, ...offlineQueue]);
        setCart([]);
        setMsg({
          type: 'success',
          text: `[OFFLINE] Đã trừ ${formatVnd(cartTotal)} trực tiếp trên chip thẻ! Số dư chip còn ${formatVnd(debit.newBalance)}. Đã lưu vào hàng đợi đồng bộ.`,
        });
      } else {
        const tx = await apiFetch<{ balanceAfter: number }>('/api/kiosk/canteen/pay', {
          method: 'POST',
          body: JSON.stringify({ cardSerial: selectedSerial, pin, amount: cartTotal, description }),
        });
        setCart([]);
        setMsg({
          type: 'success',
          text: `[ONLINE] Thanh toán ${formatVnd(cartTotal)} thành công! Số dư mới: ${formatVnd(tx.balanceAfter)}`,
        });
        loadKioskData();
      }
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Thanh toán thất bại' });
    }
  }

  async function handleSyncOffline() {
    if (offlineQueue.length === 0) return;
    setMsg(null);
    try {
      const res = await apiFetch<{ syncedCount: number; skippedCount: number; errors: string[] }>(
        '/api/kiosk/canteen/sync',
        {
          method: 'POST',
          body: JSON.stringify({ transactions: offlineQueue }),
        }
      );
      if (res.errors.length === 0) {
        saveQueue([]);
        setMsg({ type: 'success', text: `Đã đồng bộ thành công ${res.syncedCount} giao dịch offline lên Backend!` });
      } else {
        setMsg({ type: 'error', text: `Đồng bộ ${res.syncedCount}, lỗi: ${res.errors.join('; ')}` });
      }
      loadKioskData();
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi đồng bộ' });
    }
  }

  const cardSelector = (
    <div className="form-row">
      <label>Chọn thẻ đang đặt trên đầu đọc (Simulator / Reader)</label>
      <select className="select" value={selectedSerial} onChange={(e) => setSelectedSerial(e.target.value)}>
        {cards.map((c) => (
          <option key={c.cardSerial} value={c.cardSerial}>
            {c.cardSerial} — {c.fullName} ({c.empCode} · {c.department}) [{c.status}]
          </option>
        ))}
      </select>
    </div>
  );

  return (
    <div>
      {msg && <div className={`alert ${msg.type === 'error' ? 'alert-error' : 'alert-success'}`}>{msg.text}</div>}

      {tab === 'kiosk-attendance' && (
        <div className="grid-2">
          <div className="card">
            <h3><Clock size={18} /> Kiosk Chấm Công Thông Minh</h3>
            <p style={{ fontSize: 13, color: '#64748b' }}>
              Quẹt thẻ không cần PIN — xác thực Challenge-Response (SHA-256) chống sao chép thẻ.
            </p>
            {cardSelector}
            <button className="btn btn-primary" style={{ width: '100%', padding: 14, fontSize: 16 }} onClick={handleTapAttendance}>
              Quẹt thẻ Chấm công
            </button>
          </div>

          <div className="card">
            <h3>Kết quả Chấm công</h3>
            {attResult ? (
              <div style={{ padding: 16, background: '#f0fdf4', border: '1px solid #bbf7d0', borderRadius: 10 }}>
                <div style={{ fontSize: 18, fontWeight: 700, color: '#166534' }}>
                  {attResult.action === 'CHECK_IN' ? '✓ CHECK-IN THÀNH CÔNG' : '✓ CHECK-OUT THÀNH CÔNG'}
                </div>
                <div style={{ marginTop: 10, fontSize: 14, lineHeight: 1.7 }}>
                  <div>Nhân viên: <b>{String(attResult.fullName)}</b> ({String(attResult.empCode)})</div>
                  <div>Phòng ban: {String(attResult.department)}</div>
                  <div>Trạng thái ca: <span className="badge badge-blue">{String(attResult.status)}</span></div>
                  <div>Đi muộn: {String(attResult.lateMinutes)} phút · Về sớm: {String(attResult.earlyLeaveMinutes)} phút</div>
                  <div>Challenge-Response: <span className="badge badge-green">Đã xác thực ({String(attResult.cardMode)})</span></div>
                </div>
              </div>
            ) : (
              <div style={{ color: '#64748b', fontSize: 14 }}>Chưa có lượt quẹt thẻ nào.</div>
            )}
          </div>
        </div>
      )}

      {tab === 'kiosk-access' && (
        <div className="grid-2">
          <div className="card">
            <h3><DoorOpen size={18} /> Kiểm soát cửa ra vào (Access Control)</h3>
            {cardSelector}
            <div className="form-row">
              <label>Chọn cửa / khu vực</label>
              <select className="select" value={selectedZone} onChange={(e) => setSelectedZone(e.target.value)}>
                {zones.map((z) => (
                  <option key={z.code} value={z.code}>{z.name} ({z.code})</option>
                ))}
              </select>
            </div>
            <button className="btn btn-primary" style={{ width: '100%', padding: 14 }} onClick={handleTapDoor}>
              Quẹt thẻ mở cửa
            </button>
          </div>

          <div className="card">
            <h3>Trạng thái cửa</h3>
            {doorResult ? (
              <div className={`alert ${doorResult.granted ? 'alert-success' : 'alert-error'}`}>
                <div style={{ fontSize: 18, fontWeight: 700 }}>
                  {doorResult.granted ? '🔓 MỞ CỬA THÀNH CÔNG' : '🔒 TỪ CHỐI TRUY CẬP'}
                </div>
                <div style={{ marginTop: 6 }}>{doorResult.reason}</div>
                <div style={{ fontSize: 12, marginTop: 6 }}>Khu vực: {doorResult.zoneName} · Thẻ: {doorResult.cardSerial}</div>
              </div>
            ) : (
              <div style={{ color: '#64748b', fontSize: 14 }}>Đang chờ quẹt thẻ...</div>
            )}
          </div>
        </div>
      )}

      {tab === 'kiosk-canteen' && (
        <div className="grid-2">
          <div className="card">
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 14 }}>
              <h3 style={{ margin: 0 }}><ShoppingCart size={18} /> POS Căng-tin / Dịch vụ nội bộ</h3>
              <button
                className={`btn ${isOffline ? 'btn-danger' : 'btn-success'}`}
                onClick={() => setIsOffline(!isOffline)}
              >
                {isOffline ? <><WifiOff size={15} /> Chế độ OFFLINE</> : <><Wifi size={15} /> Chế độ ONLINE</>}
              </button>
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(150px, 1fr))', gap: 10 }}>
              {items.map((item) => (
                <button
                  key={item.id}
                  className="btn btn-outline"
                  style={{ flexDirection: 'column', alignItems: 'flex-start', padding: 12, textAlign: 'left' }}
                  onClick={() => addToCart(item)}
                >
                  <div style={{ fontWeight: 600, fontSize: 13 }}>{item.name}</div>
                  <div style={{ color: '#2563eb', fontWeight: 700, marginTop: 4 }}>{formatVnd(item.price)}</div>
                </button>
              ))}
            </div>
          </div>

          <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
            <div className="card">
              <h3>Giỏ hàng & Thanh toán thẻ</h3>
              {cardSelector}
              <div className="form-row">
                <label>Mã PIN thẻ</label>
                <input className="input" type="password" value={pin} onChange={(e) => setPin(e.target.value)} />
              </div>

              {cart.length > 0 ? (
                <div style={{ marginBottom: 12 }}>
                  {cart.map((c) => (
                    <div key={c.item.id} style={{ display: 'flex', justifyContent: 'space-between', padding: '6px 0', borderBottom: '1px solid #f1f5f9', fontSize: 14 }}>
                      <span>{c.item.name} × {c.qty}</span>
                      <b>{formatVnd(c.item.price * c.qty)}</b>
                    </div>
                  ))}
                  <div style={{ display: 'flex', justifyContent: 'space-between', marginTop: 10, fontSize: 16, fontWeight: 700 }}>
                    <span>Tổng cộng:</span>
                    <span style={{ color: '#2563eb' }}>{formatVnd(cartTotal)}</span>
                  </div>
                </div>
              ) : (
                <div style={{ color: '#64748b', fontSize: 13, marginBottom: 12 }}>Chọn món bên trái để thêm vào hóa đơn.</div>
              )}

              <div style={{ display: 'flex', gap: 8 }}>
                <button className="btn btn-primary" style={{ flex: 1 }} disabled={cartTotal === 0} onClick={handleCheckout}>
                  {isOffline ? 'Thanh toán Offline (Trừ chip)' : 'Thanh toán Online'}
                </button>
                <button className="btn btn-outline" onClick={() => setCart([])}>Xóa</button>
              </div>
            </div>

            <div className="card">
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 }}>
                <h4 style={{ margin: 0 }}>Hàng đợi Offline ({offlineQueue.length})</h4>
                <button className="btn btn-outline" disabled={offlineQueue.length === 0 || isOffline} onClick={handleSyncOffline}>
                  <RefreshCw size={14} /> Đồng bộ lên Backend
                </button>
              </div>
              {offlineQueue.length === 0 ? (
                <div style={{ fontSize: 13, color: '#64748b' }}>Không có giao dịch offline nào chờ đồng bộ.</div>
              ) : (
                <div style={{ fontSize: 12 }}>
                  {offlineQueue.map((q) => (
                    <div key={q.clientTxId} style={{ padding: '6px 0', borderBottom: '1px solid #f1f5f9' }}>
                      <b>{q.cardSerial}</b> · -{formatVnd(q.amount)} · Counter #{q.cardTxCounter} · {q.description}
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
