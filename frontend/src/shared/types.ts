/** Describe the safe identity projection shared by all customer screens. */
export interface User { id: string; name: string; email: string }
/** Describe the one-time bearer credential issued by the server. */
export interface AuthResponse { token: string; expiresAt: string; user: User }
/** Describe persisted USD accounts; balances remain decimal strings at the boundary. */
export interface Account {
  id: string;
  name: string;
  type: 'CHECKING' | 'SAVINGS';
  status: 'ACTIVE' | 'FROZEN' | 'CLOSED';
  balance: string;
  currency: 'USD';
  createdAt: string;
}
/** Describe actual persisted movement activity, never synthesized client records. */
export interface RecentActivity {
  reference: string;
  accountId: string;
  type: string;
  amount: string;
  balanceAfter: string;
  description: string;
  createdAt: string;
}
/** Describe the owned persisted dashboard. */
export interface Dashboard {
  totalBalance: string;
  accountCount: number;
  accounts: Account[];
  recentActivity: RecentActivity[];
}
/** Describe field-addressable API errors without internal persistence details. */
export interface ErrorResponse { code: string; message: string; errors: Record<string, string> }

/** Describe an authoritative successful deposit or withdrawal. */
export interface MovementResponse {
  id: string;
  type: 'DEPOSIT' | 'WITHDRAWAL';
  amount: string;
  accountId: string;
  balanceAfter: string;
  createdAt: string;
  description: string;
}
/** Describe both committed balances from one atomic transfer. */
export interface TransferResponse { reference: string; sourceBalance: string; targetBalance: string }

/** Restrict history to the four persisted movement types. */
export type HistoryType = 'DEPOSIT' | 'WITHDRAWAL' | 'TRANSFER_IN' | 'TRANSFER_OUT';
/** Identify a persisted ledger row even when transfer timestamps match. */
export interface HistoryItem extends RecentActivity { id: string; type: HistoryType }
/** Describe zero-based pages with exact server totals. */
export interface HistoryResponse { items: HistoryItem[]; total: number; page: number; size: number }
