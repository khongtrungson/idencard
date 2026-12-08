import { useEffect, useState } from 'react';
import { UserPlus, Upload, CreditCard, Lock, Unlock, KeyRound, Check, X, PlusCircle } from 'lucide-react';
import { apiFetch, formatVnd } from '../api/client';
import {
  AccessLog,
  AccessZone,
  AttendanceRecord,
  CanteenItem,
  Employee,
  SmartCard,
  TopupRequest,
  WalletTransaction,
  WorkShift,
} from '../types';

interface Props {
  tab: 'admin-employees' | 'admin-wallet' | 'admin-attendance';
}

export function AdminPortal({ tab }: Props) {
  const [employees, setEmployees] = useState<Employee[]>([]);
  const [cards, setCards] = useState<SmartCard[]>([]);
  const [zones, setZones] = useState<AccessZone[]>([]);
  const [msg, setMsg] = useState<{ type: 'success' | 'error'; text: string } | null>(null);

  // Employee form
  const [empCode, setEmpCode] = useState('');
  const [fullName, setFullName] = useState('');
  const [dob, setDob] = useState('1995-01-01');
  const [department, setDepartment] = useState('Phòng Kỹ thuật');
  const [role, setRole] = useState<'USER' | 'ADMIN'>('USER');
  const [accessMask, setAccessMask] = useState(7);
  const [issueSerial, setIssueSerial] = useState('IC-2026-0003');

  // Wallet & Canteen
  const [topupSerial, setTopupSerial] = useState('IC-2026-0002');
  const [topupAmount, setTopupAmount] = useState('200000');
  const [topupNote, setTopupNote] = useState('Nạp tiền tại quầy Admin');
  const [topupRequests, setTopupRequests] = useState<TopupRequest[]>([]);
  const [transactions, setTransactions] = useState<WalletTransaction[]>([]);
  const [canteenItems, setCanteenItems] = useState<CanteenItem[]>([]);
  const [newItemName, setNewItemName] = useState('');
  const [newItemCode, setNewItemCode] = useState('');
  const [newItemPrice, setNewItemPrice] = useState('30000');

  // Attendance & Access
  const [attendance, setAttendance] = useState<AttendanceRecord[]>([]);
  const [accessLogs, setAccessLogs] = useState<AccessLog[]>([]);
  const [shifts, setShifts] = useState<WorkShift[]>([]);

  async function loadData() {
    try {
      const [emps, z] = await Promise.all([
        apiFetch<Employee[]>('/api/admin/employees'),
        apiFetch<AccessZone[]>('/api/access/zones'),
      ]);
      setEmployees(emps);
      setZones(z);

      if (tab === 'admin-employees') {
        setCards(await apiFetch<SmartCard[]>('/api/admin/cards'));
      } else if (tab === 'admin-wallet') {
        const [c, reqs, txs, items] = await Promise.all([
          apiFetch<SmartCard[]>('/api/admin/cards'),
          apiFetch<TopupRequest[]>('/api/admin/wallet/topup-requests'),
          apiFetch<WalletTransaction[]>('/api/admin/wallet/transactions'),
          apiFetch<CanteenItem[]>('/api/canteen/items'),
        ]);
        setCards(c);
        setTopupRequests(reqs);
        setTransactions(txs);
        setCanteenItems(items);
      } else if (tab === 'admin-attendance') {
        const [att, logs, sh] = await Promise.all([
          apiFetch<AttendanceRecord[]>('/api/admin/attendance'),
          apiFetch<AccessLog[]>('/api/admin/access/logs'),
          apiFetch<WorkShift[]>('/api/admin/shifts'),
        ]);
        setAttendance(att);
        setAccessLogs(logs);
        setShifts(sh);
      }
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi tải dữ liệu' });
    }
  }

  useEffect(() => {
    loadData();
  }, [tab]);

  async function handleCreateEmployee(e: React.FormEvent) {
    e.preventDefault();
    setMsg(null);
    try {
      const created = await apiFetch<Employee>('/api/admin/employees', {
        method: 'POST',
        body: JSON.stringify({
          empCode,
          fullName,
          dateOfBirth: dob,
          department,
          role,
          accessMask,
          email: `${empCode.toLowerCase()}@idencard.local`,
          ssoUsername: empCode.toLowerCase(),
        }),
      });
      await apiFetch('/api/admin/cards/personalize', {
        method: 'POST',
        body: JSON.stringify({ employeeId: created.id, cardSerial: issueSerial }),
      });
      setEmpCode('');
      setFullName('');
      setMsg({ type: 'success', text: `Đã tạo nhân viên ${created.fullName} & cấp thẻ ${issueSerial}` });
      loadData();
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi tạo nhân viên' });
    }
  }

  async function handlePhotoUpload(empId: number, file: File) {
    setMsg(null);
    try {
      const fd = new FormData();
      fd.append('file', file);
      await apiFetch(`/api/admin/employees/${empId}/photo`, { method: 'POST', body: fd });
      setMsg({ type: 'success', text: 'Đã cập nhật ảnh nhân viên! Nhấn "Ghi lại thẻ" để đồng bộ hash ảnh xuống chip.' });
      loadData();
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi upload ảnh' });
    }
  }

  async function handlePersonalize(empId: number, serial: string) {
    setMsg(null);
    try {
      await apiFetch('/api/admin/cards/personalize', {
        method: 'POST',
        body: JSON.stringify({ employeeId: empId, cardSerial: serial }),
      });
      setMsg({ type: 'success', text: `Đã ghi dữ liệu cá thể hóa xuống chip thẻ ${serial}!` });
      loadData();
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi ghi thẻ' });
    }
  }

  async function handleToggleCardStatus(card: SmartCard) {
    const next = card.status === 'ACTIVE' ? 'LOCKED' : 'ACTIVE';
    await apiFetch(`/api/admin/cards/${card.cardSerial}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status: next }),
    });
    loadData();
  }

  async function handleUnblockPin(serial: string) {
    await apiFetch(`/api/admin/cards/${serial}/unblock-pin`, {
      method: 'POST',
      body: JSON.stringify({ newPin: '1234' }),
    });
    setMsg({ type: 'success', text: `Đã mở khóa & reset PIN thẻ ${serial} về 1234` });
    loadData();
  }

  async function handleAdminTopup(e: React.FormEvent) {
    e.preventDefault();
    setMsg(null);
    try {
      await apiFetch('/api/admin/wallet/topup', {
        method: 'POST',
        body: JSON.stringify({ cardSerial: topupSerial, amount: Number(topupAmount), note: topupNote }),
      });
      setMsg({ type: 'success', text: `Đã nạp ${formatVnd(Number(topupAmount))} vào thẻ ${topupSerial}` });
      loadData();
    } catch (e: unknown) {
      setMsg({ type: 'error', text: e instanceof Error ? e.message : 'Lỗi nạp tiền' });
    }
  }

  async function handleProcessReq(id: number, approve: boolean) {
    await apiFetch(`/api/admin/wallet/topup-requests/${id}/process`, {
      method: 'POST',
      body: JSON.stringify({ approve }),
    });
    loadData();
  }

  async function handleAddCanteenItem(e: React.FormEvent) {
    e.preventDefault();
    await apiFetch('/api/admin/canteen/items', {
      method: 'POST',
      body: JSON.stringify({
        code: newItemCode,
        name: newItemName,
        category: 'FOOD',
        price: Number(newItemPrice),
        available: true,
      }),
    });
    setNewItemCode('');
    setNewItemName('');
    loadData();
  }

  const empMap = new Map(employees.map((e) => [e.id, e]));

  return (
    <div>
      {msg && <div className={`alert ${msg.type === 'error' ? 'alert-error' : 'alert-success'}`}>{msg.text}</div>}

      {tab === 'admin-employees' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
          <div className="card">
            <h3><UserPlus size={18} /> Thêm nhân viên & Cấp phát thẻ thông minh</h3>
            <form onSubmit={handleCreateEmployee} style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: 12 }}>
              <div className="form-row"><label>Mã NV</label><input className="input" value={empCode} onChange={(e) => setEmpCode(e.target.value)} placeholder="NV003" required /></div>
              <div className="form-row"><label>Họ tên</label><input className="input" value={fullName} onChange={(e) => setFullName(e.target.value)} placeholder="Lê Văn C" required /></div>
              <div className="form-row"><label>Ngày sinh</label><input className="input" type="date" value={dob} onChange={(e) => setDob(e.target.value)} required /></div>
              <div className="form-row"><label>Phòng ban</label><input className="input" value={department} onChange={(e) => setDepartment(e.target.value)} required /></div>
              <div className="form-row"><label>Serial thẻ</label><input className="input" value={issueSerial} onChange={(e) => setIssueSerial(e.target.value)} required /></div>
              <div className="form-row">
                <label>Vai trò</label>
                <select className="select" value={role} onChange={(e) => setRole(e.target.value as 'USER' | 'ADMIN')}>
                  <option value="USER">USER</option>
                  <option value="ADMIN">ADMIN</option>
                </select>
              </div>
              <div style={{ gridColumn: '1 / -1', display: 'flex', flexWrap: 'wrap', gap: 14, alignItems: 'center' }}>
                <span style={{ fontSize: 13, fontWeight: 600 }}>Phân quyền cửa:</span>
                {zones.map((z) => {
                  const bit = 1 << z.bitPosition;
                  const checked = (accessMask & bit) !== 0;
                  return (
                    <label key={z.id} style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 13 }}>
                      <input
                        type="checkbox"
                        checked={checked}
                        onChange={() => setAccessMask(checked ? accessMask & ~bit : accessMask | bit)}
                      />
                      {z.name}
                    </label>
                  );
                })}
                <button className="btn btn-primary" type="submit" style={{ marginLeft: 'auto' }}>Tạo & Ghi thẻ</button>
              </div>
            </form>
          </div>

          <div className="card">
            <h3>Danh sách nhân viên & Thẻ chip</h3>
            <table>
              <thead>
                <tr>
                  <th>Ảnh</th><th>Mã NV / Họ tên</th><th>Phòng ban</th><th>Serial thẻ</th><th>Số dư</th><th>Trạng thái</th><th>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {employees.map((emp) => {
                  const card = cards.find((c) => c.employeeId === emp.id);
                  return (
                    <tr key={emp.id}>
                      <td>
                        {emp.photoFilename ? (
                          <img src={`/api/photos/${emp.photoFilename}`} alt="" style={{ width: 40, height: 40, borderRadius: 8, objectFit: 'cover' }} />
                        ) : (
                          <div style={{ width: 40, height: 40, borderRadius: 8, background: '#e2e8f0', display: 'flex', alignItems: 'center', justifyContent: 'center', fontSize: 11 }}>N/A</div>
                        )}
                      </td>
                      <td>
                        <b>{emp.empCode}</b> — {emp.fullName}
                        <div style={{ fontSize: 12, color: '#64748b' }}>{emp.dateOfBirth} · {emp.role}</div>
                      </td>
                      <td>{emp.department}</td>
                      <td><code>{card?.cardSerial || 'Chưa cấp'}</code></td>
                      <td><b>{card ? formatVnd(card.walletBalance) : '-'}</b></td>
                      <td>
                        {card && <span className={`badge ${card.status === 'ACTIVE' ? 'badge-green' : 'badge-red'}`}>{card.status}</span>}
                      </td>
                      <td>
                        <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                          <label className="btn btn-outline" style={{ padding: '5px 8px', fontSize: 12, cursor: 'pointer' }}>
                            <Upload size={13} /> Ảnh
                            <input type="file" accept="image/*" hidden onChange={(e) => e.target.files?.[0] && handlePhotoUpload(emp.id, e.target.files[0])} />
                          </label>
                          <button className="btn btn-outline" style={{ padding: '5px 8px', fontSize: 12 }} onClick={() => handlePersonalize(emp.id, card?.cardSerial || `IC-2026-000${emp.id}`)}>
                            <CreditCard size={13} /> Ghi chip
                          </button>
                          {card && (
                            <>
                              <button className="btn btn-outline" style={{ padding: '5px 8px', fontSize: 12 }} onClick={() => handleToggleCardStatus(card)}>
                                {card.status === 'ACTIVE' ? <Lock size={13} /> : <Unlock size={13} />}
                              </button>
                              <button className="btn btn-outline" style={{ padding: '5px 8px', fontSize: 12 }} onClick={() => handleUnblockPin(card.cardSerial)} title="Reset PIN 1234">
                                <KeyRound size={13} />
                              </button>
                            </>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {tab === 'admin-wallet' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
          <div className="grid-2">
            <div className="card">
              <h3>Nạp tiền trực tiếp vào thẻ</h3>
              <form onSubmit={handleAdminTopup}>
                <div className="form-row">
                  <label>Chọn thẻ</label>
                  <select className="select" value={topupSerial} onChange={(e) => setTopupSerial(e.target.value)}>
                    {cards.map((c) => (
                      <option key={c.id} value={c.cardSerial}>
                        {c.cardSerial} — {empMap.get(c.employeeId)?.fullName} ({formatVnd(c.walletBalance)})
                      </option>
                    ))}
                  </select>
                </div>
                <div className="form-row"><label>Số tiền (VNĐ)</label><input className="input" type="number" min={10000} step={10000} value={topupAmount} onChange={(e) => setTopupAmount(e.target.value)} required /></div>
                <div className="form-row"><label>Ghi chú</label><input className="input" value={topupNote} onChange={(e) => setTopupNote(e.target.value)} /></div>
                <button className="btn btn-primary" type="submit">Nạp tiền & Ghi xuống chip</button>
              </form>
            </div>

            <div className="card">
              <h3>Yêu cầu nạp tiền chờ duyệt</h3>
              <table>
                <thead><tr><th>Nhân viên</th><th>Số tiền</th><th>Trạng thái</th><th>Duyệt</th></tr></thead>
                <tbody>
                  {topupRequests.map((r) => (
                    <tr key={r.id}>
                      <td>{empMap.get(r.employeeId)?.fullName || r.cardSerial}</td>
                      <td><b>{formatVnd(r.amount)}</b></td>
                      <td><span className={`badge ${r.status === 'APPROVED' ? 'badge-green' : r.status === 'REJECTED' ? 'badge-red' : 'badge-amber'}`}>{r.status}</span></td>
                      <td>
                        {r.status === 'PENDING' && (
                          <div style={{ display: 'flex', gap: 6 }}>
                            <button className="btn btn-success" style={{ padding: '4px 8px' }} onClick={() => handleProcessReq(r.id, true)}><Check size={14} /></button>
                            <button className="btn btn-danger" style={{ padding: '4px 8px' }} onClick={() => handleProcessReq(r.id, false)}><X size={14} /></button>
                          </div>
                        )}
                      </td>
                    </tr>
                  ))}
                  {topupRequests.length === 0 && <tr><td colSpan={4} style={{ color: '#64748b' }}>Không có yêu cầu nào</td></tr>}
                </tbody>
              </table>
            </div>
          </div>

          <div className="grid-2">
            <div className="card">
              <h3>Danh mục Căng-tin / Dịch vụ nội bộ</h3>
              <form onSubmit={handleAddCanteenItem} style={{ display: 'flex', gap: 8, marginBottom: 12 }}>
                <input className="input" placeholder="Mã (VD: FOOD-04)" value={newItemCode} onChange={(e) => setNewItemCode(e.target.value)} required style={{ width: 120 }} />
                <input className="input" placeholder="Tên món / dịch vụ" value={newItemName} onChange={(e) => setNewItemName(e.target.value)} required />
                <input className="input" type="number" placeholder="Giá" value={newItemPrice} onChange={(e) => setNewItemPrice(e.target.value)} required style={{ width: 110 }} />
                <button className="btn btn-primary" type="submit"><PlusCircle size={16} /></button>
              </form>
              <table>
                <thead><tr><th>Mã</th><th>Tên</th><th>Giá</th></tr></thead>
                <tbody>
                  {canteenItems.map((i) => (
                    <tr key={i.id}><td><code>{i.code}</code></td><td>{i.name}</td><td>{formatVnd(i.price)}</td></tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="card">
              <h3>Nhật ký giao dịch toàn hệ thống</h3>
              <table>
                <thead><tr><th>Thẻ</th><th>Loại</th><th>Số tiền</th><th>Mô tả</th></tr></thead>
                <tbody>
                  {transactions.slice(0, 12).map((t) => (
                    <tr key={t.id}>
                      <td><code>{t.cardSerial}</code></td>
                      <td><span className={`badge ${t.type === 'TOPUP' ? 'badge-green' : 'badge-amber'}`}>{t.type}</span></td>
                      <td>{formatVnd(t.amount)}</td>
                      <td>{t.description}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        </div>
      )}

      {tab === 'admin-attendance' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
          <div className="card">
            <h3>Cấu hình Ca làm việc</h3>
            <div style={{ display: 'flex', gap: 16, flexWrap: 'wrap' }}>
              {shifts.map((s) => (
                <div key={s.id} style={{ padding: '10px 16px', background: '#f8fafc', borderRadius: 8, border: '1px solid #e2e8f0' }}>
                  <b>{s.name}</b>: {s.startTime} — {s.endTime} (Cho phép trễ {s.lateGraceMinutes}p / sớm {s.earlyGraceMinutes}p)
                </div>
              ))}
            </div>
          </div>

          <div className="grid-2">
            <div className="card">
              <h3>Báo cáo Chấm công toàn công ty</h3>
              <table>
                <thead><tr><th>Nhân viên</th><th>Ngày</th><th>Vào</th><th>Ra</th><th>Trạng thái</th></tr></thead>
                <tbody>
                  {attendance.map((a) => (
                    <tr key={a.id}>
                      <td>{empMap.get(a.employeeId)?.fullName || a.cardSerial}</td>
                      <td>{a.workDate}</td>
                      <td>{a.checkInTime ? new Date(a.checkInTime).toLocaleTimeString('vi-VN') : '-'}</td>
                      <td>{a.checkOutTime ? new Date(a.checkOutTime).toLocaleTimeString('vi-VN') : '-'}</td>
                      <td><span className={`badge ${a.status === 'ON_TIME' ? 'badge-green' : 'badge-amber'}`}>{a.status}</span></td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="card">
              <h3>Nhật ký kiểm soát ra vào (Access Logs)</h3>
              <table>
                <thead><tr><th>Thẻ</th><th>Khu vực</th><th>Kết quả</th><th>Thời gian</th></tr></thead>
                <tbody>
                  {accessLogs.slice(0, 15).map((l) => (
                    <tr key={l.id}>
                      <td><code>{l.cardSerial}</code></td>
                      <td>{l.zoneName}</td>
                      <td><span className={`badge ${l.granted ? 'badge-green' : 'badge-red'}`}>{l.granted ? 'MỞ CỬA' : 'TỪ CHỐI'}</span></td>
                      <td>{new Date(l.tappedAt).toLocaleTimeString('vi-VN')}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
