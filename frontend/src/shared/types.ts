/** Describe the safe identity projection shared by all customer screens. */
export interface User { id: string; name: string; email: string }
/** Describe the one-time bearer credential issued by the server. */
export interface AuthResponse { token: string; expiresAt: string; user: User }
/** Describe field-addressable API errors without internal persistence details. */
export interface ErrorResponse { code: string; message: string; errors: Record<string, string> }
