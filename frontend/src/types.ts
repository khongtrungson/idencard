export interface Employee {
  id: number;
  empCode: string;
  fullName: string;
  dateOfBirth: string;
  department: string;
  email: string;
  role: 'ADMIN' | 'USER';
  ssoUsername: string;
  accessMask: number;
  photoFilename?: string | null;
  photoHash?: string | null;
}

export interface SmartCard {
  id: number;
  cardSerial: string;
  employeeId: number;
  status: 'ACTIVE' | 'LOCKED' | 'LOST';
  pinTriesRemaining: number;
  walletBalance: number;
  txCounter: number;
  lastSyncedAt: string;
}

export interface WalletBalanceView {
  cardSerial: string;
  backendBalance: number;
  onCardBalance: number;
  onCardTxCounter: number;
  cardMode: string;
}

export interface WalletTransaction {
  id: number;
  cardSerial: string;
  employeeId: number;
  type: 'TOPUP' | 'PAYMENT' | 'OFFLINE_PAYMENT';
  amount: number;
  balanceAfter: number;
  cardTxCounter?: number;
  macHex?: string;
  description: string;
  status: string;
  createdAt: string;
  syncedAt?: string;
}

export interface TopupRequest {
  id: number;
  employeeId: number;
  cardSerial: string;
  amount: number;
  status: 'PENDING' | 'APPROVED' | 'REJECTED';
  note: string;
  createdAt: string;
  processedAt?: string;
  processedBy?: string;
}

export interface CanteenItem {
  id: number;
  code: string;
  name: string;
  category: string;
  price: number;
  available: boolean;
}

export interface AccessZone {
  id: number;
  code: string;
  name: string;
  bitPosition: number;
  description: string;
}

export interface AccessLog {
  id: number;
  cardSerial: string;
  employeeId?: number;
  zoneCode: string;
  zoneName: string;
  granted: boolean;
  reason: string;
  tappedAt: string;
}

export interface AttendanceRecord {
  id: number;
  employeeId: number;
  cardSerial: string;
  workDate: string;
  checkInTime?: string;
  checkOutTime?: string;
  status: string;
  lateMinutes: number;
  earlyLeaveMinutes: number;
  totalMinutes: number;
  challengeVerified: boolean;
}

export interface WorkShift {
  id: number;
  name: string;
  startTime: string;
  endTime: string;
  lateGraceMinutes: number;
  earlyGraceMinutes: number;
}

export interface OfflinePendingTx {
  clientTxId: string;
  cardSerial: string;
  amount: number;
  balanceAfter: number;
  cardTxCounter: number;
  macHex: string;
  description: string;
  createdAtIso: string;
}
