import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

export default defineConfig({
  plugins: [react(), tailwindcss()],
  // 백엔드(Spring Boot)를 먼저 띄운다. 같은 출처라 로그인 쿠키가 그대로 동작한다
  server: { proxy: { '/api': 'http://localhost:8080' } },
});
