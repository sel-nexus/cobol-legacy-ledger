import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterEach } from 'vitest';

/** Isolate the DOM and tab-scoped credentials after every component test. */
afterEach(() => { cleanup(); sessionStorage.clear(); });
