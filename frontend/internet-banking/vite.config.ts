import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import { configDefaults } from 'vitest/config';

export default defineConfig(({mode}) => {
  const env=loadEnv(mode,process.cwd(),'VITE_');
  return { plugins:[react()], server:{proxy:{'/api':env.VITE_GATEWAY_URL||'http://localhost:8080'}}, test:{exclude:[...configDefaults.exclude,'e2e/**']} };
});
