import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5001,
    strictPort: true,
    proxy: { '/api': process.env.HRMS_API ?? 'http://localhost:8088' },
  },
});
