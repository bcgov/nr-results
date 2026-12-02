import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vitest/config';

export default defineConfig({
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  test: {
    include: ['src/**/*.test.{ts,tsx}'],
    globals: true,
    environment: 'jsdom',
    setupFiles: 'src/test-setup.ts',
    css: false,
    coverage: {
      reporter: ['lcov', 'text-summary', 'text', 'html'],
      exclude: ['**/node_modules/**', '**/dist/**', '**/*.config.*', 'src/**/*.test.{ts,tsx}', 'e2e/**'],
    },
  },
});
