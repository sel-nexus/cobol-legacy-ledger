/** Announce loading, errors and completed actions accessibly. */
export function Feedback({ kind, children }: { kind: 'error' | 'loading' | 'success'; children: React.ReactNode }) {
  return (
    <p className={`feedback feedback-${kind}`} role={kind === 'error' ? 'alert' : 'status'} aria-live="polite">
      {children}
    </p>
  );
}
